package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.WallCustomization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.64-dev : mode mural épuré / rendu sobre.
 * Préréglage Épuré = maison, pastilles, heure, gros chiffres ;
 * ni prévision, ni tarif. Défauts inchangés pour les choix
 * existants (rendu sobre éteint tant qu'il n'est pas activé).
 */
class V0364Test {

    @Test
    fun prereglageEpure() {
        val e = WallCustomization.EPURE
        // v0.3.68-dev : prévision/tarif masqués à l'écran en
        // sobre, mais réglages conservés pour le mural normal.
        assertFalse(e.effectiveShowForecast)
        assertFalse(e.effectiveShowTariff)
        assertTrue(e.showClock)
        assertTrue(e.showChips)
        assertTrue(e.showDetail)
        assertTrue(e.sober)
        assertTrue(e.isEpure)
    }

    @Test
    fun defautsConserves() {
        val d = WallCustomization()
        assertTrue(d.showForecast)
        assertTrue(d.showTariff)
        assertFalse(d.sober)
        assertFalse(d.isEpure)
    }

    @Test
    fun choixFinsParDessusLeSobre() {
        // L'interrupteur sobre n'écrase pas les choix fins :
        // couper les pastilles reste possible par-dessus.
        val c = WallCustomization.EPURE.copy(showChips = false)
        assertTrue(c.sober)
        assertFalse(c.showChips)
        assertFalse(c.isEpure)
        assertEquals(7, c.previewLines().size)
        assertTrue(c.previewLines().last().contains("Rendu sobre"))
    }
}
