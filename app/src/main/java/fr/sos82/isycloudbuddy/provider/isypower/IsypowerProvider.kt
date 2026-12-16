package fr.sos82.isycloudbuddy.provider.isypower

import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.LiveActivation
import fr.sos82.isycloudbuddy.provider.LiveModeProvider
import fr.sos82.isycloudbuddy.provider.ProviderCapability
import fr.sos82.isycloudbuddy.provider.ProviderInfo

/**
 * Premier connecteur : cloud Isypower / Materfrance, derrière
 * [EnergyProvider]. Le client HTTP, le parseur et le dépôt vivent dans ce
 * package ; le reste de l'application ne voit que le modèle normalisé.
 *
 * Couplage restant assumé : les écrans de contrôle (batterie, borne,
 * compteur) utilisent encore [client] directement, car ces commandes
 * sont spécifiques à Isypower et pas encore normalisées.
 */
class IsypowerProvider(username: String, password: String) : LiveModeProvider {

    val client = IzyClient(username, password)
    private val repository = IzyRepository(client)

    override val info: ProviderInfo = INFO

    override suspend fun connect() {
        client.login()
    }

    override suspend fun fetchSnapshot(): Snapshot = repository.fetchSnapshot()

    override suspend fun enableLiveMode(station: Station): LiveActivation =
        repository.enableLiveMode(station)

    /** Historique cloud lu d'une période passée (v0.3.12). */
    suspend fun fetchCloudPeriod(
        stationId: Long,
        period: fr.sos82.isycloudbuddy.domain.Period,
        anchor: java.time.LocalDate,
    ) = repository.fetchCloudPeriod(stationId, period, anchor)

    /** Courbe du jour passé lue dans le cloud (v0.3.12). */
    suspend fun fetchCloudDayCurve(
        stationId: Long,
        date: java.time.LocalDate,
    ) = repository.fetchCloudDayCurve(stationId, date)

    /** Stats par appareil à une date (v0.3.12). */
    suspend fun fetchDeviceDayStats(
        stationId: Long,
        date: java.time.LocalDate,
    ) = repository.fetchDeviceDayStats(stationId, date)

    override suspend fun fetchLiveSnapshot(
        current: Snapshot,
        stationId: Long,
    ): Snapshot = repository.fetchLiveSnapshot(current, stationId)

    companion object {
        const val ID = "isypower"
        val INFO = ProviderInfo(
            id = ID,
            displayName = "Isypower Cloud",
            capabilities = setOf(
                ProviderCapability.PV,
                ProviderCapability.BATTERY,
                ProviderCapability.EV_CHARGER,
                ProviderCapability.GRID_METER,
                ProviderCapability.HOME_CONSUMPTION,
                ProviderCapability.PERIOD_ENERGIES,
                ProviderCapability.DEVICE_LIST,
                ProviderCapability.BATTERY_CONTROL,
                ProviderCapability.EV_CONTROL,
                ProviderCapability.METER_CONTROL,
                ProviderCapability.LIVE_MODE,
            ),
            requiresAccount = true,
        )
    }
}
