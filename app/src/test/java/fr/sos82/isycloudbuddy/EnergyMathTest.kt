package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.provider.demo.DemoData
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyMathTest {

    @Test
    fun `bilan demo PV charge export`() {
        // PV total 3 200 = toit 2 400 AC + sol Titan 800 DC
        // Bilan AC : 2 400 = maison 750 + borne 700 + charge AC 400 + export 550
        // Charge batterie totale = 400 AC + 800 DC = 1 200
        val live = LivePower(
            pvPowerW = 2400.0,
            gridPowerW = -550.0, // négatif = export
            consumptionW = 750.0,
            batteryPowerW = 400.0, // charge AC ; + 800 DC panneaux
            batteryPvPowerW = 800.0,
            evPowerW = 700.0,
        )
        assertEquals(3200.0, live.totalPvPowerW!!, 0.001)
        assertEquals(750.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        val flows = EnergyMath.flows(live)
        // Sol → batterie 800 (DC), toit → batterie 400 (AC) : charge 1 200 ✓
        assertEquals(800.0, flows.groundToBatteryW, 0.001)
        assertEquals(400.0, flows.pvToBatteryW, 0.001)
        assertEquals(1450.0, flows.pvToHouseW, 0.001)
        assertEquals(550.0, flows.pvToGridW, 0.001)
        assertEquals(0.0, flows.gridToHouseW, 0.001)
        assertEquals(0.0, flows.batteryToHouseW, 0.001)
        // Borne additive hors consommation maison, jamais comptée deux fois.
        assertEquals(700.0, flows.houseToEvW, 0.001)
    }

    @Test
    fun `nuit import et decharge`() {
        // PV 0, import 800, décharge 500 → consommation 1 300
        val live = LivePower(
            pvPowerW = 0.0,
            gridPowerW = 800.0,
            consumptionW = 1300.0,
            batteryPowerW = -500.0,
        )
        assertEquals(1300.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        val flows = EnergyMath.flows(live)
        assertEquals(500.0, flows.batteryToHouseW, 0.001)
        assertEquals(800.0, flows.gridToHouseW, 0.001)
        assertEquals(0.0, flows.pvToHouseW, 0.001)
    }

    @Test
    fun `charge batterie depuis le reseau`() {
        // PV 200, import 1 000, charge 900 → consommation 300.
        // Allocation v0.1.3 : PV → Maison d'abord (200), le réseau couvre
        // le reste de la maison (100) puis la charge batterie (900).
        // Contrôle : sources 200 + 1 000 = 1 200 ; usages 300 + 900 = 1 200.
        val live = LivePower(
            pvPowerW = 200.0,
            gridPowerW = 1000.0,
            consumptionW = 300.0,
            batteryPowerW = 900.0,
        )
        assertEquals(300.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        val flows = EnergyMath.flows(live)
        assertEquals(200.0, flows.pvToHouseW, 0.001)
        assertEquals(0.0, flows.pvToBatteryW, 0.001)
        assertEquals(100.0, flows.gridToHouseW, 0.001)
        assertEquals(900.0, flows.gridToBatteryW, 0.001)
    }

    @Test
    fun `flux demo somment au bilan`() {
        // PV total 3 200 (toit 2 400 + sol 800) = toit→maison 1 450
        // (maison 750 + borne 700) + sol→batterie 800 + toit→batterie 400
        // + toit→réseau 550 ; Maison→Borne 700.
        val live = LivePower(
            pvPowerW = 2400.0,
            gridPowerW = -550.0,
            consumptionW = 750.0,
            batteryPowerW = 400.0,
            batteryPvPowerW = 800.0,
            evPowerW = 700.0,
        )
        val flows = EnergyMath.flows(live)
        assertEquals(3200.0, flows.totalPvAllocatedW, 0.001)
        assertEquals(1450.0, flows.pvToHouseW, 0.001)
    }

    @Test
    fun `repli flux direct si signes inattendus`() {
        // PV mesuré mais consommation/batterie/export à zéro ou absents :
        // le flux PV → Maison doit quand même être dessiné.
        val pvSeul = EnergyMath.flows(LivePower(pvPowerW = 900.0))
        assertEquals(900.0, pvSeul.pvToHouseW, 0.001)
        // Import mesuré sans consommation connue : Réseau → Maison.
        val importSeul = EnergyMath.flows(LivePower(gridPowerW = 600.0))
        assertEquals(600.0, importSeul.gridToHouseW, 0.001)
        // Décharge mesurée sans consommation connue : Batterie → Maison.
        val dechargeSeule = EnergyMath.flows(LivePower(batteryPowerW = -450.0))
        assertEquals(450.0, dechargeSeule.batteryToHouseW, 0.001)
        // Export mesuré sans PV ni décharge : Batterie → Réseau en repli.
        val exportSeul = EnergyMath.flows(LivePower(gridPowerW = -500.0))
        assertEquals(500.0, exportSeul.batteryToGridW, 0.001)
    }

    @Test
    fun `capture reelle bilan AC et charge DC separes`() {
        // Capture utilisateur 11:02 : toit 45, sol 221, maison 14,
        // export 31, batterie AC 0, borne 0, SOC 8 %.
        // Bilan AC : 45 = 14 + 31, résidu nul. Le sol charge en DC.
        val live = LivePower(
            pvPowerW = 45.0, batteryPvPowerW = 221.0, gridPowerW = -31.0,
            consumptionW = 14.0, batteryPowerW = 0.0, evPowerW = 0.0,
            batterySocPercent = 8.0,
        )
        assertEquals(266.0, live.totalPvPowerW!!, 0.001)
        assertEquals(14.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        val flows = EnergyMath.flows(live)
        assertEquals(14.0, flows.pvToHouseW, 0.001)
        assertEquals(31.0, flows.pvToGridW, 0.001)
        assertEquals(0.0, flows.pvToBatteryW, 0.001)
        assertEquals(221.0, flows.groundToBatteryW, 0.001)
        assertEquals(0.0, flows.groundToHouseW, 0.001)
        assertEquals(0.0, flows.groundToGridW, 0.001)
        assertEquals(0.0, flows.batteryToHouseW, 0.001)
        assertEquals(0.0, flows.houseToEvW, 0.001)
        val display = EnergyMath.batteryDisplay(live)
        assertEquals("Batterie · charge panneaux", display.label)
        assertEquals(221.0, display.powerW!!, 0.001)
    }

    @Test
    fun `pv sol surplus ressort en decharge AC`() {
        // Toit 0, sol Titan 1 000 en DC, batterie pleine : le surplus
        // ressort côté AC en décharge 1 000, maison 600, export 400.
        // Bilan AC : 0 − 400 − (−1 000) = 600 ✓
        val live = LivePower(
            pvPowerW = 0.0, batteryPvPowerW = 1000.0, gridPowerW = -400.0,
            consumptionW = 600.0, batteryPowerW = -1000.0,
        )
        assertEquals(600.0, EnergyMath.balanceConsumptionW(live)!!, 0.001)
        val flows = EnergyMath.flows(live)
        assertEquals(1000.0, flows.groundToBatteryW, 0.001)
        assertEquals(0.0, flows.groundToHouseW, 0.001)
        assertEquals(0.0, flows.groundToGridW, 0.001)
        assertEquals(600.0, flows.batteryToHouseW, 0.001)
        assertEquals(400.0, flows.batteryToGridW, 0.001)
        assertEquals(1000.0, flows.totalPvAllocatedW, 0.001)
    }

    @Test
    fun `libelles selon les signes cloud`() {
        assertEquals("Réseau · import", EnergyMath.gridLabel(450.0))
        assertEquals("Réseau · export", EnergyMath.gridLabel(-450.0))
        assertEquals("Batterie · charge", EnergyMath.batteryLabel(450.0))
        assertEquals("Batterie · décharge", EnergyMath.batteryLabel(-450.0))
    }

    @Test
    fun `normalisation limite injection reprise amont`() {
        assertEquals(0, EnergyMath.normalizeInjectionLimitW(0, 300))
        assertEquals(50, EnergyMath.normalizeInjectionLimitW(30, 0))
        assertEquals(0, EnergyMath.normalizeInjectionLimitW(30, 300))
        assertEquals(300, EnergyMath.normalizeInjectionLimitW(304, 300))
        assertEquals(36000, EnergyMath.normalizeInjectionLimitW(50000, 300))
    }

    @Test
    fun `plafond puissance batterie cluster`() {
        assertEquals(2400, EnergyMath.batteryMaxPowerLimitW(1002, 1))
        assertEquals(7200, EnergyMath.batteryMaxPowerLimitW(1000, 3))
        assertEquals(2400, EnergyMath.batteryMaxPowerLimitW(null, 1))
    }

    @Test
    fun `demo energies equilibrees toutes periodes`() {
        val station = DemoData.snapshot().stations.single()
        for (period in Period.entries) {
            val e = station.energy(period)
            val sources = e.productionKwh!! + e.gridImportKwh!! + e.batteryDischargeKwh!!
            val uses = e.consumptionKwh!! + e.evKwh!! + e.gridExportKwh!! + e.batteryChargeKwh!!
            assertEquals("période $period", sources, uses, 0.001)
            assertTrue(e.evKwh!! > 0.0)
        }
        // Jour : 18,4 + 2,1 + 3,9 = 8,4 + 4,2 + 5,6 + 6,2 = 24,4
        val day = station.energy(Period.DAY)
        assertEquals(24.4, day.productionKwh!! + day.gridImportKwh!! + day.batteryDischargeKwh!!, 0.001)
        // Taux jour cohérents : couverture (12,6−2,1)/12,6 = 83,3 % (charges totales)
        assertEquals(83.33, station.rates(Period.DAY).coverPercent!!, 0.01)
        // Autoconsommation (18,4−5,6)/18,4 = 69,6 %
        assertEquals(69.57, station.rates(Period.DAY).selfConsumptionPercent!!, 0.01)
    }
}
