package fr.sos82.isycloudbuddy.provider.hoymileswifi

import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.provider.ProviderException
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Connecteur Hoymiles WiFi officiel local (v0.3.80-dev) :
 * HMS-W à WiFi intégré et DTU-WLite officiel, lecture seule,
 * sans login ni cloud, adresse locale uniquement.
 *
 * Cadence : relecture toutes les ~60 s côté application
 * (PvCadence), et cache de 35 s ici pour qu'un test suivi d'un
 * enregistrement ne relise pas le DTU coup sur coup — le DTU
 * impose au moins 32 s entre lectures et lire plus souvent
 * peut couper son envoi vers le cloud Hoymiles. Requêtes
 * espacées d'au moins 2 s, comme la bibliothèque de référence.
 * Aucune commande d'écriture, même en Expert.
 */
class HoymilesWifiProvider(
    private val sourceId: String,
    private val label: String,
    private val host: String,
    private val port: Int = HoymilesWifiProtocol.DEFAULT_PORT,
) {

    suspend fun fetchPvData(): PvConnectorData = mutex.withLock {
        val cleanHost = host.trim()
        if (!LocalHttpClient.isLocalHost(cleanHost)) {
            throw ProviderException.Service(
                "Adresse Hoymiles WiFi refusée : saisissez " +
                    "l'adresse locale de l'appareil sur votre " +
                    "réseau domestique (même Wi-Fi que le téléphone).",
            )
        }
        val cacheKey = "$cleanHost:$port"
        val nowMs = System.currentTimeMillis()
        cache[cacheKey]?.let { (atMs, data) ->
            if (nowMs - atMs < CACHE_MS) {
                return@withLock data.copy(
                    sourceId = sourceId, label = label,
                    kind = PvSourceKind.HOYMILES_WIFI,
                )
            }
        }
        val data = withContext(Dispatchers.IO) { readAll(cleanHost) }
        if (data.inverters.isEmpty()) {
            throw ProviderException.Service(
                "Hoymiles WiFi joignable mais aucun " +
                    "micro-onduleur remonté : vérifiez qu'il " +
                    "produit (en journée) et, pour un DTU-WLite, " +
                    "qu'il voit ses micro-onduleurs en radio.",
            )
        }
        cache[cacheKey] = System.currentTimeMillis() to data
        data
    }

    private suspend fun readAll(cleanHost: String): PvConnectorData {
        // 1. APPInfo en clair : horloge DTU, drapeau de
        // chiffrement et enc_rand (firmware v01.x).
        val hostEpochSec = System.currentTimeMillis() / 1000
        val infoFrame = exchange(
            cleanHost,
            HoymilesWifiProtocol.CMD_APP_INFO_REQUEST,
            HoymilesWifiProtocol.appInfoRequest(
                timeYmdHms(hostEpochSec), hostEpochSec,
            ),
            encrypted = false,
            encRand = null,
        )
        val info = try {
            HoymilesWifiProtocol.parseAppInfo(infoFrame.payload)
        } catch (e: Exception) {
            throw ProviderException.Service(
                "Réponse Hoymiles WiFi illisible (APPInfo) : " +
                    "vérifiez qu'il s'agit bien d'un HMS-W ou " +
                    "d'un DTU-WLite officiel, pas d'OpenDTU.",
                e,
            )
        }
        val encRand = if (info.encrypted) {
            info.encRand ?: throw ProviderException.Service(
                "Firmware Hoymiles chiffré détecté mais données " +
                    "de chiffrement absentes de la réponse : " +
                    "redémarrez l'appareil puis réessayez.",
            )
        } else {
            null
        }
        val offsetSec = info.timestampSec
            ?.let { it - hostEpochSec }
            ?.takeIf { it in -86400..86400 } ?: 0L

        // 2. RealDataNew paginé (cp = page demandée).
        val pages = mutableListOf<PvConnectorData>()
        var cp = 0
        var totalPages = 1
        while (cp < totalPages && cp < 20) {
            val epochSec = System.currentTimeMillis() / 1000 + offsetSec
            val frame = exchange(
                cleanHost,
                HoymilesWifiProtocol.CMD_REAL_DATA_NEW_REQUEST,
                HoymilesWifiProtocol.realDataNewRequest(
                    timeYmdHms(epochSec), cp, epochSec,
                ),
                encrypted = info.encrypted,
                encRand = encRand,
            )
            val page = try {
                HoymilesWifiProtocol.parseRealDataNew(
                    frame.payload, sourceId, label,
                    System.currentTimeMillis(),
                )
            } catch (e: Exception) {
                throw ProviderException.Service(
                    "Réponse Hoymiles WiFi illisible " +
                        "(données temps réel).",
                    e,
                )
            }
            if (cp == 0 && page.totalPages > 1) {
                totalPages = page.totalPages
            }
            pages += page.data
            cp++
        }
        return HoymilesWifiProtocol.mergePages(pages)
    }

    private fun timeYmdHms(epochSec: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochSecond(epochSec))

    /**
     * Une connexion neuve par requête, comme la référence.
     * Lecture en boucle de la trame exacte (la référence lit
     * 1024 octets en une fois, fragile si TCP fragmente).
     */
    private suspend fun exchange(
        cleanHost: String,
        command: Int,
        payload: ByteArray,
        encrypted: Boolean,
        encRand: ByteArray?,
    ): HoymilesWifiProtocol.Frame {
        pace()
        val sequence = sequenceCounter.incrementAndGet() and 0xFFFF
        val request = HoymilesWifiProtocol.buildFrame(
            command, sequence, payload, encRand,
        )
        val bytes = try {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(cleanHost, port),
                    CONNECT_TIMEOUT_MS,
                )
                socket.soTimeout = READ_TIMEOUT_MS
                val output = socket.getOutputStream()
                output.write(request)
                output.flush()
                val input = socket.getInputStream()
                val header = readExactly(input, 10)
                val length = ((header[8].toInt() and 0xFF) shl 8) or
                    (header[9].toInt() and 0xFF)
                if (length < 10 || length > MAX_FRAME_BYTES) {
                    throw ProviderException.Service(
                        "Réponse Hoymiles WiFi de longueur " +
                            "invalide : vérifiez l'adresse et " +
                            "le port 10081.",
                    )
                }
                val rest = readExactly(
                    input, length - 10 + if (encrypted) 16 else 0,
                )
                header + rest
            }
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "Hoymiles WiFi injoignable à l'adresse saisie " +
                    "(port $port) : même Wi-Fi que le téléphone, " +
                    "appareil alimenté et en production, adresse " +
                    "à jour dans votre box. En 5G, cette source " +
                    "locale est injoignable.",
                e,
            )
        }
        return try {
            HoymilesWifiProtocol.parseFrame(bytes, encrypted, encRand)
        } catch (e: Exception) {
            throw ProviderException.Service(
                "Réponse Hoymiles WiFi illisible ou refusée : " +
                    "vérifiez qu'il s'agit bien d'un HMS-W ou " +
                    "d'un DTU-WLite officiel, pas d'OpenDTU.",
                e,
            )
        }
    }

    private fun readExactly(
        input: java.io.InputStream,
        size: Int,
    ): ByteArray {
        val buffer = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = input.read(buffer, read, size - read)
            if (n < 0) throw EOFException("réponse tronquée")
            read += n
        }
        return buffer
    }

    /** Au moins 2 s entre requêtes, comme la référence. */
    private suspend fun pace() {
        val now = System.currentTimeMillis()
        val wait = lastRequestMs + PACE_MS - now
        if (lastRequestMs > 0 && wait > 0) delay(wait)
        lastRequestMs = System.currentTimeMillis()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val MAX_FRAME_BYTES = 256 * 1024
        private const val PACE_MS = 2_100L

        /** Anti-pilonnage : pas de relecture avant 35 s. */
        private const val CACHE_MS = 35_000L

        private val mutex = Mutex()
        private val sequenceCounter = AtomicInteger(0)
        private var lastRequestMs = 0L
        private val cache =
            mutableMapOf<String, Pair<Long, PvConnectorData>>()
    }
}
