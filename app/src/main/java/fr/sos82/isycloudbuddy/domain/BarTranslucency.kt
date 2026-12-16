package fr.sos82.isycloudbuddy.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Bandeaux haut et bas translucides (v0.3.71-dev) : le contenu
 * défile sous les bandeaux et se devine à travers, sans nuire
 * à la lisibilité des libellés et des icônes.
 *
 * Les opacités sont choisies pour le pire cas : un contenu
 * clair (photo de maison) derrière le bandeau. Composités sur
 * du blanc pur, le fond du haut (Background, alpha 0,86) et
 * celui du bas (Surface, alpha 0,88) gardent un contraste
 * d'au moins 4,5:1 avec le texte secondaire, et bien davantage
 * avec le texte principal et l'accent cyan (vérifié par test).
 */
const val TOP_BAR_ALPHA = 0.86f
const val BOTTOM_BAR_ALPHA = 0.88f

/**
 * Option « Bandeaux translucides » (v0.3.72) : éteinte par
 * défaut — bandeaux opaques, comportement d'avant l'essai
 * 0.3.71, rien n'est imposé. Activée : opacités ci-dessus,
 * haut et bas ensemble.
 */
fun barAlpha(translucentEnabled: Boolean, translucentAlpha: Float): Float =
    if (translucentEnabled) translucentAlpha else 1f

/** Composition d'une couleur 0xRRGGBB translucide sur un fond. */
fun compositeOver(foregroundRgb: Int, alpha: Double, backgroundRgb: Int): Int {
    fun channel(shift: Int): Int {
        val fg = (foregroundRgb shr shift) and 0xFF
        val bg = (backgroundRgb shr shift) and 0xFF
        return (fg * alpha + bg * (1.0 - alpha)).toInt().coerceIn(0, 255)
    }
    return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private fun relativeLuminance(rgb: Int): Double {
    fun linear(shift: Int): Double {
        val c = ((rgb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92
        else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
}

/** Rapport de contraste WCAG entre deux couleurs 0xRRGGBB. */
fun contrastRatio(firstRgb: Int, secondRgb: Int): Double {
    val l1 = relativeLuminance(firstRgb)
    val l2 = relativeLuminance(secondRgb)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}
