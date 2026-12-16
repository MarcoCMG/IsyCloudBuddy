package fr.sos82.isycloudbuddy.domain

/**
 * Mode sans compte Isypower (v0.3.8) : l'application fonctionne avec
 * les seules sources externes/locales déjà connectées — Deye
 * local/cloud, Hoymiles OpenDTU, compteur Shelly ou Solarman MR1,
 * batteries Titan en mode local.
 *
 * On construit un instantané local synthétique (une « centrale »
 * locale) puis on réutilise exactement la même chaîne de fusion
 * que le mode compte : Titan local → sources PV → compteur qui
 * fait foi. Aucune valeur n'est inventée :
 * - sans source PV, la production reste inconnue (« — ») ;
 * - sans compteur réseau, le réseau et la maison restent inconnus ;
 * - sans Titan configurée, il n'y a simplement pas de batterie
 *   (flux batterie nul dans le bilan, pastille masquée) ;
 * - Titan configurée mais injoignable : pas de repli cloud (il n'y
 *   a pas de compte), la maison redevient inconnue plutôt que
 *   fausse.
 * La maison est recalculée depuis le bilan AC complet, comme en
 * v0.3.5 : PV AC + réseau signé − batterie AC − borne (borne
 * absente sans Isypower).
 */

/** Identifiant de la centrale locale synthétique (négatif : jamais
 *  confondu avec un identifiant cloud Isypower). */
const val LOCAL_STATION_ID = -1001L

const val LOCAL_STATION_NAME = "Mon installation"

/** True si l'instantané est celui du mode sans compte. */
fun Snapshot.isStandalone(): Boolean =
    stations.any { it.stationId == LOCAL_STATION_ID }

/**
 * Instantané de base sans compte : les Titan locales configurées
 * deviennent les appareils batterie, tout le reste arrive par les
 * connecteurs PV et compteur dans [buildStandaloneSnapshot].
 */
fun standaloneBaseSnapshot(
    titanConfigs: List<TitanLocalConfig>,
    titanData: List<TitanLocalData>,
    fetchedAtMs: Long,
): Snapshot {
    val devices = titanConfigs.filter { it.enabled }.map { config ->
        val data = titanData.firstOrNull { it.deviceId == config.deviceId }
        val readable = data != null && data.error == null
        Device(
            deviceId = config.deviceId,
            name = config.label,
            typeCode = "battery",
            typeName = "Batterie Titan (mode local)",
            onlineState = if (readable) 1 else 0,
            socAveragePercent = if (readable) data?.socPercent else null,
            temperatureC = if (readable) data?.temperatureC else null,
            pvStrings = if (readable) data?.pvStrings.orEmpty()
            else emptyList(),
            placement = PvPlacement.GROUND,
            battery = BatteryDetail(
                socPercent = if (readable) data?.socPercent else null,
                temperatureC = if (readable) data?.temperatureC else null,
                stateCode = if (readable) data?.stateCode else null,
                batteryPowerW = if (readable) data?.batteryPowerW else null,
            ),
        )
    }
    val live = LivePower(
        // Aucune Titan configurée = pas de batterie dans
        // l'installation déclarée : flux nul, bilan calculable.
        // Titan configurée : applyTitanLocal remplira l'agrégat AC
        // si toutes répondent, sinon inconnu (null) — honnête.
        batteryPowerW = if (devices.isEmpty()) 0.0 else null,
        gridSourceLabel = "Aucun compteur réseau",
    )
    return Snapshot(
        stations = listOf(
            Station(
                stationId = LOCAL_STATION_ID,
                name = LOCAL_STATION_NAME,
                live = live,
                devices = devices,
            ),
        ),
        fetchedAtMs = fetchedAtMs,
    )
}

/**
 * Instantané complet du mode sans compte, fonction pure testée.
 * Les rôles PV pensés pour Isypower (affichage seul / remplace /
 * ajouté) n'ont plus de base cloud à protéger : chaque source PV
 * activée contribue à son emplacement, somme recoupée.
 */
fun buildStandaloneSnapshot(
    pvConfigs: List<PvSourceConfig>,
    pvData: List<PvConnectorData>,
    meterConfigs: List<MeterSourceConfig>,
    meterData: List<MeterData>,
    gridChoice: GridMeterChoice,
    titanConfigs: List<TitanLocalConfig>,
    titanData: List<TitanLocalData>,
    nowMs: Long,
): Snapshot {
    val fetchedAt = listOf(
        pvData.filter { it.error == null }.maxOfOrNull { it.fetchedAtMs },
        meterData.filter { it.error == null }.maxOfOrNull { it.fetchedAtMs },
        titanData.filter { it.error == null }.maxOfOrNull { it.fetchedAtMs },
    ).filterNotNull().maxOrNull() ?: 0L
    val base = standaloneBaseSnapshot(titanConfigs, titanData, fetchedAt)
    val withTitan = applyTitanLocal(base, titanConfigs, titanData)
    val effectivePvConfigs = pvConfigs.map {
        it.copy(roleMode = PvRoleMode.ADD_TO_ROOF)
    }
    val withPv = applyPvSources(
        withTitan, effectivePvConfigs, pvData, standalone = true,
    )
    // Sans compte, « compteur Isypower » n'existe pas : si le choix
    // stocké est encore celui-là, le premier compteur activé fait
    // foi automatiquement (l'utilisateur peut changer ensuite).
    val effectiveChoice = if (gridChoice == GridMeterChoice.ISYPOWER) {
        meterConfigs.firstOrNull { it.enabled }?.choice
            ?: GridMeterChoice.ISYPOWER
    } else {
        gridChoice
    }
    val withMeter = applyGridMeter(
        withPv, effectiveChoice, meterConfigs, meterData,
        standalone = true,
    )
    val hasTitan = titanConfigs.any { it.enabled }
    val stations = withMeter.stations.map { station ->
        var live = station.live
        // Maison depuis le bilan complet quand les étapes amont ne
        // l'ont pas calculée (ex. Titan + compteur sans PV AC :
        // PV AC absent = aucun champ AC déclaré, bilan direct).
        if (live.consumptionW == null &&
            live.gridPowerW != null && live.batteryPowerW != null
        ) {
            val balance = (live.acPvPowerW ?: 0.0) + live.gridPowerW -
                live.batteryPowerW - (live.evPowerW ?: 0.0)
            live = live.copy(
                consumptionW = maxOf(0.0, balance),
                consumptionFromBalance = true,
                houseBalanceNegativeW =
                    if (balance < 0.0) balance else null,
            )
        }
        // Énergies de période : production des sources PV,
        // import/export du compteur. Consommation du jour/total
        // déduite du bilan d'énergie uniquement sans batterie
        // (avec Titan, charge/décharge de période sont inconnues
        // en local : on n'invente pas, le Bilan l'affiche « — »
        // et les coûts viennent de l'historique local).
        val energies = station.energies.toMutableMap()
        for (period in listOf(Period.DAY, Period.TOTAL)) {
            val energy = station.energy(period)
            val consumption = if (
                !hasTitan && energy.productionKwh != null &&
                energy.gridImportKwh != null &&
                energy.gridExportKwh != null
            ) {
                val value = energy.productionKwh + energy.gridImportKwh -
                    energy.gridExportKwh
                if (value >= 0.0) value else null
            } else {
                energy.consumptionKwh
            }
            energies[period.name] = energy.copy(
                consumptionKwh = consumption,
            )
        }
        station.copy(live = live, energies = energies)
    }
    return withMeter.copy(
        stations = stations,
        // Sans compte, il n'y a pas de repli cloud Titan : le
        // libellé de fusion ne doit pas le promettre.
        titanConnectors = withMeter.titanConnectors.map { data ->
            if (data.error != null) {
                data.copy(
                    transportUsed =
                        "Local injoignable (sans compte Isypower)",
                )
            } else {
                data
            }
        },
    )
}
