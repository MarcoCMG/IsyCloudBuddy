package fr.sos82.isycloudbuddy.provider.solarmanlocal

import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvPanelDetail

/**
 * Protocole Solarman V5 local (logger WiFi, TCP 8899) + Modbus RTU
 * encapsulé, pour micro-onduleurs. Réimplémentation Kotlin propre
 * depuis les faits du protocole, d'après le projet ha-solarman de
 * David Rapan et pysolarmanv5 de Jonathan McCrohan (licence MIT,
 * aucun code repris). Registres du profil deye_micro (protocole
 * Modbus Deye) ; profils astro-energy_micro et tsun_tsol-ms limités
 * aux grandeurs PV essentielles.
 *
 * Trame V5 : en-tête little-endian, RTU big-endian. Requête code
 * 0x4510, réponse 0x1510, checksum = somme mod 256 hors start/
 * checksum/end. Le numéro de série du logger peut valoir 0 : la
 * réponse porte le vrai numéro, à adopter puis réémettre.
 */
object SolarmanLocalProtocol {

    const val PROFILE_DEYE_MICRO = "deye_micro"
    const val PROFILE_ASTRO_MICRO = "astro-energy_micro"
    const val PROFILE_TSUN_MS = "tsun_tsol-ms"

    val PROFILES = listOf(
        PROFILE_DEYE_MICRO to "Deye micro (deye_micro)",
        PROFILE_ASTRO_MICRO to "Astro Energy micro",
        PROFILE_TSUN_MS to "TSUN TSOL-MS",
    )

    fun profileLabel(profile: String?): String =
        PROFILES.firstOrNull { it.first == profile }?.second
            ?: (profile ?: PROFILE_DEYE_MICRO)

    /** Profil choisi d'abord, puis les autres connus, sans doublon. */
    fun probeOrder(selected: String?): List<String> =
        (listOf(selected ?: PROFILE_DEYE_MICRO) +
            PROFILES.map { it.first }).distinct()
            .filter { id -> PROFILES.any { it.first == id } }

    /**
     * Signification Modbus standard du code d'exception. Le code 5
     * (« Acknowledge ») ne prouve pas à lui seul un mauvais profil :
     * l'appareil accuse réception et demande d'attendre, ce qui
     * arrive aussi quand il est occupé, en démarrage, ou lu par un
     * autre client (Home Assistant, application Solarman).
     */
    fun modbusErrorMeaning(code: Int): String = when (code) {
        1 -> "fonction non prise en charge par cet appareil"
        2 -> "adresse de registre inconnue pour cet appareil " +
            "(profil probablement inadapté au modèle)"
        3 -> "valeur de requête refusée"
        4 -> "échec interne de l'appareil"
        5 -> "accusé de réception : appareil occupé ou traitement " +
            "long, réessayez en production et sans autre lecture " +
            "simultanée ; si cela persiste, le profil ou le modèle " +
            "ne correspondent pas"
        6 -> "appareil occupé, réessayez dans quelques instants"
        else -> "refus Modbus non détaillé par l'appareil"
    }

    /** Résultat nommé d'un essai de profil, lecture seule. */
    data class ProfileAttempt(
        val profile: String,
        val ok: Boolean,
        val detail: String,
        val function: Int? = null,
        val register: Int? = null,
        val modbusCode: Int? = null,
    ) {
        fun line(): String =
            "${profileLabel(profile)} : " +
                (if (ok) "OK" else "échec") + " — $detail"
    }

    /**
     * Diagnostic Expert copiable : modèle déclaré par l'utilisateur,
     * profils essayés, registre refusé et code. Aucune adresse IP,
     * aucun numéro de série, aucun identifiant.
     */
    fun diagnosticText(
        declaredModel: String,
        attempts: List<ProfileAttempt>,
    ): String = buildString {
        appendLine("Diagnostic Deye Solarman local (lecture seule)")
        appendLine(
            "Modèle déclaré : " +
                declaredModel.ifBlank { "non précisé" },
        )
        attempts.forEach { attempt ->
            appendLine("- " + attempt.line())
            if (attempt.register != null) {
                appendLine(
                    "  registre refusé : 0x" +
                        attempt.register.toString(16).uppercase()
                            .padStart(4, '0') +
                        (attempt.function?.let {
                            ", fonction FC" +
                                it.toString().padStart(2, '0')
                        } ?: "") +
                        (attempt.modbusCode?.let {
                            ", code Modbus $it (" +
                                modbusErrorMeaning(it) + ")"
                        } ?: ""),
                )
            }
        }
        append(
            "À préciser pour identifier le bon profil : modèle " +
                "exact du micro-onduleur (étiquette, ex. SUN-M80G3, " +
                "SUN600G3), type de logger (stick WiFi Solarman ou " +
                "intégré), et si Home Assistant ou l'application " +
                "Solarman lit déjà l'appareil en local.",
        )
    }

    /** Message guidant quand aucun profil connu ne répond. */
    fun failureGuidance(attempts: List<ProfileAttempt>): String =
        "Aucun profil connu n'a répondu en lecture seule (" +
            attempts.joinToString(" ; ") { it.line() } +
            "). Vérifiez le modèle exact du micro-onduleur sur " +
            "son étiquette, que l'appareil produit (en journée), " +
            "et qu'aucune autre application ne le lit en même " +
            "temps. La source n'est pas enregistrée tant qu'elle " +
            "est illisible."

    /** Lecture Modbus à effectuer pour un profil. */
    data class ReadPlan(
        val function: Int,
        val infoAddress: Int,
        val infoQuantity: Int,
        val realtimeAddress: Int,
        val realtimeQuantity: Int,
    )

    fun planFor(profile: String): ReadPlan = when (profile) {
        PROFILE_ASTRO_MICRO -> ReadPlan(0x04, 0x0000, 0x3C, 0x0000, 0x3C)
        PROFILE_TSUN_MS -> ReadPlan(0x03, 0x3000, 0x23, 0x3000, 0x23)
        else -> ReadPlan(0x03, 0x0000, 0x13, 0x003B, 0x3A)
    }

    /** CRC16 Modbus (polynôme réfléchi 0xA001, init 0xFFFF). */
    fun modbusCrc(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until length) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001
                else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    private fun v5Checksum(frame: ByteArray): Int {
        var sum = 0
        for (i in 1 until frame.size - 2) sum += frame[i].toInt() and 0xFF
        return sum and 0xFF
    }

    /**
     * Requête V5 encapsulant un FC03/FC04 Modbus RTU (esclave 1).
     * [loggerSerial] 0 si inconnu.
     */
    fun buildRequest(
        sequence: Int,
        loggerSerial: Long,
        function: Int,
        address: Int,
        quantity: Int,
        slaveId: Int = 1,
    ): ByteArray {
        val rtu = ByteArray(8)
        rtu[0] = slaveId.toByte()
        rtu[1] = function.toByte()
        rtu[2] = (address ushr 8).toByte()
        rtu[3] = address.toByte()
        rtu[4] = (quantity ushr 8).toByte()
        rtu[5] = quantity.toByte()
        val crc = modbusCrc(rtu, 6)
        rtu[6] = crc.toByte() // octet bas d'abord
        rtu[7] = (crc ushr 8).toByte()

        val frame = ByteArray(36)
        frame[0] = 0xA5.toByte()
        val length = 15 + rtu.size
        frame[1] = length.toByte()
        frame[2] = (length ushr 8).toByte()
        frame[3] = 0x10
        frame[4] = 0x45
        frame[5] = sequence.toByte()
        frame[6] = 0
        for (i in 0..3) {
            frame[7 + i] = (loggerSerial ushr (8 * i)).toByte()
        }
        frame[11] = 0x02 // frame type : onduleur solaire
        // 12..25 : sensor type + compteurs temps, zéro en requête.
        rtu.copyInto(frame, 26)
        frame[34] = v5Checksum(frame).toByte()
        frame[35] = 0x15
        return frame
    }

    /**
     * Requête V5 encapsulant un FC16 (write multiple holding
     * registers) d'un seul registre, comme le service
     * write_multiple_holding_registers de ha-solarman. Utilisée
     * uniquement pour le limiteur Deye (registre 40), après
     * confirmation explicite en mode Expert.
     */
    fun buildWriteRequest(
        sequence: Int,
        loggerSerial: Long,
        address: Int,
        value: Int,
        slaveId: Int = 1,
    ): ByteArray {
        val rtu = ByteArray(11)
        rtu[0] = slaveId.toByte()
        rtu[1] = 0x10
        rtu[2] = (address ushr 8).toByte()
        rtu[3] = address.toByte()
        rtu[4] = 0
        rtu[5] = 1 // un registre
        rtu[6] = 2 // deux octets de données
        rtu[7] = (value ushr 8).toByte()
        rtu[8] = value.toByte()
        val crc = modbusCrc(rtu, 9)
        rtu[9] = crc.toByte()
        rtu[10] = (crc ushr 8).toByte()
        val frame = ByteArray(26 + rtu.size + 2)
        frame[0] = 0xA5.toByte()
        val length = 15 + rtu.size
        frame[1] = length.toByte()
        frame[2] = (length ushr 8).toByte()
        frame[3] = 0x10
        frame[4] = 0x45
        frame[5] = sequence.toByte()
        for (i in 0..3) {
            frame[7 + i] = (loggerSerial ushr (8 * i)).toByte()
        }
        frame[11] = 0x02
        rtu.copyInto(frame, 26)
        frame[frame.size - 2] = v5Checksum(frame).toByte()
        frame[frame.size - 1] = 0x15
        return frame
    }

    /** Longueur totale attendue d'après l'en-tête, ou null si invalide. */
    fun expectedLength(header: ByteArray): Int? {
        if (header.size < 3 || header[0] != 0xA5.toByte()) return null
        val length = (header[1].toInt() and 0xFF) or
            ((header[2].toInt() and 0xFF) shl 8)
        val total = length + 13
        return total.takeIf { it in 13..4096 }
    }

    sealed class ParsedFrame {
        /** Trame non sollicitée (heartbeat, info…) à écarter/acquitter. */
        data class Unsolicited(val controlCode: Int, val sequence: Int) :
            ParsedFrame()

        data class Response(
            val loggerSerial: Long,
            val registers: IntArray,
        ) : ParsedFrame()

        data class ModbusError(val code: Int) : ParsedFrame()

        data class Invalid(val reason: String) : ParsedFrame()
    }

    /**
     * Valide et décode une trame V5 complète. [expectedSequence] est
     * l'octet de séquence de la requête en cours.
     */
    fun parseFrame(frame: ByteArray, expectedSequence: Int): ParsedFrame {
        if (frame.size < 13) return ParsedFrame.Invalid("trame trop courte")
        if (frame[0] != 0xA5.toByte() || frame[frame.size - 1] != 0x15.toByte()) {
            return ParsedFrame.Invalid("délimiteurs V5 absents")
        }
        val control = frame[4].toInt() and 0xFF
        if (control != 0x15) {
            return ParsedFrame.Unsolicited(
                control, frame[5].toInt() and 0xFF,
            )
        }
        if ((frame[5].toInt() and 0xFF) != (expectedSequence and 0xFF)) {
            return ParsedFrame.Invalid("séquence inattendue")
        }
        if (v5Checksum(frame) != (frame[frame.size - 2].toInt() and 0xFF)) {
            return ParsedFrame.Invalid("checksum V5 incorrect")
        }
        var loggerSerial = 0L
        for (i in 0..3) {
            loggerSerial = loggerSerial or
                ((frame[7 + i].toLong() and 0xFF) shl (8 * i))
        }
        var rtu = frame.copyOfRange(25, frame.size - 2)
        // Bug « double CRC » Deye : 00 00 surnuméraires après le CRC.
        if (rtu.size >= 7 &&
            rtu[rtu.size - 1] == 0.toByte() &&
            rtu[rtu.size - 2] == 0.toByte() &&
            crcMatches(rtu, rtu.size - 2)
        ) {
            rtu = rtu.copyOf(rtu.size - 2)
        }
        if (rtu.size < 5) {
            // Cas non documenté : premier octet = code d'erreur direct.
            val code = rtu.firstOrNull()?.toInt()?.and(0xFF)
            return if (code != null && code in 1..11) {
                ParsedFrame.ModbusError(code)
            } else {
                ParsedFrame.Invalid("réponse Modbus trop courte")
            }
        }
        if (!crcMatches(rtu, rtu.size)) {
            return ParsedFrame.Invalid("CRC Modbus incorrect")
        }
        val function = rtu[1].toInt() and 0xFF
        if (function and 0x80 != 0) {
            return ParsedFrame.ModbusError(rtu[2].toInt() and 0xFF)
        }
        if (function == 0x10) {
            // Acquittement FC16 : esclave, fonction, adresse (2),
            // quantité (2), CRC. Rendus comme deux « registres »
            // [adresse, quantité] pour validation par l'appelant.
            if (rtu.size < 8) {
                return ParsedFrame.Invalid("acquittement FC16 trop court")
            }
            val address = ((rtu[2].toInt() and 0xFF) shl 8) or
                (rtu[3].toInt() and 0xFF)
            val quantity = ((rtu[4].toInt() and 0xFF) shl 8) or
                (rtu[5].toInt() and 0xFF)
            return ParsedFrame.Response(
                loggerSerial, intArrayOf(address, quantity),
            )
        }
        if (function != 0x03 && function != 0x04) {
            return ParsedFrame.Invalid("fonction Modbus inattendue")
        }
        val byteCount = rtu[2].toInt() and 0xFF
        if (byteCount % 2 != 0 || rtu.size < 3 + byteCount + 2) {
            return ParsedFrame.Invalid("nombre d'octets incohérent")
        }
        val registers = IntArray(byteCount / 2) { i ->
            ((rtu[3 + 2 * i].toInt() and 0xFF) shl 8) or
                (rtu[4 + 2 * i].toInt() and 0xFF)
        }
        return ParsedFrame.Response(loggerSerial, registers)
    }

    private fun crcMatches(rtu: ByteArray, length: Int): Boolean {
        if (length < 3) return false
        val crc = modbusCrc(rtu, length - 2)
        return (rtu[length - 2].toInt() and 0xFF) == (crc and 0xFF) &&
            (rtu[length - 1].toInt() and 0xFF) == (crc ushr 8)
    }

    /** Acquittement d'une trame non sollicitée (heartbeat…). */
    fun buildAck(controlCode: Int, sequence: Int, epochSec: Long): ByteArray {
        val frame = ByteArray(23)
        frame[0] = 0xA5.toByte()
        frame[1] = 10
        frame[2] = 0
        frame[3] = 0x10
        frame[4] = (controlCode - 0x30).toByte()
        frame[5] = (sequence + 1).toByte()
        frame[11] = 0x01
        for (i in 0..3) {
            frame[12 + i] = (epochSec ushr (8 * i)).toByte()
        }
        frame[21] = v5Checksum(frame).toByte()
        frame[22] = 0x15
        return frame
    }

    // --- Décodage des registres par profil ---

    private fun u16(regs: IntArray, index: Int): Int? =
        regs.getOrNull(index)

    private fun s16(regs: IntArray, index: Int): Int? =
        regs.getOrNull(index)?.let { if (it >= 0x8000) it - 0x10000 else it }

    /** U32/S32 Deye : premier registre = poids faible. */
    private fun u32LowFirst(regs: IntArray, index: Int): Long? {
        val low = regs.getOrNull(index) ?: return null
        val high = regs.getOrNull(index + 1) ?: return null
        return low.toLong() or (high.toLong() shl 16)
    }

    /**
     * Décode info + temps réel en micro-onduleur normalisé.
     * Lève [IllegalArgumentException] avec un message affichable si
     * les valeurs sont incohérentes (mauvais profil probable).
     */
    fun decode(
        profile: String,
        info: IntArray,
        realtime: IntArray,
        label: String,
        activePowerLimitRaw: Int? = null,
    ): MicroInverterDetail = when (profile) {
        PROFILE_ASTRO_MICRO -> decodeAstro(realtime, label)
        PROFILE_TSUN_MS -> decodeTsun(realtime, label)
        else -> decodeDeyeMicro(info, realtime, label, activePowerLimitRaw)
    }

    /** Registre Deye micro « Active Power Regulation » (0,1 %/pas). */
    const val DEYE_ACTIVE_POWER_LIMIT_REGISTER = 40

    /**
     * Pourcentage de limite lu depuis la valeur brute du registre 40
     * (800 = 80,0 %). Hors 0..120 % : valeur incohérente, absente.
     */
    fun deyeLimitPercent(raw: Int?): Double? =
        raw?.times(0.1)?.takeIf { it in 0.0..120.0 }

    /** Valeur brute à écrire pour un pourcentage borné 0..100 %. */
    fun deyeLimitRaw(percent: Int): Int =
        percent.coerceIn(0, 100) * 10

    private fun decodeDeyeMicro(
        info: IntArray,
        rt: IntArray,
        label: String,
        activePowerLimitRaw: Int? = null,
    ): MicroInverterDetail {
        // Info 0x0000..0x0012 ; temps réel 0x003B..0x0074 (58 reg).
        val type = u16(info, 0x0000)
        if (type != null && type != 0x0004 && type != 0x0400) {
            throw IllegalArgumentException(
                "L'appareil répond mais n'est pas un micro-onduleur " +
                    "Deye (type 0x${type.toString(16)}). Vérifiez le profil.",
            )
        }
        val serial = buildString {
            for (i in 0x0003..0x0007) {
                val reg = u16(info, i) ?: break
                append((reg ushr 8).toChar())
                append((reg and 0xFF).toChar())
            }
        }.trim { it.code <= 0x20 || it.code == 0xFFFD }
            .takeIf { it.isNotBlank() }
        val nominal = u32LowFirst(info, 0x0010)?.times(0.1)
            ?.takeIf { it in 1.0..2250.0 }
        val mpptRaw = u16(info, 0x0012) ?: 0
        val mpptCount = ((mpptRaw and 0x0F00) ushr 8)
            .takeIf { mpptRaw >= 257 && it in 1..12 } ?: 2

        fun reg(address: Int): Int? = rt.getOrNull(address - 0x003B)
        fun reg32(address: Int): Long? {
            val low = reg(address) ?: return null
            val high = reg(address + 1) ?: return null
            return low.toLong() or (high.toLong() shl 16)
        }
        val state = reg(0x003B)
        val powerW = reg32(0x0056)?.times(0.1)
        if (powerW != null && nominal != null && powerW > nominal * 1.1) {
            throw IllegalArgumentException(
                "Puissance lue incohérente avec la nominale : " +
                    "profil probablement incorrect.",
            )
        }
        val panels = (1..mpptCount.coerceAtMost(4)).map { n ->
            val voltage = reg(0x006D + 2 * (n - 1))?.times(0.1)
            val current = reg(0x006E + 2 * (n - 1))?.times(0.1)
            PvPanelDetail(
                name = "PV$n",
                powerW = if (voltage != null && current != null) {
                    voltage * current
                } else {
                    null
                },
                yieldDayKwh = reg(0x0040 + n)?.times(0.1),
                // Total par panneau : un seul registre dans le profil
                // amont (boucle à 6553,5 kWh) ; lu tel quel, sans
                // inventer le mot haut non documenté.
                yieldTotalKwh = reg(
                    listOf(0x0045, 0x0047, 0x004A, 0x004D)[n - 1],
                )?.times(0.1),
                voltageV = voltage,
                currentA = current,
            )
        }
        return MicroInverterDetail(
            name = label,
            serial = serial,
            model = "Deye micro · $mpptCount MPPT",
            online = state != null,
            powerW = powerW,
            yieldDayKwh = reg(0x003C)?.times(0.1),
            yieldTotalKwh = reg32(0x003F)?.times(0.1),
            temperatureC = reg(0x005A)?.let { (it - 1000) * 0.01 }
                ?.takeIf { it in -40.0..120.0 },
            panels = panels,
            nominalPowerW = nominal,
            // Limiteur lu au registre 40 quand la lecture optionnelle
            // a répondu ; absent sinon, jamais supposé à 100 %.
            limitRelativePercent = deyeLimitPercent(activePowerLimitRaw),
            limitAbsoluteW = nominal?.let { nom ->
                deyeLimitPercent(activePowerLimitRaw)?.let { pct ->
                    nom * pct / 100.0
                }
            },
            // Réseau AC déjà présent dans la trame temps réel lue
            // (registres 73/76/79), bornes de plausibilité : une
            // valeur hors bornes ou nulle la nuit est absente.
            gridVoltageV = reg(73)?.times(0.1)
                ?.takeIf { it in 80.0..300.0 },
            gridCurrentA = reg(76)?.let {
                (if (it >= 0x8000) it - 0x10000 else it) * 0.1
            }?.takeIf { it in -50.0..50.0 && it != 0.0 },
            gridFrequencyHz = reg(79)?.times(0.01)
                ?.takeIf { it in 40.0..70.0 },
        )
    }

    private fun decodeAstro(rt: IntArray, label: String): MicroInverterDetail {
        val mpptCount = (u16(rt, 0x0017) ?: 4).coerceIn(1, 4)
        val panels = (1..mpptCount).map { n ->
            val voltage = u16(rt, 0x0000 + n - 1)?.times(0.1)
            val current = u16(rt, 0x0005 + n - 1)?.times(0.01)
            PvPanelDetail(
                name = "PV$n",
                powerW = if (voltage != null && current != null) {
                    voltage * current
                } else {
                    null
                },
                voltageV = voltage,
                currentA = current,
            )
        }
        return MicroInverterDetail(
            name = label,
            model = "Astro Energy micro · $mpptCount MPPT",
            online = true,
            powerW = s16(rt, 0x000F)?.times(0.1)?.coerceAtLeast(0.0),
            yieldTotalKwh = u16(rt, 0x0014)?.times(0.01),
            temperatureC = u16(rt, 0x0016)?.times(0.01)
                ?.takeIf { it in -40.0..120.0 },
            panels = panels,
        )
    }

    private fun decodeTsun(rt: IntArray, label: String): MicroInverterDetail {
        fun reg(address: Int): Int? = rt.getOrNull(address - 0x3000)
        val panels = (1..2).map { n ->
            val base = 0x3010 + 3 * (n - 1)
            PvPanelDetail(
                name = "PV$n",
                powerW = reg(base + 2)?.times(0.1),
                yieldDayKwh = reg(if (n == 1) 0x301F else 0x3022)
                    ?.times(0.1),
                voltageV = reg(base)?.times(0.1),
                currentA = reg(base + 1)?.times(0.01),
            )
        }
        return MicroInverterDetail(
            name = label,
            model = "TSUN TSOL-MS",
            online = reg(0x3000) != null,
            powerW = reg(0x300F)?.times(0.1),
            yieldDayKwh = reg(0x301C)?.times(0.01),
            yieldTotalKwh = reg(0x301E)?.times(0.01),
            temperatureC = reg(0x300C)?.minus(40)?.toDouble()
                ?.takeIf { it in -40.0..120.0 },
            panels = panels,
            nominalPowerW = reg(0x300E)?.toDouble()
                ?.takeIf { it in 1.0..5000.0 },
        )
    }
}
