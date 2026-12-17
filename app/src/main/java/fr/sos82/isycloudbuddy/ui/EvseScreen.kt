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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.sp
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
import java.util.UUID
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
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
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
        var editingEvProgram by remember {
            mutableStateOf<
                fr.sos82.isycloudbuddy.domain
                    .EvProgramDraft?,
            >(null)
        }
        var confirmEvAction by remember {
            mutableStateOf<
                fr.sos82.isycloudbuddy.domain
                    .EvCalendarAction?,
            >(null)
        }
        SegmentedTabs(
            labels = listOf(
                "Vue", "Commandes", "Planification",
            ),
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

        } else if (tab == 1) {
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
            EvseControls(
                station, device, busy, host.request,
                commandOutcomeSeq =
                    state.commandOutcomeSeq,
                commandOutcomeConfirmed =
                    state.commandOutcomeConfirmed,
            )
        }

        } else {
        // --- Planification (v0.3.85-dev) : lecture
        // et écriture prouvées getEvCalendarV2 /
        // POST saveEvCalendar/{série}, gestion
        // complète, anneau 24 h soigné.
        LaunchedEffect(
            tab, device.deviceId, device.serial,
            device.evseCmd?.controlMode,
        ) {
            if (tab == 2 && !demo && !state.standalone &&
                fr.sos82.isycloudbuddy.domain.EvCalendar
                    .accessibleInMode(
                        device.evseCmd?.controlMode,
                    )
            ) {
                vm.loadEvCalendar(
                    device.deviceId, device.serial,
                )
            }
        }
        val evCalendarState =
            state.evCalendars[device.deviceId]
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.ElectricCar,
                "Planification de la borne",
                EvseColor,
            )
            Text(
                "Programmes de charge du mode " +
                    "Hybride, lus et enregistrés " +
                    "dans le cloud Isypower : ils " +
                    "s'appliquent même téléphone " +
                    "éteint. Chaque envoi est " +
                    "confirmé, puis relu et comparé.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            when {
                !fr.sos82.isycloudbuddy.domain.EvCalendar
                    .accessibleInMode(
                        device.evseCmd?.controlMode,
                    ) -> {
                    Text(
                        "Le planificateur de la borne " +
                            "n'est accessible qu'en " +
                            "mode Hybride. Mode actuel : " +
                            evseControlModeLabel(
                                device.evseCmd
                                    ?.controlMode,
                            ) + ". Aucune bascule ne " +
                            "sera faite sans votre " +
                            "confirmation.",
                        style = MaterialTheme
                            .typography.bodyMedium,
                        color = IsyColors.Warning,
                    )
                    if (!state.standalone &&
                        device.serial != null
                    ) {
                        Spacer(Modifier.height(8.dp))
                        GhostButton(
                            text = "Passer en mode Hybride",
                            compact = true,
                            enabled = !busy,
                            onClick = {
                                val serial =
                                    device.serial!!
                                host.request(
                                    PendingControl(
                                        title = "Mode " +
                                            "de la borne",
                                        description =
                                            "Passer « " +
                                                device.name +
                                                " » en mode " +
                                                "Hybride pour " +
                                                "accéder au " +
                                                "planificateur ? " +
                                                "Hors plages, " +
                                                "le mode " +
                                                "intelligent " +
                                                "solaire " +
                                                "d'abord " +
                                                "s'applique.",
                                        realAction = {
                                            it.setEvseMode(
                                                serial, 2,
                                            )
                                        },
                                        demoTransform = {
                                            snapshot ->
                                            snapshot
                                                .updateDevice(
                                                    device
                                                        .deviceId,
                                                ) { d ->
                                                    d.copy(
                                                        evseCmd =
                                                            d.evseCmd
                                                                ?.copy(
                                                                    controlMode =
                                                                        2,
                                                                ),
                                                    )
                                                }
                                        },
                                    ),
                                )
                            },
                            modifier =
                                Modifier.fillMaxWidth(),
                        )
                    }
                }
                state.standalone -> Text(
                    "Sans compte Isypower, le " +
                        "calendrier cloud de la borne " +
                        "n'est pas accessible.",
                    style =
                        MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                demo -> Text(
                    "Calendrier indisponible en " +
                        "démonstration.",
                    style =
                        MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                evCalendarState?.loading == true &&
                    evCalendarState.calendar == null ->
                    Text(
                        "Lecture du calendrier…",
                        style = MaterialTheme
                            .typography.bodyMedium,
                        color = IsyColors.Accent,
                    )
                evCalendarState?.calendar == null -> {
                    Text(
                        evCalendarState?.error
                            ?: "Calendrier pas encore lu.",
                        style = MaterialTheme
                            .typography.bodyMedium,
                        color = IsyColors.Warning,
                    )
                    Spacer(Modifier.height(8.dp))
                    GhostButton(
                        text = "Relire le calendrier",
                        compact = true,
                        enabled =
                            evCalendarState?.loading != true,
                        onClick = {
                            vm.loadEvCalendar(
                                device.deviceId,
                                device.serial,
                                force = true,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> {
                    val calendar =
                        evCalendarState.calendar!!
                    if (calendar.programs.isEmpty()) {
                        Text(
                            "Aucun programme lu dans " +
                                "le cloud pour cette borne.",
                            style = MaterialTheme
                                .typography.bodyMedium,
                            color =
                                IsyColors.TextSecondary,
                        )
                    }
                    calendar.programs.forEachIndexed {
                        index, program ->
                        if (index > 0) {
                            Spacer(Modifier.height(14.dp))
                        }
                        Text(
                            program.name,
                            style = MaterialTheme
                                .typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = IsyColors.TextPrimary,
                        )
                        Text(
                            when (program.enabled) {
                                true -> "Activé"
                                false -> "Désactivé"
                                null -> "État non remonté"
                            } + " · " +
                                program.weekdaysLabel,
                            style = MaterialTheme
                                .typography.bodySmall,
                            color =
                                IsyColors.TextSecondary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically,
                        ) {
                            Text(
                                if (program.enabled == true) {
                                    "Programme activé"
                                } else {
                                    "Programme désactivé"
                                },
                                style = MaterialTheme
                                    .typography.bodyMedium,
                                color = IsyColors
                                    .TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked =
                                    program.enabled == true,
                                enabled =
                                    evCalendarState.busy != true &&
                                        program.enabled != null,
                                onCheckedChange = { on ->
                                    confirmEvAction =
                                        fr.sos82.isycloudbuddy
                                            .domain
                                            .EvCalendarAction
                                            .SetEnabled(
                                                index,
                                                program.name,
                                                on,
                                            )
                                },
                                colors = sosSwitchColors(),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier =
                                Modifier.fillMaxWidth(),
                            contentAlignment =
                                Alignment.Center,
                        ) {
                            DayRingCanvas(
                                arcs = program.phases
                                    .mapNotNull { phase ->
                                        val startMinute =
                                            phase.startMinute
                                                ?: return@mapNotNull null
                                        val duration =
                                            phase.durationMinutes
                                                ?: return@mapNotNull null
                                        DayRingArc(
                                            startMinute =
                                                startMinute,
                                            durationMinutes =
                                                duration,
                                            color =
                                                evPhaseColor(
                                                    phase.function,
                                                ).copy(
                                                    alpha =
                                                        if (
                                                            program.enabled ==
                                                            false
                                                        ) {
                                                            0.3f
                                                        } else {
                                                            1f
                                                        },
                                                ),
                                        )
                                    },
                            )
                            Column(
                                horizontalAlignment =
                                    Alignment
                                        .CenterHorizontally,
                            ) {
                                Text(
                                    formatEvPlannedDuration(
                                        program
                                            .plannedMinutes,
                                    ),
                                    fontSize = 28.sp,
                                    fontWeight =
                                        FontWeight.Bold,
                                    color =
                                        IsyColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    "planifiées sur 24 h",
                                    style = MaterialTheme
                                        .typography.bodySmall,
                                    color = IsyColors
                                        .TextSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        program.phases
                            .map { it.functionLabel }
                            .distinct()
                            .forEach { label ->
                                val phase = program.phases
                                    .first {
                                        it.functionLabel ==
                                            label
                                    }
                                Row(
                                    verticalAlignment =
                                        Alignment
                                            .CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(
                                                RoundedCornerShape(
                                                    3.dp,
                                                ),
                                            )
                                            .background(
                                                evPhaseColor(
                                                    phase.function,
                                                ),
                                            ),
                                    ) {}
                                    Spacer(
                                        Modifier.width(8.dp),
                                    )
                                    Text(
                                        label,
                                        style = MaterialTheme
                                            .typography
                                            .bodySmall,
                                        color = IsyColors
                                            .TextSecondary,
                                    )
                                }
                                Spacer(
                                    Modifier.height(4.dp),
                                )
                            }
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            3.dp,
                                        ),
                                    )
                                    .background(
                                        IsyColors
                                            .SurfaceElevated,
                                    ),
                            ) {}
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Hors plages : intelligent, " +
                                    "solaire d'abord",
                                style = MaterialTheme
                                    .typography.bodySmall,
                                color =
                                    IsyColors.TextSecondary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        if (program.phases.isEmpty()) {
                            Text(
                                "Aucune période lue pour " +
                                    "ce programme.",
                                style = MaterialTheme
                                    .typography.bodySmall,
                                color = IsyColors
                                    .TextSecondary,
                            )
                        } else {
                            program.phases.forEach { phase ->
                                SensorRow(
                                    "Période",
                                    phase.summary,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                        ) {
                            GhostButton(
                                text = "Modifier",
                                compact = true,
                                enabled =
                                    evCalendarState.busy != true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val id = UUID.randomUUID()
                                        .toString()
                                    editingEvProgram =
                                        fr.sos82.isycloudbuddy
                                            .domain
                                            .EvProgramDraft.from(
                                                id = id,
                                                index = index,
                                                program = program,
                                                phaseIds =
                                                    program.phases
                                                        .map {
                                                            UUID
                                                                .randomUUID()
                                                                .toString()
                                                        },
                                            )
                                },
                            )
                            GhostButton(
                                text = "Supprimer",
                                compact = true,
                                enabled =
                                    evCalendarState.busy != true,
                                modifier = Modifier.weight(1f),
                                contentColor = IsyColors.Error,
                                onClick = {
                                    confirmEvAction =
                                        fr.sos82.isycloudbuddy
                                            .domain
                                            .EvCalendarAction
                                            .Delete(
                                                index,
                                                program.name,
                                            )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    AccentButton(
                        text = "Nouveau programme",
                        compact = true,
                        enabled =
                            evCalendarState.busy != true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            editingEvProgram =
                                fr.sos82.isycloudbuddy.domain
                                    .EvProgramDraft(
                                        id = UUID.randomUUID()
                                            .toString(),
                                        phases = listOf(
                                            fr.sos82
                                                .isycloudbuddy
                                                .domain
                                                .EvPhaseDraft(
                                                    id = UUID
                                                        .randomUUID()
                                                        .toString(),
                                                ),
                                        ),
                                    )
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    GhostButton(
                        text = "Relire le calendrier",
                        compact = true,
                        enabled =
                            evCalendarState.loading != true &&
                                evCalendarState.busy != true,
                        onClick = {
                            vm.loadEvCalendar(
                                device.deviceId,
                                device.serial,
                                force = true,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    evCalendarState.error?.let { error ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            error,
                            style = MaterialTheme
                                .typography.bodySmall,
                            color = IsyColors.Warning,
                        )
                    }
                    if (evCalendarState.busy) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Envoi en cours, puis " +
                                "relecture et comparaison…",
                            style = MaterialTheme
                                .typography.bodySmall,
                            color = IsyColors.Warning,
                        )
                    }
                }
            }
        }
        }
        editingEvProgram?.let { initial ->
            EvProgramEditorDialog(
                initial = initial,
                deviceName = device.name,
                onDismiss = { editingEvProgram = null },
                onSave = { draft ->
                    editingEvProgram = null
                    vm.applyEvCalendarAction(
                        fr.sos82.isycloudbuddy.domain
                            .EvCalendarAction.Save(draft),
                        device.deviceId,
                        device.serial,
                    )
                },
            )
        }
        confirmEvAction?.let { action ->
            AlertDialog(
                onDismissRequest = {
                    confirmEvAction = null
                },
                title = { Text("Confirmer l'action") },
                text = {
                    Text(
                        action.summary +
                            "\n\nBorne : ${device.name}, " +
                            "mode Hybride. Un seul " +
                            "envoi dans le cloud, puis " +
                            "relecture et comparaison. " +
                            "En cas de refus, rien ne " +
                            "sera réessayé " +
                            "automatiquement.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmEvAction = null
                            vm.applyEvCalendarAction(
                                action,
                                device.deviceId,
                                device.serial,
                            )
                        },
                    ) { Text("Confirmer") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            confirmEvAction = null
                        },
                    ) { Text("Annuler") }
                },
            )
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


private fun formatEvPlannedDuration(minutes: Int): String {
    if (minutes <= 0) return "0 h"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) {
        "$hours h"
    } else {
        "$hours h " +
            rest.toString().padStart(2, '0')
    }
}


private fun evPhaseColor(function: String?): Color =
    when (function?.trim()?.lowercase()) {
        "manual", "manuel" -> EvseColor
        "standby", "veille" -> Color(0xFF94A3B8)
        "charging", "charge" -> IsyColors.AccentGreen
        "intelligent", "auto" -> IsyColors.Accent
        else -> EvseColor
    }

/**
 * Édition d'un programme borne (v0.3.85-dev) :
 * brouillon unique stable remplacé par copie à
 * chaque champ, jours lundi→dimanche, périodes
 * Manuel/Veille/Intelligent par pas de 30 min,
 * anneau 24 h d'aperçu, résumé confirmé avant
 * envoi. Hors plages : intelligent solaire d'abord.
 */
@Composable
private fun EvProgramEditorDialog(
    initial: fr.sos82.isycloudbuddy.domain.EvProgramDraft,
    deviceName: String,
    onDismiss: () -> Unit,
    onSave: (
        fr.sos82.isycloudbuddy.domain.EvProgramDraft,
    ) -> Unit,
) {
    var draft by remember(initial.id) {
        mutableStateOf(initial)
    }
    var confirming by remember(initial.id) {
        mutableStateOf(false)
    }
    val error = draft.validate()
    val isNew = draft.index == null
    val planned = draft.phases.sumOf { it.durationMinutes }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    confirming && isNew ->
                        "Confirmer la création"
                    confirming ->
                        "Confirmer la modification"
                    isNew -> "Nouveau programme"
                    else -> "Modifier le programme"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement =
                    Arrangement.spacedBy(10.dp),
            ) {
                if (confirming) {
                    Text(
                        draft.summaryLines()
                            .joinToString("\n") +
                            "\n\nBorne : $deviceName, " +
                            "mode Hybride." +
                            (if (isNew) {
                                "\nLe programme sera créé " +
                                    "dans le cloud" +
                                    if (draft.enabled) {
                                        " et activé."
                                    } else {
                                        ", désactivé."
                                    }
                            } else {
                                "\nLe programme enregistré " +
                                    "dans le cloud sera " +
                                    "remplacé par celui-ci."
                            }) +
                            "\nUn seul envoi, puis " +
                            "relecture et comparaison. " +
                            "En cas de refus, rien ne " +
                            "sera réessayé " +
                            "automatiquement.",
                        style = MaterialTheme
                            .typography.bodyMedium,
                    )
                } else {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = {
                            draft = draft.copy(name = it)
                        },
                        label = {
                            Text("Nom du programme")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                    ) {
                        Text(
                            "Programme activé",
                            style = MaterialTheme
                                .typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = draft.enabled,
                            onCheckedChange = {
                                draft =
                                    draft.copy(enabled = it)
                            },
                            colors = sosSwitchColors(),
                        )
                    }
                    Text(
                        "Jours d'application",
                        style = MaterialTheme
                            .typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = IsyColors.TextPrimary,
                    )
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            "L", "M", "M", "J",
                            "V", "S", "D",
                        ).forEachIndexed { i, label ->
                            val on = draft.weekdays
                                .getOrElse(i) { false }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(
                                        RoundedCornerShape(
                                            10.dp,
                                        ),
                                    )
                                    .background(
                                        if (on) {
                                            IsyColors
                                                .AccentGreen
                                        } else {
                                            IsyColors
                                                .SurfaceElevated
                                        },
                                    )
                                    .clickable {
                                        draft = draft.copy(
                                            weekdays =
                                                draft.weekdays
                                                    .mapIndexed {
                                                        j, day ->
                                                        if (j == i) {
                                                            !day
                                                        } else {
                                                            day
                                                        }
                                                    },
                                        )
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment =
                                    Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    fontWeight =
                                        FontWeight.Bold,
                                    color = if (on) {
                                        Color(0xFF06222B)
                                    } else {
                                        IsyColors
                                            .TextSecondary
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        fr.sos82.isycloudbuddy.domain
                            .EvCalendar
                            .weekdaysText(draft.weekdays),
                        style = MaterialTheme
                            .typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        DayRingCanvas(
                            arcs = draft.phases.map { phase ->
                                DayRingArc(
                                    startMinute =
                                        phase.startMinute,
                                    durationMinutes =
                                        phase.durationMinutes,
                                    color = evPhaseColor(
                                        phase.function.apiValue,
                                    ).copy(
                                        alpha = if (
                                            draft.enabled
                                        ) {
                                            1f
                                        } else {
                                            0.3f
                                        },
                                    ),
                                )
                            },
                        )
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                        ) {
                            Text(
                                formatEvPlannedDuration(
                                    planned,
                                ),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color =
                                    IsyColors.TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                "planifiées sur 24 h",
                                style = MaterialTheme
                                    .typography.bodySmall,
                                color =
                                    IsyColors.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    draft.phases.forEachIndexed { i, phase ->
                        Text(
                            "Période ${i + 1}",
                            style = MaterialTheme
                                .typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IsyColors.TextPrimary,
                        )
                        ChipRow(
                            options =
                                fr.sos82.isycloudbuddy.domain
                                    .EvPhaseFunction.entries
                                    .map { it.label },
                            selected =
                                fr.sos82.isycloudbuddy.domain
                                    .EvPhaseFunction.entries
                                    .indexOf(phase.function),
                            onSelect = { choice ->
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    function =
                                                        fr.sos82
                                                            .isycloudbuddy
                                                            .domain
                                                            .EvPhaseFunction
                                                            .entries[
                                                                choice
                                                            ],
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                        )
                        StepperRow(
                            label = "Début",
                            value =
                                fr.sos82.isycloudbuddy.domain
                                    .formatCloudMinute(
                                        phase.startMinute,
                                    ),
                            onMinus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    startMinute =
                                                        (item
                                                            .startMinute -
                                                            30 +
                                                            1440) %
                                                            1440,
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    startMinute =
                                                        (item
                                                            .startMinute +
                                                            30) %
                                                            1440,
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                        )
                        StepperRow(
                            label = "Fin",
                            value = if (
                                phase.endMinute == 1440
                            ) {
                                "24:00"
                            } else {
                                fr.sos82.isycloudbuddy.domain
                                    .formatCloudMinute(
                                        phase.endMinute,
                                    )
                            },
                            onMinus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    endMinute =
                                                        if (
                                                            item
                                                                .endMinute ==
                                                                1440
                                                        ) {
                                                            1410
                                                        } else {
                                                            (item
                                                                .endMinute -
                                                                30 +
                                                                1440) %
                                                                1440
                                                        },
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    endMinute =
                                                        if (
                                                            item
                                                                .endMinute ==
                                                                1410
                                                        ) {
                                                            1440
                                                        } else if (
                                                            item
                                                                .endMinute ==
                                                                1440
                                                        ) {
                                                            30
                                                        } else {
                                                            (item
                                                                .endMinute +
                                                                30) %
                                                                1440
                                                        },
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                        )
                        if (phase.endMinute != 1440 &&
                            phase.endMinute <=
                            phase.startMinute
                        ) {
                            Text(
                                "Période traversant minuit.",
                                style = MaterialTheme
                                    .typography.bodySmall,
                                color =
                                    IsyColors.TextSecondary,
                            )
                        }
                        Text(
                            phase.summary(),
                            style = MaterialTheme
                                .typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                        if (draft.phases.size > 1) {
                            GhostButton(
                                text =
                                    "Retirer la période " +
                                        "${i + 1}",
                                compact = true,
                                modifier =
                                    Modifier.fillMaxWidth(),
                                contentColor = IsyColors.Error,
                                onClick = {
                                    draft = draft.copy(
                                        phases = draft.phases
                                            .filterIndexed {
                                                j, _ -> j != i
                                            },
                                    )
                                },
                            )
                        }
                    }
                    GhostButton(
                        text = "Ajouter une période",
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = IsyColors.AccentGreen,
                        onClick = {
                            draft = draft.copy(
                                phases = draft.phases +
                                    fr.sos82.isycloudbuddy
                                        .domain.EvPhaseDraft(
                                            id = UUID
                                                .randomUUID()
                                                .toString(),
                                            function =
                                                fr.sos82
                                                    .isycloudbuddy
                                                    .domain
                                                    .EvPhaseFunction
                                                    .STANDBY,
                                            startMinute = 6 * 60,
                                            endMinute = 22 * 60,
                                        ),
                            )
                        },
                    )
                    Text(
                        "Hors plages : intelligent, " +
                            "solaire d'abord.",
                        style = MaterialTheme
                            .typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    error?.let {
                        Text(
                            it,
                            style = MaterialTheme
                                .typography.bodySmall,
                            color = IsyColors.Warning,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = {
                    if (confirming) {
                        onSave(draft)
                    } else {
                        confirming = true
                    }
                },
            ) {
                Text(
                    if (confirming) {
                        "Enregistrer"
                    } else {
                        "Vérifier"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (confirming) {
                        confirming = false
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(
                    if (confirming) "Retour" else "Annuler",
                )
            }
        },
    )
}
