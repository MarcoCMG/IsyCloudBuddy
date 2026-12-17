package fr.sos82.isycloudbuddy.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.BatteryPlannerEngine
import fr.sos82.isycloudbuddy.domain.BatteryRule
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.PlannerConditionKind
import fr.sos82.isycloudbuddy.domain.PlannerDayChart
import fr.sos82.isycloudbuddy.domain.PlannerRuleDraft
import fr.sos82.isycloudbuddy.domain.PlannerTemplate
import fr.sos82.isycloudbuddy.domain.PlannerTemplates
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.dayShortLabel
import fr.sos82.isycloudbuddy.domain.formatMinute
import fr.sos82.isycloudbuddy.notify.BatteryPlannerExecutor
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sous-onglet Planification (v0.3.27, durci v0.3.28) : règles
 * locales de modes batteries, modèles Tempo prêts à l'emploi,
 * camembert des plages, journal, suspension globale. La Vue
 * reste sans contrôle, les Commandes manuelles sont inchangées.
 *
 * Fiabilité (v0.3.28) : alarme exacte à l'échéance si
 * l'utilisateur l'autorise (sinon repli différé dit ici), mode
 * tablette toujours connectée optionnel, reprise après
 * redémarrage et échéances manquées journalisées.
 */
@Composable
fun BatteriesPlanification(
    vm: MainViewModel,
    batteries: List<Device>,
    demo: Boolean,
    standalone: Boolean,
    expert: Boolean,
    tariff: TariffSettings,
) {
    val planner = vm.state.value.planner
    val context = LocalContext.current
    // Le journal peut avoir été alimenté en arrière-plan.
    LaunchedEffect(Unit) { vm.reloadPlanner() }
    // Règle en cours d'édition/création : l'objet est créé une
    // seule fois au toucher, jamais reconstruit à la
    // recomposition (bug v0.3.27 : nouvel UUID à chaque
    // recomposition, formulaire réinitialisé chaque seconde).
    var editing by remember { mutableStateOf<BatteryRule?>(null) }
    var confirmDelete by remember { mutableStateOf<BatteryRule?>(null) }
    var template by remember { mutableStateOf<PlannerTemplate?>(null) }

    if (standalone) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.Schedule,
                "Planification indisponible sans compte",
                IsyColors.AccentGreen,
            )
            Text(
                "Sans compte Isypower, vos Titan sont lues en local, " +
                    "en lecture seule : ni programme cloud ni " +
                    "règle locale ne peuvent leur être envoyés, " +
                    "et aucun programme fictif n'est affiché. " +
                    "Ajoutez votre compte dans les Réglages " +
                    "pour gérer vos programmes.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        return
    }
    if (batteries.isEmpty()) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Aucune batterie découverte sur cette centrale : " +
                    "rien à planifier.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        return
    }

    // Alerte veille de jour rouge (v0.3.45-dev) : bandeau
    // d'action et désignation des programmes, juste au-dessus
    // de la carte programmes qu'elle pilote.
    TempoAlertCard(vm = vm, batteries = batteries, demo = demo)

    // Programmes cloud en tête (v0.3.43) : liste, activation,
    // édition, modèles, exécutés par le serveur Isypower.
    // Les règles locales viennent ensuite, en repli, bien
    // séparées et renommées comme telles.
    CloudProgramsCard(vm = vm, batteries = batteries, demo = demo, expert = expert)

    // État, fiabilité et suspension : toujours visibles.
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.Schedule,
            "Règles locales (repli, cette application)",
            IsyColors.AccentGreen,
        )
        val next = BatteryPlannerEngine.nextTransition(
            planner, LocalDateTime.now(), tariff,
        )
        Text(
            when {
                planner.suspended ->
                    "Tout est suspendu : aucune règle ne sera " +
                        "appliquée jusqu'à la reprise."
                planner.rules.none { it.enabled } ->
                    "Aucune règle active. Partez d'un modèle " +
                        "ci-dessous, par exemple charger la nuit " +
                        "avant un jour Tempo rouge."
                next != null ->
                    "Prochaine échéance : " +
                        next.format(
                            DateTimeFormatter.ofPattern(
                                "EEEE d MMMM 'à' H 'h' mm",
                                java.util.Locale.FRENCH,
                            ),
                        ) + "."
                else -> "Règles actives."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        val exactAllowed = BatteryPlannerExecutor
            .exactAlarmAllowed(context)
        Text(
            when {
                planner.tabletMode ->
                    "Mode tablette actif : les règles sont " +
                        "évaluées en continu sur cet appareil, " +
                        "qui doit rester allumé et connecté."
                exactAllowed ->
                    "Réveil exact autorisé : l'appareil se " +
                        "réveillera à la minute de chaque " +
                        "échéance, application fermée comprise. " +
                        "Il doit rester allumé et connecté."
                else ->
                    "Réveil exact non autorisé : les échéances " +
                        "sont évaluées en différé (quelques " +
                        "minutes de retard possibles). Autorisez " +
                        "les alarmes exactes pour un réveil à la " +
                        "minute."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (!exactAllowed && !planner.tabletMode) {
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Autoriser les alarmes exactes",
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                contentColor = IsyColors.Accent,
                onClick = {
                    val intent = if (Build.VERSION.SDK_INT >= 31) {
                        Intent(
                            Settings
                                .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:${context.packageName}"),
                        )
                    } else {
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                        )
                    }
                    try {
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        // Réglage introuvable sur cet appareil :
                        // le repli différé reste actif et dit.
                    }
                },
            )
        }
        if (demo) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Mode démo : les règles sont enregistrées mais " +
                    "aucune commande n'est envoyée.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Mode tablette toujours connectée",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Service permanent discret, pour une " +
                        "tablette murale branchée en continu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            Switch(
                checked = planner.tabletMode,
                onCheckedChange = { vm.setPlannerTabletMode(it) },
                colors = sosSwitchColors(),
            )
        }
        Spacer(Modifier.height(10.dp))
        GhostButton(
            text = if (planner.suspended) {
                "Reprendre la planification"
            } else {
                "Tout suspendre"
            },
            onClick = { vm.setPlannerSuspended(!planner.suspended) },
            modifier = Modifier.fillMaxWidth(),
            contentColor = if (planner.suspended) {
                IsyColors.AccentGreen
            } else {
                IsyColors.Warning
            },
        )
    }

    // Camembert des plages (seulement si une règle est active).
    if (planner.rules.any { it.enabled }) {
        PlannerChartCard(
            rules = planner.rules,
            suspended = planner.suspended,
            tariff = tariff,
        )
    }

    // Modèles prêts à l'emploi, toujours accessibles.
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Modèles prêts à l'emploi",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Pré-remplis et ajustables : vous confirmez le " +
                "résumé avant activation, rien n'est créé sans " +
                "votre accord.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        PlannerTemplates.all.forEach { item ->
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = item.title,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                contentColor = IsyColors.AccentGreen,
                onClick = { template = item },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                item.description,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }

    // Liste des règles.
    planner.rules.forEach { rule ->
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(
                            plannerActionColor(rule.actionKind)
                                .copy(
                                    alpha = if (rule.enabled) {
                                        1f
                                    } else {
                                        0.35f
                                    },
                                ),
                        ),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        rule.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = IsyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        rule.summary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    if (expert) {
                        Text(
                            "Priorité ${rule.priority} · " +
                                batteriesLabel(rule, batteries),
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { enabled ->
                        vm.savePlannerRule(rule.copy(enabled = enabled))
                    },
                    colors = sosSwitchColors(),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(
                    text = "Modifier",
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = { editing = rule },
                )
                GhostButton(
                    text = "Supprimer",
                    compact = true,
                    modifier = Modifier.weight(1f),
                    contentColor = IsyColors.Error,
                    onClick = { confirmDelete = rule },
                )
            }
        }
    }

    GhostButton(
        text = "Nouvelle règle",
        onClick = {
            // Créée ici, une seule fois : son identifiant reste
            // stable pendant toute l'édition.
            editing = BatteryRule(
                id = UUID.randomUUID().toString(),
                name = "",
                startMinute = 22 * 60,
                endMinute = 6 * 60,
            )
        },
        modifier = Modifier.fillMaxWidth(),
        contentColor = IsyColors.AccentGreen,
    )

    // Journal.
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Journal des actions planifiées",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        if (planner.journal.isEmpty()) {
            Text(
                "Aucune action pour le moment. Chaque application, " +
                    "fin de plage, échec et échéance manquée sera " +
                    "noté ici.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else {
            val shown = if (expert) {
                planner.journal.asReversed()
            } else {
                planner.journal.asReversed().take(8)
            }
            shown.forEach { entry ->
                val whenText = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(entry.atMs),
                    ZoneId.systemDefault(),
                ).format(
                    DateTimeFormatter.ofPattern(
                        "d MMM H 'h' mm", java.util.Locale.FRENCH,
                    ),
                )
                Text(
                    "$whenText · ${entry.ruleName} · " +
                        "${entry.batteryName} · ${entry.actionLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.success) {
                        IsyColors.TextPrimary
                    } else {
                        IsyColors.Warning
                    },
                )
                if (entry.detail.isNotBlank()) {
                    Text(
                        entry.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            if (!expert && planner.journal.size > 8) {
                Text(
                    "Journal complet en mode Expert.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
    }

    editing?.let { initial ->
        RuleEditorDialog(
            initial = initial,
            batteries = batteries,
            expert = expert,
            onDismiss = { editing = null },
            onSave = { rule ->
                vm.savePlannerRule(rule)
                editing = null
            },
        )
    }

    template?.let { item ->
        TemplateDialog(
            template = item,
            onDismiss = { template = null },
            onConfirm = { rules ->
                vm.savePlannerRules(rules, item.title)
                template = null
            },
        )
    }

    confirmDelete?.let { rule ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Supprimer cette règle ?") },
            text = {
                Text(
                    "« ${rule.name} »\n${rule.summary()}\n\n" +
                        "Si elle est en cours d'application, le " +
                        "retour Intelligent prévu s'appliquera à la " +
                        "prochaine évaluation.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deletePlannerRule(rule.id)
                    confirmDelete = null
                }) { Text("Supprimer") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text("Annuler")
                }
            },
        )
    }
}

private fun batteriesLabel(
    rule: BatteryRule,
    batteries: List<Device>,
): String = if (rule.batterySerials.isEmpty()) {
    "toutes les batteries"
} else {
    batteries.filter { it.serial in rule.batterySerials }
        .joinToString(", ") { it.name }
        .ifBlank { "batterie(s) non détectée(s)" }
}

/** Couleur d'une action, cohérente liste / camembert / semaine. */
fun plannerActionColor(action: PlannerActionKind): Color = when (action) {
    PlannerActionKind.CHARGE -> IsyColors.AccentGreen
    PlannerActionKind.DISCHARGE -> Color(0xFFF59E0B)
    PlannerActionKind.INTELLIGENT -> IsyColors.Accent
    PlannerActionKind.STANDBY -> Color(0xFF94A3B8)
    PlannerActionKind.MIN_SOC -> Color(0xFFA78BFA)
}

/** Arc de l'anneau 24 h : début et durée en minutes, couleur. */
internal data class DayRingArc(
    val startMinute: Int,
    val durationMinutes: Int,
    val color: Color,
)

/**
 * Anneau 24 h partagé (camembert v0.3.28, réutilisé v0.3.33
 * pour le programme cloud) : fond, arcs colorés, repères
 * 0 h / 6 h / 12 h / 18 h. Le centre est composé par
 * l'appelant, par-dessus.
 */
@Composable
internal fun DayRingCanvas(arcs: List<DayRingArc>) {
    Canvas(modifier = Modifier.size(252.dp)) {
        val stroke = 34.dp.toPx()
        val radius = (size.minDimension - stroke) / 2f - 14.dp.toPx()
        val topLeft = Offset(center.x - radius, center.y - radius)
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
            val gap = if (sweep > 4f) 1.4f else 0f
            drawArc(
                color = arc.color,
                startAngle = -90f +
                    arc.startMinute / 1440f * 360f + gap / 2f,
                sweepAngle = (sweep - gap).coerceAtLeast(0.6f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                // Bouts droits : des bouts arrondis
                // déborderaient sur le segment voisin.
                style = Stroke(width = stroke, cap = StrokeCap.Butt),
            )
        }
        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 11.sp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
        listOf(0, 6, 12, 18).forEach { hour ->
            val angle = Math.toRadians(-90.0 + hour / 24.0 * 360.0)
            val labelRadius = radius + stroke / 2f + 11.dp.toPx()
            val x = center.x + (labelRadius * cos(angle)).toFloat()
            val y = center.y + (labelRadius * sin(angle)).toFloat()
            drawContext.canvas.nativeCanvas.drawText(
                "${hour} h", x, y + 4.dp.toPx(), paint,
            )
        }
    }
}

/**
 * Camembert des planifications (v0.3.28) : anneau 24 h des
 * plages gagnantes du jour, légende par règle, aperçu semaine
 * en barres. Les segments Tempo sont translucides : ils ne
 * s'appliqueront que si la couleur est celle attendue.
 */
@Composable
private fun PlannerChartCard(
    rules: List<BatteryRule>,
    suspended: Boolean,
    tariff: TariffSettings,
) {
    val today = LocalDate.now()
    val segments = remember(rules, tariff, today) {
        PlannerDayChart.segmentsForDay(rules, today, tariff)
    }
    val planned = PlannerDayChart.plannedMinutes(segments)
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Votre journée planifiée",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Text(
            today.format(
                DateTimeFormatter.ofPattern(
                    "EEEE d MMMM", java.util.Locale.FRENCH,
                ),
            ).replaceFirstChar { it.uppercase() } +
                if (suspended) {
                    " · tout est suspendu"
                } else {
                    ""
                },
            style = MaterialTheme.typography.bodySmall,
            color = if (suspended) {
                IsyColors.Warning
            } else {
                IsyColors.TextSecondary
            },
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            DayRingCanvas(
                arcs = segments.mapNotNull { segment ->
                    val rule = segment.rule ?: return@mapNotNull null
                    DayRingArc(
                        startMinute = segment.startMinute,
                        durationMinutes = segment.durationMinutes,
                        color = plannerActionColor(rule.actionKind)
                            .copy(
                                alpha = when {
                                    suspended -> 0.3f
                                    segment.conditional -> 0.55f
                                    else -> 1f
                                },
                            ),
                    )
                },
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (suspended) {
                        "Suspendu"
                    } else {
                        PlannerDayChart.durationLabel(planned)
                    },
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
        Spacer(Modifier.height(10.dp))
        // Légende agrégée par règle, durées recoupables.
        val byRule = segments.filter { it.rule != null }
            .groupBy { it.rule!!.id }
        byRule.values.forEach { ruleSegments ->
            val rule = ruleSegments.first().rule!!
            val minutes = ruleSegments.sumOf { it.durationMinutes }
            val conditional = ruleSegments.any { it.conditional }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(
                            plannerActionColor(rule.actionKind).copy(
                                alpha = if (conditional) 0.55f else 1f,
                            ),
                        ),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        rule.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IsyColors.TextPrimary,
                        // Deux lignes : un nom long ne doit ni
                        // tronquer ni chevaucher la durée.
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        rule.summary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                Text(
                    PlannerDayChart.durationLabel(minutes),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        val free = 1440 - planned
        if (free > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(IsyColors.SurfaceElevated)
                        .border(1.dp, IsyColors.Border, CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Sans règle : mode actuel conservé",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    PlannerDayChart.durationLabel(free),
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (segments.any { it.conditional }) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Segments translucides : condition Tempo. La " +
                    "règle ne s'applique que si la couleur est " +
                    "celle attendue ; couleur inconnue = aucune " +
                    "action.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Aperçu de la semaine",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        val monday = today.with(
            TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY),
        )
        (0..6).forEach { offset ->
            val date = monday.plusDays(offset.toLong())
            val daySegments = remember(rules, tariff, date) {
                PlannerDayChart.segmentsForDay(rules, date, tariff)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 2.dp),
            ) {
                Text(
                    dayShortLabel(date.dayOfWeek.value),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (date == today) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    color = if (date == today) {
                        IsyColors.Accent
                    } else {
                        IsyColors.TextSecondary
                    },
                    modifier = Modifier.width(38.dp),
                    maxLines = 1,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(IsyColors.SurfaceElevated)
                        .then(
                            if (date == today) {
                                Modifier.border(
                                    1.dp, IsyColors.Accent,
                                    RoundedCornerShape(7.dp),
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    daySegments.forEach { segment ->
                        val rule = segment.rule
                        Box(
                            modifier = Modifier
                                .weight(
                                    segment.durationMinutes.toFloat(),
                                )
                                .fillMaxHeight()
                                .background(
                                    if (rule == null) {
                                        Color.Transparent
                                    } else {
                                        plannerActionColor(
                                            rule.actionKind,
                                        ).copy(
                                            alpha = when {
                                                suspended -> 0.3f
                                                segment.conditional ->
                                                    0.55f
                                                else -> 1f
                                            },
                                        )
                                    },
                                ),
                        )
                    }
                }
            }
        }
        Text(
            "Barres 0 h → 24 h, mêmes couleurs que l'anneau. " +
                "En cas de chevauchement, la règle prioritaire " +
                "gagne.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
}

/**
 * Modèle prêt à l'emploi : réglages ajustables, résumé des
 * règles créées, confirmation explicite avant activation.
 */
@Composable
private fun TemplateDialog(
    template: PlannerTemplate,
    onDismiss: () -> Unit,
    onConfirm: (List<BatteryRule>) -> Unit,
) {
    // Identifiants créés une seule fois à l'ouverture.
    val ids = remember(template.id) {
        List(template.ruleCount) { UUID.randomUUID().toString() }
    }
    var power by remember(template.id) {
        mutableStateOf(template.defaultPowerW)
    }
    var targetSoc by remember(template.id) {
        mutableStateOf(template.defaultTargetSoc)
    }
    var minSoc by remember(template.id) {
        mutableStateOf(template.defaultMinSoc)
    }
    val rules = template.build(ids, power, targetSoc, minSoc)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(template.title) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    template.description,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (template.usesPower) {
                    StepperRow(
                        label = "Puissance",
                        value = "$power W",
                        onMinus = {
                            power = (power - 100).coerceAtLeast(100)
                        },
                        onPlus = {
                            power = (power + 100).coerceAtMost(5000)
                        },
                    )
                }
                if (template.usesTargetSoc) {
                    StepperRow(
                        label = "Charger jusqu'à",
                        value = "$targetSoc %",
                        onMinus = {
                            targetSoc = (targetSoc - 5)
                                .coerceAtLeast(5)
                        },
                        onPlus = {
                            targetSoc = (targetSoc + 5)
                                .coerceAtMost(100)
                        },
                    )
                }
                if (template.usesMinSoc) {
                    StepperRow(
                        label = "Niveau min relevé",
                        value = "$minSoc %",
                        onMinus = {
                            minSoc = (minSoc - 5).coerceAtLeast(5)
                        },
                        onPlus = {
                            minSoc = (minSoc + 5).coerceAtMost(100)
                        },
                    )
                }
                PlannerLabel("Règles qui seront créées et activées")
                rules.forEach { rule ->
                    Text(
                        "• « ${rule.name} »\n  ${rule.summary()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                template.warning?.let { warning ->
                    Text(
                        warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Warning,
                    )
                }
                Text(
                    "Si la couleur Tempo n'est pas encore connue, " +
                        "aucune action n'est envoyée. Vous pourrez " +
                        "modifier, désactiver ou supprimer chaque " +
                        "règle ensuite.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(rules) }) {
                Text("Créer et activer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

/**
 * Création / modification guidée d'une règle, résumé avant
 * validation. Un seul brouillon immuable ([PlannerRuleDraft])
 * comme source de vérité, remplacé par copie à chaque champ
 * modifié : aucune recomposition ne peut le réinitialiser.
 */
@Composable
private fun RuleEditorDialog(
    initial: BatteryRule,
    batteries: List<Device>,
    expert: Boolean,
    onDismiss: () -> Unit,
    onSave: (BatteryRule) -> Unit,
) {
    var draft by remember(initial.id) {
        mutableStateOf(PlannerRuleDraft.from(initial))
    }
    var confirming by remember(initial.id) { mutableStateOf(false) }
    val rule = draft.toRule()
    val error = BatteryPlannerEngine.validate(rule)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (confirming) {
                    "Confirmer la règle"
                } else {
                    "Règle de planification"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (confirming) {
                    Text(
                        "« ${rule.name} »\n${rule.summary()}\n\n" +
                            "Batteries : " +
                            batteriesLabel(rule, batteries) + ".\n" +
                            "Votre appareil doit être allumé et " +
                            "connecté aux heures dites. Vous pourrez " +
                            "suspendre ou supprimer cette règle à " +
                            "tout moment, et chaque action sera " +
                            "notée dans le journal.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = {
                            draft = draft.copy(name = it)
                        },
                        label = { Text("Nom de la règle") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PlannerLabel("Action pendant la plage")
                    ChipRow(
                        options = PlannerActionKind.entries.map {
                            it.label
                        },
                        selected = PlannerActionKind.entries
                            .indexOf(draft.action),
                        onSelect = {
                            draft = draft.copy(
                                action = PlannerActionKind.entries[it],
                            )
                        },
                    )
                    if (draft.action == PlannerActionKind.CHARGE ||
                        draft.action == PlannerActionKind.DISCHARGE
                    ) {
                        StepperRow(
                            label = "Puissance",
                            value = "${draft.powerW} W",
                            onMinus = {
                                draft = draft.copy(
                                    powerW = (draft.powerW - 100)
                                        .coerceAtLeast(100),
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    powerW = (draft.powerW + 100)
                                        .coerceAtMost(5000),
                                )
                            },
                        )
                        StepperRow(
                            label = if (
                                draft.action ==
                                PlannerActionKind.CHARGE
                            ) {
                                "Charger jusqu'à"
                            } else {
                                "Décharger jusqu'à"
                            },
                            value = "${draft.targetSocPercent} %",
                            onMinus = {
                                draft = draft.copy(
                                    targetSocPercent =
                                    (draft.targetSocPercent - 5)
                                        .coerceAtLeast(5),
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    targetSocPercent =
                                    (draft.targetSocPercent + 5)
                                        .coerceAtMost(100),
                                )
                            },
                        )
                    }
                    if (draft.action == PlannerActionKind.MIN_SOC) {
                        StepperRow(
                            label = "Niveau min de décharge",
                            value = "${draft.minSocPercent} %",
                            onMinus = {
                                draft = draft.copy(
                                    minSocPercent =
                                    (draft.minSocPercent - 5)
                                        .coerceAtLeast(5),
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    minSocPercent =
                                    (draft.minSocPercent + 5)
                                        .coerceAtMost(100),
                                )
                            },
                        )
                    }
                    PlannerLabel("Plage horaire")
                    StepperRow(
                        label = "Début",
                        value = formatMinute(draft.startMinute),
                        onMinus = {
                            draft = draft.copy(
                                startMinute =
                                (draft.startMinute - 30 + 1440) % 1440,
                            )
                        },
                        onPlus = {
                            draft = draft.copy(
                                startMinute =
                                (draft.startMinute + 30) % 1440,
                            )
                        },
                    )
                    StepperRow(
                        label = "Fin",
                        value = formatMinute(draft.endMinute),
                        onMinus = {
                            draft = draft.copy(
                                endMinute =
                                (draft.endMinute - 30 + 1440) % 1440,
                            )
                        },
                        onPlus = {
                            draft = draft.copy(
                                endMinute =
                                (draft.endMinute + 30) % 1440,
                            )
                        },
                    )
                    if (draft.endMinute <= draft.startMinute) {
                        Text(
                            "Plage traversant minuit : le jour coché " +
                                "est celui du début.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                    PlannerLabel("Jours (aucun coché = tous)")
                    Row(
                        modifier = Modifier.horizontalScroll(
                            rememberScrollState(),
                        ),
                        horizontalArrangement = Arrangement
                            .spacedBy(6.dp),
                    ) {
                        (1..7).forEach { day ->
                            FilterChip(
                                selected = day in draft.days,
                                onClick = {
                                    draft = draft.copy(
                                        days = if (day in draft.days) {
                                            draft.days - day
                                        } else {
                                            draft.days + day
                                        },
                                    )
                                },
                                label = { Text(dayShortLabel(day)) },
                                colors = chipColors(),
                            )
                        }
                    }
                    PlannerLabel("Condition")
                    ChipRow(
                        options = PlannerConditionKind.entries.map {
                            it.label
                        },
                        selected = PlannerConditionKind.entries
                            .indexOf(draft.condition),
                        onSelect = {
                            draft = draft.copy(
                                condition =
                                PlannerConditionKind.entries[it],
                            )
                        },
                    )
                    if (draft.condition ==
                        PlannerConditionKind.TEMPO_TODAY ||
                        draft.condition ==
                        PlannerConditionKind.TEMPO_TOMORROW
                    ) {
                        ChipRow(
                            options = TempoColor.entries.map { it.label },
                            selected = TempoColor.entries
                                .indexOf(draft.tempoColor),
                            onSelect = {
                                draft = draft.copy(
                                    tempoColor = TempoColor.entries[it],
                                )
                            },
                        )
                        Text(
                            "Si la couleur n'est pas encore connue, " +
                                "la règle ne s'applique pas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                    if (batteries.size > 1) {
                        PlannerLabel(
                            "Batteries (aucune cochée = toutes)",
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(
                                rememberScrollState(),
                            ),
                            horizontalArrangement = Arrangement
                                .spacedBy(6.dp),
                        ) {
                            batteries.forEach { battery ->
                                val serial = battery.serial
                                if (serial != null) {
                                    FilterChip(
                                        selected =
                                        serial in draft.batterySerials,
                                        onClick = {
                                            draft = draft.copy(
                                                batterySerials = if (
                                                    serial in
                                                    draft.batterySerials
                                                ) {
                                                    draft.batterySerials -
                                                        serial
                                                } else {
                                                    draft.batterySerials +
                                                        serial
                                                },
                                            )
                                        },
                                        label = {
                                            Text(
                                                battery.name,
                                                maxLines = 1,
                                                overflow = TextOverflow
                                                    .Ellipsis,
                                                modifier = Modifier
                                                    .widthIn(max = 130.dp),
                                            )
                                        },
                                        colors = chipColors(),
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Retour Intelligent ensuite",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = draft.returnToIntelligent,
                            onCheckedChange = {
                                draft = draft.copy(
                                    returnToIntelligent = it,
                                )
                            },
                            colors = sosSwitchColors(),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Règle activée",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = draft.enabled,
                            onCheckedChange = {
                                draft = draft.copy(enabled = it)
                            },
                            colors = sosSwitchColors(),
                        )
                    }
                    if (expert) {
                        StepperRow(
                            label = "Priorité (conflits)",
                            value = draft.priority.toString(),
                            onMinus = {
                                draft = draft.copy(
                                    priority = (draft.priority - 1)
                                        .coerceAtLeast(0),
                                )
                            },
                            onPlus = {
                                draft = draft.copy(
                                    priority = (draft.priority + 1)
                                        .coerceAtMost(10),
                                )
                            },
                        )
                    }
                    if (error != null) {
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.Warning,
                        )
                    } else {
                        Text(
                            rule.summary(),
                            style = MaterialTheme.typography.bodySmall,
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
                    if (confirming) onSave(rule) else confirming = true
                },
            ) {
                Text(
                    if (confirming) {
                        if (draft.enabled) {
                            "Créer et activer"
                        } else {
                            "Enregistrer"
                        }
                    } else {
                        "Vérifier"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (confirming) confirming = false else onDismiss()
            }) {
                Text(if (confirming) "Retour" else "Annuler")
            }
        },
    )
}

@Composable
internal fun PlannerLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = IsyColors.TextPrimary,
        maxLines = 1,
    )
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = IsyColors.AccentGreen,
    selectedLabelColor = Color(0xFF06222B),
)

@Composable
internal fun ChipRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEachIndexed { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label, maxLines = 1) },
                colors = chipColors(),
            )
        }
    }
}

@Composable
internal fun StepperRow(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        StepButton("−", onMinus)
        Box(
            modifier = Modifier.widthIn(min = 86.dp),
            contentAlignment = Alignment.Center,
            ) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
        StepButton("+", onPlus)
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.SurfaceElevated)
            .border(1.dp, IsyColors.Border, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = IsyColors.TextPrimary,
        )
    }
}
