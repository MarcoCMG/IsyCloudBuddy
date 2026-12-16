package fr.sos82.isycloudbuddy.provider.isypower

import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.withResolvedGroundPv
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.provider.LiveActivation
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Récupération complète, calquée sur le coordinateur amont (__init__.py) :
 * centrales → info, rapports (jour/mois/année/total), composant PV,
 * layoutPower CT, page appareils, puis par appareil selon le type :
 * Wi-Fi (tous avec SN), liens + cmd (batterie), température (vm),
 * baseInfo + données CT (compteur), données + cmd + intelligent +
 * délestage + priorité (borne), et état des mises à jour firmware.
 *
 * Différence assumée avec l'amont : les rapports sont demandés pour la
 * période courante (aujourd'hui / ce mois / cette année), là où le
 * coordinateur Home Assistant vise l'heure précédente pour ses statistiques
 * horaires. Les champs lus sont identiques.
 *
 * Un échec sur un appel secondaire (Wi-Fi, température…) laisse le champ à
 * null au lieu de faire échouer tout l'instantané, comme l'amont.
 */
class IzyRepository(private val client: IzyClient) {

    /**
     * Lecture lente mise en cache (v0.3.63-dev) : si une réponse
     * réussie récente existe pour cette clé, elle est resservie
     * sans requête ; sinon l'appel part et son succès est gardé.
     * Un échec (null) n'est jamais mis en cache.
     */
    private suspend fun slow(
        key: String,
        ttlMs: Long,
        call: suspend () -> JsonElement?,
    ): JsonElement? {
        val now = System.currentTimeMillis()
        slowCache.get(key, ttlMs, now)?.let { return it }
        val fresh = safe(call)
        if (fresh != null) {
            slowCache.put(key, fresh, System.currentTimeMillis())
        }
        return fresh
    }

    suspend fun fetchSnapshot(): Snapshot {
        val stationRecords = IzyParser.parseStations(client.stations())
        val today = LocalDate.now()
        val stations = coroutineScope {
            stationRecords.map { record ->
                async { fetchStation(record, today) }
            }.awaitAll()
        }
        return Snapshot(
            stations = stations,
            fetchedAtMs = System.currentTimeMillis(),
            demo = false,
        )
    }

    private suspend fun fetchStation(
        record: IzyParser.StationRecord,
        today: LocalDate,
    ): Station = coroutineScope {
        val stationId = record.stationId
        val date = today.format(DateTimeFormatter.ISO_LOCAL_DATE)

        val infoDeferred = async { safe { client.stationInfo(stationId) } }
        val reportsDeferred = Period.entries.associateWith { period ->
            async {
                val search = searchTime(period, today)
                if (fr.sos82.isycloudbuddy.domain.CloudSobriety
                        .isSlowReport(period)
                ) {
                    // Mois / année / total : cache 1 h, mêmes
                    // chiffres, relus à l'heure et non au cycle.
                    slow(
                        "report:$stationId:${period.apiTimeType}:$search",
                        fr.sos82.isycloudbuddy.domain.CloudSobriety
                            .SLOW_REPORT_TTL_MS,
                    ) {
                        client.report(
                            stationId, period.apiTimeType, search,
                        )
                    }
                } else {
                    safe {
                        client.report(
                            stationId, period.apiTimeType, search,
                        )
                    }
                }
            }
        }
        val componentDeferred = async { safe { client.component(stationId, date) } }
        val layoutDeferred = async { safe { client.layoutPower(stationId, date) } }
        val devicePageDeferred = async {
            slow(
                "devicePage:$stationId",
                fr.sos82.isycloudbuddy.domain.CloudSobriety
                    .DEVICE_PAGE_TTL_MS,
            ) { client.devicePage(stationId) }
        }
        val upgradeDeferred = async {
            slow(
                "upgrade:$stationId",
                fr.sos82.isycloudbuddy.domain.CloudSobriety
                    .SLOW_DEVICE_TTL_MS,
            ) { client.deviceUpgrade(stationId) }
        }

        val info = infoDeferred.await()
        val typeNames = IzyParser.parseDeviceTypeNames(info)
        val pvBySn = IzyParser.parsePvStrings(componentDeferred.await())
        val ctBySn = IzyParser.parseLayoutCt(layoutDeferred.await())
        val upgradeBySn = IzyParser.parseUpgradeBySerial(upgradeDeferred.await())
        val deviceRecords = IzyParser.parseDeviceRecords(devicePageDeferred.await())

        val hasEvse = deviceRecords.any {
            IzyParser.run { it.get("deviceType").asString() }?.equals("evse", true) == true
        }
        val priorityDeferred = async {
            if (hasEvse) safe { client.evsePriority(stationId) } else null
        }

        val devices = deviceRecords.map { deviceRecord ->
            async { fetchDevice(deviceRecord, typeNames, pvBySn, ctBySn, upgradeBySn, date) }
        }.awaitAll().filterNotNull()

        val energies = Period.entries.associate { period ->
            period.name to IzyParser.parseReportEnergy(
                reportsDeferred.getValue(period).await(),
                IzyParser.parseProductionKwh(info, period),
            )
        }
        val rates = Period.entries.associate { period ->
            period.name to IzyParser.parseReportRates(reportsDeferred.getValue(period).await())
        }

        Station(
            stationId = stationId,
            name = record.name,
            installedCapacityW = record.installedCapacityW,
            live = IzyParser.parseLivePower(info).withResolvedGroundPv(devices),
            energies = energies,
            rates = rates,
            devices = devices,
            evsePriority = IzyParser.parseEvsePriority(priorityDeferred.await()),
            upgradeAvailable = devices.any { it.upgradeAvailable == true }
                .takeIf { devices.any { d -> d.upgradeAvailable != null } },
        )
    }

    private suspend fun fetchDevice(
        record: JsonObject,
        typeNames: Map<String, String>,
        pvBySn: Map<String, List<fr.sos82.isycloudbuddy.domain.PvString>>,
        ctBySn: Map<String, Map<String, Double>>,
        upgradeBySn: Map<String, Boolean>,
        date: String,
    ): Device? = coroutineScope {
        val base = IzyParser.baseDevice(record, typeNames) ?: return@coroutineScope null
        val serial = base.serial

        val wifiDeferred = async {
            serial?.let {
                slow(
                    "wifi:$it",
                    fr.sos82.isycloudbuddy.domain.CloudSobriety
                        .SLOW_DEVICE_TTL_MS,
                ) { client.deviceWifi(it) }
            }
        }
        val batteryLinksDeferred = async {
            if (base.isBattery && serial != null) safe { client.batteryLinks(serial) } else null
        }
        val batteryCmdDeferred = async {
            if ((base.isBattery || base.isEvse) && serial != null) {
                safe { client.batteryCmd(serial) }
            } else {
                null
            }
        }
        val tempDeferred = async {
            if (base.typeCode.equals("vm", true) && serial != null) {
                safe { client.deviceTemp(serial, date) }
            } else {
                null
            }
        }
        val meterBaseDeferred = async {
            if (base.isMeter) safe { client.meterBaseInfo(base.deviceId) } else null
        }
        val meterDataDeferred = async {
            if (base.isMeter && serial != null) safe { client.meterData(serial) } else null
        }
        val evseDataDeferred = async {
            if (base.isEvse && serial != null) safe { client.evseData(serial) } else null
        }
        val evseIntelligentDeferred = async {
            if (base.isEvse && serial != null) safe { client.evseIntelligentValue(serial) } else null
        }
        val evseDerateDeferred = async {
            if (base.isEvse && serial != null) safe { client.evsePowerDerate(serial) } else null
        }

        val wifiInfo = IzyParser.parseWifi(wifiDeferred.await())
        val (evseAc, evseCharging) = IzyParser.parseEvsePowers(evseDataDeferred.await())

        base.copy(
            wifiRssiDbm = wifiInfo.rssiDbm,
            wifiName = wifiInfo.ssid,
            ipAddress = wifiInfo.ip,
            wifiChannel = wifiInfo.channel,
            upgradeAvailable = serial?.let { upgradeBySn[it] },
            temperatureC = IzyParser.parseDeviceTemperature(tempDeferred.await())
                ?.takeIf { base.onlineState != 0 },
            pvStrings = serial?.let { pvBySn[it] } ?: emptyList(),
            layoutCtW = serial?.let { ctBySn[it] } ?: emptyMap(),
            ctChannels = IzyParser.parseMeterCtChannels(meterDataDeferred.await()),
            battery = IzyParser.parseBatteryDetail(batteryLinksDeferred.await()),
            batteryCmd = if (base.isBattery) {
                IzyParser.parseBatteryCmd(batteryCmdDeferred.await(), base.clusterMode)
            } else {
                null
            },
            meterCmd = IzyParser.parseMeterCmd(meterBaseDeferred.await()),
            evseCmd = if (base.isEvse) {
                IzyParser.parseEvseCmd(
                    batteryCmdDeferred.await(),
                    evseIntelligentDeferred.await(),
                    evseDerateDeferred.await(),
                )
            } else {
                null
            },
            evseAcPowerW = evseAc,
            evseChargingPowerW = evseCharging,
        )
    }

    // ---------- mode live (2 minutes, poll léger ~6 s) ----------

    /**
     * Active le mode rapide comme l'application officielle et le
     * LiveModeManager amont : la centrale, puis chaque appareil concerné
     * (batteries, compteur, borne) par son numéro de série. Un échec sur
     * la centrale lève l'erreur (pas de live) ; un échec par appareil
     * donne un live partiel compté, sans tout faire échouer.
     */
    suspend fun enableLiveMode(station: Station): LiveActivation {
        client.enableStationLiveMode(station.stationId)
        val targets = station.devices.filter {
            (it.isBattery || it.isMeter || it.isEvse) && !it.serial.isNullOrBlank()
        }
        var enabled = 0
        var failed = 0
        coroutineScope {
            targets.map { device ->
                async {
                    try {
                        client.enableDeviceLiveMode(device.serial!!)
                        true
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        false
                    }
                }
            }.awaitAll().forEach { ok -> if (ok) enabled++ else failed++ }
        }
        return LiveActivation(
            stationEnabled = true,
            devicesEnabled = enabled,
            devicesFailed = failed,
        )
    }

    /**
     * Relecture légère pendant le live, calquée sur le _poll amont :
     * info centrale (puissances instantanées) + liens batterie +
     * données compteur + données borne, fusionnés dans l'instantané
     * courant. Aucun rapport de période, aucune liste d'appareils :
     * les énergies et le reste sont conservés tels quels.
     */
    suspend fun fetchLiveSnapshot(current: Snapshot, stationId: Long): Snapshot {
        val station = current.stations.firstOrNull { it.stationId == stationId }
            ?: return current
        return coroutineScope {
            val infoDeferred = async { client.stationInfo(stationId) }
            // Chaînes PV par appareil relues aussi en live : sans cela
            // le PV sol retombait sur l'agrégat station, qui peut ne
            // couvrir qu'une Titan (v0.3.4).
            val componentDeferred = async {
                safe {
                    client.component(
                        stationId,
                        LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE),
                    )
                }
            }
            val deviceDeferred = station.devices.map { device ->
                device to async {
                    val serial = device.serial
                    when {
                        serial.isNullOrBlank() -> null
                        device.isBattery -> safe { client.batteryLinks(serial) }
                        device.isMeter -> safe { client.meterData(serial) }
                        device.isEvse -> safe { client.evseData(serial) }
                        else -> null
                    }
                }
            }
            val info = infoDeferred.await()
            val pvBySn = IzyParser.parsePvStrings(componentDeferred.await())
            val updatedDevices = deviceDeferred.map { (device, deferred) ->
                val data = deferred.await()
                val withPv = device.serial?.let { pvBySn[it] }
                    ?.let { device.copy(pvStrings = it) } ?: device
                if (data == null) return@map withPv
                when {
                    device.isBattery -> withPv.copy(
                        battery = IzyParser.parseBatteryDetail(data) ?: device.battery,
                    )
                    device.isMeter -> withPv.copy(
                        ctChannels = IzyParser.parseMeterCtChannels(data)
                            .ifEmpty { device.ctChannels },
                    )
                    device.isEvse -> {
                        val (ac, charging) = IzyParser.parseEvsePowers(data)
                        withPv.copy(
                            evseAcPowerW = ac ?: device.evseAcPowerW,
                            evseChargingPowerW = charging ?: device.evseChargingPowerW,
                        )
                    }
                    else -> withPv
                }
            }
            val updatedStation = station.copy(
                live = IzyParser.parseLivePower(info)
                    .withResolvedGroundPv(updatedDevices),
                devices = updatedDevices,
            )
            current.copy(
                stations = current.stations.map {
                    if (it.stationId == stationId) updatedStation else it
                },
                fetchedAtMs = System.currentTimeMillis(),
            )
        }
    }

    // ---------- historique cloud lu (v0.3.12) ----------

    /**
     * Rapport d'une période passée, lu dans le cloud : même
     * endpoint que la période courante, searchTime à la date
     * choisie (jour ISO, mois yyyy-MM, année yyyy). Une erreur
     * réseau remonte à l'appelant (message propre dans l'UI) ;
     * une réponse vide donne hasData=false (état vide honnête,
     * date trop ancienne par exemple).
     */
    suspend fun fetchCloudPeriod(
        stationId: Long,
        period: Period,
        anchor: LocalDate,
    ): fr.sos82.isycloudbuddy.domain.CloudPeriodReport {
        val searchTime = fr.sos82.isycloudbuddy.domain
            .cloudSearchTime(period, anchor)
        val report = client.report(stationId, period.apiTimeType, searchTime)
        return IzyParser.parseCloudPeriodReport(report, period, searchTime)
    }

    /** Courbe du jour passé, lue dans le cloud (layoutPower daté). */
    suspend fun fetchCloudDayCurve(
        stationId: Long,
        date: LocalDate,
    ): fr.sos82.isycloudbuddy.domain.CloudDayCurve {
        val layout = client.layoutPower(
            stationId,
            date.format(DateTimeFormatter.ISO_LOCAL_DATE),
        )
        return IzyParser.parseLayoutCurve(
            layout, date, java.time.ZoneId.systemDefault(),
        )
    }

    /**
     * Stats par appareil à une date (v0.3.12) : composant daté +
     * layoutPower daté, par numéro de série. Lecture seule.
     */
    suspend fun fetchDeviceDayStats(
        stationId: Long,
        date: LocalDate,
    ): Map<String, fr.sos82.isycloudbuddy.domain.DeviceCloudStat> =
        coroutineScope {
            val dateText = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val componentDeferred = async {
                safe { client.component(stationId, dateText) }
            }
            val layoutDeferred = async {
                safe { client.layoutPower(stationId, dateText) }
            }
            IzyParser.parseDeviceDayStats(
                componentDeferred.await(), layoutDeferred.await(),
            )
        }

    private fun searchTime(period: Period, today: LocalDate): String = when (period) {
        Period.DAY, Period.TOTAL -> today.format(DateTimeFormatter.ISO_LOCAL_DATE)
        Period.MONTH -> today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        Period.YEAR -> today.format(DateTimeFormatter.ofPattern("yyyy"))
    }

    companion object {
        /**
         * Cache des endpoints lents, partagé entre instances du
         * même processus (premier plan, arrière-plan, widget) :
         * un nouveau dépôt ne repart pas de zéro.
         */
        private val slowCache =
            fr.sos82.isycloudbuddy.domain.TtlCache<JsonElement>()

        /** Déconnexion : réponses lentes du compte oubliées. */
        fun clearSlowCache() = slowCache.clear()
    }

    /** Appel secondaire : un échec donne null, comme les try/except amont. */
    private suspend fun safe(call: suspend () -> JsonElement?): JsonElement? =
        try {
            call()
        } catch (e: Exception) {
            null
        }
}
