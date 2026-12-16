package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryProgramWrite
import fr.sos82.isycloudbuddy.domain.BatteryProgramWriteTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.42 : boutons suffixe index/nom update/select
 * à l'identique (10 boutons), corps exacts, aucun
 * numéro de série affiché dans les textes.
 */
class V0342Test {

    private val fixture = Json.parseToJsonElement(
        """
        {"code":200,"data":{"selected":2,"programs":[
          {"name":"Hc","timePhases":[
            {"start":"22:00","end":"06:00",
             "function":"charging","power":2000}]},
          {"name":"Test","timePhases":[
            {"start":"03:00","end":"05:00",
             "function":"discharging","power":200},
            {"start":"06:00","end":"23:30",
             "function":"standby"}]}
        ]}}
        """.trimIndent(),
    )
    private val serial = "SERIE-TEST-123"

    @Test
    fun `dix boutons suffixe index ou nom`() {
        val entries = BatteryProgramWriteTest.entries
        assertEquals(10, entries.size)
        assertEquals(
            10, entries.map { it.label }.distinct().size,
        )
        entries.forEach { test ->
            assertEquals("POST", test.method)
            assertTrue(
                test.pathTemplate.contains("{index}") ||
                    test.pathTemplate.contains("{name}"),
            )
        }
        // Refusés 0.3.40/0.3.41 absents : sans suffixe,
        // suffixe {sn} seul, station, PUT.
        assertFalse(entries.any {
            it.pathTemplate.endsWith("BatteryProgram") ||
                it.pathTemplate.endsWith("{sn}") ||
                it.pathTemplate.contains("{stationId}")
        })
    }

    @Test
    fun `corps update et select exacts`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        fun body(test: BatteryProgramWriteTest) =
            BatteryProgramWrite.body(test, list, serial)!!
                .toString()
        val prog = """{"name":"Test","timePhases":""" +
            """[{"start":"03:00","end":"05:00",""" +
            """"function":"discharging","power":200},""" +
            """{"start":"06:00","end":"23:30",""" +
            """"function":"standby"}]}"""
        listOf(
            BatteryProgramWriteTest.UPDATE_INDEX,
            BatteryProgramWriteTest.UPDATE_SN_INDEX,
            BatteryProgramWriteTest.UPDATE_INDEX_SN,
            BatteryProgramWriteTest.UPDATE_NAME,
            BatteryProgramWriteTest.UPDATE_SN_NAME,
        ).forEach { assertEquals(prog, body(it)) }
        assertEquals(
            """{"serialNumber":"$serial",""" +
                prog.drop(1),
            body(
                BatteryProgramWriteTest
                    .UPDATE_INDEX_SERIAL_BODY,
            ),
        )
        assertEquals(
            "{}",
            body(BatteryProgramWriteTest.SELECT_INDEX_EMPTY),
        )
        assertEquals(
            "{}",
            body(
                BatteryProgramWriteTest
                    .SELECT_SN_INDEX_EMPTY,
            ),
        )
        assertEquals(
            """{"selected":2}""",
            body(BatteryProgramWriteTest.SELECT_INDEX_BODY),
        )
        assertEquals(
            """{"selected":2}""",
            body(
                BatteryProgramWriteTest
                    .SELECT_SN_INDEX_BODY,
            ),
        )
    }

    @Test
    fun `sans serie V6 aucun envoi`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        assertNull(
            BatteryProgramWrite.body(
                BatteryProgramWriteTest
                    .UPDATE_INDEX_SERIAL_BODY,
                list,
            ),
        )
    }

    @Test
    fun `confirmations sans serie ni placeholder`() {
        BatteryProgramWriteTest.entries.forEach { test ->
            val summary = BatteryProgramWrite
                .confirmationSummary(test)
            assertTrue(summary.contains("POST"))
            assertTrue(summary.contains("à l'identique"))
            assertFalse(summary.contains("{sn}"))
            assertFalse(summary.contains("{index}"))
            assertFalse(summary.contains("{name}"))
            assertFalse(summary.contains(serial))
        }
    }
}
