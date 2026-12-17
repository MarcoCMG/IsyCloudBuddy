package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvPanelDetail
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
                    if (expert) {
                        // Expert : tout ce qui est lu, rien d'autre.
                        // Une valeur absente n'a aucune mention.
                        inverter.yieldDayKwh?.let {
                            SensorRow("Énergie du jour", formatEnergyKwh(it))
                        }
                        inverter.yieldTotalKwh?.let {
                            SensorRow("Énergie totale", formatEnergyKwh(it))
                        }
                        ExpertInverterRows(inverter)
                    } else {
                        Text(
                            "Jour ${formatEnergyKwh(inverter.yieldDayKwh)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                    if (expert) inverter.panels.forEach { panel ->
                        Spacer(Modifier.height(6.dp))
                        ExpertPanelCard(panel)
                    }
                }
            }
        }
    }
}

/**
 * Lignes Expert d'un micro-onduleur : nominale, limiteur lu
 * (même à 100 %), panneaux déclarés, réseau AC lu. Chaque ligne
 * n'existe que si la valeur est réellement remontée.
 */
@Composable
fun ExpertInverterRows(inverter: MicroInverterDetail) {
    inverter.nominalPowerW?.let {
        SensorRow("Puissance nominale", formatPowerAbsW(it))
    }
    if (inverter.limitRelativePercent != null ||
        inverter.limitAbsoluteW != null
    ) {
        SensorRow(
            "Limiteur de puissance",
            listOfNotNull(
                inverter.limitAbsoluteW?.let { formatPowerAbsW(it) },
                inverter.limitRelativePercent?.let {
                    "${formatDecimalFr(it, 0)} %"
                },
            ).joinToString(" · "),
        )
    }
    inverter.declaredPanelsWp?.let {
        SensorRow("Panneaux déclarés", "${formatDecimalFr(it, 0)} Wp")
    }
    inverter.gridVoltageV?.let {
        SensorRow("Tension réseau", "${formatDecimalFr(it, 1)} V")
    }
    inverter.gridCurrentA?.let {
        SensorRow("Courant réseau", "${formatDecimalFr(it, 2)} A")
    }
    inverter.gridFrequencyHz?.let {
        SensorRow("Fréquence réseau", "${formatDecimalFr(it, 2)} Hz")
    }
}

/**
 * Panneau/chaîne distinct en Expert : puissance, tension,
 * courant, énergies et température uniquement si lus.
 */
@Composable
fun ExpertPanelCard(panel: PvPanelDetail) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.SurfaceElevated)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Panneau ${panel.name}",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            panel.powerW?.let {
                Text(
                    formatPowerAbsW(it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.Solar,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        panel.voltageV?.let {
            SensorRow("Tension", "${formatDecimalFr(it, 1)} V")
        }
        panel.currentA?.let {
            SensorRow("Courant", "${formatDecimalFr(it, 2)} A")
        }
        panel.yieldDayKwh?.let {
            SensorRow("Énergie du jour", formatEnergyKwh(it))
        }
        panel.yieldTotalKwh?.let {
            SensorRow("Énergie totale", formatEnergyKwh(it))
        }
        panel.temperatureC?.let {
            SensorRow("Température", formatTempC(it))
        }
    }
}
