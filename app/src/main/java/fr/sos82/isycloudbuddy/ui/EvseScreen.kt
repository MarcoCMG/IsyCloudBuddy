package fr.sos82.isycloudbuddy.ui

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.DAY_HOUR_TICKS
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.evseControlModeLabel
import fr.sos82.isycloudbuddy.domain.evseStateLabel
import fr.sos82.isycloudbuddy.domain.integrateEvCharge
import fr.sos82.isycloudbuddy.domain.powerAxis
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val EvseColor = Color(0xFFA78BFA)

/**
 * Module Borne dédié (v0.3.13) : les réglages et informations de
 * la borne ne sont plus mélangés dans Appareils. Visible
 * seulement si une borne est découverte ; absent proprement
 * sans compte ou sans borne. État en tête, contrôles regroupés
 * derrière confirmations, statistiques de charge par jour
 * (énergies lues dans le cloud, courbe avec échelles, coût
 * estimé libellé selon les plages HC).
 */
@Composable
fun EvseScreen(
    vm: MainViewModel,
    station: Station,
    busy: Boolean,
    demo: Boolean,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
    expert: Boolean = false,
    onControl: (
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (fr.sos82.isycloudbuddy.domain.Snapshot) ->
            fr.sos82.isycloudbuddy.domain.Snapshot,
    ) -> Unit,
) {
    val state by vm.state.collectAsState()
    val host = rememberControlHost(onControl)
    val device = station.devices.firstOrNull { it.isEvse }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var selectedDate by remember(station.stationId) {
        mutableStateOf(today)
    }
    val isToday = selectedDate == today

    // Jour passé : rapport et courbe lus dans le cloud (v0.3.12).
    LaunchedEffect(selectedDate, station.stationId) {
        if (!isToday && !demo && !state.standalone) {
            vm.loadPastCloudPeriod(station.stationId, Period.DAY, selectedDate)
            vm.loadPastCloudCurve(station.stationId, selectedDate)
        }
    }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp, end = 16.dp,
                top = 12.dp + barInsets.top,
                bottom = 12.dp + barInsets.bottom,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (device == null) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.ElectricCar, "Borne de recharge",
                    EvseColor,
                )
                Text(
                    "Aucune borne de recharge n'est découverte sur " +
                        "cette centrale. Si vous en avez une, vérifiez " +
                        "qu'elle est bien enregistrée dans votre " +
                        "compte Isypower, puis actualisez.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
            return@Column
        }

        var tab by rememberSaveable { mutableStateOf(0) }
        SegmentedTabs(
            labels = listOf("Vue", "Commandes"),
            selected = tab,
            onSelect = { tab = it },
        )

        val live = station.live
        val chargingW = device.evseChargingPowerW ?: live.evPowerW
        val stateLabel = evseStateLabel(
            device.evseCmd?.started, chargingW, device.onlineState,
        )
        val day = station.energy(Period.DAY)

        if (tab == 0) {
        // --- Vue : métriques seules, aucun contrôle borne ---
        // --- Visuel véhicule en tête (v0.3.14) ---
        VehicleHeaderCard(
            vm = vm,
            deviceName = device.name,
            stateLabel = stateLabel,
            chargingW = chargingW,
        )

        // --- État en tête ---
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.ElectricCar, device.name, EvseColor)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        stateLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (stateLabel == "Charge en cours") {
                            IsyColors.AccentGreen
                        } else {
                            IsyColors.TextPrimary
                        },
                    )
                    Text(
                        "Mode " + evseControlModeLabel(device.evseCmd?.controlMode) +
                            if (device.onlineState == 1) {
                                " · en ligne"
                            } else if (device.onlineState == 0) {
                                " · hors ligne"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                BigMetric(
                    formatPowerAbsW(chargingW),
                    "puissance de charge",
                    EvseColor,
                )
            }
            Spacer(Modifier.height(10.dp))
            SensorRow(
                "Énergie de charge aujourd'hui (lue dans le cloud)",
                formatEnergyKwh(day.evKwh),
                valueColor = EvseColor,
            )
            if (expert) {
                var detailExpanded by rememberSaveable {
                    mutableStateOf(false)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            detailExpanded = !detailExpanded
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Détail technique",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = IsyColors.Accent,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Icon(
                        if (detailExpanded) {
                            Icons.Filled.ExpandLess
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription = if (detailExpanded) {
                            "Replier le détail technique"
                        } else {
                            "Déplier le détail technique"
                        },
                        tint = IsyColors.Accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (detailExpanded) {
                    SensorRow(
                        "Ce mois (lu dans le cloud)",
                        formatEnergyKwh(
                            station.energy(Period.MONTH).evKwh,
                        ),
                    )
                    SensorRow(
                        "Cette année (lu dans le cloud)",
                        formatEnergyKwh(
                            station.energy(Period.YEAR).evKwh,
                        ),
                    )
                    SensorRow(
                        "Total (lu dans le cloud)",
                        formatEnergyKwh(
                            station.energy(Period.TOTAL).evKwh,
                        ),
                    )
                    if (device.evseAcPowerW != null) {
                        SensorRow(
                            "Puissance AC d'arrivée",
                            formatPowerAbsW(device.evseAcPowerW),
                        )
                    }
                    Text(
                        "Le cloud n'expose pas l'énergie de la " +
                            "session en cours séparément : " +
                            "l'énergie du jour ci-dessus est la " +
                            "valeur lue, pas un calcul. Le " +
                            "branchement du véhicule n'est pas " +
                            "remonté non plus : « Démarrée, sans " +
                            "charge » peut signifier véhicule " +
                            "absent, charge terminée ou attente " +
                            "du mode Intelligent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }

        } else {
        // --- Commandes : contrôles seuls, rappel compact ---
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.ElectricCar, device.name, EvseColor)
            SensorRow("État", stateLabel)
            SensorRow(
                "Puissance de charge",
                formatPowerAbsW(chargingW),
                valueColor = EvseColor,
            )
        }
        if (state.standalone) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Sans compte Isypower : lecture seule, aucun " +
                        "contrôle envoyé à la borne.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
        } else {
            EvseControls(station, device, busy, host.request)
        }

        }
        if (tab == 0) {
        // --- Statistiques de charge par jour (Vue) ---
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.BarChart,
                "Statistiques de charge",
                EvseColor,
            )
            DateNavBar(
                selected = selectedDate,
                today = today,
                onSelect = { selectedDate = it },
            )
            Spacer(Modifier.height(6.dp))

            val dayStartMs = selectedDate.atStartOfDay(zone)
                .toInstant().toEpochMilli()
            val dayEndMs = selectedDate.plusDays(1).atStartOfDay(zone)
                .toInstant().toEpochMilli()

            // Points de puissance : aujourd'hui = relevés locaux ;
            // jour passé = courbe lue dans le cloud.
            val cloudKey = vm.pastCloudKey(
                station.stationId, Period.DAY, selectedDate,
            )
            val cloudPeriod = state.pastCloudPeriods[cloudKey]
            val cloudCurve = state.pastCloudCurves[selectedDate.toString()]
            val points: List<Pair<Long, Double>> = if (isToday) {
                history
                    .filter {
                        it.stationId == station.stationId &&
                            it.atMs in dayStartMs until dayEndMs
                    }
                    .mapNotNull { sample ->
                        sample.evPowerW?.let { sample.atMs to it }
                    }
                    .sortedBy { it.first }
            } else {
                cloudCurve?.curve?.points
                    ?.mapNotNull { point ->
                        point.evW?.let { point.atMs to it }
                    }
                    ?.sortedBy { it.first }
                    ?: emptyList()
            }
            val readKwh = if (isToday) {
                day.evKwh
            } else {
                cloudPeriod?.report?.energy?.evKwh
            }
            val loading = !isToday &&
                (state.pastCloudLoading == cloudKey ||
                    state.pastCloudCurveLoading == selectedDate.toString())

            when {
                loading && points.isEmpty() && readKwh == null -> Text(
                    "Lecture des statistiques du jour dans le cloud…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.Accent,
                )
                !isToday && cloudPeriod != null &&
                    cloudPeriod.report == null && points.isEmpty() -> Text(
                    cloudPeriod.message
                        ?: "Aucune statistique de charge ce jour-là.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
                points.isEmpty() && readKwh == null -> Text(
                    if (isToday) {
                        "Aucun relevé de charge aujourd'hui pour " +
                            "l'instant : la courbe se remplira dès " +
                            "qu'une charge sera relevée."
                    } else {
                        "Aucune donnée de charge ce jour-là dans " +
                            "le cloud. Rien n'est inventé."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
                else -> {
                    SensorRow(
                        "Énergie de charge du jour (lue dans le cloud)",
                        formatEnergyKwh(readKwh),
                        valueColor = EvseColor,
                    )
                    if (points.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        EvChargeCurve(
                            points = points,
                            dayStartMs = dayStartMs,
                            dayEndMs = dayEndMs,
                        )
                        val integration = remember(
                            points, tariff, tempoColors,
                        ) {
                            integrateEvCharge(
                                points, tariff, tempoColors, zone,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SensorRow(
                            "Énergie intégrée de la courbe (contrôle)",
                            formatEnergyKwh(integration.energyKwh),
                        )
                        if (integration.kwhByPost.isNotEmpty()) {
                            SensorRow(
                                "Répartition estimée par poste",
                                integration.kwhByPost.entries
                                    .joinToString(" · ") { (post, kwh) ->
                                        "$post " + String.format(
                                            Locale.FRANCE, "%.1f kWh", kwh,
                                        )
                                    },
                            )
                        }
                        SensorRow(
                            "Coût de charge estimé",
                            integration.costEur?.let {
                                String.format(Locale.FRANCE, "%.2f €", it)
                            } ?: "couleur Tempo inconnue ce jour-là",
                            valueColor = EvseColor,
                        )
                        Text(
                            "Estimation : courbe de puissance " +
                                if (isToday) {
                                    "relevée localement"
                                } else {
                                    "lue dans le cloud"
                                } +
                                ", découpée à chaque frontière de " +
                                "vos plages HC (double plage et " +
                                "saisons comprises), au prix en " +
                                "vigueur. La part éventuellement " +
                                "solaire n'est pas déduite : le cloud " +
                                "ne ventile pas l'origine de " +
                                "l'énergie de charge.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
            }
        }
        }
        Spacer(Modifier.height(8.dp))
    }
    host.Dialog()
}

/** Courbe de puissance de charge du jour, échelles kW et heures. */

/**
 * En-tête visuel du module Borne (v0.3.14) : illustration par
 * défaut (scène claire fournie par l'utilisateur, recadrée au
 * centre, fond clair assumé) ou photo du véhicule choisie dans
 * la galerie. Même traitement local que la photo maison :
 * orientation EXIF, recadrage centré, ré-encodage sans
 * métadonnées ni GPS, jamais envoyée, suppression = retour à
 * l'illustration. État et puissance en pastilles sombres
 * lisibles sur fond clair comme sur photo.
 */
@Composable
private fun VehicleHeaderCard(
    vm: MainViewModel,
    deviceName: String,
    stateLabel: String,
    chargingW: Double?,
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val hasPhoto = state.vehiclePhotoVersion != 0L
    val photo = remember(state.vehiclePhotoVersion) {
        if (hasPhoto) {
            fr.sos82.isycloudbuddy.data.VehiclePhoto.load(context)
                ?.asImageBitmap()
        } else {
            null
        }
    }
    var showPhotoOptions by remember { mutableStateOf(false) }
    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) vm.importVehiclePhoto(uri)
    }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(
                    fr.sos82.isycloudbuddy.data.VehiclePhoto.ASPECT,
                )
                .clip(RoundedCornerShape(16.dp)),
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo,
                    contentDescription = "Photo de votre véhicule",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Assombrissement réglable pour la lisibilité.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(
                                alpha = state.vehicleDimPercent / 100f,
                            ),
                        ),
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.evse_vehicle),
                    contentDescription =
                        "Illustration : véhicule électrique en charge",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Dégradé bas : pastilles lisibles sur la scène claire
            // comme sur une photo.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.45f),
                            ),
                            startY = 120f,
                        ),
                    ),
            )
            VehiclePill(
                text = deviceName,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
            VehiclePill(
                text = stateLabel,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                accent = stateLabel == "Charge en cours",
            )
            VehiclePill(
                text = formatPowerAbsW(chargingW),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
            )
            // Option photo discrète (v0.3.15) : petite icône
            // crayon en coin, aucun bloc sur la page.
            IconButton(
                onClick = { showPhotoOptions = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription =
                        "Photo du véhicule : options",
                    tint = Color.White,
                )
            }
        }
        if (showPhotoOptions) {
            AlertDialog(
                onDismissRequest = { showPhotoOptions = false },
                title = { Text("Photo du véhicule") },
                text = {
                    Column {
                        Text(
                            "Votre photo reste 100 % sur ce " +
                                "téléphone : jamais envoyée, " +
                                "métadonnées (dont la position " +
                                "GPS éventuelle) retirées à " +
                                "l'import, recadrage centré au " +
                                "format du bandeau.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                        if (hasPhoto) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Assombrissement : " +
                                    "${state.vehicleDimPercent} %",
                                style =
                                    MaterialTheme.typography.bodyMedium,
                            )
                            Slider(
                                value =
                                    state.vehicleDimPercent.toFloat(),
                                onValueChange = {
                                    vm.setVehicleDim(it.roundToInt())
                                },
                                valueRange = 0f..70f,
                                steps = 13,
                                colors = SliderDefaults.colors(
                                    thumbColor = IsyColors.Accent,
                                    activeTrackColor = IsyColors.Accent,
                                    inactiveTrackColor =
                                        IsyColors.SurfaceElevated,
                                ),
                            )
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(10.dp),
                            ) {
                                GhostButton(
                                    text = "Pivoter de 90°",
                                    compact = true,
                                    onClick = {
                                        vm.rotateVehiclePhoto()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                GhostButton(
                                    text = "Retirer la photo",
                                    compact = true,
                                    onClick = {
                                        vm.deleteVehiclePhoto()
                                        showPhotoOptions = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentColor = IsyColors.Error,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Retirer la photo revient à " +
                                    "l'illustration par défaut.",
                                style =
                                    MaterialTheme.typography.bodySmall,
                                color = IsyColors.TextSecondary,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showPhotoOptions = false
                            photoLauncher.launch("image/*")
                        },
                    ) {
                        Text(
                            if (hasPhoto) {
                                "Changer la photo"
                            } else {
                                "Choisir une photo"
                            },
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showPhotoOptions = false },
                    ) { Text("Fermer") }
                },
            )
        }
    }
}

/** Pastille sombre lisible sur fond clair comme sur photo. */
@Composable
private fun VehiclePill(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = if (accent) IsyColors.AccentGreen else Color.White,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun EvChargeCurve(
    points: List<Pair<Long, Double>>,
    dayStartMs: Long,
    dayEndMs: Long,
) {
    var cursorMs by remember(dayStartMs) { mutableStateOf<Long?>(null) }
    val axis = powerAxis(
        0.0, points.maxOfOrNull { it.second } ?: 0.0,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.SurfaceMuted)
            .pointerInput(dayStartMs) {
                detectTapGestures { offset ->
                    cursorMs = evXToTime(offset.x, size.width, dayStartMs)
                }
            }
            .pointerInput(dayStartMs) {
                detectHorizontalDragGestures { change, _ ->
                    cursorMs = evXToTime(
                        change.position.x, size.width, dayStartMs,
                    )
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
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
                topPad + ((axis.maxW - watts) /
                    (axis.maxW - axis.minW)).toFloat() * plotH
            val paint = Paint().apply {
                color = IsyColors.AxisLabel.toArgb()
                textSize = 10.dp.toPx()
                isAntiAlias = true
            }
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
                    axis.labelW(watts), 2.dp.toPx(), yy + 3.dp.toPx(),
                    paint,
                )
            }
            for ((hour, label) in DAY_HOUR_TICKS) {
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
                    size.height - 5.dp.toPx(),
                    paint,
                )
            }
            // Aire sous la courbe + trait, couleur borne.
            val sorted = points.sortedBy { it.first }
            if (sorted.size == 1) {
                drawCircle(
                    EvseColor, radius = 3.dp.toPx(),
                    center = Offset(
                        x(sorted[0].first), y(sorted[0].second),
                    ),
                )
            } else if (sorted.isNotEmpty()) {
                val area = Path().apply {
                    moveTo(x(sorted.first().first), y(0.0))
                    sorted.forEach { (atMs, watts) ->
                        lineTo(x(atMs), y(watts))
                    }
                    lineTo(x(sorted.last().first), y(0.0))
                    close()
                }
                drawPath(area, EvseColor.copy(alpha = 0.25f))
                val line = Path().apply {
                    sorted.forEachIndexed { index, (atMs, watts) ->
                        if (index == 0) moveTo(x(atMs), y(watts))
                        else lineTo(x(atMs), y(watts))
                    }
                }
                drawPath(
                    line, EvseColor,
                    style = Stroke(width = 2.2.dp.toPx()),
                )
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
        val nearest = points.minByOrNull { abs(it.first - atMs) }
        Spacer(Modifier.height(6.dp))
        Text(
            if (nearest == null ||
                abs(nearest.first - atMs) > 45 * 60_000L
            ) {
                "À ${formatClockMs(atMs)} : pas de relevé"
            } else {
                "À ${formatClockMs(atMs)} : " +
                    formatPowerAbsW(nearest.second) +
                    " (relevé ${formatClockMs(nearest.first)})"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
    }
}

private fun evXToTime(xPx: Float, widthPx: Int, dayStartMs: Long): Long {
    val leftFraction = 0.14f
    val rightFraction = 0.04f
    val fraction = ((xPx / widthPx) - leftFraction) /
        (1f - leftFraction - rightFraction)
    return dayStartMs +
        (fraction.coerceIn(0f, 1f) * 24 * 3600_000f).toLong()
}
