package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CalendarSlot
import fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt
import fr.sos82.isycloudbuddy.domain.ScheduleWriteCandidate
import fr.sos82.isycloudbuddy.domain.ScheduleWriteTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.37 : boutons de test séparés, un par candidat,
 * réécriture à l'identique uniquement. Après POST cmd
 * refusé pour méthode incorrecte (v0.3.36), 404
 * yz/battery/calendarV2|calendar (v0.3.34) et sonde GET
 * 16/16 en 404 (v0.3.35) : PUT cmd calendarV2, PUT cmd
 * calendar legacy, POST yz/battery/calendarName.
 * Fixture synthétique, aucun identifiant.
 */
class V0337Test {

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
        calendarCharge = CalendarSlot("00:00", "02:00", 2000),
        calendarDischarge = CalendarSlot("03:00", "05:00", 200),
        calendarIntelligent = CalendarSlot(null, null, null),
        calendarName = null,
    )

    private fun attempt(
        candidate: ScheduleWriteCandidate,
        http: Int?,
        api: Int? = null,
    ) = ScheduleWriteAttempt(candidate, http, api, null)

    @Test
    fun `trois boutons distincts anciens refuses absents`() {
        assertEquals(10, ScheduleWriteCandidate.entries.size)
        val labels = ScheduleWriteCandidate.entries
            .map { it.buttonLabel }
        assertEquals(10, labels.toSet().size)
        assertEquals(
            "POST",
            ScheduleWriteCandidate.YZ_SCHEDULE.method,
        )
        assertEquals(
            "POST",
            ScheduleWriteCandidate.YZ_CALENDAR_MODE.method,
        )
        assertEquals(
            "POST",
            ScheduleWriteCandidate.YZ_SET_CALENDAR.method,
        )
        assertEquals(
            "/api/v2/device/yz/battery/setCalendar/{sn}",
            ScheduleWriteCandidate.YZ_SET_CALENDAR
                .pathTemplate,
        )
        assertFalse(
            ScheduleWriteCandidate.entries.any {
                it.method == "POST" &&
                    it.pathTemplate ==
                    "/api/v2/device/cmd/{sn}"
            },
        )
        assertFalse(
            ScheduleWriteCandidate.entries.any {
                it.pathTemplate ==
                    "/api/v2/device/yz/battery/calendarV2/{sn}" ||
                    it.pathTemplate ==
                    "/api/v2/device/yz/battery/calendar/{sn}" ||
                    it.pathTemplate ==
                    "/api/v2/device/yz/battery/calendarName/{sn}"
            },
        )
    }

    @Test
    fun `un bouton un envoi resultat date`() = runBlocking {
        ScheduleWriteCandidate.entries.forEach { candidate ->
            val tried =
                mutableListOf<ScheduleWriteCandidate>()
            val bodies = mutableListOf<JsonObject>()
            val text = ScheduleWriteTest.runSingle(
                candidate = candidate,
                before = cmd,
                send = { cand, body ->
                    tried += cand
                    bodies += body
                    attempt(cand, 200, 200)
                },
                reread = { cmd },
                timestamp = "15/12/2026 07:40:00",
            )
            assertEquals(listOf(candidate), tried)
            assertTrue(bodies[0].containsKey(candidate.field))
            assertTrue(text.contains("15/12/2026 07:40:00"))
            assertTrue(text.contains(candidate.buttonLabel))
            assertTrue(
                text.contains(
                    candidate.method + " " +
                        candidate.pathTemplate
                            .replace("{sn}", "…")
                            .replace("{stationId}", "…"),
                ),
            )
            assertTrue(text.contains("acceptée"))
            assertTrue(text.contains("identiques"))
            assertFalse(text.contains("{sn}"))
        }
    }

    @Test
    fun `corps calendarV2 exact pour chaque candidat`() {
        ScheduleWriteCandidate.entries.forEach { candidate ->
            val body = ScheduleWriteTest.bodyFor(candidate, cmd)
            assertTrue(body.containsKey("calendarV2"))
            assertTrue(body.toString().contains("discharging"))
        }
    }

    @Test
    fun `refus explicite aucun enchainement automatique`() =
        runBlocking {
            val tried =
                mutableListOf<ScheduleWriteCandidate>()
            val text = ScheduleWriteTest.runSingle(
                candidate =
                    ScheduleWriteCandidate.YZ_SCHEDULE,
                before = cmd,
                send = { cand, _ ->
                    tried += cand
                    ScheduleWriteAttempt(
                        cand, 200, 404,
                        "HttpRequestMethodNotSupported",
                    )
                },
                reread = { cmd },
                timestamp = "15/12/2026 07:41:00",
            )
            assertEquals(1, tried.size)
            assertTrue(text.contains("ce candidat"))
            assertTrue(
                text.contains("autres boutons"),
            )
            assertFalse(text.contains("sn="))
        }

    @Test
    fun `confirmation nomme verbe chemin et corps`() {
        ScheduleWriteCandidate.entries.forEach { candidate ->
            val summary = ScheduleWriteTest
                .confirmationSummary(cmd, candidate)
            assertTrue(
                summary.contains(
                    "Envoi unique en " + candidate.method,
                ),
            )
            assertTrue(summary.contains(candidate.field))
            assertTrue(summary.contains("à l'identique"))
            assertFalse(summary.contains("{sn}"))
        }
    }
}
