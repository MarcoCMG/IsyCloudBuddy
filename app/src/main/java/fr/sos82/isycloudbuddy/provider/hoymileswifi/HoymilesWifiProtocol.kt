package fr.sos82.isycloudbuddy.provider.hoymileswifi

import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvPanelDetail
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Protocole local Hoymiles WiFi officiel (v0.3.80-dev) :
 * micro-onduleurs HMS-W à WiFi intégré et DTU-WLite officiel
 * (radio vers les micro-onduleurs), TCP port 10081, trames
 * « HM » + protobuf, lecture seule.
 *
 * Réimplémentation propre d'après la bibliothèque MIT
 * suaveolent/hoymiles-wifi et l'intégration ha-hoymiles-wifi
 * (échelles), aucun code repris. Noms protobuf inversés
 * (perspective DTU) : …ResDTO = requête envoyée par
 * l'application, …ReqDTO = réponse du DTU.
 *
 * Firmware v01.x : chiffrement AES-128-GCM obligatoire hors
 * APPInfo (toujours en clair, voie d'amorçage qui donne
 * enc_rand, le drapeau dfs et l'horloge du DTU). enc_rand est
 * lu sur l'appareil à chaque lecture, jamais embarqué ni
 * conservé. Aucune commande d'écriture n'existe ici.
 */
object HoymilesWifiProtocol {

    const val DEFAULT_PORT = 10081
    const val CMD_APP_INFO_REQUEST = 0xA301
    const val CMD_REAL_DATA_NEW_REQUEST = 0xA311

    /** Décalage horaire imposé par le protocole (constante DTU). */
    const val OFFSET_SEC = 28800

    // ---------- Trame ----------

    /** CRC-16/MODBUS (polynôme 0x8005 réfléchi, init 0xFFFF). */
    fun crc16Modbus(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor (byte.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    /**
     * Construit une trame : HM, commande, séquence, CRC du
     * payload (ciphertext sans tag si chiffré), longueur totale
     * hors tag GCM, payload (+ tag si chiffré).
     */
    fun buildFrame(
        command: Int,
        sequence: Int,
        payload: ByteArray,
        encRand: ByteArray? = null,
    ): ByteArray {
        val wire = if (encRand != null) {
            encrypt(command, sequence, payload, encRand)
        } else {
            payload
        }
        val crcPayload = if (encRand != null) {
            wire.copyOf(wire.size - 16)
        } else {
            wire
        }
        val length = 10 + crcPayload.size
        val out = ByteArrayOutputStream()
        out.write(0x48) // H
        out.write(0x4D) // M
        writeU16Be(out, command)
        writeU16Be(out, sequence)
        writeU16Be(out, crc16Modbus(crcPayload))
        writeU16Be(out, length)
        out.write(wire)
        return out.toByteArray()
    }

    data class Frame(
        val command: Int,
        val sequence: Int,
        val payload: ByteArray,
    )

    /**
     * Décode une trame complète lue sur le fil. [encrypted] dit
     * si un tag GCM de 16 octets suit le payload (hors longueur
     * et hors CRC). Le tag de réponse n'est pas rejeté : la
     * bibliothèque de référence ne le valide pas, et la crypto
     * utilise commande et séquence tels que reçus.
     */
    fun parseFrame(
        bytes: ByteArray,
        encrypted: Boolean,
        encRand: ByteArray? = null,
    ): Frame {
        require(bytes.size >= 10) { "trame trop courte" }
        require(bytes[0] == 0x48.toByte() && bytes[1] == 0x4D.toByte()) {
            "en-tête HM absent"
        }
        val command = readU16Be(bytes, 2)
        val sequence = readU16Be(bytes, 4)
        val crc = readU16Be(bytes, 6)
        val length = readU16Be(bytes, 8)
        require(length >= 10) { "longueur de trame invalide" }
        val expected = length + if (encrypted) 16 else 0
        require(bytes.size >= expected) { "trame incomplète" }
        val crcPayload = bytes.copyOfRange(10, length)
        require(crc16Modbus(crcPayload) == crc) { "CRC de trame invalide" }
        val payload = if (encrypted) {
            require(encRand != null) { "réponse chiffrée sans enc_rand" }
            decrypt(
                command, sequence,
                bytes.copyOfRange(10, expected), encRand,
            )
        } else {
            crcPayload
        }
        return Frame(command, sequence, payload)
    }

    private fun writeU16Be(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun readU16Be(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or
            (bytes[offset + 1].toInt() and 0xFF)

    // ---------- Crypto firmware v01.x (AES-128-GCM) ----------

    private fun tripleSha256(data: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        var current = data
        repeat(3) { current = digest.digest(current) }
        return current
    }

    private fun le16(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
    )

    private fun key(encRand: ByteArray): SecretKeySpec {
        require(encRand.size == 16) { "enc_rand de 16 octets attendu" }
        return SecretKeySpec(
            tripleSha256(encRand).copyOf(16), "AES",
        )
    }

    private fun nonce(
        command: Int,
        sequence: Int,
        encRand: ByteArray,
    ): ByteArray {
        val buffer = le16(command) + le16(sequence) + encRand
        return tripleSha256(buffer).copyOfRange(20, 32)
    }

    /** Chiffre ; le résultat est ciphertext + tag (16 octets). */
    fun encrypt(
        command: Int,
        sequence: Int,
        plain: ByteArray,
        encRand: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE, key(encRand),
            GCMParameterSpec(128, nonce(command, sequence, encRand)),
        )
        cipher.updateAAD(le16(command) + le16(sequence))
        return cipher.doFinal(plain)
    }

    /** Déchiffre ciphertext + tag. */
    fun decrypt(
        command: Int,
        sequence: Int,
        cipherAndTag: ByteArray,
        encRand: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, key(encRand),
            GCMParameterSpec(128, nonce(command, sequence, encRand)),
        )
        cipher.updateAAD(le16(command) + le16(sequence))
        return cipher.doFinal(cipherAndTag)
    }

    /** Drapeau de chiffrement : bit 25 du champ dfs du DTU. */
    fun isEncryptedDtu(dfs: Long): Boolean =
        ((dfs ushr 25) and 1L) == 1L

    // ---------- Protobuf minimal ----------

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            val bits = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) {
                out.write(bits)
                return
            }
            out.write(bits or 0x80)
        }
    }

    private fun fieldVarint(
        out: ByteArrayOutputStream,
        number: Int,
        value: Long,
    ) {
        if (value == 0L) return // proto3 : défaut omis
        writeVarint(out, (number.toLong() shl 3) or 0L)
        writeVarint(out, value)
    }

    private fun fieldBytes(
        out: ByteArrayOutputStream,
        number: Int,
        value: ByteArray,
    ) {
        writeVarint(out, (number.toLong() shl 3) or 2L)
        writeVarint(out, value.size.toLong())
        out.write(value)
    }

    /** Requête APPInfo (en clair, amorçage). */
    fun appInfoRequest(timeYmdHms: String, epochSec: Long): ByteArray {
        val out = ByteArrayOutputStream()
        fieldBytes(out, 1, timeYmdHms.toByteArray(Charsets.UTF_8))
        fieldVarint(out, 2, OFFSET_SEC.toLong())
        fieldVarint(out, 5, epochSec)
        return out.toByteArray()
    }

    /** Requête RealDataNew, page [cp] (0 = première). */
    fun realDataNewRequest(
        timeYmdHms: String,
        cp: Int,
        epochSec: Long,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fieldBytes(out, 1, timeYmdHms.toByteArray(Charsets.UTF_8))
        fieldVarint(out, 2, cp.toLong())
        fieldVarint(out, 4, OFFSET_SEC.toLong())
        fieldVarint(out, 5, epochSec)
        return out.toByteArray()
    }

    /** Valeur protobuf : varint ou octets, champs inconnus sautés. */
    sealed interface PbValue {
        data class Varint(val value: Long) : PbValue
        data class Bytes(val value: ByteArray) : PbValue {
            override fun equals(other: Any?): Boolean =
                other is Bytes && value.contentEquals(other.value)

            override fun hashCode(): Int = value.contentHashCode()
        }
    }

    /** Décode un message protobuf en champs numérotés. */
    fun parseProtobuf(data: ByteArray): Map<Int, List<PbValue>> {
        val fields = mutableMapOf<Int, MutableList<PbValue>>()
        var pos = 0
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(pos < data.size) { "varint tronqué" }
                val byte = data[pos++].toInt() and 0xFF
                result = result or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
                require(shift < 70) { "varint trop long" }
            }
        }
        while (pos < data.size) {
            val tag = readVarint()
            val number = (tag ushr 3).toInt()
            require(number > 0) { "champ protobuf invalide" }
            when ((tag and 7L).toInt()) {
                0 -> fields.getOrPut(number) { mutableListOf() } +=
                    PbValue.Varint(readVarint())
                1 -> {
                    require(pos + 8 <= data.size) { "fixed64 tronqué" }
                    pos += 8
                }
                2 -> {
                    val size = readVarint().toInt()
                    require(size >= 0 && pos + size <= data.size) {
                        "champ octets tronqué"
                    }
                    fields.getOrPut(number) { mutableListOf() } +=
                        PbValue.Bytes(data.copyOfRange(pos, pos + size))
                    pos += size
                }
                5 -> {
                    require(pos + 4 <= data.size) { "fixed32 tronqué" }
                    pos += 4
                }
                else -> throw IllegalArgumentException(
                    "type de fil protobuf inconnu",
                )
            }
        }
        return fields
    }

    private fun Map<Int, List<PbValue>>.varint(number: Int): Long? =
        (this[number]?.firstOrNull() as? PbValue.Varint)?.value

    private fun Map<Int, List<PbValue>>.int32(number: Int): Int? =
        varint(number)?.toInt()

    private fun Map<Int, List<PbValue>>.bytes(number: Int): ByteArray? =
        (this[number]?.firstOrNull() as? PbValue.Bytes)?.value

    private fun Map<Int, List<PbValue>>.messages(
        number: Int,
    ): List<Map<Int, List<PbValue>>> =
        this[number].orEmpty().filterIsInstance<PbValue.Bytes>()
            .map { parseProtobuf(it.value) }

    // ---------- APPInfo ----------

    data class AppInfo(
        val timestampSec: Long?,
        val encrypted: Boolean,
        val encRand: ByteArray?,
    ) {
        override fun equals(other: Any?): Boolean =
            other is AppInfo && timestampSec == other.timestampSec &&
                encrypted == other.encrypted &&
                ((encRand == null && other.encRand == null) ||
                    (encRand != null && other.encRand != null &&
                        encRand.contentEquals(other.encRand)))

        override fun hashCode(): Int =
            31 * (timestampSec?.hashCode() ?: 0) +
                (encRand?.contentHashCode() ?: 0)
    }

    fun parseAppInfo(payload: ByteArray): AppInfo {
        val root = parseProtobuf(payload)
        val dtuInfo = root.messages(8).firstOrNull()
        val dfs = dtuInfo?.varint(24) ?: 0L
        val encRand = dtuInfo?.bytes(27)?.takeIf { it.size == 16 }
        return AppInfo(
            timestampSec = root.varint(2),
            encrypted = isEncryptedDtu(dfs),
            encRand = encRand,
        )
    }

    // ---------- RealDataNew ----------

    data class RealDataPage(
        val totalPages: Int,
        val data: PvConnectorData,
    )

    /**
     * Convertit une page RealDataNew en données normalisées.
     * Échelles ha-hoymiles-wifi : puissances/tensions ×0,1,
     * courants/fréquence ×0,01, température ×0,1, énergies en Wh.
     * Numéros de série : l'entier lu en hexadécimal est le
     * numéro de l'étiquette.
     */
    fun parseRealDataNew(
        payload: ByteArray,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
    ): RealDataPage {
        val root = parseProtobuf(payload)
        val totalPages = root.int32(3)?.coerceIn(0, 20) ?: 0
        val sgs = root.messages(9)
        val pv = root.messages(11)

        fun serialHex(raw: Long?): String? = raw?.takeIf { it != 0L }
            ?.let { it.toString(16).uppercase().padStart(12, '0') }

        val panelsBySerial = pv.groupBy { serialHex(it.varint(1)) }
        val serials = (
            sgs.mapNotNull { serialHex(it.varint(1)) } +
                pv.mapNotNull { serialHex(it.varint(1)) }
            ).distinct()

        val inverters = serials.map { serial ->
            val ac = sgs.firstOrNull {
                serialHex(it.varint(1)) == serial
            }
            val panels = panelsBySerial[serial].orEmpty()
                .sortedBy { it.int32(2) ?: 0 }
                .map { port ->
                    PvPanelDetail(
                        name = (port.int32(2) ?: 0).toString(),
                        powerW = port.int32(5)?.let { it * 0.1 },
                        yieldDayKwh = port.int32(7)?.let { it / 1000.0 },
                        yieldTotalKwh = port.int32(6)?.let { it / 1000.0 },
                        voltageV = port.int32(3)?.let { it * 0.1 },
                        currentA = port.int32(4)?.let { it * 0.01 },
                    )
                }
            val acPower = ac?.int32(5)?.let { it * 0.1 }
            val panelPower = panels.mapNotNull { it.powerW }
                .takeIf { it.isNotEmpty() }?.sum()
            val limitPercent = ac?.int32(13)
                ?.takeIf { it in 2..100 }?.toDouble()
            MicroInverterDetail(
                name = "Hoymiles …${serial.takeLast(4)}",
                originalName = "Hoymiles …${serial.takeLast(4)}",
                serial = serial,
                model = "Micro-onduleur Hoymiles",
                online = when {
                    ac == null -> null
                    (acPower ?: 0.0) > 0.0 -> true
                    ac.int32(12) == 1 -> true
                    ac.int32(12) == 0 -> false
                    else -> null
                },
                powerW = acPower ?: panelPower,
                yieldDayKwh = panels.mapNotNull { it.yieldDayKwh }
                    .takeIf { it.isNotEmpty() }?.sum(),
                yieldTotalKwh = panels.mapNotNull { it.yieldTotalKwh }
                    .takeIf { it.isNotEmpty() }?.sum(),
                temperatureC = ac?.int32(9)?.let { it * 0.1 }
                    ?.takeIf { it in -40.0..120.0 && it != 0.0 },
                panels = panels,
                limitRelativePercent = limitPercent,
                gridVoltageV = ac?.int32(3)?.let { it * 0.1 }
                    ?.takeIf { it in 100.0..300.0 },
                gridCurrentA = ac?.int32(7)?.let { it * 0.01 },
                gridFrequencyHz = ac?.int32(4)?.let { it * 0.01 }
                    ?.takeIf { it in 40.0..60.0 },
            )
        }

        val dtuPowerW = root.varint(12)?.let { it * 0.1 }
        val totalPowerW = dtuPowerW
            ?: inverters.mapNotNull { it.powerW }
                .takeIf { it.isNotEmpty() }?.sum()
        val yieldDayKwh = inverters.mapNotNull { it.yieldDayKwh }
            .takeIf { it.isNotEmpty() }?.sum()
            ?: root.varint(13)?.let { it / 1000.0 }
        val yieldTotalKwh = inverters.mapNotNull { it.yieldTotalKwh }
            .takeIf { it.isNotEmpty() }?.sum()

        return RealDataPage(
            totalPages = totalPages,
            data = PvConnectorData(
                sourceId = sourceId,
                kind = PvSourceKind.HOYMILES_WIFI,
                label = label,
                totalPowerW = totalPowerW,
                yieldDayKwh = yieldDayKwh,
                yieldTotalKwh = yieldTotalKwh,
                inverters = inverters,
                fetchedAtMs = fetchedAtMs,
                dayNote = if (pv.isNotEmpty()) {
                    "Énergie du jour lue sur l'appareil " +
                        "(somme des entrées PV)."
                } else {
                    null
                },
            ),
        )
    }

    /**
     * Fusionne les pages de pagination : micro-onduleurs
     * additionnés sans doublon de série, totaux recalculés
     * depuis les onduleurs fusionnés (jamais additionnés deux
     * fois depuis les en-têtes de page).
     */
    fun mergePages(pages: List<PvConnectorData>): PvConnectorData {
        require(pages.isNotEmpty()) { "aucune page" }
        val bySerial = LinkedHashMap<String, MicroInverterDetail>()
        pages.forEach { page ->
            page.inverters.forEach { inverter ->
                val key = inverter.serial ?: inverter.name
                val existing = bySerial[key]
                bySerial[key] = if (existing == null) {
                    inverter
                } else {
                    existing.copy(
                        panels = (existing.panels + inverter.panels)
                            .distinctBy { it.name },
                    )
                }
            }
        }
        val inverters = bySerial.values.toList()
        val first = pages.first()
        return first.copy(
            totalPowerW = inverters.mapNotNull { it.powerW }
                .takeIf { it.isNotEmpty() }?.sum()
                ?: first.totalPowerW,
            yieldDayKwh = inverters.mapNotNull { it.yieldDayKwh }
                .takeIf { it.isNotEmpty() }?.sum()
                ?: first.yieldDayKwh,
            yieldTotalKwh = inverters.mapNotNull { it.yieldTotalKwh }
                .takeIf { it.isNotEmpty() }?.sum()
                ?: first.yieldTotalKwh,
            inverters = inverters,
            fetchedAtMs = pages.maxOf { it.fetchedAtMs },
        )
    }
}
