package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import fr.sos82.isycloudbuddy.domain.Period
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixtures synthétiques dérivées des structures lues dans le code amont
 * (aucune donnée personnelle, numéros de série fictifs).
 */
class IzyParserTest {

    private fun parse(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `centrales enveloppe data records`() {
        val stations = IzyParser.parseStations(
            parse(
                """{"code":200,"data":{"records":[
                  {"stationsId":42,"stationName":"Maison","installedCapacity":6000}
                ]}}"""
            )
        )
        assertEquals(1, stations.size)
        assertEquals(42L, stations[0].stationId)
        assertEquals(6000.0, stations[0].installedCapacityW!!, 0.001)
    }

    @Test
    fun `info centrale puissances signees et extraData`() {
        val info = parse(
            """{
              "power":3200,"grid_power":-550,"consumption":1450,
              "battery_power":1200,"battery_pv_power":1200,"ev_power":700,
              "battery_soc":68,"lastUpdate":"2026-12-12 10:00:00 UTC+01:00",
              "extraData":{"production":{"day":18.4,"month":342,"year":3850,"all":7920}},
              "deviceTypes":[{"value":"battery","name":"Batterie"}]
            }"""
        )
        val live = IzyParser.parseLivePower(info)
        assertEquals(3200.0, live.pvPowerW!!, 0.001)
        assertEquals(-550.0, live.gridPowerW!!, 0.001)
        assertEquals(1200.0, live.batteryPowerW!!, 0.001)
        assertEquals(700.0, live.evPowerW!!, 0.001)
        assertEquals(18.4, IzyParser.parseProductionKwh(info, Period.DAY)!!, 0.001)
        assertEquals(7920.0, IzyParser.parseProductionKwh(info, Period.TOTAL)!!, 0.001)
        assertEquals("Batterie", IzyParser.parseDeviceTypeNames(info)["battery"])
    }

    @Test
    fun `rapport energies et taux en chaines pourcent`() {
        val report = parse(
            """{
              "meter_energy_p":2.1,"meter_energy_n":5.6,"total_consumption":12.6,
              "consumption":6.6,"storage_in":6.2,"storage_out":3.9,"ev":4.2,
              "cover_rate":"83.3%","energy_self_rate":69.6,
              "meter_energy_p_rate":"16.7%","meter_energy_n_rate":"30.4%",
              "storage_in_rate":"33.7%","storage_out_rate":"31.0%",
              "consumption_rate":"52.4%","ev_rate":"33.3%"
            }"""
        )
        val energy = IzyParser.parseReportEnergy(report, productionKwh = 18.4)
        assertEquals(2.1, energy.gridImportKwh!!, 0.001)
        assertEquals(5.6, energy.gridExportKwh!!, 0.001)
        assertEquals(4.2, energy.evKwh!!, 0.001)
        val rates = IzyParser.parseReportRates(report)
        assertEquals(83.3, rates.coverPercent!!, 0.001)
        assertEquals(69.6, rates.selfConsumptionPercent!!, 0.001)
        assertEquals(33.3, rates.evPercent!!, 0.001)
    }

    @Test
    fun `appareil soc moyen dataDtos et cluster`() {
        val record = parse(
            """{"deviceId":7,"deviceName":"Batterie","deviceType":"battery",
               "sn":"FAKE00000001","onlineState":1,"softwareVersion":"2.1.0",
               "connectInfoJson":{"clusterMode":"1002"},
               "dataDtos":[{"key":"6002","value":"68.0%"}]}"""
        )
        val device = IzyParser.baseDevice(
            record as kotlinx.serialization.json.JsonObject,
            mapOf("battery" to "Batterie"),
        )!!
        assertEquals(1002, device.clusterMode)
        assertEquals(68.0, device.socAveragePercent!!, 0.001)
        assertTrue(device.batteryAdvancedControls)
    }

    @Test
    fun `cmd batterie champs de controle`() {
        val cmd = parse(
            """{"data":{
              "min_soc":10,"hasMeter":true,
              "mode":{"ctr_mode":0},
              "manual":{"mode":1,"power":800},
              "power":{"max_in_power":2400,"max_out_power":2000,"cluster_max_out_power":4800},
              "allBatteries":[{},{}],
              "offGrid":{"open":true,"value":2},
              "fullCharge":{"open":true,"days":30,"time":"03:00"}
            }}"""
        )
        val standalone = IzyParser.parseBatteryCmd(cmd, clusterMode = 1002)!!
        assertEquals(10, standalone.minSocPercent)
        assertEquals(2000, standalone.maxDischargePowerW)
        assertEquals(2, standalone.batteryCount)
        assertEquals("03:00", standalone.calibrationTime)
        val master = IzyParser.parseBatteryCmd(cmd, clusterMode = 1000)!!
        assertEquals(4800, master.maxDischargePowerW)
    }

    @Test
    fun `liens batterie modules et etat`() {
        val detail = IzyParser.parseBatteryDetail(
            parse(
                """{"data":{"soc":68,"socKwh":6.8,"socTemp":24.0,"onlineState":1001,
                  "chargeData":{"power1":0,"power2":1200,"remainingTime":160},
                  "dischargeData":{"power1":0,"power2":0,"remainingTime":"-"},
                  "consumptionPower":1450,"batteryPower":1200,"solarPower":1750,
                  "pvPower":1450,"offGridPower":0,
                  "items":[{"sn":"FAKE00000101","soc":69,"kwh":3.45,"temp":24.0}]}}"""
            )
        )!!
        assertEquals(1001, detail.stateCode)
        assertEquals(1200.0, detail.chargeFromPvW!!, 0.001)
        assertEquals(null, detail.dischargeRemainingMin)
        assertEquals(1, detail.links.size)
        assertEquals(69.0, detail.links[0].socPercent!!, 0.001)
    }

    @Test
    fun `compteur seuil injection negatif et canaux CT`() {
        val cmd = IzyParser.parseMeterCmd(
            parse("""{"data":{"meter_extra":{"isControl":true,"feedThreshold":-300}}}""")
        )!!
        assertEquals(true, cmd.injectionControl)
        assertEquals(-300, cmd.feedThresholdW)

        val channels = IzyParser.parseMeterCtChannels(
            parse(
                """{"data":{"items":[
                  {"power":-550,"apparent_power":562,"current":2.4,"voltage":231,"mode":1}
                ]}}"""
            )
        )
        assertEquals(1, channels.size)
        assertEquals(-550.0, channels[0].powerW!!, 0.001)
        assertEquals(1, channels[0].mode)
    }

    @Test
    fun `borne puissances et etat de commande`() {
        val (ac, charging) = IzyParser.parseEvsePowers(
            parse("""{"data":{"ac_power":712,"power":700}}""")
        )
        assertEquals(712.0, ac!!, 0.001)
        assertEquals(700.0, charging!!, 0.001)

        val cmd = IzyParser.parseEvseCmd(
            cmd = parse(
                """{"data":{"open":true,"controlMode":0,"hasMeter":true,
                   "power":7400,"min_power":1400,"max_power":7400,"interval":100}}"""
            ),
            intelligent = parse("""{"enableGrid":true,"enableBattery":false}"""),
            derate = parse("""{"value":0}"""),
        )!!
        assertEquals(true, cmd.started)
        assertEquals(0, cmd.controlMode)
        assertEquals(7400, cmd.chargePowerW)
        assertEquals(100, cmd.powerStepW)
        assertEquals(true, cmd.enableGrid)
        assertEquals(false, cmd.enableBattery)
        assertEquals(0, cmd.powerDerateW)
        assertEquals(
            true,
            IzyParser.parseEvsePriority(parse("""{"value":true}""")),
        )
    }

    @Test
    fun `chaines PV et CT layout dernier noeud`() {
        val pv = IzyParser.parsePvStrings(
            parse(
                """{"pvData":[
                  {"sn":"FAKE1","pv":"pv1","pvPower":1650},
                  {"sn":"FAKE1","pv":"pv2","pvPower":1550}
                ]}"""
            )
        )
        assertEquals(2, pv["FAKE1"]!!.size)
        assertEquals("PV1", pv["FAKE1"]!![0].name)

        val ct = IzyParser.parseLayoutCt(
            parse(
                """{"data":{"data":[
                  {"extra":[{"pv":"ct2","deviceSn":"FAKE2","dataVal":100}]},
                  {"extra":[{"pv":"ct2","deviceSn":"FAKE2","dataVal":250},
                             {"pv":"ct3","deviceSn":"FAKE2","dataVal":-40}]}
                ]}}"""
            )
        )
        assertEquals(250.0, ct["FAKE2"]!!["CT2"]!!, 0.001)
        assertEquals(-40.0, ct["FAKE2"]!!["CT3"]!!, 0.001)
    }

    @Test
    fun `wifi temperature mise a jour`() {
        val wifi = IzyParser.parseWifi(
            parse(
                """{"code":0,"msg":"ok","data":{"rssi":-58,
                    "wifi":"MaisonWiFi","ip":"192.168.1.41",
                    "channel":6}}""",
            ),
        )
        assertEquals(-58.0, wifi.rssiDbm!!, 0.001)
        assertEquals("MaisonWiFi", wifi.ssid)
        assertEquals("192.168.1.41", wifi.ip)
        assertEquals(6, wifi.channel)
        // Synonymes et canal absent : null honnête, pas inventé.
        val wifi2 = IzyParser.parseWifi(
            parse("""{"signal":-70,"ssid":"Box","ipAddress":"10.0.0.2"}"""),
        )
        assertEquals(-70.0, wifi2.rssiDbm!!, 0.001)
        assertEquals("Box", wifi2.ssid)
        assertEquals(null, wifi2.channel)

        val temp = IzyParser.parseDeviceTemperature(
            parse("""{"data":[{"data":[{"val":40.0},{"val":41.5}]}]}""")
        )
        assertEquals(41.5, temp!!, 0.001)

        val upgrade = IzyParser.parseUpgradeBySerial(
            parse("""{"data":[{"sn":"FAKE1","needUpgrade":true}]}""")
        )
        assertEquals(true, upgrade["FAKE1"])
    }
}
