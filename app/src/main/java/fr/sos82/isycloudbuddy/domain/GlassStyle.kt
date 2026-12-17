package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import java.util.Locale

/**
 * Design « verre » (glassmorphism) : essai Bilan en
 * v0.3.73-dev, étendu à tous les écrans en v0.3.75-dev,
 * en option éteinte par défaut : fond
 * dégradé bleu profond, cartes translucides façon verre
 * dépoli, bordure claire en haut (reflet), ombres douces,
 * gros chiffres. Éteint : Bilan strictement inchangé.
 *
 * Pas de vrai flou d'arrière-plan (bibliothèque dédiée
 * indisponible hors-ligne) : la translucidité + le dégradé +
 * le reflet de bordure donnent l'effet verre. Identité
 * SOS82 : halos et boutons lumineux cyan, pas une copie.
 * Les couleurs
 * sont choisies pour garder un contraste d'au moins 4,5:1
 * avec le texte secondaire, vérifié par test sur le point
 * le plus clair du fond.
 */

/** Fond dégradé profond, du haut (plus clair) vers le bas. */
const val GLASS_BG_TOP_RGB = 0x0E2A4A
const val GLASS_BG_MID_RGB = 0x0A1E38
const val GLASS_BG_BOTTOM_RGB = 0x061222

/** Halo lumineux discret en haut de l'écran. */
const val GLASS_GLOW_RGB = 0x1D5C8A

/** Carte verre sombre translucide (façon Shelly) : le fond
 *  dégradé et le halo se devinent, le texte garde son
 *  contraste. Plus claire en haut. */
const val GLASS_CARD_TOP_ALPHA = 0.80
const val GLASS_CARD_BOTTOM_ALPHA = 0.64
const val GLASS_CARD_RGB = 0x0B1B2E

/** Barre du bas flottante verre : fond translucide seulement
 *  si l'option « Bandeaux translucides » est activée
 *  (v0.3.81-dev) ; éteinte, la barre flottante est opaque,
 *  comme les autres bandeaux. Libellés conservés. */
const val GLASS_FLOATING_BAR_ALPHA = 0.82
const val GLASS_FLOATING_BAR_RGB = 0x0B1B2E

/** Opacité de la barre flottante selon l'interrupteur
 *  « Bandeaux translucides » : 1 (opaque) éteint,
 *  translucide allumé. */
fun floatingBarAlpha(translucentEnabled: Boolean): Float =
    barAlpha(translucentEnabled, GLASS_FLOATING_BAR_ALPHA.toFloat())

/** Bandeau du haut en style verre : dégradé profond,
 *  translucide seulement si « Bandeaux translucides » est
 *  activé (v0.3.81-dev), opaque sinon. */
const val GLASS_TOP_BAR_TOP_ALPHA = 0.88f
const val GLASS_TOP_BAR_BOTTOM_ALPHA = 0.78f

fun glassTopBarAlpha(
    translucentEnabled: Boolean,
    translucentAlpha: Float,
): Float = barAlpha(translucentEnabled, translucentAlpha)

/** Halo cyan SOS82 des boutons qui s'éclairent. */
const val GLASS_GLOW_CYAN_RGB = 0x22D3EE
const val GLASS_GLOW_ALPHA = 0.55

/**
 * Migration de l'ancien interrupteur « Style verre (essai
 * Bilan) » (v0.3.73-dev) vers le style verre partout
 * (v0.3.75-dev) : la nouvelle clé gagne si elle existe,
 * sinon l'ancien choix est repris tel quel.
 */
fun resolveGlassStyle(
    current: Boolean?,
    legacyBilan: Boolean?,
): Boolean = current ?: legacyBilan ?: false

/** Reflet de bordure : clair en haut, fondu en bas. */
const val GLASS_BORDER_TOP_ALPHA = 0.55
const val GLASS_BORDER_BOTTOM_ALPHA = 0.12

/**
 * Variation en pour cent entre deux valeurs comparables
 * (même périmètre, périodes complètes). Null si l'une des
 * deux manque ou si la référence est nulle/négative : aucune
 * pastille inventée, jamais de division par zéro déguisée.
 */
fun variationPercent(current: Double?, previous: Double?): Double? {
    if (current == null || previous == null) return null
    if (previous <= 0.0 || current < 0.0) return null
    if (!current.isFinite() || !previous.isFinite()) return null
    return (current - previous) / previous * 100.0
}

/** Libellé de pastille : « +12,3 % », « −53,2 % », « 0,0 % ». */
fun variationLabel(percent: Double): String =
    String.format(Locale.FRANCE, "%+.1f %%", percent)
        .replace("-", "−")

/**
 * Ancre de la période précédente comparable (jour/mois/année
 * passés complets). Null pour le total, sans comparable.
 */
fun previousPeriodAnchor(period: Period, anchor: LocalDate): LocalDate? =
    when (period) {
        Period.DAY -> anchor.minusDays(1)
        Period.MONTH -> anchor.minusMonths(1)
        Period.YEAR -> anchor.minusYears(1)
        Period.TOTAL -> null
    }
