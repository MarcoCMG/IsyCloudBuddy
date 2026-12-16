package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvString
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.TitanTransportMode
import fr.sos82.isycloudbuddy.domain.applyGridMeter
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.domain.buildStandaloneSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.8 : mode sans compte Isypower et non-régression avec compte.
 * Données synthétiques uniquement.
 */
class StandaloneTest {

    private fun pvConfig() = PvSourceConfig(
        sourceId = "hoymiles", kind = PvSourceKind.OPENDTU,
        label = "Hoymiles toit", roleMode = PvRoleMode.DISPLAY_ONLY,
        placement = PvPlacement.ROOF, host = "192.168.1.50",
    )

    private fun pvData(power: Double = 800.0) = PvConnectorData(
        sourceId = "hoymiles", kind = PvSourceKind.OPENDTU,
        label = "Hoymiles toit", totalPowerW = power,
        yieldDayKwh = 3.0, yieldTotalKwh = 900.0, fetchedAtMs = 5000,
    )

    private fun shellyConfig() = MeterSourceConfig(
        sourceId = "shelly", kind = MeterSourceKind.SHELLY,
        label = "Shelly tableau", host = "192.168.1.60",
    )

    private fun shellyData(grid: Double = -300.0) = MeterData(
        sourceId = "shelly", kind = MeterSourceKind.SHELLY,
        label = "Shelly tableau", gridPowerW = grid,
        importDayKwh = 4.0, exportDayKwh = 2.0,
        importTotalKwh = 1000.0, exportTotalKwh = 300.0,
        transportUsed = "Local", fetchedAtMs = 6000,
    )

    @Test
    fun sansComptePvExterneEtShellyMaisonRecoupee() {
        // PV 800 W, export 300 W -> maison 500 W, aucun Isypower.
        val snap = buildStandaloneSnapshot(
            pvConfigs = listOf(pvConfig()),
            pvData = listOf(pvData()),
            meterConfigs = listOf(shellyConfig()),
            meterData = listOf(shellyData()),
            gridChoice = GridMeterChoice.ISYPOWER,
            titanConfigs = emptyList(),
            titanData = emptyList(),
            nowMs = 7000,
        )
        val station = snap.stations.single()
        val live = station.live
        assertEquals(800.0, live.totalPvPowerW!!, 0.001)
        assertEquals(-300.0, live.gridPowerW!!, 0.001)
        assertEquals(500.0, live.consumptionW!!, 0.001)
        assertNull(live.consumptionCloudW)
        assertNull(live.gridPowerIsypowerW)
        assertTrue(live.gridSourceLabel!!.contains("Shelly"))
        assertNull(live.evPowerW)
        val day = station.energy(Period.DAY)
        assertEquals(3.0, day.productionKwh!!, 0.001)
        assertEquals(4.0, day.gridImportKwh!!, 0.001)
        assertEquals(2.0, day.gridExportKwh!!, 0.001)
        // Consommation déduite : 3 + 4 - 2 = 5 kWh (sans batterie).
        assertEquals(5.0, day.consumptionKwh!!, 0.001)
        // Détail production : pas de ligne Isypower fantôme.
        assertTrue(day.productionDetail.none {
            it.label.contains("Isypower")
        })
        assertEquals(6000, snap.fetchedAtMs)
    }

    @Test
    fun sansCompteTitanLocalSeul() {
        val config = TitanLocalConfig(
            deviceId = -42L, label = "Titan garage",
            host = "192.168.1.70", mode = TitanTransportMode.LOCAL,
        )
        val data = TitanLocalData(
            deviceId = -42L, label = "Titan garage",
            socPercent = 62.0, batteryPowerW = 220.0,
            pvStrings = listOf(
                PvString("PV1", 130.0), PvString("PV2", 90.0),
            ),
            acInputW = 0.0, acOutputW = 0.0,
            transportUsed = "Local",
            fetchedAtMs = 8000,
        )
        val snap = buildStandaloneSnapshot(
            pvConfigs = emptyList(), pvData = emptyList(),
            meterConfigs = emptyList(), meterData = emptyList(),
            gridChoice = GridMeterChoice.ISYPOWER,
            titanConfigs = listOf(config), titanData = listOf(data),
            nowMs = 9000,
        )
        val station = snap.stations.single()
        assertEquals(1, station.devices.size)
        assertTrue(station.devices.single().isBattery)
        val live = station.live
        assertEquals(220.0, live.dcPvPowerW!!, 0.001)
        assertEquals(220.0, live.totalPvPowerW!!, 0.001)
        assertEquals(62.0, live.batterySocPercent!!, 0.001)
        // Sans compteur, réseau et maison restent inconnus.
        assertNull(live.gridPowerW)
        assertNull(live.consumptionW)
        assertEquals("Aucun compteur réseau", live.gridSourceLabel)
    }

    @Test
    fun sansCompteAucuneSourceToutInconnu() {
        val snap = buildStandaloneSnapshot(
            pvConfigs = emptyList(), pvData = emptyList(),
            meterConfigs = emptyList(), meterData = emptyList(),
            gridChoice = GridMeterChoice.ISYPOWER,
            titanConfigs = emptyList(), titanData = emptyList(),
            nowMs = 1000,
        )
        val station = snap.stations.single()
        assertTrue(station.devices.isEmpty())
        assertNull(station.live.totalPvPowerW)
        assertNull(station.live.gridPowerW)
        assertNull(station.live.consumptionW)
        assertNull(station.energy(Period.DAY).productionKwh)
        assertEquals(0, snap.fetchedAtMs)
    }

    @Test
    fun sansCompteCompteurInjoignableAucunRepliInvente() {
        val snap = buildStandaloneSnapshot(
            pvConfigs = listOf(pvConfig()),
            pvData = listOf(pvData()),
            meterConfigs = listOf(shellyConfig()),
            meterData = listOf(
                shellyData().copy(
                    gridPowerW = null, error = "injoignable",
                    fetchedAtMs = 0,
                ),
            ),
            gridChoice = GridMeterChoice.SHELLY,
            titanConfigs = emptyList(), titanData = emptyList(),
            nowMs = 7000,
        )
        val live = snap.stations.single().live
        assertEquals(800.0, live.totalPvPowerW!!, 0.001)
        assertNull(live.gridPowerW)
        assertNull(live.consumptionW)
        assertTrue(live.gridSourceLabel!!.contains("aucun repli"))
    }

    @Test
    fun basculeAvecSansCompteMemesSourcesPasDeDoubleComptage() {
        // Avec compte : PV cloud 100 W + Hoymiles en affichage seul
        // -> total 100 W (comportement historique inchangé).
        val base = Snapshot(
            stations = listOf(
                Station(
                    stationId = 1, name = "Maison",
                    live = LivePower(
                        pvPowerW = 100.0, gridPowerW = 200.0,
                        consumptionW = 300.0, batteryPowerW = 0.0,
                        evPowerW = 0.0,
                    ),
                    energies = mapOf(
                        Period.DAY.name to PeriodEnergy(
                            productionKwh = 1.0,
                        ),
                    ),
                ),
            ),
            fetchedAtMs = 1000,
        )
        val withAccount = applyPvSources(
            base, listOf(pvConfig()), listOf(pvData()),
        )
        val liveAccount = withAccount.stations.single().live
        assertEquals(100.0, liveAccount.totalPvPowerW!!, 0.001)
        assertEquals(300.0, liveAccount.consumptionW!!, 0.001)
        // Sans compte, la même source contribue : 800 W.
        val standalone = buildStandaloneSnapshot(
            pvConfigs = listOf(pvConfig()),
            pvData = listOf(pvData()),
            meterConfigs = emptyList(), meterData = emptyList(),
            gridChoice = GridMeterChoice.ISYPOWER,
            titanConfigs = emptyList(), titanData = emptyList(),
            nowMs = 7000,
        )
        assertEquals(
            800.0,
            standalone.stations.single().live.totalPvPowerW!!, 0.001,
        )
        // Retour avec compte : repli compteur historique intact.
        val fallback = applyGridMeter(
            base, GridMeterChoice.SHELLY,
            listOf(shellyConfig()),
            listOf(shellyData().copy(gridPowerW = null, error = "x")),
        )
        val liveFallback = fallback.stations.single().live
        assertEquals(200.0, liveFallback.gridPowerW!!, 0.001)
        assertTrue(
            liveFallback.gridSourceLabel!!.contains("repli"),
        )
    }
}
