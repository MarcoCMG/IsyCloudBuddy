package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Vérification des productions (v0.3.3) : cadences de relecture par
 * type de source, fraîcheur des relevés, échantillons horodatés par
 * source pour les courbes du jour et écarts entre sources mesurant
 * le même champ.
 *
 * Constat v0.3.2 : les sources locales n'étaient relues que dans le
 * rafraîchissement cloud Isypower (3 min par défaut) — un Hoymiles
 * OpenDTU, quasi-live par nature, paraissait figé. Chaque type a
 * donc sa cadence au premier plan, et l'âge du dernier relevé est
 * toujours affiché : une valeur figée ne passe plus pour du live.
 */

/** Échantillon de production d'une source PV, horodaté localement. */
@Serializable
data class PvSample(
    /** Clé de série : sourceId du connecteur, ou "isypower:roof"/"isypower:ground". */
    val sourceKey: String,
    val atMs: Long,
    val powerW: Double,
    /** Énergie du jour rapportée par la source, si elle l'expose. */
    val yieldDayKwh: Double? = null,
)

object PvCadence {
    /** OpenDTU local : quasi-live, HTTP léger sur le LAN. */
    const val OPENDTU_MS = 8_000L

    /**
     * Solarman local : plus lent. ha-solarman vise 5 s par défaut,
     * mais le stick répond souvent en ~20 s et se sature si on le
     * martèle (surtout si Home Assistant le lit aussi en parallèle).
     * 30 s : au-delà du haut de la fourchette réelle du logger,
     * prudent si Home Assistant le lit aussi en parallèle.
     */
    const val SOLARMAN_LOCAL_MS = 30_000L

    /** Solarman Cloud : quota et rythme du logger, inchangé. */
    const val SOLARMAN_CLOUD_MS = 5 * 60_000L

    /** Enphase local : production.json répond en ~1-2 s et les
     *  micro-onduleurs rapportent toutes les ~5 min ; 30 s donne
     *  une puissance CT fraîche sans marteler la passerelle
     *  (Home Assistant relit toutes les 60 s). */
    const val ENPHASE_LOCAL_MS = 30_000L

    /**
     * Hoymiles WiFi officiel local (v0.3.80-dev) : le DTU impose
     * au moins ~32 s entre lectures, davantage sur certains
     * firmwares, et lire trop souvent peut couper son envoi vers
     * le cloud Hoymiles. 60 s, nommé à l'écran.
     */
    const val HOYMILES_WIFI_MS = 60_000L

    /** Intervalle de relecture au premier plan, null si non relue en boucle. */
    fun intervalMs(kind: PvSourceKind): Long? = when (kind) {
        PvSourceKind.OPENDTU -> OPENDTU_MS
        PvSourceKind.SOLARMAN_LOCAL -> SOLARMAN_LOCAL_MS
        PvSourceKind.DEYE_SOLARMAN -> SOLARMAN_CLOUD_MS
        PvSourceKind.ENPHASE_LOCAL -> ENPHASE_LOCAL_MS
        PvSourceKind.HOYMILES_WIFI -> HOYMILES_WIFI_MS
    }

    fun isLocal(kind: PvSourceKind): Boolean =
        kind == PvSourceKind.OPENDTU || kind == PvSourceKind.SOLARMAN_LOCAL ||
            kind == PvSourceKind.ENPHASE_LOCAL ||
            kind == PvSourceKind.HOYMILES_WIFI

    /** Deye en Automatique/Local : boucle locale ~30 s, repli cloud
     *  dans la même lecture si le local est injoignable (v0.3.5). */
    fun isLocal(config: PvSourceConfig): Boolean =
        config.kind == PvSourceKind.OPENDTU ||
            config.kind == PvSourceKind.ENPHASE_LOCAL ||
            config.kind == PvSourceKind.HOYMILES_WIFI ||
            (config.isDeye &&
                config.effectiveTransport != PvTransportMode.CLOUD)

    /** Choix de cadence Deye local proposés (Expert, v0.3.16). */
    val DEYE_REFRESH_CHOICES_SEC = listOf(10, 15, 30, 60)

    /** Cadence Deye choisie, ramenée aux choix proposés. */
    fun deyeRefreshSec(config: PvSourceConfig): Int =
        config.deyeRefreshSec.takeIf { it in DEYE_REFRESH_CHOICES_SEC }
            ?: 30

    /** Intervalle effectif d'une source, cadence Deye choisie
     *  comprise ; cloud Solarman inchangé (~5 min). */
    fun intervalMs(config: PvSourceConfig): Long? = when {
        config.isDeye &&
            config.effectiveTransport == PvTransportMode.CLOUD ->
            SOLARMAN_CLOUD_MS
        config.isDeye -> deyeRefreshSec(config) * 1000L
        else -> intervalMs(config.kind)
    }

    fun label(config: PvSourceConfig): String =
        if (config.isDeye &&
            config.effectiveTransport == PvTransportMode.CLOUD
        ) {
            label(PvSourceKind.DEYE_SOLARMAN)
        } else if (config.isDeye) {
            "relecture locale toutes les " +
                "~${deyeRefreshSec(config)} s (cadence choisie, Expert)"
        } else {
            label(config.kind)
        }

    fun nextDelayMs(config: PvSourceConfig, failures: Int): Long {
        val base = intervalMs(config) ?: return 60_000L
        if (failures <= 0) return base
        // Backoff doublé en erreur quel que soit le choix,
        // plafond 2 min en local : jamais de pilonnage d'un
        // logger qui ne répond plus.
        val factor = 1L shl failures.coerceAtMost(4)
        val cap = if (isLocal(config)) 120_000L else base * 4
        return (base * factor).coerceAtMost(cap)
    }

    /** Libellé de cadence attendue, affiché en mode Expert. */
    fun label(kind: PvSourceKind): String = when (kind) {
        PvSourceKind.OPENDTU -> "relecture locale toutes les ~8 s (quasi-live)"
        PvSourceKind.SOLARMAN_LOCAL ->
            "relecture locale toutes les ~30 s (rythme du logger Solarman)"
        PvSourceKind.DEYE_SOLARMAN -> "relecture cloud toutes les ~5 min"
        PvSourceKind.ENPHASE_LOCAL ->
            "relecture locale toutes les ~30 s (passerelle Envoy)"
        PvSourceKind.HOYMILES_WIFI ->
            "relecture locale toutes les ~60 s " +
                "(le DTU Hoymiles impose au moins 32 s entre lectures)"
    }

    /**
     * Délai avant la prochaine tentative : cadence normale, doublée
     * à chaque échec consécutif (plafond 2 min en local) pour ne pas
     * marteler un appareil éteint ou injoignable.
     */
    fun nextDelayMs(kind: PvSourceKind, consecutiveFailures: Int): Long {
        val base = intervalMs(kind) ?: return 60_000L
        if (consecutiveFailures <= 0) return base
        val factor = 1L shl consecutiveFailures.coerceAtMost(3)
        val cap = if (isLocal(kind)) 120_000L else base * 4
        return (base * factor).coerceAtMost(cap)
    }
}

/** Fraîcheur d'un relevé : âge et état figé selon la cadence attendue. */
data class Freshness(
    val ageMs: Long,
    val frozen: Boolean,
    val ageText: String,
)

/** « 8 s », « 1 min 05 », « 4 min », « 1 h 12 ». */
fun ageText(ageMs: Long): String {
    val sec = (ageMs / 1000).coerceAtLeast(0)
    return when {
        sec < 60 -> "$sec s"
        sec < 3600 -> {
            val min = sec / 60
            val rest = sec % 60
            if (rest == 0L || min >= 10) "$min min"
            else "$min min ${rest.toString().padStart(2, '0')}"
        }
        else -> "${sec / 3600} h ${(sec % 3600 / 60).toString().padStart(2, '0')}"
    }
}

/**
 * Un relevé est « figé » quand son âge dépasse deux fois la cadence
 * attendue (avec un plancher de 30 s pour absorber les jitter).
 */
fun freshness(fetchedAtMs: Long, nowMs: Long, expectedIntervalMs: Long): Freshness {
    val age = (nowMs - fetchedAtMs).coerceAtLeast(0)
    val threshold = maxOf(2 * expectedIntervalMs, 30_000L)
    return Freshness(ageMs = age, frozen = age > threshold, ageText = ageText(age))
}

/**
 * Fusion des résultats de lecture : en cas d'échec, les dernières
 * valeurs connues sont conservées avec leur horodatage d'origine
 * (l'âge grandit, l'état figé devient visible) et l'erreur est
 * portée à côté, au lieu d'effacer la source.
 */
fun mergePvData(
    previous: List<PvConnectorData>,
    results: List<PvConnectorData>,
): List<PvConnectorData> {
    val merged = previous.associateBy { it.sourceId }.toMutableMap()
    for (result in results) {
        val old = merged[result.sourceId]
        merged[result.sourceId] = if (
            result.error != null && old != null && old.totalPowerW != null
        ) {
            old.copy(error = result.error)
        } else {
            result.copy(
                inverters = result.inverters.map {
                    if (it.originalName == null) {
                        it.copy(originalName = it.name)
                    } else {
                        it
                    }
                },
            )
        }
    }
    return merged.values.toList()
}

object PvHistoryPolicy {
    const val RETENTION_MS = 7L * 24 * 3600 * 1000

    /** Stockage : au plus un échantillon par source et par 30 s. */
    const val STORE_MIN_INTERVAL_MS = 30_000L

    /** Au-delà de 48 h, agrégation à un échantillon par 5 min. */
    const val AGGREGATE_AFTER_MS = 48L * 3600 * 1000
    const val AGGREGATE_BUCKET_MS = 5 * 60_000L
    const val MAX_SAMPLES = 30_000

    fun shouldStore(lastStoredAtMs: Long?, atMs: Long): Boolean =
        lastStoredAtMs == null || atMs - lastStoredAtMs >= STORE_MIN_INTERVAL_MS

    /**
     * Rétention 7 jours, agrégation des échantillons de plus de
     * 48 h par tranche de 5 minutes (dernier de la tranche gardé),
     * plafond global. Trié par horodatage croissant.
     */
    fun prune(samples: List<PvSample>, nowMs: Long): List<PvSample> {
        val cutoff = nowMs - RETENTION_MS
        val kept = samples.filter { it.atMs >= cutoff }.sortedBy { it.atMs }
        val aggregateBefore = nowMs - AGGREGATE_AFTER_MS
        val recent = kept.filter { it.atMs >= aggregateBefore }
        val old = kept.filter { it.atMs < aggregateBefore }
            .groupBy { it.sourceKey to (it.atMs / AGGREGATE_BUCKET_MS) }
            .values.map { bucket -> bucket.maxByOrNull { it.atMs }!! }
        return (old + recent).sortedBy { it.atMs }.takeLast(MAX_SAMPLES)
    }
}

/**
 * Découpe une série en segments continus : un trou de données plus
 * long que [gapMs] rompt la courbe au lieu d'être interpolé, ce qui
 * rend les périodes sans relevé visibles comme telles.
 */
fun curveSegments(samples: List<PvSample>, gapMs: Long): List<List<PvSample>> {
    val sorted = samples.sortedBy { it.atMs }
    if (sorted.isEmpty()) return emptyList()
    val segments = mutableListOf<MutableList<PvSample>>()
    var current = mutableListOf(sorted.first())
    for (sample in sorted.drop(1)) {
        if (sample.atMs - current.last().atMs > gapMs) {
            segments += current
            current = mutableListOf()
        }
        current += sample
    }
    segments += current
    return segments
}

/** Statistiques du jour d'une série, pour la comparaison chiffrée. */
data class PvSeriesStats(
    val lastPowerW: Double?,
    val lastAtMs: Long?,
    val maxPowerW: Double?,
    val maxAtMs: Long?,
    /** Énergie du jour rapportée par la source (dernier compteur). */
    val yieldDayKwh: Double?,
    /** Énergie intégrée depuis les échantillons (estimation). */
    val integratedKwh: Double?,
    val sampleCount: Int,
)

fun pvSeriesStats(samples: List<PvSample>, gapMs: Long): PvSeriesStats {
    val sorted = samples.sortedBy { it.atMs }
    val max = sorted.maxByOrNull { it.powerW }
    var integratedWh = 0.0
    var integrated = false
    for (segment in curveSegments(sorted, gapMs)) {
        for ((a, b) in segment.zipWithNext()) {
            val hours = (b.atMs - a.atMs) / 3_600_000.0
            if (hours > 0) {
                integratedWh += (a.powerW + b.powerW) / 2.0 * hours
                integrated = true
            }
        }
    }
    return PvSeriesStats(
        lastPowerW = sorted.lastOrNull()?.powerW,
        lastAtMs = sorted.lastOrNull()?.atMs,
        maxPowerW = max?.powerW,
        maxAtMs = max?.atMs,
        yieldDayKwh = sorted.lastOrNull { it.yieldDayKwh != null }?.yieldDayKwh,
        integratedKwh = if (integrated) integratedWh / 1000.0 else null,
        sampleCount = sorted.size,
    )
}

/** Écart entre deux sources mesurant le même champ, sur période commune. */
data class PvDeviation(
    /** (somme A − somme B) / somme B, en %. */
    val percent: Double,
    val pairs: Int,
    val meanAbsDiffW: Double,
)

/**
 * Apparie chaque échantillon de A au plus proche de B dans une
 * fenêtre de [toleranceMs], ne garde que les paires où B produit
 * plus de 50 W (le % n'a pas de sens à production quasi nulle).
 * Null si moins de 3 paires : pas assez de matière pour conclure.
 */
fun pvDeviation(
    a: List<PvSample>,
    b: List<PvSample>,
    toleranceMs: Long = 120_000L,
): PvDeviation? {
    if (a.isEmpty() || b.isEmpty()) return null
    val sortedB = b.sortedBy { it.atMs }
    var sumA = 0.0
    var sumB = 0.0
    var sumAbsDiff = 0.0
    var pairs = 0
    for (sample in a) {
        val nearest = sortedB.minByOrNull { abs(it.atMs - sample.atMs) }
            ?: continue
        if (abs(nearest.atMs - sample.atMs) > toleranceMs) continue
        if (nearest.powerW <= 50.0) continue
        sumA += sample.powerW
        sumB += nearest.powerW
        sumAbsDiff += abs(sample.powerW - nearest.powerW)
        pairs++
    }
    if (pairs < 3 || sumB <= 0) return null
    return PvDeviation(
        percent = (sumA - sumB) / sumB * 100.0,
        pairs = pairs,
        meanAbsDiffW = sumAbsDiff / pairs,
    )
}
