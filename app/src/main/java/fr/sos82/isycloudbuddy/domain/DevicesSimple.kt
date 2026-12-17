package fr.sos82.isycloudbuddy.domain

import kotlin.math.roundToInt

/**
 * Appareils en mode Simple (v0.3.76-dev) : lignes compactes
 * comme les autres appareils, couleur d'alerte sur le petit
 * module, valeur Wi-Fi à côté de l'icône, état hors ligne
 * explicite pour un micro-onduleur Deye sans mesure actuelle.
 * L'Expert garde le détail complet ; aucun chiffre n'est
 * inventé quand la source ne remonte rien.
 */
enum class DeviceAlertLevel { NONE, WARNING, ERROR }

/** Hors ligne = alerte franche ; mise à jour = simple vigilance. */
fun deviceAlertLevel(
    onlineState: Int?,
    upgradeAvailable: Boolean?,
): DeviceAlertLevel = when {
    onlineState == 0 -> DeviceAlertLevel.ERROR
    upgradeAvailable == true -> DeviceAlertLevel.WARNING
    else -> DeviceAlertLevel.NONE
}

/**
 * Libellé RSSI à côté de l'icône Wi-Fi, ou null si la valeur
 * n'est pas plausible (0 ou positive = non remontée, jamais
 * affichée comme une mesure).
 */
fun wifiRssiLabel(rssiDbm: Double?): String? {
    if (rssiDbm == null || rssiDbm >= 0.0 || rssiDbm < -120.0) {
        return null
    }
    return "${rssiDbm.roundToInt()} dBm"
}

enum class PvSimpleState { OK, OFFLINE, INACTIVE, NO_DATA, NO_INVERTER }

/**
 * État simple d'une source PV : une lecture en échec est un
 * hors ligne explicite, pas une liste vide muette.
 */
fun pvSimpleState(
    enabled: Boolean,
    hasData: Boolean,
    error: String?,
    inverterCount: Int,
): PvSimpleState = when {
    !enabled -> PvSimpleState.INACTIVE
    error != null -> PvSimpleState.OFFLINE
    !hasData -> PvSimpleState.NO_DATA
    inverterCount == 0 -> PvSimpleState.NO_INVERTER
    else -> PvSimpleState.OK
}

/**
 * Dernière lecture connue, ou l'absence dite honnêtement.
 * [clockText] est l'heure déjà formatée par l'interface.
 */
fun lastReadingLabel(fetchedAtMs: Long, clockText: String): String =
    if (fetchedAtMs > 0L) {
        "dernière lecture $clockText"
    } else {
        "aucune lecture connue"
    }

/** Sous-titre simple d'une source PV en alerte ou sans mesure. */
fun pvSimpleAlertSubtitle(
    kindLabel: String,
    state: PvSimpleState,
    fetchedAtMs: Long,
    clockText: String,
): String {
    val stateText = when (state) {
        PvSimpleState.OFFLINE -> "Hors ligne"
        PvSimpleState.INACTIVE -> "Inactive"
        PvSimpleState.NO_DATA -> "Aucun relevé"
        PvSimpleState.NO_INVERTER -> "Aucun micro-onduleur remonté"
        PvSimpleState.OK -> "En ligne"
    }
    return "$kindLabel · $stateText · " +
        lastReadingLabel(fetchedAtMs, clockText)
}

/** Niveau d'alerte du petit module selon l'état simple PV. */
fun pvSimpleAlertLevel(state: PvSimpleState): DeviceAlertLevel =
    when (state) {
        PvSimpleState.OFFLINE -> DeviceAlertLevel.ERROR
        PvSimpleState.INACTIVE,
        PvSimpleState.NO_DATA,
        PvSimpleState.NO_INVERTER,
        -> DeviceAlertLevel.WARNING
        PvSimpleState.OK -> DeviceAlertLevel.NONE
    }
