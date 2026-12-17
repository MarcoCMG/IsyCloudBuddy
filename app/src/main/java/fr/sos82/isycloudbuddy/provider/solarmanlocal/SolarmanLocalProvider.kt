package fr.sos82.isycloudbuddy.provider.solarmanlocal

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
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Refus Modbus nommé : registre, fonction et code, sans identifiant. */
class ModbusRefusal(
    val code: Int,
    val function: Int,
    val register: Int,
    profile: String,
) : ProviderException.Service(
    "Le micro-onduleur refuse la lecture du registre 0x" +
        register.toString(16).uppercase().padStart(4, '0') +
        " (profil " + SolarmanLocalProtocol.profileLabel(profile) +
        ", erreur Modbus " + code + " : " +
        SolarmanLocalProtocol.modbusErrorMeaning(code) + ").",
)

/** Résultat de l'essai automatique des profils connus. */
data class SolarmanProbeResult(
    val attempts: List<SolarmanLocalProtocol.ProfileAttempt>,
    val data: PvConnectorData?,
    val winningProfile: String?,
)

/**
 * Connecteur Solarman local (v0.3.2) : micro-onduleur Deye lu
 * directement via son logger WiFi sur le réseau domestique
 * (Modbus TCP encapsulé Solarman V5, port 8899), comme l'intégration
 * Home Assistant ha-solarman — sans compte ni cloud. C'est le chemin
 * recommandé pour un micro-onduleur Deye ; le cloud Solarman reste
 * disponible comme source distincte.
 *
 * Numéro de série du logger : découvert en UDP 48899 (unicast vers
 * l'adresse saisie, aucun broadcast), sinon 0 puis adoption du
 * numéro porté par la réponse ; saisie manuelle avancée possible
 * (secret chiffré par source). Lecture par défaut ; seule
 * écriture : le limiteur Deye (registre 40), en mode Expert
 * après confirmation, aucune reconfiguration du logger.
 */
class SolarmanLocalProvider(
    private val sourceId: String,
    private val label: String,
    private val host: String,
    private val port: Int = 8899,
    private val profile: String = SolarmanLocalProtocol.PROFILE_DEYE_MICRO,
    private val loggerSerial: Long = 0L,
) : EnergyProvider {

    override val info: ProviderInfo = INFO

    override suspend fun connect() {
        fetchPvData()
    }

    suspend fun fetchPvData(): PvConnectorData = fetchPvData(profile)

    suspend fun fetchPvData(
        useProfile: String,
    ): PvConnectorData = withContext(Dispatchers.IO) {
        val cleanHost = host.trim().trim('[', ']')
        if (!LocalHttpClient.isLocalHost(cleanHost)) {
            throw ProviderException.Service(
                "Adresse refusée : saisissez l'adresse locale du " +
                    "logger Solarman (IP du réseau domestique ou nom " +
                    ".local), pas une adresse Internet.",
            )
        }
        if (port !in 1..65535) {
            throw ProviderException.Service("Port invalide : $port.")
        }
        val plan = SolarmanLocalProtocol.planFor(useProfile)
        var serial = loggerSerial
        if (serial == 0L) {
            serial = discoverLoggerSerial(cleanHost) ?: 0L
        }
        try {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(InetAddress.getByName(cleanHost), port),
                    CONNECT_TIMEOUT_MS,
                )
                socket.soTimeout = READ_TIMEOUT_MS
                val session = Session(socket, serial, useProfile)
                val info = session.read(
                    plan.function, plan.infoAddress, plan.infoQuantity,
                )
                val realtime = if (
                    plan.realtimeAddress == plan.infoAddress &&
                    plan.realtimeQuantity == plan.infoQuantity
                ) {
                    info
                } else {
                    session.read(
                        plan.function,
                        plan.realtimeAddress,
                        plan.realtimeQuantity,
                    )
                }
                // Limiteur Deye (registre 40) : lecture optionnelle,
                // un refus ne fait pas échouer la source, la limite
                // est simplement absente de l'affichage.
                val limitRaw = if (
                    useProfile ==
                    SolarmanLocalProtocol.PROFILE_DEYE_MICRO
                ) {
                    runCatching {
                        session.read(
                            0x03,
                            SolarmanLocalProtocol
                                .DEYE_ACTIVE_POWER_LIMIT_REGISTER,
                            1,
                        ).firstOrNull()
                    }.getOrNull()
                } else {
                    null
                }
                val inverter = try {
                    SolarmanLocalProtocol.decode(
                        useProfile, info, realtime, label, limitRaw,
                    )
                } catch (e: IllegalArgumentException) {
                    throw ProviderException.Service(
                        e.message ?: "Profil incorrect.",
                    )
                }
                PvConnectorData(
                    sourceId = sourceId,
                    kind = PvSourceKind.SOLARMAN_LOCAL,
                    label = label,
                    totalPowerW = inverter.powerW,
                    yieldDayKwh = inverter.yieldDayKwh,
                    yieldTotalKwh = inverter.yieldTotalKwh,
                    inverters = listOf(inverter),
                    fetchedAtMs = System.currentTimeMillis(),
                )
            }
        } catch (e: ProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ProviderException.Unreachable(
                "Le logger Solarman ne répond pas (délai dépassé). " +
                    "Vérifiez l'adresse, le port 8899 et que le " +
                    "téléphone est sur le même Wi-Fi. La nuit, un " +
                    "micro-onduleur sans production peut être éteint.",
                e,
            )
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "Logger Solarman injoignable à cette adresse. " +
                    "Vérifiez que le téléphone est sur le même Wi-Fi " +
                    "et que le logger est en mode TCP serveur " +
                    "(port 8899, réglage par défaut).",
                e,
            )
        }
    }

    /**
     * Écrit le limiteur de puissance Deye (registre 40, FC16,
     * comme l'entité number de ha-solarman), borné 0..100 %,
     * un seul envoi, puis relecture du registre dans la même
     * session. Rend le pourcentage relu. Profil deye_micro et
     * adresse locale uniquement ; l'appelant exige le mode
     * Expert et une confirmation explicite.
     */
    suspend fun writeActivePowerLimit(
        percent: Int,
    ): Double = withContext(Dispatchers.IO) {
        require(profile == SolarmanLocalProtocol.PROFILE_DEYE_MICRO) {
            "Limiteur disponible uniquement pour le profil Deye micro."
        }
        val cleanHost = host.trim().trim('[', ']')
        if (!LocalHttpClient.isLocalHost(cleanHost)) {
            throw ProviderException.Service(
                "Adresse refusée : le limiteur ne s'écrit que " +
                    "sur le réseau local.",
            )
        }
        var serial = loggerSerial
        if (serial == 0L) {
            serial = discoverLoggerSerial(cleanHost) ?: 0L
        }
        try {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(InetAddress.getByName(cleanHost), port),
                    CONNECT_TIMEOUT_MS,
                )
                socket.soTimeout = READ_TIMEOUT_MS
                val session = Session(socket, serial, profile)
                session.writeRegister(
                    SolarmanLocalProtocol.DEYE_ACTIVE_POWER_LIMIT_REGISTER,
                    SolarmanLocalProtocol.deyeLimitRaw(percent),
                )
                val readBack = session.read(
                    0x03,
                    SolarmanLocalProtocol.DEYE_ACTIVE_POWER_LIMIT_REGISTER,
                    1,
                ).firstOrNull()
                SolarmanLocalProtocol.deyeLimitPercent(readBack)
                    ?: throw ProviderException.Service(
                        "Limite envoyée mais relecture illisible : " +
                            "vérifiez la valeur affichée après " +
                            "rafraîchissement.",
                    )
            }
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            throw ProviderException.Unreachable(
                "Logger Solarman injoignable : limite non envoyée. " +
                    "Vérifiez le Wi-Fi local et réessayez en journée.",
                e,
            )
        }
    }

    /**
     * Essai automatique des profils connus à l'ajout ou au test :
     * lecture seule, un par un, profil choisi d'abord, arrêt au
     * premier qui répond. Un logger injoignable arrête l'essai
     * (inutile d'empiler les délais) ; un refus Modbus ou un
     * décodage incohérent passe au profil suivant.
     */
    suspend fun probeProfiles(): SolarmanProbeResult {
        val attempts =
            mutableListOf<SolarmanLocalProtocol.ProfileAttempt>()
        for (candidate in SolarmanLocalProtocol.probeOrder(profile)) {
            try {
                val data = fetchPvData(candidate)
                attempts += SolarmanLocalProtocol.ProfileAttempt(
                    profile = candidate,
                    ok = true,
                    detail = "${data.inverters.size} micro-onduleur(s), " +
                        "${data.totalPowerW?.toInt() ?: 0} W",
                )
                return SolarmanProbeResult(attempts, data, candidate)
            } catch (e: ModbusRefusal) {
                attempts += SolarmanLocalProtocol.ProfileAttempt(
                    profile = candidate,
                    ok = false,
                    detail = "erreur Modbus ${e.code} : " +
                        SolarmanLocalProtocol.modbusErrorMeaning(e.code),
                    function = e.function,
                    register = e.register,
                    modbusCode = e.code,
                )
            } catch (e: ProviderException.Unreachable) {
                attempts += SolarmanLocalProtocol.ProfileAttempt(
                    profile = candidate,
                    ok = false,
                    detail = e.message ?: "logger injoignable",
                )
                break
            } catch (e: ProviderException) {
                attempts += SolarmanLocalProtocol.ProfileAttempt(
                    profile = candidate,
                    ok = false,
                    detail = e.message ?: "lecture refusée",
                )
            }
        }
        return SolarmanProbeResult(attempts, null, null)
    }

    /**
     * Découverte du numéro de série du logger : messages UDP 48899
     * en unicast vers l'adresse saisie (réponse « ip,mac,hostname »
     * où hostname est le numéro). Aucun broadcast, aucun scan.
     */
    private fun discoverLoggerSerial(host: String): Long? = try {
        DatagramSocket().use { socket ->
            socket.soTimeout = DISCOVERY_TIMEOUT_MS
            val address = InetAddress.getByName(host)
            for (message in listOf("WIFIKIT-214028-READ", "HF-A11ASSISTHREAD")) {
                val bytes = message.toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(bytes, bytes.size, address, 48899))
            }
            val buffer = ByteArray(256)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            val text = String(
                packet.data, 0, packet.length, Charsets.US_ASCII,
            )
            text.split(",").getOrNull(2)?.trim()?.toLongOrNull()
                ?.takeIf { it > 0 }
        }
    } catch (e: IOException) {
        null
    }

    /** Session V5 : une requête en vol, trames accolées gérées. */
    private inner class Session(
        private val socket: Socket,
        private var serial: Long,
        private val sessionProfile: String,
    ) {
        private var sequence = (1..254).random()
        private val pending = ArrayDeque<Byte>()
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()

        fun read(function: Int, address: Int, quantity: Int): IntArray {
            var lastError: String? = null
            repeat(2) { attempt ->
                sequence = (sequence + 1) and 0xFF
                val request = SolarmanLocalProtocol.buildRequest(
                    sequence, serial, function, address, quantity,
                )
                output.write(request)
                output.flush()
                val deadline = System.currentTimeMillis() + READ_TIMEOUT_MS
                while (System.currentTimeMillis() < deadline) {
                    val frame = nextFrame(deadline) ?: break
                    when (val parsed = SolarmanLocalProtocol.parseFrame(
                        frame, sequence,
                    )) {
                        is SolarmanLocalProtocol.ParsedFrame.Response -> {
                            if (serial == 0L && parsed.loggerSerial != 0L) {
                                // Adopter le vrai numéro et réémettre,
                                // comme Home Assistant.
                                serial = parsed.loggerSerial
                                if (attempt == 0) {
                                    return@repeat
                                }
                            }
                            if (parsed.registers.size < quantity) {
                                lastError = "réponse incomplète " +
                                    "(${parsed.registers.size}/$quantity " +
                                    "registres)"
                                break
                            }
                            return parsed.registers
                        }
                        is SolarmanLocalProtocol.ParsedFrame.Unsolicited -> {
                            runCatching {
                                output.write(
                                    SolarmanLocalProtocol.buildAck(
                                        parsed.controlCode,
                                        parsed.sequence,
                                        System.currentTimeMillis() / 1000,
                                    ),
                                )
                                output.flush()
                            }
                        }
                        is SolarmanLocalProtocol.ParsedFrame.ModbusError ->
                            throw ModbusRefusal(
                                code = parsed.code,
                                function = function,
                                register = address,
                                profile = sessionProfile,
                            )
                        is SolarmanLocalProtocol.ParsedFrame.Invalid ->
                            lastError = parsed.reason
                    }
                }
            }
            throw ProviderException.Unreachable(
                "Réponse du logger illisible" +
                    (lastError?.let { " ($it)" } ?: "") +
                    ". Vérifiez le profil et réessayez ; la nuit, " +
                    "le micro-onduleur peut être éteint.",
            )
        }

        /**
         * Écrit un registre (FC16), un seul envoi, attend
         * l'acquittement adresse/quantité. Un refus Modbus lève
         * [ModbusRefusal] ; aucune réémission automatique.
         */
        fun writeRegister(address: Int, value: Int) {
            sequence = (sequence + 1) and 0xFF
            output.write(
                SolarmanLocalProtocol.buildWriteRequest(
                    sequence, serial, address, value,
                ),
            )
            output.flush()
            val deadline = System.currentTimeMillis() + READ_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val frame = nextFrame(deadline) ?: break
                when (val parsed = SolarmanLocalProtocol.parseFrame(
                    frame, sequence,
                )) {
                    is SolarmanLocalProtocol.ParsedFrame.Response -> {
                        if (parsed.registers.size >= 2 &&
                            parsed.registers[0] == address &&
                            parsed.registers[1] == 1
                        ) {
                            return
                        }
                        throw ProviderException.Service(
                            "Acquittement d'écriture inattendu : " +
                                "vérifiez la limite relue après " +
                                "rafraîchissement.",
                        )
                    }
                    is SolarmanLocalProtocol.ParsedFrame.Unsolicited -> {
                        runCatching {
                            output.write(
                                SolarmanLocalProtocol.buildAck(
                                    parsed.controlCode,
                                    parsed.sequence,
                                    System.currentTimeMillis() / 1000,
                                ),
                            )
                            output.flush()
                        }
                    }
                    is SolarmanLocalProtocol.ParsedFrame.ModbusError ->
                        throw ModbusRefusal(
                            code = parsed.code,
                            function = 0x10,
                            register = address,
                            profile = sessionProfile,
                        )
                    is SolarmanLocalProtocol.ParsedFrame.Invalid -> Unit
                }
            }
            throw ProviderException.Unreachable(
                "Aucun acquittement du micro-onduleur : limite " +
                    "peut-être non appliquée, vérifiez la valeur " +
                    "relue après rafraîchissement.",
            )
        }

        /** Lit une trame V5 complète (fragmentation/accolage gérés). */
        private fun nextFrame(deadlineMs: Long): ByteArray? {
            while (true) {
                // Resynchronisation sur 0xA5.
                while (pending.isNotEmpty() &&
                    pending.first() != 0xA5.toByte()
                ) {
                    pending.removeFirst()
                }
                if (pending.size >= 3) {
                    val header = ByteArray(3) { pending[it] }
                    val total = SolarmanLocalProtocol.expectedLength(header)
                    if (total == null) {
                        pending.removeFirst()
                        continue
                    }
                    if (pending.size >= total) {
                        return ByteArray(total) { pending.removeFirst() }
                    }
                }
                if (System.currentTimeMillis() >= deadlineMs) return null
                val buffer = ByteArray(1024)
                val read = try {
                    input.read(buffer)
                } catch (e: SocketTimeoutException) {
                    return null
                }
                if (read < 0) return null
                for (i in 0 until read) pending.addLast(buffer[i])
            }
        }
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
        const val ID = "solarman_local"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val DISCOVERY_TIMEOUT_MS = 600
        val INFO = ProviderInfo(
            id = ID,
            displayName = "Deye — Solarman local (recommandé)",
            capabilities = setOf(
                ProviderCapability.PV,
                ProviderCapability.PERIOD_ENERGIES,
                ProviderCapability.DEVICE_LIST,
            ),
            requiresAccount = false,
        )
    }
}
