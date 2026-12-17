package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.F1ATB_WAVEFORM_ORDER
import fr.sos82.isycloudbuddy.domain.F1atbAction
import fr.sos82.isycloudbuddy.domain.F1atbConfig
import fr.sos82.isycloudbuddy.domain.F1atbData
import fr.sos82.isycloudbuddy.domain.f1atbOpeningForWatts
import fr.sos82.isycloudbuddy.domain.f1atbWaveformLabel
import fr.sos82.isycloudbuddy.provider.f1atb.F1atbProvider
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Module Routeur F1ATB (v0.3.30) : présent uniquement si un
 * routeur est ajouté. Vue (métriques, aucun contrôle) et
 * Commandes (contrôles seuls, confirmations) séparées comme
 * Batteries/Borne. La puissance routée est une consommation
 * de la maison déjà comptée par le compteur réseau : affichée
 * en information, jamais additionnée aux totaux.
 */
@Composable
fun RouterScreen(vm: MainViewModel, expert: Boolean) {
    val state by vm.state.collectAsState()
    val configs = state.f1atbConfigs.filter { it.enabled }
    if (configs.isEmpty()) return
    var selectedId by rememberSaveable {
        mutableStateOf(configs.first().sourceId)
    }
    val config = configs.firstOrNull { it.sourceId == selectedId }
        ?: configs.first()
    val data = state.f1atbData
        .firstOrNull { it.sourceId == config.sourceId }
    var tab by rememberSaveable { mutableIntStateOf(0) }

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
        if (configs.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                configs.forEach { item ->
                    FilterChip(
                        selected = item.sourceId == config.sourceId,
                        onClick = { selectedId = item.sourceId },
                        label = {
                            ButtonLabel(item.label, compact = true)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
        }
        SegmentedTabs(
            labels = listOf("Vue", "Commandes"),
            selected = tab,
            onSelect = { tab = it },
        )
        state.f1atbMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
        if (tab == 0) {
            RouterVue(config, data, expert)
        } else {
            RouterCommandes(vm, config, data, expert)
        }
        var confirmDelete by remember { mutableStateOf(false) }
        GhostButton(
            text = "Retirer ce routeur de l'application",
            compact = true,
            onClick = { confirmDelete = true },
            modifier = Modifier.fillMaxWidth(),
        )
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                containerColor = IsyColors.Surface,
                title = {
                    Text(
                        "Retirer le routeur ?",
                        color = IsyColors.TextPrimary,
                    )
                },
                text = {
                    Text(
                        "« ${config.label} » sera retiré de " +
                            "l'application et son module " +
                            "disparaîtra. Rien ne sera modifié " +
                            "sur le routeur lui-même.",
                        color = IsyColors.TextSecondary,
                    )
                },
                confirmButton = {
                    AccentButton(
                        text = "Retirer",
                        compact = true,
                        onClick = {
                            confirmDelete = false
                            vm.deleteF1atb(config.sourceId)
                        },
                    )
                },
                dismissButton = {
                    GhostButton(
                        text = "Annuler",
                        compact = true,
                        onClick = { confirmDelete = false },
                    )
                },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RouterVue(
    config: F1atbConfig,
    data: F1atbData?,
    expert: Boolean,
) {
    var detailOpen by remember { mutableStateOf(false) }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.WaterDrop,
            config.label,
            IsyColors.Solar,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                data == null ->
                    StatusChip("Lecture en cours…", IsyColors.TextSecondary)
                data.connected ->
                    StatusChip("Connecté", IsyColors.AccentGreen)
                else ->
                    StatusChip("Hors ligne", IsyColors.TextSecondary)
            }
            config.placement?.takeIf { it.isNotBlank() }?.let {
                StatusChip(it, IsyColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (data == null || !data.connected) {
            Text(
                "Routeur injoignable sur le réseau local. " +
                    "Hors tension, c'est un état normal : " +
                    "tout se remplira automatiquement à la " +
                    "remise sous tension. Vérifiez aussi que " +
                    "le téléphone est sur le même Wi-Fi.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            data?.error?.let { error ->
                Spacer(Modifier.height(6.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            return@BentoCard
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatPowerAbsW(data.routedPowerW),
                    "Puissance routée",
                    IsyColors.Solar,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatEnergyKwh(data.routedTodayKwh),
                    "Routée aujourd'hui",
                    IsyColors.TextPrimary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        SensorRow(
            "Soutirée réseau (vue routeur)",
            formatPowerAbsW(data.gridImportW),
        )
        SensorRow(
            "Injectée réseau (vue routeur)",
            formatPowerAbsW(data.gridExportW),
        )
        data.temperatures.forEach { temp ->
            SensorRow(temp.name, formatTempC(temp.celsius))
        }
        data.actions.forEach { action ->
            SensorRow(
                "${action.displayName} · ouverture",
                action.openingPercent?.let { "$it %" } ?: "—",
            )
        }
        if (data.actionsError) {
            Text(
                "État des actions momentanément illisible : " +
                    "nouvelle lecture dans quelques secondes.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else if (data.actions.isEmpty()) {
            Text(
                "Aucune action active sur le routeur : activez " +
                    "une forme d'onde dans son interface web " +
                    "pour router le surplus.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "La puissance routée est déjà comptée dans la " +
                "consommation de la maison par votre compteur " +
                "réseau : elle est affichée ici en information, " +
                "jamais additionnée une seconde fois. " +
                "Énergie du jour calculée depuis le compteur " +
                "cumulé lu sur le routeur" +
                (data.routedTodaySinceMs?.let { since ->
                    val heure = DateTimeFormatter.ofPattern("HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(since))
                    " (jour partiel, depuis $heure)"
                } ?: "") + ".",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (expert) {
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = if (detailOpen) {
                    "Masquer le détail technique"
                } else {
                    "Détail technique"
                },
                compact = true,
                onClick = { detailOpen = !detailOpen },
                modifier = Modifier.fillMaxWidth(),
            )
            if (detailOpen) {
                Spacer(Modifier.height(6.dp))
                SensorRow(
                    "Énergie routée totale (lue)",
                    formatEnergyKwh(data.routedTotalKwh),
                )
                data.routerName?.let {
                    SensorRow("Nom sur le routeur", it)
                }
                data.firmwareVersion?.let {
                    SensorRow("Firmware", it)
                }
                SensorRow("Adresse locale", config.host)
                data.uptimeHours?.let {
                    SensorRow(
                        "En marche depuis",
                        "${it.toInt()} h",
                    )
                }
                data.rssiDbm?.let {
                    SensorRow("Signal Wi-Fi", "${it.toInt()} dBm")
                }
                if (!data.configKnown) {
                    Text(
                        "Configuration du routeur pas encore " +
                            "lue : les réglages des actions " +
                            "sont indisponibles pour le moment, " +
                            "nouvelle tentative à chaque lecture.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }
    }
}

/** Confirmation en attente d'une commande routeur. */
private data class RouterPending(
    val title: String,
    val description: String,
    val run: suspend () -> String,
    /** Calibration : chemin dédié du ViewModel (progression). */
    val calibrateAction: F1atbAction? = null,
)

@Composable
private fun RouterCommandes(
    vm: MainViewModel,
    config: F1atbConfig,
    data: F1atbData?,
    expert: Boolean,
) {
    val state by vm.state.collectAsState()
    var pending by remember { mutableStateOf<RouterPending?>(null) }
    val busy = state.f1atbBusy

    if (data == null || !data.connected) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.WaterDrop,
                config.label,
                IsyColors.Solar,
            )
            Text(
                "Routeur hors ligne : aucune commande ne peut " +
                    "lui être envoyée pour le moment. Hors " +
                    "tension, c'est un état normal.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        return
    }
    if (data.actions.isEmpty()) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.WaterDrop,
                config.label,
                IsyColors.Solar,
            )
            Text(
                if (data.actionsError) {
                    "État des actions momentanément illisible : " +
                        "patientez quelques secondes, aucune " +
                        "commande n'est proposée à l'aveugle."
                } else {
                    "Aucune action active : rien à piloter. " +
                        "Activez une forme d'onde dans " +
                        "l'interface web du routeur, l'action " +
                        "apparaîtra ici automatiquement."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        return
    }
    data.actions.forEach { action ->
        RouterActionControls(
            vm = vm,
            config = config,
            action = action,
            expert = expert,
            busy = busy,
            configKnown = data.configKnown,
            onPending = { pending = it },
        )
    }
    Text(
        "Chaque commande demande une confirmation résumée " +
            "avant envoi, puis le routeur est relu pour " +
            "afficher l'effet réel.",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )

    pending?.let { control ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = IsyColors.Surface,
            title = {
                Text(control.title, color = IsyColors.TextPrimary)
            },
            text = {
                Text(
                    control.description,
                    color = IsyColors.TextSecondary,
                )
            },
            confirmButton = {
                AccentButton(
                    text = "Confirmer l'envoi",
                    compact = true,
                    onClick = {
                        pending = null
                        val calibrate = control.calibrateAction
                        if (calibrate != null) {
                            vm.f1atbCalibrate(config, calibrate)
                        } else {
                            vm.f1atbControl(
                                control.title, config, control.run,
                            )
                        }
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { pending = null },
                )
            },
        )
    }
}

@Composable
private fun RouterActionControls(
    vm: MainViewModel,
    config: F1atbConfig,
    action: F1atbAction,
    expert: Boolean,
    busy: Boolean,
    configKnown: Boolean,
    onPending: (RouterPending) -> Unit,
) {
    var forceMinutes by rememberSaveable(config.sourceId, action.index) {
        mutableIntStateOf(config.forceMinutes)
    }
    var detailOpen by remember { mutableStateOf(false) }
    val forceState = when {
        action.forceMinutesSigned > 0 ->
            "Marche forcée · ${action.forceMinutesSigned} min restantes"
        action.forceMinutesSigned < 0 ->
            "Arrêt forcé · ${abs(action.forceMinutesSigned)} min restantes"
        else -> "Automatique"
    }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.WaterDrop,
            action.displayName +
                if (action.isTriac) " (triac)" else " (relais)",
            IsyColors.Solar,
        )
        SensorRow(
            "État",
            "$forceState · ouverture " +
                (action.openingPercent?.let { "$it %" } ?: "—"),
        )
        if (!configKnown) {
            Text(
                "Configuration du routeur pas encore lue : " +
                    "forme d'onde et ouvertures indisponibles " +
                    "pour le moment, le forçage reste possible.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Durée du forçage",
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30 to "30 min", 60 to "1 h", 120 to "2 h",
                720 to "12 h").forEach { (minutes, label) ->
                FilterChip(
                    selected = forceMinutes == minutes,
                    onClick = {
                        forceMinutes = minutes
                        vm.updateF1atb(
                            config.copy(forceMinutes = minutes),
                        )
                    },
                    enabled = !busy,
                    label = { ButtonLabel(label, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ChoiceControl(
            label = "Forçage",
            options = listOf(
                0 to "Auto",
                1 to "Marche forcée",
                -1 to "Arrêt forcé",
            ),
            selected = when {
                action.forceMinutesSigned > 0 -> 1
                action.forceMinutesSigned < 0 -> -1
                else -> 0
            },
            enabled = !busy,
        ) { value, optionLabel ->
            val minutes = value * forceMinutes
            onPending(
                RouterPending(
                    title = "Forçage ${action.displayName}",
                    description = when (value) {
                        0 -> "Repasser « ${action.displayName} » " +
                            "en automatique dès maintenant ?"
                        1 -> "Forcer la marche de " +
                            "« ${action.displayName} » pendant " +
                            "$forceMinutes minutes, à " +
                            "l'ouverture forcée réglée " +
                            "(${action.forceOpeningPercent ?: "—"} %) ? " +
                            "Le routeur repassera en automatique " +
                            "tout seul à la fin."
                        else -> "Forcer l'arrêt de " +
                            "« ${action.displayName} » pendant " +
                            "$forceMinutes minutes ? Le routeur " +
                            "repassera en automatique tout seul " +
                            "à la fin."
                    },
                    run = {
                        F1atbProvider.forceAction(
                            config, action.index, minutes,
                        )
                        "Forçage « $optionLabel » envoyé à " +
                            "« ${action.displayName} »."
                    },
                ),
            )
        }
        if (configKnown) {
            NumberControl(
                label = "Ouverture max (auto)",
                current = action.autoMaxPercent,
                min = 0,
                max = 100,
                step = 5,
                unit = "%",
                enabled = !busy,
            ) { value ->
                onPending(
                    RouterPending(
                        title = "Ouverture max",
                        description = "Plafonner l'ouverture " +
                            "automatique de " +
                            "« ${action.displayName} » à $value % " +
                            "(toutes périodes) ? Réglage " +
                            "persistant sur le routeur.",
                        run = {
                            F1atbProvider.writeActionField(
                                config, action.index,
                                "Vmax", value,
                            )
                            "Ouverture max de " +
                                "« ${action.displayName} » " +
                                "réglée à $value %."
                        },
                    ),
                )
            }
            NumberControl(
                label = "Ouverture en marche forcée",
                current = action.forceOpeningPercent,
                min = 0,
                max = 100,
                step = 5,
                unit = "%",
                enabled = !busy,
            ) { value ->
                onPending(
                    RouterPending(
                        title = "Ouverture forcée",
                        description = "Régler l'ouverture " +
                            "appliquée en marche forcée de " +
                            "« ${action.displayName} » à " +
                            "$value % ? Réglage persistant " +
                            "sur le routeur.",
                        run = {
                            F1atbProvider.writeActionField(
                                config, action.index,
                                "ForceOuvre", value,
                            )
                            "Ouverture forcée de " +
                                "« ${action.displayName} » " +
                                "réglée à $value %."
                        },
                    ),
                )
            }
            // Marche forcée en watts, si un max est calibré.
            val maxW = config.calibratedMaxW[action.index.toString()]
            if (maxW != null && maxW > 0) {
                NumberControl(
                    label = "Marche forcée (W)",
                    current = 0,
                    min = 0,
                    max = maxW,
                    step = 100,
                    unit = "W",
                    enabled = !busy,
                ) { watts ->
                    onPending(
                        RouterPending(
                            title = "Marche forcée en watts",
                            description = if (watts == 0) {
                                "Repasser " +
                                    "« ${action.displayName} » " +
                                    "en automatique ?"
                            } else {
                                "Router $watts W de force sur " +
                                    "« ${action.displayName} » " +
                                    "pendant $forceMinutes " +
                                    "minutes ? Ouverture calculée : " +
                                    "${f1atbOpeningForWatts(watts, maxW)} % " +
                                    "du max calibré ($maxW W), " +
                                    "relation supposée linéaire."
                            },
                            run = {
                                F1atbProvider.forceWatts(
                                    config, action.index,
                                    watts, maxW, forceMinutes,
                                )
                                if (watts == 0) {
                                    "« ${action.displayName} » " +
                                        "repassée en automatique."
                                } else {
                                    "Marche forcée à $watts W " +
                                        "envoyée à " +
                                        "« ${action.displayName} »."
                                }
                            },
                        ),
                    )
                }
            }
            GhostButton(
                text = if (detailOpen) {
                    "Masquer les réglages avancés"
                } else {
                    "Réglages avancés"
                },
                compact = true,
                onClick = { detailOpen = !detailOpen },
                modifier = Modifier.fillMaxWidth(),
            )
            if (detailOpen) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Forme d'onde",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                )
                Spacer(Modifier.height(6.dp))
                F1ATB_WAVEFORM_ORDER.chunked(3).forEach { row ->
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { actif ->
                            FilterChip(
                                selected = action.waveform == actif,
                                onClick = {
                                    if (!busy &&
                                        action.waveform != actif
                                    ) {
                                        val label =
                                            f1atbWaveformLabel(
                                                actif, action.isTriac,
                                            ) ?: actif.toString()
                                        onPending(
                                            RouterPending(
                                                title = "Forme d'onde",
                                                description =
                                                    "Passer " +
                                                        "« ${action.displayName} » " +
                                                        "en « $label » ?" +
                                                        if (actif == 0) {
                                                            " L'action " +
                                                                "deviendra " +
                                                                "inactive et " +
                                                                "disparaîtra " +
                                                                "de l'app " +
                                                                "jusqu'à " +
                                                                "réactivation " +
                                                                "dans " +
                                                                "l'interface " +
                                                                "web du " +
                                                                "routeur."
                                                        } else {
                                                            " Réglage " +
                                                                "persistant " +
                                                                "sur le " +
                                                                "routeur."
                                                        },
                                                run = {
                                                    F1atbProvider
                                                        .writeActionField(
                                                            config,
                                                            action.index,
                                                            "Actif",
                                                            actif,
                                                        )
                                                    "Forme d'onde de " +
                                                        "« ${action.displayName} » : " +
                                                        "$label."
                                                },
                                            ),
                                        )
                                    }
                                },
                                enabled = !busy,
                                label = {
                                    ButtonLabel(
                                        f1atbWaveformLabel(
                                            actif, action.isTriac,
                                        ) ?: actif.toString(),
                                        compact = true,
                                    )
                                },
                                colors =
                                    FilterChipDefaults
                                        .filterChipColors(
                                            selectedContainerColor =
                                                IsyColors.Accent,
                                            selectedLabelColor =
                                                IsyColors.Background,
                                        ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                SensorRow(
                    "Puissance max calibrée",
                    maxW?.let { "$it W" } ?: "non calibrée",
                )
                Text(
                    "La calibration ouvre à 100 % pendant " +
                        "quelques secondes pour mesurer la " +
                        "puissance réelle de la charge, puis " +
                        "revient en automatique. À lancer " +
                        "quand la charge peut consommer " +
                        "(chauffe-eau froid par exemple).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                AccentButton(
                    text = "Calibrer la puissance max",
                    compact = true,
                    enabled = !busy,
                    onClick = {
                        onPending(
                            RouterPending(
                                title = "Calibration",
                                description = "Calibrer " +
                                    "« ${action.displayName} » ? " +
                                    "Ouverture à 100 % pendant " +
                                    "environ 15 secondes, mesure, " +
                                    "puis retour en automatique " +
                                    "dans tous les cas.",
                                run = { "" },
                                calibrateAction = action,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (expert) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Écritures persistantes via la " +
                            "configuration complète du routeur " +
                            "(comme son bouton Sauvegarder), " +
                            "relues après envoi pour confirmer " +
                            "l'effet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }
    }
}

/** Formulaire d'ajout/édition d'un routeur F1ATB local. */
@Composable
fun F1atbForm(
    vm: MainViewModel,
    onDone: () -> Unit,
    initialHost: String? = null,
    initialPort: Int? = null,
) {
    val state by vm.state.collectAsState()
    val existing = state.f1atbConfigs.firstOrNull {
        it.host.equals(initialHost, ignoreCase = true)
    }
    var label by remember {
        mutableStateOf(existing?.label ?: "Routeur F1ATB")
    }
    var host by remember(initialHost) {
        mutableStateOf(initialHost ?: existing?.host ?: "")
    }
    var port by remember(initialPort) {
        mutableStateOf(
            (initialPort ?: existing?.port ?: 80).toString(),
        )
    }
    var placement by remember {
        mutableStateOf(existing?.placement ?: "")
    }
    fun config(): F1atbConfig = F1atbConfig(
        sourceId = existing?.sourceId
            ?: "f1atb-" + System.currentTimeMillis(),
        label = label.trim().ifEmpty { "Routeur F1ATB" },
        host = host.trim(),
        port = port.toIntOrNull() ?: 80,
        placement = placement.trim().ifBlank { null },
        calibratedMaxW = existing?.calibratedMaxW ?: emptyMap(),
        forceMinutes = existing?.forceMinutes ?: 720,
    )
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = IsyColors.Accent,
        unfocusedBorderColor = IsyColors.Border,
        focusedLabelColor = IsyColors.Accent,
        unfocusedLabelColor = IsyColors.TextSecondary,
        focusedTextColor = IsyColors.TextPrimary,
        unfocusedTextColor = IsyColors.TextPrimary,
        cursorColor = IsyColors.Accent,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Routeur solaire F1ATB lu et piloté en local via " +
                "son API HTTP (firmware officiel, aucun broker, " +
                "aucun cloud). Adresse IP du routeur : dans son " +
                "interface web ou votre box ; réservez-la si " +
                "possible. L'API locale n'a pas de mot de passe : " +
                "elle n'est joignable que sur votre réseau " +
                "domestique.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Nom (ex. Routeur chauffe-eau)", maxLines = 1) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors,
        )
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = {
                Text(
                    "Adresse locale (IP ou nom .local)",
                    maxLines = 1,
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = port,
                onValueChange = {
                    port = it.filter { c -> c.isDigit() }
                },
                label = { Text("Port (80)", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = fieldColors,
            )
            OutlinedTextField(
                value = placement,
                onValueChange = { placement = it },
                label = { Text("Emplacement (option)", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = fieldColors,
            )
        }
        state.f1atbMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                text = "Tester",
                compact = true,
                enabled = !state.f1atbBusy && host.isNotBlank(),
                onClick = { vm.testF1atb(config()) },
                modifier = Modifier.weight(1f),
            )
            AccentButton(
                text = "Enregistrer",
                compact = true,
                enabled = !state.f1atbBusy && host.isNotBlank(),
                onClick = {
                    vm.saveF1atb(config())
                    onDone()
                },
                modifier = Modifier.weight(1f),
            )
        }
        GhostButton(
            text = "Retour",
            compact = true,
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
