package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable

/**
 * Compteurs réseau supplémentaires (v0.3.6) : Shelly Smart Meter
 * (local RPC Gen2/Gen3 ou Gen1, cloud Shelly) et logger Solarman
 * MaterFrance MR1-D5-W (API locale HTTP JSON port 8080, d'après
 * l'intégration de Khirale, MIT — ce n'est ni du Solarman V5 ni du
 * Modbus). Lecture seule dans les deux cas.
 *
 * Convention unique dans l'app : puissance réseau signée,
 * positif = import (soutirage), négatif = export (injection).
 * Shelly et MR1 rapportent déjà ce signe quand la pince est posée
 * dans le sens documenté ; l'option « inverser le signe » couvre
 * une pince posée à l'envers, sans toucher au câblage.
 *
 * Sélecteur de compteur : l'utilisateur choisit la source qui fait
 * foi pour l'affichage réseau (Hero, équation maison, Bilan
 * import/export, widget, mural, historique). Défaut historique :
 * compteur Isypower. Les autres compteurs restent affichables en
 * comparaison (mode Expert, écart chiffré). Un compteur choisi mais
 * injoignable ne fabrique rien : repli explicite sur Isypower avec
 * mention, jamais de valeur figée présentée comme live.
 */

@Serializable
enum class MeterSourceKind(val label: String, val help: String) {
    SHELLY(
        "Shelly Smart Meter",
        "Compteur Shelly (Pro 3EM, EM Mini, EM…) lu en local sur " +
            "votre réseau (API RPC) ou via le cloud Shelly, au choix.",
    ),
    SOLARMAN_MR1(
        "Solarman MR1-D5-W (MaterFrance)",
        "Logger compteur MaterFrance lu en local via son API HTTP " +
            "(port 8080, à activer dans l'app Solarman/IzyPower : " +
            "Appareil → MR1 → Paramètres → API locale → HTTP). " +
            "Local uniquement, aucun cloud pour ce compteur.",
    ),
}

/**
 * Nom court du compteur qui fait foi, pour la pastille Maison du
 * Hero et l'équation maison (v0.3.7) : « compteur : Isypower »,
 * « compteur : Shelly (Local) », nom renommé localement conservé
 * tel quel, repli explicite si le compteur choisi est injoignable.
 * Le libellé complet reste dans `gridSourceLabel` (Accueil/Bilan).
 */
fun gridMeterDisplayName(gridSourceLabel: String?): String {
    val raw = gridSourceLabel?.trim().orEmpty()
    if (raw.isEmpty()) return "Isypower"
    return raw
        .removePrefix("Compteur ")
        .replace("repli compteur Isypower", "repli Isypower")
        .replace("repli Compteur Isypower", "repli Isypower")
}

/** Compteur qui fait foi pour l'affichage réseau. */
@Serializable
enum class GridMeterChoice(val label: String, val help: String) {
    ISYPOWER(
        "Compteur Isypower",
        "Le compteur de votre installation Isypower fait foi " +
            "(défaut).",
    ),
    SHELLY(
        "Compteur Shelly",
        "Votre Shelly Smart Meter fait foi pour le réseau " +
            "(Hero, équation maison, bilan import/export).",
    ),
    SOLARMAN(
        "Compteur Solarman (MR1)",
        "Votre logger Solarman MR1-D5-W fait foi pour le réseau " +
            "(Hero, équation maison, bilan import/export).",
    ),
}

/**
 * Pince Shelly qui fait foi pour le réseau (v0.3.16). Montage
 * fréquent en monophasé : pince A sur l'arrivée générale, pinces
 * B/C sur des lignes d'appareils en aval — le total A+B+C compte
 * alors ces appareils deux fois. TOTAL = comportement historique
 * (défaut, installations existantes inchangées) ; CLAMP_1/2/3 =
 * cette pince seule fait foi (phase A/B/C en triphasé, canal
 * 1/2/3 en profil monophasé), les autres deviennent des
 * sous-compteurs de lignes, hors bilan.
 */
@Serializable
enum class ShellyGridClamp(val index: Int) {
    TOTAL(-1),
    CLAMP_1(0),
    CLAMP_2(1),
    CLAMP_3(2),
    ;

    /** Libellé selon le profil lu : phases A/B/C ou canaux 1/2/3. */
    fun label(triphase: Boolean): String = when (this) {
        TOTAL -> if (triphase) {
            "Total des 3 phases"
        } else {
            "Total des canaux"
        }
        CLAMP_1 -> if (triphase) "Phase A seule" else "Canal 1 seul"
        CLAMP_2 -> if (triphase) "Phase B seule" else "Canal 2 seul"
        CLAMP_3 -> if (triphase) "Phase C seule" else "Canal 3 seul"
    }
}

/**
 * Configuration non secrète d'un compteur. Les secrets (mot de passe
 * Shelly local, clé d'autorisation Shelly Cloud) vivent chiffrés par
 * source dans le SecureStore, jamais ici.
 */
@Serializable
data class MeterSourceConfig(
    val sourceId: String,
    val kind: MeterSourceKind,
    val label: String,
    val enabled: Boolean = true,
    /** Adresse locale (IP ou nom d'hôte), sans schéma. */
    val host: String? = null,
    /** Port local : 80 Shelly, 8080 MR1. */
    val port: Int = 80,
    /** Voie Shelly Local/Cloud/Automatique ; MR1 = local seul. */
    val transportMode: PvTransportMode = PvTransportMode.AUTO,
    /** Pince posée à l'envers : inverse le signe rapporté. */
    val invertSign: Boolean = false,
    /** Serveur Shelly Cloud (ex. shelly-XX-eu.shelly.cloud), non secret. */
    val cloudServer: String? = null,
    /** Identifiant d'appareil Shelly Cloud (hex), non secret. */
    val cloudDeviceId: String? = null,
    /** Pince réseau Shelly (v0.3.16), défaut total historique. */
    val gridClamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
    /** Noms locaux des lignes mesurées, clé = index de pince
     *  ("0", "1", "2"), ex. "Chauffe-eau". 100 % local. */
    val lineNames: Map<String, String> = emptyMap(),
) {
    val choice: GridMeterChoice
        get() = when (kind) {
            MeterSourceKind.SHELLY -> GridMeterChoice.SHELLY
            MeterSourceKind.SOLARMAN_MR1 -> GridMeterChoice.SOLARMAN
        }
}

@Serializable
data class MeterPhase(
    val name: String,
    val powerW: Double? = null,
    val voltageV: Double? = null,
    val currentA: Double? = null,
    val powerFactor: Double? = null,
    /** Index de pince/canal (0, 1, 2), -1 si sans objet. */
    val clampIndex: Int = -1,
    /** Index cumulés de cette pince seule, lus chez l'appareil. */
    val importTotalKwh: Double? = null,
    val exportTotalKwh: Double? = null,
    /** Énergies du jour de cette pince : lues dans l'historique
     *  interne quand il les expose, sinon delta d'index libellé. */
    val importDayKwh: Double? = null,
    val exportDayKwh: Double? = null,
    val dayFromDevice: Boolean = false,
)

/** Relevé normalisé d'un compteur réseau. [error] non nul = échec. */
@Serializable
data class MeterData(
    val sourceId: String,
    val kind: MeterSourceKind,
    val label: String,
    /** Signé, positif = import, négatif = export (après inversion
     *  éventuelle déclarée par l'utilisateur). */
    val gridPowerW: Double? = null,
    val importTotalKwh: Double? = null,
    val exportTotalKwh: Double? = null,
    /** Énergies du jour : delta d'index depuis minuit, calculé
     *  localement quand l'appareil ne les expose pas. Null tant
     *  qu'aucune base de minuit n'est connue (jamais inventé). */
    val importDayKwh: Double? = null,
    val exportDayKwh: Double? = null,
    /** Jour lu dans l'historique interne de l'appareil (Shelly
     *  EMData/EM1Data GetData depuis minuit) plutôt que calculé
     *  par delta d'index côté app (v0.3.10). */
    val dayFromDevice: Boolean = false,
    /** Jour calculé par delta mais base postérieure à minuit
     *  (premier relevé tardif, reprise après saut/reset) :
     *  valeur partielle, libellée « depuis HH:MM ». */
    val dayPartial: Boolean = false,
    val dayPartialSinceMs: Long = 0L,
    val phases: List<MeterPhase> = emptyList(),
    val voltageV: Double? = null,
    val currentA: Double? = null,
    val frequencyHz: Double? = null,
    val powerFactor: Double? = null,
    val model: String? = null,
    val firmware: String? = null,
    /** Série masquée à l'affichage (4 derniers caractères). */
    val serial: String? = null,
    val fetchedAtMs: Long = 0L,
    val error: String? = null,
    /** « Local », « Cloud » ou « Cloud (repli, local injoignable) ». */
    val transportUsed: String? = null,
    /** Pince réseau choisie pour ce relevé (v0.3.16). */
    val gridClamp: ShellyGridClamp = ShellyGridClamp.TOTAL,
    /** Faux si la voie lue n'exposait pas la pince choisie et que
     *  le total a été repris tel quel : dit honnêtement à l'écran,
     *  jamais présenté comme la pince seule. */
    val gridClampApplied: Boolean = true,
    /** Profil triphasé lu (phases A/B/C) plutôt que canaux. */
    val triphase: Boolean = false,
    /** Sous-compteurs de lignes : pinces autres que la pince
     *  réseau quand celle-ci est seule. Hors bilan, déjà comptées
     *  dans l'arrivée ; vide sinon (aucune mention). */
    val lineMeters: List<MeterPhase> = emptyList(),
    /** Diagnostic ciblé Expert (v0.3.17) : profil lu, champ
     *  choisi pour l'index export et pour le jour, clés
     *  d'historique présentes, couverture. Aucun numéro de
     *  série, aucune adresse. */
    val diagnostic: String? = null,
)

/** Cadences de relecture des compteurs au premier plan. */
object MeterCadence {
    /** Shelly local ~8 s ; MR1 ~5 s (le package de référence lit
     *  toutes les 3 s, serveur mono-connexion fragile : 5 s reste
     *  prudent depuis Android, requêtes strictement sérialisées). */
    fun intervalMs(config: MeterSourceConfig): Long = when (config.kind) {
        MeterSourceKind.SHELLY -> 8_000L
        MeterSourceKind.SOLARMAN_MR1 -> 5_000L
    }

    fun isLocal(config: MeterSourceConfig): Boolean =
        config.kind == MeterSourceKind.SOLARMAN_MR1 ||
            config.transportMode != PvTransportMode.CLOUD

    fun nextDelayMs(config: MeterSourceConfig, failures: Int): Long {
        val base = intervalMs(config)
        if (failures <= 0) return base
        val factor = 1L shl minOf(failures, 4)
        return minOf(base * factor, 120_000L)
    }

    /** « Figé » au-delà de deux fois la cadence attendue. */
    fun staleAfterMs(config: MeterSourceConfig): Long =
        intervalMs(config) * 2
}

/**
 * Delta d'index journalier robuste (v0.3.10, bug « import du jour
 * 249 kWh » du 2026-12-12). Cause prouvée dans l'ancien code : un
 * index absent au premier relevé du jour était remplacé par 0.0
 * (`?: 0.0`), ce qui empoisonnait la base persistée à 0 ; au relevé
 * suivant, le delta valait l'index cumulé entier (249 kWh), affiché
 * comme énergie du jour. L'export, lui, avait sa vraie base, d'où
 * un export correct à côté d'un import absurde.
 *
 * Règles désormais, par sens (import/export indépendants) :
 * - un index absent ne crée ni ne modifie jamais la base de son
 *   sens (jamais de 0 fabriqué) ;
 * - première base du jour = index courant, jour partiel libellé
 *   « depuis HH:MM » si elle n'est pas de minuit ;
 * - reset (index qui recule) ou saut physiquement impossible entre
 *   deux relevés : re-base propre, l'énergie déjà comptée du jour
 *   est conservée (accumulée), valeur marquée partielle ;
 * - base héritée des versions ≤ 0.3.9 à exactement 0 avec un index
 *   déjà élevé : base empoisonnée, re-base partielle (réparation
 *   automatique à la mise à jour, sans ressaisie).
 * La base est par source et par jour, indépendante du rôle
 * (compteur qui fait foi ou contrôle) et de la voie Local/Cloud :
 * basculer le sélecteur ne touche aucune base.
 */
@Serializable
data class MeterDayBaseline(
    val dateIso: String,
    val importIndexKwh: Double? = null,
    val exportIndexKwh: Double? = null,
    /** Instant de création de la base (0 = héritée ≤ 0.3.9). */
    val baselineAtMs: Long = 0L,
    val partial: Boolean = false,
    val partialSinceMs: Long = 0L,
    /** Énergie du jour déjà comptée avant une re-base (reset/saut). */
    val accumulatedImportKwh: Double = 0.0,
    val accumulatedExportKwh: Double = 0.0,
    val lastImportIndexKwh: Double? = null,
    val lastExportIndexKwh: Double? = null,
    val lastAtMs: Long = 0L,
)

data class MeterDayResult(
    val baseline: MeterDayBaseline?,
    val importDayKwh: Double?,
    val exportDayKwh: Double?,
    val partial: Boolean,
    val partialSinceMs: Long,
)

/** Puissance réseau moyenne maximale plausible entre deux relevés
 *  rapprochés (garde-fou anti-saut d'index), en kW. */
const val METER_MAX_PLAUSIBLE_KW = 40.0

private data class SideResult(
    val baselineIndex: Double?,
    val accumulated: Double,
    val dayKwh: Double?,
    val rebased: Boolean,
)

private fun meterSideDelta(
    baselineIndex: Double?,
    accumulated: Double,
    lastIndex: Double?,
    current: Double?,
    elapsedSinceLastMs: Long,
    legacyZeroBaseline: Boolean,
): SideResult {
    if (current == null) {
        // Index absent : base intacte, jour inconnu pour ce sens.
        return SideResult(baselineIndex, accumulated, null, false)
    }
    if (baselineIndex == null) {
        return SideResult(current, accumulated, accumulated, true)
    }
    val countedBefore = accumulated +
        ((lastIndex ?: baselineIndex) - baselineIndex)
            .coerceAtLeast(0.0)
    val reset = current < baselineIndex - 0.001 ||
        (lastIndex != null && current < lastIndex - 0.001)
    val jump = lastIndex != null && elapsedSinceLastMs > 0 &&
        current - lastIndex >
        METER_MAX_PLAUSIBLE_KW * elapsedSinceLastMs / 3_600_000.0 + 0.5
    val poisonedZero = legacyZeroBaseline &&
        baselineIndex == 0.0 && current > 20.0
    if (reset || jump || poisonedZero) {
        // Re-base : on conserve ce qui était compté avant le
        // dernier relevé sain, jamais l'index brut en jour.
        val kept = if (poisonedZero) accumulated else countedBefore
        return SideResult(current, kept, kept, true)
    }
    return SideResult(
        baselineIndex, accumulated,
        accumulated + (current - baselineIndex).coerceAtLeast(0.0),
        false,
    )
}

fun meterDayDelta(
    baseline: MeterDayBaseline?,
    todayIso: String,
    importIndexKwh: Double?,
    exportIndexKwh: Double?,
    nowMs: Long = 0L,
    dayStartMs: Long = 0L,
): MeterDayResult {
    if (importIndexKwh == null && exportIndexKwh == null) {
        return MeterDayResult(
            baseline, null, null,
            baseline?.partial ?: false,
            baseline?.partialSinceMs ?: 0L,
        )
    }
    val sameDay = baseline != null && baseline.dateIso == todayIso
    val base = if (sameDay) {
        baseline
    } else {
        MeterDayBaseline(dateIso = todayIso, baselineAtMs = nowMs)
    }
    val legacy = sameDay && base.baselineAtMs == 0L
    val elapsedLast = if (base.lastAtMs > 0 && nowMs > base.lastAtMs) {
        nowMs - base.lastAtMs
    } else {
        0L
    }
    val imp = meterSideDelta(
        base.importIndexKwh, base.accumulatedImportKwh,
        base.lastImportIndexKwh, importIndexKwh, elapsedLast, legacy,
    )
    val exp = meterSideDelta(
        base.exportIndexKwh, base.accumulatedExportKwh,
        base.lastExportIndexKwh, exportIndexKwh, elapsedLast, legacy,
    )
    val lateBase = dayStartMs > 0 && nowMs - dayStartMs > 15 * 60_000L
    val rebased = imp.rebased || exp.rebased
    val partial = base.partial || rebased && (lateBase || sameDay)
    val partialSince = when {
        rebased && partial -> nowMs
        base.partialSinceMs > 0 -> base.partialSinceMs
        partial -> nowMs
        else -> 0L
    }
    val updated = base.copy(
        importIndexKwh = imp.baselineIndex,
        exportIndexKwh = exp.baselineIndex,
        baselineAtMs = if (base.baselineAtMs > 0) {
            base.baselineAtMs
        } else {
            nowMs
        },
        partial = partial,
        partialSinceMs = partialSince,
        accumulatedImportKwh = imp.accumulated,
        accumulatedExportKwh = exp.accumulated,
        lastImportIndexKwh = importIndexKwh ?: base.lastImportIndexKwh,
        lastExportIndexKwh = exportIndexKwh ?: base.lastExportIndexKwh,
        lastAtMs = if (nowMs > 0) nowMs else base.lastAtMs,
    )
    return MeterDayResult(
        updated, imp.dayKwh, exp.dayKwh, partial, partialSince,
    )
}

/**
 * Applique le sélecteur de compteur à un instantané déjà fusionné PV.
 * Idempotent : les valeurs cloud brutes sont conservées à côté.
 *
 * - Choix Isypower ou compteur choisi injoignable/absent : réseau
 *   Isypower inchangé, libellé explicite (repli signalé).
 * - Compteur choisi lisible : sa puissance fait foi partout, la
 *   maison est recalculée depuis le bilan AC complet (le cloud a
 *   calculé sa consommation avec SON compteur), import/export du
 *   jour et total du Bilan viennent du compteur quand il les donne.
 */
fun applyGridMeter(
    base: Snapshot,
    choice: GridMeterChoice,
    configs: List<MeterSourceConfig>,
    data: List<MeterData>,
    standalone: Boolean = false,
): Snapshot {
    val chosen = if (choice == GridMeterChoice.ISYPOWER) {
        null
    } else {
        configs.filter { it.enabled && it.choice == choice }
            .firstNotNullOfOrNull { config ->
                data.firstOrNull {
                    it.sourceId == config.sourceId && it.error == null &&
                        it.gridPowerW != null
                }?.let { config to it }
            }
    }
    val stations = base.stations.map { station ->
        val live = station.live
        val isypowerGrid = live.gridPowerIsypowerW ?: live.gridPowerW
        if (chosen == null) {
            val label = when {
                standalone && configs.none { it.enabled } ->
                    "Aucun compteur réseau"
                standalone ->
                    "${choice.label} injoignable — aucun repli " +
                        "(sans compte Isypower)"
                choice == GridMeterChoice.ISYPOWER ->
                    "Compteur Isypower"
                else -> "${choice.label} injoignable — repli " +
                    "compteur Isypower"
            }
            station.copy(
                live = live.copy(
                    gridPowerW = if (standalone) null else isypowerGrid,
                    gridPowerIsypowerW = if (standalone) {
                        null
                    } else {
                        isypowerGrid
                    },
                    gridSourceLabel = label,
                ),
            )
        } else {
            val (config, meter) = chosen
            var finalLive = live.copy(
                gridPowerW = meter.gridPowerW,
                gridPowerIsypowerW = if (standalone) null else isypowerGrid,
                gridSourceLabel = config.label + " (" +
                    (meter.transportUsed ?: "Local") + ")",
            )
            // Maison recalculée avec le compteur qui fait foi : la
            // consommation cloud reposait sur le compteur Isypower.
            val balance = EnergyMath.balanceConsumptionW(finalLive)
            if (balance != null) {
                finalLive = finalLive.copy(
                    consumptionW = maxOf(0.0, balance),
                    consumptionCloudW = if (standalone) {
                        null
                    } else {
                        live.consumptionCloudW ?: live.consumptionW
                    },
                    consumptionFromBalance = true,
                    houseBalanceNegativeW =
                        if (balance < 0.0) balance else null,
                )
            }
            val energies = station.energies.toMutableMap()
            val day = station.energy(Period.DAY)
            if (meter.importDayKwh != null || meter.exportDayKwh != null) {
                energies[Period.DAY.name] = day.copy(
                    gridImportKwh = meter.importDayKwh
                        ?: day.gridImportKwh,
                    gridExportKwh = meter.exportDayKwh
                        ?: day.gridExportKwh,
                    gridImportCloudKwh = day.gridImportCloudKwh
                        ?: day.gridImportKwh,
                    gridExportCloudKwh = day.gridExportCloudKwh
                        ?: day.gridExportKwh,
                    gridSourceLabel = config.label,
                    gridDayPartial = meter.dayPartial &&
                        !meter.dayFromDevice,
                    gridDayPartialSinceMs = meter.dayPartialSinceMs,
                    gridDayFromDevice = meter.dayFromDevice,
                )
            }
            val total = station.energy(Period.TOTAL)
            if (meter.importTotalKwh != null ||
                meter.exportTotalKwh != null
            ) {
                energies[Period.TOTAL.name] = total.copy(
                    gridImportKwh = meter.importTotalKwh
                        ?: total.gridImportKwh,
                    gridExportKwh = meter.exportTotalKwh
                        ?: total.gridExportKwh,
                    gridImportCloudKwh = total.gridImportCloudKwh
                        ?: total.gridImportKwh,
                    gridExportCloudKwh = total.gridExportCloudKwh
                        ?: total.gridExportKwh,
                    gridSourceLabel = config.label,
                )
            }
            station.copy(live = finalLive, energies = energies)
        }
    }
    return base.copy(stations = stations, meterConnectors = data)
}

/** Fusion des relevés compteur : en échec, dernières valeurs
 *  conservées avec leur horodatage d'origine et l'erreur visible
 *  (figé signalé par l'âge, jamais présenté comme live). */
fun mergeMeterData(
    previous: List<MeterData>,
    results: List<MeterData>,
): List<MeterData> {
    val merged = previous.associateBy { it.sourceId }.toMutableMap()
    for (result in results) {
        val old = merged[result.sourceId]
        merged[result.sourceId] = if (
            result.error != null && old != null && old.gridPowerW != null
        ) {
            old.copy(error = result.error)
        } else {
            result
        }
    }
    return merged.values.toList()
}
