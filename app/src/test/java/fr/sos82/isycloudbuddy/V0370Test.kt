package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.SettingsSection
import fr.sos82.isycloudbuddy.domain.controlsEnabled
import fr.sos82.isycloudbuddy.domain.searchSettingsSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.70-dev : contrôles actifs pendant la lecture, grisés
 * seulement pendant l'envoi ; Réglages en index 8 entrées
 * avec recherche tolérante aux accents.
 */
class V0370Test {

    @Test
    fun controlesActifsPendantLecture() {
        // Lecture en cours, aucun envoi : actifs.
        assertTrue(controlsEnabled(sending = false, refreshing = true))
        // Ni lecture ni envoi : actifs.
        assertTrue(controlsEnabled(sending = false, refreshing = false))
        // Envoi en cours : grisés, lecture ou non.
        assertFalse(controlsEnabled(sending = true, refreshing = false))
        assertFalse(controlsEnabled(sending = true, refreshing = true))
    }

    @Test
    fun indexHuitEntreesSansRecherche() {
        assertEquals(8, SettingsSection.entries.size)
        assertEquals(
            SettingsSection.entries,
            searchSettingsSections(""),
        )
        assertEquals(
            SettingsSection.entries,
            searchSettingsSections("   "),
        )
    }

    @Test
    fun rechercheMotsCles() {
        // Tempo : tarifs + alerte jour rouge (Notifications).
        assertEquals(
            listOf(
                SettingsSection.TARIFF,
                SettingsSection.NOTIFICATIONS,
            ),
            searchSettingsSections("tempo"),
        )
        assertEquals(
            listOf(SettingsSection.TARIFF),
            searchSettingsSections("abonnement"),
        )
        assertEquals(
            listOf(SettingsSection.DISPLAY_WALL),
            searchSettingsSections("mural"),
        )
        // Seuils SOC : désormais dans Notifications.
        assertEquals(
            listOf(SettingsSection.NOTIFICATIONS),
            searchSettingsSections("soc"),
        )
        assertEquals(
            listOf(SettingsSection.ACCOUNT_SOURCES),
            searchSettingsSections("shelly"),
        )
    }

    @Test
    fun rechercheAccentsEtPlusieursMots() {
        assertEquals(
            listOf(SettingsSection.FORECAST),
            searchSettingsSections("prévision"),
        )
        assertEquals(
            listOf(SettingsSection.TARIFF),
            searchSettingsSections("heures creuses"),
        )
        assertTrue(searchSettingsSections("introuvable").isEmpty())
    }
}
