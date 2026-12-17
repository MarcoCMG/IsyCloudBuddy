package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DISCOVERY_PORTS
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.wallHeroWidthDp
import fr.sos82.isycloudbuddy.provider.hoymileswifi.HoymilesWifiProtocol
import fr.sos82.isycloudbuddy.ui.PAGE_SIDE_MARGIN_DP
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * v0.3.80-dev : connecteur Hoymiles WiFi officiel local
 * (HMS-W / DTU-WLite), protocole simulé — aucune lecture
 * réelle ici, validation testeur requise.
 */
class V0380Test {

    private fun varint(out: ByteArrayOutputStream, value: Long) {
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
        varint(out, (number.toLong() shl 3) or 0L)
        varint(out, value)
    }

    private fun fieldBytes(
        out: ByteArrayOutputStream,
        number: Int,
        value: ByteArray,
    ) {
        varint(out, (number.toLong() shl 3) or 2L)
        varint(out, value.size.toLong())
        out.write(value)
    }

    private fun message(block: (ByteArrayOutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        block(out)
        return out.toByteArray()
    }

    @Test
    fun crc16ModbusConnu() {
        // Vecteur de contrôle CRC-16/MODBUS.
        assertEquals(
            0x4B37,
            HoymilesWifiProtocol.crc16Modbus(
                "123456789".toByteArray(Charsets.US_ASCII),
            ),
        )
    }

    @Test
    fun trameClaireAllerRetour() {
        val payload = byteArrayOf(0x08, 0x01, 0x10, 0x02)
        val frame = HoymilesWifiProtocol.buildFrame(0xA301, 7, payload)
        assertEquals(10 + payload.size, frame.size)
        assertEquals('H'.code, frame[0].toInt())
        assertEquals('M'.code, frame[1].toInt())
        val parsed = HoymilesWifiProtocol.parseFrame(frame, false)
        assertEquals(0xA301, parsed.command)
        assertEquals(7, parsed.sequence)
        assertTrue(payload.contentEquals(parsed.payload))
    }

    @Test
    fun trameChiffreeAllerRetourEtLongueurHorsTag() {
        val encRand = ByteArray(16) { it.toByte() }
        val payload = "donnees-temps-reel".toByteArray(Charsets.UTF_8)
        val frame = HoymilesWifiProtocol.buildFrame(
            0xA311, 42, payload, encRand,
        )
        // Longueur déclarée hors tag, trame réelle +16 octets.
        val declared = ((frame[8].toInt() and 0xFF) shl 8) or
            (frame[9].toInt() and 0xFF)
        assertEquals(10 + payload.size, declared)
        assertEquals(declared + 16, frame.size)
        val parsed = HoymilesWifiProtocol.parseFrame(
            frame, encrypted = true, encRand = encRand,
        )
        assertTrue(payload.contentEquals(parsed.payload))
        // Altération du ciphertext : rejetée (CRC ou GCM).
        val tampered = frame.copyOf()
        tampered[12] = (tampered[12].toInt() xor 1).toByte()
        try {
            HoymilesWifiProtocol.parseFrame(
                tampered, encrypted = true, encRand = encRand,
            )
            fail("trame altérée acceptée")
        } catch (e: Exception) {
            // attendu
        }
    }

    @Test
    fun appInfoChiffrementEtEncRand() {
        val encRand = ByteArray(16) { (it * 3).toByte() }
        val dfs = 1L shl 25
        val payload = message { root ->
            fieldBytes(root, 1, "DTU-SERIE".toByteArray(Charsets.UTF_8))
            fieldVarint(root, 2, 1_700_000_000L)
            fieldBytes(
                root, 8,
                message { dtu ->
                    fieldVarint(dtu, 24, dfs)
                    fieldBytes(dtu, 27, encRand)
                },
            )
        }
        val info = HoymilesWifiProtocol.parseAppInfo(payload)
        assertEquals(1_700_000_000L, info.timestampSec)
        assertTrue(info.encrypted)
        assertTrue(encRand.contentEquals(info.encRand))
        assertTrue(HoymilesWifiProtocol.isEncryptedDtu(dfs))
        assertFalse(HoymilesWifiProtocol.isEncryptedDtu(0L))
        assertFalse(
            HoymilesWifiProtocol.isEncryptedDtu(1L shl 24),
        )
    }

    @Test
    fun requetesEncodees() {
        val appInfo = HoymilesWifiProtocol.parseProtobuf(
            HoymilesWifiProtocol.appInfoRequest(
                "2026-12-17 13:30:00", 1_700_000_000L,
            ),
        )
        assertEquals(
            28800L,
            (appInfo[2]!!.first() as
                HoymilesWifiProtocol.PbValue.Varint).value,
        )
        assertEquals(
            1_700_000_000L,
            (appInfo[5]!!.first() as
                HoymilesWifiProtocol.PbValue.Varint).value,
        )
        val real = HoymilesWifiProtocol.parseProtobuf(
            HoymilesWifiProtocol.realDataNewRequest(
                "2026-12-17 13:30:00", cp = 2, epochSec = 1_700_000_060L,
            ),
        )
        assertEquals(
            2L,
            (real[2]!!.first() as
                HoymilesWifiProtocol.PbValue.Varint).value,
        )
        assertEquals(
            28800L,
            (real[4]!!.first() as
                HoymilesWifiProtocol.PbValue.Varint).value,
        )
    }

    private fun realDataPayload(ap: Int = 1): ByteArray {
        // Série étiquette 112183701234 en hexadécimal.
        val serial = 0x112183701234L
        return message { root ->
            fieldBytes(root, 1, "DTU".toByteArray(Charsets.UTF_8))
            fieldVarint(root, 2, 1_700_000_000L)
            fieldVarint(root, 3, ap.toLong())
            fieldVarint(root, 12, 4120L) // dtu_power : 412,0 W
            fieldVarint(root, 13, 1840L) // dtu_daily_energy Wh
            fieldBytes(
                root, 9,
                message { sgs ->
                    fieldVarint(sgs, 1, serial)
                    fieldVarint(sgs, 3, 2334L) // 233,4 V
                    fieldVarint(sgs, 4, 5002L) // 50,02 Hz
                    fieldVarint(sgs, 5, 4120L) // 412,0 W
                    fieldVarint(sgs, 7, 177L) // 1,77 A
                    fieldVarint(sgs, 9, 193L) // 19,3 °C
                    fieldVarint(sgs, 12, 1L) // link_status
                    fieldVarint(sgs, 13, 100L) // limiteur 100 %
                },
            )
            fieldBytes(
                root, 11,
                message { pv ->
                    fieldVarint(pv, 1, serial)
                    fieldVarint(pv, 2, 1L)
                    fieldVarint(pv, 3, 338L) // 33,8 V
                    fieldVarint(pv, 4, 630L) // 6,30 A
                    fieldVarint(pv, 5, 2100L) // 210,0 W
                    fieldVarint(pv, 6, 65382L) // Wh total
                    fieldVarint(pv, 7, 920L) // Wh jour
                },
            )
            fieldBytes(
                root, 11,
                message { pv ->
                    fieldVarint(pv, 1, serial)
                    fieldVarint(pv, 2, 2L)
                    fieldVarint(pv, 3, 340L)
                    fieldVarint(pv, 4, 610L)
                    fieldVarint(pv, 5, 2020L)
                    fieldVarint(pv, 6, 60599L)
                    fieldVarint(pv, 7, 920L)
                },
            )
        }
    }

    @Test
    fun realDataEchellesEtTotaux() {
        // Arithmétique : 4120×0,1 = 412 W ; jour (920+920) Wh
        // = 1,84 kWh ; total (65382+60599) Wh = 125,981 kWh.
        val page = HoymilesWifiProtocol.parseRealDataNew(
            realDataPayload(), "src", "Hoymiles WiFi", 1234L,
        )
        assertEquals(1, page.totalPages)
        val data = page.data
        assertEquals(412.0, data.totalPowerW!!, 0.001)
        assertEquals(1.84, data.yieldDayKwh!!, 0.001)
        assertEquals(125.981, data.yieldTotalKwh!!, 0.001)
        assertEquals(1, data.inverters.size)
        val inverter = data.inverters.first()
        assertEquals("112183701234", inverter.serial)
        assertEquals(true, inverter.online)
        assertEquals(412.0, inverter.powerW!!, 0.001)
        assertEquals(233.4, inverter.gridVoltageV!!, 0.001)
        assertEquals(50.02, inverter.gridFrequencyHz!!, 0.001)
        assertEquals(1.77, inverter.gridCurrentA!!, 0.001)
        assertEquals(19.3, inverter.temperatureC!!, 0.001)
        assertEquals(100.0, inverter.limitRelativePercent!!, 0.001)
        assertEquals(2, inverter.panels.size)
        assertEquals(210.0, inverter.panels[0].powerW!!, 0.001)
        assertEquals(33.8, inverter.panels[0].voltageV!!, 0.001)
        assertEquals(6.30, inverter.panels[0].currentA!!, 0.001)
    }

    @Test
    fun paginationFusionSansDoublon() {
        val page1 = HoymilesWifiProtocol.parseRealDataNew(
            realDataPayload(ap = 2), "src", "Hoymiles WiFi", 1000L,
        )
        assertEquals(2, page1.totalPages)
        // Même page réémise : aucun doublon d'onduleur ni de
        // panneau, totaux inchangés.
        val merged = HoymilesWifiProtocol.mergePages(
            listOf(page1.data, page1.data),
        )
        assertEquals(1, merged.inverters.size)
        assertEquals(2, merged.inverters.first().panels.size)
        assertEquals(412.0, merged.totalPowerW!!, 0.001)
        assertEquals(1.84, merged.yieldDayKwh!!, 0.001)
    }

    @Test
    fun heroPleineLargeurEtMargeUnique() {
        // Écran 360 dp, marge unique 12 dp : contenu 336 dp,
        // Hero aussi large que les modules, hauteur
        // 336 × 730 / 832 ≈ 294,8 dp.
        assertEquals(12f, PAGE_SIDE_MARGIN_DP.value, 0.001f)
        val content = 360f - 2 * PAGE_SIDE_MARGIN_DP.value
        assertEquals(336f, content, 0.001f)
        assertEquals(294.8f, content * 730f / 832f, 0.1f)
        // Mural paysage : Hero borné par la hauteur, jamais
        // plus large que sa colonne.
        assertEquals(
            336f, wallHeroWidthDp(336f, 400f), 0.001f,
        )
        assertTrue(wallHeroWidthDp(500f, 300f) < 500f)
    }

    @Test
    fun cadenceEtDetection() {
        assertEquals(
            60_000L,
            PvCadence.intervalMs(PvSourceKind.HOYMILES_WIFI),
        )
        assertTrue(PvCadence.isLocal(PvSourceKind.HOYMILES_WIFI))
        val config = PvSourceConfig(
            sourceId = "h", kind = PvSourceKind.HOYMILES_WIFI,
            label = "Hoymiles WiFi", host = "192.168.1.50",
            port = 10081,
        )
        assertTrue(PvCadence.isLocal(config))
        assertTrue(
            PvCadence.label(PvSourceKind.HOYMILES_WIFI)
                .contains("32 s"),
        )
        assertTrue(10081 in DISCOVERY_PORTS)
        assertEquals(10081, DetectedKind.HOYMILES_WIFI.defaultPort)
        // Aide : sans login, lecture seule, avertissement LAN.
        val help = PvSourceKind.HOYMILES_WIFI.help
        assertTrue(help.contains("sans login"))
        assertTrue(help.contains("lecture seule"))
        assertTrue(help.contains("sans authentification"))
    }
}
