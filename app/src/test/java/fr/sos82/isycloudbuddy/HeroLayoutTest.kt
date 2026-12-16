package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DEFAULT_HERO_PINS
import fr.sos82.isycloudbuddy.domain.HeroCustomization
import fr.sos82.isycloudbuddy.domain.HeroPin
import fr.sos82.isycloudbuddy.domain.HeroPinPos
import fr.sos82.isycloudbuddy.domain.decodeHeroPins
import fr.sos82.isycloudbuddy.domain.encodeHeroPins
import fr.sos82.isycloudbuddy.domain.placeHeroChips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Personnalisation maison (v0.3.13) : positions en fractions,
 * persistance aller-retour, placement des pastilles sans sortie
 * d'écran ni chevauchement. Aucune donnée personnelle.
 */
class HeroLayoutTest {

    @Test
    fun `defauts inchanges sans personnalisation`() {
        val custom = HeroCustomization()
        assertFalse(custom.hasPhoto)
        assertFalse(custom.isCustom)
        assertEquals(
            HeroPinPos(0.474f, 0.226f), custom.pos(HeroPin.PV_ROOF),
        )
        assertEquals(
            HeroPinPos(0.822f, 0.671f), custom.pos(HeroPin.EV),
        )
    }

    @Test
    fun `aller retour persistance des positions`() {
        val positions = DEFAULT_HERO_PINS.toMutableMap()
        positions[HeroPin.BATTERY] = HeroPinPos(0.10f, 0.90f)
        positions[HeroPin.METER] = HeroPinPos(0.55f, 0.33f)
        val decoded = decodeHeroPins(encodeHeroPins(positions))
        assertEquals(0.10f, decoded.getValue(HeroPin.BATTERY).x, 0.0001f)
        assertEquals(0.90f, decoded.getValue(HeroPin.BATTERY).y, 0.0001f)
        assertEquals(0.55f, decoded.getValue(HeroPin.METER).x, 0.0001f)
        // Les épingles non déplacées gardent leur défaut.
        assertEquals(
            DEFAULT_HERO_PINS.getValue(HeroPin.HOUSE),
            decoded.getValue(HeroPin.HOUSE),
        )
    }

    @Test
    fun `decodage robuste et bornage`() {
        assertEquals(DEFAULT_HERO_PINS, decodeHeroPins(null))
        assertEquals(DEFAULT_HERO_PINS, decodeHeroPins(""))
        val decoded = decodeHeroPins(
            "BATTERY:1.5,-0.2;INCONNU:0.5,0.5;HOUSE:abc,0.5;EV:0.5",
        )
        // Hors bornes : ramené dans l'image.
        assertEquals(0.98f, decoded.getValue(HeroPin.BATTERY).x, 0.0001f)
        assertEquals(0.02f, decoded.getValue(HeroPin.BATTERY).y, 0.0001f)
        // Entrées invalides : défaut conservé.
        assertEquals(
            DEFAULT_HERO_PINS.getValue(HeroPin.HOUSE),
            decoded.getValue(HeroPin.HOUSE),
        )
        assertEquals(
            DEFAULT_HERO_PINS.getValue(HeroPin.EV),
            decoded.getValue(HeroPin.EV),
        )
    }

    @Test
    fun `pastilles dans le hero sans chevauchement positions par defaut`() {
        val pins = listOf(
            HeroPin.PV_ROOF, HeroPin.HOUSE, HeroPin.GRID,
            HeroPin.BATTERY, HeroPin.EV,
        ).map { it to DEFAULT_HERO_PINS.getValue(it) }
        val sizes = pins.associate { (pin, _) ->
            pin to if (pin == HeroPin.PV_ROOF) {
                0.52f to 0.20f
            } else {
                0.38f to 0.15f
            }
        }
        val placed = placeHeroChips(pins, sizes)
        assertEquals(pins.size, placed.size)
        val rects = placed.values.toList()
        rects.forEach { rect ->
            assertTrue("dans le Hero : $rect", rect.inside(0.019f))
            // Au-dessus du bandeau prévision (16 % du bas).
            assertTrue(rect.bottom <= 0.845f)
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertEquals(
                    "chevauchement $i/$j",
                    0f, rects[i].overlapArea(rects[j]), 0.0001f,
                )
            }
        }
    }

    @Test
    fun `pastilles bornees meme epingles aux coins`() {
        val pins = listOf(
            HeroPin.PV_ROOF to HeroPinPos(0.02f, 0.02f),
            HeroPin.HOUSE to HeroPinPos(0.98f, 0.02f),
            HeroPin.BATTERY to HeroPinPos(0.02f, 0.98f),
            HeroPin.EV to HeroPinPos(0.98f, 0.98f),
            HeroPin.GRID to HeroPinPos(0.50f, 0.50f),
        )
        val sizes = pins.associate { it.first to (0.40f to 0.16f) }
        val placed = placeHeroChips(pins, sizes)
        placed.values.forEach { rect ->
            assertTrue("dans le Hero : $rect", rect.inside(0.019f))
            assertTrue(rect.bottom <= 0.845f)
        }
    }

    @Test
    fun `photo ou positions editees rendent la scene personnalisee`() {
        assertTrue(HeroCustomization(photoVersion = 1L).isCustom)
        assertTrue(HeroCustomization(positionsEdited = true).isCustom)
        assertTrue(HeroCustomization(photoVersion = 1L).hasPhoto)
    }
}
