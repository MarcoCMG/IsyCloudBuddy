package fr.sos82.isycloudbuddy.provider.demo

import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.LiveActivation
import fr.sos82.isycloudbuddy.provider.LiveModeProvider
import fr.sos82.isycloudbuddy.provider.ProviderCapability
import fr.sos82.isycloudbuddy.provider.ProviderInfo
import kotlin.math.sin

/**
 * Deuxième fournisseur : le mode démo. Il prouve que l'interface et les
 * calculs ne dépendent pas d'Isypower — mêmes écrans, données fictives
 * équilibrées, aucun réseau, aucun compte.
 *
 * Mode live simulé : activation immédiate sans réseau, valeurs qui
 * bougent légèrement à chaque poll (~6 s) en gardant le bilan exact
 * (bilan AC : maison = PV toit + réseau − batterie AC − borne ;
 * le PV sol charge en DC, hors bilan AC).
 */
object DemoProvider : LiveModeProvider {

    override val info: ProviderInfo = ProviderInfo(
        id = "demo",
        displayName = "Mode démo (données fictives)",
        capabilities = setOf(
            ProviderCapability.PV,
            ProviderCapability.BATTERY,
            ProviderCapability.EV_CHARGER,
            ProviderCapability.GRID_METER,
            ProviderCapability.HOME_CONSUMPTION,
            ProviderCapability.PERIOD_ENERGIES,
            ProviderCapability.DEVICE_LIST,
            ProviderCapability.LIVE_MODE,
        ),
        requiresAccount = false,
    )

    override suspend fun connect() {
        // Aucune session : données locales fictives.
    }

    override suspend fun fetchSnapshot(): Snapshot = DemoData.snapshot()

    override suspend fun enableLiveMode(station: Station): LiveActivation =
        LiveActivation(
            stationEnabled = true,
            devicesEnabled = station.devices.count {
                it.isBattery || it.isMeter || it.isEvse
            },
            devicesFailed = 0,
        )

    override suspend fun fetchLiveSnapshot(
        current: Snapshot,
        stationId: Long,
    ): Snapshot {
        val now = System.currentTimeMillis()
        // Variation douce et déterministe (±4 % PV, ±30 W maison…),
        // période ~1 minute : visible d'un poll à l'autre sans sauter.
        val t = now / 1000.0
        val pvFactor = 1.0 + 0.04 * sin(t / 9.0)
        val homeDelta = 30.0 * sin(t / 7.0 + 1.3)
        val stations = current.stations.map { station ->
            if (station.stationId != stationId) return@map station
            val live = station.live
            // Base = valeurs démo de référence (pas de dérive cumulée).
            val base = DemoData.snapshot().stations.firstOrNull()?.live
            val pvRoof = (base?.pvPowerW ?: live.pvPowerW ?: 0.0) * pvFactor
            val pvGround = (base?.batteryPvPowerW ?: live.batteryPvPowerW ?: 0.0) * pvFactor
            val battery = live.batteryPowerW ?: 0.0
            val ev = live.evPowerW ?: 0.0
            val home = ((base?.consumptionW ?: live.consumptionW ?: 0.0) + homeDelta)
                .coerceAtLeast(0.0)
            // Réseau déduit du bilan : l'équilibre reste exact.
            // Bilan AC : le PV sol (DC) n'entre pas dans le réseau.
            val grid = home + battery + ev - pvRoof
            station.copy(
                live = live.copy(
                    pvPowerW = pvRoof,
                    batteryPvPowerW = pvGround,
                    batteryPvStationW = pvGround,
                    consumptionW = home,
                    gridPowerW = grid,
                    batterySocPercent = live.batterySocPercent?.let {
                        (it + 0.05 * sin(t / 15.0)).coerceIn(0.0, 100.0)
                    },
                    lastUpdate = "Mode démo (live simulé)",
                ),
            )
        }
        return current.copy(stations = stations, fetchedAtMs = now)
    }
}
