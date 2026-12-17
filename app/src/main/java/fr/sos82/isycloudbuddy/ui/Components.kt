package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.GLASS_BORDER_BOTTOM_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_BORDER_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_BOTTOM_ALPHA
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_RGB
import fr.sos82.isycloudbuddy.domain.GLASS_CARD_TOP_ALPHA
import fr.sos82.isycloudbuddy.domain.LiveModeController
import fr.sos82.isycloudbuddy.domain.variationLabel
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Marge latérale unique de toutes les pages (v0.3.80-dev) :
 * 12 dp de chaque côté, Hero et modules alignés sur la même
 * largeur utile (360 dp d'écran → 336 dp de contenu).
 */
val PAGE_SIDE_MARGIN_DP = 12.dp

/**
 * Couleurs de switch SOS82 uniformes (v0.3.82-dev) : piste
 * cyan par défaut, jaune solaire pour les réglages
 * tarifaires, pouce sombre. Tous les switches de
 * l'application passent par cette paire.
 */
@Composable
fun sosSwitchColors(
    trackColor: Color = IsyColors.Accent,
): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = IsyColors.Background,
    checkedTrackColor = trackColor,
)

/**
 * Carte Bento de base. En style verre (v0.3.75-dev, tous
 * écrans via LocalGlassStyle fourni à la racine) :
 * translucide façon verre dépoli, dégradé clair en haut,
 * reflet de bordure haute, ombre douce. Option éteinte :
 * strictement la carte d'origine.
 */
@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!LocalGlassStyle.current) {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = IsyColors.Surface,
            ),
            border = BorderStroke(1.dp, IsyColors.Border),
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 14.dp, vertical = 16.dp,
                ),
            ) {
                content()
            }
        }
        return
    }
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .shadow(
                elevation = 14.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.55f),
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF000000 or GLASS_CARD_RGB.toLong())
                            .copy(
                                alpha = GLASS_CARD_TOP_ALPHA
                                    .toFloat(),
                            ),
                        Color(0xFF000000 or GLASS_CARD_RGB.toLong())
                            .copy(
                                alpha = GLASS_CARD_BOTTOM_ALPHA
                                    .toFloat(),
                            ),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(
                            alpha = GLASS_BORDER_TOP_ALPHA.toFloat(),
                        ),
                        Color.White.copy(
                            alpha = GLASS_BORDER_BOTTOM_ALPHA.toFloat(),
                        ),
                    ),
                ),
                shape = shape,
            ),
    ) {
        // Reflet supérieur : fine ligne claire sous le bord
        // haut, l'effet « tranche de verre ».
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .padding(horizontal = 18.dp)
                .background(Color.White.copy(alpha = 0.35f)),
        )
        // Voile de reflet en haut de carte, fondu vers le bas.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.08f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Column(
                modifier = Modifier.padding(
                    horizontal = 14.dp, vertical = 16.dp,
                ),
            ) {
            content()
        }
    }
}

/**
 * Pastille de variation (style verre) : « −53,2 % » en vert
 * ou rouge selon le sens. Affichée uniquement quand une
 * valeur comparable réelle existe (voir variationPercent),
 * jamais inventée.
 */
@Composable
fun VariationChip(percent: Double, goodWhenDown: Boolean = false) {
    val down = percent < 0
    val good = if (goodWhenDown) down else !down
    val color = if (good) IsyColors.AccentGreen else IsyColors.Error
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .border(
                1.dp, color.copy(alpha = 0.45f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            variationLabel(percent),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun CardTitle(icon: ImageVector, title: String, accent: Color = IsyColors.Accent) {
    // Titre sur deux lignes si besoin (v0.3.18) : jamais
    // tronqué (« Énergies — Hier · samedi 12 décembr… »).
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            icon, contentDescription = null, tint = accent,
            modifier = Modifier.size(20.dp).padding(top = 2.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = IsyColors.TextPrimary,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(12.dp))
}

/** Taille de police de libellé de bouton, réduite pour tenir sur une ligne. */
private fun buttonLabelFontSize(text: String, compact: Boolean): TextUnit = if (compact) {
    when {
        text.length <= 10 -> 13.sp
        text.length <= 16 -> 12.sp
        else -> 11.sp
    }
} else {
    when {
        text.length <= 14 -> 15.sp
        text.length <= 22 -> 13.sp
        else -> 12.sp
    }
}

@Composable
fun ButtonLabel(text: String, compact: Boolean = false, fontWeight: FontWeight? = null) {
    Text(
        text,
        fontSize = buttonLabelFontSize(text, compact),
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun BigMetric(value: String, label: String, accent: Color = IsyColors.TextPrimary) {
    // Police adaptée à la longueur pour tenir sur une ligne en demi-carte
    // (ex. « 3,45 kW ») sans débordement à 360 dp.
    val valueFontSize = when {
        value.length <= 6 -> 40.sp
        value.length <= 8 -> 32.sp
        else -> 26.sp
    }
    Column {
        Text(
            value,
            fontSize = valueFontSize,
            lineHeight = valueFontSize * 1.15f,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = IsyColors.TextSecondary,
            // Style verre : libellé complet, jamais tronqué.
            maxLines = if (LocalGlassStyle.current) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun StatusChip(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Bouton « Live » (commande refresh, 2 minutes) : au repos, invite à
 * activer ; actif, fond rouge plein, point pulsant et compte à rebours
 * mm:ss bien visibles, décompte seul.
 * Libellé toujours sur une ligne.
 */
@Composable
fun LiveButton(
    activating: Boolean,
    active: Boolean,
    remainingSec: Int,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liveRed = Color(0xFFE5484D)
    Button(
        onClick = onToggle,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active || activating) {
                liveRed
            } else {
                IsyColors.Surface
            },
            contentColor = if (active || activating) {
                Color.White
            } else {
                IsyColors.TextPrimary
            },
        ),
        border = if (active || activating) {
            null
        } else {
            BorderStroke(1.dp, liveRed.copy(alpha = 0.7f))
        },
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (active || activating) Color.White else liveRed),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = when {
                activating -> "Live… activation"
                // Décompte seul (v0.3.65) : toucher n'arrête pas
                // la commande cloud, ne pas le prétendre.
                active -> "Live ${LiveModeController.formatCountdown(remainingSec)}"
                else -> "Live 2 min"
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Ligne libellé / valeur, valeur alignée à droite sur une
 * ligne. En style verre : valeur en gros chiffres et
 * pastille de variation si une comparable réelle est
 * fournie (null = aucune pastille, rien d'inventé).
 */
@Composable
fun SensorRow(
    label: String,
    value: String,
    valueColor: Color = IsyColors.TextPrimary,
    variationPercent: Double? = null,
    variationGoodWhenDown: Boolean = false,
) {
    val glass = LocalGlassStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextSecondary,
            modifier = Modifier.weight(1f),
            // 3 lignes : les libellés longs (ex. contrôle de bilan) ne sont
            // jamais tronqués à 360 dp, ils passent simplement à la ligne.
            maxLines = 3,
        )
        Spacer(Modifier.width(12.dp))
        // Valeur en gros chiffres, pastille de variation
        // dessous : le libellé garde sa largeur et reste
        // complet, jamais tronqué ni écrasé à 360 dp.
        Column(horizontalAlignment = Alignment.End) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = if (glass) 19.sp else 14.sp,
                fontWeight = if (glass) {
                    FontWeight.Bold
                } else {
                    FontWeight.SemiBold
                },
                color = valueColor,
                maxLines = 1,
                softWrap = false,
            )
            if (glass && variationPercent != null) {
                Spacer(Modifier.height(3.dp))
                VariationChip(
                    variationPercent,
                    goodWhenDown = variationGoodWhenDown,
                )
            }
        }
    }
}

@Composable
fun AccentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    val glass = LocalGlassStyle.current
    Button(
        onClick = onClick,
        modifier = modifier
            .then(
                // Bouton qui s'éclaire (style verre) : halo
                // cyan SOS82, identité propre.
                if (glass && enabled) {
                    Modifier.shadow(
                        elevation = 12.dp,
                        shape = RoundedCornerShape(14.dp),
                        ambientColor = IsyColors.Accent
                            .copy(alpha = 0.55f),
                        spotColor = IsyColors.Accent
                            .copy(alpha = 0.55f),
                    )
                } else {
                    Modifier
                },
            )
            .height(if (compact) 42.dp else 50.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = if (glass && enabled) {
            BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
        } else {
            null
        },
        colors = ButtonDefaults.buttonColors(
            containerColor = IsyColors.Accent,
            contentColor = Color(0xFF06222B),
            disabledContainerColor = IsyColors.SurfaceElevated,
            disabledContentColor = IsyColors.TextSecondary,
        ),
    ) {
        ButtonLabel(text, compact, FontWeight.SemiBold)
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    contentColor: Color = IsyColors.TextPrimary,
) {
    val glass = LocalGlassStyle.current
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(if (compact) 42.dp else 50.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (glass) {
                IsyColors.Accent.copy(alpha = 0.55f)
            } else {
                IsyColors.Border
            },
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = contentColor,
            containerColor = if (glass) {
                Color(0xFF0B1B2E).copy(alpha = 0.55f)
            } else {
                Color.Transparent
            },
        ),
    ) {
        ButtonLabel(text, compact)
    }
}

/** Jauge horizontale 0..1. */
@Composable
fun Gauge(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(50))
            .background(IsyColors.SurfaceElevated)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

/**
 * Bascule Simple / Expert (v0.3.1) : Simple par défaut, l'essentiel
 * lisible ; Expert, tout le détail technique. Aucun chiffre ne change
 * selon le mode, seule la densité d'information.
 */
@Composable
fun DisplayModeToggle(expert: Boolean, onChange: (Boolean) -> Unit) {
    val glass = LocalGlassStyle.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (glass) {
                    Color(0xFF0B1B2E).copy(alpha = 0.65f)
                } else {
                    IsyColors.Surface
                },
            )
            .border(
                1.dp,
                if (glass) {
                    Color.White.copy(alpha = 0.35f)
                } else {
                    IsyColors.Border
                },
                RoundedCornerShape(50),
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(false to "Simple", true to "Expert").forEach { (value, label) ->
            val selected = expert == value
            Box(
                modifier = Modifier
                    .then(
                        if (glass && selected) {
                            Modifier.shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(50),
                                ambientColor = IsyColors.Accent
                                    .copy(alpha = 0.6f),
                                spotColor = IsyColors.Accent
                                    .copy(alpha = 0.6f),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (selected) IsyColors.Accent else Color.Transparent,
                    )
                    .clickable { onChange(value) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        Color(0xFF06222B)
                    } else {
                        IsyColors.TextSecondary
                    },
                    maxLines = 1,
                )
            }
        }
    }
}


/**
 * Sous-onglets d'un module (v0.3.23, refonte Batteries) : sépare la
 * lecture (« Vue », aucun contrôle) de l'action (« Commandes ») pour
 * qu'un doigt qui défile ne rencontre jamais un bouton. Pleine
 * largeur, cible tactile de 48 dp, libellés sur une ligne.
 */
@Composable
fun SegmentedTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlassStyle.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(
                if (glass) {
                    Color(0xFF0B1B2E).copy(alpha = 0.65f)
                } else {
                    IsyColors.Surface
                },
            )
            .border(
                1.dp,
                if (glass) {
                    Color.White.copy(alpha = 0.35f)
                } else {
                    IsyColors.Border
                },
                RoundedCornerShape(50),
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val isSelected = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .then(
                        if (glass && isSelected) {
                            Modifier.shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(50),
                                ambientColor = IsyColors.Accent
                                    .copy(alpha = 0.6f),
                                spotColor = IsyColors.Accent
                                    .copy(alpha = 0.6f),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) IsyColors.Accent
                        else Color.Transparent,
                    )
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) {
                        Color(0xFF06222B)
                    } else {
                        IsyColors.TextSecondary
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Choix d'emplacement des panneaux (v0.3.4) : Toit / Sol / Autre
 * avec libellé libre à saisir (Pergola, Garage, Façade…).
 * Réglage 100 % local, persistant, aucun envoi aux clouds.
 */
@Composable
fun PlacementPicker(
    placement: PvPlacement,
    label: String?,
    onChange: (PvPlacement, String?) -> Unit,
) {
    var custom by remember(placement, label) {
        mutableStateOf(label ?: "")
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Emplacement des panneaux",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PvPlacement.entries.forEach { entry ->
                FilterChip(
                    selected = placement == entry,
                    onClick = {
                        onChange(
                            entry,
                            if (entry == PvPlacement.OTHER) {
                                custom.ifBlank { null }
                            } else {
                                null
                            },
                        )
                    },
                    label = { ButtonLabel(entry.label, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                )
            }
        }
        if (placement == PvPlacement.OTHER) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    label = { Text("Libellé (ex. Pergola)", maxLines = 1) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = IsyColors.TextPrimary,
                        unfocusedTextColor = IsyColors.TextPrimary,
                        focusedBorderColor = IsyColors.Accent,
                        unfocusedBorderColor = IsyColors.Border,
                        focusedLabelColor = IsyColors.Accent,
                        unfocusedLabelColor = IsyColors.TextSecondary,
                    ),
                )
                GhostButton(
                    text = "Appliquer",
                    compact = true,
                    onClick = {
                        onChange(
                            PvPlacement.OTHER,
                            custom.trim().ifBlank { null },
                        )
                    },
                )
            }
        }
    }
}
