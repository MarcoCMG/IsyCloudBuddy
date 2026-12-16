package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.PanelFieldId
import fr.sos82.isycloudbuddy.domain.forecastFieldDays
import fr.sos82.isycloudbuddy.domain.forecastTotalDays
import fr.sos82.isycloudbuddy.domain.hcTotalLabel
import fr.sos82.isycloudbuddy.domain.nextTariffChange
import fr.sos82.isycloudbuddy.domain.priceAt
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/** Prix en cours et couleurs Tempo (Accueil et Bilan). */
@Composable
fun TariffNowCard(
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    demo: Boolean,
) {
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val price = priceAt(tariff, now, zone, tempoColors)
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Euro, "Tarif en cours", IsyColors.AccentGreen)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    price.label + if (demo && tariff.contract == ContractType.TEMPO) {
                        " (démo)"
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                )
                Text(
                    if (price.priceEurKwh != null) {
                        String.format(Locale.FRANCE, "%.4f €/kWh TTC", price.priceEurKwh)
                    } else {
                        "Couleur inconnue : vérifiez votre connexion ou " +
                            "saisissez-la dans les Réglages."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
            if (tariff.contract == ContractType.TEMPO) {
                val today = tempoDateAt(now, zone)
                TempoDot(tempoColors[today], "Aujourd'hui")
                Spacer(Modifier.width(12.dp))
                TempoDot(tempoColors[today.plusDays(1)], "Demain")
            }
        }
        if (tariff.contract != ContractType.BASE) {
            // Plages du jour (saison comprise) + prochain changement.
            val today = LocalDate.now(zone)
            val ranges = tariff.hcRangesAt(today)
            Spacer(Modifier.height(6.dp))
            Text(
                "Heures creuses" +
                    (if (tariff.hcSeasonalEnabled) {
                        " (${tariff.seasonAt(today).label.lowercase()})"
                    } else {
                        ""
                    }) +
                    " : " +
                    ranges.joinToString(" · ") { it.label() } +
                    " · total " +
                    hcTotalLabel(tariff.hcMinutesPerDay(today)) +
                    " par jour.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            nextTariffChange(tariff, now, zone, tempoColors)
                ?.let { (atMs, next) ->
                    val at = Instant.ofEpochMilli(atMs).atZone(zone)
                    val whenLabel = if (at.toLocalDate() == today) {
                        "à " + at.format(
                            DateTimeFormatter.ofPattern("HH:mm"),
                        )
                    } else {
                        "demain à " + at.format(
                            DateTimeFormatter.ofPattern("HH:mm"),
                        )
                    }
                    Text(
                        "Prochain changement : ${next.label} " +
                            whenLabel +
                            (next.priceEurKwh?.let {
                                String.format(
                                    Locale.FRANCE,
                                    " (%.4f €/kWh)", it,
                                )
                            } ?: "") +
                            ".",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Accent,
                    )
                }
        }
        if (tariff.contract == ContractType.TEMPO) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Journée Tempo de 6 h à 6 h. " +
                    "Couleurs récupérées automatiquement (calendrier-tempo.fr), " +
                    "saisie manuelle possible dans les Réglages.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

/**
 * Prévision solaire (module Production) : estimation aujourd'hui et
 * demain, pic prévu, courbe horaire prévue vs production réelle du
 * jour (historique local). Source Open-Meteo, CC BY 4.0.
 */
@Composable
fun ForecastCard(
    forecast: ForecastData?,
    settings: ForecastSettings,
    station: Station,
    history: List<HistorySample>,
    demo: Boolean,
    onOpenPanelSetup: () -> Unit = {},
) {
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.WbSunny, "Prévision solaire", IsyColors.Solar)
        if (forecast == null || forecast.hours.isEmpty()) {
            Text(
                if (settings.isConfigured) {
                    "Prévision en cours de récupération auprès d'Open-Meteo… " +
                        "Vérifiez votre connexion, puis actualisez."
                } else {
                    "Activez la prévision dans les Réglages : saisissez votre " +
                        "ville et la puissance crête de vos panneaux. La position " +
                        "n'est envoyée qu'à Open-Meteo, sans identifiant."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            return@BentoCard
        }
        val zone = ZoneId.systemDefault()
        val effectiveSettings = if (forecast.demo) {
            settings.copy(
                fieldsConfigured = true,
                roofField = PanelFieldConfig(present = true, peakKwp = 4.0),
                groundField = PanelFieldConfig(present = true, peakKwp = 2.0),
                lossesPercent = 14.0,
            )
        } else {
            settings
        }
        // Total = somme des champs (ou ancien modèle unique sans setup).
        val days = forecastTotalDays(
            forecast, effectiveSettings, station.installedCapacityW, zone,
        )
        val byField = forecastFieldDays(
            forecast, effectiveSettings, station.installedCapacityW, zone,
        )
        val today = LocalDate.now(zone)
        val todayForecast = days.firstOrNull { it.date == today }
        val tomorrowForecast = days.firstOrNull { it.date == today.plusDays(1) }
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatEnergyKwh(todayForecast?.energyKwh),
                    "Estimé aujourd'hui",
                    IsyColors.Solar,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatEnergyKwh(tomorrowForecast?.energyKwh),
                    "Estimé demain",
                    IsyColors.TextPrimary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        todayForecast?.let { day ->
            SensorRow(
                "Pic prévu aujourd'hui",
                formatPowerAbsW(day.peakPowerW) + (day.peakAtMs?.let {
                    " vers " + Instant.ofEpochMilli(it).atZone(zone)
                        .format(DateTimeFormatter.ofPattern("HH:mm"))
                } ?: ""),
            )
        }
        if (effectiveSettings.fieldsConfigured) {
            for (id in PanelFieldId.entries) {
                val fieldDay = byField[id]?.firstOrNull { it.date == today }
                if (fieldDay != null) {
                    SensorRow(
                        "Estimé aujourd'hui · ${id.label}",
                        formatEnergyKwh(fieldDay.energyKwh),
                    )
                }
            }
        }
        SensorRow("Production réelle du jour", formatEnergyKwh(
            station.energy(fr.sos82.isycloudbuddy.domain.Period.DAY).productionKwh
        ))
        if (todayForecast != null) {
            Spacer(Modifier.height(10.dp))
            ForecastChart(todayForecast.hourlyPowerW, history, station.stationId, zone)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip("Prévu", IsyColors.Solar)
                StatusChip("Réel (relevés)", IsyColors.Accent)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            (if (forecast.demo) {
                "Prévision fictive du mode démo. "
            } else {
                "Estimation pour ${forecast.placeLabel ?: "votre lieu"} " +
                    "(${String.format(
                        Locale.FRANCE, "%.1f",
                        effectiveSettings.effectiveFields(station.installedCapacityW)
                            .sumOf { it.second.peakKwp },
                    )} kWc, " +
                    "pertes ${effectiveSettings.lossesPercent.toInt()} %). "
            }) +
                "Données météo : Open-Meteo.com (CC BY 4.0). " +
                "La production réelle dépend de l'ombrage et de l'état des panneaux.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (!settings.fieldsConfigured && !demo) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Vos panneaux toit et sol n'ont pas la même orientation ? " +
                    "Déclarez chaque champ pour une prévision par champ.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            GhostButton(
                text = "Configurer vos champs de panneaux",
                compact = true,
                onClick = onOpenPanelSetup,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ForecastChart(
    hourlyForecastW: Map<Int, Double>,
    history: List<HistorySample>,
    stationId: Long,
    zone: ZoneId,
) {
    val today = LocalDate.now(zone)
    val actualByHour = mutableMapOf<Int, MutableList<Double>>()
    history.filter { it.stationId == stationId }.forEach { sample ->
        val local = Instant.ofEpochMilli(sample.atMs).atZone(zone)
        if (local.toLocalDate() == today && sample.pvPowerW != null) {
            actualByHour.getOrPut(local.hour) { mutableListOf() } += sample.pvPowerW
        }
    }
    val actualAvg = actualByHour.mapValues { (_, values) -> values.average() }
    // Échelle graduée en kW, comme les autres graphiques (v0.3.12).
    val axis = fr.sos82.isycloudbuddy.domain.powerAxis(
        0.0,
        max(
            hourlyForecastW.values.maxOrNull() ?: 0.0,
            actualAvg.values.maxOrNull() ?: 0.0,
        ),
    )
    val maxPower = axis.maxW
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        val leftPad = 54.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val plotW = size.width - leftPad - 8.dp.toPx()
        val plotH = size.height - bottomPad - 6.dp.toPx()
        val slotW = plotW / 24f
        val gridPaint = android.graphics.Paint().apply {
            color = IsyColors.AxisLabel.toArgb()
            textSize = 10.dp.toPx()
            isAntiAlias = true
        }
        for (watts in axis.ticksW) {
            val yy = 6.dp.toPx() + plotH -
                (watts / maxPower).toFloat() * plotH
            drawLine(
                color = if (watts == 0.0) {
                    IsyColors.GridZero
                } else {
                    IsyColors.GridLine
                },
                start = Offset(leftPad, yy),
                end = Offset(leftPad + plotW, yy),
                strokeWidth = if (watts == 0.0) 1.6.dp.toPx() else 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText(
                axis.labelW(watts),
                2.dp.toPx(),
                yy + 3.dp.toPx(),
                gridPaint,
            )
        }
        for ((hour, hourLabel) in
            fr.sos82.isycloudbuddy.domain.DAY_HOUR_TICKS) {
            val xx = leftPad + (hour / 24f) * plotW
            drawLine(
                color = IsyColors.GridLineFaint,
                start = Offset(xx, 6.dp.toPx()),
                end = Offset(xx, 6.dp.toPx() + plotH),
                strokeWidth = 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText(
                hourLabel,
                (xx - 16.dp.toPx()).coerceIn(
                    leftPad, size.width - 44.dp.toPx(),
                ),
                size.height - 5.dp.toPx(),
                gridPaint,
            )
        }
        for (hour in 0..23) {
            val forecastW = hourlyForecastW[hour] ?: 0.0
            if (forecastW > 0) {
                val h = (forecastW / maxPower).toFloat() * plotH
                drawRect(
                    color = IsyColors.Solar.copy(alpha = 0.75f),
                    topLeft = Offset(
                        leftPad + hour * slotW + slotW * 0.15f,
                        6.dp.toPx() + plotH - h,
                    ),
                    size = Size(slotW * 0.7f, h),
                )
            }
            val actualW = actualAvg[hour]
            if (actualW != null && actualW > 0) {
                val h = (actualW / maxPower).toFloat() * plotH
                drawRect(
                    color = IsyColors.Accent,
                    topLeft = Offset(
                        leftPad + hour * slotW + slotW * 0.32f,
                        6.dp.toPx() + plotH - h,
                    ),
                    size = Size(slotW * 0.36f, h),
                )
            }
        }
    }
}
