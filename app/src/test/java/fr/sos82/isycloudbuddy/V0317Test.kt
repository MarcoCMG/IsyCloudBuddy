package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DayBars
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.ProductionDetailRow
import fr.sos82.isycloudbuddy.domain.ShellyGridClamp
import fr.sos82.isycloudbuddy.domain.consumptionSplit
import fr.sos82.isycloudbuddy.domain.lastSevenDays
import fr.sos82.isycloudbuddy.domain.productionSourceBars
import fr.sos82.isycloudbuddy.domain.productionSplit
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import fr.sos82.isycloudbuddy.provider.meter.MeterProviders
import fr.sos82.isycloudbuddy.provider.meter.ShellyParser
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.17 : grille visible, graphiques/camemberts, export
 * Shelly (pince A seule, B/C dans le vide), historique cloud
 * forme réelle (rapport racine, courbe extra ct/pv).
 * Données synthétiques, recoupements chiffrés.
 */
class V0317Test {

    // ---------- Shelly : A seule, B/C dans le vide ----------

    private val emStatusAOnly = """
        {"a_act_power":-800.0,"b_act_power":0.0,"c_act_power":0.0,
         "total_act_power":-800.0,"a_voltage":230.0,
         "a_current":3.5,"a_pf":0.99,"a_freq":50.0}
    """.trimIndent()
    private val emDataAOnly = """
        {"a_total_act_energy":500000.0,"b_total_act_energy":0.0,
         "c_total_act_energy":0.0,"total_act":500000.0,
         "a_total_act_ret_energy":120000.0,
         "b_total_act_ret_energy":0.0,
         "c_total_act_ret_energy":0.0,"total_act_ret":120000.0}
    """.trimIndent()

    @Test
    fun shellyGlobalEtPhaseAMemesValeurs() {
        val global = ShellyParser.parseEm(
            emStatusAOnly, emDataAOnly, "s1", "Shelly", 1,
        )
        val phaseA = ShellyParser.parseEm(
            emStatusAOnly, emDataAOnly, "s1", "Shelly", 1,
            clamp = ShellyGridClamp.CLAMP_1,
        )
        // B/C dans le vide : global = phase A, export 120 kWh.
        assertEquals(120.0, global.exportTotalKwh!!, 0.001)
        assertEquals(
            global.exportTotalKwh!!, phaseA.exportTotalKwh!!, 0.001,
        )
        assertEquals(
            global.gridPowerW!!, phaseA.gridPowerW!!, 0.001,
        )
        // Diagnostic Expert : profil, champ, écart nul, sans série.
        val diagnostic = global.diagnostic!!
        assertTrue(diagnostic.contains("EM triphasé"))
        assertTrue(diagnostic.contains("total_act_ret"))
        assertTrue(diagnostic.contains("écart 0,00 kWh"))
    }

    @Test
    fun historiqueClesReellesSansTotauxEtExportNegatif() {
        // Forme réelle EMData : clés par phase seulement,
        // pas de total_act/total_act_ret dans l'historique.
        // Export minute négatif : sens porté par la clé.
        val dayStart = 1_700_000_000L
        val text = """
            {"keys":["a_total_act_energy","a_fund_act_energy",
                     "a_total_act_ret_energy",
                     "b_total_act_energy","b_total_act_ret_energy",
                     "c_total_act_energy","c_total_act_ret_energy",
                     "n_avg_current"],
             "data":[{"ts":$dayStart,"period":60,
                      "values":[[100,90,-50,0,0,0,0,0.1],
                                [100,90,-50,0,0,0,0,0.1]]}],
             "next_record_ts":${dayStart + 120}}
        """.trimIndent()
        val parsed = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 3600,
        )!!
        assertEquals(0.2, parsed.importKwh, 0.001)
        // Injection non nulle : 50+50 Wh en valeur absolue.
        assertEquals(0.1, parsed.exportKwh, 0.001)
        assertEquals(dayStart + 120, parsed.nextRecordTs)
        assertTrue(
            parsed.exportKeysUsed.contains(
                "a_total_act_ret_energy",
            ),
        )
    }

    @Test
    fun historiqueAliasTotauxJamaisAdditionnes() {
        // total_act ET total_act_energy présents : un seul lu.
        val dayStart = 1_700_000_000L
        val text = """
            {"keys":["total_act","total_act_energy",
                     "total_act_ret","total_act_ret_energy"],
             "data":[{"ts":$dayStart,"period":3600,
                      "values":[[2000,2000,500,500]]}]}
        """.trimIndent()
        val parsed = ShellyParser.parseHistoryDay(
            text, dayStart, dayStart + 3600,
        )!!
        assertEquals(2.0, parsed.importKwh, 0.001)
        assertEquals(0.5, parsed.exportKwh, 0.001)
    }

    @Test
    fun historiqueDecoupeEnChunksJourneeEntiere() = runBlocking {
        // Appareil qui découpe en réponses de 60 minutes avec
        // next_record_ts : journée 00:00–14:00, injection
        // seulement après 10:00. Avant v0.3.17, 8 chunks
        // maximum tronquaient à 08:00 → injection nulle.
        val zone = ZoneId.of("Europe/Paris")
        val day = LocalDate.of(2026, 12, 13)
        val dayStart = day.atStartOfDay(zone).toEpochSecond()
        val now = dayStart + 14 * 3600L
        var requests = 0
        val get: suspend (String) -> String = { path ->
            requests++
            val ts = Regex("ts=(\\d+)").find(path)!!
                .groupValues[1].toLong()
            val end = Regex("end_ts=(\\d+)").find(path)!!
                .groupValues[1].toLong()
            val rows = mutableListOf<String>()
            var t = ts
            while (t < end && rows.size < 60) {
                val hour = (t - dayStart) / 3600
                // Import 10 Wh/min le matin, export 20 Wh/min
                // après 10 h, sur la phase A seule.
                val imp = if (hour < 10) 10.0 else 0.0
                val exp = if (hour >= 10) 20.0 else 0.0
                rows += "[$imp,$exp,0,0,0,0]"
                t += 60
            }
            val next = if (t < end) {
                ""","next_record_ts":$t"""
            } else {
                ""
            }
            """{"keys":["a_total_act_energy",
                "a_total_act_ret_energy","b_total_act_energy",
                "b_total_act_ret_energy","c_total_act_energy",
                "c_total_act_ret_energy"],
                "data":[{"ts":$ts,"period":60,
                "values":[${rows.joinToString(",")}]}]$next}"""
        }
        val fetch = MeterProviders.fetchHistoryBlocks(
            get, "EMData", listOf(0), dayStart, now,
        )!!
        // Import : 10 h × 60 × 10 Wh = 6 kWh.
        assertEquals(6.0, fetch.sums.first, 0.001)
        // Injection : 4 h × 60 × 20 Wh = 4,8 kWh, non nulle.
        assertEquals(4.8, fetch.sums.second, 0.001)
        assertEquals(now, fetch.coveredUntilSec)
        assertTrue(fetch.diagnostic.contains("a_total_act_ret_energy"))
        assertTrue(requests > 8)
    }

    // ---------- Historique cloud : formes réelles ----------

    @Test
    fun rapportRacineFormeReelle() {
        // Diagnostic terrain 2026-12-13, jour 2026-12-12 :
        // champs métier à la racine, data tableau vide, taux
        // en chaînes. Valeurs des captures officielles :
        // production 3,6 = 0,16 + 3,25 + 0 + 0,19 ;
        // consommation 10,91 = 0,16 + 3,12 + 7,63.
        val json = Json.parseToJsonElement(
            """
            {"app":"x","code":200,"consumption":0.16,
             "consumption_rate":"1.5%","cover_rate":"30.1%",
             "data":[],"energy":3.6,"energy_self":3.41,
             "energy_self_rate":"94.7%","ev":0,"ev_rate":"0%",
             "meter_energy_n":0.19,"meter_energy_n_rate":"5.3%",
             "meter_energy_p":7.63,"meter_energy_p_rate":"69.9%",
             "production_rate":"100%","storage_in":3.25,
             "storage_in_rate":"90.3%","storage_out":3.12,
             "storage_out_rate":"28.6%",
             "total_consumption":10.91}
            """.trimIndent(),
        )
        val report = IzyParser.parseCloudPeriodReport(
            json, Period.DAY, "2026-12-12",
        )
        assertTrue(report.hasData)
        assertTrue(report.productionReadFromField)
        val e = report.energy
        assertEquals(3.6, e.productionKwh!!, 0.001)
        assertEquals(10.91, e.consumptionKwh!!, 0.001)
        assertEquals(0.16, e.consumptionFromPvKwh!!, 0.001)
        assertEquals(7.63, e.gridImportKwh!!, 0.001)
        assertEquals(0.19, e.gridExportKwh!!, 0.001)
        assertEquals(3.25, e.batteryChargeKwh!!, 0.001)
        assertEquals(3.12, e.batteryDischargeKwh!!, 0.001)
        assertEquals(0.0, e.evKwh!!, 0.001)
        assertEquals(3.41, e.selfConsumptionKwh!!, 0.001)
        assertEquals(
            94.7, report.rates.selfConsumptionPercent!!, 0.001,
        )
        // Recoupements officiels.
        assertEquals(3.6, report.productionSplitKwh!!, 0.001)
        assertEquals(10.91, report.consumptionSplitKwh!!, 0.001)
        assertEquals(0.0, report.productionSplitGapKwh!!, 0.001)
        assertEquals(0.0, report.consumptionSplitGapKwh!!, 0.001)
    }

    @Test
    fun courbeExtraCtPv480Points() {
        // Forme réelle : data objet {data, key, lineType,
        // name, unit}, lignes {extra, time, val}, extra
        // {dataFlag, dataVal, deviceSn, pv} pv1..pv4, ct2/ct3.
        val rows = (0 until 480).joinToString(",") { i ->
            val minute = i * 3
            val time = "%02d:%02d".format(minute / 60, minute % 60)
            """{"extra":[
                {"dataFlag":1,"dataVal":100.0,"deviceSn":"X1","pv":"pv1"},
                {"dataFlag":1,"dataVal":200.0,"deviceSn":"X1","pv":"pv2"},
                {"dataFlag":1,"dataVal":300.0,"deviceSn":"X2","pv":"pv3"},
                {"dataFlag":1,"dataVal":400.0,"deviceSn":"X2","pv":"pv4"},
                {"dataFlag":1,"dataVal":-150.0,"deviceSn":"M1","pv":"ct2"},
                {"dataFlag":1,"dataVal":50.0,"deviceSn":"M1","pv":"ct3"}],
               "time":"$time","val":9999.0}"""
        }
        val json = Json.parseToJsonElement(
            """{"code":200,"data":{"data":[$rows],
                "key":"power","lineType":1,"name":"Puissance",
                "unit":"W"}}""",
        )
        val curve = IzyParser.parseLayoutCurve(
            json, LocalDate.of(2026, 12, 12),
            ZoneId.of("Europe/Paris"),
        )
        assertEquals(480, curve.rowCount)
        assertEquals(480, curve.points.size)
        // Production = somme pv1..pv4 = 1000 W, val ignoré
        // (descripteur « Puissance » non classifiable).
        assertEquals(1000.0, curve.points.first().pvW!!, 0.001)
        // Réseau = ct2 + ct3 = -100 W (export).
        assertEquals(-100.0, curve.points.first().gridW!!, 0.001)
        // SOC absent de cette forme : dit, pas fabriqué.
        assertFalse(curve.hasSoc)
        assertTrue(
            curve.channelsPresent.containsAll(
                setOf("pv1", "pv2", "pv3", "pv4", "ct2", "ct3"),
            ),
        )
    }

    // ---------- Graphiques de stats ----------

    private val officialDay = PeriodEnergy(
        productionKwh = 3.6,
        gridImportKwh = 7.63,
        gridExportKwh = 0.19,
        consumptionKwh = 10.91,
        consumptionFromPvKwh = 0.16,
        batteryChargeKwh = 3.25,
        batteryDischargeKwh = 3.12,
        evKwh = 0.0,
    )

    @Test
    fun camembertsRecoupesEtParts100() {
        val prod = productionSplit(
            officialDay, hasBattery = true, hasEvse = true,
        )!!
        assertEquals(3.6, prod.sumKwh, 0.001)
        assertEquals(0.0, prod.gapKwh!!, 0.001)
        // Borne à 0 : pas de part dessinée.
        assertEquals(3, prod.slices.size)
        assertEquals(
            100.0,
            prod.slices.sumOf { prod.percentOf(it) }, 0.001,
        )
        val cons = consumptionSplit(
            officialDay, hasBattery = true,
        )!!
        assertEquals(10.91, cons.sumKwh, 0.001)
        assertEquals(
            100.0,
            cons.slices.sumOf { cons.percentOf(it) }, 0.001,
        )
    }

    @Test
    fun camembertAbsentSiIncoherentOuAppareilAbsent() {
        // Total incluant une production externe non ventilée :
        // somme incohérente → pas de camembert trompeur.
        val external = officialDay.copy(productionKwh = 9.0)
        assertNull(
            productionSplit(
                external, hasBattery = true, hasEvse = true,
            ),
        )
        // Sans batterie ni borne dans l'installation : aucune
        // part batterie/borne, répartition maison + réseau.
        val noBattery = PeriodEnergy(
            productionKwh = 2.0,
            consumptionFromPvKwh = 1.5,
            gridExportKwh = 0.5,
            consumptionKwh = 4.0,
            gridImportKwh = 2.5,
        )
        val split = productionSplit(
            noBattery, hasBattery = false, hasEvse = false,
        )!!
        assertEquals(
            listOf("maison", "reseau"),
            split.slices.map { it.key },
        )
        assertNotNull(
            consumptionSplit(noBattery, hasBattery = false),
        )
        // Composante présente mais non lue : pas de camembert.
        assertNull(
            productionSplit(
                officialDay.copy(batteryChargeKwh = null),
                hasBattery = true, hasEvse = true,
            ),
        )
    }

    @Test
    fun barresSourcesSommeEgaleTotal() {
        val energy = PeriodEnergy(
            productionKwh = 6.0,
            productionDetail = listOf(
                ProductionDetailRow("Toit", 2.5),
                ProductionDetailRow("Sol", 3.0),
                ProductionDetailRow("Deye", 0.5),
                ProductionDetailRow(
                    "Affichage seul", 9.9, included = false,
                ),
                ProductionDetailRow("Sans jour lu", null),
            ),
        )
        val bars = productionSourceBars(energy)
        assertEquals(3, bars.size)
        assertEquals(6.0, bars.sumOf { it.kwh }, 0.001)
    }

    @Test
    fun septJoursJourSansDonneeAbsent() {
        val today = LocalDate.of(2026, 12, 13)
        val known = mapOf(
            today to DayBars(today, 3.0, 10.0, "aujourd'hui lu"),
            today.minusDays(2) to DayBars(
                today.minusDays(2), 3.6, 10.91, "cloud",
            ),
        )
        val days = lastSevenDays(today, known)
        assertEquals(7, days.size)
        assertEquals(today.minusDays(6), days.first().date)
        assertEquals(today, days.last().date)
        // Jour sans donnée : absent, jamais zéro inventé.
        assertFalse(days.first().hasData)
        assertNull(days.first().productionKwh)
        assertTrue(days.last().hasData)
    }
}
