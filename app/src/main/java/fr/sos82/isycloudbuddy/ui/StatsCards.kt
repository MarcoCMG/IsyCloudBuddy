package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.MeterCompareRow
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.authorityMeterKey
import fr.sos82.isycloudbuddy.domain.meterComparisonWithGaps
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Boutons d'ajout de statistiques par appareil et par compteur
 * (v0.3.12) : touchez un appareil ou un compteur pour ajouter
 * ou retirer ses stats de la période choisie. Sélection
 * persistante, chaque ligne porte sa source, aucun mélange
 * dans les totaux, pas de zéro inventé.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsChips(
    items: List<Pair<String, String>>,
    selection: Set<String>,
    onToggle: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items.forEach { (key, label) ->
            FilterChip(
                selected = key in selection,
                onClick = { onToggle(key) },
                label = { ButtonLabel(label, compact = true) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                    containerColor = IsyColors.Surface,
                    labelColor = IsyColors.TextSecondary,
                ),
            )
        }
    }
}

@Composable
fun StatsByDeviceCard(
    station: Station,
    period: Period,
    anchor: LocalDate,
    today: LocalDate,
    demo: Boolean,
    standalone: Boolean,
    pvSources: List<PvSourceConfig>,
    pvSamples: List<PvSample>,
    selection: Set<String>,
    onToggle: (String) -> Unit,
    deviceStats: PastDeviceStats?,
    deviceStatsLoading: Boolean,
    onLoadDeviceStats: (Long, LocalDate) -> Unit,
    cloudEnergy: PeriodEnergy?,
) {
    val zone = ZoneId.systemDefault()
    val isDay = period == Period.DAY
    val hasCloud = !demo && !standalone
    LaunchedEffect(anchor, period, station.stationId, selection) {
        if (isDay && hasCloud &&
            selection.any { it.startsWith("device:") }
        ) {
            onLoadDeviceStats(station.stationId, anchor)
        }
    }
    val deviceItems = station.devices
        .filter { !it.isMeter }
        .map { device ->
            "device:${device.deviceId}" to device.name
        }
    val pvItems = pvSources.filter { it.enabled }.map { config ->
        "pv:${config.sourceId}" to config.label
    }
    if (deviceItems.isEmpty() && pvItems.isEmpty()) return
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.Devices,
            "Statistiques par appareil",
            IsyColors.Accent,
        )
        Text(
            "Touchez un appareil pour ajouter ou retirer ses " +
                "stats de la période choisie. Sélection conservée.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        StatsChips(deviceItems + pvItems, selection, onToggle)
        val dayStartMs = anchor.atStartOfDay(zone).toInstant()
            .toEpochMilli()
        val dayEndMs = anchor.plusDays(1).atStartOfDay(zone)
            .toInstant().toEpochMilli()
        station.devices.filter { !it.isMeter }.forEach { device ->
            if ("device:${device.deviceId}" !in selection) {
                return@forEach
            }
            Spacer(Modifier.height(10.dp))
            Text(
                device.name,
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
            )
            val stat = device.serial?.let {
                deviceStats?.bySerial?.get(it)
            }
            when {
                device.isEvse -> {
                    val ev = cloudEnergy?.evKwh
                    if (ev != null) {
                        SensorRow(
                            "Énergie borne (lue dans le cloud)",
                            formatEnergyKwh(ev),
                        )
                    } else {
                        NoStatsText(period)
                    }
                }
                !isDay -> Text(
                    "Le cloud ne ventile pas cet appareil par " +
                        "mois/année : stats par appareil au jour " +
                        "seulement, rien n'est inventé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                !hasCloud -> Text(
                    "Sans compte Isypower, pas de stats cloud par " +
                        "appareil pour ce jour.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                deviceStatsLoading || deviceStats == null -> Text(
                    "Lecture des stats cloud de l'appareil…",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Accent,
                )
                stat == null || !stat.hasData -> Text(
                    deviceStats.message
                        ?: "Pas de stats cloud pour cet appareil " +
                        "ce jour-là.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                else -> {
                    stat.energyDayKwh?.let { kwh ->
                        SensorRow(
                            "Énergie du jour (lue dans le cloud)",
                            formatEnergyKwh(kwh),
                        )
                    }
                    stat.pvChainsW?.let { watts ->
                        SensorRow(
                            "Chaînes PV (${stat.pvChainCount}, " +
                                "lues dans le cloud à cette date)",
                            formatPowerW(watts),
                        )
                    }
                    stat.ctW.entries.sortedBy { it.key }
                        .forEach { (name, watts) ->
                            SensorRow(
                                "Canal $name (lu dans le cloud)",
                                formatPowerW(watts),
                            )
                        }
                    if (device.isBattery) {
                        Text(
                            "Charge/décharge du jour : agrégat " +
                                "centrale dans la carte Énergies, " +
                                "non ventilé par Titan par le cloud.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
            }
        }
        pvSources.filter { it.enabled }.forEach { config ->
            if ("pv:${config.sourceId}" !in selection) return@forEach
            Spacer(Modifier.height(10.dp))
            Text(
                config.label,
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
            )
            if (!isDay) {
                Text(
                    "Historique local par source : jour seulement " +
                        "(7 jours), pas de stats ce mois/cette " +
                        "année dans l'application.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                return@forEach
            }
            val samples = pvSamples.filter {
                it.sourceKey == config.sourceId &&
                    it.atMs in dayStartMs until dayEndMs
            }
            if (samples.isEmpty()) {
                Text(
                    "Pas de relevé local pour cette source ce " +
                        "jour-là (historique 7 jours, depuis " +
                        "l'installation).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                return@forEach
            }
            val readYield = samples.sortedBy { it.atMs }
                .lastOrNull { it.yieldDayKwh != null }?.yieldDayKwh
            if (readYield != null) {
                SensorRow(
                    "Énergie du jour (lue chez la source)",
                    formatEnergyKwh(readYield),
                )
            }
            val maxSample = samples.maxByOrNull { it.powerW }
            SensorRow(
                "Max du jour (relevés locaux)",
                formatPowerW(maxSample?.powerW),
            )
            Text(
                "${samples.size} relevés locaux ce jour-là ; " +
                    "courbe dans Production, légende basculable.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun NoStatsText(period: Period) {
    Text(
        "Pas de stats pour cet appareil sur cette période.",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
}

@Composable
fun MeterCompareCard(
    period: Period,
    anchor: LocalDate,
    today: LocalDate,
    demo: Boolean,
    standalone: Boolean,
    cloudEnergy: PeriodEnergy?,
    meterSources: List<MeterSourceConfig>,
    meterData: List<MeterData>,
    gridChoice: GridMeterChoice,
    selection: Set<String>,
    onToggle: (String) -> Unit,
    pastMeterDays: Map<String, PastMeterDay>,
    onLoadMeterDays: (LocalDate) -> Unit,
) {
    val isCurrent = fr.sos82.isycloudbuddy.domain.isCurrentPeriod(
        period, anchor, today,
    )
    val isPastDay = period == Period.DAY && anchor != today
    LaunchedEffect(anchor, period) {
        if (isPastDay && !demo) onLoadMeterDays(anchor)
    }
    val items = mutableListOf<Pair<String, String>>()
    if (!standalone) items += "meter:isypower" to "Isypower (cloud)"
    meterSources.filter { it.enabled }.forEach { config ->
        items += "meter:${config.sourceId}" to config.label
    }
    if (items.isEmpty()) return
    val rawRows = mutableListOf<MeterCompareRow>()
    if (!standalone && "meter:isypower" in selection) {
        rawRows += MeterCompareRow(
            key = "meter:isypower",
            label = "Compteur Isypower",
            sourceLabel = "lu dans le cloud Isypower",
            importKwh = cloudEnergy?.gridImportKwh,
            exportKwh = cloudEnergy?.gridExportKwh,
            note = if (cloudEnergy?.gridImportKwh == null) {
                "Pas de données cloud pour cette période."
            } else {
                null
            },
        )
    }
    meterSources.filter { it.enabled }.forEach { config ->
        val key = "meter:${config.sourceId}"
        if (key !in selection) return@forEach
        val data = meterData.firstOrNull {
            it.sourceId == config.sourceId
        }
        val past = pastMeterDays["${config.sourceId}|$anchor"]
        val row = when {
            isPastDay && past?.importKwh != null -> MeterCompareRow(
                key = key,
                label = config.label,
                sourceLabel = "lu dans la mémoire du compteur " +
                    "(local)",
                importKwh = past.importKwh,
                exportKwh = past.exportKwh,
            )
            isPastDay -> MeterCompareRow(
                key = key,
                label = config.label,
                sourceLabel = when (config.kind) {
                    MeterSourceKind.SHELLY -> "Shelly"
                    MeterSourceKind.SOLARMAN_MR1 -> "Solarman MR1"
                },
                note = past?.message
                    ?: "Lecture de l'historique du compteur…",
            )
            isCurrent && period == Period.DAY -> MeterCompareRow(
                key = key,
                label = config.label,
                sourceLabel = if (data?.dayFromDevice == true) {
                    "lu dans l'historique du compteur (local)"
                } else {
                    "calculé par delta d'index (local)"
                },
                importKwh = data?.importDayKwh,
                exportKwh = data?.exportDayKwh,
                note = if (data?.importDayKwh == null) {
                    "Jour pas encore connu pour ce compteur."
                } else {
                    null
                },
            )
            else -> MeterCompareRow(
                key = key,
                label = config.label,
                sourceLabel = when (config.kind) {
                    MeterSourceKind.SHELLY -> "Shelly"
                    MeterSourceKind.SOLARMAN_MR1 -> "Solarman MR1"
                },
                note = "Pas d'historique mois/année pour ce " +
                    "compteur dans l'application : jour seulement.",
            )
        }
        rawRows += row
    }
    val authorityKey = authorityMeterKey(gridChoice, meterSources)
    val rows = meterComparisonWithGaps(rawRows, authorityKey)
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.ElectricMeter,
            "Compteurs réseau — comparaison",
            IsyColors.Accent,
        )
        Text(
            "Touchez un compteur pour ajouter ou retirer ses " +
                "stats. Écarts face au compteur qui fait foi, " +
                "aucun mélange dans les totaux.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        StatsChips(items, selection, onToggle)
        rows.forEach { row ->
            Spacer(Modifier.height(10.dp))
            Text(
                row.label +
                    if (row.isAuthority) " — fait foi" else "",
                style = MaterialTheme.typography.titleSmall,
                color = if (row.isAuthority) {
                    IsyColors.AccentGreen
                } else {
                    IsyColors.TextPrimary
                },
                maxLines = 1,
            )
            Text(
                row.sourceLabel,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            if (row.importKwh != null || row.exportKwh != null) {
                SensorRow(
                    "Import réseau",
                    formatEnergyKwh(row.importKwh),
                )
                SensorRow(
                    "Export réseau",
                    formatEnergyKwh(row.exportKwh),
                )
                if (!row.isAuthority &&
                    (row.gapImportKwh != null ||
                        row.gapExportKwh != null)
                ) {
                    Text(
                        "Écart vs compteur qui fait foi : import " +
                            formatGap(row.gapImportKwh) +
                            ", export " +
                            formatGap(row.gapExportKwh) + ".",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
            row.note?.let { note ->
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        if (rows.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Aucun compteur sélectionné : touchez un bouton " +
                    "ci-dessus pour afficher ses stats.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

private fun formatGap(kwh: Double?): String =
    if (kwh == null) "—"
    else String.format(Locale.FRANCE, "%+.2f kWh", kwh)
