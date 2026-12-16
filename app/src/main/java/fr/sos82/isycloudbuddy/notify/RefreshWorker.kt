package fr.sos82.isycloudbuddy.notify

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.sos82.isycloudbuddy.data.ExternalApi
import fr.sos82.isycloudbuddy.provider.isypower.IsypowerProvider
import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.provider.PvSourcesSync
import fr.sos82.isycloudbuddy.domain.applyGridMeter
import fr.sos82.isycloudbuddy.provider.MeterSourcesSync
import fr.sos82.isycloudbuddy.domain.TitanCadence
import fr.sos82.isycloudbuddy.domain.applyTitanLocal
import fr.sos82.isycloudbuddy.domain.LOCAL_STATION_ID
import fr.sos82.isycloudbuddy.domain.buildStandaloneSnapshot
import fr.sos82.isycloudbuddy.provider.TitanLocalSync
import fr.sos82.isycloudbuddy.domain.evaluateNotifications
import fr.sos82.isycloudbuddy.domain.evaluateTempoAlert
import fr.sos82.isycloudbuddy.domain.markNotified
import fr.sos82.isycloudbuddy.domain.tempoAlertNeedsPrograms
import fr.sos82.isycloudbuddy.domain.tempoAlertNotification
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.widget.WidgetData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Rafraîchissement d'arrière-plan (WorkManager, ~15 min, réseau requis) :
 * alimente le widget, l'historique local (relevé des coûts HP/HC/Tempo),
 * les couleurs Tempo, la prévision solaire et les notifications locales,
 * application fermée comprise. Aucune donnée ne part ailleurs que vers
 * le cloud Isypower (compte de l'utilisateur) et, si activés, les
 * services publics Tempo/Open-Meteo sans identifiant.
 */
class RefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            BackgroundSync.syncOnce(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "isy_background_refresh"

        /**
         * Planifie le rafraîchissement si une fonction en a besoin :
         * notifications, widget posé, contrat HP/HC ou Tempo (relevé
         * local), prévision solaire. Sinon, annule.
         */
        suspend fun updateSchedule(context: Context) {
            val store = SecureStore(context)
            val needed = (store.loadCredentials() != null ||
                store.loadStandalone()) && (
                store.loadNotificationSettings().enabled ||
                    WidgetData.hasWidget(context) ||
                    store.loadTariffSettings().contract != ContractType.BASE ||
                    store.loadForecastSettings().isConfigured ||
                    // Planificateur batteries (v0.3.27) : filet
                    // périodique tant qu'une règle est activée.
                    store.loadPlannerState().hasEnabledRules
                )
            val workManager = WorkManager.getInstance(context)
            if (!needed) {
                workManager.cancelUniqueWork(UNIQUE_NAME)
                return
            }
            // Fenêtre flexible (jitter, v0.3.63) : le système
            // choisit l'instant de départ dans les 5 dernières
            // minutes de chaque période, les installations ne
            // partent plus toutes à la même seconde.
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(
                15, TimeUnit.MINUTES,
                fr.sos82.isycloudbuddy.domain.CloudSobriety
                    .WORK_FLEX_MINUTES, TimeUnit.MINUTES,
            )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES,
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}

/** Synchronisation partagée entre le worker et l'application ouverte. */
object BackgroundSync {

    /**
     * Couleurs Tempo connues : cache + saisie manuelle, complétées par
     * l'API si [fetchIfNeeded] et si aujourd'hui/demain manquent.
     * Retourne la map fusionnée (dates Tempo) et la persiste.
     */
    suspend fun tempoColors(
        store: SecureStore,
        fetchIfNeeded: Boolean,
    ): Map<LocalDate, TempoColor> {
        val zone = ZoneId.systemDefault()
        val today = tempoDateAt(Instant.now(), zone)
        val tomorrow = today.plusDays(1)
        val merged = mutableMapOf<LocalDate, TempoColor>()
        store.loadTempoCache().forEach { (date, color) ->
            try {
                merged[LocalDate.parse(date)] = color
            } catch (e: Exception) {
                // Entrée de cache illisible : ignorée.
            }
        }
        // La saisie manuelle de l'utilisateur prime sur l'API.
        val manual = store.loadTariffSettings().manualTempoColors
        val manualDates = mutableSetOf<LocalDate>()
        manual.forEach { (date, color) ->
            try {
                val parsed = LocalDate.parse(date)
                merged[parsed] = color
                manualDates += parsed
            } catch (e: Exception) {
                // Date manuelle illisible : ignorée.
            }
        }
        if (fetchIfNeeded && (today !in merged || tomorrow !in merged)) {
            val fetched = ExternalApi.fetchTempoColors()
            for ((date, color) in fetched) {
                if (date !in manualDates) merged[date] = color
            }
            if (fetched.isNotEmpty()) {
                store.saveTempoCache(
                    merged.entries.associate { it.key.toString() to it.value }
                )
            }
        }
        return merged
    }

    /**
     * Un cycle complet d'arrière-plan. Avec compte : cloud Isypower
     * + connecteurs, comportement historique. Sans compte (v0.3.8) :
     * seuls les connecteurs externes/locaux alimentent widget,
     * historique et notifications.
     */
    suspend fun syncOnce(
        context: Context,
        includeCloud: Boolean = true,
    ) {
        val store = SecureStore(context)
        val credentials = store.loadCredentials()
        val standalone = credentials == null && store.loadStandalone()
        if (credentials == null && !standalone) return
        // Surveillance renforcée : entre deux lectures cloud (à
        // leur cadence réglée), on repart du dernier instantané
        // cloud connu et seules les sources locales sont relues.
        val cloudProvider = credentials?.let {
            IsypowerProvider(it.username, it.password)
        }
        val base = when {
            credentials == null -> null
            includeCloud -> cloudProvider!!.fetchSnapshot()
                .also { store.saveSnapshotCache(it) }
            else -> store.loadSnapshotCache()
        }
        if (credentials != null && base == null) return
        // Sources PV supplémentaires (Deye/OpenDTU) : même fusion
        // anti-double-comptage que dans l'application ouverte.
        val pvConfigs = store.loadPvSources()
        val pvResults = if (pvConfigs.any { it.enabled }) {
            PvSourcesSync.fetchAll(store, pvConfigs)
        } else {
            emptyList()
        }
        // Titan en mode local (v0.3.7) : même remplacement par
        // Titan qu'à l'écran, repli cloud si injoignable.
        val titanConfigs = store.loadTitanLocalConfigs()
        val titanResults = if (titanConfigs.any {
                TitanCadence.isLocal(it)
            }
        ) {
            TitanLocalSync.fetchAll(titanConfigs)
        } else {
            emptyList()
        }
        val withTitan = when {
            base == null -> null
            titanResults.isNotEmpty() ->
                applyTitanLocal(base, titanConfigs, titanResults)
            else -> base
        }
        val withPv = when {
            withTitan == null -> null
            pvResults.isNotEmpty() ->
                applyPvSources(withTitan, pvConfigs, pvResults)
            else -> withTitan
        }
        // Compteur qui fait foi (v0.3.6) : même sélecteur qu'à
        // l'écran, widget et historique compris.
        val meterConfigs = store.loadMeterSources()
        val meterResults = if (meterConfigs.any { it.enabled }) {
            MeterSourcesSync.fetchAll(store, meterConfigs)
        } else {
            emptyList()
        }
        val snapshot = if (withPv != null) {
            applyGridMeter(
                withPv, store.loadGridMeterChoice(), meterConfigs,
                meterResults,
            )
        } else {
            buildStandaloneSnapshot(
                pvConfigs = pvConfigs,
                pvData = pvResults,
                meterConfigs = meterConfigs,
                meterData = meterResults,
                gridChoice = store.loadGridMeterChoice(),
                titanConfigs = titanConfigs,
                titanData = titanResults,
                nowMs = System.currentTimeMillis(),
            )
        }
        // Échantillons par source pour les courbes de vérification,
        // arrière-plan compris (v0.3.3).
        store.appendPvSamples(
            pvResults.mapNotNull { data ->
                val power = data.totalPowerW
                if (data.error != null || power == null) {
                    null
                } else {
                    PvSample(
                        sourceKey = data.sourceId,
                        atMs = data.fetchedAtMs,
                        powerW = power,
                        yieldDayKwh = data.yieldDayKwh,
                    )
                }
            },
        )
        val samples = snapshot.stations.map { station ->
            val raw = base?.stations
                ?.firstOrNull { it.stationId == station.stationId }
            HistorySample(
                stationId = station.stationId,
                atMs = snapshot.fetchedAtMs,
                pvPowerW = station.live.totalPvPowerW,
                consumptionW = station.live.consumptionW,
                gridPowerW = station.live.gridPowerW,
                batteryPowerW = station.live.batteryPowerW,
                evPowerW = station.live.evPowerW,
                batterySocPercent = station.live.batterySocPercent,
                pvRoofW = raw?.live?.pvPowerW,
                pvGroundW = raw?.live?.batteryPvPowerW,
                socByDevice = station.devices
                    .filter { it.isBattery }
                    .mapNotNull { device ->
                        (device.battery?.socPercent
                            ?: device.socAveragePercent)
                            ?.let { device.deviceId.toString() to it }
                    }.toMap(),
                ct1W = station.devices.firstOrNull { it.isMeter }
                    ?.ctChannels?.firstOrNull { it.index == 1 }
                    ?.powerW,
                ct2W = station.devices.firstOrNull { it.isMeter }
                    ?.ctChannels?.firstOrNull { it.index == 2 }
                    ?.powerW,
                ct3W = station.devices.firstOrNull { it.isMeter }
                    ?.ctChannels?.firstOrNull { it.index == 3 }
                    ?.powerW,
            )
        }
        store.appendHistory(samples)
        WidgetData.save(
            context, snapshot,
            if (standalone) {
                LOCAL_STATION_ID
            } else {
                store.loadSelectedStationId()
            },
        )

        val tariff = store.loadTariffSettings()
        val notifSettings = store.loadNotificationSettings()
        val tempoAlertSettings = store.loadTempoAlertSettings()
        val colors = tempoColors(
            store,
            fetchIfNeeded = tariff.contract == ContractType.TEMPO ||
                (notifSettings.enabled && notifSettings.tempoRedTomorrow) ||
                (notifSettings.enabled && tempoAlertSettings.enabled),
        )
        if (notifSettings.enabled) {
            val zone = ZoneId.systemDefault()
            val tomorrow = tempoDateAt(Instant.now(), zone).plusDays(1)
            val userSettings = store.loadUserSettings()
            val forecast = store.loadForecastSettings()
            val solar = if (
                forecast.latitude != null && forecast.longitude != null
            ) {
                fr.sos82.isycloudbuddy.domain.SolarTimes
                    .sunriseSunsetMinutes(
                        forecast.latitude, forecast.longitude,
                        java.time.LocalDate.now(zone), zone,
                    )
            } else {
                null
            }
            val (events, newState) = evaluateNotifications(
                snapshot = snapshot,
                settings = notifSettings,
                previous = store.loadNotificationState(),
                socLowPercent = userSettings.socLowPercent,
                socHighPercent = userSettings.socHighPercent,
                tempoTomorrow = colors[tomorrow],
                tempoTomorrowDate = tomorrow,
                nowMs = System.currentTimeMillis(),
                sunriseMinute = solar?.first,
                sunsetMinute = solar?.second,
                zone = zone,
            )
            store.saveNotificationState(newState)
            Notifications.post(context, events)
        }

        // Alerte veille jour rouge (v0.3.45-dev), arrière-plan :
        // même cycle que la notification « jour rouge demain »
        // existante, aucune boucle parallèle. Les programmes
        // cloud ne sont lus que si la décision l'exige et que
        // la notification n'a pas encore été émise pour cette
        // date (tempoAlertNeedsPrograms) : au plus une lecture
        // par Titan et par jour rouge, plus les retours en
        // attente. Jamais de bascule : notification seulement,
        // l'action se confirme dans l'application.
        if (tempoAlertSettings.enabled &&
            notifSettings.enabled && cloudProvider != null
        ) {
            val zone = ZoneId.systemDefault()
            val today = tempoDateAt(Instant.now(), zone)
            var alertState = store.loadTempoAlertState()
            val batteries = snapshot.stations
                .flatMap { it.devices }
                .filter { it.isBattery && it.serial != null }
            for (device in batteries) {
                if (!tempoAlertNeedsPrograms(
                        deviceId = device.deviceId,
                        today = today,
                        todayColor = colors[today],
                        tomorrowColor = colors[today.plusDays(1)],
                        yesterdayColor = colors[today.minusDays(1)],
                        settings = tempoAlertSettings,
                        state = alertState,
                    )
                ) {
                    continue
                }
                val result = cloudProvider.client
                    .fetchCloudPrograms(device.serial!!)
                val list = result.list ?: continue
                val decision = evaluateTempoAlert(
                    deviceId = device.deviceId,
                    today = today,
                    todayColor = colors[today],
                    tomorrowColor = colors[today.plusDays(1)],
                    yesterdayColor = colors[today.minusDays(1)],
                    programs = list,
                    controlMode = device.batteryCmd?.controlMode,
                    settings = tempoAlertSettings,
                    state = alertState,
                )
                tempoAlertNotification(decision, device.name)
                    ?.let { event ->
                        Notifications.post(context, listOf(event))
                        alertState =
                            alertState.markNotified(decision)
                        store.saveTempoAlertState(alertState)
                    }
            }
        }

        // Planificateur batteries (v0.3.27) : évaluation à
        // chaque synchronisation, échéances précises par travail
        // différé programmé par l'exécuteur.
        BatteryPlannerExecutor.evaluate(context, store, snapshot)

        // Prévision solaire : renouvelée si elle a plus de 3 heures.
        val forecastSettings = store.loadForecastSettings()
        if (forecastSettings.isConfigured) {
            val cache = store.loadForecastCache()
            val stale = cache == null ||
                System.currentTimeMillis() - cache.fetchedAtMs > 3 * 3600_000L
            if (stale) {
                ExternalApi.fetchForecast(
                    forecastSettings, ZoneId.systemDefault(),
                    snapshot.stations.firstOrNull()?.installedCapacityW,
                )?.let { store.saveForecastCache(it) }
            }
        }
    }
}
