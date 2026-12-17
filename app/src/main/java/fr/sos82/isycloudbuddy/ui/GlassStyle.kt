package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.GLASS_BG_BOTTOM_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_BG_MID_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_BG_TOP_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_GLOW_RGB

/**
 * Style verre actif dans le sous-arbre courant : essai
 * Bilan en v0.3.73-dev, fourni à la racine pour tous les
 * écrans en v0.3.75-dev quand l'option « Style verre » est
 * activée. Éteint (défaut) ou en mode mural : faux, rendu
 * actuel strictement inchangé.
 */
val LocalGlassStyle = compositionLocalOf { false }

private fun rgb(value: Int): Color = Color(0xFF000000 or value.toLong())

/** Dégradé profond du fond en style verre, tous écrans. */
fun glassBackgroundBrush(): Brush = Brush.verticalGradient(
    colors = listOf(
        rgb(GLASS_BG_TOP_RGB),
        rgb(GLASS_BG_MID_RGB),
        rgb(GLASS_BG_BOTTOM_RGB),
    ),
)

/**
 * Fond verre : dégradé profond + halo lumineux discret en
 * haut, qui donne aux cartes translucides quelque chose à
 * laisser deviner. Le contenu défile par-dessus.
 */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(glassBackgroundBrush()),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 120.dp, y = (-140).dp)
                .size(420.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            rgb(GLASS_GLOW_RGB).copy(alpha = 0.55f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = (-160).dp, y = 60.dp)
                .size(380.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF0E7490).copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}
