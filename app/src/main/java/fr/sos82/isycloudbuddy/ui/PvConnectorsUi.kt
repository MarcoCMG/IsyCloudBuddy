package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Détail des sources PV supplémentaires (Deye Solarman, OpenDTU) :
 * par source, par micro-onduleur et par panneau. Numéros de série
 * masqués (4 derniers caractères), comme pour Isypower.
 */
@Composable
fun PvConnectorsCard(
    connectors: List<PvConnectorData>,
    modifier: Modifier = Modifier,
    configs: List<PvSourceConfig> = emptyList(),
    expert: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
) {
    if (connectors.isEmpty()) return
    BentoCard(modifier = modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.SolarPower,
            "Micro-onduleurs supplémentaires",
            IsyColors.Solar,
        )
        connectors.forEachIndexed { index, data ->
            if (index > 0) Spacer(Modifier.height(14.dp))
            SensorRow(data.label, formatPowerAbsW(data.totalPowerW))
            Text(
                data.kind.label +
                    " · jour ${formatEnergyKwh(data.yieldDayKwh)}" +
                    " · total ${formatEnergyKwh(data.yieldTotalKwh)}",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            data.dayNote?.let { note ->
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            data.transportUsed?.let { voie ->
                Text(
                    "Voie : $voie",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            val sourceConfig = configs
                .firstOrNull { it.sourceId == data.sourceId }
            FreshnessText(
                fetchedAtMs = data.fetchedAtMs,
                nowMs = nowMs,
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
            data.error?.let { error ->
                Spacer(Modifier.height(4.dp))
                Text(
                    "Lecture en échec : $error Les totaux retombent " +
                        "sur Isypower pour cette source.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
            }
            data.inverters.forEach { inverter ->
                Spacer(Modifier.height(8.dp))
                Column {
                    SensorRow(
                        inverter.name,
                        formatPowerAbsW(inverter.powerW),
                    )
                    Text(
                        listOfNotNull(
                            inverter.model,
                            if (expert) {
                                inverter.serial?.let { "série …${it.takeLast(4)}" }
                            } else {
                                null
                            },
                            when (inverter.online) {
                                true -> "en ligne"
                                false -> "hors ligne"
                                null -> null
                            },
                            if (expert) {
                                inverter.temperatureC?.let {
                                    "${formatDecimalFr(it, 0)} °C"
                                }
                            } else {
                                null
                            },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    Text(
                        "Jour ${formatEnergyKwh(inverter.yieldDayKwh)}" +
                            if (expert) {
                                " · total ${formatEnergyKwh(inverter.yieldTotalKwh)}"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    if (expert) inverter.panels.forEach { panel ->
                        SensorRow(
                            "  ${panel.name}",
                            formatPowerAbsW(panel.powerW),
                        )
                        Text(
                            "  Jour ${formatEnergyKwh(panel.yieldDayKwh)}" +
                                " · total ${formatEnergyKwh(panel.yieldTotalKwh)}" +
                                listOfNotNull(
                                    panel.voltageV?.let {
                                        " · ${formatDecimalFr(it, 1)} V"
                                    },
                                    panel.currentA?.let {
                                        " · ${formatDecimalFr(it, 2)} A"
                                    },
                                ).joinToString(""),
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}
