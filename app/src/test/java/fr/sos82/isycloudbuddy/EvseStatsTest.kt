package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HcRange
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.evseControlModeLabel
import fr.sos82.isycloudbuddy.domain.evseStateLabel
import fr.sos82.isycloudbuddy.domain.integrateEvCharge
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Module Borne (v0.3.13) : état lu, coût de charge estimé
 * découpé aux frontières HC. Recoupements à la main :
 * 7 kW pendant 1 h en HC à 0,16 €/kWh = 7 kWh, 1,12 € ;
 * 21 h 30 → 22 h 30 à 7 kW, HC dès 22 h : 3,5 kWh HP à
 * 0,21 € + 3,5 kWh HC à 0,16 € = 0,735 + 0,56 = 1,295 €.
 */
class EvseStatsTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")
    private val hphc = TariffSettings(
        contract = ContractType.HPHC,
        hpPrice = 0.21,
        hcPrice = 0.16,
        hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
    )

    private fun ms(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
            .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `etat borne depuis les valeurs lues`() {
        assertEquals(
            "Charge en cours", evseStateLabel(true, 7000.0, 1),
        )
        assertEquals(
            "Démarrée, sans charge", evseStateLabel(true, 0.0, 1),
        )
        assertEquals("Arrêtée", evseStateLabel(false, 0.0, 1))
        assertEquals("Hors ligne", evseStateLabel(true, 7000.0, 0))
        assertEquals("État non remonté", evseStateLabel(null, null, null))
        assertEquals("Intelligent", evseControlModeLabel(0))
        assertEquals("Manuel", evseControlModeLabel(1))
        assertEquals("Hybride", evseControlModeLabel(2))
        assertEquals("—", evseControlModeLabel(null))
    }

    @Test
    fun `charge une heure en heures creuses`() {
        val day = LocalDate.of(2026, 12, 12)
        val points = listOf(
            ms(day, 22, 0) to 7000.0,
            ms(day, 22, 30) to 7000.0,
            ms(day, 23, 0) to 7000.0,
        )
        val result = integrateEvCharge(points, hphc, emptyMap(), zone)
        assertEquals(7.0, result.energyKwh, 0.001)
        assertEquals(1.12, result.costEur!!, 0.001)
        assertEquals(7.0, result.kwhByPost.getValue("HC"), 0.001)
        assertEquals(3_600_000L, result.coveredMs)
    }

    @Test
    fun `charge a cheval sur la frontiere HC`() {
        val day = LocalDate.of(2026, 12, 12)
        val points = listOf(
            ms(day, 21, 30) to 7000.0,
            ms(day, 22, 0) to 7000.0,
            ms(day, 22, 30) to 7000.0,
        )
        val result = integrateEvCharge(points, hphc, emptyMap(), zone)
        assertEquals(7.0, result.energyKwh, 0.001)
        assertEquals(3.5, result.kwhByPost.getValue("HP"), 0.001)
        assertEquals(3.5, result.kwhByPost.getValue("HC"), 0.001)
        assertEquals(1.295, result.costEur!!, 0.001)
    }

    @Test
    fun `double plage HC de jour prise en compte`() {
        val doubleHc = hphc.copy(
            hcRanges = listOf(
                HcRange(22 * 60, 6 * 60),
                HcRange(12 * 60, 14 * 60),
            ),
        )
        val day = LocalDate.of(2026, 12, 12)
        val points = listOf(
            ms(day, 12, 30) to 3600.0,
            ms(day, 13, 0) to 3600.0,
            ms(day, 13, 30) to 3600.0,
        )
        // 3,6 kW × 1 h en HC de midi : 3,6 kWh × 0,16 = 0,576 €.
        val result = integrateEvCharge(points, doubleHc, emptyMap(), zone)
        assertEquals(3.6, result.energyKwh, 0.001)
        assertEquals(0.576, result.costEur!!, 0.001)
        assertEquals(3.6, result.kwhByPost.getValue("HC"), 0.001)
    }

    @Test
    fun `trou de releve non integre`() {
        val day = LocalDate.of(2026, 12, 12)
        val points = listOf(
            ms(day, 22, 0) to 7000.0,
            ms(day, 22, 10) to 7000.0,
            // Trou de 2 h : non intégré, couverture réduite.
            ms(day, 0, 10).let { it + 24 * 3600_000L } to 7000.0,
        )
        val result = integrateEvCharge(points, hphc, emptyMap(), zone)
        // Seules les 10 premières minutes comptent :
        // 7 kW × 1/6 h = 1,1667 kWh.
        assertEquals(7.0 / 6.0, result.energyKwh, 0.001)
        assertEquals(600_000L, result.coveredMs)
    }

    @Test
    fun `aucun point aucun chiffre invente`() {
        val result = integrateEvCharge(emptyList(), hphc, emptyMap(), zone)
        assertEquals(0.0, result.energyKwh, 0.0)
        assertEquals(0L, result.coveredMs)
        val single = integrateEvCharge(
            listOf(0L to 7000.0), hphc, emptyMap(), zone,
        )
        assertEquals(0.0, single.energyKwh, 0.0)
        assertNull(
            integrateEvCharge(
                listOf(0L to 7000.0, 1_800_000L to 7000.0),
                hphc.copy(contract = ContractType.TEMPO),
                emptyMap(), zone,
            ).costEur,
        )
    }
}
