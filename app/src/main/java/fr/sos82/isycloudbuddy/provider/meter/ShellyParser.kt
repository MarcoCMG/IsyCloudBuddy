package fr.sos82.isycloudbuddy.provider.meter

import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterPhase
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parseurs Shelly Smart Meter, d'après la documentation officielle
 * Shelly (shelly-api-docs.shelly.cloud) — faits d'API seulement.
 *
 * Local Gen2/Gen3 (Pro 3EM, EM Mini…) :
 * - GET /rpc/EM.GetStatus?id=0 : a/b/c_act_power (W signés,
 *   positif = consommation/import), total_act_power, tensions,
 *   courants, facteurs de puissance, fréquence par phase.
 * - GET /rpc/EMData.GetStatus?id=0 : a/b/c_total_act_energy (Wh
 *   import) et a/b/c_total_act_ret_energy (Wh export), totaux.
 * - Monophasé EM1 (EM Mini) : /rpc/EM1.GetStatus?id=0 (act_power,
 *   voltage, current, pf, freq) et EM1Data.GetStatus
 *   (total_act_energy / total_act_ret_energy en Wh).
 * Local Gen1 (Shelly EM) : GET /status, emeters[] {power W signé,
 * total Wh import, total_returned Wh export, voltage}.
 * Cloud : POST https://<serveur>/device/status (auth_key + id),
 * data.device_status : emeters[] (Gen1) ou em:0 / emdata:0 (Gen2).
 *
 * Signe : positif = import quand la pince est dans le sens
 * documenté ; l'inversion déclarée par l'utilisateur est appliquée
 * par l'appelant, jamais devinée ici.
 */
object ShellyParser {

    private val json = Json { ignoreUnknownKeys = true }

    private fun parse(text: String): JsonObject =
        json.parseToJsonElement(text).jsonObject

    private fun JsonObject?.num(key: String): Double? =
        this?.get(key)?.jsonPrimitive?.doubleOrNull

    private fun JsonObject?.str(key: String): String? =
        this?.get(key)?.jsonPrimitive?.contentOrNull

    private fun JsonObject?.obj(key: String): JsonObject? =
        this?.get(key) as? JsonObject

    /** EM.GetStatus (+ EMData.GetStatus optionnel) Gen2/Gen3.
     *  [clamp] seul : cette phase fait foi, les autres deviennent
     *  des lignes mesurées hors bilan (v0.3.16). Phase choisie
     *  absente de la réponse mais total présent : total repris
     *  avec gridClampApplied=false, dit à l'écran. */
    fun parseEm(
        statusText: String,
        dataText: String?,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val st = parse(statusText)
        val data = dataText?.let { runCatching { parse(it) }.getOrNull() }
        val phases = listOf("a", "b", "c").mapIndexedNotNull { idx, p ->
            val power = st.num("${p}_act_power") ?: return@mapIndexedNotNull null
            MeterPhase(
                name = "Phase ${p.uppercase()}",
                powerW = power,
                voltageV = st.num("${p}_voltage"),
                currentA = st.num("${p}_current"),
                powerFactor = st.num("${p}_pf"),
                clampIndex = idx,
                importTotalKwh = data?.num("${p}_total_act_energy")
                    ?.div(1000.0),
                exportTotalKwh = data?.num("${p}_total_act_ret_energy")
                    ?.div(1000.0),
            )
        }
        val totalImportWh = data?.num("total_act")
            ?: phases.mapNotNull { it.importTotalKwh }
                .sumOrNull()?.times(1000.0)
        val totalExportWh = data?.num("total_act_ret")
            ?: phases.mapNotNull { it.exportTotalKwh }
                .sumOrNull()?.times(1000.0)
        val totalPower = st.num("total_act_power")
            ?: phases.mapNotNull { it.powerW }.sumOrNull()
        val selected = phases.firstOrNull { it.clampIndex == clamp.index }
        val single = clamp != ShellyGridClamp.TOTAL && selected != null
        // Diagnostic Expert (v0.3.17) : profil, champ export
        // choisi, somme des phases vs total de l'appareil avec
        // écart — pour trancher sur le matériel, sans série.
        val phaseExportSum = phases.mapNotNull { it.exportTotalKwh }
            .sumOrNull()
        val deviceExportTotal = data?.num("total_act_ret")
            ?.div(1000.0)
        val exportField = when {
            single -> listOf("a", "b", "c")[clamp.index] +
                "_total_act_ret_energy (Wh)"
            deviceExportTotal != null -> "total_act_ret (Wh)"
            phaseExportSum != null ->
                "somme a/b/c_total_act_ret_energy (Wh, " +
                    "total_act_ret absent)"
            else -> "aucun champ export lu"
        }
        val gapText = if (phaseExportSum != null &&
            deviceExportTotal != null
        ) {
            " · somme phases export " +
                fmtKwh(phaseExportSum) + " vs total_act_ret " +
                fmtKwh(deviceExportTotal) + " (écart " +
                fmtKwh(phaseExportSum - deviceExportTotal) + ")"
        } else {
            ""
        }
        return MeterData(
            sourceId = sourceId,
            kind = MeterSourceKind.SHELLY,
            label = label,
            gridPowerW = if (single) selected?.powerW else totalPower,
            importTotalKwh = if (single) {
                selected?.importTotalKwh
            } else {
                totalImportWh?.div(1000.0)
            },
            exportTotalKwh = if (single) {
                selected?.exportTotalKwh
            } else {
                totalExportWh?.div(1000.0)
            },
            phases = phases,
            voltageV = (selected ?: phases.firstOrNull())?.voltageV,
            currentA = if (single) {
                selected?.currentA
            } else {
                st.num("total_current")
            },
            frequencyHz = st.num(
                listOf("a", "b", "c").getOrElse(
                    if (single) clamp.index else 0,
                ) { "a" } + "_freq",
            ) ?: st.num("a_freq"),
            fetchedAtMs = fetchedAtMs,
            gridClamp = clamp,
            gridClampApplied = clamp == ShellyGridClamp.TOTAL || single,
            triphase = true,
            lineMeters = if (single) {
                phases.filter { it.clampIndex != clamp.index }
                    .map { line ->
                        line.copy(
                            name = lineNames[line.clampIndex.toString()]
                                ?.takeIf { it.isNotBlank() }
                                ?: line.name,
                        )
                    }
            } else {
                emptyList()
            },
            diagnostic = "Profil EM triphasé · index export : " +
                exportField + gapText,
        )
    }

    /** EM1.GetStatus (+ EM1Data.GetStatus) monophasé Gen2/Gen3. */
    fun parseEm1(
        statusText: String,
        dataText: String?,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
    ): MeterData {
        val st = parse(statusText)
        val data = dataText?.let { runCatching { parse(it) }.getOrNull() }
        val power = st.num("act_power")
        return MeterData(
            sourceId = sourceId,
            kind = MeterSourceKind.SHELLY,
            label = label,
            gridPowerW = power,
            importTotalKwh = data?.num("total_act_energy")?.div(1000.0),
            exportTotalKwh = data?.num("total_act_ret_energy")
                ?.div(1000.0),
            phases = listOf(
                MeterPhase(
                    name = "Phase",
                    powerW = power,
                    voltageV = st.num("voltage"),
                    currentA = st.num("current"),
                    powerFactor = st.num("pf"),
                    clampIndex = 0,
                    importTotalKwh = data?.num("total_act_energy")
                        ?.div(1000.0),
                    exportTotalKwh = data?.num("total_act_ret_energy")
                        ?.div(1000.0),
                ),
            ),
            voltageV = st.num("voltage"),
            currentA = st.num("current"),
            frequencyHz = st.num("freq"),
            powerFactor = st.num("pf"),
            fetchedAtMs = fetchedAtMs,
            diagnostic = "Profil EM1 monophasé · index export : " +
                "total_act_ret_energy (Wh)",
        )
    }

    /**
     * Plusieurs canaux EM1 (EM Gen3 2 pinces, Pro 3EM profil
     * monophase 3 pinces). Total = puissances et index sommés
     * (défaut historique). [clamp] seul : ce canal fait foi, les
     * autres deviennent des lignes mesurées hors bilan (v0.3.16) ;
     * canal choisi absent : total repris, gridClampApplied=false.
     */
    fun parseEm1Channels(
        channels: List<Pair<String, String?>>,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val parsed = channels.mapIndexed { index, (status, data) ->
            parseEm1(status, data, sourceId, label, fetchedAtMs)
                .let { it.copy(phases = it.phases.map { phase ->
                    phase.copy(
                        name = "Pince ${index + 1}",
                        clampIndex = index,
                    )
                }) }
        }
        val phases = parsed.flatMap { it.phases }
        val selected = parsed.getOrNull(clamp.index)
        val single = clamp != ShellyGridClamp.TOTAL && selected != null
        return MeterData(
            sourceId = sourceId,
            kind = MeterSourceKind.SHELLY,
            label = label,
            gridPowerW = if (single) {
                selected?.gridPowerW
            } else {
                parsed.mapNotNull { it.gridPowerW }.sumOrNull()
            },
            importTotalKwh = if (single) {
                selected?.importTotalKwh
            } else {
                parsed.mapNotNull { it.importTotalKwh }.sumOrNull()
            },
            exportTotalKwh = if (single) {
                selected?.exportTotalKwh
            } else {
                parsed.mapNotNull { it.exportTotalKwh }.sumOrNull()
            },
            phases = phases,
            voltageV = (selected ?: parsed.firstOrNull())?.voltageV,
            frequencyHz = (selected ?: parsed.firstOrNull())
                ?.frequencyHz,
            fetchedAtMs = fetchedAtMs,
            gridClamp = clamp,
            gridClampApplied = clamp == ShellyGridClamp.TOTAL || single,
            triphase = false,
            lineMeters = if (single) {
                phases.filter { it.clampIndex != clamp.index }
                    .map { line ->
                        line.copy(
                            name = lineNames[line.clampIndex.toString()]
                                ?.takeIf { it.isNotBlank() }
                                ?: line.name,
                        )
                    }
            } else {
                emptyList()
            },
            diagnostic = "Profil EM1 monophasé · " +
                parsed.size + " canal(aux) · index export : " +
                if (single) {
                    "total_act_ret_energy du canal " +
                        (clamp.index + 1) + " (Wh)"
                } else {
                    "somme total_act_ret_energy des canaux (Wh)"
                },
        )
    }

    /** /status Gen1 : emeters[] (1 ou 2 pinces). Même règle
     *  pince réseau / lignes qu'en Gen2 (v0.3.16). */
    fun parseGen1(
        statusText: String,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val root = parse(statusText)
        val emeters = (root["emeters"] as? JsonArray)
            ?.filterIsInstance<JsonObject>().orEmpty()
        val phases = emeters.mapIndexed { index, em ->
            MeterPhase(
                name = "Pince ${index + 1}",
                powerW = em.num("power"),
                voltageV = em.num("voltage"),
                powerFactor = em.num("pf"),
                clampIndex = index,
                importTotalKwh = em.num("total")?.div(1000.0),
                exportTotalKwh = em.num("total_returned")?.div(1000.0),
            )
        }
        val selected = phases.getOrNull(clamp.index)
        val single = clamp != ShellyGridClamp.TOTAL && selected != null
        return MeterData(
            sourceId = sourceId,
            kind = MeterSourceKind.SHELLY,
            label = label,
            gridPowerW = if (single) {
                selected?.powerW
            } else {
                phases.mapNotNull { it.powerW }.sumOrNull()
            },
            importTotalKwh = if (single) {
                selected?.importTotalKwh
            } else {
                phases.mapNotNull { it.importTotalKwh }.sumOrNull()
            },
            exportTotalKwh = if (single) {
                selected?.exportTotalKwh
            } else {
                phases.mapNotNull { it.exportTotalKwh }.sumOrNull()
            },
            phases = phases,
            voltageV = (selected ?: phases.firstOrNull())?.voltageV,
            model = root.obj("device")?.str("type"),
            firmware = root.str("fw") ?: root.obj("update")?.str("old_version"),
            fetchedAtMs = fetchedAtMs,
            gridClamp = clamp,
            gridClampApplied = clamp == ShellyGridClamp.TOTAL || single,
            triphase = false,
            lineMeters = if (single) {
                phases.filter { it.clampIndex != clamp.index }
                    .map { line ->
                        line.copy(
                            name = lineNames[line.clampIndex.toString()]
                                ?.takeIf { it.isNotBlank() }
                                ?: line.name,
                        )
                    }
            } else {
                emptyList()
            },
            diagnostic = "Profil Gen1 emeters · index export : " +
                "total_returned (Wh)",
        )
    }

    /**
     * Réponse Shelly Cloud /device/status :
     * {"isok":true,"data":{"online":true,"device_status":{...}}}.
     * Gen2 : clés "em:0" / "emdata:0" / "em1:0" / "em1data:0" ;
     * Gen1 : "emeters":[...]. Hors ligne = erreur explicite.
     */
    fun parseCloud(
        text: String,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val root = parse(text)
        val data = root.obj("data")
        if (root["isok"]?.jsonPrimitive?.contentOrNull == "false") {
            val errors = root["errors"]?.toString() ?: "erreur inconnue"
            throw IllegalArgumentException(
                "Shelly Cloud a refusé la lecture : $errors. " +
                    "Vérifiez la clé d'autorisation, le serveur et " +
                    "l'identifiant d'appareil.",
            )
        }
        if (data?.get("online")?.jsonPrimitive?.contentOrNull == "false") {
            throw IllegalArgumentException(
                "Shelly hors ligne selon le cloud Shelly.",
            )
        }
        val status = data?.obj("device_status")
            ?: throw IllegalArgumentException(
                "Réponse Shelly Cloud illisible (device_status absent).",
            )
        return parseCloudStatus(status, sourceId, label, fetchedAtMs, clamp, lineNames)
    }

    /**
     * Réponse Shelly Cloud v2 (recommandée, v1 dépréciée) :
     * POST /v2/devices/api/get -> [{id, online, status:{...}}].
     */
    fun parseCloudV2(
        text: String,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val root = json.parseToJsonElement(text)
        val first = (root as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw IllegalArgumentException(
                "Réponse Shelly Cloud v2 illisible.",
            )
        if (first["online"]?.jsonPrimitive?.contentOrNull == "false") {
            throw IllegalArgumentException(
                "Shelly hors ligne selon le cloud Shelly.",
            )
        }
        val status = first.obj("status")
            ?: throw IllegalArgumentException(
                "Réponse Shelly Cloud v2 sans statut.",
            )
        return parseCloudStatus(status, sourceId, label, fetchedAtMs, clamp, lineNames)
    }

    private fun parseCloudStatus(
        status: JsonObject,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        status.obj("em:0")?.let { em ->
            val parsed = parseEm(
                em.toString(), status.obj("emdata:0")?.toString(),
                sourceId, label, fetchedAtMs, clamp, lineNames,
            )
            return parsed.copy(
                diagnostic = "Cloud em:0/emdata:0 · " +
                    (parsed.diagnostic ?: ""),
            )
        }
        val em1Channels = (0..2).mapNotNull { id ->
            status.obj("em1:$id")?.let { em1 ->
                em1.toString() to status.obj("em1data:$id")?.toString()
            }
        }
        if (em1Channels.isNotEmpty()) {
            val parsed = parseEm1Channels(
                em1Channels, sourceId, label, fetchedAtMs,
                clamp, lineNames,
            )
            return parsed.copy(
                diagnostic = "Cloud em1/em1data · " +
                    (parsed.diagnostic ?: ""),
            )
        }
        if (status["emeters"] != null) {
            val parsed = parseGen1(
                status.toString(), sourceId, label, fetchedAtMs,
                clamp, lineNames,
            )
            return parsed.copy(
                diagnostic = "Cloud emeters · " +
                    (parsed.diagnostic ?: ""),
            )
        }
        throw IllegalArgumentException(
            "Aucune mesure compteur dans la réponse Shelly Cloud : " +
                "cet appareil n'est peut-être pas un Smart Meter.",
        )
    }

    /** /rpc/Shelly.GetDeviceInfo : modèle, firmware, série (masquée). */
    fun parseDeviceInfo(text: String): Triple<String?, String?, String?> {
        val root = runCatching { parse(text) }.getOrNull()
            ?: return Triple(null, null, null)
        return Triple(
            root.str("app") ?: root.str("model"),
            root.str("fw_id") ?: root.str("ver"),
            root.str("id"),
        )
    }

    /** Résultat d'une lecture d'historique GetData (v0.3.17). */
    data class HistoryDayResult(
        val importKwh: Double,
        val exportKwh: Double,
        /** Fin de couverture (epoch s, fin de dernière période). */
        val coveredUntilSec: Long,
        /** Début de la première période sommée (epoch s). */
        val firstRowStartSec: Long,
        /** `next_record_ts` de l'appareil : reprise du chunk
         *  suivant quand la réponse est découpée. */
        val nextRecordTs: Long?,
        /** Clés énergie présentes dans la réponse. */
        val energyKeysPresent: List<String>,
        /** Clés réellement sommées pour import / export. */
        val importKeysUsed: List<String>,
        val exportKeysUsed: List<String>,
        val rowCount: Int,
    )

    private fun fmtKwh(kwh: Double): String =
        String.format(java.util.Locale.FRANCE, "%.2f kWh", kwh)

    /**
     * Historique interne EMData/EM1Data (GetData, v0.3.10) :
     * enregistrements par période (60 s en général), valeurs en Wh
     * PAR période (pas des index cumulés), clés nommées dans
     * `keys`. Somme des périodes du jour demandé : c'est l'énergie
     * du jour LUE chez l'appareil, même si l'app n'était pas
     * ouverte à minuit. Null si illisible/incomplet.
     *
     * Forme réelle EMData (doc Shelly) : les clés d'historique
     * sont PAR PHASE (a/b/c_total_act_energy,
     * a/b/c_total_act_ret_energy, …), sans total_act/
     * total_act_ret ; EM1Data : total_act_energy /
     * total_act_ret_energy par canal. Réponse découpée en
     * chunks quand elle est trop grande : `next_record_ts`
     * donne la reprise, suivie par l'appelant (v0.3.17 : avant,
     * 8 chunks maximum pouvaient tronquer la journée avant les
     * heures d'injection, d'où une injection du jour nulle).
     * Valeurs export négatives : le sens est déjà porté par la
     * clé *_ret_*, on prend la valeur absolue par période.
     */
    fun parseHistoryDay(
        text: String,
        dayStartSec: Long,
        nowSec: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
    ): HistoryDayResult? {
        val root = runCatching { parse(text) }.getOrNull() ?: return null
        val keys = (root["keys"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: return null
        fun indices(names: List<String>): List<Int> =
            names.mapNotNull { name ->
                keys.indexOf(name).takeIf { it >= 0 }
            }
        // Première clé présente seulement parmi les alias d'un
        // même total : total_act ET total_act_energy présents
        // ne doivent jamais être additionnés (double comptage).
        fun firstIndex(vararg names: String): List<Int> =
            names.firstNotNullOfOrNull { name ->
                keys.indexOf(name).takeIf { it >= 0 }
            }?.let { listOf(it) } ?: emptyList()
        val phaseLetter = listOf("a", "b", "c")
            .getOrNull(clamp.index)
        var importIdx: List<Int>
        var exportIdx: List<Int>
        if (clamp != ShellyGridClamp.TOTAL && phaseLetter != null) {
            // EM1 : le canal est choisi par l'appelant et cet
            // appel arrive en TOTAL ; une pince seule ici exige
            // donc ses clés par phase, sinon null.
            // Pince seule : ses clés par phase uniquement ;
            // absentes = null, jamais le total déguisé.
            importIdx = indices(
                listOf("${phaseLetter}_total_act_energy"),
            )
            exportIdx = indices(
                listOf("${phaseLetter}_total_act_ret_energy"),
            )
            if (importIdx.isEmpty() && exportIdx.isEmpty()) return null
        } else {
            importIdx = firstIndex("total_act", "total_act_energy")
            if (importIdx.isEmpty()) {
                importIdx = indices(
                    listOf(
                        "a_total_act_energy", "b_total_act_energy",
                        "c_total_act_energy",
                    ),
                )
            }
            exportIdx = firstIndex(
                "total_act_ret", "total_act_ret_energy",
            )
            if (exportIdx.isEmpty()) {
                exportIdx = indices(
                    listOf(
                        "a_total_act_ret_energy",
                        "b_total_act_ret_energy",
                        "c_total_act_ret_energy",
                    ),
                )
            }
        }
        if (importIdx.isEmpty() && exportIdx.isEmpty()) return null
        val blocks = (root["data"] as? JsonArray)
            ?.filterIsInstance<JsonObject>().orEmpty()
        if (blocks.isEmpty()) return null
        var importWh = 0.0
        var exportWh = 0.0
        var coveredUntil = 0L
        var firstRowStart = Long.MAX_VALUE
        var rowCount = 0
        for (block in blocks) {
            val blockTs = block.num("ts")?.toLong() ?: continue
            val period = block.num("period")?.toLong()
                ?.takeIf { it > 0 } ?: 60L
            val rows = (block["values"] as? JsonArray)
                ?.filterIsInstance<JsonArray>().orEmpty()
            rows.forEachIndexed { i, row ->
                val rowStart = blockTs + i * period
                val rowEnd = rowStart + period
                if (rowEnd <= dayStartSec || rowStart > nowSec) {
                    return@forEachIndexed
                }
                rowCount++
                if (rowStart < firstRowStart) firstRowStart = rowStart
                if (rowEnd > coveredUntil) coveredUntil = rowEnd
                fun sumAt(
                    idxs: List<Int>,
                    absolute: Boolean,
                ): Double = idxs.sumOf { idx ->
                    val v = row.getOrNull(idx)?.jsonPrimitive
                        ?.doubleOrNull ?: 0.0
                    if (absolute) kotlin.math.abs(v) else v
                }
                importWh += sumAt(importIdx, absolute = false)
                exportWh += sumAt(exportIdx, absolute = true)
            }
        }
        if (rowCount == 0) return null
        val energyKeys = keys.filter { key ->
            key.contains("total_act") || key == "total_act" ||
                key == "total_act_ret"
        }
        return HistoryDayResult(
            importKwh = importWh / 1000.0,
            exportKwh = exportWh / 1000.0,
            coveredUntilSec = coveredUntil,
            firstRowStartSec = firstRowStart,
            nextRecordTs = root.num("next_record_ts")?.toLong(),
            energyKeysPresent = energyKeys,
            importKeysUsed = importIdx.map { keys[it] },
            exportKeysUsed = exportIdx.map { keys[it] },
            rowCount = rowCount,
        )
    }

    private fun List<Double>.sumOrNull(): Double? =
        if (isEmpty()) null else sum()
}
