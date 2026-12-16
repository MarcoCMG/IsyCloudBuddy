package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.BOTTOM_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.SettingsSection
import fr.sos82.isycloudbuddy.domain.TOP_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.barAlpha
import fr.sos82.isycloudbuddy.domain.searchSettingsSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.72 : bandeaux translucides en option, éteinte par
 * défaut (bandeaux opaques, rien n'est imposé), haut et bas
 * ensemble quand elle est activée.
 */
class V0372Test {

    @Test
    fun optionEteinteParDefaut() {
        assertFalse(SecureStore.UserSettings().translucentBars)
    }

    @Test
    fun opaqueEteintTranslucideAllume() {
        // Éteint : alpha 1, bandeaux opaques haut et bas.
        assertEquals(1f, barAlpha(false, TOP_BAR_ALPHA), 0f)
        assertEquals(1f, barAlpha(false, BOTTOM_BAR_ALPHA), 0f)
        // Allumé : opacités translucides 0.3.71, inchangées.
        assertEquals(TOP_BAR_ALPHA, barAlpha(true, TOP_BAR_ALPHA), 0f)
        assertEquals(
            BOTTOM_BAR_ALPHA, barAlpha(true, BOTTOM_BAR_ALPHA), 0f,
        )
        assertTrue(TOP_BAR_ALPHA < 1f)
        assertTrue(BOTTOM_BAR_ALPHA < 1f)
    }

    @Test
    fun rechercheReglagesTrouveLOption() {
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("bandeaux translucides"),
        )
        assertTrue(
            SettingsSection.DISPLAY_WALL in
                searchSettingsSections("opaque"),
        )
    }
}
