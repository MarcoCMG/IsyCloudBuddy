package fr.sos82.isycloudbuddy.domain

/**
 * v0.3.65-dev : carte « Mises à jour des appareils Isypower » en
 * fin d'Accueil. Lecture seule (api/v3/device/upgrade déjà lue au
 * lancement, aucun déclenchement), chaque appareil existant avec
 * son état et sa version actuelle si la source la fournit.
 * Appareil absent ou état non remonté : aucune mention.
 */
data class FirmwareLine(
    val name: String,
    /** Version actuelle discrète, null si non fournie. */
    val version: String?,
    val updateAvailable: Boolean,
) {
    val stateLabel: String
        get() = if (updateAvailable) {
            "Mise à jour disponible"
        } else {
            "À jour"
        }
}

fun firmwareLines(devices: List<Device>): List<FirmwareLine> =
    devices.mapNotNull { device ->
        val available = device.upgradeAvailable ?: return@mapNotNull null
        FirmwareLine(
            name = device.name,
            version = device.softwareVersion?.trim()
                ?.takeIf { it.isNotEmpty() },
            updateAvailable = available,
        )
    }

fun firmwareSummary(lines: List<FirmwareLine>): String? {
    if (lines.isEmpty()) return null
    val count = lines.count { it.updateAvailable }
    return if (count == 0) {
        "Aucune nouvelle mise à jour"
    } else {
        "Mise à jour disponible pour $count appareil(s)"
    }
}
