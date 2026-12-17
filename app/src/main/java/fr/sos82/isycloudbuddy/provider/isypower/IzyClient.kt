package fr.sos82.isycloudbuddy.provider.isypower

import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Erreur cloud avec code HTTP et message serveur, sans identifiant ni token. */
class IzyException(
    val httpCode: Int?,
    val apiCode: Int?,
    message: String,
    /** Pause demandée par le serveur (HTTP 429/503), en ms. */
    val retryAfterMs: Long? = null,
) : Exception(message) {
    /** Le serveur demande de ralentir : ne pas réessayer avant la pause. */
    val rateLimited: Boolean get() = httpCode == 429 || httpCode == 503
    val diagnosticCode: String
        get() = listOfNotNull(
            httpCode?.let { "HTTP $it" },
            apiCode?.let { "code $it" },
        ).joinToString(", ").ifEmpty { "réseau" }
}

/**
 * Client direct du cloud Isypower (application.izypowercloud.fr), portage de
 * client.py / const.py de StefanPlizga/izypower_cloud (MIT).
 *
 * Authentification : POST /photo_voltaic/api/login {username, password}
 * → data.token (JWT), ensuite en-tête `x-tts-access-token`, plus
 * `app-platform: izy` et `Accept-Language: fr`. Expiration lue dans le JWT
 * (claim exp), sinon 600 s, marge de 10 s, comme l'amont.
 * Aucun log de corps de requête/réponse : ni identifiant, ni token.
 */
class IzyClient(
    private val username: String,
    private val password: String,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val loginMutex = Mutex()
    @Volatile private var token: String? = null
    @Volatile private var expiryEpochSec: Double = 0.0

    init {
        // Jeton partagé entre instances du même processus
        // (v0.3.63-dev) : l'arrière-plan créait un nouveau client
        // à chaque cycle, donc un login à chaque cycle (jusqu'à
        // 20/heure en surveillance renforcée). Le jeton valide du
        // même compte est repris tel quel ; il ne vit qu'en
        // mémoire, jamais journalisé ni persisté en clair.
        synchronized(sharedLock) {
            if (sharedUsername == username && sharedToken != null) {
                token = sharedToken
                expiryEpochSec = sharedExpiryEpochSec
            }
        }
    }

    private fun publishSharedToken() {
        synchronized(sharedLock) {
            sharedUsername = username
            sharedToken = token
            sharedExpiryEpochSec = expiryEpochSec
        }
    }

    private fun clearToken() {
        token = null
        expiryEpochSec = 0.0
        synchronized(sharedLock) {
            if (sharedUsername == username) {
                sharedToken = null
                sharedExpiryEpochSec = 0.0
            }
        }
    }

    /**
     * Pause 429/503 en cours : aucune requête cloud ne part avant
     * l'échéance, quel que soit l'appelant (premier plan,
     * arrière-plan, commande). Lève l'erreur rateLimited avec
     * l'échéance, sans toucher au réseau.
     */
    private fun checkCooldown() {
        val until = cooldownUntilMs
        val now = System.currentTimeMillis()
        if (now < until) {
            throw IzyException(
                lastRefusalCode, null,
                fr.sos82.isycloudbuddy.domain.CloudSobriety
                    .rateLimitNote(until),
                retryAfterMs = until - now,
            )
        }
    }

    private fun noteRefusal(httpCode: Int, retryAfterHeader: String?) {
        val now = System.currentTimeMillis()
        val retryAfterMs = fr.sos82.isycloudbuddy.domain
            .CloudSobriety.parseRetryAfterMs(retryAfterHeader, now)
        val pause = fr.sos82.isycloudbuddy.domain
            .CloudSobriety.cooldownMs(retryAfterMs, consecutiveRefusals)
        consecutiveRefusals += 1
        lastRefusalCode = httpCode
        cooldownUntilMs = now + pause
    }

    private fun tokenValid(): Boolean =
        token != null && System.currentTimeMillis() / 1000.0 < expiryEpochSec - 10

    suspend fun login() {
        loginMutex.withLock {
            if (tokenValid()) return
            checkCooldown()
            var lastError: Exception? = null
            repeat(2) { attempt ->
                try {
                    val body = buildJsonObject {
                        put("username", username)
                        put("password", password)
                    }
                    val (code, text, retryAfter) = execute(
                        Request.Builder()
                            .url("$BASE_URL/api/login")
                            .header("Accept-Language", "fr")
                            .header("app-platform", "izy")
                            .post(body.toString().toRequestBody(JSON_MEDIA))
                            .build()
                    )
                    if (code == 429 || code == 503) {
                        noteRefusal(code, retryAfter)
                        throw IzyException(
                            code, null,
                            fr.sos82.isycloudbuddy.domain
                                .CloudSobriety
                                .rateLimitNote(cooldownUntilMs),
                            retryAfterMs =
                                cooldownUntilMs -
                                    System.currentTimeMillis(),
                        )
                    }
                    val data = parseJson(text)
                    val apiCode = (data as? JsonObject)?.get("code")
                        ?.let { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
                    if (code != 200 || (apiCode != null && apiCode != 200)) {
                        val msg = (data as? JsonObject)?.get("msg")
                            ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        throw IzyException(code, apiCode, msg ?: "Connexion refusée par le cloud Isypower.")
                    }
                    val newToken = (data as? JsonObject)?.get("data")
                        ?.let { it as? JsonObject }?.get("token")
                        ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        ?: throw IzyException(code, apiCode, "Réponse de connexion sans jeton.")
                    token = newToken
                    expiryEpochSec = decodeJwtExp(newToken)
                        ?: (System.currentTimeMillis() / 1000.0 + 600)
                    publishSharedToken()
                    consecutiveRefusals = 0
                    return
                } catch (e: IzyException) {
                    // Identifiants refusés ou pause serveur :
                    // inutile de réessayer.
                    if (e.rateLimited ||
                        e.httpCode in listOf(400, 401, 403)
                    ) throw e
                    lastError = e
                } catch (e: IOException) {
                    lastError = e
                }
                if (attempt == 0) delay(1000)
            }
            throw lastError ?: IzyException(null, null, "Connexion impossible.")
        }
    }

    private fun decodeJwtExp(jwt: String): Double? = try {
        val parts = jwt.split(".")
        if (parts.size < 2) null else {
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            val exp = json.parseToJsonElement(payload).jsonObject["exp"]
            (exp as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        }
    } catch (e: Exception) {
        null
    }

    /** Code HTTP, corps, en-tête Retry-After éventuel (429/503). */
    private suspend fun execute(
        request: Request,
    ): Triple<Int, String, String?> =
        withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                Triple(
                    response.code,
                    response.body?.string() ?: "",
                    response.header("Retry-After"),
                )
            }
        }

    private fun parseJson(text: String): JsonElement? =
        if (text.isBlank()) null else try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            null
        }

    /**
     * Requête authentifiée avec la logique amont : 401 → reconnexion puis
     * nouvel essai ; 5xx / timeout → backoff. Les POST de contrôle batterie
     * et compteur réessaient 3 fois dans l'amont, ceux de la borne 1 fois.
     */
    private suspend fun request(
        path: String,
        method: String = "GET",
        body: JsonObject? = null,
        attempts: Int = 3,
        /** POST sans corps, comme l'amont pour les endpoints fastData. */
        emptyPostBody: Boolean = false,
    ): JsonElement? {
        checkCooldown()
        var lastError: Exception? = null
        repeat(attempts) { attempt ->
            try {
                if (!tokenValid()) login()
                val builder = Request.Builder()
                    .url(BASE_URL + path)
                    .header(TOKEN_HEADER, token ?: "")
                    .header("Accept-Language", "fr")
                    .header("app-platform", "izy")
                when (method) {
                    "POST" -> builder.post(
                        if (emptyPostBody) {
                            ByteArray(0).toRequestBody(null)
                        } else {
                            (body?.toString() ?: "{}").toRequestBody(JSON_MEDIA)
                        }
                    )
                    else -> builder.get()
                }
                val (code, text, retryAfter) = execute(builder.build())
                when {
                    code == 429 || code == 503 -> {
                        // Le serveur demande de ralentir : pause
                        // immédiate, aucun réessai dans ce cycle.
                        noteRefusal(code, retryAfter)
                        throw IzyException(
                            code, null,
                            fr.sos82.isycloudbuddy.domain
                                .CloudSobriety
                                .rateLimitNote(cooldownUntilMs),
                            retryAfterMs =
                                cooldownUntilMs -
                                    System.currentTimeMillis(),
                        )
                    }
                    code == 401 -> {
                        clearToken()
                        login()
                        throw IzyException(401, null, "Session expirée, reconnexion effectuée.")
                    }
                    code in 500..599 ->
                        throw IzyException(code, null, "Serveur Isypower temporairement indisponible.")
                    code !in listOf(200, 204) -> {
                        val data = parseJson(text) as? JsonObject
                        val msg = data?.get("msg")?.let { (it as? JsonPrimitive)?.contentOrNull }
                        throw IzyException(code, null, msg ?: "Erreur du cloud Isypower (HTTP $code).")
                    }
                    else -> {
                        val data = parseJson(text)
                        // Certains POST répondent HTTP 200 avec un code métier :
                        // 200 et 0 sont des succès, tout autre code est une erreur.
                        if (method == "POST" && data is JsonObject) {
                            val apiCode = data["code"]
                                ?.let { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
                            if (apiCode != null && apiCode != 200 && apiCode != 0) {
                                val msg = data["msg"]
                                    ?.let { (it as? JsonPrimitive)?.contentOrNull }
                                throw IzyException(code, apiCode, msg ?: "Commande refusée par le cloud.")
                            }
                        }
                        consecutiveRefusals = 0
                        return data
                    }
                }
            } catch (e: IzyException) {
                lastError = e
                if (e.rateLimited) throw e
                if (e.httpCode != null && e.httpCode !in listOf(401) && e.httpCode < 500) throw e
            } catch (e: IOException) {
                lastError = IzyException(null, null, "Réseau injoignable : ${e.message ?: "erreur d'E/S"}")
            }
            if (attempt < attempts - 1) delay(1000L shl attempt)
        }
        throw lastError ?: IzyException(null, null, "Requête impossible.")
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    // ---------- lecture ----------

    suspend fun stations(): JsonElement? =
        request("/api/powerStations/page?page=1&limit=100")

    suspend fun stationInfo(stationId: Long): JsonElement? =
        request("/api/v3/powerStations/info/$stationId")

    suspend fun report(stationId: Long, timeType: String, searchTime: String): JsonElement? =
        request(
            "/api/report/v2/powerStations/data/$stationId" +
                "?timeType=$timeType&dataFlag=energy&searchTime=${enc(searchTime)}"
        )

    suspend fun component(stationId: Long, date: String): JsonElement? =
        request("/api/component/$stationId?searchTime=${enc(date)}")

    suspend fun layoutPower(stationId: Long, date: String): JsonElement? =
        request("/api/report/layoutPower/$stationId?searchTime=${enc(date)}&isV2=true")

    suspend fun devicePage(stationId: Long): JsonElement? =
        request("/api/device/page?powerId=$stationId&deviceType=all&page=1&limit=100")

    suspend fun deviceWifi(serial: String): JsonElement? =
        request("/api/v3/device/wifi/${enc(serial)}")

    suspend fun batteryLinks(serial: String): JsonElement? =
        request("/izy/v2/battery/${enc(serial)}")

    suspend fun batteryCmd(serial: String): JsonElement? =
        request("/api/v2/device/cmd/${enc(serial)}")

    suspend fun deviceTemp(serial: String, date: String): JsonElement? =
        request(
            "/api/report/device/data/${enc(serial)}" +
                "?searchTime=${enc(date)}&timeType=day&dataFlag=temp"
        )

    suspend fun deviceUpgrade(stationId: Long): JsonElement? =
        request("/api/v3/device/upgrade/$stationId")

    suspend fun meterBaseInfo(deviceId: Long): JsonElement? =
        request("/api/v2/device/baseInfo/$deviceId")

    suspend fun meterData(serial: String): JsonElement? =
        request("/izy/v2/meter/${enc(serial)}")

    suspend fun evseData(serial: String): JsonElement? =
        request("/izy/v2/ev/${enc(serial)}")

    suspend fun evseIntelligentValue(serial: String): JsonElement? =
        request("/api/v2/device/ev/intelligentValue/V2/${enc(serial)}", attempts = 1)

    suspend fun evsePowerDerate(serial: String): JsonElement? =
        request("/api/v2/device/ev/powerDerate/${enc(serial)}", attempts = 1)

    suspend fun evsePriority(stationId: Long): JsonElement? =
        request("/api/v2/device/ev/priority/V2/$stationId", attempts = 1)

    // ---------- mode live (commande refresh, 2 minutes) ----------

    /**
     * Active le mode rapide de la centrale, portage fidèle de
     * `async_enable_station_live_mode` amont : POST sans corps sur
     * `/api/v3/powerStations/fastData/{component_id}`, mêmes en-têtes
     * (token, Accept-Language, app-platform), HTTP 200/204 acceptés,
     * code métier ≠ 200/0 traité en erreur comme les autres POST.
     * L'amont ne réessaie pas ; ici 2 tentatives au plus pour absorber
     * une session expirée (401 → reconnexion → nouvel essai), sans
     * marteler le cloud. Le cloud retombe seul en rythme normal après
     * ~2 minutes : aucun endpoint d'arrêt n'existe en amont.
     */
    suspend fun enableStationLiveMode(stationId: Long) {
        request(
            "/api/v3/powerStations/fastData/$stationId", "POST",
            attempts = 2, emptyPostBody = true,
        )
    }

    /**
     * Active le mode rapide d'un appareil (batterie, compteur, borne),
     * portage de `async_enable_device_live_mode` amont : POST sans corps
     * sur `/api/v3/device/fastData/{serial_number}`.
     */
    suspend fun enableDeviceLiveMode(serial: String) {
        request(
            "/api/v3/device/fastData/${enc(serial)}", "POST",
            attempts = 2, emptyPostBody = true,
        )
    }

    // ---------- contrôles batterie ----------

    /**
     * Commande LED cloud, même endpoint/corps que la référence
     * Stefan : POST yz/battery/led/{sn} {"value":0|1}.
     * Retourne un résumé assaini de la réponse (code métier et
     * message, numéro de série retiré) pour le diagnostic
     * Expert : un HTTP 200/code 200 prouve l'acceptation par
     * le cloud, pas la propagation jusqu'à la Titan.
     */
    suspend fun setBatteryLed(serial: String, value: Int): String {
        val data = request(
            "/api/v2/device/yz/battery/led/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
        val obj = data as? JsonObject
            ?: return "réponse vide acceptée"
        val code = obj["code"]
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
        val msg = obj["msg"]
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?.replace(serial, "…")
            ?.take(120)
        return listOfNotNull(
            code?.let { "code $it" },
            msg?.takeIf { it.isNotBlank() },
        ).joinToString(", ").ifEmpty { "réponse sans code" }
    }

    suspend fun setBatteryMinSoc(serial: String, value: Int) {
        request(
            "/api/v2/device/yz/battery/min_soc/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    suspend fun setBatteryPower(
        serial: String,
        maxInPowerW: Int,
        maxOutPowerW: Int,
        type: String,
        isCluster: Boolean,
    ) {
        request(
            "/api/v2/device/yz/battery/power/${enc(serial)}", "POST",
            buildJsonObject {
                put("max_in_power", maxInPowerW)
                put("max_out_power", maxOutPowerW)
                put("type", type)
                put("isCluster", isCluster)
            },
        )
    }

    suspend fun setBatteryMode(serial: String, ctrMode: Int) {
        request(
            "/api/v2/device/yz/battery/mode/${enc(serial)}", "POST",
            buildJsonObject { put("ctr_mode", ctrMode) },
        )
    }

    /**
     * Test d'écriture du programme à l'identique (v0.3.38,
     * Expert) : UN seul envoi POST du candidat (batterie
     * ou station), aucun réessai, même
     * authentification et mêmes en-têtes que les autres
     * écritures batterie. Le résultat brut (HTTP, code
     * métier, message assaini sans numéro de série) est
     * renvoyé à l'appelant au lieu d'être transformé en
     * exception, pour décider honnêtement de la suite.
     */
    suspend fun writeBatteryScheduleCandidate(
        serial: String,
        candidate: fr.sos82.isycloudbuddy.domain
            .ScheduleWriteCandidate,
        body: JsonObject,
    ): fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt {
        fun attempt(
            http: Int?,
            api: Int?,
            msg: String?,
        ) = fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt(
            candidate = candidate,
            httpCode = http,
            apiCode = api,
            message = msg
                ?.replace(serial, "…")
                ?.take(300),
        )
        return try {
            checkCooldown()
            if (!tokenValid()) login()
            val request = Request.Builder()
                .url(
                    BASE_URL + candidate.pathTemplate
                        .replace("{sn}", enc(serial))
                        .replace("{stationId}", enc(serial)),
                )
                .header(TOKEN_HEADER, token ?: "")
                .header("Accept-Language", "fr")
                .header("app-platform", "izy")
                .method(
                    candidate.method,
                    body.toString().toRequestBody(JSON_MEDIA),
                )
                .build()
            val (code, text, _) = execute(request)
            val data = parseJson(text) as? JsonObject
            val apiCode = data?.get("code")
                ?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                        ?.toIntOrNull()
                }
            val msg = data?.get("msg")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
            if (code == 401) clearToken()
            attempt(code, apiCode, msg)
        } catch (e: IOException) {
            attempt(
                null, null,
                "Réseau injoignable : " +
                    (e.message ?: "erreur d'E/S"),
            )
        } catch (e: IzyException) {
            // Échec de connexion préalable : aucun envoi.
            attempt(e.httpCode, e.apiCode, e.message)
        }
    }

    /**
     * Programmes batteries cloud (v0.3.43) : lecture
     * getBatteryCalendar/{sn} et écritures add/update/
     * delete/select, UN seul envoi chacune, aucun
     * réessai automatique. Résultat brut renvoyé
     * (HTTP, code métier, message assaini sans numéro
     * de série) pour un retour honnête à l'écran.
     */
    data class CloudProgramResult(
        val httpCode: Int?,
        val apiCode: Int?,
        val message: String?,
        val list:
            fr.sos82.isycloudbuddy.domain
                .BatteryProgramList? = null,
    ) {
        val accepted: Boolean
            get() = httpCode != null &&
                httpCode in 200..299 &&
                (apiCode == null || apiCode == 0 ||
                    apiCode in 200..299)
    }

    private suspend fun cloudProgramCall(
        serial: String,
        method: String,
        template: String,
        index: Int? = null,
        body: JsonObject? = null,
    ): CloudProgramResult {
        fun result(
            http: Int?,
            api: Int?,
            msg: String?,
            list: fr.sos82.isycloudbuddy.domain
                .BatteryProgramList? = null,
        ) = CloudProgramResult(
            http, api,
            msg?.replace(serial, "…")?.take(300),
            list,
        )
        return try {
            checkCooldown()
            if (!tokenValid()) login()
            val path = template
                .replace("{sn}", enc(serial))
                .replace("{index}", (index ?: 0).toString())
            val builder = Request.Builder()
                .url(BASE_URL + path)
                .header(TOKEN_HEADER, token ?: "")
                .header("Accept-Language", "fr")
                .header("app-platform", "izy")
            when (method) {
                "POST" -> builder.post(
                    (body?.toString() ?: "{}")
                        .toRequestBody(JSON_MEDIA),
                )
                "PUT" -> builder.put(
                    (body?.toString() ?: "{}")
                        .toRequestBody(JSON_MEDIA),
                )
                // DELETE sans corps (voie principale
                // suppression) ou avec corps {index}
                // (variante Expert), un seul envoi.
                "DELETE" -> if (body == null) {
                    builder.delete()
                } else {
                    builder.delete(
                        body.toString()
                            .toRequestBody(JSON_MEDIA),
                    )
                }
                else -> builder.get()
            }
            val (code, text, _) = execute(builder.build())
            val data = parseJson(text)
            val obj = data as? JsonObject
            val apiCode = obj?.get("code")
                ?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                        ?.toIntOrNull()
                }
            val msg = obj?.get("msg")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?: obj?.get("message")?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                }
            if (code == 401) clearToken()
            result(
                code, apiCode, msg,
                list = fr.sos82.isycloudbuddy.domain
                    .BatteryProgramWrite.parse(data),
            )
        } catch (e: IOException) {
            result(
                null, null,
                "Réseau injoignable : " +
                    (e.message ?: "erreur d'E/S"),
            )
        } catch (e: IzyException) {
            result(e.httpCode, e.apiCode, e.message)
        }
    }

    suspend fun fetchCloudPrograms(
        serial: String,
    ): CloudProgramResult = cloudProgramCall(
        serial, "GET",
        fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.GET_TEMPLATE,
    )

    /** Résultat calendrier borne, sans identifiant. */
    data class EvCalendarResult(
        val httpCode: Int?,
        val apiCode: Int?,
        val message: String?,
        val calendar:
            fr.sos82.isycloudbuddy.domain.EvCalendarData? = null,
    ) {
        val accepted: Boolean
            get() = httpCode != null &&
                httpCode in 200..299 &&
                (apiCode == null || apiCode == 0 ||
                    apiCode in 200..299)
    }

    private suspend fun evCalendarCall(
        serial: String,
        method: String,
        template: String,
        body: JsonObject? = null,
    ): EvCalendarResult {
        fun result(
            http: Int?,
            api: Int?,
            msg: String?,
            calendar:
                fr.sos82.isycloudbuddy.domain
                    .EvCalendarData? = null,
        ) = EvCalendarResult(
            http, api,
            msg?.replace(serial, "…")?.take(300),
            calendar,
        )
        return try {
            checkCooldown()
            if (!tokenValid()) login()
            val path = template.replace(
                "{sn}", enc(serial),
            )
            val builder = Request.Builder()
                .url(BASE_URL + path)
                .header(TOKEN_HEADER, token ?: "")
                .header("Accept-Language", "fr")
                .header("app-platform", "izy")
            when (method) {
                "POST" -> builder.post(
                    (body?.toString() ?: "{}")
                        .toRequestBody(JSON_MEDIA),
                )
                "PUT" -> builder.put(
                    (body?.toString() ?: "{}")
                        .toRequestBody(JSON_MEDIA),
                )
                else -> builder.get()
            }
            val (code, text, _) = execute(builder.build())
            val data = parseJson(text)
            val obj = data as? JsonObject
            val apiCode = obj?.get("code")
                ?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                        ?.toIntOrNull()
                }
            val msg = obj?.get("msg")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?: obj?.get("message")?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                }
            if (code == 401) clearToken()
            result(
                code, apiCode, msg,
                calendar = fr.sos82.isycloudbuddy.domain
                    .EvCalendar.parse(data),
            )
        } catch (e: IOException) {
            result(
                null, null,
                "Réseau injoignable : " +
                    (e.message ?: "erreur d'E/S"),
            )
        } catch (e: IzyException) {
            result(e.httpCode, e.apiCode, e.message)
        }
    }

    /** Lecture prouvée getEvCalendarV2/{série}. */
    suspend fun fetchEvCalendar(
        serial: String,
    ): EvCalendarResult = evCalendarCall(
        serial, "GET",
        fr.sos82.isycloudbuddy.domain
            .EvCalendar.GET_TEMPLATE,
    )

    /**
     * Test Expert saveEvCalendar à l'identique : un
     * seul envoi de la forme choisie, aucun réessai.
     */
    suspend fun saveEvCalendarIdentical(
        serial: String,
        candidate:
            fr.sos82.isycloudbuddy.domain
                .EvCalendarWriteCandidate,
        calendar:
            fr.sos82.isycloudbuddy.domain.EvCalendarData,
    ): EvCalendarResult = evCalendarCall(
        serial, candidate.method, candidate.template,
        body = candidate.body(calendar),
    )

    /**
     * Gestion du planificateur borne (v0.3.85-dev) :
     * POST saveEvCalendar/{série}, corps data complet,
     * forme prouvée en réel le 2026-12-17. Un seul
     * envoi, aucun réessai.
     */
    suspend fun saveEvCalendar(
        serial: String,
        body: JsonObject,
    ): EvCalendarResult = evCalendarCall(
        serial, "POST",
        fr.sos82.isycloudbuddy.domain
            .EvCalendar.SAVE_TEMPLATE,
        body = body,
    )

    suspend fun addCloudProgram(
        serial: String,
        program: fr.sos82.isycloudbuddy.domain
            .BatteryProgram,
    ): CloudProgramResult = cloudProgramCall(
        serial, "POST",
        fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.ADD_TEMPLATE,
        body = fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.programBody(program),
    )

    suspend fun updateCloudProgram(
        serial: String,
        index: Int,
        program: fr.sos82.isycloudbuddy.domain
            .BatteryProgram,
    ): CloudProgramResult = cloudProgramCall(
        serial, "POST",
        fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.UPDATE_TEMPLATE,
        index = index,
        body = fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.programBody(program),
    )

    /**
     * Suppression voie principale (v0.3.44) : DELETE
     * deleteBatteryProgram/{sn}/{index}, corps vide.
     * POST même chemin refusé en réel (méthode
     * incorrecte, 2026-12-15).
     */
    suspend fun deleteCloudProgram(
        serial: String,
        index: Int,
    ): CloudProgramResult = deleteCloudProgramVariant(
        serial, index,
        fr.sos82.isycloudbuddy.domain
            .CloudDeleteVariant.MAIN,
    )

    /**
     * Suppression par une forme précise (variantes
     * Expert séparées, jamais enchaînées) : un seul
     * envoi, aucun réessai.
     */
    suspend fun deleteCloudProgramVariant(
        serial: String,
        index: Int,
        variant: fr.sos82.isycloudbuddy.domain
            .CloudDeleteVariant,
    ): CloudProgramResult = cloudProgramCall(
        serial, variant.method, variant.template,
        index = index,
        body = if (variant.withIndexBody) {
            fr.sos82.isycloudbuddy.domain
                .CloudProgramApi.indexBody(index)
        } else {
            null
        },
    )

    suspend fun selectCloudProgram(
        serial: String,
        index: Int,
    ): CloudProgramResult = cloudProgramCall(
        serial, "POST",
        fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.SELECT_TEMPLATE,
        index = index,
        body = fr.sos82.isycloudbuddy.domain
            .CloudProgramApi.emptyBody(),
    )

    /**
     * Sonde GET lecture seule d'un candidat endpoint
     * programmes batteries (v0.3.35) ou calendrier borne
     * getEvCalendarV2 (v0.3.79-dev), Expert : UN seul
     * GET, aucun
     * réessai, même authentification et mêmes en-têtes
     * que les lectures existantes. Le résultat brut
     * (HTTP, code métier, message assaini sans numéro de
     * série, forme seule bornée si non-404) est renvoyé
     * à l'appelant au lieu d'être transformé en
     * exception. Aucune écriture : méthode GET imposée.
     */
    suspend fun probeScheduleEndpoint(
        serial: String,
        template: String,
        stationId: Long? = null,
    ): fr.sos82.isycloudbuddy.domain.ScheduleProbeAttempt {
        fun attempt(
            http: Int?,
            api: Int?,
            msg: String?,
            shape: List<String> = emptyList(),
        ) = fr.sos82.isycloudbuddy.domain
            .ScheduleProbeAttempt(
                template = template,
                httpCode = http,
                apiCode = api,
                message = msg
                    ?.replace(serial, "…")
                    ?.let {
                        if (stationId != null) {
                            it.replace(
                                stationId.toString(), "…",
                            )
                        } else {
                            it
                        }
                    }
                    ?.take(300),
                shape = shape,
            )
        return try {
            checkCooldown()
            if (!tokenValid()) login()
            val request = Request.Builder()
                .url(
                    BASE_URL + template
                        .replace("{sn}", enc(serial))
                        .replace(
                            "{stationId}",
                            (stationId ?: 0L).toString(),
                        ),
                )
                .header(TOKEN_HEADER, token ?: "")
                .header("Accept-Language", "fr")
                .header("app-platform", "izy")
                .get()
                .build()
            val (code, text, _) = execute(request)
            val data = parseJson(text)
            val obj = data as? JsonObject
            val apiCode = obj?.get("code")
                ?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                        ?.toIntOrNull()
                }
            val msg = obj?.get("msg")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?: obj?.get("message")
                    ?.let {
                        (it as? JsonPrimitive)?.contentOrNull
                    }
            if (code == 401) clearToken()
            attempt(
                code,
                apiCode,
                msg,
                shape = if (code != 404) {
                    fr.sos82.isycloudbuddy.domain
                        .ScheduleProbe.shapeLines(data)
                } else {
                    emptyList()
                },
            )
        } catch (e: IOException) {
            attempt(
                null, null,
                "Réseau injoignable : " +
                    (e.message ?: "erreur d'E/S"),
            )
        } catch (e: IzyException) {
            // Échec de connexion préalable : aucune sonde.
            attempt(e.httpCode, e.apiCode, e.message)
        }
    }

    suspend fun setBatteryManualModeValue(serial: String, mode: Int, powerW: Int) {
        request(
            "/api/v2/device/yz/battery/manual_mode_value/${enc(serial)}", "POST",
            buildJsonObject {
                put("mode", mode)
                put("power", powerW)
            },
        )
    }

    suspend fun toggleOffGrid(serial: String, value: Boolean) {
        request(
            "/api/v2/device/yz/battery/toggleOffGrid/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    suspend fun setOffGridMode(serial: String, value: Int) {
        request(
            "/api/v2/device/yz/battery/offGrid/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    suspend fun toggleFullChargeDays(serial: String, value: Boolean) {
        request(
            "/api/v2/device/yz/battery/toggleFullChargeDays/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    suspend fun setFullChargeDays(serial: String, value: Int) {
        request(
            "/api/v2/device/yz/battery/fullChargeDays/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    suspend fun setFullChargeTime(serial: String, value: String) {
        request(
            "/api/v2/device/yz/battery/fullChargeTime/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) },
        )
    }

    // ---------- contrôles compteur ----------

    /** `feedThresholdW` est signé négatif ou nul, comme l'exige l'API. */
    suspend fun setMeterControl(serial: String, isControl: Boolean, feedThresholdW: Int) {
        request(
            "/api/v2/device/meter/control/${enc(serial)}", "POST",
            buildJsonObject {
                put("isControl", isControl)
                put("feedThreshold", feedThresholdW)
            },
        )
    }

    // ---------- contrôles borne de recharge ----------

    suspend fun setEvseChargePower(serial: String, valueW: Int) {
        request(
            "/api/v2/device/ev/chargePower/${enc(serial)}", "POST",
            buildJsonObject { put("value", valueW) }, attempts = 1,
        )
    }

    suspend fun setEvseMode(serial: String, value: Int) {
        request(
            "/api/v2/device/ev/mode/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) }, attempts = 1,
        )
    }

    suspend fun setEvseIntelligentValue(serial: String, enableGrid: Boolean, enableBattery: Boolean) {
        request(
            "/api/v2/device/ev/intelligentValue/V2/${enc(serial)}", "POST",
            buildJsonObject {
                put("enableGrid", enableGrid)
                put("enableBattery", enableBattery)
            },
            attempts = 1,
        )
    }

    suspend fun setEvsePowerDerate(serial: String, valueW: Int) {
        request(
            "/api/v2/device/ev/powerDerate/${enc(serial)}", "POST",
            buildJsonObject { put("value", valueW) }, attempts = 1,
        )
    }

    suspend fun setEvseState(serial: String, value: Boolean) {
        request(
            "/api/v2/device/ev/state/${enc(serial)}", "POST",
            buildJsonObject { put("value", value) }, attempts = 1,
        )
    }

    suspend fun setEvsePriority(stationId: Long, value: Boolean) {
        request(
            "/api/v2/device/ev/priority/V2/$stationId", "POST",
            buildJsonObject { put("value", value) }, attempts = 1,
        )
    }

    companion object {
        const val BASE_URL = "https://application.izypowercloud.fr/photo_voltaic"
        private const val TOKEN_HEADER = "x-tts-access-token"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        // État partagé du processus (v0.3.63-dev) : jeton du
        // compte courant et pause 429/503. Mémoire seule.
        private val sharedLock = Any()
        @Volatile private var sharedUsername: String? = null
        @Volatile private var sharedToken: String? = null
        @Volatile private var sharedExpiryEpochSec: Double = 0.0
        @Volatile private var cooldownUntilMs: Long = 0L
        @Volatile private var lastRefusalCode: Int = 429
        @Volatile private var consecutiveRefusals: Int = 0

        /** Déconnexion : le jeton partagé est oublié aussitôt. */
        fun forgetSharedSession() {
            synchronized(sharedLock) {
                sharedUsername = null
                sharedToken = null
                sharedExpiryEpochSec = 0.0
            }
        }

        /** Échéance de la pause serveur en cours, 0 si aucune. */
        fun rateLimitUntilMs(): Long =
            cooldownUntilMs.takeIf {
                it > System.currentTimeMillis()
            } ?: 0L
    }
}
