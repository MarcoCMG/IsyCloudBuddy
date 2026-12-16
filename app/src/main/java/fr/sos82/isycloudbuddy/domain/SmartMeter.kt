package fr.sos82.isycloudbuddy.domain

/**
 * Smart Meter Isypower mono/triphasé (v0.3.48).
 *
 * Le compteur a trois sondes A/B/C (canaux cloud ct1/ct2/ct3,
 * CT1/CT2/CT3 du compteur). En triphasé, ce sont les phases
 * L1/L2/L3 de l'arrivée. En monophasé, la sonde A est sur la
 * phase Linky (comptage réseau) et les sondes B/C servent à
 * remonter des puissances de production (ou restent non
 * utilisées). L'amont ne liste d'ailleurs ct2/ct3 que pour un
 * compteur configuré en monophasé.
 *
 * Défaut prudent : non réglé = comportement historique
 * (réseau = somme des pinces ct* lues), rien ne change tant
 * que l'utilisateur n'a pas choisi. Une fois réglé :
 * - mono : réseau = sonde A seule, jamais B/C additionnées
 *   au réseau ; B/C production = séries nommées, jamais
 *   additionnées au total PV (anti-double-comptage : cette
 *   production peut déjà être vue par une source PV) ;
 * - tri : réseau = somme L1+L2+L3, détail par phase.
 */
enum class IsyMeterWiring(val label: String) {
    UNSET("Non réglé"),
    MONO("Monophasé"),
    TRI("Triphasé"),
}

enum class ProbeRole(val label: String) {
    PRODUCTION("Production"),
    UNUSED("Non utilisée"),
}

data class IsySmartMeterSettings(
    val wiring: IsyMeterWiring = IsyMeterWiring.UNSET,
    /** Rôle sonde B en mono (défaut production, montage usuel). */
    val roleB: ProbeRole = ProbeRole.PRODUCTION,
    val roleC: ProbeRole = ProbeRole.PRODUCTION,
) {
    val isSet: Boolean get() = wiring != IsyMeterWiring.UNSET

    fun roleOf(probeIndex: Int): ProbeRole = when (probeIndex) {
        1 -> roleB
        2 -> roleC
        else -> ProbeRole.UNUSED
    }
}

fun encodeSmartMeterSettings(s: IsySmartMeterSettings): String =
    listOf(s.wiring.name, s.roleB.name, s.roleC.name)
        .joinToString("|")

fun decodeSmartMeterSettings(text: String?): IsySmartMeterSettings {
    val parts = text?.split("|") ?: return IsySmartMeterSettings()
    fun <T : Enum<T>> pick(values: Array<T>, i: Int, fallback: T): T =
        values.firstOrNull { it.name == parts.getOrNull(i) } ?: fallback
    return IsySmartMeterSettings(
        wiring = pick(
            IsyMeterWiring.entries.toTypedArray(), 0,
            IsyMeterWiring.UNSET,
        ),
        roleB = pick(
            ProbeRole.entries.toTypedArray(), 1,
            ProbeRole.PRODUCTION,
        ),
        roleC = pick(
            ProbeRole.entries.toTypedArray(), 2,
            ProbeRole.PRODUCTION,
        ),
    )
}

/** Nom d'affichage d'un canal ct selon le réglage (diagnostic). */
fun smartMeterChannelLabel(
    channel: String,
    settings: IsySmartMeterSettings,
): String {
    val idx = channel.lowercase()
        .removePrefix("ct").toIntOrNull() ?: return channel
    if (idx !in 1..3) return channel
    val probe = listOf("A", "B", "C")[idx - 1]
    return when (settings.wiring) {
        IsyMeterWiring.UNSET -> channel
        IsyMeterWiring.TRI -> "Phase L$idx (sonde $probe)"
        IsyMeterWiring.MONO -> when {
            idx == 1 -> "Sonde A · Linky (réseau)"
            settings.roleOf(idx - 1) == ProbeRole.PRODUCTION ->
                "Sonde $probe · production"
            else -> "Sonde $probe · non utilisée"
        }
    }
}

/**
 * Réseau qui fait foi depuis les canaux ct d'un point.
 * [directGridW] : champ réseau direct de la ligne cloud.
 * Null si aucune source ne porte le réseau.
 */
fun smartMeterGridW(
    channelsW: Map<String, Double>,
    directGridW: Double?,
    settings: IsySmartMeterSettings,
): Double? {
    val ct = (1..3).map { channelsW["ct$it"] }
    return when (settings.wiring) {
        IsyMeterWiring.UNSET ->
            // Historique v0.3.47 : somme des pinces lues.
            if (ct.any { it != null }) {
                ct.sumOf { it ?: 0.0 }
            } else {
                directGridW
            }
        IsyMeterWiring.MONO ->
            // A seule ; à défaut de ct1 dans la courbe, le
            // champ direct (comptage Linky du cloud).
            ct[0] ?: directGridW
        IsyMeterWiring.TRI ->
            if (ct.any { it != null }) {
                ct.sumOf { it ?: 0.0 }
            } else {
                directGridW
            }
    }
}

/** Séries sondes à afficher pour un point, clé → valeur W. */
fun smartMeterProbeSeries(
    channelsW: Map<String, Double>,
    settings: IsySmartMeterSettings,
): Map<String, Double> = when (settings.wiring) {
    IsyMeterWiring.UNSET -> emptyMap()
    IsyMeterWiring.TRI -> (1..3).mapNotNull { i ->
        channelsW["ct$i"]?.let { "phaseL$i" to it }
    }.toMap()
    IsyMeterWiring.MONO -> listOf(2, 3).mapNotNull { i ->
        if (settings.roleOf(i - 1) != ProbeRole.PRODUCTION) {
            null
        } else {
            channelsW["ct$i"]?.let { "prodSonde${"BC"[i - 2]}" to it }
        }
    }.toMap()
}

/**
 * Énergie du jour d'une série de puissance signée, intégrée
 * par trapèzes (trous > 45 min ignorés, comme la courbe).
 * Retourne import (part positive) et export (part négative,
 * en valeur positive), en kWh. Calculé, à libeller comme tel.
 */
fun integrateSignedKwh(
    values: List<Pair<Long, Double>>,
): Pair<Double, Double> {
    val sorted = values.sortedBy { it.first }
    var importWh = 0.0
    var exportWh = 0.0
    for (i in 0 until sorted.size - 1) {
        val (t0, v0) = sorted[i]
        val (t1, v1) = sorted[i + 1]
        val dtH = (t1 - t0) / 3_600_000.0
        if (dtH <= 0.0 || dtH > 0.75) continue
        // Découpage au passage par zéro pour ne pas mélanger
        // import et export dans un même trapèze.
        val segments = if ((v0 > 0 && v1 < 0) || (v0 < 0 && v1 > 0)) {
            val frac = kotlin.math.abs(v0) /
                (kotlin.math.abs(v0) + kotlin.math.abs(v1))
            listOf(v0 to 0.0 to frac, 0.0 to v1 to (1.0 - frac))
                .map { (pair, f) -> Triple(pair.first, pair.second, f) }
        } else {
            listOf(Triple(v0, v1, 1.0))
        }
        for ((a, b, frac) in segments) {
            val wh = (a + b) / 2.0 * dtH * frac
            if (wh >= 0) importWh += wh else exportWh += -wh
        }
    }
    return importWh / 1000.0 to exportWh / 1000.0
}
