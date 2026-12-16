package fr.sos82.isycloudbuddy.provider.opendtu

import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvPanelDetail
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parseur de l'API HTTP locale OpenDTU (GET /api/livedata/status),
 * d'après la documentation officielle opendtu.solar/firmware/web_api.
 * Réimplémentation depuis les faits d'API ; aucun code OpenDTU repris
 * (GPL-2.0, client HTTP uniquement).
 *
 * Pièges documentés, gérés ici :
 * - sans `?inv=<serial>`, les blocs AC/DC/INV sont absents : on lit
 *   d'abord la liste, puis le détail de chaque onduleur ;
 * - chaque mesure est un objet {"v": valeur, "u": unité, "d": …} ;
 * - YieldDay est en Wh, YieldTotal en kWh (DC, INV et total) ;
 * - `limit_absolute` vaut -1 quand inconnu ; pas de champ type dans
 *   le livedata ;
 * - la puissance NOMINALE n'est ni `limit_absolute` (limite actuelle :
 *   un 2000 W bridé à 50 % affiche 1000) ni la somme des
 *   `channel[].max_power` (Wp des panneaux déclarés par entrée DC) :
 *   c'est `max_power` de GET /api/limit/status, rapportée par
 *   l'onduleur (DevInfo), 0 tant qu'elle n'est pas encore connue ;
 * - le type/famille (« HMS-1600/1800/2000-4T ») vient de
 *   GET /api/inverter/list ; le préfixe de série ne donne qu'une
 *   plage, jamais la nominale exacte.
 */
object OpenDtuParser {

    private val json = Json { ignoreUnknownKeys = true }

    /** Numéros de série présents dans une réponse livedata (résumé). */
    fun parseSerials(text: String): List<String> {
        val root = json.parseToJsonElement(text).jsonObject
        return root.inverters().mapNotNull { it.str("serial") }
    }

    /**
     * Fusionne la réponse résumé et les réponses détail (?inv=) en un
     * instantané normalisé. Le total vient du bloc `total` du résumé,
     * sinon de la somme des onduleurs.
     */
    fun parse(
        summaryText: String,
        detailTexts: List<String>,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        limitText: String? = null,
        inverterListText: String? = null,
    ): PvConnectorData {
        val summary = json.parseToJsonElement(summaryText).jsonObject
        val detailsBySerial = detailTexts.mapNotNull { text ->
            val root = runCatching {
                json.parseToJsonElement(text).jsonObject
            }.getOrNull() ?: return@mapNotNull null
            root.inverters().firstOrNull()?.let { inv ->
                inv.str("serial")?.let { it to inv }
            }
        }.toMap()

        val limits = parseLimits(limitText)
        val listInfo = parseInverterList(inverterListText)
        val inverters = summary.inverters().map { summaryInv ->
            val serial = summaryInv.str("serial")
            val inv = serial?.let { detailsBySerial[it] } ?: summaryInv
            val base = parseInverter(inv)
            val limit = serial?.let { limits[it] }
            val info = serial?.let { listInfo[it] }
            base.copy(
                model = info?.type,
                nominalPowerW = limit?.maxPowerW,
                limitAbsoluteW = base.limitAbsoluteW
                    ?: limit?.let { l ->
                        val rel = l.limitRelativePercent
                        val max = l.maxPowerW
                        if (rel != null && max != null) {
                            rel * max / 100.0
                        } else {
                            null
                        }
                    },
                limitRelativePercent = base.limitRelativePercent
                    ?: limit?.limitRelativePercent,
                declaredPanelsWp = info?.declaredPanelsWp,
            )
        }

        val total = summary["total"] as? JsonObject
        return PvConnectorData(
            sourceId = sourceId,
            kind = PvSourceKind.OPENDTU,
            label = label,
            totalPowerW = total?.measure("Power", "W")
                ?: inverters.mapNotNull { it.powerW }.sumOrNull(),
            yieldDayKwh = total?.measure("YieldDay", "Wh")?.div(1000.0)
                ?: inverters.mapNotNull { it.yieldDayKwh }.sumOrNull(),
            yieldTotalKwh = total?.measure("YieldTotal", "kWh")
                ?: inverters.mapNotNull { it.yieldTotalKwh }.sumOrNull(),
            inverters = inverters,
            fetchedAtMs = fetchedAtMs,
        )
    }

    private fun parseInverter(inv: JsonObject): MicroInverterDetail {
        val acPhases = (inv["AC"] as? JsonObject)?.values
            ?.filterIsInstance<JsonObject>().orEmpty()
        val invBlock = (inv["INV"] as? JsonObject)?.get("0") as? JsonObject
        val dcBlocks = (inv["DC"] as? JsonObject)?.entries
            ?.sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .orEmpty()

        val panels = dcBlocks.mapIndexed { index, (_, value) ->
            val dc = value as? JsonObject
            PvPanelDetail(
                name = dc?.let { (it["name"] as? JsonObject)?.str("u") }
                    ?.takeIf { it.isNotBlank() }
                    ?: "Panneau ${index + 1}",
                powerW = dc?.measure("Power", "W"),
                yieldDayKwh = dc?.measure("YieldDay", "Wh")?.div(1000.0),
                yieldTotalKwh = dc?.measure("YieldTotal", "kWh"),
                voltageV = dc?.measure("Voltage", "V"),
                currentA = dc?.measure("Current", "A"),
            )
        }

        val reachable = inv.bool("reachable")
        return MicroInverterDetail(
            name = inv.str("name")?.takeIf { it.isNotBlank() }
                ?: "Micro-onduleur Hoymiles",
            serial = inv.str("serial"),
            model = null, // Non exposé par livedata : jamais inventé.
            online = reachable,
            powerW = acPhases.mapNotNull { it.measure("Power", "W") }
                .sumOrNull()
                ?: panels.mapNotNull { it.powerW }.sumOrNull(),
            yieldDayKwh = invBlock?.measure("YieldDay", "Wh")?.div(1000.0)
                ?: acPhases.mapNotNull { it.measure("YieldDay", "Wh") }
                    .sumOrNull()?.div(1000.0)
                ?: panels.mapNotNull { it.yieldDayKwh }.sumOrNull(),
            yieldTotalKwh = invBlock?.measure("YieldTotal", "kWh")
                ?: acPhases.mapNotNull { it.measure("YieldTotal", "kWh") }
                    .sumOrNull()
                ?: panels.mapNotNull { it.yieldTotalKwh }.sumOrNull(),
            temperatureC = invBlock?.measure("Temperature", "°C"),
            panels = panels,
            // Limite actuelle, pas la nominale ; -1 = inconnue.
            limitAbsoluteW = inv.num("limit_absolute")
                ?.takeIf { it >= 0 },
            limitRelativePercent = inv.num("limit_relative")
                ?.takeIf { it > 0 },
        )
    }

    private data class LimitInfo(
        val maxPowerW: Double?,
        val limitRelativePercent: Double?,
    )

    private data class ListInfo(
        val type: String?,
        val declaredPanelsWp: Double?,
    )

    /**
     * GET /api/limit/status : {"<serial>": {"limit_relative": 50,
     * "max_power": 2000, "limit_set_status": "Ok"}}. `max_power` est
     * la nominale rapportée par l'onduleur ; 0 = pas encore connue.
     */
    private fun parseLimits(text: String?): Map<String, LimitInfo> {
        if (text.isNullOrBlank()) return emptyMap()
        val root = runCatching {
            json.parseToJsonElement(text).jsonObject
        }.getOrNull() ?: return emptyMap()
        return root.entries.mapNotNull { (serial, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            serial to LimitInfo(
                maxPowerW = obj.num("max_power")?.takeIf { it > 0 },
                limitRelativePercent = obj.num("limit_relative")
                    ?.takeIf { it > 0 },
            )
        }.toMap()
    }

    /**
     * GET /api/inverter/list (admin) : famille `type` et Wp panneaux
     * déclarés par entrée DC (`channel[].max_power`, 0 si non saisi).
     * Optionnel : en lecture seule sans mot de passe, l'appel échoue
     * et on s'en passe.
     */
    private fun parseInverterList(text: String?): Map<String, ListInfo> {
        if (text.isNullOrBlank()) return emptyMap()
        val root = runCatching {
            json.parseToJsonElement(text).jsonObject
        }.getOrNull() ?: return emptyMap()
        val list = (root["inverter"] as? JsonArray)
            ?.filterIsInstance<JsonObject>().orEmpty()
        return list.mapNotNull { inv ->
            val serial = inv.str("serial") ?: return@mapNotNull null
            val channels = (inv["channel"] as? JsonArray)
                ?.filterIsInstance<JsonObject>().orEmpty()
            val declared = channels.mapNotNull { it.num("max_power") }
                .filter { it > 0 }
                .sumOrNull()
            serial to ListInfo(
                type = inv.str("type")
                    ?.takeIf { it.isNotBlank() && it != "Unknown" },
                declaredPanelsWp = declared,
            )
        }.toMap()
    }

    private fun JsonObject.num(key: String): Double? =
        this[key]?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.inverters(): List<JsonObject> =
        (this["inverters"] as? JsonArray)
            ?.filterIsInstance<JsonObject>().orEmpty()

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()

    /**
     * Mesure OpenDTU {"v": …, "u": …} : valeur convertie dans l'unité
     * attendue si l'unité déclarée diffère par un préfixe connu
     * (W/kW, Wh/kWh) ; unité inattendue = valeur écartée (null).
     */
    private fun JsonObject.measure(key: String, expectedUnit: String): Double? {
        val node = this[key] as? JsonObject ?: return null
        val value = node["v"]?.jsonPrimitive?.doubleOrNull ?: return null
        val unit = node.str("u") ?: return value
        if (unit == expectedUnit) return value
        return when (unit to expectedUnit) {
            "kW" to "W", "kWh" to "Wh" -> value * 1000.0
            "W" to "kW", "Wh" to "kWh" -> value / 1000.0
            else -> null
        }
    }

    private fun List<Double>.sumOrNull(): Double? =
        if (isEmpty()) null else sum()
}
