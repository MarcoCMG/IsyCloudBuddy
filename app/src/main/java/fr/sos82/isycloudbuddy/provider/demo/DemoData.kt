package fr.sos82.isycloudbuddy.provider.demo

import fr.sos82.isycloudbuddy.domain.BatteryCmd
import fr.sos82.isycloudbuddy.domain.BatteryDetail
import fr.sos82.isycloudbuddy.domain.BatteryLink
import fr.sos82.isycloudbuddy.domain.CtChannel
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.EvseCmd
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MeterCmd
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PeriodRates
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvString
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastHour
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TempoColor
import java.time.LocalDate
import java.time.ZoneId

/**
 * Mode démo : installation fictive dont tous les chiffres se recoupent.
 *
 * Instantané (conventions cloud : réseau + = import, batterie + = charge,
 * borne additive hors consommation maison) :
 *   PV total 3 200 W (toit 2 400 AC + sol Titan 800 DC)
 *   bilan AC : maison = PV toit + réseau − batterie AC − borne
 *         = 2 400 + (−550) − 400 − 700 = 750 W ✓
 *   charge batterie totale = 400 AC + 800 DC (panneaux) = 1 200 W ✓
 *
 * Énergies du jour (kWh) : production 18,4 + import 2,1 + décharge 3,9
 *   = maison 8,4 + borne 4,2 + export 5,6 + charge 6,2 = 24,4 ✓
 *   Consommation directe depuis PV = 18,4 − 5,6 − 6,2 = 6,6 kWh.
 * Mois : 342 + 48 + 104 = 194 + 86 + 96 + 118 = 494 ✓
 * Année : 3 850 + 620 + 1 210 = 2 240 + 940 + 1 180 + 1 320 = 5 680 ✓
 * Total : 7 920 + 1 310 + 2 480 = 4 640 + 1 930 + 2 430 + 2 710 = 11 710 ✓
 *
 * Taux démo (le cloud réel les fournit ; ici calculés de façon cohérente,
 * charges totales = maison + borne) :
 * couverture = (charges − import) / charges ;
 * autoconsommation = (production − export) / production ;
 * export = export / production ; import = import / charges ;
 * charge batterie = charge / production ;
 * décharge batterie = décharge / charges ;
 * conso depuis PV = conso directe PV / charges ;
 * borne = énergie borne / charges.
 */
object DemoData {

    /** Courbe démo du jour (fictive, étiquetée comme telle dans l'interface). */
    fun history(): List<HistorySample> {
        val now = System.currentTimeMillis()
        val startOfDay = now - (now % 86_400_000L)
        return (0..48).map { step ->
            val hour = step / 2.0
            val sun = kotlin.math.max(
                0.0,
                kotlin.math.sin((hour - 6.5) / 13.0 * kotlin.math.PI),
            )
            val pv = 5200.0 * sun * sun
            val ev = if (hour in 11.0..13.0) 700.0 else 0.0
            val house = 450.0 + 300.0 * kotlin.math.abs(kotlin.math.sin(hour / 3.0))
            val battery = when {
                pv > house + ev + 400 -> 1200.0
                hour < 7.0 || hour > 19.0 -> -600.0
                else -> 0.0
            }
            val grid = house + ev + battery - pv
            HistorySample(
                stationId = 1L,
                atMs = startOfDay + step * 1_800_000L,
                pvPowerW = pv,
                consumptionW = house,
                gridPowerW = grid,
                batteryPowerW = battery,
                evPowerW = ev,
                batterySocPercent = (30.0 + 55.0 * sun).coerceAtMost(92.0),
                pvRoofW = pv * 0.75,
                pvGroundW = pv * 0.25,
                socByDevice = mapOf(
                    "12" to (30.0 + 55.0 * sun)
                        .coerceAtMost(92.0),
                ),
            )
        }.filter { it.atMs <= now + 1_800_000L }
    }

    /** Prévision solaire fictive (aucun réseau), étiquetée démo. */
    fun forecast(): ForecastData {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val hours = mutableListOf<ForecastHour>()
        for ((dayOffset, peak) in listOf(0L to 780.0, 1L to 640.0)) {
            val date = today.plusDays(dayOffset)
            for (hour in 0..23) {
                val sun = kotlin.math.max(
                    0.0,
                    kotlin.math.sin((hour + 0.5 - 6.5) / 13.0 * kotlin.math.PI),
                )
                hours += ForecastHour(
                    startMs = date.atTime(hour, 0).atZone(zone)
                        .toInstant().toEpochMilli(),
                    tiltedIrradianceWm2 = peak * sun * sun,
                    cloudCoverPercent = if (dayOffset == 0L) 15.0 else 45.0,
                )
            }
        }
        return ForecastData(
            fetchedAtMs = System.currentTimeMillis(),
            placeLabel = "Ville démo",
            hours = hours,
            demo = true,
            // Même irradiance fictive pour les deux champs démo
            // (4 kWc toit + 2 kWc sol, voir heroForecastSummary).
            fieldHours = mapOf(
                fr.sos82.isycloudbuddy.domain.PanelFieldId.ROOF.name to hours,
                fr.sos82.isycloudbuddy.domain.PanelFieldId.GROUND.name to hours,
            ),
        )
    }

    /** Couleurs Tempo fictives du mode démo (aujourd'hui bleu, demain blanc). */
    fun tempoColors(): Map<LocalDate, TempoColor> {
        val zone = ZoneId.systemDefault()
        val today = fr.sos82.isycloudbuddy.domain.tempoDateAt(
            java.time.Instant.now(), zone,
        )
        return mapOf(
            today to TempoColor.BLUE,
            today.plusDays(1) to TempoColor.WHITE,
        )
    }

    fun snapshot(): Snapshot = Snapshot(
        stations = listOf(demoStation()),
        fetchedAtMs = System.currentTimeMillis(),
        demo = true,
    )

    private fun rates(energy: PeriodEnergy): PeriodRates {
        fun pct(numerator: Double?, denominator: Double?): Double? {
            if (numerator == null || denominator == null || denominator == 0.0) return null
            return numerator / denominator * 100.0
        }
        val production = energy.productionKwh
        val consumption = (energy.consumptionKwh ?: 0.0) + (energy.evKwh ?: 0.0)
        return PeriodRates(
            coverPercent = pct(
                (consumption ?: 0.0) - (energy.gridImportKwh ?: 0.0), consumption,
            ),
            batteryChargePercent = pct(energy.batteryChargeKwh, production),
            selfConsumptionPercent = pct(
                (production ?: 0.0) - (energy.gridExportKwh ?: 0.0), production,
            ),
            gridImportPercent = pct(energy.gridImportKwh, consumption),
            batteryDischargePercent = pct(energy.batteryDischargeKwh, consumption),
            consumptionFromPvPercent = pct(energy.consumptionFromPvKwh, consumption),
            gridExportPercent = pct(energy.gridExportKwh, production),
            evPercent = pct(energy.evKwh, consumption),
        )
    }

    private fun demoStation(): Station {
        val day = PeriodEnergy(
            productionKwh = 18.4, gridImportKwh = 2.1, gridExportKwh = 5.6,
            consumptionKwh = 8.4, consumptionFromPvKwh = 6.6,
            batteryChargeKwh = 6.2, batteryDischargeKwh = 3.9, evKwh = 4.2,
        )
        val month = PeriodEnergy(
            productionKwh = 342.0, gridImportKwh = 48.0, gridExportKwh = 96.0,
            consumptionKwh = 194.0, consumptionFromPvKwh = 128.0,
            batteryChargeKwh = 118.0, batteryDischargeKwh = 104.0, evKwh = 86.0,
        )
        val year = PeriodEnergy(
            productionKwh = 3850.0, gridImportKwh = 620.0, gridExportKwh = 1180.0,
            consumptionKwh = 2240.0, consumptionFromPvKwh = 1350.0,
            batteryChargeKwh = 1320.0, batteryDischargeKwh = 1210.0, evKwh = 940.0,
        )
        val total = PeriodEnergy(
            productionKwh = 7920.0, gridImportKwh = 1310.0, gridExportKwh = 2430.0,
            consumptionKwh = 4640.0, consumptionFromPvKwh = 2780.0,
            batteryChargeKwh = 2710.0, batteryDischargeKwh = 2480.0, evKwh = 1930.0,
        )
        val energies = mapOf(
            Period.DAY.name to day,
            Period.MONTH.name to month,
            Period.YEAR.name to year,
            Period.TOTAL.name to total,
        )
        return Station(
            stationId = 1L,
            name = "Maison démo",
            installedCapacityW = 6000.0,
            live = LivePower(
                pvPowerW = 2400.0,
                gridPowerW = -550.0,
                consumptionW = 750.0,
                batteryPowerW = 400.0, // charge AC ; + 800 W DC panneaux
                batteryPvPowerW = 800.0,
                batteryPvStationW = 800.0,
                evPowerW = 700.0,
                batterySocPercent = 68.0,
                lastUpdate = "Mode démo",
            ),
            energies = energies,
            rates = energies.mapValues { (_, energy) -> rates(energy) },
            devices = demoDevices(),
            evsePriority = false,
            upgradeAvailable = false,
        )
    }

    private fun demoDevices(): List<Device> = listOf(
        Device(
            deviceId = 11L,
            name = "Micro-onduleurs toit",
            typeCode = "vm",
            typeName = "Micro-onduleur",
            serial = "DEMO00000001",
            onlineState = 1,
            softwareVersion = "1.4.2",
            wifiRssiDbm = -58.0,
            wifiName = "MaisonWiFi",
            ipAddress = "192.168.1.41",
            upgradeAvailable = false,
            temperatureC = 41.5,
            pvStrings = listOf(
                PvString("PV1", 1650.0),
                PvString("PV2", 1550.0),
            ),
        ),
        Device(
            deviceId = 12L,
            name = "Batterie garage",
            typeCode = "battery",
            placement = PvPlacement.GROUND,
            typeName = "Batterie",
            serial = "DEMO00000002",
            onlineState = 1,
            clusterMode = 1002,
            softwareVersion = "2.1.0",
            socAveragePercent = 68.0,
            pvStrings = listOf(
                PvString("PV1", 450.0),
                PvString("PV2", 350.0),
            ),
            wifiRssiDbm = -63.0,
            wifiName = "MaisonWiFi",
            ipAddress = "192.168.1.42",
            upgradeAvailable = false,
            battery = BatteryDetail(
                socPercent = 68.0,
                energyKwh = 6.8,
                temperatureC = 24.0,
                stateCode = 1001,
                chargeFromExternalW = 400.0,
                chargeFromPvW = 800.0,
                chargeRemainingMin = 160.0,
                dischargeFromBatteryW = 0.0,
                dischargeFromPvW = 0.0,
                dischargeRemainingMin = null,
                consumptionPowerW = 750.0,
                batteryPowerW = 400.0,
                solarSurplusW = 1750.0,
                directSolarW = 750.0,
                offGridPowerW = 0.0,
                links = listOf(
                    BatteryLink("DEMO00000101", socPercent = 69.0, energyKwh = 3.45, temperatureC = 24.0),
                    BatteryLink("DEMO00000102", socPercent = 67.0, energyKwh = 3.35, temperatureC = 23.5),
                ),
            ),
            batteryCmd = BatteryCmd(
                minSocPercent = 10,
                hasMeter = true,
                controlMode = 0,
                manualMode = 0,
                manualPowerW = 0,
                maxChargePowerW = 2400,
                maxDischargePowerW = 2400,
                batteryCount = 1,
                offGridOpen = true,
                offGridMode = 2,
                calibrationOpen = false,
                calibrationDays = 30,
                calibrationTime = "03:00",
            ),
        ),
        Device(
            deviceId = 13L,
            name = "Compteur intelligent",
            typeCode = "meter",
            typeName = "Compteur",
            serial = "DEMO00000003",
            onlineState = 1,
            softwareVersion = "1.0.9",
            wifiRssiDbm = -51.0,
            wifiName = "MaisonWiFi",
            ipAddress = "192.168.1.43",
            upgradeAvailable = false,
            ctChannels = listOf(
                CtChannel(1, powerW = -550.0, apparentPowerVa = 562.0, currentA = 2.4, voltageV = 231.0, mode = 1),
                CtChannel(2, powerW = 0.0, apparentPowerVa = 0.0, currentA = 0.0, voltageV = 230.0, mode = 0),
                CtChannel(3, powerW = 0.0, apparentPowerVa = 0.0, currentA = 0.0, voltageV = 232.0, mode = 0),
            ),
            meterCmd = MeterCmd(injectionControl = false, feedThresholdW = -300),
        ),
        Device(
            deviceId = 14L,
            name = "Borne garage",
            typeCode = "evse",
            typeName = "Borne de recharge",
            serial = "DEMO00000004",
            onlineState = 1,
            softwareVersion = "3.2.1",
            wifiRssiDbm = -66.0,
            wifiName = "MaisonWiFi",
            ipAddress = "192.168.1.44",
            upgradeAvailable = false,
            evseCmd = EvseCmd(
                started = true,
                controlMode = 0,
                hasMeter = true,
                chargePowerW = 7400,
                minPowerW = 1400,
                maxPowerW = 7400,
                powerStepW = 100,
                enableGrid = true,
                enableBattery = false,
                powerDerateW = 0,
            ),
            evseAcPowerW = 712.0,
            evseChargingPowerW = 700.0,
        ),
    )
}
