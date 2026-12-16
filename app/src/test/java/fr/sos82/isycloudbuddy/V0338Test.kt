package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt
import fr.sos82.isycloudbuddy.domain.ScheduleWriteCandidate
import fr.sos82.isycloudbuddy.domain.ScheduleWriteTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.38 : salve de boutons POST à l'identique, un par
 * candidat, corps calendarV2 exact. Refusés prouvés
 * absents : POST/PUT cmd, POST yz/battery/calendarV2,
 * calendar, calendarName. Fixture synthétique.
 */
class V0338Test {

    private val cmd = BatteryCmd(
        controlMode = 2,
        calendarV2 = listOf(
            CalendarPeriod(
                "03:00", "05:00", "discharging", 200,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
            CalendarPeriod(
                "00:00", "02:00", "charging", 2000,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
            CalendarPeriod(
                "06:00", "23:30", "standby", 0,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
        ),
    )

    @Test
    fun `dix boutons distincts refuses absents`() {
        val entries = ScheduleWriteCandidate.entries
        assertEquals(10, entries.size)
        assertEquals(
            10,
            entries.map { it.buttonLabel }.toSet().size,
        )
        assertEquals(
            10,
            entries.map { it.pathTemplate }.toSet().size,
        )
        assertTrue(entries.all { it.method == "POST" })
        assertTrue(entries.all { it.field == "calendarV2" })
        val refused = setOf(
            "/api/v2/device/cmd/{sn}",
            "/api/v2/device/yz/battery/calendarV2/{sn}",
            "/api/v2/device/yz/battery/calendar/{sn}",
            "/api/v2/device/yz/battery/calendarName/{sn}",
        )
        assertFalse(entries.any { it.pathTemplate in refused })
        assertEquals(
            listOf(
                "/api/v2/device/yz/battery/schedule/{sn}",
                "/api/v2/device/yz/battery/calendarMode/{sn}",
                "/api/v2/device/yz/battery/setCalendar/{sn}",
                "/api/v2/device/yz/battery/program/{sn}",
                "/api/v2/device/yz/battery/calendar_v2/{sn}",
                "/api/v2/device/calendar/{sn}",
                "/api/v2/device/schedule/{sn}",
                "/izy/v2/battery/calendar/{sn}",
                "/api/v2/device/yz/station/calendar/{stationId}",
                "/api/v2/station/schedule/{stationId}",
            ),
            entries.map { it.pathTemplate },
        )
        assertEquals(2, entries.count { it.stationScoped })
    }

    @Test
    fun `un bouton un envoi historique date`() = runBlocking {
        ScheduleWriteCandidate.entries.forEach { candidate ->
            var sends = 0
            val text = ScheduleWriteTest.runSingle(
                candidate = candidate,
                before = cmd,
                send = { cand, body ->
                    sends++
                    assertTrue(body.containsKey("calendarV2"))
                    assertTrue(
                        body.toString().contains("standby"),
                    )
                    ScheduleWriteAttempt(cand, 404, null, null)
                },
                reread = { cmd },
                timestamp = "15/12/2026 08:00:00",
            )
            assertEquals(1, sends)
            assertTrue(text.contains("15/12/2026 08:00:00"))
            assertTrue(text.contains(candidate.buttonLabel))
            assertTrue(text.contains("refusé"))
            assertTrue(text.contains("identiques"))
            assertFalse(text.contains("{sn}"))
            assertFalse(text.contains("{stationId}"))
        }
    }

    @Test
    fun `confirmation nomme verbe chemin corps`() {
        ScheduleWriteCandidate.entries.forEach { candidate ->
            val summary = ScheduleWriteTest
                .confirmationSummary(cmd, candidate)
            assertTrue(summary.contains("Envoi unique en POST"))
            assertTrue(
                summary.contains(
                    candidate.pathTemplate
                        .replace("{sn}", "…")
                        .replace("{stationId}", "…"),
                ),
            )
            assertTrue(summary.contains("« calendarV2 »"))
        }
    }
}
