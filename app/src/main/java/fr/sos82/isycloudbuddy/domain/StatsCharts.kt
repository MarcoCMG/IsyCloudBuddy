package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import kotlin.math.abs

/**
 * Graphiques de statistiques (v0.3.17, retour terrain : « il
 * manque des graphiques de stats et des camemberts »).
 *
 * Fonctions pures, données déjà lues uniquement : rien n'est
 * inventé, un appareil absent ne produit aucune part, un jour
 * sans donnée reste absent (jamais un zéro fabriqué). Chaque
 * graphique porte son recoupement : somme des parts vs total,
 * somme des barres vs total affiché.
 */

/** Une part de camembert (anneau), énergie en kWh. */
data class ChartSlice(
    val key: String,
    val label: String,
    val kwh: Double,
)

/** Répartition prête à dessiner, avec son recoupement. */
data class ChartSplit(
    val slices: List<ChartSlice>,
    /** Somme des parts (kWh). */
    val sumKwh: Double,
    /** Total lu auquel la somme se recoupe, si connu. */
    val totalKwh: Double?,
) {
    /** Écart somme − total, null si total inconnu. */
    val gapKwh: Double?
        get() = totalKwh?.let { sumKwh - it }

    /** Cohérent aux arrondis près (0,05 kWh ou 2 %). */
    val coherent: Boolean
        get() {
            val gap = gapKwh ?: return true
            return abs(gap) <= maxOf(0.05, 0.02 * abs(totalKwh ?: 0.0))
        }

    /** Part en % de la somme des parts (les parts font 100 %). */
    fun percentOf(slice: ChartSlice): Double =
        if (sumKwh > 0.0) slice.kwh / sumKwh * 100.0 else 0.0
}

private fun splitOf(
    parts: List<ChartSlice?>,
    totalKwh: Double?,
): ChartSplit? {
    // Une composante présente dans l'installation mais non lue
    // (null) interdit le camembert : on ne dessine pas une
    // répartition incomplète présentée comme complète.
    if (parts.any { it == null }) return null
    val slices = parts.filterNotNull()
        .filter { it.kwh > 0.0005 }
    if (slices.isEmpty()) return null
    val sum = slices.sumOf { it.kwh }
    if (sum <= 0.0005) return null
    val split = ChartSplit(slices, sum, totalKwh)
    // Total connu mais somme incohérente : pas de camembert,
    // les lignes chiffrées et leur écart restent affichés.
    if (totalKwh != null && !split.coherent) return null
    return split
}

/**
 * Répartition de la production : vers la maison, la batterie,
 * la borne, le réseau. [hasBattery]/[hasEvse] = présence dans
 * l'installation ; absent = aucune part, aucune mention.
 */
fun productionSplit(
    energy: PeriodEnergy,
    hasBattery: Boolean,
    hasEvse: Boolean,
): ChartSplit? = splitOf(
    listOf(
        energy.consumptionFromPvKwh?.let {
            ChartSlice("maison", "Vers la maison", it)
        },
        if (hasBattery) {
            energy.batteryChargeKwh?.let {
                ChartSlice("batterie", "Vers la batterie", it)
            }
        } else {
            ChartSlice("batterie-absente", "", 0.0)
        },
        if (hasEvse) {
            energy.evKwh?.let {
                ChartSlice("borne", "Vers la borne", it)
            }
        } else {
            ChartSlice("borne-absente", "", 0.0)
        },
        energy.gridExportKwh?.let {
            ChartSlice("reseau", "Vers le réseau", it)
        },
    ),
    energy.productionKwh,
)

/**
 * Répartition de la consommation maison : depuis la
 * production, la batterie, le réseau.
 */
fun consumptionSplit(
    energy: PeriodEnergy,
    hasBattery: Boolean,
): ChartSplit? = splitOf(
    listOf(
        energy.consumptionFromPvKwh?.let {
            ChartSlice("production", "Depuis la production", it)
        },
        if (hasBattery) {
            energy.batteryDischargeKwh?.let {
                ChartSlice("batterie", "Depuis la batterie", it)
            }
        } else {
            ChartSlice("batterie-absente", "", 0.0)
        },
        energy.gridImportKwh?.let {
            ChartSlice("reseau", "Depuis le réseau", it)
        },
    ),
    energy.consumptionKwh,
)

/** Une barre horizontale (production par source du jour). */
data class ChartBar(
    val label: String,
    val kwh: Double,
)

/**
 * Barres de production du jour par source/ensemble, depuis le
 * détail déjà recoupé du bilan (sources incluses seulement).
 * Somme = total affiché ; source sans énergie du jour lue =
 * pas de barre (jamais zéro inventé).
 */
fun productionSourceBars(energy: PeriodEnergy): List<ChartBar> =
    energy.productionDetail
        .filter { it.included && it.kwh != null }
        .map { ChartBar(it.label, it.kwh!!) }
        .filter { it.kwh > 0.0005 }

/** Un jour des barres 7 jours ; null = pas de donnée ce jour. */
data class DayBars(
    val date: LocalDate,
    val productionKwh: Double?,
    val consumptionKwh: Double?,
    /** Origine lisible : « cloud », « relevés locaux », etc. */
    val sourceLabel: String?,
) {
    val hasData: Boolean
        get() = productionKwh != null || consumptionKwh != null
}

/**
 * Assemble les 7 derniers jours (aujourd'hui inclus, ordre
 * chronologique) depuis les jours connus : rapports cloud
 * datés déjà en cache et/ou intégrations locales. Un jour
 * absent de [known] reste sans donnée, libellé comme tel.
 */
fun lastSevenDays(
    today: LocalDate,
    known: Map<LocalDate, DayBars>,
): List<DayBars> = (6 downTo 0).map { back ->
    val date = today.minusDays(back.toLong())
    known[date] ?: DayBars(date, null, null, null)
}
