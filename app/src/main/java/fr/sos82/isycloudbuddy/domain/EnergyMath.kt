package fr.sos82.isycloudbuddy.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Bilan de puissance et allocation des flux pour la scène Hero.
 *
 * Conventions (voir Models.kt) : réseau signé positif = import,
 * batterie signée positive = charge AC, borne additive hors consommation
 * maison. Deux circuits distincts (capture réelle du 2026-12-12) :
 * - circuit AC : consommation maison = PV toit + réseau − batterie AC − borne ;
 * - circuit DC : les panneaux Titan (`battery_pv_power`) chargent les
 *   batteries en DC, hors bilan AC. Production totale = toit + sol reste
 *   vraie comme production, mais le sol n'est pas une source AC.
 *
 * L'allocation ci-dessous ne sert qu'à dessiner les flèches : le cloud ne
 * fournit pas la décomposition des flux, elle est donc dérivée de façon
 * déterministe et documentée, sans jamais dépasser les puissances mesurées.
 * Preuve capture 11:02 : toit 45 W = maison 14 W + export 31 W, batterie
 * AC 0 W, sol 221 W. Le sol charge donc les Titan en DC sans apparaître
 * dans `battery_power` (côté AC). Les champs détail batterie amont
 * confirment la distinction : `chargeData.power2` = charge depuis PV,
 * `data.pvPower` = solaire direct, `data.solarPower` = surplus solaire,
 * distincts de `batteryPower`.
 * Ordre d'allocation :
 * 1. PV sol → Batterie (charge DC, toujours, hors bilan AC). Un éventuel
 *    surplus ressort côté AC comme décharge batterie (`battery_power`
 *    négatif), jamais comme un flux sol → Maison direct.
 * 2. PV toit → Maison, puis charge AC restante, puis export restant.
 * 3. Batterie (décharge AC) → Maison, puis Batterie → Réseau.
 * 4. Réseau → Maison, puis Réseau → Batterie (charge AC).
 * Exemple démo : toit 2 400 + sol 800 = 3 200 ; sol→batterie 800 (DC),
 * toit→maison 1 450 (maison 750 + borne 700), toit→batterie 400 (AC),
 * toit→réseau 550. Charge batterie totale 800 DC + 400 AC = 1 200 ✓,
 * bilan AC : 2 400 − 550 − 400 − 700 = 750 ✓.
 * La borne de recharge (`ev_power`) est additive : l'allocation vise les
 * charges totales (maison + borne), le nœud Maison servant de point de
 * distribution vers la borne. Elle n'est jamais comptée deux fois.
 * Repli robuste : si une puissance mesurée est non nulle mais que
 * l'allocation ne lui donne aucun flux (signes inattendus, donnée
 * partielle), on dessine le flux direct évident plutôt que rien.
 */
object EnergyMath {

    data class Flows(
        /** PV toit (micro-onduleurs) → Maison. */
        val pvToHouseW: Double = 0.0,
        /** PV toit → Batterie. */
        val pvToBatteryW: Double = 0.0,
        /** PV toit → Réseau (export). */
        val pvToGridW: Double = 0.0,
        /** PV sol (panneaux Titan, `battery_pv_power`) → Batterie. */
        val groundToBatteryW: Double = 0.0,
        /** Toujours 0 depuis v0.2.3 : le sol ne va jamais directement
         *  en AC ; un surplus ressort en décharge batterie AC. */
        val groundToHouseW: Double = 0.0,
        /** PV sol → Réseau (export). */
        val groundToGridW: Double = 0.0,
        val batteryToHouseW: Double = 0.0,
        val batteryToGridW: Double = 0.0,
        val gridToHouseW: Double = 0.0,
        val gridToBatteryW: Double = 0.0,
        /** Flux vers la borne, additif hors consommation maison. */
        val houseToEvW: Double = 0.0,
    ) {
        val totalPvAllocatedW: Double
            get() = pvToHouseW + pvToBatteryW + pvToGridW +
                groundToBatteryW + groundToHouseW + groundToGridW
    }

    /** Consommation maison recalculée depuis le bilan AC (borne déduite) :
     *  PV toit uniquement, le PV sol charge les Titan en DC hors AC. */
    fun balanceConsumptionW(live: LivePower): Double? {
        val pv = live.acPvPowerW ?: return null
        val grid = live.gridPowerW ?: return null
        val battery = live.batteryPowerW ?: return null
        val ev = live.evPowerW ?: 0.0
        return pv + grid - battery - ev
    }

    fun flows(live: LivePower): Flows {
        // AC = toit + sol AC + autre AC ; DC = Titan quel que soit
        // l'emplacement déclaré (v0.3.4).
        val roof = max(0.0, live.acPvPowerW ?: 0.0)
        val ground = max(0.0, live.dcPvPowerW ?: 0.0)
        // Charges totales = maison + borne (borne additive).
        val consumption = max(0.0, houseDisplayW(live) ?: 0.0) +
            max(0.0, live.evPowerW ?: 0.0)
        val grid = live.gridPowerW ?: 0.0
        val battery = live.batteryPowerW ?: 0.0
        val import = max(0.0, grid)
        val export = max(0.0, -grid)
        val charge = max(0.0, battery)
        val discharge = max(0.0, -battery)

        // 1. PV sol (Titan) : charge DC des batteries, hors bilan AC.
        val groundToBattery = ground
        val groundToHouse = 0.0
        val groundToGrid = 0.0

        // 2. PV toit (AC) : maison, puis charge AC, puis export.
        var pvToHouse = min(roof, consumption)
        var pvToBattery = min(roof - pvToHouse, charge)
        var pvToGrid = min(roof - pvToHouse - pvToBattery, export)

        // 3. Batterie en décharge AC → Maison restante, puis Réseau.
        //    (Un surplus des panneaux Titan ressort ici, côté AC.)
        val consumptionAfterPv = max(0.0, consumption - pvToHouse)
        var batteryToHouse = min(discharge, consumptionAfterPv)
        var batteryToGrid = min(
            max(0.0, discharge - batteryToHouse),
            max(0.0, export - pvToGrid),
        )

        // 4. Réseau en import → Maison restante, puis charge AC restante.
        var gridToHouse = min(import, consumptionAfterPv - batteryToHouse)
        var gridToBattery = min(
            max(0.0, import - gridToHouse),
            max(0.0, charge - pvToBattery),
        )

        var ev = live.evPowerW?.let { min(max(0.0, it), consumption) } ?: 0.0

        // Repli robuste : une puissance mesurée non nulle ne doit jamais
        // rester sans aucun flux dessiné (signes inattendus, donnée
        // partielle). On trace alors le flux direct évident.
        if (roof > 1.0 && pvToHouse + pvToBattery + pvToGrid <= 1.0) pvToHouse = roof
        if (discharge > 1.0 && batteryToHouse + batteryToGrid <= 1.0) {
            batteryToHouse = discharge
        }
        if (import > 1.0 && gridToHouse + gridToBattery <= 1.0) gridToHouse = import
        if (charge > 1.0 && pvToBattery + gridToBattery <= 1.0) {
            if (roof > 1.0) pvToBattery = charge else gridToBattery = charge
        }
        if (export > 1.0 && pvToGrid + batteryToGrid <= 1.0) {
            if (roof > 1.0) pvToGrid = export else batteryToGrid = export
        }
        val evMeasured = max(0.0, live.evPowerW ?: 0.0)
        if (evMeasured > 1.0 && ev <= 1.0) ev = evMeasured

        return Flows(
            pvToHouseW = pvToHouse,
            pvToBatteryW = pvToBattery,
            pvToGridW = pvToGrid,
            groundToBatteryW = groundToBattery,
            groundToHouseW = groundToHouse,
            groundToGridW = groundToGrid,
            batteryToHouseW = batteryToHouse,
            batteryToGridW = batteryToGrid,
            gridToHouseW = gridToHouse,
            gridToBatteryW = gridToBattery,
            houseToEvW = ev,
        )
    }

    /** Libellé réseau explicite selon le signe cloud (positif = import). */
    fun gridLabel(gridPowerW: Double?): String = when {
        gridPowerW == null -> "Réseau"
        gridPowerW > 5.0 -> "Réseau · import"
        gridPowerW < -5.0 -> "Réseau · export"
        else -> "Réseau · équilibré"
    }

    /** Libellé batterie explicite selon le signe cloud (positif = charge). */
    fun batteryLabel(batteryPowerW: Double?): String = when {
        batteryPowerW == null -> "Batterie"
        batteryPowerW > 5.0 -> "Batterie · charge"
        batteryPowerW < -5.0 -> "Batterie · décharge"
        else -> "Batterie · veille"
    }

    /** Affichage batterie tenant compte de la charge DC par les panneaux
     *  Titan : `battery_power` ne voit que le côté AC, donc « veille 0 W »
     *  serait trompeur quand les panneaux au sol chargent (capture :
     *  221 W DC, batterie AC 0 W). */
    data class BatteryDisplay(
        val label: String,
        val powerW: Double?,
        val detail: String? = null,
    )

    fun batteryDisplay(live: LivePower): BatteryDisplay {
        val ac = live.batteryPowerW
        val ground = max(0.0, live.dcPvPowerW ?: 0.0)
        if (ac == null && live.dcPvPowerW == null) {
            return BatteryDisplay("Batterie", null)
        }
        val acValue = ac ?: 0.0
        return when {
            acValue > 5.0 -> BatteryDisplay(
                label = "Batterie · charge",
                powerW = acValue + ground,
                detail = if (ground > 5.0) {
                    "AC ${acValue.toInt()} W · panneaux ${ground.toInt()} W"
                } else null,
            )
            acValue < -5.0 -> BatteryDisplay(
                label = "Batterie · décharge",
                powerW = -acValue,
                detail = if (ground > 5.0) {
                    "panneaux sol ${ground.toInt()} W en charge DC"
                } else null,
            )
            ground > 5.0 -> BatteryDisplay(
                label = "Batterie · charge panneaux",
                powerW = ground,
            )
            else -> BatteryDisplay("Batterie · veille", 0.0)
        }
    }

    fun batteryLabel(live: LivePower): String = batteryDisplay(live).label

    /** Normalisation de la limite d'injection, reprise de number.py amont :
     * valeurs admises 0, 50, puis pas de 10 W, plafond 36 000 W. */
    fun normalizeInjectionLimitW(requestedW: Int, currentW: Int?): Int {
        if (requestedW <= 0) return 0
        if (requestedW < 50) {
            return if (currentW != null && currentW >= 50 && requestedW < currentW) 0 else 50
        }
        val snapped = (requestedW / 10.0).let { kotlin.math.round(it) * 10 }.toInt()
        return min(snapped, 36_000)
    }

    /** Plafond des puissances max batterie : 2 400 W par batterie en cluster. */
    fun batteryMaxPowerLimitW(clusterMode: Int?, batteryCount: Int): Int =
        if (clusterMode == 1000) 2400 * max(1, batteryCount) else 2400

    fun isNearZero(watts: Double?): Boolean = watts == null || abs(watts) <= 5.0

    /**
     * Contrôle du bilan d'une période (v0.3.6, capture du
     * 2026-12-12 : production jour 37,7 kWh, autoconsommation
     * cloud 116,5 %, bilan qui ne se recoupait pas). Les taux
     * affichés sont recalculés depuis les énergies affichées et
     * bornés 0–100 % ; les taux cloud bruts restent visibles en
     * Expert. Le résidu est chiffré et signalé s'il dépasse le
     * seuil, jamais masqué.
     */
    data class PeriodCheck(
        /** production + import + décharge − (maison + borne +
         *  export + charge), kWh. Null si une énergie manque. */
        val residualKwh: Double?,
        val coherent: Boolean,
        /** (production − export) / production, borné 0–100. */
        val selfConsumptionPercent: Double?,
        /** (charges − import) / charges, borné 0–100. */
        val coverPercent: Double?,
        /** Consommation depuis PV cloud si cohérente, sinon null
         *  (affichée « non disponible », jamais un 0 trompeur). */
        val consumptionFromPvKwh: Double?,
        val consumptionFromPvPercent: Double?,
    )

    /** Verdict d'affichage du résidu du bilan (v0.3.18). */
    enum class ResidualVerdict { COHERENT, EXPLAINED_DC, INCOHERENT }

    /**
     * Résidu positif compatible avec la charge DC des
     * panneaux Titan (incluse dans Production, non ventilée
     * par le cloud dans Charge batterie) : expliqué, pas
     * d'alerte « source fausse ». Compatible = panneaux
     * Titan DC présents et résidu au plus égal à la
     * production de la période (borne haute de la charge DC
     * possible), tolérance d'arrondis comprise. Résidu
     * négatif ou supérieur : incohérent, alerte conservée.
     * La valeur n'est jamais masquée.
     */
    fun residualVerdict(
        check: PeriodCheck,
        energy: PeriodEnergy,
        hasTitanDc: Boolean,
    ): ResidualVerdict {
        val residual = check.residualKwh
            ?: return ResidualVerdict.COHERENT
        if (check.coherent) return ResidualVerdict.COHERENT
        val production = energy.productionKwh ?: 0.0
        val tolerance = max(0.3, 0.10 * production)
        return if (hasTitanDc && residual > 0 &&
            residual <= production + tolerance
        ) {
            ResidualVerdict.EXPLAINED_DC
        } else {
            ResidualVerdict.INCOHERENT
        }
    }

    fun periodCheck(energy: PeriodEnergy): PeriodCheck {
        val prod = energy.productionKwh
        val cons = energy.consumptionKwh
        val ev = energy.evKwh ?: 0.0
        val imp = energy.gridImportKwh
        val exp = energy.gridExportKwh
        val charge = energy.batteryChargeKwh
        val discharge = energy.batteryDischargeKwh
        val residual = if (prod != null && cons != null && imp != null &&
            exp != null && charge != null && discharge != null
        ) {
            (prod + imp + discharge) - (cons + ev + exp + charge)
        } else {
            null
        }
        val charges = (cons ?: 0.0) + ev
        val threshold = max(0.3, 0.10 * max(charges, prod ?: 0.0))
        val self = if (prod != null && prod > 0.005 && exp != null) {
            ((prod - exp) / prod * 100.0).coerceIn(0.0, 100.0)
        } else {
            null
        }
        val cover = if (charges > 0.005 && imp != null) {
            ((charges - imp) / charges * 100.0).coerceIn(0.0, 100.0)
        } else {
            null
        }
        // Consommation directe depuis PV : cohérente si entre 0 et
        // la consommation, et pas nulle alors qu'une production
        // significative n'est ni exportée ni chargée en batterie.
        val fromPvRaw = energy.consumptionFromPvKwh
        val unexplainedPv = if (prod != null && exp != null &&
            charge != null
        ) {
            prod - exp - charge
        } else {
            null
        }
        val fromPv = when {
            fromPvRaw == null || cons == null -> null
            fromPvRaw < -0.001 || fromPvRaw > cons + 0.05 -> null
            fromPvRaw <= 0.005 && unexplainedPv != null &&
                unexplainedPv > 0.2 -> null
            else -> fromPvRaw.coerceAtLeast(0.0)
        }
        return PeriodCheck(
            residualKwh = residual,
            coherent = residual == null || abs(residual) <= threshold,
            selfConsumptionPercent = self,
            coverPercent = cover,
            consumptionFromPvKwh = fromPv,
            consumptionFromPvPercent = if (fromPv != null &&
                charges > 0.005
            ) {
                (fromPv / charges * 100.0).coerceIn(0.0, 100.0)
            } else {
                null
            },
        )
    }
}
