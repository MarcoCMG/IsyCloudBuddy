package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.ChartBar
import fr.sos82.isycloudbuddy.domain.ChartSlice
import fr.sos82.isycloudbuddy.domain.ChartSplit
import fr.sos82.isycloudbuddy.domain.DayBars
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Graphiques de stats (v0.3.17) : camemberts en anneau,
 * barres par source, barres 7 jours. Couleurs cohérentes
 * avec les séries existantes (production jaune, batterie
 * orange, borne verte, maison bleu, réseau clair).
 */

fun sliceColor(key: String): Color = when (key) {
    "maison" -> IsyColors.AccentBlue
    "batterie" -> Color(0xFFFB923C)
    "borne" -> IsyColors.AccentGreen
    "reseau" -> Color(0xFFF1F5F9)
    "production" -> IsyColors.Solar
    else -> IsyColors.Accent
}

private fun fmtKwh2(kwh: Double): String =
    String.format(Locale.FRANCE, "%,.2f kWh", kwh)

/**
 * Police du centre d'anneau selon la longueur du texte
 * (v0.3.18) : tient dans les 84 dp utiles sans troncature,
 * total à 2 chiffres et au-delà compris.
 */
fun donutCenterFontSize(text: String) = when {
    text.length <= 8 -> 15.sp
    text.length <= 10 -> 12.sp
    text.length <= 12 -> 10.5.sp
    text.length <= 14 -> 9.5.sp
    else -> 8.5.sp
}

/** Anneau camembert + légende chiffrée, somme recoupée. */
@Composable
fun SplitDonut(
    title: String,
    split: ChartSplit,
    totalLabel: String,
) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = IsyColors.TextPrimary,
    )
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(132.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(132.dp)) {
                val stroke = 22.dp.toPx()
                val inset = stroke / 2 + 2.dp.toPx()
                val arcSize = Size(
                    size.width - inset * 2,
                    size.height - inset * 2,
                )
                var start = -90f
                split.slices.forEach { slice ->
                    val sweep = (slice.kwh / split.sumKwh * 360.0)
                        .toFloat()
                    drawArc(
                        color = sliceColor(slice.key),
                        startAngle = start,
                        sweepAngle = sweep.coerceAtLeast(1.5f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke),
                    )
                    start += sweep
                }
            }
            // Centre auto-ajusté (v0.3.18) : largeur utile
            // dans l'anneau = 132 − 2×22 = 88 dp ; police
            // réduite selon la longueur, jamais tronquée
            // (« 10,91 kWh » lu « 0,91 kWh » sur capture).
            val centerValue = fmtKwh2(
                split.totalKwh ?: split.sumKwh,
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(84.dp),
            ) {
                Text(
                    centerValue,
                    fontSize = donutCenterFontSize(centerValue),
                    fontWeight = FontWeight.Bold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    totalLabel,
                    fontSize = minOf(
                        donutCenterFontSize(totalLabel).value, 11f,
                    ).sp,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            split.slices.forEach { slice ->
                SliceLegendRow(slice, split.percentOf(slice))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "Somme des parts : ${fmtKwh2(split.sumKwh)}" +
            (split.totalKwh?.let { total ->
                " · total lu : ${fmtKwh2(total)}" +
                    (split.gapKwh?.let { gap ->
                        " (écart " + String.format(
                            Locale.FRANCE, "%+.2f kWh", gap,
                        ) + ", aux arrondis près)"
                    } ?: "")
            } ?: " · total = somme des parts lues") +
            ". Parts en % de la somme.",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

@Composable
private fun SliceLegendRow(slice: ChartSlice, percent: Double) {
    // Deux lignes par part : à 400 dp, libellé + valeur sur
    // une ligne se chevauchent (rendu de contrôle v0.3.17).
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(sliceColor(slice.key)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                slice.label,
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
                maxLines = 1,
            )
        }
        Text(
            fmtKwh2(slice.kwh) + " · " +
                String.format(Locale.FRANCE, "%.1f %%", percent),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = IsyColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.padding(start = 19.dp),
        )
    }
}

/** Barres horizontales par source, échelle kWh écrite. */
@Composable
fun SourceBars(bars: List<ChartBar>, totalKwh: Double?) {
    val maxKwh = bars.maxOfOrNull { it.kwh } ?: 0.0
    if (maxKwh <= 0.0) return
    val palette = listOf(
        IsyColors.Solar, IsyColors.AccentGreen,
        IsyColors.Accent, IsyColors.AccentBlue,
        Color(0xFFFB923C),
    )
    bars.forEachIndexed { index, bar ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                bar.label,
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
                modifier = Modifier.weight(1f),
                maxLines = 2,
            )
            Text(
                fmtKwh2(bar.kwh),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(IsyColors.SurfaceMuted)
                .border(
                    1.dp, IsyColors.GridLineFaint,
                    RoundedCornerShape(7.dp),
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(
                        (bar.kwh / maxKwh).toFloat()
                            .coerceIn(0.02f, 1f),
                    )
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(palette[index % palette.size]),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
    val sum = bars.sumOf { it.kwh }
    Text(
        "Échelle : barre pleine = ${fmtKwh2(maxKwh)} (plus " +
            "grande source). Somme des barres : " +
            fmtKwh2(sum) +
            (totalKwh?.let {
                " · production du jour affichée : " + fmtKwh2(it)
            } ?: "") + ".",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

/**
 * Barres groupées 7 jours production/consommation, grille
 * kWh visible, jour sans donnée = pas de barre, libellé « — ».
 */
@Composable
fun SevenDayBars(days: List<DayBars>) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LegendDot(IsyColors.Solar, "Production (kWh)")
        LegendDot(IsyColors.AccentBlue, "Consommation (kWh)")
    }
    Spacer(Modifier.height(8.dp))
    val maxKwh = days.flatMap {
        listOfNotNull(it.productionKwh, it.consumptionKwh)
    }.maxOfOrNull { it } ?: 0.0
    val axisMax = when {
        maxKwh <= 5.0 -> 5.0
        maxKwh <= 10.0 -> 10.0
        maxKwh <= 20.0 -> 20.0
        maxKwh <= 40.0 -> 40.0
        else -> (maxKwh / 20.0).let {
            kotlin.math.ceil(it) * 20.0
        }
    }
    val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.FRANCE)
    val dateFmt = DateTimeFormatter.ofPattern("dd/MM", Locale.FRANCE)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(202.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.SurfaceMuted),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(202.dp),
        ) {
            val leftPad = 44.dp.toPx()
            val rightPad = 10.dp.toPx()
            val topPad = 10.dp.toPx()
            val bottomPad = 46.dp.toPx()
            val plotW = size.width - leftPad - rightPad
            val plotH = size.height - topPad - bottomPad
            val paint = android.graphics.Paint().apply {
                color = IsyColors.AxisLabel.toArgb()
                textSize = 10.dp.toPx()
                isAntiAlias = true
            }
            // Grille kWh : 0, moitié, max.
            for (value in listOf(0.0, axisMax / 2, axisMax)) {
                val yy = topPad + plotH -
                    (value / axisMax).toFloat() * plotH
                drawLine(
                    color = if (value == 0.0) {
                        IsyColors.GridZero
                    } else {
                        IsyColors.GridLine
                    },
                    start = Offset(leftPad, yy),
                    end = Offset(leftPad + plotW, yy),
                    strokeWidth = if (value == 0.0) {
                        1.6.dp.toPx()
                    } else {
                        1.dp.toPx()
                    },
                )
                drawContext.canvas.nativeCanvas.drawText(
                    String.format(
                        Locale.FRANCE, "%.0f kWh", value,
                    ),
                    2.dp.toPx(), yy + 3.dp.toPx(), paint,
                )
            }
            val groupW = plotW / days.size
            val barW = groupW * 0.30f
            days.forEachIndexed { index, day ->
                val groupX = leftPad + index * groupW
                fun bar(
                    kwh: Double?,
                    x: Float,
                    color: Color,
                ) {
                    if (kwh == null) return
                    val h = (kwh / axisMax).toFloat() * plotH
                    drawRect(
                        color = color,
                        topLeft = Offset(
                            x, topPad + plotH - h,
                        ),
                        size = Size(barW, h.coerceAtLeast(2f)),
                    )
                }
                bar(
                    day.productionKwh,
                    groupX + groupW * 0.14f, IsyColors.Solar,
                )
                bar(
                    day.consumptionKwh,
                    groupX + groupW * 0.52f, IsyColors.AccentBlue,
                )
                val labelPaint = android.graphics.Paint(paint)
                labelPaint.textAlign =
                    android.graphics.Paint.Align.CENTER
                // Jour et date sur deux lignes : à 400 dp,
                // « ven. 12/12 » en une ligne chevauche le
                // groupe voisin (rendu de contrôle v0.3.17).
                drawContext.canvas.nativeCanvas.drawText(
                    day.date.format(dayFmt), groupX + groupW / 2,
                    size.height - 30.dp.toPx(), labelPaint,
                )
                drawContext.canvas.nativeCanvas.drawText(
                    day.date.format(dateFmt), groupX + groupW / 2,
                    size.height - 16.dp.toPx(), labelPaint,
                )
                if (!day.hasData) {
                    drawContext.canvas.nativeCanvas.drawText(
                        "—", groupX + groupW / 2,
                        topPad + plotH - 6.dp.toPx(), labelPaint,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    val sources = days.mapNotNull { it.sourceLabel }.distinct()
    Text(
        "7 derniers jours, aujourd'hui inclus. Jour sans " +
            "donnée : pas de barre (« — »), jamais un zéro " +
            "inventé." +
            if (sources.isNotEmpty()) {
                " Sources : " + sources.joinToString(", ") + "."
            } else {
                ""
            },
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
}

/** Carte camemberts du Bilan (production + consommation). */
@Composable
fun SplitChartsCard(
    production: ChartSplit?,
    consumption: ChartSplit?,
    perimeterLabel: String,
) {
    if (production == null && consumption == null) return
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.PieChart,
            "Répartitions — $perimeterLabel",
            IsyColors.Solar,
        )
        production?.let {
            SplitDonut(
                "Répartition de la production", it, "production",
            )
        }
        if (production != null && consumption != null) {
            Spacer(Modifier.height(16.dp))
        }
        consumption?.let {
            SplitDonut(
                "Répartition de la consommation", it,
                "consommation",
            )
        }
    }
}

/** Carte barres 7 jours du Bilan. */
@Composable
fun SevenDayCard(days: List<DayBars>) {
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.BarChart,
            "Production et consommation — 7 jours",
            IsyColors.Accent,
        )
        SevenDayBars(days)
    }
}
