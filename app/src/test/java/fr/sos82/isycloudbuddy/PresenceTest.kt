package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.InstallationPresence
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Station
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règle v0.3.15 : appareil absent = aucune mention. */
class PresenceTest {
    private fun station(vararg types: String) = Station(
        stationId = 1L,
        name = "Test",
        live = LivePower(
            pvPowerW = 100.0, consumptionW = 200.0,
            gridPowerW = 100.0, batteryPowerW = 0.0,
            batterySocPercent = 50.0, evPowerW = 700.0,
        ),
        devices = types.mapIndexed { index, type ->
            Device(
                deviceId = index.toLong(), name = type,
                typeCode = type, serial = null,
            )
        },
    )

    @Test
    fun `sans borne ni batterie malgre des valeurs cloud`() {
        val presence = InstallationPresence.of(station("vm", "meter"))
        assertFalse(presence.hasEvse)
        assertFalse(presence.hasBattery)
        assertTrue(presence.hasMeter)
        assertTrue(presence.hasMicroInverter)
    }

    @Test
    fun `installation complete et station absente`() {
        val full = InstallationPresence.of(
            station("vm", "meter", "battery", "evse"),
        )
        assertTrue(full.hasBattery && full.hasEvse)
        val none = InstallationPresence.of(null)
        assertFalse(
            none.hasBattery || none.hasEvse || none.hasMeter ||
                none.hasMicroInverter,
        )
    }
}
