package fr.sos82.isycloudbuddy.domain

/**
 * Affichage lecture seule du programme cloud Isypower
 * (v0.3.33) : périodes `calendarV2` de device/cmd, relevées
 * en réel le 2026-12-15 (ctr_mode=2, charge 22:00→06:00 à
 * 1000 W, weekday [0..6]). Les périodes non couvertes sont
 * en pilotage automatique (confirmé par l'utilisateur).
 * Aucune écriture : ce fichier ne fait que traduire en clair
 * et découper la journée en segments pour l'anneau 24 h.
 */

/** Mode de pilotage cloud en clair (`ctr_mode`). */
fun cloudControlModeLabel(controlMode: Int?): String = when (controlMode) {
    0 -> "Intelligent"
    1 -> "Manuel"
    2 -> "Calendrier"
    null -> "mode inconnu (non remonté par le cloud)"
    else -> "mode inconnu (code $controlMode)"
}

/**
 * Fonction d'une période en clair. Seule « charging » est
 * prouvée par le relevé réel ; les autres traductions sont
 * les formes attendues, et toute valeur inconnue est
 * affichée telle quelle, jamais devinée.
 */
fun cloudFunctionLabel(function: String?): String =
    when (function?.trim()?.lowercase()) {
        "charging", "charge" -> "Charge"
        "discharging", "discharge" -> "Décharge"
        "standby" -> "Veille"
        "intelligent", "auto" -> "Pilotage automatique"
        null, "" -> "fonction non remontée"
        else -> "fonction « ${function.trim()} » (non reconnue)"
    }

/** Action du planificateur local équivalente, pour la couleur. */
fun cloudFunctionAction(function: String?): PlannerActionKind? =
    when (function?.trim()?.lowercase()) {
        "charging", "charge" -> PlannerActionKind.CHARGE
        "discharging", "discharge" -> PlannerActionKind.DISCHARGE
        "standby" -> PlannerActionKind.STANDBY
        "intelligent", "auto" -> PlannerActionKind.INTELLIGENT
        else -> null
    }

/**
 * Jours d'une période en clair. Le relevé réel donne
 * [0,1,2,3,4,5,6] pour un programme quotidien, sans dire
 * quel jour vaut 0 : 7 valeurs distinctes = « tous les
 * jours », sinon les valeurs brutes sont affichées sans
 * interprétation, en attendant une confirmation.
 */
fun cloudWeekdayLabel(weekday: List<String>): String {
    val values = weekday.map { it.trim() }.filter { it.isNotEmpty() }
    if (values.isEmpty()) return "jours non remontés"
    val distinct = values.toSet()
    if (distinct.size >= 7) return "tous les jours"
    return "jours (codes cloud) : ${values.joinToString(", ")}"
}

/** « 22:00 » → 1320 ; null si illisible ou hors journée. */
fun parseCloudMinute(text: String?): Int? {
    val parts = text?.trim()?.split(":") ?: return null
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/**
 * Segment de l'anneau 24 h du programme cloud : [period]
 * null = pilotage automatique (période non couverte).
 * La somme des durées vaut toujours 1 440 minutes.
 */
data class CloudDaySegment(
    val startMinute: Int,
    val endMinute: Int,
    val period: CalendarPeriod?,
) {
    val durationMinutes: Int get() = endMinute - startMinute
}

object CloudDayChart {

    /**
     * Découpe la journée selon les périodes calendarV2.
     * Une période traversant minuit (22:00→06:00) couvre la
     * fin et le début de journée (480 min). Début = fin :
     * période ignorée (durée nulle ou journée entière,
     * ambigu). Horaires illisibles : période ignorée ici,
     * mais toujours listée en clair dans la carte. En cas
     * de chevauchement, la dernière période de la liste
     * gagne, minute par minute.
     */
    fun segments(periods: List<CalendarPeriod>): List<CloudDaySegment> {
        val winners = arrayOfNulls<CalendarPeriod>(1440)
        periods.forEach { period ->
            val start = parseCloudMinute(period.start)
                ?: return@forEach
            val end = parseCloudMinute(period.end)
                ?: return@forEach
            if (start == end) return@forEach
            var minute = start
            while (minute != end) {
                winners[minute] = period
                minute = (minute + 1) % 1440
            }
        }
        val result = mutableListOf<CloudDaySegment>()
        var runStart = 0
        for (minute in 1..1440) {
            val current = if (minute < 1440) winners[minute] else null
            if (minute == 1440 || current !== winners[runStart]) {
                result += CloudDaySegment(
                    runStart, minute, winners[runStart],
                )
                runStart = minute
            }
        }
        return result
    }

    /** Minutes couvertes par une période (hors pilotage auto). */
    fun plannedMinutes(segments: List<CloudDaySegment>): Int =
        segments.filter { it.period != null }
            .sumOf { it.durationMinutes }
}

/**
 * Un programme calendrier est-il actif ? ctr_mode=2 et au
 * moins une période. Sinon, l'écran dit honnêtement qu'il
 * n'y en a pas, sans inventer.
 */
fun BatteryCmd.hasActiveCloudProgram(): Boolean =
    controlMode == 2 && calendarV2.isNotEmpty()
