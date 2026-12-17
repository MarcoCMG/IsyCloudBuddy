package fr.sos82.isycloudbuddy.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.sos82.isycloudbuddy.data.ExternalApi
import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.houseDisplayW
import fr.sos82.isycloudbuddy.domain.LiveMessagePolicy
import fr.sos82.isycloudbuddy.domain.LiveModeController
import fr.sos82.isycloudbuddy.provider.EnergyProvider
import fr.sos82.isycloudbuddy.provider.LiveModeProvider
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvHistoryPolicy
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.mergePvData
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.applyInverterAliases
import fr.sos82.isycloudbuddy.domain.decodePlacement
import fr.sos82.isycloudbuddy.domain.encodePlacement
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.provider.ProviderException
import fr.sos82.isycloudbuddy.provider.PvSourcesSync
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import fr.sos82.isycloudbuddy.domain.BatteryPlannerEngine
import fr.sos82.isycloudbuddy.domain.BatteryRule
import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.PlannerJournalEntry
import fr.sos82.isycloudbuddy.domain.PlannerState
import fr.sos82.isycloudbuddy.domain.MeterCadence
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.applyGridMeter
import fr.sos82.isycloudbuddy.domain.mergeMeterData
import fr.sos82.isycloudbuddy.provider.MeterSourcesSync
import fr.sos82.isycloudbuddy.domain.TitanCadence
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import fr.sos82.isycloudbuddy.domain.TitanLedRoute
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.LOCAL_STATION_ID
import fr.sos82.isycloudbuddy.domain.buildStandaloneSnapshot
import fr.sos82.isycloudbuddy.domain.applyTitanLocal
import fr.sos82.isycloudbuddy.domain.mergeTitanData
import fr.sos82.isycloudbuddy.provider.TitanLocalSync
import fr.sos82.isycloudbuddy.domain.F1atbAction
import fr.sos82.isycloudbuddy.domain.F1atbCadence
import fr.sos82.isycloudbuddy.domain.F1atbConfig
import fr.sos82.isycloudbuddy.domain.F1atbData
import fr.sos82.isycloudbuddy.domain.F1atbDayBaseline
import fr.sos82.isycloudbuddy.provider.f1atb.F1atbProvider
import fr.sos82.isycloudbuddy.provider.demo.DemoData
import fr.sos82.isycloudbuddy.provider.demo.DemoProvider
import fr.sos82.isycloudbuddy.provider.isypower.IsypowerProvider
import fr.sos82.isycloudbuddy.provider.isypower.IzyClient
import fr.sos82.isycloudbuddy.provider.isypower.IzyException
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.NotificationSettings
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.evaluateNotifications
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.domain.TempoAlertDecision
import fr.sos82.isycloudbuddy.domain.TempoAlertKind
import fr.sos82.isycloudbuddy.domain.TempoAlertSettings
import fr.sos82.isycloudbuddy.domain.TempoAlertState
import fr.sos82.isycloudbuddy.domain.dismiss
import fr.sos82.isycloudbuddy.domain.evaluateTempoAlert
import fr.sos82.isycloudbuddy.domain.markNotified
import fr.sos82.isycloudbuddy.domain.markReturned
import fr.sos82.isycloudbuddy.domain.markTempoActivated
import fr.sos82.isycloudbuddy.domain.tempoAlertNeedsPrograms
import fr.sos82.isycloudbuddy.domain.tempoAlertNotification
import fr.sos82.isycloudbuddy.notify.BackgroundSync
import fr.sos82.isycloudbuddy.notify.Notifications
import fr.sos82.isycloudbuddy.notify.RefreshWorker
import fr.sos82.isycloudbuddy.widget.WidgetData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class AppPhase { LOADING, TERMS, LOGIN, READY }

/**
 * Période passée lue dans le cloud Isypower (v0.3.12), par clé
 * « stationId|période|searchTime ». report null + message =
 * lecture impossible ou cloud muet pour cette date.
 */
data class PastCloudPeriod(
    val key: String,
    val report: fr.sos82.isycloudbuddy.domain.CloudPeriodReport?,
    val message: String? = null,
    val fetchedAtMs: Long = System.currentTimeMillis(),
)

/** Courbe du jour passé lue dans le cloud (v0.3.12), par date ISO. */
data class PastCloudCurve(
    val dateIso: String,
    val curve: fr.sos82.isycloudbuddy.domain.CloudDayCurve?,
    val message: String? = null,
    val fetchedAtMs: Long = System.currentTimeMillis(),
)

/** Stats par appareil d'un jour, lues dans le cloud (v0.3.12). */
data class PastDeviceStats(
    val dateIso: String,
    val bySerial: Map<String, fr.sos82.isycloudbuddy.domain.DeviceCloudStat>,
    val message: String? = null,
)

/** Jour passé d'un compteur précis (v0.3.12, comparaison). */
data class PastMeterDay(
    val key: String,
    val importKwh: Double?,
    val exportKwh: Double?,
    val message: String? = null,
)

/** Import/export d'un jour passé, lus dans l'historique d'un Shelly. */
data class PastShellyDay(
    val dateIso: String,
    val meterLabel: String?,
    val importKwh: Double?,
    val exportKwh: Double?,
    /** Message si lecture impossible ou jour inconnu de l'appareil. */
    val message: String? = null,
)

/** État des programmes cloud d'une batterie (v0.3.43). */
data class CloudProgramsState(
    val list: fr.sos82.isycloudbuddy.domain
        .BatteryProgramList? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    /** Horodatage de la dernière lecture réussie. */
    val readAtMs: Long? = null,
    /** Dernier résultat d'action, sans identifiant. */
    val lastResult: String? = null,
)

/** État du planificateur borne cloud (v0.3.84-dev). */
data class EvCalendarState(
    val calendar:
        fr.sos82.isycloudbuddy.domain.EvCalendarData? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val readAtMs: Long? = null,
    val lastResult: String? = null,
    val writeResults: Map<String, String> = emptyMap(),
)

data class UiState(
    val phase: AppPhase = AppPhase.LOADING,
    val snapshot: Snapshot? = null,
    val selectedStationId: Long? = null,
    val refreshing: Boolean = false,
    val busy: Boolean = false,
    /**
     * Envoi d'une commande en cours (v0.3.70-dev) : seul état
     * qui grise les contrôles. Un rafraîchissement (lecture)
     * ne les grise plus.
     */
    val sendingControl: Boolean = false,
    /**
     * Résultat de la dernière commande terminée
     * (v0.3.79-dev, animations d'attente) : compteur
     * incrémenté à chaque fin d'envoi, confirmé seulement
     * si l'état relu est conforme à la cible. Sert
     * uniquement à l'éclair de confirmation / au retour
     * discret des panneaux de commandes.
     */
    val commandOutcomeSeq: Long = 0L,
    val commandOutcomeConfirmed: Boolean? = null,
    val errorMessage: String? = null,
    val errorCode: String? = null,
    /** Note Expert discrète pendant une pause cloud 429/503. */
    val cloudRateLimitNote: String? = null,
    val infoMessage: String? = null,
    val fromCache: Boolean = false,
    val demo: Boolean = false,
    /** Mode sans compte Isypower (v0.3.8). */
    val standalone: Boolean = false,
    val refreshMinutes: Int = 3,
    val username: String? = null,
    val settings: SecureStore.UserSettings = SecureStore.UserSettings(),
    val aliases: Map<String, String> = emptyMap(),
    /** Emplacements panneaux par appareil Isypower (v0.3.4). */
    val devicePlacements: Map<String, String> = emptyMap(),
    val history: List<HistorySample> = emptyList(),
    val startupError: String? = null,
    val tariff: TariffSettings = TariffSettings(),
    val forecastSettings: ForecastSettings = ForecastSettings(),
    val forecast: ForecastData? = null,
    val notificationSettings: NotificationSettings = NotificationSettings(),
    val tempoColors: Map<LocalDate, TempoColor> = emptyMap(),
    /** Planificateur batteries (v0.3.27). */
    val planner: PlannerState = PlannerState(),
    /** Mode live 2 minutes : activation en cours, actif, compte à rebours. */
    val liveActivating: Boolean = false,
    val liveActive: Boolean = false,
    val liveRemainingSec: Int = 0,
    /** Sources PV supplémentaires (Deye Solarman, OpenDTU), v0.3.0. */
    val pvSources: List<PvSourceConfig> = emptyList(),
    val pvData: List<PvConnectorData> = emptyList(),
    /** Compteurs réseau supplémentaires (Shelly, MR1), v0.3.6. */
    val meterSources: List<MeterSourceConfig> = emptyList(),
    val meterData: List<MeterData> = emptyList(),
    val gridMeterChoice: GridMeterChoice = GridMeterChoice.ISYPOWER,
    /** Smart Meter Isypower mono/tri + rôles (v0.3.48). */
    val smartMeter: fr.sos82.isycloudbuddy.domain
        .IsySmartMeterSettings =
        fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings(),
    val meterBusy: Boolean = false,
    val meterMessage: String? = null,
    val meterTestData: MeterData? = null,
    /** Mode local des Titan (v0.3.7). */
    val titanConfigs: List<TitanLocalConfig> = emptyList(),
    val titanData: List<TitanLocalData> = emptyList(),
    /** Bascule LED en cours par Titan (v0.3.76-dev) : cible 0/1. */
    val ledPendingTargets: Map<Long, Int> = emptyMap(),
    /** Dernière cible LED envoyée, état cloud non remonté. */
    val ledLastCommanded: Map<Long, Int> = emptyMap(),
    /** Diagnostic Expert du dernier envoi LED, sans identifiant. */
    val ledDiagnostics: Map<Long, String> = emptyMap(),
    val titanBusy: Boolean = false,
    val titanMessage: String? = null,
    val titanTestData: TitanLocalData? = null,
    /** Routeur solaire F1ATB local (v0.3.30). */
    val f1atbConfigs: List<F1atbConfig> = emptyList(),
    val f1atbData: List<F1atbData> = emptyList(),
    val f1atbBusy: Boolean = false,
    val f1atbMessage: String? = null,
    val f1atbTestData: F1atbData? = null,
    val pvBusy: Boolean = false,
    val pvMessage: String? = null,
    /** Dernier résultat de détection (test sans enregistrement), v0.3.1. */
    val pvTestData: PvConnectorData? = null,
    /** Diagnostic Expert du dernier essai de profils Deye local. */
    val pvProbeDiagnostic: String? = null,
    /** Profil Deye local ayant répondu au dernier test. */
    val pvTestProfile: String? = null,
    /** Échantillons de production par source (courbes v0.3.3). */
    val pvSamples: List<PvSample> = emptyList(),
    /** Horloge d'affichage (âge des relevés), tick 1 s au premier plan. */
    val nowMs: Long = System.currentTimeMillis(),
    /** Jour passé lu chez un Shelly local (v0.3.11), par date ISO. */
    val pastShellyDays: Map<String, PastShellyDay> = emptyMap(),
    val pastShellyLoading: String? = null,
    /** Périodes passées lues dans le cloud (v0.3.12), cache session. */
    val pastCloudPeriods: Map<String, PastCloudPeriod> = emptyMap(),
    val pastCloudLoading: String? = null,
    /** Début du chargement rapport en cours (diagnostic). */
    val pastCloudLoadingSinceMs: Long? = null,
    /** Courbes de jours passés lues dans le cloud (v0.3.12). */
    val pastCloudCurves: Map<String, PastCloudCurve> = emptyMap(),
    val pastCloudCurveLoading: String? = null,
    /** Début du chargement courbe en cours (diagnostic). */
    val pastCloudCurveLoadingSinceMs: Long? = null,
    /** Stats par appareil par date ISO (v0.3.12), cache session. */
    val pastDeviceStats: Map<String, PastDeviceStats> = emptyMap(),
    val pastDeviceStatsLoading: String? = null,
    /** Jours passés par compteur, clé sourceId|date (v0.3.12). */
    val pastMeterDays: Map<String, PastMeterDay> = emptyMap(),
    /** Maison personnalisée du Hero (v0.3.13) : photo locale + épingles. */
    val heroCustom: fr.sos82.isycloudbuddy.domain.HeroCustomization =
        fr.sos82.isycloudbuddy.domain.HeroCustomization(),
    /** Personnalisation mode mural (v0.3.61-dev). */
    val wallCustom: fr.sos82.isycloudbuddy.domain.WallCustomization =
        fr.sos82.isycloudbuddy.domain.WallCustomization(),
    /** Photo du véhicule page Borne (v0.3.14), 100 % locale. */
    val vehiclePhotoVersion: Long = 0L,
    val vehicleDimPercent: Int = 25,
    /** Programmes batteries cloud (v0.3.43), par deviceId :
     *  liste lue, date de lecture, dernier résultat. */
    /** Planificateur borne par deviceId (v0.3.84-dev). */
    val evCalendars: Map<Long, EvCalendarState> =
        emptyMap(),
    val cloudPrograms: Map<Long, CloudProgramsState> =
        emptyMap(),
    /** Alerte veille jour rouge (v0.3.45-dev). */
    val tempoAlertSettings: TempoAlertSettings =
        TempoAlertSettings(),
    val tempoAlertState: TempoAlertState = TempoAlertState(),
) {
    val station: Station?
        get() = snapshot?.stations?.firstOrNull { it.stationId == selectedStationId }
            ?: snapshot?.stations?.firstOrNull()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val store = SecureStore(application)
    /** Connecteur actif (Isypower ou démo) : l'UI ne voit que le modèle normalisé. */
    private var provider: EnergyProvider? = null
    private var autoRefreshJob: Job? = null
    /** Dernier rafraîchissement cloud réussi (sobriété v0.3.63). */
    @Volatile private var lastCloudRefreshAtMs: Long = 0L

    // --- Relecture locale quasi-live (v0.3.3) ---
    // Avant : les sources locales n'étaient relues que dans le
    // rafraîchissement cloud Isypower (3 min) — Hoymiles paraissait
    // figé. Désormais chaque source locale a sa boucle au premier
    // plan : OpenDTU ~8 s (~6 s pendant le live Isypower, synchronisé
    // sur ses vagues), Solarman local ~30 s (rythme du logger).
    private var foreground = true
    private var tickJob: Job? = null
    private val localJobs = mutableMapOf<String, Job>()
    private val localMutexes = mutableMapOf<String, Mutex>()
    private val localFailures = mutableMapOf<String, Int>()
    /** Bases de minuit du compteur routé F1ATB, par routeur. */
    private var f1atbBaselines: Map<String, F1atbDayBaseline> =
        emptyMap()
    private val lastStoredSampleAt = mutableMapOf<String, Long>()

    /**
     * Instantané Isypower brut, avant fusion des sources PV
     * supplémentaires : l'affichage est toujours recalculé depuis lui
     * (rôle d'une source modifié = totaux recalculés sans relecture).
     */
    private var baseSnapshot: Snapshot? = null

    /** Instantané affiché : alias locaux + fusion PV anti-double-comptage. */
    private fun publish(base: Snapshot): Snapshot {
        if (_state.value.standalone) {
            // Sans compte : instantané local reconstruit depuis les
            // seuls connecteurs, même chaîne de fusion qu'avec
            // compte (voir Standalone.kt). baseSnapshot reste null :
            // aucune valeur cloud ne doit fuiter dans l'affichage.
            baseSnapshot = null
            val built = buildStandaloneSnapshot(
                pvConfigs = _state.value.pvSources,
                pvData = applyInverterAliases(
                    _state.value.pvData, _state.value.aliases,
                ),
                meterConfigs = _state.value.meterSources,
                meterData = _state.value.meterData,
                gridChoice = _state.value.gridMeterChoice,
                titanConfigs = _state.value.titanConfigs,
                titanData = _state.value.titanData,
                nowMs = System.currentTimeMillis(),
            )
            return applyAliases(built)
        }
        baseSnapshot = base
        val withTitan = applyTitanLocal(
            applyAliases(base),
            _state.value.titanConfigs,
            _state.value.titanData,
        )
        val withPv = applyPvSources(
            withTitan,
            _state.value.pvSources,
            applyInverterAliases(_state.value.pvData, _state.value.aliases),
        )
        return applyGridMeter(
            withPv,
            _state.value.gridMeterChoice,
            _state.value.meterSources,
            _state.value.meterData,
        )
    }

    private var lastStandaloneHistoryAt = 0L

    private fun republish() {
        if (_state.value.standalone) {
            val snapshot = publish(Snapshot())
            _state.update { it.copy(snapshot = snapshot) }
            // Historique local + widget, throttlés : les boucles
            // locales republient toutes les ~5 s.
            val now = System.currentTimeMillis()
            if (snapshot.fetchedAtMs > 0 &&
                now - lastStandaloneHistoryAt >= 60_000L
            ) {
                lastStandaloneHistoryAt = now
                viewModelScope.launch { recordHistory(snapshot) }
                afterSnapshot(snapshot)
            }
            return
        }
        val base = baseSnapshot ?: return
        _state.update { it.copy(snapshot = publish(base)) }
    }

    /** Mode live 2 minutes : état pur testé, poll léger ~6 s. */
    private val liveController = LiveModeController()
    private var liveJob: Job? = null
    private var liveStationId: Long? = null
    /** Auto-effacement du message d'état live (4 s info, 12 s erreur). */
    private var liveMessageJob: Job? = null

    /**
     * Affiche un message d'état live puis l'efface tout seul après le
     * délai de [LiveMessagePolicy] (retour utilisateur : le message doit
     * disparaître quelques secondes après le retour au mode live off).
     * Un message plus récent n'est jamais effacé par un ancien délai.
     */
    private fun showLiveMessage(message: String, isError: Boolean = false) {
        val shownAtMs = System.currentTimeMillis()
        liveMessageJob?.cancel()
        _state.update {
            if (isError) it.copy(errorMessage = message, infoMessage = null)
            else it.copy(infoMessage = message)
        }
        liveMessageJob = viewModelScope.launch {
            delay(LiveMessagePolicy.delayMs(isError))
            val nowMs = System.currentTimeMillis()
            _state.update { current ->
                val currentText = if (isError) {
                    current.errorMessage
                } else {
                    current.infoMessage
                }
                if (LiveMessagePolicy.shouldClear(
                        currentText, message, shownAtMs, nowMs, isError,
                    )
                ) {
                    if (isError) {
                        current.copy(errorMessage = null, errorCode = null)
                    } else {
                        current.copy(infoMessage = null)
                    }
                } else {
                    current
                }
            }
        }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                startUp()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        startupError = "Le démarrage a échoué : " +
                            (e.message ?: e.javaClass.simpleName) +
                            ". Veuillez fermer puis rouvrir l'application ; " +
                            "si le problème persiste, transmettez ce message " +
                            "au développeur.",
                    )
                }
            }
        }
    }

    private suspend fun startUp() {
            val termsAcceptedAt = store.loadTermsAcceptedAt()
            val refreshMinutes = store.loadRefreshMinutes()
            val selectedStationId = store.loadSelectedStationId()
            _state.update {
                it.copy(
                    refreshMinutes = refreshMinutes,
                    selectedStationId = selectedStationId,
                    settings = store.loadUserSettings(),
                    aliases = store.loadAliases(),
                    devicePlacements = store.loadDevicePlacements(),
                    history = store.loadHistory(),
                    tariff = store.loadTariffSettings(),
                    forecastSettings = store.loadForecastSettings(),
                    forecast = store.loadForecastCache(),
                    notificationSettings = store.loadNotificationSettings(),
                    tempoAlertSettings =
                        store.loadTempoAlertSettings(),
                    tempoAlertState = store.loadTempoAlertState(),
                    planner = store.loadPlannerState(),
                    pvSources = store.loadPvSources(),
                    meterSources = store.loadMeterSources(),
                    gridMeterChoice = store.loadGridMeterChoice(),
                    smartMeter = store.loadSmartMeterSettings(),
                    titanConfigs = store.loadTitanLocalConfigs(),
                    f1atbConfigs = store.loadF1atbConfigs()
                        .also { f1atbBaselines =
                            store.loadF1atbBaselines() },
                    pvSamples = store.loadPvSamples(),
                    standalone = store.loadStandalone(),
                    heroCustom = store.loadHeroCustomization(),
                    wallCustom = store.loadWallCustomization(),
                    vehiclePhotoVersion = store.loadVehiclePhoto().first,
                    vehicleDimPercent = store.loadVehiclePhoto().second,
                )
            }
            if (termsAcceptedAt == 0L) {
                _state.update { it.copy(phase = AppPhase.TERMS) }
                return
            }
            restoreSession()
    }

    private suspend fun restoreSession() {
        val credentials = store.loadCredentials()
        if (credentials == null) {
            if (_state.value.standalone) {
                enterStandalone()
            } else {
                _state.update { it.copy(phase = AppPhase.LOGIN) }
            }
            return
        }
        // Compte présent : comportement historique strictement
        // inchangé, le drapeau sans-compte est effacé.
        if (_state.value.standalone) {
            store.saveStandalone(false)
            _state.update { it.copy(standalone = false) }
        }
        provider = IsypowerProvider(credentials.username, credentials.password)
        _state.update { it.copy(username = credentials.username, demo = false) }
        val cache = store.loadSnapshotCache()
        if (cache != null && cache.stations.isNotEmpty()) {
            _state.update {
                it.copy(phase = AppPhase.READY, snapshot = publish(cache), fromCache = true)
            }
        }
        refresh(initial = cache == null)
        startAutoRefresh()
        startLocalLoops()
        refreshExternal()
        viewModelScope.launch {
            RefreshWorker.updateSchedule(getApplication())
        }
    }

    fun acceptTerms() {
        viewModelScope.launch {
            store.saveTermsAcceptedAt(System.currentTimeMillis())
            restoreSession()
        }
    }

    fun login(username: String, password: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, errorMessage = null, errorCode = null) }
            try {
                val newProvider = IsypowerProvider(username.trim(), password)
                newProvider.connect()
                val snapshot = newProvider.fetchSnapshot()
                store.saveCredentials(
                    SecureStore.Credentials(username.trim(), password),
                    sourceId = IsypowerProvider.ID,
                )
                store.saveSnapshotCache(snapshot)
                provider = newProvider
                // Ajout du compte depuis le mode sans compte :
                // retour exact au comportement avec compte, sources
                // externes/emplacements/renommages/historique conservés.
                store.saveStandalone(false)
                _state.update { it.copy(standalone = false) }
                standaloneJob?.cancel()
                fetchPvExtras()
                _state.update {
                    it.copy(
                        phase = AppPhase.READY,
                        snapshot = publish(snapshot),
                        selectedStationId = snapshot.stations.firstOrNull()?.stationId,
                        busy = false,
                        demo = false,
                        fromCache = false,
                        username = username.trim(),
                        errorMessage = null,
                        errorCode = null,
                    )
                }
                startAutoRefresh()
                startLocalLoops()
                _state.value.snapshot?.let {
                    recordHistory(it)
                    afterSnapshot(it)
                }
                scheduleEphemeralInfoClear()
                refreshExternal(force = true)
                RefreshWorker.updateSchedule(getApplication())
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = userMessage(e),
                        errorCode = (e as? IzyException)?.diagnosticCode,
                    )
                }
            }
        }
    }

    private var standaloneJob: Job? = null

    /**
     * Mode sans compte Isypower (v0.3.8) : seules les sources
     * externes/locales alimentent l'app. Ajoutable plus tard, un
     * compte Isypower reprend la main sans rien perdre.
     */
    fun enterStandalone() {
        stopLiveMode()
        autoRefreshJob?.cancel()
        provider = null
        baseSnapshot = null
        _state.update {
            it.copy(
                phase = AppPhase.READY,
                standalone = true,
                demo = false,
                username = null,
                selectedStationId = LOCAL_STATION_ID,
                fromCache = false,
                errorMessage = null,
                errorCode = null,
            )
        }
        _state.update { it.copy(snapshot = publish(Snapshot())) }
        viewModelScope.launch {
            store.saveStandalone(true)
            fetchPvExtras(force = true)
            republish()
            refreshExternal()
            RefreshWorker.updateSchedule(getApplication())
        }
        startLocalLoops()
        startStandaloneRefresh()
    }

    /** Relecture périodique des sources cloud externes (Deye
     *  Solarman Cloud, Shelly Cloud) sans compte Isypower ; les
     *  sources locales ont déjà leurs boucles rapides. */
    private fun startStandaloneRefresh() {
        standaloneJob?.cancel()
        standaloneJob = viewModelScope.launch {
            while (_state.value.standalone &&
                _state.value.phase == AppPhase.READY
            ) {
                delay(5 * 60_000L)
                if (_state.value.standalone) {
                    fetchPvExtras()
                    republish()
                }
            }
        }
    }

    /** Ouvre l'écran de connexion (ajout du compte plus tard),
     *  sans quitter le mode sans compte tant que la connexion
     *  n'a pas réussi. */
    fun openLogin() {
        _state.update {
            it.copy(phase = AppPhase.LOGIN, errorMessage = null)
        }
    }

    /** Retour de l'écran de connexion vers le mode sans compte. */
    fun backToStandalone() {
        if (_state.value.standalone) enterStandalone()
    }

    fun enterDemo() {
        stopLiveMode()
        autoRefreshJob?.cancel()
        stopLocalLoops()
        provider = DemoProvider
        baseSnapshot = null
        val snapshot = DemoData.snapshot()
        _state.update {
            it.copy(
                phase = AppPhase.READY,
                snapshot = snapshot,
                selectedStationId = snapshot.stations.firstOrNull()?.stationId,
                demo = true,
                fromCache = false,
                errorMessage = null,
                errorCode = null,
                infoMessage = "Mode démo : données fictives, aucun envoi vers le cloud.",
                history = DemoData.history(),
                forecast = DemoData.forecast(),
                tempoColors = DemoData.tempoColors(),
                pvData = emptyList(),
                pvSamples = emptyList(),
            )
        }
        WidgetData.save(getApplication(), snapshot, snapshot.stations.firstOrNull()?.stationId)
    }

    /**
     * Retrait du compte Isypower (v0.3.8) : seuls les identifiants
     * et le cache cloud sont effacés. Sources externes, secrets
     * par source, emplacements, renommages, compteur qui fait foi
     * et historique sont conservés, et l'app bascule en mode sans
     * compte. Depuis la démo : retour à la session précédente.
     */
    fun logout() {
        stopLiveMode()
        if (_state.value.demo) {
            stopLocalLoops()
            provider = null
            baseSnapshot = null
            _state.update {
                it.copy(
                    demo = false,
                    snapshot = null,
                    history = emptyList(),
                    forecast = null,
                )
            }
            viewModelScope.launch {
                _state.update {
                    it.copy(
                        history = store.loadHistory(),
                        forecast = store.loadForecastCache(),
                        pvSamples = store.loadPvSamples(),
                    )
                }
                restoreSession()
            }
            return
        }
        stopLocalLoops()
        autoRefreshJob?.cancel()
        provider = null
        baseSnapshot = null
        // Sobriété cloud (v0.3.63) : jeton partagé et cache lent
        // du compte retiré oubliés immédiatement.
        fr.sos82.isycloudbuddy.provider.isypower.IzyClient
            .forgetSharedSession()
        fr.sos82.isycloudbuddy.provider.isypower.IzyRepository
            .clearSlowCache()
        viewModelScope.launch {
            store.clearCredentialsOnly()
            _state.update {
                it.copy(
                    username = null,
                    infoMessage = "Compte Isypower retiré : vos sources " +
                        "externes et réglages sont conservés, " +
                        "l'application continue sans compte.",
                )
            }
            enterStandalone()
        }
    }

    fun selectStation(stationId: Long) {
        if (liveController.isBusy && liveStationId != stationId) stopLiveMode()
        _state.update { it.copy(selectedStationId = stationId) }
        if (!_state.value.demo) {
            viewModelScope.launch { store.saveSelectedStationId(stationId) }
        }
    }

    fun setRefreshMinutes(minutes: Int) {
        val clamped = minutes.coerceAtLeast(3)
        _state.update { it.copy(refreshMinutes = clamped) }
        viewModelScope.launch { store.saveRefreshMinutes(clamped) }
        if (!_state.value.demo && !_state.value.standalone &&
            _state.value.phase == AppPhase.READY
        ) startAutoRefresh()
    }

    fun refresh(initial: Boolean = false) {
        val currentProvider = provider
        if (_state.value.demo) {
            _state.update {
                it.copy(
                    snapshot = DemoData.snapshot(),
                    history = DemoData.history(),
                    infoMessage = "Mode démo : données fictives, aucun envoi vers le cloud.",
                )
            }
            return
        }
        if (_state.value.standalone) {
            viewModelScope.launch {
                fetchLocalSourcesNow()
                fetchPvExtras(force = true)
                republish()
                refreshExternal()
            }
            return
        }
        // Le bouton Actualiser force aussi les sources locales,
        // indépendamment du cloud (et même pendant le live).
        viewModelScope.launch { fetchLocalSourcesNow() }
        if (currentProvider == null || _state.value.refreshing ||
            _state.value.sendingControl
        ) return
        // Pendant le live, le poll léger fait foi : pas de relecture
        // complète concurrente qui surchargerait le cloud.
        if (liveController.isActive && !initial) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true, busy = initial) }
            try {
                val snapshot = currentProvider.fetchSnapshot()
                lastCloudRefreshAtMs = System.currentTimeMillis()
                store.saveSnapshotCache(snapshot)
                fetchPvExtras()
                _state.update {
                    val selected = it.selectedStationId
                        ?.takeIf { id -> snapshot.stations.any { s -> s.stationId == id } }
                        ?: snapshot.stations.firstOrNull()?.stationId
                    it.copy(
                        phase = AppPhase.READY,
                        snapshot = publish(snapshot),
                        selectedStationId = selected,
                        refreshing = false,
                        busy = false,
                        fromCache = false,
                        errorMessage = null,
                        errorCode = null,
                        cloudRateLimitNote = null,
                    )
                }
                _state.value.snapshot?.let {
                    recordHistory(it)
                    afterSnapshot(it)
                }
                refreshExternal()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        phase = if (it.snapshot != null) AppPhase.READY else AppPhase.LOGIN,
                        refreshing = false,
                        busy = false,
                        fromCache = it.snapshot != null,
                        errorMessage = userMessage(e),
                        errorCode = (e as? IzyException)?.diagnosticCode,
                        cloudRateLimitNote =
                            (e as? IzyException)
                                ?.takeIf { ex -> ex.rateLimited }
                                ?.message,
                    )
                }
            }
        }
    }

    // --- Mode live 2 minutes (commande refresh) ---

    /**
     * Bouton Live : un toucher active pour exactement 2 minutes
     * (centrale + batteries, compteur, borne), un second arrête
     * immédiatement. Aucun renouvellement automatique : passé les
     * 2 minutes, retour au rythme normal pour ne pas surcharger le
     * cloud. Relance manuelle possible après arrêt ou expiration.
     */
    fun toggleLiveMode() {
        if (_state.value.standalone) {
            showLiveMessage(
                "Sans compte Isypower, pas de Live cloud : vos " +
                    "sources locales se relisent déjà en continu.",
            )
            return
        }
        if (liveController.isBusy) {
            stopLiveMode(manual = true)
            return
        }
        val station = _state.value.station ?: return
        val liveProvider = provider as? LiveModeProvider
        if (liveProvider == null) {
            showLiveMessage("Mode live non disponible pour cette source.")
            return
        }
        if (!liveController.tryBeginActivation()) return
        liveStationId = station.stationId
        _state.update {
            it.copy(liveActivating = true, errorMessage = null, errorCode = null)
        }
        liveJob = viewModelScope.launch {
            try {
                val activation = liveProvider.enableLiveMode(station)
                liveController.markActive()
                _state.update {
                    it.copy(
                        liveActivating = false,
                        liveActive = true,
                        liveRemainingSec = liveController.remainingSeconds(),
                    )
                }
                showLiveMessage(
                    if (activation.devicesFailed > 0) {
                        "Mode live actif 2 minutes (partiel : " +
                            "${activation.devicesFailed} appareil(s) non activé(s))."
                    } else if (_state.value.demo) {
                        "Mode live simulé actif 2 minutes (aucun envoi)."
                    } else {
                        "Mode live actif 2 minutes : valeurs rafraîchies " +
                            "toutes les ~6 secondes."
                    },
                )
                // Synchronisation live : Hoymiles relu au rythme des
                // vagues live (~6 s), Solarman local relu tout de
                // suite puis à sa cadence choisie (défaut ~30 s).
                startLocalLoops()
                runLivePollLoop(liveProvider, station.stationId)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                liveController.markFailed()
                _state.update {
                    it.copy(
                        liveActivating = false,
                        liveActive = false,
                        liveRemainingSec = 0,
                        errorCode = (e as? IzyException)?.diagnosticCode,
                    )
                }
                showLiveMessage(
                    "Mode live : ${userMessage(e)} " +
                        "Le rafraîchissement normal continue.",
                    isError = true,
                )
            }
        }
    }

    /**
     * Boucle du live : compte à rebours chaque seconde, relecture
     * légère toutes les ~6 s (première immédiatement), expiration
     * exacte à 2 minutes puis retour au rythme normal. Un échec de
     * poll ne tue pas le live : on garde les dernières valeurs et on
     * réessaie au cycle suivant ; seul un échec répété est signalé.
     */
    private suspend fun runLivePollLoop(
        liveProvider: LiveModeProvider,
        stationId: Long,
    ) {
        var nextPollAtMs = 0L
        var consecutiveFailures = 0
        while (liveController.isActive) {
            if (liveController.pollExpired()) {
                finishLiveMode(expired = true)
                return
            }
            _state.update {
                it.copy(liveRemainingSec = liveController.remainingSeconds())
            }
            val now = System.currentTimeMillis()
            if (now >= nextPollAtMs && !_state.value.busy) {
                nextPollAtMs = now + LiveModeController.POLL_INTERVAL_MS
                // Base BRUTE, jamais l'instantané affiché déjà
                // fusionné (v0.3.6 : repartir du fusionné
                // ré-additionnait l'énergie du jour des sources
                // externes à chaque vague live — 37,7 kWh).
                val current = baseSnapshot ?: _state.value.snapshot
                if (current != null) {
                    try {
                        val updated = liveProvider.fetchLiveSnapshot(current, stationId)
                        consecutiveFailures = 0
                        val published = publish(updated)
                        if (!_state.value.demo) {
                            store.saveSnapshotCache(updated)
                            recordHistory(published)
                        }
                        _state.update {
                            it.copy(
                                snapshot = published,
                                fromCache = false,
                            )
                        }
                    } catch (e: Throwable) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        consecutiveFailures++
                        if (consecutiveFailures == 3) {
                            showLiveMessage(
                                "Mode live : lectures en échec " +
                                    "(${userMessage(e)}), dernières valeurs conservées.",
                                isError = true,
                            )
                        }
                    }
                }
            }
            delay(250)
        }
    }

    /** Arrêt manuel immédiat (second toucher, déconnexion, changement). */
    fun stopLiveMode(manual: Boolean = false) {
        if (!liveController.isBusy && liveJob == null) return
        liveJob?.cancel()
        liveJob = null
        liveController.stop()
        liveStationId = null
        _state.update {
            it.copy(
                liveActivating = false,
                liveActive = false,
                liveRemainingSec = 0,
            )
        }
        startLocalLoops()
        if (manual) {
            showLiveMessage(
                "Mode live arrêté. Retour au rythme normal " +
                    "(${_state.value.refreshMinutes} min).",
            )
        }
        _state.value.snapshot?.let { snapshot ->
            WidgetData.save(
                getApplication(), snapshot, _state.value.selectedStationId,
            )
        }
    }

    private fun finishLiveMode(expired: Boolean) {
        startLocalLoops()
        liveJob = null
        liveStationId = null
        _state.update {
            it.copy(
                liveActivating = false,
                liveActive = false,
                liveRemainingSec = 0,
            )
        }
        if (expired) {
            showLiveMessage(
                "Mode live terminé (2 minutes). Retour au rythme normal " +
                    "(${_state.value.refreshMinutes} min) ; touchez Live pour relancer.",
            )
        }
        _state.value.snapshot?.let { snapshot ->
            WidgetData.save(
                getApplication(), snapshot, _state.value.selectedStationId,
            )
        }
    }

    /**
     * Exécute un contrôle après confirmation explicite dans l'interface.
     * En réel : envoi au cloud puis relecture complète pour retour d'état.
     * En démo : transformation locale uniquement, aucun envoi.
     */
    fun performControl(
        label: String,
        realAction: suspend (IzyClient) -> Unit,
        demoTransform: (Snapshot) -> Snapshot,
    ) {
        if (_state.value.sendingControl) return
        if (_state.value.standalone) {
            _state.update {
                it.copy(
                    infoMessage = "Contrôles indisponibles sans " +
                        "compte Isypower : lecture seule des sources " +
                        "connectées.",
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    sendingControl = true,
                    errorMessage = null,
                    errorCode = null,
                    infoMessage = null,
                )
            }
            try {
                // Lecture en cours : les contrôles restent actifs
                // pour préparer/confirmer, l'envoi attend la fin
                // de la lecture pour ne pas écraser son résultat
                // (borné, les délais cloud sont de 15-20 s).
                var waitedMs = 0
                while (_state.value.refreshing && waitedMs < 35_000) {
                    kotlinx.coroutines.delay(200)
                    waitedMs += 200
                }
                if (_state.value.demo) {
                    val current = _state.value.snapshot
                    if (current != null) {
                        _state.update { it.copy(snapshot = demoTransform(current)) }
                    }
                    _state.update {
                        it.copy(
                            sendingControl = false,
                            commandOutcomeSeq =
                                it.commandOutcomeSeq + 1,
                            commandOutcomeConfirmed = true,
                            infoMessage = "$label : appliqué " +
                                "en mode démo (aucun envoi).",
                        )
                    }
                } else {
                    // Contrôles spécifiques Isypower : couplage assumé, voir
                    // ARCHITECTURE.md. La relecture passe par le connecteur.
                    val currentProvider = provider as? IsypowerProvider
                        ?: throw IzyException(null, null, "Session absente, reconnectez-vous.")
                    realAction(currentProvider.client)
                    val snapshot = currentProvider.fetchSnapshot()
                    store.saveSnapshotCache(snapshot)
                    _state.update {
                        it.copy(
                            snapshot = publish(snapshot),
                            sendingControl = false,
                            commandOutcomeSeq =
                                it.commandOutcomeSeq + 1,
                            commandOutcomeConfirmed = true,
                            fromCache = false,
                            infoMessage = "$label : commande envoyée, état relu depuis le cloud.",
                        )
                    }
                }
                scheduleEphemeralInfoClear()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        sendingControl = false,
                        commandOutcomeSeq =
                            it.commandOutcomeSeq + 1,
                        commandOutcomeConfirmed = false,
                        errorMessage = "$label : ${userMessage(e)}",
                        errorCode = (e as? IzyException)?.diagnosticCode,
                    )
                }
            }
        }
    }

    /**
     * Bascule LED Titan (v0.3.78-dev) : LOCAL prioritaire
     * (Indevolt.SetData point 7265, Khirale + doc Indevolt),
     * cloud Stefan seulement si le local est indisponible
     * ou refusé, ou si la Titan est réglée en mode Cloud.
     * Les tests Expert LOCAL_ONLY / CLOUD_ONLY sont
     * indépendants, sans repli, un bouton par voie, résultat
     * conservé en diagnostic sans identifiant. Après envoi,
     * relecture locale ciblée bornée de cette seule Titan
     * (7171), jamais de cycle cloud complet. 35005 n'est
     * pas réessayé : inefficace en v0.3.45-dev.
     */
    fun performLedControl(
        label: String,
        deviceId: Long,
        target: Int,
        serial: String?,
        route: TitanLedRoute = TitanLedRoute.AUTO_LOCAL_FIRST,
    ) {
        if (_state.value.sendingControl ||
            _state.value.ledPendingTargets.containsKey(deviceId)
        ) return
        val config0 = _state.value.titanConfigs
            .firstOrNull { it.deviceId == deviceId }
        val localConfigured = config0 != null &&
            TitanLed.autoUsesLocal(config0.mode, config0.enabled)
        if (_state.value.standalone &&
            route == TitanLedRoute.CLOUD_ONLY
        ) {
            _state.update {
                it.copy(
                    infoMessage = "Test LED cloud indisponible " +
                        "sans compte Isypower : utilisez le " +
                        "test local.",
                )
            }
            return
        }
        if (_state.value.standalone && !localConfigured &&
            !_state.value.demo
        ) {
            _state.update {
                it.copy(
                    infoMessage = "LED indisponibles sans " +
                        "compte Isypower ni Titan locale " +
                        "configurée.",
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    sendingControl = true,
                    ledPendingTargets =
                        it.ledPendingTargets + (deviceId to target),
                    errorMessage = null,
                    errorCode = null,
                    infoMessage = null,
                )
            }
            try {
                var waitedMs = 0
                while (_state.value.refreshing && waitedMs < 35_000) {
                    kotlinx.coroutines.delay(200)
                    waitedMs += 200
                }
                if (_state.value.demo) {
                    _state.update {
                        it.copy(
                            sendingControl = false,
                            ledPendingTargets =
                                it.ledPendingTargets - deviceId,
                            ledLastCommanded =
                                it.ledLastCommanded +
                                    (deviceId to target),
                            commandOutcomeSeq =
                                it.commandOutcomeSeq + 1,
                            commandOutcomeConfirmed = true,
                            ledDiagnostics =
                                it.ledDiagnostics + (deviceId to
                                    TitanLed.diagnostic(
                                        target,
                                        "démo, aucun envoi",
                                        emptyList(), false, false,
                                    )),
                            infoMessage = "$label : appliqué en " +
                                "mode démo (aucun envoi).",
                        )
                    }
                    scheduleEphemeralInfoClear()
                    return@launch
                }
                val config = _state.value.titanConfigs
                    .firstOrNull { it.deviceId == deviceId }
                val localAvailable = config != null &&
                    TitanLed.autoUsesLocal(
                        config.mode, config.enabled,
                    )
                suspend fun sendLocal(): String {
                    val cfg = config ?: throw IzyException(
                        null, null,
                        "Titan locale non configurée.",
                    )
                    val mutex = localMutexes.getOrPut(
                        "titan:" + cfg.deviceId,
                    ) { Mutex() }
                    return mutex.withLock {
                        TitanLocalSync.setLed(cfg, target)
                    }
                }
                suspend fun sendCloud(): String {
                    val sn = serial ?: throw IzyException(
                        null, null,
                        "Numéro de série absent : envoi " +
                            "cloud LED impossible.",
                    )
                    val currentProvider =
                        provider as? IsypowerProvider
                            ?: throw IzyException(
                                null, null,
                                "Session absente, " +
                                    "reconnectez-vous.",
                            )
                    return "cloud accepté (" +
                        currentProvider.client
                            .setBatteryLed(sn, target) + ")"
                }
                val routeResponse: String = when (route) {
                    TitanLedRoute.LOCAL_ONLY -> sendLocal()
                    TitanLedRoute.CLOUD_ONLY -> sendCloud()
                    TitanLedRoute.AUTO_LOCAL_FIRST -> {
                        if (localAvailable) {
                            try {
                                sendLocal()
                            } catch (localError: Throwable) {
                                if (localError is
                                    kotlinx.coroutines
                                        .CancellationException
                                ) throw localError
                                if (_state.value.standalone) {
                                    throw localError
                                }
                                // Local indisponible/refusé :
                                // repli cloud unique, tracé.
                                val reason = userMessage(
                                    localError,
                                ).take(90)
                                try {
                                    "local indisponible " +
                                        "($reason) → repli " +
                                        sendCloud()
                                } catch (cloudError: Throwable) {
                                    if (cloudError is
                                        kotlinx.coroutines
                                            .CancellationException
                                    ) throw cloudError
                                    throw IzyException(
                                        null, null,
                                        "Local : $reason · " +
                                            "cloud : " +
                                            userMessage(cloudError),
                                    )
                                }
                            }
                        } else {
                            sendCloud()
                        }
                    }
                }
                _state.update { it.copy(sendingControl = false) }
                var readBack: TitanLedMode? = null
                val readings = mutableListOf<String>()
                if (localAvailable && config != null) {
                    for (delayMs in listOf(
                        800L, 1_700L, 3_000L, 5_000L,
                    )) {
                        kotlinx.coroutines.delay(delayMs)
                        val result = fetchTitanOneResult(config)
                        readBack = result.ledMode
                        readings += when {
                            result.error != null ->
                                "lecture en échec"
                            readBack == TitanLedMode.ON ->
                                "allumées"
                            readBack == TitanLedMode.OFF ->
                                "éteintes"
                            else -> "non remonté"
                        }
                        if ((target == 1 &&
                                readBack == TitanLedMode.ON) ||
                            (target == 0 &&
                                readBack == TitanLedMode.OFF)
                        ) break
                    }
                }
                val confirmed = (target == 1 &&
                    readBack == TitanLedMode.ON) ||
                    (target == 0 &&
                        readBack == TitanLedMode.OFF)
                _state.update {
                    it.copy(
                        sendingControl = false,
                        commandOutcomeSeq =
                            it.commandOutcomeSeq + 1,
                        // Éclair seulement si l'état relu
                        // en local confirme la cible ;
                        // cloud seul ou propagation non
                        // lue = retour discret.
                        commandOutcomeConfirmed = confirmed,
                        ledPendingTargets =
                            it.ledPendingTargets - deviceId,
                        ledLastCommanded =
                            it.ledLastCommanded + (deviceId to target),
                        ledDiagnostics =
                            it.ledDiagnostics + (deviceId to
                                TitanLed.diagnostic(
                                    target, routeResponse,
                                    readings, confirmed,
                                    localAvailable,
                                )),
                        infoMessage = when {
                            confirmed -> "$label : commande " +
                                "envoyée, état relu en local."
                            localAvailable -> "$label : " +
                                "commande acceptée, état " +
                                "local pas encore confirmé " +
                                "(détail en mode Expert)."
                            else -> "$label : commande " +
                                "envoyée via le cloud. État " +
                                "non remonté par le cloud : " +
                                "configurez le mode local " +
                                "pour le lire."
                        },
                    )
                }
                scheduleEphemeralInfoClear()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) {
                    throw e
                }
                _state.update {
                    it.copy(
                        sendingControl = false,
                        commandOutcomeSeq =
                            it.commandOutcomeSeq + 1,
                        commandOutcomeConfirmed = false,
                        ledPendingTargets =
                            it.ledPendingTargets - deviceId,
                        ledDiagnostics =
                            it.ledDiagnostics + (deviceId to
                                ("Diagnostic LED : envoi refusé " +
                                    "ou interrompu · voie " +
                                    route.label + " · " +
                                    userMessage(e))),
                        errorMessage = "$label : ${userMessage(e)}",
                        errorCode =
                            (e as? IzyException)?.diagnosticCode,
                    )
                }
            }
        }
    }

    /**
     * Limiteur de puissance Deye local (v0.3.77-dev, Expert
     * seulement côté interface, confirmation résumée avant
     * appel) : écriture registre 40 bornée 0..100 %, un envoi,
     * relecture du registre, puis rafraîchissement des sources.
     * Aucun identifiant dans les messages.
     */
    fun setDeyePowerLimit(sourceId: String, percent: Int) {
        if (_state.value.sendingControl) return
        val config = _state.value.pvSources
            .firstOrNull { it.sourceId == sourceId } ?: return
        if (_state.value.demo) {
            _state.update {
                it.copy(
                    commandOutcomeSeq =
                        it.commandOutcomeSeq + 1,
                    commandOutcomeConfirmed = true,
                    infoMessage = "Limiteur Deye : appliqué en " +
                        "mode démo (aucun envoi).",
                )
            }
            scheduleEphemeralInfoClear()
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    sendingControl = true,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                val secrets = store.loadSourceSecrets(sourceId)
                    ?: emptyMap()
                val effective = config.copy(
                    kind = fr.sos82.isycloudbuddy.domain
                        .PvSourceKind.SOLARMAN_LOCAL,
                )
                val provider = PvSourcesSync
                    .providerFor(effective, secrets)
                    as? fr.sos82.isycloudbuddy.provider
                        .solarmanlocal.SolarmanLocalProvider
                    ?: throw ProviderException.Service(
                        "Source locale Deye introuvable.",
                    )
                val readBack = provider.writeActivePowerLimit(
                    percent.coerceIn(0, 100),
                )
                _state.update {
                    it.copy(
                        sendingControl = false,
                        commandOutcomeSeq =
                            it.commandOutcomeSeq + 1,
                        commandOutcomeConfirmed =
                            kotlin.math.abs(
                                readBack -
                                    percent.coerceIn(0, 100),
                            ) <= 1.0,
                        infoMessage = "Limiteur Deye : " +
                            "${readBack.toInt()} % relu sur " +
                            "l'appareil après envoi.",
                    )
                }
                refreshExternal(force = true)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        sendingControl = false,
                        commandOutcomeSeq =
                            it.commandOutcomeSeq + 1,
                        commandOutcomeConfirmed = false,
                        errorMessage = "Limiteur Deye : " +
                            ((e as? ProviderException)?.message
                                ?: e.message
                                ?: "envoi impossible."),
                    )
                }
            }
        }
    }

    // --- Programmes batteries cloud (v0.3.43) ---
    // Lecture getBatteryCalendar, écritures add/update/
    // delete/select prouvées ou supposées analogues,
    // un envoi chacune, relecture après chaque action.
    // Aucun identifiant dans les messages.

    private fun updateCloudPrograms(
        deviceId: Long,
        transform: (CloudProgramsState) ->
            CloudProgramsState,
    ) {
        _state.update { state ->
            val current = state.cloudPrograms[deviceId]
                ?: CloudProgramsState()
            state.copy(
                cloudPrograms = state.cloudPrograms +
                    (deviceId to transform(current)),
            )
        }
    }

    private fun cloudResultText(
        action: String,
        result: fr.sos82.isycloudbuddy.provider.isypower
            .IzyClient.CloudProgramResult,
    ): String {
        val http = result.httpCode
            ?.let { "HTTP $it" } ?: "réseau injoignable"
        val api = result.apiCode
            ?.let { ", code métier $it" } ?: ""
        val msg = result.message
            ?.takeIf { it.isNotBlank() }
            ?.let { " — $it" } ?: ""
        return "$action : $http$api$msg."
    }

    private fun updateEvCalendar(
        deviceId: Long,
        transform: (EvCalendarState) -> EvCalendarState,
    ) {
        _state.update { state ->
            val current = state.evCalendars[deviceId]
                ?: EvCalendarState()
            state.copy(
                evCalendars = state.evCalendars +
                    (deviceId to transform(current)),
            )
        }
    }

    private fun evCalendarResultText(
        action: String,
        result: IzyClient.EvCalendarResult,
    ): String {
        val http = result.httpCode
            ?.let { "HTTP $it" } ?: "réseau injoignable"
        val api = result.apiCode
            ?.let { ", code métier $it" } ?: ""
        val msg = result.message
            ?.takeIf { it.isNotBlank() }
            ?.let { " — $it" } ?: ""
        return "$action : $http$api$msg."
    }

    /**
     * Lecture du planificateur borne (v0.3.84-dev) :
     * GET getEvCalendarV2/{série} prouvé en réel.
     * Lecture seule, aucun candidat refusé réessayé.
     */
    fun loadEvCalendar(
        deviceId: Long,
        serial: String?,
        force: Boolean = false,
    ) {
        val sn = serial ?: run {
            updateEvCalendar(deviceId) {
                it.copy(
                    loading = false,
                    error = "Numéro de série de la " +
                        "borne absent : calendrier " +
                        "illisible.",
                )
            }
            return
        }
        if (_state.value.demo ||
            _state.value.standalone
        ) return
        val current = _state.value.evCalendars[deviceId]
        if (current?.loading == true ||
            current?.busy == true
        ) return
        if (!force && current?.calendar != null) return
        updateEvCalendar(deviceId) {
            it.copy(loading = true, error = null)
        }
        viewModelScope.launch {
            val provider = provider as? IsypowerProvider
            if (provider == null) {
                updateEvCalendar(deviceId) {
                    it.copy(
                        loading = false,
                        error = "Session absente, " +
                            "reconnectez-vous.",
                    )
                }
                return@launch
            }
            val result = provider.client
                .fetchEvCalendar(sn)
            updateEvCalendar(deviceId) { state ->
                if (result.accepted &&
                    result.calendar != null
                ) {
                    state.copy(
                        calendar = result.calendar,
                        loading = false,
                        error = null,
                        readAtMs =
                            System.currentTimeMillis(),
                        lastResult = evCalendarResultText(
                            "Lecture du calendrier",
                            result,
                        ),
                    )
                } else {
                    state.copy(
                        loading = false,
                        error = "Lecture du calendrier " +
                            "impossible : " +
                            evCalendarResultText(
                                "getEvCalendarV2",
                                result,
                            ),
                        lastResult = evCalendarResultText(
                            "Lecture du calendrier",
                            result,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Test Expert saveEvCalendar (v0.3.84-dev) :
     * relecture, réécriture à l'identique en un seul
     * envoi, relecture et comparaison canonique.
     * Aucun réessai automatique, résultat conservé
     * sous le bouton du candidat.
     */
    fun testEvCalendarWrite(
        candidate:
            fr.sos82.isycloudbuddy.domain
                .EvCalendarWriteCandidate,
        deviceId: Long,
        serial: String?,
    ) {
        val sn = serial ?: return
        if (_state.value.demo ||
            _state.value.standalone
        ) return
        val current = _state.value.evCalendars[deviceId]
        if (current?.busy == true ||
            current?.loading == true
        ) return
        updateEvCalendar(deviceId) {
            it.copy(busy = true, error = null)
        }
        viewModelScope.launch {
            val provider = provider as? IsypowerProvider
            fun finish(text: String, error: String? = null) {
                updateEvCalendar(deviceId) { state ->
                    state.copy(
                        busy = false,
                        error = error,
                        lastResult = text,
                        writeResults =
                            state.writeResults +
                                (candidate.name to text),
                    )
                }
            }
            if (provider == null) {
                finish(
                    "Session absente, reconnectez-vous.",
                    "Session absente, reconnectez-vous.",
                )
                return@launch
            }
            val before = provider.client.fetchEvCalendar(sn)
            val beforeCalendar = before.calendar
            if (!before.accepted ||
                beforeCalendar == null
            ) {
                val text = "Test interrompu avant " +
                    "écriture : " +
                    evCalendarResultText(
                        "relecture initiale", before,
                    )
                finish(text, text)
                return@launch
            }
            val write = provider.client
                .saveEvCalendarIdentical(
                    sn, candidate, beforeCalendar,
                )
            val after = provider.client.fetchEvCalendar(sn)
            val afterCalendar = after.calendar
            val comparison = when {
                afterCalendar == null ->
                    "relecture après envoi illisible : " +
                        evCalendarResultText(
                            "getEvCalendarV2", after,
                        )
                afterCalendar.canonical ==
                    beforeCalendar.canonical ->
                    "calendrier relu identique à " +
                        "la lecture initiale"
                else ->
                    "calendrier relu différent de " +
                        "la lecture initiale"
            }
            if (afterCalendar != null) {
                updateEvCalendar(deviceId) {
                    it.copy(
                        calendar = afterCalendar,
                        readAtMs =
                            System.currentTimeMillis(),
                    )
                }
            }
            val text = evCalendarResultText(
                candidate.label, write,
            ) + " Comparaison : $comparison."
            finish(
                text,
                if (write.accepted &&
                    afterCalendar?.canonical ==
                    beforeCalendar.canonical
                ) {
                    null
                } else {
                    text
                },
            )
        }
    }

    /**
     * Gestion complète du planificateur borne
     * (v0.3.85-dev) : relecture fraîche, construction
     * du corps data sur cette lecture (autres
     * programmes et champs inconnus préservés), un
     * seul POST saveEvCalendar/{série} prouvé, puis
     * relecture et comparaison au résultat attendu.
     * Aucun réessai automatique ; refus ou écart dit
     * honnêtement, jamais de faux succès.
     */
    fun applyEvCalendarAction(
        action: fr.sos82.isycloudbuddy.domain
            .EvCalendarAction,
        deviceId: Long,
        serial: String?,
    ) {
        val sn = serial ?: return
        if (_state.value.demo ||
            _state.value.standalone
        ) return
        val current = _state.value.evCalendars[deviceId]
        if (current?.busy == true ||
            current?.loading == true
        ) return
        updateEvCalendar(deviceId) {
            it.copy(busy = true, error = null)
        }
        viewModelScope.launch {
            val provider = provider as? IsypowerProvider
            fun finish(text: String, error: String? = null) {
                updateEvCalendar(deviceId) { state ->
                    state.copy(
                        busy = false,
                        error = error,
                        lastResult = text,
                    )
                }
            }
            if (provider == null) {
                finish(
                    "Session absente, reconnectez-vous.",
                    "Session absente, reconnectez-vous.",
                )
                return@launch
            }
            val before = provider.client.fetchEvCalendar(sn)
            val beforeCalendar = before.calendar
            if (!before.accepted ||
                beforeCalendar == null
            ) {
                val text = "Action interrompue avant " +
                    "envoi : " +
                    evCalendarResultText(
                        "relecture initiale", before,
                    )
                finish(text, text)
                return@launch
            }
            val body = fr.sos82.isycloudbuddy.domain
                .EvCalendar.applyAction(
                    beforeCalendar, action,
                )
            if (body == null) {
                val text = "Action interrompue avant " +
                    "envoi : le programme visé " +
                    "n'existe plus dans le " +
                    "calendrier relu. Relisez la " +
                    "liste puis réessayez."
                updateEvCalendar(deviceId) {
                    it.copy(
                        calendar = beforeCalendar,
                        readAtMs =
                            System.currentTimeMillis(),
                    )
                }
                finish(text, text)
                return@launch
            }
            val write = provider.client
                .saveEvCalendar(sn, body)
            val after = provider.client.fetchEvCalendar(sn)
            val afterCalendar = after.calendar
            if (afterCalendar != null) {
                updateEvCalendar(deviceId) {
                    it.copy(
                        calendar = afterCalendar,
                        readAtMs =
                            System.currentTimeMillis(),
                    )
                }
            }
            val confirmed = write.accepted &&
                afterCalendar != null &&
                fr.sos82.isycloudbuddy.domain
                    .EvCalendar.matchesExpected(
                        body, afterCalendar,
                    )
            val comparison = when {
                afterCalendar == null ->
                    "relecture après envoi illisible : " +
                        evCalendarResultText(
                            "getEvCalendarV2", after,
                        )
                confirmed ->
                    "calendrier relu conforme au " +
                        "résultat attendu"
                else ->
                    "calendrier relu différent du " +
                        "résultat attendu, vérifiez " +
                        "la liste ci-dessus"
            }
            val text = evCalendarResultText(
                "saveEvCalendar", write,
            ) + " Comparaison : $comparison."
            finish(text, if (confirmed) null else text)
        }
    }

    /** Lit les programmes d'une batterie (si pas déjà lus). */
    fun loadCloudPrograms(
        device: fr.sos82.isycloudbuddy.domain.Device,
        force: Boolean = false,
    ) {
        val serial = device.serial ?: return
        if (_state.value.demo ||
            _state.value.standalone
        ) {
            return
        }
        val current = _state.value
            .cloudPrograms[device.deviceId]
        if (current?.loading == true) return
        if (!force && current?.list != null) return
        updateCloudPrograms(device.deviceId) {
            it.copy(loading = true, error = null)
        }
        viewModelScope.launch {
            val provider = provider as? IsypowerProvider
            if (provider == null) {
                updateCloudPrograms(device.deviceId) {
                    it.copy(
                        loading = false,
                        error = "Session absente, " +
                            "reconnectez-vous.",
                    )
                }
                return@launch
            }
            val result = provider.client
                .fetchCloudPrograms(serial)
            updateCloudPrograms(device.deviceId) { state ->
                if (result.accepted && result.list != null) {
                    state.copy(
                        list = result.list,
                        loading = false,
                        error = null,
                        readAtMs =
                            System.currentTimeMillis(),
                        lastResult = cloudResultText(
                            "Lecture des programmes",
                            result,
                        ),
                    )
                } else {
                    // Données connues conservées, datées.
                    state.copy(
                        loading = false,
                        error = "Lecture des programmes " +
                            "impossible : " +
                            cloudResultText(
                                "getBatteryCalendar",
                                result,
                            ),
                        lastResult = cloudResultText(
                            "Lecture des programmes",
                            result,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Action programme : un envoi, relecture des
     * programmes, relecture complète de l'état cloud
     * (mode, périodes) si acceptée. Refus = message
     * honnête, aucun réessai automatique.
     */
    private fun cloudProgramAction(
        device: fr.sos82.isycloudbuddy.domain.Device,
        label: String,
        action: suspend (
            fr.sos82.isycloudbuddy.provider.isypower
                .IzyClient,
            String,
        ) -> fr.sos82.isycloudbuddy.provider.isypower
            .IzyClient.CloudProgramResult,
    ) {
        val serial = device.serial ?: return
        if (_state.value.demo ||
            _state.value.standalone
        ) {
            return
        }
        val current = _state.value
            .cloudPrograms[device.deviceId]
        if (current?.busy == true) return
        updateCloudPrograms(device.deviceId) {
            it.copy(busy = true, error = null)
        }
        viewModelScope.launch {
            val provider = provider as? IsypowerProvider
            if (provider == null) {
                updateCloudPrograms(device.deviceId) {
                    it.copy(
                        busy = false,
                        error = "Session absente, " +
                            "reconnectez-vous.",
                    )
                }
                return@launch
            }
            try {
                val result = action(provider.client, serial)
                val reread = provider.client
                    .fetchCloudPrograms(serial)
                val stamp = java.text.SimpleDateFormat(
                    "d MMM 'à' H 'h' mm 'min' ss",
                    java.util.Locale.FRENCH,
                ).format(java.util.Date())
                val comparison = reread.list?.let { list ->
                    " Programmes relus après envoi : " +
                        "${list.programs.size} programme(s)" +
                        (list.selected?.let {
                            ", sélectionné n° ${it + 1}"
                        } ?: "") + "."
                } ?: " Relecture des programmes " +
                    "impossible après envoi."
                val datedResult = "Test du $stamp — " +
                    cloudResultText(label, result) +
                    comparison
                updateCloudPrograms(device.deviceId) { state ->
                    state.copy(
                        busy = false,
                        list = reread.list ?: state.list,
                        readAtMs = if (reread.list != null) {
                            System.currentTimeMillis()
                        } else {
                            state.readAtMs
                        },
                        error = if (result.accepted) {
                            null
                        } else {
                            "$label refusé par le cloud : " +
                                cloudResultText(label, result) +
                                " Rien n'a été réessayé " +
                                "automatiquement ; vérifiez " +
                                "dans l'application officielle."
                        },
                        lastResult = datedResult,
                    )
                }
                if (result.accepted) {
                    val snapshot = provider.fetchSnapshot()
                    store.saveSnapshotCache(snapshot)
                    _state.update {
                        it.copy(
                            snapshot = publish(snapshot),
                            fromCache = false,
                            infoMessage = "$label : " +
                                "envoyé et relu depuis " +
                                "le cloud.",
                        )
                    }
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                updateCloudPrograms(device.deviceId) {
                    it.copy(
                        busy = false,
                        error = "$label : " +
                            userMessage(e) +
                            " Vérifiez dans " +
                            "l'application officielle " +
                            "avant tout nouvel essai.",
                    )
                }
            }
        }
    }

    /** Active un programme : select + mode Calendrier. */
    fun activateCloudProgram(
        device: fr.sos82.isycloudbuddy.domain.Device,
        index: Int,
        programName: String,
    ) {
        cloudProgramAction(
            device,
            "Activation du programme « $programName »",
        ) { client, serial ->
            val selected = client.selectCloudProgram(
                serial, index,
            )
            if (!selected.accepted) {
                selected
            } else if (device.batteryCmd?.controlMode != 2) {
                try {
                    client.setBatteryMode(serial, 2)
                    selected
                } catch (e: IzyException) {
                    fr.sos82.isycloudbuddy.provider.isypower
                        .IzyClient.CloudProgramResult(
                            e.httpCode, e.apiCode,
                            "Programme sélectionné mais " +
                                "passage en mode " +
                                "Calendrier refusé : " +
                                (e.message ?: ""),
                        )
                }
            } else {
                selected
            }
        }
    }

    /** Retour au pilotage Intelligent. */
    fun cloudProgramIntelligent(
        device: fr.sos82.isycloudbuddy.domain.Device,
    ) {
        cloudProgramAction(
            device, "Retour Intelligent",
        ) { client, serial ->
            try {
                client.setBatteryMode(serial, 0)
                fr.sos82.isycloudbuddy.provider.isypower
                    .IzyClient.CloudProgramResult(
                        200, 200, null,
                    )
            } catch (e: IzyException) {
                fr.sos82.isycloudbuddy.provider.isypower
                    .IzyClient.CloudProgramResult(
                        e.httpCode, e.apiCode, e.message,
                    )
            }
        }
    }

    /** Crée (index null) ou modifie un programme. */
    fun saveCloudProgram(
        device: fr.sos82.isycloudbuddy.domain.Device,
        draft: fr.sos82.isycloudbuddy.domain
            .CloudProgramDraft,
    ) {
        val program = draft.toProgram()
        val index = draft.index
        cloudProgramAction(
            device,
            if (index == null) {
                "Création du programme " +
                    "« ${program.name} »"
            } else {
                "Modification du programme " +
                    "« ${program.name} »"
            },
        ) { client, serial ->
            if (index == null) {
                client.addCloudProgram(serial, program)
            } else {
                client.updateCloudProgram(
                    serial, index, program,
                )
            }
        }
    }

    /** Supprime un programme par son index. */
    fun deleteCloudProgram(
        device: fr.sos82.isycloudbuddy.domain.Device,
        index: Int,
        programName: String,
    ) {
        cloudProgramAction(
            device,
            "Suppression du programme « $programName »",
        ) { client, serial ->
            client.deleteCloudProgram(serial, index)
        }
    }

    /**
     * Suppression par une variante Expert précise
     * (v0.3.44), sur le programme désigné par
     * l'utilisateur : un seul envoi, jamais enchaînée
     * après un refus de la voie principale.
     */
    fun deleteCloudProgramVariant(
        device: fr.sos82.isycloudbuddy.domain.Device,
        index: Int,
        programName: String,
        variant: fr.sos82.isycloudbuddy.domain
            .CloudDeleteVariant,
    ) {
        cloudProgramAction(
            device,
            "Suppression du programme « $programName »" +
                " (${variant.label})",
        ) { client, serial ->
            client.deleteCloudProgramVariant(
                serial, index, variant,
            )
        }
    }

    // --- Alerte veille jour rouge (v0.3.45-dev) ---
    // Logique pure dans domain/TempoAlert.kt. Aucune
    // bascule silencieuse : l'activation réutilise
    // activateCloudProgram (select + mode Calendrier) et
    // n'est appelée qu'après confirmation dans la carte
    // Batteries → Planification (ui/TempoAlertUi.kt).

    /** Lectures programmes déjà forcées pour une alerte. */
    private val tempoAlertRefreshedFor = mutableSetOf<String>()

    private fun saveTempoAlertSettings(
        settings: TempoAlertSettings,
    ) {
        _state.update { it.copy(tempoAlertSettings = settings) }
        viewModelScope.launch {
            store.saveTempoAlertSettings(settings)
        }
    }

    private fun saveTempoAlertState(state: TempoAlertState) {
        _state.update { it.copy(tempoAlertState = state) }
        viewModelScope.launch { store.saveTempoAlertState(state) }
    }

    /** Interrupteur de l'alerte (activée par défaut). */
    fun setTempoAlertEnabled(enabled: Boolean) {
        saveTempoAlertSettings(
            _state.value.tempoAlertSettings.copy(enabled = enabled),
        )
    }

    /** Désigne le programme Tempo d'une Titan (nom + index). */
    fun designateTempoProgram(
        deviceId: Long,
        programName: String,
        programIndex: Int,
    ) {
        val settings = _state.value.tempoAlertSettings
        saveTempoAlertSettings(
            settings.withChoice(
                deviceId,
                settings.choiceFor(deviceId).copy(
                    tempoProgramName = programName,
                    tempoProgramIndex = programIndex,
                ),
            ),
        )
    }

    /** Désigne le programme habituel d'une Titan. */
    fun designateUsualProgram(
        deviceId: Long,
        programName: String,
        programIndex: Int,
    ) {
        val settings = _state.value.tempoAlertSettings
        saveTempoAlertSettings(
            settings.withChoice(
                deviceId,
                settings.choiceFor(deviceId).copy(
                    usualProgramName = programName,
                    usualProgramIndex = programIndex,
                    usualIntelligent = false,
                ),
            ),
        )
    }

    /** Retour habituel = pilotage Intelligent. */
    fun designateUsualIntelligent(deviceId: Long) {
        val settings = _state.value.tempoAlertSettings
        saveTempoAlertSettings(
            settings.withChoice(
                deviceId,
                settings.choiceFor(deviceId).copy(
                    usualProgramName = null,
                    usualProgramIndex = null,
                    usualIntelligent = true,
                ),
            ),
        )
    }

    /** « Pas cette fois » : silence pour ce jour rouge. */
    fun dismissTempoAlert(decision: TempoAlertDecision) {
        saveTempoAlertState(
            _state.value.tempoAlertState.dismiss(decision),
        )
    }

    /**
     * Active le programme Tempo depuis l'alerte (après
     * confirmation) et arme la proposition de retour.
     */
    fun activateTempoFromAlert(
        device: fr.sos82.isycloudbuddy.domain.Device,
        decision: TempoAlertDecision,
    ) {
        val index = decision.programIndex ?: return
        val name = decision.programName ?: return
        val redDate = decision.redDate ?: return
        saveTempoAlertState(
            _state.value.tempoAlertState
                .markTempoActivated(device.deviceId, redDate),
        )
        activateCloudProgram(device, index, name)
    }

    /** Retour au programme habituel / Intelligent, confirmé. */
    fun returnFromTempoAlert(
        device: fr.sos82.isycloudbuddy.domain.Device,
        decision: TempoAlertDecision,
    ) {
        saveTempoAlertState(
            _state.value.tempoAlertState
                .markReturned(device.deviceId),
        )
        when (decision.kind) {
            TempoAlertKind.RETURN_USUAL -> {
                val index = decision.programIndex ?: return
                val name = decision.programName ?: return
                activateCloudProgram(device, index, name)
            }
            TempoAlertKind.RETURN_INTELLIGENT ->
                cloudProgramIntelligent(device)
            else -> Unit
        }
    }

    /**
     * Crée le programme Tempo depuis le modèle existant
     * « Tempo rouge » (après confirmation) et le désigne.
     * L'activation reste un geste séparé : le bandeau
     * proposera ensuite « Activer ».
     */
    fun createTempoProgramFromTemplate(
        device: fr.sos82.isycloudbuddy.domain.Device,
    ) {
        val template = fr.sos82.isycloudbuddy.domain
            .CloudProgramTemplates.all
            .firstOrNull { it.id == "tempo-rouge" } ?: return
        val draft = template.draft(
            java.util.UUID.randomUUID().toString(),
            List(4) { java.util.UUID.randomUUID().toString() },
        )
        // Désignation par nom dès maintenant : la résolution
        // retrouvera le programme une fois créé et relu.
        val settings = _state.value.tempoAlertSettings
        saveTempoAlertSettings(
            settings.withChoice(
                device.deviceId,
                settings.choiceFor(device.deviceId).copy(
                    tempoProgramName = draft.name,
                    tempoProgramIndex = null,
                ),
            ),
        )
        saveCloudProgram(device, draft)
    }

    /** Bascule Simple/Expert, persistée, Simple par défaut. */
    fun setExpertMode(expert: Boolean) {
        saveUserSettings(_state.value.settings.copy(expertMode = expert))
    }

    /** Bandeaux translucides (v0.3.72) : option persistée,
     *  éteinte par défaut, aperçu immédiat. */
    fun setTranslucentBars(enabled: Boolean) {
        saveUserSettings(
            _state.value.settings.copy(translucentBars = enabled),
        )
    }

    /** Style verre partout (v0.3.75-dev) : option
     *  persistée, éteinte par défaut, aperçu immédiat. */
    fun setGlassStyle(enabled: Boolean) {
        saveUserSettings(
            _state.value.settings.copy(glassStyle = enabled),
        )
    }

    /** Barre du bas flottante verre (v0.3.75-dev) : option
     *  séparée, persistée, éteinte par défaut. */
    fun setFloatingBar(enabled: Boolean) {
        saveUserSettings(
            _state.value.settings.copy(floatingBar = enabled),
        )
    }

    /** Source du graphique Puissances du jour, persistée (v0.3.25). */
    fun setDayCurveSource(
        source: fr.sos82.isycloudbuddy.domain.DayCurveSource,
    ) {
        saveUserSettings(
            _state.value.settings.copy(dayCurveSource = source),
        )
    }

    fun saveUserSettings(settings: SecureStore.UserSettings) {
        _state.update { it.copy(settings = settings) }
        viewModelScope.launch { store.saveUserSettings(settings) }
    }

    // --- Planificateur batteries (v0.3.27) ---
    // Règles locales évaluées par BatteryPlannerExecutor, en
    // arrière-plan comme à chaque changement ici. Aucune action
    // sans règle créée et activée explicitement.

    /**
     * Service de premier plan partagé surveillance renforcée /
     * mode tablette planificateur (v0.3.28) : démarré si l'une
     * des deux fonctions choisies par l'utilisateur est active,
     * arrêté sinon. Jamais en démo.
     */
    private fun syncContinuousService() {
        if (_state.value.demo) return
        val notif = _state.value.notificationSettings
        val monitoring = notif.enabled && notif.enhancedMonitoring
        val tablet = _state.value.planner.tabletMode &&
            !_state.value.standalone
        if (monitoring || tablet) {
            fr.sos82.isycloudbuddy.notify
                .EnhancedMonitoringService.start(
                    getApplication(), tablet = tablet && !monitoring,
                )
        } else {
            fr.sos82.isycloudbuddy.notify
                .EnhancedMonitoringService.stop(getApplication())
        }
    }

    private fun persistPlanner(state: PlannerState) {
        _state.update { it.copy(planner = state) }
        syncContinuousService()
        viewModelScope.launch {
            // Ne pas écraser les champs tenus par l'arrière-plan
            // (dernière évaluation, échéance armée) avec une
            // copie d'interface possiblement plus ancienne.
            val stored = store.loadPlannerState()
            store.savePlannerState(
                state.copy(
                    lastEvaluatedMs = maxOf(
                        state.lastEvaluatedMs, stored.lastEvaluatedMs,
                    ),
                    nextDeadlineMs = stored.nextDeadlineMs,
                ),
            )
            fr.sos82.isycloudbuddy.notify.RefreshWorker
                .updateSchedule(getApplication())
            if (!_state.value.demo && !_state.value.standalone) {
                val next = fr.sos82.isycloudbuddy.notify
                    .BatteryPlannerExecutor.evaluate(
                        getApplication(), store,
                        _state.value.snapshot,
                    )
                _state.update { it.copy(planner = next) }
            } else {
                fr.sos82.isycloudbuddy.notify
                    .BatteryPlannerExecutor.scheduleNext(
                        getApplication(), state, store,
                    )
            }
        }
    }

    fun savePlannerRule(rule: BatteryRule) {
        val current = _state.value.planner
        val rules = if (current.rules.any { it.id == rule.id }) {
            current.rules.map { if (it.id == rule.id) rule else it }
        } else {
            current.rules + rule
        }
        var next = current.copy(
            rules = rules,
            // Une règle modifiée repart sans échecs ni trace
            // appliquée : elle sera réévaluée proprement.
            failures = current.failures.filterKeys {
                !it.startsWith(rule.id + "|")
            },
        )
        next = BatteryPlannerEngine.appendJournal(
            next,
            PlannerJournalEntry(
                atMs = System.currentTimeMillis(),
                ruleName = rule.name,
                batteryName = "—",
                actionLabel = if (rule.enabled) {
                    "Règle activée"
                } else {
                    "Règle enregistrée (inactive)"
                },
                success = true,
                detail = rule.summary(),
            ),
        )
        persistPlanner(next)
    }

    fun deletePlannerRule(ruleId: String) {
        val current = _state.value.planner
        val rule = current.rules.firstOrNull { it.id == ruleId }
        var next = current.copy(
            rules = current.rules.filter { it.id != ruleId },
            failures = current.failures.filterKeys {
                !it.startsWith(ruleId + "|")
            },
        )
        if (rule != null) {
            next = BatteryPlannerEngine.appendJournal(
                next,
                PlannerJournalEntry(
                    atMs = System.currentTimeMillis(),
                    ruleName = rule.name,
                    batteryName = "—",
                    actionLabel = "Règle supprimée",
                    success = true,
                    detail = "Si elle était en cours d'application, " +
                        "le retour Intelligent prévu s'appliquera à " +
                        "la prochaine évaluation.",
                ),
            )
        }
        persistPlanner(next)
    }

    fun setPlannerSuspended(suspended: Boolean) {
        val current = _state.value.planner
        var next = current.copy(suspended = suspended)
        next = BatteryPlannerEngine.appendJournal(
            next,
            PlannerJournalEntry(
                atMs = System.currentTimeMillis(),
                ruleName = "Planificateur",
                batteryName = "—",
                actionLabel = if (suspended) {
                    "Tout suspendu"
                } else {
                    "Planification reprise"
                },
                success = true,
                detail = if (suspended) {
                    "Aucune règle ne sera appliquée jusqu'à la " +
                        "reprise. Les batteries restent dans leur " +
                        "état actuel."
                } else {
                    "Les règles activées sont réévaluées."
                },
            ),
        )
        persistPlanner(next)
    }

    /**
     * Modèle prêt à l'emploi confirmé par l'utilisateur
     * (v0.3.28) : toutes ses règles sont enregistrées et
     * activées d'un coup, journal à l'appui.
     */
    fun savePlannerRules(rules: List<BatteryRule>, templateTitle: String) {
        val current = _state.value.planner
        var next = current.copy(rules = current.rules + rules)
        next = BatteryPlannerEngine.appendJournal(
            next,
            PlannerJournalEntry(
                atMs = System.currentTimeMillis(),
                ruleName = templateTitle,
                batteryName = "—",
                actionLabel = "Modèle activé",
                success = true,
                detail = rules.joinToString(" ") {
                    "« ${it.name} » : ${it.summary()}"
                },
            ),
        )
        persistPlanner(next)
    }

    /**
     * Mode tablette toujours connectée (v0.3.28) : service de
     * premier plan optionnel, notification permanente discrète.
     * Démarrage/arrêt immédiats via [persistPlanner].
     */
    fun setPlannerTabletMode(enabled: Boolean) {
        val current = _state.value.planner
        var next = current.copy(tabletMode = enabled)
        next = BatteryPlannerEngine.appendJournal(
            next,
            PlannerJournalEntry(
                atMs = System.currentTimeMillis(),
                ruleName = "Planificateur",
                batteryName = "—",
                actionLabel = if (enabled) {
                    "Mode tablette activé"
                } else {
                    "Mode tablette désactivé"
                },
                success = true,
                detail = if (enabled) {
                    "Service de premier plan : les règles sont " +
                        "évaluées en continu, notification " +
                        "permanente affichée."
                } else {
                    "Retour aux réveils à l'échéance et au " +
                        "filet périodique."
                },
            ),
        )
        persistPlanner(next)
    }

    /** Relit l'état persisté (journal alimenté en arrière-plan). */
    fun reloadPlanner() {
        viewModelScope.launch {
            _state.update {
                it.copy(planner = store.loadPlannerState())
            }
        }
    }

    // --- Maison personnalisée du Hero (v0.3.13) ---
    // Photo 100 % locale (stockage privé, métadonnées retirées),
    // épingles en fractions de l'image, persistées sur le
    // téléphone uniquement.

    fun setWallCustom(
        custom: fr.sos82.isycloudbuddy.domain.WallCustomization,
    ) {
        _state.update { it.copy(wallCustom = custom) }
        viewModelScope.launch { store.saveWallCustomization(custom) }
    }

    private fun saveHeroCustom(
        custom: fr.sos82.isycloudbuddy.domain.HeroCustomization,
    ) {
        _state.update { it.copy(heroCustom = custom) }
        viewModelScope.launch { store.saveHeroCustomization(custom) }
    }

    fun importHeroPhoto(uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val version = fr.sos82.isycloudbuddy.data.HeroPhoto
                .import(getApplication(), uri)
            if (version == null) {
                _state.update {
                    it.copy(
                        errorMessage = "Photo illisible : choisissez " +
                            "une image JPEG ou PNG de votre galerie.",
                    )
                }
            } else {
                saveHeroCustom(
                    _state.value.heroCustom.copy(photoVersion = version),
                )
                _state.update {
                    it.copy(
                        infoMessage = "Photo de votre maison " +
                            "enregistrée sur ce téléphone. Placez " +
                            "les équipements avec « Placer les " +
                            "équipements ».",
                    )
                }
            }
        }
    }

    fun deleteHeroPhoto() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            fr.sos82.isycloudbuddy.data.HeroPhoto
                .delete(getApplication())
            saveHeroCustom(
                _state.value.heroCustom.copy(photoVersion = 0L),
            )
        }
    }

    fun rotateHeroPhoto() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val version = fr.sos82.isycloudbuddy.data.HeroPhoto
                .rotate90(getApplication())
            if (version != null) {
                saveHeroCustom(
                    _state.value.heroCustom.copy(photoVersion = version),
                )
            }
        }
    }

    // --- Photo du véhicule, page Borne (v0.3.14) ---
    // Même traitement local que la photo maison ; sans photo,
    // l'illustration par défaut s'affiche.

    private fun saveVehiclePhotoState(version: Long, dim: Int) {
        _state.update {
            it.copy(
                vehiclePhotoVersion = version,
                vehicleDimPercent = dim.coerceIn(0, 70),
            )
        }
        viewModelScope.launch {
            store.saveVehiclePhoto(version, dim)
        }
    }

    fun importVehiclePhoto(uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val version = fr.sos82.isycloudbuddy.data.VehiclePhoto
                .import(getApplication(), uri)
            if (version == null) {
                _state.update {
                    it.copy(
                        errorMessage = "Photo illisible : choisissez " +
                            "une image JPEG ou PNG de votre galerie.",
                    )
                }
            } else {
                saveVehiclePhotoState(
                    version, _state.value.vehicleDimPercent,
                )
                _state.update {
                    it.copy(
                        infoMessage = "Photo de votre véhicule " +
                            "enregistrée sur ce téléphone.",
                    )
                }
            }
        }
    }

    fun deleteVehiclePhoto() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            fr.sos82.isycloudbuddy.data.VehiclePhoto
                .delete(getApplication())
            saveVehiclePhotoState(0L, _state.value.vehicleDimPercent)
        }
    }

    fun rotateVehiclePhoto() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val version = fr.sos82.isycloudbuddy.data.VehiclePhoto
                .rotate90(getApplication())
            if (version != null) {
                saveVehiclePhotoState(
                    version, _state.value.vehicleDimPercent,
                )
            }
        }
    }

    fun setVehicleDim(percent: Int) {
        saveVehiclePhotoState(
            _state.value.vehiclePhotoVersion, percent,
        )
    }

    fun setHeroDim(percent: Int) {
        saveHeroCustom(
            _state.value.heroCustom.copy(
                dimPercent = percent.coerceIn(0, 70),
            ),
        )
    }

    /** Opacité des pastilles Hero, persistée aussitôt. */
    fun setHeroChipOpacity(percent: Int) {
        saveHeroCustom(
            _state.value.heroCustom.copy(
                chipOpacityPercent = percent.coerceIn(
                    fr.sos82.isycloudbuddy.domain.HeroChipStyle
                        .OPACITY_MIN_PERCENT,
                    fr.sos82.isycloudbuddy.domain.HeroChipStyle
                        .OPACITY_MAX_PERCENT,
                ),
            ),
        )
    }

    /** Positions déplacées dans l'éditeur, persistées aussitôt. */
    fun setHeroPins(
        positions: Map<
            fr.sos82.isycloudbuddy.domain.HeroPin,
            fr.sos82.isycloudbuddy.domain.HeroPinPos,
            >,
    ) {
        saveHeroCustom(
            _state.value.heroCustom.copy(
                positions = positions,
                positionsEdited = true,
            ),
        )
    }

    fun resetHeroPins() {
        saveHeroCustom(
            _state.value.heroCustom.copy(
                positions = fr.sos82.isycloudbuddy.domain
                    .DEFAULT_HERO_PINS,
                positionsEdited = false,
            ),
        )
    }

    /**
     * Renommage 100 % local (centrale, appareil Isypower, source ou
     * micro-onduleur externe) : nom persistant sur le téléphone,
     * prioritaire sur le nom cloud/API, aucune écriture vers les
     * clouds ou appareils. Nom vide = réinitialisation au nom
     * d'origine (republication depuis l'instantané brut).
     */
    fun rename(key: String, alias: String) {
        val updated = _state.value.aliases.toMutableMap()
        if (alias.isBlank()) updated.remove(key) else updated[key] = alias.trim()
        _state.update {
            it.copy(
                aliases = updated,
                pvData = applyInverterAliases(it.pvData, updated),
            )
        }
        republish()
        viewModelScope.launch { store.saveAliases(updated) }
    }

    /** Emplacement panneaux d'un appareil Isypower (v0.3.4). */
    fun setDevicePlacement(
        deviceId: Long,
        placement: PvPlacement,
        label: String?,
    ) {
        val updated = _state.value.devicePlacements.toMutableMap()
        updated["device:$deviceId"] = encodePlacement(placement, label)
        _state.update { it.copy(devicePlacements = updated) }
        republish()
        viewModelScope.launch { store.saveDevicePlacements(updated) }
    }

    /** Renommage local d'une source PV externe (label persistant). */
    fun renamePvSource(sourceId: String, label: String) {
        if (label.isBlank()) return
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) it.copy(label = label.trim()) else it
        }
        _state.update {
            it.copy(
                pvSources = updated,
                pvData = it.pvData.map { d ->
                    if (d.sourceId == sourceId) {
                        d.copy(label = label.trim())
                    } else {
                        d
                    }
                },
            )
        }
        republish()
        viewModelScope.launch { store.savePvSources(updated) }
    }

    /** Emplacement panneaux d'une source PV externe (v0.3.4). */
    fun setPvPlacement(
        sourceId: String,
        placement: PvPlacement,
        label: String?,
    ) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) {
                it.copy(
                    placement = placement,
                    placementLabel = label?.trim()?.takeIf { l ->
                        l.isNotEmpty()
                    },
                )
            } else {
                it
            }
        }
        _state.update { it.copy(pvSources = updated) }
        republish()
        viewModelScope.launch {
            store.savePvSources(updated)
            _state.value.snapshot?.let { afterSnapshot(it) }
        }
    }

    private fun applyAliases(
        snapshot: Snapshot,
        aliases: Map<String, String> = _state.value.aliases,
    ): Snapshot {
        val placements = _state.value.devicePlacements
        if (aliases.isEmpty() && placements.isEmpty()) return snapshot
        return snapshot.copy(
            stations = snapshot.stations.map { station ->
                station.copy(
                    name = aliases["station:${station.stationId}"]
                        ?: station.name,
                    devices = station.devices.map { device ->
                        val stored = placements["device:${device.deviceId}"]
                        val (placement, label) = if (stored != null) {
                            decodePlacement(stored)
                        } else {
                            device.placement to device.placementLabel
                        }
                        device.copy(
                            name = aliases["device:${device.deviceId}"]
                                ?: device.name,
                            placement = placement,
                            placementLabel = label,
                        )
                    },
                )
            },
        )
    }

    private suspend fun recordHistory(snapshot: Snapshot) {
        if (snapshot.demo) return
        val samples = snapshot.stations.map { station ->
            // Toit/sol bruts Isypower (avant fusion) pour la courbe
            // de vérification par source : comparer Hoymiles au PV
            // toit fusionné n'aurait aucun sens en rôle remplacement.
            val raw = baseSnapshot?.stations
                ?.firstOrNull { it.stationId == station.stationId }
            HistorySample(
                stationId = station.stationId,
                atMs = snapshot.fetchedAtMs,
                pvPowerW = station.live.totalPvPowerW,
                consumptionW = houseDisplayW(station.live),
                gridPowerW = station.live.gridPowerW,
                batteryPowerW = station.live.batteryPowerW,
                evPowerW = station.live.evPowerW,
                batterySocPercent = station.live.batterySocPercent,
                pvRoofW = raw?.live?.pvPowerW,
                pvGroundW = raw?.live?.dcPvPowerW,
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
                // Micro prise backup (v0.3.52-dev) : somme des
                // Titan de cette centrale où il est détecté,
                // hors total PV. Null si aucun.
                backupMicroW = fr.sos82.isycloudbuddy.domain
                    .TitanBackup.totalProductionW(
                        snapshot.titanConnectors.filter { data ->
                            station.devices.any { device ->
                                device.isBattery &&
                                    device.deviceId ==
                                    data.deviceId
                            }
                        },
                    ),
            )
        }
        // Anti-doublon : pendant le live (poll ~6 s), un échantillon par
        // centrale et par cycle suffit ; on écarte tout échantillon à
        // moins de 3 s du précédent de la même centrale.
        val existing = _state.value.history
        val fresh = samples.filter { sample ->
            val last = existing.lastOrNull { it.stationId == sample.stationId }
            last == null || sample.atMs - last.atMs >= 3_000L
        }
        if (fresh.isEmpty()) return
        val merged = store.appendHistory(fresh)
        _state.update { it.copy(history = merged) }
    }


    // --- v0.2.0 : tarifs, prévision, notifications, Tempo ---

    private val _tariffFetch = MutableStateFlow<String?>(null)
    val tariffFetch: StateFlow<String?> = _tariffFetch

    fun fetchTariffsFromCre() {
        _tariffFetch.value = "Récupération des tarifs réglementés auprès de la CRE…"
        viewModelScope.launch {
            val result = runCatching {
                ExternalApi.fetchCreTariffs(_state.value.tariff)
            }.getOrNull()
            if (result != null) {
                saveTariffSettings(result.first)
                _tariffFetch.value = "Tarifs réglementés mis à jour depuis l'open data " +
                    "de la CRE (grille en vigueur depuis le ${result.second}). " +
                    "Vérifiez les valeurs ci-dessous."
            } else {
                _tariffFetch.value = "Récupération impossible (réseau ou format). " +
                    "Vos prix actuels sont conservés."
            }
        }
    }

    /**
     * Lit l'import/export d'un jour passé dans l'historique interne
     * du Shelly local (v0.3.11), une fois par date et par session.
     * Échec ou jour inconnu : message honnête, aucune valeur.
     */
    fun loadPastShellyDay(date: java.time.LocalDate) {
        val key = date.toString()
        val current = _state.value
        val hasShelly = current.meterSources.any {
            it.enabled && it.kind ==
                fr.sos82.isycloudbuddy.domain.MeterSourceKind.SHELLY
        }
        if (!hasShelly ||
            current.pastShellyDays.containsKey(key) ||
            current.pastShellyLoading == key ||
            current.demo
        ) {
            return
        }
        _state.update { it.copy(pastShellyLoading = key) }
        viewModelScope.launch {
            val result = runCatching {
                MeterSourcesSync.fetchShellyPastDay(
                    store, _state.value.meterSources, date,
                )
            }
            val day = result.getOrNull()?.let { (label, imp, exp) ->
                PastShellyDay(key, label, imp, exp)
            } ?: PastShellyDay(
                dateIso = key,
                meterLabel = null,
                importKwh = null,
                exportKwh = null,
                message = result.exceptionOrNull()?.message
                    ?: "Aucun Shelly local ne connaît ce jour " +
                    "(pas de Shelly local configuré, ou jour hors " +
                    "de sa mémoire interne).",
            )
            _state.update {
                it.copy(
                    pastShellyDays = it.pastShellyDays + (key to day),
                    pastShellyLoading = null,
                )
            }
        }
    }

    /** Clé de cache d'une période cloud passée. */
    fun pastCloudKey(
        stationId: Long,
        period: fr.sos82.isycloudbuddy.domain.Period,
        anchor: java.time.LocalDate,
    ): String = "$stationId|${period.name}|" +
        fr.sos82.isycloudbuddy.domain.cloudSearchTime(period, anchor)

    /**
     * Lit le rapport cloud d'une période passée (v0.3.12), une
     * fois par période et par session (cache par date). Sans
     * compte ou en démo : rien, le comportement v0.3.11 reste.
     * Erreur réseau ou cloud muet : message honnête, aucune
     * valeur inventée.
     */
    fun loadPastCloudPeriod(
        stationId: Long,
        period: fr.sos82.isycloudbuddy.domain.Period,
        anchor: java.time.LocalDate,
        force: Boolean = false,
    ) {
        val current = _state.value
        if (current.demo || current.standalone) return
        val key = pastCloudKey(stationId, period, anchor)
        val cached = current.pastCloudPeriods[key]
        if (current.pastCloudLoading == key ||
            (cached != null &&
                fr.sos82.isycloudbuddy.domain.cloudCacheUsable(
                    cached.report?.hasData == true,
                    cached.fetchedAtMs,
                    System.currentTimeMillis(),
                    force,
                ))
        ) {
            return
        }
        val cloud = provider as? IsypowerProvider
        if (cloud == null) {
            // v0.3.15 : plus de retour silencieux indiscernable
            // d'un chargement — entrée d'erreur + Réessayer.
            _state.update {
                it.copy(
                    pastCloudPeriods = it.pastCloudPeriods + (key to
                        PastCloudPeriod(
                            key, null,
                            "Connecteur Isypower pas encore prêt : " +
                                "réessayez dans quelques secondes.",
                        )),
                )
            }
            return
        }
        _state.update {
            it.copy(
                pastCloudLoading = key,
                pastCloudLoadingSinceMs = System.currentTimeMillis(),
            )
        }
        viewModelScope.launch {
            val entry = try {
                val report = withTimeoutOrNull(
                    fr.sos82.isycloudbuddy.domain
                        .CLOUD_HISTORY_TIMEOUT_MS,
                ) { cloud.fetchCloudPeriod(stationId, period, anchor) }
                when {
                    report == null -> PastCloudPeriod(
                        key, null,
                        "Délai dépassé (20 s) en lisant le rapport " +
                            "cloud de cette période. Réessayez avec " +
                            "une connexion stable.",
                    )
                    report.hasData -> PastCloudPeriod(key, report)
                    else -> PastCloudPeriod(
                        key, report,
                        "Le cloud Isypower ne renvoie aucune donnée " +
                            "pour cette période (date trop ancienne, " +
                            "ou centrale pas encore en service).",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PastCloudPeriod(
                    key, null,
                    "Lecture du cloud Isypower impossible pour " +
                        "cette période : " +
                        (e.message ?: "erreur réseau") +
                        ". Réessayez avec une connexion stable.",
                )
            } finally {
                // Ne libérer que NOTRE chargement : une lecture
                // d'une autre date en cours ne doit pas être
                // effacée par notre fin (course v0.3.15).
                _state.update {
                    if (it.pastCloudLoading == key) {
                        it.copy(
                            pastCloudLoading = null,
                            pastCloudLoadingSinceMs = null,
                        )
                    } else it
                }
            }
            _state.update {
                it.copy(
                    pastCloudPeriods = it.pastCloudPeriods + (key to entry),
                )
            }
        }
    }

    /** Lit la courbe cloud d'un jour passé (v0.3.12), cache par date. */
    fun loadPastCloudCurve(
        stationId: Long,
        date: java.time.LocalDate,
        force: Boolean = false,
    ) {
        val current = _state.value
        if (current.demo || current.standalone) return
        val key = date.toString()
        val cached = current.pastCloudCurves[key]
        val isToday = date == java.time.LocalDate.now()
        if (current.pastCloudCurveLoading == key ||
            (cached != null &&
                fr.sos82.isycloudbuddy.domain
                    .cloudDayCurveCacheUsable(
                        isToday = isToday,
                        hasData = cached.curve?.hasData == true,
                        fetchedAtMs = cached.fetchedAtMs,
                        nowMs = System.currentTimeMillis(),
                        refreshMinutes = current.refreshMinutes,
                        force = force,
                    ))
        ) {
            return
        }
        val cloud = provider as? IsypowerProvider
        if (cloud == null) {
            _state.update {
                it.copy(
                    pastCloudCurves = it.pastCloudCurves + (key to
                        PastCloudCurve(
                            key, null,
                            "Connecteur Isypower pas encore prêt : " +
                                "réessayez dans quelques secondes.",
                        )),
                )
            }
            return
        }
        _state.update {
            it.copy(
                pastCloudCurveLoading = key,
                pastCloudCurveLoadingSinceMs =
                    System.currentTimeMillis(),
            )
        }
        viewModelScope.launch {
            val entry = try {
                val curve = withTimeoutOrNull(
                    fr.sos82.isycloudbuddy.domain
                        .CLOUD_HISTORY_TIMEOUT_MS,
                ) { cloud.fetchCloudDayCurve(stationId, date) }
                when {
                    curve == null -> PastCloudCurve(
                        key, null,
                        "Délai dépassé (20 s) en lisant la courbe " +
                            "cloud de ce jour. Réessayez avec une " +
                            "connexion stable.",
                    )
                    curve.hasData -> PastCloudCurve(key, curve)
                    else -> PastCloudCurve(
                        key, curve,
                        if (isToday) {
                            "Le cloud Isypower ne renvoie pas " +
                                "encore de courbe pour aujourd'hui."
                        } else {
                            "Le cloud Isypower ne renvoie aucune " +
                                "courbe pour ce jour (date trop " +
                                "ancienne, ou centrale pas encore " +
                                "en service)."
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PastCloudCurve(
                    key, null,
                    "Lecture de la courbe cloud impossible : " +
                        (e.message ?: "erreur réseau") + ".",
                )
            } finally {
                _state.update {
                    if (it.pastCloudCurveLoading == key) {
                        it.copy(
                            pastCloudCurveLoading = null,
                            pastCloudCurveLoadingSinceMs = null,
                        )
                    } else it
                }
            }
            _state.update { state ->
                // Actualisation en échec alors qu'une courbe
                // connue existe : on la garde, datée, plutôt
                // qu'un graphique vide présenté comme des
                // données (v0.3.25).
                val previous = state.pastCloudCurves[key]
                val kept = if (entry.curve?.hasData != true &&
                    previous?.curve?.hasData == true &&
                    entry.message != null
                ) {
                    previous.copy(
                        message = entry.message +
                            " Dernière courbe cloud lue à " +
                            formatClockMs(previous.fetchedAtMs) + ".",
                    )
                } else {
                    entry
                }
                state.copy(
                    pastCloudCurves = state.pastCloudCurves +
                        (key to kept),
                )
            }
        }
    }

    /** Sélection effective des boutons stats (défauts si jamais réglé). */
    fun statsSelection(): Set<String> =
        _state.value.settings.statsSelection
            ?: fr.sos82.isycloudbuddy.domain.DEFAULT_STATS_SELECTION

    /** Ajoute/retire un appareil ou un compteur des stats, persisté. */
    fun toggleStatsSelection(key: String) {
        val updated = fr.sos82.isycloudbuddy.domain
            .toggleStatsSelection(statsSelection(), key)
        saveUserSettings(
            _state.value.settings.copy(statsSelection = updated),
        )
    }

    /** Lit les stats par appareil d'un jour dans le cloud (v0.3.12). */
    fun loadPastDeviceStats(stationId: Long, date: java.time.LocalDate) {
        val current = _state.value
        if (current.demo || current.standalone) return
        val key = date.toString()
        if (current.pastDeviceStats.containsKey(key) ||
            current.pastDeviceStatsLoading == key
        ) {
            return
        }
        val cloud = provider as? IsypowerProvider ?: return
        _state.update { it.copy(pastDeviceStatsLoading = key) }
        viewModelScope.launch {
            val result = runCatching {
                cloud.fetchDeviceDayStats(stationId, date)
            }
            val entry = result.getOrNull()?.let { bySerial ->
                PastDeviceStats(key, bySerial)
            } ?: PastDeviceStats(
                key, emptyMap(),
                "Stats par appareil illisibles dans le cloud : " +
                    (result.exceptionOrNull()?.message
                        ?: "erreur réseau") + ".",
            )
            _state.update {
                it.copy(
                    pastDeviceStats = it.pastDeviceStats + (key to entry),
                    pastDeviceStatsLoading = null,
                )
            }
        }
    }

    /** Lit le jour passé de chaque compteur Shelly local (v0.3.12). */
    fun loadPastMeterDays(date: java.time.LocalDate) {
        if (_state.value.demo) return
        _state.value.meterSources
            .filter { it.enabled }
            .forEach { config ->
                val key = "${config.sourceId}|$date"
                if (_state.value.pastMeterDays.containsKey(key)) {
                    return@forEach
                }
                viewModelScope.launch {
                    val result = runCatching {
                        MeterSourcesSync.fetchMeterPastDay(
                            store, config, date,
                        )
                    }
                    val pair = result.getOrNull()
                    val entry = if (pair != null) {
                        PastMeterDay(key, pair.first, pair.second)
                    } else {
                        PastMeterDay(
                            key, null, null,
                            result.exceptionOrNull()?.message
                                ?: "Pas d'historique par jour pour " +
                                "ce compteur à cette date.",
                        )
                    }
                    _state.update {
                        it.copy(
                            pastMeterDays = it.pastMeterDays +
                                (key to entry),
                        )
                    }
                }
            }
    }

    fun saveTariffSettings(settings: TariffSettings) {
        _state.update { it.copy(tariff = settings) }
        viewModelScope.launch {
            store.saveTariffSettings(settings)
            RefreshWorker.updateSchedule(getApplication())
            refreshExternal(force = true)
        }
    }

    fun saveForecastSettings(settings: ForecastSettings) {
        _state.update { it.copy(forecastSettings = settings) }
        viewModelScope.launch {
            store.saveForecastSettings(settings)
            RefreshWorker.updateSchedule(getApplication())
            refreshExternal(force = true)
        }
    }

    fun saveNotificationSettings(settings: NotificationSettings) {
        _state.update { it.copy(notificationSettings = settings) }
        viewModelScope.launch {
            store.saveNotificationSettings(settings)
            if (settings.enabled) Notifications.ensureChannel(getApplication())
            // Surveillance renforcée / mode tablette : service
            // partagé, démarrage uniquement sur action
            // utilisateur, jamais en démo (v0.3.28).
            syncContinuousService()
            RefreshWorker.updateSchedule(getApplication())
        }
    }

    suspend fun searchPlaces(query: String): List<ExternalApi.GeoPlace> =
        ExternalApi.searchPlaces(query)

    /**
     * Couleurs Tempo + prévision solaire, seulement si les fonctions sont
     * activées. Échec réseau = cache conservé, jamais d'erreur bloquante.
     */
    fun refreshExternal(force: Boolean = false) {
        if (_state.value.demo) return
        viewModelScope.launch {
            try {
                val tariff = _state.value.tariff
                val notif = _state.value.notificationSettings
                if (tariff.contract == ContractType.TEMPO ||
                    (notif.enabled && notif.tempoRedTomorrow) ||
                    _state.value.tempoAlertSettings.enabled
                ) {
                    val colors = BackgroundSync.tempoColors(store, fetchIfNeeded = true)
                    _state.update { it.copy(tempoColors = colors) }
                }
                val forecastSettings = _state.value.forecastSettings
                if (forecastSettings.isConfigured) {
                    val cache = _state.value.forecast
                    val stale = force || cache == null || cache.demo ||
                        System.currentTimeMillis() - cache.fetchedAtMs > 3 * 3600_000L
                    if (stale) {
                        ExternalApi.fetchForecast(
                            forecastSettings, ZoneId.systemDefault(),
                            _state.value.station?.installedCapacityW,
                        )?.let { data ->
                            store.saveForecastCache(data)
                            _state.update { it.copy(forecast = data) }
                        }
                    }
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // Services publics injoignables : on garde le cache.
            }
        }
    }

    /** Après chaque instantané réel : widget + notifications locales. */
    private fun afterSnapshot(snapshot: Snapshot) {
        WidgetData.save(
            getApplication(), snapshot, _state.value.selectedStationId,
        )
        val notif = _state.value.notificationSettings
        val tempoAlert = _state.value.tempoAlertSettings
        if (snapshot.demo) return
        if (!notif.enabled && !tempoAlert.enabled) return
        viewModelScope.launch {
            try {
                val zone = ZoneId.systemDefault()
                val tomorrow = tempoDateAt(Instant.now(), zone).plusDays(1)
                val colors = if (
                    (notif.enabled && notif.tempoRedTomorrow) ||
                    tempoAlert.enabled
                ) {
                    BackgroundSync.tempoColors(store, fetchIfNeeded = true)
                } else {
                    _state.value.tempoColors
                }
                if (colors.isNotEmpty()) {
                    _state.update { it.copy(tempoColors = colors) }
                }
                val forecast = _state.value.forecastSettings
                val solar = if (
                    forecast.latitude != null &&
                    forecast.longitude != null
                ) {
                    fr.sos82.isycloudbuddy.domain.SolarTimes
                        .sunriseSunsetMinutes(
                            forecast.latitude, forecast.longitude,
                            java.time.LocalDate.now(zone), zone,
                        )
                } else {
                    null
                }
                if (!notif.enabled) {
                    // Bandeau alerte seulement, aucune
                    // notification sans l'interrupteur général.
                    checkTempoAlert(snapshot, colors, zone)
                    return@launch
                }
                val (events, newState) = evaluateNotifications(
                    snapshot = snapshot,
                    settings = notif,
                    previous = store.loadNotificationState(),
                    socLowPercent = _state.value.settings.socLowPercent,
                    socHighPercent = _state.value.settings.socHighPercent,
                    tempoTomorrow = colors[tomorrow],
                    tempoTomorrowDate = tomorrow,
                    nowMs = System.currentTimeMillis(),
                    sunriseMinute = solar?.first,
                    sunsetMinute = solar?.second,
                    zone = zone,
                )
                store.saveNotificationState(newState)
                Notifications.post(getApplication(), events)
                checkTempoAlert(snapshot, colors, zone)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }
        }
    }

    /**
     * Alerte veille jour rouge, application ouverte :
     * réutilise les couleurs Tempo du flux notifications
     * existant (aucune boucle réseau parallèle). Les
     * programmes cloud ne sont relus que si la décision
     * l'exige (veille de rouge non réglée, retour en
     * attente) ou une fois par jour rouge pour un bandeau
     * à jour. Notification une fois par date, seulement si
     * l'interrupteur général des notifications est actif.
     */
    private suspend fun checkTempoAlert(
        snapshot: Snapshot,
        colors: Map<java.time.LocalDate, TempoColor>,
        zone: ZoneId,
    ) {
        val settings = _state.value.tempoAlertSettings
        if (!settings.enabled || _state.value.standalone) return
        val provider = provider as? IsypowerProvider ?: return
        val today = tempoDateAt(Instant.now(), zone)
        // État persisté (marques du worker comprises), sans
        // perdre une action locale pas encore écrite.
        val currentAlertState = _state.value.tempoAlertState
        var alertState = store.loadTempoAlertState().let { loaded ->
            loaded.copy(
                pendingReturnFor = loaded.pendingReturnFor +
                    currentAlertState.pendingReturnFor,
                dismissedFor = loaded.dismissedFor +
                    currentAlertState.dismissedFor,
                returnDismissedFor = loaded.returnDismissedFor +
                    currentAlertState.returnDismissedFor,
            )
        }
        _state.update { it.copy(tempoAlertState = alertState) }
        val batteries = snapshot.stations
            .flatMap { it.devices }
            .filter { it.isBattery && it.serial != null }
        for (device in batteries) {
            val needs = tempoAlertNeedsPrograms(
                deviceId = device.deviceId,
                today = today,
                todayColor = colors[today],
                tomorrowColor = colors[today.plusDays(1)],
                yesterdayColor = colors[today.minusDays(1)],
                settings = settings,
                state = alertState,
            )
            val refreshKey = "${device.deviceId}|" +
                "${today.plusDays(1)}|" +
                "${colors[today.plusDays(1)]}|" +
                "${alertState.pendingReturnFor[device.deviceId.toString()]}"
            val staleBanner = (
                colors[today.plusDays(1)] == TempoColor.RED ||
                    alertState.pendingReturnFor
                        .containsKey(device.deviceId.toString())
                ) && refreshKey !in tempoAlertRefreshedFor
            if (!needs && !staleBanner) continue
            val result = provider.client
                .fetchCloudPrograms(device.serial!!)
            val list = result.list ?: continue
            tempoAlertRefreshedFor += refreshKey
            updateCloudPrograms(device.deviceId) { state ->
                state.copy(
                    list = list,
                    loading = false,
                    error = null,
                    readAtMs = System.currentTimeMillis(),
                )
            }
            val decision = evaluateTempoAlert(
                deviceId = device.deviceId,
                today = today,
                todayColor = colors[today],
                tomorrowColor = colors[today.plusDays(1)],
                yesterdayColor = colors[today.minusDays(1)],
                programs = list,
                controlMode = device.batteryCmd?.controlMode,
                settings = settings,
                state = alertState,
            )
            if (decision.shouldNotify &&
                _state.value.notificationSettings.enabled
            ) {
                tempoAlertNotification(decision, device.name)
                    ?.let { event ->
                        Notifications.post(
                            getApplication(), listOf(event),
                        )
                        alertState = alertState.markNotified(decision)
                        store.saveTempoAlertState(alertState)
                        _state.update {
                            it.copy(tempoAlertState = alertState)
                        }
                    }
            }
        }
    }

    // --- Sources PV supplémentaires (Deye Solarman, OpenDTU) ---

    /**
     * Relit chaque source PV active (logique partagée avec
     * l'arrière-plan, voir PvSourcesSync). Solarman se limite
     * lui-même à une lecture toutes les 5 minutes.
     */
    private suspend fun fetchPvExtras(force: Boolean = false) {
        if (_state.value.demo) return
        val results = PvSourcesSync.fetchAll(
            store, _state.value.pvSources, force,
        )
        _state.update { it.copy(pvData = mergePvData(it.pvData, results)) }
        recordPvSamples(results)
        fetchMeterExtras(force)
    }

    /** Relit chaque compteur réseau actif (Shelly/MR1). */
    private suspend fun fetchMeterExtras(force: Boolean = false) {
        if (_state.value.demo) return
        if (_state.value.meterSources.none { it.enabled }) {
            fetchTitanExtras()
            republish()
            return
        }
        val results = MeterSourcesSync.fetchAll(
            store, _state.value.meterSources, force,
        )
        _state.update {
            it.copy(meterData = mergeMeterData(it.meterData, results))
        }
        fetchTitanExtras()
        republish()
    }

    /** Relit chaque Titan en mode local/automatique (~5 s en boucle). */
    private suspend fun fetchTitanExtras() {
        if (_state.value.demo) return
        if (_state.value.titanConfigs.none { TitanCadence.isLocal(it) }) {
            return
        }
        val results = TitanLocalSync.fetchAll(_state.value.titanConfigs)
        _state.update {
            it.copy(titanData = mergeTitanData(it.titanData, results))
        }
    }

    private suspend fun fetchTitanOne(
        config: TitanLocalConfig,
    ): Boolean = fetchTitanOneResult(config).error == null

    /** Lecture locale ciblée, résultat brut pour diagnostic LED. */
    private suspend fun fetchTitanOneResult(
        config: TitanLocalConfig,
    ): TitanLocalData {
        val mutex = localMutexes.getOrPut("titan:" + config.deviceId) {
            Mutex()
        }
        return mutex.withLock {
            val result = TitanLocalSync.fetchOne(config)
            _state.update {
                it.copy(
                    titanData = mergeTitanData(it.titanData, listOf(result)),
                )
            }
            republish()
            result
        }
    }

    /** Relit un routeur F1ATB local (~5 s en boucle). */
    private suspend fun fetchF1atbOne(
        config: F1atbConfig,
        forceConfig: Boolean = false,
    ): Boolean {
        val mutex = localMutexes.getOrPut(
            "f1atb:" + config.sourceId,
        ) { Mutex() }
        return mutex.withLock {
            val (data, baseline) = F1atbProvider.fetch(
                config,
                f1atbBaselines[config.sourceId],
                forceConfig = forceConfig,
            )
            if (baseline != null &&
                baseline != f1atbBaselines[config.sourceId]
            ) {
                f1atbBaselines =
                    f1atbBaselines + (config.sourceId to baseline)
                store.saveF1atbBaselines(f1atbBaselines)
            }
            _state.update {
                it.copy(
                    f1atbData = it.f1atbData
                        .filter { d -> d.sourceId != config.sourceId } +
                        data,
                )
            }
            data.connected
        }
    }

    /** Premier plan / arrière-plan, signalé par l'activité. */
    fun setForeground(value: Boolean) {
        if (foreground == value) return
        foreground = value
        if (value) {
            _state.update { it.copy(nowMs = System.currentTimeMillis()) }
            startLocalLoops()
            // Sobriété cloud (v0.3.63) : l'auto-refresh est en
            // pause en arrière-plan (WorkManager couvre le fond) ;
            // au retour, une relecture si la dernière est plus
            // vieille que la cadence réglée, sinon rien.
            val staleMs = _state.value.refreshMinutes
                .coerceAtLeast(3) * 60_000L
            if (_state.value.phase == AppPhase.READY &&
                !_state.value.demo && !_state.value.standalone &&
                provider != null &&
                System.currentTimeMillis() - lastCloudRefreshAtMs >= staleMs
            ) {
                refresh()
            }
        } else {
            stopLocalLoops()
        }
    }

    private fun startTick() {
        if (tickJob?.isActive == true) return
        tickJob = viewModelScope.launch {
            while (foreground) {
                delay(1000)
                _state.update { it.copy(nowMs = System.currentTimeMillis()) }
            }
        }
    }

    /**
     * (Re)démarre une boucle de relecture par source locale active.
     * Une seule requête à la fois par source (mutex), backoff en
     * erreur, arrêt en arrière-plan/démo/déconnexion. Pendant le
     * live Isypower, OpenDTU passe à ~6 s (vagues du live) et
     * Solarman local est relu immédiatement puis à sa cadence
     * choisie (défaut ~30 s, Expert).
     */
    private fun startLocalLoops() {
        stopLocalLoops()
        if (!foreground || _state.value.demo ||
            _state.value.phase != AppPhase.READY
        ) {
            return
        }
        startTick()
        _state.value.pvSources
            .filter { it.enabled && PvCadence.isLocal(it) }
            .forEach { config ->
                localJobs[config.sourceId] = viewModelScope.launch {
                    while (foreground && !_state.value.demo &&
                        _state.value.phase == AppPhase.READY
                    ) {
                        val ok = fetchLocalOne(config)
                        val failures = if (ok) {
                            0
                        } else {
                            (localFailures[config.sourceId] ?: 0) + 1
                        }
                        localFailures[config.sourceId] = failures
                        val liveSync = liveController.isActive &&
                            config.kind == PvSourceKind.OPENDTU
                        delay(
                            if (liveSync && failures == 0) {
                                LiveModeController.POLL_INTERVAL_MS
                            } else {
                                PvCadence.nextDelayMs(config, failures)
                            },
                        )
                    }
                }
            }
        _state.value.meterSources
            .filter { it.enabled && MeterCadence.isLocal(it) }
            .forEach { config ->
                localJobs["meter:" + config.sourceId] =
                    viewModelScope.launch {
                        while (foreground && !_state.value.demo &&
                            _state.value.phase == AppPhase.READY
                        ) {
                            val ok = fetchMeterOne(config)
                            val key = "meter:" + config.sourceId
                            val failures = if (ok) {
                                0
                            } else {
                                (localFailures[key] ?: 0) + 1
                            }
                            localFailures[key] = failures
                            delay(
                                MeterCadence.nextDelayMs(config, failures),
                            )
                        }
                    }
            }
        _state.value.titanConfigs
            .filter { TitanCadence.isLocal(it) }
            .forEach { config ->
                val key = "titan:" + config.deviceId
                localJobs[key] = viewModelScope.launch {
                    while (foreground && !_state.value.demo &&
                        _state.value.phase == AppPhase.READY
                    ) {
                        val ok = fetchTitanOne(config)
                        val failures = if (ok) {
                            0
                        } else {
                            (localFailures[key] ?: 0) + 1
                        }
                        localFailures[key] = failures
                        delay(TitanCadence.nextDelayMs(failures))
                    }
                }
            }
        _state.value.f1atbConfigs
            .filter { it.enabled }
            .forEach { config ->
                val key = "f1atb:" + config.sourceId
                localJobs[key] = viewModelScope.launch {
                    while (foreground && !_state.value.demo &&
                        _state.value.phase == AppPhase.READY
                    ) {
                        val ok = fetchF1atbOne(config)
                        val failures = if (ok) {
                            0
                        } else {
                            (localFailures[key] ?: 0) + 1
                        }
                        localFailures[key] = failures
                        delay(F1atbCadence.nextDelayMs(failures))
                    }
                }
            }
    }

    private suspend fun fetchMeterOne(
        config: MeterSourceConfig,
    ): Boolean {
        val mutex = localMutexes.getOrPut("meter:" + config.sourceId) {
            Mutex()
        }
        return mutex.withLock {
            val result = MeterSourcesSync.fetchOne(
                store, config,
                store.loadSourceSecrets(config.sourceId) ?: emptyMap(),
                force = true,
            )
            _state.update {
                it.copy(
                    meterData = mergeMeterData(it.meterData, listOf(result)),
                )
            }
            republish()
            result.error == null
        }
    }

    private fun stopLocalLoops() {
        localJobs.values.forEach { it.cancel() }
        localJobs.clear()
        tickJob?.cancel()
        tickJob = null
    }

    /** Force une relecture immédiate de toutes les sources locales. */
    private suspend fun fetchLocalSourcesNow() {
        if (_state.value.demo) return
        _state.value.pvSources
            .filter { it.enabled && PvCadence.isLocal(it) }
            .forEach { config ->
                viewModelScope.launch { fetchLocalOne(config) }
            }
        _state.value.meterSources
            .filter { it.enabled && MeterCadence.isLocal(it) }
            .forEach { config ->
                viewModelScope.launch { fetchMeterOne(config) }
            }
        _state.value.titanConfigs
            .filter { TitanCadence.isLocal(it) }
            .forEach { config ->
                viewModelScope.launch { fetchTitanOne(config) }
            }
        _state.value.f1atbConfigs
            .filter { it.enabled }
            .forEach { config ->
                viewModelScope.launch { fetchF1atbOne(config) }
            }
    }

    /**
     * Relit une source locale, fusionne (dernières valeurs conservées
     * en cas d'échec, âge visible), recale Hero/bilan et historise
     * l'échantillon. Retourne vrai si la lecture a réussi.
     */
    private suspend fun fetchLocalOne(config: PvSourceConfig): Boolean {
        val mutex = localMutexes.getOrPut(config.sourceId) { Mutex() }
        return mutex.withLock {
            val result = PvSourcesSync.fetchOne(
                config,
                store.loadSourceSecrets(config.sourceId) ?: emptyMap(),
                force = true,
                store = store,
            )
            _state.update {
                it.copy(pvData = mergePvData(it.pvData, listOf(result)))
            }
            recordPvSamples(listOf(result))
            republish()
            result.error == null
        }
    }

    /** Historise les relevés réussis (1 par source et par 30 s). */
    private suspend fun recordPvSamples(results: List<PvConnectorData>) {
        val fresh = results.mapNotNull { data ->
            val power = data.totalPowerW
            if (data.error != null || power == null) {
                null
            } else if (
                PvHistoryPolicy.shouldStore(
                    lastStoredSampleAt[data.sourceId], data.fetchedAtMs,
                )
            ) {
                lastStoredSampleAt[data.sourceId] = data.fetchedAtMs
                PvSample(
                    sourceKey = data.sourceId,
                    atMs = data.fetchedAtMs,
                    powerW = power,
                    yieldDayKwh = data.yieldDayKwh,
                )
            } else {
                null
            }
        }
        if (fresh.isEmpty()) return
        val merged = store.appendPvSamples(fresh)
        _state.update { it.copy(pvSamples = merged) }
    }

    /** Teste une source PV sans l'enregistrer (bouton de l'UI). */
    fun testPvSource(config: PvSourceConfig, secrets: Map<String, String>) {
        if (_state.value.pvBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    pvBusy = true, pvMessage = null, pvTestData = null,
                    pvProbeDiagnostic = null, pvTestProfile = null,
                )
            }
            try {
                val probe = PvSourcesSync.probeSolarmanLocal(config, secrets)
                if (probe != null) {
                    val diagnostic = SolarmanLocalProtocol.diagnosticText(
                        declaredModel = config.declaredModel ?: config.label,
                        attempts = probe.attempts,
                    )
                    val data = probe.data
                    if ((data == null || probe.winningProfile == null) &&
                        config.effectiveTransport ==
                        PvTransportMode.LOCAL
                    ) {
                        _state.update {
                            it.copy(
                                pvBusy = false,
                                pvProbeDiagnostic = diagnostic,
                                pvMessage = SolarmanLocalProtocol
                                    .failureGuidance(probe.attempts),
                            )
                        }
                        return@launch
                    }
                    if (data != null && probe.winningProfile != null) {
                    val chosen = config.profile
                        ?: SolarmanLocalProtocol.PROFILE_DEYE_MICRO
                    _state.update {
                        it.copy(
                            pvBusy = false,
                            pvTestData = data,
                            pvTestProfile = probe.winningProfile,
                            pvProbeDiagnostic = diagnostic,
                            pvMessage = "Connexion réussie avec le profil " +
                                SolarmanLocalProtocol.profileLabel(
                                    probe.winningProfile,
                                ) + " : ${data.inverters.size} " +
                                "micro-onduleur(s), production " +
                                "${data.totalPowerW?.toInt() ?: "—"} W." +
                                if (probe.winningProfile != chosen) {
                                    " Ce profil remplace celui choisi " +
                                        "à l'enregistrement."
                                } else {
                                    " Vous pouvez enregistrer la source."
                                },
                        )
                    }
                    return@launch
                    }
                    _state.update {
                        it.copy(pvProbeDiagnostic = diagnostic)
                    }
                }
                val data = PvSourcesSync.fetchOne(config, secrets, force = true)
                data.error?.let { throw ProviderException.Service(it) }
                _state.update {
                    it.copy(
                        pvBusy = false,
                        pvTestData = data,
                        pvMessage = "Connexion réussie : " +
                            "${data.inverters.size} micro-onduleur(s), " +
                            "production ${data.totalPowerW?.toInt() ?: "—"} W. " +
                            "Vous pouvez enregistrer la source.",
                    )
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        pvBusy = false,
                        pvMessage = (e as? ProviderException)?.message
                            ?: e.message ?: "Test impossible.",
                    )
                }
            }
        }
    }

    /** Ajoute ou met à jour une source PV et ses secrets chiffrés. */
    fun savePvSource(
        config: PvSourceConfig,
        secrets: Map<String, String>,
        onSaved: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _state.update { it.copy(pvBusy = true, pvMessage = null) }
            try {
                // Deye local : essai des profils avant enregistrement.
                // Illisible = pas d'enregistrement, avertissement clair
                // et diagnostic ; autre profil gagnant = adopté.
                var effectiveConfig = config
                val probe = PvSourcesSync.probeSolarmanLocal(config, secrets)
                if (probe != null) {
                    val diagnostic = SolarmanLocalProtocol.diagnosticText(
                        declaredModel = config.declaredModel ?: config.label,
                        attempts = probe.attempts,
                    )
                    if (probe.data == null || probe.winningProfile == null) {
                        _state.update {
                            it.copy(pvProbeDiagnostic = diagnostic)
                        }
                        if (config.effectiveTransport ==
                            PvTransportMode.LOCAL
                        ) {
                            _state.update {
                                it.copy(
                                    pvBusy = false,
                                    pvMessage = SolarmanLocalProtocol
                                        .failureGuidance(probe.attempts),
                                )
                            }
                            return@launch
                        }
                        // Automatique : le repli cloud peut encore
                        // répondre, on n'empêche pas l'enregistrement.
                    } else {
                        effectiveConfig =
                            config.copy(profile = probe.winningProfile)
                    }
                    _state.update {
                        it.copy(
                            pvProbeDiagnostic = diagnostic,
                            pvTestProfile = probe.winningProfile,
                        )
                    }
                }
                store.saveSourceSecrets(effectiveConfig.sourceId, secrets)
                val updated = _state.value.pvSources
                    .filter { it.sourceId != effectiveConfig.sourceId } + effectiveConfig
                store.savePvSources(updated)
                _state.update { it.copy(pvSources = updated) }
                fetchPvExtras(force = true)
                startLocalLoops()
                republish()
                _state.value.snapshot?.let { afterSnapshot(it) }
                val data = _state.value.pvData
                    .firstOrNull { it.sourceId == effectiveConfig.sourceId }
                _state.update {
                    it.copy(
                        pvBusy = false,
                        pvMessage = data?.error?.let { error ->
                            "Source enregistrée, mais lecture en échec : $error"
                        } ?: "Source « ${effectiveConfig.label} » enregistrée" +
                            if (effectiveConfig.isDeye) {
                                " (profil " +
                                    SolarmanLocalProtocol.profileLabel(
                                        effectiveConfig.profile,
                                    ) + ")"
                            } else {
                                ""
                            } +
                            ". Rôle actuel : " +
                            "${effectiveConfig.roleMode.label}.",
                    )
                }
                onSaved()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        pvBusy = false,
                        pvMessage = e.message ?: "Enregistrement impossible.",
                    )
                }
            }
        }
    }

    /** Change le rôle d'une source : totaux recalculés sans relecture. */
    fun setPvRole(sourceId: String, roleMode: PvRoleMode) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) it.copy(roleMode = roleMode) else it
        }
        _state.update { it.copy(pvSources = updated) }
        republish()
        viewModelScope.launch {
            store.savePvSources(updated)
            _state.value.snapshot?.let { afterSnapshot(it) }
        }
    }

    /**
     * Nominale déclarée par l'utilisateur (secours si l'appareil ne
     * la rapporte pas, ex. OpenDTU avant DevInfo). Null = effacée.
     */
    fun setPvNominalOverride(sourceId: String, watts: Int?) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) {
                it.copy(nominalOverrideW = watts?.takeIf { w -> w > 0 })
            } else {
                it
            }
        }
        _state.update { it.copy(pvSources = updated) }
        viewModelScope.launch {
            store.savePvSources(updated)
            fetchPvExtras(force = true)
            republish()
        }
    }

    /** Voie de lecture Deye Local/Cloud/Automatique (v0.3.5). */
    fun setPvTransport(sourceId: String, mode: PvTransportMode) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) it.copy(transportMode = mode)
            else it
        }
        _state.update { it.copy(pvSources = updated) }
        viewModelScope.launch {
            store.savePvSources(updated)
            fetchPvExtras(force = true)
            republish()
            startLocalLoops()
        }
    }

    /** Profil Deye local changeable après enregistrement (v0.3.61). */
    fun setPvProfile(sourceId: String, profile: String) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) it.copy(profile = profile)
            else it
        }
        _state.update { it.copy(pvSources = updated) }
        viewModelScope.launch {
            store.savePvSources(updated)
            fetchPvExtras(force = true)
            republish()
            startLocalLoops()
        }
    }

    /** Cadence Deye local choisie (Expert, v0.3.16) : persistée,
     *  boucle relancée à la nouvelle cadence. */
    fun setPvDeyeRefresh(sourceId: String, seconds: Int) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) {
                it.copy(deyeRefreshSec = seconds)
            } else {
                it
            }
        }
        _state.update { it.copy(pvSources = updated) }
        viewModelScope.launch {
            store.savePvSources(updated)
            startLocalLoops()
        }
    }

    fun setPvEnabled(sourceId: String, enabled: Boolean) {
        val updated = _state.value.pvSources.map {
            if (it.sourceId == sourceId) it.copy(enabled = enabled) else it
        }
        _state.update { it.copy(pvSources = updated) }
        viewModelScope.launch {
            store.savePvSources(updated)
            fetchPvExtras(force = true)
            republish()
            startLocalLoops()
        }
    }

    /** Supprime une source PV et ses secrets chiffrés. */
    fun deletePvSource(sourceId: String) {
        val updated = _state.value.pvSources
            .filter { it.sourceId != sourceId }
        _state.update {
            it.copy(
                pvSources = updated,
                pvData = it.pvData.filter { d -> d.sourceId != sourceId },
                pvMessage = "Source supprimée, secrets effacés.",
            )
        }
        republish()
        viewModelScope.launch {
            store.savePvSources(updated)
            store.clearSourceSecrets(sourceId)
            startLocalLoops()
        }
    }

    // --- Compteurs réseau (Shelly, Solarman MR1), v0.3.6 ---

    fun testMeterSource(
        config: MeterSourceConfig,
        secrets: Map<String, String>,
    ) {
        if (_state.value.meterBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(meterBusy = true, meterMessage = null, meterTestData = null)
            }
            try {
                val data = MeterSourcesSync.fetchOne(
                    store, config, secrets, force = true,
                )
                data.error?.let { throw ProviderException.Service(it) }
                _state.update {
                    it.copy(
                        meterBusy = false,
                        meterTestData = data,
                        meterMessage = "Connexion réussie : réseau " +
                            "${data.gridPowerW?.toInt() ?: "—"} W " +
                            "(positif = import) via " +
                            "${data.transportUsed ?: "Local"}. " +
                            "Vous pouvez enregistrer le compteur.",
                    )
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        meterBusy = false,
                        meterMessage = (e as? ProviderException)?.message
                            ?: e.message ?: "Test impossible.",
                    )
                }
            }
        }
    }

    fun saveMeterSource(
        config: MeterSourceConfig,
        secrets: Map<String, String>,
        makeAuthority: Boolean = false,
    ) {
        viewModelScope.launch {
            _state.update { it.copy(meterBusy = true, meterMessage = null) }
            try {
                store.saveSourceSecrets(config.sourceId, secrets)
                val updated = _state.value.meterSources
                    .filter { it.sourceId != config.sourceId } + config
                store.saveMeterSources(updated)
                _state.update { it.copy(meterSources = updated) }
                if (makeAuthority) {
                    store.saveGridMeterChoice(config.choice)
                    _state.update { it.copy(gridMeterChoice = config.choice) }
                }
                fetchMeterExtras(force = true)
                startLocalLoops()
                republish()
                _state.value.snapshot?.let { afterSnapshot(it) }
                val data = _state.value.meterData
                    .firstOrNull { it.sourceId == config.sourceId }
                _state.update {
                    it.copy(
                        meterBusy = false,
                        meterMessage = data?.error?.let { error ->
                            "Compteur enregistré, mais lecture en échec : $error"
                        } ?: "Compteur « ${config.label} » enregistré" +
                            if (makeAuthority) {
                                " et choisi comme compteur qui fait foi."
                            } else {
                                ". Choisissez-le ci-dessous pour qu'il fasse foi."
                            },
                    )
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        meterBusy = false,
                        meterMessage = e.message
                            ?: "Enregistrement impossible.",
                    )
                }
            }
        }
    }

    /** Sélecteur du compteur qui fait foi (défaut Isypower). */
    fun setGridMeterChoice(choice: GridMeterChoice) {
        _state.update { it.copy(gridMeterChoice = choice) }
        republish()
        viewModelScope.launch {
            store.saveGridMeterChoice(choice)
            fetchMeterExtras(force = true)
            republish()
            _state.value.snapshot?.let { afterSnapshot(it) }
        }
    }

    /** Réglage Smart Meter Isypower mono/tri (v0.3.48). */
    fun setSmartMeterSettings(
        settings: fr.sos82.isycloudbuddy.domain
            .IsySmartMeterSettings,
    ) {
        _state.update { it.copy(smartMeter = settings) }
        viewModelScope.launch {
            store.saveSmartMeterSettings(settings)
        }
    }

    fun updateMeterSource(config: MeterSourceConfig) {
        val updated = _state.value.meterSources.map {
            if (it.sourceId == config.sourceId) config else it
        }
        _state.update { it.copy(meterSources = updated) }
        viewModelScope.launch {
            store.saveMeterSources(updated)
            fetchMeterExtras(force = true)
            republish()
            startLocalLoops()
        }
    }

    fun deleteMeterSource(sourceId: String) {
        val removed = _state.value.meterSources
            .firstOrNull { it.sourceId == sourceId }
        val updated = _state.value.meterSources
            .filter { it.sourceId != sourceId }
        val choice = if (removed != null &&
            _state.value.gridMeterChoice == removed.choice &&
            updated.none { it.choice == removed.choice }
        ) {
            GridMeterChoice.ISYPOWER
        } else {
            _state.value.gridMeterChoice
        }
        _state.update {
            it.copy(
                meterSources = updated,
                meterData = it.meterData.filter { d -> d.sourceId != sourceId },
                gridMeterChoice = choice,
                meterMessage = "Compteur supprimé, secrets effacés.",
            )
        }
        republish()
        viewModelScope.launch {
            store.saveMeterSources(updated)
            store.saveGridMeterChoice(choice)
            store.clearSourceSecrets(sourceId)
            startLocalLoops()
        }
    }

    // --- Mode local des Titan (v0.3.7, lecture seule) ---

    fun testTitanLocal(config: TitanLocalConfig) {
        if (_state.value.titanBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    titanBusy = true, titanMessage = null,
                    titanTestData = null,
                )
            }
            val data = TitanLocalSync.fetchOne(config)
            _state.update {
                it.copy(
                    titanBusy = false,
                    titanTestData = if (data.error == null) data else null,
                    titanMessage = data.error?.let { error ->
                        "Test en échec : $error"
                    } ?: "Titan détectée en local : SOC " +
                        "${data.socPercent?.toInt() ?: "—"} %, PV " +
                        "${data.pvTotalW?.toInt() ?: "—"} W " +
                        "(${data.pvStrings.size} chaîne(s)), batterie " +
                        "${data.batteryPowerW?.toInt() ?: "—"} W. " +
                        "Vous pouvez enregistrer.",
                )
            }
        }
    }

    fun saveTitanLocal(config: TitanLocalConfig) {
        viewModelScope.launch {
            _state.update { it.copy(titanBusy = true, titanMessage = null) }
            try {
                val updated = _state.value.titanConfigs
                    .filter { it.deviceId != config.deviceId } + config
                store.saveTitanLocalConfigs(updated)
                _state.update { it.copy(titanConfigs = updated) }
                fetchTitanExtras()
                startLocalLoops()
                republish()
                val data = _state.value.titanData
                    .firstOrNull { it.deviceId == config.deviceId }
                _state.update {
                    it.copy(
                        titanBusy = false,
                        titanMessage = data?.error?.let { error ->
                            "Titan enregistrée, mais lecture locale " +
                                "en échec" + if (_state.value.standalone) {
                                    " : $error"
                                } else {
                                    " (repli cloud) : $error"
                                }
                        } ?: "Mode ${config.mode.label} enregistré " +
                            "pour « ${config.label} » : relevés " +
                            "locaux toutes les ~5 s à la maison" +
                            if (_state.value.standalone) {
                                "."
                            } else {
                                ", repli cloud Isypower dehors."
                            },
                    )
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        titanBusy = false,
                        titanMessage = e.message
                            ?: "Enregistrement impossible.",
                    )
                }
            }
        }
    }

    fun updateTitanLocal(config: TitanLocalConfig) {
        val updated = _state.value.titanConfigs.map {
            if (it.deviceId == config.deviceId) config else it
        }
        _state.update { it.copy(titanConfigs = updated) }
        viewModelScope.launch {
            store.saveTitanLocalConfigs(updated)
            fetchTitanExtras()
            republish()
            startLocalLoops()
        }
    }

    fun deleteTitanLocal(deviceId: Long) {
        val updated = _state.value.titanConfigs
            .filter { it.deviceId != deviceId }
        _state.update {
            it.copy(
                titanConfigs = updated,
                titanData = it.titanData.filter { d ->
                    d.deviceId != deviceId
                },
                titanMessage = if (_state.value.standalone) {
                    "Mode local supprimé pour cette Titan."
                } else {
                    "Mode local supprimé pour cette " +
                        "Titan : retour au cloud Isypower."
                },
            )
        }
        republish()
        viewModelScope.launch {
            store.saveTitanLocalConfigs(updated)
            startLocalLoops()
        }
    }

    // --- Routeur solaire F1ATB local (v0.3.30) ---

    fun testF1atb(config: F1atbConfig) {
        if (_state.value.f1atbBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    f1atbBusy = true, f1atbMessage = null,
                    f1atbTestData = null,
                )
            }
            val (data, _) = F1atbProvider.fetch(
                config, null, forceConfig = true,
            )
            _state.update {
                it.copy(
                    f1atbBusy = false,
                    f1atbTestData = if (data.connected) data else null,
                    f1atbMessage = if (data.connected) {
                        "Routeur F1ATB détecté : " +
                            "${data.routedPowerW?.toInt() ?: "—"} W " +
                            "routés, ${data.actions.size} " +
                            "action(s) active(s). " +
                            "Vous pouvez enregistrer."
                    } else {
                        "Test en échec : ${data.error}"
                    },
                )
            }
        }
    }

    fun saveF1atb(config: F1atbConfig) {
        viewModelScope.launch {
            _state.update {
                it.copy(f1atbBusy = true, f1atbMessage = null)
            }
            try {
                val updated = _state.value.f1atbConfigs
                    .filter { it.sourceId != config.sourceId } + config
                store.saveF1atbConfigs(updated)
                _state.update { it.copy(f1atbConfigs = updated) }
                fetchF1atbOne(config, forceConfig = true)
                startLocalLoops()
                val data = _state.value.f1atbData
                    .firstOrNull { it.sourceId == config.sourceId }
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = if (data?.connected == true) {
                            "Routeur « ${config.label} » enregistré : " +
                                "relevés locaux toutes les ~5 s " +
                                "à la maison, module Routeur " +
                                "dans la barre du bas."
                        } else {
                            "Routeur enregistré, mais lecture en " +
                                "échec pour le moment : " +
                                "${data?.error ?: "injoignable"}. " +
                                "Hors tension, c'est un état normal."
                        },
                    )
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = e.message
                            ?: "Enregistrement impossible.",
                    )
                }
            }
        }
    }

    fun updateF1atb(config: F1atbConfig) {
        val updated = _state.value.f1atbConfigs.map {
            if (it.sourceId == config.sourceId) config else it
        }
        _state.update { it.copy(f1atbConfigs = updated) }
        viewModelScope.launch {
            store.saveF1atbConfigs(updated)
            startLocalLoops()
        }
    }

    fun deleteF1atb(sourceId: String) {
        val updated = _state.value.f1atbConfigs
            .filter { it.sourceId != sourceId }
        f1atbBaselines = f1atbBaselines - sourceId
        _state.update {
            it.copy(
                f1atbConfigs = updated,
                f1atbData = it.f1atbData
                    .filter { d -> d.sourceId != sourceId },
                f1atbMessage = "Routeur retiré de l'application. " +
                    "Rien n'a été modifié sur le routeur.",
            )
        }
        viewModelScope.launch {
            store.saveF1atbConfigs(updated)
            store.saveF1atbBaselines(f1atbBaselines)
            startLocalLoops()
        }
    }

    /**
     * Exécute une commande routeur déjà confirmée dans l'UI,
     * puis relit le routeur pour afficher l'effet réel.
     */
    fun f1atbControl(
        label: String,
        config: F1atbConfig,
        action: suspend () -> String,
    ) {
        if (_state.value.f1atbBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(f1atbBusy = true, f1atbMessage = null)
            }
            try {
                val result = action()
                fetchF1atbOne(config, forceConfig = true)
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = result,
                    )
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                fetchF1atbOne(config, forceConfig = true)
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = "$label en échec : " +
                            (e.message ?: "erreur inconnue"),
                    )
                }
            }
        }
    }

    /** Calibration auto du max d'une action, déjà confirmée. */
    fun f1atbCalibrate(config: F1atbConfig, action: F1atbAction) {
        if (_state.value.f1atbBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    f1atbBusy = true,
                    f1atbMessage = "Calibration en cours " +
                        "(~15 s) : ouverture 100 %, mesure, " +
                        "retour en Auto…",
                )
            }
            try {
                val measured = F1atbProvider.calibrateMaxW(
                    config, action,
                    f1atbBaselines[config.sourceId],
                )
                if (measured != null && measured > 0) {
                    val updatedConfig = config.copy(
                        calibratedMaxW = config.calibratedMaxW +
                            (action.index.toString() to measured),
                    )
                    val updated = _state.value.f1atbConfigs.map {
                        if (it.sourceId == config.sourceId) {
                            updatedConfig
                        } else {
                            it
                        }
                    }
                    store.saveF1atbConfigs(updated)
                    _state.update { it.copy(f1atbConfigs = updated) }
                }
                fetchF1atbOne(config, forceConfig = true)
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = if (measured != null &&
                            measured > 0
                        ) {
                            "Calibration terminée : puissance max " +
                                "mesurée $measured W pour " +
                                "« ${action.displayName} », " +
                                "retour en Auto effectué."
                        } else {
                            "Calibration sans mesure : aucune " +
                                "puissance routée relevée " +
                                "(thermostat coupé ou charge déjà " +
                                "chaude ?). Puissance max " +
                                "inchangée, retour en Auto effectué."
                        },
                    )
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                fetchF1atbOne(config, forceConfig = true)
                _state.update {
                    it.copy(
                        f1atbBusy = false,
                        f1atbMessage = "Calibration en échec : " +
                            (e.message ?: "erreur inconnue") +
                            " Retour en Auto tenté.",
                    )
                }
            }
        }
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, errorCode = null, infoMessage = null) }
    }

    private var ephemeralInfoJob: Job? = null

    /**
     * Message de résultat de commande éphémère
     * (v0.3.79-dev) : « commande envoyée, état relu en
     * local » et équivalents s'effacent tout seuls après
     * quelques secondes, jamais persistants au-dessus du
     * panneau. Un message plus récent n'est pas effacé.
     * Les erreurs, elles, restent jusqu'à lecture.
     */
    private fun scheduleEphemeralInfoClear() {
        val shown = _state.value.infoMessage ?: return
        ephemeralInfoJob?.cancel()
        ephemeralInfoJob = viewModelScope.launch {
            delay(
                fr.sos82.isycloudbuddy.domain.CommandWait
                    .INFO_MESSAGE_MS,
            )
            _state.update { current ->
                if (fr.sos82.isycloudbuddy.domain.CommandWait
                        .shouldClearInfo(
                            current.infoMessage, shown,
                        )
                ) {
                    current.copy(infoMessage = null)
                } else {
                    current
                }
            }
        }
    }

    /** Diagnostic minimal et ciblé, copié uniquement sur action explicite. */
    fun diagnosticText(screen: String, versionName: String): String {
        val snapshot = _state.value.snapshot
        val deviceTypes = snapshot?.stations
            ?.flatMap { it.devices }
            ?.groupingBy { it.typeCode }
            ?.eachCount()
            ?.entries
            ?.sortedBy { it.key }
            ?.joinToString(", ") { "${it.key}×${it.value}" }
            ?: "aucun"
        return buildString {
            appendLine("IsyCloudBuddy $versionName — diagnostic")
            appendLine("Écran : $screen")
            appendLine(
                "Mode : " + when {
                    _state.value.demo -> "démo"
                    _state.value.standalone -> "sans compte Isypower"
                    else -> "compte"
                },
            )
            appendLine("Centrales : ${snapshot?.stations?.size ?: 0}")
            appendLine("Types d'appareils : $deviceTypes")
            _state.value.errorCode?.let { appendLine("Code d'erreur : $it") }
            _state.value.errorMessage?.let { appendLine("Message : $it") }
        }.trim()
    }

    private fun startAutoRefresh() {
        autoRefreshJob?.cancel()
        autoRefreshJob = viewModelScope.launch {
            while (true) {
                delay(_state.value.refreshMinutes.coerceAtLeast(3) * 60_000L)
                // Pause en arrière-plan (v0.3.63) : le cycle
                // WorkManager (~15 min) couvre le fond, la boucle
                // du premier plan ne double plus ses requêtes.
                // Au retour au premier plan, setForeground relit
                // si la dernière lecture est périmée.
                if (foreground &&
                    _state.value.phase == AppPhase.READY &&
                    !_state.value.demo
                ) {
                    refresh()
                }
            }
        }
    }

    private fun userMessage(e: Throwable): String = when (e) {
        is IzyException -> e.message ?: "Erreur du cloud Isypower."
        else -> e.message ?: "Erreur inattendue."
    }
}
