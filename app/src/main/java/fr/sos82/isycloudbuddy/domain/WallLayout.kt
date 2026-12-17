package fr.sos82.isycloudbuddy.domain

import kotlin.math.max

/**
 * v0.3.65-dev : dimensionnement du mode mural sobre selon la
 * hauteur réelle de l'écran. Sur téléphone paysage (~360 dp de
 * haut), les tailles tablette débordaient : colonne droite coupée
 * (borne, Live invisibles) et image plus haute que l'écran
 * (pastilles coupées en haut et en bas). Les tailles sont choisies
 * pour que heure + données + Live tiennent toujours dans la
 * hauteur disponible, téléphone comme tablette.
 */
data class WallSizing(
    val clockSp: Float,
    val metricSp: Float,
    val labelSp: Float = 16f,
    /** Hauteur estimée totale de la colonne droite, en dp. */
    val estimatedHeightDp: Float,
)

fun wallSizing(
    heightDp: Float,
    metricCount: Int,
    showClock: Boolean,
    sober: Boolean,
    widthDp: Float = Float.MAX_VALUE,
    fontScale: Float = 1f,
): WallSizing {
    // v0.3.69-dev : le switch « chiffres à droite » affiche ou
    // masque les chiffres (il n'était pas inversé, mais son
    // libellé « Gros chiffres » laissait croire à un réglage
    // de taille). Les tailles, elles, s'adaptent : grandes sur
    // tablette, réduites sur téléphone pour que la colonne
    // tienne entière, en largeur comme en hauteur. Avant, le
    // mural normal était figé à 34 sp quelle que soit la
    // taille d'écran : trop gros sur téléphone.
    val fs = fontScale.coerceIn(0.8f, 1.6f)
    // Largeur réelle de la colonne droite selon la répartition.
    val rightWidthDp = if (widthDp == Float.MAX_VALUE) {
        Float.MAX_VALUE
    } else if (sober) {
        (widthDp - 40f) / 3.1f // poids 2,1 / 1, marges comprises
    } else {
        (widthDp - 60f) / 2.25f // poids 1,25 / 1
    }
    // Plus longue valeur réelle : « 50 % · 1,80 kW » (14 car.).
    // En normal, libellé et valeur sont côte à côte : garder
    // au moins ~110 dp au libellé. Heure « 13:41 » (5 car.).
    fun fitsWidth(clock: Float, metric: Float): Boolean {
        if (rightWidthDp == Float.MAX_VALUE) return true
        val valueW = 0.60f * metric * fs * 14f
        val clockW = 0.62f * clock * fs * 5f
        val needed = if (sober) {
            maxOf(valueW, clockW)
        } else {
            maxOf(valueW + 110f, clockW)
        }
        return needed <= rightWidthDp - 8f
    }
    val tiers = if (sober) {
        listOf(
            Triple(110f, 46f, 16f),
            Triple(88f, 40f, 16f),
            Triple(72f, 36f, 15f),
            Triple(56f, 30f, 14f),
            Triple(44f, 25f, 13f),
            Triple(36f, 21f, 12f),
            Triple(32f, 19f, 11f),
            Triple(24f, 15f, 10f),
        ).filter { heightDp >= 500f || it.first <= 44f }
    } else {
        listOf(
            Triple(44f, 34f, 16f),
            Triple(40f, 30f, 15f),
            Triple(36f, 27f, 14f),
            Triple(32f, 24f, 13f),
            Triple(28f, 21f, 12f),
            Triple(24f, 19f, 11f),
        )
    }
    val available = heightDp - 24f // padding vertical 12 dp x2
    for ((clock, metric, label) in tiers) {
        val est = estimate(
            clock, metric, label, metricCount, showClock, sober, fs,
        )
        if (est <= available && fitsWidth(clock, metric)) {
            return WallSizing(clock, metric, label, est)
        }
    }
    val (clock, metric, label) = tiers.last()
    return WallSizing(
        clock, metric, label,
        estimate(clock, metric, label, metricCount, showClock, sober, fs),
    )
}

/** Estimation prudente : interligne 1,2, libellé, date, Live, écarts. */
private fun estimate(
    clockSp: Float,
    metricSp: Float,
    labelSp: Float,
    metricCount: Int,
    showClock: Boolean,
    sober: Boolean,
    fontScale: Float = 1f,
): Float {
    var total = 0f
    if (showClock) {
        total += (clockSp * 1.2f + labelSp * 1.4f) * fontScale
        if (sober) total += 6f // respiration date / 1re donnée
    }
    val perMetric = if (sober) {
        (labelSp * 1.35f + metricSp * 1.2f) * fontScale
    } else {
        max(24f, metricSp * 1.2f * fontScale)
    }
    total += metricCount * perMetric
    if (sober) total += 40f // bouton Live en bas de colonne
    // Écarts SpaceEvenly minimaux entre blocs.
    total += (metricCount + 1) * 4f
    return total
}

/**
 * Largeur du Hero pour qu'il tienne dans la colonne : rapport
 * 832/730, jamais plus haut que la hauteur disponible (pastilles
 * coupées sur téléphone paysage avant la v0.3.65).
 */
fun wallHeroWidthDp(columnWidthDp: Float, columnHeightDp: Float): Float {
    val byHeight = columnHeightDp * 832f / 730f
    return minOf(columnWidthDp, byHeight)
}

/**
 * Maison affichée partout (Accueil, pastilles, mural) : bilan AC
 * négatif planché à 0 = sources non synchrones (captures du
 * 2026-12-16 : Maison 0 W avec import 71 W et charge 1,80 kW,
 * puis PV 767 W, charge 990 W, export 8 W) — on affiche alors
 * la consommation cloud lue, conservée en
 * [LivePower.consumptionCloudW], jamais un chiffre inventé.
 * Repli bilan si lecture absente. Source nommée en Expert via
 * [houseFromCloudFallback].
 */
fun houseDisplayW(live: LivePower): Double? {
    val cloud = live.consumptionCloudW
    if (live.houseBalanceNegativeW != null && cloud != null && cloud > 0.0) {
        return cloud
    }
    val read = live.consumptionW
    if ((read == null || read == 0.0)) {
        val balance = EnergyMath.balanceConsumptionW(live)
        if (balance != null && balance > 5.0) return balance
    }
    return read
}

/** Vrai quand la maison affichée est le repli cloud lu (bilan
 *  AC négatif) : l'Expert nomme alors la source. */
fun houseFromCloudFallback(live: LivePower): Boolean =
    live.houseBalanceNegativeW != null &&
        (live.consumptionCloudW ?: 0.0) > 0.0

/** Alias historique mural (v0.3.65), même règle partout. */
fun wallHouseW(live: LivePower): Double? = houseDisplayW(live)

/**
 * Pastilles du Hero mural (v0.3.67-dev) : affichées avec leurs
 * valeurs dans les deux rendus, normal comme sobre/allégé, dès
 * que l'utilisateur les a choisies. En v0.3.65 elles étaient
 * masquées en sobre (flux seuls, valeurs disparues) : corrigé.
 * Seul le choix « Pastilles sur la maison » les masque.
 */
fun wallShowChips(custom: WallCustomization): Boolean = custom.showChips

/**
 * Répartition maison / colonne droite du mural (v0.3.68-dev,
 * audit des interrupteurs en sobre). Combinaison dégénérée :
 * heure ET gros chiffres coupés en sobre ne laissaient que le
 * bouton Live dans une colonne d'un tiers d'écran vide, maison
 * rétrécie pour rien. La colonne droite se réduit alors à la
 * largeur du bouton Live (~170 dp) et la maison prend le reste.
 * Sans gros chiffres mais avec l'heure, la colonne se centre
 * au lieu d'écarter heure et Live aux deux extrémités.
 * Mural normal : répartition historique inchangée.
 */
data class WallColumns(
    val houseWeight: Float,
    val rightWeight: Float,
    val centerRightColumn: Boolean,
)

fun wallColumns(custom: WallCustomization, widthDp: Float): WallColumns {
    if (!custom.sober) return WallColumns(1.25f, 1f, false)
    if (!custom.showClock && !custom.showDetail) {
        val rightDp = 170f
        val houseDp = (widthDp - rightDp - 40f).coerceAtLeast(200f)
        return WallColumns(1f, rightDp / houseDp, true)
    }
    return WallColumns(2.1f, 1f, !custom.showDetail)
}
