package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.update.UpdateLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.59 : MAJ visible seulement en manuel (0.3.49 -> 0.3.58
 * déposée). Simulation au rythme réel : dépôt, retour app
 * après 1 min (refusé mais reprogrammé), échéance à 5 min,
 * retour après 6 min, échec réseau puis succès, horloge reculée.
 */
class V0359Test {
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L

    private fun auto(lastSuccess: Long, lastFailure: Long, now: Long) =
        UpdateLogic.shouldCheck(
            testerBuild = true, autoEnabled = true,
            lastCheckMs = lastSuccess, nowMs = now,
            manual = false, lastFailureMs = lastFailure,
        )

    @Test
    fun retourApres1MinRefuseMaisReprogramme() {
        // Succès auto à t0, version déposée, retour à t0+1 min.
        assertFalse(auto(t0, 0L, t0 + 1 * min))
        // Le réveil est programmé dans 4 min, pas jamais.
        assertEquals(
            4 * min,
            UpdateLogic.nextAutoCheckDelayMs(t0, 0L, t0 + 1 * min),
        )
        // À l'échéance, le contrôle part tout seul, app ouverte.
        assertTrue(auto(t0, 0L, t0 + 5 * min))
        assertEquals(
            0L,
            UpdateLogic.nextAutoCheckDelayMs(t0, 0L, t0 + 5 * min),
        )
    }

    @Test
    fun retourApres6MinDetecte() {
        assertTrue(auto(t0, 0L, t0 + 6 * min))
    }

    @Test
    fun echecReseauPuisSucces() {
        // Échec auto à t0 : pas de boucle, réessai à t0+5 min.
        assertFalse(auto(0L, t0, t0 + 1 * min))
        assertEquals(
            4 * min,
            UpdateLogic.nextAutoCheckDelayMs(0L, t0, t0 + 1 * min),
        )
        assertTrue(auto(0L, t0, t0 + 5 * min))
        // Succès ensuite : prochain contrôle 5 min plus tard.
        assertEquals(
            5 * min,
            UpdateLogic.nextAutoCheckDelayMs(
                t0 + 5 * min, t0, t0 + 5 * min,
            ),
        )
    }

    @Test
    fun horlogeReculeeNeBloquePas() {
        assertTrue(auto(t0 + 60 * min, t0 + 60 * min, t0))
        assertEquals(
            0L,
            UpdateLogic.nextAutoCheckDelayMs(
                t0 + 60 * min, t0 + 60 * min, t0,
            ),
        )
    }

    @Test
    fun manuelToujoursEtReleaseJamais() {
        assertTrue(
            UpdateLogic.shouldCheck(
                testerBuild = true, autoEnabled = false,
                lastCheckMs = t0, nowMs = t0, manual = true,
                lastFailureMs = t0,
            ),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                testerBuild = false, autoEnabled = true,
                lastCheckMs = 0L, nowMs = t0, manual = false,
            ),
        )
    }
}
