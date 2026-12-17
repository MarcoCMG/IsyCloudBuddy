package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EvCalendar
import fr.sos82.isycloudbuddy.domain.EvCalendarWriteCandidate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.84-dev : planificateur borne lu via
 * getEvCalendarV2/{série} (prouvé en réel), affichage
 * anneau/périodes/jours, écriture saveEvCalendar
 * seulement en tests Expert à l'identique.
 */
class V0384Test {

    private val root = Json.parseToJsonElement(
        """
        {
          "app": "izy",
          "code": 200,
          "data": {
            "programs": [
              {
                "enabled": true,
                "name": "Nuit",
                "timePhases": [
                  {
                    "start": "22:00",
                    "end": "06:00",
                    "function": "charging",
                    "power": 3680
                  },
                  {
                    "start": "12:30",
                    "end": "14:00",
                    "function": "charging"
                  }
                ],
                "weekdays": [0, 1, 2, 3, 4, 5, 6]
              }
            ]
          }
        }
        """.trimIndent(),
    )

    @Test
    fun lectureProuveeProgrammesPeriodesJours() {
        val calendar = EvCalendar.parse(root)!!
        assertEquals(1, calendar.programs.size)
        val program = calendar.programs.single()
        assertEquals("Nuit", program.name)
        assertEquals(true, program.enabled)
        assertEquals("tous les jours", program.weekdaysLabel)
        assertEquals(2, program.phases.size)
        // 22:00→06:00 = 480 min ; 12:30→14:00 = 90 min.
        assertEquals(480, program.phases[0].durationMinutes)
        assertEquals(90, program.phases[1].durationMinutes)
        assertEquals(570, program.plannedMinutes)
        assertTrue(
            program.phases[0].summary.contains(
                "22:00 → 06:00",
            ),
        )
    }

    @Test
    fun captureOfficielleManuelVeille24h() {
        val calendar = EvCalendar.parse(
            Json.parseToJsonElement(
                """
                {"data":{"programs":[{
                  "enabled":true,
                  "name":"Hc",
                  "timePhases":[
                    {"start":"00:00","end":"05:00",
                     "function":"manual"},
                    {"start":"05:00","end":"22:00",
                     "function":"standby"},
                    {"start":"22:00","end":"24:00",
                     "function":"manual"}
                  ],
                  "weekdays":[0,1,2,3,4,5,6]
                }]}}
                """.trimIndent(),
            ),
        )!!
        val program = calendar.programs.single()
        assertEquals("Hc", program.name)
        assertEquals("tous les jours", program.weekdaysLabel)
        // 300 + 1020 + 120 = 1440 minutes.
        assertEquals(1440, program.plannedMinutes)
        assertEquals(
            listOf("Manuel", "Veille", "Manuel"),
            program.phases.map { it.functionLabel },
        )
        assertTrue(
            program.phases[2].summary.contains(
                "22:00 → 24:00",
            ),
        )
        assertEquals(
            "Intelligent, solaire d'abord",
            EvCalendar.functionLabel("intelligent"),
        )
    }

    @Test
    fun planificateurHybrideSeulement() {
        assertTrue(EvCalendar.accessibleInMode(2))
        assertFalse(EvCalendar.accessibleInMode(0))
        assertFalse(EvCalendar.accessibleInMode(1))
        assertFalse(EvCalendar.accessibleInMode(null))
    }

    @Test
    fun joursNonInterpretationSansPreuve() {
        val calendar = EvCalendar.parse(
            Json.parseToJsonElement(
                """
                {"data":{"programs":[{
                  "enabled":false,
                  "name":"Semaine",
                  "timePhases":[],
                  "weekdays":[1,2,3]
                }]}}
                """.trimIndent(),
            ),
        )!!
        assertEquals(
            "jours (codes cloud) : 1, 2, 3",
            calendar.programs.single().weekdaysLabel,
        )
        assertEquals(false, calendar.programs.single().enabled)
    }

    @Test
    fun candidatsEcritureSansRefusesEtCorpsIdentique() {
        val calendar = EvCalendar.parse(root)!!
        assertEquals(
            4,
            EvCalendarWriteCandidate.entries.size,
        )
        EvCalendarWriteCandidate.entries.forEach {
            assertFalse(it.template.contains("station"))
            assertFalse(it.template.contains("device/ev"))
            assertTrue(it.template.contains("saveEvCalendar"))
            assertTrue(
                it.confirmationSummary()
                    .contains("à l'identique"),
            )
        }
        assertEquals(
            calendar.rawData,
            EvCalendarWriteCandidate.POST_SN_DATA
                .body(calendar),
        )
        assertEquals(
            JsonObject(
                mapOf(
                    "programs" to
                        calendar.rawData["programs"]!!,
                ),
            ),
            EvCalendarWriteCandidate.POST_SN_PROGRAMS
                .body(calendar),
        )
    }

    @Test
    fun comparaisonCanoniqueIgnoreOrdreDesCles() {
        val a = JsonObject(
            mapOf(
                "b" to JsonPrimitive(2),
                "a" to JsonPrimitive(1),
            ),
        )
        val b = JsonObject(
            mapOf(
                "a" to JsonPrimitive(1),
                "b" to JsonPrimitive(2),
            ),
        )
        assertEquals(
            EvCalendar.canonical(a),
            EvCalendar.canonical(b),
        )
    }
}
