package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.GLASS_BG_TOP_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_FLOATING_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_FLOATING_BAR_RGB
import fr.sos82.isycloudbuddy.domain.SettingsSection
import fr.sos82.isycloudbuddy.domain.compositeOver
import fr.sos82.isycloudbuddy.domain.contrastRatio
import fr.sos82.isycloudbuddy.domain.resolveGlassStyle
import fr.sos82.isycloudbuddy.domain.searchSettingsSections
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.75-dev : style verre partout + barre du bas
 * flottante, deux options éteintes par défaut, migration
 * de l'ancien interrupteur essai Bilan, contraste vérifié.
 */
class V0375Test {

    @Test
    fun optionsEteintesParDefaut() {
        val settings = SecureStore.UserSettings()
        assertFalse(settings.glassStyle)
        assertFalse(settings.floatingBar)
    }

    @Test
    fun migrationAncienInterrupteurBilan() {
        // Ancien choix essai Bilan repris tel quel.
        assertTrue(resolveGlassStyle(null, true))
        assertFalse(resolveGlassStyle(null, false))
        // Nouvelle clé présente : elle gagne.
        assertFalse(resolveGlassStyle(false, true))
        assertTrue(resolveGlassStyle(true, false))
        // Rien de réglé : éteint, rendu actuel inchangé.
        assertFalse(resolveGlassStyle(null, null))
    }

    @Test
    fun contrasteBarreFlottante() {
        // Pire cas : barre translucide au-dessus du haut du
        // fond verre, le point le plus clair.
        val bar = compositeOver(
            GLASS_FLOATING_BAR_RGB, GLASS_FLOATING_BAR_ALPHA,
            GLASS_BG_TOP_RGB,
        )
        // Libellé inactif 0x94A3B8, actif cyan 0x22D3EE.
        assertTrue(contrastRatio(0x94A3B8, bar) >= 4.5)
        assertTrue(contrastRatio(0x22D3EE, bar) >= 4.5)
        // Même au-dessus d'un contenu blanc pur deviné.
        val overWhite = compositeOver(
            GLASS_FLOATING_BAR_RGB, GLASS_FLOATING_BAR_ALPHA,
            0xFFFFFF,
        )
        assertTrue(contrastRatio(0xF1F5F9, overWhite) >= 4.5)
    }

    @Test
    fun contrasteCarteVerreTousEcrans() {
        val card = compositeOver(
            GLASS_CARD_RGB, GLASS_CARD_TOP_ALPHA,
            GLASS_BG_TOP_RGB,
        )
        assertTrue(contrastRatio(0x94A3B8, card) >= 4.5)
        assertTrue(contrastRatio(0xF1F5F9, card) >= 7.0)
        assertTrue(contrastRatio(0x22D3EE, card) >= 4.5)
    }

    @Test
    fun rechercheReglagesTrouveLesOptions() {
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("style verre"),
        )
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("barre flottante"),
        )
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("glass"),
        )
    }
}
