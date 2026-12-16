package fr.sos82.isycloudbuddy.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Échelles des graphiques (v0.3.12) : graduations rondes
 * automatiques en kW (pas de 0,1 / 0,25 / 0,5 / 1 / 2 / 5 kW
 * selon l'amplitude des séries visibles), valeurs négatives
 * batterie/réseau incluses, ligne zéro toujours dans l'axe
 * quand une série descend sous zéro. Jamais tronqué sans le
 * dire : les bornes couvrent toutes les valeurs visibles.
 */
data class PowerAxis(
    val minW: Double,
    val maxW: Double,
    val stepW: Double,
    /** Graduations de bas en haut, bornes incluses. */
    val ticksW: List<Double>,
) {
    /** Libellé d'axe en kW, virgule française, unité écrite. */
    fun labelW(watts: Double): String {
        val kw = watts / 1000.0
        return when {
            watts == 0.0 -> "0 kW"
            abs(kw) < 1.0 && stepW < 250.0 ->
                String.format(Locale.FRANCE, "%.2f kW", kw)
                    .trimEnd('0').trimEnd(',')
            else -> String.format(Locale.FRANCE, "%.1f kW", kw)
                .replace(",0 kW", " kW")
        }
    }
}

private val STEP_CANDIDATES_W = listOf(
    100.0, 250.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0,
)

/**
 * Axe puissance couvrant [minW, maxW] des séries visibles,
 * 4 à 6 graduations environ. Zéro inclus dès qu'une valeur est
 * négative ; axe positif seul si tout est ≥ 0 (production).
 */
fun powerAxis(minW: Double, maxW: Double): PowerAxis {
    val lo = minOf(minW, 0.0).takeIf { minW < 0 } ?: 0.0
    val hi = maxOf(maxW, 0.0)
    val span = (hi - lo).takeIf { it > 0 } ?: 1000.0
    val step = STEP_CANDIDATES_W.firstOrNull { span / it <= 5.0 }
        ?: STEP_CANDIDATES_W.last()
    val axisMin = floor(lo / step) * step
    var axisMax = ceil(hi / step) * step
    if (axisMax <= axisMin) axisMax = axisMin + step
    val ticks = mutableListOf<Double>()
    var tick = axisMin
    while (tick <= axisMax + 0.001) {
        ticks += tick
        tick += step
    }
    return PowerAxis(axisMin, axisMax, step, ticks)
}

/** Heures de l'axe horizontal d'une journée, lisibles. */
val DAY_HOUR_TICKS: List<Pair<Int, String>> = listOf(
    0 to "00:00",
    6 to "06:00",
    12 to "12:00",
    18 to "18:00",
    24 to "23:59",
)

/** Graduations SOC de l'axe droit, en %. */
val SOC_TICKS_PERCENT: List<Double> =
    listOf(0.0, 25.0, 50.0, 75.0, 100.0)
