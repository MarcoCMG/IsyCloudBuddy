package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import fr.sos82.isycloudbuddy.domain.clampSelectedDate
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** « samedi 13 décembre 2026 », « aujourd'hui » si c'est le jour même. */
fun formatDayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val base = date.format(
        DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRANCE),
    )
    return when (date) {
        today -> "Aujourd'hui · $base"
        today.minusDays(1) -> "Hier · $base"
        else -> base.replaceFirstChar { it.uppercase(Locale.FRANCE) }
    }
}

/**
 * Navigation par jour (v0.3.11) : flèches veille/lendemain,
 * sélecteur de date au toucher du libellé, retour à aujourd'hui.
 * Bornes : jamais après aujourd'hui ; le passé reste navigable
 * même sans données locales (un Shelly peut connaître des jours
 * antérieurs à l'installation), l'écran affiche alors l'état
 * vide honnête plutôt que de bloquer la navigation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateNavBar(
    selected: LocalDate,
    today: LocalDate = LocalDate.now(),
    earliestWithData: LocalDate? = null,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = { onSelect(selected.minusDays(1)) },
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Jour précédent",
                tint = IsyColors.Accent,
            )
        }
        TextButton(
            onClick = { showPicker = true },
            modifier = Modifier.weight(1f),
        ) {
            Text(
                formatDayLabel(selected, today),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = IsyColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        IconButton(
            onClick = {
                onSelect(
                    clampSelectedDate(
                        selected.plusDays(1), null, today,
                    ),
                )
            },
            enabled = selected.isBefore(today),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Jour suivant",
                tint = if (selected.isBefore(today)) {
                    IsyColors.Accent
                } else {
                    IsyColors.TextSecondary
                },
            )
        }
    }
    if (selected != today) {
        TextButton(
            onClick = { onSelect(today) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "Revenir à aujourd'hui",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
    }
    if (earliestWithData != null && selected.isBefore(earliestWithData)) {
        Text(
            "Historique local depuis le " +
                earliestWithData.format(
                    DateTimeFormatter.ofPattern(
                        "d MMMM yyyy", Locale.FRANCE,
                    ),
                ) +
                " : avant, le cloud Isypower et les sources qui " +
                "gardent leur propre historique (compteur Shelly " +
                "local) peuvent répondre, pas les relevés locaux.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = selected
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onSelect(
                                clampSelectedDate(picked, null, today),
                            )
                        }
                        showPicker = false
                    },
                ) {
                    Text("Choisir", color = IsyColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Annuler", color = IsyColors.TextSecondary)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** « décembre 2026 », « 2026 », avec mention de la période courante. */
fun formatPeriodLabel(
    period: fr.sos82.isycloudbuddy.domain.Period,
    anchor: LocalDate,
    today: LocalDate = LocalDate.now(),
): String {
    val base = when (period) {
        fr.sos82.isycloudbuddy.domain.Period.MONTH -> anchor.format(
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE),
        ).replaceFirstChar { it.uppercase(Locale.FRANCE) }
        fr.sos82.isycloudbuddy.domain.Period.YEAR ->
            anchor.year.toString()
        else -> formatDayLabel(anchor, today)
    }
    val current = fr.sos82.isycloudbuddy.domain.isCurrentPeriod(
        period, anchor, today,
    )
    return if (current && period !=
        fr.sos82.isycloudbuddy.domain.Period.DAY
    ) {
        "$base (en cours)"
    } else {
        base
    }
}

/**
 * Navigation mois/année passés (v0.3.12) : flèches période
 * précédente/suivante, sélecteur de date au toucher du libellé
 * (le mois ou l'année du jour choisi), jamais après la période
 * courante, retour à la période en cours.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodNavBar(
    period: fr.sos82.isycloudbuddy.domain.Period,
    anchor: LocalDate,
    today: LocalDate = LocalDate.now(),
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    val isCurrent = fr.sos82.isycloudbuddy.domain.isCurrentPeriod(
        period, anchor, today,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = {
                onSelect(
                    fr.sos82.isycloudbuddy.domain.shiftPeriodAnchor(
                        period, anchor, -1,
                    ),
                )
            },
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Période précédente",
                tint = IsyColors.Accent,
            )
        }
        TextButton(
            onClick = { showPicker = true },
            modifier = Modifier.weight(1f),
        ) {
            Text(
                formatPeriodLabel(period, anchor, today),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = IsyColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        IconButton(
            onClick = {
                onSelect(
                    fr.sos82.isycloudbuddy.domain.clampPeriodAnchor(
                        period,
                        fr.sos82.isycloudbuddy.domain.shiftPeriodAnchor(
                            period, anchor, 1,
                        ),
                        today,
                    ),
                )
            },
            enabled = !isCurrent,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Période suivante",
                tint = if (!isCurrent) {
                    IsyColors.Accent
                } else {
                    IsyColors.TextSecondary
                },
            )
        }
    }
    if (!isCurrent) {
        TextButton(
            onClick = {
                onSelect(
                    fr.sos82.isycloudbuddy.domain
                        .normalizePeriodAnchor(period, today),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (period ==
                    fr.sos82.isycloudbuddy.domain.Period.MONTH
                ) {
                    "Revenir au mois en cours"
                } else {
                    "Revenir à l'année en cours"
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
    }
    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = anchor
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onSelect(
                                fr.sos82.isycloudbuddy.domain
                                    .clampPeriodAnchor(
                                        period, picked, today,
                                    ),
                            )
                        }
                        showPicker = false
                    },
                ) {
                    Text("Choisir", color = IsyColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Annuler", color = IsyColors.TextSecondary)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** Zone système, raccourci pour les écrans de navigation. */
val systemZone: ZoneId get() = ZoneId.systemDefault()
