package fr.sos82.isycloudbuddy.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.TABULAR_NUMBERS_FEATURE

/** Palette Dark UI télémétrie, même charte que KiaPowerbuddy. */
object IsyColors {
    val Background = Color(0xFF0B0F14)
    val Surface = Color(0xFF151C24)
    val SurfaceElevated = Color(0xFF1C2632)
    val SurfaceMuted = Color(0xFF11161D)
    val Accent = Color(0xFF22D3EE) // cyan
    val AccentGreen = Color(0xFF34D399) // vert électrique
    val AccentBlue = Color(0xFF38BDF8)
    val Solar = Color(0xFFFBBF24) // jaune solaire
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val Border = Color(0xFF263241)
    // Grilles de graphiques (v0.3.17, retour terrain « grille
    // pas vraiment visible ») : nettement plus claires que
    // Border sur SurfaceMuted, sans écraser les courbes.
    // Traits horizontaux alignés sur les graduations.
    val GridLine = Color(0xFF5B7186)
    // Traits verticaux (heures) : présents mais en retrait.
    val GridLineFaint = Color(0xFF3D5064)
    // Ligne zéro marquée : claire, presque blanche atténuée.
    val GridZero = Color(0xFFCBD5E1)
    // Étiquettes d'axes : plus lisibles que TextSecondary.
    val AxisLabel = Color(0xFFB6C4D4)
}

private val DarkColors = darkColorScheme(
    primary = IsyColors.Accent,
    onPrimary = Color(0xFF06222B),
    secondary = IsyColors.AccentGreen,
    onSecondary = Color(0xFF06281C),
    tertiary = IsyColors.AccentBlue,
    background = IsyColors.Background,
    onBackground = IsyColors.TextPrimary,
    surface = IsyColors.Surface,
    onSurface = IsyColors.TextPrimary,
    surfaceVariant = IsyColors.SurfaceElevated,
    onSurfaceVariant = IsyColors.TextSecondary,
    outline = IsyColors.Border,
    outlineVariant = IsyColors.Border,
    error = IsyColors.Error,
    onError = Color(0xFF2B0A0A),
)

// Chiffres tabulaires partout (v0.3.82-dev) : largeur fixe
// par chiffre, les valeurs au tick ne déplacent plus la
// mise en page. N'affecte que les chiffres, pas les lettres.
private val TelemetryTypography = Typography(
    displayLarge = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 56.sp, lineHeight = 60.sp,
    ),
    displayMedium = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 40.sp, lineHeight = 44.sp,
    ),
    headlineMedium = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp, lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(fontFeatureSettings = TABULAR_NUMBERS_FEATURE, fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFeatureSettings = TABULAR_NUMBERS_FEATURE, fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFeatureSettings = TABULAR_NUMBERS_FEATURE, fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFeatureSettings = TABULAR_NUMBERS_FEATURE,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, lineHeight = 14.sp,
    ),
)

/** Thème sombre forcé (dashboard télémétrie), indépendant du thème système. */
@Composable
fun IsyCloudBuddyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = TelemetryTypography,
        content = content,
    )
}
