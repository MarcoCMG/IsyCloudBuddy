package fr.sos82.isycloudbuddy.provider.isypower

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CalendarSlot
import fr.sos82.isycloudbuddy.domain.CloudCurvePoint
import fr.sos82.isycloudbuddy.domain.CloudDayCurve
import fr.sos82.isycloudbuddy.domain.CloudPeriodReport
import fr.sos82.isycloudbuddy.domain.CloudResponseShape
import fr.sos82.isycloudbuddy.domain.BatteryDetail
import fr.sos82.isycloudbuddy.domain.BatteryLink
import fr.sos82.isycloudbuddy.domain.CtChannel
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EvseCmd
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MeterCmd
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PeriodRates
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Parsing des réponses cloud Isypower, champ par champ, d'après le code
 * Python amont (sensor.py / switch.py / number.py / select.py).
 *
 * Formes de réponses observées dans l'amont :
 * - enveloppées `data.records[]` : liste des centrales, page appareils ;
 * - objet direct sans enveloppe : info centrale (power, grid_power, …,
 *   extraData, deviceTypes, lastUpdate), rapport énergie/taux,
 *   composant (pvData[]), Wi-Fi (rssi/wifi/ip), intelligentValue EVSE
 *   (enableGrid/enableBattery), powerDerate EVSE (value), priorité (value) ;
 * - enveloppées `data` : liens batterie, cmd batterie/EVSE, baseInfo
 *   compteur (data.meter_extra), données compteur (data.items[]),
 *   données EVSE (data.ac_power/power), température (data[0].data[].val),
 *   mise à jour (data[] avec sn/needUpgrade), layoutPower (data.data[].extra[]).
 */
object IzyParser {

    // ---------- helpers JSON tolérants (nombres ou chaînes numériques) ----------

    fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    fun JsonObject?.get(key: String): JsonElement? = this?.get(key)

    fun JsonElement?.asDouble(): Double? {
        val prim = this as? JsonPrimitive ?: return null
        prim.doubleOrNull?.let { return it }
        val text = prim.contentOrNull?.trim()?.removeSuffix("%")?.trim() ?: return null
        if (text.isEmpty() || text == "-" || text == "{}") return null
        return text.replace(',', '.').toDoubleOrNull()
    }

    fun JsonElement?.asInt(): Int? = asDouble()?.toInt()
    fun JsonElement?.asLong(): Long? = (this as? JsonPrimitive)?.longOrNull ?: asDouble()?.toLong()
    fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    fun JsonElement?.asBool(): Boolean? {
        val prim = this as? JsonPrimitive ?: return null
        prim.contentOrNull?.let {
            when (it.lowercase()) {
                "true" -> return true
                "false" -> return false
            }
        }
        return prim.doubleOrNull?.let { it != 0.0 }
    }

    /**
     * Déballe une enveloppe éventuelle {code,msg,data:{…}}
     * (v0.3.14) : certaines réponses cloud enveloppent les
     * champs dans `data`, d'autres les donnent à la racine.
     * On descend tant que l'objet ne porte aucun champ métier
     * connu mais un `data` objet. Ne masque rien : si les
     * champs sont à la racine, l'objet est rendu tel quel.
     */
    fun unwrapData(root: JsonElement?): JsonObject? {
        var current = root.obj() ?: return null
        val businessKeys = setOf(
            "meter_energy_p", "total_consumption", "storage_in",
            "power", "battery_power", "pvData", "rssi", "wifi",
            "energy_self_rate", "cover_rate",
            // Rapport période passé (diagnostic terrain
            // 2026-12-13) : champs métier À LA RACINE, data
            // est un tableau vide — ne jamais descendre dedans.
            "energy", "energy_self", "consumption",
            "meter_energy_n", "storage_out", "ev",
        )
        repeat(3) {
            if (current.keys.any { it in businessKeys }) {
                return current
            }
            val inner = current.get("data").obj() ?: return current
            current = inner
        }
        return current
    }

    /** Noms des champs présents (diagnostic, noms seuls). */
    fun fieldNames(root: JsonElement?): Set<String> {
        val names = mutableSetOf<String>()
        var current = root.obj()
        repeat(3) {
            val obj = current ?: return names
            names += obj.keys
            current = obj.get("data").obj()
        }
        return names
    }

    /**
     * Forme d'une réponse pour le diagnostic Expert (v0.3.15) :
     * clés + types, code/msg d'enveloppe, clés d'une ligne type
     * et des items `extra`, noms de canaux `extra[].pv`.
     * Aucune valeur de télémétrie, aucun numéro de série :
     * clés et noms ressemblant à un identifiant (8 chiffres
     * consécutifs ou plus, ou trop longs) sont écartés.
     */
    fun responseShape(
        root: JsonElement?,
        rows: JsonArray? = null,
    ): CloudResponseShape {
        fun safeName(name: String): Boolean =
            name.length in 1..40 &&
                !Regex("\\d{8,}").containsMatchIn(name) &&
                name.all { it.isLetterOrDigit() || it in "_.-" }
        fun typeName(el: JsonElement?): String = when (el) {
            null, JsonNull -> "null"
            is JsonObject -> "objet"
            is JsonArray -> "tableau"
            is JsonPrimitive -> when {
                el.doubleOrNull != null -> "nombre"
                el.contentOrNull == "true" ||
                    el.contentOrNull == "false" -> "booléen"
                else -> "chaîne"
            }
            else -> "autre"
        }
        fun keyTypes(obj: JsonObject?): Map<String, String> =
            obj?.entries
                ?.filter { safeName(it.key) }
                ?.associate { it.key to typeName(it.value) }
                ?: emptyMap()
        val rootObj = root.obj()
        val dataEl = rootObj.get("data")
        val dataObj = dataEl.obj()
        fun envelope(key: String): String? =
            (rootObj.get(key).asString()
                ?: rootObj.get(key).asDouble()?.let {
                    if (it % 1.0 == 0.0) it.toLong().toString()
                    else it.toString()
                }
                ?: dataObj.get(key).asString())
                ?.replace(Regex("\\d{8,}"), "…")
                ?.take(80)
        val rowObjects = rows?.mapNotNull { it.obj() } ?: emptyList()
        val typeRow = rowObjects.firstOrNull {
            !it.get("extra").arr().isNullOrEmpty()
        } ?: rowObjects.firstOrNull()
        val extraItems = rowObjects.flatMap {
            it.get("extra").arr()?.mapNotNull { item -> item.obj() }
                ?: emptyList()
        }
        return CloudResponseShape(
            code = envelope("code"),
            msg = envelope("msg") ?: envelope("message"),
            rootKeys = keyTypes(rootObj),
            dataKeys = keyTypes(dataObj),
            rowCount = rows?.size ?: 0,
            rowKeys = keyTypes(typeRow),
            extraKeys = keyTypes(extraItems.firstOrNull()),
            extraPvNames = extraItems.mapNotNull {
                (it.get("pv").asString() ?: it.get("name").asString())
                    ?.takeIf { name -> safeName(name) }
            }.toSet(),
        )
    }

    // ---------- centrales ----------

    data class StationRecord(val stationId: Long, val name: String, val installedCapacityW: Double?)

    fun parseStations(root: JsonElement?): List<StationRecord> {
        val records = root.obj().get("data").obj().get("records").arr() ?: return emptyList()
        return records.mapNotNull { rec ->
            val o = rec.obj() ?: return@mapNotNull null
            val id = o.get("stationsId").asLong() ?: return@mapNotNull null
            StationRecord(
                stationId = id,
                name = o.get("stationName").asString() ?: "Centrale $id",
                installedCapacityW = o.get("installedCapacity").asDouble(),
            )
        }
    }

    /** Info centrale : puissances instantanées + SOC + extraData + deviceTypes. */
    fun parseLivePower(stationInfo: JsonElement?): LivePower {
        val o = stationInfo.obj() ?: return LivePower()
        return LivePower(
            pvPowerW = o.get("power").asDouble(),
            gridPowerW = o.get("grid_power").asDouble(),
            consumptionW = o.get("consumption").asDouble(),
            batteryPowerW = o.get("battery_power").asDouble(),
            batteryPvPowerW = o.get("battery_pv_power").asDouble(),
            batteryPvStationW = o.get("battery_pv_power").asDouble(),
            evPowerW = o.get("ev_power").asDouble(),
            batterySocPercent = o.get("battery_soc").asDouble(),
            lastUpdate = o.get("lastUpdate").asString(),
        )
    }

    fun parseDeviceTypeNames(stationInfo: JsonElement?): Map<String, String> {
        val types = stationInfo.obj().get("deviceTypes").arr() ?: return emptyMap()
        return types.mapNotNull { entry ->
            val o = entry.obj() ?: return@mapNotNull null
            val value = o.get("value").asString() ?: return@mapNotNull null
            val name = o.get("name").asString() ?: return@mapNotNull null
            value to name
        }.toMap()
    }

    /** Production par période : extraData.production.{day|month|year|all} (kWh). */
    fun parseProductionKwh(stationInfo: JsonElement?, period: Period): Double? =
        stationInfo.obj().get("extraData").obj().get("production").obj()
            .get(period.apiTimeType).asDouble()

    /** Rapport d'une période : énergies (kWh) hors production + taux (%). */
    fun parseReportEnergy(report: JsonElement?, productionKwh: Double?): PeriodEnergy {
        val o = unwrapData(report)
        return PeriodEnergy(
            productionKwh = productionKwh,
            gridImportKwh = o.get("meter_energy_p").asDouble(),
            gridExportKwh = o.get("meter_energy_n").asDouble(),
            consumptionKwh = o.get("total_consumption").asDouble(),
            consumptionFromPvKwh = o.get("consumption").asDouble(),
            batteryChargeKwh = o.get("storage_in").asDouble(),
            batteryDischargeKwh = o.get("storage_out").asDouble(),
            evKwh = o.get("ev").asDouble(),
            selfConsumptionKwh = o.get("energy_self").asDouble(),
        )
    }

    fun parseReportRates(report: JsonElement?): PeriodRates {
        val o = unwrapData(report)
        return PeriodRates(
            coverPercent = o.get("cover_rate").asDouble(),
            batteryChargePercent = o.get("storage_in_rate").asDouble(),
            selfConsumptionPercent = o.get("energy_self_rate").asDouble(),
            gridImportPercent = o.get("meter_energy_p_rate").asDouble(),
            batteryDischargePercent = o.get("storage_out_rate").asDouble(),
            consumptionFromPvPercent = o.get("consumption_rate").asDouble(),
            gridExportPercent = o.get("meter_energy_n_rate").asDouble(),
            evPercent = o.get("ev_rate").asDouble(),
        )
    }

    /**
     * Rapport cloud d'une période passée (v0.3.12) : mêmes champs
     * que la période courante, lus tels quels. La production de la
     * période courante vient d'extraData (info centrale) ; pour une
     * période passée, on cherche un champ production dans le
     * rapport, sinon le total est la somme des répartitions lues
     * (maison + batterie + borne + réseau), libellé comme tel dans
     * l'UI — jamais un chiffre inventé.
     */
    fun parseCloudPeriodReport(
        report: JsonElement?,
        period: Period,
        searchTime: String,
    ): CloudPeriodReport {
        val o = unwrapData(report)
        // `energy` = production de la période, champ racine du
        // rapport (amont statistics.py : energy = Production ;
        // diagnostic terrain 2026-12-13, data tableau vide).
        // Avant v0.3.17 il n'était pas lu : le total retombait
        // sur la somme des répartitions, libellée à tort.
        val productionField = listOf(
            "energy", "production", "total_production",
            "pv_energy", "generation", "total_generation", "pv",
        ).firstNotNullOfOrNull { key -> o.get(key).asDouble() }
        val base = parseReportEnergy(report, productionField)
        val split = listOf(
            base.consumptionFromPvKwh, base.batteryChargeKwh,
            base.evKwh, base.gridExportKwh,
        )
        val production = productionField
            ?: if (split.all { it == null }) null
            else split.sumOf { it ?: 0.0 }
        return CloudPeriodReport(
            period = period,
            searchTime = searchTime,
            energy = base.copy(productionKwh = production),
            rates = parseReportRates(report),
            productionReadFromField = productionField != null,
            fieldNames = fieldNames(report),
            shape = responseShape(report),
        )
    }

    /**
     * Courbe du jour lue dans le cloud (layoutPower à une date,
     * v0.3.12). Structure connue de l'amont : `data.data[]`, chaque
     * ligne porte un nœud `extra[]` (CT). Les champs de puissance
     * par ligne ne sont pas documentés dans l'amont : lecture
     * tolérante par synonymes (mêmes noms que l'info centrale :
     * power, battery_power, ev_power, consumption, grid_power,
     * battery_soc), heure lue dans time/date/… ou déduite de
     * l'ordre des lignes sur la journée. Valeurs en W ; si toutes
     * les puissances du jour sont ≤ 50, elles sont en kW (axe de
     * l'application officielle) et converties.
     */
    fun parseLayoutCurve(
        layoutPower: JsonElement?,
        date: java.time.LocalDate,
        zone: java.time.ZoneId,
    ): CloudDayCurve {
        val dayStartMs = date.atStartOfDay(zone).toInstant()
            .toEpochMilli()
        val directRows = layoutRows(layoutPower)
        val rows = directRows?.takeIf { it.isNotEmpty() }
            ?: parallelColumnRows(layoutPower)
            ?: directRows
            ?: return CloudDayCurve(
                date.toString(), emptyList(),
                rowCount = 0,
                fieldNames = fieldNames(layoutPower),
                shape = responseShape(layoutPower),
            )
        data class Raw(
            val atMs: Long?,
            val pv: Double?, val battery: Double?, val ev: Double?,
            val consumption: Double?, val grid: Double?,
            val soc: Double?,
            val socByKey: Map<String, Double> = emptyMap(),
            val channels: Map<String, Double> = emptyMap(),
            val directGrid: Double? = null,
        )
        fun firstOf(o: JsonObject?, keys: List<String>): Double? =
            keys.firstNotNullOfOrNull { key -> o.get(key).asDouble() }
        // Séries portées par les items extra[] (v0.3.15) :
        // {pv, deviceSn, dataVal} connus de l'amont. Le nom de
        // canal pv classe la série ; les champs directs de la
        // ligne gardent priorité, extra ne comble que les trous.
        // Aucun numéro de série n'est lu ni conservé ici.
        fun fillFromExtra(
            r: Raw,
            row: JsonObject?,
            inner: JsonObject?,
        ): Raw {
            val items = (inner.get("extra").arr()
                ?: row.get("extra").arr())
                ?.mapNotNull { it.obj() } ?: return r
            if (items.isEmpty()) return r
            var pv = r.pv; var battery = r.battery
            var ev = r.ev; var consumption = r.consumption
            var grid = r.grid; var soc = r.soc
            val socByKey = r.socByKey.toMutableMap()
            val sums = mutableMapOf<String, Double>()
            val channels = r.channels.toMutableMap()
            for (item in items) {
                val name = (item.get("pv").asString()
                    ?: item.get("name").asString()
                    ?: item.get("key").asString())
                    ?.lowercase()?.replace(Regex("[^a-z0-9]"), "")
                    ?: continue
                val value = listOf(
                    "dataVal", "val", "value", "power", "data",
                ).firstNotNullOfOrNull { item.get(it).asDouble() }
                    ?: continue
                val kind = when {
                    name.contains("soc") -> "soc"
                    name.startsWith("pv") ||
                        name.contains("solar") ||
                        name.contains("production") ||
                        name.contains("generation") -> "pv"
                    name.contains("battery") ||
                        name.contains("storage") ||
                        name.contains("batterie") -> "battery"
                    name.startsWith("ev") ||
                        name.contains("chargeur") ||
                        name.contains("wallbox") -> "ev"
                    name.contains("consumption") ||
                        name.contains("consommation") ||
                        name.contains("load") ||
                        name.contains("home") ||
                        name.contains("maison") -> "consumption"
                    name.contains("grid") ||
                        name.contains("meter") ||
                        name.contains("reseau") ||
                        name.contains("network") ||
                        name.startsWith("ct") -> "grid"
                    else -> null
                } ?: continue
                if (kind == "soc") {
                    val rank = name.filter { it.isDigit() }
                        .toIntOrNull()
                    if (rank != null && rank in 1..6) {
                        socByKey.putIfAbsent("batterie-$rank", value)
                    }
                    if (soc == null) soc = value
                } else {
                    sums[kind] = (sums[kind] ?: 0.0) + value
                    // Canal ct brut conservé (v0.3.48) : les
                    // rôles mono/tri s'appliquent à l'affichage.
                    if (name in listOf("ct1", "ct2", "ct3")) {
                        channels[name] = value
                    }
                }
            }
            // v0.3.47 : les canaux extra font foi pour PV et
            // réseau. Un champ direct de ligne à 0 (grid_power
            // non alimenté dans cette forme) écrasait la somme
            // des pinces ct* : réseau cloud figé à 0 alors que
            // ct2/ct3 portaient les vraies valeurs.
            if (sums.containsKey("pv")) pv = sums["pv"]
            if (battery == null) battery = sums["battery"]
            if (ev == null) ev = sums["ev"]
            if (consumption == null) consumption = sums["consumption"]
            if (sums.containsKey("grid")) grid = sums["grid"]
            return r.copy(
                pv = pv, battery = battery, ev = ev,
                consumption = consumption, grid = grid, soc = soc,
                socByKey = socByKey,
                channels = channels,
            )
        }
        // Descripteur de série (forme réelle 2026-12-13) :
        // data = {data:[lignes], key, lineType, name, unit},
        // lignes {extra, time, val}, extra {dataFlag, dataVal,
        // deviceSn, pv} canaux pv1..pv4 (chaînes PV) et
        // ct2/ct3 (pinces compteur). Production = somme pv*,
        // réseau = somme ct* (signe compteur, positif =
        // import comme grid_power). `val` n'est mappé que si
        // le descripteur nomme la série ; sinon il est ignoré
        // plutôt que deviné. SOC absent de cette forme : dit
        // dans l'UI, jamais fabriqué.
        val descriptorObj = layoutPower.obj().get("data").obj()
        val descriptorName = descriptorObj.get("name").asString()
            ?: descriptorObj.get("key").asString()
        val descriptorUnit = descriptorObj.get("unit").asString()
        val seriesDescriptor = listOfNotNull(
            descriptorName, descriptorUnit,
        ).joinToString(" · ").ifEmpty { null }
        val valKind = descriptorName?.lowercase()
            ?.replace(Regex("[^a-z0-9]"), "")?.let { n ->
                when {
                    n.contains("soc") -> "soc"
                    n.startsWith("pv") || n.contains("solar") ||
                        n.contains("production") ||
                        n.contains("generation") -> "pv"
                    n.contains("battery") ||
                        n.contains("storage") -> "battery"
                    n.startsWith("ev") ||
                        n.contains("chargeur") -> "ev"
                    n.contains("consumption") ||
                        n.contains("consommation") ||
                        n.contains("load") ||
                        n.contains("maison") -> "consumption"
                    n.contains("grid") || n.contains("meter") ||
                        n.contains("reseau") -> "grid"
                    else -> null
                }
            }
        val channelStats = mutableMapOf<String, Pair<Double, Double>>()
        rows.forEach { row ->
            row.obj().get("extra").arr()?.forEach { item ->
                val o = item.obj() ?: return@forEach
                val name = o.get("pv").asString()?.lowercase()
                    ?: return@forEach
                val v = listOf("dataVal", "val", "value", "power")
                    .firstNotNullOfOrNull { o.get(it).asDouble() }
                    ?: return@forEach
                val cur = channelStats[name]
                channelStats[name] = if (cur == null) {
                    v to v
                } else {
                    minOf(cur.first, v) to maxOf(cur.second, v)
                }
            }
        }
        val channelsPresent = rows.flatMap { row ->
            row.obj().get("extra").arr()
                ?.mapNotNull { item ->
                    item.obj().get("pv").asString()?.lowercase()
                } ?: emptyList()
        }.toSet()
        val raw = rows.mapIndexed { index, row ->
            val o = row.obj()
            val inner = o.get("data").obj() ?: o
            Raw(
                atMs = parseLayoutTimeMs(inner, date, zone)
                    ?: parseLayoutTimeMs(o, date, zone),
                pv = firstOf(
                    inner,
                    listOf(
                        "power", "pv_power", "pvPower", "production",
                        "solar_power", "pv",
                    ),
                ),
                battery = firstOf(
                    inner,
                    listOf(
                        "battery_power", "batteryPower",
                        "storage_power", "battery",
                    ),
                ),
                ev = firstOf(
                    inner,
                    listOf("ev_power", "evPower", "charge_power", "ev"),
                ),
                consumption = firstOf(
                    inner,
                    listOf(
                        "consumption", "consumption_power",
                        "load_power", "home_power",
                    ),
                ),
                grid = firstOf(
                    inner,
                    listOf(
                        "grid_power", "gridPower", "meter_power",
                        "grid",
                    ),
                ),
                soc = firstOf(
                    inner,
                    listOf("battery_soc", "batterySoc", "soc"),
                ),
                socByKey = socByBattery(inner),
            ).let { r ->
                fillFromExtra(r.copy(directGrid = r.grid), o, inner)
            }
                .let { r ->
                    val v = inner.get("val").asDouble()
                        ?: o.get("val").asDouble()
                    if (v == null || valKind == null) {
                        r
                    } else {
                        when (valKind) {
                            "pv" -> if (r.pv == null) {
                                r.copy(pv = v)
                            } else r
                            "battery" -> if (r.battery == null) {
                                r.copy(battery = v)
                            } else r
                            "ev" -> if (r.ev == null) {
                                r.copy(ev = v)
                            } else r
                            "consumption" ->
                                if (r.consumption == null) {
                                    r.copy(consumption = v)
                                } else r
                            "grid" -> if (r.grid == null) {
                                r.copy(grid = v)
                            } else r
                            "soc" -> if (r.soc == null) {
                                r.copy(soc = v)
                            } else r
                            else -> r
                        }
                    }
                }
                .let { r ->
                if (r.atMs != null) r else r.copy(
                    atMs = dayStartMs +
                        (index.toLong() * 24 * 3600_000L /
                            maxOf(1, rows.size)),
                )
            }
        }.filter {
            it.pv != null || it.battery != null || it.ev != null ||
                it.consumption != null || it.grid != null ||
                it.soc != null
        }
        val maxPower = raw.flatMap {
            listOfNotNull(it.pv, it.battery, it.ev, it.consumption, it.grid) +
                it.channels.values
        }.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0
        val scale = if (maxPower in 0.001..50.0) 1000.0 else 1.0
        val points = raw.map { r ->
            CloudCurvePoint(
                atMs = r.atMs ?: dayStartMs,
                pvW = r.pv?.times(scale),
                batteryW = r.battery?.times(scale),
                evW = r.ev?.times(scale),
                consumptionW = r.consumption?.times(scale),
                gridW = r.grid?.times(scale),
                socPercent = r.soc,
                channelsW = r.channels.mapValues {
                    it.value * scale
                },
                directGridW = r.directGrid?.times(scale),
            )
        }.sortedBy { it.atMs }
        val socSeries = mutableMapOf<String, MutableList<Pair<Long, Double>>>()
        raw.forEach { r ->
            val atMs = r.atMs ?: return@forEach
            r.socByKey.forEach { (key, value) ->
                socSeries.getOrPut(key) { mutableListOf() }
                    .add(atMs to value)
            }
        }
        return CloudDayCurve(
            date.toString(), points,
            rowCount = rows.size,
            fieldNames = rows.flatMap {
                it.obj()?.keys ?: emptySet()
            }.toSet() + fieldNames(layoutPower),
            socSeriesByKey = socSeries.mapValues { (_, v) ->
                v.sortedBy { it.first }
            },
            shape = responseShape(layoutPower, rows),
            channelsPresent = channelsPresent,
            seriesDescriptor = seriesDescriptor,
            channelStats = channelStats,
        )
    }

    /**
     * Forme colonne (v0.3.15) : tableaux parallèles
     * `time[]` + séries nommées, ou `series[]` d'objets
     * {name, data[]/values[]} (paires [heure, valeur]
     * tolérées). Convertie en lignes synthétiques aux clés
     * canoniques pour repasser dans le même parseur.
     */
    fun parallelColumnRows(root: JsonElement?): JsonArray? {
        val timeKeys = listOf(
            "time", "times", "date", "dates", "x", "labels",
            "label", "hour", "hours",
        )
        val seriesKeys = mapOf(
            "power" to "power", "pv_power" to "power",
            "pvPower" to "power", "production" to "power",
            "solar_power" to "power", "pv" to "power",
            "battery_power" to "battery_power",
            "batteryPower" to "battery_power",
            "storage_power" to "battery_power",
            "ev_power" to "ev_power", "evPower" to "ev_power",
            "consumption" to "consumption",
            "load_power" to "consumption",
            "grid_power" to "grid_power",
            "gridPower" to "grid_power",
            "meter_power" to "grid_power",
            "battery_soc" to "battery_soc", "soc" to "battery_soc",
        )
        fun classify(name: String): String? {
            val n = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            return when {
                n.contains("soc") -> "battery_soc"
                n.startsWith("pv") || n.contains("solar") ||
                    n.contains("production") -> "power"
                n.contains("battery") || n.contains("storage") ->
                    "battery_power"
                n.startsWith("ev") || n.contains("chargeur") ->
                    "ev_power"
                n.contains("consumption") ||
                    n.contains("consommation") || n.contains("load") ||
                    n.contains("home") -> "consumption"
                n.contains("grid") || n.contains("meter") ||
                    n.contains("reseau") || n.startsWith("ct") ->
                    "grid_power"
                else -> null
            }
        }
        val queue = ArrayDeque<Pair<JsonElement, Int>>()
        if (root != null) queue.add(root to 0)
        while (queue.isNotEmpty()) {
            val (element, depth) = queue.removeFirst()
            if (depth > 4) continue
            val obj = element.obj()
            if (obj != null) {
                val times = timeKeys.firstNotNullOfOrNull {
                    obj.get(it).arr()?.takeIf { a -> a.isNotEmpty() }
                }
                val columns = mutableMapOf<String, JsonArray>()
                for ((key, canonical) in seriesKeys) {
                    val arr = obj.get(key).arr()
                    if (arr != null && arr.isNotEmpty()) {
                        columns.putIfAbsent(canonical, arr)
                    }
                }
                // series[] : {name, data[]} éventuellement paires.
                val seriesArr = obj.get("series").arr()
                val pairTimes = mutableListOf<JsonElement>()
                if (seriesArr != null) {
                    for (entry in seriesArr) {
                        val so = entry.obj() ?: continue
                        val name = so.get("name").asString()
                            ?: so.get("key").asString() ?: continue
                        val canonical = classify(name) ?: continue
                        val data = so.get("data").arr()
                            ?: so.get("values").arr()
                            ?: so.get("value").arr() ?: continue
                        if (data.isEmpty()) continue
                        val firstPair = data.firstOrNull().arr()
                        if (firstPair != null && firstPair.size >= 2) {
                            if (pairTimes.isEmpty()) {
                                data.forEach { pair ->
                                    pair.arr()?.firstOrNull()
                                        ?.let { pairTimes.add(it) }
                                }
                            }
                            columns.putIfAbsent(
                                canonical,
                                JsonArray(data.mapNotNull {
                                    it.arr()?.getOrNull(1)
                                }),
                            )
                        } else {
                            columns.putIfAbsent(canonical, data)
                        }
                    }
                }
                val effectiveTimes = times
                    ?: pairTimes.takeIf { it.isNotEmpty() }
                        ?.let { JsonArray(it) }
                if (columns.isNotEmpty() &&
                    (effectiveTimes != null || seriesArr != null)
                ) {
                    val count = maxOf(
                        effectiveTimes?.size ?: 0,
                        columns.values.maxOfOrNull { it.size } ?: 0,
                    )
                    if (count > 0) {
                        return JsonArray((0 until count).map { i ->
                            buildJsonObject {
                                effectiveTimes?.getOrNull(i)
                                    ?.let { put("time", it) }
                                for ((canonical, arr) in columns) {
                                    arr.getOrNull(i)
                                        ?.let { put(canonical, it) }
                                }
                            }
                        })
                    }
                }
                obj.values.forEach { queue.add(it to depth + 1) }
            } else if (element is JsonArray) {
                element.forEach { queue.add(it to depth + 1) }
            }
        }
        return null
    }

    /**
     * Lignes d'une réponse layoutPower, formes tolérées
     * (v0.3.14) : data.data[], data[], racine tableau,
     * data.list/records/rows[], ou premier tableau d'objets
     * portant des champs heure/puissance trouvé en profondeur.
     */
    fun layoutRows(layoutPower: JsonElement?): JsonArray? {
        val root = layoutPower ?: return null
        root.arr()?.let { return it }
        val candidates = listOf(
            root.obj().get("data").obj().get("data").arr(),
            root.obj().get("data").arr(),
            root.obj().get("data").obj().get("list").arr(),
            root.obj().get("data").obj().get("records").arr(),
            root.obj().get("data").obj().get("rows").arr(),
            root.obj().get("list").arr(),
            root.obj().get("records").arr(),
        )
        candidates.firstOrNull { !it.isNullOrEmpty() }?.let {
            return it
        }
        // Recherche en profondeur bornée.
        val queue = ArrayDeque<Pair<JsonElement, Int>>()
        queue.add(root to 0)
        val powerKeys = setOf(
            "power", "battery_power", "consumption", "grid_power",
            "ev_power", "battery_soc", "time", "extra",
        )
        while (queue.isNotEmpty()) {
            val (element, depth) = queue.removeFirst()
            if (depth > 4) continue
            when (element) {
                is JsonArray -> {
                    val objects = element.mapNotNull { it.obj() }
                    if (objects.isNotEmpty() && objects.any { o ->
                            o.keys.any { it in powerKeys }
                        }
                    ) {
                        return element
                    }
                    element.forEach { queue.add(it to depth + 1) }
                }
                is JsonObject -> element.values.forEach {
                    queue.add(it to depth + 1)
                }
                else -> Unit
            }
        }
        return candidates.firstOrNull { it != null }
    }

    /**
     * SOC ventilés par batterie dans une ligne layoutPower, si
     * le cloud les expose (soc1/soc2, battery1_soc, …). Clés
     * stables sans numéro de série. Vide sinon : aucun SOC par
     * batterie inventé.
     */
    private fun socByBattery(
        o: JsonObject?,
    ): Map<String, Double> {
        if (o == null) return emptyMap()
        val result = mutableMapOf<String, Double>()
        for (index in 1..6) {
            val value = listOf(
                "soc$index", "battery${index}_soc",
                "battery_soc$index", "soc_$index",
                "battery${index}Soc",
            ).firstNotNullOfOrNull { key -> o.get(key).asDouble() }
            if (value != null) {
                result["batterie-$index"] = value
            }
        }
        return result
    }

    /** Heure d'une ligne layoutPower, formats tolérés multiples. */
    private fun parseLayoutTimeMs(
        o: JsonObject?,
        date: java.time.LocalDate,
        zone: java.time.ZoneId,
    ): Long? {
        if (o == null) return null
        for (key in listOf(
            "time", "date", "datetime", "createTime", "timestamp",
            "x", "label", "hour",
        )) {
            val el = o.get(key) ?: continue
            el.asDouble()?.let { num ->
                // Epoch ms / s, ou heure décimale du jour.
                return when {
                    num > 1_000_000_000_000.0 -> num.toLong()
                    num > 1_000_000_000.0 -> (num * 1000).toLong()
                    num in 0.0..24.0 -> date.atStartOfDay(zone)
                        .toInstant().toEpochMilli() +
                        (num * 3600_000.0).toLong()
                    else -> null
                }
            }
            val text = el.asString()?.trim() ?: continue
            val patterns = listOf(
                "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm",
                "yyyy/MM/dd HH:mm:ss", "HH:mm:ss", "HH:mm",
            )
            for (pattern in patterns) {
                try {
                    val fmt = java.time.format.DateTimeFormatter
                        .ofPattern(pattern)
                    return if (pattern.startsWith("yyyy")) {
                        java.time.LocalDateTime.parse(text, fmt)
                            .atZone(zone).toInstant().toEpochMilli()
                    } else {
                        date.atTime(
                            java.time.LocalTime.parse(text, fmt),
                        ).atZone(zone).toInstant().toEpochMilli()
                    }
                } catch (e: Exception) {
                    // format suivant
                }
            }
        }
        return null
    }

    /**
     * Stats par appareil à une date (v0.3.12) : composant daté
     * (`component?searchTime=date`, pvData par numéro de série)
     * + canaux CT du layoutPower daté. Énergie du jour lue
     * seulement si un champ l'expose ; sinon null, dit dans
     * l'UI, jamais de zéro inventé.
     */
    fun parseDeviceDayStats(
        component: JsonElement?,
        layoutPower: JsonElement?,
    ): Map<String, fr.sos82.isycloudbuddy.domain.DeviceCloudStat> {
        val bySn = mutableMapOf<
            String,
            fr.sos82.isycloudbuddy.domain.DeviceCloudStat,
            >()
        val list = unwrapData(component).get("pvData").arr() ?: emptyList()
        for (entry in list) {
            val o = entry.obj() ?: continue
            val sn = o.get("sn").asString() ?: continue
            val power = o.get("pvPower").asDouble()
            val energy = listOf(
                "energy", "energyDay", "dayEnergy", "yieldDay",
                "pvEnergy", "kwh",
            ).firstNotNullOfOrNull { key -> o.get(key).asDouble() }
            val current = bySn[sn]
                ?: fr.sos82.isycloudbuddy.domain.DeviceCloudStat()
            bySn[sn] = current.copy(
                pvChainsW = if (power == null) {
                    current.pvChainsW
                } else {
                    (current.pvChainsW ?: 0.0) + power
                },
                pvChainCount = current.pvChainCount +
                    if (power != null) 1 else 0,
                energyDayKwh = if (energy == null) {
                    current.energyDayKwh
                } else {
                    (current.energyDayKwh ?: 0.0) + energy
                },
            )
        }
        parseLayoutCt(layoutPower).forEach { (sn, ct) ->
            val current = bySn[sn]
                ?: fr.sos82.isycloudbuddy.domain.DeviceCloudStat()
            bySn[sn] = current.copy(ctW = ct)
        }
        return bySn
    }

    // ---------- appareils ----------

    fun parseDeviceRecords(devicePage: JsonElement?): List<JsonObject> =
        devicePage.obj().get("data").obj().get("records").arr()
            ?.mapNotNull { it.obj() } ?: emptyList()

    fun deviceSerial(record: JsonObject): String? =
        record.get("sn").asString() ?: record.get("serialNumber").asString()

    fun deviceClusterMode(record: JsonObject): Int? {
        val fromConnect = record.get("connectInfoJson").obj().get("clusterMode").asInt()
        val mode = fromConnect ?: record.get("clusterMode").asInt()
        return mode?.takeIf { it != 0 }
    }

    /** SOC moyen : dataDtos clé "6002", valeur parfois « 4.0% ». */
    fun deviceSocAverage(record: JsonObject): Double? {
        val dtos = record.get("dataDtos").arr() ?: return null
        for (dto in dtos) {
            val o = dto.obj() ?: continue
            if (o.get("key").asString() == "6002") return o.get("value").asDouble()
        }
        return null
    }

    data class WifiInfo(
        val rssiDbm: Double?,
        val ssid: String?,
        val ip: String?,
        val channel: Int?,
    )

    /**
     * Paramètres Wi-Fi d'un appareil (Expert) : signal, SSID,
     * IP, canal si exposé. Enveloppe data tolérée, synonymes
     * lus, rien d'inventé si le cloud ne donne pas le champ.
     */
    fun parseWifi(wifi: JsonElement?): WifiInfo {
        val o = unwrapData(wifi)
        fun firstDouble(keys: List<String>): Double? =
            keys.firstNotNullOfOrNull { o.get(it).asDouble() }
        fun firstString(keys: List<String>): String? =
            keys.firstNotNullOfOrNull { o.get(it).asString() }
        return WifiInfo(
            rssiDbm = firstDouble(
                listOf("rssi", "signal", "wifiRssi", "dbm"),
            ),
            ssid = firstString(
                listOf("wifi", "ssid", "wifiName", "network"),
            ),
            ip = firstString(
                listOf("ip", "ipAddress", "localIp", "address"),
            ),
            channel = firstDouble(
                listOf("channel", "wifiChannel", "chan"),
            )?.toInt(),
        )
    }

    /** Chaînes PV du composant : pvData[] {sn, pv, pvPower}, regroupées par SN. */
    fun parsePvStrings(component: JsonElement?): Map<String, List<PvString>> {
        val list = unwrapData(component).get("pvData").arr() ?: return emptyMap()
        val bySn = mutableMapOf<String, MutableList<PvString>>()
        for (entry in list) {
            val o = entry.obj() ?: continue
            val sn = o.get("sn").asString() ?: continue
            val name = o.get("pv").asString()?.uppercase() ?: continue
            bySn.getOrPut(sn) { mutableListOf() }
                .add(PvString(name, o.get("pvPower").asDouble() ?: 0.0))
        }
        return bySn
    }

    /** CT2/CT3 layoutPower : dernier nœud extra non vide, {pv, deviceSn, dataVal}. */
    fun parseLayoutCt(layoutPower: JsonElement?): Map<String, Map<String, Double>> {
        val rows = layoutRows(layoutPower) ?: return emptyMap()
        var latestExtra: JsonArray? = null
        for (row in rows) {
            val extra = row.obj().get("extra").arr()
            if (!extra.isNullOrEmpty()) latestExtra = extra
        }
        val extra = latestExtra ?: return emptyMap()
        val bySn = mutableMapOf<String, MutableMap<String, Double>>()
        for (item in extra) {
            val o = item.obj() ?: continue
            val name = o.get("pv").asString()?.uppercase() ?: continue
            val sn = o.get("deviceSn").asString() ?: o.get("deviceSN").asString() ?: continue
            val value = o.get("dataVal").asDouble() ?: continue
            bySn.getOrPut(sn) { mutableMapOf() }[name] = value
        }
        return bySn
    }

    /** Température micro-onduleur : data[0].data[-1].val. */
    fun parseDeviceTemperature(temp: JsonElement?): Double? {
        val first = temp.obj().get("data").arr()?.firstOrNull().obj() ?: return null
        val inner = first.get("data").arr() ?: return null
        return inner.lastOrNull().obj().get("val").asDouble()
    }

    /** Mise à jour firmware : data[] {sn, needUpgrade}. */
    fun parseUpgradeBySerial(upgrade: JsonElement?): Map<String, Boolean> {
        val entries = upgrade.obj().get("data").arr() ?: return emptyMap()
        return entries.mapNotNull { entry ->
            val o = entry.obj() ?: return@mapNotNull null
            val sn = o.get("sn").asString() ?: return@mapNotNull null
            sn to (o.get("needUpgrade").asBool() ?: false)
        }.toMap()
    }

    // ---------- batterie ----------

    fun parseBatteryDetail(links: JsonElement?): BatteryDetail? {
        val data = links.obj().get("data").obj() ?: return null
        val charge = data.get("chargeData").obj()
        val discharge = data.get("dischargeData").obj()
        val items = data.get("items").arr()?.mapNotNull { item ->
            val o = item.obj() ?: return@mapNotNull null
            val sn = o.get("sn").asString() ?: return@mapNotNull null
            BatteryLink(
                serial = sn,
                socPercent = o.get("soc").asDouble(),
                energyKwh = o.get("kwh").asDouble(),
                temperatureC = o.get("temp").asDouble(),
            )
        } ?: emptyList()
        return BatteryDetail(
            socPercent = data.get("soc").asDouble(),
            energyKwh = data.get("socKwh").asDouble(),
            temperatureC = data.get("socTemp").asDouble(),
            stateCode = data.get("onlineState").asInt(),
            chargeFromExternalW = charge.get("power1").asDouble(),
            chargeFromPvW = charge.get("power2").asDouble(),
            chargeRemainingMin = charge.get("remainingTime").asDouble(),
            dischargeFromBatteryW = discharge.get("power1").asDouble(),
            dischargeFromPvW = discharge.get("power2").asDouble(),
            dischargeRemainingMin = discharge.get("remainingTime").asDouble(),
            consumptionPowerW = data.get("consumptionPower").asDouble(),
            batteryPowerW = data.get("batteryPower").asDouble(),
            solarSurplusW = data.get("solarPower").asDouble(),
            directSolarW = data.get("pvPower").asDouble(),
            offGridPowerW = data.get("offGridPower").asDouble(),
            links = items,
        )
    }


    /**
     * Forme seule récursive de la réponse device/cmd (v0.3.31,
     * diagnostic Expert, plan §9) : chemins de clés et types,
     * taille des tableaux, RIEN d'autre. Aucune valeur (ni
     * nombre, ni chaîne, ni booléen), aucun numéro de série :
     * les clés ressemblant à un identifiant sont écartées,
     * comme dans [responseShape]. But : relever la forme
     * programme officiel actif puis inactif et voir si les
     * créneaux de planification transitent sous une clé
     * inconnue du parseur actuel.
     */
    fun batteryCmdShape(cmd: JsonElement?): String? {
        val root = cmd.obj() ?: return null
        fun safeName(name: String): Boolean =
            name.length in 1..40 &&
                !Regex("\\d{8,}").containsMatchIn(name) &&
                name.all { it.isLetterOrDigit() || it in "_.-" }
        val lines = mutableListOf<String>()
        fun walk(path: String, el: JsonElement?, depth: Int) {
            if (lines.size >= 400) return
            when (el) {
                null, JsonNull -> lines += "$path : null"
                is JsonObject -> {
                    lines += "$path : objet"
                    if (depth < 6) {
                        el.entries
                            .filter { safeName(it.key) }
                            .sortedBy { it.key }
                            .forEach { (key, value) ->
                                walk("$path.$key", value, depth + 1)
                            }
                    }
                }
                is JsonArray -> {
                    lines += "$path : tableau (${el.size} éléments)"
                    // Forme du premier élément objet seulement :
                    // les suivants ont la même structure.
                    el.firstOrNull { it is JsonObject }?.let {
                        if (depth < 6) walk("$path[]", it, depth + 1)
                    }
                }
                is JsonPrimitive -> lines += "$path : " + when {
                    el.doubleOrNull != null -> "nombre"
                    el.contentOrNull == "true" ||
                        el.contentOrNull == "false" -> "booléen"
                    else -> "chaîne"
                }
                else -> lines += "$path : autre"
            }
        }
        walk("racine", root, 0)
        return "device/cmd, forme seule (clés et types, " +
            "aucune valeur) :\n" + lines.joinToString("\n")
    }

    /**
     * Créneau de l'ancien format `data.calendar` (v0.3.32,
     * lecture seule) : null si l'objet est absent, sinon les
     * valeurs brutes start/end/power (null quand le cloud les
     * renvoie à null, cas calendar_discharge inactif relevé
     * dans la forme seule).
     */
    private fun parseCalendarSlot(el: JsonElement?): CalendarSlot? {
        val o = el.obj() ?: return null
        return CalendarSlot(
            start = o.get("start").asString(),
            end = o.get("end").asString(),
            powerW = o.get("power").asInt(),
        )
    }

    /**
     * Périodes `data.calendarV2[]` (v0.3.32, lecture seule) :
     * valeurs brutes, weekday conservé élément par élément
     * tel quel (nombre, booléen ou chaîne) tant que la
     * sémantique n'est pas confirmée par le relevé réel.
     * Absence du champ = liste vide, comportement inchangé.
     */
    private fun parseCalendarV2(el: JsonElement?): List<CalendarPeriod> =
        el.arr()?.mapNotNull { item ->
            val o = item.obj() ?: return@mapNotNull null
            CalendarPeriod(
                start = o.get("start").asString(),
                end = o.get("end").asString(),
                function = o.get("function").asString(),
                powerW = o.get("power").asInt(),
                weekday = o.get("weekday").arr()?.map { day ->
                    (day as? JsonPrimitive)?.contentOrNull ?: "?"
                } ?: emptyList(),
            )
        } ?: emptyList()

    fun parseBatteryCmd(cmd: JsonElement?, clusterMode: Int?): BatteryCmd? {
        val data = cmd.obj().get("data").obj() ?: return null
        val power = data.get("power").obj()
        val manual = data.get("manual").obj()
        val offGrid = data.get("offGrid").obj()
        val fullCharge = data.get("fullCharge").obj()
        val allBatteries = data.get("allBatteries").arr()
        val calendar = data.get("calendar").obj()
        return BatteryCmd(
            minSocPercent = data.get("min_soc").asInt(),
            hasMeter = data.get("hasMeter").asBool(),
            controlMode = data.get("mode").obj().get("ctr_mode").asInt(),
            manualMode = manual.get("mode").asInt(),
            manualPowerW = manual.get("power").asInt(),
            maxChargePowerW = power.get("max_in_power").asInt(),
            maxDischargePowerW = if (clusterMode == 1000) {
                power.get("cluster_max_out_power").asInt() ?: power.get("max_out_power").asInt()
            } else {
                power.get("max_out_power").asInt()
            },
            batteryCount = allBatteries?.size?.takeIf { it > 0 } ?: 1,
            offGridOpen = offGrid.get("open").asBool(),
            offGridMode = offGrid.get("value").asInt(),
            calibrationOpen = fullCharge.get("open").asBool(),
            calibrationDays = fullCharge.get("days").asInt(),
            calibrationTime = fullCharge.get("time").asString(),
            cmdShape = batteryCmdShape(cmd),
            calendarName = data.get("calendarName").asString(),
            calendarV2 = parseCalendarV2(data.get("calendarV2")),
            calendarCharge = parseCalendarSlot(
                calendar.get("calendar_charge"),
            ),
            calendarDischarge = parseCalendarSlot(
                calendar.get("calendar_discharge"),
            ),
            calendarIntelligent = parseCalendarSlot(
                calendar.get("calendar_intelligent"),
            ),
            httpControlValue = data.get("httpControl").obj()
                .get("value").asInt(),
        )
    }

    // ---------- compteur ----------

    fun parseMeterCmd(baseInfo: JsonElement?): MeterCmd? {
        val extra = baseInfo.obj().get("data").obj().get("meter_extra").obj() ?: return null
        return MeterCmd(
            injectionControl = extra.get("isControl").asBool(),
            feedThresholdW = extra.get("feedThreshold").asInt(),
        )
    }

    fun parseMeterCtChannels(meterData: JsonElement?): List<CtChannel> {
        val items = meterData.obj().get("data").obj().get("items").arr() ?: return emptyList()
        return items.take(3).mapIndexed { index, item ->
            val o = item.obj()
            CtChannel(
                index = index + 1,
                powerW = o.get("power").asDouble(),
                apparentPowerVa = o.get("apparent_power").asDouble(),
                currentA = o.get("current").asDouble(),
                voltageV = o.get("voltage").asDouble(),
                mode = o.get("mode").asInt(),
            )
        }
    }

    // ---------- borne de recharge ----------

    fun parseEvsePowers(evseData: JsonElement?): Pair<Double?, Double?> {
        val data = evseData.obj().get("data").obj()
        return data.get("ac_power").asDouble() to data.get("power").asDouble()
    }

    fun parseEvseCmd(
        cmd: JsonElement?,
        intelligent: JsonElement?,
        derate: JsonElement?,
    ): EvseCmd? {
        val data = cmd.obj().get("data").obj()
        val intel = intelligent.obj()
        val derateObj = derate.obj()
        if (data == null && intel == null && derateObj == null) return null
        return EvseCmd(
            started = data.get("open").asBool(),
            controlMode = data.get("controlMode").asInt(),
            hasMeter = data.get("hasMeter").asBool(),
            chargePowerW = data.get("power").asInt(),
            minPowerW = data.get("min_power").asInt(),
            maxPowerW = data.get("max_power").asInt(),
            powerStepW = data.get("interval").asInt(),
            enableGrid = intel.get("enableGrid").asBool(),
            enableBattery = intel.get("enableBattery").asBool(),
            powerDerateW = derateObj.get("value").asInt(),
        )
    }

    fun parseEvsePriority(priority: JsonElement?): Boolean? =
        priority.obj().get("value").asBool()

    /** Assemble un appareil de base depuis son enregistrement device/page. */
    fun baseDevice(record: JsonObject, typeNames: Map<String, String>): Device? {
        val id = record.get("deviceId").asLong() ?: return null
        val typeCode = record.get("deviceType").asString() ?: "inconnu"
        return Device(
            deviceId = id,
            name = record.get("deviceName").asString() ?: "Appareil $id",
            typeCode = typeCode,
            typeName = typeNames[typeCode],
            serial = deviceSerial(record),
            onlineState = record.get("onlineState").asInt(),
            clusterMode = deviceClusterMode(record),
            softwareVersion = record.get("softwareVersion").asString(),
            socAveragePercent = deviceSocAverage(record),
            placement = if (typeCode.equals("battery", true)) {
                PvPlacement.GROUND
            } else {
                PvPlacement.ROOF
            },
        )
    }
}
