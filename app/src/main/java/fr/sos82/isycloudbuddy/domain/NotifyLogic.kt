package fr.sos82.isycloudbuddy.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/**
 * Décisions de notification locale : logique pure et testée.
 *
 * Anti-spam : chaque règle est à déclenchement sur transition (l'état
 * précédent est persisté). Une alerte ne se répète pas à chaque cycle ;
 * elle se réarme quand la condition disparaît. Les notifications sont
 * locales (aucun serveur push) : émises lors des rafraîchissements,
 * application ouverte ou en arrière-plan via WorkManager (~15 min).
 */

@Serializable
data class NotificationSettings(
    val enabled: Boolean = false,
    val batteryLow: Boolean = true,
    val batteryFull: Boolean = true,
    val deviceOffline: Boolean = true,
    val tempoRedTomorrow: Boolean = true,
    val evChargeDone: Boolean = true,
    val bigExport: Boolean = false,
    /** Seuil d'export « important », W. */
    val bigExportThresholdW: Int = 3000,
    /**
     * Surveillance renforcée (v0.3.15, optionnelle, désactivée
     * par défaut) : service de premier plan, alertes évaluées à
     * chaque relevé au lieu du cycle ~15 min.
     */
    val enhancedMonitoring: Boolean = false,
    /**
     * Alertes micro-onduleurs seulement en journée (v0.3.27,
     * activé par défaut) : un micro-onduleur se déconnecte en
     * fin de production, c'est normal ; l'alerte hors ligne
     * n'est émise que pendant la fenêtre de production
     * attendue (lever/coucher + marge, ou repli horaire dit
     * dans les Réglages). Désactivé = alerte à toute heure.
     */
    val microOfflineDaytimeOnly: Boolean = true,
    /** Alarme Titan locale (registre 8100) signalée à l'apparition. */
    val titanAlarm: Boolean = true,
)

/** État persisté entre deux évaluations (anti-répétition). */
@Serializable
data class NotificationState(
    val batteryLowActive: Boolean = false,
    val batteryFullActive: Boolean = false,
    /** Appareils déjà signalés hors ligne (deviceId). */
    val offlineDeviceIds: Set<Long> = emptySet(),
    /** Dernière date Tempo rouge « demain » déjà annoncée (ISO). */
    val tempoRedAnnouncedFor: String? = null,
    /** Borne en charge au relevé précédent (puissance > seuil). */
    val evCharging: Boolean = false,
    /** Début de l'export important en cours (epoch ms), sinon null. */
    val bigExportSinceMs: Long? = null,
    val bigExportNotified: Boolean = false,
    /** Dernier code alarme Titan signalé par Titan (deviceId → code). */
    val titanAlarmCodes: Map<String, Int> = emptyMap(),
)

data class NotificationEvent(
    /** Identifiant stable de la règle (pour l'id de notification). */
    val ruleId: String,
    val title: String,
    val body: String,
)

/**
 * Évalue les règles sur un instantané. [tempoTomorrow] : couleur du
 * lendemain si connue ; [tempoTomorrowDate] sa date Tempo.
 * Retourne les événements à notifier et le nouvel état à persister.
 */
fun evaluateNotifications(
    snapshot: Snapshot,
    settings: NotificationSettings,
    previous: NotificationState,
    socLowPercent: Int,
    socHighPercent: Int,
    tempoTomorrow: TempoColor?,
    tempoTomorrowDate: LocalDate?,
    nowMs: Long,
    /** Lever/coucher du jour en minutes, null = repli horaire. */
    sunriseMinute: Int? = null,
    sunsetMinute: Int? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): Pair<List<NotificationEvent>, NotificationState> {
    if (!settings.enabled || snapshot.demo) return emptyList<NotificationEvent>() to previous
    val events = mutableListOf<NotificationEvent>()
    var state = previous
    val station = snapshot.stations.firstOrNull() ?: return events to state
    val live = station.live

    // Batterie basse / pleine : transition uniquement, réarmement à ±2 %.
    // Installation connue (appareils listés) sans batterie :
    // aucune alerte batterie. Liste vide = inconnu, on garde.
    val presence = InstallationPresence.of(station)
    val known = station.devices.isNotEmpty()
    val soc = if (!known || presence.hasBattery) {
        live.batterySocPercent
    } else {
        null
    }
    if (soc != null) {
        val lowNow = soc <= socLowPercent
        if (settings.batteryLow && lowNow && !state.batteryLowActive) {
            events += NotificationEvent(
                "battery_low",
                "Batterie faible",
                "État de charge ${soc.toInt()} % (seuil $socLowPercent %).",
            )
        }
        state = state.copy(
            batteryLowActive = if (soc > socLowPercent + 2) false
            else state.batteryLowActive || lowNow,
        )
        val fullNow = soc >= socHighPercent
        if (settings.batteryFull && fullNow && !state.batteryFullActive) {
            events += NotificationEvent(
                "battery_full",
                "Batterie pleine",
                "État de charge ${soc.toInt()} % (seuil $socHighPercent %).",
            )
        }
        state = state.copy(
            batteryFullActive = if (soc < socHighPercent - 2) false
            else state.batteryFullActive || fullNow,
        )
    }

    // Appareils hors ligne : un message par appareil nouvellement
    // hors ligne. Micro-onduleurs (v0.3.27) : déconnexion normale
    // en fin de production ; si l'option journée est active, pas
    // d'alerte hors fenêtre de production, et l'appareil n'est
    // pas marqué comme signalé : s'il est toujours absent après
    // le début de fenêtre + marge, l'alerte part alors (pas
    // d'alerte rétroactive pour la nuit, pas de silence le matin).
    val nowLocal = LocalDateTime.ofInstant(
        Instant.ofEpochMilli(nowMs), zone,
    )
    val inProduction = SolarTimes.inProductionWindow(
        minuteOfDay = nowLocal.hour * 60 + nowLocal.minute,
        sunriseMinute = sunriseMinute,
        sunsetMinute = sunsetMinute,
    )
    fun alertable(device: Device): Boolean =
        !device.isMicroInverter ||
            !settings.microOfflineDaytimeOnly || inProduction
    val offlineAlertable = station.devices
        .filter { it.onlineState == 0 && alertable(it) }
    if (settings.deviceOffline) {
        offlineAlertable
            .filter { it.deviceId !in state.offlineDeviceIds }
            .forEach { device ->
                events += NotificationEvent(
                    "offline_${device.deviceId}",
                    "Appareil hors ligne",
                    "${device.name} ne répond plus au cloud Isypower.",
                )
            }
    }
    state = state.copy(
        offlineDeviceIds = offlineAlertable
            .map { it.deviceId }.toSet(),
    )

    // Alarme Titan locale (registre 8100, v0.3.27) : notification
    // dédiée à l'apparition ou au changement de code, jamais
    // répétée à chaque lecture ; retour à 0 = réarmement silencieux.
    // Relevé en échec ou registre absent : état conservé tel quel.
    val alarmCodes = state.titanAlarmCodes.toMutableMap()
    snapshot.titanConnectors
        .filter { it.error == null && it.alarmCode != null }
        .forEach { titan ->
            val code = titan.alarmCode!!
            val key = titan.deviceId.toString()
            if (code == 0) {
                alarmCodes.remove(key)
            } else {
                if (settings.titanAlarm && alarmCodes[key] != code) {
                    events += NotificationEvent(
                        "titan_alarm_${titan.deviceId}",
                        "Alarme Titan",
                        "${titan.label} : " +
                            "${TitanAlarm.label(code)} (code $code).",
                    )
                }
                alarmCodes[key] = code
            }
        }
    state = state.copy(titanAlarmCodes = alarmCodes)

    // Jour Tempo rouge demain : annoncé une seule fois par date.
    if (settings.tempoRedTomorrow && tempoTomorrow == TempoColor.RED &&
        tempoTomorrowDate != null &&
        state.tempoRedAnnouncedFor != tempoTomorrowDate.toString()
    ) {
        events += NotificationEvent(
            "tempo_red",
            "Demain : jour Tempo rouge",
            "Pensez à décaler vos usages et à charger la batterie " +
                "pendant vos heures creuses (plages réglées dans " +
                "Contrat et tarifs).",
        )
        state = state.copy(tempoRedAnnouncedFor = tempoTomorrowDate.toString())
    }

    // Borne : fin de charge = puissance > 200 W puis retombée < 50 W.
    val evPower = if (!known || presence.hasEvse) live.evPowerW else null
    if (evPower != null) {
        val chargingNow = evPower > 200.0
        if (settings.evChargeDone && state.evCharging && evPower < 50.0) {
            events += NotificationEvent(
                "ev_done",
                "Charge du véhicule terminée",
                "La borne ne délivre plus de puissance.",
            )
        }
        state = state.copy(
            evCharging = when {
                chargingNow -> true
                evPower < 50.0 -> false
                else -> state.evCharging
            },
        )
    }

    // Export important prolongé : > seuil pendant au moins 30 minutes.
    val exportW = live.gridPowerW?.let { if (it < 0) -it else 0.0 }
    if (exportW != null) {
        if (exportW >= settings.bigExportThresholdW) {
            val since = state.bigExportSinceMs ?: nowMs
            if (settings.bigExport && !state.bigExportNotified &&
                nowMs - since >= 30 * 60_000L
            ) {
                events += NotificationEvent(
                    "big_export",
                    "Export important en cours",
                    "Vous injectez environ ${exportW.toInt()} W depuis " +
                        "plus de 30 minutes : un usage décalé pourrait " +
                        "en profiter.",
                )
                state = state.copy(bigExportSinceMs = since, bigExportNotified = true)
            } else {
                state = state.copy(bigExportSinceMs = since)
            }
        } else {
            state = state.copy(bigExportSinceMs = null, bigExportNotified = false)
        }
    }

    return events to state
}
