package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.clampSelectedDate
import fr.sos82.isycloudbuddy.domain.earliestHistoryDate
import fr.sos82.isycloudbuddy.domain.pastDayEnergies
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Navigation dates antérieures (v0.3.11), chiffres recoupés. */
class DayHistoryTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    private fun ms(dateTime: String): Long =
        LocalDateTime.parse(dateTime).atZone(zone).toInstant()
            .toEpochMilli()

    @Test
    fun `bornes de navigation`() {
        val today = LocalDate.of(2026, 12, 13)
        val earliest = LocalDate.of(2026, 12, 12)
        // Futur ramené à aujourd'hui.
        assertEquals(
            today,
            clampSelectedDate(today.plusDays(3), earliest, today),
        )
        // Avant le premier relevé : ramené au premier jour connu
        // quand une borne est fournie…
        assertEquals(
            earliest,
            clampSelectedDate(
                LocalDate.of(2026, 12, 1), earliest, today,
            ),
        )
        // …mais sans borne, le passé reste navigable : un Shelly
        // peut connaître des jours antérieurs à l'installation,
        // l'écran affiche alors l'état vide honnête.
        assertEquals(
            LocalDate.of(2026, 12, 1),
            clampSelectedDate(
                LocalDate.of(2026, 12, 1), null, today,
            ),
        )
        assertEquals(
            today.minusDays(1),
            clampSelectedDate(today.minusDays(1), earliest, today),
        )
    }

    @Test
    fun `plus ancien jour avec donnees`() {
        val history = listOf(
            HistorySample(1L, ms("2026-12-12T08:00")),
            HistorySample(1L, ms("2026-12-13T08:00")),
        )
        val pv = listOf(
            PvSample("src", ms("2026-12-11T09:00"), 100.0),
        )
        assertEquals(
            LocalDate.of(2026, 12, 11),
            earliestHistoryDate(history, pv, zone),
        )
        assertNull(earliestHistoryDate(emptyList(), emptyList(), zone))
    }

    @Test
    fun `jour passe calcule depuis les releves`() {
        // 10 h 00 → 10 h 20, puissances constantes :
        // PV 2 000 W, maison 1 500 W, import 1 000 W,
        // charge batterie 500 W, borne 0.
        // Durée 1/3 h : production 0,667 kWh, maison 0,5 kWh,
        // import 0,333 kWh, charge 0,167 kWh. Recoupé à la main.
        fun sample(at: String) = HistorySample(
            stationId = 1L, atMs = ms(at),
            pvPowerW = 2000.0, consumptionW = 1500.0,
            gridPowerW = 1000.0, batteryPowerW = 500.0,
            evPowerW = 0.0, batterySocPercent = 50.0,
        )
        val history = listOf(
            sample("2026-12-10T10:00"),
            sample("2026-12-10T10:10"),
            sample("2026-12-10T10:20"),
            // Autre centrale, même jour : ignorée.
            sample("2026-12-10T10:05").copy(stationId = 2L),
            // Jour suivant : ignoré.
            sample("2026-12-11T10:00"),
        )
        val past = pastDayEnergies(
            history, 1L, LocalDate.of(2026, 12, 10),
            TariffSettings(contract = ContractType.BASE),
            zone, emptyMap(),
        )
        assertTrue(past.hasData)
        assertEquals(3, past.sampleCount)
        assertEquals(2.0 / 3.0, past.productionKwh!!, 1e-9)
        assertEquals(0.5, past.consumptionKwh!!, 1e-9)
        assertEquals(1.0 / 3.0, past.gridImportKwh!!, 1e-9)
        assertEquals(0.0, past.gridExportKwh!!, 1e-9)
        assertEquals(1.0 / 6.0, past.batteryChargeKwh!!, 1e-9)
        assertEquals(0.0, past.batteryDischargeKwh!!, 1e-9)
        // Couverture : 20 minutes intégrées sur 24 h.
        assertEquals(20.0 / 1440.0, past.coverage, 1e-9)
    }

    @Test
    fun `jour sans donnees etat vide honnete`() {
        // Avant l'installation : rien, et surtout pas le jour
        // courant présenté comme passé.
        val past = pastDayEnergies(
            emptyList(), 1L, LocalDate.of(2026, 12, 1),
            TariffSettings(), zone, emptyMap(),
        )
        assertFalse(past.hasData)
        assertEquals(0, past.sampleCount)
        assertNull(past.productionKwh)
        assertNull(past.gridImportKwh)
        assertNull(past.breakdown)
    }
}
