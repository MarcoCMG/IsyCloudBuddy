package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryPrograms
import fr.sos82.isycloudbuddy.domain.BatteryProgramsAttempt
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.39 : lecture getBatteryCalendar, fixture
 * synthétique. Valeurs de programme uniquement, id
 * signalés sans valeur, aucun identifiant exposé.
 */
class V0339Test {

    private val fixture = Json.parseToJsonElement(
        """
        {"code":0,"msg":"ok","data":{
          "calendarName":"Test",
          "serialNumber":"SNSECRET123456",
          "programs":[
            {"id":987654321,"name":"Test","selected":true,
             "timePhases":[
               {"start":"00:00","end":"02:00",
                "function":"charging","power":2000,
                "weekday":[0,1,2,3,4,5,6]},
               {"start":"03:00","end":"05:00",
                "function":"discharging","power":200}]},
            {"programId":"abc-secret-id","name":"Hc",
             "selected":false,"timePhases":[]}
          ]}}
        """.trimIndent(),
    )

    @Test
    fun `valeurs programme seulement id masques`() {
        val lines = BatteryPrograms.valueLines(fixture)
        val text = lines.joinToString("\n")
        assertTrue(text.contains("calendarName : Test"))
        assertTrue(text.contains("name : Test"))
        assertTrue(text.contains("selected : true"))
        assertTrue(text.contains("function : charging"))
        assertTrue(text.contains("power : 2000"))
        assertTrue(text.contains("weekday : [0, 1, 2"))
        assertTrue(text.contains("id présent"))
        assertFalse(text.contains("987654321"))
        assertFalse(text.contains("abc-secret-id"))
        assertFalse(text.contains("SNSECRET123456"))
    }

    @Test
    fun `resultat copiable sans identifiant`() {
        val text = BatteryPrograms.resultText(
            BatteryProgramsAttempt(
                httpCode = 200,
                apiCode = 0,
                message = "ok",
                values = BatteryPrograms
                    .valueLines(fixture),
                shape = listOf("racine : objet"),
            ),
        )
        assertTrue(
            text.contains(
                "GET /api/v2/getBatteryCalendar/…",
            ),
        )
        assertTrue(text.contains("endpoint répondant"))
        assertFalse(text.contains("SNSECRET"))
        assertFalse(text.contains("987654321"))
    }

    @Test
    fun `404 conclusion suffixe suppose`() {
        val text = BatteryPrograms.resultText(
            BatteryProgramsAttempt(404, null, null),
        )
        assertTrue(text.contains("suffixe {sn} supposé"))
        assertEquals(
            "/api/v2/getBatteryCalendar/{sn}",
            BatteryPrograms.PATH_TEMPLATE,
        )
    }
}
