package fr.sos82.isycloudbuddy.provider.meter

import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterPhase
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import fr.sos82.isycloudbuddy.provider.ProviderException
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Lecture des compteurs réseau (v0.3.6), lecture seule uniquement.
 *
 * Shelly local : RPC Gen2/Gen3 (EM puis EM1), repli Gen1 /status,
 * auth Digest si mot de passe défini. Shelly Cloud : API officielle
 * documentée (clé d'autorisation + serveur + identifiant, à
 * récupérer dans l'app Shelly), au plus une lecture toutes les
 * 60 s côté app (limite cloud : 1 requête/s par compte, on reste
 * très en dessous).
 *
 * Solarman MR1-D5-W : API locale HTTP JSON port 8080
 * (GET /rpc/Meter.JsonData), d'après l'intégration MIT de Khirale
 * pour le logger MaterFrance. Serveur mono-connexion fragile :
 * requêtes strictement sérialisées (mutex global par adresse),
 * jamais Meter + Sys en parallèle. Aucun endpoint d'écriture
 * n'est jamais appelé. Signe : « active power » positif =
 * soutirage/import, négatif = injection/export.
 */
object MeterProviders {

    private val mr1Mutexes = mutableMapOf<String, Mutex>()
    private val cloudCache = mutableMapOf<String, MeterData>()

    /**
     * Historique du jour lu chez le Shelly (EMData/EM1Data GetData,
     * v0.3.10), relu au plus toutes les 5 min : la réponse du jour
     * complet est volumineuse, inutile à chaque poll de 8 s. Entre
     * deux lectures, le jour avance par le delta d'index depuis la
     * lecture d'historique (quelques minutes, jamais un index brut).
     */
    private data class HistoryCache(
        val dayIso: String,
        val fetchedAtMs: Long,
        val importKwh: Double,
        val exportKwh: Double,
        val indexImportKwh: Double?,
        val indexExportKwh: Double?,
        /** Jour lu par ligne mesurée (index de pince -> import/export). */
        val lineDayKwh: Map<Int, Pair<Double, Double>> = emptyMap(),
        val lineIndexKwh: Map<Int, Pair<Double?, Double?>> =
            emptyMap(),
        val diagnostic: String? = null,
    )

    /** Jour lu chez l'appareil : pince réseau + lignes (v0.3.16). */
    data class HistorySums(
        val grid: Pair<Double, Double>,
        val lines: Map<Int, Pair<Double, Double>> = emptyMap(),
        /** Diagnostic Expert : clés, couverture, réponses. */
        val diagnostic: String? = null,
    )

    private val historyCache = mutableMapOf<String, HistoryCache>()
    private const val HISTORY_REFRESH_MS = 5 * 60_000L
    private const val SHELLY_CLOUD_MIN_INTERVAL_MS = 60_000L

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // ---------- Shelly local ----------

    suspend fun fetchShellyLocal(
        sourceId: String,
        label: String,
        host: String,
        port: Int,
        password: String?,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val now = System.currentTimeMillis()
        suspend fun get(path: String): String = LocalHttpClient.get(
            host, port, path,
            username = "admin", password = password,
            deviceLabel = "Shelly",
        )
        // Gen2/Gen3 triphasé (Pro 3EM…), puis monophasé (EM Mini…),
        // puis Gen1. Un 404/400 RPC = composant absent, on essaie
        // le suivant ; une erreur d'auth ou réseau remonte telle
        // quelle (pas de faux repli qui masquerait la cause).
        val em = runCatching { get("/rpc/EM.GetStatus?id=0") }
        em.getOrNull()?.let { status ->
            val data = runCatching { get("/rpc/EMData.GetStatus?id=0") }
                .getOrNull()
            val info = runCatching { get("/rpc/Shelly.GetDeviceInfo") }
                .getOrNull()
            val (model, firmware, serial) = info?.let {
                ShellyParser.parseDeviceInfo(it)
            } ?: Triple(null, null, null)
            val parsed = ShellyParser.parseEm(
                status, data, sourceId, label, now, clamp, lineNames,
            ).copy(model = model, firmware = firmware, serial = serial)
            return withDeviceHistory(sourceId, parsed) { dayStart, nowSec ->
                fetchEmHistory({ path -> get(path) }, clamp, dayStart, nowSec)
            }
        }
        if (em.exceptionOrNull() is ProviderException.Authentication ||
            em.exceptionOrNull() is ProviderException.Unreachable
        ) {
            throw em.exceptionOrNull()!!
        }
        // EM1 : 1 canal (EM Mini), 2 (EM Gen3) ou 3 (Pro 3EM
        // profil monophase). On lit les canaux présents, sommés.
        val em1Channels = mutableListOf<Pair<String, String?>>()
        var em1Error: Throwable? = null
        for (id in 0..2) {
            val result = runCatching { get("/rpc/EM1.GetStatus?id=$id") }
            val status = result.getOrNull()
            if (status == null) {
                em1Error = result.exceptionOrNull()
                break
            }
            val data = runCatching {
                get("/rpc/EM1Data.GetStatus?id=$id")
            }.getOrNull()
            em1Channels += status to data
        }
        if (em1Channels.isNotEmpty()) {
            val info = runCatching { get("/rpc/Shelly.GetDeviceInfo") }
                .getOrNull()
            val (model, firmware, serial) = info?.let {
                ShellyParser.parseDeviceInfo(it)
            } ?: Triple(null, null, null)
            val parsed = ShellyParser.parseEm1Channels(
                em1Channels, sourceId, label, now, clamp, lineNames,
            ).copy(model = model, firmware = firmware, serial = serial)
            val channelIds = em1Channels.indices.toList()
            return withDeviceHistory(sourceId, parsed) { dayStart, nowSec ->
                fetchEm1History(
                    { path -> get(path) }, channelIds, clamp,
                    dayStart, nowSec,
                )
            }
        }
        if (em1Error is ProviderException.Authentication ||
            em1Error is ProviderException.Unreachable
        ) {
            throw em1Error
        }
        val gen1 = get("/status")
        val parsed = ShellyParser.parseGen1(gen1, sourceId, label, now, clamp, lineNames)
        if (parsed.gridPowerW == null) {
            throw ProviderException.Service(
                "Aucune mesure compteur à cette adresse : est-ce " +
                    "bien un Shelly Smart Meter (Pro 3EM, EM Mini, EM) ?",
            )
        }
        return parsed
    }

    /**
     * Jour lu dans l'historique interne du Shelly depuis minuit
     * (EMData/EM1Data GetData) : prioritaire sur le delta d'index
     * calculé côté app, car l'appareil a enregistré même app
     * fermée. Échec ou historique absent = relevé inchangé, le
     * delta robuste prend le relais en aval. Lecture seule.
     */
    private suspend fun withDeviceHistory(
        sourceId: String,
        data: MeterData,
        fetch: suspend (dayStartSec: Long, nowSec: Long) ->
            HistorySums?,
    ): MeterData {
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val nowMs = System.currentTimeMillis()
        // Cache par pince choisie : basculer le choix ne sert
        // jamais le jour d'une autre pince (v0.3.16).
        val cacheKey = sourceId + "|" + data.gridClamp.name
        val cached = historyCache[cacheKey]
        val fresh = cached != null &&
            cached.dayIso == today.toString() &&
            nowMs - cached.fetchedAtMs < HISTORY_REFRESH_MS
        val entry = if (fresh) {
            cached
        } else {
            val dayStartSec = today.atStartOfDay(zone)
                .toEpochSecond()
            val sums = runCatching {
                fetch(dayStartSec, nowMs / 1000)
            }.getOrNull() ?: return data
            // Garde-fou : un historique qui renverrait des index
            // cumulés au lieu d'énergies par période donnerait un
            // jour absurde ; on refuse et le delta fera foi.
            val hoursToday = (nowMs / 1000 - dayStartSec) / 3600.0
            val cap = 40.0 * maxOf(hoursToday, 0.25) + 2.0
            val all = listOf(sums.grid) + sums.lines.values
            if (all.any {
                    it.first > cap || it.second > cap ||
                        it.first < 0 || it.second < 0
                }
            ) {
                return data
            }
            HistoryCache(
                dayIso = today.toString(),
                fetchedAtMs = nowMs,
                importKwh = sums.grid.first,
                exportKwh = sums.grid.second,
                indexImportKwh = data.importTotalKwh,
                indexExportKwh = data.exportTotalKwh,
                lineDayKwh = sums.lines,
                lineIndexKwh = data.lineMeters.associate {
                    it.clampIndex to
                        (it.importTotalKwh to it.exportTotalKwh)
                },
                diagnostic = sums.diagnostic,
            ).also { historyCache[cacheKey] = it }
        }
        fun advance(
            historyKwh: Double,
            indexNow: Double?,
            indexAtFetch: Double?,
        ): Double = if (indexNow != null && indexAtFetch != null) {
            historyKwh + (indexNow - indexAtFetch).coerceAtLeast(0.0)
        } else {
            historyKwh
        }
        return data.copy(
            importDayKwh = advance(
                entry.importKwh, data.importTotalKwh,
                entry.indexImportKwh,
            ),
            exportDayKwh = advance(
                entry.exportKwh, data.exportTotalKwh,
                entry.indexExportKwh,
            ),
            dayFromDevice = true,
            diagnostic = listOfNotNull(
                data.diagnostic, entry.diagnostic,
            ).joinToString(" · ").ifEmpty { null },
            lineMeters = data.lineMeters.map { line ->
                val day = entry.lineDayKwh[line.clampIndex]
                    ?: return@map line
                val idx = entry.lineIndexKwh[line.clampIndex]
                line.copy(
                    importDayKwh = advance(
                        day.first, line.importTotalKwh, idx?.first,
                    ),
                    exportDayKwh = advance(
                        day.second, line.exportTotalKwh, idx?.second,
                    ),
                    dayFromDevice = true,
                )
            },
        )
    }

    /** Historique EM triphasé : pince réseau + lignes, lus dans
     *  les clés par phase du même GetData (v0.3.16). */
    private suspend fun fetchEmHistory(
        get: suspend (String) -> String,
        clamp: ShellyGridClamp,
        dayStartSec: Long,
        nowSec: Long,
    ): HistorySums? {
        val gridFetch = fetchHistoryBlocks(
            get, "EMData", listOf(0), dayStartSec, nowSec, clamp,
        ) ?: return null
        val grid = gridFetch.sums
        val lines = mutableMapOf<Int, Pair<Double, Double>>()
        if (clamp != ShellyGridClamp.TOTAL) {
            for (other in ShellyGridClamp.entries) {
                if (other == ShellyGridClamp.TOTAL || other == clamp) {
                    continue
                }
                fetchHistoryBlocks(
                    get, "EMData", listOf(0), dayStartSec, nowSec,
                    other,
                )?.let { lines[other.index] = it.sums }
            }
        }
        return HistorySums(grid, lines, gridFetch.diagnostic)
    }

    /** Historique EM1 : un GetData par canal ; total = somme des
     *  canaux, pince seule = son canal, autres = lignes. */
    private suspend fun fetchEm1History(
        get: suspend (String) -> String,
        channelIds: List<Int>,
        clamp: ShellyGridClamp,
        dayStartSec: Long,
        nowSec: Long,
    ): HistorySums? {
        val perChannel = mutableMapOf<Int, Pair<Double, Double>>()
        var diagnostic: String? = null
        for (id in channelIds) {
            fetchHistoryBlocks(
                get, "EM1Data", listOf(id), dayStartSec, nowSec,
            )?.let {
                perChannel[id] = it.sums
                if (diagnostic == null) diagnostic = it.diagnostic
            }
        }
        if (perChannel.isEmpty()) return null
        if (clamp == ShellyGridClamp.TOTAL) {
            return HistorySums(
                perChannel.values.fold(0.0 to 0.0) { acc, v ->
                    (acc.first + v.first) to (acc.second + v.second)
                },
                diagnostic = diagnostic,
            )
        }
        val grid = perChannel[clamp.index] ?: return null
        return HistorySums(
            grid,
            perChannel.filterKeys { it != clamp.index },
            diagnostic,
        )
    }

    /** Résultat d'une lecture GetData complète (v0.3.17). */
    data class HistoryFetch(
        val sums: Pair<Double, Double>,
        val diagnostic: String,
        val coveredUntilSec: Long,
        val requests: Int,
    )

    /**
     * Somme GetData sur [dayStartSec, nowSec], par tranches de
     * 3 h et en suivant le découpage de l'appareil
     * (`next_record_ts`, sinon fin de couverture) sans double
     * comptage. V0.3.17 : avant, une seule fenêtre journée
     * entière avec 8 chunks maximum — si l'appareil découpe en
     * petits morceaux, la couverture s'arrêtait le matin et
     * l'injection du jour restait nulle alors que le compteur
     * Isypower, lui, voyait l'export de l'après-midi. Plafond
     * de sécurité 200 réponses, progression strictement
     * croissante exigée à chaque reprise.
     */
    suspend fun fetchHistoryBlocks(
        get: suspend (String) -> String,
        component: String,
        ids: List<Int>,
        dayStartSec: Long,
        nowSec: Long,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
    ): HistoryFetch? {
        var importKwh = 0.0
        var exportKwh = 0.0
        var any = false
        var requests = 0
        var firstStart = Long.MAX_VALUE
        var coveredUntil = 0L
        var keysPresent: List<String> = emptyList()
        var importKeys: List<String> = emptyList()
        var exportKeys: List<String> = emptyList()
        for (id in ids) {
            var cursor = dayStartSec
            var channelAny = false
            while (cursor < nowSec - 60 && requests < 200) {
                val windowEnd = minOf(cursor + 3 * 3600L, nowSec)
                var windowCursor = cursor
                var progressed = false
                while (windowCursor < windowEnd - 60 &&
                    requests < 200
                ) {
                    requests++
                    val text = get(
                        "/rpc/$component.GetData?id=$id" +
                            "&ts=$windowCursor&end_ts=$windowEnd",
                    )
                    val parsed = ShellyParser.parseHistoryDay(
                        text, windowCursor, windowEnd, clamp,
                    ) ?: break
                    importKwh += parsed.importKwh
                    exportKwh += parsed.exportKwh
                    channelAny = true
                    progressed = true
                    if (parsed.firstRowStartSec < firstStart) {
                        firstStart = parsed.firstRowStartSec
                    }
                    if (parsed.coveredUntilSec > coveredUntil) {
                        coveredUntil = parsed.coveredUntilSec
                    }
                    if (keysPresent.isEmpty()) {
                        keysPresent = parsed.energyKeysPresent
                        importKeys = parsed.importKeysUsed
                        exportKeys = parsed.exportKeysUsed
                    }
                    // Reprise : next_record_ts de l'appareil,
                    // sinon fin de couverture ; jamais en arrière.
                    val next = maxOf(
                        parsed.nextRecordTs ?: 0L,
                        parsed.coveredUntilSec,
                    )
                    if (next <= windowCursor) break
                    windowCursor = next
                }
                if (!progressed) break
                cursor = maxOf(windowEnd, windowCursor)
            }
            if (channelAny) any = true
        }
        if (!any) return null
        fun clock(sec: Long): String =
            java.time.Instant.ofEpochSecond(sec)
                .atZone(java.time.ZoneId.systemDefault())
                .format(
                    java.time.format.DateTimeFormatter
                        .ofPattern("HH:mm"),
                )
        val incomplete = coveredUntil < nowSec - 15 * 60L
        val diagnostic = "jour : historique $component GetData" +
            ", clés import " + importKeys.joinToString("+") +
            ", clés export " + exportKeys.joinToString("+") +
            " (clés énergie présentes : " +
            keysPresent.joinToString(",") + ")" +
            ", couverture " +
            (if (firstStart == Long.MAX_VALUE) "?"
             else clock(firstStart)) +
            "–" + clock(coveredUntil) +
            ", $requests réponse(s)" +
            if (incomplete) {
                " — couverture incomplète, jour partiel"
            } else {
                ""
            }
        return HistoryFetch(
            importKwh to exportKwh, diagnostic,
            coveredUntil, requests,
        )
    }

    /**
     * Import/export d'un jour passé LU dans l'historique interne
     * d'un Shelly local (EMData/EM1Data GetData, v0.3.11) : couvre
     * aussi les jours antérieurs à l'installation de l'app, dans la
     * limite de la mémoire de l'appareil. Null si l'appareil ne
     * connaît pas ce jour (historique absent ou trop ancien) :
     * jamais de valeur inventée. Lecture seule.
     */
    suspend fun fetchShellyHistoryDay(
        host: String,
        port: Int,
        password: String?,
        date: java.time.LocalDate,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
    ): Pair<Double, Double>? {
        val zone = java.time.ZoneId.systemDefault()
        val startSec = date.atStartOfDay(zone).toEpochSecond()
        val endSec = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
        suspend fun get(path: String): String = LocalHttpClient.get(
            host, port, path,
            username = "admin", password = password,
            deviceLabel = "Shelly",
        )
        val em = runCatching { get("/rpc/EM.GetStatus?id=0") }
        val sums = (if (em.isSuccess) {
            fetchHistoryBlocks(
                { path -> get(path) }, "EMData", listOf(0),
                startSec, endSec, clamp,
            )
        } else {
            if (em.exceptionOrNull() is ProviderException.Authentication ||
                em.exceptionOrNull() is ProviderException.Unreachable
            ) {
                throw em.exceptionOrNull()!!
            }
            val channelIds = mutableListOf<Int>()
            for (id in 0..2) {
                if (runCatching { get("/rpc/EM1.GetStatus?id=$id") }
                        .isSuccess
                ) {
                    channelIds += id
                } else {
                    break
                }
            }
            if (channelIds.isEmpty()) return null
            // Pince seule : son canal uniquement, jamais la somme.
            val ids = if (clamp == ShellyGridClamp.TOTAL) {
                channelIds
            } else {
                channelIds.filter { it == clamp.index }
            }
            if (ids.isEmpty()) return null
            fetchHistoryBlocks(
                { path -> get(path) }, "EM1Data", ids,
                startSec, endSec,
            )
        })?.sums ?: return null
        // Même garde-fou que le jour courant : un historique qui
        // renverrait des index cumulés donnerait un jour absurde.
        val cap = 40.0 * 24 + 2.0
        if (sums.first > cap || sums.second > cap ||
            sums.first < 0 || sums.second < 0
        ) {
            return null
        }
        return sums
    }

    // ---------- Shelly Cloud ----------

    suspend fun fetchShellyCloud(
        sourceId: String,
        label: String,
        server: String,
        deviceId: String,
        authKey: String,
        force: Boolean = false,
        clamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
        lineNames: Map<String, String> = emptyMap(),
    ): MeterData {
        val cacheKey = sourceId + "|" + clamp.name
        val cached = cloudCache[cacheKey]
        if (!force && cached != null &&
            System.currentTimeMillis() - cached.fetchedAtMs <
            SHELLY_CLOUD_MIN_INTERVAL_MS
        ) {
            return cached
        }
        val cleanServer = server.trim()
            .removePrefix("https://").removePrefix("http://")
            .trimEnd('/')
        if (cleanServer.isBlank() || deviceId.isBlank() ||
            authKey.isBlank()
        ) {
            throw ProviderException.Service(
                "Cloud Shelly non configuré : renseignez le " +
                    "serveur, l'identifiant d'appareil et la clé " +
                    "d'autorisation (app Shelly → Réglages → " +
                    "Clé d'autorisation cloud).",
            )
        }
        // API v2 recommandée par Shelly (v1 dépréciée) ; repli v1
        // si le serveur ne connaît pas encore v2.
        val v2 = runCatching {
            val text = withContext(Dispatchers.IO) {
                val jsonBody = "{\"ids\":[\"" +
                    deviceId.trim().replace("\"", "") +
                    "\"],\"select\":[\"status\"]}"
                val request = Request.Builder()
                    .url(
                        "https://$cleanServer/v2/devices/api/get" +
                            "?auth_key=" +
                            java.net.URLEncoder.encode(
                                authKey.trim(), "UTF-8",
                            ),
                    )
                    .post(
                        jsonBody.toRequestBody(
                            "application/json".toMediaType(),
                        ),
                    )
                    .build()
                executeCloud(request)
            }
            ShellyParser.parseCloudV2(
                text, sourceId, label, System.currentTimeMillis(),
                clamp, lineNames,
            )
        }
        v2.getOrNull()?.let { return it.also { d -> cloudCache[cacheKey] = d } }
        if (v2.exceptionOrNull() is ProviderException.Unreachable) {
            throw v2.exceptionOrNull()!!
        }
        val text = withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("id", deviceId.trim())
                .add("auth_key", authKey.trim())
                .build()
            executeCloud(
                Request.Builder()
                    .url("https://$cleanServer/device/status")
                    .post(body)
                    .build(),
            )
        }
        return try {
            ShellyParser.parseCloud(
                text, sourceId, label, System.currentTimeMillis(),
                clamp, lineNames,
            ).also { cloudCache[cacheKey] = it }
        } catch (e: IllegalArgumentException) {
            throw ProviderException.Service(
                e.message ?: "Réponse Shelly Cloud illisible.",
            )
        }
    }

    private fun executeCloud(request: Request): String = try {
        http.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ProviderException.Service(
                    "Shelly Cloud a répondu HTTP ${response.code}. " +
                        "Vérifiez le serveur et la clé d'autorisation.",
                )
            }
            payload
        }
    } catch (e: ProviderException) {
        throw e
    } catch (e: IOException) {
        throw ProviderException.Unreachable(
            "Shelly Cloud injoignable. Vérifiez la connexion " +
                "Internet du téléphone.",
            e,
        )
    }

    // ---------- Solarman MR1-D5-W local ----------

    suspend fun fetchMr1Local(
        sourceId: String,
        label: String,
        host: String,
        port: Int,
    ): MeterData {
        val mutex = synchronized(mr1Mutexes) {
            mr1Mutexes.getOrPut(host.lowercase()) { Mutex() }
        }
        return mutex.withLock {
            val text = LocalHttpClient.get(
                host, port, "/rpc/Meter.JsonData",
                deviceLabel = "compteur Solarman MR1",
            )
            parseMr1(text, sourceId, label, System.currentTimeMillis())
        }
    }

    /**
     * GET /rpc/Meter.JsonData : clés parfois avec espace
     * (« active power »), valeurs déjà à l'échelle. Index cumulés
     * total_act_energy (soutiré) / total_act_ret_energy (injecté)
     * en kWh. Aucun champ jour natif : delta d'index local.
     */
    fun parseMr1(
        text: String,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
    ): MeterData {
        val root = try {
            Json { ignoreUnknownKeys = true }
                .parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw ProviderException.Service(
                "Réponse du compteur MR1 illisible : l'API locale " +
                    "HTTP est-elle activée (app Solarman/IzyPower → " +
                    "Appareil → MR1 → Paramètres → API locale → " +
                    "HTTP) et l'adresse est-elle la bonne ?",
            )
        }
        fun num(vararg keys: String): Double? = keys.firstNotNullOfOrNull {
            root[it]?.jsonPrimitive?.doubleOrNull
                ?: root[it]?.jsonPrimitive?.contentOrNull
                    ?.replace(',', '.')?.toDoubleOrNull()
        }
        val power = num("active power", "active_power", "power")
            ?: throw ProviderException.Service(
                "Aucune puissance dans la réponse du compteur MR1 : " +
                    "vérifiez le modèle et l'API locale HTTP.",
            )
        val voltage = num("voltage")
        val current = num("current")
        val pf = num("power factor", "power_factor", "pf")
        return MeterData(
            sourceId = sourceId,
            kind = MeterSourceKind.SOLARMAN_MR1,
            label = label,
            gridPowerW = power,
            importTotalKwh = num("total_act_energy"),
            exportTotalKwh = num("total_act_ret_energy"),
            phases = listOf(
                MeterPhase(
                    name = "Phase",
                    powerW = power,
                    voltageV = voltage,
                    currentA = current,
                    powerFactor = pf,
                ),
            ),
            voltageV = voltage,
            currentA = current,
            frequencyHz = num("frequency", "freq"),
            powerFactor = pf,
            model = "MR1-D5-W",
            serial = root["SN"]?.jsonPrimitive?.contentOrNull
                ?: root["sn"]?.jsonPrimitive?.contentOrNull,
            fetchedAtMs = fetchedAtMs,
        )
    }
}
