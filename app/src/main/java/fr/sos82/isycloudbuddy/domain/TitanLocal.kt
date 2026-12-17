package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Mode local des batteries Titan (v0.3.7), d'après l'intégration
 * Home Assistant de Khirale `khirale/izypower_titan` (MIT, crédit
 * dans le guide) : RPC HTTP local sur le port 8080,
 * `POST /rpc/Indevolt.GetData?config={"t":[registres]}`.
 *
 * Lecture seule dans cette version : SOC (6009, repli 6002),
 * puissance batterie signée (6000, + charge / − décharge), état
 * (6001), chaînes PV DC (1664–1667), entrée/sortie AC (2101/2098),
 * températures (9012 batterie, 11005 onduleur), mode (7101),
 * code alarme (8100, v0.3.27, table de Khirale traduite), et
 * depuis la v0.3.28 (même référence) : cycles batterie (9003)
 * et cycles par module d'extension (9019, 9038, 9057, 9152,
 * 9205), connexion compteur (7120) et puissance compteur
 * (11016), état cluster maître/esclave (606). SOH (état de
 * santé, v0.3.45-dev, doc Indevolt locale) : pack maître
 * 9002, modules esclaves 9018, 9037, 9056, 9151, 9204
 * (chaque SOH précède les cycles du même module). Valeur
 * absente ou nulle = aucune mention dans l'app, jamais
 * inventée.
 * Les contrôles locaux documentés par le repo (charge/décharge
 * via Indevolt.SetData) ne sont pas repris à ce stade, sauf la
 * commande LED locale 7265 (v0.3.78-dev) ; les autres contrôles
 * Titan restent cloud, derrière confirmations.
 * L'état des LED d'affichage est lu au registre 7171
 * et commandé en local au point 7265 (voir [TitanLed]),
 * cloud seulement en repli si le local est indisponible.
 * Prise backup en production (v0.3.52-dev, relevé réel
 * utilisateur) : un micro-onduleur branché sur la prise
 * backup remonte en local — 667 puissance signée
 * (négative = production entrante), 11039 mode
 * (1 = micro-onduleur), 11035 énergie micro du jour et
 * 11034 cumul, en Wh, 2278 sortie AC totale. Information
 * nommée hors total PV tant que le bilan n'a pas prouvé
 * si elle est déjà comptée (voir [TitanBackup]).
 *
 * Bascule par Titan : Local / Cloud Isypower / Automatique.
 * Automatique et Local lisent la Titan sur le réseau domestique
 * (~5 s, rythme du repo de référence) ; si elle est injoignable
 * (5G, autre Wi-Fi), les valeurs cloud de la même Titan reprennent
 * la main, mentionnées comme repli — jamais de valeur locale
 * figée présentée comme fraîche, jamais d'addition local + cloud.
 */
@Serializable
enum class TitanTransportMode(val label: String) {
    AUTO("Automatique"),
    LOCAL("Local"),
    CLOUD("Cloud Isypower"),
}

/** Configuration non secrète d'une Titan en mode local. */
@Serializable
data class TitanLocalConfig(
    /** Identifiant cloud de la Titan concernée (Device.deviceId). */
    val deviceId: Long,
    val label: String,
    val host: String,
    val port: Int = 8080,
    val mode: TitanTransportMode = TitanTransportMode.AUTO,
    val enabled: Boolean = true,
    /**
     * Micro-onduleur prise backup : opt-in explicite par
     * Titan, désactivé par défaut (risque de doublon si
     * l'appareil est déjà remonté par son connecteur).
     * Tant qu'il est désactivé, rien n'est affiché ni
     * compté ; la détection n'est proposée que dans le
     * réglage Titan local (Appareils).
     */
    val backupMicroEnabled: Boolean = false,
)

/** Relevé local d'une Titan ; error != null = repli cloud. */
@Serializable
data class TitanLocalData(
    val deviceId: Long,
    val label: String,
    val socPercent: Double? = null,
    /** Signé : positif = charge, négatif = décharge (registre 6000). */
    val batteryPowerW: Double? = null,
    /** 1000 veille, 1001 charge, 1002 décharge (registre 6001). */
    val stateCode: Int? = null,
    val pvStrings: List<PvString> = emptyList(),
    /** Entrée AC depuis le réseau (2101), sortie AC (2098). */
    val acInputW: Double? = null,
    val acOutputW: Double? = null,
    val temperatureC: Double? = null,
    val inverterTemperatureC: Double? = null,
    val workingMode: Int? = null,
    /** Code alarme registre 8100 ; 0 ou null = aucune alarme. */
    val alarmCode: Int? = null,
    /** Cycles batterie (registre 9003) ; null = non remonté. */
    val batteryCycles: Int? = null,
    /**
     * Cycles par module d'extension présent (9019, 9038, 9057,
     * 9152, 9205), dans l'ordre des modules. Un module n'est
     * listé que si son registre remonte une valeur > 0 : un
     * module absent ne doit être mentionné nulle part, et on ne
     * lit pas les numéros de série des modules.
     */
    val moduleCycles: List<Int> = emptyList(),
    /**
     * SOH du pack maître en % (registre 9002) ; null si
     * absent, nul ou hors plage plausible (0 < SOH ≤ 100).
     */
    val batterySohPercent: Double? = null,
    /**
     * Santé par module d'extension présent, numérotée par
     * emplacement (1 à 5) : cycles et/ou SOH selon ce qui
     * remonte. Un module sans aucune valeur n'est pas listé.
     */
    val moduleHealth: List<TitanModuleHealth> = emptyList(),
    /** Compteur connecté (7120 : 1000 oui, 1001 non) ; null = inconnu. */
    val meterConnected: Boolean? = null,
    /** Puissance compteur (11016, W) ; affichée si connecté. */
    val meterPowerW: Double? = null,
    /** État cluster (606 : 1000 maître, 1001 esclave, 1002 aucun). */
    val clusterState: Int? = null,
    /**
     * État LED d'affichage lu au registre 7171 ;
     * null = non exposé par cette Titan ou valeur hors plage,
     * jamais deviné.
     */
    val ledMode: TitanLedMode? = null,
    /**
     * Puissance prise backup signée (registre 667, W) :
     * négative = production entrante (micro-onduleur),
     * positive = consommation sur la prise.
     */
    val backupPowerW: Double? = null,
    /** Mode prise backup (11039) ; 1 = micro-onduleur. */
    val backupMode: Int? = null,
    /** Énergie micro du jour lue (11035, Wh). */
    val backupMicroDayWh: Double? = null,
    /** Énergie micro cumulée lue (11034, Wh), Expert. */
    val backupMicroTotalWh: Double? = null,
    /** Sortie AC totale (2278, W), diagnostic Expert. */
    val acOutW: Double? = null,
    /** Opt-in utilisateur pour ce micro, porté par la config. */
    val backupMicroOptIn: Boolean = false,
    val fetchedAtMs: Long = 0L,
    val error: String? = null,
    /** Voie réellement utilisée : Local / repli cloud. */
    val transportUsed: String? = null,
) {
    val pvTotalW: Double?
        get() = if (pvStrings.isEmpty()) null
        else pvStrings.sumOf { it.powerW ?: 0.0 }

    /**
     * Micro-onduleur sur prise backup détecté : mode
     * micro (11039 = 1) ou énergie du jour déjà produite.
     * Sinon aucune mention nulle part.
     */
    /** Présence brute lue, pour proposer l'opt-in. */
    val backupMicroPresent: Boolean
        get() = backupMode == 1 ||
            (backupMicroDayWh ?: 0.0) > 0.0

    /**
     * Détecté ET activé par l'utilisateur : seule cette
     * forme s'affiche, se compte et s'historise.
     */
    val backupMicroDetected: Boolean
        get() = backupMicroOptIn && backupMicroPresent

    /**
     * Production micro backup en positif (-667), ou null
     * si non détecté / puissance non remontée. Négatif si
     * la prise consomme malgré le mode micro.
     */
    val backupMicroProductionW: Double?
        get() = if (!backupMicroDetected) null
        else backupPowerW?.let { -it }

    /** Flux AC net signé, convention app : positif = charge AC. */
    val acNetW: Double?
        get() = if (acInputW == null && acOutputW == null) null
        else (acInputW ?: 0.0) - (acOutputW ?: 0.0)
}

object TitanCadence {
    /** Rythme du repo de référence (poll 5 s), requêtes sérialisées. */
    const val INTERVAL_MS = 5_000L

    fun isLocal(config: TitanLocalConfig): Boolean =
        config.enabled && config.mode != TitanTransportMode.CLOUD

    fun nextDelayMs(failures: Int): Long {
        if (failures <= 0) return INTERVAL_MS
        val factor = 1L shl minOf(failures, 4)
        return minOf(INTERVAL_MS * factor, 120_000L)
    }

    /** « Figé » au-delà de deux fois la cadence attendue. */
    fun staleAfterMs(): Long = INTERVAL_MS * 2
}

/** Santé d'un module d'extension Titan (cycles et/ou SOH). */
@Serializable
data class TitanModuleHealth(
    /** Emplacement du module, 1 à 5. */
    val moduleIndex: Int,
    val cycles: Int? = null,
    val sohPercent: Double? = null,
)

/** Registres lus en une requête Indevolt.GetData. */
val TITAN_LOCAL_REGISTERS = listOf(
    6009, 6002, 6000, 6001, 1664, 1665, 1666, 1667,
    2101, 2098, 9012, 11005, 7101, 8100,
    // v0.3.28, d'après izypower_titan de Khirale (MIT) :
    // cycles, compteur, cluster.
    9003, 9019, 9038, 9057, 9152, 9205, 7120, 11016, 606,
    // v0.3.45-dev, doc Indevolt locale : SOH maître et modules.
    9002, 9018, 9037, 9056, 9151, 9204,
    // État LED d'affichage (lecture seule, voir TitanLed).
    7171,
    // v0.3.52-dev, relevé réel : prise backup en production
    // (micro-onduleur), lecture seule.
    667, 11039, 11035, 11034, 2278,
)

/** Registres cycles des modules d'extension, dans l'ordre. */
val TITAN_MODULE_CYCLE_REGISTERS = listOf(9019, 9038, 9057, 9152, 9205)

/** Registres SOH des modules esclaves, même ordre (doc Indevolt). */
val TITAN_MODULE_SOH_REGISTERS = listOf(9018, 9037, 9056, 9151, 9204)

/**
 * SOH prudent : seul un pourcentage plausible est retenu.
 * 0, absent, négatif ou > 100 = non remonté, jamais affiché
 * ni corrigé de force.
 */
fun parseTitanSoh(raw: Double?): Double? =
    raw?.takeIf { it > 0.0 && it <= 100.0 }

/** Parse la réponse JSON {registre: valeur} du RPC Titan. */
fun parseTitanLocal(
    deviceId: Long,
    label: String,
    jsonText: String,
    fetchedAtMs: Long,
    backupMicroOptIn: Boolean = false,
): TitanLocalData {
    val root = Json.parseToJsonElement(jsonText).jsonObject
    fun value(register: Int): Double? =
        (root[register.toString()] as? kotlinx.serialization.json.JsonPrimitive)
            ?.doubleOrNull
    val pv = (1664..1667).mapIndexedNotNull { index, register ->
        value(register)?.let { PvString("PV${index + 1}", it) }
    }
    return TitanLocalData(
        deviceId = deviceId,
        label = label,
        socPercent = value(6009) ?: value(6002),
        batteryPowerW = value(6000),
        stateCode = value(6001)?.toInt(),
        pvStrings = pv,
        acInputW = value(2101),
        acOutputW = value(2098),
        temperatureC = value(9012),
        inverterTemperatureC = value(11005),
        workingMode = value(7101)?.toInt(),
        alarmCode = value(8100)?.toInt(),
        batteryCycles = value(9003)?.toInt(),
        moduleCycles = TITAN_MODULE_CYCLE_REGISTERS.mapNotNull {
            value(it)?.toInt()?.takeIf { cycles -> cycles > 0 }
        },
        batterySohPercent = parseTitanSoh(value(9002)),
        moduleHealth = TITAN_MODULE_CYCLE_REGISTERS.indices
            .mapNotNull { slot ->
                val cycles = value(
                    TITAN_MODULE_CYCLE_REGISTERS[slot],
                )?.toInt()?.takeIf { it > 0 }
                val soh = parseTitanSoh(
                    value(TITAN_MODULE_SOH_REGISTERS[slot]),
                )
                if (cycles == null && soh == null) {
                    null
                } else {
                    TitanModuleHealth(slot + 1, cycles, soh)
                }
            },
        meterConnected = when (value(7120)?.toInt()) {
            1000 -> true
            1001 -> false
            else -> null
        },
        meterPowerW = value(11016),
        clusterState = value(606)?.toInt(),
        ledMode = parseTitanLed(value(7171)),
        backupPowerW = value(667),
        backupMode = value(11039)?.toInt(),
        backupMicroDayWh = value(11035)?.takeIf { it >= 0.0 },
        backupMicroTotalWh = value(11034)?.takeIf { it >= 0.0 },
        acOutW = value(2278),
        backupMicroOptIn = backupMicroOptIn,
        fetchedAtMs = fetchedAtMs,
        transportUsed = "Local",
    )
}

/** Fusion : en échec, dernières valeurs gardées pour l'âge, mais
 *  error != null fait retomber l'affichage sur le cloud. */
fun mergeTitanData(
    previous: List<TitanLocalData>,
    results: List<TitanLocalData>,
): List<TitanLocalData> {
    val merged = previous.associateBy { it.deviceId }.toMutableMap()
    for (result in results) {
        val old = merged[result.deviceId]
        merged[result.deviceId] = if (
            result.error != null && old != null && old.error == null
        ) {
            old.copy(
                error = result.error,
                transportUsed = "Cloud Isypower (repli, local injoignable)",
            )
        } else {
            result
        }
    }
    return merged.values.toList()
}

/**
 * Applique les relevés locaux Titan à un instantané cloud brut.
 * Idempotent (repart toujours du brut dans publish()).
 *
 * - Titan en mode Cloud, sans config ou en échec local : valeurs
 *   cloud inchangées (repli explicite porté par transportUsed).
 * - Titan locale lisible : ses chaînes PV, son SOC, sa température
 *   et son état remplacent les valeurs cloud de CETTE Titan ; le
 *   PV DC total est recalculé par emplacement depuis le détail
 *   par Titan (jamais local + cloud additionnés).
 * - Toutes les Titan locales lisibles : puissance batterie AC et
 *   SOC moyen de la centrale viennent aussi du local, maison
 *   recalculée depuis le bilan AC complet.
 * - Une partie seulement : l'agrégat AC cloud est conservé (la
 *   part cloud de chaque Titan n'est pas ventilée), seuls les
 *   relevés par Titan sont locaux — dit dans l'UI.
 */
fun applyTitanLocal(
    base: Snapshot,
    configs: List<TitanLocalConfig>,
    data: List<TitanLocalData>,
): Snapshot {
    if (configs.isEmpty()) return base.copy(titanConnectors = data)
    val stations = base.stations.map { station ->
        val batteries = station.devices.filter { it.isBattery }
        if (batteries.isEmpty()) return@map station
        val localByDevice = mutableMapOf<Long, TitanLocalData>()
        for (config in configs) {
            if (!TitanCadence.isLocal(config)) continue
            val reading = data.firstOrNull {
                it.deviceId == config.deviceId && it.error == null
            } ?: continue
            if (batteries.any { it.deviceId == config.deviceId }) {
                localByDevice[config.deviceId] = reading
            }
        }
        if (localByDevice.isEmpty()) return@map station
        val devices = station.devices.map { device ->
            val local = localByDevice[device.deviceId]
                ?: return@map device
            device.copy(
                socAveragePercent = local.socPercent
                    ?: device.socAveragePercent,
                temperatureC = local.temperatureC
                    ?: device.temperatureC,
                pvStrings = local.pvStrings.ifEmpty { device.pvStrings },
                battery = (device.battery ?: BatteryDetail()).copy(
                    socPercent = local.socPercent
                        ?: device.battery?.socPercent,
                    temperatureC = local.temperatureC
                        ?: device.battery?.temperatureC,
                    stateCode = local.stateCode
                        ?: device.battery?.stateCode,
                    batteryPowerW = local.batteryPowerW
                        ?: device.battery?.batteryPowerW,
                ),
            )
        }
        var live = station.live.withResolvedGroundPv(devices)
        val allLocal = batteries.all { it.deviceId in localByDevice }
        if (allLocal) {
            val acNet = localByDevice.values.mapNotNull { it.acNetW }
            if (acNet.size == batteries.size) {
                live = live.copy(batteryPowerW = acNet.sum())
            }
            val socs = devices.filter { it.isBattery }
                .mapNotNull { it.battery?.socPercent ?: it.socAveragePercent }
            if (socs.size == batteries.size) {
                live = live.copy(
                    batterySocPercent = socs.average(),
                )
            }
            val balance = EnergyMath.balanceConsumptionW(live)
            if (balance != null) {
                live = live.copy(
                    consumptionW = maxOf(0.0, balance),
                    consumptionCloudW = live.consumptionCloudW
                        ?: station.live.consumptionW,
                    consumptionFromBalance = true,
                    houseBalanceNegativeW =
                        if (balance < 0.0) balance else null,
                )
            }
        }
        station.copy(live = live, devices = devices)
    }
    return base.copy(stations = stations, titanConnectors = data)
}

/**
 * Codes alarme Titan (registre 8100), table ALARM_CODE_MAPPING de
 * l'intégration izypower_titan de Khirale (MIT, crédit guide)
 * traduite en français. Le registre annonce 128 types ; la table
 * amont documente 0–39, tout autre code est affiché honnêtement
 * avec son numéro, jamais inventé.
 */
object TitanAlarm {
    private val labels = mapOf(
        0 to "Aucune alarme",
        1 to "Connexion AC déconnectée",
        2 to "Connexion au réseau déconnectée",
        3 to "Surfréquence de l'onduleur",
        4 to "Sous-fréquence de l'onduleur",
        5 to "Sous-tension d'entrée PV1",
        6 to "Sous-tension d'entrée PV2",
        7 to "Sous-tension d'entrée PV3",
        8 to "Sous-tension d'entrée PV4",
        9 to "Surtension côté DC",
        10 to "Connexion côté DC déconnectée",
        11 to "Défaut de terre",
        12 to "Court-circuit de la sortie AC",
        13 to "Surchauffe de l'onduleur",
        14 to "Sous-tension d'entrée AC",
        15 to "Court-circuit d'entrée de l'onduleur",
        16 to "Température de l'onduleur trop basse",
        17 to "Surtension phase A hors réseau",
        18 to "Sous-tension phase A hors réseau",
        19 to "Surintensité / surcharge phase A hors réseau",
        20 to "Surtension d'entrée PV",
        21 to "Entrée PV déconnectée",
        22 to "Court-circuit d'entrée du module PV",
        23 to "Température du module PV trop basse",
        24 to "Polarité inversée de l'entrée PV",
        25 to "Surtension d'entrée PV2",
        26 to "Entrée PV2 déconnectée",
        27 to "Court-circuit d'entrée du module PV2",
        28 to "Température du module PV2 trop basse",
        29 to "Polarité inversée de l'entrée PV2",
        30 to "Surtension d'entrée PV3",
        31 to "Entrée PV3 déconnectée",
        32 to "Court-circuit d'entrée du module PV3",
        33 to "Température du module PV3 trop basse",
        34 to "Polarité inversée de l'entrée PV3",
        35 to "Surtension d'entrée PV4",
        36 to "Entrée PV4 déconnectée",
        37 to "Court-circuit d'entrée du module PV4",
        38 to "Température du module PV4 trop basse",
        39 to "Polarité inversée de l'entrée PV4",
    )

    /** Libellé en clair ; code inconnu dit avec son numéro. */
    fun label(code: Int): String =
        labels[code] ?: "Alarme inconnue (code $code)"

    /** Texte d'affichage, null si aucune alarme (aucune mention). */
    fun displayText(code: Int?): String? =
        if (code == null || code == 0) null
        else "Alarme Titan : ${label(code)} (code $code)"
}

/**
 * Libellés des registres v0.3.28 (cycles, compteur, cluster),
 * d'après les mappings d'izypower_titan de Khirale. Chaque
 * fonction retourne null quand la valeur est absente ou sans
 * signification : aucune mention dans l'app.
 */
object TitanLocalLabels {

    /** « Maître » / « Esclave » ; sans cluster ou inconnu = null. */
    fun clusterLabel(clusterState: Int?): String? =
        when (clusterState) {
            1000 -> "Maître"
            1001 -> "Esclave"
            else -> null
        }

    /**
     * Lignes cycles, courtes pour tenir à 360 dp (la valeur
     * d'une ligne ne passe pas à la ligne) : batterie, puis un
     * libellé par module présent. Vide si rien n'est remonté.
     */
    fun cyclesRows(data: TitanLocalData): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        data.batteryCycles?.let {
            rows += "Cycles batterie" to "$it cycles"
        }
        data.moduleCycles.forEachIndexed { index, cycles ->
            rows += "Cycles module ${index + 1}" to "$cycles cycles"
        }
        return rows
    }

    /** SOH formaté court : « 98 % », « 97,5 % » si décimale. */
    fun sohText(sohPercent: Double): String =
        if (sohPercent % 1.0 == 0.0) {
            "${sohPercent.toInt()} %"
        } else {
            String.format(
                java.util.Locale.FRANCE, "%.1f %%", sohPercent,
            )
        }

    /**
     * Lignes santé par élément (v0.3.45-dev) : élément
     * maître (SOH 9002, cycles 9003), puis une ligne par
     * module d'extension présent regroupant ses cycles et
     * son SOH, numérotée par emplacement de registre comme
     * les cycles par module existants. Les numéros de série
     * des modules n'étant pas lus en local, la correspondance
     * d'ordre avec les Links du cloud n'est pas garantie :
     * aucun SOH n'est rattaché à un serial, dupliqué ni
     * inventé. Vide si rien n'est remonté ; un SOH absent
     * ou nul n'est jamais mentionné.
     */
    fun healthRows(data: TitanLocalData): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        val masterParts = listOfNotNull(
            data.batteryCycles?.let { "$it cycles" },
            data.batterySohPercent?.let { "SOH ${sohText(it)}" },
        )
        if (masterParts.isNotEmpty()) {
            rows += "Élément maître" to
                masterParts.joinToString(" · ")
        }
        if (data.moduleHealth.isNotEmpty()) {
            data.moduleHealth.forEach { module ->
                val parts = listOfNotNull(
                    module.cycles?.let { "$it cycles" },
                    module.sohPercent?.let { "SOH ${sohText(it)}" },
                )
                rows += "Module ${module.moduleIndex}" to
                    parts.joinToString(" · ")
            }
        } else {
            // Relevé d'avant la v0.3.45-dev (cache) : cycles
            // modules seuls, comme cyclesRows.
            data.moduleCycles.forEachIndexed { index, cycles ->
                rows += "Cycles module ${index + 1}" to
                    "$cycles cycles"
            }
        }
        return rows
    }

    /**
     * Ligne compteur : connexion et, si connecté, puissance
     * formatée par l'appelant. Null si l'état est inconnu.
     */
    fun meterLabel(data: TitanLocalData, powerText: String?): String? =
        when (data.meterConnected) {
            true -> if (powerText != null) {
                "Compteur connecté · $powerText"
            } else {
                "Compteur connecté"
            }
            false -> "Compteur non connecté"
            null -> null
        }
}

/**
 * État des LED d'affichage Titan, lu en local (registre 7171
 * « LED light strip enable », doc Indevolt GetData, R) :
 * 0 = éteintes, 1 = allumées. Le 50 % n'existe que
 * chez Indevolt, jamais affiché pour une Titan : un
 * éventuel code 2 est lu comme allumées, sans mention. Le cloud Isypower ne remonte aucun état LED
 * (device/cmd et allBatteries vérifiés : aucun champ LED) :
 * sans lecture locale, l'état est dit inconnu, jamais
 * inventé. Le sélecteur d'écriture 35005 ajouté en
 * v0.3.45-dev a été retiré en v0.3.46-dev (inefficace sur
 * la génération de l'utilisateur, candidat refusé à ne pas
 * réessayer). La commande cloud Stefan
 * (POST yz/battery/led/{sn}, {"value":0|1}) est restée sans
 * effet lu en réel en v0.3.77-dev. Voie prioritaire depuis
 * v0.3.78-dev : écriture locale Indevolt.SetData au point
 * 7265 « Light Setting » (0/1), d'après Khirale
 * (async_set_register_led, f=16) et la doc Indevolt ciblée ;
 * cloud seulement si le local est indisponible ou refusé.
 */
@Serializable
enum class TitanLedMode(val code: Int, val label: String) {
    OFF(0, "Éteintes"),
    ON(1, "Allumées"),
}

/** Voie d'envoi LED demandée (v0.3.78-dev). */
enum class TitanLedRoute(val label: String) {
    /** Local 7265 d'abord, cloud seulement en repli. */
    AUTO_LOCAL_FIRST("local prioritaire, cloud en repli"),
    /** Test Expert indépendant : local seul, aucun repli. */
    LOCAL_ONLY("local seul (test Expert)"),
    /** Test Expert indépendant : cloud seul, aucun local. */
    CLOUD_ONLY("cloud seul (test Expert)"),
}

object TitanLed {
    /** Registre de lecture de l'état LED (GetData, R). */
    const val READ_REGISTER = 7171

    /**
     * Point d'écriture locale LED (SetData, W) : 7265
     * « Light Setting » 0/1 (Khirale + doc Indevolt).
     * Ne pas confondre avec 35005, essayé et inefficace
     * sur la génération de l'utilisateur (v0.3.45/46-dev).
     */
    const val WRITE_REGISTER_LOCAL = 7265

    /** Chemin RPC local exact, même forme que Khirale. */
    fun localSetDataPath(target: Int): String {
        require(target == 0 || target == 1)
        return "/rpc/Indevolt.SetData?config=" +
            "{\"f\":16,\"t\":$WRITE_REGISTER_LOCAL," +
            "\"v\":[$target]}"
    }

    /**
     * Réponse SetData documentée : {"result":true|false}.
     * True = accepté par la Titan, false = refusé,
     * null = réponse illisible (jamais présenté comme succès).
     */
    fun parseLocalSetDataResult(body: String): Boolean? =
        try {
            val root = Json.parseToJsonElement(body).jsonObject
            (root["result"] as? kotlinx.serialization.json
                .JsonPrimitive)?.contentOrNull?.let {
                when (it.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
            }
        } catch (_: Throwable) {
            null
        }

    /**
     * Voie effective du bouton principal : local si la Titan
     * est configurée en Automatique/Local, cloud seulement
     * si le mode choisi est Cloud ou sans config locale.
     */
    fun autoUsesLocal(
        configMode: TitanTransportMode?,
        configEnabled: Boolean,
    ): Boolean = configEnabled &&
        configMode != null &&
        configMode != TitanTransportMode.CLOUD


    /**
     * Bascule LED unique (v0.3.76-dev) : cible opposée à
     * l'état lu. État non remonté : on repart de la dernière
     * commande envoyée par l'app, sinon « allumer » d'abord,
     * sans jamais prétendre connaître l'état réel.
     */
    fun toggleTarget(
        mode: TitanLedMode?,
        lastCommanded: Int?,
    ): Int = when (mode) {
        TitanLedMode.ON -> 0
        TitanLedMode.OFF -> 1
        null -> if (lastCommanded == 1) 0 else 1
    }

    /** Libellé du bouton unique, ou état en cours honnête. */
    fun buttonText(
        mode: TitanLedMode?,
        lastCommanded: Int?,
        pendingTarget: Int?,
    ): String = when {
        pendingTarget != null -> "LED : en cours…"
        toggleTarget(mode, lastCommanded) == 1 ->
            "Allumer les LED"
        else -> "Éteindre les LED"
    }

    /** Titre de confirmation nommant l'action de bascule. */
    fun confirmTitle(target: Int): String =
        if (target == 1) "Allumer les LED" else "Éteindre les LED"

    /**
     * État porté par la couleur du petit bouton (v0.3.77-dev) :
     * état lu en local d'abord, sinon dernière cible envoyée,
     * cible en cours pendant l'envoi/relecture. Null = inconnu,
     * jamais présenté comme un état réel.
     */
    fun buttonState(
        mode: TitanLedMode?,
        lastCommanded: Int?,
        pendingTarget: Int?,
    ): TitanLedMode? = when {
        pendingTarget != null ->
            if (pendingTarget == 1) TitanLedMode.ON
            else TitanLedMode.OFF
        mode != null -> mode
        lastCommanded == 1 -> TitanLedMode.ON
        lastCommanded == 0 -> TitanLedMode.OFF
        else -> null
    }

    /**
     * Diagnostic Expert discret du dernier envoi LED
     * (v0.3.78-dev), sans identifiant : cible, voie utilisée,
     * réponse assainie et lectures locales 7171 successives.
     * Il distingue envoi refusé, envoi accepté sans
     * propagation lue et état confirmé.
     */
    fun diagnostic(
        target: Int,
        routeResponse: String,
        readings: List<String>,
        confirmed: Boolean,
        localAvailable: Boolean,
    ): String {
        val cible = if (target == 1) "allumer" else "éteindre"
        val lectures = when {
            readings.isNotEmpty() -> readings.joinToString(" → ")
            localAvailable -> "aucune lecture locale aboutie"
            else -> "mode local non configuré"
        }
        val verdict = when {
            confirmed -> "état confirmé en local"
            localAvailable ->
                "envoi accepté, état local non confirmé"
            else -> "envoi accepté, état non lisible"
        }
        return "Diagnostic LED : cible $cible · voie : " +
            "$routeResponse · 7171 : $lectures · $verdict."
    }
}

/**
 * Parsing prudent du registre 7171 : seuls les entiers
 * documentés 0, 1 et (si la Titan le remonte) 2 sont
 * retenus ; absent, fractionnaire ou hors plage = null.
 */
fun parseTitanLed(raw: Double?): TitanLedMode? =
    when (raw) {
        0.0 -> TitanLedMode.OFF
        1.0 -> TitanLedMode.ON
        2.0 -> TitanLedMode.ON
        else -> null
    }

/**
 * Micro-onduleur sur prise backup Titan (v0.3.52-dev).
 *
 * Relevé réel de référence : 667 = -154 W (production
 * entrante), 11039 = 1 (mode micro), 11035 = 1 252 Wh
 * aujourd'hui, 11034 = 3 804 Wh cumulés, 2278 = 257 W.
 *
 * Comptage : information nommée HORS total PV, jamais
 * additionnée tant que le contrôle bilan n'a pas prouvé
 * si cette production est déjà incluse dans la charge
 * batterie / la production totale. Le diagnostic Expert
 * compare le résidu bilan AC avec et sans le micro :
 * résidu proche de 0 sans lui = déjà comptée quelque
 * part ; résidu proche de 0 seulement en l'ajoutant =
 * production non comptée, à intégrer ensuite.
 */
object TitanBackup {

    /**
     * Lignes d'affichage, vide si non détecté (aucune
     * mention). Puissance et énergie du jour toujours ;
     * cumul et sortie AC seulement en Expert.
     * [powerText]/[energyText] formatent W et Wh par
     * l'appelant (UI), le domaine ne formate pas.
     */
    fun rows(
        data: TitanLocalData,
        expert: Boolean,
        powerText: (Double) -> String,
        energyText: (Double) -> String,
    ): List<Pair<String, String>> {
        if (!data.backupMicroDetected) return emptyList()
        val rows = mutableListOf<Pair<String, String>>()
        val production = data.backupMicroProductionW
        when {
            production == null -> rows +=
                "Micro-onduleur (prise backup)" to
                "mode micro actif"
            production >= 0.0 -> rows +=
                "Micro-onduleur (prise backup)" to
                powerText(production)
            else -> rows +=
                "Prise backup (consommation)" to
                powerText(-production)
        }
        data.backupMicroDayWh?.let {
            rows += "Énergie micro du jour (lue)" to
                energyText(it)
        }
        if (expert) {
            data.backupMicroTotalWh?.let {
                rows += "Énergie micro cumulée (lue)" to
                    energyText(it)
            }
            data.acOutW?.let {
                rows += "Sortie AC totale (local)" to
                    powerText(it)
            }
        }
        return rows
    }

    /** Production micro totale détectée, W positifs. */
    fun totalProductionW(
        data: List<TitanLocalData>,
    ): Double? {
        val values = data
            .filter { it.error == null }
            .mapNotNull { it.backupMicroProductionW }
        return if (values.isEmpty()) null else values.sum()
    }

    /**
     * Diagnostic bilan : résidu actuel (maison moins
     * sources comptées) et résidu si la production micro
     * était ajoutée aux sources (résidu moins micro). Le plus
     * proche de 0 désigne l'hypothèse, sans trancher à
     * la place de l'utilisateur.
     */
    fun residualWithMicro(
        residualW: Double,
        microProductionW: Double,
    ): Double = residualW - microProductionW

    /** Attente présentée simplement, en une phrase. */
    fun verdictText(
        residualW: Double,
        microProductionW: Double,
    ): String {
        val withMicro = residualWithMicro(
            residualW, microProductionW,
        )
        return when {
            kotlin.math.abs(residualW) <= 100.0 &&
                kotlin.math.abs(withMicro) > 100.0 ->
                "Bilan déjà équilibré sans le micro : " +
                    "sa production semble déjà comptée."
            kotlin.math.abs(withMicro) <= 100.0 &&
                kotlin.math.abs(residualW) > 100.0 ->
                "Bilan équilibré seulement avec le " +
                    "micro : sa production ne semble " +
                    "pas encore comptée."
            else ->
                "Bilan non tranché à cet instant : " +
                    "réessayez micro en pleine " +
                    "production, maison stable."
        }
    }
}
