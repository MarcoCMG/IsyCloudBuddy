package fr.sos82.isycloudbuddy.domain

/**
 * PV sol (panneaux branchés sur les batteries Titan) — v0.3.4.
 *
 * Deux mesures existent dans le cloud Isypower :
 * - l'agrégat station `battery_pv_power` (station_info), seul utilisé
 *   jusqu'à la v0.3.3 ;
 * - le détail par appareil : `pvData[] {sn, pv, pvPower}` de
 *   l'endpoint component, déjà lu et affiché par chaîne. Chaque
 *   batterie Titan y porte ses propres chaînes PV ; le
 *   micro-onduleur toit (type `vm`) y porte les siennes, à ne pas
 *   mélanger.
 *
 * Retour utilisateur du 2026-12-12 : avec 2 Titan, la production
 * totale semblait oublier la 2e Titan. L'agrégat station ne couvre
 * donc pas de façon fiable toutes les batteries (périmètre non
 * documenté dans l'amont, qui expose le champ tel quel).
 *
 * Règle anti-double-comptage (une seule source fait foi, jamais
 * l'addition des deux) :
 * - détail complet (chaque batterie a ses chaînes PV) : PV sol =
 *   somme des chaînes de toutes les batteries ;
 * - détail partiel (une batterie sans chaînes remontées) : la plus
 *   grande des deux mesures fait foi, pour ne perdre aucune Titan
 *   dans un sens comme dans l'autre ;
 * - aucun détail : agrégat station, comme avant.
 * L'agrégat brut reste dans `batteryPvStationW`, affiché en mode
 * Expert avec l'écart, en contrôle.
 */

/** Production panneaux d'une batterie : somme de ses chaînes PV. */
val Device.groundPvW: Double?
    get() = if (!isBattery || pvStrings.isEmpty()) null
    else pvStrings.sumOf { it.powerW ?: 0.0 }

/** Résultat de la résolution du PV sol, pour affichage et tests. */
data class GroundPvResolution(
    /** PV sol retenu (W), null si aucune mesure. */
    val groundW: Double?,
    /** Somme du détail par Titan (W), null si aucun détail. */
    val detailW: Double?,
    /** Agrégat station brut `battery_pv_power` (W). */
    val stationW: Double?,
    /** true si chaque batterie a remonté ses chaînes PV. */
    val detailComplete: Boolean,
) {
    /** Écart détail − station (W), null si l'un des deux manque. */
    val discrepancyW: Double?
        get() = if (detailW == null || stationW == null) null
        else detailW - stationW
}

fun resolveGroundPv(stationW: Double?, devices: List<Device>): GroundPvResolution {
    val batteries = devices.filter { it.isBattery }
    val details = batteries.mapNotNull { it.groundPvW }
    val detailW = if (details.isEmpty()) null else details.sum()
    val complete = batteries.isNotEmpty() && details.size == batteries.size
    val groundW = when {
        detailW == null -> stationW
        complete -> detailW
        stationW == null -> detailW
        else -> maxOf(detailW, stationW)
    }
    return GroundPvResolution(groundW, detailW, stationW, complete)
}

/**
 * Applique la résolution à un instantané lu de la station : le PV
 * sol devient la somme par Titan quand le détail le permet, et
 * l'agrégat brut est conservé en contrôle. Tout le reste (Hero,
 * bilan, courbes, widget, historique) lit `batteryPvPowerW` et
 * bénéficie donc de la correction sans autre changement.
 */
fun LivePower.withResolvedGroundPv(devices: List<Device>): LivePower {
    val stationW = batteryPvStationW ?: batteryPvPowerW
    val resolution = resolveGroundPv(stationW, devices)
    // Ventilation du DC Titan par emplacement déclaré (v0.3.4) :
    // Sol -> batteryPvPowerW, Toit -> pvDcRoofW, Autre -> pvOtherDcW
    // + détail par libellé. Le total DC reste resolution.groundW.
    val batteries = devices.filter { it.isBattery }
    var groundDc = 0.0
    var roofDc = 0.0
    var otherDc = 0.0
    val otherByLabel = mutableMapOf<String, Double>()
    var anyDetail = false
    batteries.forEach { device ->
        val watts = device.groundPvW ?: return@forEach
        anyDetail = true
        when (device.placement) {
            PvPlacement.GROUND -> groundDc += watts
            PvPlacement.ROOF -> roofDc += watts
            PvPlacement.OTHER -> {
                otherDc += watts
                val label = device.placementDisplay
                otherByLabel[label] = (otherByLabel[label] ?: 0.0) + watts
            }
        }
    }
    val totalDc = resolution.groundW
    if (!anyDetail) {
        // Aucun détail : l'agrégat station suit l'emplacement commun
        // des Titan si elles en partagent un, sinon le Sol historique.
        val placements = batteries.map { it.placement }.distinct()
        return when {
            totalDc == null -> copy(
                batteryPvPowerW = null, batteryPvStationW = stationW,
                pvDcRoofW = null, pvOtherDcW = null,
                pvOtherByLabelW = emptyMap(),
            )
            placements == listOf(PvPlacement.ROOF) -> copy(
                batteryPvPowerW = null, batteryPvStationW = stationW,
                pvDcRoofW = totalDc, pvOtherDcW = null,
                pvOtherByLabelW = emptyMap(),
            )
            placements == listOf(PvPlacement.OTHER) -> {
                val label = batteries.first().placementDisplay
                copy(
                    batteryPvPowerW = null, batteryPvStationW = stationW,
                    pvDcRoofW = null, pvOtherDcW = totalDc,
                    pvOtherByLabelW = mapOf(label to totalDc),
                )
            }
            else -> copy(
                batteryPvPowerW = totalDc, batteryPvStationW = stationW,
                pvDcRoofW = null, pvOtherDcW = null,
                pvOtherByLabelW = emptyMap(),
            )
        }
    }
    // Détail partiel et agrégat plus grand : l'excédent (Titan sans
    // détail) est rattaché au Sol, jamais perdu ni doublé.
    val detailTotal = groundDc + roofDc + otherDc
    if (totalDc != null && totalDc > detailTotal) {
        groundDc += totalDc - detailTotal
    }
    return copy(
        batteryPvPowerW = groundDc.takeIf {
            batteries.any { it.placement == PvPlacement.GROUND }
        },
        batteryPvStationW = stationW,
        pvDcRoofW = roofDc.takeIf { it > 0.0 },
        pvOtherDcW = otherDc.takeIf { it > 0.0 },
        pvOtherByLabelW = otherByLabel,
    )
}
