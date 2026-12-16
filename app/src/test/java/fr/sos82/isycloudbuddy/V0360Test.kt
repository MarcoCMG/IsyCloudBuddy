package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.update.UpdateLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.60 : MAJ automatique invisible app fermée 1 h puis
 * rouverte (0.3.49, manuel seul la voyait). Simulation du
 * lancement à froid : il part toujours, quels que soient les
 * horodatages persistés ; les autres déclencheurs gardent
 * l'intervalle, avec raison journalisable.
 */
class V0360Test {
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L

    private fun decision(
        lastSuccess: Long,
        lastFailure: Long,
        now: Long,
        cold: Boolean = false,
        enabled: Boolean = true,
    ) = UpdateLogic.autoDecision(
        testerBuild = true, autoEnabled = enabled,
        lastCheckMs = lastSuccess, nowMs = now,
        lastFailureMs = lastFailure, coldLaunch = cold,
    )

    @Test
    fun lancementAFroidPartToujours() {
        // Succès il y a 1 min, échec il y a 1 min, horloge
        // reculée : à froid, le contrôle part dans tous les cas.
        assertEquals(
            UpdateLogic.AutoDecision.RUN,
            decision(t0, t0, t0 + 1 * min, cold = true),
        )
        assertEquals(
            UpdateLogic.AutoDecision.RUN,
            decision(t0 + 60 * min, t0 + 60 * min, t0, cold = true),
        )
        assertTrue(
            UpdateLogic.shouldCheck(
                testerBuild = true, autoEnabled = true,
                lastCheckMs = t0, nowMs = t0 + 1 * min,
                manual = false, lastFailureMs = t0,
                coldLaunch = true,
            ),
        )
    }

    @Test
    fun froidMaisDesactiveOuReleaseNon() {
        assertEquals(
            UpdateLogic.AutoDecision.DISABLED,
            decision(0L, 0L, t0, cold = true, enabled = false),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                testerBuild = false, autoEnabled = true,
                lastCheckMs = 0L, nowMs = t0, manual = false,
                coldLaunch = true,
            ),
        )
    }

    @Test
    fun raisonsJournalisables() {
        assertEquals(
            UpdateLogic.AutoDecision.INTERVAL,
            decision(t0, 0L, t0 + 1 * min),
        )
        assertEquals(
            UpdateLogic.AutoDecision.FAILURE_RETRY,
            decision(0L, t0, t0 + 1 * min),
        )
        // Fermée 1 h, rouverte : même sans froid forcé, dû.
        assertEquals(
            UpdateLogic.AutoDecision.RUN,
            decision(t0, t0, t0 + 60 * min),
        )
    }
}
