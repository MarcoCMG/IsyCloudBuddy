package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.BatteryProgram
import fr.sos82.isycloudbuddy.domain.CalendarPeriod
import fr.sos82.isycloudbuddy.domain.CloudDayChart
import fr.sos82.isycloudbuddy.domain.CloudPhaseDraft
import fr.sos82.isycloudbuddy.domain.CloudPhaseFunction
import fr.sos82.isycloudbuddy.domain.CloudProgramDraft
import fr.sos82.isycloudbuddy.domain.BatteryProgramList
import fr.sos82.isycloudbuddy.domain.CloudDeleteVariant
import fr.sos82.isycloudbuddy.domain.CloudProgramEntry
import fr.sos82.isycloudbuddy.domain.CloudProgramStatus
import fr.sos82.isycloudbuddy.domain.CloudProgramTemplates
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.PlannerDayChart
import fr.sos82.isycloudbuddy.domain.cloudControlModeLabel
import fr.sos82.isycloudbuddy.domain.cloudFunctionAction
import fr.sos82.isycloudbuddy.domain.cloudFunctionLabel
import fr.sos82.isycloudbuddy.domain.orderedEntries
import fr.sos82.isycloudbuddy.domain.plannedMinutes
import fr.sos82.isycloudbuddy.domain.scheduleDiagnostic
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Programmes batteries cloud Isypower (v0.3.43,
 * présentation v0.3.45), en tête de Batteries →
 * Planification, par Titan sélectionnée. Le programme
 * sélectionné (actif en mode Calendrier) est en haut,
 * carte bordée de couleur avec grand anneau 24 h ;
 * chaque autre programme a sa propre carte distincte
 * avec petit anneau 24 h, badge Actif / Sélectionné /
 * Inactif et phases en clair. Activation, édition,
 * création, suppression, modèles. Chaque envoi est
 * confirmé par un résumé, relu ensuite ; refus =
 * message honnête, aucun réessai automatique. Hors
 * phases : pilotage automatique. Aucun SOC cible par
 * phase.
 */
@Composable
fun CloudProgramsCard(
    vm: MainViewModel,
    batteries: List<Device>,
    demo: Boolean,
    expert: Boolean,
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.coerceIn(0, batteries.lastIndex)
    val battery = batteries[index]
    val cmd = battery.batteryCmd
    val state = vm.state.value.cloudPrograms[battery.deviceId]
    var editing by remember {
        mutableStateOf<CloudProgramDraft?>(null)
    }
    var confirmActivate by remember {
        mutableStateOf<Pair<Int, String>?>(null)
    }
    var confirmDelete by remember {
        mutableStateOf<Triple<Int, String, Boolean>?>(null)
    }
    var confirmIntelligent by remember { mutableStateOf(false) }
    var confirmDeleteVariant by remember {
        mutableStateOf<
            Triple<Int, String, CloudDeleteVariant>?,
        >(null)
    }

    LaunchedEffect(battery.deviceId, demo) {
        if (!demo) vm.loadCloudPrograms(battery)
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.Schedule,
            "Programmes (cloud Isypower)",
            IsyColors.Accent,
        )
        if (batteries.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                batteries.forEachIndexed { i, item ->
                    val isSelected = i == index
                    Text(
                        item.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) {
                            Color(0xFF06222B)
                        } else {
                            IsyColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 150.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isSelected) {
                                    IsyColors.AccentGreen
                                } else {
                                    IsyColors.Surface
                                },
                            )
                            .border(
                                1.dp,
                                if (isSelected) {
                                    IsyColors.AccentGreen
                                } else {
                                    IsyColors.Border
                                },
                                RoundedCornerShape(50),
                            )
                            .clickable { selected = i }
                            .padding(
                                horizontal = 14.dp, vertical = 10.dp,
                            ),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (demo) {
            Text(
                "Mode démo : aucun programme fictif n'est " +
                    "affiché. Avec votre compte Isypower, " +
                    "vos programmes batteries apparaîtront " +
                    "ici, exécutés par le cloud même " +
                    "téléphone éteint.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            return@BentoCard
        }

        Text(
            "Mode actuel de ${battery.name} : " +
                cloudControlModeLabel(cmd?.controlMode) + "." +
                (cmd?.minSocPercent?.let {
                    " Niveau minimum : $it %."
                } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Hors phases : pilotage automatique. " +
                "Aucun SOC cible par phase : l'énergie " +
                "vaut puissance × durée.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        val list = state?.list
        when {
            state?.loading == true && list == null -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Lecture des programmes…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
            list == null -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    state?.error
                        ?: "Programmes non lus pour le moment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.Warning,
                )
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = "Réessayer",
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        vm.loadCloudPrograms(battery, force = true)
                    },
                )
            }
            else -> {
                state.readAtMs?.let { readAt ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Programmes lus le " +
                            LocalDateTime.ofInstant(
                                Instant.ofEpochMilli(readAt),
                                ZoneId.systemDefault(),
                            ).format(
                                DateTimeFormatter.ofPattern(
                                    "d MMM 'à' H 'h' mm",
                                    java.util.Locale.FRENCH,
                                ),
                            ) + ".",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                if (state.error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Warning,
                    )
                    Spacer(Modifier.height(6.dp))
                    GhostButton(
                        text = "Relire les programmes",
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.busy != true,
                        onClick = {
                            vm.loadCloudPrograms(
                                battery, force = true,
                            )
                        },
                    )
                }
                if (list.programs.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Aucun programme dans le cloud pour " +
                            "cette batterie. Créez-en un " +
                            "ci-dessous ou partez d'un modèle.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IsyColors.TextSecondary,
                    )
                } else {
                    // Sélectionné (actif ou non) en haut,
                    // autres ensuite ; chaque entrée garde
                    // son index cloud pour les actions.
                    val entries =
                        list.orderedEntries(cmd?.controlMode)
                    val hasTop = entries.first().status !=
                        CloudProgramStatus.INACTIVE
                    Spacer(Modifier.height(10.dp))
                    PlannerLabel(
                        when (entries.first().status) {
                            CloudProgramStatus.ACTIVE ->
                                "Programme actif"
                            CloudProgramStatus.SELECTED ->
                                "Programme sélectionné"
                            CloudProgramStatus.INACTIVE ->
                                "Vos programmes"
                        },
                    )
                    if (!hasTop) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Aucun programme n'est " +
                                "sélectionné dans le cloud " +
                                "pour cette batterie : " +
                                "activez-en un ci-dessous " +
                                "pour l'exécuter.",
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.Warning,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ProgramLegend()
                    entries.forEachIndexed { position, entry ->
                        if (hasTop && position == 1) {
                            Spacer(Modifier.height(14.dp))
                            PlannerLabel(
                                "Vos autres programmes",
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        ProgramCard(
                            entry = entry,
                            busy = state.busy,
                            onActivate = {
                                confirmActivate =
                                    entry.index to
                                        entry.program.name
                            },
                            onEdit = {
                                val id = UUID.randomUUID()
                                    .toString()
                                editing = CloudProgramDraft
                                    .from(
                                        id = id,
                                        index = entry.index,
                                        program = entry.program,
                                        phaseIds = entry.program
                                            .phases.map {
                                                UUID.randomUUID()
                                                    .toString()
                                            },
                                    )
                            },
                            onDelete = {
                                confirmDelete = Triple(
                                    entry.index,
                                    entry.program.name,
                                    entry.status !=
                                        CloudProgramStatus
                                            .INACTIVE,
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                AccentButton(
                    text = "Nouveau programme",
                    compact = true,
                    enabled = state.busy != true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        editing = CloudProgramDraft(
                            id = UUID.randomUUID().toString(),
                            phases = listOf(
                                CloudPhaseDraft(
                                    id = UUID.randomUUID()
                                        .toString(),
                                ),
                            ),
                        )
                    },
                )
                Spacer(Modifier.height(10.dp))
                PlannerLabel("Modèles de programme")
                CloudProgramTemplates.all.forEach { template ->
                    Spacer(Modifier.height(8.dp))
                    GhostButton(
                        text = template.title,
                        compact = true,
                        enabled = state.busy != true,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = IsyColors.AccentGreen,
                        onClick = {
                            editing = template.draft(
                                UUID.randomUUID().toString(),
                                listOf(
                                    UUID.randomUUID().toString(),
                                    UUID.randomUUID().toString(),
                                ),
                            )
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        template.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    template.warning?.let { warning ->
                        Text(
                            warning,
                            style =
                                MaterialTheme.typography.bodySmall,
                            color = IsyColors.Warning,
                        )
                    }
                }
                if (cmd?.controlMode != 0) {
                    Spacer(Modifier.height(12.dp))
                    GhostButton(
                        text = "Retour Intelligent",
                        compact = true,
                        enabled = state.busy != true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { confirmIntelligent = true },
                    )
                }
                if (state.busy) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Envoi en cours, puis relecture…",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }

        if (expert) {
            Spacer(Modifier.height(12.dp))
            CloudProgramsDiagnostic(
                battery = battery,
                lastResult = state?.lastResult,
                list = state?.list,
                busy = state?.busy == true,
                onDeleteVariant = { i, name, variant ->
                    confirmDeleteVariant =
                        Triple(i, name, variant)
                },
            )
        }
    }

    editing?.let { initial ->
        CloudProgramEditorDialog(
            initial = initial,
            batteryName = battery.name,
            maxChargeW = cmd?.maxChargePowerW,
            maxDischargeW = cmd?.maxDischargePowerW,
            onDismiss = { editing = null },
            onSave = { draft ->
                vm.saveCloudProgram(battery, draft)
                editing = null
            },
        )
    }

    confirmActivate?.let { (programIndex, name) ->
        AlertDialog(
            onDismissRequest = { confirmActivate = null },
            title = { Text("Activer ce programme ?") },
            text = {
                Text(
                    "« $name » deviendra le programme " +
                        "sélectionné de ${battery.name}" +
                        (if (cmd?.controlMode != 2) {
                            " et la batterie passera en mode " +
                                "Calendrier"
                        } else {
                            ""
                        }) +
                        ". Hors phases : pilotage " +
                        "automatique. Le cloud exécutera " +
                        "le programme même téléphone éteint.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.activateCloudProgram(
                        battery, programIndex, name,
                    )
                    confirmActivate = null
                }) { Text("Activer") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmActivate = null },
                ) { Text("Annuler") }
            },
        )
    }

    confirmDelete?.let { (programIndex, name, isSelected) ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Supprimer ce programme ?") },
            text = {
                Text(
                    "« $name » sera supprimé du cloud " +
                        "pour ${battery.name}. Cette " +
                        "suppression est définitive." +
                        (if (isSelected) {
                            "\n\nAttention : c'est le " +
                                "programme actuellement " +
                                "sélectionné. Après " +
                                "suppression, vérifiez le " +
                                "mode et le programme " +
                                "restant, ici ou dans " +
                                "l'application officielle."
                        } else {
                            ""
                        }),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteCloudProgram(
                        battery, programIndex, name,
                    )
                    confirmDelete = null
                }) { Text("Supprimer définitivement") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = null },
                ) { Text("Annuler") }
            },
        )
    }

    confirmDeleteVariant?.let { (programIndex, name, variant) ->
        AlertDialog(
            onDismissRequest = { confirmDeleteVariant = null },
            title = { Text("Supprimer par cette forme ?") },
            text = {
                Text(
                    variant.confirmation(name, battery.name),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteCloudProgramVariant(
                        battery, programIndex, name, variant,
                    )
                    confirmDeleteVariant = null
                }) { Text("Supprimer définitivement") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDeleteVariant = null },
                ) { Text("Annuler") }
            },
        )
    }

    if (confirmIntelligent) {
        AlertDialog(
            onDismissRequest = { confirmIntelligent = false },
            title = { Text("Retour Intelligent ?") },
            text = {
                Text(
                    "${battery.name} repassera en " +
                        "pilotage Intelligent. Le programme " +
                        "sélectionné reste enregistré dans " +
                        "le cloud, sans être exécuté.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.cloudProgramIntelligent(battery)
                    confirmIntelligent = false
                }) { Text("Retour Intelligent") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmIntelligent = false },
                ) { Text("Annuler") }
            },
        )
    }
}

/** Couleur de badge/bordure selon l'état du programme. */
private fun programStatusColor(
    status: CloudProgramStatus,
): Color = when (status) {
    CloudProgramStatus.ACTIVE -> IsyColors.AccentGreen
    CloudProgramStatus.SELECTED -> IsyColors.AccentBlue
    CloudProgramStatus.INACTIVE -> IsyColors.TextSecondary
}

/** Explication courte de l'état, sous le nom. */
private fun programStatusExplanation(
    status: CloudProgramStatus,
): String = when (status) {
    CloudProgramStatus.ACTIVE ->
        "Exécuté par le cloud (mode Calendrier), " +
            "même téléphone éteint."
    CloudProgramStatus.SELECTED ->
        "Sélectionné, mais non exécuté : activez-le " +
            "pour passer en mode Calendrier."
    CloudProgramStatus.INACTIVE ->
        "Non sélectionné : il n'est pas exécuté."
}

/** Arcs colorés de l'anneau 24 h d'un programme. */
@Composable
private fun rememberProgramArcs(
    program: BatteryProgram,
): List<DayRingArc> = remember(program) {
    val periods = program.phases.map {
        CalendarPeriod(
            start = it.start,
            end = it.end,
            function = it.function,
            powerW = it.power,
        )
    }
    CloudDayChart.segments(periods).mapNotNull { segment ->
        val period = segment.period ?: return@mapNotNull null
        val action = cloudFunctionAction(period.function)
        DayRingArc(
            startMinute = segment.startMinute,
            durationMinutes = segment.durationMinutes,
            color = if (action != null) {
                plannerActionColor(action)
            } else {
                IsyColors.Warning
            },
        )
    }
}

/**
 * Légende des couleurs des anneaux et des pastilles :
 * deux rangées de deux, libellés entiers à 360 dp.
 * L'auto hors phases est le fond de l'anneau, pastille
 * creuse assortie.
 */
@Composable
private fun ProgramLegend() {
    val items = listOf(
        "Charge" to plannerActionColor(
            PlannerActionKind.CHARGE,
        ),
        "Décharge" to plannerActionColor(
            PlannerActionKind.DISCHARGE,
        ),
        "Veille" to plannerActionColor(
            PlannerActionKind.STANDBY,
        ),
        "Auto (hors phases)" to null,
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(
                horizontalArrangement =
                    Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { (label, color) ->
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        PhaseDot(color)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/** Pastille de phase ; [color] null = auto, pastille creuse. */
@Composable
private fun PhaseDot(color: Color?) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color ?: IsyColors.SurfaceElevated)
            .then(
                if (color == null) {
                    Modifier.border(
                        1.dp, IsyColors.Border, CircleShape,
                    )
                } else {
                    Modifier
                },
            ),
    )
}

/**
 * Grand anneau 24 h du programme sélectionné, en haut
 * de sa carte : DayRingCanvas partagé avec le
 * camembert du planificateur local (PlannerUi),
 * durée planifiée au centre, rappel auto en dessous.
 */
@Composable
private fun ProgramRing(program: BatteryProgram) {
    val planned = program.plannedMinutes()
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        DayRingCanvas(arcs = rememberProgramArcs(program))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                PlannerDayChart.durationLabel(planned),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "planifiées sur 24 h",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Petit anneau 24 h d'un programme non sélectionné :
 * mêmes arcs et couleurs que le grand anneau, sans
 * repères d'heures (illisibles à cette taille),
 * durée planifiée au centre. DayRingCanvas a une
 * taille fixe dans PlannerUi (hors de cette pièce) :
 * ce mini-anneau local reprend sa géométrie à la
 * taille demandée, sans toucher au camembert local.
 */
@Composable
private fun MiniProgramRing(
    program: BatteryProgram,
    size: Dp = 92.dp,
) {
    val arcs = rememberProgramArcs(program)
    val planned = program.plannedMinutes()
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val stroke = 14.dp.toPx()
            val radius = (this.size.minDimension - stroke) /
                2f - 2.dp.toPx()
            val topLeft = Offset(
                center.x - radius, center.y - radius,
            )
            val arcSize = Size(radius * 2, radius * 2)
            drawArc(
                color = IsyColors.SurfaceElevated,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke),
            )
            arcs.forEach { arc ->
                val sweep = arc.durationMinutes / 1440f * 360f
                val gap = if (sweep > 6f) 2f else 0f
                drawArc(
                    color = arc.color,
                    startAngle = -90f +
                        arc.startMinute / 1440f * 360f +
                        gap / 2f,
                    sweepAngle = (sweep - gap)
                        .coerceAtLeast(0.8f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(
                        width = stroke, cap = StrokeCap.Butt,
                    ),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                PlannerDayChart.durationLabel(planned),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "planifiées",
                fontSize = 9.sp,
                color = IsyColors.TextSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Phases en clair, pastille couleur par fonction, plus
 * la ligne auto hors phases quand il en reste.
 * Libellés entiers : retour à la ligne plutôt que
 * troncature, la colonne à côté du mini-anneau est
 * étroite à 360 dp.
 */
@Composable
private fun ProgramPhaseLines(program: BatteryProgram) {
    if (program.phases.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhaseDot(null)
            Spacer(Modifier.width(10.dp))
            Text(
                "Auto · toute la journée",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                maxLines = 2,
            )
        }
        return
    }
    program.phases.forEach { phase ->
        val action = cloudFunctionAction(phase.function)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhaseDot(
                if (action != null) {
                    plannerActionColor(action)
                } else {
                    IsyColors.Warning
                },
            )
            Spacer(Modifier.width(10.dp))
            Text(
                cloudFunctionLabel(phase.function) +
                    " · ${phase.start} → ${phase.end}" +
                    (phase.power?.let { " · $it W" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(4.dp))
    }
    val free = 1440 - program.plannedMinutes()
    if (free > 0) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhaseDot(null)
            Spacer(Modifier.width(10.dp))
            Text(
                "Auto · reste de la journée (" +
                    PlannerDayChart.durationLabel(free) + ")",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
                maxLines = 2,
            )
        }
    }
}

/**
 * Carte d'un programme, distincte à l'œil (v0.3.45) :
 * sélectionné/actif en fond relevé, bordure épaisse
 * colorée, grand anneau ; inactif en fond assombri,
 * bordure fine, petit anneau à côté des phases.
 * Badge d'état toujours présent, actions en bas.
 */
@Composable
private fun ProgramCard(
    entry: CloudProgramEntry,
    busy: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val program = entry.program
    val status = entry.status
    val isTop = status != CloudProgramStatus.INACTIVE
    val statusColor = programStatusColor(status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isTop) {
                    IsyColors.SurfaceElevated
                } else {
                    IsyColors.SurfaceMuted
                },
            )
            .border(
                if (isTop) 2.dp else 1.dp,
                if (isTop) statusColor else IsyColors.Border,
                RoundedCornerShape(14.dp),
            )
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                program.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isTop) {
                    FontWeight.Bold
                } else {
                    FontWeight.SemiBold
                },
                color = IsyColors.TextPrimary,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            StatusChip(status.badgeLabel, statusColor)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            programStatusExplanation(status),
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            maxLines = 2,
        )
        Spacer(Modifier.height(8.dp))
        if (isTop) {
            ProgramRing(program)
            Spacer(Modifier.height(8.dp))
            ProgramPhaseLines(program)
        } else {
            Row(verticalAlignment = Alignment.Top) {
                MiniProgramRing(program)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    ProgramPhaseLines(program)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                text = if (
                    status == CloudProgramStatus.ACTIVE
                ) {
                    "Déjà actif"
                } else {
                    "Activer"
                },
                compact = true,
                enabled = !busy &&
                    status != CloudProgramStatus.ACTIVE,
                modifier = Modifier.weight(1f),
                contentColor = IsyColors.AccentGreen,
                onClick = onActivate,
            )
            GhostButton(
                text = "Modifier",
                compact = true,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = onEdit,
            )
        }
        // Supprimer en pleine largeur : en rangée de
        // trois à 360 dp, son libellé serait tronqué
        // (rendu de contrôle v0.3.43).
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Supprimer",
            compact = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            contentColor = IsyColors.Error,
            onClick = onDelete,
        )
    }
}

/**
 * Édition d'un programme : brouillon unique stable,
 * remplacé par copie à chaque champ. Résumé confirmé
 * avant envoi ; validation et chevauchements affichés.
 */
@Composable
private fun CloudProgramEditorDialog(
    initial: CloudProgramDraft,
    batteryName: String,
    maxChargeW: Int?,
    maxDischargeW: Int?,
    onDismiss: () -> Unit,
    onSave: (CloudProgramDraft) -> Unit,
) {
    var draft by remember(initial.id) { mutableStateOf(initial) }
    var confirming by remember(initial.id) {
        mutableStateOf(false)
    }
    val error = draft.validate(maxChargeW, maxDischargeW)
    val isNew = draft.index == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    confirming && isNew ->
                        "Confirmer la création"
                    confirming -> "Confirmer la modification"
                    isNew -> "Nouveau programme"
                    else -> "Modifier le programme"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (confirming) {
                    Text(
                        draft.summaryLines()
                            .joinToString("\n") +
                            "\n\nBatterie : $batteryName." +
                            (if (isNew) {
                                "\nLe programme sera créé " +
                                    "dans le cloud, sans " +
                                    "être activé : activez-le " +
                                    "ensuite depuis la liste."
                            } else {
                                "\nLe programme enregistré " +
                                    "dans le cloud sera " +
                                    "remplacé par celui-ci."
                            }) +
                            "\nUn seul envoi, puis " +
                            "relecture. En cas de refus, " +
                            "rien ne sera réessayé " +
                            "automatiquement.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = {
                            draft = draft.copy(name = it)
                        },
                        label = { Text("Nom du programme") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    draft.phases.forEachIndexed { i, phase ->
                        PlannerLabel("Phase ${i + 1}")
                        ChipRow(
                            options = CloudPhaseFunction.entries
                                .map { it.label },
                            selected = CloudPhaseFunction.entries
                                .indexOf(phase.function),
                            onSelect = { choice ->
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    function =
                                                    CloudPhaseFunction
                                                        .entries[choice],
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
                            value = fr.sos82.isycloudbuddy
                                .domain.formatCloudMinute(
                                    phase.startMinute,
                                ),
                            onMinus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    startMinute =
                                                    (item.startMinute -
                                                        30 + 1440) %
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
                                                    (item.startMinute +
                                                        30) % 1440,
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
                            value = fr.sos82.isycloudbuddy
                                .domain.formatCloudMinute(
                                    phase.endMinute,
                                ),
                            onMinus = {
                                draft = draft.copy(
                                    phases = draft.phases
                                        .mapIndexed { j, item ->
                                            if (j == i) {
                                                item.copy(
                                                    endMinute =
                                                    (item.endMinute -
                                                        30 + 1440) %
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
                                                    endMinute =
                                                    (item.endMinute +
                                                        30) % 1440,
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                )
                            },
                        )
                        if (phase.endMinute <= phase.startMinute) {
                            Text(
                                "Phase traversant minuit.",
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = IsyColors.TextSecondary,
                            )
                        }
                        if (phase.function !=
                            CloudPhaseFunction.STANDBY
                        ) {
                            val limit = when (phase.function) {
                                CloudPhaseFunction.CHARGING ->
                                    maxChargeW
                                CloudPhaseFunction.DISCHARGING ->
                                    maxDischargeW
                                CloudPhaseFunction.STANDBY -> null
                            }
                            val cap = limit
                                ?.takeIf { it > 0 } ?: 5000
                            StepperRow(
                                label = "Puissance",
                                value = "${phase.powerW} W",
                                onMinus = {
                                    draft = draft.copy(
                                        phases = draft.phases
                                            .mapIndexed { j, item ->
                                                if (j == i) {
                                                    item.copy(
                                                        powerW =
                                                        (item.powerW -
                                                            100)
                                                            .coerceAtLeast(
                                                                100,
                                                            ),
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
                                                        powerW =
                                                        (item.powerW +
                                                            100)
                                                            .coerceAtMost(
                                                                cap,
                                                            ),
                                                    )
                                                } else {
                                                    item
                                                }
                                            },
                                    )
                                },
                            )
                            if (limit != null && limit > 0) {
                                Text(
                                    "Limite connue : $limit W.",
                                    style = MaterialTheme
                                        .typography.bodySmall,
                                    color =
                                        IsyColors.TextSecondary,
                                )
                            }
                        }
                        Text(
                            phase.summary(),
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                        if (draft.phases.size > 1) {
                            GhostButton(
                                text = "Retirer la phase ${i + 1}",
                                compact = true,
                                modifier = Modifier.fillMaxWidth(),
                                contentColor = IsyColors.Error,
                                onClick = {
                                    draft = draft.copy(
                                        phases = draft.phases
                                            .filterIndexed { j, _ ->
                                                j != i
                                            },
                                    )
                                },
                            )
                        }
                    }
                    GhostButton(
                        text = "Ajouter une phase",
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = IsyColors.AccentGreen,
                        onClick = {
                            draft = draft.copy(
                                phases = draft.phases +
                                    CloudPhaseDraft(
                                        id = UUID.randomUUID()
                                            .toString(),
                                        function =
                                        CloudPhaseFunction
                                            .DISCHARGING,
                                        startMinute = 6 * 60,
                                        endMinute = 9 * 60,
                                        powerW = 500,
                                    ),
                            )
                        },
                    )
                    if (error != null) {
                        Text(
                            error,
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.Warning,
                        )
                    } else {
                        Text(
                            draft.summaryLines()
                                .joinToString("\n"),
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.TextSecondary,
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
                    when {
                        confirming && isNew -> "Créer"
                        confirming -> "Enregistrer"
                        else -> "Vérifier"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (confirming) {
                    confirming = false
                } else {
                    onDismiss()
                }
            }) {
                Text(if (confirming) "Retour" else "Annuler")
            }
        },
    )
}

/**
 * Diagnostic Expert discret (v0.3.43) : replié par
 * défaut, valeurs de planification et dernier résultat
 * d'action, copiable, sans identifiant.
 */
@Composable
private fun CloudProgramsDiagnostic(
    battery: Device,
    lastResult: String?,
    list: BatteryProgramList?,
    busy: Boolean,
    onDeleteVariant: (Int, String, CloudDeleteVariant) -> Unit,
) {
    // Programme désigné pour une suppression Expert :
    // aucun par défaut, l'utilisateur choisit son témoin.
    var designated by remember(battery.deviceId) {
        mutableStateOf<Int?>(null)
    }
    val clipboard = androidx.compose.ui.platform
        .LocalClipboardManager.current
    val diagnostic = listOfNotNull(
        battery.batteryCmd?.scheduleDiagnostic(),
        lastResult?.let { "Dernier résultat : $it" },
    ).joinToString("\n\n")
    var expanded by remember(diagnostic) { mutableStateOf(false) }
    var copied by remember(diagnostic) { mutableStateOf(false) }
    Column {
        Text(
            "Diagnostic programmes (Expert)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = IsyColors.TextPrimary,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Valeurs des seuls champs de planification " +
                "et dernier résultat d'action, sans " +
                "identifiant ni numéro de série.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            GhostButton(
                text = if (expanded) "Masquer" else "Afficher",
                compact = true,
                onClick = { expanded = !expanded },
                modifier = Modifier.weight(1f),
            )
            GhostButton(
                text = if (copied) {
                    "Diagnostic copié"
                } else {
                    "Copier le diagnostic"
                },
                compact = true,
                onClick = {
                    clipboard.setText(
                        androidx.compose.ui.text
                            .AnnotatedString(diagnostic),
                    )
                    copied = true
                },
                modifier = Modifier.weight(1.6f),
            )
        }
        if (expanded) {
            if (list != null && list.programs.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Variantes de suppression (Expert)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "À n'utiliser que si la suppression " +
                        "normale est refusée. Désignez " +
                        "d'abord le programme témoin à " +
                        "supprimer, puis un seul bouton : " +
                        "chaque forme est un envoi unique, " +
                        "confirmé, relu ensuite.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                list.programs.forEachIndexed { i, program ->
                    Spacer(Modifier.height(6.dp))
                    GhostButton(
                        text = (if (designated == i) {
                            "✓ "
                        } else {
                            ""
                        }) + program.name,
                        compact = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = if (designated == i) {
                            IsyColors.AccentGreen
                        } else {
                            IsyColors.TextPrimary
                        },
                        onClick = { designated = i },
                    )
                }
                CloudDeleteVariant.expert.forEach { variant ->
                    Spacer(Modifier.height(6.dp))
                    GhostButton(
                        text = variant.label,
                        compact = true,
                        enabled = !busy && designated != null &&
                            designated in list.programs.indices,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = IsyColors.Error,
                        onClick = {
                            val i = designated
                            if (i != null &&
                                i in list.programs.indices
                            ) {
                                onDeleteVariant(
                                    i,
                                    list.programs[i].name,
                                    variant,
                                )
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                diagnostic,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = androidx.compose.ui.text.font
                    .FontFamily.Monospace,
                color = IsyColors.TextSecondary,
            )
        }
    }
}
