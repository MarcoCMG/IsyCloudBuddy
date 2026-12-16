package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import fr.sos82.isycloudbuddy.provider.opendtu.OpenDtuParser
import fr.sos82.isycloudbuddy.provider.solarman.SolarmanParser
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Connecteurs micro-onduleurs v0.3.0 : parseur OpenDTU sur réponse
 * synthétique recoupée à la main, validation d'adresse locale, et
 * fusion PV anti-double-comptage.
 *
 * Exemple OpenDTU : DC 320 + 300 = 620 W, AC 595 W, YieldDay
 * 1 200 + 1 100 = 2 300 Wh = 2,3 kWh, YieldTotal 810,470 kWh.
 */
class PvConnectorsTest {

    private val detailJson = """
        {"inverters":[{
          "serial":"114182000001","name":"Toit sud","order":0,
          "data_age":4,"poll_enabled":true,"reachable":true,"producing":true,
          "limit_relative":100,"limit_absolute":800,
          "AC":{"0":{
            "Power":{"v":595.0,"u":"W","d":1},
            "Voltage":{"v":231.4,"u":"V","d":1},
            "Current":{"v":2.58,"u":"A","d":2},
            "Frequency":{"v":50.01,"u":"Hz","d":2}
          }},
          "DC":{
            "0":{"name":{"u":"Panneau 1"},
              "Power":{"v":320.0,"u":"W","d":1},
              "Voltage":{"v":34.8,"u":"V","d":1},
              "Current":{"v":9.20,"u":"A","d":2},
              "YieldDay":{"v":1200,"u":"Wh","d":0},
              "YieldTotal":{"v":412.350,"u":"kWh","d":3}},
            "1":{"name":{"u":"Panneau 2"},
              "Power":{"v":300.0,"u":"W","d":1},
              "Voltage":{"v":34.1,"u":"V","d":1},
              "Current":{"v":8.80,"u":"A","d":2},
              "YieldDay":{"v":1100,"u":"Wh","d":0},
              "YieldTotal":{"v":398.120,"u":"kWh","d":3}}
          },
          "INV":{"0":{
            "Power DC":{"v":620.0,"u":"W","d":1},
            "YieldDay":{"v":2300,"u":"Wh","d":0},
            "YieldTotal":{"v":810.470,"u":"kWh","d":3},
            "Temperature":{"v":41.2,"u":"°C","d":1}
          }},
          "events":1
        }],
        "total":{
          "Power":{"v":595.0,"u":"W","d":1},
          "YieldDay":{"v":2300,"u":"Wh","d":0},
          "YieldTotal":{"v":810.470,"u":"kWh","d":3}
        },
        "hints":{"time_sync":true,"radio_problem":false}}
    """.trimIndent()

    private val summaryJson = """
        {"inverters":[{
          "serial":"114182000001","name":"Toit sud","order":0,
          "data_age":4,"reachable":true,"producing":true,
          "limit_relative":100,"limit_absolute":800
        }],
        "total":{
          "Power":{"v":595.0,"u":"W","d":1},
          "YieldDay":{"v":2300,"u":"Wh","d":0},
          "YieldTotal":{"v":810.470,"u":"kWh","d":3}
        }}
    """.trimIndent()

    @Test
    fun openDtuParseurDetailRecoupe() {
        assertEquals(
            listOf("114182000001"),
            OpenDtuParser.parseSerials(summaryJson),
        )
        val data = OpenDtuParser.parse(
            summaryJson, listOf(detailJson), "src1", "OpenDTU", 1000L,
        )
        assertEquals(595.0, data.totalPowerW!!, 0.001)
        assertEquals(2.3, data.yieldDayKwh!!, 0.001)
        assertEquals(810.470, data.yieldTotalKwh!!, 0.001)
        val inverter = data.inverters.single()
        assertEquals("Toit sud", inverter.name)
        assertEquals(true, inverter.online)
        assertEquals(595.0, inverter.powerW!!, 0.001)
        assertEquals(41.2, inverter.temperatureC!!, 0.001)
        assertEquals(2, inverter.panels.size)
        assertEquals(320.0, inverter.panels[0].powerW!!, 0.001)
        assertEquals(1.2, inverter.panels[0].yieldDayKwh!!, 0.001)
        assertEquals(398.120, inverter.panels[1].yieldTotalKwh!!, 0.001)
    }

    @Test
    fun openDtuNominale2000MalgreLimite1000() {
        // HMS-2000 4 canaux bridé à 50 % : limit_absolute = 1000 est
        // la LIMITE, pas la nominale. Nominale vraie : max_power de
        // /api/limit/status = 2000. Wp déclarés : 2 × 500 = 1000,
        // autre piège. Production 4 × 400 DC, AC 1550 W (> 1000 :
        // aucun plafond dans les calculs).
        val summary = """
            {"inverters":[{
              "serial":"116400000001","name":"Toit","order":0,
              "data_age":3,"reachable":true,"producing":true,
              "limit_relative":50,"limit_absolute":1000}],
             "total":{
              "Power":{"v":1550.0,"u":"W","d":1},
              "YieldDay":{"v":4200,"u":"Wh","d":0},
              "YieldTotal":{"v":1234.567,"u":"kWh","d":3}}}
        """.trimIndent()
        val dc = (0..3).joinToString(",") { i ->
            """"$i":{"name":{"u":"String ${i + 1}"},
              "Power":{"v":400.0,"u":"W","d":1},
              "Voltage":{"v":34.5,"u":"V","d":1},
              "Current":{"v":11.59,"u":"A","d":2},
              "YieldDay":{"v":1050,"u":"Wh","d":0},
              "YieldTotal":{"v":308.642,"u":"kWh","d":3}}"""
        }
        val detail = """
            {"inverters":[{
              "serial":"116400000001","name":"Toit","order":0,
              "reachable":true,"producing":true,
              "limit_relative":50,"limit_absolute":1000,
              "AC":{"0":{"Power":{"v":1550.0,"u":"W","d":1}}},
              "DC":{$dc},
              "INV":{"0":{
                "YieldDay":{"v":4200,"u":"Wh","d":0},
                "YieldTotal":{"v":1234.567,"u":"kWh","d":3},
                "Temperature":{"v":38.5,"u":"°C","d":1}}}}],
             "total":{
              "Power":{"v":1550.0,"u":"W","d":1},
              "YieldDay":{"v":4200,"u":"Wh","d":0},
              "YieldTotal":{"v":1234.567,"u":"kWh","d":3}}}
        """.trimIndent()
        val limit = """
            {"116400000001":{"limit_relative":50,"max_power":2000,
             "limit_set_status":"Ok"}}
        """.trimIndent()
        val list = """
            {"inverter":[{
              "id":0,"name":"Toit","serial":"116400000001",
              "type":"HMS-1600/1800/2000-4T",
              "channel":[
                {"name":"String 1","max_power":500},
                {"name":"String 2","max_power":500},
                {"name":"String 3","max_power":0},
                {"name":"String 4","max_power":0}]}]}
        """.trimIndent()
        val data = OpenDtuParser.parse(
            summary, listOf(detail), "src1", "OpenDTU", 1000L,
            limitText = limit, inverterListText = list,
        )
        val inverter = data.inverters.single()
        assertEquals(2000.0, inverter.nominalPowerW!!, 0.001)
        assertEquals(1000.0, inverter.limitAbsoluteW!!, 0.001)
        assertEquals(50.0, inverter.limitRelativePercent!!, 0.001)
        assertEquals(1000.0, inverter.declaredPanelsWp!!, 0.001)
        assertEquals("HMS-1600/1800/2000-4T", inverter.model)
        assertEquals(4, inverter.panels.size)
        assertEquals(1550.0, inverter.powerW!!, 0.001)
        assertEquals(1550.0, data.totalPowerW!!, 0.001)
        assertEquals(4.2, data.yieldDayKwh!!, 0.001)
        // Fusion : production > 1000 W non plafonnée.
        val merged = applyPvSources(
            baseSnapshot(),
            listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(data.copy(sourceId = "src1")),
        )
        assertEquals(
            1550.0, merged.stations.single().live.pvPowerW!!, 0.001,
        )
    }

    @Test
    fun solarmanParseurMicroOnduleurRecoupe() {
        // Structure réelle currentData, valeurs fictives recoupées :
        // DC 282,90 + 264,42 = 547,32 W, AC 530 W, jour 3,20 kWh.
        val text = """
            {"code":null,"msg":null,"success":true,"requestId":"req-004",
             "deviceSn":"1234567890","deviceId":200203165,
             "deviceType":"INVERTER","deviceState":1,
             "collectionTime":1765537200,
             "dataList":[
              {"key":"SN1","value":"1234567890","unit":null,"name":"SN"},
              {"key":"DV1","value":"34.50","unit":"V","name":"DC Voltage PV1"},
              {"key":"DC1","value":"8.20","unit":"A","name":"DC Current PV1"},
              {"key":"DP1","value":"282.90","unit":"W","name":"DC Power PV1"},
              {"key":"DV2","value":"33.90","unit":"V","name":"DC Voltage PV2"},
              {"key":"DC2","value":"7.80","unit":"A","name":"DC Current PV2"},
              {"key":"DP2","value":"264.42","unit":"W","name":"DC Power PV2"},
              {"key":"DPi_t1","value":"547.32","unit":"W","name":"Total DC Input Power"},
              {"key":"APo_t1","value":"530.00","unit":"W","name":"Total AC Output Power (Active)"},
              {"key":"Et_ge0","value":"1234.50","unit":"kWh","name":"Total Production (Active)"},
              {"key":"Etdy_ge1","value":"3.20","unit":"kWh","name":"Daily Production (Active)"},
              {"key":"Etdy_ge2","value":"1.70","unit":"kWh","name":"Daily Production 1"},
              {"key":"T_RDT1","value":"41.00","unit":"°C","name":"AC Radiator Temp"}]}
        """.trimIndent()
        val inverter = SolarmanParser.parseCurrentData(text, "1234567890")
        assertEquals(true, inverter.online)
        assertEquals(530.0, inverter.powerW!!, 0.001)
        assertEquals(3.20, inverter.yieldDayKwh!!, 0.001)
        assertEquals(1234.50, inverter.yieldTotalKwh!!, 0.001)
        assertEquals(41.0, inverter.temperatureC!!, 0.001)
        assertEquals(2, inverter.panels.size)
        assertEquals(282.90, inverter.panels[0].powerW!!, 0.001)
        // Énergie par MPPT retrouvée par nom, clé inconnue.
        assertEquals(1.70, inverter.panels[0].yieldDayKwh!!, 0.001)
    }

    @Test
    fun solarmanFiltreCollecteurEtErreurs() {
        val devices = SolarmanParser.parseDevices(
            """
            {"success":true,"total":2,"deviceListItems":[
              {"deviceSn":"1234567890","deviceId":1,"deviceType":"INVERTER",
               "connectStatus":1,"collectionTime":1765537200},
              {"deviceSn":"0987654321","deviceId":2,"deviceType":"COLLECTOR",
               "connectStatus":1,"collectionTime":1765537200}]}
            """.trimIndent(),
        )
        assertEquals(listOf("1234567890"), devices.map { it.serial })
        val error = SolarmanParser.errorOf(
            """{"code":"2101019","msg":"auth invalid token","success":false}""",
        )
        assertEquals("2101019", error?.first)
    }

    @Test
    fun solarmanLocalTrameRequeteVecteur() {
        // Vecteur de référence : FC03, esclave 1, 0x003B, 58 reg,
        // séquence 0x2A, série logger 0.
        val frame = SolarmanLocalProtocol.buildRequest(
            sequence = 0x2A, loggerSerial = 0,
            function = 0x03, address = 0x003B, quantity = 58,
        )
        val expected = intArrayOf(
            0xA5, 0x17, 0x00, 0x10, 0x45, 0x2A, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x03, 0x00, 0x3B, 0x00, 0x3A,
            0xB4, 0x14, 0xD9, 0x15,
        ).map { it.toByte() }.toByteArray()
        assertTrue(frame.contentEquals(expected))
    }

    /** Construit une réponse V5 synthétique portant [registers]. */
    private fun v5Response(
        sequence: Int,
        loggerSerial: Long,
        registers: IntArray,
        doubleCrc: Boolean = false,
    ): ByteArray {
        val rtu = ByteArray(3 + 2 * registers.size + 2)
        rtu[0] = 1
        rtu[1] = 0x03
        rtu[2] = (2 * registers.size).toByte()
        registers.forEachIndexed { i, reg ->
            rtu[3 + 2 * i] = (reg ushr 8).toByte()
            rtu[4 + 2 * i] = reg.toByte()
        }
        val crc = SolarmanLocalProtocol.modbusCrc(rtu, rtu.size - 2)
        rtu[rtu.size - 2] = crc.toByte()
        rtu[rtu.size - 1] = (crc ushr 8).toByte()
        val payload = if (doubleCrc) rtu + byteArrayOf(0, 0) else rtu
        val frame = ByteArray(25 + payload.size + 2)
        frame[0] = 0xA5.toByte()
        val length = 14 + payload.size
        frame[1] = length.toByte()
        frame[2] = (length ushr 8).toByte()
        frame[3] = 0x10
        frame[4] = 0x15
        frame[5] = sequence.toByte()
        for (i in 0..3) {
            frame[7 + i] = (loggerSerial ushr (8 * i)).toByte()
        }
        frame[11] = 0x02
        frame[12] = 0x01
        payload.copyInto(frame, 25)
        var sum = 0
        for (i in 1 until frame.size - 2) sum += frame[i].toInt() and 0xFF
        frame[frame.size - 2] = (sum and 0xFF).toByte()
        frame[frame.size - 1] = 0x15
        return frame
    }

    @Test
    fun solarmanLocalReponseEtDoubleCrc() {
        val regs = intArrayOf(0x0004, 0x1234, 0xABCD)
        val parsed = SolarmanLocalProtocol.parseFrame(
            v5Response(0x2A, 123456789L, regs), 0x2A,
        ) as SolarmanLocalProtocol.ParsedFrame.Response
        assertEquals(123456789L, parsed.loggerSerial)
        assertTrue(parsed.registers.contentEquals(regs))
        val doubled = SolarmanLocalProtocol.parseFrame(
            v5Response(0x2A, 123456789L, regs, doubleCrc = true), 0x2A,
        ) as SolarmanLocalProtocol.ParsedFrame.Response
        assertTrue(doubled.registers.contentEquals(regs))
        // Mauvaise séquence rejetée, heartbeat écarté.
        assertTrue(
            SolarmanLocalProtocol.parseFrame(
                v5Response(0x2B, 1L, regs), 0x2A,
            ) is SolarmanLocalProtocol.ParsedFrame.Invalid,
        )
    }

    @Test
    fun solarmanLocalDecodageDeyeMicroRecoupe() {
        // Info 0x0000..0x0012 : micro, série ASCII fictive,
        // nominale 2000 W (20000 × 0,1, mot faible d'abord),
        // 4 MPPT / 1 phase (0x0401).
        val info = IntArray(0x13)
        info[0x0000] = 0x0004
        "TEST000001".chunked(2).forEachIndexed { i, pair ->
            info[0x0003 + i] = (pair[0].code shl 8) or pair[1].code
        }
        info[0x0010] = 20000 and 0xFFFF
        info[0x0011] = 20000 ushr 16
        info[0x0012] = 0x0401
        // Temps réel 0x003B..0x0074, valeurs recoupées à la main :
        // jour 4,2 kWh, total 1234,5 kWh, AC 1550 W,
        // PV 4 × (34,5 V × 11,6 A = 400,2 W), temp (1450-1000)*0,01=4,5? non 45,0.
        val rt = IntArray(0x3A)
        fun set(address: Int, value: Int) {
            rt[address - 0x003B] = value and 0xFFFF
        }
        set(0x003B, 2) // Normal
        set(0x003C, 42) // 4,2 kWh
        set(0x003F, 12345 and 0xFFFF)
        set(0x0040, 12345 ushr 16)
        for (n in 1..4) {
            set(0x0040 + n, 10 + n) // jour panneau 1,1..1,4 kWh
            set(0x006D + 2 * (n - 1), 345) // 34,5 V
            set(0x006E + 2 * (n - 1), 116) // 11,6 A
        }
        set(0x0056, 15500 and 0xFFFF) // 1550,0 W
        set(0x0057, 15500 ushr 16)
        set(0x005A, 5500) // (5500-1000)*0,01 = 45,0 °C
        val inverter = SolarmanLocalProtocol.decode(
            SolarmanLocalProtocol.PROFILE_DEYE_MICRO, info, rt, "Deye local",
        )
        assertEquals(true, inverter.online)
        assertEquals("TEST000001", inverter.serial)
        assertEquals(2000.0, inverter.nominalPowerW!!, 0.001)
        assertEquals(1550.0, inverter.powerW!!, 0.001)
        assertEquals(4.2, inverter.yieldDayKwh!!, 0.001)
        assertEquals(1234.5, inverter.yieldTotalKwh!!, 0.001)
        assertEquals(45.0, inverter.temperatureC!!, 0.001)
        assertEquals(4, inverter.panels.size)
        assertEquals(400.2, inverter.panels[0].powerW!!, 0.001)
        assertEquals(1.1, inverter.panels[0].yieldDayKwh!!, 0.001)
        assertEquals(34.5, inverter.panels[3].voltageV!!, 0.001)
    }

    @Test
    fun adresseLocaleValidee() {
        assertTrue(LocalHttpClient.isLocalHost("192.168.1.50"))
        assertTrue(LocalHttpClient.isLocalHost("10.0.0.5"))
        assertTrue(LocalHttpClient.isLocalHost("172.16.0.9"))
        assertTrue(LocalHttpClient.isLocalHost("opendtu.local"))
        assertTrue(LocalHttpClient.isLocalHost("opendtu"))
        assertFalse(LocalHttpClient.isLocalHost("8.8.8.8"))
        assertFalse(LocalHttpClient.isLocalHost("example.com"))
        assertFalse(LocalHttpClient.isLocalHost("172.32.0.1"))
        assertFalse(LocalHttpClient.isLocalHost(""))
    }

    private fun baseSnapshot() = Snapshot(
        stations = listOf(
            Station(
                stationId = 1,
                name = "Maison",
                live = LivePower(
                    pvPowerW = 45.0,
                    batteryPvPowerW = 221.0,
                    consumptionW = 14.0,
                    gridPowerW = -31.0,
                    batteryPowerW = 0.0,
                ),
                energies = mapOf(
                    Period.DAY.name to PeriodEnergy(productionKwh = 5.0),
                    Period.TOTAL.name to PeriodEnergy(productionKwh = 900.0),
                ),
            ),
        ),
        fetchedAtMs = 1000,
    )

    private fun pvData(power: Double, day: Double, total: Double) =
        PvConnectorData(
            sourceId = "src1",
            kind = PvSourceKind.OPENDTU,
            label = "OpenDTU",
            totalPowerW = power,
            yieldDayKwh = day,
            yieldTotalKwh = total,
            fetchedAtMs = 1000,
        )

    private fun config(mode: PvRoleMode) = PvSourceConfig(
        sourceId = "src1",
        kind = PvSourceKind.OPENDTU,
        label = "OpenDTU",
        roleMode = mode,
        host = "192.168.1.50",
    )

    @Test
    fun fusionAffichageSeulNeChangeRien() {
        val merged = applyPvSources(
            baseSnapshot(),
            listOf(config(PvRoleMode.DISPLAY_ONLY)),
            listOf(pvData(595.0, 2.3, 810.47)),
        )
        val station = merged.stations.single()
        assertEquals(45.0, station.live.pvPowerW!!, 0.001)
        assertEquals(266.0, station.live.totalPvPowerW!!, 0.001)
        assertEquals(5.0, station.energy(Period.DAY).productionKwh!!, 0.001)
        assertEquals(1, merged.pvConnectors.size)
    }

    @Test
    fun fusionRemplaceToit() {
        val merged = applyPvSources(
            baseSnapshot(),
            listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(pvData(595.0, 2.3, 810.47)),
        )
        val station = merged.stations.single()
        // Toit remplacé, sol Titan inchangé : total 595 + 221 = 816.
        assertEquals(595.0, station.live.pvPowerW!!, 0.001)
        assertEquals(816.0, station.live.totalPvPowerW!!, 0.001)
        assertEquals(2.3, station.energy(Period.DAY).productionKwh!!, 0.001)
        assertEquals(
            810.47, station.energy(Period.TOTAL).productionKwh!!, 0.001,
        )
    }

    @Test
    fun fusionAjouteChampDistinct() {
        val merged = applyPvSources(
            baseSnapshot(),
            listOf(config(PvRoleMode.ADD_TO_ROOF)),
            listOf(pvData(595.0, 2.3, 810.47)),
        )
        val station = merged.stations.single()
        // 45 + 595 = 640 toit, + 221 sol = 861 total ; jour 5 + 2,3.
        assertEquals(640.0, station.live.pvPowerW!!, 0.001)
        assertEquals(861.0, station.live.totalPvPowerW!!, 0.001)
        assertEquals(7.3, station.energy(Period.DAY).productionKwh!!, 0.001)
    }

    @Test
    fun fusionSourceEnErreurIgnoree() {
        val errored = pvData(595.0, 2.3, 810.47).copy(error = "injoignable")
        val merged = applyPvSources(
            baseSnapshot(),
            listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(errored),
        )
        assertEquals(45.0, merged.stations.single().live.pvPowerW!!, 0.001)
    }

    @Test
    fun maisonCaptureSansSourceExterneInchangee() {
        // Capture réelle : 45 + (−31) − 0 − 0 = 14, champ cloud gardé.
        val live = applyPvSources(baseSnapshot(), emptyList(), emptyList())
            .stations.single().live
        assertEquals(14.0, live.consumptionW!!, 0.001)
        assertEquals(14.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        assertEquals(false, live.consumptionFromBalance)
    }

    @Test
    fun maisonAjoutExterneRecalculee() {
        // Cloud maison 200 (PV Isypower 0 + import 200), Hoymiles
        // ajouté 500 W inconnu du cloud : maison réelle 700, résidu nul.
        val base = baseSnapshot().let { snap ->
            snap.copy(stations = snap.stations.map { st ->
                st.copy(live = st.live.copy(
                    pvPowerW = 0.0, batteryPvPowerW = 0.0,
                    consumptionW = 200.0, gridPowerW = 200.0,
                    batteryPowerW = 0.0, evPowerW = 0.0,
                ))
            })
        }
        val live = applyPvSources(
            base, listOf(config(PvRoleMode.ADD_TO_ROOF)),
            listOf(pvData(500.0, 1.0, 100.0)),
        ).stations.single().live
        assertEquals(700.0, live.consumptionW!!, 0.001)
        assertEquals(200.0, live.consumptionCloudW!!, 0.001)
        assertEquals(true, live.consumptionFromBalance)
        assertEquals(
            0.0,
            live.consumptionW!! - EnergyMath.balanceConsumptionW(live)!!,
            0.001,
        )
    }

    @Test
    fun maisonRemplacementRefleteEcart() {
        // Remplacement 595 au lieu de 45 : bilan 595 − 31 = 564,
        // cloud brut 14 conservé pour l'Expert.
        val live = applyPvSources(
            baseSnapshot(), listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(pvData(595.0, 2.3, 810.47)),
        ).stations.single().live
        assertEquals(564.0, live.consumptionW!!, 0.001)
        assertEquals(14.0, live.consumptionCloudW!!, 0.001)
    }

    @Test
    fun maisonAffichageSeulInchangee() {
        val live = applyPvSources(
            baseSnapshot(), listOf(config(PvRoleMode.DISPLAY_ONLY)),
            listOf(pvData(595.0, 2.3, 810.47)),
        ).stations.single().live
        assertEquals(14.0, live.consumptionW!!, 0.001)
        assertEquals(false, live.consumptionFromBalance)
        assertEquals(null, live.consumptionCloudW)
    }

    @Test
    fun maisonBilanNegatifPlancheeEtSignalee() {
        // Remplacement 10 W, export 31 : bilan −21, jamais de maison
        // négative affichée sans mention.
        val live = applyPvSources(
            baseSnapshot(), listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(pvData(10.0, 0.1, 10.0)),
        ).stations.single().live
        assertEquals(0.0, live.consumptionW!!, 0.001)
        assertEquals(-21.0, live.houseBalanceNegativeW!!, 0.001)
    }

    @Test
    fun transportDeyeDefautsEtAuto() {
        val local = config(PvRoleMode.DISPLAY_ONLY).copy(
            kind = PvSourceKind.SOLARMAN_LOCAL,
        )
        assertEquals(PvTransportMode.LOCAL, local.effectiveTransport)
        assertEquals(
            PvTransportMode.CLOUD,
            local.copy(kind = PvSourceKind.DEYE_SOLARMAN)
                .effectiveTransport,
        )
        val auto = local.copy(transportMode = PvTransportMode.AUTO)
        assertEquals(PvTransportMode.AUTO, auto.effectiveTransport)
        // Automatique : boucle locale 30 s, repli cloud dans la lecture.
        assertEquals(true, PvCadence.isLocal(auto))
        assertEquals(30_000L, PvCadence.nextDelayMs(auto, 0))
        assertEquals(
            false,
            PvCadence.isLocal(
                auto.copy(transportMode = PvTransportMode.CLOUD),
            ),
        )
    }
}
