package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryDetail
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.PvString
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.TitanTransportMode
import fr.sos82.isycloudbuddy.domain.applyTitanLocal
import fr.sos82.isycloudbuddy.domain.mergeTitanData
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V0.3.7 : mode local Titan (protocole Khirale, lecture seule). */
class TitanLocalTest {

    private fun titan(id: Long, name: String, pvCloud: Double, soc: Double) =
        Device(
            deviceId = id, name = name, typeCode = "battery",
            pvStrings = listOf(PvString("PV1", pvCloud)),
            battery = BatteryDetail(socPercent = soc),
        )

    private fun base(): Snapshot = Snapshot(
        stations = listOf(
            Station(
                stationId = 1, name = "Maison",
                live = LivePower(
                    pvPowerW = 32.0,
                    gridPowerW = -28.0,
                    consumptionW = 355.0,
                    batteryPowerW = -229.0,
                    batteryPvPowerW = 127.0,
                    batteryPvStationW = 127.0,
                    batterySocPercent = 31.0,
                ),
                devices = listOf(
                    titan(11, "T1", 80.0, 30.0),
                    titan(12, "T2", 47.0, 32.0),
                ),
            ),
        ),
    )

    private fun local(
        id: Long, pv: Double, soc: Double,
        acIn: Double = 0.0, acOut: Double = 0.0,
    ) = TitanLocalData(
        deviceId = id, label = "T$id", socPercent = soc,
        batteryPowerW = -100.0, stateCode = 1002,
        pvStrings = listOf(PvString("PV1", pv)),
        acInputW = acIn, acOutputW = acOut,
        temperatureC = 21.5, fetchedAtMs = 1_000,
        transportUsed = "Local",
    )

    @Test
    fun parseRegistresTitan() {
        val data = parseTitanLocal(
            11, "T1",
            """{"6009":31,"6000":-229,"6001":1002,"1664":60,"1665":40,""" +
                """"2101":0,"2098":229,"9012":21.5,"11005":33,"7101":4}""",
            1_000,
        )
        assertEquals(31.0, data.socPercent!!, 0.001)
        assertEquals(-229.0, data.batteryPowerW!!, 0.001)
        assertEquals(100.0, data.pvTotalW!!, 0.001)
        assertEquals(2, data.pvStrings.size)
        assertEquals(-229.0, data.acNetW!!, 0.001)
        assertEquals(21.5, data.temperatureC!!, 0.001)
    }

    @Test
    fun uneTitanLocaleRemplaceSansDoubleComptage() {
        // T1 locale PV 100 (cloud 80), T2 cloud 47 : sol = 147,
        // jamais 127 + 100. Agrégat AC cloud conservé (partiel).
        val config = TitanLocalConfig(11, "T1", "192.168.1.50")
        val result = applyTitanLocal(
            base(), listOf(config), listOf(local(11, 100.0, 35.0)),
        ).stations.single()
        assertEquals(147.0, result.live.dcPvPowerW!!, 0.001)
        assertEquals(-229.0, result.live.batteryPowerW!!, 0.001)
        val t1 = result.devices.first { it.deviceId == 11L }
        assertEquals(35.0, t1.battery!!.socPercent!!, 0.001)
        assertEquals(100.0, t1.pvStrings.sumOf { it.powerW ?: 0.0 }, 0.001)
    }

    @Test
    fun toutesLocalesAgregatsEtMaison() {
        // AC net local : T1 -150, T2 -79 → batterie -229 ;
        // maison = PV AC 32 + réseau -28 − batterie -229 = 233.
        val configs = listOf(
            TitanLocalConfig(11, "T1", "192.168.1.50"),
            TitanLocalConfig(12, "T2", "192.168.1.51"),
        )
        val result = applyTitanLocal(
            base(), configs,
            listOf(
                local(11, 100.0, 40.0, acOut = 150.0),
                local(12, 27.0, 42.0, acOut = 79.0),
            ),
        ).stations.single()
        assertEquals(127.0, result.live.dcPvPowerW!!, 0.001)
        assertEquals(-229.0, result.live.batteryPowerW!!, 0.001)
        assertEquals(41.0, result.live.batterySocPercent!!, 0.001)
        assertEquals(233.0, result.live.consumptionW!!, 0.001)
        assertTrue(result.live.consumptionFromBalance)
    }

    @Test
    fun echecLocalRepliCloudEtModeCloud() {
        val config = TitanLocalConfig(11, "T1", "192.168.1.50")
        val failed = local(11, 100.0, 35.0).copy(
            error = "injoignable",
            transportUsed = "Cloud Isypower (repli, local injoignable)",
        )
        val result = applyTitanLocal(
            base(), listOf(config), listOf(failed),
        ).stations.single()
        // Valeurs cloud inchangées.
        assertEquals(127.0, result.live.dcPvPowerW!!, 0.001)
        assertEquals(30.0, result.devices.first().battery!!.socPercent!!, 0.001)
        // Mode Cloud : relevé local ignoré.
        val cloudMode = applyTitanLocal(
            base(),
            listOf(config.copy(mode = TitanTransportMode.CLOUD)),
            listOf(local(11, 100.0, 35.0)),
        ).stations.single()
        assertEquals(127.0, cloudMode.live.dcPvPowerW!!, 0.001)
        // Fusion : échec garde l'âge, voie = repli cloud.
        val merged = mergeTitanData(
            listOf(local(11, 100.0, 35.0)), listOf(failed),
        ).single()
        assertTrue(merged.error != null)
        assertTrue(merged.transportUsed!!.contains("repli"))
        assertEquals(1_000L, merged.fetchedAtMs)
    }
}
