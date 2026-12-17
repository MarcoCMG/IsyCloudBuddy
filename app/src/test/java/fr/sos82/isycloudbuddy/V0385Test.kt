package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EvCalendar
import fr.sos82.isycloudbuddy.domain.EvCalendarAction
import fr.sos82.isycloudbuddy.domain.EvPhaseDraft
import fr.sos82.isycloudbuddy.domain.EvPhaseFunction
import fr.sos82.isycloudbuddy.domain.EvProgramDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.85-dev : gestion complète du planificateur
 * borne, écriture POST saveEvCalendar/{série} data
 * prouvée en réel, champs inconnus préservés,
 * relecture comparée.
 */
class V0385Test {

    private val root = Json.parseToJsonElement(
        """
        {"code":200,"data":{"stationNote":"keep","programs":[
          {"enabled":true,"name":"Hc","extra":"keep-me",
           "timePhases":[
             {"start":"00:00","end":"05:00",
              "function":"manual","power":3680},
             {"start":"05:00","end":"22:00",
              "function":"standby"},
             {"start":"22:00","end":"24:00",
              "function":"manual"}],
           "weekdays":[0,1,2,3,4,5,6]},
          {"enabled":false,"name":"Week-end",
           "timePhases":[{"start":"10:00","end":"16:00",
             "function":"intelligent"}],
           "weekdays":[5,6]}
        ]}}
        """.trimIndent(),
    )

    @Test
    fun joursDecodesEtReencodesMemeForme() {
        val calendar = EvCalendar.parse(root)!!
        assertEquals(
            List(7) { true },
            calendar.programs[0].weekdays,
        )
        assertEquals(
            listOf(false, false, false, false, false,
                true, true),
            calendar.programs[1].weekdays,
        )
        assertEquals(
            "tous les jours",
            EvCalendar.weekdaysText(List(7) { true }),
        )
        // Booléens relus : réencodés en booléens.
        val boolCal = EvCalendar.parse(
            Json.parseToJsonElement(
                """{"data":{"programs":[{"enabled":true,
                "name":"B","timePhases":[],
                "weekdays":[true,false,true,false,
                true,false,false]}]}}""",
            ),
        )!!
        val draft = EvProgramDraft.from(
            "d", 0, boolCal.programs[0], emptyList(),
        ).copy(
            phases = listOf(EvPhaseDraft("p")),
        )
        val body = EvCalendar.applyAction(
            boolCal, EvCalendarAction.Save(draft),
        )!!
        val days = ((body["programs"] as JsonArray)[0]
            as JsonObject)["weekdays"] as JsonArray
        assertEquals(
            JsonPrimitive(true), days[0],
        )
        assertEquals(
            JsonPrimitive(false), days[1],
        )
    }

    @Test
    fun modificationPreserveInconnusEtAutres() {
        val calendar = EvCalendar.parse(root)!!
        val draft = EvProgramDraft.from(
            "d", 0, calendar.programs[0],
            listOf("a", "b", "c"),
        ).copy(
            name = "Heures creuses",
            weekdays = listOf(
                true, true, true, true, true,
                false, false,
            ),
            phases = listOf(
                EvPhaseDraft(
                    "a", EvPhaseFunction.MANUAL,
                    22 * 60, 1440,
                    calendar.programs[0].phases[0].raw,
                ),
                EvPhaseDraft(
                    "b", EvPhaseFunction.STANDBY,
                    0, 5 * 60,
                ),
            ),
        )
        assertNull(draft.validate())
        val body = EvCalendar.applyAction(
            calendar, EvCalendarAction.Save(draft),
        )!!
        assertEquals(
            JsonPrimitive("keep"), body["stationNote"],
        )
        val programs = body["programs"] as JsonArray
        assertEquals(2, programs.size)
        val first = programs[0] as JsonObject
        assertEquals(
            JsonPrimitive("keep-me"), first["extra"],
        )
        assertEquals(
            JsonPrimitive("Heures creuses"),
            first["name"],
        )
        assertEquals(
            JsonArray(
                listOf(0, 1, 2, 3, 4)
                    .map { JsonPrimitive(it) },
            ),
            first["weekdays"],
        )
        val phases = first["timePhases"] as JsonArray
        val phase0 = phases[0] as JsonObject
        assertEquals(
            JsonPrimitive("22:00"), phase0["start"],
        )
        assertEquals(
            JsonPrimitive("24:00"), phase0["end"],
        )
        // power inconnu de la phase relue préservé.
        assertEquals(
            JsonPrimitive(3680), phase0["power"],
        )
        // Autre programme intact.
        assertEquals(
            calendar.programs[1].raw, programs[1],
        )
        // Relecture conforme, puis écart détecté.
        val reread = EvCalendar.parse(
            JsonObject(mapOf("data" to body)),
        )!!
        assertTrue(
            EvCalendar.matchesExpected(body, reread),
        )
        assertFalse(
            EvCalendar.matchesExpected(body, calendar),
        )
    }

    @Test
    fun creationActivationSuppression() {
        val calendar = EvCalendar.parse(root)!!
        val created = EvProgramDraft(
            id = "new",
            name = "Solaire",
            enabled = true,
            weekdays = List(7) { true },
            phases = listOf(
                EvPhaseDraft(
                    "p", EvPhaseFunction.INTELLIGENT,
                    10 * 60, 16 * 60,
                ),
            ),
        )
        val body = EvCalendar.applyAction(
            calendar, EvCalendarAction.Save(created),
        )!!
        val programs = body["programs"] as JsonArray
        assertEquals(3, programs.size)
        val added = programs[2] as JsonObject
        // Forme reprise du premier programme relu.
        assertEquals(
            JsonPrimitive("keep-me"), added["extra"],
        )
        assertEquals(
            JsonPrimitive("Solaire"), added["name"],
        )

        val toggled = EvCalendar.applyAction(
            calendar,
            EvCalendarAction.SetEnabled(1, "Week-end", true),
        )!!
        val second = (toggled["programs"] as JsonArray)[1]
            as JsonObject
        assertEquals(
            JsonPrimitive(true), second["enabled"],
        )
        assertEquals(
            JsonPrimitive("Week-end"), second["name"],
        )

        val deleted = EvCalendar.applyAction(
            calendar,
            EvCalendarAction.Delete(0, "Hc"),
        )!!
        assertEquals(
            1, (deleted["programs"] as JsonArray).size,
        )
        assertNull(
            EvCalendar.applyAction(
                calendar,
                EvCalendarAction.Delete(9, "Absent"),
            ),
        )
    }

    @Test
    fun validationChevauchementEtResume() {
        val bad = EvProgramDraft(
            id = "x", name = "X",
            phases = listOf(
                EvPhaseDraft(
                    "a", EvPhaseFunction.MANUAL,
                    22 * 60, 6 * 60,
                ),
                EvPhaseDraft(
                    "b", EvPhaseFunction.STANDBY,
                    5 * 60, 7 * 60,
                ),
            ),
        )
        assertTrue(
            bad.validate()!!.contains("chevauchent"),
        )
        // 22:00→24:00 = 120 min, pas de traversée.
        val ok = bad.copy(
            phases = listOf(
                EvPhaseDraft(
                    "a", EvPhaseFunction.MANUAL,
                    22 * 60, 1440,
                ),
            ),
        )
        assertNull(ok.validate())
        assertEquals(120, ok.phases[0].durationMinutes)
        assertTrue(
            ok.summaryLines().joinToString("\n")
                .contains("Manuel 22:00 → 24:00"),
        )
        assertEquals(
            "/api/v2/saveEvCalendar/{sn}",
            EvCalendar.SAVE_TEMPLATE,
        )
    }
}
