package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.WallCustomization
import fr.sos82.isycloudbuddy.domain.wallColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.68-dev : audit mural sobre x interrupteurs.
 * Prévision/tarif sans effet en sobre (masqués, réglages
 * conservés), préréglage Épuré non destructif, combinaison
 * heure + gros chiffres coupés sans colonne vide, mural
 * normal inchangé.
 */
class V0368Test {

    @Test
    fun previsionEtTarifMasquesEnSobreReglagesConserves() {
        val c = WallCustomization(
            showForecast = true, showTariff = true, sober = true,
        )
        assertFalse(c.effectiveShowForecast)
        assertFalse(c.effectiveShowTariff)
        // Retour au normal : les réglages reviennent tels quels.
        val normal = c.copy(sober = false)
        assertTrue(normal.effectiveShowForecast)
        assertTrue(normal.effectiveShowTariff)
        // Aperçu honnête en sobre, inchangé en normal.
        assertTrue(
            c.previewLines().any {
                it.contains("Prévision") && it.contains("rendu sobre")
            }
        )
        assertTrue(
            normal.previewLines().any {
                it == "Prévision solaire : affichée"
            }
        )
    }

    @Test
    fun prereglageEpureNonDestructif() {
        val avant = WallCustomization(
            showForecast = true, showTariff = false,
            showClock = false, showChips = false, showDetail = false,
        )
        val apres = avant.applyEpure()
        assertTrue(apres.isEpure)
        assertTrue(apres.showForecast)
        assertFalse(apres.showTariff)
        // Couper le sobre retrouve exactement l'avant-préréglage
        // pour prévision/tarif.
        val retour = apres.copy(sober = false)
        assertEquals(avant.showForecast, retour.showForecast)
        assertEquals(avant.showTariff, retour.showTariff)
        // Un choix fin coupé par-dessus sort du préréglage.
        assertFalse(apres.copy(showDetail = false).isEpure)
    }

    @Test
    fun colonneDroiteVideEnSobreReduiteAuLive() {
        val vide = WallCustomization(
            sober = true, showClock = false, showDetail = false,
        )
        // Tablette 1280 dp : colonne droite ~170 dp.
        val tab = wallColumns(vide, 1280f)
        val rightTab = 1280f * tab.rightWeight /
            (tab.houseWeight + tab.rightWeight)
        assertTrue(rightTab in 150f..200f)
        assertTrue(tab.centerRightColumn)
        // Téléphone paysage 800 dp : même cible, Live lisible.
        val tel = wallColumns(vide, 800f)
        val rightTel = 800f * tel.rightWeight /
            (tel.houseWeight + tel.rightWeight)
        assertTrue(rightTel in 150f..210f)
    }

    @Test
    fun combinaisonsSobreEtNormalInchange() {
        // Sobre standard : répartition 2,1 / 1 historique.
        val sobre = wallColumns(WallCustomization(sober = true), 1280f)
        assertEquals(2.1f, sobre.houseWeight, 0.001f)
        assertEquals(1f, sobre.rightWeight, 0.001f)
        assertFalse(sobre.centerRightColumn)
        // Sobre sans gros chiffres : colonne centrée.
        assertTrue(
            wallColumns(
                WallCustomization(sober = true, showDetail = false),
                1280f,
            ).centerRightColumn
        )
        // Normal : strictement inchangé, quels que soient les
        // interrupteurs.
        for (c in listOf(
            WallCustomization(),
            WallCustomization(showClock = false, showDetail = false),
            WallCustomization(showForecast = false),
        )) {
            val cols = wallColumns(c, 1280f)
            assertEquals(1.25f, cols.houseWeight, 0.001f)
            assertEquals(1f, cols.rightWeight, 0.001f)
            assertFalse(cols.centerRightColumn)
        }
    }
}
