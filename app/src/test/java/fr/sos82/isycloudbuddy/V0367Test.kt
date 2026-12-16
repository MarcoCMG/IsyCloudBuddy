package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.WallCustomization
import fr.sos82.isycloudbuddy.domain.wallHeroWidthDp
import fr.sos82.isycloudbuddy.domain.wallShowChips
import fr.sos82.isycloudbuddy.domain.wallSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.67-dev : mural normal = tailles et rendu d'avant le
 * bouton allégé (v0.3.63) ; mural allégé/sobre = grandes
 * tailles actuelles, pastilles AVEC valeurs restaurées
 * (en v0.3.65 il ne restait que les flux).
 */
class V0367Test {

    @Test
    fun pastillesAvecValeursDansLesDeuxModes() {
        // Choisies : visibles en normal ET en sobre.
        assertTrue(wallShowChips(WallCustomization(sober = false)))
        assertTrue(wallShowChips(WallCustomization(sober = true)))
        assertTrue(
            wallShowChips(
                WallCustomization(sober = true, showDetail = true)
            )
        )
        // Seul le choix utilisateur les masque, dans les deux modes.
        assertFalse(
            wallShowChips(
                WallCustomization(sober = true, showChips = false)
            )
        )
        assertFalse(
            wallShowChips(
                WallCustomization(sober = false, showChips = false)
            )
        )
    }

    @Test
    fun taillesNormalesCommeAvant() {
        // Heure 44, chiffres 34, quelle que soit la hauteur :
        // les tailles du mural d'avant le rendu sobre.
        for (h in listOf(360f, 800f)) {
            val s = wallSizing(h, metricCount = 5, showClock = true, sober = false)
            assertEquals(44f, s.clockSp, 0.01f)
            assertEquals(34f, s.metricSp, 0.01f)
        }
    }

    @Test
    fun grandesTaillesEnAllege() {
        // Tablette : heure 110, chiffres 46.
        val tablet = wallSizing(800f, metricCount = 5, showClock = true, sober = true)
        assertEquals(110f, tablet.clockSp, 0.01f)
        assertEquals(46f, tablet.metricSp, 0.01f)
        // Téléphone paysage : réduit pour tout faire tenir,
        // colonne entière (borne + Live visibles).
        val phone = wallSizing(360f, metricCount = 5, showClock = true, sober = true)
        assertTrue(phone.estimatedHeightDp <= 336f)
        // Hero sobre borné en hauteur : pastilles jamais coupées.
        val w = wallHeroWidthDp(530f, 336f)
        assertTrue(w * 730f / 832f <= 336.01f)
    }
}
