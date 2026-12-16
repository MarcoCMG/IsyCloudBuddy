package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.heroPvDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.53-dev : panneaux au sol décochés retirés de l'Accueil
 * (retour testeur). Le réglage fait foi pour l'affichage même si
 * une production est mesurée ; total réel inchangé, part masquée
 * signalée. Contrôle : toit 1 000 + sol 600 + Pergola 300 =
 * 1 900 W ; sol décoché → détail visible 1 300 + masqué 600.
 */
class V0353Test {

    private val placements = listOf(
        "Toit" to 1000.0,
        "Sol" to 600.0,
        "Pergola" to 300.0,
    )

    private fun settings(roof: Boolean, ground: Boolean) =
        ForecastSettings(
            fieldsConfigured = true,
            roofField = PanelFieldConfig(present = roof, peakKwp = 3.0),
            groundField = PanelFieldConfig(present = ground, peakKwp = 2.0),
        )

    @Test
    fun solDecocheRetireMalgreProductionMesuree() {
        val d = heroPvDisplay(settings(true, false), placements, 1000.0, 600.0)
        assertTrue(d.showRoof)
        assertFalse(d.showGround)
        assertEquals(listOf("Toit", "Pergola"), d.detailPlacements.map { it.first })
        assertEquals(600.0, d.hiddenW, 0.0)
        assertTrue(d.hasHiddenPart)
        // Détail visible + part masquée = total réel 1 900 W.
        assertEquals(
            1900.0,
            d.detailPlacements.sumOf { it.second } + d.hiddenW, 0.0,
        )
    }

    @Test
    fun toitDecocheRetireAussi() {
        val d = heroPvDisplay(settings(false, true), placements, 1000.0, 600.0)
        assertFalse(d.showRoof)
        assertTrue(d.showGround)
        assertEquals(listOf("Sol", "Pergola"), d.detailPlacements.map { it.first })
        assertEquals(1000.0, d.hiddenW, 0.0)
    }

    @Test
    fun toutCocheRienMasque() {
        val d = heroPvDisplay(settings(true, true), placements, 1000.0, 600.0)
        assertTrue(d.showRoof)
        assertTrue(d.showGround)
        assertEquals(3, d.detailPlacements.size)
        assertEquals(0.0, d.hiddenW, 0.0)
        assertFalse(d.hasHiddenPart)
    }

    @Test
    fun nonConfigureComportementHistorique() {
        val d = heroPvDisplay(ForecastSettings(), placements, 1000.0, 600.0)
        assertTrue(d.showRoof)
        assertTrue(d.showGround)
        assertEquals(3, d.detailPlacements.size)
        assertEquals(0.0, d.hiddenW, 0.0)
    }

    @Test
    fun sansDetailPartMasqueeDepuisMesures() {
        val d = heroPvDisplay(settings(true, false), emptyList(), 1000.0, 600.0)
        assertFalse(d.showGround)
        assertTrue(d.detailPlacements.isEmpty())
        assertEquals(600.0, d.hiddenW, 0.0)
    }

    @Test
    fun solCocheSansMesurePasDeFlux() {
        val d = heroPvDisplay(settings(true, true), placements, 1000.0, null)
        assertFalse(d.showGround)
    }
}
