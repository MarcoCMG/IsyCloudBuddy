package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.HeroChipStyle
import fr.sos82.isycloudbuddy.domain.heroChipDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.56-dev : pastilles Hero allégées. Simple = essentiel,
 * Expert = détail secondaire, aucune information supprimée.
 */
class V0356Test {

    @Test
    fun detailEssentielConserveEnSimple() {
        assertEquals(
            "toit 0 W · sol 0 W",
            heroChipDetail("toit 0 W · sol 0 W", expert = false, essential = true),
        )
        assertEquals(
            "part masquée incluse",
            heroChipDetail("part masquée incluse", expert = false, essential = true),
        )
    }

    @Test
    fun detailSecondaireExpertSeulement() {
        assertNull(
            heroChipDetail("compteur : Isypower", expert = false, essential = false),
        )
        assertEquals(
            "compteur : Isypower",
            heroChipDetail("compteur : Isypower", expert = true, essential = false),
        )
        assertNull(heroChipDetail(null, expert = true, essential = false))
    }

    @Test
    fun stylePlusLegerQueAvant() {
        // Avant : fond 0,85, bordure 0,60, hauteur 48 dp,
        // largeurs 0,46 / 0,56 du Hero.
        assertTrue(HeroChipStyle.BACKGROUND_ALPHA < 0.85f)
        assertTrue(HeroChipStyle.BORDER_ALPHA < 0.60f)
        assertTrue(HeroChipStyle.MIN_HEIGHT_DP < 48)
        assertTrue(HeroChipStyle.MAX_WIDTH_FRACTION < 0.46f)
        assertTrue(HeroChipStyle.PV_MAX_WIDTH_FRACTION < 0.56f)
        // Lisibilité : fond encore majoritairement opaque,
        // cible tactile au moins 44 dp.
        assertTrue(HeroChipStyle.BACKGROUND_ALPHA >= 0.55f)
        assertTrue(HeroChipStyle.MIN_HEIGHT_DP >= 44)
    }
}
