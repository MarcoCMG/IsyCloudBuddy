package fr.sos82.isycloudbuddy.domain

/**
 * Pastilles Hero allégées (v0.3.56-dev, retour utilisateur :
 * embellir sans surcharger la maison ni son décor, rester lisible).
 *
 * Hiérarchie : la valeur d'abord, le libellé en petit, le détail
 * secondaire seulement en mode Expert — sauf le détail essentiel
 * (ventilation toit/sol du PV, part masquée), conservé en Simple
 * car il fait partie de l'information principale. Aucune
 * information n'est supprimée : le détail secondaire reste visible
 * en Expert et dans les lignes sous la scène.
 */
object HeroChipStyle {
    /** Fond translucide maîtrisé : la scène reste visible dessous. */
    const val BACKGROUND_ALPHA = 0.62f

    /** Bordure colorée discrète, teinte de la source. */
    const val BORDER_ALPHA = 0.45f

    /**
     * Opacité des pastilles réglable (v0.3.57-dev, demande
     * utilisateur) : 62 % = nouveau réglage léger (défaut),
     * 85 % = ancien niveau plus opaque. Bornes 45..95 % pour
     * garder le texte lisible sur photo claire comme sombre.
     */
    const val OPACITY_DEFAULT_PERCENT = 62
    const val OPACITY_LEGACY_PERCENT = 85
    const val OPACITY_MIN_PERCENT = 45
    const val OPACITY_MAX_PERCENT = 95

    /** Hauteur minimale compacte (cible tactile conservée). */
    const val MIN_HEIGHT_DP = 44

    /** Largeur maximale d'une pastille, fraction du Hero. */
    const val MAX_WIDTH_FRACTION = 0.44f

    /** Largeur maximale de la pastille PV (détail toit/sol). */
    const val PV_MAX_WIDTH_FRACTION = 0.52f
}

/**
 * Détail affiché sur une pastille : [essential] (ventilation PV,
 * part masquée) toujours ; secondaire (compteur nommé, détail
 * batterie) en Expert seulement. Simple = essentiel.
 */
/** Alpha du fond depuis le réglage d'opacité (borné). */
fun heroChipBackgroundAlpha(opacityPercent: Int): Float =
    opacityPercent.coerceIn(
        HeroChipStyle.OPACITY_MIN_PERCENT,
        HeroChipStyle.OPACITY_MAX_PERCENT,
    ) / 100f

/**
 * Alpha de bordure proportionnel au fond : à 62 % on retrouve
 * 0,45 (nouveau), à 85 % environ 0,62 (ancien 0,60), borné
 * pour rester discret sans disparaître.
 */
fun heroChipBorderAlpha(opacityPercent: Int): Float =
    (HeroChipStyle.BORDER_ALPHA *
        heroChipBackgroundAlpha(opacityPercent) /
        HeroChipStyle.BACKGROUND_ALPHA).coerceIn(0.30f, 0.65f)

fun heroChipDetail(
    detail: String?,
    expert: Boolean,
    essential: Boolean,
): String? = if (essential || expert) detail else null
