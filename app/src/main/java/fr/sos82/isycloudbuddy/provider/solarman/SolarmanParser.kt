package fr.sos82.isycloudbuddy.provider.solarman

import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvPanelDetail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Parseur Solarman Cloud OpenAPI (micro-onduleurs Deye), d'après la
 * documentation officielle Solarman (doc.solarmanpv.com) et les noms
 * de champs observés sur micro-onduleurs. Réimplémentation depuis les
 * faits d'API ; aucun code de ha-solarman repris (ce repo est un
 * client local Modbus, pas cloud — voir ARCHITECTURE.md).
 *
 * Pièges gérés : valeurs toujours en chaînes, unité dans le champ
 * `unit` (jamais supposée), clés d'énergies par MPPT inconnues donc
 * repli par nom normalisé, casse variable (`Et_ge0`/`ET_ge0`),
 * enveloppe {code,msg,success} avec code null en succès.
 */
object SolarmanParser {

    private val json = Json { ignoreUnknownKeys = true }

    data class StationRef(val id: Long, val name: String)
    data class DeviceRef(
        val serial: String,
        val deviceId: Long?,
        val deviceType: String?,
    )

    /** Erreur métier Solarman extraite de l'enveloppe, ou null si succès. */
    fun errorOf(text: String): Pair<String?, String?>? {
        val root = runCatching {
            json.parseToJsonElement(text).jsonObject
        }.getOrNull() ?: return "format" to "Réponse Solarman illisible."
        val success = root["success"]?.jsonPrimitive?.contentOrNull
            ?.toBooleanStrictOrNull()
        if (success == true) return null
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        val msg = root["msg"]?.jsonPrimitive?.contentOrNull
        return code to msg
    }

    fun parseToken(text: String): Pair<String, Long>? {
        val root = json.parseToJsonElement(text).jsonObject
        val token = root.str("access_token") ?: return null
        val expiresSec = root.str("expires_in")?.toLongOrNull() ?: 3600L
        return token to expiresSec
    }

    fun parseStations(text: String): List<StationRef> {
        val root = json.parseToJsonElement(text).jsonObject
        return (root["stationList"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.mapNotNull { station ->
                val id = station["id"]?.jsonPrimitive?.longOrNull
                    ?: station.str("id")?.toLongOrNull()
                    ?: return@mapNotNull null
                StationRef(id, station.str("name") ?: "Station Solarman")
            }.orEmpty()
    }

    /**
     * Appareils d'une station, filtrés micro-onduleurs/onduleurs :
     * un Deye micro remonte souvent en INVERTER (pas MICRO_INVERTER),
     * le collecteur/logger est exclu (ses données ne produisent rien).
     */
    fun parseDevices(text: String): List<DeviceRef> {
        val root = json.parseToJsonElement(text).jsonObject
        val items = (root["deviceListItems"] as? JsonArray)
            ?: (root["deviceList"] as? JsonArray)
            ?: return emptyList()
        return items.filterIsInstance<JsonObject>().mapNotNull { device ->
            val serial = device.str("deviceSn") ?: return@mapNotNull null
            val type = device.str("deviceType")?.uppercase()
            if (type != null && type !in INVERTER_TYPES) {
                return@mapNotNull null
            }
            DeviceRef(
                serial = serial,
                deviceId = device["deviceId"]?.jsonPrimitive?.longOrNull
                    ?: device.str("deviceId")?.toLongOrNull(),
                deviceType = type,
            )
        }
    }

    private val INVERTER_TYPES = setOf("INVERTER", "MICRO_INVERTER")

    /** Détail micro-onduleur depuis une réponse currentData. */
    fun parseCurrentData(text: String, fallbackSerial: String): MicroInverterDetail {
        val root = json.parseToJsonElement(text).jsonObject
        val entries = (root["dataList"] as? JsonArray)
            ?.filterIsInstance<JsonObject>().orEmpty()
            .map { entry ->
                Entry(
                    key = entry.str("key")?.lowercase(),
                    name = entry.str("name")?.lowercase()
                        ?.replace('_', ' ')?.trim(),
                    value = entry.str("value"),
                    unit = entry.str("unit"),
                )
            }

        fun byKey(vararg keys: String): Entry? =
            entries.firstOrNull { it.key in keys }
        fun byName(vararg names: String): Entry? =
            entries.firstOrNull { it.name in names }
        fun power(entry: Entry?): Double? = entry?.converted("W")
        fun energy(entry: Entry?): Double? = entry?.converted("kWh")

        val panels = (1..4).mapNotNull { n ->
            val dcPower = power(byKey("dp$n") ?: byName("dc power pv$n"))
            val voltage = byKey("dv$n") ?: byName("dc voltage pv$n")
            val current = byKey("dc$n") ?: byName("dc current pv$n")
            val day = energy(
                byName("daily production $n", "daily production pv$n"),
            )
            val total = energy(
                byName("total production $n", "total production pv$n"),
            )
            if (dcPower == null && voltage == null && day == null &&
                total == null
            ) {
                null
            } else {
                PvPanelDetail(
                    name = "PV$n",
                    powerW = dcPower,
                    yieldDayKwh = day,
                    yieldTotalKwh = total,
                    voltageV = voltage?.converted("V"),
                    currentA = current?.converted("A"),
                )
            }
        }

        val state = root["deviceState"]?.jsonPrimitive?.contentOrNull
            ?.toIntOrNull()
        return MicroInverterDetail(
            name = "Micro-onduleur Deye",
            serial = root.str("deviceSn") ?: fallbackSerial,
            model = byName("rated power")?.converted("W")
                ?.let { "Deye ${it.toInt()} W" },
            // 1 = en ligne, 2 = alerte, 3 = hors ligne (la nuit, un
            // micro-onduleur sans DC est hors ligne, pas en panne).
            online = when (state) {
                1, 2 -> true
                3 -> false
                else -> null
            },
            powerW = power(
                byKey("apo_t1") ?: byName(
                    "total ac output power (active)",
                    "total ac output power",
                ),
            ) ?: panels.mapNotNull { it.powerW }.sumOrNull(),
            yieldDayKwh = energy(
                byKey("etdy_ge1") ?: byName(
                    "daily production (active)", "daily production",
                ),
            ) ?: panels.mapNotNull { it.yieldDayKwh }.sumOrNull(),
            yieldTotalKwh = energy(
                byKey("et_ge0") ?: byName(
                    "total production (active)",
                    "cumulative production (active)",
                    "total production",
                ),
            ) ?: panels.mapNotNull { it.yieldTotalKwh }.sumOrNull(),
            temperatureC = (byKey("inv_t0", "t_rdt1") ?: byName(
                "temperature-inverter", "ac radiator temp",
            ))?.converted("°C"),
            panels = panels,
        )
    }

    private data class Entry(
        val key: String?,
        val name: String?,
        val value: String?,
        val unit: String?,
    ) {
        /** Valeur numérique convertie dans [expectedUnit] si besoin. */
        fun converted(expectedUnit: String): Double? {
            val number = value?.replace(',', '.')?.toDoubleOrNull()
                ?: return null
            val unit = unit?.replace("℃", "°C")?.trim()
            if (unit.isNullOrEmpty() || unit == expectedUnit) return number
            return when (unit to expectedUnit) {
                "kW" to "W", "kWh" to "Wh" -> number * 1000.0
                "W" to "kW", "Wh" to "kWh" -> number / 1000.0
                else -> null
            }
        }
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun List<Double>.sumOrNull(): Double? =
        if (isEmpty()) null else sum()
}
