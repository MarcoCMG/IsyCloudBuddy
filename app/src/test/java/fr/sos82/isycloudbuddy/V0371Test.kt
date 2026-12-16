package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BOTTOM_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.TOP_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.compositeOver
import fr.sos82.isycloudbuddy.domain.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.71-dev : bandeaux haut et bas translucides. Le contenu
 * se devine dessous, mais les libellés et icônes gardent leur
 * contraste même au pire cas — contenu blanc pur derrière.
 */
class V0371Test {

    // Palette IsyColors, en 0xRRGGBB.
    private val background = 0x0B0F14
    private val surface = 0x151C24
    private val textPrimary = 0xF1F5F9
    private val textSecondary = 0x94A3B8
    private val accent = 0x22D3EE
    private val white = 0xFFFFFF

    @Test
    fun translucideMaisLisibleSurBlanc() {
        // Translucide : ni opaque, ni trop transparent.
        assertTrue(TOP_BAR_ALPHA in 0.80f..0.92f)
        assertTrue(BOTTOM_BAR_ALPHA in 0.80f..0.92f)

        val topOnWhite = compositeOver(
            background, TOP_BAR_ALPHA.toDouble(), white,
        )
        val bottomOnWhite = compositeOver(
            surface, BOTTOM_BAR_ALPHA.toDouble(), white,
        )
        // Texte secondaire (libellés non sélectionnés) : au
        // moins 4,5:1 même sur blanc pur.
        assertTrue(contrastRatio(textSecondary, topOnWhite) >= 4.5)
        assertTrue(contrastRatio(textSecondary, bottomOnWhite) >= 4.5)
        // Titre, version, icônes accent : nettement au-dessus.
        assertTrue(contrastRatio(textPrimary, topOnWhite) >= 7.0)
        assertTrue(contrastRatio(accent, topOnWhite) >= 4.5)
        assertTrue(contrastRatio(accent, bottomOnWhite) >= 4.5)
    }

    @Test
    fun compositeEtContrasteCoherents() {
        // Alpha 1 : la couleur du bandeau, inchangée.
        assertTrue(
            compositeOver(background, 1.0, white) == background,
        )
        // Alpha 0 : le fond, inchangé.
        assertTrue(compositeOver(background, 0.0, white) == white)
        // Noir sur blanc : 21:1.
        assertTrue(contrastRatio(0x000000, white) > 20.9)
        assertTrue(contrastRatio(0x000000, white) < 21.1)
    }
}
