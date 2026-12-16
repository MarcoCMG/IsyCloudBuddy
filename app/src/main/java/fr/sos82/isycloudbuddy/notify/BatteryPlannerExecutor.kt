package fr.sos82.isycloudbuddy.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.BatteryPlannerEngine
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.NotificationEvent
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.PlannerConditionKind
import fr.sos82.isycloudbuddy.domain.PlannerDesired
import fr.sos82.isycloudbuddy.domain.PlannerJournalEntry
import fr.sos82.isycloudbuddy.domain.PlannerReliability
import fr.sos82.isycloudbuddy.domain.PlannerState
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Exécution du planificateur batteries (v0.3.27, durci v0.3.28).
 *
 * Évalué à chaque synchronisation d'arrière-plan (filet périodique
 * ~15 min), à la prochaine échéance de règle — alarme exacte si
 * l'utilisateur l'a autorisée, sinon travail différé WorkManager
 * (repli dit dans l'app) — et à chaque enregistrement/activation
 * de règle dans l'app ouverte. Après redémarrage ou coupure, les
 * règles sont réarmées et une échéance manquée est journalisée
 * honnêtement, sans action rétroactive : seul l'état actuel est
 * évalué.
 *
 * Garde-fous : aucune action sans règle créée et activée par
 * l'utilisateur ; suspension globale respectée ; même action
 * jamais renvoyée tant que sa signature ne change pas ; échecs
 * bornés à [BatteryPlannerEngine.MAX_FAILURES] tentatives par
 * action, puis journal + notification, sans boucle ; puissances
 * bornées par les limites connues de la batterie ; mode
 * Intelligent seulement si un compteur intelligent est présent,
 * sinon veille manuelle journalisée.
 */
object BatteryPlannerExecutor {

    private const val UNIQUE_NAME = "isy_battery_planner_next"

    /**
     * Évalue les règles sur [snapshot] et applique les changements.
     * Sans compte Isypower : ne fait rien (lecture seule locale).
     * Retourne l'état persisté après évaluation.
     */
    suspend fun evaluate(
        context: Context,
        store: SecureStore,
        snapshot: Snapshot?,
    ): PlannerState {
        var state = store.loadPlannerState()
        val credentials = store.loadCredentials()
        if (credentials == null || snapshot == null) {
            scheduleNext(context, state, store)
            return state
        }
        // Échéance manquée (téléphone éteint, coupure, arrêt de
        // force) : journalisée une fois, puis évaluation de
        // l'état actuel uniquement — jamais de rattrapage
        // rétroactif d'une plage déjà terminée.
        val nowMs = System.currentTimeMillis()
        val missed = PlannerReliability.missedDeadlineMs(
            nextDeadlineMs = state.nextDeadlineMs,
            lastEvaluatedMs = state.lastEvaluatedMs,
            nowMs = nowMs,
        )
        if (missed != null &&
            (state.hasEnabledRules || state.applied.isNotEmpty())
        ) {
            val missedText = LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(missed),
                ZoneId.systemDefault(),
            ).format(
                java.time.format.DateTimeFormatter.ofPattern(
                    "d MMM 'à' H 'h' mm", java.util.Locale.FRENCH,
                ),
            )
            state = BatteryPlannerEngine.appendJournal(
                state.copy(nextDeadlineMs = 0L),
                PlannerJournalEntry(
                    atMs = nowMs,
                    ruleName = "Planificateur",
                    batteryName = "—",
                    actionLabel = "Échéance manquée",
                    success = false,
                    detail = "L'échéance du $missedText n'a pas " +
                        "pu être évaluée (téléphone éteint ou " +
                        "application arrêtée). Aucune action " +
                        "rétroactive : l'état actuel est " +
                        "évalué tel quel.",
                ),
            )
        }
        state = state.copy(lastEvaluatedMs = nowMs)
        if (state.suspended) {
            // Suspension globale : aucune commande, pas même un
            // retour Intelligent. Les batteries restent en l'état.
            scheduleNext(context, state, store)
            return state
        }
        if (state.rules.none { it.enabled } && state.applied.isEmpty()) {
            scheduleNext(context, state, store)
            return state
        }
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val tariff = store.loadTariffSettings()
        val needsTempo = state.rules.any {
            it.enabled && (
                it.conditionKind == PlannerConditionKind.TEMPO_TODAY ||
                    it.conditionKind ==
                    PlannerConditionKind.TEMPO_TOMORROW
                )
        }
        val colors = BackgroundSync.tempoColors(
            store,
            fetchIfNeeded = needsTempo ||
                tariff.contract == ContractType.TEMPO,
        )
        val client = IzyClient(credentials.username, credentials.password)
        val batteries = snapshot.stations
            .flatMap { station ->
                station.devices.filter { it.isBattery }
                    .map { station to it }
            }
        for ((station, battery) in batteries) {
            val serial = battery.serial ?: continue
            val desired = BatteryPlannerEngine.desiredFor(
                serial = serial,
                socPercent = battery.battery?.socPercent
                    ?: battery.socAveragePercent,
                state = state,
                now = now,
                tariff = tariff,
                tempoColors = colors,
                zone = zone,
            )
            val previous = state.applied[serial]
            when {
                desired != null && desired.signature() != previous -> {
                    state = applyDesired(
                        context, client, battery,
                        hasMeter = station.devices.any { it.isMeter },
                        desired = desired,
                        state = state,
                    )
                }
                desired == null && previous != null -> {
                    // Fin de plage : retour Intelligent si la règle
                    // appliquée le prévoyait, sinon on laisse la
                    // batterie dans son état et on oublie la trace.
                    state = if (
                        BatteryPlannerEngine
                            .shouldReturnToIntelligent(previous)
                    ) {
                        applyReturn(
                            context, client, battery,
                            hasMeter = station.devices
                                .any { it.isMeter },
                            state = state,
                        )
                    } else {
                        state.copy(
                            applied = state.applied - serial,
                        )
                    }
                }
            }
        }
        store.savePlannerState(state)
        scheduleNext(context, state, store)
        return state
    }

    private suspend fun applyDesired(
        context: Context,
        client: IzyClient,
        battery: Device,
        hasMeter: Boolean,
        desired: PlannerDesired,
        state: PlannerState,
    ): PlannerState {
        val serial = battery.serial ?: return state
        val signature = desired.signature()
        val failures = state.failures[signature] ?: 0
        if (failures >= BatteryPlannerEngine.MAX_FAILURES) {
            // Déjà journalisé et notifié : on n'insiste plus tant
            // que l'action souhaitée ne change pas.
            return state
        }
        val conflictNote = if (desired.beatenRules > 0) {
            " Priorité appliquée : ${desired.beatenRules} règle(s) " +
                "concurrente(s) écartée(s)."
        } else {
            ""
        }
        return try {
            val detail = sendCommands(client, battery, hasMeter, desired)
            var next = state.copy(
                applied = state.applied + (serial to signature),
                failures = state.failures - signature,
            )
            next = BatteryPlannerEngine.appendJournal(
                next,
                PlannerJournalEntry(
                    atMs = System.currentTimeMillis(),
                    ruleName = desired.rule.name,
                    batteryName = battery.name,
                    actionLabel = desired.actionLabel(),
                    success = true,
                    detail = (desired.note + " " + detail).trim() +
                        conflictNote,
                ),
            )
            next
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val count = failures + 1
            var next = state.copy(
                failures = state.failures + (signature to count),
            )
            val last = count >= BatteryPlannerEngine.MAX_FAILURES
            next = BatteryPlannerEngine.appendJournal(
                next,
                PlannerJournalEntry(
                    atMs = System.currentTimeMillis(),
                    ruleName = desired.rule.name,
                    batteryName = battery.name,
                    actionLabel = desired.actionLabel(),
                    success = false,
                    detail = "Échec $count/" +
                        "${BatteryPlannerEngine.MAX_FAILURES} : " +
                        (e.message ?: "erreur inconnue") +
                        if (last) {
                            ". Abandon jusqu'au prochain changement " +
                                "de règle ou de plage."
                        } else {
                            ". Nouvelle tentative à la prochaine " +
                                "évaluation."
                        },
                ),
            )
            if (last) {
                Notifications.post(
                    context,
                    listOf(
                        NotificationEvent(
                            ruleId = "planner_${desired.rule.id}_$serial",
                            title = "Planification batteries : échec",
                            body = "La règle « ${desired.rule.name} » " +
                                "n'a pas pu être appliquée à " +
                                "${battery.name} après " +
                                "${BatteryPlannerEngine.MAX_FAILURES} " +
                                "tentatives. Détail dans Batteries → " +
                                "Planification.",
                        ),
                    ),
                )
            }
            next
        }
    }

    private suspend fun applyReturn(
        context: Context,
        client: IzyClient,
        battery: Device,
        hasMeter: Boolean,
        state: PlannerState,
    ): PlannerState {
        val serial = battery.serial ?: return state
        return try {
            val detail = sendIntelligentOrStandby(
                client, battery, hasMeter,
            )
            var next = state.copy(applied = state.applied - serial)
            next = BatteryPlannerEngine.appendJournal(
                next,
                PlannerJournalEntry(
                    atMs = System.currentTimeMillis(),
                    ruleName = "Fin de plage",
                    batteryName = battery.name,
                    actionLabel = "Retour Intelligent",
                    success = true,
                    detail = detail,
                ),
            )
            next
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // On garde la trace : la prochaine évaluation réessaiera
            // le retour, sans boucle (cadence d'évaluation bornée).
            BatteryPlannerEngine.appendJournal(
                state,
                PlannerJournalEntry(
                    atMs = System.currentTimeMillis(),
                    ruleName = "Fin de plage",
                    batteryName = battery.name,
                    actionLabel = "Retour Intelligent",
                    success = false,
                    detail = "Échec : " +
                        (e.message ?: "erreur inconnue") +
                        ". Nouvel essai à la prochaine évaluation.",
                ),
            )
        }
    }

    /**
     * Envoie les commandes cloud d'une action. Retourne le détail
     * journalisé (bornage de puissance, repli veille…).
     */
    private suspend fun sendCommands(
        client: IzyClient,
        battery: Device,
        hasMeter: Boolean,
        desired: PlannerDesired,
    ): String {
        val serial = battery.serial
            ?: throw IllegalStateException("Numéro de série absent.")
        val cmd = battery.batteryCmd
        return when (desired.action) {
            PlannerActionKind.INTELLIGENT ->
                sendIntelligentOrStandby(client, battery, hasMeter)
            PlannerActionKind.STANDBY -> {
                client.setBatteryMode(serial, 1)
                client.setBatteryManualModeValue(serial, 0, 0)
                "Veille manuelle."
            }
            PlannerActionKind.CHARGE -> {
                val limit = cmd?.maxChargePowerW
                    ?: EnergyMath.batteryMaxPowerLimitW(
                        battery.clusterMode, cmd?.batteryCount ?: 1,
                    )
                val power = desired.powerW.coerceIn(0, limit)
                client.setBatteryMode(serial, 1)
                client.setBatteryManualModeValue(serial, 1, power)
                if (power < desired.powerW) {
                    "Puissance bornée à $power W " +
                        "(limite de la batterie)."
                } else {
                    "Charge manuelle $power W jusqu'à " +
                        "${desired.targetSocPercent} %."
                }
            }
            PlannerActionKind.DISCHARGE -> {
                val limit = cmd?.maxDischargePowerW
                    ?: EnergyMath.batteryMaxPowerLimitW(
                        battery.clusterMode, cmd?.batteryCount ?: 1,
                    )
                val power = desired.powerW.coerceIn(0, limit)
                client.setBatteryMode(serial, 1)
                client.setBatteryManualModeValue(serial, 2, power)
                if (power < desired.powerW) {
                    "Puissance bornée à $power W " +
                        "(limite de la batterie)."
                } else {
                    "Décharge manuelle $power W jusqu'à " +
                        "${desired.targetSocPercent} %."
                }
            }
            PlannerActionKind.MIN_SOC -> {
                val value = desired.minSocPercent.coerceIn(5, 100)
                client.setBatteryMinSoc(serial, value)
                "Niveau min de décharge réglé à $value %."
            }
        }
    }

    private suspend fun sendIntelligentOrStandby(
        client: IzyClient,
        battery: Device,
        hasMeter: Boolean,
    ): String {
        val serial = battery.serial
            ?: throw IllegalStateException("Numéro de série absent.")
        val smartMeter = battery.batteryCmd?.hasMeter == true || hasMeter
        return if (smartMeter) {
            client.setBatteryMode(serial, 0)
            "Mode Intelligent."
        } else {
            client.setBatteryMode(serial, 1)
            client.setBatteryManualModeValue(serial, 0, 0)
            "Aucun compteur intelligent détecté : veille " +
                "manuelle à la place du mode Intelligent."
        }
    }

    /**
     * L'utilisateur a-t-il autorisé les alarmes exactes ?
     * Avant Android 12, aucune autorisation n'est requise.
     * L'interface s'en sert pour dire honnêtement si le réveil
     * à l'échéance sera exact ou différé.
     */
    fun exactAlarmAllowed(context: Context): Boolean {
        val manager = context.getSystemService(AlarmManager::class.java)
        val canSchedule = if (Build.VERSION.SDK_INT >= 31) {
            manager?.canScheduleExactAlarms() == true
        } else {
            true
        }
        return PlannerReliability.exactAlarmUsable(
            Build.VERSION.SDK_INT, canSchedule,
        )
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, PlannerAlarmReceiver::class.java)
                .setAction(ACTION_PLANNER_ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Programme l'évaluation à la prochaine échéance de règle :
     * alarme exacte si autorisée (réveil à la minute), travail
     * différé WorkManager dans tous les cas comme filet, et
     * filet périodique ~15 min de RefreshWorker pour les
     * cibles SOC atteintes entre deux échéances. L'échéance
     * armée est persistée pour détecter un manquement après
     * redémarrage ou coupure.
     */
    suspend fun scheduleNext(
        context: Context,
        state: PlannerState,
        store: SecureStore,
    ) {
        val workManager = WorkManager.getInstance(context)
        val tariff = store.loadTariffSettings()
        val next = BatteryPlannerEngine.nextTransition(
            state, LocalDateTime.now(), tariff,
        )
        val alarmManager =
            context.getSystemService(AlarmManager::class.java)
        if (next == null || store.loadCredentials() == null) {
            workManager.cancelUniqueWork(UNIQUE_NAME)
            alarmManager?.cancel(alarmPendingIntent(context))
            val stored = store.loadPlannerState()
            if (stored.nextDeadlineMs != 0L) {
                store.savePlannerState(
                    stored.copy(nextDeadlineMs = 0L),
                )
            }
            return
        }
        val zone = ZoneId.systemDefault()
        val triggerMs = next.atZone(zone).toInstant().toEpochMilli()
        val stored = store.loadPlannerState()
        if (stored.nextDeadlineMs != triggerMs) {
            store.savePlannerState(
                stored.copy(nextDeadlineMs = triggerMs),
            )
        }
        if (exactAlarmAllowed(context)) {
            try {
                alarmManager?.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerMs,
                    alarmPendingIntent(context),
                )
            } catch (e: SecurityException) {
                // Autorisation retirée entre le contrôle et
                // l'armement : le filet WorkManager ci-dessous
                // prend le relais, l'app le dira.
            }
        } else {
            alarmManager?.cancel(alarmPendingIntent(context))
        }
        val delayMs = (triggerMs - System.currentTimeMillis())
            .coerceAtLeast(1_000L)
        val request = OneTimeWorkRequestBuilder<BatteryPlannerWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        workManager.enqueueUniqueWork(
            UNIQUE_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    const val ACTION_PLANNER_ALARM =
        "fr.sos82.isycloudbuddy.PLANNER_ALARM"
    private const val ALARM_REQUEST_CODE = 4716
}

/**
 * Réveil du planificateur : alarme exacte à l'échéance, ou
 * changement d'heure/fuseau (réarmement + évaluation de l'état
 * actuel). La synchronisation complète évalue les règles et
 * réarme la prochaine échéance.
 */
class PlannerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.Dispatchers.IO,
        ).launch {
            try {
                BackgroundSync.syncOnce(context)
            } catch (e: Exception) {
                // Réseau absent au réveil : réarmer quand même la
                // prochaine échéance, le filet périodique
                // réévaluera ; un manquement prolongé sera
                // journalisé à la reprise.
                try {
                    val store = SecureStore(context)
                    BatteryPlannerExecutor.scheduleNext(
                        context, store.loadPlannerState(), store,
                    )
                } catch (ignored: Exception) {
                    // Rien de plus à faire ici.
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Réveil à l'échéance d'une règle : synchronisation complète. */
class BatteryPlannerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            BackgroundSync.syncOnce(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Pas de Result.retry en boucle : le filet périodique
            // et la prochaine échéance réévalueront.
            Result.success()
        }
    }
}
