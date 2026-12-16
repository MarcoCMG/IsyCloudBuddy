package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Test d'écriture cloud du programme à l'identique
 * (Expert uniquement) : renvoyer au cloud les périodes
 * calendarV2 exactement relues, pour prouver l'endpoint
 * d'écriture sans rien changer au programme.
 * Refusés prouvés, jamais réessayés : POST/PUT
 * /api/v2/device/cmd/{sn} (méthode incorrecte),
 * POST yz/battery/calendarV2|calendar|calendarName
 * (404), sonde GET de 16 chemins (404) — un GET 404 ne
 * prouve pas l'absence d'un POST, d'où cette salve
 * v0.3.38 de boutons POST séparés, corps
 * {"calendarV2":[...périodes exactes...]} :
 * yz/battery/schedule, calendarMode, setCalendar,
 * program, calendar_v2 ; device/calendar,
 * device/schedule ; izy/v2/battery/calendar.
 * L'identifiant de station étant connu de façon sûre
 * (Station.stationId, déjà utilisé pour
 * ev/priority/V2/{stationId}), deux candidats station
 * plausibles documentés s'ajoutent :
 * yz/station/calendar/{stationId} (même famille yz que
 * les écritures batterie) et station/schedule/
 * {stationId}. Un bouton par candidat, confirmation et
 * résultat daté propres, aucun enchaînement, un seul
 * envoi par appui, jamais de valeur modifiée.
 * Après chaque envoi, relecture device/cmd et
 * comparaison des périodes avant/après.
 */

enum class ScheduleWriteCandidate(
    val field: String,
    val method: String,
    val pathTemplate: String,
    val buttonLabel: String,
    val stationScoped: Boolean = false,
) {
    YZ_SCHEDULE("calendarV2", "POST",
        "/api/v2/device/yz/battery/schedule/{sn}",
        "Test POST schedule"),
    YZ_CALENDAR_MODE("calendarV2", "POST",
        "/api/v2/device/yz/battery/calendarMode/{sn}",
        "Test POST calendarMode"),
    YZ_SET_CALENDAR("calendarV2", "POST",
        "/api/v2/device/yz/battery/setCalendar/{sn}",
        "Test POST setCalendar"),
    YZ_PROGRAM("calendarV2", "POST",
        "/api/v2/device/yz/battery/program/{sn}",
        "Test POST program"),
    YZ_CALENDAR_V2_SNAKE("calendarV2", "POST",
        "/api/v2/device/yz/battery/calendar_v2/{sn}",
        "Test POST calendar_v2"),
    DEVICE_CALENDAR("calendarV2", "POST",
        "/api/v2/device/calendar/{sn}",
        "Test POST dev/calendar"),
    DEVICE_SCHEDULE("calendarV2", "POST",
        "/api/v2/device/schedule/{sn}",
        "Test POST dev/schedule"),
    IZY_CALENDAR("calendarV2", "POST",
        "/izy/v2/battery/calendar/{sn}",
        "Test POST izy/calendar"),
    YZ_STATION_CALENDAR("calendarV2", "POST",
        "/api/v2/device/yz/station/calendar/{stationId}",
        "Test POST st/calendar", true),
    STATION_SCHEDULE("calendarV2", "POST",
        "/api/v2/station/schedule/{stationId}",
        "Test POST st/schedule", true),
}

/** Résultat brut d'un envoi candidat, sans identifiant. */
data class ScheduleWriteAttempt(
    val candidate: ScheduleWriteCandidate,
    val httpCode: Int?,
    val apiCode: Int?,
    val message: String?,
) {
    /** HTTP 200/204 et code métier absent, 200 ou 0. */
    val success: Boolean
        get() = httpCode in listOf(200, 204) &&
            (apiCode == null || apiCode == 200 || apiCode == 0)

    /**
     * Erreur explicite autorisant le candidat suivant :
     * HTTP 4xx, ou HTTP 200/204 avec code métier d'échec.
     * Réseau (httpCode null) et 5xx : issue inconnue,
     * aucun autre essai.
     */
    val explicitError: Boolean
        get() = when {
            httpCode == null -> false
            httpCode in 400..499 -> true
            httpCode in listOf(200, 204) ->
                apiCode != null && apiCode != 200 && apiCode != 0
            else -> false
        }
}

object ScheduleWriteTest {

    /** Corps calendarV2 à l'identique : ordre et valeurs relus. */
    fun calendarV2Body(cmd: BatteryCmd): JsonObject =
        buildJsonObject {
            put(
                "calendarV2",
                JsonArray(cmd.calendarV2.map { period ->
                    buildJsonObject {
                        putNullable("start", period.start)
                        putNullable("end", period.end)
                        putNullable("function", period.function)
                        putNullableInt("power", period.powerW)
                        put(
                            "weekday",
                            buildJsonArray {
                                period.weekday.forEach { day ->
                                    val asInt = day.trim()
                                        .toIntOrNull()
                                    if (asInt != null) {
                                        add(JsonPrimitive(asInt))
                                    } else {
                                        add(JsonPrimitive(day))
                                    }
                                }
                            },
                        )
                    }
                }),
            )
        }

    /** Corps calendar legacy à l'identique. */
    fun calendarLegacyBody(cmd: BatteryCmd): JsonObject =
        buildJsonObject {
            put(
                "calendar",
                buildJsonObject {
                    putSlot("calendar_charge", cmd.calendarCharge)
                    putSlot(
                        "calendar_discharge",
                        cmd.calendarDischarge,
                    )
                    putSlot(
                        "calendar_intelligent",
                        cmd.calendarIntelligent,
                    )
                },
            )
        }

    /** Corps calendarName à l'identique (null si absent). */
    fun calendarNameBody(cmd: BatteryCmd): JsonObject =
        buildJsonObject {
            putNullable("calendarName", cmd.calendarName)
        }

    /** Tous les candidats v0.3.38 : corps calendarV2 exact. */
    fun bodyFor(
        candidate: ScheduleWriteCandidate,
        cmd: BatteryCmd,
    ): JsonObject = calendarV2Body(cmd)

    /**
     * Résumé des périodes pour la confirmation : valeurs
     * exactes renvoyées, aucun changement attendu.
     */
    fun confirmationSummary(
        cmd: BatteryCmd,
        candidate: ScheduleWriteCandidate =
            ScheduleWriteCandidate.YZ_SCHEDULE,
    ): String {
        val lines = mutableListOf<String>()
        lines += "Vous allez renvoyer au cloud Isypower " +
            "le programme déjà en place sur cette batterie, " +
            "à l'identique, pour tester l'écriture :"
        cmd.calendarV2.forEachIndexed { i, period ->
            lines += "Période ${i + 1} : " +
                "${period.start ?: "—"} → ${period.end ?: "—"}, " +
                "${cloudFunctionLabel(period.function)}, " +
                "${period.powerW?.let { "$it W" } ?: "puissance non remontée"}, " +
                cloudWeekdayLabel(period.weekday) + "."
        }
        lines += "Envoi unique en " + candidate.method +
            " sur " +
            candidate.pathTemplate
                .replace("{sn}", "…")
                .replace("{stationId}", "…") +
            ", corps « " + candidate.field + " », " +
            "exactement tel que relu. " +
            "Aucun horaire, aucune puissance et aucun " +
            "jour ne sont modifiés : si l'écriture est " +
            "acceptée, le programme reste exactement le " +
            "même. Le résultat (réponse du cloud et " +
            "relecture du programme) s'affichera dans le " +
            "diagnostic, copiable."
        return lines.joinToString("\n")
    }

    /**
     * Comparaison avant/après en clair : identiques, ou
     * différence nommée période par période.
     */
    fun comparePeriods(
        before: List<CalendarPeriod>,
        after: List<CalendarPeriod>?,
    ): String {
        if (after == null) {
            return "Relecture impossible : comparaison " +
                "avant/après non disponible."
        }
        if (before == after) {
            return "Périodes relues après envoi : " +
                "identiques à celles d'avant " +
                "(${before.size} période(s))."
        }
        val lines = mutableListOf<String>()
        lines += "Périodes relues après envoi : " +
            "DIFFÉRENTES de celles d'avant " +
            "(avant ${before.size}, après ${after.size})."
        val max = maxOf(before.size, after.size)
        for (i in 0 until max) {
            val b = before.getOrNull(i)
            val a = after.getOrNull(i)
            if (b != a) {
                lines += "Période ${i + 1} avant : " +
                    describe(b) + " ; après : " + describe(a) + "."
            }
        }
        return lines.joinToString("\n")
    }

    private fun describe(period: CalendarPeriod?): String =
        if (period == null) {
            "absente"
        } else {
            "start=${period.start ?: "—"}, " +
                "end=${period.end ?: "—"}, " +
                "function=${period.function ?: "—"}, " +
                "power=${period.powerW?.toString() ?: "—"}, " +
                "weekday=[${period.weekday.joinToString(", ")}]"
        }

    /** Texte de résultat copiable, sans identifiant. */
    fun resultText(
        attempts: List<ScheduleWriteAttempt>,
        comparison: String,
    ): String {
        val lines = mutableListOf<String>()
        lines += "Test d'écriture du programme à " +
            "l'identique (Expert) :"
        if (attempts.isEmpty()) {
            lines += "Aucun envoi effectué."
        }
        attempts.forEach { attempt ->
            val http = attempt.httpCode
                ?.let { "HTTP $it" } ?: "réseau injoignable"
            val api = attempt.apiCode
                ?.let { ", code métier $it" } ?: ""
            val verdict = when {
                attempt.success -> "accepté"
                attempt.explicitError -> "refusé (erreur explicite)"
                else -> "issue inconnue, aucun autre essai"
            }
            lines += "Candidat ${attempt.candidate.field} " +
                "(" + attempt.candidate.method + " " +
                attempt.candidate.pathTemplate
                    .replace("{sn}", "…")
                    .replace("{stationId}", "…") + ") : " +
                "$http$api, $verdict" +
                (attempt.message
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " — $it" } ?: "") + "."
        }
        val accepted = attempts.firstOrNull { it.success }
        lines += when {
            accepted != null ->
                "Conclusion : l'écriture " +
                    accepted.candidate.method + " sur " +
                    accepted.candidate.pathTemplate
                        .replace("{sn}", "…")
                        .replace("{stationId}", "…") +
                    ", corps « calendarV2 », est " +
                    "acceptée par le cloud."
            attempts.any { it.explicitError } ->
                "Conclusion : candidat refusé " +
                    "explicitement, périodes inchangées. " +
                    "Ne pas réessayer ce candidat ; les " +
                    "autres boutons restent testables " +
                    "séparément."
            else ->
                "Conclusion : issue inconnue (réseau ou " +
                    "serveur), aucun autre envoi. " +
                    "Vérifiez le programme dans " +
                    "l'application officielle avant tout " +
                    "nouvel essai."
        }
        lines += comparison
        return lines.joinToString("\n")
    }

    /**
     * Un seul candidat, un seul envoi (bouton séparé) :
     * résultat daté, relecture et comparaison incluses.
     */
    suspend fun runSingle(
        candidate: ScheduleWriteCandidate,
        before: BatteryCmd,
        send: suspend (
            ScheduleWriteCandidate,
            JsonObject,
        ) -> ScheduleWriteAttempt,
        reread: suspend () -> BatteryCmd?,
        timestamp: String,
    ): String {
        val attempt = send(candidate, bodyFor(candidate, before))
        val after = try {
            reread()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                throw e
            }
            null
        }
        return "Test du " + timestamp + " — " +
            candidate.buttonLabel + " :\n" +
            resultText(
                listOf(attempt),
                comparePeriods(
                    before.calendarV2,
                    after?.calendarV2,
                ),
            )
    }

    /**
     * Orchestration testable : [send] envoie un candidat
     * (un seul essai), [reread] relit device/cmd après
     * envoi. Arrêt après succès ; second candidat
     * seulement sur erreur explicite du premier.
     */
    suspend fun run(
        before: BatteryCmd,
        send: suspend (
            ScheduleWriteCandidate,
            JsonObject,
        ) -> ScheduleWriteAttempt,
        reread: suspend () -> BatteryCmd?,
    ): String {
        val attempts = mutableListOf<ScheduleWriteAttempt>()
        for (candidate in ScheduleWriteCandidate.entries) {
            val attempt = send(candidate, bodyFor(candidate, before))
            attempts += attempt
            if (attempt.success) break
            if (!attempt.explicitError) break
        }
        val after = try {
            reread()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                throw e
            }
            null
        }
        return resultText(
            attempts,
            comparePeriods(before.calendarV2, after?.calendarV2),
        )
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder
        .putNullable(key: String, value: String?) {
        if (value == null) put(key, JsonNull) else put(key, value)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder
        .putNullableInt(key: String, value: Int?) {
        if (value == null) put(key, JsonNull) else put(key, value)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder
        .putSlot(key: String, slot: CalendarSlot?) {
        if (slot == null) {
            put(key, JsonNull)
        } else {
            put(
                key,
                buildJsonObject {
                    putNullable("start", slot.start)
                    putNullable("end", slot.end)
                    putNullableInt("power", slot.powerW)
                },
            )
        }
    }
}
