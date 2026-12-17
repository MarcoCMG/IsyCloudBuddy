package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.3.83-dev : compteurs Indevolt SMD1/SMD3 annoncés
 * « à venir » seulement, limites dites, aucune intégration.
 * Ils n'entrent ni dans les sources compteur ni dans le
 * sélecteur du compteur qui fait foi : aucun double comptage,
 * aucune alimentation du Bilan sans énergies prouvées.
 */
class V0383Test {

    @Test
    fun smdNonIntegreAuxSourcesCompteur() {
        assertEquals(
            listOf(
                MeterSourceKind.SHELLY,
                MeterSourceKind.SOLARMAN_MR1,
            ),
            MeterSourceKind.entries,
        )
    }

    @Test
    fun smdJamaisCompteurQuiFaitFoi() {
        assertEquals(
            listOf(
                GridMeterChoice.ISYPOWER,
                GridMeterChoice.SHELLY,
                GridMeterChoice.SOLARMAN,
            ),
            GridMeterChoice.entries,
        )
    }
}
