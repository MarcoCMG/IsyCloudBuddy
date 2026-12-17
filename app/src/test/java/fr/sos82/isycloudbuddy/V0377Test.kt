package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.77-dev : bouton LED compact coloré selon l'état,
 * diagnostic Expert distinguant envoi accepté, propagation
 * non lue et état confirmé, sans identifiant.
 */
class V0377Test {

    @Test
    fun couleurSelonEtatLuPuisDerniereCommande() {
        assertEquals(
            TitanLedMode.ON,
            TitanLed.buttonState(TitanLedMode.ON, 0, null),
        )
        assertEquals(
            TitanLedMode.OFF,
            TitanLed.buttonState(TitanLedMode.OFF, 1, null),
        )
        assertEquals(
            TitanLedMode.ON,
            TitanLed.buttonState(null, 1, null),
        )
        assertEquals(
            TitanLedMode.OFF,
            TitanLed.buttonState(null, 0, null),
        )
        assertNull(TitanLed.buttonState(null, null, null))
        // En cours : la cible porte la couleur orange côté UI.
        assertEquals(
            TitanLedMode.OFF,
            TitanLed.buttonState(TitanLedMode.ON, null, 0),
        )
    }

    @Test
    fun diagnosticAccepteNonConfirme() {
        val text = TitanLed.diagnostic(
            target = 0,
            routeResponse = "cloud accepté (code 200)",
            readings = listOf(
                "allumées", "allumées", "allumées", "allumées",
            ),
            confirmed = false,
            localAvailable = true,
        )
        assertTrue(text.contains("cible éteindre"))
        assertTrue(text.contains("voie : cloud accepté (code 200)"))
        assertTrue(text.contains("7171 : allumées"))
        assertTrue(text.contains("état local non confirmé"))
    }

    @Test
    fun diagnosticConfirmeEtSansLocal() {
        val confirmed = TitanLed.diagnostic(
            1, "code 200, success",
            listOf("éteintes", "allumées"), true, true,
        )
        assertTrue(confirmed.contains("état confirmé en local"))
        val noLocal = TitanLed.diagnostic(
            1, "réponse vide acceptée", emptyList(), false, false,
        )
        assertTrue(noLocal.contains("mode local non configuré"))
        assertTrue(noLocal.contains("état non lisible"))
    }

    @Test
    fun deyeLimiteurLectureEtBornes() {
        assertEquals(80.0, SolarmanLocalProtocol.deyeLimitPercent(800)!!, 0.001)
        assertEquals(100.0, SolarmanLocalProtocol.deyeLimitPercent(1000)!!, 0.001)
        assertNull(SolarmanLocalProtocol.deyeLimitPercent(null))
        assertNull(SolarmanLocalProtocol.deyeLimitPercent(2000))
        // Écriture bornée 0..100 % même si l'UI dérapait.
        assertEquals(0, SolarmanLocalProtocol.deyeLimitRaw(-5))
        assertEquals(750, SolarmanLocalProtocol.deyeLimitRaw(75))
        assertEquals(1000, SolarmanLocalProtocol.deyeLimitRaw(120))
    }

    @Test
    fun deyeTrameEcritureFc16EtAcquittement() {
        val frame = SolarmanLocalProtocol.buildWriteRequest(
            sequence = 7, loggerSerial = 123456789L,
            address = 40, value = 750,
        )
        // RTU encapsulé à l'offset 26 : esclave 1, FC16, reg 40,
        // quantité 1, 2 octets, valeur 750, CRC valide.
        assertEquals(0xA5.toByte(), frame[0])
        assertEquals(1, frame[26].toInt())
        assertEquals(0x10, frame[27].toInt())
        assertEquals(40, frame[29].toInt())
        assertEquals(1, frame[31].toInt())
        assertEquals(2, frame[32].toInt())
        assertEquals(750, ((frame[33].toInt() and 0xFF) shl 8) or
            (frame[34].toInt() and 0xFF))
        val crc = SolarmanLocalProtocol.modbusCrc(
            frame.copyOfRange(26, 35),
        )
        assertEquals(crc and 0xFF, frame[35].toInt() and 0xFF)
        assertEquals(crc ushr 8, frame[36].toInt() and 0xFF)

        // Acquittement FC16 simulé dans une trame V5 réponse.
        val rtu = byteArrayOf(1, 0x10, 0, 40, 0, 1)
        val ackCrc = SolarmanLocalProtocol.modbusCrc(rtu)
        val ackRtu = rtu + byteArrayOf(
            (ackCrc and 0xFF).toByte(), (ackCrc ushr 8).toByte(),
        )
        val response = ByteArray(25 + ackRtu.size + 2)
        response[0] = 0xA5.toByte()
        val length = 14 + ackRtu.size
        response[1] = length.toByte()
        response[2] = (length ushr 8).toByte()
        response[3] = 0x10
        response[4] = 0x15
        response[5] = 7
        ackRtu.copyInto(response, 25)
        var sum = 0
        for (i in 1 until response.size - 2) {
            sum += response[i].toInt() and 0xFF
        }
        response[response.size - 2] = (sum and 0xFF).toByte()
        response[response.size - 1] = 0x15
        val parsed = SolarmanLocalProtocol.parseFrame(response, 7)
        assertTrue(parsed is SolarmanLocalProtocol.ParsedFrame.Response)
        val regs = (parsed as SolarmanLocalProtocol.ParsedFrame.Response)
            .registers
        assertEquals(40, regs[0])
        assertEquals(1, regs[1])
    }

    @Test
    fun deyeDecodeReseauEtLimiteur() {
        val info = IntArray(0x13)
        info[0] = 0x0004
        info[0x10] = 8000 // nominale 800,0 W (mot bas)
        info[0x12] = 0x0200 + 257 // 2 MPPT selon encodage amont
        val rt = IntArray(0x3A)
        fun set(address: Int, value: Int) { rt[address - 0x3B] = value }
        set(0x3B, 2) // état normal
        set(73, 2305) // 230,5 V
        set(76, 25) // 2,5 A
        set(79, 5002) // 50,02 Hz
        val inverter = SolarmanLocalProtocol.decode(
            SolarmanLocalProtocol.PROFILE_DEYE_MICRO,
            info, rt, "Deye", activePowerLimitRaw = 750,
        )
        assertEquals(230.5, inverter.gridVoltageV!!, 0.001)
        assertEquals(2.5, inverter.gridCurrentA!!, 0.001)
        assertEquals(50.02, inverter.gridFrequencyHz!!, 0.001)
        assertEquals(75.0, inverter.limitRelativePercent!!, 0.001)
        assertEquals(600.0, inverter.limitAbsoluteW!!, 0.001)
        // Sans lecture du registre 40 : limite absente, pas 100 %.
        val noLimit = SolarmanLocalProtocol.decode(
            SolarmanLocalProtocol.PROFILE_DEYE_MICRO,
            info, rt, "Deye",
        )
        assertNull(noLimit.limitRelativePercent)
        assertNull(noLimit.limitAbsoluteW)
    }
}
