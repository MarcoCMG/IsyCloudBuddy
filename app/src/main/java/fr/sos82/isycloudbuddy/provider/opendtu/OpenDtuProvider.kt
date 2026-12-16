package fr.sos82.isycloudbuddy.provider.opendtu

import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.EnergyProvider
import fr.sos82.isycloudbuddy.provider.ProviderCapability
import fr.sos82.isycloudbuddy.provider.ProviderInfo
import java.net.URLEncoder

/**
 * Connecteur OpenDTU local (micro-onduleurs Hoymiles HM/HMS/HMT sans
 * WiFi intégré, boîtier DIY ESP32 + radio). Lecture HTTP JSON sur le
 * réseau domestique uniquement, aucun cloud.
 *
 * À ne pas confondre avec le DTU WiFi officiel Hoymiles (HMS-xxxxW,
 * DTU-Pro/WLite) : protocole TCP 10081 propriétaire, connecteur
 * distinct annoncé « à venir » dans l'UI.
 */
class OpenDtuProvider(
    private val sourceId: String,
    private val label: String,
    private val host: String,
    private val port: Int = 80,
    private val username: String? = null,
    private val password: String? = null,
) : EnergyProvider {

    override val info: ProviderInfo = INFO

    override suspend fun connect() {
        // Pas de session : un appel résumé valide adresse et accès.
        LocalHttpClient.get(host, port, SUMMARY_PATH, username, password)
    }

    /** Lecture normalisée complète (résumé + détail par onduleur). */
    suspend fun fetchPvData(): PvConnectorData {
        val summary = LocalHttpClient.get(
            host, port, SUMMARY_PATH, username, password,
        )
        val serials = OpenDtuParser.parseSerials(summary)
        val details = serials.map { serial ->
            LocalHttpClient.get(
                host, port,
                "$SUMMARY_PATH?inv=" +
                    URLEncoder.encode(serial, "UTF-8"),
                username, password,
            )
        }
        // Nominale vraie (max_power) et famille/Wp déclarés : appels
        // optionnels, un échec (lecture seule sans mot de passe pour
        // /api/inverter/list, ancien firmware) ne casse pas la lecture.
        val limitText = runCatching {
            LocalHttpClient.get(host, port, LIMIT_PATH, username, password)
        }.getOrNull()
        val listText = runCatching {
            LocalHttpClient.get(host, port, LIST_PATH, username, password)
        }.getOrNull()
        return OpenDtuParser.parse(
            summaryText = summary,
            detailTexts = details,
            sourceId = sourceId,
            label = label,
            fetchedAtMs = System.currentTimeMillis(),
            limitText = limitText,
            inverterListText = listText,
        )
    }

    override suspend fun fetchSnapshot(): Snapshot {
        val data = fetchPvData()
        return Snapshot(
            stations = listOf(
                Station(
                    stationId = sourceId.hashCode().toLong(),
                    name = label,
                    live = LivePower(pvPowerW = data.totalPowerW),
                    energies = mapOf(
                        Period.DAY.name to PeriodEnergy(
                            productionKwh = data.yieldDayKwh,
                        ),
                        Period.TOTAL.name to PeriodEnergy(
                            productionKwh = data.yieldTotalKwh,
                        ),
                    ),
                ),
            ),
            fetchedAtMs = data.fetchedAtMs,
            pvConnectors = listOf(data),
        )
    }

    companion object {
        const val ID = "opendtu"
        private const val SUMMARY_PATH = "/api/livedata/status"
        private const val LIMIT_PATH = "/api/limit/status"
        private const val LIST_PATH = "/api/inverter/list"
        val INFO = ProviderInfo(
            id = ID,
            displayName = "Hoymiles — OpenDTU (local)",
            capabilities = setOf(
                ProviderCapability.PV,
                ProviderCapability.PERIOD_ENERGIES,
                ProviderCapability.DEVICE_LIST,
            ),
            requiresAccount = false,
        )
    }
}
