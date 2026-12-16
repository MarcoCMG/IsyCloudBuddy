package fr.sos82.isycloudbuddy.domain

import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

/**
 * Module Borne dédié (v0.3.13) : état lisible et statistiques
 * de charge. Les énergies du jour/mois/année sont LUES dans le
 * cloud (`ev` du rapport, comme l'application officielle) ;
 * le coût d'une journée est une ESTIMATION libellée :
 * intégration de la courbe de puissance de charge lue dans le
 * cloud, découpée à chaque frontière tarifaire (double plage
 * HC, saisons été/hiver, Tempo), au prix en vigueur. La part
 * solaire éventuelle n'est pas déduite (le cloud ne ventile
 * pas l'origine de l'énergie de charge) : l'écran le dit.
 */

/** État borne en un libellé honnête, depuis les valeurs lues. */
fun evseStateLabel(
    started: Boolean?,
    chargingPowerW: Double?,
    onlineState: Int?,
): String = when {
    onlineState == 0 -> "Hors ligne"
    (chargingPowerW ?: 0.0) > 5.0 -> "Charge en cours"
    started == true -> "Démarrée, sans charge"
    started == false -> "Arrêtée"
    else -> "État non remonté"
}

/** Libellé du mode de contrôle borne (0/1/2). */
fun evseControlModeLabel(controlMode: Int?): String = when (controlMode) {
    0 -> "Intelligent"
    1 -> "Manuel"
    2 -> "Hybride"
    else -> "—"
}

/** Résultat d'intégration d'une courbe de charge. */
data class EvChargeIntegration(
    /** Énergie intégrée de la courbe, kWh (contrôle, pas un relevé). */
    val energyKwh: Double = 0.0,
    /** Coût estimé € ; null si un poste Tempo est inconnu. */
    val costEur: Double? = 0.0,
    /** Énergie par poste tarifaire (« HP », « HC », …), kWh. */
    val kwhByPost: Map<String, Double> = emptyMap(),
    /** Durée couverte par les points, ms (trous exclus). */
    val coveredMs: Long = 0L,
)

/**
 * Intègre la puissance de charge (points horodatés, W ≥ 0) par
 * trapèzes, découpée aux frontières tarifaires. Un trou de
 * plus de [maxGapMs] entre deux points n'est pas intégré :
 * la couverture baisse, rien n'est inventé.
 */
fun integrateEvCharge(
    points: List<Pair<Long, Double>>,
    settings: TariffSettings,
    tempoColors: Map<java.time.LocalDate, TempoColor>,
    zone: ZoneId,
    maxGapMs: Long = 45 * 60_000L,
): EvChargeIntegration {
    val sorted = points
        .filter { it.second.isFinite() }
        .sortedBy { it.first }
    if (sorted.size < 2) return EvChargeIntegration()
    val byPost = linkedMapOf<String, Double>()
    var energyKwh = 0.0
    var cost = 0.0
    var unknownKwh = 0.0
    var coveredMs = 0L
    for (i in 0 until sorted.size - 1) {
        val (atA, powerA) = sorted[i]
        val (atB, powerB) = sorted[i + 1]
        val dtMs = atB - atA
        if (dtMs <= 0 || dtMs > maxGapMs) continue
        val meanW = (max(0.0, powerA) + max(0.0, powerB)) / 2.0
        var cursor = atA
        while (cursor < atB) {
            val boundary = nextTariffBoundaryMs(cursor, settings, zone)
            val segmentEnd = minOf(atB, boundary)
            if (segmentEnd <= cursor) break
            val segKwh = meanW * (segmentEnd - cursor) / 3_600_000.0 / 1000.0
            val price = priceAt(
                settings, Instant.ofEpochMilli(cursor), zone, tempoColors,
            )
            energyKwh += segKwh
            byPost[price.label] = (byPost[price.label] ?: 0.0) + segKwh
            if (price.priceEurKwh != null) {
                cost += segKwh * price.priceEurKwh
            } else {
                unknownKwh += segKwh
            }
            coveredMs += segmentEnd - cursor
            cursor = segmentEnd
        }
    }
    return EvChargeIntegration(
        energyKwh = energyKwh,
        costEur = if (unknownKwh > 0.0005) null else cost,
        kwhByPost = byPost,
        coveredMs = coveredMs,
    )
}
