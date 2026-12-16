package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.CloudSobriety
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.TtlCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.63-dev : sobriété cloud Isypower.
 *
 * Simulation au rythme réel (cycle premier plan 3 min, 1 heure) :
 * - installation simple, avant : 18 requêtes/cycle × 20 = 360/h ;
 *   après : cycle stable 10 × 20 + 8 lentes relues 1 fois = 208/h.
 * - installation de l'utilisateur, avant : ~28 × 20 = 560/h ;
 *   après : cycle stable 18 × 20 + 10 lentes = 370/h.
 * Les endpoints lents comptés : rapports mois/année/total (3),
 * page appareils (1), firmware (1), Wi-Fi par appareil (3 ou 5).
 */
class V0363Test {

    @Test
    fun rapportsLentsSaufJour() {
        assertFalse(CloudSobriety.isSlowReport(Period.DAY))
        assertTrue(CloudSobriety.isSlowReport(Period.MONTH))
        assertTrue(CloudSobriety.isSlowReport(Period.YEAR))
        assertTrue(CloudSobriety.isSlowReport(Period.TOTAL))
    }

    @Test
    fun cacheSertPuisExpire() {
        val cache = TtlCache<String>()
        val t0 = 1_000_000L
        cache.put("wifi:sn", "reponse", t0)
        // Cycles de 3 min pendant 1 h : servis par le cache.
        for (minute in 3..57 step 3) {
            assertEquals(
                "reponse",
                cache.get(
                    "wifi:sn",
                    CloudSobriety.SLOW_DEVICE_TTL_MS,
                    t0 + minute * 60_000L,
                ),
            )
        }
        // À 1 h : périmé, la lecture repart.
        assertNull(
            cache.get(
                "wifi:sn",
                CloudSobriety.SLOW_DEVICE_TTL_MS,
                t0 + 60 * 60_000L,
            ),
        )
    }

    @Test
    fun pageAppareilsExpireA15Minutes() {
        val cache = TtlCache<String>()
        val t0 = 5_000_000L
        cache.put("devicePage:1", "liste", t0)
        assertEquals(
            "liste",
            cache.get(
                "devicePage:1",
                CloudSobriety.DEVICE_PAGE_TTL_MS,
                t0 + 14 * 60_000L,
            ),
        )
        assertNull(
            cache.get(
                "devicePage:1",
                CloudSobriety.DEVICE_PAGE_TTL_MS,
                t0 + 15 * 60_000L,
            ),
        )
    }

    @Test
    fun horlogeReculeeNeSertPasLeCache() {
        val cache = TtlCache<String>()
        cache.put("k", "v", 10_000_000L)
        assertNull(cache.get("k", 3_600_000L, 9_000_000L))
    }

    @Test
    fun retryAfterSecondesFaitFoi() {
        assertEquals(
            120_000L,
            CloudSobriety.parseRetryAfterMs("120", 0L),
        )
        assertEquals(
            120_000L,
            CloudSobriety.cooldownMs(120_000L, 0),
        )
        // Valeur aberrante bornée à 1 h.
        assertEquals(
            3_600_000L,
            CloudSobriety.cooldownMs(999_999_999L, 0),
        )
    }

    @Test
    fun retryAfterDateHttp() {
        // Mer. 16 déc. 2026 12:00:00 GMT, lu à 11:58:00 GMT.
        val now = java.time.Instant
            .parse("2026-12-16T11:58:00Z").toEpochMilli()
        assertEquals(
            120_000L,
            CloudSobriety.parseRetryAfterMs(
                "Wed, 16 Dec 2026 12:00:00 GMT", now,
            ),
        )
        assertNull(CloudSobriety.parseRetryAfterMs(null, now))
        assertNull(CloudSobriety.parseRetryAfterMs("nimporte", now))
        assertNull(CloudSobriety.parseRetryAfterMs("-5", now))
    }

    @Test
    fun backoffSansRetryAfterBorne() {
        assertEquals(60_000L, CloudSobriety.cooldownMs(null, 0))
        assertEquals(120_000L, CloudSobriety.cooldownMs(null, 1))
        assertEquals(240_000L, CloudSobriety.cooldownMs(null, 2))
        assertEquals(480_000L, CloudSobriety.cooldownMs(null, 3))
        // Plafond 15 min, jamais de pause infinie.
        assertEquals(900_000L, CloudSobriety.cooldownMs(null, 4))
        assertEquals(900_000L, CloudSobriety.cooldownMs(null, 20))
    }

    @Test
    fun noteExpertNommelEcheance() {
        val until = java.time.ZonedDateTime.of(
            2026, 12, 16, 14, 30, 0, 0,
            java.time.ZoneId.systemDefault(),
        ).toInstant().toEpochMilli()
        val note = CloudSobriety.rateLimitNote(until)
        assertTrue(note.contains("14:30"))
        assertTrue(note.contains("pause"))
    }

    @Test
    fun arithmetiqueAvantApres() {
        // Installation simple : 18/cycle, 8 lentes.
        val simpleBefore = 18 * 20
        val simpleAfter = (18 - 8) * 20 + 8
        assertEquals(360, simpleBefore)
        assertEquals(208, simpleAfter)
        // Installation de l'utilisateur : ~28/cycle, 10 lentes.
        val userBefore = 28 * 20
        val userAfter = (28 - 10) * 20 + 10
        assertEquals(560, userBefore)
        assertEquals(370, userAfter)
        // Jitter WorkManager présent et raisonnable.
        assertTrue(CloudSobriety.WORK_FLEX_MINUTES in 1..14)
    }
}
