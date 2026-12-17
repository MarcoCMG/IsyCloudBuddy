package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.deleteSourceSummary
import fr.sos82.isycloudbuddy.domain.deleteSourceTitle
import fr.sos82.isycloudbuddy.ui.theme.IsyColors

/**
 * Bouton de suppression de source, visible en bas de chaque
 * bloc source (v0.3.74-dev), toujours derrière une
 * confirmation résumée nommant la source. Avant : bouton
 * discret au milieu du bloc, suppression immédiate sans
 * confirmation, aucun accès depuis Appareils si la source
 * était en échec ou inactive.
 */
@Composable
internal fun DeleteSourceSection(
    label: String,
    kindLabel: String,
    onDelete: () -> Unit,
    buttonText: String = "Supprimer cette source",
    title: String = deleteSourceTitle(label),
    summary: String = deleteSourceSummary(label, kindLabel),
    confirmText: String = "Supprimer",
) {
    var confirm by remember(label, kindLabel) {
        mutableStateOf(false)
    }
    Spacer(Modifier.height(12.dp))
    GhostButton(
        text = buttonText,
        compact = true,
        onClick = { confirm = true },
        modifier = Modifier.fillMaxWidth(),
        contentColor = IsyColors.Error,
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = IsyColors.Surface,
            title = {
                Text(title, color = IsyColors.TextPrimary)
            },
            text = {
                Text(
                    summary,
                    color = IsyColors.TextSecondary,
                )
            },
            confirmButton = {
                AccentButton(
                    text = confirmText,
                    compact = true,
                    onClick = {
                        confirm = false
                        onDelete()
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { confirm = false },
                )
            },
        )
    }
}
