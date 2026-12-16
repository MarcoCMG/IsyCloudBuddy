package fr.sos82.isycloudbuddy.provider

import fr.sos82.isycloudbuddy.data.SecureStore
import fr.sos82.isycloudbuddy.domain.MeterData
import fr.sos82.isycloudbuddy.domain.MeterSourceConfig
import fr.sos82.isycloudbuddy.domain.MeterSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import fr.sos82.isycloudbuddy.domain.meterDayDelta
import fr.sos82.isycloudbuddy.provider.meter.MeterProviders
import java.time.LocalDate

/**
 * Lecture des compteurs réseau, partagée premier plan/arrière-plan.
 * Shelly : Local / Cloud / Automatique (repli cloud en 5G, voie
 * affichée). MR1 : local uniquement. Énergies du jour par delta
 * d'index depuis le premier relevé du jour (base persistée).
 * Inversion de signe déclarée appliquée ici, une seule fois.
 */
object MeterSourcesSync {

    suspend fun fetchOne(
        store: SecureStore,
        config: MeterSourceConfig,
        secrets: Map<String, String>,
        force: Boolean = false,
    ): MeterData = try {
        val raw = when (config.kind) {
            MeterSourceKind.SOLARMAN_MR1 -> MeterProviders.fetchMr1Local(
                config.sourceId, config.label,
                config.host.orEmpty(), config.port,
            ).copy(transportUsed = "Local")
            MeterSourceKind.SHELLY -> when (config.transportMode) {
                PvTransportMode.LOCAL -> fetchShellyLocal(config, secrets)
                    .copy(transportUsed = "Local")
                PvTransportMode.CLOUD -> fetchShellyCloud(
                    config, secrets, force,
                ).copy(transportUsed = "Cloud")
                PvTransportMode.AUTO -> {
                    val local = runCatching {
                        fetchShellyLocal(config, secrets)
                    }
                    val localData = local.getOrNull()
                    if (localData != null) {
                        localData.copy(transportUsed = "Local")
                    } else if (hasCloudSecrets(config, secrets)) {
                        fetchShellyCloud(config, secrets, force = false)
                            .copy(
                                transportUsed =
                                    "Cloud (repli, local injoignable)",
                            )
                    } else {
                        throw local.exceptionOrNull()
                            ?: ProviderException.Unreachable(
                                "Shelly injoignable en local et " +
                                    "repli cloud non configuré.",
                            )
                    }
                }
            }
        }
        val signed = if (config.invertSign) {
            // Inversion appliquée à la pince réseau choisie
            // uniquement (v0.3.16) : les lignes mesurées gardent
            // leur signe de consommation, hors bilan.
            raw.copy(
                gridPowerW = raw.gridPowerW?.let { -it },
                phases = raw.phases.map { phase ->
                    if (raw.gridClamp == ShellyGridClamp.TOTAL ||
                        phase.clampIndex == raw.gridClamp.index
                    ) {
                        phase.copy(
                            powerW = phase.powerW?.let { w -> -w },
                            importTotalKwh = phase.exportTotalKwh,
                            exportTotalKwh = phase.importTotalKwh,
                            importDayKwh = phase.exportDayKwh,
                            exportDayKwh = phase.importDayKwh,
                        )
                    } else {
                        phase
                    }
                },
                // Index import/export échangés si la pince est à
                // l'envers : ce que l'appareil compte en soutiré
                // est en réalité injecté.
                importTotalKwh = raw.exportTotalKwh,
                exportTotalKwh = raw.importTotalKwh,
                importDayKwh = raw.exportDayKwh,
                exportDayKwh = raw.importDayKwh,
            )
        } else {
            raw
        }
        withDayDelta(store, signed)
    } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        MeterData(
            sourceId = config.sourceId,
            kind = config.kind,
            label = config.label,
            fetchedAtMs = System.currentTimeMillis(),
            error = (e as? ProviderException)?.message
                ?: e.message ?: "Lecture compteur impossible.",
        )
    }

    private suspend fun fetchShellyLocal(
        config: MeterSourceConfig,
        secrets: Map<String, String>,
    ): MeterData = MeterProviders.fetchShellyLocal(
        config.sourceId, config.label,
        config.host.orEmpty(), config.port,
        password = secrets["password"]?.takeIf { it.isNotBlank() },
        clamp = config.gridClamp,
        lineNames = config.lineNames,
    )

    private suspend fun fetchShellyCloud(
        config: MeterSourceConfig,
        secrets: Map<String, String>,
        force: Boolean,
    ): MeterData = MeterProviders.fetchShellyCloud(
        config.sourceId, config.label,
        server = config.cloudServer.orEmpty(),
        deviceId = config.cloudDeviceId.orEmpty(),
        authKey = secrets["authKey"].orEmpty(),
        force = force,
        clamp = config.gridClamp,
        lineNames = config.lineNames,
    )

    private fun hasCloudSecrets(
        config: MeterSourceConfig,
        secrets: Map<String, String>,
    ): Boolean = !config.cloudServer.isNullOrBlank() &&
        !config.cloudDeviceId.isNullOrBlank() &&
        !secrets["authKey"].isNullOrBlank()

    /**
     * Jour du compteur : lu dans l'historique de l'appareil quand
     * il le fournit (Shelly local), sinon delta d'index robuste
     * (base persistée par source, v0.3.10). Le delta est toujours
     * calculé pour entretenir/réparer la base ; quand le jour vient
     * de l'appareil, la base est réamorcée depuis lui
     * (base = index − jour lu), ce qui répare aussi une ancienne
     * base empoisonnée. Basculer le compteur qui fait foi ou la
     * voie Local/Cloud ne touche aucune base.
     */
    private suspend fun withDayDelta(
        store: SecureStore,
        data: MeterData,
    ): MeterData {
        val zone = java.time.ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val nowMs = System.currentTimeMillis()
        val dayStartMs = today.atStartOfDay(zone)
            .toInstant().toEpochMilli()
        val baselines = store.loadMeterBaselines().toMutableMap()
        // Base par pince choisie (v0.3.16) : basculer le choix ne
        // réutilise jamais la base du total ni d'une autre pince,
        // donc aucun saut ni base empoisonnée. TOTAL garde la clé
        // historique (migration douce).
        val baselineKey = if (data.gridClamp ==
            ShellyGridClamp.TOTAL
        ) {
            data.sourceId
        } else {
            data.sourceId + "|" + data.gridClamp.name
        }
        val result = meterDayDelta(
            baselines[baselineKey],
            today.toString(),
            data.importTotalKwh,
            data.exportTotalKwh,
            nowMs = nowMs,
            dayStartMs = dayStartMs,
        )
        var baseline = result.baseline
        if (data.dayFromDevice &&
            data.importDayKwh != null && data.exportDayKwh != null &&
            data.importTotalKwh != null && data.exportTotalKwh != null
        ) {
            baseline = fr.sos82.isycloudbuddy.domain.MeterDayBaseline(
                dateIso = today.toString(),
                importIndexKwh =
                    data.importTotalKwh - data.importDayKwh,
                exportIndexKwh =
                    data.exportTotalKwh - data.exportDayKwh,
                baselineAtMs = dayStartMs,
                partial = false,
                lastImportIndexKwh = data.importTotalKwh,
                lastExportIndexKwh = data.exportTotalKwh,
                lastAtMs = nowMs,
            )
        }
        if (baseline != null && baseline != baselines[baselineKey]) {
            baselines[baselineKey] = baseline
        }
        // Lignes mesurées sans jour lu chez l'appareil : delta
        // d'index robuste par ligne, base propre à chacune.
        var linesChanged = false
        val lines = data.lineMeters.map { line ->
            if (line.dayFromDevice) return@map line
            val key = data.sourceId + "|line|" + line.clampIndex
            val lineResult = meterDayDelta(
                baselines[key],
                today.toString(),
                line.importTotalKwh,
                line.exportTotalKwh,
                nowMs = nowMs,
                dayStartMs = dayStartMs,
            )
            if (lineResult.baseline != null &&
                lineResult.baseline != baselines[key]
            ) {
                baselines[key] = lineResult.baseline
                linesChanged = true
            }
            line.copy(
                importDayKwh = lineResult.importDayKwh,
                exportDayKwh = lineResult.exportDayKwh,
            )
        }
        if (linesChanged || baseline != null) {
            store.saveMeterBaselines(baselines)
        }
        if (data.dayFromDevice) return data.copy(lineMeters = lines)
        return data.copy(
            importDayKwh = result.importDayKwh,
            exportDayKwh = result.exportDayKwh,
            dayPartial = result.partial,
            dayPartialSinceMs = result.partialSinceMs,
            lineMeters = lines,
        )
    }

    /**
     * Import/export d'un jour passé lu dans l'historique interne
     * d'un Shelly local (v0.3.11), inversion de pince appliquée.
     * Null si pas de Shelly local configuré ou jour inconnu de
     * l'appareil. Lecture seule, aucun état modifié.
     */
    suspend fun fetchShellyPastDay(
        store: SecureStore,
        configs: List<MeterSourceConfig>,
        date: LocalDate,
    ): Triple<String, Double, Double>? {
        val config = configs.firstOrNull {
            it.enabled && it.kind == MeterSourceKind.SHELLY &&
                it.transportMode != PvTransportMode.CLOUD &&
                !it.host.isNullOrBlank()
        } ?: return null
        val secrets = store.loadSourceSecrets(config.sourceId)
            ?: emptyMap()
        val sums = MeterProviders.fetchShellyHistoryDay(
            config.host.orEmpty(), config.port,
            secrets["password"]?.takeIf { it.isNotBlank() },
            date,
            clamp = config.gridClamp,
        ) ?: return null
        return if (config.invertSign) {
            Triple(config.label, sums.second, sums.first)
        } else {
            Triple(config.label, sums.first, sums.second)
        }
    }

    /**
     * Jour passé d'UN compteur précis (v0.3.12, comparaison par
     * compteur) : Shelly local lu dans sa mémoire interne ;
     * Shelly cloud et MR1 n'exposent pas d'historique par jour
     * via les API utilisées, null honnête. Lecture seule.
     */
    suspend fun fetchMeterPastDay(
        store: SecureStore,
        config: MeterSourceConfig,
        date: LocalDate,
    ): Pair<Double, Double>? {
        if (!config.enabled ||
            config.kind != MeterSourceKind.SHELLY ||
            config.transportMode == PvTransportMode.CLOUD ||
            config.host.isNullOrBlank()
        ) {
            return null
        }
        val secrets = store.loadSourceSecrets(config.sourceId)
            ?: emptyMap()
        val sums = MeterProviders.fetchShellyHistoryDay(
            config.host.orEmpty(), config.port,
            secrets["password"]?.takeIf { it.isNotBlank() },
            date,
            clamp = config.gridClamp,
        ) ?: return null
        return if (config.invertSign) {
            sums.second to sums.first
        } else {
            sums.first to sums.second
        }
    }

    suspend fun fetchAll(
        store: SecureStore,
        configs: List<MeterSourceConfig>,
        force: Boolean = false,
    ): List<MeterData> = configs.filter { it.enabled }.map { config ->
        fetchOne(
            store, config,
            store.loadSourceSecrets(config.sourceId) ?: emptyMap(),
            force,
        )
    }
}
