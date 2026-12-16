package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.RoofGroundSplitMode
import fr.sos82.isycloudbuddy.domain.WallCustomization
import fr.sos82.isycloudbuddy.domain.heroPvDisplay
import fr.sos82.isycloudbuddy.domain.heroVillaVariant
import fr.sos82.isycloudbuddy.domain.HeroVilla
import fr.sos82.isycloudbuddy.domain.splitRoofGroundProrata
import fr.sos82.isycloudbuddy.domain.guideParagraphs
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.61 : testeur bloqué à l'ajout Deye local, erreur Modbus 5
 * sur le seul profil essayé, source enregistrée illisible.
 */
class V0361Test {
    @Test
    fun ordreEssaiProfilChoisiDabord() {
        assertEquals(
            listOf("deye_micro", "astro-energy_micro", "tsun_tsol-ms"),
            SolarmanLocalProtocol.probeOrder("deye_micro"),
        )
        assertEquals(
            listOf("tsun_tsol-ms", "deye_micro", "astro-energy_micro"),
            SolarmanLocalProtocol.probeOrder("tsun_tsol-ms"),
        )
        assertEquals(
            "deye_micro",
            SolarmanLocalProtocol.probeOrder(null).first(),
        )
        assertEquals(
            "deye_micro",
            SolarmanLocalProtocol.probeOrder("inconnu").first(),
        )
    }

    @Test
    fun erreur5NestPasUnVerdictProfil() {
        val meaning = SolarmanLocalProtocol.modbusErrorMeaning(5)
        assertTrue(meaning.contains("occupé"))
        assertTrue(meaning.contains("réessayez"))
        assertTrue(
            SolarmanLocalProtocol.modbusErrorMeaning(2)
                .contains("profil"),
        )
    }

    @Test
    fun diagnosticSansIpNiSerie() {
        val attempts = listOf(
            SolarmanLocalProtocol.ProfileAttempt(
                profile = "deye_micro", ok = false,
                detail = "erreur Modbus 5",
                function = 3, register = 0x0000, modbusCode = 5,
            ),
            SolarmanLocalProtocol.ProfileAttempt(
                profile = "astro-energy_micro", ok = false,
                detail = "erreur Modbus 2",
                function = 4, register = 0x0000, modbusCode = 2,
            ),
        )
        val text = SolarmanLocalProtocol.diagnosticText(
            declaredModel = "SUN-M80G3", attempts = attempts,
        )
        assertTrue(text.contains("SUN-M80G3"))
        assertTrue(text.contains("0x0000"))
        assertTrue(text.contains("code Modbus 5"))
        assertTrue(text.contains("modèle exact"))
        assertFalse(text.contains("192.168"))
        val guidance = SolarmanLocalProtocol.failureGuidance(attempts)
        assertTrue(guidance.contains("pas enregistrée"))
        assertTrue(guidance.contains("Deye micro"))
    }

    @Test
    fun guideParagraphesAeres() {
        val bloc = "Première phrase. Deuxième phrase. " +
            "Troisième phrase. Quatrième phrase. Cinquième."
        assertEquals(3, guideParagraphs(bloc).size)
        val etapes = "1. Un.\n\n2. Deux.\n\n3. Trois."
        assertEquals(3, guideParagraphs(etapes).size)
        assertEquals(1, guideParagraphs("Court.").size)
    }

    @Test
    fun muralPersonnalisationApercu() {
        val custom = WallCustomization(
            showForecast = false, showClock = false,
        )
        val lines = custom.previewLines().joinToString(" ")
        assertTrue(lines.contains("Prévision solaire : masquée"))
        assertTrue(lines.contains("Heure et date : masquée"))
        assertTrue(lines.contains("Tarif en cours : affichée"))
        assertTrue(WallCustomization().showForecast)
    }

    @Test
    fun partageSimpleProrataRecoupable() {
        // 1 900 W, toit 4 kWc, sol 2 kWc : 1 266,7 + 633,3 = 1 900.
        val split = splitRoofGroundProrata(1900.0, 4.0, 2.0)!!
        assertEquals(1266.666, split.first, 0.01)
        assertEquals(633.333, split.second, 0.01)
        assertEquals(1900.0, split.first + split.second, 0.001)
        assertEquals(null, splitRoofGroundProrata(1900.0, 0.0, 0.0))
        val settings = ForecastSettings(
            fieldsConfigured = true,
            roofField = PanelFieldConfig(present = true, peakKwp = 4.0),
            groundField = PanelFieldConfig(present = true, peakKwp = 2.0),
            splitMode = RoofGroundSplitMode.SIMPLE_PRORATA,
        )
        val display = heroPvDisplay(
            settings, listOf("Pergola" to 1900.0), 1900.0, null,
        )
        assertTrue(display.estimated)
        assertEquals("Toit (estimé)", display.detailPlacements[0].first)
        assertEquals(
            1900.0, display.detailPlacements.sumOf { it.second }, 0.001,
        )
        // Pergola : pas de variante graphique, image toit+sol déclarés.
        assertEquals(
            HeroVilla.ROOF_AND_GROUND,
            heroVillaVariant(settings, hasCustomPhoto = false),
        )
        // Défaut = par appareil, comportement actuel.
        assertEquals(
            RoofGroundSplitMode.PER_DEVICE, ForecastSettings().splitMode,
        )
    }
}
