package fr.sos82.isycloudbuddy.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.BOTTOM_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_FLOATING_BAR_RGB
import fr.sos82.isycloudbuddy.domain.TOP_BAR_ALPHA
import fr.sos82.isycloudbuddy.domain.barAlpha
import fr.sos82.isycloudbuddy.domain.floatingBarAlpha
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Hauteurs mesurées des bandeaux translucides (v0.3.71-dev).
 *
 * Les bandeaux sont en surimpression : le contenu défile
 * dessous et se devine à travers. Chaque écran ajoute ces
 * hauteurs à ses marges de défilement (dans la zone
 * défilante), pour que rien ne soit coupé au repos — premier
 * élément sous le bandeau du haut, dernier au-dessus de
 * celui du bas — tout en passant dessous au défilement.
 * Hors écran principal (Guide, chargement), les marges
 * valent zéro et les écrans gardent leurs marges d'origine.
 */
data class BarInsets(val top: Dp = 0.dp, val bottom: Dp = 0.dp)

val LocalBarInsets = staticCompositionLocalOf { BarInsets() }

/** Fond du bandeau du haut : translucide si l'option
 *  « Bandeaux translucides » est activée, opaque sinon
 *  (défaut, v0.3.72). */
fun topBarColor(translucentEnabled: Boolean): Color =
    IsyColors.Background.copy(
        alpha = barAlpha(translucentEnabled, TOP_BAR_ALPHA),
    )

/** Fond du bandeau du bas, même option que le haut. */
fun bottomBarColor(translucentEnabled: Boolean): Color =
    IsyColors.Surface.copy(
        alpha = barAlpha(translucentEnabled, BOTTOM_BAR_ALPHA),
    )

/** Fond de la barre du bas flottante : même option que les
 *  bandeaux (v0.3.81-dev) — opaque si « Bandeaux
 *  translucides » est éteint, translucide s'il est allumé.
 *  La forme flottante et la bordure restent dans les deux
 *  cas. */
fun floatingBarColor(translucentEnabled: Boolean): Color =
    Color(0xFF000000 or GLASS_FLOATING_BAR_RGB.toLong()).copy(
        alpha = floatingBarAlpha(translucentEnabled),
    )

/** Filet de séparation discret sous le bandeau du haut. */
val TopBarDividerColor: Color
    get() = IsyColors.Border.copy(alpha = 0.55f)

/** Filet de séparation discret au-dessus du bandeau du bas. */
val BottomBarDividerColor: Color
    get() = IsyColors.Border.copy(alpha = 0.55f)
