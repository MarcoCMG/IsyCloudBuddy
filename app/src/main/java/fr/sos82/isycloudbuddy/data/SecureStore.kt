package fr.sos82.isycloudbuddy.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.NotificationSettings
import fr.sos82.isycloudbuddy.domain.NotificationState
import fr.sos82.isycloudbuddy.domain.PlannerState
import fr.sos82.isycloudbuddy.domain.PvHistoryPolicy
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.GridMeterChoice
import fr.sos82.isycloudbuddy.domain.MeterDayBaseline
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.F1atbConfig
import fr.sos82.isycloudbuddy.domain.F1atbDayBaseline
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoAlertSettings
import fr.sos82.isycloudbuddy.domain.TempoAlertState
import fr.sos82.isycloudbuddy.domain.TempoColor
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "isycloudbuddy_store")

/**
 * Stockage local.
 * - Identifiants Isypower : chiffrés AES-256-GCM, clé Android Keystore,
 *   jamais en clair, jamais dans les logs ni le diagnostic.
 * - Préférences non sensibles : acceptation des conditions, intervalle de
 *   rafraîchissement, centrale sélectionnée.
 * - Cache du dernier instantané réel (pour l'affichage hors ligne) :
 *   contient des mesures et des numéros de série d'appareils, stocké dans
 *   le DataStore privé de l'application, effacé à la déconnexion.
 */
class SecureStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val credentialsKey = stringPreferencesKey("credentials_encrypted")
    private val termsAcceptedAtKey = longPreferencesKey("terms_accepted_at_ms")
    private val refreshMinutesKey = intPreferencesKey("refresh_minutes")
    private val selectedStationKey = longPreferencesKey("selected_station_id")
    private val snapshotCacheKey = stringPreferencesKey("snapshot_cache")
    private val purchasePriceKey = doublePreferencesKey("purchase_price_eur_kwh")
    private val feedInPriceKey = doublePreferencesKey("feed_in_price_eur_kwh")
    private val socLowKey = intPreferencesKey("alert_soc_low_percent")
    private val expertModeKey = booleanPreferencesKey("display_expert_mode")
    private val translucentBarsKey =
        booleanPreferencesKey("display_translucent_bars")
    private val glassBilanKey =
        booleanPreferencesKey("display_glass_bilan")
    private val glassStyleKey =
        booleanPreferencesKey("display_glass_style")
    private val floatingBarKey =
        booleanPreferencesKey("display_floating_bar")
    private val statsSelectionKey = stringPreferencesKey("stats_selection")
    private val dayCurveSourceKey = stringPreferencesKey("day_curve_source")
    private val socHighKey = intPreferencesKey("alert_soc_high_percent")
    private val aliasesKey = stringPreferencesKey("local_aliases")
    private val placementsKey = stringPreferencesKey("device_placements")
    private val historyKey = stringPreferencesKey("local_history")
    private val tariffSettingsKey = stringPreferencesKey("tariff_settings")
    private val forecastSettingsKey = stringPreferencesKey("forecast_settings")
    private val forecastCacheKey = stringPreferencesKey("forecast_cache")
    private val notificationSettingsKey = stringPreferencesKey("notification_settings")
    private val notificationStateKey = stringPreferencesKey("notification_state")
    private val tempoCacheKey = stringPreferencesKey("tempo_cache")
    private val tempoAlertSettingsKey =
        stringPreferencesKey("tempo_alert_settings")
    private val tempoAlertStateKey =
        stringPreferencesKey("tempo_alert_state")
    private val pvSourcesKey = stringPreferencesKey("pv_sources")
    private val meterSourcesKey = stringPreferencesKey("meter_sources")
    private val gridMeterChoiceKey = stringPreferencesKey("grid_meter_choice")
    private val smartMeterKey =
        stringPreferencesKey("isy_smart_meter_wiring")
    private val meterBaselinesKey = stringPreferencesKey("meter_day_baselines")
    private val pvSamplesKey = stringPreferencesKey("pv_samples")
    private val titanLocalKey = stringPreferencesKey("titan_local_configs")
    private val f1atbKey = stringPreferencesKey("f1atb_configs")
    private val f1atbBaselinesKey =
        stringPreferencesKey("f1atb_day_baselines")
    private val standaloneKey = booleanPreferencesKey("standalone_no_account")
    private val plannerKey = stringPreferencesKey("battery_planner")
    private val heroPhotoVersionKey = longPreferencesKey("hero_photo_version")
    private val heroDimKey = intPreferencesKey("hero_photo_dim_percent")
    private val heroPinsKey = stringPreferencesKey("hero_pin_positions")
    private val heroChipOpacityKey =
        intPreferencesKey("hero_chip_opacity_percent")
    private val heroPinsEditedKey = booleanPreferencesKey("hero_pins_edited")
    private val wallForecastKey = booleanPreferencesKey("wall_show_forecast")
    private val wallTariffKey = booleanPreferencesKey("wall_show_tariff")
    private val wallClockKey = booleanPreferencesKey("wall_show_clock")
    private val wallChipsKey = booleanPreferencesKey("wall_show_chips")
    private val wallDetailKey = booleanPreferencesKey("wall_show_detail")
    private val wallSoberKey = booleanPreferencesKey("wall_sober")
    private val vehiclePhotoVersionKey =
        longPreferencesKey("vehicle_photo_version")
    private val vehicleDimKey =
        intPreferencesKey("vehicle_photo_dim_percent")

    data class Credentials(val username: String, val password: String)

    /**
     * Identifiants chiffrés PAR SOURCE (architecture multi-cloud) :
     * clé `credentials_encrypted_<sourceId>`. Migration douce : les
     * identifiants Isypower des versions ≤ 0.1.3, stockés sous l'ancienne
     * clé unique, sont lus puis recopiés sous la clé de la source —
     * l'utilisateur ne ressaisit pas son mot de passe.
     */
    private fun credentialsKeyFor(sourceId: String) =
        stringPreferencesKey("credentials_encrypted_$sourceId")

    suspend fun saveCredentials(credentials: Credentials, sourceId: String = "isypower") {
        val plain = json.encodeToString(
            mapOf("u" to credentials.username, "p" to credentials.password)
        )
        val encrypted = encrypt(plain)
        context.dataStore.edit { it[credentialsKeyFor(sourceId)] = encrypted }
    }

    suspend fun loadCredentials(sourceId: String = "isypower"): Credentials? {
        val prefs = context.dataStore.data.first()
        val encrypted = prefs[credentialsKeyFor(sourceId)]
            ?: prefs[credentialsKey]?.also { legacy ->
                // Migration douce depuis l'ancienne clé unique (≤ v0.1.3).
                if (sourceId == "isypower") {
                    context.dataStore.edit { it[credentialsKeyFor(sourceId)] = legacy }
                }
            }
            ?: return null
        return try {
            val map = json.decodeFromString<Map<String, String>>(decrypt(encrypted))
            val username = map["u"] ?: return null
            val password = map["p"] ?: return null
            Credentials(username, password)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Secrets génériques chiffrés par source PV (v0.3.0) : mot de passe
     * Solarman, appId/appSecret, mot de passe OpenDTU… Même chiffrement
     * AES-256-GCM Keystore que les identifiants Isypower, clé
     * `credentials_encrypted_<sourceId>`, jamais en clair ni journalisés.
     */
    suspend fun saveSourceSecrets(sourceId: String, secrets: Map<String, String>) {
        val encrypted = encrypt(json.encodeToString(secrets))
        context.dataStore.edit { it[credentialsKeyFor(sourceId)] = encrypted }
    }

    suspend fun loadSourceSecrets(sourceId: String): Map<String, String>? {
        val encrypted = context.dataStore.data.first()[credentialsKeyFor(sourceId)]
            ?: return null
        return try {
            json.decodeFromString<Map<String, String>>(decrypt(encrypted))
        } catch (e: Exception) {
            null
        }
    }

    suspend fun clearSourceSecrets(sourceId: String) {
        context.dataStore.edit { it.remove(credentialsKeyFor(sourceId)) }
    }

    /** Configurations non secrètes des sources PV supplémentaires. */
    suspend fun loadPvSources(): List<PvSourceConfig> {
        val text = context.dataStore.data.first()[pvSourcesKey]
            ?: return emptyList()
        return try {
            json.decodeFromString<List<PvSourceConfig>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun savePvSources(sources: List<PvSourceConfig>) {
        context.dataStore.edit {
            it[pvSourcesKey] = json.encodeToString(sources)
        }
    }

    /** Configurations non secrètes des compteurs réseau (v0.3.6). */
    suspend fun loadMeterSources(): List<MeterSourceConfig> {
        val text = context.dataStore.data.first()[meterSourcesKey]
            ?: return emptyList()
        return try {
            json.decodeFromString<List<MeterSourceConfig>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun saveMeterSources(sources: List<MeterSourceConfig>) {
        context.dataStore.edit {
            it[meterSourcesKey] = json.encodeToString(sources)
        }
    }

    /** Configurations mode local des Titan (v0.3.7, non secrètes). */
    suspend fun loadTitanLocalConfigs(): List<TitanLocalConfig> {
        val text = context.dataStore.data.first()[titanLocalKey]
            ?: return emptyList()
        return try {
            json.decodeFromString<List<TitanLocalConfig>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun saveTitanLocalConfigs(configs: List<TitanLocalConfig>) {
        context.dataStore.edit {
            it[titanLocalKey] = json.encodeToString(configs)
        }
    }

    /** Routeurs F1ATB locaux (v0.3.30, non secrets). */
    suspend fun loadF1atbConfigs(): List<F1atbConfig> {
        val text = context.dataStore.data.first()[f1atbKey]
            ?: return emptyList()
        return try {
            json.decodeFromString<List<F1atbConfig>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun saveF1atbConfigs(configs: List<F1atbConfig>) {
        context.dataStore.edit {
            it[f1atbKey] = json.encodeToString(configs)
        }
    }

    /** Bases de minuit du compteur routé cumulé, par routeur. */
    suspend fun loadF1atbBaselines(): Map<String, F1atbDayBaseline> {
        val text = context.dataStore.data.first()[f1atbBaselinesKey]
            ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, F1atbDayBaseline>>(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun saveF1atbBaselines(
        baselines: Map<String, F1atbDayBaseline>,
    ) {
        context.dataStore.edit {
            it[f1atbBaselinesKey] = json.encodeToString(baselines)
        }
    }

    /** Compteur qui fait foi ; défaut historique Isypower. */
    suspend fun loadGridMeterChoice(): GridMeterChoice {
        val name = context.dataStore.data.first()[gridMeterChoiceKey]
        return GridMeterChoice.entries.firstOrNull { it.name == name }
            ?: GridMeterChoice.ISYPOWER
    }

    suspend fun saveGridMeterChoice(choice: GridMeterChoice) {
        context.dataStore.edit { it[gridMeterChoiceKey] = choice.name }
    }

    /** Smart Meter Isypower mono/tri + rôles sondes (v0.3.48). */
    suspend fun loadSmartMeterSettings():
        fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings =
        fr.sos82.isycloudbuddy.domain.decodeSmartMeterSettings(
            context.dataStore.data.first()[smartMeterKey],
        )

    suspend fun saveSmartMeterSettings(
        settings: fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings,
    ) {
        context.dataStore.edit {
            it[smartMeterKey] = fr.sos82.isycloudbuddy.domain
                .encodeSmartMeterSettings(settings)
        }
    }

    /** Bases d'index à minuit par compteur (delta journalier). */
    suspend fun loadMeterBaselines(): Map<String, MeterDayBaseline> {
        val text = context.dataStore.data.first()[meterBaselinesKey]
            ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, MeterDayBaseline>>(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun saveMeterBaselines(
        baselines: Map<String, MeterDayBaseline>,
    ) {
        context.dataStore.edit {
            it[meterBaselinesKey] = json.encodeToString(baselines)
        }
    }

    suspend fun clearCredentialsAndCache(sourceId: String = "isypower") {
        context.dataStore.edit {
            it.remove(credentialsKeyFor(sourceId))
            it.remove(credentialsKey)
            it.remove(snapshotCacheKey)
            it.remove(historyKey)
            it.remove(pvSamplesKey)
            it.remove(selectedStationKey)
        }
    }

    /** Mode sans compte Isypower (v0.3.8) : choix explicite de
     *  l'utilisateur, jamais déduit. Les identifiants présents
     *  priment toujours (installation existante inchangée). */
    suspend fun loadStandalone(): Boolean =
        context.dataStore.data.first()[standaloneKey] ?: false

    suspend fun saveStandalone(standalone: Boolean) {
        context.dataStore.edit { it[standaloneKey] = standalone }
    }

    /** Retrait du compte seul : sources externes, emplacements,
     *  renommages, compteur qui fait foi et historique sont
     *  conservés (bascule symétrique v0.3.8). */
    suspend fun clearCredentialsOnly(sourceId: String = "isypower") {
        context.dataStore.edit {
            it.remove(credentialsKeyFor(sourceId))
            it.remove(credentialsKey)
            it.remove(snapshotCacheKey)
        }
    }

    suspend fun loadTermsAcceptedAt(): Long =
        context.dataStore.data.first()[termsAcceptedAtKey] ?: 0L

    suspend fun saveTermsAcceptedAt(ms: Long) {
        context.dataStore.edit { it[termsAcceptedAtKey] = ms }
    }

    suspend fun loadRefreshMinutes(): Int =
        (context.dataStore.data.first()[refreshMinutesKey] ?: 3).coerceAtLeast(3)

    suspend fun saveRefreshMinutes(minutes: Int) {
        context.dataStore.edit { it[refreshMinutesKey] = minutes.coerceAtLeast(3) }
    }

    suspend fun loadSelectedStationId(): Long? =
        context.dataStore.data.first()[selectedStationKey]

    suspend fun saveSelectedStationId(stationId: Long) {
        context.dataStore.edit { it[selectedStationKey] = stationId }
    }

    suspend fun saveSnapshotCache(snapshot: Snapshot) {
        if (snapshot.demo) return
        val text = json.encodeToString(snapshot)
        context.dataStore.edit { it[snapshotCacheKey] = text }
    }

    suspend fun loadSnapshotCache(): Snapshot? {
        val text = context.dataStore.data.first()[snapshotCacheKey] ?: return null
        return try {
            json.decodeFromString<Snapshot>(text)
        } catch (e: Exception) {
            null
        }
    }

    /** Réglages utilisateur non sensibles (prix, seuils d'alerte SOC). */
    data class UserSettings(
        val purchasePriceEurKwh: Double? = null,
        val feedInPriceEurKwh: Double? = null,
        val socLowPercent: Int = 15,
        val socHighPercent: Int = 95,
        /** Mode d'affichage : false = Simple (défaut), true = Expert. */
        val expertMode: Boolean = false,
        /** Bandeaux haut/bas translucides (v0.3.72) : option,
         *  éteinte par défaut, rien n'est imposé. */
        val translucentBars: Boolean = false,
        /** Style verre partout (v0.3.75-dev, ex-essai Bilan
         *  v0.3.73-dev migré) : option éteinte par défaut,
         *  rendu actuel strictement inchangé éteinte. */
        val glassStyle: Boolean = false,
        /** Barre du bas flottante verre (v0.3.75-dev) :
         *  option séparée, éteinte par défaut. */
        val floatingBar: Boolean = false,
        /** Boutons stats par appareil/compteur (v0.3.12) ;
         *  null = jamais réglé, défauts du domaine. */
        val statsSelection: Set<String>? = null,
        /** Source du graphique Puissances du jour (v0.3.25). */
        val dayCurveSource:
            fr.sos82.isycloudbuddy.domain.DayCurveSource =
            fr.sos82.isycloudbuddy.domain.DayCurveSource.LOCAL,
    )

    suspend fun loadUserSettings(): UserSettings {
        val prefs = context.dataStore.data.first()
        return UserSettings(
            purchasePriceEurKwh = prefs[purchasePriceKey],
            feedInPriceEurKwh = prefs[feedInPriceKey],
            socLowPercent = prefs[socLowKey] ?: 15,
            socHighPercent = prefs[socHighKey] ?: 95,
            expertMode = prefs[expertModeKey] ?: false,
            translucentBars = prefs[translucentBarsKey] ?: false,
            glassStyle = fr.sos82.isycloudbuddy.domain
                .resolveGlassStyle(
                    prefs[glassStyleKey], prefs[glassBilanKey],
                ),
            floatingBar = prefs[floatingBarKey] ?: false,
            statsSelection = fr.sos82.isycloudbuddy.domain
                .decodeStatsSelection(prefs[statsSelectionKey]),
            dayCurveSource = fr.sos82.isycloudbuddy.domain
                .decodeDayCurveSource(prefs[dayCurveSourceKey]),
        )
    }

    suspend fun saveUserSettings(settings: UserSettings) {
        context.dataStore.edit { prefs ->
            if (settings.purchasePriceEurKwh != null) {
                prefs[purchasePriceKey] = settings.purchasePriceEurKwh
            } else {
                prefs.remove(purchasePriceKey)
            }
            if (settings.feedInPriceEurKwh != null) {
                prefs[feedInPriceKey] = settings.feedInPriceEurKwh
            } else {
                prefs.remove(feedInPriceKey)
            }
            prefs[socLowKey] = settings.socLowPercent
            prefs[socHighKey] = settings.socHighPercent
            prefs[expertModeKey] = settings.expertMode
            prefs[translucentBarsKey] = settings.translucentBars
            prefs[glassStyleKey] = settings.glassStyle
            // Ancienne clé essai Bilan tenue à jour : un retour
            // à une version antérieure garde le choix.
            prefs[glassBilanKey] = settings.glassStyle
            prefs[floatingBarKey] = settings.floatingBar
            if (settings.statsSelection != null) {
                prefs[statsSelectionKey] = fr.sos82.isycloudbuddy
                    .domain.encodeStatsSelection(
                        settings.statsSelection,
                    )
            } else {
                prefs.remove(statsSelectionKey)
            }
            prefs[dayCurveSourceKey] = fr.sos82.isycloudbuddy.domain
                .encodeDayCurveSource(settings.dayCurveSource)
        }
    }

    /** Alias locaux (renommage centrale/appareils), clés "station:{id}" / "device:{id}". */
    suspend fun loadAliases(): Map<String, String> {
        val text = context.dataStore.data.first()[aliasesKey] ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, String>>(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun saveAliases(aliases: Map<String, String>) {
        context.dataStore.edit { it[aliasesKey] = json.encodeToString(aliases) }
    }

    /** Emplacements panneaux par appareil Isypower (v0.3.4),
     *  clés "device:{id}", valeurs encodées PvPlacement. */
    suspend fun loadDevicePlacements(): Map<String, String> {
        val text = context.dataStore.data.first()[placementsKey]
            ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, String>>(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun saveDevicePlacements(placements: Map<String, String>) {
        context.dataStore.edit {
            it[placementsKey] = json.encodeToString(placements)
        }
    }

    /**
     * Personnalisation maison du Hero (v0.3.13) : version de la
     * photo locale, assombrissement, positions des épingles.
     * La photo elle-même est un fichier privé (HeroPhoto),
     * jamais envoyée ; si le fichier a disparu, on retombe sur
     * l'illustration par défaut.
     */
    suspend fun loadHeroCustomization():
        fr.sos82.isycloudbuddy.domain.HeroCustomization {
        val prefs = context.dataStore.data.first()
        val version = prefs[heroPhotoVersionKey] ?: 0L
        return fr.sos82.isycloudbuddy.domain.HeroCustomization(
            photoVersion = if (version != 0L && HeroPhoto.exists(context)) {
                version
            } else {
                0L
            },
            dimPercent = (prefs[heroDimKey] ?: 25).coerceIn(0, 70),
            positions = fr.sos82.isycloudbuddy.domain
                .decodeHeroPins(prefs[heroPinsKey]),
            positionsEdited = prefs[heroPinsEditedKey] ?: false,
            chipOpacityPercent = (
                prefs[heroChipOpacityKey]
                    ?: fr.sos82.isycloudbuddy.domain.HeroChipStyle
                        .OPACITY_DEFAULT_PERCENT
                ).coerceIn(
                fr.sos82.isycloudbuddy.domain.HeroChipStyle
                    .OPACITY_MIN_PERCENT,
                fr.sos82.isycloudbuddy.domain.HeroChipStyle
                    .OPACITY_MAX_PERCENT,
            ),
        )
    }

    suspend fun loadWallCustomization():
        fr.sos82.isycloudbuddy.domain.WallCustomization {
        val prefs = context.dataStore.data.first()
        return fr.sos82.isycloudbuddy.domain.WallCustomization(
            showForecast = prefs[wallForecastKey] ?: true,
            showTariff = prefs[wallTariffKey] ?: true,
            showClock = prefs[wallClockKey] ?: true,
            showChips = prefs[wallChipsKey] ?: true,
            showDetail = prefs[wallDetailKey] ?: true,
            sober = prefs[wallSoberKey] ?: false,
        )
    }

    suspend fun saveWallCustomization(
        custom: fr.sos82.isycloudbuddy.domain.WallCustomization,
    ) {
        context.dataStore.edit { prefs ->
            prefs[wallForecastKey] = custom.showForecast
            prefs[wallTariffKey] = custom.showTariff
            prefs[wallClockKey] = custom.showClock
            prefs[wallChipsKey] = custom.showChips
            prefs[wallDetailKey] = custom.showDetail
            prefs[wallSoberKey] = custom.sober
        }
    }

    suspend fun saveHeroCustomization(
        custom: fr.sos82.isycloudbuddy.domain.HeroCustomization,
    ) {
        context.dataStore.edit { prefs ->
            prefs[heroPhotoVersionKey] = custom.photoVersion
            prefs[heroDimKey] = custom.dimPercent.coerceIn(0, 70)
            prefs[heroPinsKey] = fr.sos82.isycloudbuddy.domain
                .encodeHeroPins(custom.positions)
            prefs[heroPinsEditedKey] = custom.positionsEdited
            prefs[heroChipOpacityKey] = custom.chipOpacityPercent
                .coerceIn(
                    fr.sos82.isycloudbuddy.domain.HeroChipStyle
                        .OPACITY_MIN_PERCENT,
                    fr.sos82.isycloudbuddy.domain.HeroChipStyle
                        .OPACITY_MAX_PERCENT,
                )
        }
    }

    /**
     * Photo du véhicule de la page Borne (v0.3.14) : version du
     * fichier local et assombrissement. Même règle que la photo
     * maison : fichier privé, jamais envoyée, repli sur
     * l'illustration par défaut si le fichier a disparu.
     */
    suspend fun loadVehiclePhoto(): Pair<Long, Int> {
        val prefs = context.dataStore.data.first()
        val version = prefs[vehiclePhotoVersionKey] ?: 0L
        return Pair(
            if (version != 0L && VehiclePhoto.exists(context)) {
                version
            } else {
                0L
            },
            (prefs[vehicleDimKey] ?: 25).coerceIn(0, 70),
        )
    }

    suspend fun saveVehiclePhoto(version: Long, dimPercent: Int) {
        context.dataStore.edit { prefs ->
            prefs[vehiclePhotoVersionKey] = version
            prefs[vehicleDimKey] = dimPercent.coerceIn(0, 70)
        }
    }

    suspend fun loadHistory(): List<HistorySample> {
        val text = context.dataStore.data.first()[historyKey] ?: return emptyList()
        return try {
            json.decodeFromString<List<HistorySample>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Ajoute des échantillons. Conservation : 40 jours et 12 000 points
     * au plus (relevé local des coûts HP/HC/Tempo et courbe du jour).
     * À 3 min application ouverte + 15 min en arrière-plan, un mois
     * complet tient dans cette limite pour une centrale.
     */
    suspend fun appendHistory(samples: List<HistorySample>): List<HistorySample> {
        val cutoff = System.currentTimeMillis() - 40L * 24 * 3600 * 1000
        val merged = (loadHistory() + samples)
            .filter { it.atMs >= cutoff }
            .sortedBy { it.atMs }
            .takeLast(12000)
        context.dataStore.edit { it[historyKey] = json.encodeToString(merged) }
        return merged
    }


    /**
     * Échantillons de production par source PV (v0.3.3, courbes de
     * vérification) : rétention 7 jours, agrégation au-delà de 48 h
     * (voir PvHistoryPolicy). Effacés à la déconnexion.
     */
    suspend fun loadPvSamples(): List<PvSample> {
        val text = context.dataStore.data.first()[pvSamplesKey]
            ?: return emptyList()
        return try {
            json.decodeFromString<List<PvSample>>(text)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun appendPvSamples(samples: List<PvSample>): List<PvSample> {
        if (samples.isEmpty()) return loadPvSamples()
        val merged = PvHistoryPolicy.prune(
            loadPvSamples() + samples,
            System.currentTimeMillis(),
        )
        context.dataStore.edit { it[pvSamplesKey] = json.encodeToString(merged) }
        return merged
    }

    // --- Réglages v0.2.0 : tarifs, prévision, notifications, caches ---

    suspend fun loadTariffSettings(): TariffSettings {
        val text = context.dataStore.data.first()[tariffSettingsKey]
        if (text != null) {
            try {
                return json.decodeFromString<TariffSettings>(text)
            } catch (e: Exception) {
                // Réglages illisibles : repartir de la grille de référence.
            }
        }
        // Migration v0.1.x : l'ancien prix d'achat simple devient le prix
        // Base, l'ancien prix d'injection est repris tel quel.
        val legacy = loadUserSettings()
        return TariffSettings(
            basePrice = legacy.purchasePriceEurKwh ?: TariffSettings().basePrice,
            feedInPrice = legacy.feedInPriceEurKwh ?: TariffSettings().feedInPrice,
        )
    }

    suspend fun saveTariffSettings(settings: TariffSettings) {
        context.dataStore.edit { it[tariffSettingsKey] = json.encodeToString(settings) }
    }

    suspend fun loadForecastSettings(): ForecastSettings {
        val text = context.dataStore.data.first()[forecastSettingsKey]
            ?: return ForecastSettings()
        return try {
            json.decodeFromString<ForecastSettings>(text)
        } catch (e: Exception) {
            ForecastSettings()
        }
    }

    suspend fun saveForecastSettings(settings: ForecastSettings) {
        context.dataStore.edit { it[forecastSettingsKey] = json.encodeToString(settings) }
    }

    suspend fun loadForecastCache(): ForecastData? {
        val text = context.dataStore.data.first()[forecastCacheKey] ?: return null
        return try {
            json.decodeFromString<ForecastData>(text)
        } catch (e: Exception) {
            null
        }
    }

    suspend fun saveForecastCache(data: ForecastData) {
        if (data.demo) return
        context.dataStore.edit { it[forecastCacheKey] = json.encodeToString(data) }
    }

    suspend fun loadNotificationSettings(): NotificationSettings {
        val text = context.dataStore.data.first()[notificationSettingsKey]
            ?: return NotificationSettings()
        return try {
            json.decodeFromString<NotificationSettings>(text)
        } catch (e: Exception) {
            NotificationSettings()
        }
    }

    suspend fun saveNotificationSettings(settings: NotificationSettings) {
        context.dataStore.edit {
            it[notificationSettingsKey] = json.encodeToString(settings)
        }
    }

    suspend fun loadNotificationState(): NotificationState {
        val text = context.dataStore.data.first()[notificationStateKey]
            ?: return NotificationState()
        return try {
            json.decodeFromString<NotificationState>(text)
        } catch (e: Exception) {
            NotificationState()
        }
    }

    suspend fun saveNotificationState(state: NotificationState) {
        context.dataStore.edit { it[notificationStateKey] = json.encodeToString(state) }
    }

    /** Cache des couleurs Tempo connues, clé = date ISO de la journée Tempo. */
    suspend fun loadTempoCache(): Map<String, TempoColor> {
        val text = context.dataStore.data.first()[tempoCacheKey] ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, TempoColor>>(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun saveTempoCache(colors: Map<String, TempoColor>) {
        // Ne garder que les 10 derniers jours pour borner la taille.
        val trimmed = colors.entries.sortedBy { it.key }.takeLast(10)
            .associate { it.key to it.value }
        context.dataStore.edit { it[tempoCacheKey] = json.encodeToString(trimmed) }
    }

    /** Alerte veille jour rouge (v0.3.45-dev) : réglages par Titan. */
    suspend fun loadTempoAlertSettings(): TempoAlertSettings {
        val text = context.dataStore.data.first()[tempoAlertSettingsKey]
            ?: return TempoAlertSettings()
        return try {
            json.decodeFromString<TempoAlertSettings>(text)
        } catch (e: Exception) {
            TempoAlertSettings()
        }
    }

    suspend fun saveTempoAlertSettings(settings: TempoAlertSettings) {
        context.dataStore.edit {
            it[tempoAlertSettingsKey] = json.encodeToString(settings)
        }
    }

    /** État anti-répétition de l'alerte veille jour rouge. */
    suspend fun loadTempoAlertState(): TempoAlertState {
        val text = context.dataStore.data.first()[tempoAlertStateKey]
            ?: return TempoAlertState()
        return try {
            json.decodeFromString<TempoAlertState>(text)
        } catch (e: Exception) {
            TempoAlertState()
        }
    }

    suspend fun saveTempoAlertState(state: TempoAlertState) {
        context.dataStore.edit {
            it[tempoAlertStateKey] = json.encodeToString(state)
        }
    }

    /** État du planificateur batteries (règles, journal, appliqué). */
    suspend fun loadPlannerState(): PlannerState {
        val text = context.dataStore.data.first()[plannerKey]
            ?: return PlannerState()
        return try {
            json.decodeFromString<PlannerState>(text)
        } catch (e: Exception) {
            PlannerState()
        }
    }

    suspend fun savePlannerState(state: PlannerState) {
        context.dataStore.edit {
            it[plannerKey] = json.encodeToString(state)
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipherText, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(":")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private companion object {
        const val ALIAS = "isycloudbuddy_store_key"
    }
}
