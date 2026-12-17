package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.GLASS_BG_TOP_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_BOTTOM_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_GLOW_RGB
import fr.sos82.isycloudbuddy.domain.HERO_FLOW_THRESHOLD_W
import fr.sos82.isycloudbuddy.domain.SOS_SWITCH_SOLAR_TRACK_RGB
import fr.sos82.isycloudbuddy.domain.SOS_SWITCH_THUMB_RGB
import fr.sos82.isycloudbuddy.domain.SOS_SWITCH_TRACK_RGB
import fr.sos82.isycloudbuddy.domain.TABULAR_NUMBERS_FEATURE
import fr.sos82.isycloudbuddy.domain.compositeOver
import fr.sos82.isycloudbuddy.domain.contrastRatio
import fr.sos82.isycloudbuddy.domain.heroFlowActive
import fr.sos82.isycloudbuddy.domain.heroFlowAnimationRunning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.82-dev : écarts audit design. Switches uniformisés
 * (Planificateur, Titan local, alerte Tempo alignés),
 * transition Hero en pause à ~0 W et sous animations
 * réduites, chiffres tabulaires, contraste jaune solaire
 * et vert batterie sur carte verre.
 */
class V0382Test {

    @Test
    fun switchesCouleursUniformes() {
        // Piste cyan SOS82, jaune solaire tarifaire, pouce
        // sombre : la paire unique de sosSwitchColors().
        assertEquals(0x22D3EE, SOS_SWITCH_TRACK_RGB)
        assertEquals(0xFBBF24, SOS_SWITCH_SOLAR_TRACK_RGB)
        assertEquals(0x0B0F14, SOS_SWITCH_THUMB_RGB)
        // Pouce sombre lisible sur piste allumée.
        assertTrue(
            contrastRatio(
                SOS_SWITCH_THUMB_RGB, SOS_SWITCH_TRACK_RGB,
            ) >= 4.5,
        )
        assertTrue(
            contrastRatio(
                SOS_SWITCH_THUMB_RGB,
                SOS_SWITCH_SOLAR_TRACK_RGB,
            ) >= 4.5,
        )
    }

    @Test
    fun fluxQuasiNulInactif() {
        assertEquals(5.0, HERO_FLOW_THRESHOLD_W, 0.0)
        assertFalse(heroFlowActive(null))
        assertFalse(heroFlowActive(0.0))
        assertFalse(heroFlowActive(5.0))
        assertFalse(heroFlowActive(-5.0))
        assertFalse(heroFlowActive(Double.NaN))
        assertTrue(heroFlowActive(5.1))
        assertTrue(heroFlowActive(-800.0))
    }

    @Test
    fun transitionHeroEnPauseAZeroW() {
        // Tous flux affichés quasi nuls ou absents : pause.
        assertFalse(
            heroFlowAnimationRunning(
                listOf(0.0, 3.0, -5.0, null), false,
            ),
        )
        assertFalse(
            heroFlowAnimationRunning(emptyList(), false),
        )
        // Un seul flux réel suffit à animer.
        assertTrue(
            heroFlowAnimationRunning(
                listOf(0.0, -27.0, null), false,
            ),
        )
    }

    @Test
    fun animationsReduitesFluxFixe() {
        // Échelle d'animation système à 0 : pas de
        // mouvement, même en pleine production.
        assertFalse(
            heroFlowAnimationRunning(
                listOf(2000.0, -500.0), true,
            ),
        )
    }

    @Test
    fun chiffresTabulaires() {
        assertEquals("tnum", TABULAR_NUMBERS_FEATURE)
    }

    @Test
    fun contrasteJauneEtVertSurCarteVerre() {
        // Jaune solaire 0xFBBF24 et vert batterie 0x34D399
        // sur carte verre, pire cas : fond le plus clair,
        // carte au plus translucide (haut et bas), et halo.
        val fonds = listOf(
            compositeOver(
                GLASS_CARD_RGB, GLASS_CARD_TOP_ALPHA,
                GLASS_BG_TOP_RGB,
            ),
            compositeOver(
                GLASS_CARD_RGB, GLASS_CARD_BOTTOM_ALPHA,
                GLASS_BG_TOP_RGB,
            ),
            compositeOver(
                GLASS_CARD_RGB, GLASS_CARD_BOTTOM_ALPHA,
                GLASS_GLOW_RGB,
            ),
        )
        fonds.forEach { card ->
            assertTrue(contrastRatio(0xFBBF24, card) >= 4.5)
            assertTrue(contrastRatio(0x34D399, card) >= 4.5)
        }
    }
}
