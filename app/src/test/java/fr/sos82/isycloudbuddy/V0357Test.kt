package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DEFAULT_HERO_PINS
import fr.sos82.isycloudbuddy.domain.HeroChipStyle
import fr.sos82.isycloudbuddy.domain.HeroCustomization
import fr.sos82.isycloudbuddy.domain.HeroPin
import fr.sos82.isycloudbuddy.domain.HeroPinPos
import fr.sos82.isycloudbuddy.domain.decodeHeroPins
import fr.sos82.isycloudbuddy.domain.encodeHeroPins
import fr.sos82.isycloudbuddy.domain.heroChipBackgroundAlpha
import fr.sos82.isycloudbuddy.domain.heroChipBorderAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.57-dev : opacité des pastilles réglable (62 % nouveau,
 * 85 % ancien) et placement des équipements aussi sur la
 * villa par défaut, sans photo.
 */
class V0357Test {

    @Test
    fun opaciteReperesNouveauEtAncien() {
        assertEquals(62, HeroChipStyle.OPACITY_DEFAULT_PERCENT)
        assertEquals(85, HeroChipStyle.OPACITY_LEGACY_PERCENT)
        assertEquals(0.62f, heroChipBackgroundAlpha(62), 0.001f)
        assertEquals(0.85f, heroChipBackgroundAlpha(85), 0.001f)
        // Bordure : 0,45 au nouveau réglage, ~0,62 à l'ancien.
        assertEquals(0.45f, heroChipBorderAlpha(62), 0.001f)
        assertEquals(0.62f, heroChipBorderAlpha(85), 0.01f)
    }

    @Test
    fun opaciteBorneeLisible() {
        assertEquals(0.45f, heroChipBackgroundAlpha(0), 0.001f)
        assertEquals(0.45f, heroChipBackgroundAlpha(44), 0.001f)
        assertEquals(0.95f, heroChipBackgroundAlpha(100), 0.001f)
        assertTrue(heroChipBorderAlpha(45) >= 0.30f)
        assertTrue(heroChipBorderAlpha(95) <= 0.65f)
        // Défaut de personnalisation = nouveau réglage léger.
        assertEquals(62, HeroCustomization().chipOpacityPercent)
    }

    @Test
    fun placementSurVillaParDefautSansPhoto() {
        // Sans photo ni placement : scène historique.
        val defaut = HeroCustomization()
        assertFalse(defaut.hasPhoto)
        assertFalse(defaut.isCustom)
        // Épingles déplacées sur l'illustration : scène
        // personnalisée, positions appliquées, toujours sans
        // photo.
        val deplace = defaut.copy(
            positions = DEFAULT_HERO_PINS +
                (HeroPin.BATTERY to HeroPinPos(0.70f, 0.40f)),
            positionsEdited = true,
        )
        assertFalse(deplace.hasPhoto)
        assertTrue(deplace.isCustom)
        assertEquals(0.70f, deplace.pos(HeroPin.BATTERY).x, 0.001f)
        assertEquals(0.40f, deplace.pos(HeroPin.BATTERY).y, 0.001f)
        // Aller-retour persistant des positions.
        val relu = decodeHeroPins(encodeHeroPins(deplace.positions))
        assertEquals(0.70f, relu.getValue(HeroPin.BATTERY).x, 0.001f)
        // Réinitialisation : retour aux positions par défaut.
        val reset = deplace.copy(
            positions = DEFAULT_HERO_PINS,
            positionsEdited = false,
        )
        assertFalse(reset.isCustom)
        assertEquals(
            DEFAULT_HERO_PINS.getValue(HeroPin.BATTERY),
            reset.pos(HeroPin.BATTERY),
        )
    }
}
