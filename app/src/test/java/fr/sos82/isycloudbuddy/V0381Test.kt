package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.BOTTOM_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_FLOATING_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_FLOATING_BAR_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_TOP_BAR_BOTTOM_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_TOP_BAR_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.TOP_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.barAlpha
import fr.sos82.isycloudbuddy.domain.compositeOver
import fr.sos82.isycloudbuddy.domain.contrastRatio
import fr.sos82.isycloudbuddy.domain.floatingBarAlpha
import fr.sos82.isycloudbuddy.domain.glassTopBarAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.81-dev : la barre du bas flottante suit
 * l'interrupteur « Bandeaux translucides » (avant :
 * translucide en permanence, interrupteur sans effet
 * dessus). Même alignement pour le bandeau du haut en
 * style verre. Éteint = opaque, allumé = translucide.
 */
class V0381Test {

    @Test
    fun defautsInchanges() {
        val settings = SecureStore.UserSettings()
        assertFalse(settings.translucentBars)
        assertFalse(settings.floatingBar)
        assertFalse(settings.glassStyle)
    }

    @Test
    fun barreFlottanteSuitLInterrupteur() {
        // Éteint : opaque, le contenu ne se devine plus.
        assertEquals(1f, floatingBarAlpha(false), 0f)
        // Allumé : translucidité verre d'origine.
        assertEquals(
            GLASS_FLOATING_BAR_ALPHA.toFloat(),
            floatingBarAlpha(true), 0f,
        )
        assertTrue(GLASS_FLOATING_BAR_ALPHA < 1.0)
    }

    @Test
    fun bandeauHautVerreSuitLInterrupteur() {
        assertEquals(
            1f,
            glassTopBarAlpha(false, GLASS_TOP_BAR_TOP_ALPHA), 0f,
        )
        assertEquals(
            1f,
            glassTopBarAlpha(false, GLASS_TOP_BAR_BOTTOM_ALPHA),
            0f,
        )
        assertEquals(
            GLASS_TOP_BAR_TOP_ALPHA,
            glassTopBarAlpha(true, GLASS_TOP_BAR_TOP_ALPHA), 0f,
        )
        assertEquals(
            GLASS_TOP_BAR_BOTTOM_ALPHA,
            glassTopBarAlpha(true, GLASS_TOP_BAR_BOTTOM_ALPHA),
            0f,
        )
    }

    @Test
    fun quatreCombinaisons() {
        // Flottante éteinte : barre du bas classique, déjà
        // pilotée par l'interrupteur.
        assertEquals(1f, barAlpha(false, BOTTOM_BAR_ALPHA), 0f)
        assertEquals(
            BOTTOM_BAR_ALPHA, barAlpha(true, BOTTOM_BAR_ALPHA), 0f,
        )
        // Flottante allumée : même règle depuis la 0.3.81.
        assertEquals(1f, floatingBarAlpha(false), 0f)
        assertTrue(floatingBarAlpha(true) < 1f)
        // Bandeau du haut sans verre : inchangé.
        assertEquals(1f, barAlpha(false, TOP_BAR_ALPHA), 0f)
        assertEquals(
            TOP_BAR_ALPHA, barAlpha(true, TOP_BAR_ALPHA), 0f,
        )
    }

    @Test
    fun contrasteBarreFlottanteOpaque() {
        // Opaque : même sur un contenu blanc pur derrière,
        // le fond reste la couleur pleine, lisible.
        val opaque = compositeOver(
            GLASS_FLOATING_BAR_RGB,
            floatingBarAlpha(false).toDouble(),
            0xFFFFFF,
        )
        assertEquals(GLASS_FLOATING_BAR_RGB, opaque)
        // Libellé inactif, actif cyan, texte principal.
        assertTrue(contrastRatio(0x94A3B8, opaque) >= 4.5)
        assertTrue(contrastRatio(0x22D3EE, opaque) >= 4.5)
        assertTrue(contrastRatio(0xF1F5F9, opaque) >= 7.0)
    }
}
