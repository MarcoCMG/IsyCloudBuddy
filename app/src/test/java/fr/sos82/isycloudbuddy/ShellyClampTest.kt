package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.applyGridMeter
import fr.sos82.isycloudbuddy.domain.meterDayDelta
import fr.sos82.isycloudbuddy.provider.meter.ShellyParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.16 : choix de la pince réseau Shelly. Montage monophasé
 * A = arrivée générale, B/C = lignes d'appareils en aval : le
 * total A+B+C comptait ces appareils deux fois. Données
 * synthétiques, recoupements chiffrés.
 */
class ShellyClampTest {

    // A=1000 W arrivée, B=300, C=200 lignes ; index import
    // A=100 kWh, B=40, C=25 ; export A=10, B=0, C=0.
    private val emStatus = """
        {"a_act_power":1000.0,"b_act_power":300.0,"c_act_power":200.0,
         "total_act_power":1500.0,"a_voltage":230.0,"b_voltage":231.0,
         "c_voltage":229.0,"a_current":4.4,"b_current":1.3,
         "c_current":0.9,"a_pf":0.99,"b_pf":0.98,"c_pf":0.97,
         "a_freq":50.0,"total_current":6.6}
    """.trimIndent()
    private val emData = """
        {"a_total_act_energy":100000.0,"b_total_act_energy":40000.0,
         "c_total_act_energy":25000.0,"total_act":165000.0,
         "a_total_act_ret_energy":10000.0,
         "b_total_act_ret_energy":0.0,"c_total_act_ret_energy":0.0,
         "total_act_ret":10000.0}
    """.trimIndent()

    @Test
    fun phaseASeuleReseau1000Pas1500() {
        val meter = ShellyParser.parseEm(
            emStatus, emData, "s1", "Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_1,
            lineNames = mapOf("1" to "Chauffe-eau"),
        )
        assertEquals(1000.0, meter.gridPowerW!!, 0.001)
        assertEquals(100.0, meter.importTotalKwh!!, 0.001)
        assertEquals(10.0, meter.exportTotalKwh!!, 0.001)
        assertTrue(meter.gridClampApplied)
        assertEquals(2, meter.lineMeters.size)
        val chauffeEau = meter.lineMeters.first { it.clampIndex == 1 }
        assertEquals("Chauffe-eau", chauffeEau.name)
        assertEquals(300.0, chauffeEau.powerW!!, 0.001)
        assertEquals(40.0, chauffeEau.importTotalKwh!!, 0.001)
        assertEquals(200.0, meter.lineMeters[1].powerW!!, 0.001)
    }

    @Test
    fun defautTotalInchange() {
        val meter = ShellyParser.parseEm(
            emStatus, emData, "s1", "Shelly", 1,
        )
        assertEquals(1500.0, meter.gridPowerW!!, 0.001)
        assertEquals(165.0, meter.importTotalKwh!!, 0.001)
        assertTrue(meter.lineMeters.isEmpty())
        assertTrue(meter.gridClampApplied)
    }

    @Test
    fun canalEm1SeulEtLignes() {
        fun channel(power: Double, importWh: Double) =
            """{"act_power":$power,"voltage":230.0,"current":1.0,
                "pf":0.99,"freq":50.0}""" to
                """{"total_act_energy":$importWh,
                    "total_act_ret_energy":0.0}"""
        val channels = listOf(
            channel(1000.0, 100000.0),
            channel(300.0, 40000.0),
            channel(200.0, 25000.0),
        )
        val single = ShellyParser.parseEm1Channels(
            channels, "s1", "Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_1,
        )
        assertEquals(1000.0, single.gridPowerW!!, 0.001)
        assertEquals(100.0, single.importTotalKwh!!, 0.001)
        assertEquals(2, single.lineMeters.size)
        val total = ShellyParser.parseEm1Channels(
            channels, "s1", "Shelly", 1,
        )
        assertEquals(1500.0, total.gridPowerW!!, 0.001)
        assertEquals(165.0, total.importTotalKwh!!, 0.001)
        assertTrue(total.lineMeters.isEmpty())
        // Canal choisi absent : total repris, non appliqué, dit.
        val missing = ShellyParser.parseEm1Channels(
            channels.take(1), "s1", "Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_3,
        )
        assertEquals(1000.0, missing.gridPowerW!!, 0.001)
        assertFalse(missing.gridClampApplied)
        assertTrue(missing.lineMeters.isEmpty())
    }

    @Test
    fun historiqueJourPhaseASeule() {
        // 2 périodes d'1 h : A importe 1+2 kWh, B 0,3+0,3,
        // C 0,2+0,2 ; total 2,5+2,5. Export A 0,1.
        val dayStart = 1_700_000_000L
        val text = """
            {"keys":["a_total_act_energy","b_total_act_energy",
                     "c_total_act_energy","total_act",
                     "a_total_act_ret_energy","total_act_ret"],
             "data":[{"ts":$dayStart,"period":3600,
                      "values":[[1000,300,200,1500,100,100],
                                [2000,300,200,2500,0,0]]}]}
        """.trimIndent()
        val a = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 7200,
            clamp = ShellyGridClamp.CLAMP_1,
        )!!
        assertEquals(3.0, a.importKwh, 0.001)
        assertEquals(0.1, a.exportKwh, 0.001)
        val b = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 7200,
            clamp = ShellyGridClamp.CLAMP_2,
        )!!
        assertEquals(0.6, b.importKwh, 0.001)
        val total = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 7200,
        )!!
        assertEquals(4.0, total.importKwh, 0.001)
        // Clés par phase absentes : null, jamais le total déguisé.
        val totalsOnly = """
            {"keys":["total_act","total_act_ret"],
             "data":[{"ts":$dayStart,"period":3600,
                      "values":[[1500,0]]}]}
        """.trimIndent()
        assertEquals(
            null,
            ShellyParser.parseHistoryDay(
                totalsOnly, dayStart, dayStart + 3600,
                clamp = ShellyGridClamp.CLAMP_1,
            ),
        )
    }

    @Test
    fun cloudParPhaseAppliqueLeChoix() {
        val cloud = """
            {"isok":true,"data":{"online":true,"device_status":{
             "em:0":$emStatus,"emdata:0":$emData}}}
        """.trimIndent()
        val meter = ShellyParser.parseCloud(
            cloud, "s1", "Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_1,
        )
        assertEquals(1000.0, meter.gridPowerW!!, 0.001)
        assertTrue(meter.gridClampApplied)
        assertEquals(2, meter.lineMeters.size)
    }

    @Test
    fun bilanSansLesLignes() {
        // Maison cloud 300 W avec réseau Isypower 200 ; Shelly
        // pince A 1000 W fait foi : maison = PV 100 + réseau
        // 1000 - batterie 0 - borne 0 = 1100, lignes exclues.
        val base = Snapshot(
            stations = listOf(
                Station(
                    stationId = 1,
                    name = "Maison",
                    live = LivePower(
                        pvPowerW = 100.0,
                        gridPowerW = 200.0,
                        consumptionW = 300.0,
                        batteryPowerW = 0.0,
                        evPowerW = 0.0,
                    ),
                    energies = mapOf(
                        Period.DAY.name to PeriodEnergy(
                            gridImportKwh = 6.3,
                            gridExportKwh = 0.1,
                        ),
                    ),
                ),
            ),
        )
        val config = MeterSourceConfig(
            sourceId = "s1",
            kind = MeterSourceKind.SHELLY,
            label = "Compteur Shelly",
            gridClamp = ShellyGridClamp.CLAMP_1,
        )
        val meter = ShellyParser.parseEm(
            emStatus, emData, "s1", "Compteur Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_1,
        ).copy(
            importDayKwh = 3.0,
            exportDayKwh = 0.1,
            dayFromDevice = true,
            transportUsed = "Local",
        )
        val applied = applyGridMeter(
            base, GridMeterChoice.SHELLY, listOf(config),
            listOf(meter),
        )
        val station = applied.stations.single()
        assertEquals(1000.0, station.live.gridPowerW!!, 0.001)
        assertEquals(1100.0, station.live.consumptionW!!, 0.001)
        val day = station.energy(Period.DAY)
        assertEquals(3.0, day.gridImportKwh!!, 0.001)
        assertEquals(0.1, day.gridExportKwh!!, 0.001)
    }

    @Test
    fun basculeChoixSansBaseEmpoisonnee() {
        // Base du total (index 165) puis base pince A (index 100)
        // sous sa propre clé : le delta A part de 100, pas de 165
        // ni de 0. Jour A : 101,5 - 100 = 1,5 kWh.
        val dayStartMs = 1_700_000_000_000L
        val noon = dayStartMs + 12 * 3600_000L
        val totalBase = meterDayDelta(
            null, "2026-12-13", 165.0, 10.0,
            nowMs = dayStartMs, dayStartMs = dayStartMs,
        ).baseline
        val aBase = meterDayDelta(
            null, "2026-12-13", 100.0, 10.0,
            nowMs = dayStartMs, dayStartMs = dayStartMs,
        ).baseline
        assertEquals(165.0, totalBase!!.importIndexKwh!!, 0.001)
        assertEquals(100.0, aBase!!.importIndexKwh!!, 0.001)
        val aDay = meterDayDelta(
            aBase, "2026-12-13", 101.5, 10.1,
            nowMs = noon, dayStartMs = dayStartMs,
        )
        assertEquals(1.5, aDay.importDayKwh!!, 0.001)
        assertEquals(0.1, aDay.exportDayKwh!!, 0.001)
        assertFalse(aDay.partial)
    }

    @Test
    fun migrationConfigAncienneSansChamp() {
        // JSON d'une config ≤ 0.3.15 : défaut total, aucun nom.
        val json = Json { ignoreUnknownKeys = true }
        val config = json.decodeFromString<MeterSourceConfig>(
            """{"sourceId":"s1","kind":"SHELLY",
                "label":"Compteur Shelly","host":"shelly.local"}""",
        )
        assertEquals(ShellyGridClamp.TOTAL, config.gridClamp)
        assertTrue(config.lineNames.isEmpty())
        // MeterData ancien sans les champs v0.3.16.
        val data = json.decodeFromString<MeterData>(
            """{"sourceId":"s1","kind":"SHELLY","label":"Shelly",
                "gridPowerW":500.0}""",
        )
        assertEquals(ShellyGridClamp.TOTAL, data.gridClamp)
        assertTrue(data.lineMeters.isEmpty())
    }
}
