package fr.sos82.isycloudbuddy.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.max
import kotlinx.serialization.Serializable

/**
 * Tarifs d'électricité : Base / HP-HC / Tempo, prix éditables.
 *
 * Honnêteté des chiffres : le cloud Isypower ne fournit que des énergies
 * de période (jour/mois/année/total), jamais la répartition HP/HC ou par
 * couleur Tempo. Le coût d'une période est donc calculé de deux façons,
 * toujours libellées dans l'interface :
 * 1. **Relevé local** : intégration des échantillons horodatés accumulés
 *    par l'application (puissance réseau toutes les ~3 min quand elle
 *    tourne, toutes les ~15 min en arrière-plan). Chaque intervalle est
 *    découpé aux frontières tarifaires (début/fin HC, 6 h Tempo,
 *    minuit) et valorisé au prix en vigueur. Précis pour la part
 *    couverte ; la couverture est affichée.
 * 2. **Estimation** : énergies cloud de la période réparties selon les
 *    parts observées dans l'historique local quand il existe, sinon
 *    selon la durée théorique des plages HC (et, pour Tempo, les quotas
 *    annuels de jours par couleur). Jamais présentée comme un relevé.
 *
 * Journée Tempo : de 6 h à 6 h le lendemain, couleur annoncée la veille.
 * Avant 6 h, la couleur en vigueur est celle de la veille.
 *
 * Heures super creuses (optionnelles, désactivées par défaut) : un
 * troisième poste, prix unique et plage entièrement éditables,
 * prioritaire sur Base / HP / HC pendant sa plage. En Tempo, ce prix
 * unique remplace aussi le prix de la couleur pendant la plage
 * (libellé unique « Super creuses », pas de découpage par couleur :
 * le prix saisi ne dépend pas de la couleur, et il reste connu même
 * si la couleur du jour est inconnue). Sans activation, aucun
 * chiffre ne change.
 */

enum class ContractType(val label: String) {
    BASE("Base"),
    HPHC("HP / HC"),
    TEMPO("Tempo"),
}

enum class TempoColor(val label: String) {
    BLUE("Bleu"),
    WHITE("Blanc"),
    RED("Rouge"),
}

/** Plage d'heures creuses en minutes depuis minuit ; enroulée si fin ≤ début. */
@Serializable
data class HcRange(val startMinute: Int, val endMinute: Int) {
    fun contains(minuteOfDay: Int): Boolean = if (endMinute > startMinute) {
        minuteOfDay in startMinute until endMinute
    } else {
        minuteOfDay >= startMinute || minuteOfDay < endMinute
    }

    val durationMinutes: Int
        get() = if (endMinute > startMinute) endMinute - startMinute
        else 1440 - startMinute + endMinute

    fun label(): String = "${formatMinute(startMinute)} – ${formatMinute(endMinute)}"

    companion object {
        fun formatMinute(minute: Int): String {
            val m = ((minute % 1440) + 1440) % 1440
            return "%d h %02d".format(m / 60, m % 60)
        }
    }
}

@Serializable
data class TariffSettings(
    val contract: ContractType = ContractType.BASE,
    /** Prix TTC €/kWh. Valeurs par défaut : grille de référence datée. */
    val basePrice: Double = TariffDefaults.BASE,
    val hpPrice: Double = TariffDefaults.HP,
    val hcPrice: Double = TariffDefaults.HC,
    val tempoBlueHp: Double = TariffDefaults.TEMPO_BLUE_HP,
    val tempoBlueHc: Double = TariffDefaults.TEMPO_BLUE_HC,
    val tempoWhiteHp: Double = TariffDefaults.TEMPO_WHITE_HP,
    val tempoWhiteHc: Double = TariffDefaults.TEMPO_WHITE_HC,
    val tempoRedHp: Double = TariffDefaults.TEMPO_RED_HP,
    val tempoRedHc: Double = TariffDefaults.TEMPO_RED_HC,
    /** Prix de revente / injection €/kWh. */
    val feedInPrice: Double = TariffDefaults.FEED_IN,
    /**
     * Plages HC du contrat HP/HC, jusqu'à 2 (nuit + jour, v0.3.11).
     * Ce jeu est celui de l'hiver quand les saisons sont activées,
     * et le jeu unique sinon (migration douce : les réglages
     * existants, une seule plage, restent valides tels quels).
     */
    val hcRanges: List<HcRange> = listOf(HcRange(22 * 60, 6 * 60)),
    /** Plages HC Tempo : 22 h – 6 h, fixes dans l'offre, éditables par prudence. */
    val tempoHcRanges: List<HcRange> = listOf(HcRange(22 * 60, 6 * 60)),
    /** Couleurs saisies manuellement (secours si l'API est injoignable), clé ISO date. */
    val manualTempoColors: Map<String, TempoColor> = emptyMap(),
    /**
     * Horaires HC distincts été / hiver (v0.3.11) : de plus en plus
     * de contrats HP/HC ont des HC de jour et des horaires qui
     * changent selon la saison. Désactivé par défaut : les jeux
     * ci-dessus s'appliquent toute l'année, comme avant.
     */
    val hcSeasonalEnabled: Boolean = false,
    /** Plages HC d'été HP/HC ; vide = mêmes plages que l'hiver. */
    val hcRangesSummer: List<HcRange> = emptyList(),
    /** Plages HC d'été Tempo ; vide = mêmes plages que l'hiver. */
    val tempoHcRangesSummer: List<HcRange> = emptyList(),
    /** Début de l'été (mois/jour), défaut 1er avril. */
    val summerStartMonth: Int = 4,
    val summerStartDay: Int = 1,
    /** Début de l'hiver (mois/jour), défaut 1er novembre. */
    val winterStartMonth: Int = 11,
    val winterStartDay: Int = 1,
    /**
     * Heures super creuses : poste optionnel, désactivé par défaut.
     * Migration douce : les réglages enregistrés avant ce poste ne
     * portent pas ces champs et se relisent désactivés, chiffres
     * inchangés. Prix et plage ci-dessous ne sont que des valeurs
     * de départ affichées à l'activation, à ajuster selon le
     * contrat (aucun équivalent dans la grille réglementée).
     */
    val superOffPeakEnabled: Boolean = false,
    /** Prix super creuses TTC €/kWh, éditable. */
    val superOffPeakPrice: Double = TariffDefaults.SUPER_OFF_PEAK,
    /** Plage super creuses éditable ; peut traverser minuit. */
    val superOffPeakRange: HcRange = HcRange(2 * 60, 4 * 60),
    /**
     * Abonnement mensuel TTC en €/mois, éditable (v0.3.65).
     * Défaut 0 : comportement et chiffres strictement inchangés.
     * Proratisé au jour dans le coût du jour et le Bilan.
     */
    val subscriptionMonthlyEur: Double = 0.0,
) {
    fun tempoPrice(color: TempoColor, hc: Boolean): Double = when (color) {
        TempoColor.BLUE -> if (hc) tempoBlueHc else tempoBlueHp
        TempoColor.WHITE -> if (hc) tempoWhiteHc else tempoWhiteHp
        TempoColor.RED -> if (hc) tempoRedHc else tempoRedHp
    }

    /** Saison en vigueur un jour donné (règle affichée dans l'app). */
    fun seasonAt(date: LocalDate): HcSeason {
        if (!hcSeasonalEnabled) return HcSeason.WINTER
        val summerStart = monthDay(summerStartMonth, summerStartDay)
        val winterStart = monthDay(winterStartMonth, winterStartDay)
        val today = date.monthValue * 100 + date.dayOfMonth
        val summer = if (summerStart <= winterStart) {
            today in summerStart until winterStart
        } else {
            today >= summerStart || today < winterStart
        }
        return if (summer) HcSeason.SUMMER else HcSeason.WINTER
    }

    private fun monthDay(month: Int, day: Int): Int =
        month.coerceIn(1, 12) * 100 + day.coerceIn(1, 31)

    /** Plages HC applicables un jour donné, selon contrat et saison. */
    fun hcRangesAt(date: LocalDate): List<HcRange> {
        val summer = seasonAt(date) == HcSeason.SUMMER
        return when {
            contract == ContractType.TEMPO ->
                if (summer && tempoHcRangesSummer.isNotEmpty()) {
                    tempoHcRangesSummer
                } else {
                    tempoHcRanges
                }
            summer && hcRangesSummer.isNotEmpty() -> hcRangesSummer
            else -> hcRanges
        }
    }

    fun isHcAt(dateTime: LocalDateTime): Boolean {
        val minute = dateTime.hour * 60 + dateTime.minute
        return hcRangesAt(dateTime.toLocalDate()).any { it.contains(minute) }
    }

    /** Compatibilité : saison du jour courant. */
    fun isHcAt(time: LocalTime): Boolean =
        isHcAt(LocalDateTime.of(LocalDate.now(), time))

    /** Minutes HC par jour (union des plages, sans double compte). */
    fun hcMinutesPerDay(date: LocalDate): Int =
        hcUnionMinutes(hcRangesAt(date))

    /** Part théorique des HC dans une journée (0..1), pour l'estimation. */
    fun hcDayShare(date: LocalDate = LocalDate.now()): Double =
        hcMinutesPerDay(date) / 1440.0

    /**
     * Erreur de saisie super creuses, ou null si la configuration
     * est utilisable (ou désactivée). Début = fin est refusé : la
     * plage vaudrait 24 h, ce qui n'est jamais l'intention. Le
     * chevauchement avec les HC n'est pas une erreur : le prix
     * super creuses y est prioritaire, c'est le but du poste.
     */
    fun superOffPeakError(): String? {
        if (!superOffPeakEnabled) return null
        val range = superOffPeakRange
        return when {
            range.startMinute !in 0..1439 ||
                range.endMinute !in 0..1439 ->
                "Plage super creuses invalide : choisissez des " +
                    "heures entre 00:00 et 23:59."
            range.startMinute == range.endMinute ->
                "Le début et la fin des super creuses sont " +
                    "identiques : choisissez deux heures distinctes."
            !superOffPeakPrice.isFinite() || superOffPeakPrice < 0.0 ->
                "Le prix des super creuses doit être un nombre " +
                    "positif ou nul."
            else -> null
        }
    }

    /**
     * Plage super creuses active, ou null si le poste est
     * désactivé ou invalide. Fonction pure, exposée pour les
     * usages futurs (modèles de programmes batterie : proposer
     * une charge sur cette plage) sans relire les champs bruts.
     */
    fun activeSuperOffPeakRange(): HcRange? =
        if (superOffPeakEnabled && superOffPeakError() == null) {
            superOffPeakRange
        } else {
            null
        }

    fun isSuperOffPeakAt(dateTime: LocalDateTime): Boolean {
        val range = activeSuperOffPeakRange() ?: return false
        return range.contains(dateTime.hour * 60 + dateTime.minute)
    }

    /** Minutes super creuses par jour (0 si désactivé ou invalide). */
    fun superOffPeakMinutesPerDay(): Int =
        activeSuperOffPeakRange()?.durationMinutes ?: 0

    /**
     * Minutes de chevauchement entre la plage super creuses et
     * les plages HC applicables un jour donné (contrat et saison).
     * À titre d'information dans les Réglages : pendant ce
     * chevauchement, le prix super creuses remplace le prix HC.
     */
    fun superOffPeakOverlapHcMinutes(date: LocalDate): Int {
        val range = activeSuperOffPeakRange() ?: return 0
        if (contract == ContractType.BASE) return 0
        val hcRanges = hcRangesAt(date)
        return (0 until 1440).count { minute ->
            range.contains(minute) &&
                hcRanges.any { it.contains(minute) }
        }
    }
}

enum class HcSeason(val label: String) {
    SUMMER("Été"),
    WINTER("Hiver"),
}

/** Minutes couvertes par l'union des plages (chevauchements fusionnés). */
fun hcUnionMinutes(ranges: List<HcRange>): Int {
    val covered = BooleanArray(1440)
    for (range in ranges) {
        for (minute in 0 until 1440) {
            if (range.contains(minute)) covered[minute] = true
        }
    }
    return covered.count { it }
}

/** Vrai si deux plages se chevauchent (à signaler, jamais compté double). */
fun hcRangesOverlap(ranges: List<HcRange>): Boolean =
    ranges.sumOf { it.durationMinutes } > hcUnionMinutes(ranges)

/** « 10 h », « 9 h 30 » pour le total HC quotidien. */
fun hcTotalLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0) "$h h" else "$h h %02d".format(m)
}

/**
 * Grille de référence par défaut. Voir REFERENCE_LABEL pour la source et
 * la date ; l'utilisateur peut tout modifier dans les Réglages.
 * Mise à jour possible depuis l'open data officiel de la CRE (CSV
 * publics, bouton dans les Réglages) ; édition manuelle toujours libre.
 */
object TariffDefaults {
    // Tarif réglementé EDF en vigueur depuis le 1er août 2026
    // (délibération CRE n° 2026-147 du 15 juillet 2026), prix TTC.
    // Base : 0,1985 €/kWh de 9 à 36 kVA (0,2001 en 3-6 kVA).
    const val REFERENCE_LABEL =
        "Grille de référence : tarif réglementé EDF depuis le 1er août 2026 (TTC)"
    const val BASE = 0.1985
    const val HP = 0.2142
    const val HC = 0.1589
    const val TEMPO_BLUE_HP = 0.1654
    const val TEMPO_BLUE_HC = 0.1356
    const val TEMPO_WHITE_HP = 0.1921
    const val TEMPO_WHITE_HC = 0.1536
    const val TEMPO_RED_HP = 0.7295
    const val TEMPO_RED_HC = 0.1615
    // Super creuses : pas d'équivalent réglementé, valeur de
    // départ seulement, affichée à l'activation et à ajuster
    // selon votre contrat. Poste désactivé par défaut.
    const val SUPER_OFF_PEAK = 0.10
    // Revente du surplus : 0,04 €/kWh pour les contrats raccordés avant
    // le 5 juin 2026, 0,011 €/kWh HT pour les nouveaux (arrêté du
    // 1er juin 2026). À ajuster selon votre contrat OA.
    const val FEED_IN = 0.04
}

/** Date Tempo en vigueur à un instant (journée 6 h → 6 h). */
fun tempoDateAt(instant: Instant, zone: ZoneId): LocalDate {
    val local = LocalDateTime.ofInstant(instant, zone)
    return if (local.hour < 6) local.toLocalDate().minusDays(1) else local.toLocalDate()
}

/** Libellé du poste super creuses dans les découpages de coûts. */
const val SUPER_OFF_PEAK_LABEL = "Super creuses"

data class PriceNow(
    val priceEurKwh: Double?,
    /** Ex. « Tempo rouge · HP », « HP », « HC », « Base », « Super creuses ». */
    val label: String,
    /** Vrai si l'instant est dans une plage HC (super creuses comprises ou non). */
    val isHc: Boolean,
    val tempoColor: TempoColor? = null,
    /** Couleur Tempo inconnue (API injoignable et pas de saisie manuelle). */
    val tempoUnknown: Boolean = false,
    /** Vrai si le poste super creuses, prioritaire, s'applique. */
    val isSuperOffPeak: Boolean = false,
)

/**
 * Prix en vigueur à un instant. [tempoColors] : couleurs connues par date
 * Tempo (API + cache + saisie manuelle fusionnés par l'appelant).
 */
fun priceAt(
    settings: TariffSettings,
    instant: Instant,
    zone: ZoneId,
    tempoColors: Map<LocalDate, TempoColor>,
): PriceNow {
    val local = LocalDateTime.ofInstant(instant, zone)
    // Super creuses prioritaires sur tous les autres postes,
    // Tempo compris : prix unique saisi, connu même si la
    // couleur Tempo du jour est inconnue.
    if (settings.isSuperOffPeakAt(local)) {
        return PriceNow(
            settings.superOffPeakPrice,
            SUPER_OFF_PEAK_LABEL,
            isHc = settings.contract != ContractType.BASE &&
                settings.isHcAt(local),
            tempoColor = if (settings.contract == ContractType.TEMPO) {
                tempoColors[tempoDateAt(instant, zone)]
            } else {
                null
            },
            isSuperOffPeak = true,
        )
    }
    return when (settings.contract) {
        ContractType.BASE ->
            PriceNow(settings.basePrice, "Base", isHc = false)
        ContractType.HPHC -> {
            val hc = settings.isHcAt(local)
            PriceNow(
                if (hc) settings.hcPrice else settings.hpPrice,
                if (hc) "HC" else "HP",
                isHc = hc,
            )
        }
        ContractType.TEMPO -> {
            val hc = settings.isHcAt(local)
            val color = tempoColors[tempoDateAt(instant, zone)]
            if (color == null) {
                PriceNow(
                    null,
                    "Tempo · couleur inconnue",
                    isHc = hc,
                    tempoUnknown = true,
                )
            } else {
                PriceNow(
                    settings.tempoPrice(color, hc),
                    "Tempo ${color.label.lowercase()} · ${if (hc) "HC" else "HP"}",
                    isHc = hc,
                    tempoColor = color,
                )
            }
        }
    }
}

/** Répartition d'énergie importée par poste tarifaire, en kWh. */
data class TariffBreakdown(
    /** Clé = libellé du poste (« HP », « HC », « Tempo rouge · HP »…). */
    val importKwhByPost: Map<String, Double> = emptyMap(),
    val importKwh: Double = 0.0,
    val exportKwh: Double = 0.0,
    val productionKwh: Double = 0.0,
    /** Coût import € ; null si une part est en couleur Tempo inconnue. */
    val importCostEur: Double? = 0.0,
    val unknownColorKwh: Double = 0.0,
    /** Durée effectivement couverte par les échantillons, en ms. */
    val coveredMs: Long = 0L,
    /** Étendue totale demandée, en ms. */
    val spanMs: Long = 0L,
) {
    val coverage: Double get() = if (spanMs > 0) coveredMs.toDouble() / spanMs else 0.0

    /** Prix moyen pondéré de l'import €/kWh, si calculable. */
    val averageImportPrice: Double?
        get() = if (importCostEur != null && importKwh > 0.001) {
            importCostEur / importKwh
        } else {
            null
        }
}

/**
 * Intègre les échantillons locaux entre [fromMs] et [toMs] (bornes
 * incluses/exclues) : trapèzes sur la puissance réseau, découpés aux
 * frontières tarifaires. Un trou de plus de [maxGapMs] entre deux
 * échantillons n'est pas intégré (couverture réduite, jamais inventée).
 */
fun integrateSamples(
    samples: List<HistorySample>,
    settings: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    zone: ZoneId,
    fromMs: Long,
    toMs: Long,
    maxGapMs: Long = 20 * 60_000L,
): TariffBreakdown {
    val sorted = samples
        .filter { it.atMs in fromMs..toMs }
        .sortedBy { it.atMs }
    if (sorted.size < 2 || toMs <= fromMs) {
        return TariffBreakdown(spanMs = max(0L, toMs - fromMs))
    }
    val byPost = linkedMapOf<String, Double>()
    var importKwh = 0.0
    var exportKwh = 0.0
    var productionKwh = 0.0
    var cost = 0.0
    var unknownKwh = 0.0
    var coveredMs = 0L

    for (i in 0 until sorted.size - 1) {
        val a = sorted[i]
        val b = sorted[i + 1]
        val dtMs = b.atMs - a.atMs
        if (dtMs <= 0 || dtMs > maxGapMs) continue
        // Puissances moyennes du trapèze (W).
        val gridA = a.gridPowerW ?: continue
        val gridB = b.gridPowerW ?: continue
        val importW = (max(0.0, gridA) + max(0.0, gridB)) / 2.0
        val exportW = (max(0.0, -gridA) + max(0.0, -gridB)) / 2.0
        val pvW = ((a.pvPowerW ?: 0.0) + (b.pvPowerW ?: 0.0)) / 2.0

        // Découpage aux frontières tarifaires dans l'intervalle.
        var cursor = a.atMs
        while (cursor < b.atMs) {
            val nextBoundary = nextTariffBoundaryMs(cursor, settings, zone)
            val segmentEnd = minOf(b.atMs, nextBoundary)
            if (segmentEnd <= cursor) break
            val hours = (segmentEnd - cursor) / 3_600_000.0
            val segImport = importW * hours / 1000.0
            val price = priceAt(settings, Instant.ofEpochMilli(cursor), zone, tempoColors)
            importKwh += segImport
            exportKwh += exportW * hours / 1000.0
            productionKwh += pvW * hours / 1000.0
            if (price.priceEurKwh != null) {
                cost += segImport * price.priceEurKwh
                byPost[price.label] = (byPost[price.label] ?: 0.0) + segImport
            } else {
                unknownKwh += segImport
                byPost[price.label] = (byPost[price.label] ?: 0.0) + segImport
            }
            coveredMs += segmentEnd - cursor
            cursor = segmentEnd
        }
    }
    return TariffBreakdown(
        importKwhByPost = byPost,
        importKwh = importKwh,
        exportKwh = exportKwh,
        productionKwh = productionKwh,
        importCostEur = if (unknownKwh > 0.0005) null else cost,
        unknownColorKwh = unknownKwh,
        coveredMs = coveredMs,
        spanMs = toMs - fromMs,
    )
}

/** Prochain instant > [fromMs] où le poste tarifaire peut changer. */
fun nextTariffBoundaryMs(fromMs: Long, settings: TariffSettings, zone: ZoneId): Long {
    val from = LocalDateTime.ofInstant(Instant.ofEpochMilli(fromMs), zone)
    val candidates = mutableListOf<LocalDateTime>()
    for (dayOffset in 0..1) {
        val date = from.toLocalDate().plusDays(dayOffset.toLong())
        candidates += date.atStartOfDay() // minuit : aussi bascule de saison
        candidates += date.atTime(6, 0) // frontière de journée Tempo
        if (settings.contract != ContractType.BASE) {
            // Plages du jour candidat : en saison été, ce sont les
            // plages d'été qui bornent les segments de ce jour-là.
            for (range in settings.hcRangesAt(date)) {
                candidates += date.atTime(range.startMinute / 60, range.startMinute % 60)
                candidates += date.atTime(range.endMinute / 60, range.endMinute % 60)
            }
        }
        // Frontières super creuses, quel que soit le contrat
        // (Base compris) ; aucune si le poste est désactivé.
        settings.activeSuperOffPeakRange()?.let { range ->
            candidates += date.atTime(range.startMinute / 60, range.startMinute % 60)
            candidates += date.atTime(range.endMinute / 60, range.endMinute % 60)
        }
    }
    return candidates
        .map { it.atZone(zone).toInstant().toEpochMilli() }
        .filter { it > fromMs }
        .minOrNull() ?: (fromMs + 3_600_000L)
}

/**
 * Prochain changement effectif de poste tarifaire (v0.3.11) :
 * instant + poste qui commencera. Les frontières sans changement
 * (minuit en Base, bascule de saison à plages identiques…) sont
 * sautées. Null en Base sans super creuses (prix unique).
 */
fun nextTariffChange(
    settings: TariffSettings,
    instant: Instant,
    zone: ZoneId,
    tempoColors: Map<LocalDate, TempoColor>,
): Pair<Long, PriceNow>? {
    if (settings.contract == ContractType.BASE &&
        settings.activeSuperOffPeakRange() == null
    ) {
        return null
    }
    val current = priceAt(settings, instant, zone, tempoColors)
    var cursor = instant.toEpochMilli()
    repeat(12) {
        val boundary = nextTariffBoundaryMs(cursor, settings, zone)
        val next = priceAt(
            settings, Instant.ofEpochMilli(boundary + 60_000L),
            zone, tempoColors,
        )
        if (next.label != current.label ||
            next.priceEurKwh != current.priceEurKwh
        ) {
            return boundary to next
        }
        cursor = boundary
    }
    return null
}

/**
 * Estimation du coût d'import d'une période à partir des énergies cloud,
 * quand le relevé local ne couvre pas assez. Répartition :
 * - si [observed] (intégration locale, même partielle) contient de
 *   l'import, ses parts par poste sont appliquées au total cloud ;
 * - sinon parts théoriques : HC selon la durée des plages, Tempo selon
 *   les quotas annuels (300 bleus / 43 blancs / 22 rouges).
 * Le libellé de méthode est renvoyé pour être affiché tel quel.
 */
data class CostEstimate(
    val breakdown: TariffBreakdown,
    val methodLabel: String,
)

fun estimatePeriodCost(
    cloudImportKwh: Double,
    cloudExportKwh: Double,
    cloudProductionKwh: Double,
    settings: TariffSettings,
    observed: TariffBreakdown?,
    /** Jour de référence pour la part HC théorique (saison). */
    referenceDate: LocalDate = LocalDate.now(),
): CostEstimate {
    val superRange = settings.activeSuperOffPeakRange()
    if (settings.contract == ContractType.BASE && superRange == null) {
        val cost = cloudImportKwh * settings.basePrice
        return CostEstimate(
            TariffBreakdown(
                importKwhByPost = mapOf("Base" to cloudImportKwh),
                importKwh = cloudImportKwh,
                exportKwh = cloudExportKwh,
                productionKwh = cloudProductionKwh,
                importCostEur = cost,
            ),
            "Prix Base unique, énergies du cloud.",
        )
    }
    val posts = mutableListOf<Triple<String, Double, Double>>() // label, part, prix
    val method: String
    if (observed != null && observed.importKwh > 0.05 &&
        observed.unknownColorKwh <= 0.0005
    ) {
        for ((label, kwh) in observed.importKwhByPost) {
            val price = priceForPostLabel(settings, label) ?: continue
            posts += Triple(label, kwh / observed.importKwh, price)
        }
        method = if (superRange != null) {
            "Estimation : répartition par poste (super creuses " +
                "comprises) observée dans votre historique local, " +
                "appliquée aux énergies du cloud."
        } else {
            "Estimation : répartition HP/HC" +
                (if (settings.contract == ContractType.TEMPO) "/couleurs" else "") +
                " observée dans votre historique local, appliquée aux énergies du cloud."
        }
    } else if (superRange == null) {
        // Chemin historique, inchangé sans super creuses.
        val hcShare = settings.hcDayShare(referenceDate)
        when (settings.contract) {
            ContractType.HPHC -> {
                posts += Triple("HP", 1.0 - hcShare, settings.hpPrice)
                posts += Triple("HC", hcShare, settings.hcPrice)
            }
            ContractType.TEMPO -> {
                // Quotas annuels Tempo : 300 jours bleus, 43 blancs, 22 rouges.
                val quotas = listOf(
                    TempoColor.BLUE to 300.0 / 365.0,
                    TempoColor.WHITE to 43.0 / 365.0,
                    TempoColor.RED to 22.0 / 365.0,
                )
                for ((color, dayShare) in quotas) {
                    posts += Triple(
                        "Tempo ${color.label.lowercase()} · HP",
                        dayShare * (1.0 - hcShare),
                        settings.tempoPrice(color, hc = false),
                    )
                    posts += Triple(
                        "Tempo ${color.label.lowercase()} · HC",
                        dayShare * hcShare,
                        settings.tempoPrice(color, hc = true),
                    )
                }
            }
            ContractType.BASE -> Unit
        }
        method = "Estimation : répartition théorique (durée des plages HC" +
            (if (settings.contract == ContractType.TEMPO) {
                ", quotas annuels Tempo 300/43/22 jours"
            } else {
                ""
            }) +
            "), faute d'historique local suffisant."
    } else {
        // Parts théoriques sans double compte : chaque minute du
        // jour de référence est classée super creuses d'abord
        // (prioritaire), puis HC, puis le reste (HP ou Base).
        val hcRanges = if (settings.contract == ContractType.BASE) {
            emptyList()
        } else {
            settings.hcRangesAt(referenceDate)
        }
        var superMinutes = 0
        var hcOnlyMinutes = 0
        for (minute in 0 until 1440) {
            when {
                superRange.contains(minute) -> superMinutes++
                hcRanges.any { it.contains(minute) } -> hcOnlyMinutes++
            }
        }
        val superShare = superMinutes / 1440.0
        val hcShare = hcOnlyMinutes / 1440.0
        val restShare = (1440 - superMinutes - hcOnlyMinutes) / 1440.0
        when (settings.contract) {
            ContractType.BASE -> {
                posts += Triple("Base", restShare, settings.basePrice)
            }
            ContractType.HPHC -> {
                posts += Triple("HP", restShare, settings.hpPrice)
                posts += Triple("HC", hcShare, settings.hcPrice)
            }
            ContractType.TEMPO -> {
                // Quotas annuels Tempo : 300 jours bleus, 43 blancs, 22 rouges.
                // La part super creuses est prélevée avant les
                // couleurs : prix unique, pas de découpage par couleur.
                val quotas = listOf(
                    TempoColor.BLUE to 300.0 / 365.0,
                    TempoColor.WHITE to 43.0 / 365.0,
                    TempoColor.RED to 22.0 / 365.0,
                )
                for ((color, dayShare) in quotas) {
                    posts += Triple(
                        "Tempo ${color.label.lowercase()} · HP",
                        dayShare * restShare,
                        settings.tempoPrice(color, hc = false),
                    )
                    posts += Triple(
                        "Tempo ${color.label.lowercase()} · HC",
                        dayShare * hcShare,
                        settings.tempoPrice(color, hc = true),
                    )
                }
            }
        }
        posts += Triple(
            SUPER_OFF_PEAK_LABEL, superShare, settings.superOffPeakPrice,
        )
        method = "Estimation : répartition théorique (durée de la " +
            "plage super creuses" +
            (if (settings.contract != ContractType.BASE) {
                " et des plages HC"
            } else {
                ""
            }) +
            (if (settings.contract == ContractType.TEMPO) {
                ", quotas annuels Tempo 300/43/22 jours"
            } else {
                ""
            }) +
            "), faute d'historique local suffisant."
    }
    val byPost = linkedMapOf<String, Double>()
    var cost = 0.0
    for ((label, share, price) in posts) {
        val kwh = cloudImportKwh * share
        byPost[label] = (byPost[label] ?: 0.0) + kwh
        cost += kwh * price
    }
    return CostEstimate(
        TariffBreakdown(
            importKwhByPost = byPost,
            importKwh = cloudImportKwh,
            exportKwh = cloudExportKwh,
            productionKwh = cloudProductionKwh,
            importCostEur = cost,
        ),
        method,
    )
}

/** Prix d'un poste par son libellé (inverse de [priceAt]). */
fun priceForPostLabel(settings: TariffSettings, label: String): Double? = when (label) {
    "Base" -> settings.basePrice
    "HP" -> settings.hpPrice
    "HC" -> settings.hcPrice
    // Résolu même si le poste vient d'être désactivé : un relevé
    // observé peut encore contenir ce poste.
    SUPER_OFF_PEAK_LABEL -> settings.superOffPeakPrice
    else -> {
        val color = TempoColor.entries.firstOrNull {
            label.startsWith("Tempo ${it.label.lowercase()}")
        } ?: return null
        settings.tempoPrice(color, hc = label.endsWith("HC"))
    }
}

/**
 * Bilan économique d'une période, une seule source par ligne :
 * autoconsommation valorisée au prix moyen d'import, injection au prix
 * de revente, moins le coût d'import. Null si le coût est inconnu.
 */
data class EconomicBalance(
    val selfValuedEur: Double,
    val feedInGainEur: Double,
    val importCostEur: Double,
    val balanceEur: Double,
    val averageImportPrice: Double,
    /** Part d'abonnement de la période (0 si non renseigné). */
    val subscriptionEur: Double = 0.0,
)

/**
 * Abonnement proratisé : jour = mensuel / jours du mois,
 * mois = mensuel, année = mensuel x 12. Total : durée inconnue,
 * 0 (libellé hors abonnement). Mensuel ≤ 0 : 0, inchangé.
 */
fun subscriptionForPeriod(
    monthlyEur: Double,
    period: Period,
    date: LocalDate,
): Double {
    if (monthlyEur <= 0.0) return 0.0
    return when (period) {
        Period.DAY -> monthlyEur / date.lengthOfMonth()
        Period.MONTH -> monthlyEur
        Period.YEAR -> monthlyEur * 12.0
        Period.TOTAL -> 0.0
    }
}

fun economicBalance(
    productionKwh: Double,
    exportKwh: Double,
    breakdown: TariffBreakdown,
    feedInPrice: Double,
    subscriptionEur: Double = 0.0,
): EconomicBalance? {
    val importCost = breakdown.importCostEur ?: return null
    val avgPrice = breakdown.averageImportPrice
        ?: if (breakdown.importKwh <= 0.001) 0.0 else return null
    val selfKwh = max(0.0, productionKwh - exportKwh)
    val selfValued = selfKwh * avgPrice
    val feedInGain = exportKwh * feedInPrice
    return EconomicBalance(
        selfValuedEur = selfValued,
        feedInGainEur = feedInGain,
        importCostEur = importCost,
        balanceEur = selfValued + feedInGain - importCost - subscriptionEur,
        averageImportPrice = avgPrice,
        subscriptionEur = subscriptionEur,
    )
}

/**
 * Convention d'affichage des coûts (v0.3.18) : coût d'import
 * et gains affichés en positif ; bilan net signé explicite
 * et libellé — positif = en votre faveur, négatif = à
 * payer. Recoupement : gains − coût = bilan signé.
 */
fun balanceDirectionLabel(balanceEur: Double): String =
    if (balanceEur >= 0) "en votre faveur" else "à payer"

fun formatSignedEur(value: Double): String =
    String.format(
        java.util.Locale.FRANCE, "%s%,.2f €",
        if (value >= 0) "+" else "−",
        kotlin.math.abs(value),
    )
