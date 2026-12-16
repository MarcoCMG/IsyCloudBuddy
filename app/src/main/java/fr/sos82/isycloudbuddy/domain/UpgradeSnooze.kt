package fr.sos82.isycloudbuddy.domain

/**
 * « Oublier pour la journée » (v0.3.46-dev) : une alerte
 * récurrente (mise à jour firmware disponible) masquée le
 * jour même réapparaît le lendemain si elle est toujours
 * vraie. Clé persistée = "AAAA-MM-JJ|deviceId" ; seule la
 * date du jour compte, les anciennes clés sont ignorées.
 */
object UpgradeSnooze {
    fun key(dateIso: String, deviceId: Long): String =
        "$dateIso|$deviceId"

    fun isSnoozed(
        snoozedKeys: Set<String>,
        dateIso: String,
        deviceId: Long,
    ): Boolean = key(dateIso, deviceId) in snoozedKeys

    /** Ne garde que les clés du jour (ménage à l'écriture). */
    fun prune(
        snoozedKeys: Set<String>,
        dateIso: String,
    ): Set<String> = snoozedKeys.filter {
        it.startsWith("$dateIso|")
    }.toSet()
}
