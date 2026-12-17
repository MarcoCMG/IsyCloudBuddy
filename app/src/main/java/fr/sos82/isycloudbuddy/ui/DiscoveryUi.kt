package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.DetectedDevice
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.isAlreadyConfigured
import fr.sos82.isycloudbuddy.provider.discovery.NetworkScanner
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Section « Détecter sur le réseau » (v0.3.9), réutilisée dans la
 * fenêtre Ajouter un appareil et dans chaque formulaire local.
 * Le scan ne part que sur appui explicite, reste sur le réseau
 * local, est annulable, et la saisie manuelle reste toujours
 * possible. Toucher un résultat appelle [onPick] (pré-remplissage
 * + test de connexion par le formulaire).
 */
@Composable
fun DiscoverySection(
    configuredHosts: Collection<String>,
    onPick: (DetectedDevice) -> Unit,
    filterKinds: Set<DetectedKind>? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<NetworkScanner.Progress?>(null) }
    var finished by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    val scanning = job?.isActive == true
    val found = progress?.found
        ?.filter { filterKinds == null || it.kind in filterKinds }
        ?: emptyList()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!scanning) {
            GhostButton(
                text = if (finished) {
                    "Relancer la détection sur le réseau"
                } else {
                    "Détecter sur le réseau"
                },
                compact = true,
                onClick = {
                    finished = false
                    message = null
                    progress = null
                    job = scope.launch {
                        try {
                            when (
                                val outcome = NetworkScanner.discover(context) {
                                    progress = it
                                }
                            ) {
                                is NetworkScanner.Outcome.Done -> {
                                    finished = true
                                }
                                is NetworkScanner.Outcome.NoLocalNetwork -> {
                                    finished = true
                                    message = outcome.message
                                }
                            }
                        } catch (e: CancellationException) {
                            message = "Détection annulée. Vous pouvez " +
                                "la relancer ou saisir l'adresse " +
                                "manuellement."
                            finished = true
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Recherche mDNS et scan de votre réseau local " +
                    "uniquement, sur votre demande : rien n'est " +
                    "envoyé à l'extérieur, aucune commande n'est " +
                    "adressée aux appareils.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = IsyColors.Accent,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    progress?.phase ?: "Recherche en cours…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
            progress?.fraction?.let { fraction ->
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    color = IsyColors.Accent,
                    trackColor = IsyColors.Border,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GhostButton(
                text = "Annuler la détection",
                compact = true,
                onClick = { job?.cancel() },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
        }

        found.forEach { device ->
            val already = isAlreadyConfigured(device.ip, configuredHosts)
            DetectedDeviceRow(
                device = device,
                alreadyAdded = already,
                onClick = if (already) null else ({ onPick(device) }),
            )
        }

        if (finished && !scanning && found.isEmpty() && message == null) {
            Text(
                "Aucun appareil reconnu sur ce réseau. Vérifiez que " +
                    "le téléphone est sur le même Wi-Fi que vos " +
                    "appareils (pas de réseau invité ni d'isolation " +
                    "client activée sur la box), que l'API locale est " +
                    "activée quand elle est requise (MR1, Titan), " +
                    "puis réessayez — ou saisissez l'adresse " +
                    "manuellement ci-dessous.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DetectedDeviceRow(
    device: DetectedDevice,
    alreadyAdded: Boolean,
    onClick: (() -> Unit)?,
) {
    val (icon, color) = detectedIcon(device.kind)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(IsyColors.Surface)
            .border(1.dp, IsyColors.Border, RoundedCornerShape(16.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable { onClick() }
                } else {
                    Modifier
                },
            )
            .alpha(if (alreadyAdded) 0.55f else 1f)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                device.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    device.kind.label,
                    "${device.ip}:${device.port}",
                    device.detail,
                    if (alreadyAdded) "déjà ajouté" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (alreadyAdded) {
                    IsyColors.TextSecondary
                } else {
                    IsyColors.AccentGreen
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!alreadyAdded) {
            Icon(
                Icons.Filled.Search,
                contentDescription = "Utiliser cette adresse",
                tint = IsyColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun detectedIcon(kind: DetectedKind): Pair<ImageVector, Color> =
    when (kind) {
        DetectedKind.SHELLY ->
            Icons.Filled.ElectricMeter to IsyColors.Accent
        DetectedKind.OPENDTU ->
            Icons.Filled.Wifi to IsyColors.AccentGreen
        DetectedKind.TITAN ->
            Icons.Filled.BatteryChargingFull to IsyColors.AccentGreen
        DetectedKind.MR1 ->
            Icons.Filled.ElectricMeter to IsyColors.Solar
        DetectedKind.DEYE_LOGGER ->
            Icons.Filled.SolarPower to IsyColors.Solar
        DetectedKind.ENPHASE ->
            Icons.Filled.Wifi to IsyColors.Solar
        DetectedKind.F1ATB ->
            Icons.Filled.WaterDrop to IsyColors.Solar
        DetectedKind.HOYMILES_WIFI ->
            Icons.Filled.Wifi to IsyColors.AccentGreen
    }

/** Adresses locales déjà configurées (toutes sources), pour griser
 *  les appareils détectés déjà ajoutés. */
fun UiState.configuredLocalHosts(): List<String> =
    pvSources.mapNotNull { it.host } +
        meterSources.mapNotNull { it.host } +
        titanConfigs.map { it.host } +
        f1atbConfigs.map { it.host }
