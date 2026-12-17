package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable

/**
 * Connecteurs micro-onduleurs : Deye via Solarman local (v0.3.2,
 * chemin recommandé, comme Home Assistant) ou Solarman Cloud
 * (v0.3.0), Hoymiles via OpenDTU local. Périmètre volontairement
 * limité à la production PV : ni batterie, ni réseau, ni borne,
 * ni contrôles.
 *
 * Anti-double-comptage : une source PV supplémentaire ne modifie les
 * totaux que si l'utilisateur choisit explicitement son rôle
 * ([PvRoleMode]). Par défaut, elle est en affichage seul : Isypower
 * fait foi pour le Hero, le bilan et le widget.
 */

/** Types de sources PV supplémentaires proposés dans les Réglages. */
@Serializable
enum class PvSourceKind(val label: String, val help: String) {
    SOLARMAN_LOCAL(
        "Deye — Solarman local (recommandé)",
        "Micro-onduleur Deye lu directement sur votre réseau local " +
            "via son logger Solarman (Modbus TCP, port 8899), comme " +
            "dans Home Assistant : adresse IP du logger et profil, " +
            "aucun compte, aucun cloud.",
    ),
    DEYE_SOLARMAN(
        "Deye — Solarman Cloud",
        "Micro-onduleurs Deye lus via le cloud Solarman (compte Solarman " +
            "et identifiants développeur appId/appSecret personnels).",
    ),
    OPENDTU(
        "Hoymiles — OpenDTU (local)",
        "Boîtier OpenDTU DIY (ESP32 + radio) sur votre réseau local, " +
            "pour micro-onduleurs Hoymiles HM/HMS/HMT sans WiFi intégré.",
    ),
    ENPHASE_LOCAL(
        "Enphase — Envoy / IQ Gateway (local)",
        "Micro-onduleurs Enphase IQ lus via la passerelle Envoy / " +
            "IQ Gateway sur votre réseau local, lecture seule. " +
            "Firmware 7+ : login et mot de passe Enlighten (l'app " +
            "obtient le jeton local, renouvelé automatiquement) " +
            "ou jeton collé manuellement. Cloud Enphase non " +
            "implémenté : il exige un compte développeur, des " +
            "clés personnelles et un quota d'environ 1 appel par " +
            "heure (voir le guide).",
    ),
    HOYMILES_WIFI(
        "Hoymiles WiFi officiel — HMS-W / DTU-WLite (local)",
        "Micro-onduleur Hoymiles à WiFi intégré (HMS-W) ou " +
            "DTU-WLite officiel relié en radio à vos " +
            "micro-onduleurs, lu directement sur votre réseau " +
            "local (port 10081), sans login ni cloud, en " +
            "lecture seule. Relecture toutes les ~60 s : le " +
            "DTU impose au moins 32 s entre lectures. " +
            "Attention : ce protocole local est sans " +
            "authentification sur votre réseau domestique, " +
            "écriture comprise côté appareil ; cette " +
            "application ne fait que lire. OpenDTU reste un " +
            "autre matériel, inchangé.",
    ),
}

/**
 * Voie de lecture d'un micro-onduleur Deye (v0.3.5) : même appareil,
 * deux transports. Il n'existe pas d'accès officiel Solarman/Deye
 * par simple login/mot de passe : les API officielles exigent en
 * plus un appId/appSecret personnel (activation sur demande).
 * Embarquer les identifiants extraits de l'app mobile serait
 * fragile et contraire aux conditions : jamais fait ici.
 */
@Serializable
enum class PvTransportMode(val label: String, val help: String) {
    LOCAL(
        "Local",
        "Lecture directe sur votre Wi-Fi maison (rapide). " +
            "Injoignable en 5G ou hors de chez vous.",
    ),
    CLOUD(
        "Cloud",
        "Lecture via le cloud Solarman officiel, partout " +
            "(5G comprise), rythme ~5 min. appId/appSecret " +
            "personnels requis en plus du login.",
    ),
    AUTO(
        "Automatique",
        "Local à la maison, bascule cloud quand le local est " +
            "injoignable (5G), retour au local dès qu'il répond. " +
            "La voie utilisée est affichée avec l'âge des données.",
    ),
}

/**
 * Rôle d'une source PV supplémentaire dans les totaux.
 * Le micro-onduleur alimente le côté AC de la maison : il se rattache
 * donc au champ « toit » du bilan AC (jamais au PV sol DC des Titan).
 */
@Serializable
enum class PvRoleMode(val label: String, val help: String) {
    DISPLAY_ONLY(
        "Affichage seul",
        "Détail visible dans Production/Appareils ; les totaux restent " +
            "ceux d'Isypower. Choix sûr par défaut, aucun double comptage.",
    ),
    REPLACE_ROOF(
        "Remplace le champ de son emplacement",
        "Cette source fait foi pour le champ de son emplacement " +
            "(Hero, bilan, widget) : à choisir si ce sont les mêmes " +
            "panneaux que ceux mesurés par Isypower.",
    ),
    ADD_TO_ROOF(
        "Champ distinct, ajouté à son emplacement",
        "Production additionnée au champ de son emplacement : à " +
            "choisir uniquement pour des panneaux distincts, non " +
            "mesurés par Isypower.",
    ),
    ;

    /** Libellé précisant l'emplacement, ex. « Remplace le champ Sol ». */
    fun labelFor(placementDisplay: String): String = when (this) {
        DISPLAY_ONLY -> label
        REPLACE_ROOF -> "Remplace le champ $placementDisplay"
        ADD_TO_ROOF -> "Ajouté au champ $placementDisplay"
    }
}

/**
 * Configuration non secrète d'une source PV. Les secrets (mot de passe,
 * appSecret, mot de passe OpenDTU, numéro de série du logger Solarman
 * s'il est saisi) vivent chiffrés par source dans le SecureStore,
 * jamais ici. [host] ne concerne que le local (OpenDTU, Solarman).
 */
@Serializable
data class PvSourceConfig(
    val sourceId: String,
    val kind: PvSourceKind,
    val label: String,
    val roleMode: PvRoleMode = PvRoleMode.DISPLAY_ONLY,
    val enabled: Boolean = true,
    /** Adresse locale (IP ou nom d'hôte), sans schéma. */
    val host: String? = null,
    /** Port local : 80 OpenDTU, 8899 Solarman. */
    val port: Int = 80,
    /** Profil de registres Solarman local (deye_micro par défaut). */
    val profile: String? = null,
    /**
     * Puissance nominale déclarée par l'utilisateur (W), utilisée
     * uniquement si le connecteur ne la fournit pas de façon fiable
     * (OpenDTU avant première réponse DevInfo). Jamais inventée.
     */
    val nominalOverrideW: Int? = null,
    /** Emplacement des panneaux (v0.3.4), Toit par défaut historique. */
    val placement: PvPlacement = PvPlacement.ROOF,
    val placementLabel: String? = null,
    /** Voie Deye Local/Cloud/Automatique (v0.3.5) ; null = défaut
     *  historique selon le type (local pour SOLARMAN_LOCAL, cloud
     *  pour DEYE_SOLARMAN). */
    val transportMode: PvTransportMode? = null,
    /** Cadence de relecture Deye local choisie (s, v0.3.16,
     *  réglage Expert) : 10/15/30/60, défaut 30 historique.
     *  Sans effet sur la voie cloud (~5 min). */
    val deyeRefreshSec: Int = 30,
    /** Modèle exact déclaré (étiquette), aide au choix du profil. */
    val declaredModel: String? = null,
) {
    val effectiveTransport: PvTransportMode
        get() = transportMode ?: when (kind) {
            PvSourceKind.DEYE_SOLARMAN -> PvTransportMode.CLOUD
            else -> PvTransportMode.LOCAL
        }
    val isDeye: Boolean
        get() = kind == PvSourceKind.SOLARMAN_LOCAL ||
            kind == PvSourceKind.DEYE_SOLARMAN
    val placementDisplay: String
        get() = placementDisplay(placement, placementLabel)
}

/** Détail d'un panneau / d'une entrée MPPT de micro-onduleur. */
@Serializable
data class PvPanelDetail(
    val name: String,
    val powerW: Double? = null,
    val yieldDayKwh: Double? = null,
    val yieldTotalKwh: Double? = null,
    val voltageV: Double? = null,
    val currentA: Double? = null,
    val temperatureC: Double? = null,
)

/** Détail d'un micro-onduleur, quel que soit le connecteur. */
@Serializable
data class MicroInverterDetail(
    val name: String,
    /** Nom d'origine API, pour réinitialiser le renommage local. */
    val originalName: String? = null,
    /** Numéro de série : affiché masqué (4 derniers caractères). */
    val serial: String? = null,
    val model: String? = null,
    val online: Boolean? = null,
    /** Puissance AC instantanée, en watts. */
    val powerW: Double? = null,
    val yieldDayKwh: Double? = null,
    val yieldTotalKwh: Double? = null,
    val temperatureC: Double? = null,
    val panels: List<PvPanelDetail> = emptyList(),
    /**
     * Puissance nominale de l'onduleur (W) rapportée par l'appareil
     * (OpenDTU : `max_power` de /api/limit/status). Null si inconnue :
     * jamais déduite d'une limite ni d'une somme de Wp panneaux.
     */
    val nominalPowerW: Double? = null,
    /** Limite de production actuelle (W), si bridage connu. */
    val limitAbsoluteW: Double? = null,
    /** Limite actuelle en % de la nominale. */
    val limitRelativePercent: Double? = null,
    /** Somme des Wp panneaux déclarés par entrée DC, si connue. */
    val declaredPanelsWp: Double? = null,
    /** Tension réseau AC lue (V), si l'appareil la remonte. */
    val gridVoltageV: Double? = null,
    /** Courant réseau AC lu (A), si l'appareil le remonte. */
    val gridCurrentA: Double? = null,
    /** Fréquence réseau lue (Hz), si l'appareil la remonte. */
    val gridFrequencyHz: Double? = null,
)

/**
 * Instantané d'une source PV supplémentaire, normalisé.
 * [error] non nul = dernière lecture en échec (valeurs alors absentes
 * ou conservées de la lecture précédente par l'appelant).
 */
@Serializable
data class PvConnectorData(
    val sourceId: String,
    val kind: PvSourceKind,
    val label: String,
    val totalPowerW: Double? = null,
    val yieldDayKwh: Double? = null,
    val yieldTotalKwh: Double? = null,
    val inverters: List<MicroInverterDetail> = emptyList(),
    val fetchedAtMs: Long = 0L,
    val error: String? = null,
    /** Voie ayant fourni ce relevé (v0.3.5) : « Local », « Cloud »
     *  ou « Cloud (repli, local injoignable) ». */
    val transportUsed: String? = null,
    /** Origine de l'énergie du jour et précisions de mesure
     *  (v0.3.19, Enphase) : « lu » vs « calculé par delta ». */
    val dayNote: String? = null,
    /** Consommation maison mesurée par la source (pinces CT
     *  Enphase), affichée à titre d'information, jamais fusionnée
     *  aux totaux Isypower. */
    val consumptionW: Double? = null,
    /** Puissance réseau mesurée par la source (positif = import). */
    val gridPowerW: Double? = null,
)

/**
 * Applique les sources PV supplémentaires à un instantané Isypower,
 * selon le rôle choisi pour chacune, et joint leur détail.
 *
 * Règles (testées) :
 * - DISPLAY_ONLY : aucun total modifié.
 * - REPLACE_ROOF : le PV toit devient celui de la source ; si plusieurs
 *   sources en remplacement, la première de la liste fait foi.
 * - ADD_TO_ROOF : chaque source en addition s'ajoute au PV toit
 *   (après remplacement éventuel).
 * - Énergies : production du jour et totale suivent la même règle
 *   quand la source les fournit ; mois/année restent ceux d'Isypower
 *   (les connecteurs micro-onduleurs ne les exposent pas), ce qui est
 *   signalé dans l'UI.
 * - Une source en erreur ou sans valeur ne modifie rien.
 */
fun applyPvSources(
    base: Snapshot,
    configs: List<PvSourceConfig>,
    data: List<PvConnectorData>,
    standalone: Boolean = false,
): Snapshot {
    val usable = configs.filter { it.enabled }.mapNotNull { config ->
        val d = data.firstOrNull { it.sourceId == config.sourceId }
        if (d == null || d.error != null) null else config to d
    }
    val stations = base.stations.map { station ->
        // 1. Reclassement Isypower selon les emplacements déclarés :
        // DC Titan ventilé par Titan, AC du micro-onduleur Isypower
        // rattaché à son emplacement (Toit par défaut).
        var live = station.live.withResolvedGroundPv(station.devices)
        val vm = station.devices.firstOrNull {
            it.typeCode.equals("vm", true) && it.pvStrings.isNotEmpty()
        } ?: station.devices.firstOrNull {
            it.typeCode.equals("vm", true)
        }
        if (vm != null && vm.placement != PvPlacement.ROOF &&
            live.pvPowerW != null
        ) {
            val ac = live.pvPowerW!!
            live = when (vm.placement) {
                PvPlacement.GROUND -> live.copy(
                    pvPowerW = null,
                    pvGroundAcW = (live.pvGroundAcW ?: 0.0) + ac,
                )
                PvPlacement.OTHER -> live.copy(
                    pvPowerW = null,
                    pvOtherW = (live.pvOtherW ?: 0.0) + ac,
                    pvOtherByLabelW = live.pvOtherByLabelW +
                        (vm.placementDisplay to
                            ((live.pvOtherByLabelW[vm.placementDisplay]
                                ?: 0.0) + ac)),
                )
                PvPlacement.ROOF -> live
            }
        }

        var roofW = live.pvPowerW
        var groundAcW = live.pvGroundAcW
        var groundDcW = live.batteryPvPowerW
        var otherW = live.pvOtherW
        var otherDcW = live.pvOtherDcW
        val otherByLabel = live.pvOtherByLabelW.toMutableMap()
        // Base = production cloud brute, jamais un total déjà
        // fusionné (v0.3.6, idempotence : réappliquer la fusion ne
        // doit pas ré-additionner l'énergie du jour — cause du
        // « 37,7 kWh » du 2026-12-12, le poll live repartait de
        // l'instantané affiché déjà fusionné).
        val dayBaseKwh = station.energy(Period.DAY).productionCloudKwh
            ?: station.energy(Period.DAY).productionKwh
        val totalBaseKwh = station.energy(Period.TOTAL)
            .productionCloudKwh
            ?: station.energy(Period.TOTAL).productionKwh
        var dayKwh = dayBaseKwh
        var totalKwh = totalBaseKwh
        var dayReplaced = false
        val dayDetail = mutableListOf<ProductionDetailRow>()

        // Source externe contributive au PV AC (v0.3.5) : le cloud
        // Isypower ignore cette production, son champ consumption
        // sous-estime alors la maison d'autant ; elle sera recalculée
        // depuis le bilan AC complet ci-dessous.
        var externalContributes = false
        // 2. Remplacement : première source par emplacement fait foi
        // pour son champ (les autres champs ne sont pas touchés).
        val replacedPlacements = mutableSetOf<PvPlacement>()
        usable.filter { it.first.roleMode == PvRoleMode.REPLACE_ROOF }
            .forEach { (config, d) ->
                if (!replacedPlacements.add(config.placement)) return@forEach
                val watts = d.totalPowerW ?: return@forEach
                externalContributes = true
                when (config.placement) {
                    PvPlacement.ROOF -> roofW = watts
                    PvPlacement.GROUND -> {
                        groundAcW = watts
                        groundDcW = null
                    }
                    PvPlacement.OTHER -> {
                        otherW = watts
                        otherDcW = null
                        otherByLabel.clear()
                        otherByLabel[config.placementDisplay] = watts
                    }
                }
                if (d.yieldDayKwh != null) {
                    dayKwh = d.yieldDayKwh
                    dayReplaced = true
                }
                if (d.yieldTotalKwh != null) totalKwh = d.yieldTotalKwh
                dayDetail += ProductionDetailRow(
                    label = config.label,
                    kwh = d.yieldDayKwh,
                    included = d.yieldDayKwh != null,
                    note = "remplace le champ " +
                        config.placementDisplay,
                )
            }
        // 3. Addition au champ de l'emplacement de chaque source.
        usable.filter { it.first.roleMode == PvRoleMode.ADD_TO_ROOF }
            .forEach { (config, d) ->
                val watts = d.totalPowerW
                if (watts != null) {
                    externalContributes = true
                    when (config.placement) {
                        PvPlacement.ROOF ->
                            roofW = (roofW ?: 0.0) + watts
                        PvPlacement.GROUND ->
                            groundAcW = (groundAcW ?: 0.0) + watts
                        PvPlacement.OTHER -> {
                            otherW = (otherW ?: 0.0) + watts
                            val label = config.placementDisplay
                            otherByLabel[label] =
                                (otherByLabel[label] ?: 0.0) + watts
                        }
                    }
                }
                if (d.yieldDayKwh != null) {
                    dayKwh = (dayKwh ?: 0.0) + d.yieldDayKwh
                }
                if (d.yieldTotalKwh != null) {
                    totalKwh = (totalKwh ?: 0.0) + d.yieldTotalKwh
                }
                dayDetail += ProductionDetailRow(
                    label = config.label,
                    kwh = d.yieldDayKwh,
                    included = d.yieldDayKwh != null,
                    note = "ajouté au champ " +
                        config.placementDisplay,
                )
            }
        // Sources en affichage seul : visibles dans le détail,
        // jamais dans la somme.
        usable.filter { it.first.roleMode == PvRoleMode.DISPLAY_ONLY }
            .forEach { (config, d) ->
                dayDetail += ProductionDetailRow(
                    label = config.label,
                    kwh = d.yieldDayKwh,
                    included = false,
                    note = "affichage seul, hors total",
                )
            }
        val detailRows = if (standalone) {
            // Sans compte : pas de ligne Isypower, seules les
            // sources connectées, somme = total affiché.
            dayDetail
        } else {
            listOf(
                ProductionDetailRow(
                    label = "Isypower (toit + panneaux Titan)",
                    kwh = dayBaseKwh,
                    included = !dayReplaced && dayBaseKwh != null,
                    note = if (dayReplaced) {
                        "remplacé par la source ci-dessous ; le cloud " +
                            "ne ventile pas toit et Titan par période"
                    } else {
                        "le cloud ne ventile pas toit et Titan " +
                            "par période"
                    },
                ),
            ) + dayDetail
        }

        val energies = station.energies.toMutableMap()
        energies[Period.DAY.name] = station.energy(Period.DAY)
            .copy(
                productionKwh = dayKwh,
                productionCloudKwh = dayBaseKwh,
                productionDetail = detailRows,
            )
        energies[Period.TOTAL.name] = station.energy(Period.TOTAL)
            .copy(
                productionKwh = totalKwh,
                productionCloudKwh = totalBaseKwh,
            )
        var finalLive = live.copy(
            pvPowerW = roofW,
            pvGroundAcW = groundAcW,
            batteryPvPowerW = groundDcW,
            pvOtherW = otherW,
            pvOtherDcW = otherDcW,
            pvOtherByLabelW = otherByLabel,
        )
        if (externalContributes) {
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
        }
        station.copy(
            live = finalLive,
            energies = energies,
        )
    }
    return base.copy(stations = stations, pvConnectors = data)
}

/** Clé d'alias local d'un micro-onduleur externe (renommage 100 %
 *  local, aucune écriture vers l'appareil ou le cloud). */
fun inverterAliasKey(sourceId: String, inverter: MicroInverterDetail): String =
    "pv:$sourceId:" + (inverter.serial ?: inverter.originalName ?: inverter.name)

/** Applique les noms locaux aux micro-onduleurs externes ; nom vide
 *  ou absent = nom d'origine API restauré. */
fun applyInverterAliases(
    data: List<PvConnectorData>,
    aliases: Map<String, String>,
): List<PvConnectorData> = data.map { connector ->
    connector.copy(
        inverters = connector.inverters.map { inverter ->
            val original = inverter.originalName ?: inverter.name
            inverter.copy(
                originalName = original,
                name = aliases[inverterAliasKey(connector.sourceId, inverter)]
                    ?.takeIf { it.isNotBlank() } ?: original,
            )
        },
    )
}
