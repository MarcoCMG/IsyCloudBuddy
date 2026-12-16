package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CalendarSlot
import fr.sos82.isycloudbuddy.domain.ScheduleWriteAttempt
import fr.sos82.isycloudbuddy.domain.ScheduleWriteCandidate
import fr.sos82.isycloudbuddy.domain.ScheduleWriteTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.34 : test d'écriture cloud du programme à
 * l'identique (Expert). Fixture synthétique reprenant la
 * forme du relevé réel du 2026-12-15 (charge 22:00→06:00
 * 1000 W, décharge 03:00→05:00 200 W, veille standby),
 * aucun identifiant.
 */
class V0334Test {

    private val cmd = BatteryCmd(
        controlMode = 2,
        calendarV2 = listOf(
            CalendarPeriod(
                "03:00", "05:00", "discharging", 200,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
            CalendarPeriod(
                "22:00", "06:00", "charging", 1000,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
            CalendarPeriod(
                "06:00", "23:30", "standby", 0,
                listOf("0", "1", "2", "3", "4", "5", "6"),
            ),
        ),
        calendarCharge = CalendarSlot("22:00", "06:00", 1000),
        calendarDischarge = CalendarSlot("03:00", "05:00", 200),
        calendarIntelligent = CalendarSlot(null, null, null),
    )

    @Test
    fun `corps calendarV2 a l identique ordre et valeurs`() {
        val body = ScheduleWriteTest.calendarV2Body(cmd)
        val periods = body["calendarV2"]!!.jsonArray
        assertEquals(3, periods.size)
        val first = periods[0].jsonObject
        assertEquals(
            "03:00",
            first["start"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "discharging",
            first["function"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "200", first["power"]!!.jsonPrimitive.content,
        )
        assertEquals(
            listOf("0", "1", "2", "3", "4", "5", "6"),
            first["weekday"]!!.jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        // weekday renvoyé en nombres, comme relevé.
        assertFalse(
            first["weekday"]!!.jsonArray[0]
                .jsonPrimitive.isString,
        )
        assertEquals(
            "standby",
            periods[2].jsonObject["function"]!!
                .jsonPrimitive.content,
        )
    }

    @Test
    fun `corps legacy a l identique`() {
        val body = ScheduleWriteTest.calendarLegacyBody(cmd)
        val calendar = body["calendar"]!!.jsonObject
        val charge = calendar["calendar_charge"]!!.jsonObject
        assertEquals(
            "22:00", charge["start"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "1000", charge["power"]!!.jsonPrimitive.content,
        )
        val intelligent =
            calendar["calendar_intelligent"]!!.jsonObject
        assertEquals(
            "null",
            intelligent["start"].toString(),
        )
    }

    private fun attempt(
        candidate: ScheduleWriteCandidate,
        http: Int?,
        api: Int? = null,
    ) = ScheduleWriteAttempt(candidate, http, api, null)

    @Test
    fun `succes premier candidat arret immediat`() =
        runBlocking {
            val tried = mutableListOf<ScheduleWriteCandidate>()
            val text = ScheduleWriteTest.run(
                before = cmd,
                send = { candidate, _ ->
                    tried += candidate
                    attempt(candidate, 200, 200)
                },
                reread = { cmd },
            )
            assertEquals(
                listOf(ScheduleWriteCandidate.YZ_SCHEDULE),
                tried,
            )
            assertTrue(text.contains("acceptée"))
            assertTrue(text.contains("identiques"))
        }

    @Test
    fun `erreur explicite puis candidat legacy`() =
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
            assertEquals(
                listOf(
                    ScheduleWriteCandidate.YZ_SCHEDULE,
                    ScheduleWriteCandidate.YZ_CALENDAR_MODE,
                ),
                tried,
            )
            assertTrue(bodies[0].containsKey("calendarV2"))
            assertTrue(bodies[1].containsKey("calendarV2"))
            assertTrue(text.contains("« calendarV2 »"))
        }

    @Test
    fun `code metier echec puis legacy`() = runBlocking {
        val tried = mutableListOf<ScheduleWriteCandidate>()
        ScheduleWriteTest.run(
            before = cmd,
            send = { candidate, _ ->
                tried += candidate
                attempt(candidate, 200, 500)
            },
            reread = { cmd },
        )
        assertEquals(10, tried.size)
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
    fun `comparaison difference nommee`() {
        val after = cmd.copy(
            calendarV2 = listOf(
                cmd.calendarV2[0].copy(powerW = 300),
            ),
        )
        val text = ScheduleWriteTest.comparePeriods(
            cmd.calendarV2, after.calendarV2,
        )
        assertTrue(text.contains("DIFFÉRENTES"))
        assertTrue(text.contains("power=200"))
        assertTrue(text.contains("power=300"))
        assertTrue(
            ScheduleWriteTest.comparePeriods(
                cmd.calendarV2, null,
            ).contains("non disponible"),
        )
    }

    @Test
    fun `resultat sans identifiant`() = runBlocking {
        val text = ScheduleWriteTest.run(
            before = cmd,
            send = { candidate, _ ->
                ScheduleWriteAttempt(
                    candidate, 404, 404, "not found",
                )
            },
            reread = { cmd },
        )
        // Chemin affiché sans numéro de série.
        assertTrue(
            text.contains("/api/v2/device/cmd/…"),
        )
        assertFalse(text.contains("sn="))
        assertTrue(
            text.contains("ce candidat"),
        )
    }
}
