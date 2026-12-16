package fr.sos82.isycloudbuddy.provider

import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station

/**
 * Architecture multi-cloud (préparée dès la v0.2.0, voir ARCHITECTURE.md).
 *
 * Un [EnergyProvider] est un connecteur vers un cloud ou un équipement
 * local (Isypower aujourd'hui ; Shelly, Hoymiles, Deye envisagés). Il
 * traduit les réponses de son service vers le modèle de domaine normalisé
 * ([Snapshot], [LivePower], [PeriodEnergy]) : l'interface et les calculs
 * ne connaissent que ce modèle, jamais le format d'un fournisseur.
 *
 * CONVENTIONS DE SIGNE du modèle normalisé (obligatoires pour tout
 * connecteur, quel que soit le signe natif du service) :
 * - réseau `gridPowerW` : positif = import, négatif = export ;
 * - batterie `batteryPowerW` : côté AC, positif = charge AC,
 *   négatif = décharge AC ; la charge DC par panneaux couplés batterie
 *   est dans `batteryPvPowerW`, hors bilan AC ;
 * - PV, consommation maison, borne : puissances ≥ 0 en watts ;
 * - borne `evPowerW` : flux ADDITIF, hors consommation maison.
 * Bilan AC : maison = PV toit (`pvPowerW`) + réseau − batterie AC − borne.
 * Production totale = toit + sol (`batteryPvPowerW`).
 */

/** Capacités qu'un connecteur peut déclarer. L'UI n'affiche que ce qui existe. */
enum class ProviderCapability(val label: String) {
    PV("Production PV"),
    BATTERY("Batterie"),
    EV_CHARGER("Borne de recharge"),
    GRID_METER("Compteur réseau"),
    HOME_CONSUMPTION("Consommation maison"),
    PERIOD_ENERGIES("Énergies par période"),
    DEVICE_LIST("Liste d'appareils"),
    BATTERY_CONTROL("Contrôles batterie"),
    EV_CONTROL("Contrôles borne"),
    METER_CONTROL("Contrôles compteur"),
    LIVE_MODE("Mode live 2 minutes"),
}

/** Identité d'un connecteur. [id] est stable : il sert de clé de stockage. */
data class ProviderInfo(
    val id: String,
    val displayName: String,
    val capabilities: Set<ProviderCapability>,
    /** Vrai si le connecteur exige un compte (identifiants saisis dans l'app). */
    val requiresAccount: Boolean = true,
)

/** Erreurs typées remontées par les connecteurs, affichables telles quelles. */
sealed class ProviderException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    /** Identifiants refusés ou session expirée sans renouvellement possible. */
    class Authentication(message: String, cause: Throwable? = null) :
        ProviderException(message, cause)

    /** Service injoignable (réseau, DNS, délai dépassé). */
    class Unreachable(message: String, cause: Throwable? = null) :
        ProviderException(message, cause)

    /** Le service a répondu, mais avec une erreur ou un format inattendu. */
    open class Service(message: String, cause: Throwable? = null) :
        ProviderException(message, cause)
}

/**
 * Connecteur d'énergie. Le cycle de vie : création avec les identifiants
 * de la source, [connect] (session), puis [fetchSnapshot] à chaque
 * rafraîchissement. Les contrôles spécifiques (batterie, borne…) restent
 * exposés par l'implémentation concrète tant qu'ils ne sont pas
 * normalisés : voir ARCHITECTURE.md, section « ce qui reste couplé ».
 */
interface EnergyProvider {
    val info: ProviderInfo

    /** Ouvre la session (connexion au compte). Lève [ProviderException] si échec. */
    suspend fun connect()

    /** Instantané normalisé complet (centrales, appareils, énergies). */
    suspend fun fetchSnapshot(): Snapshot
}

/** Résultat d'une activation live : périmètre effectivement activé. */
data class LiveActivation(
    /** La centrale elle-même est en mode rapide. */
    val stationEnabled: Boolean,
    /** Appareils (batteries, compteur, borne) activés avec succès. */
    val devicesEnabled: Int,
    /** Appareils dont l'activation a échoué (live partiel, signalé à l'UI). */
    val devicesFailed: Int,
)

/**
 * Mode live optionnel d'un connecteur (capacité
 * [ProviderCapability.LIVE_MODE]) : commande « refresh » de l'application
 * officielle Isypower. Une activation fait remonter les données en quasi
 * temps réel pendant 2 minutes ; l'appelant poll ensuite les endpoints
 * légers toutes les ~6 s via [fetchLiveSnapshot], sans re-télécharger
 * rapports ni listes. Aucun renouvellement automatique : passé les
 * 2 minutes, retour au rythme normal pour ne pas surcharger le cloud.
 */
interface LiveModeProvider : EnergyProvider {
    /**
     * Active le mode rapide pour la centrale et ses appareils concernés
     * (batteries, compteur, borne). Lève [ProviderException] si la
     * centrale refuse ; un échec par appareil donne un live partiel
     * compté dans [LiveActivation.devicesFailed].
     */
    suspend fun enableLiveMode(station: Station): LiveActivation

    /**
     * Relecture légère pendant le live : puissances instantanées et
     * détails d'appareils nécessaires, fusionnés dans [current] (les
     * énergies de période et le reste sont conservés tels quels).
     */
    suspend fun fetchLiveSnapshot(current: Snapshot, stationId: Long): Snapshot
}

/** Rôles de mesure qu'une source peut fournir dans une installation fusionnée. */
enum class MeasureRole(val label: String) {
    PV("Production PV"),
    GRID("Réseau"),
    HOME("Maison"),
    BATTERY("Batterie"),
    EV_CHARGER("Borne de recharge"),
}

/**
 * Une source = un connecteur + un compte + les rôles qu'elle mesure,
 * avec une priorité par rôle (plus petit = prioritaire). Exemple futur :
 * PV chez Hoymiles (priorité 1), réseau/maison chez Shelly, batterie
 * chez Isypower : chaque rôle n'est compté qu'une fois, depuis la source
 * prioritaire qui le fournit.
 */
data class EnergySource(
    val sourceId: String,
    val providerId: String,
    val label: String,
    /** Rôle → priorité (1 = fait foi). Un rôle absent n'est pas mesuré ici. */
    val rolePriorities: Map<MeasureRole, Int>,
)

/** Instantané d'une source, réduit aux mesures fusionnables. */
data class SourceSnapshot(
    val source: EnergySource,
    val live: LivePower,
    val energies: Map<Period, PeriodEnergy> = emptyMap(),
    val fetchedAtMs: Long = 0L,
)

/** Résultat de fusion : mesures retenues + provenance de chaque rôle. */
data class MergedSnapshot(
    val live: LivePower,
    val energies: Map<Period, PeriodEnergy>,
    /** Rôle → sourceId qui a fourni la valeur retenue. */
    val provenance: Map<MeasureRole, String>,
    val fetchedAtMs: Long,
)

/**
 * Fusionne les instantanés de plusieurs sources, rôle par rôle : pour
 * chaque rôle, la source de plus petite priorité qui fournit une valeur
 * non nulle fait foi ; les autres sont ignorées pour ce rôle (pas de
 * double comptage). La provenance est conservée pour l'affichage.
 * Les énergies de période suivent la même règle, champ par champ selon
 * le rôle correspondant.
 */
fun mergeSnapshots(sources: List<SourceSnapshot>): MergedSnapshot {
    fun <T> pick(role: MeasureRole, value: (SourceSnapshot) -> T?): Pair<T?, String?> {
        val candidates = sources
            .filter { role in it.source.rolePriorities }
            .sortedBy { it.source.rolePriorities.getValue(role) }
        for (candidate in candidates) {
            val v = value(candidate)
            if (v != null) return v to candidate.source.sourceId
        }
        return null to null
    }

    val provenance = mutableMapOf<MeasureRole, String>()
    fun <T> tracked(role: MeasureRole, value: (SourceSnapshot) -> T?): T? {
        val (v, sourceId) = pick(role, value)
        if (v != null && sourceId != null) provenance.putIfAbsent(role, sourceId)
        return v
    }

    val groundPick = pick(MeasureRole.PV) { src ->
        src.live.takeIf { it.batteryPvPowerW != null }
    }
    val live = LivePower(
        pvPowerW = tracked(MeasureRole.PV) { it.live.pvPowerW },
        gridPowerW = tracked(MeasureRole.GRID) { it.live.gridPowerW },
        consumptionW = tracked(MeasureRole.HOME) { it.live.consumptionW },
        batteryPowerW = tracked(MeasureRole.BATTERY) { it.live.batteryPowerW },
        batteryPvPowerW = groundPick.first?.batteryPvPowerW,
        batteryPvStationW = groundPick.first?.batteryPvStationW,
        evPowerW = tracked(MeasureRole.EV_CHARGER) { it.live.evPowerW },
        batterySocPercent = pick(MeasureRole.BATTERY) { it.live.batterySocPercent }.first,
        lastUpdate = sources.maxByOrNull { it.fetchedAtMs }?.live?.lastUpdate,
    )

    val energies = Period.entries.associateWith { period ->
        PeriodEnergy(
            productionKwh = pick(MeasureRole.PV) { it.energies[period]?.productionKwh }.first,
            gridImportKwh = pick(MeasureRole.GRID) { it.energies[period]?.gridImportKwh }.first,
            gridExportKwh = pick(MeasureRole.GRID) { it.energies[period]?.gridExportKwh }.first,
            consumptionKwh = pick(MeasureRole.HOME) { it.energies[period]?.consumptionKwh }.first,
            consumptionFromPvKwh = pick(MeasureRole.HOME) {
                it.energies[period]?.consumptionFromPvKwh
            }.first,
            batteryChargeKwh = pick(MeasureRole.BATTERY) {
                it.energies[period]?.batteryChargeKwh
            }.first,
            batteryDischargeKwh = pick(MeasureRole.BATTERY) {
                it.energies[period]?.batteryDischargeKwh
            }.first,
            evKwh = pick(MeasureRole.EV_CHARGER) { it.energies[period]?.evKwh }.first,
        )
    }

    return MergedSnapshot(
        live = live,
        energies = energies,
        provenance = provenance,
        fetchedAtMs = sources.maxOfOrNull { it.fetchedAtMs } ?: 0L,
    )
}
