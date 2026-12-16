package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastHour
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.PanelFieldId
import fr.sos82.isycloudbuddy.domain.forecastFieldDays
import fr.sos82.isycloudbuddy.domain.forecastTotalDays
import fr.sos82.isycloudbuddy.domain.forecastDays
import fr.sos82.isycloudbuddy.domain.forecastPowerW
import fr.sos82.isycloudbuddy.domain.parseDecimalInput
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    @Test
    fun `conversion irradiance en puissance`() {
        // 800 W/m², 6 kWc, pertes 14 % : 0,8 × 6 000 × 0,86 = 4 128 W.
        assertEquals(4128.0, forecastPowerW(800.0, 6.0, 14.0), 1e-9)
        // Plafond à la puissance crête.
        assertEquals(6000.0, forecastPowerW(1500.0, 6.0, 0.0), 1e-9)
        assertEquals(0.0, forecastPowerW(0.0, 6.0, 14.0), 1e-9)
    }

    @Test
    fun `energie du jour integree`() {
        // 3 heures à 500, 800, 500 W/m², 6 kWc, pertes 14 % :
        // puissances 2 580 + 4 128 + 2 580 W → 9,288 kWh, pic 4 128 W.
        val date = LocalDate.of(2026, 12, 12)
        fun hour(h: Int, gti: Double) = ForecastHour(
            startMs = date.atTime(h, 0).atZone(zone).toInstant().toEpochMilli(),
            tiltedIrradianceWm2 = gti,
        )
        val data = ForecastData(
            hours = listOf(hour(11, 500.0), hour(12, 800.0), hour(13, 500.0)),
        )
        val days = forecastDays(
            data,
            ForecastSettings(peakKwp = 6.0, lossesPercent = 14.0),
            zone,
        )
        assertEquals(1, days.size)
        assertEquals(9.288, days[0].energyKwh, 1e-9)
        assertEquals(4128.0, days[0].peakPowerW, 1e-9)
        assertEquals(4128.0, days[0].hourlyPowerW[12]!!, 1e-9)
    }

    @Test
    fun `saisie decimale virgule point et bornes`() {
        assertEquals(9.6, parseDecimalInput("9,6", 0.1, 100.0)!!, 1e-9)
        assertEquals(9.6, parseDecimalInput("9.6", 0.1, 100.0)!!, 1e-9)
        assertEquals(9.0, parseDecimalInput(" 9 ", 0.1, 100.0)!!, 1e-9)
        assertNull(parseDecimalInput("", 0.1, 100.0))
        assertNull(parseDecimalInput("abc", 0.1, 100.0))
        assertNull(parseDecimalInput("9,6,5", 0.1, 100.0))
        assertNull(parseDecimalInput("0", 0.1, 100.0))
        assertNull(parseDecimalInput("250", 0.1, 100.0))
    }

    @Test
    fun `kwc effectif defaut station puis saisie manuelle`() {
        // Sans saisie : capacité déclarée station 9 600 W → 9,6 kWc.
        assertEquals(9.6, ForecastSettings().effectivePeakKwp(9600.0), 1e-9)
        // Saisie manuelle prioritaire sur la station.
        val manual = ForecastSettings(peakKwp = 7.2, peakKwpManual = true)
        assertEquals(7.2, manual.effectivePeakKwp(9600.0), 1e-9)
        // Station sans capacité déclarée : valeur stockée.
        assertEquals(6.0, ForecastSettings().effectivePeakKwp(null), 1e-9)
        assertEquals(6.0, ForecastSettings().effectivePeakKwp(0.0), 1e-9)
    }

    @Test
    fun `azimut Open-Meteo`() {
        // Sud boussole 180 → 0 ; sud-ouest 225 → +45 ; sud-est 135 → −45.
        assertEquals(0.0, ForecastSettings(orientationDeg = 180.0).openMeteoAzimuth, 1e-9)
        assertEquals(45.0, ForecastSettings(orientationDeg = 225.0).openMeteoAzimuth, 1e-9)
        assertEquals(-45.0, ForecastSettings(orientationDeg = 135.0).openMeteoAzimuth, 1e-9)
    }

    @Test
    fun `prevision par champ somme toit plus sol`() {
        // Toit 4 kWc sud, sol 2 kWc sud-ouest, pertes 14 %.
        // À 12 h : toit 800 W/m² → 0,8×4000×0,86 = 2 752 W ;
        // sol 600 W/m² → 0,6×2000×0,86 = 1 032 W ; total 3 784 W.
        // À 11 h : toit 500 → 1 720 W ; sol 300 → 516 W ; total 2 236 W.
        // Énergie : toit 4,472 kWh, sol 1,548 kWh, total 6,020 kWh.
        val date = LocalDate.of(2026, 12, 12)
        fun hour(h: Int, gti: Double) = ForecastHour(
            startMs = date.atTime(h, 0).atZone(zone).toInstant().toEpochMilli(),
            tiltedIrradianceWm2 = gti,
        )
        val data = ForecastData(
            fieldHours = mapOf(
                PanelFieldId.ROOF.name to listOf(hour(11, 500.0), hour(12, 800.0)),
                PanelFieldId.GROUND.name to listOf(hour(11, 300.0), hour(12, 600.0)),
            ),
        )
        val settings = ForecastSettings(
            enabled = true, latitude = 43.0, longitude = 5.0,
            lossesPercent = 14.0,
            fieldsConfigured = true,
            roofField = PanelFieldConfig(true, 4.0, 30.0, 180.0),
            groundField = PanelFieldConfig(true, 2.0, 25.0, 225.0),
        )
        val byField = forecastFieldDays(data, settings, 6000.0, zone)
        assertEquals(4.472, byField[PanelFieldId.ROOF]!![0].energyKwh, 1e-9)
        assertEquals(1.548, byField[PanelFieldId.GROUND]!![0].energyKwh, 1e-9)
        val total = forecastTotalDays(data, settings, 6000.0, zone)
        assertEquals(1, total.size)
        assertEquals(6.020, total[0].energyKwh, 1e-9)
        assertEquals(3784.0, total[0].peakPowerW, 1e-9)
        assertEquals(2236.0, total[0].hourlyPowerW[11]!!, 1e-9)
        assertEquals(6.0, settings.configuredTotalKwp(), 1e-9)
    }

    @Test
    fun `champ absent exclu et migration sans perte`() {
        // Toit seul déclaré : le sol absent ne produit rien.
        val settings = ForecastSettings(
            enabled = true, latitude = 43.0, longitude = 5.0,
            fieldsConfigured = true,
            roofField = PanelFieldConfig(true, 6.0, 30.0, 180.0),
            groundField = PanelFieldConfig(false, 2.0, 25.0, 180.0),
        )
        val active = settings.effectiveFields(8000.0)
        assertEquals(1, active.size)
        assertEquals(PanelFieldId.ROOF, active[0].first)
        assertEquals(6.0, settings.configuredTotalKwp(), 1e-9)

        // Migration : l'ancien réglage unique devient le champ toit,
        // le sol mesuré est proposé présent à 0 kWc (répartition à saisir).
        val legacy = ForecastSettings(
            peakKwp = 9.6, peakKwpManual = true,
            tiltDeg = 35.0, orientationDeg = 200.0,
        )
        val draft = legacy.migratedDraft(9600.0, groundMeasured = true)
        assertFalse(draft.fieldsConfigured)
        assertEquals(9.6, draft.roofField.peakKwp, 1e-9)
        assertEquals(35.0, draft.roofField.tiltDeg, 1e-9)
        assertEquals(200.0, draft.roofField.orientationDeg, 1e-9)
        assertTrue(draft.groundField.present)
        assertEquals(0.0, draft.groundField.peakKwp, 1e-9)
        // Sans setup enregistré, le calcul garde l'ancien modèle unique.
        val effective = legacy.effectiveFields(9600.0)
        assertEquals(1, effective.size)
        assertEquals(9.6, effective[0].second.peakKwp, 1e-9)
    }
}
