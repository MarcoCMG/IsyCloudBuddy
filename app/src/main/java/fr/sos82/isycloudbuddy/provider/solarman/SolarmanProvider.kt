package fr.sos82.isycloudbuddy.provider.solarman

import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.EnergyProvider
import fr.sos82.isycloudbuddy.provider.ProviderCapability
import fr.sos82.isycloudbuddy.provider.ProviderException
import fr.sos82.isycloudbuddy.provider.ProviderInfo
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Connecteur Deye via Solarman Cloud OpenAPI (micro-onduleurs
 * uniquement). Le repo ha-solarman cité par l'utilisateur est un
 * client local Modbus ; ce connecteur suit la documentation
 * officielle Solarman Cloud, réimplémentée depuis les faits d'API.
 *
 * Identifiants personnels de l'utilisateur (jamais embarqués dans
 * l'app, jamais journalisés) : appId/appSecret obtenus auprès de
 * Solarman après demande d'activation API, email et mot de passe du
 * compte Solarman (envoyé en SHA-256 hexadécimal, comme l'exige
 * l'API), orgId si compte Business.
 *
 * Quota : l'offre gratuite est de 200 000 appels/an et le logger
 * n'upload qu'environ toutes les 5 minutes. Les données sont donc
 * relues au plus toutes les 5 minutes (cache mémoire), listes
 * station/appareils mises en cache pour la session.
 */
class SolarmanProvider(
    private val sourceId: String,
    private val label: String,
    private val appId: String,
    private val appSecret: String,
    private val email: String,
    private val password: String,
    private val orgId: Long? = null,
) : EnergyProvider {

    override val info: ProviderInfo = INFO

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val mutex = Mutex()
    @Volatile private var token: String? = null
    @Volatile private var tokenExpiryMs: Long = 0L
    @Volatile private var cachedDevices: List<SolarmanParser.DeviceRef>? = null
    private var cachedData: PvConnectorData?
        get() = sharedCache[sourceId]
        set(value) {
            if (value == null) sharedCache.remove(sourceId)
            else sharedCache[sourceId] = value
        }

    override suspend fun connect() {
        mutex.withLock { ensureTokenLocked() }
    }

    /** Lecture normalisée, relue au plus toutes les 5 minutes. */
    suspend fun fetchPvData(force: Boolean = false): PvConnectorData =
        mutex.withLock {
            val cached = cachedData
            if (!force && cached != null &&
                System.currentTimeMillis() - cached.fetchedAtMs < MIN_INTERVAL_MS
            ) {
                return@withLock cached
            }
            ensureTokenLocked()
            val devices = cachedDevices ?: discoverDevicesLocked()
                .also { cachedDevices = it }
            if (devices.isEmpty()) {
                throw ProviderException.Service(
                    "Aucun micro-onduleur Deye trouvé sur ce compte " +
                        "Solarman. Vérifiez le compte (Smart/Business, " +
                        "orgId) et que l'API est activée pour ce compte.",
                )
            }
            val inverters = devices.map { device ->
                val body = buildJsonObject {
                    put("deviceSn", device.serial)
                    device.deviceId?.let { put("deviceId", it) }
                }.toString()
                val text = postLocked("/device/v1.0/currentData", body)
                SolarmanParser.parseCurrentData(text, device.serial)
            }
            PvConnectorData(
                sourceId = sourceId,
                kind = PvSourceKind.DEYE_SOLARMAN,
                label = label,
                totalPowerW = inverters.mapNotNull { it.powerW }
                    .sumOrNull(),
                yieldDayKwh = inverters.mapNotNull { it.yieldDayKwh }
                    .sumOrNull(),
                yieldTotalKwh = inverters.mapNotNull { it.yieldTotalKwh }
                    .sumOrNull(),
                inverters = inverters,
                fetchedAtMs = System.currentTimeMillis(),
            ).also { cachedData = it }
        }

    override suspend fun fetchSnapshot(): Snapshot {
        val data = fetchPvData()
        return Snapshot(
            stations = listOf(
                Station(
                    stationId = sourceId.hashCode().toLong(),
                    name = label,
                    live = LivePower(pvPowerW = data.totalPowerW),
                    energies = mapOf(
                        Period.DAY.name to PeriodEnergy(
                            productionKwh = data.yieldDayKwh,
                        ),
                        Period.TOTAL.name to PeriodEnergy(
                            productionKwh = data.yieldTotalKwh,
                        ),
                    ),
                ),
            ),
            fetchedAtMs = data.fetchedAtMs,
            pvConnectors = listOf(data),
        )
    }

    private suspend fun discoverDevicesLocked():
        List<SolarmanParser.DeviceRef> {
        val stationsText = postLocked(
            "/station/v1.0/list",
            buildJsonObject {
                put("page", 1)
                put("size", 50)
            }.toString(),
        )
        val stations = SolarmanParser.parseStations(stationsText)
        if (stations.isEmpty()) {
            throw ProviderException.Service(
                "Aucune station Solarman sur ce compte. Si votre compte " +
                    "est Business, vérifiez l'orgId ; sinon, l'activation " +
                    "API n'est peut-être pas rattachée à ce compte.",
            )
        }
        val devices = mutableListOf<SolarmanParser.DeviceRef>()
        for (station in stations) {
            val text = postLocked(
                "/station/v1.0/device",
                buildJsonObject {
                    put("stationId", station.id)
                    put("page", 1)
                    put("size", 100)
                }.toString(),
            )
            devices += SolarmanParser.parseDevices(text)
        }
        return devices.distinctBy { it.serial }
    }

    private suspend fun ensureTokenLocked() {
        if (token != null &&
            System.currentTimeMillis() < tokenExpiryMs - 60_000L
        ) {
            return
        }
        val passwordHash = MessageDigest.getInstance("SHA-256")
            .digest(password.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val body = buildJsonObject {
            put("appSecret", appSecret)
            put("password", passwordHash)
            put("email", email)
            orgId?.let { put("orgId", it) }
        }.toString()
        val url = "$BASE_URL/account/v1.0/token?appId=" +
            URLEncoder.encode(appId, "UTF-8") + "&language=en"
        val text = execute(Request.Builder().url(url).postJson(body))
        checkError(text)
        val (newToken, expiresSec) = SolarmanParser.parseToken(text)
            ?: throw ProviderException.Authentication(
                "Solarman n'a pas renvoyé de jeton : vérifiez appId, " +
                    "appSecret, email et mot de passe.",
            )
        token = newToken
        tokenExpiryMs = System.currentTimeMillis() + expiresSec * 1000L
    }

    private suspend fun postLocked(path: String, body: String): String {
        val text = execute(
            Request.Builder()
                .url("$BASE_URL$path?language=en")
                .header("Authorization", "bearer ${token.orEmpty()}")
                .postJson(body),
        )
        val error = SolarmanParser.errorOf(text)
        if (error != null) {
            val (code, _) = error
            // Jeton invalide/expiré : une seule re-demande, puis réessai.
            if (code in TOKEN_ERROR_CODES) {
                token = null
                tokenExpiryMs = 0L
                ensureTokenLocked()
                val retry = execute(
                    Request.Builder()
                        .url("$BASE_URL$path?language=en")
                        .header("Authorization", "bearer ${token.orEmpty()}")
                        .postJson(body),
                )
                checkError(retry)
                return retry
            }
            checkError(text)
        }
        return text
    }

    private fun checkError(text: String) {
        val (code, msg) = SolarmanParser.errorOf(text) ?: return
        throw when (code) {
            "2101025", "2101018", "2101021" -> ProviderException.Authentication(
                "Solarman refuse ces identifiants (code $code). Vérifiez " +
                    "appId/appSecret, email, mot de passe, et que le " +
                    "compte est sur le centre de données international.",
            )
            "2101010", "2101002" -> ProviderException.Service(
                "Quota Solarman atteint ou appels trop fréquents " +
                    "(code $code). Réessayez plus tard ; l'application " +
                    "relit au plus toutes les 5 minutes.",
            )
            "2101020" -> ProviderException.Authentication(
                "orgId Solarman invalide (code $code) : vérifiez la " +
                    "valeur fournie à l'activation, ou laissez vide " +
                    "pour un compte Smart.",
            )
            else -> ProviderException.Service(
                "Solarman a répondu une erreur" +
                    (code?.let { " (code $it)" } ?: "") +
                    (msg?.let { " : $it" } ?: "."),
            )
        }
    }

    private fun Request.Builder.postJson(body: String): Request =
        header("Content-Type", "application/json")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

    private suspend fun execute(request: Request): String =
        withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful && text.isBlank()) {
                        throw ProviderException.Service(
                            "Solarman a répondu HTTP ${response.code}.",
                        )
                    }
                    text
                }
            } catch (e: ProviderException) {
                throw e
            } catch (e: IOException) {
                throw ProviderException.Unreachable(
                    "Cloud Solarman injoignable : vérifiez la connexion " +
                        "Internet du téléphone.",
                    e,
                )
            }
        }

    private fun List<Double>.sumOrNull(): Double? =
        if (isEmpty()) null else sum()

    companion object {
        /** Cache 5 min partagé : une instance est créée par lecture. */
        private val sharedCache =
            java.util.concurrent.ConcurrentHashMap<String, PvConnectorData>()
        const val ID = "deye_solarman"
        private const val BASE_URL = "https://globalapi.solarmanpv.com"
        private const val MIN_INTERVAL_MS = 5 * 60_000L
        private val TOKEN_ERROR_CODES = setOf("2101017", "2101019")
        private val JSON_MEDIA = "application/json".toMediaType()
        val INFO = ProviderInfo(
            id = ID,
            displayName = "Deye — Solarman Cloud",
            capabilities = setOf(
                ProviderCapability.PV,
                ProviderCapability.PERIOD_ENERGIES,
                ProviderCapability.DEVICE_LIST,
            ),
            requiresAccount = true,
        )
    }
}
