package fr.sos82.isycloudbuddy.provider

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.meterDayDelta
import fr.sos82.isycloudbuddy.provider.enphase.EnphaseProvider
import fr.sos82.isycloudbuddy.provider.hoymileswifi.HoymilesWifiProvider
import fr.sos82.isycloudbuddy.provider.opendtu.OpenDtuProvider
import fr.sos82.isycloudbuddy.provider.solarman.SolarmanProvider
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProvider
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanProbeResult

/**
 * Lecture des sources PV supplémentaires, partagée entre l'application
 * ouverte et le rafraîchissement d'arrière-plan (widget, historique).
 * Un échec par source est porté par son [PvConnectorData.error] sans
 * bloquer les autres ni Isypower.
 */
object PvSourcesSync {

    fun providerFor(
        config: PvSourceConfig,
        secrets: Map<String, String>,
    ): Any? = when (config.kind) {
        PvSourceKind.SOLARMAN_LOCAL -> SolarmanLocalProvider(
            sourceId = config.sourceId,
            label = config.label,
            host = config.host.orEmpty(),
            port = config.port,
            profile = config.profile
                ?: SolarmanLocalProtocol.PROFILE_DEYE_MICRO,
            loggerSerial = secrets["loggerSerial"]?.toLongOrNull() ?: 0L,
        )
        PvSourceKind.DEYE_SOLARMAN -> SolarmanProvider(
            sourceId = config.sourceId,
            label = config.label,
            appId = secrets["appId"].orEmpty(),
            appSecret = secrets["appSecret"].orEmpty(),
            email = secrets["email"].orEmpty(),
            password = secrets["password"].orEmpty(),
            orgId = secrets["orgId"]?.toLongOrNull(),
        )
        PvSourceKind.OPENDTU -> OpenDtuProvider(
            sourceId = config.sourceId,
            label = config.label,
            host = config.host.orEmpty(),
            port = config.port,
            username = secrets["username"],
            password = secrets["password"],
        )
        PvSourceKind.ENPHASE_LOCAL -> EnphaseProvider(
            sourceId = config.sourceId,
            label = config.label,
            host = config.host.orEmpty(),
            port = config.port,
            email = secrets["email"],
            password = secrets["password"],
            storedToken = secrets["token"],
        )
        PvSourceKind.HOYMILES_WIFI -> HoymilesWifiProvider(
            sourceId = config.sourceId,
            label = config.label,
            host = config.host.orEmpty(),
            port = config.port,
        )
    }

    /** Lit une voie précise (locale ou cloud) pour une source Deye. */
    private suspend fun fetchTransport(
        config: PvSourceConfig,
        secrets: Map<String, String>,
        cloud: Boolean,
        force: Boolean,
    ): PvConnectorData {
        if (cloud && !hasCloudSecrets(secrets)) {
            // Login/mot de passe seuls ne suffisent pas côté
            // Solarman : sans les clés d'API personnelles (mode
            // Expert), erreur explicite plutôt qu'un appel voué
            // à l'échec. Aucun identifiant journalisé.
            return PvConnectorData(
                sourceId = config.sourceId, kind = config.kind,
                label = config.label,
                fetchedAtMs = System.currentTimeMillis(),
                error = "Cloud Solarman : login/mot de passe " +
                    "enregistrés, mais Solarman exige en plus " +
                    "ses clés d'API personnelles (appId/" +
                    "appSecret, demande à " +
                    "service@solarmanpv.com), à saisir une " +
                    "fois en mode Expert. Aucun accès par " +
                    "simple login/mot de passe n'existe côté " +
                    "Solarman ni Deye.",
            )
        }
        val kind = if (cloud) PvSourceKind.DEYE_SOLARMAN
        else PvSourceKind.SOLARMAN_LOCAL
        val effective = config.copy(kind = kind)
        return when (val provider = providerFor(effective, secrets)) {
            is SolarmanLocalProvider -> provider.fetchPvData()
            is SolarmanProvider -> provider.fetchPvData(force)
            else -> PvConnectorData(
                sourceId = config.sourceId, kind = config.kind,
                label = config.label,
                fetchedAtMs = System.currentTimeMillis(),
                error = "Voie indisponible.",
            )
        }.copy(kind = config.kind)
    }

    /**
     * Essai automatique des profils Deye local connus (ajout/test,
     * lecture seule). Null si la source n'est pas en voie locale.
     */
    suspend fun probeSolarmanLocal(
        config: PvSourceConfig,
        secrets: Map<String, String>,
    ): SolarmanProbeResult? {
        if (!config.isDeye ||
            config.effectiveTransport == PvTransportMode.CLOUD
        ) {
            return null
        }
        val effective = config.copy(kind = PvSourceKind.SOLARMAN_LOCAL)
        val provider = providerFor(effective, secrets)
            as? SolarmanLocalProvider ?: return null
        val result = provider.probeProfiles()
        return result.copy(
            data = result.data?.copy(
                kind = config.kind, transportUsed = "Local",
            ),
        )
    }

    private fun hasCloudSecrets(secrets: Map<String, String>): Boolean =
        !secrets["appId"].isNullOrBlank() &&
            !secrets["appSecret"].isNullOrBlank() &&
            !secrets["email"].isNullOrBlank() &&
            !secrets["password"].isNullOrBlank()

    suspend fun fetchOne(
        config: PvSourceConfig,
        secrets: Map<String, String>,
        force: Boolean = false,
        store: SecureStore? = null,
    ): PvConnectorData = try {
        val data = if (config.isDeye) {
            when (config.effectiveTransport) {
                PvTransportMode.LOCAL ->
                    fetchTransport(config, secrets, cloud = false, force)
                        .copy(transportUsed = "Local")
                PvTransportMode.CLOUD ->
                    fetchTransport(config, secrets, cloud = true, force)
                        .copy(transportUsed = "Cloud")
                PvTransportMode.AUTO -> {
                    val local = runCatching {
                        fetchTransport(config, secrets, cloud = false, force)
                    }.getOrElse { e ->
                        if (e is kotlinx.coroutines.CancellationException) {
                            throw e
                        }
                        PvConnectorData(
                            sourceId = config.sourceId, kind = config.kind,
                            label = config.label,
                            fetchedAtMs = System.currentTimeMillis(),
                            error = (e as? ProviderException)?.message
                                ?: e.message ?: "Local injoignable.",
                        )
                    }
                    if (local.error == null) {
                        local.copy(transportUsed = "Local")
                    } else if (hasCloudSecrets(secrets)) {
                        // Repli cloud sans forcer : cache 5 min partagé,
                        // la boucle locale retentera le local à sa
                        // cadence et y reviendra dès qu'il répond.
                        fetchTransport(
                            config, secrets, cloud = true, force = false,
                        ).copy(
                            transportUsed =
                                "Cloud (repli, local injoignable)",
                        )
                    } else {
                        local.copy(
                            transportUsed = "Local",
                            error = (local.error ?: "Local injoignable.") +
                                " Repli cloud non configuré : " +
                                "ajoutez le login/mot de passe " +
                                "Solarman (et, en mode Expert, les " +
                                "clés d'API imposées par Solarman) " +
                                "dans cette source pour l'accès à " +
                                "distance.",
                        )
                    }
                }
            }
        } else {
            when (val provider = providerFor(config, secrets)) {
                is OpenDtuProvider -> provider.fetchPvData()
                    .copy(transportUsed = "Local")
                is HoymilesWifiProvider -> provider.fetchPvData()
                    .copy(transportUsed = "Local")
                is EnphaseProvider -> {
                    // Jeton renouvelé par login Enlighten : persisté
                    // chiffré avec les autres secrets de la source.
                    val withCallback = EnphaseProvider(
                        sourceId = config.sourceId,
                        label = config.label,
                        host = config.host.orEmpty(),
                        port = config.port,
                        email = secrets["email"],
                        password = secrets["password"],
                        storedToken = secrets["token"],
                        onTokenFetched = { token ->
                            store?.saveSourceSecrets(
                                config.sourceId,
                                secrets + ("token" to token),
                            )
                        },
                    )
                    val raw = withCallback.fetchPvData()
                    withEnphaseDayDelta(store, raw)
                }
                else -> PvConnectorData(
                    sourceId = config.sourceId,
                    kind = config.kind,
                    label = config.label,
                    fetchedAtMs = System.currentTimeMillis(),
                    error = "Connecteur indisponible pour ce matériel.",
                )
            }
        }
        // Nominale déclarée par l'utilisateur : secours uniquement,
        // la valeur rapportée par l'appareil fait toujours foi.
        val override = config.nominalOverrideW?.takeIf { it > 0 }
        if (override == null) {
            data
        } else {
            data.copy(
                inverters = data.inverters.map { inverter ->
                    if (inverter.nominalPowerW == null) {
                        inverter.copy(nominalPowerW = override.toDouble())
                    } else {
                        inverter
                    }
                },
            )
        }
    } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        PvConnectorData(
            sourceId = config.sourceId,
            kind = config.kind,
            label = config.label,
            fetchedAtMs = System.currentTimeMillis(),
            error = (e as? ProviderException)?.message
                ?: e.message ?: "Lecture impossible.",
        )
    }

    /**
     * Jour Enphase sans pince de production : la passerelle ne
     * donne que l'index cumulé, le jour est calculé par delta
     * d'index robuste (même mécanique v0.3.10 que les compteurs,
     * base persistée par source) et libellé comme calculé, avec
     * mention partielle si la base n'est pas de minuit. Avec
     * pince, le jour lu fait foi et réamorce la base.
     */
    private suspend fun withEnphaseDayDelta(
        store: SecureStore?,
        data: PvConnectorData,
    ): PvConnectorData {
        if (data.error != null || data.yieldTotalKwh == null) {
            return data
        }
        if (store == null) {
            // Test de connexion sans enregistrement : jour lu ou
            // inconnu, jamais un index brut présenté comme jour.
            return data
        }
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val nowMs = System.currentTimeMillis()
        val dayStartMs = today.atStartOfDay(zone)
            .toInstant().toEpochMilli()
        val baselines = store.loadMeterBaselines().toMutableMap()
        val key = "pvday|" + data.sourceId
        val result = meterDayDelta(
            baselines[key],
            today.toString(),
            data.yieldTotalKwh,
            null,
            nowMs = nowMs,
            dayStartMs = dayStartMs,
        )
        var baseline = result.baseline
        if (data.yieldDayKwh != null) {
            // Jour lu chez la passerelle : base exacte réamorcée.
            baseline = fr.sos82.isycloudbuddy.domain.MeterDayBaseline(
                dateIso = today.toString(),
                importIndexKwh =
                    data.yieldTotalKwh - data.yieldDayKwh,
                baselineAtMs = dayStartMs,
                partial = false,
                lastImportIndexKwh = data.yieldTotalKwh,
                lastAtMs = nowMs,
            )
            if (baseline != baselines[key]) {
                baselines[key] = baseline
                store.saveMeterBaselines(baselines)
            }
            return data
        }
        if (baseline != null && baseline != baselines[key]) {
            baselines[key] = baseline
            store.saveMeterBaselines(baselines)
        }
        val partialNote = if (result.partial) {
            val since = java.time.Instant.ofEpochMilli(
                result.partialSinceMs,
            ).atZone(zone).toLocalTime()
            " Journée partielle depuis " +
                "%02d:%02d".format(since.hour, since.minute) + "."
        } else {
            ""
        }
        return data.copy(
            yieldDayKwh = result.importDayKwh,
            dayNote = (data.dayNote ?: "") + partialNote,
            inverters = data.inverters.map { inverter ->
                if (inverter.yieldDayKwh == null &&
                    data.inverters.size == 1
                ) {
                    inverter.copy(yieldDayKwh = result.importDayKwh)
                } else {
                    inverter
                }
            },
        )
    }

    suspend fun fetchAll(
        store: SecureStore,
        configs: List<PvSourceConfig>,
        force: Boolean = false,
    ): List<PvConnectorData> = configs.filter { it.enabled }.map { config ->
        fetchOne(
            config,
            store.loadSourceSecrets(config.sourceId) ?: emptyMap(),
            force,
            store = store,
        )
    }
}
