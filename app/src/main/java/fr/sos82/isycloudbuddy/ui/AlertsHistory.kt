package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import fr.sos82.isycloudbuddy.domain.UpgradeSnooze
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Alertes en cours, évaluées sur l'état actuel. L'alerte
 * « mise à jour firmware disponible » peut être oubliée
 * pour la journée (v0.3.46-dev) : masquée aujourd'hui,
 * elle réapparaît demain si toujours disponible. Le badge
 * par appareil dans Appareils reste, lui, informatif.
 */
@Composable
fun AlertsCard(station: Station, socLowPercent: Int, socHighPercent: Int) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(
            "alertes_oubliees", android.content.Context.MODE_PRIVATE,
        )
    }
    val today = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
    }
    var snoozed by remember {
        mutableStateOf(
            prefs.getStringSet("cles", emptySet()) ?: emptySet(),
        )
    }
    val alerts = mutableListOf<Pair<String, Color>>()
    station.devices.filter { it.onlineState == 0 }.forEach { device ->
        alerts += "Appareil hors ligne : ${device.name}" to IsyColors.Error
    }
    val upgradeDevices = station.devices.filter {
        it.upgradeAvailable == true &&
            !UpgradeSnooze.isSnoozed(snoozed, today, it.deviceId)
    }
    station.live.batterySocPercent?.let { soc ->
        if (soc <= socLowPercent) {
            alerts += "Batterie faible : ${formatPercent(soc)} " +
                "(seuil $socLowPercent %)" to IsyColors.Warning
        }
        if (soc >= socHighPercent) {
            alerts += "Batterie pleine : ${formatPercent(soc)} " +
                "(seuil $socHighPercent %)" to IsyColors.AccentGreen
        }
    }
    if (alerts.isEmpty() && upgradeDevices.isEmpty()) return

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Notifications, "Alertes en cours", IsyColors.Warning)
        alerts.forEach { (message, color) ->
            Row(
                modifier = Modifier.padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip("!", color)
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                )
            }
        }
        if (upgradeDevices.isNotEmpty()) {
            // v0.3.47 : bien visible, nombre d'appareils.
            Text(
                "⬆ Mise à jour Isypower disponible — " +
                    upgradeDevices.size + " appareil(s)",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.Warning,
            )
            Spacer(Modifier.height(4.dp))
        }
        upgradeDevices.forEach { device ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(IsyColors.Warning.copy(alpha = 0.14f))
                    .border(1.5.dp, IsyColors.Warning, RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusChip("MAJ", IsyColors.Warning)
                    Text(
                        "Mise à jour firmware disponible : " +
                            device.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = IsyColors.TextPrimary,
                    )
                }
                GhostButton(
                    text = "Oublier pour la journée",
                    compact = true,
                    onClick = {
                        val updated = UpgradeSnooze.prune(
                            snoozed, today,
                        ) + UpgradeSnooze.key(today, device.deviceId)
                        snoozed = updated
                        prefs.edit().putStringSet("cles", updated)
                            .apply()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun HistoryCard(
    station: Station,
    history: List<HistorySample>,
    demo: Boolean,
    hiddenSeries: Set<String> = emptySet(),
    onToggleSeries: (String) -> Unit = {},
    // Choix Local / Cloud (v0.3.25) : historique local accumulé
    // application ouverte, ou courbe du jour lue dans le cloud
    // Isypower. Sans compte (cloudAvailable=false), local seul.
    source: fr.sos82.isycloudbuddy.domain.DayCurveSource =
        fr.sos82.isycloudbuddy.domain.DayCurveSource.LOCAL,
    cloudAvailable: Boolean = false,
    cloudEntry: PastCloudCurve? = null,
    cloudLoading: Boolean = false,
    externalSourceLabels: List<String> = emptyList(),
    refreshMinutes: Int = 3,
    onSourceChange: (
        fr.sos82.isycloudbuddy.domain.DayCurveSource,
    ) -> Unit = {},
    onLoadCloud: () -> Unit = {},
    onRetryCloud: () -> Unit = {},
    smartMeter: fr.sos82.isycloudbuddy.domain
        .IsySmartMeterSettings =
        fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings(),
) {
    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now(zone)
    val dayStartMs = today.atStartOfDay(zone).toInstant()
        .toEpochMilli()
    val dayEndMs = today.plusDays(1).atStartOfDay(zone)
        .toInstant().toEpochMilli()
    val samples = history
        .filter {
            it.stationId == station.stationId &&
                it.atMs in dayStartMs until dayEndMs
        }
        .sortedBy { it.atMs }
    val effectiveSource = fr.sos82.isycloudbuddy.domain
        .effectiveDayCurveSource(source, cloudAvailable)
    val cloudMode = effectiveSource ==
        fr.sos82.isycloudbuddy.domain.DayCurveSource.CLOUD
    // Vue Cloud : lecture immédiate, puis relecture à la cadence
    // cloud réglée (le cache du ViewModel expire au même rythme,
    // aucune boucle de requêtes).
    androidx.compose.runtime.LaunchedEffect(
        cloudMode, station.stationId, refreshMinutes,
    ) {
        if (cloudMode) {
            while (true) {
                onLoadCloud()
                kotlinx.coroutines.delay(
                    refreshMinutes.coerceAtLeast(3) * 60_000L,
                )
            }
        }
    }

    data class DaySeries(
        val key: String,
        val label: String,
        val color: Color,
        val values: List<Pair<Long, Double>>,
        val isSoc: Boolean = false,
    )

    val socColors = listOf(
        Color(0xFF34D399), Color(0xFFA78BFA), Color(0xFFF472B6),
        Color(0xFF22D3EE), Color(0xFFFBBF24), Color(0xFF94A3B8),
    )
    val batteries = station.devices.filter { it.isBattery }
    // Smart Meter mono/tri (v0.3.48) : libellés et séries
    // sondes. Non réglé = historique, aucune série en plus.
    val gridLabel = when (smartMeter.wiring) {
        fr.sos82.isycloudbuddy.domain.IsyMeterWiring.MONO ->
            "Réseau Linky (+/−)"
        fr.sos82.isycloudbuddy.domain.IsyMeterWiring.TRI ->
            "Réseau total (+/−)"
        else -> "Réseau (+/−)"
    }
    val probeDefs = listOf(
        Triple("phaseL1", "Phase L1 (+/−)", Color(0xFF38BDF8)),
        Triple("phaseL2", "Phase L2 (+/−)", Color(0xFFA78BFA)),
        Triple("phaseL3", "Phase L3 (+/−)", Color(0xFFF472B6)),
        Triple("prodSondeB", "Production sonde B", Color(0xFFFBBF24)),
        Triple("prodSondeC", "Production sonde C", Color(0xFF34D399)),
    )
    val localSeries = buildList {
        add(
            DaySeries(
                "daycurve:pv", "PV", IsyColors.Solar,
                samples.mapNotNull { s ->
                    s.pvPowerW?.let { s.atMs to it }
                },
            ),
        )
        add(
            DaySeries(
                "daycurve:maison", "Maison", IsyColors.Accent,
                samples.mapNotNull { s ->
                    s.consumptionW?.let { s.atMs to it }
                },
            ),
        )
        if (station.devices.any { it.isEvse }) {
            add(
                DaySeries(
                    "daycurve:borne", "Borne",
                    Color(0xFF2DD4BF),
                    samples.mapNotNull { s ->
                        s.evPowerW?.let { s.atMs to it }
                    },
                ),
            )
        }
        if (batteries.isNotEmpty()) add(
            DaySeries(
                "daycurve:batterie", "Batterie (+/−)",
                Color(0xFFFB923C),
                samples.mapNotNull { s ->
                    s.batteryPowerW?.let { s.atMs to it }
                },
            ),
        )
        add(
            DaySeries(
                "daycurve:reseau", gridLabel,
                Color(0xFFF1F5F9),
                samples.mapNotNull { s ->
                    val grid = if (smartMeter.isSet &&
                        s.channelsW.isNotEmpty()
                    ) {
                        fr.sos82.isycloudbuddy.domain
                            .smartMeterGridW(
                                s.channelsW, s.gridPowerW,
                                smartMeter,
                            )
                    } else {
                        s.gridPowerW
                    }
                    grid?.let { s.atMs to it }
                },
            ),
        )
        // Micro prise backup (v0.3.52-dev) : série locale
        // nommée, hors total PV, seulement si détecté.
        add(
            DaySeries(
                "daycurve:backupMicro",
                "Micro backup (info)",
                Color(0xFF2DD4BF),
                samples.mapNotNull { s ->
                    s.backupMicroW?.let { s.atMs to it }
                },
            ),
        )
        probeDefs.forEach { (key, label, color) ->
            add(
                DaySeries(
                    "daycurve:$key", label, color,
                    samples.mapNotNull { s ->
                        fr.sos82.isycloudbuddy.domain
                            .smartMeterProbeSeries(
                                s.channelsW, smartMeter,
                            )[key]?.let { s.atMs to it }
                    },
                ),
            )
        }
        // SOC par batterie : historique par deviceId (v0.3.14).
        // Anciens points sans ventilation : SOC moyen libellé
        // comme tel, jamais présenté comme individuel.
        var socIndex = 0
        batteries.forEach { device ->
            val values = samples.mapNotNull { s ->
                s.socByDevice[device.deviceId.toString()]
                    ?.let { s.atMs to it }
            }
            if (values.isNotEmpty()) {
                add(
                    DaySeries(
                        "daycurve:soc:${device.deviceId}",
                        "SOC ${device.name}",
                        socColors[socIndex % socColors.size],
                        values, isSoc = true,
                    ),
                )
                socIndex++
            }
        }
        if (socIndex == 0 && batteries.isNotEmpty()) {
            val average = samples.mapNotNull { s ->
                s.batterySocPercent?.let { s.atMs to it }
            }
            if (average.isNotEmpty()) {
                add(
                    DaySeries(
                        "daycurve:soc:moyen",
                        if (batteries.size > 1) {
                            "SOC moyen (non ventilé)"
                        } else {
                            "SOC ${batteries.first().name}"
                        },
                        socColors[0], average, isSoc = true,
                    ),
                )
            }
        }
    }.filter { it.values.isNotEmpty() }

    // Séries cloud : mêmes clés daycurve:* que le local (les
    // bascules on/off suivent d'une vue à l'autre), limitées à
    // ce que le cloud Isypower expose. SOC : ventilé par
    // batterie si le cloud le fournit, sinon moyen cloud, sinon
    // absent et dit (v0.3.27 : plus aucun repli historique
    // local dans la vue Cloud, séparation stricte des sources).
    val cloudCurve = cloudEntry?.curve
    val cloudPoints = cloudCurve?.points.orEmpty()
    val cloudSeries = if (!cloudMode || cloudCurve == null) {
        emptyList()
    } else {
        buildList {
            add(
                DaySeries(
                    "daycurve:pv", "PV", IsyColors.Solar,
                    cloudPoints.mapNotNull { pt ->
                        pt.pvW?.let { pt.atMs to it }
                    },
                ),
            )
            add(
                DaySeries(
                    "daycurve:maison", "Maison", IsyColors.Accent,
                    cloudPoints.mapNotNull { pt ->
                        pt.consumptionW?.let { pt.atMs to it }
                    },
                ),
            )
            if (station.devices.any { it.isEvse }) {
                add(
                    DaySeries(
                        "daycurve:borne", "Borne",
                        Color(0xFF2DD4BF),
                        cloudPoints.mapNotNull { pt ->
                            pt.evW?.let { pt.atMs to it }
                        },
                    ),
                )
            }
            if (batteries.isNotEmpty()) add(
                DaySeries(
                    "daycurve:batterie", "Batterie (+/−)",
                    Color(0xFFFB923C),
                    cloudPoints.mapNotNull { pt ->
                        pt.batteryW?.let { pt.atMs to it }
                    },
                ),
            )
            add(
                DaySeries(
                    "daycurve:reseau", gridLabel,
                    Color(0xFFF1F5F9),
                    cloudPoints.mapNotNull { pt ->
                        val grid = if (smartMeter.isSet) {
                            fr.sos82.isycloudbuddy.domain
                                .smartMeterGridW(
                                    pt.channelsW,
                                    pt.directGridW ?: pt.gridW,
                                    smartMeter,
                                )
                        } else {
                            pt.gridW
                        }
                        grid?.let { pt.atMs to it }
                    },
                ),
            )
            probeDefs.forEach { (key, label, color) ->
                add(
                    DaySeries(
                        "daycurve:$key", label, color,
                        cloudPoints.mapNotNull { pt ->
                            fr.sos82.isycloudbuddy.domain
                                .smartMeterProbeSeries(
                                    pt.channelsW, smartMeter,
                                )[key]?.let { pt.atMs to it }
                        },
                    ),
                )
            }
            var socIndex = 0
            if (cloudCurve.socSeriesByKey.isNotEmpty()) {
                cloudCurve.socSeriesByKey.entries
                    .sortedBy { it.key }
                    .forEach { (_, values) ->
                        val battery = batteries
                            .getOrNull(socIndex)
                        add(
                            DaySeries(
                                if (battery != null) {
                                    "daycurve:soc:" +
                                        battery.deviceId
                                } else {
                                    "daycurve:soc:cloud$socIndex"
                                },
                                "SOC " + (battery?.name
                                    ?: "batterie " +
                                    (socIndex + 1)),
                                socColors[socIndex %
                                    socColors.size],
                                values, isSoc = true,
                            ),
                        )
                        socIndex++
                    }
            }
            if (socIndex == 0 && batteries.isNotEmpty()) {
                val average = cloudPoints.mapNotNull { pt ->
                    pt.socPercent?.let { pt.atMs to it }
                }
                if (average.isNotEmpty()) {
                    add(
                        DaySeries(
                            "daycurve:soc:moyen",
                            if (batteries.size > 1) {
                                "SOC moyen (non ventilé)"
                            } else {
                                "SOC ${batteries.first().name}"
                            },
                            socColors[0], average, isSoc = true,
                        ),
                    )
                    socIndex++
                }
            }
        }.filter { it.values.isNotEmpty() }
    }
    val series = if (cloudMode) cloudSeries else localSeries
    val visible = series.filter { it.key !in hiddenSeries }
    var cursorMs by androidx.compose.runtime.remember(dayStartMs) {
        androidx.compose.runtime.mutableStateOf<Long?>(null)
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.ShowChart, "Puissances du jour",
            IsyColors.Accent,
        )
        if (cloudAvailable) {
            SegmentedTabs(
                labels = listOf("Local", "Cloud"),
                selected = fr.sos82.isycloudbuddy.domain
                    .dayCurveSegmentForSource(effectiveSource),
                onSelect = { index ->
                    onSourceChange(
                        fr.sos82.isycloudbuddy.domain
                            .dayCurveSourceForSegment(index),
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            when {
                demo -> "Courbe fictive du mode démo."
                else -> fr.sos82.isycloudbuddy.domain
                    .dayCurveScopeText(
                        effectiveSource, externalSourceLabels,
                    )
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        if (cloudMode && series.isEmpty()) {
            // Échec ou vide cloud : dit honnêtement, retour au
            // local en un toucher, jamais de graphique vide.
            Text(
                when {
                    cloudLoading ->
                        "Lecture de la courbe cloud du jour…"
                    cloudEntry == null ->
                        "Lecture cloud pas encore lancée."
                    else -> cloudEntry.message
                        ?: "Aucune courbe cloud pour aujourd'hui."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (cloudLoading) {
                    IsyColors.Accent
                } else {
                    IsyColors.Warning
                },
            )
            if (!cloudLoading) {
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "Réessayer la lecture cloud",
                    compact = true,
                    onClick = onRetryCloud,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = "Revenir à l'historique local",
                    compact = true,
                    onClick = {
                        onSourceChange(
                            fr.sos82.isycloudbuddy.domain
                                .DayCurveSource.LOCAL,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            return@BentoCard
        }
        if (!cloudMode && samples.size < 2) {
            Text(
                "Historique local en cours d'accumulation : la " +
                    "courbe apparaîtra après quelques " +
                    "rafraîchissements (un point toutes les " +
                    "3 minutes environ, application ouverte)." +
                    if (cloudAvailable) {
                        " La vue Cloud, elle, montre déjà la " +
                            "journée complète."
                    } else {
                        ""
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            return@BentoCard
        }
        if (cloudMode && cloudEntry?.message != null) {
            Text(
                cloudEntry.message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
            Spacer(Modifier.height(6.dp))
        }
        if (cloudMode && cloudCurve != null &&
            cloudCurve.channelStats.isNotEmpty() &&
            cloudPoints.all {
                (fr.sos82.isycloudbuddy.domain.smartMeterGridW(
                    it.channelsW, it.directGridW ?: it.gridW,
                    smartMeter,
                ) ?: 0.0) == 0.0
            }
        ) {
            Text(
                "Diagnostic réseau cloud : canaux lus " +
                    cloudCurve.channelStats.entries
                        .sortedBy { it.key }
                        .joinToString(", ") { (k, v) ->
                            val name = fr.sos82.isycloudbuddy
                                .domain.smartMeterChannelLabel(
                                    k, smartMeter,
                                )
                            "$name ${v.first.toInt()}…" +
                                "${v.second.toInt()} W"
                        } + ".",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            "Touchez une série pour l'afficher ou la masquer ; " +
                "touchez la courbe pour lire les valeurs.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        // Légende basculable on/off, sélection persistante.
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            series.chunked(2).forEach { rowSeries ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    rowSeries.forEach { s ->
                        val hidden = s.key in hiddenSeries
                        Row(
                            verticalAlignment =
                                androidx.compose.ui.Alignment
                                    .CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (hidden) {
                                        Color.Transparent
                                    } else {
                                        s.color.copy(alpha = 0.14f)
                                    },
                                )
                                .border(
                                    1.dp,
                                    if (hidden) {
                                        IsyColors.Border
                                    } else {
                                        s.color
                                    },
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { onToggleSeries(s.key) }
                                .padding(
                                    horizontal = 8.dp,
                                    vertical = 6.dp,
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (hidden) {
                                            Color.Transparent
                                        } else {
                                            s.color
                                        },
                                    )
                                    .border(
                                        1.5.dp, s.color, CircleShape,
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                s.label,
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = if (hidden) {
                                    IsyColors.TextSecondary
                                } else {
                                    IsyColors.TextPrimary
                                },
                                maxLines = 1,
                                overflow = androidx.compose.ui.text
                                    .style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (hidden) "off" else "on",
                                style = MaterialTheme.typography
                                    .labelSmall,
                                color = if (hidden) {
                                    IsyColors.TextSecondary
                                } else {
                                    s.color
                                },
                            )
                        }
                    }
                    if (rowSeries.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        val powerValues = visible.filter { !it.isSoc }
            .flatMap { it.values }.map { it.second }
        val axis = fr.sos82.isycloudbuddy.domain.powerAxis(
            powerValues.minOfOrNull { it } ?: 0.0,
            powerValues.maxOfOrNull { it } ?: 0.0,
        )
        val socVisible = visible.any { it.isSoc }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(IsyColors.SurfaceMuted)
                .pointerInput(dayStartMs) {
                    detectTapGestures { offset ->
                        cursorMs = dayXToTime(
                            offset.x, size.width, dayStartMs,
                        )
                    }
                }
                .pointerInput(dayStartMs) {
                    detectHorizontalDragGestures { change, _ ->
                        cursorMs = dayXToTime(
                            change.position.x, size.width,
                            dayStartMs,
                        )
                    }
                },
        ) {
            Canvas(
                modifier = Modifier.fillMaxWidth().height(220.dp),
            ) {
                val leftPad = 54.dp.toPx()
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
                    topPad + ((axis.maxW - watts) /
                        (axis.maxW - axis.minW)).toFloat() * plotH
                fun ySoc(percent: Double): Float =
                    topPad + plotH -
                        (percent.coerceIn(0.0, 100.0) / 100.0)
                            .toFloat() * plotH
                val paint = android.graphics.Paint().apply {
                    color = IsyColors.AxisLabel.toArgb()
                    textSize = 10.dp.toPx()
                    isAntiAlias = true
                }
                // Grille horizontale alignée sur les graduations
                // kW, zéro marqué.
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
                        axis.labelW(watts), 2.dp.toPx(),
                        yy + 3.dp.toPx(), paint,
                    )
                }
                // Grille verticale alignée sur les heures.
                for ((hour, label) in
                    fr.sos82.isycloudbuddy.domain.DAY_HOUR_TICKS) {
                    val xx = x(
                        (dayStartMs + hour * 3600_000L)
                            .coerceAtMost(dayEndMs - 1),
                    )
                    drawLine(
                        color = IsyColors.GridLineFaint,
                        start = Offset(xx, topPad),
                        end = Offset(xx, topPad + plotH),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        (xx - 16.dp.toPx()).coerceIn(
                            leftPad, leftPad + plotW - 36.dp.toPx(),
                        ),
                        size.height - 5.dp.toPx(), paint,
                    )
                }
                if (socVisible) {
                    val socPaint = android.graphics.Paint().apply {
                        color = socColors[0].toArgb()
                        textSize = 10.dp.toPx()
                        isAntiAlias = true
                    }
                    for (percent in fr.sos82.isycloudbuddy.domain
                        .SOC_TICKS_PERCENT) {
                        drawContext.canvas.nativeCanvas.drawText(
                            "${percent.toInt()} %",
                            leftPad + plotW + 6.dp.toPx(),
                            ySoc(percent) + 3.dp.toPx(), socPaint,
                        )
                    }
                }
                visible.forEach { s ->
                    val sorted = s.values.sortedBy { it.first }
                    if (sorted.size == 1) {
                        drawCircle(
                            color = s.color, radius = 3.dp.toPx(),
                            center = Offset(
                                x(sorted[0].first),
                                if (s.isSoc) ySoc(sorted[0].second)
                                else yPower(sorted[0].second),
                            ),
                        )
                    } else if (sorted.isNotEmpty()) {
                        val path = Path()
                        var previousMs: Long? = null
                        sorted.forEach { (atMs, value) ->
                            val px = x(atMs)
                            val py = if (s.isSoc) ySoc(value)
                            else yPower(value)
                            // Trou > 45 min : rupture, pas
                            // d'interpolation trompeuse.
                            if (previousMs == null ||
                                atMs - previousMs!! > 45 * 60_000L
                            ) {
                                path.moveTo(px, py)
                            } else {
                                path.lineTo(px, py)
                            }
                            previousMs = atMs
                        }
                        drawPath(
                            path, s.color,
                            style = Stroke(
                                width = 2.2.dp.toPx(),
                                pathEffect = if (s.isSoc) {
                                    androidx.compose.ui.graphics
                                        .PathEffect.dashPathEffect(
                                            floatArrayOf(
                                                8.dp.toPx(),
                                                6.dp.toPx(),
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
                        color = IsyColors.TextPrimary
                            .copy(alpha = 0.7f),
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
                "À ${formatClockMs(atMs)} :",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = androidx.compose.ui.text.font
                    .FontWeight.Bold,
                color = IsyColors.TextPrimary,
            )
            visible.forEach { s ->
                val nearest = s.values.minByOrNull {
                    kotlin.math.abs(it.first - atMs)
                }
                SensorRow(
                    s.label,
                    if (nearest == null ||
                        kotlin.math.abs(nearest.first - atMs) >
                        45 * 60_000L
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
        if (smartMeter.isSet) {
            Spacer(Modifier.height(6.dp))
            val probeSeries = series.filter {
                it.key.startsWith("daycurve:phase") ||
                    it.key.startsWith("daycurve:prodSonde")
            }
            probeSeries.forEach { s ->
                val (imp, exp) = fr.sos82.isycloudbuddy.domain
                    .integrateSignedKwh(s.values)
                SensorRow(
                    s.label.removeSuffix(" (+/−)") + " du jour",
                    if (s.key.startsWith("daycurve:phase")) {
                        "import " + formatEnergyKwh(imp) +
                            " · export " + formatEnergyKwh(exp) +
                            " (calculé)"
                    } else {
                        formatEnergyKwh(imp + exp) + " (calculé)"
                    },
                    valueColor = s.color,
                )
            }
            Text(
                when (smartMeter.wiring) {
                    fr.sos82.isycloudbuddy.domain
                        .IsyMeterWiring.MONO ->
                        "Smart Meter monophasé : réseau = " +
                            "sonde A sur la phase Linky ; " +
                            "production sondes B/C en séries " +
                            "nommées, hors total PV pour " +
                            "éviter tout double comptage."
                    else ->
                        "Smart Meter triphasé : réseau = " +
                            "L1 + L2 + L3, détail par phase " +
                            "ci-dessus (énergies calculées " +
                            "depuis la courbe)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        val timeFormat = SimpleDateFormat("HH:mm", Locale.FRANCE)
        Text(
            when {
                demo -> "Courbe fictive du mode démo."
                cloudMode -> buildString {
                    append(
                        "${cloudPoints.size} points lus dans le " +
                            "cloud Isypower",
                    )
                    cloudEntry?.fetchedAtMs?.let { fetched ->
                        append(
                            ", dernière lecture à " +
                                timeFormat.format(Date(fetched)),
                        )
                    }
                    append(
                        ". Périmètre Isypower uniquement " +
                            "(PV de la centrale, pas le total " +
                            "Local) ; vos sources externes et " +
                            "locales sont dans la vue Local.",
                    )
                    if (batteries.isNotEmpty() &&
                        series.none { it.isSoc }
                    ) {
                        append(
                            " Le cloud ne fournit pas le SOC " +
                                "sur cette courbe : il est " +
                                "visible dans la vue Local.",
                        )
                    }
                }
                else ->
                    "Historique local : ${samples.size} relevés " +
                        "aujourd'hui, de " +
                        "${timeFormat.format(Date(samples.first().atMs))} " +
                        "à ${timeFormat.format(Date(samples.last().atMs))}. " +
                        "Un trou = application fermée, rien " +
                        "n'est interpolé."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
}

private fun dayXToTime(
    xPx: Float,
    widthPx: Int,
    dayStartMs: Long,
): Long {
    val leftFraction = 0.14f
    val rightFraction = 0.04f
    val fraction = ((xPx / widthPx) - leftFraction) /
        (1f - leftFraction - rightFraction)
    return dayStartMs +
        (fraction.coerceIn(0f, 1f) * 24 * 3600_000f).toLong()
}
