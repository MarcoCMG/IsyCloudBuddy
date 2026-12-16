package fr.sos82.isycloudbuddy.provider.opendtu

import fr.sos82.isycloudbuddy.provider.ProviderException
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Client HTTP minimal, réservé aux équipements du réseau local
 * (OpenDTU). Choix assumé et documenté :
 *
 * - Le manifeste garde `usesCleartextTraffic=false` : aucun trafic en
 *   clair via la pile HTTP Android/OkHttp, vers qui que ce soit.
 * - Android ne permet pas une network security config dynamique par
 *   adresse saisie (pas de plages CIDR) ; ce client socket direct est
 *   donc limité par construction à l'adresse locale saisie par
 *   l'utilisateur, validée comme privée/locale avant toute connexion
 *   (voir [isLocalHost]) : impossible de viser Internet en clair.
 * - GET uniquement, délais courts, réponses bornées, Basic Auth
 *   optionnelle. Aucun journal d'identifiants ni de corps de réponse.
 */
object LocalHttpClient {

    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024

    /**
     * Vrai si [host] désigne un équipement local : IP privée, boucle
     * locale, link-local, nom mDNS `.local`, ou nom d'hôte sans point
     * (résolution LAN). Un nom de domaine public est refusé.
     */
    fun isLocalHost(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".local")) return true
        val ipv4 = h.split(".")
        if (ipv4.size == 4 && ipv4.all { it.toIntOrNull() in 0..255 }) {
            val a = ipv4[0].toInt()
            val b = ipv4[1].toInt()
            return a == 10 || a == 127 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254)
        }
        if (h.contains(":")) {
            // IPv6 : boucle locale, link-local fe80::/10, ULA fc00::/7.
            return h == "::1" || h.startsWith("fe8") || h.startsWith("fe9") ||
                h.startsWith("fea") || h.startsWith("feb") ||
                h.startsWith("fc") || h.startsWith("fd")
        }
        // Nom d'hôte LAN sans domaine (ex. « opendtu ») ; un FQDN public
        // contient un point et n'est pas accepté en clair.
        return !h.contains(".") && h.all { it.isLetterOrDigit() || it == '-' }
    }

    data class RawResponse(
        val status: Int,
        val headers: Map<String, String>,
        val body: String,
    )

    /** GET http://host:port/path, retourne le corps texte (UTF-8).
     *  [deviceLabel] ne sert qu'aux messages d'erreur. */
    suspend fun get(
        host: String,
        port: Int,
        path: String,
        username: String? = null,
        password: String? = null,
        deviceLabel: String = "OpenDTU",
    ): String {
        val first = getRaw(host, port, path, username, password, deviceLabel)
        if (first.status == 200) return first.body
        // Authentification Digest (Shelly Gen2/Gen3 : utilisateur
        // « admin », algorithme SHA-256 annoncé par l'appareil).
        val challenge = first.headers["www-authenticate"]
        if ((first.status == 401 || first.status == 403) &&
            challenge != null && challenge.contains("Digest", true) &&
            password != null
        ) {
            // Mot de passe vide accepté : passerelle Enphase
            // firmware < 7, Digest « installer » sans mot de passe.
            val auth = digestAuthorization(
                challenge, username ?: "admin", password, path,
            )
            if (auth != null) {
                val second = getRaw(
                    host, port, path, null, null, deviceLabel,
                    extraHeaders = mapOf("Authorization" to auth),
                )
                if (second.status == 200) return second.body
                throw ProviderException.Authentication(
                    "$deviceLabel refuse l'accès : vérifiez le mot " +
                        "de passe (utilisateur admin).",
                )
            }
        }
        when (first.status) {
            401, 403 -> throw ProviderException.Authentication(
                "$deviceLabel refuse l'accès : vérifiez le mot de " +
                    "passe (utilisateur admin) ou activez l'accès " +
                    "lecture seule dans ses réglages.",
            )
            else -> throw ProviderException.Service(
                "$deviceLabel a répondu HTTP ${first.status}.",
            )
        }
    }

    /** POST sans corps (RPC Titan Indevolt.GetData, paramètres en
     *  query), même validation d'adresse locale que le GET. */
    suspend fun post(
        host: String,
        port: Int,
        path: String,
        deviceLabel: String = "Titan",
    ): String {
        val response = getRaw(
            host, port, path, null, null, deviceLabel,
            method = "POST",
        )
        if (response.status == 200) return response.body
        throw ProviderException.Service(
            "$deviceLabel a répondu HTTP ${response.status}.",
        )
    }

    /**
     * POST avec corps texte (v0.3.30, /ParaNew du routeur F1ATB) :
     * Content-Type text/plain impératif côté firmware, sinon
     * l'ESP32 parse le corps comme un formulaire et ignore
     * silencieusement le JSON. Même validation d'adresse locale.
     */
    suspend fun postText(
        host: String,
        port: Int,
        path: String,
        body: String,
        deviceLabel: String = "appareil local",
    ): String {
        val response = getRaw(
            host, port, path, null, null, deviceLabel,
            method = "POST",
            requestBody = body,
            contentType = "text/plain",
        )
        if (response.status in 200..299) return response.body
        throw ProviderException.Service(
            "$deviceLabel a répondu HTTP ${response.status}.",
        )
    }

    private fun digestAuthorization(
        challenge: String,
        username: String,
        password: String,
        uri: String,
    ): String? {
        fun field(name: String): String? =
            Regex(name + "\\s*=\\s*\"([^\"]*)\"")
                .find(challenge)?.groupValues?.get(1)
                ?: Regex(name + "\\s*=\\s*([^,\\s]+)")
                    .find(challenge)?.groupValues?.get(1)
        val realm = field("realm") ?: return null
        val nonce = field("nonce") ?: return null
        val qop = field("qop")?.split(",")?.map { it.trim() }
            ?.firstOrNull { it == "auth" }
        val algorithm = field("algorithm") ?: "MD5"
        val hashName = when {
            algorithm.contains("SHA-256", true) -> "SHA-256"
            algorithm.contains("SHA-512", true) -> "SHA-512-256"
            else -> "MD5"
        }
        fun hash(text: String): String? = try {
            MessageDigest.getInstance(hashName)
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
        val ha1 = hash("$username:$realm:$password") ?: return null
        val ha2 = hash("GET:$uri") ?: return null
        val cnonce = "isy" + System.nanoTime().toString(16)
        val nc = "00000001"
        val response = (if (qop != null) {
            hash("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
        } else {
            hash("$ha1:$nonce:$ha2")
        }) ?: return null
        return buildString {
            append("Digest username=\"$username\", realm=\"$realm\", ")
            append("nonce=\"$nonce\", uri=\"$uri\", ")
            append("algorithm=$algorithm, response=\"$response\"")
            if (qop != null) {
                append(", qop=$qop, nc=$nc, cnonce=\"$cnonce\"")
            }
            field("opaque")?.let { append(", opaque=\"$it\"") }
        }
    }

    suspend fun getRaw(
        host: String,
        port: Int,
        path: String,
        username: String? = null,
        password: String? = null,
        deviceLabel: String = "OpenDTU",
        extraHeaders: Map<String, String> = emptyMap(),
        method: String = "GET",
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
        requestBody: String? = null,
        contentType: String? = null,
    ): RawResponse = withContext(Dispatchers.IO) {
        val cleanHost = host.trim().trim('[', ']')
        if (!isLocalHost(cleanHost)) {
            throw ProviderException.Service(
                "Adresse refusée : saisissez l'adresse locale de " +
                    "votre $deviceLabel (IP du réseau domestique ou " +
                    "nom .local), pas une adresse Internet.",
            )
        }
        if (port !in 1..65535) {
            throw ProviderException.Service("Port invalide : $port.")
        }
        try {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(
                        InetAddress.getByName(cleanHost), port,
                    ),
                    connectTimeoutMs,
                )
                socket.soTimeout = readTimeoutMs
                val hostHeader = if (cleanHost.contains(":")) {
                    "[$cleanHost]:$port"
                } else {
                    "$cleanHost:$port"
                }
                val request = buildString {
                    append("$method $path HTTP/1.1\r\n")
                    append("Host: $hostHeader\r\n")
                    append("Accept: application/json\r\n")
                    append("Connection: close\r\n")
                    if (method == "POST") {
                        val bodyBytes = requestBody
                            ?.toByteArray(Charsets.UTF_8)
                        if (contentType != null) {
                            append("Content-Type: $contentType\r\n")
                        }
                        append(
                            "Content-Length: " +
                                "${bodyBytes?.size ?: 0}\r\n",
                        )
                    }
                    if (!password.isNullOrEmpty() &&
                        extraHeaders["Authorization"] == null
                    ) {
                        val credentials = Base64.getEncoder().encodeToString(
                            "${username ?: "admin"}:$password"
                                .toByteArray(Charsets.UTF_8),
                        )
                        append("Authorization: Basic $credentials\r\n")
                    }
                    extraHeaders.forEach { (name, value) ->
                        append("$name: $value\r\n")
                    }
                    append("\r\n")
                }
                socket.getOutputStream().write(
                    request.toByteArray(Charsets.US_ASCII),
                )
                requestBody?.let { body ->
                    socket.getOutputStream().write(
                        body.toByteArray(Charsets.UTF_8),
                    )
                }
                socket.getOutputStream().flush()
                readResponse(BufferedInputStream(socket.getInputStream()), deviceLabel)
            }
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "$deviceLabel injoignable à cette adresse. Vérifiez " +
                    "que le téléphone est sur le même Wi-Fi que " +
                    "l'appareil et que l'adresse IP est la bonne.",
                e,
            )
        }
    }

    private fun readResponse(
        input: BufferedInputStream,
        deviceLabel: String,
    ): RawResponse {
        val headerBytes = ByteArrayOutputStream()
        var state = 0 // recherche de \r\n\r\n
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
                    "Réponse $deviceLabel illisible (en-têtes trop longs).",
                )
            }
        }
        val headers = headerBytes.toString(Charsets.US_ASCII.name())
        val status = headers.lineSequence().firstOrNull()
            ?.split(" ")?.getOrNull(1)?.toIntOrNull()
            ?: throw ProviderException.Service(
                "Réponse $deviceLabel illisible : est-ce bien un $deviceLabel ?",
            )
        val headerMap = headers.lineSequence().drop(1)
            .mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) null
                else line.substring(0, idx).trim().lowercase() to
                    line.substring(idx + 1).trim()
            }.toMap()

        val body = if (headerMap["transfer-encoding"]
                ?.contains("chunked", ignoreCase = true) == true
        ) {
            readChunked(input, deviceLabel)
        } else {
            val length = headerMap["content-length"]?.toIntOrNull()
            readBounded(input, length, deviceLabel)
        }

        return RawResponse(status, headerMap, body.toString(Charsets.UTF_8))
    }

    private fun readBounded(
        input: BufferedInputStream,
        length: Int?,
        deviceLabel: String,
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
                throw ProviderException.Service("Réponse $deviceLabel trop volumineuse.")
            }
            if (remaining != null) remaining -= read
        }
        return out.toByteArray()
    }

    private fun readChunked(
        input: BufferedInputStream,
        deviceLabel: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input)
                ?: throw ProviderException.Service("Réponse $deviceLabel tronquée.")
            val size = sizeLine.substringBefore(';').trim()
                .toIntOrNull(16)
                ?: throw ProviderException.Service("Réponse $deviceLabel illisible.")
            if (size == 0) {
                // Trailers éventuels jusqu'à la ligne vide.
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
                    throw ProviderException.Service("Réponse $deviceLabel tronquée.")
                }
                out.write(buffer, 0, read)
                if (out.size() > MAX_BODY_BYTES) {
                    throw ProviderException.Service(
                        "Réponse $deviceLabel trop volumineuse.",
                    )
                }
                remaining -= read
            }
            readLine(input) // CRLF de fin de chunk
        }
        return out.toByteArray()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) {
                throw ProviderException.Service("Réponse illisible.")
            }
        }
        return out.toString("US-ASCII")
    }
}
