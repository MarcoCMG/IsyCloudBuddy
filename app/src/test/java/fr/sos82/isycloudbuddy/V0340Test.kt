package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryProgramWrite
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.40 : parsing programmes getBatteryCalendar
 * (format prouvé par relevé). Corps des variantes
 * d'écriture : voir V0341Test (les 4 formes v0.3.40
 * refusées 404 ont été remplacées).
 */
class V0340Test {

    private val fixture = Json.parseToJsonElement(
        """
        {"code":200,"data":{"selected":2,"programs":[
          {"name":"Hc","timePhases":[
            {"start":"06:00","end":"07:00",
             "function":"discharging","power":200},
            {"start":"22:00","end":"06:00",
             "function":"charging","power":2000}]},
          {"name":"Charge","timePhases":[
            {"start":"22:00","end":"06:00",
             "function":"charging","power":1000}]},
          {"name":"Test","timePhases":[
            {"start":"03:00","end":"05:00",
             "function":"discharging","power":200},
            {"start":"00:00","end":"02:00",
             "function":"charging","power":2000},
            {"start":"06:00","end":"23:30",
             "function":"standby"}]}
        ]}}
        """.trimIndent(),
    )

    @Test
    fun `parsing programmes et selectionne`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        assertEquals(3, list.programs.size)
        assertEquals(2, list.selected)
        assertEquals("Test", list.selectedProgram?.name)
        assertEquals(3, list.selectedProgram?.phases?.size)
        assertNull(list.selectedProgram?.phases?.get(2)?.power)
        val lines = list.displayLines().joinToString("\n")
        assertTrue(lines.contains("3. Test (sélectionné)"))
        assertTrue(lines.contains("06:00 → 23:30, standby"))
    }

    @Test
    fun `comparaison avant apres`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        assertTrue(
            BatteryProgramWrite.compare(list, list)
                .contains("identiques"),
        )
        assertTrue(
            BatteryProgramWrite.compare(
                list, list.copy(selected = 0),
            ).contains("DIFFÉRENTS"),
        )
    }
}
