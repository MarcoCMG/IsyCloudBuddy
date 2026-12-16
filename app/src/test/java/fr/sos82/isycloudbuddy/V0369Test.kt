package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.WallCustomization
import fr.sos82.isycloudbuddy.domain.wallSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.69-dev : switch chiffres à droite. Sens vérifié dans
 * les deux rendus : activé = chiffres affichés, désactivé =
 * masqués (pas inversé, libellé clarifié). Tailles : grandes
 * conservées sur tablette, réduites sur téléphone pour que
 * la colonne tienne entière en largeur et en hauteur.
 */
class V0369Test {

    @Test
    fun sensDuSwitchDansLesDeuxRendus() {
        // Activé : affichés, normal comme sobre.
        assertTrue(
            WallCustomization(showDetail = true).previewLines()
                .any { it == "Chiffres à droite : affichés" }
        )
        assertTrue(
            WallCustomization(sober = true, showDetail = true)
                .previewLines()
                .any { it == "Chiffres à droite : affichés" }
        )
        // Désactivé : masqués, normal comme sobre.
        assertTrue(
            WallCustomization(showDetail = false).previewLines()
                .any { it == "Chiffres à droite : masqués" }
        )
        assertTrue(
            WallCustomization(sober = true, showDetail = false)
                .previewLines()
                .any { it == "Chiffres à droite : masqués" }
        )
    }

    @Test
    fun tabletteGrandesTaillesConservees() {
        // Sobre tablette 1280x800, 5 chiffres : 110 / 46.
        val sobre = wallSizing(800f, 5, true, true, 1280f)
        assertEquals(110f, sobre.clockSp, 0.01f)
        assertEquals(46f, sobre.metricSp, 0.01f)
        // Normal tablette : 44 / 34 historiques.
        val normal = wallSizing(800f, 5, true, false, 1280f)
        assertEquals(44f, normal.clockSp, 0.01f)
        assertEquals(34f, normal.metricSp, 0.01f)
    }

    @Test
    fun telephoneTaillesReduitesColonneEntiere() {
        // Normal téléphone paysage 800x360 : avant 34 sp figés,
        // valeur + libellé ne tenaient pas dans ~329 dp.
        val normal = wallSizing(360f, 5, true, false, 800f)
        assertTrue(normal.metricSp <= 24f)
        assertTrue(normal.clockSp <= 32f)
        assertTrue(normal.estimatedHeightDp <= 360f - 24f)
        // Sobre téléphone : heure et chiffres plafonnés.
        val sobre = wallSizing(360f, 5, true, true, 800f)
        assertTrue(sobre.clockSp <= 44f)
        assertTrue(sobre.metricSp <= 25f)
        assertTrue(sobre.estimatedHeightDp <= 360f - 24f)
        // Téléphone plus étroit : encore plus compact.
        val etroit = wallSizing(360f, 5, true, false, 700f)
        assertTrue(etroit.metricSp <= normal.metricSp)
    }

    @Test
    fun grandePoliceSystemeReduitAussi() {
        val normal = wallSizing(360f, 5, true, false, 800f, 1.3f)
        val sobre = wallSizing(360f, 5, true, true, 800f, 1.3f)
        assertTrue(normal.metricSp <= 21f)
        assertTrue(sobre.estimatedHeightDp <= 360f - 24f)
    }
}
