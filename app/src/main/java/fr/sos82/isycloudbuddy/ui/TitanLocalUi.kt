package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanCadence
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.TitanTransportMode
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Mode local des Titan (v0.3.7) : relevés directs sur le réseau
 * domestique toutes les ~5 s (SOC, PV par chaîne, températures),
 * sélecteur par Titan Local / Cloud Isypower / Automatique avec
 * repli cloud dehors. Lecture seule : les contrôles restent ceux
 * du cloud, derrière confirmations. Protocole d'après
 * l'intégration de Khirale (MIT).
 */

private fun titanFreshness(
    config: TitanLocalConfig,
    data: TitanLocalData?,
    nowMs: Long,
): String {
    if (config.mode == TitanTransportMode.CLOUD) {
        return "Cloud Isypower (mode local en pause)"
    }
    if (data == null) return "Aucun relevé local pour le moment."
    val ageSec = ((nowMs - data.fetchedAtMs) / 1000).coerceAtLeast(0)
    val stale = nowMs - data.fetchedAtMs > TitanCadence.staleAfterMs()
    return buildString {
        append(data.transportUsed ?: "Local")
        append(" · relevé il y a ")
        append(if (ageSec < 60) "$ageSec s" else "${ageSec / 60} min")
        if (stale && data.error == null) append(" · figé ?")
        data.error?.let { append(" · échec : $it") }
    }
}

/** Section Batteries : état par Titan + ajout/configuration. */
@Composable
fun TitanLocalSection(
    vm: MainViewModel,
    station: Station,
    standalone: Boolean = false,
    expert: Boolean = false,
) {
    val state by vm.state.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val batteries = station.devices.filter { it.isBattery }
    if (state.demo) return
    if (batteries.isEmpty() && !standalone) return

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.BatteryChargingFull,
            "Titan en mode local",
            IsyColors.AccentGreen,
        )
        if (expert) Text(
            if (standalone) {
                "Relevés directs de chaque Titan sur votre Wi-Fi " +
                    "toutes les ~5 s (SOC, panneaux par chaîne, " +
                    "températures). Sans compte Isypower, pas de " +
                    "repli cloud dehors : les valeurs sont " +
                    "signalées injoignables. Lecture seule. " +
                    "Adresse IP de la Titan : dans l'app Isypower, " +
                    "icône Wi-Fi de l'appareil ; réservez-la dans " +
                    "votre box si possible."
            } else {
                "Relevés directs de chaque Titan sur votre Wi-Fi " +
                    "toutes les ~5 s (SOC, panneaux par chaîne, " +
                    "températures), au lieu du rythme cloud. Dehors " +
                    "(5G), repli automatique sur le cloud Isypower. " +
                    "Lecture seule : les contrôles restent ceux du " +
                    "cloud. Adresse IP de la Titan : dans l'app " +
                    "Isypower, icône Wi-Fi de l'appareil ; réservez-la " +
                    "dans votre box si possible."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        batteries.forEach { battery ->
            val config = state.titanConfigs
                .firstOrNull { it.deviceId == battery.deviceId }
            val data = state.titanData
                .firstOrNull { it.deviceId == battery.deviceId }
            SensorRow(
                battery.name,
                when {
                    config == null -> "Cloud Isypower"
                    // Simple (v0.3.76-dev) : une ligne par
                    // Titan, détail et réglages en Expert.
                    !expert && data != null && data.error == null ->
                        config.mode.label + " · SOC " +
                            formatPercent(data.socPercent) +
                            " · PV " + formatPowerAbsW(data.pvTotalW)
                    !expert && data?.error != null ->
                        config.mode.label + " · lecture en échec"
                    !expert -> config.mode.label
                    else -> config.mode.label + " · " +
                        titanFreshness(config, data, state.nowMs)
                },
            )
            if (expert && config != null && data != null &&
                data.error == null
            ) {
                SensorRow(
                    "  SOC local · PV local",
                    "${formatPercent(data.socPercent)} · " +
                        formatPowerAbsW(data.pvTotalW) +
                        (data.temperatureC?.let {
                            " · ${formatTempC(it)}"
                        } ?: ""),
                )
                // Santé locale : cycles (v0.3.28, Khirale) et
                // SOH (v0.3.45-dev, doc Indevolt), cluster,
                // compteur : chaque ligne seulement si la
                // valeur est remontée.
                fr.sos82.isycloudbuddy.domain.TitanLocalLabels
                    .healthRows(data).forEach { (label, value) ->
                        SensorRow("  $label", value)
                    }
                fr.sos82.isycloudbuddy.domain.TitanLocalLabels
                    .clusterLabel(data.clusterState)?.let { cluster ->
                        SensorRow("  Cluster", cluster)
                    }
                fr.sos82.isycloudbuddy.domain.TitanLocalLabels
                    .meterLabel(
                        data,
                        data.meterPowerW?.let {
                            formatPowerAbsW(it)
                        },
                    )?.let { meter ->
                        SensorRow("  Compteur Titan", meter)
                    }
                // Micro prise backup (v0.3.52-dev) :
                // seulement si détecté, hors total PV.
                fr.sos82.isycloudbuddy.domain.TitanBackup
                    .rows(
                        data, expert = true,
                        powerText = { formatPowerAbsW(it) },
                        energyText = {
                            formatEnergyKwh(it / 1000.0)
                        },
                    ).forEach { (label, value) ->
                        SensorRow("  $label", value)
                    }
            }
            // Alarme Titan (registre 8100) : seulement si non nulle,
            // aucune mention quand tout va bien.
            val alarmText = if (data != null && data.error == null) {
                fr.sos82.isycloudbuddy.domain.TitanAlarm
                    .displayText(data.alarmCode)
            } else {
                null
            }
            if (alarmText != null) {
                Text(
                    alarmText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.Error,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            if (expert && config != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    TitanTransportMode.entries
                        .filter { !standalone || it != TitanTransportMode.CLOUD }
                        .forEach { mode ->
                        FilterChip(
                            selected = config.mode == mode,
                            onClick = {
                                vm.updateTitanLocal(
                                    config.copy(mode = mode),
                                )
                            },
                            label = {
                                ButtonLabel(mode.label, compact = true)
                            },
                            colors = FilterChipDefaults
                                .filterChipColors(
                                    selectedContainerColor =
                                        IsyColors.Accent,
                                    selectedLabelColor =
                                        IsyColors.Background,
                                ),
                        )
                    }
                }
                // Micro prise backup : opt-in explicite par
                // Titan, désactivé par défaut. Détection
                // proposée ici seulement ; tant que désactivé,
                // rien n'est affiché ni compté ailleurs.
                Row(
                    verticalAlignment =
                        androidx.compose.ui.Alignment
                            .CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Micro-onduleur prise backup",
                            style = MaterialTheme.typography
                                .bodyMedium,
                            color = IsyColors.TextPrimary,
                        )
                        Text(
                            when {
                                config.backupMicroEnabled ->
                                    "Activé : affiché hors " +
                                        "total PV."
                                data != null &&
                                    data.error == null &&
                                    data.backupMicroPresent ->
                                    "Détecté en local. " +
                                        "Activez-le seulement " +
                                        "s'il n'est pas déjà " +
                                        "remonté par son " +
                                        "connecteur, sinon " +
                                        "doublon."
                                else ->
                                    "Désactivé. À activer " +
                                        "seulement si un " +
                                        "micro-onduleur produit " +
                                        "sur la prise backup " +
                                        "et n'est pas déjà " +
                                        "remonté ailleurs."
                            },
                            style = MaterialTheme.typography
                                .bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = config.backupMicroEnabled,
                        onCheckedChange = { checked ->
                            vm.updateTitanLocal(
                                config.copy(
                                    backupMicroEnabled = checked,
                                ),
                            )
                        },
                        colors = sosSwitchColors(),
                    )
                }
                DeleteSourceSection(
                    label = battery.name,
                    kindLabel = "Titan en mode local",
                    onDelete = {
                        vm.deleteTitanLocal(battery.deviceId)
                    },
                    buttonText =
                        "Retirer le mode local de ${battery.name}",
                    title = "Retirer le mode local de " +
                        "${battery.name} ?",
                    summary = "La configuration locale de " +
                        "« ${battery.name} » sera retirée de " +
                        "l'application. Rien ne sera modifié " +
                        "sur la batterie ; la lecture repassera " +
                        "par le cloud si un compte est connecté.",
                    confirmText = "Retirer",
                )
            }
        }
        state.titanMessage?.let { message ->
            Spacer(Modifier.height(6.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (adding) {
            TitanLocalForm(
                vm = vm,
                station = station,
                standalone = standalone,
                onDone = { adding = false },
            )
        } else {
            AccentButton(
                text = "Configurer le mode local d'une Titan",
                compact = true,
                onClick = { adding = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Formulaire : Titan concernée, adresse locale, voie, test. */
@Composable
fun TitanLocalForm(
    vm: MainViewModel,
    station: Station,
    onDone: () -> Unit,
    standalone: Boolean = false,
    initialHost: String? = null,
    initialPort: Int? = null,
) {
    val state by vm.state.collectAsState()
    val batteries = station.devices.filter { it.isBattery }
    // Sans compte, la Titan n'a pas d'identifiant cloud : nom libre
    // et identifiant local négatif stable pour cette configuration.
    var standaloneName by remember { mutableStateOf("") }
    val standaloneId = remember {
        -System.currentTimeMillis().coerceAtLeast(1L)
    }
    var deviceId by remember {
        mutableStateOf(
            batteries.firstOrNull()?.deviceId
                ?: if (standalone) standaloneId else 0L,
        )
    }
    val existing = state.titanConfigs
        .firstOrNull { it.deviceId == deviceId }
    var host by remember(deviceId, initialHost) {
        mutableStateOf(initialHost ?: existing?.host ?: "")
    }
    var port by remember(deviceId, initialPort) {
        mutableStateOf((initialPort ?: existing?.port ?: 8080).toString())
    }
    var mode by remember(deviceId) {
        mutableStateOf(existing?.mode ?: TitanTransportMode.AUTO)
    }
    val battery = batteries.firstOrNull { it.deviceId == deviceId }

    fun config(): TitanLocalConfig = TitanLocalConfig(
        deviceId = deviceId,
        label = if (standalone && battery == null) {
            standaloneName.trim().ifEmpty { "Titan" }
        } else {
            battery?.name ?: "Titan"
        },
        host = host.trim(),
        port = port.toIntOrNull() ?: 8080,
        mode = mode,
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (standalone && batteries.isEmpty()) {
            OutlinedTextField(
                value = standaloneName,
                onValueChange = { standaloneName = it },
                label = { Text("Nom de la batterie (ex. Titan garage)", maxLines = 1) },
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
        } else {
            Text(
                "Titan concernée",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            batteries.forEach { item ->
                FilterChip(
                    selected = deviceId == item.deviceId,
                    onClick = { deviceId = item.deviceId },
                    label = { ButtonLabel(item.name, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                )
            }
        }
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("Adresse locale (IP ou nom .local)", maxLines = 1) },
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
        OutlinedTextField(
            value = port,
            onValueChange = { port = it.filter { c -> c.isDigit() } },
            label = { Text("Port (8080 par défaut)", maxLines = 1) },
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
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TitanTransportMode.entries
                .filter { !standalone || it != TitanTransportMode.CLOUD }
                .forEach { item ->
                FilterChip(
                    selected = mode == item,
                    onClick = { mode = item },
                    label = { ButtonLabel(item.label, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                )
            }
        }
        Text(
            when (mode) {
                TitanTransportMode.AUTO ->
                    "Automatique : local à la maison (~5 s), " +
                        "repli cloud Isypower dehors, voie affichée."
                TitanTransportMode.LOCAL ->
                    "Local : relevés directs à la maison ; dehors, " +
                        "repli cloud signalé plutôt qu'une valeur figée."
                TitanTransportMode.CLOUD ->
                    "Cloud Isypower : mode local en pause, " +
                        "comportement historique."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        DiscoverySection(
            configuredHosts = state.configuredLocalHosts(),
            filterKinds = setOf(DetectedKind.TITAN),
            onPick = { device ->
                host = device.ip
                port = device.port.toString()
                vm.testTitanLocal(config())
            },
        )
        androidx.compose.runtime.LaunchedEffect(initialHost) {
            if (initialHost != null) {
                vm.testTitanLocal(config())
            }
        }
        state.titanMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
        GhostButton(
            text = "Tester / détecter",
            compact = true,
            enabled = !state.titanBusy && host.isNotBlank(),
            onClick = { vm.testTitanLocal(config()) },
            modifier = Modifier.fillMaxWidth(),
        )
        AccentButton(
            text = "Enregistrer le mode local",
            compact = true,
            enabled = !state.titanBusy && host.isNotBlank(),
            onClick = {
                vm.saveTitanLocal(config())
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        GhostButton(
            text = "Annuler",
            compact = true,
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.width(0.dp))
    }
}
