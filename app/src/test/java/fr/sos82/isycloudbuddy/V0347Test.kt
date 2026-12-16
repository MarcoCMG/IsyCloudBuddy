package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** v0.3.47-dev : réseau cloud, pinces ct* font foi. */
class V0347Test {
    @Test
    fun champDirectZeroNECrasePlusLesPinces() {
        // Import 300 + export partiel : ct2 500, ct3 -200
        // = +300 W import ; puis -450 W export.
        val json = Json.parseToJsonElement(
            """{"code":200,"data":{"data":[
              {"time":"08:00","val":0,"grid_power":0,"extra":[
                {"pv":"pv1","dataVal":800.0},
                {"pv":"ct2","dataVal":500.0},
                {"pv":"ct3","dataVal":-200.0}]},
              {"time":"13:00","val":0,"grid_power":0,"extra":[
                {"pv":"pv1","dataVal":2000.0},
                {"pv":"ct2","dataVal":-450.0},
                {"pv":"ct3","dataVal":0.0}]}
            ],"key":"power","name":"Puissance","unit":"W"}}""",
        )
        val curve = IzyParser.parseLayoutCurve(
            json, LocalDate.of(2026, 12, 15),
            ZoneId.of("Europe/Paris"),
        )
        assertEquals(2, curve.points.size)
        assertEquals(300.0, curve.points[0].gridW!!, 0.001)
        assertEquals(-450.0, curve.points[1].gridW!!, 0.001)
        assertEquals(800.0, curve.points[0].pvW!!, 0.001)
        assertEquals(-450.0, curve.channelStats["ct2"]!!.first, 0.001)
        assertEquals(500.0, curve.channelStats["ct2"]!!.second, 0.001)
    }
}
