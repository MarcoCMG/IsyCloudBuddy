package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.scheduleDiagnostic
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.32 : parsing lecture seule de la planification cloud
 * de device/cmd (calendarV2, calendar legacy, calendarName,
 * httpControl) et diagnostic Expert des valeurs limité aux
 * seuls champs de planification. Fixture synthétique, aucun
 * identifiant réel.
 */
class V0332Test {

    private fun parse(text: String): JsonElement =
        Json.parseToJsonElement(text)

    private val fixture = """
        {"code":0,"app":"fixture","data":{
          "min_soc":15,"hasMeter":true,
          "mode":{"ctr_mode":2},
          "manual":{"mode":1,"power":800},
          "httpControl":{"value":1},
          "calendarName":"Programme inventé",
          "calendar":{
            "calendar_charge":{"start":"22:00","end":"06:00",
              "power":1000},
            "calendar_discharge":{"start":null,"end":null,
              "power":null},
            "calendar_intelligent":{"start":"06:00",
              "end":"22:00"}},
          "calendarV2":[
            {"start":"22:00","end":"06:00","function":"charge",
             "power":1000,"weekday":[1,1,1,1,1,0,0]},
            {"start":"06:00","end":"07:00",
             "function":"discharge","power":200,
             "weekday":[true,false,true,false,true,false,true]}],
          "allBatteries":[{"sn":1234567890123,
            "deviceKey":"CLE-SECRETE-FIXTURE",
            "deviceName":"Titan fixture"}],
          "power":{"max_in_power":2000,"max_out_power":2000}
        }}
    """.trimIndent()

    @Test
    fun `parsing calendarV2 et calendar legacy`() {
        val cmd = IzyParser.parseBatteryCmd(
            parse(fixture), clusterMode = 1002,
        )!!
        assertEquals(2, cmd.controlMode)
        assertEquals(15, cmd.minSocPercent)
        assertEquals(1, cmd.httpControlValue)
        assertEquals("Programme inventé", cmd.calendarName)
        assertEquals(2, cmd.calendarV2.size)
        val first = cmd.calendarV2[0]
        assertEquals("22:00", first.start)
        assertEquals("06:00", first.end)
        assertEquals("charge", first.function)
        assertEquals(1000, first.powerW)
        assertEquals(
            listOf("1", "1", "1", "1", "1", "0", "0"),
            first.weekday,
        )
        assertEquals(
            listOf(
                "true", "false", "true", "false",
                "true", "false", "true",
            ),
            cmd.calendarV2[1].weekday,
        )
        assertEquals("22:00", cmd.calendarCharge?.start)
        assertEquals(1000, cmd.calendarCharge?.powerW)
        // Créneau inactif renvoyé à null : objet présent,
        // valeurs absentes, pas de crash.
        assertEquals(null, cmd.calendarDischarge?.start)
        assertEquals(null, cmd.calendarDischarge?.powerW)
        assertEquals("06:00", cmd.calendarIntelligent?.start)
        assertEquals(null, cmd.calendarIntelligent?.powerW)
    }

    @Test
    fun `diagnostic valeurs champs autorises uniquement`() {
        val cmd = IzyParser.parseBatteryCmd(
            parse(fixture), clusterMode = 1002,
        )!!
        val text = cmd.scheduleDiagnostic()
        assertTrue(text.contains("ctr_mode : 2"))
        assertTrue(text.contains("calendarName : Programme inventé"))
        assertTrue(text.contains("calendarV2 : 2 période(s)"))
        assertTrue(
            text.contains(
                "calendarV2[1] : start=22:00, end=06:00, " +
                    "function=charge, power=1000, " +
                    "weekday=[1, 1, 1, 1, 1, 0, 0]",
            )
        )
        assertTrue(
            text.contains(
                "calendar.calendar_charge : start=22:00, " +
                    "end=06:00, power=1000",
            )
        )
        assertTrue(text.contains("min_soc : 15"))
        assertTrue(text.contains("httpControl.value : 1"))
        assertTrue(text.contains("manual : mode=1, power=800"))
        // Jamais d'identifiant ni d'autre champ.
        assertFalse(text.contains("1234567890123"))
        assertFalse(text.contains("CLE-SECRETE-FIXTURE"))
        assertFalse(text.contains("Titan fixture"))
        assertFalse(text.contains("allBatteries"))
        assertFalse(text.contains("hasMeter"))
    }

    @Test
    fun `absence de calendar comportement inchange`() {
        val cmd = IzyParser.parseBatteryCmd(
            parse(
                """{"code":0,"data":{"min_soc":10,
                   "mode":{"ctr_mode":0},
                   "manual":{"mode":0,"power":0}}}"""
            ),
            clusterMode = 1002,
        )!!
        assertEquals(0, cmd.controlMode)
        assertEquals(null, cmd.calendarName)
        assertTrue(cmd.calendarV2.isEmpty())
        assertEquals(null, cmd.calendarCharge)
        assertEquals(null, cmd.calendarDischarge)
        assertEquals(null, cmd.calendarIntelligent)
        assertEquals(null, cmd.httpControlValue)
        val text = cmd.scheduleDiagnostic()
        assertTrue(text.contains("calendarV2 : 0 période(s)"))
        assertTrue(
            text.contains("calendar.calendar_charge : absent")
        )
    }
}
