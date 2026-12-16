package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Routeur solaire F1ATB en local (v0.3.30), d'après l'intégration
 * Home Assistant de WillSpecIm `WillSpecIm/Integration-f1atb`
 * (MIT, crédit dans le guide), qui dialogue avec l'API HTTP
 * locale du firmware officiel, sans broker MQTT ni cloud.
 *
 * Formats lus dans le code de référence : les endpoints
 * `/ajax_*` ne renvoient pas du JSON mais du texte délimité par
 * caractères de contrôle (GS sépare les groupes, RS les champs,
 * US les sous-champs) ; seul `/ParaFixe` est du JSON, à
 * préserver intégralement lors d'une écriture `/ParaNew`.
 * Aucune authentification : l'API locale est ouverte sur le
 * réseau domestique, dit honnêtement dans le guide.
 *
 * Énergie routée du jour : le compteur journalier du firmware
 * est sur-compté après coupure (sauts d'horloge au reboot),
 * l'intégration de référence intègre donc la puissance côté
 * client, ce qui suppose un polling continu 24/7. Sur mobile,
 * ouvert par intermittence, l'équivalent robuste est le delta
 * du compteur cumulé à vie (lu, ne reset jamais) par rapport à
 * une base persistée à minuit ; base absente le premier jour =
 * partiel libellé « depuis HH:MM », jamais un total inventé.
 */

/** Configuration non secrète d'un routeur F1ATB local. */
@Serializable
data class F1atbConfig(
    val sourceId: String,
    val label: String,
    /** Adresse locale (IP ou nom d'hôte), sans schéma. */
    val host: String,
    val port: Int = 80,
    val enabled: Boolean = true,
    /** Emplacement libre (ex. Garage), 100 % local. */
    val placement: String? = null,
    /**
     * Puissance max calibrée par action (W à 100 % d'ouverture),
     * clé = index d'action. Stockée côté app uniquement, le
     * firmware n'a pas ce champ (comme la référence).
     */
    val calibratedMaxW: Map<String, Int> = emptyMap(),
    /** Durée de forçage par défaut, minutes (défaut référence 720). */
    val forceMinutes: Int = 720,
)

/** Une action active du routeur (0 = triac, ≥1 = relais). */
data class F1atbAction(
    val index: Int,
    val name: String,
    /** Ouverture instantanée 0–100 %. */
    val openingPercent: Int? = null,
    /**
     * Forçage tOnOff, minutes signées : >0 marche forcée
     * (minutes restantes), <0 arrêt forcé, 0 = Auto.
     */
    val forceMinutesSigned: Int = 0,
    /** Forme d'onde lue dans la config (Actif) ; null = config non lue. */
    val waveform: Int? = null,
    /** Ouverture appliquée en marche forcée (ForceOuvre). */
    val forceOpeningPercent: Int? = null,
    /** Plafond d'ouverture en routage auto (Vmax, 1re période). */
    val autoMaxPercent: Int? = null,
) {
    val isTriac: Boolean get() = index == 0
    val displayName: String
        get() = name.ifBlank {
            if (isTriac) "Triac" else "Relais $index"
        }
}

/** Canal de température configuré sur le routeur. */
data class F1atbTemperature(
    val channel: Int,
    val name: String,
    val celsius: Double? = null,
)

/** Relevé local d'un routeur F1ATB ; error != null = hors ligne. */
data class F1atbData(
    val sourceId: String,
    val label: String,
    val connected: Boolean = false,
    /** Puissance routée vers la charge (W). */
    val routedPowerW: Double? = null,
    /** Soutirée / injectée réseau vues par le routeur (W). */
    val gridImportW: Double? = null,
    val gridExportW: Double? = null,
    /** Énergie routée cumulée à vie, lue (kWh). */
    val routedTotalKwh: Double? = null,
    /**
     * Énergie routée du jour, calculée par delta du compteur
     * cumulé lu (voir en-tête) ; libellée comme telle à l'écran.
     */
    val routedTodayKwh: Double? = null,
    /** Jour partiel : base prise en cours de journée, heure de base. */
    val routedTodaySinceMs: Long? = null,
    val actions: List<F1atbAction> = emptyList(),
    /** Échec de lecture des actions ≠ aucune action active. */
    val actionsError: Boolean = false,
    val temperatures: List<F1atbTemperature> = emptyList(),
    /** Configuration /ParaFixe lue au moins une fois. */
    val configKnown: Boolean = false,
    val routerName: String? = null,
    val firmwareVersion: String? = null,
    /** Système (Expert) : uptime h, RSSI dBm. */
    val uptimeHours: Double? = null,
    val rssiDbm: Double? = null,
    val fetchedAtMs: Long = 0L,
    val error: String? = null,
)

/** Base de minuit du compteur cumulé, persistée par routeur. */
@Serializable
data class F1atbDayBaseline(
    val dateIso: String,
    val totalWh: Double,
    /** Instant de prise de base ; > minuit = jour partiel. */
    val sinceMs: Long,
)

/** Libellés des formes d'onde (Actif), ordre de la référence. */
val F1ATB_WAVEFORM_ORDER = listOf(0, 1, 5, 2, 3, 4)

fun f1atbWaveformLabel(actif: Int?, triac: Boolean): String? =
    when (actif) {
        0 -> "Inactif"
        1 -> if (triac) "Découpe sinus" else "On/Off"
        5 -> "Demi-sinus"
        2 -> "Multi-sinus"
        3 -> "Train de sinus"
        4 -> "PWM"
        else -> null
    }

/** Ouverture (%) pour router [watts] avec un max calibré [maxW]. */
fun f1atbOpeningForWatts(watts: Int, maxW: Int): Int {
    if (maxW <= 0) return 0
    return (watts.toDouble() / maxW * 100).roundToInt()
        .coerceIn(0, 100)
}

/**
 * Énergie du jour par delta du compteur cumulé : retourne
 * (kWh du jour, base à persister). Base d'un autre jour ou
 * compteur reculé (reset) = re-base immédiate, jour partiel.
 */
fun f1atbTodayEnergy(
    totalWh: Double?,
    baseline: F1atbDayBaseline?,
    todayIso: String,
    nowMs: Long,
): Pair<Double?, F1atbDayBaseline?> {
    if (totalWh == null) return null to baseline
    if (baseline == null || baseline.dateIso != todayIso ||
        totalWh < baseline.totalWh
    ) {
        return 0.0 to F1atbDayBaseline(todayIso, totalWh, nowMs)
    }
    return (totalWh - baseline.totalWh) / 1000.0 to baseline
}

// ---------- Parsing des réponses firmware ----------

private const val GS = '\u001D'
private const val RS = '\u001E'
private const val US = '\u001F'

private fun groups(body: String): List<List<String>> =
    body.split(GS).map { it.split(RS) }

private fun List<String>.num(index: Int): Double? =
    getOrNull(index)?.trim()?.toDoubleOrNull()

/** Mesures /ajax_data parsées (champs inconnus ignorés). */
data class F1atbMeasures(
    val routedPowerW: Double? = null,
    val gridImportW: Double? = null,
    val gridExportW: Double? = null,
    /** Compteur cumulé à vie (Wh). */
    val routedTotalWh: Double? = null,
    /** Températures par canal 0..3, position conservée, null si absente. */
    val temperatures: List<Double?> = emptyList(),
)

fun parseF1atbMeasures(body: String): F1atbMeasures? {
    val g = groups(body)
    if (g.size < 3) return null
    val temps = g[0].getOrNull(5)
        ?.split("|")
        ?.map { raw ->
            raw.trim().toDoubleOrNull()?.takeIf { it > -100.0 }
        }
        ?: emptyList()
    return F1atbMeasures(
        routedPowerW = g[2].num(0),
        gridImportW = g[1].num(0),
        gridExportW = g[1].num(1),
        routedTotalWh = g[2].num(6),
        temperatures = temps,
    )
}

/** Actions actives /ajax_etatActions parsées. */
fun parseF1atbActions(body: String): List<F1atbAction> {
    val g = groups(body)
    if (g.size < 4) return emptyList()
    return g.drop(4).mapNotNull { fields ->
        if (fields.size < 4) return@mapNotNull null
        val index = fields[0].trim().toDoubleOrNull()?.toInt()
            ?: return@mapNotNull null
        val openingRaw = fields[2].trim()
        val opening = when {
            openingRaw.equals("On", ignoreCase = true) -> 100
            openingRaw.equals("Off", ignoreCase = true) -> 0
            else -> openingRaw.toDoubleOrNull()?.toInt()
                ?.coerceIn(0, 100)
        }
        F1atbAction(
            index = index,
            name = fields[1].trim(),
            openingPercent = opening,
            forceMinutesSigned = fields[3].trim()
                .toDoubleOrNull()?.toInt() ?: 0,
        )
    }
}

/** Système /ajax_dataESP32 : uptime h, RSSI, IP du routeur. */
data class F1atbSystem(
    val uptimeHours: Double? = null,
    val rssiDbm: Double? = null,
    val ip: String? = null,
)

fun parseF1atbSystem(body: String): F1atbSystem {
    val fields = groups(body).firstOrNull() ?: return F1atbSystem()
    return F1atbSystem(
        uptimeHours = fields.num(0),
        rssiDbm = fields.num(2),
        ip = fields.getOrNull(7)?.split(US)?.firstOrNull()
            ?.trim()?.ifBlank { null },
    )
}

/** Configuration /ParaFixe parsée, arbre complet préservé. */
data class F1atbConfigData(
    /** Document JSON complet, champs inconnus compris. */
    val root: JsonObject,
    val routerName: String? = null,
    val hostname: String? = null,
    val firmwareVersion: String? = null,
    /** Par index d'action : (Actif, ForceOuvre, Vmax 1re période). */
    val actionSettings: Map<Int, Triple<Int?, Int?, Int?>> =
        emptyMap(),
    /** Canaux température configurés : index → nom. */
    val temperatureChannels: Map<Int, String> = emptyMap(),
)

private val f1atbJson = Json { ignoreUnknownKeys = true }

fun parseF1atbConfig(body: String): F1atbConfigData? {
    val root = runCatching {
        f1atbJson.parseToJsonElement(body).jsonObject
    }.getOrNull() ?: return null
    fun str(key: String): String? =
        (root[key] as? JsonPrimitive)?.contentOrNull
            ?.trim()?.ifBlank { null }
    val settings = mutableMapOf<Int, Triple<Int?, Int?, Int?>>()
    (root["Actions"] as? JsonArray)?.forEachIndexed { index, el ->
        val action = el as? JsonObject ?: return@forEachIndexed
        val periods = (action["Periodes"] as? JsonArray)
            ?: (action["Périodes"] as? JsonArray)
        val vmax = ((periods?.firstOrNull() as? JsonObject)
            ?.get("Vmax") as? JsonPrimitive)?.intOrNull
        settings[index] = Triple(
            (action["Actif"] as? JsonPrimitive)?.intOrNull,
            (action["ForceOuvre"] as? JsonPrimitive)?.intOrNull,
            vmax,
        )
    }
    val channels = mutableMapOf<Int, String>()
    for (channel in 0..3) {
        val source = str("Source_Temp$channel")
        if (source != null && source != "tempNo") {
            channels[channel] = str("nomTemperature$channel")
                ?: "Température $channel"
        }
    }
    return F1atbConfigData(
        root = root,
        routerName = str("Routeur"),
        hostname = str("hostname"),
        firmwareVersion = str("VersionStocke"),
        actionSettings = settings,
        temperatureChannels = channels,
    )
}

/**
 * Modifie un champ d'action dans l'arbre /ParaFixe complet et
 * retourne le JSON compact à re-POSTer sur /ParaNew, champs
 * inconnus préservés. [field] : Actif, ForceOuvre ou Vmax
 * (Vmax écrit dans toutes les périodes, comme la référence).
 */
fun f1atbConfigWithActionField(
    root: JsonObject,
    actionIndex: Int,
    field: String,
    value: Int,
): String {
    val actions = (root["Actions"] as? JsonArray)
        ?: JsonArray(emptyList())
    val newActions = JsonArray(actions.mapIndexed { index, el ->
        if (index != actionIndex) return@mapIndexed el
        val action = (el as? JsonObject) ?: JsonObject(emptyMap())
        if (field == "Vmax") {
            val key = when {
                action["Periodes"] != null -> "Periodes"
                action["Périodes"] != null -> "Périodes"
                else -> "Periodes"
            }
            val periods = (action[key] as? JsonArray)
                ?: JsonArray(listOf(JsonObject(emptyMap())))
            val newPeriods = JsonArray(periods.map { periodEl ->
                val period = (periodEl as? JsonObject)
                    ?: JsonObject(emptyMap())
                JsonObject(period + ("Vmax" to JsonPrimitive(value)))
            })
            JsonObject(action + (key to newPeriods))
        } else {
            JsonObject(action + (field to JsonPrimitive(value)))
        }
    })
    return JsonObject(root + ("Actions" to newActions)).toString()
}

/**
 * Empreinte de détection : /ajax_data avec au moins 3 groupes
 * et une puissance routée numérique. Lecture seule.
 */
fun classifyF1atb(body: String): String? {
    val measures = parseF1atbMeasures(body) ?: return null
    if (measures.routedPowerW == null &&
        measures.gridImportW == null
    ) {
        return null
    }
    val routed = measures.routedPowerW
    return if (routed != null) {
        "Routeur F1ATB · ${abs(routed).roundToInt()} W routés"
    } else {
        "Routeur F1ATB"
    }
}

object F1atbCadence {
    /** Polling de la référence : 5 s. */
    const val INTERVAL_MS = 5_000L

    fun nextDelayMs(failures: Int): Long {
        if (failures <= 0) return INTERVAL_MS
        val factor = 1L shl minOf(failures, 4)
        return minOf(INTERVAL_MS * factor, 60_000L)
    }
}
