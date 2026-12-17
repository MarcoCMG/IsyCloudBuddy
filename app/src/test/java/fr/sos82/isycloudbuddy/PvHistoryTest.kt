package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvHistoryPolicy
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import kotlinx.serialization.json.Json
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.ageText
import fr.sos82.isycloudbuddy.domain.curveSegments
import fr.sos82.isycloudbuddy.domain.freshness
import fr.sos82.isycloudbuddy.domain.mergePvData
import fr.sos82.isycloudbuddy.domain.pvDeviation
import fr.sos82.isycloudbuddy.domain.pvSeriesStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Vérification des productions v0.3.3 : cadences différenciées,
 * fraîcheur/figé, rupture de courbe sur trou de données, écart
 * entre sources, rétention/agrégation des échantillons.
 */
class PvHistoryTest {

    @Test
    fun cadencesDifferenciees() {
        assertEquals(8_000L, PvCadence.intervalMs(PvSourceKind.OPENDTU))
        assertEquals(30_000L, PvCadence.intervalMs(PvSourceKind.SOLARMAN_LOCAL))
        assertEquals(300_000L, PvCadence.intervalMs(PvSourceKind.DEYE_SOLARMAN))
        assertEquals(60_000L, PvCadence.intervalMs(PvSourceKind.HOYMILES_WIFI))
        assertTrue(PvCadence.isLocal(PvSourceKind.OPENDTU))
        assertTrue(PvCadence.isLocal(PvSourceKind.SOLARMAN_LOCAL))
        assertTrue(PvCadence.isLocal(PvSourceKind.HOYMILES_WIFI))
        assertFalse(PvCadence.isLocal(PvSourceKind.DEYE_SOLARMAN))
    }

    @Test
    fun backoffEnErreur() {
        // Sans échec : cadence normale.
        assertEquals(8_000L, PvCadence.nextDelayMs(PvSourceKind.OPENDTU, 0))
        // Échecs : doublement, plafond 2 min en local.
        assertEquals(16_000L, PvCadence.nextDelayMs(PvSourceKind.OPENDTU, 1))
        assertEquals(64_000L, PvCadence.nextDelayMs(PvSourceKind.OPENDTU, 3))
        assertEquals(120_000L, PvCadence.nextDelayMs(PvSourceKind.SOLARMAN_LOCAL, 2))
        assertEquals(64_000L, PvCadence.nextDelayMs(PvSourceKind.OPENDTU, 9))
    }

    @Test
    fun cadenceDeyeChoisieExpert() {
        fun deye(sec: Int, transport: PvTransportMode? = null) =
            PvSourceConfig(
                sourceId = "deye", kind = PvSourceKind.SOLARMAN_LOCAL,
                label = "Deye", transportMode = transport,
                deyeRefreshSec = sec,
            )
        // Défaut historique 30 s, choix 10/15/60 appliqués.
        assertEquals(30_000L, PvCadence.intervalMs(deye(30)))
        assertEquals(10_000L, PvCadence.intervalMs(deye(10)))
        assertEquals(15_000L, PvCadence.intervalMs(deye(15)))
        assertEquals(60_000L, PvCadence.intervalMs(deye(60)))
        // Valeur hors choix : retour au défaut prudent.
        assertEquals(30_000L, PvCadence.intervalMs(deye(5)))
        // Backoff doublé quel que soit le choix, plafond 2 min.
        assertEquals(10_000L, PvCadence.nextDelayMs(deye(10), 0))
        assertEquals(20_000L, PvCadence.nextDelayMs(deye(10), 1))
        assertEquals(120_000L, PvCadence.nextDelayMs(deye(10), 9))
        assertEquals(120_000L, PvCadence.nextDelayMs(deye(60), 2))
        // Voie cloud : cadence cloud inchangée (~5 min).
        assertEquals(
            300_000L,
            PvCadence.intervalMs(deye(10, PvTransportMode.CLOUD)),
        )
        // Migration douce : config ancienne sans le champ = 30 s.
        val legacy = Json { ignoreUnknownKeys = true }
            .decodeFromString<PvSourceConfig>(
                "{\"sourceId\":\"d\",\"kind\":\"SOLARMAN_LOCAL\"," +
                    "\"label\":\"Deye\"}",
            )
        assertEquals(30, legacy.deyeRefreshSec)
        assertEquals(30_000L, PvCadence.intervalMs(legacy))
    }

    @Test
    fun fraicheurEtFige() {
        val t0 = 1_000_000L
        // Hoymiles relu toutes les 8 s : frais à 8 s, figé après 30 s
        // (plancher) — une valeur de 4 min ne passe plus pour du live.
        assertFalse(freshness(t0, t0 + 8_000, 8_000).frozen)
        assertTrue(freshness(t0, t0 + 4 * 60_000, 8_000).frozen)
        // Solarman local 30 s : frais à 45 s, figé après 60 s.
        assertFalse(freshness(t0, t0 + 45_000, 30_000).frozen)
        assertTrue(freshness(t0, t0 + 61_000, 30_000).frozen)
        // Cloud 5 min : frais à 9 min, figé après 10 min.
        assertFalse(freshness(t0, t0 + 9 * 60_000, 300_000).frozen)
        assertTrue(freshness(t0, t0 + 11 * 60_000, 300_000).frozen)
        assertEquals("8 s", ageText(8_000))
        assertEquals("1 min 05", ageText(65_000))
        assertEquals("4 min", ageText(240_000))
        assertEquals("1 h 12", ageText(72 * 60_000L))
    }

    @Test
    fun echecConserveDernieresValeursEtHorodatage() {
        val good = PvConnectorData(
            sourceId = "hoymiles", kind = PvSourceKind.OPENDTU,
            label = "Hoymiles", totalPowerW = 850.0, fetchedAtMs = 100_000L,
        )
        val failed = good.copy(
            totalPowerW = null, fetchedAtMs = 340_000L,
            error = "Injoignable",
        )
        val merged = mergePvData(listOf(good), listOf(failed)).single()
        // Valeur et horodatage d'origine conservés : l'âge (4 min)
        // rend le figé visible au lieu d'effacer la source.
        assertEquals(850.0, merged.totalPowerW!!, 0.001)
        assertEquals(100_000L, merged.fetchedAtMs)
        assertEquals("Injoignable", merged.error)
        assertTrue(freshness(merged.fetchedAtMs, 340_000L, 8_000).frozen)
    }

    @Test
    fun trouDeDonneesRomptLaCourbe() {
        val samples = listOf(
            PvSample("a", 0L, 100.0),
            PvSample("a", 60_000L, 200.0),
            // Trou de 40 min : rupture, pas d'interpolation.
            PvSample("a", 41 * 60_000L, 300.0),
            PvSample("a", 42 * 60_000L, 400.0),
        )
        val segments = curveSegments(samples, gapMs = 20 * 60_000L)
        assertEquals(2, segments.size)
        assertEquals(2, segments[0].size)
        assertEquals(2, segments[1].size)
        // Sans trou : un seul segment.
        assertEquals(
            1,
            curveSegments(samples.take(2), gapMs = 20 * 60_000L).size,
        )
    }

    @Test
    fun statsEtIntegration() {
        // 1 h à 1000 W constants, échantillon toutes les 10 min :
        // max 1000 W, intégration = 1,0 kWh.
        val samples = (0..6).map {
            PvSample("a", it * 600_000L, 1000.0, yieldDayKwh = it * 0.1667)
        }
        val stats = pvSeriesStats(samples, gapMs = 20 * 60_000L)
        assertEquals(1000.0, stats.maxPowerW!!, 0.001)
        assertEquals(1000.0, stats.lastPowerW!!, 0.001)
        assertEquals(1.0, stats.integratedKwh!!, 0.001)
        assertEquals(7, stats.sampleCount)
    }

    @Test
    fun ecartEntreSources() {
        // A mesure 10 % de plus que B sur 5 relevés communs.
        val b = (0..4).map { PvSample("b", it * 180_000L, 1000.0) }
        val a = (0..4).map { PvSample("a", it * 180_000L + 30_000L, 1100.0) }
        val deviation = pvDeviation(a, b)!!
        assertEquals(10.0, deviation.percent, 0.001)
        assertEquals(5, deviation.pairs)
        assertEquals(100.0, deviation.meanAbsDiffW, 0.001)
        // Production quasi nulle : pas de conclusion.
        val night = (0..4).map { PvSample("b", it * 180_000L, 10.0) }
        assertNull(pvDeviation(a, night))
        // Pas assez de paires.
        assertNull(pvDeviation(a.take(2), b))
    }

    @Test
    fun retentionEtAgregation() {
        val now = 100L * 24 * 3600 * 1000
        val samples = mutableListOf<PvSample>()
        // Trop vieux (> 7 jours) : écarté.
        samples += PvSample("a", now - 8L * 24 * 3600 * 1000, 1.0)
        // 3 jours : agrégé par tranche de 5 min (2 points -> 1).
        val oldBase = now - 3L * 24 * 3600 * 1000
        samples += PvSample("a", oldBase, 100.0)
        samples += PvSample("a", oldBase + 60_000L, 200.0)
        // Récent : conservé tel quel.
        samples += PvSample("a", now - 60_000L, 300.0)
        samples += PvSample("a", now - 30_000L, 400.0)
        val pruned = PvHistoryPolicy.prune(samples, now)
        assertEquals(3, pruned.size)
        // Dernier de la tranche ancienne gardé.
        assertEquals(200.0, pruned.first().powerW, 0.001)
        // Amincissement au stockage : 1 par 30 s.
        assertTrue(PvHistoryPolicy.shouldStore(null, now))
        assertFalse(PvHistoryPolicy.shouldStore(now, now + 10_000L))
        assertTrue(PvHistoryPolicy.shouldStore(now, now + 30_000L))
    }
}
