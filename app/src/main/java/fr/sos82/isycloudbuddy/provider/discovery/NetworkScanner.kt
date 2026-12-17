package fr.sos82.isycloudbuddy.provider.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import fr.sos82.isycloudbuddy.domain.DISCOVERY_PORTS
import fr.sos82.isycloudbuddy.domain.DetectedDevice
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.classifyEnphase
import fr.sos82.isycloudbuddy.domain.classifyF1atb
import fr.sos82.isycloudbuddy.domain.classifyMr1
import fr.sos82.isycloudbuddy.domain.classifyOpenDtu
import fr.sos82.isycloudbuddy.domain.classifyShelly
import fr.sos82.isycloudbuddy.domain.classifyTitan
import fr.sos82.isycloudbuddy.domain.mergeDetected
import fr.sos82.isycloudbuddy.domain.subnetHosts
import fr.sos82.isycloudbuddy.provider.enphase.EnphaseProvider
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Détection automatique des appareils locaux (v0.3.9), uniquement
 * sur appui explicite de l'utilisateur :
 *
 * 1. Découverte mDNS/NSD (_shelly._tcp, _http._tcp) — les Shelly
 *    s'annoncent, OpenDTU aussi souvent (opendtu.local).
 * 2. Scan du sous-réseau local (borné au /24 du téléphone) avec
 *    sondes TCP courtes sur 80/8080/8899, concurrence bornée.
 * 3. Empreintes HTTP en lecture seule sur les hôtes répondants,
 *    via les mêmes endpoints que les connecteurs. Aucune commande
 *    d'écriture n'est jamais envoyée pendant la détection.
 *
 * Rien ne quitte le réseau local. Annulable à tout moment.
 */
object NetworkScanner {

    /** Avancement remonté à l'interface pendant la détection. */
    data class Progress(
        val phase: String,
        /** 0..1, null si indéterminé (phase mDNS). */
        val fraction: Float?,
        val found: List<DetectedDevice>,
    )

    sealed interface Outcome {
        data class Done(val devices: List<DetectedDevice>) : Outcome
        /** Pas de Wi-Fi/Ethernet local (5G, hors ligne…). */
        data class NoLocalNetwork(val message: String) : Outcome
    }

    private const val CONNECT_TIMEOUT_MS = 300
    private const val FINGERPRINT_CONNECT_MS = 900
    private const val FINGERPRINT_READ_MS = 1_500
    private const val MAX_PARALLEL = 48
    private const val MDNS_WINDOW_MS = 4_500L

    /**
     * Lance la détection complète. [onProgress] est appelé depuis
     * des fils d'arrière-plan : l'appelant bascule sur le fil UI.
     * Lève [CancellationException] si l'utilisateur annule.
     */
    suspend fun discover(
        context: Context,
        onProgress: (Progress) -> Unit,
    ): Outcome {
        val local = localNetwork(context)
            ?: return Outcome.NoLocalNetwork(
                "Aucun réseau local détecté : connectez votre " +
                    "téléphone au Wi-Fi de la maison (la détection " +
                    "ne fonctionne pas en 5G), puis réessayez. " +
                    "La saisie manuelle de l'adresse reste possible.",
            )
        val hosts = subnetHosts(local.ip, local.prefixLength)
        val found = ConcurrentLinkedQueue<DetectedDevice>()
        fun report(phase: String, fraction: Float?) {
            onProgress(
                Progress(phase, fraction, mergeDetected(found.toList())),
            )
        }
        report("Recherche sur votre réseau local…", null)
        coroutineScope {
            val mdns = async(Dispatchers.IO) {
                discoverMdns(context) { device ->
                    found += device
                    report("Recherche sur votre réseau local…", null)
                }
            }
            val scan = async(Dispatchers.IO) {
                scanSubnet(hosts) { done, total, devices ->
                    found += devices
                    report(
                        "Scan du réseau local : $done / $total adresses…",
                        if (total == 0) 1f else done.toFloat() / total,
                    )
                }
            }
            scan.await()
            // Laisser le mDNS finir sa fenêtre sans bloquer au-delà.
            withTimeoutOrNull(MDNS_WINDOW_MS) { mdns.await() }
            mdns.cancel()
        }
        currentCoroutineContext().ensureActive()
        val devices = mergeDetected(found.toList())
        onProgress(Progress("Détection terminée", 1f, devices))
        return Outcome.Done(devices)
    }

    // ---------- Réseau local du téléphone ----------

    private data class LocalNetwork(val ip: String, val prefixLength: Int)

    private fun localNetwork(context: Context): LocalNetwork? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        val isLocal = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!isLocal) return null
        val link = cm.getLinkProperties(network) ?: return null
        val address = link.linkAddresses.firstOrNull {
            it.address is Inet4Address && !it.address.isLoopbackAddress
        } ?: return null
        val ip = address.address.hostAddress ?: return null
        if (!LocalHttpClient.isLocalHost(ip)) return null
        return LocalNetwork(ip, address.prefixLength)
    }

    // ---------- Scan du sous-réseau + empreintes ----------

    private suspend fun scanSubnet(
        hosts: List<String>,
        onHostDone: (Int, Int, List<DetectedDevice>) -> Unit,
    ) = coroutineScope {
        val semaphore = Semaphore(MAX_PARALLEL)
        val done = AtomicInteger(0)
        hosts.map { host ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    currentCoroutineContext().ensureActive()
                    val devices = probeHost(host)
                    onHostDone(done.incrementAndGet(), hosts.size, devices)
                }
            }
        }.awaitAll()
    }

    /** Sonde les ports utiles d'un hôte et identifie ce qui répond. */
    private suspend fun probeHost(ip: String): List<DetectedDevice> {
        val devices = mutableListOf<DetectedDevice>()
        for (port in DISCOVERY_PORTS) {
            currentCoroutineContext().ensureActive()
            if (!isPortOpen(ip, port)) continue
            when (port) {
                80 -> devices += fingerprintPort80(ip)
                443 -> devices += fingerprintPort443(ip)
                8080 -> devices += fingerprintPort8080(ip)
                10081 -> devices += DetectedDevice(
                    ip = ip,
                    port = 10081,
                    kind = DetectedKind.HOYMILES_WIFI,
                    detail = "Port 10081 ouvert : Hoymiles WiFi " +
                        "officiel probable (HMS-W ou DTU-WLite), " +
                        "à confirmer par le test de connexion",
                )
                8899 -> devices += DetectedDevice(
                    ip = ip,
                    port = 8899,
                    kind = DetectedKind.DEYE_LOGGER,
                    detail = "Port 8899 ouvert : logger Solarman/Deye " +
                        "probable, à confirmer par le test de connexion",
                )
            }
        }
        return devices
    }

    private fun isPortOpen(ip: String, port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
            true
        }
    } catch (e: Exception) {
        false
    }

    private suspend fun fingerprintGet(
        ip: String,
        port: Int,
        path: String,
        method: String = "GET",
    ): LocalHttpClient.RawResponse? = try {
        LocalHttpClient.getRaw(
            host = ip,
            port = port,
            path = path,
            deviceLabel = "appareil local",
            method = method,
            connectTimeoutMs = FINGERPRINT_CONNECT_MS,
            readTimeoutMs = FINGERPRINT_READ_MS,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun fingerprintPort80(ip: String): List<DetectedDevice> {
        // Shelly Gen2/Gen3, puis Gen1, puis OpenDTU.
        val shelly = fingerprintGet(ip, 80, "/rpc/Shelly.GetDeviceInfo")
        if (shelly != null && shelly.status == 200) {
            classifyShelly(shelly.body)?.let { name ->
                return listOf(
                    DetectedDevice(ip, 80, DetectedKind.SHELLY, name = name),
                )
            }
        }
        if (shelly != null && (shelly.status == 401 || shelly.status == 403) &&
            shelly.headers["www-authenticate"]
                ?.contains("Digest", ignoreCase = true) == true
        ) {
            // Shelly présent mais protégé par mot de passe.
            return listOf(
                DetectedDevice(
                    ip, 80, DetectedKind.SHELLY,
                    name = "Shelly (mot de passe défini)",
                    detail = "Saisissez son mot de passe dans le formulaire",
                ),
            )
        }
        val gen1 = fingerprintGet(ip, 80, "/shelly")
        if (gen1 != null && gen1.status == 200) {
            classifyShelly(gen1.body)?.let { name ->
                return listOf(
                    DetectedDevice(ip, 80, DetectedKind.SHELLY, name = name),
                )
            }
        }
        // Passerelle Enphase ancien firmware (HTTP, /info libre).
        val envoy = fingerprintGet(ip, 80, "/info")
        if (envoy != null && envoy.status == 200) {
            classifyEnphase(envoy.body)?.let { name ->
                return listOf(
                    DetectedDevice(
                        ip, 80, DetectedKind.ENPHASE, name = name,
                    ),
                )
            }
        }
        val router = fingerprintGet(ip, 80, "/ajax_data")
        if (router != null && router.status == 200) {
            classifyF1atb(router.body)?.let { name ->
                return listOf(
                    DetectedDevice(
                        ip, 80, DetectedKind.F1ATB, name = name,
                    ),
                )
            }
        }
        val dtu = fingerprintGet(ip, 80, "/api/livedata/status")
        if (dtu != null && dtu.status == 200) {
            classifyOpenDtu(dtu.body)?.let { name ->
                return listOf(
                    DetectedDevice(ip, 80, DetectedKind.OPENDTU, name = name),
                )
            }
        }
        return emptyList()
    }

    /** Passerelle Enphase firmware 7+ : /info en HTTPS local
     *  (certificat auto-signé), sans authentification. */
    private suspend fun fingerprintPort443(
        ip: String,
    ): List<DetectedDevice> {
        val response = try {
            EnphaseProvider.httpsGet(
                ip, 443, "/info", token = null,
                connectTimeoutMs = FINGERPRINT_CONNECT_MS,
                readTimeoutMs = FINGERPRINT_READ_MS,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (response != null && response.status == 200) {
            classifyEnphase(response.body)?.let { name ->
                return listOf(
                    DetectedDevice(
                        ip, 443, DetectedKind.ENPHASE, name = name,
                    ),
                )
            }
        }
        return emptyList()
    }

    private suspend fun fingerprintPort8080(ip: String): List<DetectedDevice> {
        val devices = mutableListOf<DetectedDevice>()
        val mr1 = fingerprintGet(ip, 8080, "/rpc/Meter.JsonData")
        if (mr1 != null && mr1.status == 200) {
            classifyMr1(mr1.body)?.let { name ->
                devices += DetectedDevice(
                    ip, 8080, DetectedKind.MR1, name = name,
                )
            }
        }
        if (devices.isEmpty()) {
            // Lecture seule : mêmes registres que le connecteur Titan,
            // sous-ensemble minimal pour l'empreinte.
            val titan = fingerprintGet(
                ip, 8080,
                "/rpc/Indevolt.GetData?config={\"t\":[6009,6002,6000,6001]}",
                method = "POST",
            )
            if (titan != null && titan.status == 200) {
                classifyTitan(titan.body)?.let { name ->
                    devices += DetectedDevice(
                        ip, 8080, DetectedKind.TITAN, name = name,
                    )
                }
            }
        }
        return devices
    }

    // ---------- Découverte mDNS / NSD ----------

    private suspend fun discoverMdns(
        context: Context,
        onDevice: (DetectedDevice) -> Unit,
    ) {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val wifi = context.applicationContext
            .getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("isycloudbuddy-discovery")
            ?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        try {
            for (type in listOf("_shelly._tcp", "_enphase-envoy._tcp", "_http._tcp")) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) = Unit
                    override fun onDiscoveryStopped(serviceType: String) = Unit
                    override fun onStartDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) = Unit

                    override fun onStopDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) = Unit

                    override fun onServiceLost(service: NsdServiceInfo) = Unit

                    override fun onServiceFound(service: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        runCatching {
                            nsd.resolveService(
                                service,
                                object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(
                                        info: NsdServiceInfo,
                                        errorCode: Int,
                                    ) = Unit

                                    override fun onServiceResolved(
                                        info: NsdServiceInfo,
                                    ) {
                                        mdnsDevice(type, info)?.let(onDevice)
                                    }
                                },
                            )
                        }
                    }
                }
                listeners += listener
                runCatching {
                    nsd.discoverServices(
                        type,
                        NsdManager.PROTOCOL_DNS_SD,
                        listener,
                    )
                }
            }
            delay(MDNS_WINDOW_MS)
        } finally {
            listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
            runCatching { lock?.release() }
        }
    }

    /**
     * Convertit un service mDNS résolu en appareil candidat. Le type
     * _shelly._tcp est explicite ; pour _http._tcp, on ne retient que
     * les noms évoquant OpenDTU ou Shelly (le scan + empreinte fait
     * foi pour le reste, pour éviter les faux positifs).
     */
    private fun mdnsDevice(
        type: String,
        info: NsdServiceInfo,
    ): DetectedDevice? {
        @Suppress("DEPRECATION")
        val ip = info.host?.hostAddress ?: return null
        if (!LocalHttpClient.isLocalHost(ip)) return null
        val serviceName = info.serviceName ?: ""
        val lower = serviceName.lowercase()
        val port = if (info.port in 1..65535) info.port else 80
        return when {
            type == "_shelly._tcp" || lower.contains("shelly") ->
                DetectedDevice(
                    ip = ip,
                    port = port,
                    kind = DetectedKind.SHELLY,
                    name = serviceName.takeIf { it.isNotBlank() },
                    detail = "Annoncé en mDNS",
                    viaMdns = true,
                )
            type == "_enphase-envoy._tcp" ||
                lower.contains("envoy") -> DetectedDevice(
                ip = ip,
                port = if (port == 80) 443 else port,
                kind = DetectedKind.ENPHASE,
                name = serviceName.takeIf { it.isNotBlank() },
                detail = "Annoncé en mDNS",
                viaMdns = true,
            )
            lower.contains("opendtu") ->
                DetectedDevice(
                    ip = ip,
                    port = port,
                    kind = DetectedKind.OPENDTU,
                    name = serviceName.takeIf { it.isNotBlank() },
                    detail = "Annoncé en mDNS",
                    viaMdns = true,
                )
            else -> null
        }
    }
}
