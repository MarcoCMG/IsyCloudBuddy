package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Historique lu dans le cloud Isypower (v0.3.12).
 *
 * Correction d'une affirmation fausse de la v0.3.11 : le cloud
 * donne bien les périodes passées, comme l'application officielle
 * (Statistiques). Le rapport `report/v2/powerStations/data`
 * accepte `timeType={day|month|year}&searchTime={date}` pour une
 * date passée, et `report/layoutPower` accepte aussi une date.
 * Notre code ne passait que la date du jour.
 *
 * Ces valeurs sont LUES, pas calculées : elles ont priorité sur
 * l'intégration locale des relevés (v0.3.11), qui devient un
 * contrôle secondaire en mode Expert. Périmètre honnête : le
 * cloud ne voit pas la production externe Deye/Hoymiles ; les
 * sources externes restent affichées séparément, jamais
 * additionnées silencieusement au total cloud.
 */

/** Rapport cloud d'une période (jour/mois/année, passée ou non). */
data class CloudPeriodReport(
    val period: Period,
    /** Valeur searchTime envoyée au cloud (2026-12-12, 2026-12, 2026). */
    val searchTime: String,
    val energy: PeriodEnergy,
    val rates: PeriodRates,
    /** Production lue dans un champ du rapport, si présent. */
    val productionReadFromField: Boolean,
    /** Noms des champs présents dans la réponse (diagnostic
     *  Expert v0.3.14 : noms seulement, aucune valeur). */
    val fieldNames: Set<String> = emptySet(),
    /** Forme de la réponse, diagnostic Expert sans valeur. */
    val shape: CloudResponseShape? = null,
) {
    /** Le cloud a répondu quelque chose d'exploitable. */
    val hasData: Boolean
        get() = listOf(
            energy.productionKwh, energy.consumptionKwh,
            energy.gridImportKwh, energy.gridExportKwh,
            energy.batteryChargeKwh, energy.batteryDischargeKwh,
            energy.evKwh, energy.consumptionFromPvKwh,
        ).any { it != null }

    /**
     * Répartition de la production (application officielle) :
     * vers la maison + vers la batterie + vers le chargeur +
     * vers le réseau. Somme à recouper avec le total.
     */
    val productionSplitKwh: Double?
        get() {
            val parts = listOf(
                energy.consumptionFromPvKwh, energy.batteryChargeKwh,
                energy.evKwh, energy.gridExportKwh,
            )
            return if (parts.all { it == null }) null
            else parts.sumOf { it ?: 0.0 }
        }

    /**
     * Répartition de la consommation maison : depuis la
     * production + depuis la batterie + depuis le réseau.
     */
    val consumptionSplitKwh: Double?
        get() {
            val parts = listOf(
                energy.consumptionFromPvKwh,
                energy.batteryDischargeKwh, energy.gridImportKwh,
            )
            return if (parts.all { it == null }) null
            else parts.sumOf { it ?: 0.0 }
        }

    /** Écart somme des répartitions − total production (kWh). */
    val productionSplitGapKwh: Double?
        get() {
            val split = productionSplitKwh ?: return null
            val total = energy.productionKwh ?: return null
            return split - total
        }

    /** Écart somme des répartitions − total consommation (kWh). */
    val consumptionSplitGapKwh: Double?
        get() {
            val split = consumptionSplitKwh ?: return null
            val total = energy.consumptionKwh ?: return null
            return split - total
        }

    /** Recoupement cohérent aux arrondis près (0,05 kWh ou 2 %). */
    fun splitCoherent(gapKwh: Double?, totalKwh: Double?): Boolean {
        if (gapKwh == null || totalKwh == null) return true
        return abs(gapKwh) <= maxOf(0.05, 0.02 * abs(totalKwh))
    }

    /** Verdict d'affichage de l'écart de répartition production. */
    enum class ProductionGapVerdict {
        COHERENT, EXPLAINED_OUT_OF_SCOPE, UNEXPLAINED,
    }

    /**
     * Écart positif expliqué (v0.3.26, capture terrain du
     * 2026-12-14, jour passé) : « Vers la batterie »
     * (storage_in) est la charge totale des batteries,
     * charge DC des panneaux Titan au sol comprise, alors
     * que Production (lue) ne couvre pas cette part hors
     * périmètre. La somme des répartitions dépasse donc le
     * total lu, d'au plus la charge batterie elle-même.
     * Compatible = panneaux Titan DC présents, écart
     * positif et au plus égal à la charge batterie
     * (tolérance d'arrondis comprise). Sinon l'écart reste
     * inexpliqué et signalé. Valeurs jamais modifiées.
     */
    fun productionGapVerdict(
        hasTitanDc: Boolean,
    ): ProductionGapVerdict {
        val gap = productionSplitGapKwh
            ?: return ProductionGapVerdict.COHERENT
        if (splitCoherent(gap, energy.productionKwh)) {
            return ProductionGapVerdict.COHERENT
        }
        val charge = energy.batteryChargeKwh ?: 0.0
        return if (hasTitanDc && gap > 0 &&
            gap <= charge + maxOf(0.05, 0.02 * abs(charge))
        ) {
            ProductionGapVerdict.EXPLAINED_OUT_OF_SCOPE
        } else {
            ProductionGapVerdict.UNEXPLAINED
        }
    }

    /**
     * Autoconsommation recalculée en contrôle, bornée 0–100 % :
     * (production − export) / production.
     */
    val selfConsumptionCheckPercent: Double?
        get() {
            val prod = energy.productionKwh ?: return null
            val exp = energy.gridExportKwh ?: return null
            if (prod <= 0.0) return null
            return ((prod - exp) / prod * 100.0).coerceIn(0.0, 100.0)
        }

    /**
     * Autonomie recalculée en contrôle, bornée 0–100 % :
     * (consommation depuis PV + décharge batterie) / consommation.
     */
    val autonomyCheckPercent: Double?
        get() {
            val cons = energy.consumptionKwh ?: return null
            val fromPv = energy.consumptionFromPvKwh ?: return null
            val discharge = energy.batteryDischargeKwh ?: return null
            if (cons <= 0.0) return null
            return ((fromPv + discharge) / cons * 100.0)
                .coerceIn(0.0, 100.0)
        }
}

/** searchTime cloud pour une période et une date d'ancrage. */
fun cloudSearchTime(period: Period, anchor: LocalDate): String =
    when (period) {
        Period.DAY, Period.TOTAL ->
            anchor.format(DateTimeFormatter.ISO_LOCAL_DATE)
        Period.MONTH ->
            anchor.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        Period.YEAR -> anchor.format(DateTimeFormatter.ofPattern("yyyy"))
    }

/** Ancre normalisée : 1er du mois pour MONTH, 1er janvier pour YEAR. */
fun normalizePeriodAnchor(period: Period, anchor: LocalDate): LocalDate =
    when (period) {
        Period.MONTH -> anchor.withDayOfMonth(1)
        Period.YEAR -> anchor.withDayOfYear(1)
        else -> anchor
    }

/**
 * Borne de navigation des périodes passées : jamais après la
 * période courante. Le passé lointain reste navigable ; si le
 * cloud ne répond rien, l'écran affiche l'état vide honnête.
 */
fun clampPeriodAnchor(
    period: Period,
    anchor: LocalDate,
    today: LocalDate,
): LocalDate {
    val normalized = normalizePeriodAnchor(period, anchor)
    val current = normalizePeriodAnchor(period, today)
    return if (normalized.isAfter(current)) current else normalized
}

/** Ancre précédente/suivante selon la période (jour/mois/année). */
fun shiftPeriodAnchor(
    period: Period,
    anchor: LocalDate,
    steps: Long,
): LocalDate = when (period) {
    Period.MONTH -> anchor.plusMonths(steps)
    Period.YEAR -> anchor.plusYears(steps)
    else -> anchor.plusDays(steps)
}

/** Vrai si l'ancre désigne la période courante. */
fun isCurrentPeriod(
    period: Period,
    anchor: LocalDate,
    today: LocalDate,
): Boolean = normalizePeriodAnchor(period, anchor) ==
    normalizePeriodAnchor(period, today)

/** Un point de la courbe du jour lue dans le cloud (layoutPower). */
data class CloudCurvePoint(
    val atMs: Long,
    val pvW: Double? = null,
    /** Signé : positif = charge, négatif = décharge (convention app). */
    val batteryW: Double? = null,
    val evW: Double? = null,
    val consumptionW: Double? = null,
    /** Signé : positif = import, négatif = export. */
    val gridW: Double? = null,
    val socPercent: Double? = null,
    /** Canaux ct bruts du point (ct1/ct2/ct3, W), v0.3.48 :
     *  sondes A/B/C du Smart Meter, rôles appliqués à
     *  l'affichage selon le réglage mono/tri. */
    val channelsW: Map<String, Double> = emptyMap(),
    /** Champ réseau direct de la ligne, avant somme des
     *  pinces (comptage Linky en mono si ct1 absent). */
    val directGridW: Double? = null,
)

/** Courbe du jour lue dans le cloud Isypower, périmètre Isypower. */
data class CloudDayCurve(
    val dateIso: String,
    val points: List<CloudCurvePoint>,
    /** Lignes brutes reçues du cloud (diagnostic Expert). */
    val rowCount: Int = points.size,
    /** Noms des champs présents (diagnostic Expert, noms seuls). */
    val fieldNames: Set<String> = emptySet(),
    /** SOC par batterie si le cloud le ventile (clé deviceId
     *  inconnu côté cloud : clé = rang stable « batterie-1 »…
     *  seulement si des séries distinctes sont présentes). */
    val socSeriesByKey: Map<String, List<Pair<Long, Double>>> =
        emptyMap(),
    /** Forme de la réponse, diagnostic Expert sans valeur. */
    val shape: CloudResponseShape? = null,
    /** Canaux extra présents (pv1..pv4, ct2, ct3…), v0.3.17. */
    val channelsPresent: Set<String> = emptySet(),
    /** Descripteur de la série `val` (data.name/key/unit),
     *  lu tel quel ; null si absent. */
    val seriesDescriptor: String? = null,
    /** Min/max du jour par canal extra (diagnostic, v0.3.47). */
    val channelStats: Map<String, Pair<Double, Double>> =
        emptyMap(),
) {
    val hasData: Boolean
        get() = points.any {
            it.pvW != null || it.batteryW != null || it.evW != null ||
                it.consumptionW != null || it.gridW != null ||
                it.socPercent != null
        }
    val hasSoc: Boolean get() = points.any { it.socPercent != null }
}


/**
 * Forme d'une réponse cloud pour le diagnostic Expert
 * (v0.3.15) : clés et types seulement, code/msg d'enveloppe,
 * noms de canaux `extra[].pv`. Jamais de numéro de série,
 * jamais de valeur de télémétrie : les clés/noms ressemblant
 * à un identifiant (longue suite de chiffres) sont écartés
 * à la construction côté parseur.
 */
data class CloudResponseShape(
    val code: String? = null,
    val msg: String? = null,
    val rootKeys: Map<String, String> = emptyMap(),
    val dataKeys: Map<String, String> = emptyMap(),
    val rowCount: Int = 0,
    val rowKeys: Map<String, String> = emptyMap(),
    val extraKeys: Map<String, String> = emptyMap(),
    val extraPvNames: Set<String> = emptySet(),
)

/** Délai maximal d'une lecture historique cloud (v0.3.15). */
const val CLOUD_HISTORY_TIMEOUT_MS: Long = 20_000L

/**
 * État distinct d'une lecture historique pour le diagnostic
 * (v0.3.15) : jamais lancé / en cours depuis Xs / terminé
 * (avec ou sans données) / erreur. Avant, tout se résumait
 * à « en attente », indiscernable.
 */
fun cloudLoadState(
    hasEntry: Boolean,
    hasData: Boolean,
    message: String?,
    loading: Boolean,
    loadingSinceMs: Long?,
    nowMs: Long,
): String = when {
    loading -> {
        val since = loadingSinceMs?.let {
            maxOf(0L, (nowMs - it) / 1000L)
        }
        if (since != null) "en cours depuis ${since}s"
        else "en cours"
    }
    !hasEntry -> "jamais lancé"
    hasData -> "terminé OK"
    message != null && message.contains("délai", ignoreCase = true) ->
        "erreur délai dépassé"
    message != null -> "terminé vide ou erreur"
    else -> "terminé vide"
}

/**
 * Diagnostic déplié par défaut seulement en cas d'erreur
 * ou de vide (v0.3.18, retour terrain : le gros message
 * s'affichait tous les jours alors que tout allait bien ;
 * v0.3.26 : un écart de recoupement des répartitions ne
 * déplie plus le bloc — rapport et courbe « terminé OK »
 * = ligne discrète repliée, quel que soit le jour, l'écart
 * étant expliqué sur la carte elle-même). Lecture en
 * cours : discret aussi. [reportExpected] /
 * [curveExpected] : la carte concernée attend-elle cette
 * lecture (Bilan : les deux ; courbe Production : courbe
 * seule).
 */
fun cloudDiagnosticExpandedByDefault(
    reportExpected: Boolean,
    reportState: String,
    curveExpected: Boolean,
    curveState: String,
): Boolean {
    fun bad(state: String) =
        state.startsWith("terminé vide") ||
            state.startsWith("erreur") ||
            state == "jamais lancé"
    return (reportExpected && bad(reportState)) ||
        (curveExpected && bad(curveState))
}

/**
 * Ligne de diagnostic ciblée historique cloud (v0.3.14, Expert,
 * copiable) : période, searchTime envoyé, réussite ou message,
 * noms des champs présents et nombre de lignes de courbe.
 * Aucun numéro de série, aucun identifiant de centrale, aucune
 * valeur de télémétrie.
 */
fun cloudHistoryDiagnostic(
    period: Period,
    searchTime: String,
    report: CloudPeriodReport?,
    reportMessage: String?,
    curve: CloudDayCurve?,
    curveMessage: String?,
    reportState: String? = null,
    curveState: String? = null,
): String {
    fun keys(map: Map<String, String>): String =
        map.entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}:${it.value}" }
            .ifEmpty { "aucune" }
    fun shapePart(shape: CloudResponseShape?): String {
        if (shape == null) return "forme=non reçue"
        val code = shape.code?.let { " code=$it" } ?: ""
        val msg = shape.msg?.takeIf { it.isNotBlank() }
            ?.let { " msg=«${it.take(60)}»" } ?: ""
        val extraPv = shape.extraPvNames.sorted()
            .joinToString(",").ifEmpty { "aucun" }
        return "forme[$code$msg racine=${keys(shape.rootKeys)}" +
            " data=${keys(shape.dataKeys)}" +
            " lignes=${shape.rowCount}" +
            " ligne=${keys(shape.rowKeys)}" +
            " extra=${keys(shape.extraKeys)}" +
            " pvExtra=$extraPv]"
    }
    val rState = reportState ?: when {
        report != null && report.hasData -> "terminé OK"
        reportMessage != null -> "terminé vide ou erreur"
        else -> "jamais lancé ou en cours (état non transmis)"
    }
    val cState = curveState ?: when {
        curve != null && curve.hasData -> "terminé OK"
        curveMessage != null -> "terminé vide ou erreur"
        else -> "jamais lancé ou en cours (état non transmis)"
    }
    val reportPart = "rapport[état=$rState" +
        (reportMessage?.let { " message=«$it»" } ?: "") +
        " " + shapePart(report?.shape) + "]"
    val curvePart = "courbe[état=$cState" +
        (curveMessage?.let { " message=«$it»" } ?: "") +
        " points=${curve?.points?.size ?: 0}" +
        " " + shapePart(curve?.shape) + "]"
    return "IsyCloudBuddy historique cloud — période=" +
        "${period.name} searchTime=$searchTime ; $reportPart ; " +
        curvePart
}

/**
 * Cache historique cloud (v0.3.14) : un succès est conservé pour
 * la session ; un vide ou un échec n'est jamais figé — il peut
 * être relu après [EMPTY_CACHE_TTL_MS] ou sur demande explicite.
 * Avant : la première réponse vide/échec restait affichée toute
 * la session, même après retour du réseau.
 */
const val EMPTY_CACHE_TTL_MS: Long = 2 * 60_000L

fun cloudCacheUsable(
    hasData: Boolean,
    fetchedAtMs: Long,
    nowMs: Long,
    force: Boolean = false,
): Boolean = when {
    force -> false
    hasData -> true
    else -> nowMs - fetchedAtMs < EMPTY_CACHE_TTL_MS
}

/**
 * Source du graphique « Puissances du jour » (v0.3.25) : historique
 * LOCAL accumulé quand l'application tourne, ou courbe lue dans le
 * cloud Isypower (complète même application fermée, périmètre
 * Isypower). Choix persisté entre lancements.
 */
enum class DayCurveSource { LOCAL, CLOUD }

fun encodeDayCurveSource(source: DayCurveSource): String =
    source.name.lowercase()

fun decodeDayCurveSource(text: String?): DayCurveSource =
    if (text.equals("cloud", ignoreCase = true)) {
        DayCurveSource.CLOUD
    } else {
        DayCurveSource.LOCAL
    }

/**
 * Source effective : sans compte Isypower (ou en démo), le cloud
 * n'existe pas pour ce graphique, le local fait foi même si le
 * choix persisté dit Cloud (le choix n'est pas effacé pour autant).
 */
fun effectiveDayCurveSource(
    saved: DayCurveSource,
    cloudAvailable: Boolean,
): DayCurveSource =
    if (cloudAvailable) saved else DayCurveSource.LOCAL

/**
 * Correspondance segment du sélecteur → source (v0.3.27, bug
 * signalé : la vue Cloud nommait les appareils locaux et la vue
 * Local ne nommait aucune source, impression d'inversion).
 * Segment 0 = Local, segment 1 = Cloud, partout, testé.
 */
fun dayCurveSourceForSegment(index: Int): DayCurveSource =
    if (index == 1) DayCurveSource.CLOUD else DayCurveSource.LOCAL

fun dayCurveSegmentForSource(source: DayCurveSource): Int =
    if (source == DayCurveSource.CLOUD) 1 else 0

/**
 * Périmètre nommé de chaque vue, sans inversion possible :
 * - Local : historique accumulé application ouverte, sources
 *   externes/locales INCLUSES et nommées ici (et seulement ici).
 * - Cloud : périmètre Isypower uniquement ; les sources
 *   externes/locales ne sont pas nommées dans cette vue, elles
 *   appartiennent à la vue Local.
 */
fun dayCurveScopeText(
    source: DayCurveSource,
    externalSourceLabels: List<String>,
): String = when (source) {
    DayCurveSource.LOCAL -> buildString {
        append(
            "Historique local : relevés enregistrés quand " +
                "l'application est ouverte, toutes sources " +
                "confondues",
        )
        if (externalSourceLabels.isNotEmpty()) {
            append(
                ", sources incluses : Isypower, " +
                    externalSourceLabels.joinToString(", "),
            )
        }
        append(".")
    }
    DayCurveSource.CLOUD ->
        "Lu dans le cloud Isypower : journée complète, même " +
            "application fermée, périmètre Isypower uniquement. " +
            "Vos sources externes et locales ne sont pas dans " +
            "cette courbe : elles sont dans la vue Local."
}

/**
 * Cache de la courbe cloud du jour (v0.3.25) : un jour passé ne
 * change plus (succès conservé, vide relu après TTL, comme
 * [cloudCacheUsable]) ; le jour COURANT évolue, son cache expire
 * à la cadence de rafraîchissement cloud réglée (plancher 3 min,
 * comme le poll cloud) pour ne jamais servir une courbe périmée
 * ni boucler sur les requêtes.
 */
fun cloudDayCurveCacheUsable(
    isToday: Boolean,
    hasData: Boolean,
    fetchedAtMs: Long,
    nowMs: Long,
    refreshMinutes: Int,
    force: Boolean = false,
): Boolean {
    if (force) return false
    if (!isToday) {
        return cloudCacheUsable(hasData, fetchedAtMs, nowMs)
    }
    val ttlMs = if (hasData) {
        refreshMinutes.coerceAtLeast(3) * 60_000L
    } else {
        EMPTY_CACHE_TTL_MS
    }
    return nowMs - fetchedAtMs < ttlMs
}
