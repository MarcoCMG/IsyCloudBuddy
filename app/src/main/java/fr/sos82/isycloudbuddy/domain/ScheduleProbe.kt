package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Sonde GET lecture seule des endpoints programmes cloud
 * (v0.3.35, Expert uniquement).
 *
 * Contexte prouvé le 2026-12-15 : POST
 * /api/v2/device/yz/battery/calendarV2/{sn} et
 * .../calendar/{sn} répondent HTTP 404, programme
 * inchangé. Les écritures connues suivent
 * POST /api/v2/device/yz/battery/<champ>/{sn} (mode,
 * power, min_soc, manual_mode_value, fullChargeDays,
 * toggleOffGrid…) et la lecture du programme passe par
 * GET /api/v2/device/cmd/{sn}. L'endpoint des programmes
 * est donc ailleurs : cette sonde essaie en GET, un seul
 * essai chacun, une liste bornée de chemins plausibles
 * construits sur les schémas connus, pour voir lesquels
 * répondent autre chose que 404. Aucune écriture, aucun
 * POST vers ces chemins : un GET ne modifie rien.
 * Arrêt immédiat sur HTTP 401/403/429 : on n'insiste pas.
 * Résultat copiable sans identifiant ni numéro de série
 * (chemins affichés avec « … » à la place du sn) ; pour
 * les réponses non-404, forme seule bornée (clés et
 * types, aucune valeur).
 */
object ScheduleProbe {

    /**
     * Candidats GET, dans l'ordre sondé. `{sn}` est
     * remplacé par le numéro de série encodé au moment de
     * l'appel, jamais affiché. Liste bornée (~15) :
     * famille yz/battery d'abord (schéma des écritures
     * connues), puis device/, puis izy/v2/battery/
     * (schéma de batteryLinks).
     */
    val CANDIDATES: List<String> = listOf(
        "/api/v2/device/yz/battery/schedule/{sn}",
        "/api/v2/device/yz/battery/calendarList/{sn}",
        "/api/v2/device/yz/battery/calendar_list/{sn}",
        "/api/v2/device/yz/battery/program/{sn}",
        "/api/v2/device/yz/battery/programs/{sn}",
        "/api/v2/device/yz/battery/programme/{sn}",
        "/api/v2/device/yz/battery/plan/{sn}",
        "/api/v2/device/yz/battery/calendarMode/{sn}",
        "/api/v2/device/yz/battery/setCalendar/{sn}",
        "/api/v2/device/yz/battery/calendarV2/{sn}",
        "/api/v2/device/yz/battery/calendar/{sn}",
        "/api/v2/device/calendar/{sn}",
        "/api/v2/device/schedule/{sn}",
        "/api/v2/device/yz/battery/cmd/{sn}",
        "/izy/v2/battery/calendar/{sn}",
        "/izy/v2/battery/schedule/{sn}",
    )

    /** Délai entre deux GET, pour ne pas marteler le cloud. */
    const val DELAY_MS: Long = 400L

    /** Chemin affichable : numéro de série masqué. */
    fun maskedPath(template: String): String =
        template.replace("{sn}", "…")

    /** Résumé pour la confirmation avant sondage. */
    fun confirmationSummary(): String =
        "Vous allez sonder le cloud Isypower en lecture " +
            "seule pour chercher où vivent les programmes " +
            "de cette batterie : ${CANDIDATES.size} chemins " +
            "plausibles seront interrogés en GET, un seul " +
            "essai chacun, avec une pause entre chaque. " +
            "Aucune écriture, aucun envoi de programme : " +
            "votre programme en place ne peut pas changer. " +
            "Le sondage s'arrête immédiatement si le cloud " +
            "répond 401, 403 ou 429. Le résultat (statuts " +
            "et forme des réponses, sans identifiant ni " +
            "numéro de série) s'affichera dans le " +
            "diagnostic, copiable."

    /**
     * Forme seule bornée d'une réponse : chemins de clés
     * et types, taille des tableaux, aucune valeur.
     * Clés ressemblant à un identifiant écartées, comme
     * dans le diagnostic device/cmd. Au plus [maxLines]
     * lignes, profondeur limitée.
     */
    fun shapeLines(
        root: JsonElement?,
        maxLines: Int = 40,
    ): List<String> {
        if (root == null) return listOf("réponse non JSON")
        fun safeName(name: String): Boolean =
            name.length in 1..40 &&
                !Regex("\\d{8,}").containsMatchIn(name) &&
                name.all { it.isLetterOrDigit() || it in "_.-" }
        val lines = mutableListOf<String>()
        fun walk(path: String, el: JsonElement?, depth: Int) {
            if (lines.size >= maxLines) return
            when (el) {
                null, JsonNull -> lines += "$path : null"
                is JsonObject -> {
                    lines += "$path : objet"
                    if (depth < 4) {
                        el.entries
                            .filter { safeName(it.key) }
                            .sortedBy { it.key }
                            .forEach { (key, value) ->
                                walk(
                                    "$path.$key",
                                    value,
                                    depth + 1,
                                )
                            }
                    }
                }
                is JsonArray -> {
                    lines += "$path : tableau " +
                        "(${el.size} éléments)"
                    el.firstOrNull { it is JsonObject }?.let {
                        if (depth < 4) {
                            walk("$path[]", it, depth + 1)
                        }
                    }
                }
                is JsonPrimitive -> lines += "$path : " + when {
                    el.doubleOrNull != null -> "nombre"
                    el.contentOrNull == "true" ||
                        el.contentOrNull == "false" ->
                        "booléen"
                    else -> "chaîne"
                }
                else -> lines += "$path : autre"
            }
        }
        walk("racine", root, 0)
        if (lines.size >= maxLines) {
            lines += "… (forme tronquée)"
        }
        return lines
    }

    /**
     * Orchestration testable : [probe] fait un GET sur un
     * candidat (un seul essai), [pause] attend entre deux
     * requêtes. Arrêt sur 401/403/429.
     */
    suspend fun run(
        probe: suspend (String) -> ScheduleProbeAttempt,
        pause: suspend () -> Unit = {},
    ): String {
        val attempts = mutableListOf<ScheduleProbeAttempt>()
        var stopped: Int? = null
        for ((index, template) in CANDIDATES.withIndex()) {
            if (index > 0) pause()
            val attempt = probe(template)
            attempts += attempt
            if (attempt.httpCode in listOf(401, 403, 429)) {
                stopped = attempt.httpCode
                break
            }
        }
        return resultText(attempts, stopped)
    }

    /** Texte de résultat copiable, sans identifiant. */
    fun resultText(
        attempts: List<ScheduleProbeAttempt>,
        stoppedHttp: Int? = null,
    ): String {
        val lines = mutableListOf<String>()
        lines += "Sonde GET des endpoints programmes " +
            "(lecture seule, Expert) :"
        val responding = attempts.filter {
            it.httpCode != null && it.httpCode != 404
        }
        lines += when {
            responding.isEmpty() ->
                "Conclusion : aucun candidat répondant " +
                    "(${attempts.size} sondé(s), tous en " +
                    "404 ou injoignables). L'endpoint des " +
                    "programmes n'est dans aucun de ces " +
                    "chemins."
            else ->
                "Conclusion : candidat(s) répondant(s) : " +
                    responding.joinToString(", ") {
                        "${maskedPath(it.template)} " +
                            "(HTTP ${it.httpCode})"
                    } + ". C'est là qu'il faudra regarder " +
                    "pour l'écriture des programmes."
        }
        if (stoppedHttp != null) {
            lines += "Sondage arrêté sur HTTP $stoppedHttp " +
                "(accès ou quota) : les candidats " +
                "restants n'ont pas été essayés, sans " +
                "insister."
        }
        attempts.forEach { attempt ->
            val http = attempt.httpCode
                ?.let { "HTTP $it" } ?: "réseau injoignable"
            val api = attempt.apiCode
                ?.let { ", code métier $it" } ?: ""
            lines += "GET ${maskedPath(attempt.template)}" +
                " : $http$api" +
                (attempt.message
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " — $it" } ?: "") + "."
            if (attempt.httpCode != null &&
                attempt.httpCode != 404 &&
                attempt.shape.isNotEmpty()
            ) {
                attempt.shape.forEach { shapeLine ->
                    lines += "    $shapeLine"
                }
            }
        }
        return lines.joinToString("\n")
    }
}

/** Résultat brut d'un GET candidat, sans identifiant. */
data class ScheduleProbeAttempt(
    val template: String,
    val httpCode: Int?,
    val apiCode: Int?,
    val message: String?,
    /** Forme seule bornée, seulement si non-404. */
    val shape: List<String> = emptyList(),
)
