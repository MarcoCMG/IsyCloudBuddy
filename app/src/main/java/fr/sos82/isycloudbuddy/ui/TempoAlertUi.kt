package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.TempoAlertDecision
import fr.sos82.isycloudbuddy.domain.TempoAlertKind
import fr.sos82.isycloudbuddy.domain.evaluateTempoAlert
import fr.sos82.isycloudbuddy.domain.resolveDesignatedProgram
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.domain.tempoProgramIndex
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.ZoneId

/**
 * Alerte veille de jour Tempo rouge (v0.3.45-dev), en tête
 * de Batteries → Planification, juste au-dessus de la carte
 * programmes cloud : bandeau d'action quand demain est
 * rouge et que le programme Tempo désigné n'est pas actif
 * (ou retour au programme habituel après le jour rouge),
 * interrupteur et désignation des programmes par Titan.
 *
 * Jamais de bascule silencieuse : Activer / Créer / Revenir
 * passent par une confirmation, « Pas cette fois » fait
 * taire l'alerte pour ce jour rouge. La logique de décision
 * est pure (domain/TempoAlert.kt) ; l'activation réutilise
 * MainViewModel.activateCloudProgram (select + mode
 * Calendrier).
 */
@Composable
fun TempoAlertCard(
    vm: MainViewModel,
    batteries: List<Device>,
    demo: Boolean,
) {
    if (demo || batteries.isEmpty()) return
    val state = vm.state.value
    val settings = state.tempoAlertSettings
    val today = tempoDateAt(Instant.now(), ZoneId.systemDefault())
    var expanded by rememberSaveable { mutableStateOf(false) }
    var confirm by remember {
        mutableStateOf<Pair<Device, TempoAlertDecision>?>(null)
    }

    // Programmes lus une fois par Titan (cache de la carte
    // programmes partagé) : la décision ne devine rien tant
    // qu'ils ne sont pas connus.
    batteries.forEach { battery ->
        LaunchedEffect(battery.deviceId) {
            vm.loadCloudPrograms(battery)
        }
    }

    val decisions = batteries.map { battery ->
        battery to evaluateTempoAlert(
            deviceId = battery.deviceId,
            today = today,
            todayColor = state.tempoColors[today],
            tomorrowColor = state.tempoColors[today.plusDays(1)],
            yesterdayColor = state.tempoColors[today.minusDays(1)],
            programs = state.cloudPrograms[battery.deviceId]?.list,
            controlMode = battery.batteryCmd?.controlMode,
            settings = settings,
            state = state.tempoAlertState,
        )
    }
    val actionable = decisions.filter { it.second.isActionable }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.Schedule,
            "Alerte veille de jour rouge",
            if (actionable.isEmpty()) {
                IsyColors.Accent
            } else {
                IsyColors.Error
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (settings.enabled) {
                        "Activée : la veille d'un jour Tempo " +
                            "rouge, si votre programme Tempo " +
                            "n'est pas actif, vous serez prévenu " +
                            "(bandeau ici, notification une fois " +
                            "si vos notifications sont activées) " +
                            "et pourrez l'activer en un geste. " +
                            "Aucune bascule sans votre accord."
                    } else {
                        "Désactivée : aucune alerte la veille " +
                            "d'un jour rouge."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = { vm.setTempoAlertEnabled(it) },
                colors = sosSwitchColors(),
            )
        }

        // Bandeau(x) d'action, un par Titan concernée.
        actionable.forEach { (battery, decision) ->
            Spacer(Modifier.height(10.dp))
            Text(
                when (decision.kind) {
                    TempoAlertKind.ACTIVATE_TEMPO,
                    TempoAlertKind.CREATE_TEMPO,
                    -> "Demain : jour Tempo rouge"
                    else -> "Jour rouge terminé"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = IsyColors.Error,
            )
            Text(
                when (decision.kind) {
                    TempoAlertKind.ACTIVATE_TEMPO ->
                        "Votre programme « ${decision.programName} » " +
                            "n'est pas actif sur ${battery.name}. " +
                            "Voulez-vous l'activer pour demain ?"
                    TempoAlertKind.CREATE_TEMPO ->
                        "Aucun programme Tempo n'est désigné pour " +
                            "${battery.name}. Vous pouvez créer " +
                            "le modèle « Tempo rouge » (charge " +
                            "en heures creuses, décharge en " +
                            "heures pleines), puis l'activer."
                    TempoAlertKind.RETURN_USUAL ->
                        "Votre programme Tempo est toujours actif " +
                            "sur ${battery.name}. Voulez-vous " +
                            "revenir à « ${decision.programName} » ?"
                    TempoAlertKind.RETURN_INTELLIGENT ->
                        "Votre programme Tempo est toujours actif " +
                            "sur ${battery.name}. Voulez-vous " +
                            "revenir au pilotage Intelligent ?"
                    TempoAlertKind.NONE -> ""
                },
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            AccentButton(
                text = when (decision.kind) {
                    TempoAlertKind.ACTIVATE_TEMPO ->
                        "Activer « ${decision.programName} »"
                    TempoAlertKind.CREATE_TEMPO ->
                        "Créer le programme Tempo rouge"
                    TempoAlertKind.RETURN_USUAL ->
                        "Revenir à « ${decision.programName} »"
                    TempoAlertKind.RETURN_INTELLIGENT ->
                        "Revenir au pilotage Intelligent"
                    TempoAlertKind.NONE -> ""
                },
                compact = true,
                onClick = { confirm = battery to decision },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            GhostButton(
                text = "Pas cette fois",
                compact = true,
                onClick = { vm.dismissTempoAlert(decision) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = if (expanded) {
                "Masquer les programmes désignés"
            } else {
                "Programmes désignés par Titan"
            },
            compact = true,
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
        )
        if (expanded) {
            batteries.forEach { battery ->
                Spacer(Modifier.height(10.dp))
                TempoAlertDesignation(vm, battery)
            }
        }
    }

    confirm?.let { (battery, decision) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(
                    when (decision.kind) {
                        TempoAlertKind.CREATE_TEMPO ->
                            "Créer ce programme ?"
                        TempoAlertKind.ACTIVATE_TEMPO ->
                            "Activer ce programme ?"
                        else -> "Revenir en arrière ?"
                    },
                )
            },
            text = {
                Text(
                    when (decision.kind) {
                        TempoAlertKind.CREATE_TEMPO ->
                            "Le modèle « Tempo rouge » sera créé " +
                                "dans le cloud pour ${battery.name} " +
                                "et désigné comme votre programme " +
                                "Tempo. Il ne sera pas activé : " +
                                "vous pourrez l'activer ensuite, " +
                                "ici même. Décharge à puissance " +
                                "fixe : réglez-la ensuite dans la " +
                                "carte programmes selon votre " +
                                "batterie."
                        TempoAlertKind.ACTIVATE_TEMPO ->
                            "« ${decision.programName} » deviendra " +
                                "le programme sélectionné de " +
                                "${battery.name}" +
                                (if (battery.batteryCmd
                                        ?.controlMode != 2
                                ) {
                                    " et la batterie passera en " +
                                        "mode Calendrier"
                                } else {
                                    ""
                                }) +
                                ". Hors phases : pilotage " +
                                "automatique. Le cloud exécutera " +
                                "le programme même téléphone " +
                                "éteint. Après le jour rouge, le " +
                                "retour à votre programme " +
                                "habituel vous sera proposé."
                        TempoAlertKind.RETURN_USUAL ->
                            "« ${decision.programName} » redeviendra " +
                                "le programme sélectionné de " +
                                "${battery.name}, en mode " +
                                "Calendrier."
                        TempoAlertKind.RETURN_INTELLIGENT ->
                            "${battery.name} repassera en pilotage " +
                                "Intelligent ; le programme Tempo " +
                                "restera sélectionné mais inactif " +
                                "jusqu'à la prochaine activation."
                        TempoAlertKind.NONE -> ""
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    when (decision.kind) {
                        TempoAlertKind.ACTIVATE_TEMPO ->
                            vm.activateTempoFromAlert(
                                battery, decision,
                            )
                        TempoAlertKind.CREATE_TEMPO ->
                            vm.createTempoProgramFromTemplate(battery)
                        TempoAlertKind.RETURN_USUAL,
                        TempoAlertKind.RETURN_INTELLIGENT,
                        -> vm.returnFromTempoAlert(battery, decision)
                        TempoAlertKind.NONE -> Unit
                    }
                    confirm = null
                }) {
                    Text(
                        when (decision.kind) {
                            TempoAlertKind.CREATE_TEMPO -> "Créer"
                            TempoAlertKind.ACTIVATE_TEMPO -> "Activer"
                            else -> "Revenir"
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) {
                    Text("Annuler")
                }
            },
        )
    }
}

/** Désignation programme Tempo / habituel d'une Titan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TempoAlertDesignation(
    vm: MainViewModel,
    battery: Device,
) {
    val state = vm.state.value
    val choice = state.tempoAlertSettings.choiceFor(battery.deviceId)
    val list = state.cloudPrograms[battery.deviceId]?.list
    Text(
        battery.name,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = IsyColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    if (list == null) {
        Text(
            "Programmes cloud non lus pour le moment : " +
                "ouvrez la carte programmes ci-dessous ou " +
                "relisez-les pour désigner vos programmes.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        GhostButton(
            text = "Relire les programmes",
            compact = true,
            onClick = { vm.loadCloudPrograms(battery, force = true) },
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    if (list.programs.isEmpty()) {
        Text(
            "Aucun programme cloud sur cette Titan : créez-en " +
                "un dans la carte programmes ci-dessous, puis " +
                "désignez-le ici.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        return
    }
    val tempoIndex = tempoProgramIndex(list, choice)
    val usualIndex = resolveDesignatedProgram(
        list, choice.usualProgramName, choice.usualProgramIndex,
    )
    Text(
        "Programme Tempo (veille de jour rouge) :",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        list.programs.forEachIndexed { index, program ->
            FilterChip(
                selected = index == tempoIndex,
                onClick = {
                    vm.designateTempoProgram(
                        battery.deviceId, program.name, index,
                    )
                },
                label = { ButtonLabel(program.name, compact = true) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Error,
                    selectedLabelColor = IsyColors.Background,
                ),
            )
        }
    }
    if (tempoIndex == null) {
        Text(
            "Aucun programme désigné et aucun nom contenant " +
                "« tempo » : la création du modèle vous sera " +
                "proposée la veille d'un jour rouge.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Text(
        "Programme habituel (retour après le jour rouge) :",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = choice.usualIntelligent,
            onClick = {
                vm.designateUsualIntelligent(battery.deviceId)
            },
            label = { ButtonLabel("Intelligent", compact = true) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = IsyColors.Accent,
                selectedLabelColor = IsyColors.Background,
            ),
        )
        list.programs.forEachIndexed { index, program ->
            FilterChip(
                selected = !choice.usualIntelligent &&
                    index == usualIndex,
                onClick = {
                    vm.designateUsualProgram(
                        battery.deviceId, program.name, index,
                    )
                },
                label = { ButtonLabel(program.name, compact = true) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                ),
            )
        }
    }
    if (!choice.usualIntelligent && usualIndex == null) {
        Text(
            "Sans programme habituel désigné, aucun retour ne " +
                "vous sera proposé après le jour rouge.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
