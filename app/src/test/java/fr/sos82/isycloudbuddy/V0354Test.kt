package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HeroVilla
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.heroVillaVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.3.54-dev : villa Hero suivant les panneaux cochés.
 * Automatique, inactive si photo personnalisée insérée.
 */
class V0354Test {

    private fun settings(roof: Boolean, ground: Boolean) =
        ForecastSettings(
            fieldsConfigured = true,
            roofField = PanelFieldConfig(present = roof, peakKwp = 3.0),
            groundField = PanelFieldConfig(present = ground, peakKwp = 2.0),
        )

    @Test
    fun toitEtSolVillaHistorique() {
        assertEquals(
            HeroVilla.ROOF_AND_GROUND,
            heroVillaVariant(settings(true, true), false),
        )
    }

    @Test
    fun toitSeul() {
        assertEquals(
            HeroVilla.ROOF_ONLY,
            heroVillaVariant(settings(true, false), false),
        )
    }

    @Test
    fun solSeul() {
        assertEquals(
            HeroVilla.GROUND_ONLY,
            heroVillaVariant(settings(false, true), false),
        )
    }

    @Test
    fun niToitNiSolRepliToitSeul() {
        assertEquals(
            HeroVilla.ROOF_ONLY,
            heroVillaVariant(settings(false, false), false),
        )
    }

    @Test
    fun nonConfigureHistorique() {
        assertEquals(
            HeroVilla.ROOF_AND_GROUND,
            heroVillaVariant(null, false),
        )
        assertEquals(
            HeroVilla.ROOF_AND_GROUND,
            heroVillaVariant(ForecastSettings(), false),
        )
    }

    @Test
    fun photoPersonnaliseeOptionInactive() {
        assertNull(heroVillaVariant(settings(true, false), true))
        assertNull(heroVillaVariant(settings(false, true), true))
        assertNull(heroVillaVariant(null, true))
    }
}
