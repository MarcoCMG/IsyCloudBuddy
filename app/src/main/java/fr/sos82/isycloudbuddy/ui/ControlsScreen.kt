package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import fr.sos82.isycloudbuddy.domain.TitanLedRoute
import androidx.compose.ui.text.font.FontWeight
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlin.math.roundToInt

/** Demande de confirmation avant tout envoi au cloud. */
data class PendingControl(
    val title: String,
    val description: String,
    val realAction: suspend (IzyClient) -> Unit,
    val demoTransform: (Snapshot) -> Snapshot,
    /**
     * Action confirmée dédiée (bascule LED v0.3.76-dev) :
     * remplace l'envoi générique suivi d'une relecture
     * cloud complète.
     */
    val confirmedAction: (() -> Unit)? = null,
)

fun Snapshot.updateDevice(deviceId: Long, transform: (Device) -> Device): Snapshot =
    copy(
        stations = stations.map { station ->
            station.copy(
                devices = station.devices.map { device ->
                    if (device.deviceId == deviceId) transform(device) else device
                }
            )
        }
    )

fun Snapshot.updateStation(stationId: Long, transform: (Station) -> Station): Snapshot =
    copy(stations = stations.map { if (it.stationId == stationId) transform(it) else it })

/**
 * Hôte de confirmation partagé par les modules Batteries et Appareils :
 * chaque contrôle passe par une confirmation explicite avant envoi.
 */
class ControlHost(
    private val onControl: (
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (Snapshot) -> Snapshot,
    ) -> Unit,
) {
    var pending by mutableStateOf<PendingControl?>(null)
        private set

    val request: (PendingControl) -> Unit = { pending = it }

    @Composable
    fun Dialog() {
        pending?.let { control ->
            AlertDialog(
                onDismissRequest = { pending = null },
                containerColor = IsyColors.Surface,
                title = { Text(control.title, color = IsyColors.TextPrimary) },
                text = { Text(control.description, color = IsyColors.TextSecondary) },
                confirmButton = {
                    AccentButton(
                        text = "Confirmer l'envoi",
                        compact = true,
                        onClick = {
                            pending = null
                            val dedicated = control.confirmedAction
                            if (dedicated != null) {
                                dedicated()
                            } else {
                                onControl(
                                    control.title,
                                    control.realAction,
                                    control.demoTransform,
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
}

@Composable
fun rememberControlHost(
    onControl: (
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (Snapshot) -> Snapshot,
    ) -> Unit,
): ControlHost = remember(onControl) { ControlHost(onControl) }

/**
 * Libellé de commande avec icône et aide contextuelle
 * (v0.3.76-dev) : au contact du texte ou de l'icône info,
 * une petite explication en pop, quelques secondes, qui
 * s'éteint si on appuie ailleurs. Sans surcharge : rien
 * n'est affiché tant qu'on ne touche pas le libellé.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControlLabel(
    label: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    help: String? = null,
) {
    var showHelp by remember(label) { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (help != null) {
                Modifier.combinedClickable(
                    onClick = { showHelp = true },
                    onLongClick = { showHelp = true },
                )
            } else {
                Modifier
            },
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = IsyColors.Accent,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
            )
            if (help != null) {
                Spacer(Modifier.width(5.dp))
                Icon(
                    Icons.Filled.Info,
                    contentDescription = "Aide : $label",
                    tint = IsyColors.TextSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        if (showHelp && help != null) {
            LaunchedEffect(label) {
                kotlinx.coroutines.delay(4_000)
                showHelp = false
            }
            Popup(
                alignment = Alignment.TopStart,
                onDismissRequest = { showHelp = false },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnClickOutside = true,
                    dismissOnBackPress = true,
                ),
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .background(
                            IsyColors.SurfaceElevated,
                            RoundedCornerShape(12.dp),
                        )
                        .border(
                            1.dp, IsyColors.Accent,
                            RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(
                        help,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchControl(
    label: String,
    checked: Boolean?,
    enabled: Boolean,
    icon: ImageVector? = null,
    help: String? = null,
    onRequest: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ControlLabel(label, icon, Modifier.weight(1f), help)
        Switch(
            checked = checked == true,
            onCheckedChange = { if (enabled && checked != null) onRequest(it) },
            enabled = enabled && checked != null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Accent,
                uncheckedThumbColor = IsyColors.TextSecondary,
                uncheckedTrackColor = IsyColors.SurfaceElevated,
            ),
        )
    }
}

@Composable
fun ChoiceControl(
    label: String,
    options: List<Pair<Int, String>>,
    selected: Int?,
    enabled: Boolean,
    icon: ImageVector? = null,
    help: String? = null,
    onRequest: (Int, String) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        ControlLabel(label, icon, help = help)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, optionLabel) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { if (enabled && selected != value) onRequest(value, optionLabel) },
                    enabled = enabled,
                    label = { ButtonLabel(optionLabel, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                        containerColor = IsyColors.SurfaceElevated,
                        labelColor = IsyColors.TextSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun NumberControl(
    label: String,
    current: Int?,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    enabled: Boolean,
    icon: ImageVector? = null,
    help: String? = null,
    normalize: (Int) -> Int = { it },
    onRequest: (Int) -> Unit,
) {
    val safeMax = maxOf(max, min + step)
    var sliderValue by remember(label, current) {
        mutableFloatStateOf((current ?: min).coerceIn(min, safeMax).toFloat())
    }
    val rawValue = sliderValue.roundToInt()
    val value = normalize(rawValue).coerceIn(min, safeMax)
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlLabel(label, icon, Modifier.weight(1f), help)
            Text(
                "$value $unit",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Accent,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            valueRange = min.toFloat()..safeMax.toFloat(),
            steps = if (step > 0 && (safeMax - min) / step in 1..200) {
                (safeMax - min) / step - 1
            } else {
                0
            },
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = IsyColors.Accent,
                activeTrackColor = IsyColors.Accent,
                inactiveTrackColor = IsyColors.SurfaceElevated,
            ),
        )
        AccentButton(
            text = "Appliquer $value $unit",
            compact = true,
            enabled = enabled && value != current,
            onClick = { onRequest(value) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun BatteryControls(
    device: Device,
    hasMeterDevice: Boolean,
    busy: Boolean,
    request: (PendingControl) -> Unit,
    /**
     * État LED lu en local sur la Titan (registre 7171),
     * null si non lu : le cloud ne le remonte pas, l'état
     * est alors dit inconnu (v0.3.46-dev).
     */
    ledMode: TitanLedMode? = null,
    /** Bascule LED en cours : cible 0/1, état « en cours ». */
    ledPendingTarget: Int? = null,
    /** Dernière cible LED envoyée (état cloud non remonté). */
    ledLastCommanded: Int? = null,
    /** Titan en mode local : relecture ciblée possible. */
    ledLocalAvailable: Boolean = false,
    /** Mode Expert : diagnostic discret du dernier envoi LED. */
    expert: Boolean = false,
    ledDiagnostic: String? = null,
    /** Sans compte : LED locale seulement, pas de cloud. */
    ledStandalone: Boolean = false,
    onLedToggle: (
        label: String,
        deviceId: Long,
        target: Int,
        serial: String?,
        route: TitanLedRoute,
    ) -> Unit = { _, _, _, _, _ -> },
    /** Résultat dernière commande (animations d'attente). */
    commandOutcomeSeq: Long = 0L,
    commandOutcomeConfirmed: Boolean? = null,
) {
    val serial = device.serial
    val cmd = device.batteryCmd
    val enabled = !busy && serial != null
    // LED (v0.3.78-dev) : local prioritaire, donc possible
    // sans série/cloud si la Titan locale est configurée.
    val ledEnabled = !busy &&
        (ledLocalAvailable || serial != null)
    // Animation d'attente (v0.3.79-dev) : halo pulsé du
    // panneau pendant l'envoi et la relecture (LED comprise,
    // son attente dure après la fin de l'envoi), éclair si
    // l'état relu confirme, retour discret sinon.
    val waitPhase = rememberCommandWaitPhase(
        waiting = busy || ledPendingTarget != null,
        outcomeSeq = commandOutcomeSeq,
        outcomeConfirmed = commandOutcomeConfirmed,
    )

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .commandWaitHalo(
                waitPhase,
                RoundedCornerShape(20.dp),
            ),
    ) {
        CardTitle(Icons.Filled.BatteryChargingFull, device.name, IsyColors.AccentGreen)
        // Bouton LED unique en bascule (v0.3.76-dev) :
        // libellé opposé à l'état lu en local, confirmation
        // nommant l'action, état « en cours » honnête pendant
        // l'envoi et la relecture locale ciblée. État non
        // remonté par le cloud : dit tel quel, bascule
        // repartant de la dernière commande envoyée.
        val ledTarget = TitanLed.toggleTarget(
            ledMode, ledLastCommanded,
        )
        // Pas de message d'état persistant (v0.3.76-dev) :
        // l'état se lit sur le bouton bascule seul, allumé /
        // éteint uniquement, jamais de 50 % sur une Titan.
        ControlLabel(
            label = "Voyants LED",
            icon = Icons.Filled.Lightbulb,
            help = "Allume ou éteint les voyants de votre Titan.",
        )
        Spacer(Modifier.height(8.dp))
        // Petit bouton coloré selon l'état (v0.3.77-dev) :
        // allumées = vert lumineux, éteintes = sombre,
        // inconnu = neutre, en cours = orange. Le libellé
        // reste l'action opposée à l'état porté.
        val ledState = TitanLed.buttonState(
            ledMode, ledLastCommanded, ledPendingTarget,
        )
        val ledContainer = when {
            ledPendingTarget != null -> IsyColors.Warning
            ledState == TitanLedMode.ON -> IsyColors.AccentGreen
            ledState == TitanLedMode.OFF ->
                IsyColors.SurfaceElevated
            else -> IsyColors.Surface
        }
        val ledContent = when {
            ledPendingTarget != null -> Color(0xFF2B1A00)
            ledState == TitanLedMode.ON -> Color(0xFF06220F)
            ledState == TitanLedMode.OFF ->
                IsyColors.TextSecondary
            else -> IsyColors.Accent
        }
        val ledWaitPhase = rememberCommandWaitPhase(
            waiting = ledPendingTarget != null,
            outcomeSeq = commandOutcomeSeq,
            outcomeConfirmed = commandOutcomeConfirmed,
        )
        Button(
            onClick = {
                val title = TitanLed.confirmTitle(ledTarget)
                request(
                    PendingControl(
                        title = title,
                        description = (if (ledTarget == 1) {
                            "Allumer les voyants LED de "
                        } else {
                            "Éteindre les voyants LED de "
                        }) + "« ${device.name} » ? " +
                            when {
                                ledStandalone ->
                                    "Envoi en local sur " +
                                        "votre réseau."
                                ledLocalAvailable ->
                                    "Envoi en local " +
                                        "prioritaire, cloud " +
                                        "seulement si le local " +
                                        "est indisponible."
                                else ->
                                    "Envoi via le cloud " +
                                        "(mode local non " +
                                        "configuré)."
                            } +
                            if (ledMode == null) {
                                " État actuel non remonté."
                            } else {
                                ""
                            },
                        realAction = { },
                        demoTransform = { snapshot -> snapshot },
                        confirmedAction = {
                            onLedToggle(
                                title, device.deviceId,
                                ledTarget, serial,
                                TitanLedRoute.AUTO_LOCAL_FIRST,
                            )
                        },
                    )
                )
            },
            enabled = ledEnabled && ledPendingTarget == null,
            modifier = Modifier
                .width(196.dp)
                .height(40.dp)
                .commandWaitHalo(
                    ledWaitPhase,
                    RoundedCornerShape(50),
                    waitingColor = IsyColors.Warning,
                ),
            shape = RoundedCornerShape(50),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                when {
                    ledPendingTarget != null -> IsyColors.Warning
                    ledState == TitanLedMode.ON ->
                        IsyColors.AccentGreen
                    else -> IsyColors.Border
                },
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = ledContainer,
                contentColor = ledContent,
                disabledContainerColor = ledContainer,
                disabledContentColor = ledContent,
            ),
        ) {
            Icon(
                Icons.Filled.Lightbulb,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                TitanLed.buttonText(
                    ledMode, ledLastCommanded, ledPendingTarget,
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                ledPendingTarget != null ->
                    "Envoi et relecture en cours : " +
                        "l'appareil met quelques secondes " +
                        "à appliquer, le halo pulse " +
                        "pendant ce temps."
                ledStandalone && ledLocalAvailable ->
                    "Commande envoyée en local, état relu " +
                        "sur cette seule Titan."
                ledLocalAvailable ->
                    "Local prioritaire, cloud en repli " +
                        "seulement. Après envoi, l'état est " +
                        "relu en local sur cette Titan."
                else ->
                    "Mode local non configuré : envoi via " +
                        "le cloud, état non remonté."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        if (expert && ledDiagnostic != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                ledDiagnostic,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        if (expert) {
            // Tests LED indépendants (v0.3.78-dev) : un
            // bouton par voie, sans repli, confirmation et
            // résultat conservé ci-dessus en diagnostic.
            Spacer(Modifier.height(8.dp))
            Text(
                "Tests LED (Expert, sans repli)",
                style = MaterialTheme.typography.labelLarge,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.spacedBy(8.dp),
            ) {
                GhostButton(
                    text = "Test local 7265",
                    compact = true,
                    enabled = ledEnabled &&
                        ledLocalAvailable &&
                        ledPendingTarget == null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val title = TitanLed
                            .confirmTitle(ledTarget) +
                            " (test local)"
                        request(
                            PendingControl(
                                title = title,
                                description =
                                    "Envoyer la commande " +
                                        "LED en local seul " +
                                        "(point 7265), sans " +
                                        "repli cloud, sur " +
                                        "« ${device.name} » ?",
                                realAction = { },
                                demoTransform = {
                                    snapshot -> snapshot
                                },
                                confirmedAction = {
                                    onLedToggle(
                                        title,
                                        device.deviceId,
                                        ledTarget, serial,
                                        TitanLedRoute
                                            .LOCAL_ONLY,
                                    )
                                },
                            ),
                        )
                    },
                )
                GhostButton(
                    text = "Test cloud",
                    compact = true,
                    enabled = !busy && !ledStandalone &&
                        serial != null &&
                        ledPendingTarget == null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val title = TitanLed
                            .confirmTitle(ledTarget) +
                            " (test cloud)"
                        request(
                            PendingControl(
                                title = title,
                                description =
                                    "Envoyer la commande " +
                                        "LED via le cloud " +
                                        "seul, sans envoi " +
                                        "local, sur " +
                                        "« ${device.name} » ?",
                                realAction = { },
                                demoTransform = {
                                    snapshot -> snapshot
                                },
                                confirmedAction = {
                                    onLedToggle(
                                        title,
                                        device.deviceId,
                                        ledTarget, serial,
                                        TitanLedRoute
                                            .CLOUD_ONLY,
                                    )
                                },
                            ),
                        )
                    },
                )
            }
        }

        if (serial == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                if (ledLocalAvailable) {
                    "Sans compte Isypower, seule la " +
                        "commande LED locale est proposée."
                } else {
                    "Numéro de série absent : contrôles " +
                        "indisponibles."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            return@BentoCard
        }

        if (cmd == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "État de commande batterie non remonté par le cloud : " +
                    "seules les LED sont proposées.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            return@BentoCard
        }

        NumberControl(
            label = "Niveau min de décharge",
            icon = Icons.Filled.Percent,
            help = "Seuil sous lequel votre Titan ne se décharge plus.",
            current = cmd.minSocPercent,
            min = 5,
            max = 100,
            step = 5,
            unit = "%",
            enabled = enabled,
        ) { value ->
            request(
                PendingControl(
                    title = "Niveau min de décharge",
                    description = "Régler le niveau minimum de décharge de " +
                        "« ${device.name} » à $value % ? La batterie ne se déchargera " +
                        "plus en dessous de ce seuil.",
                    realAction = { it.setBatteryMinSoc(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(batteryCmd = d.batteryCmd?.copy(minSocPercent = value))
                        }
                    },
                )
            )
        }

        if (device.batteryAdvancedControls) {
            val smartMeterAvailable = cmd.hasMeter == true || hasMeterDevice
            val modeOptions = buildList {
                if (smartMeterAvailable) add(0 to "Intelligent")
                add(1 to "Manuel")
                add(2 to "Calendrier")
            }
            ChoiceControl(
                label = "Mode de contrôle",
                icon = Icons.Filled.Tune,
            help = "Intelligent pilote seul, Manuel impose votre choix, Calendrier suit vos programmes.",
            options = modeOptions,
                selected = cmd.controlMode,
                enabled = enabled,
            ) { value, optionLabel ->
                request(
                    PendingControl(
                        title = "Mode de contrôle batterie",
                        description = "Passer « ${device.name} » en mode $optionLabel ?",
                        realAction = { it.setBatteryMode(serial, value) },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(controlMode = value))
                            }
                        },
                    )
                )
            }
            if (!smartMeterAvailable) {
                Text(
                    "Mode Intelligent non proposé : aucun compteur intelligent détecté.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }

            ChoiceControl(
                label = "Mode manuel",
                icon = Icons.Filled.Settings,
            help = "Charge, décharge ou veille imposée à votre Titan.",
            options = listOf(0 to "Veille", 1 to "Charge", 2 to "Décharge"),
                selected = cmd.manualMode,
                enabled = enabled,
            ) { value, optionLabel ->
                val power = cmd.manualPowerW ?: 0
                request(
                    PendingControl(
                        title = "Mode manuel batterie",
                        description = "Passer « ${device.name} » en mode manuel " +
                            "$optionLabel (puissance conservée : $power W) ?",
                        realAction = { it.setBatteryManualModeValue(serial, value, power) },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(manualMode = value))
                            }
                        },
                    )
                )
            }

            val powerLimit = EnergyMath.batteryMaxPowerLimitW(device.clusterMode, cmd.batteryCount)
            val isCluster = device.clusterMode == 1000
            NumberControl(
                label = "Puissance max charge",
                icon = Icons.Filled.Bolt,
            help = "Plafond de puissance de charge de votre Titan.",
            current = cmd.maxChargePowerW,
                min = 0,
                max = powerLimit,
                step = 50,
                unit = "W",
                enabled = enabled,
            ) { value ->
                val other = cmd.maxDischargePowerW ?: 0
                request(
                    PendingControl(
                        title = "Puissance max charge",
                        description = "Limiter la charge de « ${device.name} » à $value W " +
                            "(décharge max conservée : $other W) ?",
                        realAction = {
                            it.setBatteryPower(serial, value, other, "in", isCluster)
                        },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(maxChargePowerW = value))
                            }
                        },
                    )
                )
            }
            NumberControl(
                label = "Puissance max décharge",
                icon = Icons.Filled.Bolt,
            help = "Plafond de puissance de décharge de votre Titan.",
            current = cmd.maxDischargePowerW,
                min = 0,
                max = powerLimit,
                step = 50,
                unit = "W",
                enabled = enabled,
            ) { value ->
                val other = cmd.maxChargePowerW ?: 0
                request(
                    PendingControl(
                        title = "Puissance max décharge",
                        description = "Limiter la décharge de « ${device.name} » à $value W " +
                            "(charge max conservée : $other W) ?",
                        realAction = {
                            it.setBatteryPower(serial, other, value, "out", isCluster)
                        },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(maxDischargePowerW = value))
                            }
                        },
                    )
                )
            }

            when (cmd.manualMode) {
                1 -> NumberControl(
                    label = "Puissance charge (manuelle)",
                    icon = Icons.Filled.Bolt,
            help = "Puissance de charge imposée en mode manuel.",
            current = cmd.manualPowerW,
                    min = 0,
                    max = cmd.maxChargePowerW ?: powerLimit,
                    step = 50,
                    unit = "W",
                    enabled = enabled,
                ) { value ->
                    request(
                        PendingControl(
                            title = "Puissance charge manuelle",
                            description = "Charger « ${device.name} » à $value W en mode manuel ?",
                            realAction = { it.setBatteryManualModeValue(serial, 1, value) },
                            demoTransform = { snapshot ->
                                snapshot.updateDevice(device.deviceId) { d ->
                                    d.copy(batteryCmd = d.batteryCmd?.copy(manualPowerW = value))
                                }
                            },
                        )
                    )
                }
                2 -> NumberControl(
                    label = "Puissance décharge (manuelle)",
                    icon = Icons.Filled.Bolt,
            help = "Puissance de décharge imposée en mode manuel.",
            current = cmd.manualPowerW,
                    min = 0,
                    max = cmd.maxDischargePowerW ?: powerLimit,
                    step = 50,
                    unit = "W",
                    enabled = enabled,
                ) { value ->
                    request(
                        PendingControl(
                            title = "Puissance décharge manuelle",
                            description = "Décharger « ${device.name} » à $value W en mode manuel ?",
                            realAction = { it.setBatteryManualModeValue(serial, 2, value) },
                            demoTransform = { snapshot ->
                                snapshot.updateDevice(device.deviceId) { d ->
                                    d.copy(batteryCmd = d.batteryCmd?.copy(manualPowerW = value))
                                }
                            },
                        )
                    )
                }
                else -> Text(
                    "Puissances manuelles disponibles en mode manuel Charge ou Décharge.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        } else {
            Text(
                "Contrôles avancés réservés aux batteries Maître ou Autonome " +
                    "(mode cluster actuel : ${clusterModeLabel(device.clusterMode)}).",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        SwitchControl(
            label = "Prise secours (hors-réseau)",
            icon = Icons.Filled.ElectricalServices,
            help = "Alimente la prise backup de votre Titan en cas de coupure.",
            checked = cmd.offGridOpen,
            enabled = enabled,
        ) { value ->
            request(
                PendingControl(
                    title = "Prise secours",
                    description = if (value) {
                        "Activer la prise secours de « ${device.name} » ?"
                    } else {
                        "Désactiver la prise secours de « ${device.name} » ? " +
                            "Les appareils branchés dessus ne seront plus alimentés en secours."
                    },
                    realAction = { it.toggleOffGrid(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(batteryCmd = d.batteryCmd?.copy(offGridOpen = value))
                        }
                    },
                )
            )
        }
        ChoiceControl(
            label = "Mode prise secours",
            icon = Icons.Filled.ElectricalServices,
            help = "Façon dont la prise backup de votre Titan est alimentée.",
            options = listOf(1 to "Micro-onduleur", 2 to "Toujours"),
            selected = cmd.offGridMode,
            enabled = enabled && cmd.offGridOpen == true,
        ) { value, optionLabel ->
            request(
                PendingControl(
                    title = "Mode prise secours",
                    description = "Régler la prise secours de « ${device.name} » " +
                        "en mode $optionLabel ?",
                    realAction = { it.setOffGridMode(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(batteryCmd = d.batteryCmd?.copy(offGridMode = value))
                        }
                    },
                )
            )
        }

        SwitchControl(
            label = "Calibration (charge complète périodique)",
            icon = Icons.Filled.Refresh,
            help = "Charge complète périodique pour équilibrer les cellules de votre Titan.",
            checked = cmd.calibrationOpen,
            enabled = enabled,
        ) { value ->
            request(
                PendingControl(
                    title = "Calibration batterie",
                    description = if (value) {
                        "Activer la calibration périodique de « ${device.name} » ?"
                    } else {
                        "Désactiver la calibration périodique de « ${device.name} » ?"
                    },
                    realAction = { it.toggleFullChargeDays(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(batteryCmd = d.batteryCmd?.copy(calibrationOpen = value))
                        }
                    },
                )
            )
        }
        if (cmd.calibrationOpen == true) {
            NumberControl(
                label = "Intervalle de calibration",
                icon = Icons.Filled.EventRepeat,
            help = "Nombre de jours entre deux charges complètes de calibration.",
            current = cmd.calibrationDays,
                min = 5,
                max = 60,
                step = 1,
                unit = "jours",
                enabled = enabled,
            ) { value ->
                request(
                    PendingControl(
                        title = "Intervalle de calibration",
                        description = "Calibrer « ${device.name} » tous les $value jours ?",
                        realAction = { it.setFullChargeDays(serial, value) },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(calibrationDays = value))
                            }
                        },
                    )
                )
            }
            CalibrationTimeControl(device, enabled, request)
        }
    }
}

@Composable
private fun CalibrationTimeControl(
    device: Device,
    enabled: Boolean,
    request: (PendingControl) -> Unit,
) {
    val serial = device.serial ?: return
    val current = device.batteryCmd?.calibrationTime
    val currentHour = current?.substringBefore(":")?.toIntOrNull() ?: 3
    val currentMinute = current?.substringAfter(":")?.toIntOrNull() ?: 0
    var hour by remember(current) { mutableFloatStateOf(currentHour.toFloat()) }
    var minute by remember(current) { mutableFloatStateOf(currentMinute.toFloat()) }
    val hourValue = hour.roundToInt().coerceIn(0, 23)
    val minuteValue = (minute.roundToInt() / 5 * 5).coerceIn(0, 55)
    val timeText = "%02d:%02d".format(hourValue, minuteValue)

    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            "Heure de calibration : $timeText",
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
        Slider(
            value = hour,
            onValueChange = { hour = it },
            valueRange = 0f..23f,
            steps = 22,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = IsyColors.Accent,
                activeTrackColor = IsyColors.Accent,
                inactiveTrackColor = IsyColors.SurfaceElevated,
            ),
        )
        Slider(
            value = minute,
            onValueChange = { minute = it },
            valueRange = 0f..55f,
            steps = 10,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = IsyColors.Accent,
                activeTrackColor = IsyColors.Accent,
                inactiveTrackColor = IsyColors.SurfaceElevated,
            ),
        )
        AccentButton(
            text = "Appliquer $timeText",
            compact = true,
            enabled = enabled && timeText != current,
            onClick = {
                request(
                    PendingControl(
                        title = "Heure de calibration",
                        description = "Calibrer « ${device.name} » à $timeText ?",
                        realAction = { it.setFullChargeTime(serial, timeText) },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(batteryCmd = d.batteryCmd?.copy(calibrationTime = timeText))
                            }
                        },
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun MeterControls(
    device: Device,
    busy: Boolean,
    request: (PendingControl) -> Unit,
) {
    val serial = device.serial
    val cmd = device.meterCmd
    val enabled = !busy && serial != null
    val currentLimitW = cmd?.feedThresholdW?.let { kotlin.math.abs(it) }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.ElectricMeter, device.name, IsyColors.Accent)
        if (serial == null || cmd == null) {
            Text(
                "État du compteur non remonté par le cloud : contrôles indisponibles.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Warning,
            )
            return@BentoCard
        }
        SwitchControl(
            label = "Blocage d'injection réseau",
            icon = Icons.Filled.Power,
            checked = cmd.injectionControl,
            enabled = enabled,
        ) { value ->
            val threshold = cmd.feedThresholdW ?: -300
            request(
                PendingControl(
                    title = "Blocage d'injection",
                    description = if (value) {
                        "Activer le blocage d'injection (limite ${kotlin.math.abs(threshold)} W) ?"
                    } else {
                        "Désactiver le blocage d'injection ? L'export vers le réseau " +
                            "ne sera plus limité par ce réglage."
                    },
                    realAction = { it.setMeterControl(serial, value, threshold) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(meterCmd = d.meterCmd?.copy(injectionControl = value))
                        }
                    },
                )
            )
        }
        NumberControl(
            label = "Limite d'injection",
            icon = Icons.Filled.Bolt,
            current = currentLimitW,
            min = 0,
            max = 36_000,
            step = 10,
            unit = "W",
            enabled = enabled && cmd.injectionControl == true,
            normalize = { EnergyMath.normalizeInjectionLimitW(it, currentLimitW) },
        ) { value ->
            val isControl = cmd.injectionControl ?: false
            request(
                PendingControl(
                    title = "Limite d'injection",
                    description = "Limiter l'injection vers le réseau à $value W ?",
                    realAction = { it.setMeterControl(serial, isControl, -value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(meterCmd = d.meterCmd?.copy(feedThresholdW = -value))
                        }
                    },
                )
            )
        }
        if (cmd.injectionControl != true) {
            Text(
                "Activez le blocage d'injection pour régler la limite.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

@Composable
fun EvseControls(
    station: Station,
    device: Device,
    busy: Boolean,
    request: (PendingControl) -> Unit,
    /** Résultat dernière commande (animations d'attente). */
    commandOutcomeSeq: Long = 0L,
    commandOutcomeConfirmed: Boolean? = null,
) {
    val serial = device.serial
    val cmd = device.evseCmd
    val enabled = !busy && serial != null
    // Animation d'attente (v0.3.79-dev), même langage que
    // les panneaux Titan : halo pulsé, éclair confirmé,
    // retour discret sinon.
    val waitPhase = rememberCommandWaitPhase(
        waiting = busy,
        outcomeSeq = commandOutcomeSeq,
        outcomeConfirmed = commandOutcomeConfirmed,
    )

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .commandWaitHalo(
                waitPhase,
                RoundedCornerShape(20.dp),
            ),
    ) {
        CardTitle(Icons.Filled.ElectricCar, device.name, IsyColors.AccentBlue)
        if (serial == null) {
            Text(
                "Numéro de série absent : contrôles indisponibles.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Warning,
            )
            return@BentoCard
        }
        if (cmd == null) {
            Text(
                "État de la borne non remonté par le cloud : contrôles indisponibles.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Warning,
            )
            return@BentoCard
        }

        SwitchControl(
            label = "Borne démarrée",
            icon = Icons.Filled.Power,
            help = "Démarre ou arrête la charge de votre véhicule.",
            checked = cmd.started,
            enabled = enabled,
        ) { value ->
            request(
                PendingControl(
                    title = if (value) "Démarrer la borne" else "Arrêter la borne",
                    description = if (value) {
                        "Démarrer la charge sur « ${device.name} » ? " +
                            "Vérifiez que le véhicule est branché."
                    } else {
                        "Arrêter la charge sur « ${device.name} » ?"
                    },
                    realAction = { it.setEvseState(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(evseCmd = d.evseCmd?.copy(started = value))
                        }
                    },
                )
            )
        }

        val modeOptions = buildList {
            if (cmd.hasMeter == true) add(0 to "Intelligent")
            add(1 to "Manuel")
            add(2 to "Hybride")
        }
        ChoiceControl(
            label = "Mode de contrôle",
            icon = Icons.Filled.Tune,
            help = "Intelligent suit votre production, " +
                "Manuel impose, Hybride combine les deux.",
            options = modeOptions,
            selected = cmd.controlMode,
            enabled = enabled,
        ) { value, optionLabel ->
            request(
                PendingControl(
                    title = "Mode de la borne",
                    description = "Passer « ${device.name} » en mode $optionLabel ?",
                    realAction = { it.setEvseMode(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(evseCmd = d.evseCmd?.copy(controlMode = value))
                        }
                    },
                )
            )
        }
        if (cmd.hasMeter != true) {
            Text(
                "Mode Intelligent non proposé : compteur intelligent non détecté par la borne.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        SwitchControl(
            label = "Démarrage avec le réseau (Intelligent)",
            icon = Icons.Filled.Bolt,
            help = "Permet d'utiliser le réseau pour démarrer la charge.",
            checked = cmd.enableGrid,
            enabled = enabled,
        ) { value ->
            val enableBattery = cmd.enableBattery ?: false
            request(
                PendingControl(
                    title = "Option borne : réseau",
                    description = if (value) {
                        "Autoriser le démarrage de la charge avec le réseau en mode Intelligent ?"
                    } else {
                        "Interdire le démarrage de la charge avec le réseau en mode Intelligent ?"
                    },
                    realAction = { it.setEvseIntelligentValue(serial, value, enableBattery) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(evseCmd = d.evseCmd?.copy(enableGrid = value))
                        }
                    },
                )
            )
        }
        SwitchControl(
            label = "Utiliser la batterie (Intelligent)",
            icon = Icons.Filled.BatteryChargingFull,
            help = "Permet d'utiliser votre Titan pour charger le véhicule.",
            checked = cmd.enableBattery,
            enabled = enabled,
        ) { value ->
            val enableGrid = cmd.enableGrid ?: false
            request(
                PendingControl(
                    title = "Option borne : batterie",
                    description = if (value) {
                        "Autoriser l'utilisation de la batterie pour la charge en mode Intelligent ?"
                    } else {
                        "Interdire l'utilisation de la batterie pour la charge en mode Intelligent ?"
                    },
                    realAction = { it.setEvseIntelligentValue(serial, enableGrid, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(evseCmd = d.evseCmd?.copy(enableBattery = value))
                        }
                    },
                )
            )
        }

        val minPower = cmd.minPowerW ?: 0
        val maxPower = cmd.maxPowerW ?: 0
        if (maxPower > minPower) {
            NumberControl(
                label = "Puissance de charge max",
                icon = Icons.Filled.Bolt,
            help = "Plafond de puissance de charge de votre borne.",
            current = cmd.chargePowerW,
                min = minPower,
                max = maxPower,
                step = (cmd.powerStepW ?: 1).coerceAtLeast(1),
                unit = "W",
                enabled = enabled,
            ) { value ->
                request(
                    PendingControl(
                        title = "Puissance de charge max",
                        description = "Régler la puissance de charge max de " +
                            "« ${device.name} » à $value W ?",
                        realAction = { it.setEvseChargePower(serial, value) },
                        demoTransform = { snapshot ->
                            snapshot.updateDevice(device.deviceId) { d ->
                                d.copy(evseCmd = d.evseCmd?.copy(chargePowerW = value))
                            }
                        },
                    )
                )
            }
        } else {
            Text(
                "Bornes de puissance de charge non remontées par le cloud.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        NumberControl(
            label = "Délestage",
            icon = Icons.Filled.Tune,
            help = "Limite la puissance de la borne pour protéger votre installation.",
            current = cmd.powerDerateW,
            min = 0,
            max = 64_000,
            step = 10,
            unit = "W",
            enabled = enabled,
            normalize = { (it / 10.0).roundToInt() * 10 },
        ) { value ->
            request(
                PendingControl(
                    title = "Délestage borne",
                    description = "Régler le délestage de « ${device.name} » à $value W ?",
                    realAction = { it.setEvsePowerDerate(serial, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateDevice(device.deviceId) { d ->
                            d.copy(evseCmd = d.evseCmd?.copy(powerDerateW = value))
                        }
                    },
                )
            )
        }

        ChoiceControl(
            label = "Priorité de charge",
            icon = Icons.Filled.ElectricCar,
            help = "Choisissez qui charge en premier : " +
                "la borne ou la Titan.",
            options = listOf(1 to "Borne", 0 to "Titan"),
            selected = when (station.evsePriority) {
                true -> 1
                false -> 0
                null -> null
            },
            enabled = enabled,
        ) { value, optionLabel ->
            val borneFirst = value == 1
            request(
                PendingControl(
                    title = "Priorité de charge",
                    description = "Donner la priorité de " +
                        "charge à " +
                        (if (borneFirst) {
                            "la borne"
                        } else {
                            "la Titan"
                        }) +
                        " sur la centrale « ${station.name} » ?",
                    realAction = {
                        it.setEvsePriority(
                            station.stationId, borneFirst,
                        )
                    },
                    demoTransform = { snapshot ->
                        snapshot.updateStation(station.stationId) { st ->
                            st.copy(evsePriority = borneFirst)
                        }
                    },
                )
            )
        }
    }
}
