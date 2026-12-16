package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.LiveMessagePolicy
import fr.sos82.isycloudbuddy.domain.LiveModeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mode live 2 minutes : transitions d'état avec horloge injectable. */
class LiveModeTest {

    private var now = 1_000_000L
    private fun controller() = LiveModeController(clock = { now })

    @Test
    fun activationEtCompteARebours() {
        val c = controller()
        assertEquals(LiveModeController.Phase.IDLE, c.phase)
        assertTrue(c.tryBeginActivation())
        assertEquals(LiveModeController.Phase.ACTIVATING, c.phase)
        c.markActive()
        assertTrue(c.isActive)
        assertEquals(120, c.remainingSeconds())
        assertEquals("2:00", LiveModeController.formatCountdown(c.remainingSeconds()))
        now += 61_000
        assertEquals(59, c.remainingSeconds())
        assertEquals("0:59", LiveModeController.formatCountdown(c.remainingSeconds()))
        now += 58_500
        assertEquals(1, c.remainingSeconds())
        assertFalse(c.pollExpired())
    }

    @Test
    fun expirationExacteADeuxMinutesUneSeuleFois() {
        val c = controller()
        assertTrue(c.tryBeginActivation())
        c.markActive()
        now += 119_999
        assertFalse(c.pollExpired())
        assertTrue(c.isActive)
        now += 1
        assertTrue(c.pollExpired())
        assertEquals(LiveModeController.Phase.IDLE, c.phase)
        assertEquals(0, c.remainingSeconds())
        // L'événement d'expiration ne se répète pas.
        assertFalse(c.pollExpired())
        // Relance manuelle possible après expiration.
        assertTrue(c.tryBeginActivation())
    }

    @Test
    fun antiDoubleActivation() {
        val c = controller()
        assertTrue(c.tryBeginActivation())
        assertFalse(c.tryBeginActivation())
        c.markActive()
        assertFalse(c.tryBeginActivation())
        assertTrue(c.isActive)
    }

    @Test
    fun arretManuelImmediatEtRelance() {
        val c = controller()
        assertTrue(c.tryBeginActivation())
        c.markActive()
        now += 30_000
        c.stop()
        assertEquals(LiveModeController.Phase.IDLE, c.phase)
        assertFalse(c.isBusy)
        assertEquals(0L, c.remainingMs())
        assertTrue(c.tryBeginActivation())
        c.markActive()
        assertEquals(120, c.remainingSeconds())
    }

    @Test
    fun echecActivationRetourAuRepos() {
        val c = controller()
        assertTrue(c.tryBeginActivation())
        c.markFailed()
        assertEquals(LiveModeController.Phase.IDLE, c.phase)
        assertFalse(c.isBusy)
        // Un nouvel essai reste possible.
        assertTrue(c.tryBeginActivation())
    }

    @Test
    fun messageLiveAutoEffacementDifferencie() {
        // Info (arrêté/terminé) : effacée après 4 s, pas avant.
        assertEquals(4_000L, LiveMessagePolicy.delayMs(isError = false))
        assertFalse(
            LiveMessagePolicy.shouldClear("terminé", "terminé", 0L, 3_999L, false)
        )
        assertTrue(
            LiveMessagePolicy.shouldClear("terminé", "terminé", 0L, 4_000L, false)
        )
        // Erreur d'activation : lisible 12 s.
        assertEquals(12_000L, LiveMessagePolicy.delayMs(isError = true))
        assertFalse(
            LiveMessagePolicy.shouldClear("erreur", "erreur", 0L, 4_000L, true)
        )
        assertTrue(
            LiveMessagePolicy.shouldClear("erreur", "erreur", 0L, 12_000L, true)
        )
        // Un message plus récent n'est jamais effacé par un ancien délai.
        assertFalse(
            LiveMessagePolicy.shouldClear("nouveau", "terminé", 0L, 60_000L, false)
        )
        assertFalse(
            LiveMessagePolicy.shouldClear(null, "terminé", 0L, 60_000L, false)
        )
    }

    @Test
    fun formatCompteARebours() {
        assertEquals("2:00", LiveModeController.formatCountdown(120))
        assertEquals("1:05", LiveModeController.formatCountdown(65))
        assertEquals("0:07", LiveModeController.formatCountdown(7))
        assertEquals("0:00", LiveModeController.formatCountdown(0))
        assertEquals("0:00", LiveModeController.formatCountdown(-3))
    }
}
