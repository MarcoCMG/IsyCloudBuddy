package fr.sos82.isycloudbuddy.provider.f1atb

import fr.sos82.isycloudbuddy.domain.F1atbAction
import fr.sos82.isycloudbuddy.domain.F1atbConfig
import fr.sos82.isycloudbuddy.domain.F1atbConfigData
import fr.sos82.isycloudbuddy.domain.F1atbData
import fr.sos82.isycloudbuddy.domain.F1atbDayBaseline
import fr.sos82.isycloudbuddy.domain.F1atbSystem
import fr.sos82.isycloudbuddy.domain.F1atbTemperature
import fr.sos82.isycloudbuddy.domain.f1atbConfigWithActionField
import fr.sos82.isycloudbuddy.domain.f1atbOpeningForWatts
import fr.sos82.isycloudbuddy.domain.f1atbTodayEnergy
import fr.sos82.isycloudbuddy.domain.parseF1atbActions
import fr.sos82.isycloudbuddy.domain.parseF1atbConfig
import fr.sos82.isycloudbuddy.domain.parseF1atbMeasures
import fr.sos82.isycloudbuddy.domain.parseF1atbSystem
import fr.sos82.isycloudbuddy.provider.ProviderException
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Connecteur local routeur F1ATB (v0.3.30), d'après
 * l'intégration Home Assistant de WillSpecIm (MIT) : API HTTP
 * locale du firmware officiel, aucune clé, polling 5 s.
 * Écritures uniquement sur confirmation explicite dans l'app :
 * réglage persistant = GET /ParaFixe complet, modification en
 * place, re-POST /ParaNew en text/plain, puis relecture pour
 * confirmer l'effet ; forçage = /ForceAction.
 */
object F1atbProvider {

    private const val LABEL = "routeur F1ATB"
    private const val CONFIG_REFRESH_MS = 30_000L

    /** Dernière config lue par routeur (relecture ~30 s). */
    private val configCache =
        mutableMapOf<String, Pair<Long, F1atbConfigData>>()
    private val systemCache =
        mutableMapOf<String, Pair<Long, F1atbSystem>>()

    private suspend fun get(config: F1atbConfig, path: String): String =
        LocalHttpClient.get(
            host = config.host,
            port = config.port,
            path = path,
            deviceLabel = LABEL,
        )

    /** Lecture complète ; hors ligne = état normal, pas une erreur. */
    suspend fun fetch(
        config: F1atbConfig,
        baseline: F1atbDayBaseline?,
        forceConfig: Boolean = false,
    ): Pair<F1atbData, F1atbDayBaseline?> {
        val now = System.currentTimeMillis()
        val measuresBody = try {
            get(config, "/ajax_data")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return F1atbData(
                sourceId = config.sourceId,
                label = config.label,
                connected = false,
                fetchedAtMs = now,
                error = (e as? ProviderException)?.message
                    ?: e.message
                    ?: "Routeur injoignable sur le réseau local.",
            ) to baseline
        }
        val measures = parseF1atbMeasures(measuresBody)
            ?: return F1atbData(
                sourceId = config.sourceId,
                label = config.label,
                connected = false,
                fetchedAtMs = now,
                error = "Réponse illisible : est-ce bien un " +
                    "routeur F1ATB à cette adresse ?",
            ) to baseline

        // Actions : échec distingué de « aucune action active ».
        var actionsError = false
        val liveActions = try {
            parseF1atbActions(get(config, "/ajax_etatActions"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            actionsError = true
            emptyList()
        }

        // Configuration : relue toutes les ~30 s, et à chaque
        // cycle tant qu'elle n'a jamais été lue (anti-affichage
        // « Inactif / 0 % » non fondé, comme la référence).
        val cachedConfig = configCache[config.sourceId]
        val configData = if (forceConfig || cachedConfig == null ||
            now - cachedConfig.first >= CONFIG_REFRESH_MS
        ) {
            try {
                parseF1atbConfig(get(config, "/ParaFixe"))
                    ?.also {
                        configCache[config.sourceId] = now to it
                    }
                    ?: cachedConfig?.second
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                cachedConfig?.second
            }
        } else {
            cachedConfig.second
        }

        val cachedSystem = systemCache[config.sourceId]
        val system = if (cachedSystem == null ||
            now - cachedSystem.first >= CONFIG_REFRESH_MS
        ) {
            try {
                parseF1atbSystem(get(config, "/ajax_dataESP32"))
                    .also { systemCache[config.sourceId] = now to it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                cachedSystem?.second
            }
        } else {
            cachedSystem.second
        }

        val actions = liveActions.map { action ->
            val settings = configData?.actionSettings
                ?.get(action.index)
            action.copy(
                waveform = settings?.first,
                forceOpeningPercent = settings?.second,
                autoMaxPercent = settings?.third,
            )
        }

        // Températures : canaux configurés dans /ParaFixe ; sans
        // config lue, aucun canal créé (anti-clignotement).
        val temperatures = configData?.temperatureChannels
            ?.entries?.sortedBy { it.key }?.map { (channel, name) ->
                F1atbTemperature(
                    channel = channel,
                    name = name,
                    celsius = measures.temperatures
                        .getOrNull(channel),
                )
            } ?: emptyList()

        val todayIso = LocalDate.now(ZoneId.systemDefault())
            .toString()
        val (todayKwh, newBaseline) = f1atbTodayEnergy(
            totalWh = measures.routedTotalWh,
            baseline = baseline,
            todayIso = todayIso,
            nowMs = now,
        )
        // Jour partiel si la base a été prise après minuit.
        val sinceMs = newBaseline?.sinceMs?.takeIf {
            val startOfDay = LocalDate.now(ZoneId.systemDefault())
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant().toEpochMilli()
            it > startOfDay + 60_000L
        }

        return F1atbData(
            sourceId = config.sourceId,
            label = config.label,
            connected = true,
            routedPowerW = measures.routedPowerW,
            gridImportW = measures.gridImportW,
            gridExportW = measures.gridExportW,
            routedTotalKwh = measures.routedTotalWh?.div(1000.0),
            routedTodayKwh = todayKwh,
            routedTodaySinceMs = sinceMs,
            actions = actions,
            actionsError = actionsError,
            temperatures = temperatures,
            configKnown = configData != null,
            routerName = configData?.routerName,
            firmwareVersion = configData?.firmwareVersion,
            uptimeHours = system?.uptimeHours,
            rssiDbm = system?.rssiDbm,
            fetchedAtMs = now,
        ) to newBaseline
    }

    /**
     * Écriture persistante d'un champ d'action : relit /ParaFixe
     * complet, modifie en place, re-POSTe /ParaNew en text/plain,
     * puis relit la config pour confirmer l'effet.
     */
    suspend fun writeActionField(
        config: F1atbConfig,
        actionIndex: Int,
        field: String,
        value: Int,
    ) {
        val current = parseF1atbConfig(get(config, "/ParaFixe"))
            ?: throw ProviderException.Service(
                "Configuration du routeur illisible : écriture " +
                    "annulée, rien n'a été envoyé.",
            )
        val body = f1atbConfigWithActionField(
            current.root, actionIndex, field, value,
        )
        LocalHttpClient.postText(
            host = config.host,
            port = config.port,
            path = "/ParaNew",
            body = body,
            deviceLabel = LABEL,
        )
        // Relecture de confirmation : l'ESP32 peut ignorer un
        // corps mal formé en répondant OK, on vérifie l'effet.
        val after = parseF1atbConfig(get(config, "/ParaFixe"))
        if (after != null) {
            configCache[config.sourceId] =
                System.currentTimeMillis() to after
            val settings = after.actionSettings[actionIndex]
            val applied = when (field) {
                "Actif" -> settings?.first
                "ForceOuvre" -> settings?.second
                "Vmax" -> settings?.third
                else -> value
            }
            if (applied != null && applied != value) {
                throw ProviderException.Service(
                    "Le routeur n'a pas appliqué le réglage " +
                        "(relu : $applied, demandé : $value). " +
                        "Vérifiez dans son interface web.",
                )
            }
        }
    }

    /** Forçage : minutes >0 marche, <0 arrêt, 0 retour Auto. */
    suspend fun forceAction(
        config: F1atbConfig,
        actionIndex: Int,
        minutesSigned: Int,
    ) {
        get(
            config,
            "/ForceAction?NumAction=$actionIndex" +
                "&Force=$minutesSigned",
        )
    }

    /**
     * Marche forcée à une puissance donnée : ouverture calculée
     * depuis le max calibré, écrite en ForceOuvre, puis forçage.
     * 0 W = retour Auto seul, ForceOuvre inchangé.
     */
    suspend fun forceWatts(
        config: F1atbConfig,
        actionIndex: Int,
        watts: Int,
        maxW: Int,
        minutes: Int,
    ) {
        if (watts <= 0) {
            forceAction(config, actionIndex, 0)
            return
        }
        val opening = f1atbOpeningForWatts(watts, maxW)
        writeActionField(config, actionIndex, "ForceOuvre", opening)
        forceAction(config, actionIndex, minutes)
    }

    /**
     * Calibration auto de la puissance max (~15 s, comme la
     * référence) : ouverture 100 %, forçage court de 2 minutes
     * par sécurité, 5 échantillons de puissance routée, moyenne.
     * Retour Auto dans tous les cas, ForceOuvre d'origine
     * restauré ensuite. Retourne le max mesuré ou null si aucun
     * échantillon (thermostat coupé, chauffe-eau déjà chaud).
     */
    suspend fun calibrateMaxW(
        config: F1atbConfig,
        action: F1atbAction,
        baseline: F1atbDayBaseline?,
    ): Int? {
        val previousOpening = action.forceOpeningPercent
        try {
            writeActionField(config, action.index, "ForceOuvre", 100)
            forceAction(config, action.index, 2)
            delay(5_000)
            val samples = mutableListOf<Double>()
            repeat(5) {
                val (data, _) = fetch(config, baseline)
                data.routedPowerW?.takeIf { it > 0 }
                    ?.let { samples += it }
                delay(2_000)
            }
            if (samples.isEmpty()) return null
            return (samples.average()).toInt()
        } finally {
            runCatching { forceAction(config, action.index, 0) }
            if (previousOpening != null) {
                runCatching {
                    writeActionField(
                        config, action.index,
                        "ForceOuvre", previousOpening,
                    )
                }
            }
        }
    }
}
