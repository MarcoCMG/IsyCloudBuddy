package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.BuildConfig
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import fr.sos82.isycloudbuddy.update.UpdateManager

/**
 * Interface de la mise à jour testeurs (builds debug uniquement).
 * Rien ne s'affiche si BuildConfig.TESTER_UPDATES est faux
 * (release Play Store) : ni bande, ni carte du Guide.
 */

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "taille inconnue"
    bytes >= 1_000_000 -> "%.1f Mo".format(bytes / 1_000_000.0)
        .replace('.', ',')
    else -> "${bytes / 1000} ko"
}

/**
 * Bande discrète en tête de l'application quand une version
 * testeurs supérieure est disponible. Téléchargement et
 * installation uniquement sur appui explicite.
 */
@Composable
fun UpdateBanner(manager: UpdateManager, expertMode: Boolean) {
    if (!BuildConfig.TESTER_UPDATES) return
    val state by manager.state.collectAsState()
    var showInstallHelp by remember { mutableStateOf(false) }

    when (val current = state) {
        // Bande masquée par « Plus tard » : la pastille du titre
        // et la carte du Guide restent (v0.3.22).
        is UpdateManager.State.Available -> if (!current.bannerSnoozed) {
            Spacer(Modifier.height(8.dp))
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Version ${current.candidate.version} disponible " +
                        "(installée : ${BuildConfig.VERSION_NAME})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                )
                Text(
                    "Version testeurs depuis le GitHub du " +
                        "développeur, ${formatSize(current.candidate.sizeBytes)}. " +
                        "Rien n'est téléchargé sans votre appui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                if (expertMode && current.candidate.sha256Url == null) {
                    Text(
                        "Expert : aucun fichier .sha256 compagnon " +
                            "n'est déposé pour cet APK, l'empreinte " +
                            "ne pourra pas être vérifiée (taille " +
                            "contrôlée, signature exigée par Android).",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Warning,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccentButton(
                        text = "Télécharger",
                        compact = true,
                        onClick = { manager.download() },
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        text = "Plus tard",
                        compact = true,
                        onClick = { manager.snooze() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        is UpdateManager.State.Downloading -> {
            Spacer(Modifier.height(8.dp))
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Téléchargement de la version " +
                        "${current.candidate.version}…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                val progress = current.progress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = IsyColors.Accent,
                        trackColor = IsyColors.SurfaceElevated,
                    )
                    Text(
                        "${(progress * 100).toInt()} %",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = IsyColors.Accent,
                        trackColor = IsyColors.SurfaceElevated,
                    )
                }
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { manager.cancelDownload() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        is UpdateManager.State.ReadyToInstall -> if (!current.bannerSnoozed) {
            Spacer(Modifier.height(8.dp))
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Version ${current.candidate.version} prête " +
                        "à installer",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                )
                Text(
                    if (current.shaVerified) {
                        "Empreinte SHA-256 vérifiée. L'installation " +
                            "se fera par-dessus, vos données et " +
                            "identifiants sont conservés."
                    } else {
                        "Taille vérifiée ; pas d'empreinte SHA-256 " +
                            "déposée pour cet APK. L'installation se " +
                            "fera par-dessus, vos données et " +
                            "identifiants sont conservés."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccentButton(
                        text = "Installer",
                        compact = true,
                        onClick = {
                            if (manager.canInstall()) {
                                manager.install()
                            } else {
                                showInstallHelp = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        text = "Plus tard",
                        compact = true,
                        onClick = { manager.snoozeReady() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        is UpdateManager.State.Failed -> {
            Spacer(Modifier.height(8.dp))
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    current.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Error,
                )
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = "Fermer",
                    compact = true,
                    onClick = { manager.dismissMessage() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        else -> Unit
    }

    if (showInstallHelp) {
        AlertDialog(
            onDismissRequest = { showInstallHelp = false },
            containerColor = IsyColors.Surface,
            title = {
                Text(
                    "Autoriser l'installation",
                    color = IsyColors.TextPrimary,
                )
            },
            text = {
                Text(
                    "Android va vous demander d'autoriser " +
                        "IsyCloudBuddy à installer des applications " +
                        "depuis cette source. C'est nécessaire pour " +
                        "installer la version testeurs téléchargée " +
                        "depuis GitHub, et seulement elle : activez " +
                        "l'autorisation, revenez dans l'application, " +
                        "puis touchez de nouveau « Installer ». " +
                        "Vous pourrez retirer cette autorisation à " +
                        "tout moment dans les réglages Android.",
                    color = IsyColors.TextSecondary,
                )
            },
            confirmButton = {
                AccentButton(
                    text = "Ouvrir le réglage",
                    compact = true,
                    onClick = {
                        showInstallHelp = false
                        manager.openInstallPermissionSettings()
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { showInstallHelp = false },
                )
            },
        )
    }
}

/** Carte en tête du Guide et à propos (v0.3.21) :
 * version installée, interrupteur auto, vérification manuelle
 * et actions télécharger / installer, sans quitter le guide. */
@Composable
fun UpdateGuideCard(manager: UpdateManager, expertMode: Boolean) {
    if (!BuildConfig.TESTER_UPDATES) return
    val state by manager.state.collectAsState()
    val autoEnabled by manager.autoEnabled.collectAsState()
    val autoDiagnostic by manager.autoDiagnostic.collectAsState()
    var showInstallHelp by remember { mutableStateOf(false) }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.Refresh,
            "Mises à jour testeurs",
            IsyColors.Accent,
        )
        Text(
            "Version installée : ${BuildConfig.VERSION_NAME}. " +
                "Les versions testeurs sont déposées sur le GitHub " +
                "du développeur (dossier download). La vérification " +
                "ne contacte que GitHub, sans identifiant ; rien " +
                "n'est téléchargé ni installé sans votre appui. " +
                "Cette fonction n'existe que dans la version " +
                "testeurs, pas dans la version du Play Store.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Vérification automatique (au retour dans l'application)",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = autoEnabled,
                onCheckedChange = { manager.setAutoEnabled(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
        }
        Spacer(Modifier.height(10.dp))
        val checking = state is UpdateManager.State.Checking
        val downloading = state is UpdateManager.State.Downloading
        AccentButton(
            text = if (checking) {
                "Vérification en cours…"
            } else {
                "Vérifier les mises à jour"
            },
            compact = true,
            enabled = !checking && !downloading,
            onClick = { manager.checkManually() },
            modifier = Modifier.fillMaxWidth(),
        )
        when (val current = state) {
            is UpdateManager.State.UpToDate -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Vous êtes à jour" +
                        (current.latestSeen?.let {
                            " (dernière version déposée : $it)"
                        } ?: "") + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            is UpdateManager.State.Available -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Version ${current.candidate.version} " +
                        "disponible (installée : " +
                        "${BuildConfig.VERSION_NAME}), " +
                        formatSize(current.candidate.sizeBytes) +
                        ". Rien n'est téléchargé sans votre appui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextPrimary,
                )
                if (expertMode &&
                    current.candidate.sha256Url == null
                ) {
                    Text(
                        "Expert : aucun fichier .sha256 " +
                            "compagnon déposé pour cet APK, " +
                            "l'empreinte ne pourra pas être " +
                            "vérifiée (taille contrôlée, " +
                            "signature exigée par Android).",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.Warning,
                    )
                }
                Spacer(Modifier.height(10.dp))
                AccentButton(
                    text = "Télécharger la version " +
                        current.candidate.version,
                    compact = true,
                    onClick = { manager.download() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateManager.State.Downloading -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Téléchargement de la version " +
                        "${current.candidate.version}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                val progress = current.progress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = IsyColors.Accent,
                        trackColor = IsyColors.SurfaceElevated,
                    )
                    Text(
                        "${(progress * 100).toInt()} %",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = IsyColors.Accent,
                        trackColor = IsyColors.SurfaceElevated,
                    )
                }
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "Annuler le téléchargement",
                    compact = true,
                    onClick = { manager.cancelDownload() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateManager.State.ReadyToInstall -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Version ${current.candidate.version} " +
                        "prête à installer. " +
                        if (current.shaVerified) {
                            "Empreinte SHA-256 vérifiée. "
                        } else {
                            "Taille vérifiée ; pas " +
                                "d'empreinte SHA-256 déposée. "
                        } +
                        "Installation par-dessus, données et " +
                        "identifiants conservés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextPrimary,
                )
                Spacer(Modifier.height(10.dp))
                AccentButton(
                    text = "Installer la version " +
                        current.candidate.version,
                    compact = true,
                    onClick = {
                        if (manager.canInstall()) {
                            manager.install()
                        } else {
                            showInstallHelp = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is UpdateManager.State.Failed -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    current.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Error,
                )
            }
            else -> Unit
        }
        if (expertMode) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Expert : source api.github.com, dossier " +
                    "MarcoCMG/IsyCloudBuddy/download (branche " +
                    "main). Si un fichier .sha256 compagnon est " +
                    "déposé à côté de l'APK, l'empreinte est " +
                    "vérifiée avant installation ; sinon seule la " +
                    "taille est contrôlée, Android exigeant de " +
                    "toute façon la même signature.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            val diag = autoDiagnostic
            Text(
                "Expert — diagnostic automatique : " + if (diag == null) {
                    "aucun contrôle automatique journalisé pour " +
                        "le moment (lancez l'application à froid)."
                } else {
                    val heure = java.text.SimpleDateFormat(
                        "dd/MM HH:mm:ss", java.util.Locale.FRANCE,
                    ).format(java.util.Date(diag.atMs))
                    "$heure, déclencheur « ${diag.trigger} », " +
                        "décision : ${diag.decision}, " +
                        "résultat : ${diag.outcome}."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
    if (showInstallHelp) {
        AlertDialog(
            onDismissRequest = { showInstallHelp = false },
            containerColor = IsyColors.Surface,
            title = {
                Text(
                    "Autoriser l'installation",
                    color = IsyColors.TextPrimary,
                )
            },
            text = {
                Text(
                    "Android va vous demander d'autoriser " +
                        "IsyCloudBuddy à installer des " +
                        "applications depuis cette source. " +
                        "C'est nécessaire pour installer la " +
                        "version testeurs téléchargée depuis " +
                        "GitHub, et seulement elle : activez " +
                        "l'autorisation, revenez dans " +
                        "l'application, puis touchez de " +
                        "nouveau « Installer ». Vous pourrez " +
                        "retirer cette autorisation à tout " +
                        "moment dans les réglages Android.",
                    color = IsyColors.TextSecondary,
                )
            },
            confirmButton = {
                AccentButton(
                    text = "Ouvrir le réglage",
                    compact = true,
                    onClick = {
                        showInstallHelp = false
                        manager.openInstallPermissionSettings()
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = "Annuler",
                    compact = true,
                    onClick = { showInstallHelp = false },
                )
            },
        )
    }
}
