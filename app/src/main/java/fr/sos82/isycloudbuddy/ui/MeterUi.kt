package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.MeterCadence
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.util.Locale

/**
 * Compteurs réseau (v0.3.6) : Shelly Smart Meter (local/cloud/
 * automatique) et Solarman MR1-D5-W (local), sélecteur du compteur
 * qui fait foi pour l'affichage réseau. Vouvoiement, secrets
 * chiffrés dans l'app uniquement.
 */

@Composable
private fun meterFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = IsyColors.Accent,
    unfocusedBorderColor = IsyColors.Border,
    focusedLabelColor = IsyColors.Accent,
    unfocusedLabelColor = IsyColors.TextSecondary,
    focusedTextColor = IsyColors.TextPrimary,
    unfocusedTextColor = IsyColors.TextPrimary,
    cursorColor = IsyColors.Accent,
)

@Composable
private fun MeterTextField(
    label: String,
    value: String,
    password: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        visualTransformation = if (password) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) {
                KeyboardType.Password
            } else {
                KeyboardType.Text
            },
        ),
        modifier = Modifier.fillMaxWidth(),
        colors = meterFieldColors(),
    )
}

private fun freshnessText(
    config: MeterSourceConfig,
    data: MeterData?,
    nowMs: Long,
): String {
    if (data == null) return "Aucun relevé pour le moment."
    val ageSec = ((nowMs - data.fetchedAtMs) / 1000).coerceAtLeast(0)
    val stale = nowMs - data.fetchedAtMs > MeterCadence.staleAfterMs(config)
    return buildString {
        append(data.transportUsed ?: "Local")
        append(" · relevé il y a ")
        append(if (ageSec < 60) "$ageSec s" else "${ageSec / 60} min")
        if (stale && data.error == null) append(" · figé ?")
        data.error?.let { append(" · échec : $it") }
    }
}


/** Sélecteur pince réseau Shelly (v0.3.16) + explication montage. */
@Composable
internal fun ShellyClampSelector(
    selected: ShellyGridClamp,
    triphase: Boolean?,
    onSelect: (ShellyGridClamp) -> Unit,
) {
    Text(
        "Pince réseau",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    Spacer(Modifier.height(4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ShellyGridClamp.entries.forEach { clamp ->
            FilterChip(
                selected = selected == clamp,
                onClick = { onSelect(clamp) },
                label = {
                    ButtonLabel(
                        when {
                            triphase != null -> clamp.label(triphase)
                            clamp == ShellyGridClamp.TOTAL ->
                                "Total des 3 phases / canaux"
                            else -> "Pince ${clamp.index + 1} seule " +
                                "(phase " +
                                listOf("A", "B", "C")[clamp.index] +
                                " / canal ${clamp.index + 1})"
                        },
                        compact = true,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                ),
            )
        }
    }
    Text(
        "Total : les 3 pinces sont sur les 3 phases de l'arrivée. " +
            "Pince seule : arrivée monophasée sur cette pince, les " +
            "autres mesurent des lignes d'appareils en aval — elles " +
            "deviennent des lignes mesurées hors bilan, sans double " +
            "comptage.",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

@Composable
private fun LineRenameRow(
    config: MeterSourceConfig,
    clampIndex: Int,
    defaultName: String,
    onRename: (MeterSourceConfig) -> Unit,
) {
    var name by remember(config.sourceId, clampIndex) {
        mutableStateOf(config.lineNames[clampIndex.toString()] ?: "")
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nom de la ligne ($defaultName)", maxLines = 1) },
            singleLine = true,
            modifier = Modifier.weight(1f),
            colors = meterFieldColors(),
        )
        GhostButton(
            text = "Renommer",
            compact = true,
            onClick = {
                val names = config.lineNames.toMutableMap()
                if (name.isBlank()) {
                    names.remove(clampIndex.toString())
                } else {
                    names[clampIndex.toString()] = name.trim()
                }
                onRename(config.copy(lineNames = names))
            },
        )
    }
}

/** Section Réglages : sélecteur + compteurs + ajout. */
@Composable
fun MeterSourcesSection(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    var addingKind by remember { mutableStateOf<MeterSourceKind?>(null) }

    Spacer(Modifier.height(16.dp))
    Text(
        "Compteur réseau qui fait foi",
        style = MaterialTheme.typography.titleSmall,
        color = IsyColors.TextPrimary,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        if (state.standalone) {
            "Sans compte Isypower, le premier compteur connecté " +
                "fait foi pour l'affichage réseau (Hero, équation " +
                "maison, bilan, widget). Un compteur injoignable " +
                "est signalé, sans valeur inventée ni repli cloud."
        } else {
            "Choisissez la source de l'affichage réseau (Hero, " +
                "équation maison, bilan import/export, widget). " +
                "Défaut : compteur Isypower. Un compteur choisi mais " +
                "injoignable repasse en repli Isypower, signalé à " +
                "l'écran, sans valeur inventée."
        },
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    Spacer(Modifier.height(6.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GridMeterChoice.entries.forEach { choice ->
            val available = (choice == GridMeterChoice.ISYPOWER &&
                !state.standalone) ||
                state.meterSources.any { it.enabled && it.choice == choice }
            FilterChip(
                selected = state.gridMeterChoice == choice,
                onClick = { vm.setGridMeterChoice(choice) },
                label = {
                    ButtonLabel(
                        choice.label + when {
                            available -> ""
                            choice == GridMeterChoice.ISYPOWER &&
                                state.standalone -> " (sans compte)"
                            else -> " (à ajouter)"
                        },
                        compact = true,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                ),
            )
        }
    }
    Text(
        state.gridMeterChoice.help,
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )

    // Smart Meter Isypower mono/tri (v0.3.48) : seulement si
    // un compteur Isypower existe dans l'installation.
    val hasIsyMeter = state.snapshot?.stations
        ?.any { st -> st.devices.any { it.isMeter } } == true
    if (hasIsyMeter) {
        Spacer(Modifier.height(16.dp))
        Text(
            "Smart Meter Isypower : mono ou triphasé",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "En monophasé, la sonde A est sur la phase Linky " +
                "(comptage réseau) et les sondes B/C remontent " +
                "des puissances de production. En triphasé, " +
                "les trois sondes sont les phases L1/L2/L3. " +
                "Non réglé : comportement actuel inchangé.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fr.sos82.isycloudbuddy.domain.IsyMeterWiring.entries
                .forEach { wiring ->
                    FilterChip(
                        selected = state.smartMeter.wiring == wiring,
                        onClick = {
                            vm.setSmartMeterSettings(
                                state.smartMeter.copy(
                                    wiring = wiring,
                                ),
                            )
                        },
                        label = {
                            ButtonLabel(wiring.label, compact = true)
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
        if (state.smartMeter.wiring ==
            fr.sos82.isycloudbuddy.domain.IsyMeterWiring.MONO
        ) {
            listOf("B" to 1, "C" to 2).forEach { (probe, idx) ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "Sonde $probe",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    fr.sos82.isycloudbuddy.domain.ProbeRole.entries
                        .forEach { role ->
                            FilterChip(
                                selected = state.smartMeter
                                    .roleOf(idx) == role,
                                onClick = {
                                    vm.setSmartMeterSettings(
                                        if (idx == 1) {
                                            state.smartMeter.copy(
                                                roleB = role,
                                            )
                                        } else {
                                            state.smartMeter.copy(
                                                roleC = role,
                                            )
                                        },
                                    )
                                },
                                label = {
                                    ButtonLabel(
                                        "Sonde $probe : " +
                                            role.label,
                                        compact = true,
                                    )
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
            }
            Text(
                "La production des sondes B/C s'affiche en " +
                    "séries nommées dans Puissances du jour, " +
                    "hors total PV : aucun double comptage " +
                    "avec vos autres sources de production.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }

    state.meterSources.forEach { config ->
        Spacer(Modifier.height(12.dp))
        MeterSourceRow(vm, config)
    }
    state.meterMessage?.let { message ->
        Spacer(Modifier.height(10.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.Accent,
        )
    }
    Spacer(Modifier.height(12.dp))
    if (addingKind == null) {
        GhostButton(
            text = "Ajouter un compteur Shelly",
            compact = true,
            onClick = { addingKind = MeterSourceKind.SHELLY },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Ajouter un compteur Solarman MR1",
            compact = true,
            onClick = { addingKind = MeterSourceKind.SOLARMAN_MR1 },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        MeterSourceForm(vm, addingKind!!, onDone = { addingKind = null })
    }
}

@Composable
internal fun MeterSourceRow(vm: MainViewModel, config: MeterSourceConfig) {
    val state by vm.state.collectAsState()
    val data = state.meterData.firstOrNull { it.sourceId == config.sourceId }
    val expert = state.settings.expertMode
    Column {
        SensorRow(config.label, config.kind.label)
        data?.let {
            SensorRow(
                "Réseau" + when {
                    (it.gridPowerW ?: 0.0) > 5 -> " · import"
                    (it.gridPowerW ?: 0.0) < -5 -> " · export"
                    else -> ""
                },
                formatPowerAbsW(it.gridPowerW),
            )
            SensorRow("Import du jour", formatEnergyKwh(it.importDayKwh))
            SensorRow("Export du jour", formatEnergyKwh(it.exportDayKwh))
            SensorRow(
                "Origine du jour",
                when {
                    it.dayFromDevice ->
                        "lu dans l'historique de l'appareil"
                    it.dayPartial -> "calculé (delta d'index, partiel)"
                    else -> "calculé (delta d'index)"
                },
            )
            if (expert) {
                SensorRow("Index import", formatEnergyKwh(it.importTotalKwh))
                SensorRow("Index export", formatEnergyKwh(it.exportTotalKwh))
                // Diagnostic ciblé compteur (v0.3.17) : profil,
                // voie, champ export total et jour, clés
                // d'historique, couverture. Sans numéro de série.
                it.transportUsed?.let { voie ->
                    SensorRow("Voie lue", voie)
                }
                it.diagnostic?.let { diagnostic ->
                    Text(
                        "Diagnostic compteur : $diagnostic. " +
                            "L'index total part de la mise en " +
                            "service (ou de la dernière remise à " +
                            "zéro) de ce compteur : il n'est pas " +
                            "comparable à celui d'un compteur " +
                            "installé à une autre date, seul le " +
                            "jour se compare.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                it.phases.forEach { phase ->
                    SensorRow(
                        phase.name,
                        formatPowerAbsW(phase.powerW) +
                            (phase.voltageV?.let { v ->
                                " · ${v.toInt()} V"
                            } ?: "") +
                            (phase.currentA?.let { a ->
                                " · " + String.format(
                                    Locale.FRANCE, "%.1f A", a,
                                )
                            } ?: "") +
                            (phase.powerFactor?.let { pf ->
                                " · FP " + String.format(
                                    Locale.FRANCE, "%.2f", pf,
                                )
                            } ?: ""),
                    )
                }
                it.frequencyHz?.let { hz ->
                    SensorRow(
                        "Fréquence",
                        String.format(Locale.FRANCE, "%.1f Hz", hz),
                    )
                }
                it.model?.let { model -> SensorRow("Modèle", model) }
                it.firmware?.let { fw -> SensorRow("Firmware", fw) }
                it.serial?.let { serial ->
                    SensorRow(
                        "Série",
                        "…" + serial.takeLast(4),
                    )
                }
                // Comparaison avec le compteur Isypower.
                val live = state.station?.live
                val isy = live?.gridPowerIsypowerW
                if (isy != null && it.gridPowerW != null &&
                    state.gridMeterChoice == config.choice
                ) {
                    SensorRow(
                        "Compteur Isypower (comparaison)",
                        formatPowerAbsW(isy) + " · écart " +
                            formatPowerAbsW(it.gridPowerW - isy),
                    )
                }
            }
            if (config.kind == MeterSourceKind.SHELLY &&
                config.gridClamp != ShellyGridClamp.TOTAL
            ) {
                SensorRow(
                    "Pince réseau",
                    config.gridClamp.label(it.triphase),
                )
                if (!it.gridClampApplied) {
                    Text(
                        "La voie lue n'expose pas cette pince seule : " +
                            "le total des pinces est affiché tel quel. " +
                            "Le choix est effectif en lecture locale.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Warning,
                    )
                }
            }
            if (it.lineMeters.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Lignes mesurées (hors bilan, déjà comptées " +
                        "dans l'arrivée)",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                it.lineMeters.forEach { line ->
                    SensorRow(
                        line.name,
                        formatPowerAbsW(line.powerW) +
                            " · jour " +
                            formatEnergyKwh(line.importDayKwh) +
                            " · total " +
                            formatEnergyKwh(line.importTotalKwh),
                    )
                }
            }
            Text(
                freshnessText(config, it, state.nowMs),
                style = MaterialTheme.typography.bodySmall,
                color = if (it.error != null) {
                    IsyColors.Warning
                } else {
                    IsyColors.TextSecondary
                },
            )
        } ?: Text(
            "Aucun relevé pour le moment.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        if (config.kind == MeterSourceKind.SHELLY) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Voie de lecture",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PvTransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.transportMode == mode,
                        onClick = {
                            vm.updateMeterSource(
                                config.copy(transportMode = mode),
                            )
                        },
                        label = { ButtonLabel(mode.label, compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
            Text(
                config.transportMode.help,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else {
            Text(
                "Voie de lecture : Local uniquement (API HTTP du " +
                    "logger, aucun cloud pour ce compteur).",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        // Réglage Expert uniquement (v0.3.16) : en Simple, pas de
        // sélecteur ni de renommage, choix conservé et appliqué,
        // lignes mesurées affichées ci-dessus.
        if (config.kind == MeterSourceKind.SHELLY && expert) {
            Spacer(Modifier.height(6.dp))
            ShellyClampSelector(
                selected = config.gridClamp,
                triphase = data?.triphase,
                onSelect = {
                    vm.updateMeterSource(config.copy(gridClamp = it))
                },
            )
            if (config.gridClamp != ShellyGridClamp.TOTAL) {
                Spacer(Modifier.height(6.dp))
                (0..2).filter { it != config.gridClamp.index }
                    .forEach { idx ->
                        LineRenameRow(
                            config = config,
                            clampIndex = idx,
                            defaultName = if (data?.triphase == true) {
                                "Phase " + listOf("A", "B", "C")[idx]
                            } else {
                                "Pince ${idx + 1}"
                            },
                            onRename = { vm.updateMeterSource(it) },
                        )
                        Spacer(Modifier.height(6.dp))
                    }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Pince inversée (inverser le signe)",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = config.invertSign,
                onCheckedChange = {
                    vm.updateMeterSource(config.copy(invertSign = it))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Actif",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Switch(
                checked = config.enabled,
                onCheckedChange = {
                    vm.updateMeterSource(config.copy(enabled = it))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
            Spacer(Modifier.weight(1f))
            GhostButton(
                text = "Supprimer",
                compact = true,
                onClick = { vm.deleteMeterSource(config.sourceId) },
            )
        }
    }
}

@Composable
internal fun MeterSourceForm(
    vm: MainViewModel,
    kind: MeterSourceKind,
    onDone: () -> Unit,
    initialHost: String? = null,
    initialPort: Int? = null,
) {
    val state by vm.state.collectAsState()
    var label by remember(kind) {
        mutableStateOf(
            if (kind == MeterSourceKind.SHELLY) {
                "Compteur Shelly"
            } else {
                "Compteur Solarman MR1"
            },
        )
    }
    var host by remember(kind, initialHost) {
        mutableStateOf(initialHost ?: "")
    }
    var port by remember(kind, initialPort) {
        mutableStateOf(
            initialPort?.toString()
                ?: if (kind == MeterSourceKind.SHELLY) "80" else "8080",
        )
    }
    var password by remember(kind) { mutableStateOf("") }
    var transport by remember(kind) {
        mutableStateOf(PvTransportMode.AUTO)
    }
    var cloudServer by remember(kind) { mutableStateOf("") }
    var cloudDeviceId by remember(kind) { mutableStateOf("") }
    var authKey by remember(kind) { mutableStateOf("") }
    var invertSign by remember(kind) { mutableStateOf(false) }
    var gridClamp by remember(kind) {
        mutableStateOf(ShellyGridClamp.TOTAL)
    }
    var makeAuthority by remember(kind) { mutableStateOf(true) }

    fun config(): MeterSourceConfig = MeterSourceConfig(
        sourceId = "meter-" + kind.name.lowercase() + "-" +
            (host.ifBlank { cloudDeviceId }.lowercase()
                .replace(Regex("[^a-z0-9]"), "-")),
        kind = kind,
        label = label.ifBlank { kind.label },
        host = host.trim().ifBlank { null },
        port = port.toIntOrNull() ?: if (kind == MeterSourceKind.SHELLY) 80 else 8080,
        transportMode = if (kind == MeterSourceKind.SHELLY) {
            transport
        } else {
            PvTransportMode.LOCAL
        },
        invertSign = invertSign,
        gridClamp = if (kind == MeterSourceKind.SHELLY) {
            gridClamp
        } else {
            ShellyGridClamp.TOTAL
        },
        cloudServer = cloudServer.trim().ifBlank { null },
        cloudDeviceId = cloudDeviceId.trim().ifBlank { null },
    )

    fun secrets(): Map<String, String> = buildMap {
        if (password.isNotBlank()) put("password", password)
        if (authKey.isNotBlank()) put("authKey", authKey.trim())
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            kind.label,
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Text(
            kind.help + " Lecture seule, identifiants chiffrés " +
                "dans l'app uniquement.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        MeterTextField("Nom affiché", label) { label = it }
        if (kind == MeterSourceKind.SHELLY) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PvTransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = transport == mode,
                        onClick = { transport = mode },
                        label = { ButtonLabel(mode.label, compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
            Text(
                transport.help,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        if (kind == MeterSourceKind.SOLARMAN_MR1 ||
            transport != PvTransportMode.CLOUD
        ) {
            MeterTextField(
                "Adresse locale (IP ou nom .local)", host,
            ) { host = it }
            MeterTextField("Port", port) {
                port = it.filter { c -> c.isDigit() }
            }
        }
        if (kind == MeterSourceKind.SOLARMAN_MR1 ||
            transport != PvTransportMode.CLOUD
        ) {
            DiscoverySection(
                configuredHosts = state.configuredLocalHosts(),
                filterKinds = if (kind == MeterSourceKind.SHELLY) {
                    setOf(DetectedKind.SHELLY)
                } else {
                    setOf(DetectedKind.MR1)
                },
                onPick = { device ->
                    host = device.ip
                    port = device.port.toString()
                    vm.testMeterSource(config(), secrets())
                },
            )
        }
        androidx.compose.runtime.LaunchedEffect(initialHost) {
            if (initialHost != null) {
                vm.testMeterSource(config(), secrets())
            }
        }
        if (kind == MeterSourceKind.SHELLY &&
            transport != PvTransportMode.CLOUD
        ) {
            MeterTextField(
                "Mot de passe Shelly (si défini, utilisateur admin)",
                password, password = true,
            ) { password = it }
        }
        if (kind == MeterSourceKind.SHELLY &&
            transport != PvTransportMode.LOCAL
        ) {
            Text(
                "Cloud Shelly : serveur et clé d'autorisation " +
                    "dans l'app Shelly (Réglages → Clé " +
                    "d'autorisation cloud), identifiant " +
                    "d'appareil dans ses informations.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            MeterTextField(
                "Serveur Shelly Cloud (ex. shelly-12-eu.shelly.cloud)",
                cloudServer,
            ) { cloudServer = it }
            MeterTextField("Identifiant d'appareil", cloudDeviceId) {
                cloudDeviceId = it
            }
            MeterTextField(
                "Clé d'autorisation cloud", authKey, password = true,
            ) { authKey = it }
        }
        if (kind == MeterSourceKind.SOLARMAN_MR1) {
            Text(
                "Prérequis : API locale activée dans l'app " +
                    "Solarman/IzyPower (Appareil → MR1 → " +
                    "Paramètres → API locale → HTTP), téléphone " +
                    "sur le même Wi-Fi. Réservez son adresse IP " +
                    "dans votre box si possible.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        if (kind == MeterSourceKind.SHELLY &&
            state.settings.expertMode
        ) {
            ShellyClampSelector(
                selected = gridClamp,
                triphase = null,
                onSelect = { gridClamp = it },
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Pince inversée (inverser le signe)",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = invertSign,
                onCheckedChange = { invertSign = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "En faire le compteur qui fait foi",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = makeAuthority,
                onCheckedChange = { makeAuthority = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
        }
        state.meterMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
        GhostButton(
            text = "Tester / détecter",
            compact = true,
            enabled = !state.meterBusy,
            onClick = { vm.testMeterSource(config(), secrets()) },
            modifier = Modifier.fillMaxWidth(),
        )
        AccentButton(
            text = "Enregistrer le compteur",
            compact = true,
            enabled = !state.meterBusy,
            onClick = {
                vm.saveMeterSource(config(), secrets(), makeAuthority)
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
    }
}
