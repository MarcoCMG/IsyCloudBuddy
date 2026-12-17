package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable

/**
 * Modèles de domaine IsyCloudBuddy.
 *
 * Portage fidèle de l'intégration Home Assistant StefanPlizga/izypower_cloud
 * (MIT, v1.0.14-beta lue le 2026-12-12). Chaque champ indique sa source API
 * exacte ; aucune valeur n'est inventée : un champ absent de la réponse cloud
 * reste `null` et s'affiche « — ».
 *
 * CONVENTIONS DE SIGNE (vérifiées dans le code amont, piège n°1) :
 * - `gridPowerW` (`grid_power`, station_info) : positif = import réseau
 *   (soutirage), négatif = export (injection). Le README amont indique de
 *   garder le capteur « Puissance Réseau » inchangé dans le tableau Énergie
 *   de Home Assistant, dont la convention est positif = import. Cohérent
 *   avec les énergies du rapport : `meter_energy_p` = import,
 *   `meter_energy_n` = export, et avec la limite d'injection du compteur,
 *   envoyée en watts négatifs (`feedThreshold = -limite`).
 * - `batteryPowerW` (`battery_power`, station_info) : positif = charge,
 *   négatif = décharge. Le README amont indique d'utiliser « Puissance
 *   Batterie » en « mode inversé » dans Home Assistant, dont la convention
 *   native est positif = décharge : le signe cloud est donc l'inverse,
 *   positif = charge.
 * - `pvPowerW` (`power`) : production des micro-onduleurs (panneaux toit).
 *   `batteryPvPowerW` (`battery_pv_power`, « Puissance PV Batterie » amont) :
 *   production des panneaux branchés sur les batteries Titan (panneaux au
 *   sol), DISTINCTE de `power`. PV total instantané (production) =
 *   `power` + `battery_pv_power` (voir LivePower.totalPvPowerW). Mais le
 *   PV Titan charge les batteries en DC : capture réelle du 2026-12-12,
 *   toit 45 W = maison 14 W + export 31 W avec sol 221 W et batterie
 *   `battery_power` à 0 W. `battery_power` est donc le côté AC uniquement
 *   (charge/décharge AC), le sol est hors bilan AC ; un surplus Titan
 *   ressort côté AC en décharge. Énergies de période : production totale
 *   (toit + sol) en source et charge batterie (DC + AC) en usage, sans
 *   double comptage ; l'historique local garde le PV total pour la courbe
 *   de production, les coûts n'intègrent que réseau/consommation.
 *   `consumptionW`, `evPowerW` : puissances positives ou nulles, en watts.
 * - Borne de recharge (`ev_power`) : flux ADDITIF séparé, hors consommation
 *   maison. L'amont expose `consumption` et `ev_power` comme deux champs
 *   distincts sans formule de liaison ; la formule observée dans les
 *   libellés d'IsyWeb (« Production + réseau − batterie − borne ») confirme
 *   cette sémantique sur installation réelle. Bilan instantané :
 *   Bilan AC : consommation maison = PV toit + réseau(import+)
 *   − batterie AC(charge+) − borne.
 *   Exemple démo : 2 400 toit + (−550) − 400 AC − 700 = 750 W (maison),
 *   plus 800 W sol en charge DC (charge batterie totale 1 200 W).
 */

/** Emplacement physique d'un champ de panneaux (v0.3.4) : choix par
 *  appareil/source, défauts historiques conservés (micro-onduleur
 *  Isypower et sources externes = toit, Titan = sol). */
@Serializable
enum class PvPlacement(val label: String) {
    ROOF("Toit"), GROUND("Sol"), OTHER("Autre"),
}

/** Libellé affiché : « Pergola » si Autre avec libellé libre. */
fun placementDisplay(placement: PvPlacement, customLabel: String?): String =
    if (placement == PvPlacement.OTHER) {
        customLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "Autre"
    } else {
        placement.label
    }

/** Encodage persistant « ROOF » / « GROUND » / « OTHER|Pergola ». */
fun encodePlacement(placement: PvPlacement, customLabel: String?): String =
    if (placement == PvPlacement.OTHER) {
        "OTHER|" + (customLabel?.trim() ?: "")
    } else {
        placement.name
    }

fun decodePlacement(text: String?): Pair<PvPlacement, String?> {
    if (text.isNullOrBlank()) return PvPlacement.ROOF to null
    val parts = text.split("|", limit = 2)
    val placement = PvPlacement.entries.firstOrNull { it.name == parts[0] }
        ?: PvPlacement.ROOF
    return placement to parts.getOrNull(1)?.takeIf { it.isNotBlank() }
}

@Serializable
data class LivePower(
    /** Production micro-onduleurs / panneaux toit (`power`), ≥ 0. */
    val pvPowerW: Double? = null,
    /** Signé : positif = import, négatif = export. Source selon le
     *  sélecteur de compteur (v0.3.6) : Isypower par défaut, sinon
     *  Shelly ou Solarman MR1 si choisis et lisibles. */
    val gridPowerW: Double? = null,
    /** Valeur compteur Isypower brute quand [gridPowerW] vient d'un
     *  autre compteur choisi (comparaison Expert, écart affiché). */
    val gridPowerIsypowerW: Double? = null,
    /** Libellé de la source réseau qui fait foi (v0.3.6). */
    val gridSourceLabel: String? = null,
    val consumptionW: Double? = null,
    /** Valeur cloud brute `consumption` quand [consumptionW] a été
     *  recalculée depuis le bilan AC complet (v0.3.5, source externe
     *  contributive) ; affichée en Expert avec l'écart. */
    val consumptionCloudW: Double? = null,
    /** True si la maison affichée vient du bilan AC (PV AC toutes
     *  sources retenues + réseau − batterie AC − borne), v0.3.5. */
    val consumptionFromBalance: Boolean = false,
    /** Bilan AC brut négatif (incohérence signalée, maison affichée
     *  planchée à 0), v0.3.5. Null si bilan ≥ 0 ou non calculé. */
    val houseBalanceNegativeW: Double? = null,
    /** Côté AC uniquement, signé : positif = charge AC, négatif = décharge AC.
     *  La charge DC par les panneaux Titan est dans `batteryPvPowerW`. */
    val batteryPowerW: Double? = null,
    /** Production des panneaux branchés sur les batteries Titan
     *  (PV sol), ≥ 0, distincte de `pvPowerW`. Depuis la v0.3.4 :
     *  somme des chaînes PV (`pvData`) de CHAQUE batterie quand le
     *  détail est complet, car l'agrégat station `battery_pv_power`
     *  peut ne couvrir qu'une Titan (retour utilisateur : production
     *  de la 2e Titan absente du total). Voir GroundPv.kt. */
    val batteryPvPowerW: Double? = null,
    /** Agrégat station brut `battery_pv_power`, conservé en contrôle
     *  (mode Expert, écart affiché) ; jamais additionné au détail. */
    val batteryPvStationW: Double? = null,
    /** PV AC placé au sol (source externe emplacement Sol), v0.3.4. */
    val pvGroundAcW: Double? = null,
    /** PV AC emplacement Autre (source externe), v0.3.4. */
    val pvOtherW: Double? = null,
    /** PV DC Titan placé sur le toit, v0.3.4. */
    val pvDcRoofW: Double? = null,
    /** PV DC Titan placé en Autre, v0.3.4. */
    val pvOtherDcW: Double? = null,
    /** Détail Autre par libellé libre (AC + DC), v0.3.4. */
    val pvOtherByLabelW: Map<String, Double> = emptyMap(),
    /** Puissance borne de recharge (`ev_power`), ≥ 0, additive hors consommation maison. */
    val evPowerW: Double? = null,
    val batterySocPercent: Double? = null,
    /** Horodatage brut renvoyé par le cloud (`lastUpdate`), affiché tel quel. */
    val lastUpdate: String? = null,
) {
    /** PV total = toit (micro-onduleurs) + sol (panneaux Titan).
     *  Null seulement si les deux sources sont absentes ; si une seule est
     *  fournie, c'est elle (l'autre est inconnue, pas forcément nulle). */
    /** PV AC total (toit + sol AC + autre AC) : côté bilan AC. */
    val acPvPowerW: Double?
        get() = if (pvPowerW == null && pvGroundAcW == null &&
            pvOtherW == null
        ) {
            null
        } else {
            (pvPowerW ?: 0.0) + (pvGroundAcW ?: 0.0) + (pvOtherW ?: 0.0)
        }

    /** PV DC Titan total, quel que soit l'emplacement déclaré. */
    val dcPvPowerW: Double?
        get() = if (batteryPvPowerW == null && pvDcRoofW == null &&
            pvOtherDcW == null
        ) {
            null
        } else {
            (batteryPvPowerW ?: 0.0) + (pvDcRoofW ?: 0.0) +
                (pvOtherDcW ?: 0.0)
        }

    val totalPvPowerW: Double?
        get() = if (acPvPowerW == null && dcPvPowerW == null) null
        else (acPvPowerW ?: 0.0) + (dcPvPowerW ?: 0.0)

    /** Totaux par emplacement, somme = production totale. */
    val pvByPlacementW: List<Pair<String, Double>>
        get() {
            val rows = mutableListOf<Pair<String, Double>>()
            val roof = (pvPowerW ?: 0.0) + (pvDcRoofW ?: 0.0)
            if (pvPowerW != null || pvDcRoofW != null) rows += "Toit" to roof
            val ground = (batteryPvPowerW ?: 0.0) + (pvGroundAcW ?: 0.0)
            if (batteryPvPowerW != null || pvGroundAcW != null) {
                rows += "Sol" to ground
            }
            if (pvOtherByLabelW.isNotEmpty()) {
                rows += pvOtherByLabelW.entries
                    .sortedBy { it.key }.map { it.key to it.value }
            } else if (pvOtherW != null || pvOtherDcW != null) {
                rows += "Autre" to ((pvOtherW ?: 0.0) + (pvOtherDcW ?: 0.0))
            }
            return rows
        }
}

enum class Period(val apiTimeType: String, val label: String) {
    DAY("day", "Jour"),
    MONTH("month", "Mois"),
    YEAR("year", "Année"),
    TOTAL("all", "Total"),
}

/**
 * Énergies d'une période, en kWh.
 * Sources (une par ligne, comme les capteurs amont) :
 * - production : `extraData.production.{day|month|year|all}` (station_info) ;
 * - import/export/consommation/conso depuis PV/charge/décharge/borne :
 *   rapport `report/v2/powerStations/data` (champs `meter_energy_p`,
 *   `meter_energy_n`, `total_consumption`, `consumption`, `storage_in`,
 *   `storage_out`, `ev`).
 */
/** Une ligne du détail de production d'une période (v0.3.6) :
 *  chaque source, incluse ou non dans le total, somme recoupée. */
@Serializable
data class ProductionDetailRow(
    val label: String,
    val kwh: Double? = null,
    val included: Boolean = true,
    val note: String? = null,
)

@Serializable
data class PeriodEnergy(
    val productionKwh: Double? = null,
    /** Production cloud Isypower brute de la période, conservée pour
     *  rendre la fusion des sources externes idempotente (v0.3.6 :
     *  le poll live réappliquait la fusion sur un instantané déjà
     *  fusionné et additionnait l'énergie du jour à chaque vague,
     *  d'où un « jour » à 37,7 kWh en décembre). */
    val productionCloudKwh: Double? = null,
    val productionDetail: List<ProductionDetailRow> = emptyList(),
    val gridImportKwh: Double? = null,
    val gridExportKwh: Double? = null,
    /** Import/export cloud bruts quand le compteur choisi
     *  (Shelly/Solarman) fait foi pour la période, v0.3.6. */
    val gridImportCloudKwh: Double? = null,
    val gridExportCloudKwh: Double? = null,
    val gridSourceLabel: String? = null,
    /** Jour compteur partiel (base d'index postérieure à minuit
     *  ou reprise après saut/reset), v0.3.10 : libellé honnête
     *  dans le Bilan, coûts basés sur le contrôle cloud si présent. */
    val gridDayPartial: Boolean = false,
    val gridDayPartialSinceMs: Long = 0L,
    /** Jour lu dans l'historique interne du compteur (Shelly
     *  EMData/EM1Data) plutôt que calculé par delta d'index. */
    val gridDayFromDevice: Boolean = false,
    val consumptionKwh: Double? = null,
    val consumptionFromPvKwh: Double? = null,
    val batteryChargeKwh: Double? = null,
    val batteryDischargeKwh: Double? = null,
    val evKwh: Double? = null,
    /** Autoconsommation lue dans le rapport cloud
     *  (`energy_self`, v0.3.17 : champ racine du rapport,
     *  production autoconsommée). Null si non exposée. */
    val selfConsumptionKwh: Double? = null,
)

/**
 * Taux d'une période, en %. Fournis par le cloud dans le rapport
 * (`cover_rate`, `storage_in_rate`, `energy_self_rate`,
 * `meter_energy_p_rate` = import, `storage_out_rate`, `consumption_rate`,
 * `meter_energy_n_rate` = export, `ev_rate`), parfois en chaînes « 83.3% ».
 * L'amont ne les recalcule pas ; l'application non plus.
 */
@Serializable
data class PeriodRates(
    val coverPercent: Double? = null,
    val batteryChargePercent: Double? = null,
    val selfConsumptionPercent: Double? = null,
    val gridImportPercent: Double? = null,
    val batteryDischargePercent: Double? = null,
    val consumptionFromPvPercent: Double? = null,
    val gridExportPercent: Double? = null,
    val evPercent: Double? = null,
)

@Serializable
data class PvString(val name: String, val powerW: Double? = null)

@Serializable
data class CtChannel(
    val index: Int,
    val powerW: Double? = null,
    val apparentPowerVa: Double? = null,
    val currentA: Double? = null,
    val voltageV: Double? = null,
    /** 0 = consommation, 1 = production (mode CT du compteur). */
    val mode: Int? = null,
)

@Serializable
data class BatteryLink(
    /** Numéro de série du module : affiché masqué (4 derniers caractères). */
    val serial: String,
    val socPercent: Double? = null,
    val energyKwh: Double? = null,
    val temperatureC: Double? = null,
)

/**
 * Période de planification cloud (v0.3.32, lecture seule) :
 * `data.calendarV2[]` de device/cmd. Valeurs brutes telles que
 * le cloud les renvoie (start/end/function en chaînes, power en
 * watts présumés, weekday brut élément par élément) : aucune
 * interprétation tant que le relevé réel actif/inactif n'a pas
 * confirmé la sémantique.
 */
@Serializable
data class CalendarPeriod(
    val start: String? = null,
    val end: String? = null,
    val function: String? = null,
    val powerW: Int? = null,
    val weekday: List<String> = emptyList(),
)

/**
 * Créneau de l'ancien format `data.calendar` (v0.3.32, lecture
 * seule) : calendar_charge / calendar_discharge (start, end,
 * power) et calendar_intelligent (start, end, power absent).
 */
@Serializable
data class CalendarSlot(
    val start: String? = null,
    val end: String? = null,
    val powerW: Int? = null,
)

/** État de commande d'une batterie (`api/v2/device/cmd/{sn}` → `data`). */
@Serializable
data class BatteryCmd(
    val minSocPercent: Int? = null,
    val hasMeter: Boolean? = null,
    /** 0 = Intelligent, 1 = Manuel, 2 = Calendrier. */
    val controlMode: Int? = null,
    /** 0 = Veille, 1 = Charge, 2 = Décharge. */
    val manualMode: Int? = null,
    val manualPowerW: Int? = null,
    val maxChargePowerW: Int? = null,
    /** `cluster_max_out_power` en mode Maître (1000), sinon `max_out_power`. */
    val maxDischargePowerW: Int? = null,
    val batteryCount: Int = 1,
    val offGridOpen: Boolean? = null,
    /** 1 = Micro-onduleur, 2 = Toujours. */
    val offGridMode: Int? = null,
    val calibrationOpen: Boolean? = null,
    val calibrationDays: Int? = null,
    val calibrationTime: String? = null,
    /** Forme seule de la réponse device/cmd (v0.3.31, Expert) :
     *  clés et types récursifs, aucune valeur, aucun numéro de
     *  série. Sert à voir si les programmes de planification
     *  transitent sous une clé inconnue du parseur. */
    val cmdShape: String? = null,
    /** Planification cloud lue en lecture seule (v0.3.32) :
     *  nom du programme, périodes calendarV2, créneaux de
     *  l'ancien format calendar, httpControl.value. Aucune
     *  écriture : ces champs ne servent qu'au diagnostic
     *  Expert tant que la sémantique n'est pas confirmée. */
    val calendarName: String? = null,
    val calendarV2: List<CalendarPeriod> = emptyList(),
    val calendarCharge: CalendarSlot? = null,
    val calendarDischarge: CalendarSlot? = null,
    val calendarIntelligent: CalendarSlot? = null,
    val httpControlValue: Int? = null,
)

/**
 * Diagnostic Expert des VALEURS de planification (v0.3.32) :
 * uniquement les champs de planification de device/cmd
 * (ctr_mode, calendarName, calendarV2, calendar legacy,
 * min_soc, httpControl, manual). Jamais d'identifiant, jamais
 * de numéro de série, jamais allBatteries ni aucun autre
 * champ. À relever programme officiel actif, puis inactif.
 */
fun BatteryCmd.scheduleDiagnostic(): String {
    fun v(value: Any?): String = value?.toString() ?: "—"
    fun slot(label: String, slot: CalendarSlot?): String =
        if (slot == null) {
            "$label : absent"
        } else {
            "$label : start=${v(slot.start)}, " +
                "end=${v(slot.end)}, power=${v(slot.powerW)}"
        }
    val lines = mutableListOf<String>()
    lines += "device/cmd, valeurs de planification " +
        "(champs de planification uniquement) :"
    lines += "ctr_mode : ${v(controlMode)}"
    lines += "calendarName : ${v(calendarName)}"
    lines += "calendarV2 : ${calendarV2.size} période(s)"
    calendarV2.forEachIndexed { i, period ->
        lines += "calendarV2[${i + 1}] : " +
            "start=${v(period.start)}, end=${v(period.end)}, " +
            "function=${v(period.function)}, " +
            "power=${v(period.powerW)}, " +
            "weekday=[${period.weekday.joinToString(", ")}]"
    }
    lines += slot("calendar.calendar_charge", calendarCharge)
    lines += slot("calendar.calendar_discharge", calendarDischarge)
    lines += slot(
        "calendar.calendar_intelligent", calendarIntelligent,
    )
    lines += "min_soc : ${v(minSocPercent)}"
    lines += "httpControl.value : ${v(httpControlValue)}"
    lines += "manual : mode=${v(manualMode)}, " +
        "power=${v(manualPowerW)}"
    return lines.joinToString("\n")
}

/** Détail batterie (`izy/v2/battery/{sn}` → `data`). */
@Serializable
data class BatteryDetail(
    val socPercent: Double? = null,
    val energyKwh: Double? = null,
    val temperatureC: Double? = null,
    /** 1000 = veille, 1001 = charge, 1002 = décharge. */
    val stateCode: Int? = null,
    val chargeFromExternalW: Double? = null,
    val chargeFromPvW: Double? = null,
    val chargeRemainingMin: Double? = null,
    val dischargeFromBatteryW: Double? = null,
    val dischargeFromPvW: Double? = null,
    val dischargeRemainingMin: Double? = null,
    val consumptionPowerW: Double? = null,
    val batteryPowerW: Double? = null,
    val solarSurplusW: Double? = null,
    val directSolarW: Double? = null,
    val offGridPowerW: Double? = null,
    val links: List<BatteryLink> = emptyList(),
)

/** État compteur intelligent (`api/v2/device/baseInfo/{id}` → `data.meter_extra`). */
@Serializable
data class MeterCmd(
    val injectionControl: Boolean? = null,
    /** Valeur API signée : négative ou nulle (ex. −300). Affichée en positif. */
    val feedThresholdW: Int? = null,
)

/** État borne de recharge (cmd + intelligentValue + powerDerate + priorité centrale). */
@Serializable
data class EvseCmd(
    val started: Boolean? = null,
    /** 0 = Intelligent, 1 = Manuel, 2 = Hybride. */
    val controlMode: Int? = null,
    val hasMeter: Boolean? = null,
    val chargePowerW: Int? = null,
    val minPowerW: Int? = null,
    val maxPowerW: Int? = null,
    val powerStepW: Int? = null,
    val enableGrid: Boolean? = null,
    val enableBattery: Boolean? = null,
    val powerDerateW: Int? = null,
)

@Serializable
data class Device(
    val deviceId: Long,
    val name: String,
    /** Code type API : battery, meter, evse, vm, … */
    val typeCode: String,
    /** Libellé type renvoyé par `deviceTypes` de la centrale, si présent. */
    val typeName: String? = null,
    /** Numéro de série : jamais affiché en entier, jamais dans le diagnostic. */
    val serial: String? = null,
    /** 1 = en ligne, 0 = hors ligne. */
    val onlineState: Int? = null,
    /** 1000 = Maître, 1001 = Esclave, 1002 = Autonome. */
    val clusterMode: Int? = null,
    val softwareVersion: String? = null,
    /** SOC moyen (`dataDtos` clé 6002), en %. */
    val socAveragePercent: Double? = null,
    val wifiRssiDbm: Double? = null,
    val wifiName: String? = null,
    val ipAddress: String? = null,
    /** Canal Wi-Fi si l'API device/wifi l'expose (Expert, v0.3.14). */
    val wifiChannel: Int? = null,
    val upgradeAvailable: Boolean? = null,
    val temperatureC: Double? = null,
    val pvStrings: List<PvString> = emptyList(),
    /** Emplacement des panneaux de cet appareil (v0.3.4) : Titan = Sol
     *  par défaut, micro-onduleur = Toit, modifiable localement. */
    val placement: PvPlacement = PvPlacement.ROOF,
    val placementLabel: String? = null,
    /** Canaux CT2/CT3 du layoutPower (Smart IA), en W. */
    val layoutCtW: Map<String, Double> = emptyMap(),
    val ctChannels: List<CtChannel> = emptyList(),
    val battery: BatteryDetail? = null,
    val batteryCmd: BatteryCmd? = null,
    val meterCmd: MeterCmd? = null,
    val evseCmd: EvseCmd? = null,
    /** Puissances borne (`izy/v2/ev/{sn}` → `data.ac_power` / `data.power`). */
    val evseAcPowerW: Double? = null,
    val evseChargingPowerW: Double? = null,
) {
    val placementDisplay: String
        get() = placementDisplay(placement, placementLabel)
    val isBattery: Boolean get() = typeCode.equals("battery", ignoreCase = true)
    val isMeter: Boolean get() = typeCode.equals("meter", ignoreCase = true)
    val isEvse: Boolean get() = typeCode.equals("evse", ignoreCase = true)
    /** Micro-onduleur Isypower (panneaux toit) : hors ligne la nuit, normal. */
    val isMicroInverter: Boolean
        get() = typeCode.equals("vm", ignoreCase = true)

    /** Contrôles avancés batterie : Maître (1000) ou Autonome (1002) uniquement. */
    val batteryAdvancedControls: Boolean get() = isBattery && clusterMode in listOf(1000, 1002)
}

@Serializable
data class Station(
    val stationId: Long,
    val name: String,
    val installedCapacityW: Double? = null,
    val live: LivePower = LivePower(),
    /** Clés : noms d'enum Period (DAY, MONTH, YEAR, TOTAL). */
    val energies: Map<String, PeriodEnergy> = emptyMap(),
    val rates: Map<String, PeriodRates> = emptyMap(),
    val devices: List<Device> = emptyList(),
    /** Priorité de charge (Borne/Titan) au niveau centrale (`ev/priority/V2/{stationId}` → `value`). */
    val evsePriority: Boolean? = null,
    val upgradeAvailable: Boolean? = null,
) {
    fun energy(period: Period): PeriodEnergy = energies[period.name] ?: PeriodEnergy()
    fun rates(period: Period): PeriodRates = rates[period.name] ?: PeriodRates()
}

@Serializable
data class Snapshot(
    val stations: List<Station> = emptyList(),
    val fetchedAtMs: Long = 0L,
    val demo: Boolean = false,
    /** Détail des sources PV supplémentaires (Deye, OpenDTU), v0.3.0. */
    val pvConnectors: List<PvConnectorData> = emptyList(),
    /** Compteurs réseau supplémentaires (Shelly, Solarman MR1), v0.3.6. */
    val meterConnectors: List<MeterData> = emptyList(),
    /** Relevés locaux des Titan (mode local, v0.3.7). */
    val titanConnectors: List<TitanLocalData> = emptyList(),
)

/** Échantillon d'historique local, accumulé à chaque rafraîchissement réel. */
@Serializable
data class HistorySample(
    val stationId: Long,
    val atMs: Long,
    /** Production micro-onduleurs / panneaux toit (`power`), ≥ 0. */
    val pvPowerW: Double? = null,
    val consumptionW: Double? = null,
    val gridPowerW: Double? = null,
    val batteryPowerW: Double? = null,
    val evPowerW: Double? = null,
    val batterySocPercent: Double? = null,
    /** PV toit brut Isypower avant fusion des sources externes (v0.3.3,
     *  courbe de vérification par source). Null sur les anciens points. */
    val pvRoofW: Double? = null,
    /** PV sol Titan brut (`battery_pv_power`), v0.3.3. */
    val pvGroundW: Double? = null,
    /** SOC par batterie (v0.3.14), clé = deviceId local (jamais
     *  le numéro de série) : une courbe SOC par Titan, pas un
     *  SOC unique. Vide sur les anciens points. */
    val socByDevice: Map<String, Double> = emptyMap(),
    /** Sondes A/B/C du Smart Meter Isypower (W signés),
     *  v0.3.48. Null sur les anciens points ou sans compteur. */
    val ct1W: Double? = null,
    val ct2W: Double? = null,
    val ct3W: Double? = null,
    /**
     * Production micro-onduleur prise backup Titan (W
     * positifs, v0.3.52-dev), information hors total PV.
     * Null sur les anciens points ou sans micro détecté.
     */
    val backupMicroW: Double? = null,
) {
    /** Canaux ct présents, clé ct1/ct2/ct3. */
    val channelsW: Map<String, Double>
        get() = buildMap {
            ct1W?.let { put("ct1", it) }
            ct2W?.let { put("ct2", it) }
            ct3W?.let { put("ct3", it) }
        }
}
