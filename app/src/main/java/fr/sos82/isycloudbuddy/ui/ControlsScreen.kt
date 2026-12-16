package fr.sos82.isycloudbuddy.ui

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
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import androidx.compose.ui.text.font.FontWeight
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlin.math.roundToInt

/** Demande de confirmation avant tout envoi au cloud. */
data class PendingControl(
    val title: String,
    val description: String,
    val realAction: suspend (IzyClient) -> Unit,
    val demoTransform: (Snapshot) -> Snapshot,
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
                            onControl(control.title, control.realAction, control.demoTransform)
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

@Composable
private fun SwitchControl(
    label: String,
    checked: Boolean?,
    enabled: Boolean,
    onRequest: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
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
    onRequest: (Int, String) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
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
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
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
) {
    val serial = device.serial
    val cmd = device.batteryCmd
    val enabled = !busy && serial != null

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.BatteryChargingFull, device.name, IsyColors.AccentGreen)
        if (serial == null) {
            Text(
                "Numéro de série absent : contrôles indisponibles.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.Warning,
            )
            return@BentoCard
        }

        // État LED distinct (v0.3.46-dev) : lu en local
        // quand la Titan est configurée en mode local,
        // inconnu sinon (le cloud ne le remonte pas). Le
        // bouton correspondant à l'état actuel est plein.
        Text(
            TitanLed.currentText(ledMode),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = when (ledMode) {
                TitanLedMode.ON, TitanLedMode.LOW_50 ->
                    IsyColors.AccentGreen
                TitanLedMode.OFF -> IsyColors.TextSecondary
                null -> IsyColors.Warning
            },
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val onIsCurrent = ledMode == TitanLedMode.ON ||
                ledMode == TitanLedMode.LOW_50
            if (onIsCurrent) {
                AccentButton(
                    text = "LED allumées",
                    compact = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        request(
                            PendingControl(
                                title = "Allumer les LED",
                                description = "Allumer les " +
                                    "voyants LED de " +
                                    "« ${device.name} » ? " +
                                    TitanLed.currentText(ledMode),
                                realAction = {
                                    it.setBatteryLed(serial, 1)
                                },
                                demoTransform = { snapshot ->
                                    snapshot
                                },
                            )
                        )
                    },
                )
            } else {
                GhostButton(
                    text = "LED allumer",
                    compact = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        request(
                            PendingControl(
                                title = "Allumer les LED",
                                description = "Allumer les " +
                                    "voyants LED de " +
                                    "« ${device.name} » ? " +
                                    TitanLed.currentText(ledMode),
                                realAction = {
                                    it.setBatteryLed(serial, 1)
                                },
                                demoTransform = { snapshot ->
                                    snapshot
                                },
                            )
                        )
                    },
                )
            }
            if (ledMode == TitanLedMode.OFF) {
                AccentButton(
                    text = "LED éteintes",
                    compact = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        request(
                            PendingControl(
                                title = "Éteindre les LED",
                                description = "Éteindre les " +
                                    "voyants LED de " +
                                    "« ${device.name} » ? " +
                                    TitanLed.currentText(ledMode),
                                realAction = {
                                    it.setBatteryLed(serial, 0)
                                },
                                demoTransform = { snapshot ->
                                    snapshot
                                },
                            )
                        )
                    },
                )
            } else {
                GhostButton(
                    text = "LED éteindre",
                    compact = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        request(
                            PendingControl(
                                title = "Éteindre les LED",
                                description = "Éteindre les " +
                                    "voyants LED de " +
                                    "« ${device.name} » ? " +
                                    TitanLed.currentText(ledMode),
                                realAction = {
                                    it.setBatteryLed(serial, 0)
                                },
                                demoTransform = { snapshot ->
                                    snapshot
                                },
                            )
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Après envoi, l'état se relit au prochain " +
                "rafraîchissement local de la Titan.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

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
) {
    val serial = device.serial
    val cmd = device.evseCmd
    val enabled = !busy && serial != null

    BentoCard(modifier = Modifier.fillMaxWidth()) {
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

        SwitchControl(
            label = "Priorité borne (centrale)",
            checked = station.evsePriority,
            enabled = enabled,
        ) { value ->
            request(
                PendingControl(
                    title = "Priorité borne",
                    description = if (value) {
                        "Donner la priorité à la borne de recharge sur la centrale " +
                            "« ${station.name} » ?"
                    } else {
                        "Retirer la priorité à la borne de recharge sur la centrale " +
                            "« ${station.name} » ?"
                    },
                    realAction = { it.setEvsePriority(station.stationId, value) },
                    demoTransform = { snapshot ->
                        snapshot.updateStation(station.stationId) { s ->
                            s.copy(evsePriority = value)
                        }
                    },
                )
            )
        }
    }
}
