package fr.sos82.isycloudbuddy.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.curveSegments
import fr.sos82.isycloudbuddy.domain.earliestHistoryDate
import fr.sos82.isycloudbuddy.domain.freshness
import fr.sos82.isycloudbuddy.domain.pvDeviation
import fr.sos82.isycloudbuddy.domain.pvSeriesStats
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Courbes de production du jour par source (v0.3.3), pour vérifier
 * les remontées : PV toit Isypower (brut, avant fusion), PV sol
 * Titan, et chaque connecteur externe. Un trou de données rompt la
 * courbe (pas d'interpolation trompeuse), le toucher donne l'heure
 * et les valeurs par source, la fraîcheur de chaque source est
 * affichée avec son âge.
 */

/** Au-delà de 20 min sans relevé, la courbe se rompt. */
private const val GAP_MS = 20 * 60_000L

private val EXTERNAL_COLORS = listOf(
    Color(0xFF22D3EE), Color(0xFFF472B6),
    Color(0xFFFB923C), Color(0xFFA78BFA),
)

private data class CurveSeries(
    val key: String,
    val label: String,
    val color: Color,
    val samples: List<PvSample>,
    val expectedMs: Long,
    val cadenceLabel: String,
    val yieldDayKwh: Double? = null,
    val lastFetchedAtMs: Long? = null,
    val roleMode: PvRoleMode? = null,
)

fun formatClockMs(atMs: Long, withSeconds: Boolean = false): String {
    val pattern = if (withSeconds) "HH:mm:ss" else "HH:mm"
    return Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern))
}

/**
 * Ligne de fraîcheur d'une source : heure du dernier relevé et âge,
 * orange et « figé » si l'âge dépasse deux fois la cadence attendue.
 */
@Composable
fun FreshnessText(
    fetchedAtMs: Long,
    nowMs: Long,
    expectedMs: Long,
    cadenceLabel: String? = null,
) {
    if (fetchedAtMs <= 0L) {
        Text(
            "Aucun relevé pour le moment.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.Warning,
        )
        return
    }
    val fresh = freshness(fetchedAtMs, nowMs, expectedMs)
    Text(
        if (fresh.frozen) {
            "Figé depuis ${fresh.ageText} — dernier relevé à " +
                formatClockMs(fetchedAtMs, withSeconds = true) +
                (cadenceLabel?.let { " · $it" } ?: "")
        } else {
            "Relevé à ${formatClockMs(fetchedAtMs, withSeconds = true)}" +
                " · il y a ${fresh.ageText}" +
                (cadenceLabel?.let { " · $it" } ?: "")
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (fresh.frozen) IsyColors.Warning else IsyColors.TextSecondary,
        fontWeight = if (fresh.frozen) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
fun ProductionCurveCard(
    stationId: Long,
    history: List<HistorySample>,
    pvSamples: List<PvSample>,
    pvSources: List<PvSourceConfig>,
    pvConnectors: List<PvConnectorData>,
    isypowerFetchedAtMs: Long,
    refreshMinutes: Int,
    nowMs: Long,
    expert: Boolean,
    demo: Boolean,
    standalone: Boolean = false,
    pastCloudCurves: Map<String, PastCloudCurve> = emptyMap(),
    pastCloudCurveLoading: String? = null,
    pastCloudCurveLoadingSinceMs: Long? = null,
    onLoadPastCloudCurve: (Long, LocalDate) -> Unit = { _, _ -> },
    batteries: List<Pair<String, String>> = emptyList(),
    onRetryPastCloudCurve: (Long, LocalDate) -> Unit =
        { _, _ -> },
) {
    val zone = ZoneId.systemDefault()
    // Navigation par jour : jour passé lu d'abord dans le cloud
    // Isypower (v0.3.12, courbe officielle), courbes par source
    // locale en complément distinct étiqueté (échantillons par
    // source 7 jours, toit/sol jusqu'à 40 jours).
    val today = LocalDate.now(zone)
    var selectedDate by remember { mutableStateOf(today) }
    val isToday = selectedDate == today
    val dayStartMs = selectedDate.atStartOfDay(zone)
        .toInstant().toEpochMilli()
    val dayEndMs = selectedDate.plusDays(1).atStartOfDay(zone)
        .toInstant().toEpochMilli()
    val isypowerExpectedMs = if (demo) 30 * 60_000L
    else refreshMinutes.coerceAtLeast(3) * 60_000L

    val series = remember(
        history, pvSamples, pvSources, pvConnectors, dayStartMs, demo,
    ) {
        val today = history.filter {
            it.stationId == stationId && it.atMs in dayStartMs until dayEndMs
        }
        val list = mutableListOf<CurveSeries>()
        val roof = today.mapNotNull { sample ->
            sample.pvRoofW?.let {
                PvSample("isypower:roof", sample.atMs, it)
            }
        }
        if (roof.isNotEmpty() || demo) {
            list += CurveSeries(
                key = "isypower:roof",
                label = "PV toit Isypower",
                color = IsyColors.Solar,
                samples = roof,
                expectedMs = isypowerExpectedMs,
                cadenceLabel = "cloud toutes les ~$refreshMinutes min",
                lastFetchedAtMs = isypowerFetchedAtMs,
            )
        }
        val ground = today.mapNotNull { sample ->
            sample.pvGroundW?.let {
                PvSample("isypower:ground", sample.atMs, it)
            }
        }
        if (ground.isNotEmpty()) {
            list += CurveSeries(
                key = "isypower:ground",
                label = "PV sol Titan",
                color = IsyColors.AccentGreen,
                samples = ground,
                expectedMs = isypowerExpectedMs,
                cadenceLabel = "cloud toutes les ~$refreshMinutes min",
                lastFetchedAtMs = isypowerFetchedAtMs,
            )
        }
        pvSources.filter { it.enabled }.forEachIndexed { index, config ->
            val data = pvConnectors.firstOrNull { it.sourceId == config.sourceId }
            list += CurveSeries(
                key = config.sourceId,
                label = "${config.label} · ${config.placementDisplay}",
                color = EXTERNAL_COLORS[index % EXTERNAL_COLORS.size],
                samples = pvSamples.filter {
                    it.sourceKey == config.sourceId &&
                        it.atMs in dayStartMs until dayEndMs
                },
                expectedMs = PvCadence.intervalMs(config)
                    ?: isypowerExpectedMs,
                cadenceLabel = PvCadence.label(config),
                yieldDayKwh = if (isToday) {
                    data?.yieldDayKwh
                } else {
                    pvSamples
                        .filter {
                            it.sourceKey == config.sourceId &&
                                it.atMs in dayStartMs until dayEndMs &&
                                it.yieldDayKwh != null
                        }
                        .maxByOrNull { it.atMs }
                        ?.yieldDayKwh
                },
                lastFetchedAtMs = if (isToday) data?.fetchedAtMs else null,
                roleMode = config.roleMode,
            )
        }
        list
    }

    val hasCloud = !demo && !standalone
    androidx.compose.runtime.LaunchedEffect(selectedDate, stationId, hasCloud) {
        if (!isToday && hasCloud) {
            onLoadPastCloudCurve(stationId, selectedDate)
        }
    }
    var hidden by remember { mutableStateOf<Set<String>>(emptySet()) }
    var cursorMs by remember { mutableStateOf<Long?>(null) }
    val visible = series.filter { it.key !in hidden }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.ShowChart,
            "Courbes par source",
            IsyColors.Accent,
        )
        DateNavBar(
            selected = selectedDate,
            today = today,
            earliestWithData = earliestHistoryDate(
                history, pvSamples, zone,
            ),
            onSelect = { selectedDate = it; cursorMs = null },
        )
        Text(
            if (!isToday && hasCloud) {
                "Jour passé : courbe lue dans le cloud Isypower " +
                    "(périmètre Isypower) ci-dessous, puis courbes " +
                    "par source locale en complément. Touchez une " +
                    "légende pour masquer ou afficher une série."
            } else {
                "Courbes par source locale (historique local, " +
                    "relevés quand l'application est ouverte" +
                    if (isToday && hasCloud) {
                        " ; la courbe cloud du jour complet " +
                            "est sur l'Accueil, graphique " +
                            "Puissances du jour, vue Cloud). "
                    } else {
                        "). "
                    } +
                    "Chaque source a sa courbe, relevée à son rythme. " +
                    "Un trou dans une courbe = période sans " +
                    "relevé, rien n'est interpolé. Touchez la " +
                    "courbe pour lire les valeurs à une heure " +
                    "donnée ; touchez une légende pour masquer ou " +
                    "afficher une source. Historique local : " +
                    "échantillons par source conservés 7 jours, " +
                    "toit/sol Isypower jusqu'à 40 jours, depuis " +
                    "l'installation."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (!isToday && hasCloud) {
            Spacer(Modifier.height(10.dp))
            CloudDayCurveSection(
                date = selectedDate,
                dayStartMs = dayStartMs,
                dayEndMs = dayEndMs,
                entry = pastCloudCurves[selectedDate.toString()],
                loading = pastCloudCurveLoading ==
                    selectedDate.toString(),
                loadingSinceMs = pastCloudCurveLoadingSinceMs,
                batteries = batteries,
                localSocSeries = batteries.mapNotNull {
                        (deviceId, name) ->
                    val values = history.filter {
                        it.stationId == stationId &&
                            it.atMs in dayStartMs until dayEndMs
                    }.mapNotNull { sample ->
                        sample.socByDevice[deviceId]
                            ?.let { sample.atMs to it }
                    }
                    if (values.isEmpty()) null
                    else name to values
                },
                expert = expert,
                onRetry = {
                    onRetryPastCloudCurve(stationId, selectedDate)
                },
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Courbes par source locale (complément)",
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
            )
        }
        if (series.all { it.samples.isEmpty() }) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Aucune donnée locale ce jour-là : aucun relevé " +
                    "enregistré (avant l'installation, ou jour " +
                    "hors des 7 derniers jours pour les sources " +
                    "externes). Rien n'est inventé.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Warning,
            )
        }
        Spacer(Modifier.height(10.dp))

        // Légende basculable.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            series.forEach { s ->
                val isHidden = s.key in hidden
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            hidden = if (isHidden) hidden - s.key
                            else hidden + s.key
                        }
                        .padding(vertical = 3.dp, horizontal = 4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(
                                if (isHidden) Color.Transparent else s.color,
                            )
                            .border(1.5.dp, s.color, CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        s.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isHidden) {
                            IsyColors.TextSecondary
                        } else {
                            IsyColors.TextPrimary
                        },
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Text(
                        s.samples.lastOrNull()?.let {
                            formatPowerAbsW(it.powerW)
                        } ?: "—",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isHidden) {
                            IsyColors.TextSecondary
                        } else {
                            s.color
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Échelle recalculée selon les séries visibles (v0.3.12).
        val axis = fr.sos82.isycloudbuddy.domain.powerAxis(
            0.0,
            visible.flatMap { it.samples }
                .maxOfOrNull { it.powerW } ?: 0.0,
        )
        val yMax = axis.maxW
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(IsyColors.SurfaceMuted)
                .pointerInput(dayStartMs) {
                    detectTapGestures { offset ->
                        cursorMs = xToTime(offset.x, size.width, dayStartMs)
                    }
                }
                .pointerInput(dayStartMs) {
                    detectHorizontalDragGestures { change, _ ->
                        cursorMs = xToTime(
                            change.position.x, size.width, dayStartMs,
                        )
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                val leftPad = 54.dp.toPx()
                val rightPad = 14.dp.toPx()
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotW = size.width - leftPad - rightPad
                val plotH = size.height - topPad - bottomPad
                fun x(atMs: Long): Float =
                    leftPad + ((atMs - dayStartMs).toFloat() /
                        (24 * 3600_000f)) * plotW
                fun y(watts: Double): Float =
                    topPad + plotH - (watts / yMax).toFloat() * plotH

                val gridPaint = Paint().apply {
                    color = IsyColors.AxisLabel.toArgb()
                    textSize = 10.dp.toPx()
                    isAntiAlias = true
                }
                // Grille horizontale alignée sur les graduations
                // rondes en kW, ligne zéro marquée.
                for (watts in axis.ticksW) {
                    val yy = y(watts)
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
                // Heures 00:00 → 23:59.
                for ((hour, hourLabel) in
                    fr.sos82.isycloudbuddy.domain.DAY_HOUR_TICKS) {
                    val atMs = dayStartMs + hour * 3600_000L
                    val xx = x(atMs.coerceAtMost(dayEndMs - 1))
                    drawLine(
                        color = IsyColors.GridLineFaint,
                        start = Offset(xx, topPad),
                        end = Offset(xx, topPad + plotH),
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
                // Courbes, rompues sur les trous de données.
                visible.forEach { s ->
                    curveSegments(s.samples, GAP_MS).forEach { segment ->
                        if (segment.size == 1) {
                            drawCircle(
                                color = s.color,
                                radius = 3.dp.toPx(),
                                center = Offset(
                                    x(segment[0].atMs), y(segment[0].powerW),
                                ),
                            )
                        } else {
                            val path = Path()
                            segment.forEachIndexed { i, sample ->
                                val px = x(sample.atMs)
                                val py = y(sample.powerW)
                                if (i == 0) path.moveTo(px, py)
                                else path.lineTo(px, py)
                            }
                            drawPath(
                                path = path,
                                color = s.color,
                                style = Stroke(width = 2.2.dp.toPx()),
                            )
                        }
                    }
                }
                // Curseur.
                cursorMs?.let { atMs ->
                    val xx = x(atMs)
                    drawLine(
                        color = IsyColors.TextPrimary.copy(alpha = 0.7f),
                        start = Offset(xx, topPad),
                        end = Offset(xx, topPad + plotH),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    visible.forEach { s ->
                        nearestSample(s.samples, atMs)?.let { sample ->
                            drawCircle(
                                color = s.color,
                                radius = 4.dp.toPx(),
                                center = Offset(xx, y(sample.powerW)),
                            )
                        }
                    }
                }
            }
        }

        cursorMs?.let { atMs ->
            Spacer(Modifier.height(8.dp))
            Text(
                "À ${formatClockMs(atMs)} :",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
            )
            visible.forEach { s ->
                val sample = nearestSample(s.samples, atMs)
                SensorRow(
                    s.label,
                    if (sample == null) {
                        "pas de relevé"
                    } else {
                        formatPowerAbsW(sample.powerW) +
                            " (relevé ${formatClockMs(sample.atMs)})"
                    },
                    valueColor = s.color,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            if (isToday) "Comparaison du jour" else "Comparaison — ${formatDayLabel(selectedDate, today)}",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        series.forEach { s ->
            val stats = pvSeriesStats(s.samples, GAP_MS)
            Spacer(Modifier.height(8.dp))
            SensorRow(s.label, formatPowerAbsW(stats.lastPowerW), valueColor = s.color)
            Text(
                buildString {
                    append("max du jour ")
                    append(formatPowerAbsW(stats.maxPowerW))
                    stats.maxAtMs?.let { append(" à ${formatClockMs(it)}") }
                    append(" · énergie du jour ")
                    when {
                        s.yieldDayKwh != null ->
                            append(formatEnergyKwh(s.yieldDayKwh) + " (compteur source)")
                        stats.yieldDayKwh != null ->
                            append(formatEnergyKwh(stats.yieldDayKwh) + " (compteur source)")
                        stats.integratedKwh != null ->
                            append(
                                formatEnergyKwh(stats.integratedKwh) +
                                    " (estimation intégrée des échantillons)",
                            )
                        else -> append("—")
                    }
                    if (expert) append(" · ${stats.sampleCount} échantillons")
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            if (isToday) {
                FreshnessText(
                    fetchedAtMs = s.lastFetchedAtMs
                        ?: stats.lastAtMs ?: 0L,
                    nowMs = nowMs,
                    expectedMs = s.expectedMs,
                    cadenceLabel = if (expert) s.cadenceLabel else null,
                )
            } else if (stats.lastAtMs != null) {
                Text(
                    "Dernier relevé du jour à " +
                        formatClockMs(stats.lastAtMs) + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        // Écart entre une source en remplacement et le PV toit brut
        // Isypower : mêmes panneaux supposés, écart honnêtement libellé.
        val roofSeries = series.firstOrNull { it.key == "isypower:roof" }
        if (roofSeries != null) {
            series.filter { it.roleMode == PvRoleMode.REPLACE_ROOF }
                .forEach { s ->
                    val deviation = pvDeviation(s.samples, roofSeries.samples)
                    Spacer(Modifier.height(8.dp))
                    if (deviation == null) {
                        Text(
                            "Écart ${s.label} vs PV toit Isypower : pas " +
                                "encore assez de relevés communs en " +
                                "production pour conclure.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    } else {
                        Text(
                            "Écart ${s.label} vs PV toit Isypower : " +
                                (if (deviation.percent >= 0) "+" else "") +
                                formatDecimalFr(deviation.percent, 1) +
                                " % en moyenne sur ${deviation.pairs} " +
                                "relevés communs du jour (écart moyen " +
                                formatPowerAbsW(deviation.meanAbsDiffW) +
                                "). Relevés non simultanés : un écart " +
                                "de quelques % peut venir du décalage " +
                                "des lectures.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (abs(deviation.percent) >= 15.0) {
                                IsyColors.Warning
                            } else {
                                IsyColors.TextSecondary
                            },
                        )
                    }
                }
        }

        if (expert) {
            val external = series.filter { it.roleMode != null }
            if (external.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Derniers échantillons bruts (Expert)",
                    style = MaterialTheme.typography.titleSmall,
                    color = IsyColors.TextPrimary,
                )
                external.forEach { s ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${s.label} · ${s.cadenceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = s.color,
                    )
                    s.samples.takeLast(8).reversed().forEach { sample ->
                        SensorRow(
                            formatClockMs(sample.atMs, withSeconds = true),
                            formatPowerAbsW(sample.powerW) +
                                " · il y a " +
                                fr.sos82.isycloudbuddy.domain.ageText(
                                    (nowMs - sample.atMs).coerceAtLeast(0),
                                ),
                        )
                    }
                    if (s.samples.isEmpty()) {
                        Text(
                            "Aucun échantillon aujourd'hui.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}


private data class CloudSeriesAlias(
    val key: String,
    val label: String,
    val color: Color,
    val values: List<Pair<Long, Double>>,
    val isSoc: Boolean = false,
)

/**
 * Séries SOC de la courbe cloud : par batterie si le cloud les
 * ventile, sinon historique local par batterie (libellé),
 * sinon SOC moyen unique libellé comme tel. Jamais inventé.
 */
private fun socSeriesList(
    curve: fr.sos82.isycloudbuddy.domain.CloudDayCurve,
    batteries: List<Pair<String, String>>,
    localSocSeries: List<Pair<String, List<Pair<Long, Double>>>>,
    points: List<fr.sos82.isycloudbuddy.domain.CloudCurvePoint>,
): List<CloudSeriesAlias> {
    val colors = listOf(
        Color(0xFF34D399), Color(0xFFA78BFA), Color(0xFFF472B6),
        Color(0xFF22D3EE), Color(0xFFFBBF24), Color(0xFF94A3B8),
    )
    if (curve.socSeriesByKey.isNotEmpty()) {
        return curve.socSeriesByKey.entries
            .sortedBy { it.key }
            .mapIndexed { index, (key, values) ->
                CloudSeriesAlias(
                    "soc:$key",
                    "SOC " + (batteries.getOrNull(index)?.second
                        ?: key.replaceFirstChar {
                            it.uppercase()
                        }) + " (%)",
                    colors[index % colors.size],
                    values, isSoc = true,
                )
            }
    }
    if (localSocSeries.isNotEmpty()) {
        return localSocSeries.mapIndexed { index, (name, values) ->
            CloudSeriesAlias(
                "soc:local:$name",
                "SOC $name (%) · historique local",
                colors[index % colors.size],
                values, isSoc = true,
            )
        }
    }
    val average = points.mapNotNull { p ->
        p.socPercent?.let { p.atMs to it }
    }
    return if (average.isEmpty()) {
        emptyList()
    } else {
        listOf(
            CloudSeriesAlias(
                "soc",
                if (batteries.size > 1) {
                    "SOC moyen (%)"
                } else {
                    "SOC batterie (%)"
                },
                colors[1], average, isSoc = true,
            ),
        )
    }
}

/**
 * Courbe du jour passé lue dans le cloud Isypower (v0.3.12) :
 * production, batterie (signée), chargeur VE, consommation,
 * réseau (signé), SOC en pointillés sur axe 0–100 %. Légende
 * basculable, curseur au toucher. Périmètre Isypower.
 */
@Composable
private fun CloudDayCurveSection(
    date: LocalDate,
    dayStartMs: Long,
    dayEndMs: Long,
    entry: PastCloudCurve?,
    loading: Boolean,
    loadingSinceMs: Long? = null,
    batteries: List<Pair<String, String>> = emptyList(),
    localSocSeries: List<Pair<String, List<Pair<Long, Double>>>> =
        emptyList(),
    expert: Boolean = false,
    onRetry: () -> Unit = {},
) {
    Text(
        "Courbe du jour — lue dans le cloud Isypower",
        style = MaterialTheme.typography.titleSmall,
        color = IsyColors.TextPrimary,
    )
    Spacer(Modifier.height(4.dp))
    val curve = entry?.curve
    if (expert) {
        CloudDiagnosticLine(
            period = fr.sos82.isycloudbuddy.domain.Period.DAY,
            anchor = date,
            entry = null,
            curveEntry = entry,
            curveLoading = loading,
            curveLoadingSinceMs = loadingSinceMs,
            reportExpected = false,
        )
        Spacer(Modifier.height(8.dp))
    }
    if (curve == null || !curve.hasData) {
        Text(
            when {
                loading -> "Lecture de la courbe cloud…"
                entry == null ->
                    "Lecture cloud pas encore lancée."
                else -> entry.message
                    ?: "Aucune courbe cloud pour ce jour."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (loading) {
                IsyColors.Accent
            } else {
                IsyColors.TextSecondary
            },
        )
        if (!loading) {
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = "Réessayer la lecture cloud",
                compact = true,
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }
    val points = curve.points
    // Forme réelle de la courbe (v0.3.17) : canaux extra
    // pv1..pv4 sommés en production, ct2/ct3 sommés en
    // réseau ; SOC absent de cette forme = dit, pas fabriqué
    // (le SOC local, s'il existe, reste affiché à part).
    if (curve.channelsPresent.isNotEmpty()) {
        Text(
            "Canaux lus dans le cloud : " +
                curve.channelsPresent.sorted()
                    .joinToString(", ") +
                ". Production = somme des chaînes pv*, " +
                "réseau = somme des pinces ct* " +
                "(+ import / − export)." +
                if (!curve.hasSoc) {
                    " Cette courbe ne fournit pas le SOC " +
                        "des batteries."
                } else {
                    ""
                },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
    }
    val allSeries = listOf(
        CloudSeriesAlias(
            "pv", "Production solaire", IsyColors.Solar,
            points.mapNotNull { p -> p.pvW?.let { p.atMs to it } },
        ),
        CloudSeriesAlias(
            "battery", "Batterie (+ charge / − décharge)",
            Color(0xFFFB923C),
            points.mapNotNull { p -> p.batteryW?.let { p.atMs to it } },
        ),
        CloudSeriesAlias(
            "ev", "Chargeur VE", IsyColors.AccentGreen,
            points.mapNotNull { p -> p.evW?.let { p.atMs to it } },
        ),
        CloudSeriesAlias(
            "consumption", "Consommation", IsyColors.AccentBlue,
            points.mapNotNull { p ->
                p.consumptionW?.let { p.atMs to it }
            },
        ),
        CloudSeriesAlias(
            "grid", "Réseau (+ import / − export)",
            Color(0xFFF1F5F9),
            points.mapNotNull { p -> p.gridW?.let { p.atMs to it } },
        ),
    ) + socSeriesList(curve, batteries, localSocSeries, points)
    val allSeriesFiltered = allSeries.filter {
        it.values.isNotEmpty()
    }
    var hidden by remember(date) { mutableStateOf<Set<String>>(emptySet()) }
    var cursorMs by remember(date) { mutableStateOf<Long?>(null) }
    val visible = allSeriesFiltered.filter { it.key !in hidden }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        allSeriesFiltered.forEach { s ->
            val isHidden = s.key in hidden
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        hidden = if (isHidden) hidden - s.key
                        else hidden + s.key
                    }
                    .padding(vertical = 3.dp, horizontal = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(
                            if (isHidden) Color.Transparent else s.color,
                        )
                        .border(1.5.dp, s.color, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    s.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isHidden) {
                        IsyColors.TextSecondary
                    } else {
                        IsyColors.TextPrimary
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(
                    s.values.lastOrNull()?.let { (_, v) ->
                        if (s.isSoc) formatPercent1(v)
                        else formatPowerW(v)
                    } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isHidden) {
                        IsyColors.TextSecondary
                    } else {
                        s.color
                    },
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    // Échelle recalculée selon les séries visibles, négatifs
    // batterie/réseau inclus, graduations rondes en kW.
    val powerValues = visible.filter { !it.isSoc }
        .flatMap { it.values }.map { it.second }
    val axis = fr.sos82.isycloudbuddy.domain.powerAxis(
        powerValues.minOfOrNull { it } ?: 0.0,
        powerValues.maxOfOrNull { it } ?: 0.0,
    )
    val yMax = axis.maxW
    val yMin = axis.minW
    val socVisible = visible.any { it.isSoc }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.SurfaceMuted)
            .pointerInput(dayStartMs) {
                detectTapGestures { offset ->
                    cursorMs = xToTime(offset.x, size.width, dayStartMs)
                }
            }
            .pointerInput(dayStartMs) {
                detectHorizontalDragGestures { change, _ ->
                    cursorMs = xToTime(
                        change.position.x, size.width, dayStartMs,
                    )
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(220.dp)) {
            val leftPad = 54.dp.toPx()
            // Axe droit SOC en % quand la série SOC est affichée.
            val rightPad = if (socVisible) 46.dp.toPx()
            else 14.dp.toPx()
            val topPad = 10.dp.toPx()
            val bottomPad = 20.dp.toPx()
            val plotW = size.width - leftPad - rightPad
            val plotH = size.height - topPad - bottomPad
            fun x(atMs: Long): Float =
                leftPad + ((atMs - dayStartMs).toFloat() /
                    (24 * 3600_000f)) * plotW
            fun yPower(watts: Double): Float =
                topPad + ((yMax - watts) / (yMax - yMin)).toFloat() *
                    plotH
            fun ySoc(percent: Double): Float =
                topPad + plotH -
                    (percent.coerceIn(0.0, 100.0) / 100.0).toFloat() *
                    plotH
            val gridPaint = Paint().apply {
                color = IsyColors.AxisLabel.toArgb()
                textSize = 10.dp.toPx()
                isAntiAlias = true
            }
            for (watts in axis.ticksW) {
                val yy = yPower(watts)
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
            if (socVisible) {
                val socPaint = Paint().apply {
                    color = Color(0xFFA78BFA).toArgb()
                    textSize = 10.dp.toPx()
                    isAntiAlias = true
                }
                for (percent in fr.sos82.isycloudbuddy.domain
                    .SOC_TICKS_PERCENT) {
                    drawContext.canvas.nativeCanvas.drawText(
                        "${percent.toInt()} %",
                        leftPad + plotW + 6.dp.toPx(),
                        ySoc(percent) + 3.dp.toPx(),
                        socPaint,
                    )
                }
            }
            for ((hour, hourLabel) in
                fr.sos82.isycloudbuddy.domain.DAY_HOUR_TICKS) {
                val atMs = dayStartMs + hour * 3600_000L
                val xx = x(atMs.coerceAtMost(dayEndMs - 1))
                drawLine(
                    color = IsyColors.GridLineFaint,
                    start = Offset(xx, topPad),
                    end = Offset(xx, topPad + plotH),
                    strokeWidth = 1.dp.toPx(),
                )
                drawContext.canvas.nativeCanvas.drawText(
                    hourLabel,
                    (xx - 16.dp.toPx()).coerceIn(
                        leftPad,
                        leftPad + plotW - 36.dp.toPx(),
                    ),
                    size.height - 5.dp.toPx(),
                    gridPaint,
                )
            }
            visible.forEach { s ->
                val sorted = s.values.sortedBy { it.first }
                if (sorted.size == 1) {
                    drawCircle(
                        color = s.color,
                        radius = 3.dp.toPx(),
                        center = Offset(
                            x(sorted[0].first),
                            if (s.isSoc) ySoc(sorted[0].second)
                            else yPower(sorted[0].second),
                        ),
                    )
                } else if (sorted.isNotEmpty()) {
                    val path = Path()
                    sorted.forEachIndexed { i, (atMs, v) ->
                        val px = x(atMs)
                        val py = if (s.isSoc) ySoc(v) else yPower(v)
                        if (i == 0) path.moveTo(px, py)
                        else path.lineTo(px, py)
                    }
                    drawPath(
                        path = path,
                        color = s.color,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            pathEffect = if (s.isSoc) {
                                androidx.compose.ui.graphics.PathEffect
                                    .dashPathEffect(
                                        floatArrayOf(
                                            8.dp.toPx(), 6.dp.toPx(),
                                        ),
                                    )
                            } else {
                                null
                            },
                        ),
                    )
                }
            }
            cursorMs?.let { atMs ->
                val xx = x(atMs)
                drawLine(
                    color = IsyColors.TextPrimary.copy(alpha = 0.7f),
                    start = Offset(xx, topPad),
                    end = Offset(xx, topPad + plotH),
                    strokeWidth = 1.2.dp.toPx(),
                )
            }
        }
    }
    cursorMs?.let { atMs ->
        Spacer(Modifier.height(8.dp))
        Text(
            "À ${formatClockMs(atMs)} (lu dans le cloud) :",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = IsyColors.TextPrimary,
        )
        visible.forEach { s ->
            val nearest = s.values.minByOrNull { abs(it.first - atMs) }
            SensorRow(
                s.label,
                if (nearest == null ||
                    abs(nearest.first - atMs) > 30 * 60_000L
                ) {
                    "pas de relevé"
                } else if (s.isSoc) {
                    formatPercent1(nearest.second) +
                        " (relevé ${formatClockMs(nearest.first)})"
                } else {
                    formatPowerW(nearest.second) +
                        " (relevé ${formatClockMs(nearest.first)})"
                },
                valueColor = s.color,
            )
        }
    }
    Text(
        "${points.size} points lus dans le cloud pour ce jour, " +
            "périmètre Isypower (production externe non incluse).",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

private fun xToTime(xPx: Float, widthPx: Int, dayStartMs: Long): Long {
    // Mêmes marges que le dessin : 44 dp à gauche, 8 dp à droite,
    // approximées en fraction pour rester indépendant de la densité
    // dans le geste (le curseur reste cohérent à quelques minutes).
    val leftFraction = 0.14f
    val rightFraction = 0.02f
    val fraction = ((xPx / widthPx) - leftFraction) /
        (1f - leftFraction - rightFraction)
    return dayStartMs +
        (fraction.coerceIn(0f, 1f) * 24 * 3600_000f).toLong()
}

private fun nearestSample(samples: List<PvSample>, atMs: Long): PvSample? {
    val nearest = samples.minByOrNull { abs(it.atMs - atMs) } ?: return null
    return if (abs(nearest.atMs - atMs) <= GAP_MS) nearest else null
}

/** Plafond d'échelle lisible : pas de 250 W, 500 W puis 1 kW. */
private fun niceCeilW(maxW: Double): Double {
    if (maxW <= 0) return 1000.0
    val step = when {
        maxW <= 1000 -> 250.0
        maxW <= 3000 -> 500.0
        else -> 1000.0
    }
    return ceil(maxW / step) * step
}
