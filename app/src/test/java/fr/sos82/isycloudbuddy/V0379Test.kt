package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.CommandWait
import fr.sos82.isycloudbuddy.domain.CommandWaitPhase
import fr.sos82.isycloudbuddy.domain.EvCalendarProbe
import fr.sos82.isycloudbuddy.domain.ScheduleProbeAttempt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.79-dev : animations d'attente des commandes. Halo
 * pulsé pendant l'envoi et la relecture (temps
 * incompressibles rendus lisibles), éclair seulement si
 * l'état relu confirme, retour discret sinon, message de
 * résultat éphémère, animations système réduites respectées.
 */
class V0379Test {

    @Test
    fun eclairSeulementSiConfirme() {
        assertEquals(
            CommandWaitPhase.CONFIRMED,
            CommandWait.outcomePhase(true),
        )
        assertEquals(
            CommandWaitPhase.UNCONFIRMED,
            CommandWait.outcomePhase(false),
        )
        // État non relu : jamais présenté comme un succès.
        assertEquals(
            CommandWaitPhase.UNCONFIRMED,
            CommandWait.outcomePhase(null),
        )
    }

    @Test
    fun haloPulseBorneEtSymetrique() {
        assertEquals(0.25f, CommandWait.pulseAlpha(0f), 0.001f)
        assertEquals(0.85f, CommandWait.pulseAlpha(0.5f), 0.001f)
        assertEquals(0.25f, CommandWait.pulseAlpha(1f), 0.001f)
        assertEquals(
            CommandWait.pulseAlpha(0.25f),
            CommandWait.pulseAlpha(0.75f),
            0.001f,
        )
        // Hors plage : borné, jamais d'alpha invalide.
        assertEquals(0.25f, CommandWait.pulseAlpha(-1f), 0.001f)
        assertEquals(0.25f, CommandWait.pulseAlpha(2f), 0.001f)
    }

    @Test
    fun eclairDecroitPuisSEteint() {
        assertEquals(0.9f, CommandWait.flashAlpha(0f), 0.001f)
        assertEquals(0.45f, CommandWait.flashAlpha(0.5f), 0.001f)
        assertEquals(0f, CommandWait.flashAlpha(1f), 0.001f)
        assertTrue(CommandWait.FLASH_MS in 500L..2_000L)
        assertTrue(CommandWait.PULSE_PERIOD_MS in 800..2_500)
    }

    @Test
    fun messageResultatEphemere() {
        // Quelques secondes maximum, jamais persistant.
        assertTrue(CommandWait.INFO_MESSAGE_MS in 1L..5_000L)
        assertTrue(
            CommandWait.shouldClearInfo(
                "commande envoyée, état relu en local",
                "commande envoyée, état relu en local",
            ),
        )
        // Un message plus récent n'est pas effacé.
        assertFalse(
            CommandWait.shouldClearInfo(
                "autre message",
                "commande envoyée, état relu en local",
            ),
        )
        assertFalse(CommandWait.shouldClearInfo(null, "x"))
        assertFalse(CommandWait.shouldClearInfo("x", null))
    }

    @Test
    fun sondeCalendrierBorneLectureSeule() {
        // Candidats indépendants, famille /api/v2/ d'abord
        // (comme getBatteryCalendar), aucun save/écriture.
        assertEquals(5, EvCalendarProbe.CANDIDATES.size)
        assertEquals(
            "/api/v2/getEvCalendarV2/{sn}",
            EvCalendarProbe.CANDIDATES.first().template,
        )
        EvCalendarProbe.CANDIDATES.forEach { candidate ->
            assertTrue(
                candidate.template.contains(
                    "getEvCalendarV2",
                ),
            )
            assertFalse(
                candidate.template.contains("save"),
            )
            assertFalse(
                EvCalendarProbe.maskedPath(
                    candidate.template,
                ).contains("{"),
            )
        }
        val text = EvCalendarProbe.resultText(
            ScheduleProbeAttempt(
                template =
                    "/api/v2/getEvCalendarV2/{sn}",
                httpCode = 200,
                apiCode = 0,
                message = null,
                shape = listOf(
                    "racine : objet",
                    "racine.data : tableau (2 éléments)",
                ),
            ),
        )
        assertTrue(text.contains("HTTP 200"))
        assertTrue(text.contains("racine.data"))
        assertFalse(text.contains("{sn}"))
        val notFound = EvCalendarProbe.resultText(
            ScheduleProbeAttempt(
                template =
                    "/api/v2/getEvCalendarV2/{stationId}",
                httpCode = 404,
                apiCode = null,
                message = null,
                shape = listOf("racine : objet"),
            ),
        )
        // 404 : pas de forme affichée.
        assertFalse(notFound.contains("racine"))
    }

    @Test
    fun animationsReduitesRespectees() {
        assertTrue(CommandWait.reducedMotion(0f))
        assertFalse(CommandWait.reducedMotion(1f))
        assertFalse(CommandWait.reducedMotion(0.5f))
    }
}
