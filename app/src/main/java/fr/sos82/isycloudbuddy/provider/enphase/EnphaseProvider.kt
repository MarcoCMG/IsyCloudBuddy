package fr.sos82.isycloudbuddy.provider.enphase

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
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Connecteur Enphase local (v0.3.19) : micro-onduleurs IQ lus via la
 * passerelle Envoy / IQ Gateway sur le réseau domestique, lecture
 * seule stricte, aucune écriture vers la passerelle.
 *
 * Firmwares :
 * - ≥ 7 (cas actuel) : HTTPS local (certificat auto-signé de la
 *   passerelle) + jeton JWT Bearer. Le jeton s'obtient de deux
 *   façons, comme Home Assistant (intégration enphase_envoy /
 *   bibliothèque pyenphase, dont ce connecteur reprend le principe,
 *   aucun code repris) :
 *   1. login + mot de passe Enlighten saisis dans l'app (mode
 *      Simple) : l'app demande un jeton à Enphase
 *      (enlighten + entrez), le conserve chiffré et le renouvelle
 *      quand la passerelle le refuse. Le mot de passe ne part que
 *      vers les serveurs Enphase, jamais vers la passerelle.
 *   2. jeton collé manuellement (compte avec double
 *      authentification, ou choix de ne pas confier le mot de
 *      passe) : généré sur entrez.enphaseenergy.com, validité
 *      ~1 an, à renouveler à la main.
 * - < 7 : HTTP local, sans jeton ou Digest « installer » sans mot
 *   de passe selon les modèles.
 *
 * Cloud Enlighten API v4 : non implémenté, et dit franchement dans
 * l'interface — il exige un compte développeur Enphase, une
 * application enregistrée (clé API + client_id/secret personnels),
 * une autorisation OAuth du propriétaire et un quota gratuit de
 * 1 000 appels/mois (~1 par heure) : incompatible avec un accès
 * login + mot de passe seuls et sans secret embarqué. Le local,
 * lui, donne la puissance en quasi-temps réel sans quota.
 */
class EnphaseProvider(
    private val sourceId: String,
    private val label: String,
    private val host: String,
    private val port: Int = 443,
    /** Login Enlighten (email), pour obtenir/renouveler le jeton. */
    private val email: String? = null,
    private val password: String? = null,
    /** Jeton manuel ou jeton précédemment obtenu, conservé chiffré. */
    private val storedToken: String? = null,
    /** Appelé quand un nouveau jeton est obtenu (à persister chiffré). */
    private val onTokenFetched: (suspend (String) -> Unit)? = null,
) : EnergyProvider {

    override val info: ProviderInfo = INFO

    override suspend fun connect() {
        fetchPvData()
    }

    suspend fun fetchPvData(): PvConnectorData {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            throw ProviderException.Service(
                "Adresse de la passerelle Enphase manquante : " +
                    "détectez-la sur le réseau ou saisissez son IP.",
            )
        }
        if (!LocalHttpClient.isLocalHost(cleanHost)) {
            throw ProviderException.Service(
                "Adresse refusée : saisissez l'adresse locale de " +
                    "votre passerelle Enphase (IP du réseau " +
                    "domestique ou nom .local), pas une adresse " +
                    "Internet.",
            )
        }
        // /info sans authentification : firmware + série, et preuve
        // que c'est bien une passerelle Enphase. HTTPS d'abord
        // (firmware ≥ 7), repli HTTP 80 (firmware < 7) si le port
        // configuré est le 443 par défaut.
        val gateway = readGateway(cleanHost)
        val productionBody = if (gateway.useHttps) {
            readHttpsAuthenticated(cleanHost, gateway)
        } else {
            readHttp(cleanHost, gateway)
        }
        val invertersBody = runCatching {
            if (gateway.useHttps) {
                httpsGet(
                    cleanHost, gateway.port,
                    "/api/v1/production/inverters",
                    gateway.token,
                ).takeIf { it.status == 200 }?.body
            } else {
                LocalHttpClient.get(
                    cleanHost, gateway.port,
                    "/api/v1/production/inverters",
                    username = "installer", password = "",
                    deviceLabel = "passerelle Enphase",
                )
            }
        }.getOrNull()
        val reading = EnphaseParser.parseProduction(
            body = productionBody,
            invertersBody = invertersBody,
            sourceId = sourceId,
            label = label,
            fetchedAtMs = System.currentTimeMillis(),
        ) ?: throw ProviderException.Service(
            "Réponse de la passerelle Enphase illisible : " +
                "vérifiez l'adresse (production.json attendu).",
        )
        return reading.data
    }

    private data class Gateway(
        val info: EnphaseParser.GatewayInfo?,
        val useHttps: Boolean,
        val port: Int,
        var token: String?,
    )

    private suspend fun readGateway(host: String): Gateway {
        if (port == 80) {
            val body = runCatching {
                LocalHttpClient.get(
                    host, 80, "/info",
                    deviceLabel = "passerelle Enphase",
                )
            }.getOrNull()
            return Gateway(
                info = body?.let { EnphaseParser.parseInfo(it) },
                useHttps = false, port = 80, token = null,
            )
        }
        val https = runCatching {
            httpsGet(host, port, "/info", token = null)
        }.getOrNull()
        if (https != null && https.status == 200) {
            return Gateway(
                info = EnphaseParser.parseInfo(https.body),
                useHttps = true, port = port,
                token = storedToken?.takeIf { it.isNotBlank() },
            )
        }
        // Repli ancien firmware HTTP (port 443 muet ou refusé).
        val httpBody = runCatching {
            LocalHttpClient.get(
                host, 80, "/info",
                deviceLabel = "passerelle Enphase",
            )
        }.getOrNull()
        if (httpBody != null &&
            EnphaseParser.parseInfo(httpBody) != null
        ) {
            return Gateway(
                info = EnphaseParser.parseInfo(httpBody),
                useHttps = false, port = 80, token = null,
            )
        }
        throw ProviderException.Unreachable(
            "Passerelle Enphase injoignable à cette adresse. " +
                "Vérifiez que le téléphone est sur le même Wi-Fi " +
                "que la passerelle et que l'adresse IP est la " +
                "bonne (détection automatique ou box Internet).",
        )
    }

    private suspend fun readHttpsAuthenticated(
        host: String,
        gateway: Gateway,
    ): String {
        var response = httpsGet(
            host, gateway.port, "/production.json", gateway.token,
        )
        if (response.status == 200) return response.body
        if (response.status != 401 && response.status != 403) {
            throw ProviderException.Service(
                "La passerelle Enphase a répondu HTTP " +
                    "${response.status} sur production.json.",
            )
        }
        // Jeton absent/expiré : renouvellement par login Enlighten
        // si les identifiants sont connus, sinon erreur explicite.
        val serial = gateway.info?.serial
        if (email.isNullOrBlank() || password.isNullOrEmpty()) {
            throw ProviderException.Authentication(
                if (storedToken.isNullOrBlank()) {
                    "La passerelle Enphase (firmware 7+) exige un " +
                        "jeton d'accès : saisissez votre login et " +
                        "mot de passe Enlighten dans ce formulaire " +
                        "(l'app obtiendra le jeton), ou collez un " +
                        "jeton généré sur entrez.enphaseenergy.com."
                } else {
                    "Jeton Enphase refusé ou expiré (validité " +
                        "~1 an) : générez-en un nouveau sur " +
                        "entrez.enphaseenergy.com et collez-le " +
                        "dans ce formulaire, ou saisissez votre " +
                        "login/mot de passe Enlighten pour un " +
                        "renouvellement automatique."
                },
            )
        }
        if (serial.isNullOrBlank()) {
            throw ProviderException.Service(
                "Numéro de série de la passerelle illisible " +
                    "(/info) : impossible de demander un jeton. " +
                    "Collez un jeton généré sur " +
                    "entrez.enphaseenergy.com.",
            )
        }
        val token = fetchToken(email, password, serial)
        gateway.token = token
        onTokenFetched?.invoke(token)
        response = httpsGet(
            host, gateway.port, "/production.json", token,
        )
        if (response.status == 200) return response.body
        throw ProviderException.Authentication(
            "Jeton Enphase obtenu mais refusé par la passerelle " +
                "(HTTP ${response.status}) : vérifiez que le " +
                "compte Enlighten est bien celui du système et " +
                "que la passerelle est commissionnée.",
        )
    }

    private suspend fun readHttp(host: String, gateway: Gateway): String =
        try {
            LocalHttpClient.get(
                host, gateway.port, "/production.json",
                username = "installer", password = "",
                deviceLabel = "passerelle Enphase",
            )
        } catch (e: ProviderException.Authentication) {
            throw ProviderException.Authentication(
                "La passerelle Enphase refuse la lecture locale " +
                    "sans jeton : son firmware est probablement " +
                    "en version 7 ou plus — laissez le port à " +
                    "443 et saisissez votre login/mot de passe " +
                    "Enlighten (ou un jeton) dans ce formulaire.",
            )
        }

    /**
     * Obtient un jeton JWT auprès d'Enphase avec le login/mot de
     * passe Enlighten du propriétaire (même principe que Home
     * Assistant / pyenphase). Ne fonctionne pas si le compte a la
     * double authentification : l'erreur le dit et renvoie vers le
     * jeton manuel. Les identifiants ne partent que vers les
     * serveurs Enphase en HTTPS.
     */
    private suspend fun fetchToken(
        email: String,
        password: String,
        serial: String,
    ): String = withContext(Dispatchers.IO) {
        val http = OkHttpClient()
        val loginBody = FormBody.Builder()
            .add("user[email]", email)
            .add("user[password]", password)
            .build()
        val loginRequest = Request.Builder()
            .url("https://enlighten.enphaseenergy.com/login/login.json")
            .post(loginBody)
            .build()
        val sessionId = try {
            http.newCall(loginRequest).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) null
                else runCatching {
                    JSONObject(text).optString("session_id")
                        .takeIf { it.isNotBlank() }
                }.getOrNull()
            }
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "Serveur Enphase injoignable pour obtenir le " +
                    "jeton (connexion Internet requise une fois, " +
                    "puis lecture 100 % locale).",
                e,
            )
        } ?: throw ProviderException.Authentication(
            "Connexion Enlighten refusée : vérifiez le login et " +
                "le mot de passe. Si votre compte Enphase utilise " +
                "la double authentification, la connexion " +
                "automatique est impossible : générez un jeton " +
                "sur entrez.enphaseenergy.com et collez-le dans " +
                "ce formulaire.",
        )
        val tokenBody = JSONObject()
            .put("session_id", sessionId)
            .put("serial_num", serial)
            .put("username", email)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val tokenRequest = Request.Builder()
            .url("https://entrez.enphaseenergy.com/tokens")
            .post(tokenBody)
            .build()
        val token = try {
            http.newCall(tokenRequest).execute().use { response ->
                val text = response.body?.string().orEmpty().trim()
                if (response.isSuccessful &&
                    text.startsWith("eyJ")
                ) {
                    text
                } else {
                    null
                }
            }
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "Serveur de jetons Enphase injoignable " +
                    "(entrez.enphaseenergy.com). Réessayez avec " +
                    "une connexion Internet active.",
                e,
            )
        } ?: throw ProviderException.Authentication(
            "Enphase n'a pas délivré de jeton pour cette " +
                "passerelle : vérifiez que le compte est bien " +
                "propriétaire du système, ou collez un jeton " +
                "généré sur entrez.enphaseenergy.com.",
        )
        token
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

    companion object {
        const val ID = "enphase_local"
        val INFO = ProviderInfo(
            id = ID,
            displayName = "Enphase — Envoy / IQ Gateway (local)",
            capabilities = setOf(
                ProviderCapability.PV,
                ProviderCapability.PERIOD_ENERGIES,
                ProviderCapability.DEVICE_LIST,
            ),
            requiresAccount = false,
        )

        /**
         * GET HTTPS vers un équipement LOCAL uniquement (adresse
         * validée privée/.local avant connexion). La passerelle
         * Enphase présente un certificat auto-signé : la validation
         * d'autorité est donc désactivée pour cette seule connexion
         * locale, comme le fait Home Assistant ; le jeton Bearer
         * reste l'authentification, et rien ne vise Internet ici.
         */
        suspend fun httpsGet(
            host: String,
            port: Int,
            path: String,
            token: String?,
            connectTimeoutMs: Int = 4_000,
            readTimeoutMs: Int = 8_000,
        ): LocalHttpClient.RawResponse = withContext(Dispatchers.IO) {
            val cleanHost = host.trim().trim('[', ']')
            if (!LocalHttpClient.isLocalHost(cleanHost)) {
                throw ProviderException.Service(
                    "Adresse refusée : passerelle Enphase locale " +
                        "uniquement.",
                )
            }
            try {
                val trustAll = arrayOf<TrustManager>(
                    object : X509TrustManager {
                        override fun checkClientTrusted(
                            chain: Array<out X509Certificate>?,
                            authType: String?,
                        ) = Unit

                        override fun checkServerTrusted(
                            chain: Array<out X509Certificate>?,
                            authType: String?,
                        ) = Unit

                        override fun getAcceptedIssuers():
                            Array<X509Certificate> = emptyArray()
                    },
                )
                val context = SSLContext.getInstance("TLS")
                context.init(null, trustAll, SecureRandom())
                val socket = context.socketFactory.createSocket()
                    as SSLSocket
                socket.use {
                    it.connect(
                        InetSocketAddress(
                            InetAddress.getByName(cleanHost), port,
                        ),
                        connectTimeoutMs,
                    )
                    it.soTimeout = readTimeoutMs
                    it.startHandshake()
                    val hostHeader = if (cleanHost.contains(":")) {
                        "[$cleanHost]:$port"
                    } else {
                        "$cleanHost:$port"
                    }
                    val request = buildString {
                        append("GET $path HTTP/1.1\r\n")
                        append("Host: $hostHeader\r\n")
                        append("Accept: application/json\r\n")
                        append("Connection: close\r\n")
                        if (!token.isNullOrBlank()) {
                            append("Authorization: Bearer $token\r\n")
                        }
                        append("\r\n")
                    }
                    it.outputStream.write(
                        request.toByteArray(Charsets.US_ASCII),
                    )
                    it.outputStream.flush()
                    readResponse(
                        BufferedInputStream(it.inputStream),
                    )
                }
            } catch (e: ProviderException) {
                throw e
            } catch (e: IOException) {
                throw ProviderException.Unreachable(
                    "Passerelle Enphase injoignable en HTTPS à " +
                        "cette adresse.",
                    e,
                )
            }
        }

        private fun readResponse(
            input: BufferedInputStream,
        ): LocalHttpClient.RawResponse {
            val headerBytes = ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = input.read()
                if (b < 0) break
                headerBytes.write(b)
                state = when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> 4
                    else -> if (b == '\r'.code) 1 else 0
                }
                if (state == 4) break
                if (headerBytes.size() > 32 * 1024) {
                    throw ProviderException.Service(
                        "Réponse passerelle Enphase illisible.",
                    )
                }
            }
            val headers = headerBytes.toString(Charsets.US_ASCII.name())
            val status = headers.lineSequence().firstOrNull()
                ?.split(" ")?.getOrNull(1)?.toIntOrNull()
                ?: throw ProviderException.Service(
                    "Réponse passerelle Enphase illisible.",
                )
            val headerMap = headers.lineSequence().drop(1)
                .mapNotNull { line ->
                    val idx = line.indexOf(':')
                    if (idx <= 0) null
                    else line.substring(0, idx).trim().lowercase() to
                        line.substring(idx + 1).trim()
                }.toMap()
            val body = if (headerMap["transfer-encoding"]
                    ?.contains("chunked", true) == true
            ) {
                readChunked(input)
            } else {
                readBounded(
                    input, headerMap["content-length"]?.toIntOrNull(),
                )
            }
            return LocalHttpClient.RawResponse(
                status, headerMap, body.toString(Charsets.UTF_8),
            )
        }

        private const val MAX_BODY_BYTES = 2 * 1024 * 1024

        private fun readBounded(
            input: BufferedInputStream,
            length: Int?,
        ): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var remaining = length
            while (remaining == null || remaining > 0) {
                val toRead = if (remaining == null) {
                    buffer.size
                } else {
                    minOf(buffer.size, remaining)
                }
                val read = input.read(buffer, 0, toRead)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > MAX_BODY_BYTES) {
                    throw ProviderException.Service(
                        "Réponse passerelle Enphase trop volumineuse.",
                    )
                }
                if (remaining != null) remaining -= read
            }
            return out.toByteArray()
        }

        private fun readChunked(
            input: BufferedInputStream,
        ): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLine(input)
                    ?: throw ProviderException.Service(
                        "Réponse passerelle Enphase tronquée.",
                    )
                val size = sizeLine.substringBefore(';').trim()
                    .toIntOrNull(16)
                    ?: throw ProviderException.Service(
                        "Réponse passerelle Enphase illisible.",
                    )
                if (size == 0) {
                    while (true) {
                        val line = readLine(input)
                        if (line.isNullOrEmpty()) break
                    }
                    break
                }
                var remaining = size
                val buffer = ByteArray(8192)
                while (remaining > 0) {
                    val read = input.read(
                        buffer, 0, minOf(buffer.size, remaining),
                    )
                    if (read < 0) {
                        throw ProviderException.Service(
                            "Réponse passerelle Enphase tronquée.",
                        )
                    }
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BODY_BYTES) {
                        throw ProviderException.Service(
                            "Réponse passerelle Enphase trop " +
                                "volumineuse.",
                        )
                    }
                    remaining -= read
                }
                readLine(input)
            }
            return out.toByteArray()
        }

        private fun readLine(input: BufferedInputStream): String? {
            val out = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) {
                    return if (out.size() == 0) null
                    else out.toString("US-ASCII")
                }
                if (b == '\n'.code) break
                if (b != '\r'.code) out.write(b)
                if (out.size() > 8192) {
                    throw ProviderException.Service(
                        "Réponse passerelle Enphase illisible.",
                    )
                }
            }
            return out.toString("US-ASCII")
        }
    }
}
