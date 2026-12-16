package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CloudDayChart
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.cloudControlModeLabel
import fr.sos82.isycloudbuddy.domain.cloudFunctionAction
import fr.sos82.isycloudbuddy.domain.cloudFunctionLabel
import fr.sos82.isycloudbuddy.domain.cloudWeekdayLabel
import fr.sos82.isycloudbuddy.domain.hasActiveCloudProgram
import fr.sos82.isycloudbuddy.domain.parseCloudMinute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.33 : affichage lecture seule du programme cloud
 * (calendarV2) dans Planification. Valeurs du relevé réel
 * du 2026-12-15 : charge 22:00→06:00 à 1000 W, tous les
 * jours, ctr_mode=2. Aucun identifiant.
 */
class V0333Test {

    private val nightCharge = CalendarPeriod(
        start = "22:00", end = "06:00", function = "charging",
        powerW = 1000,
        weekday = listOf("0", "1", "2", "3", "4", "5", "6"),
    )

    @Test
    fun `traversee minuit 480 plus 960 egale 1440`() {
        val segments = CloudDayChart.segments(listOf(nightCharge))
        assertEquals(1440, segments.sumOf { it.durationMinutes })
        assertEquals(480, CloudDayChart.plannedMinutes(segments))
        // 00:00-06:00 charge, 06:00-22:00 auto, 22:00-24:00 charge.
        assertEquals(3, segments.size)
        assertEquals(0, segments[0].startMinute)
        assertEquals(360, segments[0].endMinute)
        assertEquals(nightCharge, segments[0].period)
        assertNull(segments[1].period)
        assertEquals(960, segments[1].durationMinutes)
        assertEquals(1320, segments[2].startMinute)
        assertEquals(1440, segments[2].endMinute)
        assertEquals(nightCharge, segments[2].period)
    }

    @Test
    fun `periode de jour et chevauchement derniere gagne`() {
        val morning = CalendarPeriod(
            start = "06:00", end = "07:00",
            function = "discharging", powerW = 200,
        )
        val segments = CloudDayChart.segments(
            listOf(nightCharge, morning),
        )
        assertEquals(1440, segments.sumOf { it.durationMinutes })
        assertEquals(540, CloudDayChart.plannedMinutes(segments))
        val at630 = segments.first {
            390 in it.startMinute until it.endMinute
        }
        assertEquals(morning, at630.period)
    }

    @Test
    fun `horaires illisibles ou nuls ignores sans inventer`() {
        val bad = listOf(
            CalendarPeriod(start = "25:00", end = "06:00"),
            CalendarPeriod(start = "22:00", end = null),
            CalendarPeriod(start = "06:00", end = "06:00"),
            CalendarPeriod(start = "abc", end = "06:00"),
        )
        val segments = CloudDayChart.segments(bad)
        assertEquals(1, segments.size)
        assertNull(segments[0].period)
        assertEquals(0, CloudDayChart.plannedMinutes(segments))
        assertEquals(1320, parseCloudMinute("22:00"))
        assertNull(parseCloudMinute("24:00"))
        assertNull(parseCloudMinute(null))
    }

    @Test
    fun `fonction inconnue affichee honnetement`() {
        assertEquals("Charge", cloudFunctionLabel("charging"))
        assertEquals("Décharge", cloudFunctionLabel("discharging"))
        assertEquals("Veille", cloudFunctionLabel("standby"))
        assertEquals(
            PlannerActionKind.CHARGE,
            cloudFunctionAction("charging"),
        )
        assertTrue(
            cloudFunctionLabel("boost_xyz").contains("boost_xyz"),
        )
        assertNull(cloudFunctionAction("boost_xyz"))
        assertEquals(
            "fonction non remontée", cloudFunctionLabel(null),
        )
    }

    @Test
    fun `jours tous les jours ou codes bruts prudents`() {
        assertEquals(
            "tous les jours",
            cloudWeekdayLabel(nightCharge.weekday),
        )
        assertTrue(
            cloudWeekdayLabel(listOf("1", "2", "3"))
                .contains("1, 2, 3"),
        )
        assertEquals(
            "jours non remontés", cloudWeekdayLabel(emptyList()),
        )
    }

    @Test
    fun `programme actif seulement si calendrier et periodes`() {
        assertTrue(
            BatteryCmd(
                controlMode = 2, calendarV2 = listOf(nightCharge),
            ).hasActiveCloudProgram(),
        )
        assertFalse(
            BatteryCmd(
                controlMode = 0, calendarV2 = listOf(nightCharge),
            ).hasActiveCloudProgram(),
        )
        assertFalse(
            BatteryCmd(controlMode = 2).hasActiveCloudProgram(),
        )
        assertFalse(BatteryCmd().hasActiveCloudProgram())
        assertEquals("Calendrier", cloudControlModeLabel(2))
        assertEquals("Intelligent", cloudControlModeLabel(0))
        assertEquals("Manuel", cloudControlModeLabel(1))
        assertTrue(cloudControlModeLabel(9).contains("9"))
        assertTrue(cloudControlModeLabel(null).contains("inconnu"))
    }
}
