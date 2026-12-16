package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CalendarSlot
import fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt
import fr.sos82.isycloudbuddy.domain.ScheduleWriteCandidate
import fr.sos82.isycloudbuddy.domain.ScheduleWriteTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.36 : test d'écriture à l'identique en POST sur
 * l'endpoint de lecture /api/v2/device/cmd/{sn}, après
 * 404 prouvés sur yz/battery/calendarV2 et calendar
 * (v0.3.34) et sonde GET 16 chemins tous 404 (v0.3.35).
 * Fixture synthétique, aucun identifiant.
 */
class V0336Test {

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
    )

    private fun attempt(
        candidate: ScheduleWriteCandidate,
        http: Int?,
        api: Int? = null,
    ) = ScheduleWriteAttempt(candidate, http, api, null)

    @Test
    fun `candidats cmd en tete anciens 404 absents`() {
        assertEquals(
            ScheduleWriteCandidate.YZ_SCHEDULE,
            ScheduleWriteCandidate.entries[0],
        )
        assertEquals(
            ScheduleWriteCandidate.YZ_CALENDAR_MODE,
            ScheduleWriteCandidate.entries[1],
        )
        assertFalse(
            ScheduleWriteCandidate.entries.any {
                it.pathTemplate.endsWith("calendarV2/{sn}") ||
                    it.pathTemplate.endsWith("calendar/{sn}")
            },
        )
    }

    @Test
    fun `succes calendarV2 sur cmd arret immediat`() =
        runBlocking {
            val tried = mutableListOf<ScheduleWriteCandidate>()
            val bodies = mutableListOf<JsonObject>()
            val text = ScheduleWriteTest.run(
                before = cmd,
                send = { candidate, body ->
                    tried += candidate
                    bodies += body
                    attempt(candidate, 200, 200)
                },
                reread = { cmd },
            )
            assertEquals(
                listOf(
                    ScheduleWriteCandidate.YZ_SCHEDULE,
                ),
                tried,
            )
            assertTrue(bodies[0].containsKey("calendarV2"))
            assertTrue(
                text.contains(
                    "POST /api/v2/device/yz/battery/schedule/…",
                ),
            )
            assertTrue(text.contains("acceptée"))
            assertTrue(text.contains("identiques"))
            assertFalse(text.contains("{sn}"))
        }

    @Test
    fun `erreur explicite puis corps legacy meme endpoint`() =
        runBlocking {
            val tried = mutableListOf<ScheduleWriteCandidate>()
            val bodies = mutableListOf<JsonObject>()
            val text = ScheduleWriteTest.run(
                before = cmd,
                send = { candidate, body ->
                    tried += candidate
                    bodies += body
                    if (candidate ==
                        ScheduleWriteCandidate.YZ_SCHEDULE
                    ) {
                        attempt(candidate, 404)
                    } else {
                        attempt(candidate, 200, 0)
                    }
                },
                reread = { cmd },
            )
            assertEquals(2, tried.size)
            assertTrue(bodies[0].containsKey("calendarV2"))
            assertTrue(bodies[1].containsKey("calendar"))
            assertTrue(text.contains("« calendar »"))
        }

    @Test
    fun `reseau ou 5xx aucun second essai`() = runBlocking {
        listOf<Int?>(null, 503).forEach { http ->
            val tried = mutableListOf<ScheduleWriteCandidate>()
            val text = ScheduleWriteTest.run(
                before = cmd,
                send = { candidate, _ ->
                    tried += candidate
                    attempt(candidate, http)
                },
                reread = { cmd },
            )
            assertEquals(1, tried.size)
            assertTrue(text.contains("issue inconnue"))
        }
    }

    @Test
    fun `deux refus explicites conclusion sans identifiant`() =
        runBlocking {
            val text = ScheduleWriteTest.run(
                before = cmd,
                send = { candidate, _ ->
                    ScheduleWriteAttempt(
                        candidate, 404, 404, "not found",
                    )
                },
                reread = { cmd },
            )
            assertTrue(text.contains("ce candidat"))
            assertTrue(text.contains("endpoint cmd"))
            assertFalse(text.contains("{sn}"))
            assertFalse(text.contains("sn="))
        }

    @Test
    fun `confirmation nomme endpoint de lecture`() {
        val summary =
            ScheduleWriteTest.confirmationSummary(cmd)
        assertTrue(summary.contains("à l'identique"))
        assertTrue(
            summary.contains("Envoi unique en POST"),
        )
        assertTrue(summary.contains("03:00"))
        assertTrue(summary.contains("2000 W"))
    }
}
