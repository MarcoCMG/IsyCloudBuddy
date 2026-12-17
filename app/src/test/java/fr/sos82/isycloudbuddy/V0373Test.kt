package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.GLASS_BG_TOP_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.SettingsSection
import fr.sos82.isycloudbuddy.domain.compositeOver
import fr.sos82.isycloudbuddy.domain.contrastRatio
import fr.sos82.isycloudbuddy.domain.previousPeriodAnchor
import fr.sos82.isycloudbuddy.domain.searchSettingsSections
import fr.sos82.isycloudbuddy.domain.variationLabel
import fr.sos82.isycloudbuddy.domain.variationPercent
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.73-dev : essai design verre sur le seul Bilan, en
 * option éteinte par défaut. Pastilles de variation
 * uniquement sur comparable réelle, contraste vérifié.
 */
class V0373Test {

    @Test
    fun optionEteinteParDefaut() {
        assertFalse(SecureStore.UserSettings().glassStyle)
    }

    @Test
    fun variationArithmetique() {
        // 3,60 kWh contre 7,70 la veille : -53,246... %
        assertEquals(
            -53.2467, variationPercent(3.60, 7.70)!!, 0.001,
        )
        assertEquals(
            "−53,2 %", variationLabel(variationPercent(3.60, 7.70)!!),
        )
        assertEquals(0.0, variationPercent(5.0, 5.0)!!, 0.0)
        assertEquals("+25,0 %", variationLabel(25.0))
    }

    @Test
    fun variationJamaisInventee() {
        assertNull(variationPercent(null, 5.0))
        assertNull(variationPercent(5.0, null))
        assertNull(variationPercent(5.0, 0.0))
        assertNull(variationPercent(5.0, -1.0))
        assertNull(variationPercent(Double.NaN, 5.0))
    }

    @Test
    fun periodePrecedenteComparable() {
        val day = LocalDate.of(2026, 12, 16)
        assertEquals(
            LocalDate.of(2026, 12, 15),
            previousPeriodAnchor(Period.DAY, day),
        )
        assertEquals(
            LocalDate.of(2026, 11, 1),
            previousPeriodAnchor(
                Period.MONTH, LocalDate.of(2026, 12, 1),
            ),
        )
        assertNull(previousPeriodAnchor(Period.TOTAL, day))
    }

    @Test
    fun contrasteTexteSurCarteVerre() {
        // Pire cas : haut du fond (plus clair) + carte verre
        // au plus translucide clair.
        val card = compositeOver(
            GLASS_CARD_RGB, GLASS_CARD_TOP_ALPHA,
            GLASS_BG_TOP_RGB,
        )
        // Texte secondaire 0x94A3B8 et principal 0xF1F5F9.
        assertTrue(contrastRatio(0x94A3B8, card) >= 4.5)
        assertTrue(contrastRatio(0xF1F5F9, card) >= 7.0)
        // Accent cyan 0x22D3EE lisible sur la carte.
        assertTrue(contrastRatio(0x22D3EE, card) >= 4.5)
    }

    @Test
    fun rechercheReglagesTrouveLOption() {
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("style verre"),
        )
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("glass"),
        )
    }
}
