package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max

/**
 * Navigation dans les jours passés (v0.3.11).
 *
 * État des sources, dit honnêtement dans l'app :
 * - l'historique local des relevés (HistorySample) commence à
 *   l'installation et couvre jusqu'à 40 jours ; les échantillons
 *   par source PV (PvSample) couvrent 7 jours. Avant l'installation
 *   ou sans relevé, il n'y a rien à montrer : état vide explicite,
 *   jamais de valeur inventée ni le jour courant déguisé en passé.
 * - le cloud Isypower donne aussi les périodes passées
 *   (v0.3.12, voir CloudHistory.kt) : ce calcul local devient
 *   un contrôle secondaire quand un compte est connecté.
 * - un Shelly local expose son historique interne (EMData/EM1Data
 *   GetData) : l'import/export d'un jour passé y est LU chez
 *   l'appareil, y compris avant l'installation de l'app, dans la
 *   limite de sa mémoire interne.
 * Les énergies d'un jour passé issues des relevés locaux sont
 * calculées par intégration (trapèzes, trous > 20 min exclus) et
 * libellées comme telles, avec la couverture.
 */

/** Bornes de navigation : plus ancien jour avec données → aujourd'hui. */
fun clampSelectedDate(
    selected: LocalDate,
    earliestWithData: LocalDate?,
    today: LocalDate,
): LocalDate {
    if (selected.isAfter(today)) return today
    if (earliestWithData != null && selected.isBefore(earliestWithData)) {
        return earliestWithData
    }
    return selected
}

/** Plus ancien jour présent dans les historiques locaux, ou null. */
fun earliestHistoryDate(
    history: List<HistorySample>,
    pvSamples: List<PvSample>,
    zone: ZoneId,
): LocalDate? {
    val firstMs = listOfNotNull(
        history.minOfOrNull { it.atMs },
        pvSamples.minOfOrNull { it.atMs },
    ).minOrNull() ?: return null
    return java.time.Instant.ofEpochMilli(firstMs).atZone(zone).toLocalDate()
}

/** Énergies d'un jour passé, calculées depuis les relevés locaux. */
data class PastDayEnergies(
    val date: LocalDate,
    val sampleCount: Int,
    /** Couverture de la journée par les relevés intégrés (0..1). */
    val coverage: Double,
    val productionKwh: Double?,
    val consumptionKwh: Double?,
    val gridImportKwh: Double?,
    val gridExportKwh: Double?,
    val batteryChargeKwh: Double?,
    val batteryDischargeKwh: Double?,
    val evKwh: Double?,
    /** Coûts découpés par poste tarifaire (intégration locale). */
    val breakdown: TariffBreakdown?,
) {
    val hasData: Boolean get() = sampleCount >= 2
}

/**
 * Intègre les relevés locaux d'un jour. Null par champ si la
 * grandeur n'a jamais été relevée ce jour-là. Un jour sans relevé
 * donne sampleCount 0/1 et tous les champs null : l'UI affiche
 * l'état vide honnête.
 */
fun pastDayEnergies(
    history: List<HistorySample>,
    stationId: Long?,
    date: LocalDate,
    settings: TariffSettings,
    zone: ZoneId,
    tempoColors: Map<LocalDate, TempoColor>,
): PastDayEnergies {
    val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = date.plusDays(1).atStartOfDay(zone)
        .toInstant().toEpochMilli()
    val samples = history
        .filter {
            it.atMs in dayStartMs until dayEndMs &&
                (stationId == null || it.stationId == stationId)
        }
        .sortedBy { it.atMs }
    if (samples.size < 2) {
        return PastDayEnergies(
            date = date,
            sampleCount = samples.size,
            coverage = 0.0,
            productionKwh = null,
            consumptionKwh = null,
            gridImportKwh = null,
            gridExportKwh = null,
            batteryChargeKwh = null,
            batteryDischargeKwh = null,
            evKwh = null,
            breakdown = null,
        )
    }
    val breakdown = integrateSamples(
        samples, settings, tempoColors, zone, dayStartMs, dayEndMs,
    )
    fun integrate(select: (HistorySample) -> Double?): Double? {
        var kwh = 0.0
        var any = false
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            val dtMs = b.atMs - a.atMs
            if (dtMs <= 0 || dtMs > 20 * 60_000L) continue
            val va = select(a) ?: continue
            val vb = select(b) ?: continue
            kwh += (va + vb) / 2.0 * (dtMs / 3_600_000.0) / 1000.0
            any = true
        }
        return if (any) max(0.0, kwh) else null
    }
    return PastDayEnergies(
        date = date,
        sampleCount = samples.size,
        coverage = breakdown.coverage,
        productionKwh = breakdown.productionKwh,
        consumptionKwh = integrate { it.consumptionW },
        gridImportKwh = breakdown.importKwh,
        gridExportKwh = breakdown.exportKwh,
        batteryChargeKwh = integrate { s ->
            s.batteryPowerW?.let { max(0.0, it) }
        },
        batteryDischargeKwh = integrate { s ->
            s.batteryPowerW?.let { max(0.0, -it) }
        },
        evKwh = integrate { it.evPowerW },
        breakdown = breakdown,
    )
}
