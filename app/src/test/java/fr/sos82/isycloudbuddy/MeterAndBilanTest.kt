package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterDayBaseline
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.applyGridMeter
import fr.sos82.isycloudbuddy.domain.gridMeterDisplayName
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.domain.meterDayDelta
import fr.sos82.isycloudbuddy.provider.meter.MeterProviders
import fr.sos82.isycloudbuddy.provider.meter.ShellyParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.6 : bug « production du jour 37,7 kWh » (capture du
 * 2026-12-12, live 65 s), contrôle de bilan, compteurs Shelly/MR1
 * et sélecteur du compteur qui fait foi. Données synthétiques.
 */
class MeterAndBilanTest {

    private fun baseSnapshot(dayProd: Double = 1.2): Snapshot = Snapshot(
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
                        productionKwh = dayProd,
                        gridImportKwh = 6.3,
                        gridExportKwh = 0.1,
                        consumptionKwh = 6.7,
                        consumptionFromPvKwh = 0.0,
                        batteryChargeKwh = 2.8,
                        batteryDischargeKwh = 0.4,
                        evKwh = 0.0,
                    ),
                    Period.TOTAL.name to PeriodEnergy(
                        productionKwh = 900.0,
                        gridImportKwh = 1000.0,
                        gridExportKwh = 200.0,
                    ),
                ),
            ),
        ),
        fetchedAtMs = 1000,
    )

    private fun pvConfig(id: String, label: String) = PvSourceConfig(
        sourceId = id, kind = PvSourceKind.OPENDTU, label = label,
        roleMode = PvRoleMode.ADD_TO_ROOF, host = "192.168.1.50",
    )

    private fun pvData(id: String, label: String, day: Double) =
        PvConnectorData(
            sourceId = id, kind = PvSourceKind.OPENDTU, label = label,
            totalPowerW = 400.0, yieldDayKwh = day,
            yieldTotalKwh = 500.0, fetchedAtMs = 1000,
        )

    @Test
    fun fusionEnergieIdempotentePasDAccumulationLive() {
        // Cause du 37,7 kWh : chaque vague live réappliquait la
        // fusion sur l'instantané déjà fusionné. Réappliquer doit
        // donner le même jour, pas jour + sources à chaque fois.
        val configs = listOf(
            pvConfig("deye", "Deye"), pvConfig("hoymiles", "Hoymiles"),
        )
        val data = listOf(
            pvData("deye", "Deye", 0.8), pvData("hoymiles", "Hoymiles", 0.9),
        )
        var snap = baseSnapshot(dayProd = 1.2)
        repeat(12) { snap = applyPvSources(snap, configs, data) }
        val day = snap.stations.single().energy(Period.DAY)
        assertEquals(1.2 + 0.8 + 0.9, day.productionKwh!!, 0.001)
        assertEquals(1.2, day.productionCloudKwh!!, 0.001)
        // Détail par source, somme recoupée.
        val included = day.productionDetail.filter { it.included }
        assertEquals(3, included.size)
        assertEquals(
            day.productionKwh!!,
            included.mapNotNull { it.kwh }.sum(), 0.001,
        )
    }

    @Test
    fun bilanCaptureIncoherentSignaleEtTauxBornes() {
        // Capture : production 37,7 fausse, reste cohérent ~2,9.
        val energy = PeriodEnergy(
            productionKwh = 37.7, consumptionKwh = 6.7, evKwh = 0.0,
            gridImportKwh = 6.3, gridExportKwh = 0.1,
            batteryChargeKwh = 2.8, batteryDischargeKwh = 0.4,
            consumptionFromPvKwh = 0.0,
        )
        val check = EnergyMath.periodCheck(energy)
        assertEquals(34.8, check.residualKwh!!, 0.001)
        assertFalse(check.coherent)
        // Jamais > 100 % muet (le cloud affichait 116,5 %).
        assertTrue(check.selfConsumptionPercent!! <= 100.0)
        assertEquals(99.7, check.selfConsumptionPercent!!, 0.1)
        assertEquals(6.0, check.coverPercent!!, 0.1)
        // Conso depuis PV 0 alors que 34,8 kWh inexpliqués : non
        // disponible, pas un 0 trompeur.
        assertNull(check.consumptionFromPvKwh)
    }

    @Test
    fun bilanSainCoherent() {
        val energy = PeriodEnergy(
            productionKwh = 2.9, consumptionKwh = 6.7, evKwh = 0.0,
            gridImportKwh = 6.3, gridExportKwh = 0.1,
            batteryChargeKwh = 2.8, batteryDischargeKwh = 0.4,
            consumptionFromPvKwh = 0.0,
        )
        val check = EnergyMath.periodCheck(energy)
        assertEquals(0.0, check.residualKwh!!, 0.001)
        assertTrue(check.coherent)
        assertEquals(96.6, check.selfConsumptionPercent!!, 0.1)
        // Tout le PV part en charge batterie : 0 direct est cohérent.
        assertEquals(0.0, check.consumptionFromPvKwh!!, 0.001)
    }

    @Test
    fun shellyEmTriphase() {
        val status = """{"id":0,"a_act_power":300.5,"a_voltage":231.0,
            "a_current":1.4,"a_pf":0.93,"a_freq":50.0,
            "b_act_power":-100.0,"b_voltage":230.0,"b_current":0.5,
            "b_pf":0.9,"c_act_power":50.0,"c_voltage":232.0,
            "c_current":0.3,"c_pf":0.8,"total_act_power":250.5,
            "total_current":2.2}"""
        val data = """{"id":0,"a_total_act_energy":100000.0,
            "b_total_act_energy":50000.0,"c_total_act_energy":25000.0,
            "a_total_act_ret_energy":20000.0,
            "b_total_act_ret_energy":10000.0,
            "c_total_act_ret_energy":5000.0,"total_act":175000.0,
            "total_act_ret":35000.0}"""
        val meter = ShellyParser.parseEm(status, data, "s1", "Shelly", 1)
        assertEquals(250.5, meter.gridPowerW!!, 0.001)
        assertEquals(175.0, meter.importTotalKwh!!, 0.001)
        assertEquals(35.0, meter.exportTotalKwh!!, 0.001)
        assertEquals(3, meter.phases.size)
        assertEquals(-100.0, meter.phases[1].powerW!!, 0.001)
    }

    @Test
    fun shellyEm1EtGen1EtCloud() {
        val em1 = ShellyParser.parseEm1(
            """{"id":0,"act_power":-420.0,"voltage":230.0,
               "current":1.9,"pf":0.95,"freq":49.9}""",
            """{"id":0,"total_act_energy":12345.0,
               "total_act_ret_energy":6789.0}""",
            "s1", "Shelly", 1,
        )
        assertEquals(-420.0, em1.gridPowerW!!, 0.001)
        assertEquals(12.345, em1.importTotalKwh!!, 0.001)
        assertEquals(6.789, em1.exportTotalKwh!!, 0.001)

        val gen1 = ShellyParser.parseGen1(
            """{"emeters":[{"power":150.0,"total":10000,
               "total_returned":2000,"voltage":231.0}]}""",
            "s1", "Shelly", 1,
        )
        assertEquals(150.0, gen1.gridPowerW!!, 0.001)
        assertEquals(10.0, gen1.importTotalKwh!!, 0.001)

        val cloud = ShellyParser.parseCloud(
            """{"isok":true,"data":{"online":true,"device_status":
               {"em:0":{"total_act_power":310.0,"a_act_power":310.0},
                "emdata:0":{"total_act":50000.0,
                "total_act_ret":10000.0}}}}""",
            "s1", "Shelly", 1,
        )
        assertEquals(310.0, cloud.gridPowerW!!, 0.001)
        assertEquals(50.0, cloud.importTotalKwh!!, 0.001)
    }

    @Test
    fun shellyEm1DeuxPincesEtCloudV2() {
        // EM Gen3 : 2 canaux EM1 sommés, jamais un seul.
        val meter = ShellyParser.parseEm1Channels(
            listOf(
                """{"act_power":200.0,"voltage":230.0}""" to
                    """{"total_act_energy":10000.0,
                       "total_act_ret_energy":1000.0}""",
                """{"act_power":-50.0,"voltage":231.0}""" to
                    """{"total_act_energy":5000.0,
                       "total_act_ret_energy":3000.0}""",
            ),
            "s1", "Shelly", 1,
        )
        assertEquals(150.0, meter.gridPowerW!!, 0.001)
        assertEquals(15.0, meter.importTotalKwh!!, 0.001)
        assertEquals(4.0, meter.exportTotalKwh!!, 0.001)
        assertEquals(2, meter.phases.size)

        val v2 = ShellyParser.parseCloudV2(
            """[{"id":"abc","online":true,"status":
               {"em1:0":{"act_power":120.0},
                "em1data:0":{"total_act_energy":20000.0,
                "total_act_ret_energy":5000.0},
                "em1:1":{"act_power":30.0},
                "em1data:1":{"total_act_energy":10000.0,
                "total_act_ret_energy":0.0}}}]""",
            "s1", "Shelly", 1,
        )
        assertEquals(150.0, v2.gridPowerW!!, 0.001)
        assertEquals(30.0, v2.importTotalKwh!!, 0.001)
    }

    @Test
    fun mr1JsonDataClesAvecEspace() {
        val meter = MeterProviders.parseMr1(
            """{"SN":"MR1TEST0001","voltage":231.2,"current":1.35,
               "active power":-275.5,"apparent power":312.0,
               "reactive power":-40.0,"power factor":0.88,
               "frequency":50.02,"total_act_energy":1234.56,
               "total_act_ret_energy":789.01}""",
            "m1", "MR1", 1,
        )
        assertEquals(-275.5, meter.gridPowerW!!, 0.001)
        assertEquals(1234.56, meter.importTotalKwh!!, 0.001)
        assertEquals(789.01, meter.exportTotalKwh!!, 0.001)
        assertEquals(231.2, meter.voltageV!!, 0.001)
    }

    @Test
    fun deltaJournalierIndex() {
        val midnight = 1_700_000_000_000L
        val r1 = meterDayDelta(
            null, "2026-12-12", 100.0, 50.0,
            nowMs = midnight + 60_000, dayStartMs = midnight,
        )
        assertEquals(0.0, r1.importDayKwh!!, 0.001)
        assertFalse(r1.partial)
        val r2 = meterDayDelta(
            r1.baseline, "2026-12-12", 106.3, 50.1,
            nowMs = midnight + 3600_000, dayStartMs = midnight,
        )
        assertEquals(6.3, r2.importDayKwh!!, 0.001)
        assertEquals(0.1, r2.exportDayKwh!!, 0.001)
        // Nouveau jour : nouvelle base.
        val r3 = meterDayDelta(
            r1.baseline, "2026-12-13", 107.0, 50.2,
            nowMs = midnight + 86_400_000, dayStartMs = midnight + 86_400_000,
        )
        assertEquals("2026-12-13", r3.baseline!!.dateIso)
        assertEquals(0.0, r3.importDayKwh!!, 0.001)
        // Index qui recule (reset) : jamais de jour négatif,
        // l'énergie déjà comptée est conservée, partiel signalé.
        val r4 = meterDayDelta(
            r2.baseline, "2026-12-12", 2.0, 1.0,
            nowMs = midnight + 7200_000, dayStartMs = midnight,
        )
        assertEquals(6.3, r4.importDayKwh!!, 0.001)
        assertTrue(r4.partial)
    }

    @Test
    fun deltaIndexAbsentNePoisonnePasLaBase() {
        // Cas de la capture du 2026-12-12 (import du jour 249 kWh) :
        // premier relevé avec index import absent, export présent.
        // L'ancien code mettait la base import à 0, puis affichait
        // l'index cumulé entier comme jour.
        val midnight = 1_700_000_000_000L
        val late = midnight + 17 * 3600_000L
        val r1 = meterDayDelta(
            null, "2026-12-12", null, 10.0,
            nowMs = late, dayStartMs = midnight,
        )
        assertNull(r1.importDayKwh)
        assertNull(r1.baseline!!.importIndexKwh)
        val r2 = meterDayDelta(
            r1.baseline, "2026-12-12", 249.3, 10.2,
            nowMs = late + 60_000, dayStartMs = midnight,
        )
        // Pas 249 : base prise à ce relevé, jour partiel depuis là.
        assertEquals(0.0, r2.importDayKwh!!, 0.001)
        assertEquals(0.2, r2.exportDayKwh!!, 0.001)
        assertTrue(r2.partial)
        val r3 = meterDayDelta(
            r2.baseline, "2026-12-12", 250.1, 10.2,
            nowMs = late + 3600_000, dayStartMs = midnight,
        )
        assertEquals(0.8, r3.importDayKwh!!, 0.001)
        assertTrue(r3.partial)
    }

    @Test
    fun baseHeriteeEmpoisonneeReparee() {
        // Base ≤ 0.3.9 (baselineAtMs = 0) à 0 avec index à 249 :
        // réparation automatique, jour partiel, pas 249 affiché.
        val midnight = 1_700_000_000_000L
        val legacy = MeterDayBaseline("2026-12-12", 0.0, 10.0)
        val r = meterDayDelta(
            legacy, "2026-12-12", 249.3, 10.2,
            nowMs = midnight + 17 * 3600_000L, dayStartMs = midnight,
        )
        assertEquals(0.0, r.importDayKwh!!, 0.001)
        assertEquals(0.2, r.exportDayKwh!!, 0.001)
        assertTrue(r.partial)
        // Base héritée saine : inchangée, jour complet conservé.
        val healthy = MeterDayBaseline("2026-12-12", 243.0, 10.0)
        val r2 = meterDayDelta(
            healthy, "2026-12-12", 249.3, 10.2,
            nowMs = midnight + 17 * 3600_000L, dayStartMs = midnight,
        )
        assertEquals(6.3, r2.importDayKwh!!, 0.001)
        assertFalse(r2.partial)
    }

    @Test
    fun sautIndexImplausibleRebase() {
        val midnight = 1_700_000_000_000L
        val r1 = meterDayDelta(
            null, "2026-12-12", 100.0, 50.0,
            nowMs = midnight + 60_000, dayStartMs = midnight,
        )
        val r2 = meterDayDelta(
            r1.baseline, "2026-12-12", 101.0, 50.0,
            nowMs = midnight + 3600_000, dayStartMs = midnight,
        )
        assertEquals(1.0, r2.importDayKwh!!, 0.001)
        // +200 kWh en 8 s : impossible, re-base, jour conservé.
        val r3 = meterDayDelta(
            r2.baseline, "2026-12-12", 301.0, 50.0,
            nowMs = midnight + 3608_000, dayStartMs = midnight,
        )
        assertEquals(1.0, r3.importDayKwh!!, 0.001)
        assertTrue(r3.partial)
        // Bascule Local/Cloud ou de compteur qui fait foi : la base
        // est par source, le delta continue sans rupture.
        val r4 = meterDayDelta(
            r3.baseline, "2026-12-12", 302.5, 50.1,
            nowMs = midnight + 7200_000, dayStartMs = midnight,
        )
        assertEquals(2.5, r4.importDayKwh!!, 0.001)
        assertEquals(0.1, r4.exportDayKwh!!, 0.001)
    }

    @Test
    fun historiqueShellyLuDepuisMinuit() {
        // EMData GetData : valeurs Wh par minute, clés nommées.
        val dayStart = 1_700_000_000L
        val rows = (0 until 60).joinToString(",") {
            "[100.0,10.0,200.0,20.0,300.0,30.0]"
        }
        val text = """
            {"keys":["a_total_act_energy","a_total_act_ret_energy",
            "b_total_act_energy","b_total_act_ret_energy",
            "c_total_act_energy","c_total_act_ret_energy"],
            "data":[{"ts":$dayStart,"period":60,"values":[$rows]}]}
        """.trimIndent()
        val parsed = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 3600,
        )!!
        // (100+200+300) Wh × 60 min = 36 kWh ; export 3,6 kWh.
        assertEquals(36.0, parsed.importKwh, 0.001)
        assertEquals(3.6, parsed.exportKwh, 0.001)
        assertEquals(dayStart + 3600, parsed.coveredUntilSec)
        // EM1 : clés total_act_energy / total_act_ret_energy.
        val em1 = """
            {"keys":["total_act_energy","total_act_ret_energy"],
            "data":[{"ts":$dayStart,"period":60,
            "values":[[50.0,5.0],[50.0,5.0]]}]}
        """.trimIndent()
        val parsedEm1 = ShellyParser.parseHistoryDay(
            em1, dayStart, dayStart + 3600,
        )!!
        assertEquals(0.1, parsedEm1.importKwh, 0.001)
        assertEquals(0.01, parsedEm1.exportKwh, 0.001)
        // Reprise après chunk : pas de double comptage avant cursor.
        val resumed = ShellyParser.parseHistoryDay(
            text, dayStart + 1800, dayStart + 3600,
        )!!
        assertEquals(18.0, resumed.importKwh, 0.001)
    }

    @Test
    fun selecteurCompteurFaitFoiEtRepli() {
        val config = MeterSourceConfig(
            sourceId = "shelly1", kind = MeterSourceKind.SHELLY,
            label = "Compteur Shelly", host = "192.168.1.60",
        )
        val data = MeterData(
            sourceId = "shelly1", kind = MeterSourceKind.SHELLY,
            label = "Compteur Shelly", gridPowerW = 450.0,
            importDayKwh = 5.0, exportDayKwh = 0.2,
            importTotalKwh = 900.0, exportTotalKwh = 150.0,
            fetchedAtMs = 1, transportUsed = "Local",
        )
        val chosen = applyGridMeter(
            baseSnapshot(), GridMeterChoice.SHELLY,
            listOf(config), listOf(data),
        ).stations.single()
        // Réseau Shelly partout, maison recalculée : 100 + 450 = 550.
        assertEquals(450.0, chosen.live.gridPowerW!!, 0.001)
        assertEquals(200.0, chosen.live.gridPowerIsypowerW!!, 0.001)
        assertEquals(550.0, chosen.live.consumptionW!!, 0.001)
        assertEquals(300.0, chosen.live.consumptionCloudW!!, 0.001)
        val day = chosen.energy(Period.DAY)
        assertEquals(5.0, day.gridImportKwh!!, 0.001)
        assertEquals(6.3, day.gridImportCloudKwh!!, 0.001)

        // Défaut Isypower inchangé.
        val def = applyGridMeter(
            baseSnapshot(), GridMeterChoice.ISYPOWER,
            listOf(config), listOf(data),
        ).stations.single()
        assertEquals(200.0, def.live.gridPowerW!!, 0.001)
        assertEquals(300.0, def.live.consumptionW!!, 0.001)

        // Compteur choisi en échec : repli Isypower signalé.
        val failed = applyGridMeter(
            baseSnapshot(), GridMeterChoice.SHELLY,
            listOf(config), listOf(data.copy(error = "injoignable")),
        ).stations.single()
        assertEquals(200.0, failed.live.gridPowerW!!, 0.001)
        assertTrue(failed.live.gridSourceLabel!!.contains("repli"))
    }

    @Test
    fun nomCompteurSurMaisonHero() {
        // v0.3.7 : pastille Maison « compteur : … », voie incluse,
        // nom renommé conservé, repli explicite, défaut Isypower.
        assertEquals("Isypower", gridMeterDisplayName(null))
        assertEquals("Isypower", gridMeterDisplayName("Compteur Isypower"))
        assertEquals(
            "Shelly (Local)",
            gridMeterDisplayName("Compteur Shelly (Local)"),
        )
        assertEquals(
            "Tableau électrique (Cloud)",
            gridMeterDisplayName("Tableau électrique (Cloud)"),
        )
        assertEquals(
            "Shelly injoignable — repli Isypower",
            gridMeterDisplayName(
                "Compteur Shelly injoignable — repli " +
                    "compteur Isypower",
            ),
        )
    }

    @Test
    fun ensemblesPvHeroSommeRecoupee() {
        // Capture 2026-12-12 : toit 32 + sol 127 + 3e ensemble 103
        // = PV total 262 W, tous affichés sans troncature.
        val trois = LivePower(
            pvPowerW = 32.0, batteryPvPowerW = 127.0,
            pvOtherByLabelW = mapOf("Pergola" to 103.0),
            pvOtherW = 103.0,
        )
        assertEquals(3, trois.pvByPlacementW.size)
        assertEquals(
            trois.totalPvPowerW!!,
            trois.pvByPlacementW.sumOf { it.second }, 0.001,
        )
        assertEquals(262.0, trois.totalPvPowerW!!, 0.001)
        // Quatre ensembles, noms libres longs.
        val quatre = LivePower(
            pvPowerW = 32.0, batteryPvPowerW = 127.0,
            pvOtherByLabelW = mapOf(
                "Pergola côté jardin" to 103.0,
                "Façade sud-ouest" to 55.0,
            ),
            pvOtherW = 158.0,
        )
        assertEquals(4, quatre.pvByPlacementW.size)
        assertEquals(
            quatre.totalPvPowerW!!,
            quatre.pvByPlacementW.sumOf { it.second }, 0.001,
        )
    }
}
