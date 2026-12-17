package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.heroPvDisplay
import fr.sos82.isycloudbuddy.domain.groundPvW
import fr.sos82.isycloudbuddy.domain.resolveGroundPv
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlin.math.abs

/**
 * Module Production : production actuelle et du jour, détail par source
 * (chaînes PV et appareils), capacité installée, écart entre chaînes
 * comparables à l'instantané (santé des panneaux, version honnête :
 * fenêtre instantanée uniquement, pas d'historique 7 jours inventé).
 */
@Composable
fun ProductionScreen(
    station: Station,
    forecast: ForecastData? = null,
    forecastSettings: ForecastSettings = ForecastSettings(),
    history: List<HistorySample> = emptyList(),
    demo: Boolean = false,
    standalone: Boolean = false,
    pvConnectors: List<PvConnectorData> = emptyList(),
    onOpenPanelSetup: () -> Unit = {},
    expert: Boolean = false,
    pvSamples: List<PvSample> = emptyList(),
    pvSources: List<PvSourceConfig> = emptyList(),
    isypowerFetchedAtMs: Long = 0L,
    refreshMinutes: Int = 3,
    nowMs: Long = System.currentTimeMillis(),
    pastCloudCurves: Map<String, PastCloudCurve> = emptyMap(),
    pastCloudCurveLoading: String? = null,
    pastCloudCurveLoadingSinceMs: Long? = null,
    onLoadPastCloudCurve: (Long, java.time.LocalDate) -> Unit = { _, _ -> },
    onRetryPastCloudCurve: (Long, java.time.LocalDate) -> Unit =
        { _, _ -> },
) {
    val live = station.live
    val day = station.energy(Period.DAY)
    val devicesWithPv = station.devices.filter { it.pvStrings.isNotEmpty() }
    val allStrings = devicesWithPv.flatMap { device ->
        device.pvStrings.map { pv -> Triple(device.name, pv.name, pv.powerW ?: 0.0) }
    }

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
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.SolarPower, "Production en ce moment", IsyColors.Solar)
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(formatPowerAbsW(live.totalPvPowerW), "Puissance PV totale", IsyColors.Solar)
                }
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(
                        formatPowerAbsW(station.installedCapacityW),
                        "Capacité installée",
                        IsyColors.TextPrimary,
                    )
                }
            }
            station.installedCapacityW?.takeIf { it > 0 }?.let { capacity ->
                Spacer(Modifier.height(10.dp))
                Gauge(
                    fraction = ((live.totalPvPowerW ?: 0.0) / capacity).toFloat(),
                    color = IsyColors.Solar,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Rendement instantané : " +
                        formatPercent((live.totalPvPowerW ?: 0.0) / capacity * 100.0) +
                        " de la capacité installée.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.SolarPower, "Détail par source", IsyColors.Solar)
            val roofDeclared = !forecastSettings.fieldsConfigured ||
                forecastSettings.roofField.present
            val groundDeclared = !forecastSettings.fieldsConfigured ||
                forecastSettings.groundField.present
            // Totaux par emplacement déclaré (v0.3.4), ou partage
            // simple estimé au prorata kWc (v0.3.61-dev) : total
            // inchangé, détail libellé estimé et recoupable.
            val pvDisplay = heroPvDisplay(
                settings = forecastSettings,
                placements = live.pvByPlacementW,
                roofW = live.pvPowerW,
                groundW = live.batteryPvPowerW,
            )
            val placementRows = if (pvDisplay.estimated) {
                pvDisplay.detailPlacements
            } else {
                live.pvByPlacementW
            }
            placementRows.forEach { (label, watts) ->
                SensorRow("PV $label", formatPowerAbsW(watts))
            }
            if (pvDisplay.estimated) {
                Text(
                    "Répartition estimée au prorata des kWc " +
                        "déclarés (toit / sol), total mesuré " +
                        "inchangé. Pergola compte sur le toit " +
                        "pour l'image.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            if (live.dcPvPowerW != null || groundDeclared) {
                // Détail par Titan (v0.3.4) : chaque batterie avec ses
                // panneaux, pour recouper la somme à la main.
                val titanPv = station.devices
                    .mapNotNull { device ->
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
                        } + " = PV Titan ${formatPowerAbsW(live.dcPvPowerW)} " +
                            "(emplacements ci-dessus).",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                if (expert) {
                    val resolution = resolveGroundPv(
                        live.batteryPvStationW, station.devices,
                    )
                    SensorRow(
                        "  Agrégat station (contrôle)",
                        formatPowerAbsW(live.batteryPvStationW),
                    )
                    resolution.discrepancyW?.let { ecart ->
                        SensorRow(
                            "  Écart détail − station",
                            (if (ecart >= 0) "+" else "") +
                                formatPowerAbsW(ecart),
                            valueColor = if (kotlin.math.abs(ecart) > 20.0) {
                                IsyColors.Warning
                            } else {
                                IsyColors.TextPrimary
                            },
                        )
                    }
                    Text(
                        if (resolution.detailComplete) {
                            "PV sol = somme des chaînes PV de chaque Titan ; " +
                                "l'agrégat station n'est qu'un contrôle, " +
                                "jamais additionné."
                        } else {
                            "Détail par Titan incomplet : la plus grande " +
                                "des deux mesures fait foi, sans addition."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
            if (forecastSettings.fieldsConfigured &&
                ((!roofDeclared && (live.pvPowerW ?: 0.0) > 5.0) ||
                    (!groundDeclared && (live.batteryPvPowerW ?: 0.0) > 5.0))
            ) {
                Text(
                    "Un champ déclaré absent produit quand même : " +
                        "configuration des panneaux à vérifier dans les Réglages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
            }
            SensorRow("PV total", formatPowerAbsW(live.totalPvPowerW))
            if (placementRows.size > 1) {
                Text(
                    placementRows.joinToString(" + ") {
                        "${it.first} ${formatPowerAbsW(it.second)}"
                    } + " = total ${formatPowerAbsW(live.totalPvPowerW)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            if (!standalone) FreshnessText(
                fetchedAtMs = isypowerFetchedAtMs,
                nowMs = nowMs,
                expectedMs = refreshMinutes.coerceAtLeast(3) * 60_000L,
                cadenceLabel = if (expert) {
                    "cloud Isypower toutes les ~$refreshMinutes min"
                } else {
                    null
                },
            )
            Text(
                if (standalone) {
                    "Sans compte Isypower : le total additionne " +
                        "vos sources connectées par emplacement. " +
                        "L'énergie du jour vient des compteurs des " +
                        "micro-onduleurs quand ils la remontent."
                } else {
                    "Le total additionne le PV toit et le PV sol de toutes les Titan. " +
                        "L'énergie des panneaux Titan n'est pas exposée séparément " +
                        "par période : les énergies ci-dessous sont celles de la " +
                        "centrale, sans détail toit/sol."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        ProductionCurveCard(
            stationId = station.stationId,
            history = history,
            pvSamples = pvSamples,
            pvSources = pvSources,
            pvConnectors = pvConnectors,
            isypowerFetchedAtMs = isypowerFetchedAtMs,
            refreshMinutes = refreshMinutes,
            nowMs = nowMs,
            expert = expert,
            demo = demo,
            standalone = standalone,
            pastCloudCurves = pastCloudCurves,
            pastCloudCurveLoading = pastCloudCurveLoading,
            pastCloudCurveLoadingSinceMs = pastCloudCurveLoadingSinceMs,
            onLoadPastCloudCurve = onLoadPastCloudCurve,
            batteries = station.devices.filter { it.isBattery }
                .map { it.deviceId.toString() to it.name },
            onRetryPastCloudCurve = onRetryPastCloudCurve,
        )

        ForecastCard(forecast, forecastSettings, station, history, demo, onOpenPanelSetup)

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Today, "Production par période", IsyColors.Accent)
            Period.entries.forEach { period ->
                SensorRow(period.label, formatEnergyKwh(station.energy(period).productionKwh))
            }
        }

        // Barres production du jour par source (v0.3.17),
        // depuis le détail recoupé du bilan.
        val sourceBars = fr.sos82.isycloudbuddy.domain
            .productionSourceBars(day)
        if (sourceBars.isNotEmpty()) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.SolarPower,
                    "Production du jour par source",
                    IsyColors.Solar,
                )
                SourceBars(sourceBars, day.productionKwh)
            }
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.SolarPower, "Par source", IsyColors.Solar)
            if (allStrings.isEmpty()) {
                Text(
                    if (standalone) {
                        "Aucune chaîne PV détaillée pour le moment : " +
                            "ajoutez un micro-onduleur ou une Titan " +
                            "en mode local dans Appareils."
                    } else {
                        "Aucune chaîne PV détaillée remontée par le cloud pour cette " +
                            "centrale : seule la production totale est disponible."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            } else {
                devicesWithPv.forEach { device ->
                    val total = device.pvStrings.sumOf { it.powerW ?: 0.0 }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        DeviceArt(
                            kind = deviceArtKind(device),
                            modifier = Modifier
                                .width(72.dp)
                                .height(54.dp),
                            online = device.onlineState != 0,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            SensorRow(device.name, formatPowerAbsW(total))
                        }
                    }
                    device.pvStrings.forEach { pv ->
                        SensorRow("  Chaîne ${pv.name}", formatPowerAbsW(pv.powerW))
                    }
                }
                val roofStrings = devicesWithPv.filter { !it.isBattery }
                    .sumOf { d -> d.pvStrings.sumOf { it.powerW ?: 0.0 } }
                val groundStrings = devicesWithPv.filter { it.isBattery }
                    .sumOf { d -> d.pvStrings.sumOf { it.powerW ?: 0.0 } }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Chaînes toit : ${formatPowerAbsW(roofStrings)} " +
                        "(PV toit : ${formatPowerAbsW(live.pvPowerW)}) · " +
                        "chaînes Titan : ${formatPowerAbsW(groundStrings)} " +
                        "(PV sol : ${formatPowerAbsW(live.batteryPvPowerW)}). " +
                        "Un écart peut venir de sources non détaillées ou de mesures décalées.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.HealthAndSafety, "Santé des panneaux", IsyColors.AccentGreen)
            val comparable = allStrings.filter { it.third > 0 }
            if (comparable.size < 2) {
                Text(
                    "Comparaison impossible pour le moment : il faut au moins deux " +
                        "chaînes PV en production. Revenez en journée ensoleillée.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            } else {
                val sorted = comparable.map { it.third }.sorted()
                val median = if (sorted.size % 2 == 1) {
                    sorted[sorted.size / 2]
                } else {
                    (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
                }
                comparable.forEach { (deviceName, pvName, watts) ->
                    val deviation = if (median > 0) (watts - median) / median * 100.0 else 0.0
                    SensorRow(
                        "$deviceName · $pvName",
                        "${formatPowerAbsW(watts)} (${if (deviation >= 0) "+" else ""}" +
                            "${deviation.toInt()} % vs médiane)",
                        valueColor = if (abs(deviation) >= 30.0) {
                            IsyColors.Warning
                        } else {
                            IsyColors.TextPrimary
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Écart instantané entre chaînes comparables, à orientation et " +
                        "ombrage égaux. Un écart durable supérieur à 30 % peut signaler " +
                        "un panneau encrassé, ombragé ou défaillant : vérifiez sur " +
                        "plusieurs journées avant de conclure.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        PvConnectorsCard(pvConnectors, configs = pvSources, expert = expert, nowMs = nowMs)
        Spacer(Modifier.height(8.dp))
    }
}
