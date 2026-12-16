package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.provider.EnergySource
import fr.sos82.isycloudbuddy.provider.MeasureRole
import fr.sos82.isycloudbuddy.provider.SourceSnapshot
import fr.sos82.isycloudbuddy.provider.mergeSnapshots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Fusion multi-sources sur sources synthétiques.
 * Exemple chiffré : PV 3 200 W (source A) + réseau −550 W export et
 * maison 750 W (source B) + batterie 1 200 W en charge, SOC 80 %
 * (source C) + borne 700 W (source A).
 * Bilan : 3 200 + (−550) − 1 200 − 700 = 750 W = maison mesurée. ✓
 */
class ProviderMergeTest {

    private fun source(id: String, vararg roles: Pair<MeasureRole, Int>) =
        EnergySource(
            sourceId = id,
            providerId = "synthetique",
            label = id,
            rolePriorities = mapOf(*roles),
        )

    @Test
    fun fusionTroisSourcesBilanRecoupe() {
        val a = SourceSnapshot(
            source = source("A", MeasureRole.PV to 1, MeasureRole.EV_CHARGER to 1),
            live = LivePower(pvPowerW = 3200.0, evPowerW = 700.0),
            energies = mapOf(
                Period.DAY to PeriodEnergy(productionKwh = 18.4, evKwh = 4.2)
            ),
            fetchedAtMs = 1000,
        )
        val b = SourceSnapshot(
            source = source("B", MeasureRole.GRID to 1, MeasureRole.HOME to 1),
            live = LivePower(gridPowerW = -550.0, consumptionW = 750.0),
            energies = mapOf(
                Period.DAY to PeriodEnergy(
                    gridImportKwh = 2.1, gridExportKwh = 5.6, consumptionKwh = 8.4,
                )
            ),
            fetchedAtMs = 2000,
        )
        val c = SourceSnapshot(
            source = source("C", MeasureRole.BATTERY to 1),
            live = LivePower(batteryPowerW = 1200.0, batterySocPercent = 80.0),
            energies = mapOf(
                Period.DAY to PeriodEnergy(
                    batteryChargeKwh = 6.2, batteryDischargeKwh = 3.9,
                )
            ),
            fetchedAtMs = 3000,
        )

        val merged = mergeSnapshots(listOf(a, b, c))
        assertEquals(3200.0, merged.live.pvPowerW!!, 1e-9)
        assertEquals(-550.0, merged.live.gridPowerW!!, 1e-9)
        assertEquals(750.0, merged.live.consumptionW!!, 1e-9)
        assertEquals(1200.0, merged.live.batteryPowerW!!, 1e-9)
        assertEquals(80.0, merged.live.batterySocPercent!!, 1e-9)
        assertEquals(700.0, merged.live.evPowerW!!, 1e-9)
        // Bilan instantané recalculé à la main.
        val maison = merged.live.pvPowerW!! + merged.live.gridPowerW!! -
            merged.live.batteryPowerW!! - merged.live.evPowerW!!
        assertEquals(750.0, maison, 1e-9)
        // Provenance conservée, rôle par rôle.
        assertEquals("A", merged.provenance[MeasureRole.PV])
        assertEquals("B", merged.provenance[MeasureRole.GRID])
        assertEquals("B", merged.provenance[MeasureRole.HOME])
        assertEquals("C", merged.provenance[MeasureRole.BATTERY])
        assertEquals("A", merged.provenance[MeasureRole.EV_CHARGER])
        // Énergies du jour fusionnées champ par champ.
        val day = merged.energies.getValue(Period.DAY)
        assertEquals(18.4, day.productionKwh!!, 1e-9)
        assertEquals(2.1, day.gridImportKwh!!, 1e-9)
        assertEquals(5.6, day.gridExportKwh!!, 1e-9)
        assertEquals(8.4, day.consumptionKwh!!, 1e-9)
        assertEquals(6.2, day.batteryChargeKwh!!, 1e-9)
        assertEquals(3.9, day.batteryDischargeKwh!!, 1e-9)
        assertEquals(4.2, day.evKwh!!, 1e-9)
        assertEquals(3000L, merged.fetchedAtMs)
    }

    @Test
    fun prioriteFaitFoiSansDoubleComptage() {
        // Deux sources mesurent le PV : la priorité 1 gagne, l'autre est
        // ignorée pour ce rôle (pas d'addition).
        val prioritaire = SourceSnapshot(
            source = source("A", MeasureRole.PV to 1),
            live = LivePower(pvPowerW = 3200.0),
        )
        val secondaire = SourceSnapshot(
            source = source("B", MeasureRole.PV to 2, MeasureRole.GRID to 1),
            live = LivePower(pvPowerW = 3100.0, gridPowerW = 274.0),
        )
        val merged = mergeSnapshots(listOf(secondaire, prioritaire))
        assertEquals(3200.0, merged.live.pvPowerW!!, 1e-9)
        assertEquals("A", merged.provenance[MeasureRole.PV])
        assertEquals(274.0, merged.live.gridPowerW!!, 1e-9)
        assertEquals("B", merged.provenance[MeasureRole.GRID])
        // Rôle non mesuré : null, jamais inventé.
        assertNull(merged.live.batteryPowerW)
        assertNull(merged.provenance[MeasureRole.BATTERY])
    }

    @Test
    fun repliSurSourceSecondaireSiValeurAbsente() {
        val a = SourceSnapshot(
            source = source("A", MeasureRole.PV to 1),
            live = LivePower(pvPowerW = null),
        )
        val b = SourceSnapshot(
            source = source("B", MeasureRole.PV to 2),
            live = LivePower(pvPowerW = 900.0),
        )
        val merged = mergeSnapshots(listOf(a, b))
        assertEquals(900.0, merged.live.pvPowerW!!, 1e-9)
        assertEquals("B", merged.provenance[MeasureRole.PV])
    }
}
