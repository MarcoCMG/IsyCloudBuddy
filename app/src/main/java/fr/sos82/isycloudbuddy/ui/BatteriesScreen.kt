package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.groundPvW
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Module Batteries (refonte v0.3.23, Planification v0.3.27) :
 * trois sous-onglets. « Vue » = métriques uniquement, aucun
 * contrôle actionnable, pour qu'un doigt qui défile ne déclenche
 * jamais une commande. « Commandes » = uniquement les contrôles
 * manuels, confirmations inchangées. « Planification » = règles
 * locales de modes (voir PlannerUi.kt).
 * Simple : la Vue tient sur un écran ou presque ; Expert : détail
 * complet par Titan en section repliable fermée par défaut.
 * La configuration Titan local vit dans Appareils, plus ici.
 */
@Composable
fun BatteriesScreen(
    vm: MainViewModel,
    station: Station,
    busy: Boolean,
    refreshing: Boolean = false,
    demo: Boolean,
    standalone: Boolean = false,
    expert: Boolean = false,
    tariff: fr.sos82.isycloudbuddy.domain.TariffSettings =
        fr.sos82.isycloudbuddy.domain.TariffSettings(),
    onControl: (
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (Snapshot) -> Snapshot,
    ) -> Unit,
) {
    val host = rememberControlHost(onControl)
    val batteries = station.devices.filter { it.isBattery }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                top = 10.dp + barInsets.top,
            ),
    ) {
        SegmentedTabs(
            labels = listOf("Vue", "Commandes", "Planification"),
            selected = tab,
            onSelect = { tab = it },
        )
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 10.dp + barInsets.bottom),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tab == 0) {
                BatteriesVue(
                    station = station,
                    batteries = batteries,
                    standalone = standalone,
                    expert = expert,
                    titanData = vm.state.value.titanData,
                )
            } else if (tab == 1) {
                BatteriesCommandes(
                    station = station,
                    batteries = batteries,
                    busy = busy,
                    refreshing = refreshing,
                    demo = demo,
                    standalone = standalone,
                    expert = expert,
                    request = host.request,
                    titanConfigs = vm.state.value.titanConfigs,
                    titanData = vm.state.value.titanData,
                    ledPendingTargets =
                        vm.state.value.ledPendingTargets,
                    ledLastCommanded =
                        vm.state.value.ledLastCommanded,
                    ledDiagnostics =
                        vm.state.value.ledDiagnostics,
                    commandOutcomeSeq =
                        vm.state.value.commandOutcomeSeq,
                    commandOutcomeConfirmed =
                        vm.state.value
                            .commandOutcomeConfirmed,
                    onLedToggle = {
                        label, deviceId, target, serial, route ->
                        vm.performLedControl(
                            label, deviceId, target,
                            serial, route,
                        )
                    },
                )
            } else {
                BatteriesPlanification(
                    vm = vm,
                    batteries = batteries,
                    demo = demo,
                    standalone = standalone,
                    expert = expert,
                    tariff = tariff,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
    host.Dialog()
}

/** Sous-onglet Vue : lecture seule, aucun contrôle. */
@Composable
private fun BatteriesVue(
    station: Station,
    batteries: List<Device>,
    standalone: Boolean,
    expert: Boolean,
    titanData: List<fr.sos82.isycloudbuddy.domain.TitanLocalData> =
        emptyList(),
) {
    val live = station.live
    val day = station.energy(Period.DAY)

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.BatteryChargingFull,
            if (standalone) "Batteries (mode local)"
            else "Batterie de la centrale",
            IsyColors.AccentGreen,
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatPercent(live.batterySocPercent),
                    "État de charge",
                    IsyColors.AccentGreen,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                BigMetric(
                    formatPowerAbsW(
                        EnergyMath.batteryDisplay(live).powerW,
                    ),
                    EnergyMath.batteryLabel(live)
                        .substringAfter("· ").trim()
                        .replaceFirstChar { it.uppercase() },
                    IsyColors.TextPrimary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Gauge(
            fraction = ((live.batterySocPercent ?: 0.0) / 100.0)
                .toFloat(),
            color = IsyColors.AccentGreen,
        )
        Spacer(Modifier.height(6.dp))
        SensorRow("PV panneaux Titan", formatPowerAbsW(live.dcPvPowerW))
        if (expert) {
            // Détail par Titan, somme recoupable à la main.
            val titanPv = batteries.mapNotNull { device ->
                device.groundPvW?.let {
                    "${device.name} (${device.placementDisplay})" to it
                }
            }
            titanPv.forEach { (name, watts) ->
                SensorRow("  $name", formatPowerAbsW(watts))
            }
            if (titanPv.size > 1) {
                Text(
                    titanPv.joinToString(" + ") {
                        "${it.first} ${formatPowerAbsW(it.second)}"
                    } + " = PV Titan " +
                        "${formatPowerAbsW(live.dcPvPowerW)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        // Libellé au-dessus de la valeur : en demi-carte, une ligne
        // libellé/valeur se chevaucherait à 360 dp (rendu de
        // contrôle v0.3.23).
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Charge du jour",
                    style = MaterialTheme.typography.labelMedium,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                )
                Text(
                    formatEnergyKwh(day.batteryChargeKwh),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Décharge du jour",
                    style = MaterialTheme.typography.labelMedium,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                )
                Text(
                    formatEnergyKwh(day.batteryDischargeKwh),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }

    if (batteries.isEmpty()) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                if (standalone) {
                    "Aucune batterie connectée pour le moment. " +
                        "Ajoutez une Titan en mode local depuis " +
                        "Appareils."
                } else {
                    "Aucune batterie découverte sur cette centrale."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
    }

    batteries.forEach { battery ->
        TitanVueCard(
            battery = battery,
            expert = expert,
            localData = titanData.firstOrNull {
                it.deviceId == battery.deviceId && it.error == null
            },
        )
    }
}

/**
 * Carte compacte d'une Titan dans la Vue : nom, SOC + jauge, état,
 * PV sol, en ligne/hors ligne. En Expert, le détail complet est
 * repliable, fermé par défaut.
 */
@Composable
private fun TitanVueCard(
    battery: Device,
    expert: Boolean,
    localData: fr.sos82.isycloudbuddy.domain.TitanLocalData? = null,
) {
    val detail = battery.battery
    var expanded by remember(battery.deviceId) {
        mutableStateOf(false)
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceArt(
                kind = DeviceArtKind.BATTERY,
                modifier = Modifier.size(width = 64.dp, height = 48.dp),
                socPercent = detail?.socPercent,
                online = battery.onlineState != 0,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    battery.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (battery.onlineState) {
                        1 -> StatusChip("En ligne", IsyColors.AccentGreen)
                        0 -> StatusChip("Hors ligne", IsyColors.Error)
                    }
                    detail?.let {
                        Text(
                            when (it.stateCode) {
                                1000 -> "En veille"
                                1001 -> "En charge"
                                1002 -> "En décharge"
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                formatPercent(detail?.socPercent),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = IsyColors.AccentGreen,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(8.dp))
        Gauge(
            fraction = ((detail?.socPercent ?: 0.0) / 100.0).toFloat(),
            color = IsyColors.AccentGreen,
        )
        battery.groundPvW?.let { watts ->
            Spacer(Modifier.height(4.dp))
            SensorRow(
                "Production panneaux (PV sol)",
                formatPowerAbsW(watts),
            )
        }
        // Micro-onduleur prise backup (v0.3.52-dev) :
        // seulement si détecté en local, hors total PV.
        if (localData != null) {
            fr.sos82.isycloudbuddy.domain.TitanBackup.rows(
                localData, expert = false,
                powerText = { formatPowerAbsW(it) },
                energyText = { formatEnergyKwh(it / 1000.0) },
            ).forEach { (label, value) ->
                SensorRow(label, value)
            }
            if (localData.backupMicroDetected) {
                Text(
                    "Information hors total PV, le temps " +
                        "de vérifier si elle est déjà " +
                        "comptée (contrôle bilan Expert " +
                        "sur l'Accueil).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        if (expert && detail != null) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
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
                    if (expanded) Icons.Filled.ExpandLess
                    else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) {
                        "Replier le détail technique"
                    } else {
                        "Déplier le détail technique"
                    },
                    tint = IsyColors.Accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (expanded) {
                TitanDetailRows(battery, localData)
            }
        }
    }
}

/** Détail complet d'une Titan (Expert, replié par défaut). */
@Composable
private fun TitanDetailRows(
    battery: Device,
    localData: fr.sos82.isycloudbuddy.domain.TitanLocalData? = null,
) {
    val detail = battery.battery ?: return
    // Santé locale (cycles v0.3.28, SOH v0.3.45-dev),
    // cluster, compteur : seulement si la Titan est lue en
    // local et remonte la valeur ; aucune mention sinon.
    if (localData != null) {
        fr.sos82.isycloudbuddy.domain.TitanLocalLabels
            .healthRows(localData).forEach { (label, value) ->
                SensorRow("$label (local)", value)
            }
        fr.sos82.isycloudbuddy.domain.TitanLocalLabels
            .clusterLabel(localData.clusterState)?.let {
                SensorRow("Cluster (local)", it)
            }
        fr.sos82.isycloudbuddy.domain.TitanLocalLabels
            .meterLabel(
                localData,
                localData.meterPowerW?.let { formatPowerAbsW(it) },
            )?.let {
                SensorRow("Compteur Titan (local)", it)
            }
        // Cumul micro backup et sortie AC : Expert seul.
        fr.sos82.isycloudbuddy.domain.TitanBackup.rows(
            localData, expert = true,
            powerText = { formatPowerAbsW(it) },
            energyText = { formatEnergyKwh(it / 1000.0) },
        ).drop(
            fr.sos82.isycloudbuddy.domain.TitanBackup.rows(
                localData, expert = false,
                powerText = { formatPowerAbsW(it) },
                energyText = { formatEnergyKwh(it / 1000.0) },
            ).size,
        ).forEach { (label, value) ->
            SensorRow("$label (local)", value)
        }
    }
    battery.typeName?.let { SensorRow("Type", it) }
    battery.softwareVersion?.let {
        SensorRow("Firmware", "v$it")
    }
    battery.clusterMode?.let {
        SensorRow("Mode cluster", clusterModeLabel(it))
    }
    SensorRow("Énergie stockée", formatEnergyKwh(detail.energyKwh))
    SensorRow("Température", formatTempC(detail.temperatureC))
    battery.groundPvW?.let {
        battery.pvStrings.forEach { pv ->
            SensorRow(
                "  Chaîne ${pv.name}",
                formatPowerAbsW(pv.powerW),
            )
        }
    }
    SensorRow(
        "Charge depuis PV",
        formatPowerAbsW(detail.chargeFromPvW),
    )
    SensorRow(
        "Charge depuis source externe",
        formatPowerAbsW(detail.chargeFromExternalW),
    )
    detail.chargeRemainingMin?.let {
        SensorRow("Temps de charge restant", formatMinutes(it))
    }
    SensorRow(
        "Décharge depuis batterie",
        formatPowerAbsW(detail.dischargeFromBatteryW),
    )
    SensorRow(
        "Décharge depuis PV",
        formatPowerAbsW(detail.dischargeFromPvW),
    )
    detail.dischargeRemainingMin?.let {
        SensorRow("Temps de décharge restant", formatMinutes(it))
    }
    SensorRow("Surplus solaire", formatPowerAbsW(detail.solarSurplusW))
    SensorRow("Solaire direct", formatPowerAbsW(detail.directSolarW))
    SensorRow(
        "Puissance prise secours",
        formatPowerAbsW(detail.offGridPowerW),
    )
    detail.links.forEachIndexed { index, link ->
        SensorRow(
            "Module ${index + 1} (${maskSerial(link.serial)})",
            "${formatPercent(link.socPercent)} · " +
                "${formatEnergyKwh(link.energyKwh)}" +
                (link.temperatureC?.let {
                    " · ${formatTempC(it)}"
                } ?: ""),
        )
    }
}

/**
 * Sous-onglet Commandes : uniquement les contrôles existants, par
 * batterie, confirmations inchangées. Aucune métrique détaillée,
 * juste un rappel nom + SOC. Sans compte : commandes cloud
 * indisponibles.
 */
@Composable
private fun BatteriesCommandes(
    station: Station,
    batteries: List<Device>,
    busy: Boolean,
    refreshing: Boolean = false,
    demo: Boolean,
    standalone: Boolean,
    expert: Boolean = false,
    request: (PendingControl) -> Unit,
    titanConfigs: List<fr.sos82.isycloudbuddy.domain.TitanLocalConfig> =
        emptyList(),
    titanData: List<fr.sos82.isycloudbuddy.domain.TitanLocalData> =
        emptyList(),
    ledPendingTargets: Map<Long, Int> = emptyMap(),
    ledLastCommanded: Map<Long, Int> = emptyMap(),
    ledDiagnostics: Map<Long, String> = emptyMap(),
    commandOutcomeSeq: Long = 0L,
    commandOutcomeConfirmed: Boolean? = null,
    onLedToggle: (
        label: String,
        deviceId: Long,
        target: Int,
        serial: String?,
        route: fr.sos82.isycloudbuddy.domain.TitanLedRoute,
    ) -> Unit = { _, _, _, _, _ -> },
) {

    if (batteries.isEmpty()) {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Aucune batterie découverte sur cette centrale : " +
                    "aucune commande à proposer.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
        }
        return
    }

    Text(
        if (standalone) {
            "Sans compte Isypower, les commandes cloud " +
                "(mode, puissances, niveau min…) sont " +
                "indisponibles ; la LED locale reste " +
                "possible si la Titan est configurée."
        } else {
            "Chaque commande demande votre confirmation avant envoi."
        },
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    if (refreshing && !busy && !standalone) {
        Text(
            "Lecture en cours : vous pouvez préparer vos " +
                "réglages, l'envoi partira à la fin de la lecture.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
    // Plusieurs Titan : une seule à la fois, choisie par chips
    // (demande du 2026-12-14, éviter de défiler entre toutes les
    // commandes). Une seule Titan : aucun sélecteur.
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.coerceIn(0, batteries.lastIndex)
    if (batteries.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            batteries.forEachIndexed { i, battery ->
                val isSelected = i == index
                Text(
                    battery.name,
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
    val battery = batteries[index]
    Text(
        "${battery.name} · " +
            formatPercent(battery.battery?.socPercent),
        style = MaterialTheme.typography.titleSmall,
        color = IsyColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    run {
        BatteryControls(
            device = battery,
            hasMeterDevice = station.devices.any { it.isMeter },
            busy = busy,
            request = request,
            ledMode = titanData.firstOrNull {
                it.deviceId == battery.deviceId
            }?.ledMode,
            ledPendingTarget = ledPendingTargets[battery.deviceId],
            ledLastCommanded = ledLastCommanded[battery.deviceId],
            ledLocalAvailable = titanConfigs.any {
                it.deviceId == battery.deviceId &&
                    fr.sos82.isycloudbuddy.domain.TitanCadence
                        .isLocal(it)
            },
            expert = expert,
            ledDiagnostic = ledDiagnostics[battery.deviceId],
            ledStandalone = standalone,
            onLedToggle = onLedToggle,
            commandOutcomeSeq = commandOutcomeSeq,
            commandOutcomeConfirmed =
                commandOutcomeConfirmed,
        )
    }
    if (demo) {
        Text(
            "Mode démo : les contrôles modifient uniquement " +
                "l'affichage.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
}
