package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.DeviceAlertLevel
import fr.sos82.isycloudbuddy.domain.PvSimpleState
import fr.sos82.isycloudbuddy.domain.deviceAlertLevel
import fr.sos82.isycloudbuddy.domain.lastReadingLabel
import fr.sos82.isycloudbuddy.domain.pvSimpleAlertLevel
import fr.sos82.isycloudbuddy.domain.pvSimpleAlertSubtitle
import fr.sos82.isycloudbuddy.domain.pvSimpleState
import fr.sos82.isycloudbuddy.domain.wifiRssiLabel
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.inverterAliasKey
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.util.Locale

/**
 * Module Appareils (v0.3.1) : liste compacte en lignes denses — tous
 * les équipements d'une installation type tiennent sans ou presque
 * sans défilement — détail complet au toucher, micro-onduleurs
 * Deye/Hoymiles des sources connectées intégrés à la même liste, et
 * bouton « Ajouter un appareil » en tête ouvrant la fenêtre de
 * paramétrage/détection (réalisation originale Dark UI Bento).
 */
@Composable
fun DevicesScreen(
    vm: MainViewModel,
    station: Station,
    pvConnectors: List<PvConnectorData> = emptyList(),
    busy: Boolean,
    onControl: (
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (Snapshot) -> Snapshot,
    ) -> Unit,
    onRename: (key: String, alias: String) -> Unit,
    // Module Borne dédié (v0.3.13) : la ligne borne y conduit.
    onOpenEvse: () -> Unit = {},
    onOpenRouter: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    var selectedDeviceId by remember(station.stationId) { mutableStateOf<Long?>(null) }
    var selectedPvKey by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val host = rememberControlHost(onControl)
    val selected = station.devices.firstOrNull { it.deviceId == selectedDeviceId }
    val selectedPv = pvConnectors.firstNotNullOfOrNull { data ->
        data.inverters.firstOrNull {
            pvKey(data, it) == selectedPvKey
        }?.let { data to it }
    }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                top = 10.dp + barInsets.top,
                bottom = 10.dp + barInsets.bottom,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            showAdd -> AddDeviceWindow(
                vm = vm,
                station = station,
                demo = state.demo,
                onBack = { showAdd = false },
                onOpenGuide = onOpenGuide,
            )
            selected != null -> {
                DetailHeader(
                    title = selected.name,
                    onBack = { selectedDeviceId = null },
                    onRename = {
                        renameTarget = "device:${selected.deviceId}" to selected.name
                    },
                )
                DeviceCard(
                    selected,
                    expert = state.settings.expertMode,
                    evsePriority = station.evsePriority,
                )
                if (selected.isBattery ||
                    selected.typeCode.equals("vm", true)
                ) {
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        PlacementPicker(
                            placement = selected.placement,
                            label = selected.placementLabel,
                            onChange = { placement, label ->
                                vm.setDevicePlacement(
                                    selected.deviceId, placement, label,
                                )
                            },
                        )
                        Text(
                            "Emplacement et nom 100 % locaux : rien " +
                                "n'est écrit vers le cloud ou l'appareil. " +
                                "Nom vide au renommage = nom d'origine.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
                when {
                    // LED locale possible sans compte
                    // (v0.3.78-dev) : BatteryControls ne
                    // propose alors que la LED.
                    selected.isBattery -> BatteryControls(
                        device = selected,
                        hasMeterDevice = station.devices.any { it.isMeter },
                        busy = busy,
                        request = host.request,
                        ledMode = state.titanData.firstOrNull {
                            it.deviceId == selected.deviceId
                        }?.ledMode,
                        ledPendingTarget =
                            state.ledPendingTargets[selected.deviceId],
                        ledLastCommanded =
                            state.ledLastCommanded[selected.deviceId],
                        ledLocalAvailable = state.titanConfigs.any {
                            it.deviceId == selected.deviceId &&
                                fr.sos82.isycloudbuddy.domain
                                    .TitanCadence.isLocal(it)
                        },
                        expert = state.settings.expertMode,
                        ledDiagnostic =
                            state.ledDiagnostics[selected.deviceId],
                        ledStandalone = state.standalone,
                        onLedToggle = {
                            label, deviceId, target,
                            serial, route ->
                            vm.performLedControl(
                                label, deviceId, target,
                                serial, route,
                            )
                        },
                        commandOutcomeSeq =
                            state.commandOutcomeSeq,
                        commandOutcomeConfirmed =
                            state.commandOutcomeConfirmed,
                    )
                    state.standalone -> Text(
                        "Sans compte Isypower : lecture seule, " +
                            "aucun contrôle envoyé à cet appareil.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    selected.isMeter -> MeterControls(selected, busy, host.request)
                    selected.isEvse -> BentoCard(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Les réglages et statistiques de la " +
                                "borne ont leur module dédié.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = IsyColors.TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        AccentButton(
                            text = "Ouvrir le module Borne",
                            onClick = onOpenEvse,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            selectedPv != null -> {
                val (data, inverter) = selectedPv
                DetailHeader(
                    title = inverter.name,
                    onBack = { selectedPvKey = null },
                    onRename = {
                        renameTarget =
                            inverterAliasKey(data.sourceId, inverter) to
                                inverter.name
                    },
                )
                PvInverterDetail(vm, data, inverter, expert = state.settings.expertMode)
            }
            else -> {
                // En-tête compact : centrale + renommage, une ligne.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Home,
                        contentDescription = null,
                        tint = IsyColors.Accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            station.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = IsyColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (state.standalone) {
                                "Sans compte Isypower · " +
                                    "${station.devices.size} batterie(s) locale(s)"
                            } else {
                                "Isypower · ${station.devices.size} appareil(s) · " +
                                    "capacité ${formatPowerAbsW(station.installedCapacityW)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            renameTarget = "station:${station.stationId}" to station.name
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Renommer la centrale localement",
                            tint = IsyColors.Accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AccentButton(
                        text = "+ Ajouter un appareil",
                        onClick = { showAdd = true },
                        modifier = Modifier.weight(1f),
                    )
                    DisplayModeToggle(
                        expert = state.settings.expertMode,
                        onChange = { vm.setExpertMode(it) },
                    )
                }

                state.pvMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Accent,
                    )
                }

                if (station.devices.isEmpty()) {
                    CompactRow(
                        art = { DeviceArt(DeviceArtKind.GENERIC, Modifier.size(52.dp, 40.dp)) },
                        title = "Aucun appareil Isypower",
                        subtitle = "Actualisez dans quelques minutes",
                        metric = "—",
                        online = null,
                        onClick = null,
                    )
                }
                station.devices.forEach { device ->
                    // Borne : ligne compacte vers son module dédié
                    // (v0.3.13), plus de réglages mélangés ici.
                    CompactDeviceRow(device, expert = state.settings.expertMode) {
                        if (device.isEvse) onOpenEvse()
                        else selectedDeviceId = device.deviceId
                    }
                }

                // Sources externes, regroupées par source : l'erreur
                // d'une source reste visible sans casser la liste.
                state.pvSources.forEach { config ->
                    val data = pvConnectors.firstOrNull {
                        it.sourceId == config.sourceId
                    }
                    PvSourceGroup(
                        vm = vm,
                        config = config,
                        data = data,
                        nowMs = state.nowMs,
                        expert = state.settings.expertMode,
                        onInverter = { inverter ->
                            selectedPvKey = data?.let { pvKey(it, inverter) }
                        },
                    )
                }
                state.meterSources.forEach { config ->
                    val data = state.meterData.firstOrNull {
                        it.sourceId == config.sourceId
                    }
                    CompactRow(
                        art = {
                            DeviceArt(
                                DeviceArtKind.SMART_METER,
                                Modifier.size(52.dp, 40.dp),
                            )
                        },
                        title = config.label,
                        subtitle = if (state.settings.expertMode) {
                            config.kind.label + " · " +
                                (data?.transportUsed ?: "Local") +
                                if (state.gridMeterChoice == config.choice) {
                                    " · fait foi"
                                } else {
                                    ""
                                } +
                                (data?.error?.let { " · échec" } ?: "")
                        } else if (data?.error != null) {
                            config.kind.label + " · Hors ligne"
                        } else {
                            config.kind.label +
                                if (state.gridMeterChoice == config.choice) {
                                    " · fait foi"
                                } else {
                                    ""
                                }
                        },
                        metric = formatPowerAbsW(data?.gridPowerW),
                        online = data?.let { it.error == null },
                        alertLevel = if (data?.error != null) {
                            DeviceAlertLevel.ERROR
                        } else {
                            DeviceAlertLevel.NONE
                        },
                        titleIcon = Icons.Filled.ElectricMeter,
                        onClick = null,
                    )
                    DeleteSourceSection(
                        label = config.label,
                        kindLabel = config.kind.label,
                        onDelete = {
                            vm.deleteMeterSource(config.sourceId)
                        },
                    )
                }
                // Routeur F1ATB local (v0.3.30) : ligne vers son
                // module dédié, retrait sans toucher au routeur.
                state.f1atbConfigs.forEach { config ->
                    val data = state.f1atbData
                        .firstOrNull { it.sourceId == config.sourceId }
                    CompactRow(
                        art = {
                            DeviceArt(
                                DeviceArtKind.GENERIC,
                                Modifier.size(52.dp, 40.dp),
                            )
                        },
                        title = config.label,
                        subtitle = if (state.settings.expertMode) {
                            "Routeur F1ATB · local" +
                                (config.placement
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { " · $it" } ?: "") +
                                if (data?.connected == true) {
                                    ""
                                } else {
                                    " · hors ligne"
                                }
                        } else if (data?.connected == true) {
                            "Routeur F1ATB"
                        } else {
                            "Routeur F1ATB · Hors ligne"
                        },
                        metric = formatPowerAbsW(data?.routedPowerW),
                        online = data?.connected,
                        alertLevel = if (data?.connected == true) {
                            DeviceAlertLevel.NONE
                        } else {
                            DeviceAlertLevel.ERROR
                        },
                        titleIcon = Icons.Filled.Home,
                        onClick = onOpenRouter,
                    )
                }
                // Configuration Titan local (v0.3.23) : sortie de
                // la page Batteries, elle vit ici avec les autres
                // configurations d'appareils.
                TitanLocalSection(
                    vm = vm,
                    station = station,
                    standalone = state.standalone,
                    expert = state.settings.expertMode,
                )
                Text(
                    "Touchez un appareil pour son détail et ses contrôles. " +
                        "Le renommage est local à ce téléphone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    host.Dialog()

    renameTarget?.let { (key, currentName) ->
        var alias by remember(key) { mutableStateOf(currentName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = IsyColors.Surface,
            title = { Text("Renommer localement", color = IsyColors.TextPrimary) },
            text = {
                Column {
                    Text(
                        "Ce nom n'existe que sur votre téléphone, il ne modifie " +
                            "rien dans les clouds ni sur les appareils. Laissez vide " +
                            "pour revenir " +
                            "au nom d'origine.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = alias,
                        onValueChange = { alias = it },
                        label = { Text("Nom affiché") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = IsyColors.Accent,
                            unfocusedBorderColor = IsyColors.Border,
                            focusedLabelColor = IsyColors.Accent,
                            unfocusedLabelColor = IsyColors.TextSecondary,
                            focusedTextColor = IsyColors.TextPrimary,
                            unfocusedTextColor = IsyColors.TextPrimary,
                            cursorColor = IsyColors.Accent,
                        ),
                    )
                }
            },
            confirmButton = {
                AccentButton(
                    text = "Enregistrer",
                    compact = true,
                    onClick = {
                        onRename(key, alias)
                        renameTarget = null
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { renameTarget = null },
                )
            },
        )
    }
}

private fun pvKey(data: PvConnectorData, inverter: MicroInverterDetail): String =
    data.sourceId + "|" + (inverter.serial ?: inverter.originalName ?: inverter.name)

@Composable
private fun DetailHeader(title: String, onBack: () -> Unit, onRename: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Retour à la liste",
                tint = IsyColors.Accent,
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onRename != null) {
            IconButton(onClick = onRename) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "Renommer localement",
                    tint = IsyColors.Accent,
                )
            }
        }
    }
}

/** Ligne dense de la liste : visuel réduit, nom, badges, métrique, chevron. */
@Composable
private fun CompactRow(
    art: @Composable () -> Unit,
    title: String,
    subtitle: String,
    metric: String,
    online: Boolean?,
    onClick: (() -> Unit)?,
    alertLevel: DeviceAlertLevel = DeviceAlertLevel.NONE,
    wifiRssiDbm: Double? = null,
    titleIcon: ImageVector? = null,
) {
    // Petit module teinté quand l'appareil est en alerte
    // (v0.3.76-dev) : rouge hors ligne, orange vigilance.
    val alertColor = when (alertLevel) {
        DeviceAlertLevel.ERROR -> IsyColors.Error
        DeviceAlertLevel.WARNING -> IsyColors.Warning
        DeviceAlertLevel.NONE -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                alertColor?.copy(alpha = 0.14f) ?: IsyColors.Surface,
            )
            .border(
                1.dp,
                alertColor?.copy(alpha = 0.65f) ?: IsyColors.Border,
                RoundedCornerShape(16.dp),
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (titleIcon != null) {
                    Icon(
                        titleIcon,
                        contentDescription = null,
                        tint = alertColor ?: IsyColors.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (alertColor != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = "Appareil en alerte",
                        tint = alertColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (online != null) {
            // Icône Wi-Fi avec sa valeur RSSI quand le cloud la
            // remonte (v0.3.76-dev), jamais inventée sinon.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (online) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                    contentDescription = if (online) {
                        "En ligne"
                    } else {
                        "Hors ligne"
                    },
                    tint = if (online) {
                        IsyColors.AccentGreen
                    } else {
                        IsyColors.Error
                    },
                    modifier = Modifier.size(17.dp),
                )
                wifiRssiLabel(wifiRssiDbm)?.let { rssi ->
                    Text(
                        rssi,
                        style = MaterialTheme.typography.labelSmall,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            metric,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = IsyColors.TextPrimary,
            maxLines = 1,
        )
        if (onClick != null) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Ouvrir le détail",
                tint = IsyColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun CompactDeviceRow(
    device: Device,
    expert: Boolean,
    onClick: () -> Unit,
) {
    val soc = device.battery?.socPercent ?: device.socAveragePercent
    val metric = when {
        device.isBattery -> formatPercent(soc)
        device.isEvse -> formatPowerAbsW(device.evseChargingPowerW)
        device.isMeter -> device.ctChannels.firstOrNull()
            ?.let { formatPowerW(it.powerW) } ?: "—"
        device.pvStrings.isNotEmpty() ->
            formatPowerAbsW(device.pvStrings.sumOf { it.powerW ?: 0.0 })
        else -> when (device.upgradeAvailable) {
            true -> "MàJ"
            false -> "À jour"
            null -> "—"
        }
    }
    val subtitle = if (expert) {
        listOfNotNull(
            device.typeName,
            when {
                device.isBattery && soc != null ->
                    "SOC ${formatPercent(soc)}"
                device.isEvse -> evseModeLabel(device.evseCmd?.controlMode)
                device.softwareVersion != null ->
                    "Firmware v${device.softwareVersion}"
                else -> null
            },
            when (device.upgradeAvailable) {
                true -> "mise à jour disponible"
                false -> "à jour"
                null -> null
            },
        ).joinToString(" · ")
    } else {
        // Simple (v0.3.76-dev) : type et alerte seulement,
        // la métrique porte déjà SOC ou puissance.
        listOfNotNull(
            device.typeName,
            when {
                device.onlineState == 0 -> "Hors ligne"
                device.upgradeAvailable == true ->
                    "Mise à jour disponible"
                else -> null
            },
        ).joinToString(" · ")
    }
    CompactRow(
        art = {
            DeviceArt(
                kind = deviceArtKind(device),
                modifier = Modifier.size(52.dp, 40.dp),
                socPercent = soc,
                online = device.onlineState != 0,
            )
        },
        title = device.name,
        subtitle = subtitle,
        metric = metric,
        online = when (device.onlineState) {
            1 -> true
            0 -> false
            else -> null
        },
        onClick = onClick,
        alertLevel = deviceAlertLevel(
            device.onlineState, device.upgradeAvailable,
        ),
        wifiRssiDbm = device.wifiRssiDbm,
        titleIcon = deviceIcon(device),
    )
}

/** Groupe d'une source externe : en-tête d'état + micro-onduleurs. */
@Composable
private fun PvSourceGroup(
    vm: MainViewModel,
    config: PvSourceConfig,
    data: PvConnectorData?,
    onInverter: (MicroInverterDetail) -> Unit,
    nowMs: Long = System.currentTimeMillis(),
    expert: Boolean = false,
) {
    val simpleState = pvSimpleState(
        enabled = config.enabled,
        hasData = data != null,
        error = data?.error,
        inverterCount = data?.inverters?.size ?: 0,
    )
    if (!expert && simpleState != PvSimpleState.OK) {
        // Simple (v0.3.76-dev) : un appareil en échec ou sans
        // mesure tient en une ligne compacte teintée, comme
        // les autres, état hors ligne et dernière lecture
        // connus dits sans inventer de valeur.
        CompactRow(
            art = {
                DeviceArt(
                    kind = DeviceArtKind.MICRO_INVERTER,
                    modifier = Modifier.size(52.dp, 40.dp),
                    online = false,
                )
            },
            title = config.label,
            subtitle = pvSimpleAlertSubtitle(
                kindLabel = config.kind.label.substringBefore(" —"),
                state = simpleState,
                fetchedAtMs = data?.fetchedAtMs ?: 0L,
                clockText = formatClockMs(data?.fetchedAtMs ?: 0L),
            ),
            metric = "—",
            online = false,
            onClick = null,
            alertLevel = pvSimpleAlertLevel(simpleState),
            titleIcon = Icons.Filled.SolarPower,
        )
        DeleteSourceSection(
            label = config.label,
            kindLabel = config.kind.label,
            onDelete = { vm.deletePvSource(config.sourceId) },
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 6.dp),
    ) {
        Icon(
            if (config.kind == PvSourceKind.OPENDTU ||
                config.kind == PvSourceKind.SOLARMAN_LOCAL ||
                config.kind == PvSourceKind.ENPHASE_LOCAL
            ) {
                Icons.Filled.Wifi
            } else {
                Icons.Filled.Cloud
            },
            contentDescription = null,
            tint = IsyColors.Solar,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            "${config.label} · ${config.kind.label}",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            when {
                !config.enabled -> "inactive"
                data?.error != null -> "en échec"
                data != null -> formatPowerAbsW(data.totalPowerW)
                else -> "…"
            },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = if (data?.error != null) {
                IsyColors.Warning
            } else {
                IsyColors.TextSecondary
            },
            maxLines = 1,
        )
    }
    if (expert && config.enabled && data != null) {
        FreshnessText(
            fetchedAtMs = data.fetchedAtMs,
            nowMs = nowMs,
            expectedMs = PvCadence.intervalMs(config) ?: 300_000L,
            cadenceLabel = PvCadence.label(config),
        )
    }
    when {
        !config.enabled -> Text(
            "Source inactive : réactivez-la dans les Réglages, ou supprimez-la ci-dessous.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        data?.error != null -> Text(
            "Lecture en échec : ${data.error} Les totaux retombent " +
                "sur Isypower pour cette source. " +
                "Dernière lecture : " +
                lastReadingLabel(
                    data.fetchedAtMs,
                    formatClockMs(data.fetchedAtMs),
                ) + ".",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.Warning,
        )
        data == null || data.inverters.isEmpty() -> Text(
            "Aucun micro-onduleur remonté pour le moment.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        else -> data.inverters.forEach { inverter ->
            val offline = inverter.online == false
            CompactRow(
                art = {
                    DeviceArt(
                        kind = DeviceArtKind.MICRO_INVERTER,
                        modifier = Modifier.size(52.dp, 40.dp),
                        online = inverter.online != false,
                    )
                },
                title = inverter.name,
                subtitle = if (expert) {
                    listOfNotNull(
                        inverter.model,
                        inverter.nominalPowerW?.let {
                            "nominale ${formatPowerAbsW(it)}"
                        },
                        "jour ${formatEnergyKwh(inverter.yieldDayKwh)}",
                        config.placementDisplay,
                        config.roleMode.labelFor(config.placementDisplay),
                    ).joinToString(" · ")
                } else if (offline) {
                    // Deye hors ligne (v0.3.76-dev) : état et
                    // dernière lecture connus, rien d'inventé.
                    "Hors ligne · " + lastReadingLabel(
                        data.fetchedAtMs,
                        formatClockMs(data.fetchedAtMs),
                    )
                } else {
                    listOfNotNull(
                        config.placementDisplay,
                        "jour ${formatEnergyKwh(inverter.yieldDayKwh)}",
                    ).joinToString(" · ")
                },
                metric = formatPowerAbsW(inverter.powerW),
                online = inverter.online,
                onClick = { onInverter(inverter) },
                alertLevel = if (offline) {
                    DeviceAlertLevel.ERROR
                } else {
                    DeviceAlertLevel.NONE
                },
                titleIcon = Icons.Filled.SolarPower,
            )
        }
    }
    // Suppression accessible depuis Appareils même si la
    // source est en échec, inactive ou sans onduleur
    // remonté (v0.3.74-dev), derrière confirmation.
    DeleteSourceSection(
        label = config.label,
        kindLabel = config.kind.label,
        onDelete = { vm.deletePvSource(config.sourceId) },
    )
}

/** Détail d'un micro-onduleur externe + gestion de sa source. */
@Composable
private fun PvInverterDetail(
    vm: MainViewModel,
    data: PvConnectorData,
    inverter: MicroInverterDetail,
    expert: Boolean,
) {
    val state by vm.state.collectAsState()
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceArt(
                kind = DeviceArtKind.MICRO_INVERTER,
                modifier = Modifier.size(96.dp, 72.dp),
                online = inverter.online != false,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    inverter.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 2,
                )
                Text(
                    "${data.label} · ${data.kind.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                inverter.model?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (inverter.online) {
                true -> StatusChip("En ligne", IsyColors.AccentGreen)
                false -> StatusChip("Hors ligne", IsyColors.Error)
                null -> Unit
            }
        }
        Spacer(Modifier.height(8.dp))
        SensorRow("Puissance", formatPowerAbsW(inverter.powerW))
        val sourceConfig = state.pvSources
            .firstOrNull { it.sourceId == data.sourceId }
        FreshnessText(
            fetchedAtMs = data.fetchedAtMs,
            nowMs = state.nowMs,
            expectedMs = sourceConfig?.let {
                PvCadence.intervalMs(it)
            } ?: PvCadence.intervalMs(data.kind) ?: 300_000L,
            cadenceLabel = if (expert) {
                sourceConfig?.let { PvCadence.label(it) }
                    ?: PvCadence.label(data.kind)
            } else {
                null
            },
        )
        if (inverter.online == false) {
            SensorRow(
                "Dernière lecture",
                if (data.fetchedAtMs > 0L) {
                    formatClockMs(data.fetchedAtMs, withSeconds = true)
                } else {
                    "aucune lecture connue"
                },
            )
            Text(
                "Hors ligne : aucune mesure actuelle. " +
                    "Les valeurs ci-dessous sont celles de la " +
                    "dernière lecture connue ; sans lecture " +
                    "connue, rien n'est inventé.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
        }
        SensorRow("Énergie du jour", formatEnergyKwh(inverter.yieldDayKwh))
        if (!expert) inverter.nominalPowerW?.let {
            SensorRow("Puissance nominale", formatPowerAbsW(it))
        }
        // Limite de bridage éventuelle : distincte de la nominale
        // (un 2000 W limité à 50 % produit au plus 1000 W).
        if (!expert && inverter.limitRelativePercent != null &&
            inverter.limitRelativePercent < 100.0
        ) {
            SensorRow(
                "Limite actuelle",
                formatPowerAbsW(inverter.limitAbsoluteW) +
                    " (${formatDecimalFr(inverter.limitRelativePercent, 0)} %)",
            )
        }
        if (expert) {
            // Tout ce qui est lu, panneaux distincts ; absent =
            // aucune mention (v0.3.77-dev).
            inverter.yieldTotalKwh?.let {
                SensorRow("Énergie totale", formatEnergyKwh(it))
            }
            inverter.temperatureC?.let {
                SensorRow("Température", formatTempC(it))
            }
            ExpertInverterRows(inverter)
            inverter.serial?.let {
                SensorRow("Numéro de série", maskSerial(it))
            }
            inverter.panels.forEach { panel ->
                Spacer(Modifier.height(6.dp))
                ExpertPanelCard(panel)
            }
            // Commande limiteur : Deye local profil deye_micro
            // uniquement, Expert seulement, confirmation résumée.
            val config = state.pvSources
                .firstOrNull { it.sourceId == data.sourceId }
            if (config != null && config.isDeye &&
                config.effectiveTransport != PvTransportMode.CLOUD &&
                (config.profile == null ||
                    config.profile == "deye_micro") &&
                !config.host.isNullOrBlank()
            ) {
                DeyeLimitControl(
                    currentPercent = inverter.limitRelativePercent,
                    nominalW = inverter.nominalPowerW,
                    sending = state.sendingControl,
                    commandOutcomeSeq =
                        state.commandOutcomeSeq,
                    commandOutcomeConfirmed =
                        state.commandOutcomeConfirmed,
                    onApply = { percent ->
                        vm.setDeyePowerLimit(data.sourceId, percent)
                    },
                )
            }
        }
    }
    // Gestion de la source (rôle, activation, suppression) : même
    // composant que Réglages → Sources, rien n'est perdu.
    state.pvSources.firstOrNull { it.sourceId == data.sourceId }?.let { config ->
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Cloud, "Source ${config.label}", IsyColors.Accent)
            PvSourceRow(vm, config)
        }
    }
}

/**
 * Fenêtre « Ajouter un appareil » : détection automatique des IP
 * sur le réseau local en haut (v0.3.9, mDNS + scan borné au /24,
 * sur demande explicite uniquement ; toucher un résultat ouvre le
 * formulaire correspondant pré-rempli et lance son test), puis
 * ajout manuel par marque/type en lignes compactes.
 */
@Composable
private fun AddDeviceWindow(
    vm: MainViewModel,
    station: Station,
    demo: Boolean,
    onBack: () -> Unit,
    onOpenGuide: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    var addingKind by remember { mutableStateOf<PvSourceKind?>(null) }
    var addingMeter by remember { mutableStateOf<MeterSourceKind?>(null) }
    var addingTitan by remember { mutableStateOf(false) }
    var addingRouter by remember { mutableStateOf(false) }
    var comingSoon by remember { mutableStateOf<String?>(null) }
    var pendingHost by remember { mutableStateOf<String?>(null) }
    var pendingPort by remember { mutableStateOf<Int?>(null) }

    DetailHeader(title = "Ajouter un appareil", onBack = onBack, onRename = null)
    GhostButton(
        text = "? Aide pas à pas pour chaque appareil",
        compact = true,
        onClick = onOpenGuide,
        modifier = Modifier.fillMaxWidth(),
    )

    // Zone de détection : reflète l'état réel du dernier test.
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = IsyColors.Accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "Détection",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
        }
        Spacer(Modifier.height(8.dp))
        DiscoverySection(
            configuredHosts = state.configuredLocalHosts(),
            onPick = { device ->
                pendingHost = device.ip
                pendingPort = device.port
                when (device.kind) {
                    DetectedKind.SHELLY ->
                        addingMeter = MeterSourceKind.SHELLY
                    DetectedKind.MR1 ->
                        addingMeter = MeterSourceKind.SOLARMAN_MR1
                    DetectedKind.OPENDTU ->
                        addingKind = PvSourceKind.OPENDTU
                    DetectedKind.DEYE_LOGGER ->
                        addingKind = PvSourceKind.SOLARMAN_LOCAL
                    DetectedKind.TITAN -> addingTitan = true
                    DetectedKind.ENPHASE ->
                        addingKind = PvSourceKind.ENPHASE_LOCAL
                    DetectedKind.F1ATB -> addingRouter = true
                    DetectedKind.HOYMILES_WIFI ->
                        addingKind = PvSourceKind.HOYMILES_WIFI
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        when {
            state.pvBusy -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = IsyColors.Accent,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Recherche en cours : test de connexion à la source…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
            state.pvTestData != null -> {
                val detected = state.pvTestData!!
                Text(
                    "${detected.inverters.size} micro-onduleur(s) détecté(s) " +
                        "sur ${detected.label} · " +
                        formatPowerAbsW(detected.totalPowerW) +
                        ". Enregistrez la source ci-dessous pour les " +
                        "ajouter à la liste.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.AccentGreen,
                )
                detected.inverters.forEach { inverter ->
                    SensorRow(inverter.name, formatPowerAbsW(inverter.powerW))
                }
            }
            else -> Text(
                "Touchez « Détecter sur le réseau » pour chercher " +
                    "vos appareils locaux (Shelly, OpenDTU, Enphase, Titan, " +
                    "routeur F1ATB, " +
                    "compteur MR1, logger Deye) sur votre Wi-Fi, ou " +
                    "choisissez un type ci-dessous et saisissez " +
                    "l'adresse manuellement.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        state.pvMessage?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
    }

    if (addingKind == null && addingMeter == null && !addingTitan &&
        !addingRouter
    ) {
        Text(
            "Ajouter manuellement",
            style = MaterialTheme.typography.titleMedium,
            color = IsyColors.TextPrimary,
            modifier = Modifier.padding(top = 6.dp),
        )
        AddTypeRow(
            icon = Icons.Filled.Wifi,
            color = IsyColors.Solar,
            title = "Deye · Solarman local (recommandé)",
            subtitle = "Micro-onduleur Deye sur votre réseau local : " +
                "adresse du logger, port 8899, profils essayés " +
                "automatiquement. " +
                "Sans compte ni cloud, comme Home Assistant.",
            onClick = { addingKind = PvSourceKind.SOLARMAN_LOCAL },
        )
        AddTypeRow(
            icon = Icons.Filled.Cloud,
            color = IsyColors.TextSecondary,
            title = "Deye · Solarman Cloud",
            subtitle = "Micro-onduleurs Deye via le cloud Solarman : " +
                "login et mot de passe, chiffrés dans l'app",
            onClick = { addingKind = PvSourceKind.DEYE_SOLARMAN },
        )
        AddTypeRow(
            icon = Icons.Filled.Wifi,
            color = IsyColors.AccentGreen,
            title = "Hoymiles — OpenDTU (local)",
            subtitle = "Boîtier OpenDTU sur votre réseau local",
            onClick = { addingKind = PvSourceKind.OPENDTU },
        )
        AddTypeRow(
            icon = Icons.Filled.Wifi,
            color = IsyColors.AccentGreen,
            title = "Hoymiles WiFi officiel — HMS-W / DTU-WLite (local)",
            subtitle = "WiFi intégré au micro-onduleur ou DTU-WLite " +
                "en radio : adresse locale, port 10081, sans login, " +
                "lecture seule, relecture ~60 s. Différent d'OpenDTU.",
            onClick = { addingKind = PvSourceKind.HOYMILES_WIFI },
        )
        AddTypeRow(
            icon = Icons.Filled.ElectricMeter,
            color = IsyColors.Accent,
            title = "Shelly Smart Meter",
            subtitle = "Compteur Shelly (Pro 3EM, EM Mini…) : " +
                "local, cloud ou automatique, sélecteur du " +
                "compteur qui fait foi.",
            onClick = { addingMeter = MeterSourceKind.SHELLY },
        )
        AddTypeRow(
            icon = Icons.Filled.ElectricMeter,
            color = IsyColors.Solar,
            title = "Solarman MR1-D5-W (MaterFrance)",
            subtitle = "Logger compteur MaterFrance en local " +
                "(API HTTP port 8080), sélecteur du compteur " +
                "qui fait foi.",
            onClick = { addingMeter = MeterSourceKind.SOLARMAN_MR1 },
        )
        AddTypeRow(
            icon = Icons.Filled.Wifi,
            color = IsyColors.Solar,
            title = "Enphase — Envoy / IQ Gateway (local)",
            subtitle = "Micro-onduleurs Enphase IQ lus via la " +
                "passerelle sur votre réseau local : détection " +
                "automatique, login Enlighten ou jeton, lecture " +
                "seule.",
            onClick = { addingKind = PvSourceKind.ENPHASE_LOCAL },
        )
        AddTypeRow(
            icon = Icons.Filled.Cloud,
            color = IsyColors.TextSecondary,
            title = "Enphase Cloud — à venir",
            subtitle = "API Enlighten v4 : compte développeur, " +
                "clés personnelles et quota d'environ 1 appel " +
                "par heure exigés par Enphase.",
            onClick = {
                comingSoon = if (comingSoon == "enphase-cloud") {
                    null
                } else {
                    "enphase-cloud"
                }
            },
        )
        if (comingSoon == "enphase-cloud") {
            ComingSoonNote(
                "À venir, en toute honnêteté : le cloud Enphase " +
                    "(API Enlighten v4) n'offre pas d'accès par " +
                    "simple login et mot de passe. Enphase exige " +
                    "un compte développeur, une application " +
                    "enregistrée avec clé API et identifiants " +
                    "personnels, une autorisation OAuth du " +
                    "propriétaire, et le plan gratuit est limité " +
                    "à 1 000 appels par mois (environ 1 par " +
                    "heure, données retardées). Embarquer des " +
                    "identifiants d'application dans IsyCloudBuddy " +
                    "serait contraire à ces conditions. La voie " +
                    "locale ci-dessus donne la puissance en " +
                    "quasi-temps réel, sans quota : c'est celle " +
                    "qui est implémentée.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.BatteryChargingFull,
            color = IsyColors.AccentGreen,
            title = "Titan — mode local",
            subtitle = if (state.standalone) {
                "Relevés directs de vos batteries Titan sur le " +
                    "Wi-Fi (~5 s), sans compte, lecture seule."
            } else {
                "Relevés directs de vos batteries Titan " +
                    "sur le Wi-Fi (~5 s), bascule Local / Cloud " +
                    "Isypower / Automatique par Titan, lecture seule."
            },
            onClick = { addingTitan = true },
        )
        AddTypeRow(
            icon = Icons.Filled.BatteryChargingFull,
            color = IsyColors.TextSecondary,
            title = "Indevolt — à venir",
            subtitle = "Batteries Indevolt : connecteur dédié à " +
                "venir. Les Titan, fabriquées sur la même base, " +
                "sont déjà lisibles en mode local ci-dessus.",
            onClick = {
                comingSoon = if (comingSoon == "indevolt") null else "indevolt"
            },
        )
        if (comingSoon == "indevolt") {
            ComingSoonNote(
                "À venir : un connecteur Indevolt dédié est " +
                    "envisagé. En attendant, les batteries Titan " +
                    "(même famille matérielle) se lisent déjà en " +
                    "mode local, sans compte Isypower. Aucune " +
                    "connexion Indevolt n'est proposée tant que le " +
                    "connecteur n'est pas vérifié sur matériel réel.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.SolarPower,
            color = IsyColors.TextSecondary,
            title = "Micro-onduleurs Isypower — à venir",
            subtitle = "Lecture locale directe de vos " +
                "micro-onduleurs Isypower sur votre réseau, " +
                "sans passer par le cloud : à venir.",
            onClick = {
                comingSoon = if (comingSoon == "isy-micro-local") {
                    null
                } else {
                    "isy-micro-local"
                }
            },
        )
        if (comingSoon == "isy-micro-local") {
            ComingSoonNote(
                "À venir : la lecture locale directe des " +
                    "micro-onduleurs Isypower est prévue, dans " +
                    "le cadre de l'enrôlement local des " +
                    "appareils Isypower. En attendant, ils se " +
                    "lisent via votre compte Isypower. Aucune " +
                    "connexion locale n'est proposée tant " +
                    "qu'elle n'est pas vérifiée sur matériel réel.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.ElectricMeter,
            color = IsyColors.TextSecondary,
            title = "Smart Meter Isypower — à venir",
            subtitle = "Lecture locale directe de votre Smart " +
                "Meter Isypower sur votre réseau, sans passer " +
                "par le cloud : à venir.",
            onClick = {
                comingSoon = if (comingSoon == "isy-meter-local") {
                    null
                } else {
                    "isy-meter-local"
                }
            },
        )
        if (comingSoon == "isy-meter-local") {
            ComingSoonNote(
                "À venir : la lecture locale directe du Smart " +
                    "Meter Isypower est prévue, dans le cadre " +
                    "de l'enrôlement local des appareils " +
                    "Isypower. En attendant, il se lit via " +
                    "votre compte Isypower, et les compteurs " +
                    "Shelly et Solarman MR1 ci-dessus se lisent " +
                    "déjà en local. Aucune connexion locale " +
                    "n'est proposée tant qu'elle n'est pas " +
                    "vérifiée sur matériel réel.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.ElectricMeter,
            color = IsyColors.TextSecondary,
            title = "Compteurs Indevolt SMD1 / SMD3 — à venir",
            subtitle = "Compteurs liés à une Titan ou une " +
                "batterie Indevolt : non intégrés pour le " +
                "moment, limites à l'appui ci-dessous.",
            onClick = {
                comingSoon = if (comingSoon == "indevolt-smd") {
                    null
                } else {
                    "indevolt-smd"
                }
            },
        )
        if (comingSoon == "indevolt-smd") {
            ComingSoonNote(
                "À venir plus tard, sans intégration pour " +
                    "le moment : les SMD1 (monophasé) et SMD3 " +
                    "(triphasé) ne fonctionnent pas en " +
                    "autonomie, ils se lisent à travers la " +
                    "batterie Titan ou Indevolt à laquelle ils " +
                    "sont appairés. Seules la connexion et la " +
                    "puissance sont prouvées par cette voie ; " +
                    "aucune énergie import/export du jour ou " +
                    "cumulée, ni détail par phase, n'est " +
                    "prouvé. En l'état, un SMD ne peut donc " +
                    "ni faire foi pour le réseau ni alimenter " +
                    "le Bilan : gardez un compteur Isypower, " +
                    "Shelly ou Solarman MR1 qui fait foi. " +
                    "L'intégration ne sera envisagée que si " +
                    "des valeurs supplémentaires sont prouvées " +
                    "sur matériel réel, sans double comptage.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.ElectricCar,
            color = IsyColors.TextSecondary,
            title = "Borne de recharge (local) — à venir",
            subtitle = "Lecture et pilotage locaux de votre " +
                "borne de recharge Isypower sur votre réseau, " +
                "sans passer par le cloud : à venir.",
            onClick = {
                comingSoon = if (comingSoon == "isy-evse-local") {
                    null
                } else {
                    "isy-evse-local"
                }
            },
        )
        if (comingSoon == "isy-evse-local") {
            ComingSoonNote(
                "À venir : la lecture et le pilotage locaux " +
                    "de la borne de recharge sont prévus, dans " +
                    "le cadre de l'enrôlement local des " +
                    "appareils Isypower. En attendant, la borne " +
                    "se pilote via votre compte Isypower. " +
                    "Aucune connexion locale n'est proposée " +
                    "tant qu'elle n'est pas vérifiée sur " +
                    "matériel réel.",
            )
        }
        AddTypeRow(
            icon = Icons.Filled.WaterDrop,
            color = IsyColors.Solar,
            title = "Routeur solaire F1ATB (local)",
            subtitle = "Routeur F1ATB lu et piloté en local " +
                "via son API HTTP : puissance routée, " +
                "températures, forçage, sans broker ni cloud.",
            onClick = { addingRouter = true },
        )
        AddTypeRow(
            icon = Icons.Filled.Home,
            color = IsyColors.Accent,
            title = "Isypower",
            subtitle = when {
                demo ->
                    "Mode démo actif : connectez votre compte depuis l'Accueil"
                state.standalone ->
                    "Sans compte pour le moment : touchez pour " +
                        "ajouter un compte Isypower, vos sources " +
                        "actuelles sont conservées."
                else ->
                    "Déjà connecté : ${station.name} · " +
                        "${station.devices.size} appareil(s). " +
                        "Retirer le compte : Réglages."
            },
            onClick = if (state.standalone && !demo) {
                { vm.openLogin() }
            } else {
                null
            },
        )
    } else if (addingRouter) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            F1atbForm(
                vm = vm,
                onDone = {
                    addingRouter = false
                    pendingHost = null
                    pendingPort = null
                },
                initialHost = pendingHost,
                initialPort = pendingPort,
            )
        }
    } else if (addingTitan) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            TitanLocalForm(
                vm = vm,
                station = station,
                standalone = state.standalone,
                onDone = {
                    addingTitan = false
                    pendingHost = null
                    pendingPort = null
                },
                initialHost = pendingHost,
                initialPort = pendingPort,
            )
        }
    } else if (addingMeter != null) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            MeterSourceForm(
                vm = vm,
                kind = addingMeter!!,
                onDone = {
                    addingMeter = null
                    pendingHost = null
                    pendingPort = null
                },
                initialHost = pendingHost,
                initialPort = pendingPort,
            )
        }
    } else {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            PvSourceForm(
                vm = vm,
                kind = addingKind!!,
                onDone = {
                    addingKind = null
                    pendingHost = null
                    pendingPort = null
                },
                initialHost = pendingHost,
                initialPort = pendingPort,
            )
        }
    }
}

@Composable
private fun AddTypeRow(
    icon: ImageVector,
    color: Color,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(IsyColors.Surface)
            .border(1.dp, IsyColors.Border, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onClick != null) {
            Icon(
                Icons.Filled.Add,
                contentDescription = "Ajouter",
                tint = IsyColors.Accent,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

private fun deviceIcon(device: Device): ImageVector = when {
    device.isBattery -> Icons.Filled.BatteryChargingFull
    device.isEvse -> Icons.Filled.ElectricCar
    device.isMeter -> Icons.Filled.ElectricMeter
    device.typeCode.equals("vm", true) -> Icons.Filled.SolarPower
    else -> Icons.Filled.Devices
}

private fun deviceAccent(device: Device) = when {
    device.isBattery -> IsyColors.AccentGreen
    device.isEvse -> IsyColors.AccentBlue
    device.isMeter -> IsyColors.Accent
    else -> IsyColors.Solar
}

@Composable
private fun deviceSummaryRows(device: Device) {
    when {
        device.isBattery -> {
            SensorRow("État de charge", formatPercent(device.battery?.socPercent))
            SensorRow("Modules", (device.battery?.links?.size ?: 0).toString())
        }
        device.isEvse -> {
            // Caractéristiques borne (v0.3.79-dev) :
            // valeurs lues seulement, absente = aucune
            // mention, rien d'inventé.
            device.evseChargingPowerW?.let {
                SensorRow(
                    "Puissance en charge",
                    formatPowerAbsW(it),
                )
            }
            device.evseCmd?.started?.let {
                SensorRow(
                    "État",
                    if (it) "Démarrée" else "Arrêtée",
                )
            }
            device.evseCmd?.controlMode?.let {
                SensorRow("Mode", evseModeLabel(it))
            }
            device.evseCmd?.maxPowerW?.let {
                SensorRow(
                    "Puissance max",
                    formatPowerAbsW(it.toDouble()),
                )
            }
        }
        device.isMeter -> {
            device.ctChannels.firstOrNull()?.let {
                SensorRow("CT1 puissance", formatPowerW(it.powerW))
            }
            SensorRow(
                "Blocage d'injection",
                when (device.meterCmd?.injectionControl) {
                    true -> "Activé"
                    false -> "Désactivé"
                    null -> "—"
                },
            )
        }
        device.pvStrings.isNotEmpty() -> {
            SensorRow(
                "Production chaînes PV",
                formatPowerAbsW(device.pvStrings.sumOf { it.powerW ?: 0.0 }),
            )
        }
    }
    device.temperatureC?.let { SensorRow("Température", formatTempC(it)) }
    device.wifiRssiDbm?.let { SensorRow("Signal Wi-Fi", "${it.toInt()} dBm") }
}

@Composable
private fun DeviceCard(
    device: Device,
    expert: Boolean,
    evsePriority: Boolean? = null,
) {
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceArt(
                kind = deviceArtKind(device),
                modifier = Modifier
                    .width(128.dp)
                    .height(96.dp),
                socPercent = device.battery?.socPercent
                    ?: device.socAveragePercent,
                online = device.onlineState != 0,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    device.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 2,
                )
                device.typeName?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                if (expert) device.softwareVersion?.let {
                    Text(
                        "Firmware v$it",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (device.onlineState) {
                1 -> StatusChip("En ligne", IsyColors.AccentGreen)
                0 -> StatusChip("Hors ligne", IsyColors.Error)
            }
            when (device.upgradeAvailable) {
                true -> StatusChip("Mise à jour disponible", IsyColors.AccentBlue)
                false -> StatusChip("À jour", IsyColors.AccentGreen)
                null -> Unit
            }
        }
        Spacer(Modifier.height(8.dp))
        if (!expert) {
            // Simple : l'essentiel, fiche courte. Les contrôles
            // usuels restent sous la fiche, inchangés.
            deviceSummaryRows(device)
            Text(
                "Passez en mode Expert (Accueil ou en tête du " +
                    "module) pour le " +
                    "détail technique complet.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        if (expert) {
        var serialRevealed by remember(device.deviceId) {
            mutableStateOf(false)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { serialRevealed = !serialRevealed }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Numéro de série (toucher pour " +
                    (if (serialRevealed) "masquer" else "révéler") + ")",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
                modifier = Modifier.weight(1f),
                maxLines = 2,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                if (serialRevealed) device.serial ?: "—"
                else maskSerial(device.serial),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = IsyColors.TextPrimary,
                maxLines = 1,
            )
        }
        device.softwareVersion?.let { SensorRow("Firmware", it) }
        device.clusterMode?.let { SensorRow("Mode cluster", clusterModeLabel(it)) }
        device.socAveragePercent?.let { SensorRow("État de charge moyen", formatPercent(it)) }
        device.temperatureC?.let { SensorRow("Température", formatTempC(it)) }
        device.wifiRssiDbm?.let { SensorRow("Signal Wi-Fi", "${it.toInt()} dBm") }
        device.wifiName?.let { SensorRow("Réseau Wi-Fi (SSID)", it) }
        device.ipAddress?.let { SensorRow("Adresse IP", it) }
        SensorRow(
            "Canal Wi-Fi",
            device.wifiChannel?.toString()
                ?: "non remonté par le cloud",
        )

        device.pvStrings.forEach { pv ->
            SensorRow("Chaîne ${pv.name}", formatPowerAbsW(pv.powerW))
        }
        device.layoutCtW.entries.sortedBy { it.key }.forEach { (name, watts) ->
            SensorRow("Canal $name", formatPowerW(watts))
        }
        device.ctChannels.forEach { ct ->
            SensorRow(
                "CT${ct.index} puissance",
                formatPowerW(ct.powerW) + when (ct.mode) {
                    0 -> " · consommation"
                    1 -> " · production"
                    else -> ""
                },
            )
            ct.apparentPowerVa?.let {
                SensorRow("CT${ct.index} puissance apparente", "${it.toInt()} VA")
            }
            ct.currentA?.let {
                SensorRow("CT${ct.index} courant", String.format(Locale.FRANCE, "%.1f A", it))
            }
            ct.voltageV?.let {
                SensorRow("CT${ct.index} tension", "${it.toInt()} V")
            }
        }

        device.battery?.let { battery ->
            Spacer(Modifier.height(6.dp))
            Text(
                "Détail batterie",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
            SensorRow("État de charge", formatPercent(battery.socPercent))
            SensorRow("Énergie stockée", formatEnergyKwh(battery.energyKwh))
            SensorRow("Température", formatTempC(battery.temperatureC))
            SensorRow(
                "État",
                when (battery.stateCode) {
                    1000 -> "En veille"
                    1001 -> "En charge"
                    1002 -> "En décharge"
                    else -> "—"
                },
            )
            SensorRow("Charge depuis PV", formatPowerAbsW(battery.chargeFromPvW))
            SensorRow("Charge depuis source externe", formatPowerAbsW(battery.chargeFromExternalW))
            battery.chargeRemainingMin?.let {
                SensorRow("Temps de charge restant", formatMinutes(it))
            }
            SensorRow("Décharge depuis batterie", formatPowerAbsW(battery.dischargeFromBatteryW))
            SensorRow("Décharge depuis PV", formatPowerAbsW(battery.dischargeFromPvW))
            battery.dischargeRemainingMin?.let {
                SensorRow("Temps de décharge restant", formatMinutes(it))
            }
            SensorRow("Besoin énergétique", formatPowerAbsW(battery.consumptionPowerW))
            SensorRow("Puissance batterie", formatPowerW(battery.batteryPowerW))
            SensorRow("Surplus solaire", formatPowerAbsW(battery.solarSurplusW))
            SensorRow("Solaire direct", formatPowerAbsW(battery.directSolarW))
            SensorRow("Puissance prise secours", formatPowerAbsW(battery.offGridPowerW))
            battery.links.forEachIndexed { index, link ->
                SensorRow(
                    "Module ${index + 1} (${maskSerial(link.serial)})",
                    "${formatPercent(link.socPercent)} · ${formatEnergyKwh(link.energyKwh)}" +
                        (link.temperatureC?.let { " · ${formatTempC(it)}" } ?: ""),
                )
            }
        }

        if (device.isEvse) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Borne de recharge",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
            // Caractéristiques complètes (v0.3.79-dev) :
            // tout ce qui est lu, rien d'inventé ; une
            // valeur absente n'est pas mentionnée.
            device.typeName?.let {
                SensorRow("Type", it)
            }
            device.evseChargingPowerW?.let {
                SensorRow(
                    "Puissance en charge",
                    formatPowerAbsW(it),
                )
            }
            device.evseAcPowerW?.let {
                SensorRow(
                    "Arrivée AC",
                    formatPowerAbsW(it),
                )
            }
            device.evseCmd?.started?.let {
                SensorRow(
                    "État",
                    if (it) "Démarrée" else "Arrêtée",
                )
            }
            device.evseCmd?.controlMode?.let {
                SensorRow(
                    "Mode de contrôle",
                    evseModeLabel(it),
                )
            }
            device.evseCmd?.chargePowerW?.let {
                SensorRow(
                    "Puissance de charge réglée",
                    formatPowerAbsW(it.toDouble()),
                )
            }
            device.evseCmd?.minPowerW?.let {
                SensorRow(
                    "Puissance min",
                    formatPowerAbsW(it.toDouble()),
                )
            }
            device.evseCmd?.maxPowerW?.let {
                SensorRow(
                    "Puissance max",
                    formatPowerAbsW(it.toDouble()),
                )
            }
            device.evseCmd?.powerStepW?.let {
                SensorRow(
                    "Pas de réglage",
                    formatPowerAbsW(it.toDouble()),
                )
            }
            device.evseCmd?.hasMeter?.let {
                SensorRow(
                    "Compteur intelligent",
                    if (it) "Détecté" else "Non détecté",
                )
            }
            device.evseCmd?.enableGrid?.let {
                SensorRow(
                    "Démarrage avec le réseau",
                    if (it) "Activé" else "Désactivé",
                )
            }
            device.evseCmd?.enableBattery?.let {
                SensorRow(
                    "Démarrage avec la batterie",
                    if (it) "Activé" else "Désactivé",
                )
            }
            device.evseCmd?.powerDerateW?.let {
                SensorRow(
                    "Délestage",
                    formatPowerAbsW(it.toDouble()),
                )
            }
            evsePriority?.let {
                SensorRow(
                    "Priorité de charge",
                    if (it) "Borne" else "Titan",
                )
            }
        }

        device.meterCmd?.let { meter ->
            Spacer(Modifier.height(6.dp))
            Text(
                "Compteur intelligent",
                style = MaterialTheme.typography.titleMedium,
                color = IsyColors.TextPrimary,
            )
            SensorRow(
                "Blocage d'injection",
                when (meter.injectionControl) {
                    true -> "Activé"
                    false -> "Désactivé"
                    null -> "—"
                },
            )
            meter.feedThresholdW?.let {
                SensorRow("Limite d'injection", formatPowerAbsW(it.toDouble()))
            }
        }
        }
    }
}


@Composable
private fun ComingSoonNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.Warning,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/**
 * Réglage du limiteur de puissance Deye (Expert, local
 * uniquement) : curseur 0..100 %, équivalent en watts si la
 * nominale est lue, confirmation résumée avant un seul envoi.
 */
@Composable
private fun DeyeLimitControl(
    currentPercent: Double?,
    nominalW: Double?,
    sending: Boolean,
    onApply: (Int) -> Unit,
    commandOutcomeSeq: Long = 0L,
    commandOutcomeConfirmed: Boolean? = null,
) {
    var target by remember(currentPercent) {
        mutableStateOf((currentPercent ?: 100.0).toFloat())
    }
    var confirming by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Text(
        "Limiteur de puissance",
        style = MaterialTheme.typography.titleSmall,
        color = IsyColors.TextPrimary,
    )
    Text(
        "Plafonne la production de ce micro-onduleur. " +
            "100 % = aucune limite. Réversible à tout moment.",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = target,
            onValueChange = { target = it },
            valueRange = 0f..100f,
            steps = 99,
            enabled = !sending,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "${target.toInt()} %" + (nominalW?.let {
                " · ${formatPowerAbsW(it * target / 100.0)}"
            } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
    // Animation d'attente (v0.3.79-dev) : halo pulsé du
    // bouton pendant l'envoi et la relecture du registre,
    // éclair si la valeur relue confirme, retour discret
    // sinon. Même langage que Titan et Borne.
    val waitPhase = rememberCommandWaitPhase(
        waiting = sending,
        outcomeSeq = commandOutcomeSeq,
        outcomeConfirmed = commandOutcomeConfirmed,
    )
    GhostButton(
        text = if (sending) {
            "Envoi en cours…"
        } else {
            "Appliquer la limite à ${target.toInt()} %…"
        },
        compact = true,
        onClick = { if (!sending) confirming = true },
        modifier = Modifier
            .fillMaxWidth()
            .commandWaitHalo(
                waitPhase,
                androidx.compose.foundation.shape
                    .RoundedCornerShape(14.dp),
            ),
    )
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Limiter ce micro-onduleur ?") },
            text = {
                Text(
                    "Limite actuelle : " +
                        (currentPercent?.let {
                            "${formatDecimalFr(it, 0)} %"
                        } ?: "non remontée") +
                        ". Nouvelle limite : ${target.toInt()} %" +
                        (nominalW?.let {
                            " (environ " +
                                formatPowerAbsW(
                                    it * target / 100.0,
                                ) + " maximum)"
                        } ?: "") +
                        ". Un seul envoi sur votre réseau local, " +
                        "puis relecture de la valeur appliquée. " +
                        "Vous pourrez revenir à 100 % à tout moment.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onApply(target.toInt())
                }) { Text("Appliquer") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text("Annuler")
                }
            },
        )
    }
}
