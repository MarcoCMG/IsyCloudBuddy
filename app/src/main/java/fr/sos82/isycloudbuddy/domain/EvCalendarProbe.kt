package fr.sos82.isycloudbuddy.domain

/**
 * Sonde lecture seule du calendrier borne (v0.3.79-dev,
 * Expert uniquement).
 *
 * Le planificateur borne existe dans l'application
 * officielle ; les noms getEvCalendarV2 / saveEvCalendar
 * sont repérés mais non prouvés : suffixe (série ou
 * centrale), verbe et modèle inconnus. Même méthode que
 * les programmes batteries : d'abord lire, en boutons
 * candidats indépendants, un seul GET chacun, aucune
 * écriture, résultat en forme seule sans identifiant.
 * Les programmes batteries vivent sur
 * /api/v2/getBatteryCalendar/{sn} : la famille /api/v2/
 * vient donc en premier, puis device/ev/ (famille des
 * commandes borne connues).
 */
object EvCalendarProbe {

    data class Candidate(
        val label: String,
        val template: String,
    )

    val CANDIDATES: List<Candidate> = listOf(
        Candidate(
            "GET getEvCalendarV2/{série}",
            "/api/v2/getEvCalendarV2/{sn}",
        ),
        Candidate(
            "GET getEvCalendarV2/{centrale}",
            "/api/v2/getEvCalendarV2/{stationId}",
        ),
        Candidate(
            "GET device/ev/getEvCalendarV2/{série}",
            "/api/v2/device/ev/getEvCalendarV2/{sn}",
        ),
        Candidate(
            "GET device/ev/getEvCalendarV2/{centrale}",
            "/api/v2/device/ev/getEvCalendarV2/{stationId}",
        ),
        Candidate(
            "GET getEvCalendarV2 (sans suffixe)",
            "/api/v2/getEvCalendarV2",
        ),
    )

    /** Chemin affichable : identifiants masqués. */
    fun maskedPath(template: String): String = template
        .replace("{sn}", "…")
        .replace("{stationId}", "…")

    /** Résumé de confirmation avant une sonde. */
    fun confirmationSummary(candidate: Candidate): String =
        "Vous allez interroger le cloud Isypower en " +
            "lecture seule (un seul GET, aucun réessai) " +
            "sur « ${candidate.label} » pour chercher où " +
            "vit le calendrier de votre borne. Aucune " +
            "écriture : votre planification actuelle ne " +
            "peut pas changer. Le résultat affiché sera " +
            "la forme seule de la réponse (clés et types, " +
            "aucune valeur, aucun identifiant)."

    /**
     * Texte de résultat conservé à l'écran, sans
     * identifiant : statut, code métier, message assaini
     * et forme seule si la réponse n'est pas un 404.
     */
    fun resultText(attempt: ScheduleProbeAttempt): String {
        val http = attempt.httpCode
            ?.let { "HTTP $it" } ?: "réseau injoignable"
        val api = attempt.apiCode
            ?.let { ", code métier $it" } ?: ""
        val lines = mutableListOf<String>()
        lines += "GET ${maskedPath(attempt.template)} : " +
            "$http$api" +
            (attempt.message
                ?.takeIf { it.isNotBlank() }
                ?.let { " — $it" } ?: "") + "."
        if (attempt.httpCode != null &&
            attempt.httpCode != 404 &&
            attempt.shape.isNotEmpty()
        ) {
            attempt.shape.forEach { lines += "    $it" }
        }
        return lines.joinToString("\n")
    }
}
