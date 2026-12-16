package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.NotificationSettings
import fr.sos82.isycloudbuddy.domain.NotificationState
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.evaluateNotifications
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyLogicTest {

    private val settings = NotificationSettings(enabled = true)

    private fun snapshot(
        soc: Double = 50.0,
        evW: Double = 0.0,
        gridW: Double = 0.0,
        devices: List<Device> = emptyList(),
    ) = Snapshot(
        stations = listOf(
            Station(
                stationId = 1L, name = "Test",
                live = LivePower(
                    pvPowerW = 0.0, gridPowerW = gridW,
                    consumptionW = 300.0, batteryPowerW = 0.0,
                    evPowerW = evW, batterySocPercent = soc,
                ),
                devices = devices,
            )
        ),
        fetchedAtMs = 0L,
    )

    private fun eval(
        snap: Snapshot,
        state: NotificationState,
        tempoTomorrow: TempoColor? = null,
        nowMs: Long = 0L,
    ) = evaluateNotifications(
        snap, settings, state, 15, 95,
        tempoTomorrow, LocalDate.of(2026, 12, 13), nowMs,
    )

    @Test
    fun `batterie faible une seule fois puis rearmement`() {
        val (events1, state1) = eval(snapshot(soc = 10.0), NotificationState())
        assertEquals(listOf("battery_low"), events1.map { it.ruleId })
        val (events2, state2) = eval(snapshot(soc = 9.0), state1)
        assertTrue(events2.isEmpty())
        // Remontée au-dessus du seuil + 2 : réarmement.
        val (_, state3) = eval(snapshot(soc = 40.0), state2)
        val (events4, _) = eval(snapshot(soc = 12.0), state3)
        assertEquals(listOf("battery_low"), events4.map { it.ruleId })
    }

    @Test
    fun `fin de charge borne sur transition`() {
        val (_, state1) = eval(snapshot(evW = 7000.0), NotificationState())
        assertTrue(state1.evCharging)
        val (events, state2) = eval(snapshot(evW = 0.0), state1)
        assertEquals(listOf("ev_done"), events.map { it.ruleId })
        val (events2, _) = eval(snapshot(evW = 0.0), state2)
        assertTrue(events2.isEmpty())
    }

    @Test
    fun `tempo rouge demain annonce une fois`() {
        val (events1, state1) = eval(
            snapshot(), NotificationState(), TempoColor.RED,
        )
        assertEquals(listOf("tempo_red"), events1.map { it.ruleId })
        val (events2, _) = eval(snapshot(), state1, TempoColor.RED)
        assertTrue(events2.isEmpty())
    }

    @Test
    fun `appareil hors ligne une fois`() {
        val device = Device(
            deviceId = 7L, name = "Batterie garage",
            typeCode = "battery", onlineState = 0,
        )
        val (events1, state1) = eval(
            snapshot(devices = listOf(device)), NotificationState(),
        )
        assertEquals(listOf("offline_7"), events1.map { it.ruleId })
        val (events2, _) = eval(snapshot(devices = listOf(device)), state1)
        assertTrue(events2.isEmpty())
    }

    @Test
    fun `desactive ou demo aucun evenement`() {
        val (events, _) = evaluateNotifications(
            snapshot(soc = 5.0),
            NotificationSettings(enabled = false),
            NotificationState(), 15, 95, TempoColor.RED,
            LocalDate.of(2026, 12, 13), 0L,
        )
        assertTrue(events.isEmpty())
        val (demoEvents, _) = eval(
            snapshot(soc = 5.0).copy(demo = true), NotificationState(),
        )
        assertTrue(demoEvents.isEmpty())
    }
}
