package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.clampPeriodAnchor
import fr.sos82.isycloudbuddy.domain.cloudCacheUsable
import fr.sos82.isycloudbuddy.domain.cloudLoadState
import fr.sos82.isycloudbuddy.domain.cloudSearchTime
import fr.sos82.isycloudbuddy.domain.isCurrentPeriod
import fr.sos82.isycloudbuddy.domain.normalizePeriodAnchor
import fr.sos82.isycloudbuddy.domain.shiftPeriodAnchor
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Historique cloud lu (v0.3.12). Fixture reprenant les valeurs
 * des captures de l'application officielle (Statistiques,
 * 12-12-2026) : production 3,6 = maison 0,16 + batterie 3,25 +
 * chargeur 0 + réseau 0,19 ; consommation 10,91 = production
 * 0,16 + batterie 3,12 + réseau 7,63 ; autoconso 94,7 % ;
 * autonomie 30,1 %. Aucune donnée personnelle.
 */
class CloudHistoryTest {

    private fun parse(text: String) = Json.parseToJsonElement(text)

    private val captureReport = """
        {
          "meter_energy_p": 7.63,
          "meter_energy_n": 0.19,
          "total_consumption": 10.91,
          "consumption": 0.16,
          "storage_in": 3.25,
          "storage_out": 3.12,
          "ev": 0,
          "cover_rate": 30.1,
          "storage_in_rate": 90.3,
          "energy_self_rate": 94.7,
          "meter_energy_p_rate": 69.9,
          "storage_out_rate": 28.6,
          "consumption_rate": 4.4,
          "meter_energy_n_rate": 5.3,
          "ev_rate": 0
        }
    """.trimIndent()

    @Test
    fun `jour passe capture officielle sommes et taux recoupes`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(captureReport), Period.DAY, "2026-12-12",
        )
        assertTrue(report.hasData)
        // Production totale = somme des répartitions lues :
        // 0,16 + 3,25 + 0 + 0,19 = 3,60.
        assertEquals(3.60, report.energy.productionKwh!!, 0.001)
        assertEquals(3.60, report.productionSplitKwh!!, 0.001)
        assertEquals(0.0, report.productionSplitGapKwh!!, 0.001)
        assertTrue(
            report.splitCoherent(
                report.productionSplitGapKwh,
                report.energy.productionKwh,
            ),
        )
        // Consommation : 0,16 + 3,12 + 7,63 = 10,91.
        assertEquals(10.91, report.energy.consumptionKwh!!, 0.001)
        assertEquals(10.91, report.consumptionSplitKwh!!, 0.001)
        assertEquals(0.0, report.consumptionSplitGapKwh!!, 0.001)
        // Taux lus tels quels.
        assertEquals(94.7, report.rates.selfConsumptionPercent!!, 0.001)
        assertEquals(30.1, report.rates.coverPercent!!, 0.001)
        // Contrôles recalculés bornés : (3,6 − 0,19) / 3,6 = 94,72 ;
        // (0,16 + 3,12) / 10,91 = 30,06.
        assertEquals(
            94.72, report.selfConsumptionCheckPercent!!, 0.01,
        )
        assertEquals(30.06, report.autonomyCheckPercent!!, 0.01)
        assertFalse(report.productionReadFromField)
    }

    @Test
    fun `production lue dans un champ si present`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(
                """{"production": 12.5, "consumption": 4.0,
                    "storage_in": 6.0, "ev": 1.0,
                    "meter_energy_n": 1.4}""",
            ),
            Period.MONTH, "2026-11",
        )
        assertTrue(report.productionReadFromField)
        assertEquals(12.5, report.energy.productionKwh!!, 0.001)
        // Somme 12,4, écart −0,1 signalé mais cohérent (2 % de 12,5).
        assertEquals(-0.1, report.productionSplitGapKwh!!, 0.001)
        assertTrue(
            report.splitCoherent(
                report.productionSplitGapKwh,
                report.energy.productionKwh,
            ),
        )
    }

    @Test
    fun `reponse vide aucun donnee inventee`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse("""{}"""), Period.DAY, "2020-01-01",
        )
        assertFalse(report.hasData)
        assertNull(report.energy.productionKwh)
        assertNull(report.productionSplitKwh)
        val nullReport = IzyParser.parseCloudPeriodReport(
            null, Period.YEAR, "2019",
        )
        assertFalse(nullReport.hasData)
    }

    @Test
    fun `searchTime jour mois annee et non regression courant`() {
        val today = LocalDate.of(2026, 12, 13)
        // Période courante : mêmes searchTime qu'avant la v0.3.12.
        assertEquals("2026-12-13", cloudSearchTime(Period.DAY, today))
        assertEquals("2026-12", cloudSearchTime(Period.MONTH, today))
        assertEquals("2026", cloudSearchTime(Period.YEAR, today))
        // Périodes passées.
        assertEquals(
            "2026-12-12",
            cloudSearchTime(Period.DAY, today.minusDays(1)),
        )
        assertEquals(
            "2026-11",
            cloudSearchTime(Period.MONTH, LocalDate.of(2026, 11, 15)),
        )
        assertEquals(
            "2025",
            cloudSearchTime(Period.YEAR, LocalDate.of(2025, 6, 1)),
        )
    }

    @Test
    fun `navigation mois annee bornes jamais apres courant`() {
        val today = LocalDate.of(2026, 12, 13)
        assertEquals(
            LocalDate.of(2026, 11, 1),
            shiftPeriodAnchor(
                Period.MONTH, LocalDate.of(2026, 12, 1), -1,
            ),
        )
        assertEquals(
            LocalDate.of(2025, 1, 1),
            shiftPeriodAnchor(
                Period.YEAR, LocalDate.of(2026, 1, 1), -1,
            ),
        )
        // Futur borné à la période courante.
        assertEquals(
            LocalDate.of(2026, 12, 1),
            clampPeriodAnchor(
                Period.MONTH, LocalDate.of(2027, 3, 15), today,
            ),
        )
        assertEquals(
            LocalDate.of(2026, 1, 1),
            clampPeriodAnchor(
                Period.YEAR, LocalDate.of(2027, 1, 1), today,
            ),
        )
        assertEquals(
            today,
            clampPeriodAnchor(Period.DAY, today.plusDays(3), today),
        )
        assertTrue(
            isCurrentPeriod(
                Period.MONTH, LocalDate.of(2026, 12, 1), today,
            ),
        )
        assertFalse(
            isCurrentPeriod(
                Period.MONTH, LocalDate.of(2026, 11, 1), today,
            ),
        )
        assertEquals(
            LocalDate.of(2026, 12, 1),
            normalizePeriodAnchor(
                Period.MONTH, LocalDate.of(2026, 12, 13),
            ),
        )
    }

    @Test
    fun `courbe layoutPower jour passe series et SOC`() {
        val zone = ZoneId.of("Europe/Paris")
        val date = LocalDate.of(2026, 12, 12)
        val layout = parse(
            """
            {"data": {"data": [
              {"time": "2026-12-12 00:00:00", "power": 0,
               "battery_power": -400, "ev_power": 0,
               "consumption": 450, "grid_power": 50,
               "battery_soc": 36},
              {"time": "2026-12-12 13:00:00", "power": 1600,
               "battery_power": 900, "ev_power": 0,
               "consumption": 600, "grid_power": -100,
               "battery_soc": 80},
              {"time": "2026-12-12 19:00:00", "power": 0,
               "battery_power": -700, "ev_power": 0,
               "consumption": 800, "grid_power": 100,
               "battery_soc": 55,
               "extra": [{"pv": "CT2", "deviceSn": "X",
                          "dataVal": 12}]}
            ]}}
            """.trimIndent(),
        )
        val curve = IzyParser.parseLayoutCurve(layout, date, zone)
        assertTrue(curve.hasData)
        assertTrue(curve.hasSoc)
        assertEquals(3, curve.points.size)
        assertEquals(1600.0, curve.points[1].pvW!!, 0.001)
        assertEquals(-400.0, curve.points[0].batteryW!!, 0.001)
        assertEquals(36.0, curve.points[0].socPercent!!, 0.001)
        assertEquals(
            "13:00",
            java.time.Instant.ofEpochMilli(curve.points[1].atMs)
                .atZone(zone)
                .format(
                    java.time.format.DateTimeFormatter
                        .ofPattern("HH:mm"),
                ),
        )
    }

    @Test
    fun `courbe layoutPower valeurs kW converties et vide honnete`() {
        val zone = ZoneId.of("Europe/Paris")
        val date = LocalDate.of(2026, 12, 12)
        val layoutKw = parse(
            """
            {"data": {"data": [
              {"time": "12:00", "power": 1.6, "battery_power": 0.9,
               "consumption": 0.6, "grid_power": -0.1,
               "battery_soc": 80}
            ]}}
            """.trimIndent(),
        )
        val curve = IzyParser.parseLayoutCurve(layoutKw, date, zone)
        assertEquals(1600.0, curve.points[0].pvW!!, 0.001)
        assertEquals(80.0, curve.points[0].socPercent!!, 0.001)
        val empty = IzyParser.parseLayoutCurve(
            parse("""{"data": {"data": []}}"""), date, zone,
        )
        assertFalse(empty.hasData)
        assertFalse(
            IzyParser.parseLayoutCurve(null, date, zone).hasData,
        )
    }

    // --- boutons stats par appareil / compteur (v0.3.12) ---

    @Test
    fun `selection stats bascule et persistance aller retour`() {
        val start = fr.sos82.isycloudbuddy.domain
            .DEFAULT_STATS_SELECTION
        val withTitan = fr.sos82.isycloudbuddy.domain
            .toggleStatsSelection(start, "device:11")
        assertTrue("device:11" in withTitan)
        assertTrue("meter:isypower" in withTitan)
        val without = fr.sos82.isycloudbuddy.domain
            .toggleStatsSelection(withTitan, "device:11")
        assertEquals(start, without)
        val encoded = fr.sos82.isycloudbuddy.domain
            .encodeStatsSelection(withTitan + "pv:deye-1")
        assertEquals(
            withTitan + "pv:deye-1",
            fr.sos82.isycloudbuddy.domain
                .decodeStatsSelection(encoded),
        )
        // Jamais réglé = null (défauts), réglé vide = ensemble vide.
        assertNull(
            fr.sos82.isycloudbuddy.domain.decodeStatsSelection(null),
        )
        assertEquals(
            emptySet<String>(),
            fr.sos82.isycloudbuddy.domain.decodeStatsSelection(""),
        )
    }

    @Test
    fun `comparaison compteurs ecarts face au compteur qui fait foi`() {
        val rows = fr.sos82.isycloudbuddy.domain
            .meterComparisonWithGaps(
                listOf(
                    fr.sos82.isycloudbuddy.domain.MeterCompareRow(
                        key = "meter:isypower",
                        label = "Isypower",
                        sourceLabel = "cloud lu",
                        importKwh = 7.63,
                        exportKwh = 0.19,
                    ),
                    fr.sos82.isycloudbuddy.domain.MeterCompareRow(
                        key = "meter:shelly-1",
                        label = "Shelly",
                        sourceLabel = "local lu",
                        importKwh = 7.80,
                        exportKwh = 0.21,
                    ),
                    fr.sos82.isycloudbuddy.domain.MeterCompareRow(
                        key = "meter:mr1-1",
                        label = "MR1",
                        sourceLabel = "MR1",
                        note = "Pas d'historique ce jour-là.",
                    ),
                ),
                authorityKey = "meter:shelly-1",
            )
        // Shelly fait foi : écart nul, marqué.
        assertTrue(rows[1].isAuthority)
        assertEquals(0.0, rows[1].gapImportKwh!!, 0.001)
        // Isypower : 7,63 − 7,80 = −0,17 ; 0,19 − 0,21 = −0,02.
        assertEquals(-0.17, rows[0].gapImportKwh!!, 0.001)
        assertEquals(-0.02, rows[0].gapExportKwh!!, 0.001)
        // Sans valeur : écart null, pas de zéro inventé.
        assertNull(rows[2].gapImportKwh)
        assertNull(rows[2].importKwh)
    }

    @Test
    fun `stats par appareil composant date par serie`() {
        val component = parse(
            """{"pvData": [
              {"sn": "T1", "pv": "PV1", "pvPower": 130},
              {"sn": "T1", "pv": "PV2", "pvPower": 90},
              {"sn": "T2", "pv": "PV1", "pvPower": 90}
            ]}""",
        )
        val stats = IzyParser.parseDeviceDayStats(component, null)
        assertEquals(220.0, stats["T1"]!!.pvChainsW!!, 0.001)
        assertEquals(2, stats["T1"]!!.pvChainCount)
        assertEquals(90.0, stats["T2"]!!.pvChainsW!!, 0.001)
        // Pas de champ énergie : null honnête.
        assertNull(stats["T1"]!!.energyDayKwh)
    }

    // --- échelles des graphiques (v0.3.12) ---

    @Test
    fun `graduations amplitude faible pas 0,25 kW`() {
        val axis = fr.sos82.isycloudbuddy.domain.powerAxis(0.0, 800.0)
        assertEquals(250.0, axis.stepW, 0.001)
        assertEquals(0.0, axis.minW, 0.001)
        assertEquals(1000.0, axis.maxW, 0.001)
        assertEquals(
            listOf(0.0, 250.0, 500.0, 750.0, 1000.0), axis.ticksW,
        )
        assertEquals("0 kW", axis.labelW(0.0))
        assertEquals("0,5 kW", axis.labelW(500.0))
        assertEquals("1 kW", axis.labelW(1000.0))
    }

    @Test
    fun `graduations amplitude forte pas 1 kW`() {
        val axis = fr.sos82.isycloudbuddy.domain
            .powerAxis(0.0, 3600.0)
        assertEquals(1000.0, axis.stepW, 0.001)
        assertEquals(4000.0, axis.maxW, 0.001)
        assertEquals(
            listOf(0.0, 1000.0, 2000.0, 3000.0, 4000.0),
            axis.ticksW,
        )
    }

    @Test
    fun `graduations negatives batterie reseau zero inclus`() {
        // Capture officielle : max ~1,6 kW, batterie −2 kW.
        val axis = fr.sos82.isycloudbuddy.domain
            .powerAxis(-2000.0, 1600.0)
        assertEquals(1000.0, axis.stepW, 0.001)
        assertEquals(-2000.0, axis.minW, 0.001)
        assertEquals(2000.0, axis.maxW, 0.001)
        assertTrue(0.0 in axis.ticksW)
        assertEquals("-2 kW", axis.labelW(-2000.0))
        // Faible amplitude signée : pas 0,5 kW.
        val small = fr.sos82.isycloudbuddy.domain
            .powerAxis(-700.0, 900.0)
        assertEquals(500.0, small.stepW, 0.001)
        assertEquals(-1000.0, small.minW, 0.001)
        assertEquals(1000.0, small.maxW, 0.001)
        // Aucune valeur : axe par défaut lisible, pas de crash.
        val empty = fr.sos82.isycloudbuddy.domain.powerAxis(0.0, 0.0)
        assertTrue(empty.maxW > empty.minW)
        assertTrue(empty.ticksW.isNotEmpty())
    }

    // --- v0.3.14 : enveloppe, formes, diagnostic, cache ---

    @Test
    fun `rapport enveloppe code msg data jour passe affiche`() {
        val wrapped = parse(
            """{"code":0,"msg":"ok","data":$captureReport}""",
        )
        val report = IzyParser.parseCloudPeriodReport(
            wrapped, Period.DAY, "2026-12-12",
        )
        assertTrue(report.hasData)
        assertEquals(3.60, report.energy.productionKwh!!, 0.001)
        assertEquals(10.91, report.energy.consumptionKwh!!, 0.001)
        assertTrue("meter_energy_p" in report.fieldNames)
        assertTrue("total_consumption" in report.fieldNames)
    }

    @Test
    fun `layoutPower formes alternatives et SOC ventiles`() {
        val zone = ZoneId.of("Europe/Paris")
        val date = LocalDate.of(2026, 12, 12)
        // Racine tableau, SOC par batterie soc1/soc2.
        val rootArray = IzyParser.parseLayoutCurve(
            parse(
                """[{"time":"08:00","power":500,"soc1":40,"soc2":65},
                    {"time":"12:00","power":1500,"soc1":70,"soc2":90}]""",
            ),
            date, zone,
        )
        assertTrue(rootArray.hasData)
        assertEquals(2, rootArray.rowCount)
        assertEquals(
            40.0,
            rootArray.socSeriesByKey["batterie-1"]!![0].second, 0.001,
        )
        assertEquals(
            90.0,
            rootArray.socSeriesByKey["batterie-2"]!![1].second, 0.001,
        )
        assertTrue("soc1" in rootArray.fieldNames)
        // data.list et data.records.
        val listForm = IzyParser.parseLayoutCurve(
            parse(
                """{"code":0,"data":{"list":[
                    {"time":"09:00","power":800}]}}""",
            ),
            date, zone,
        )
        assertEquals(800.0, listForm.points[0].pvW!!, 0.001)
        val recordsForm = IzyParser.parseLayoutCurve(
            parse(
                """{"data":{"records":[
                    {"time":"10:00","power":900}]}}""",
            ),
            date, zone,
        )
        assertEquals(900.0, recordsForm.points[0].pvW!!, 0.001)
        // Sans SOC ventilé : aucune série inventée.
        assertTrue(listForm.socSeriesByKey.isEmpty())
    }

    @Test
    fun `diagnostic Expert sans identifiant ni valeur`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(captureReport), Period.DAY, "2026-12-12",
        )
        val curve = IzyParser.parseLayoutCurve(
            parse(
                """{"data":{"data":[
                    {"time":"12:00","power":1600}]}}""",
            ),
            LocalDate.of(2026, 12, 12), ZoneId.of("Europe/Paris"),
        )
        val diag = fr.sos82.isycloudbuddy.domain
            .cloudHistoryDiagnostic(
                Period.DAY, "2026-12-12", report, null, curve, null,
            )
        assertTrue(diag.contains("searchTime=2026-12-12"))
        assertTrue(diag.contains("état=terminé OK"))
        assertTrue(diag.contains("meter_energy_p"))
        assertTrue(diag.contains("lignes=1"))
        assertTrue(diag.contains("racine=data:objet"))
        // Aucune valeur de télémétrie de la fixture.
        assertFalse(diag.contains("7.63"))
        assertFalse(diag.contains("10.91"))
        assertFalse(diag.contains("1600"))
    }

    @Test
    fun `cache vide non fige et relecture forcee`() {
        val usable = ::cloudCacheUsable
        val t0 = 1_000_000L
        // Succès : conservé pour la session.
        assertTrue(usable(true, t0, t0 + 3_600_000L, false))
        // Vide récent : pas de relecture immédiate en boucle.
        assertTrue(usable(false, t0, t0 + 30_000L, false))
        // Vide après le TTL : relu, jamais figé.
        assertFalse(
            usable(
                false, t0,
                t0 + fr.sos82.isycloudbuddy.domain
                    .EMPTY_CACHE_TTL_MS + 1, false,
            ),
        )
        // Demande explicite : toujours relu, même un succès.
        assertFalse(usable(true, t0, t0, true))
        assertFalse(usable(false, t0, t0, true))
    }

    @Test
    fun `changement de date searchTime du nouvel appel`() {
        // Le déclenchement UI relance sur (période, ancre) ; ici le
        // contrat domaine : chaque ancre donne sa searchTime.
        val day1 = LocalDate.of(2026, 12, 12)
        val day2 = LocalDate.of(2026, 12, 11)
        assertEquals("2026-12-12", cloudSearchTime(Period.DAY, day1))
        assertEquals("2026-12-11", cloudSearchTime(Period.DAY, day2))
        assertEquals(
            "2026-11",
            cloudSearchTime(Period.MONTH, day1.minusMonths(1)),
        )
        assertEquals(
            "2025", cloudSearchTime(Period.YEAR, day1.minusYears(1)),
        )
    }

    @Test
    fun `courbe extra only series lues par canal pv`() {
        val curve = IzyParser.parseLayoutCurve(
            parse(
                """{"code":0,"msg":"ok","data":{"data":[
                  {"time":"10:00","extra":[
                    {"pv":"PV1","deviceSn":"SERIESECRETE123456","dataVal":600},
                    {"pv":"PV2","deviceSn":"SERIESECRETE123456","dataVal":400},
                    {"pv":"CT2","deviceSn":"AUTRESERIE987654","dataVal":-200},
                    {"pv":"SOC1","deviceSn":"SERIESECRETE123456","dataVal":55}]},
                  {"time":"11:00","extra":[
                    {"pv":"PV1","deviceSn":"SERIESECRETE123456","dataVal":900},
                    {"pv":"battery_power","deviceSn":"X","dataVal":300},
                    {"pv":"SOC1","deviceSn":"SERIESECRETE123456","dataVal":60}]}
                ]}}""",
            ),
            LocalDate.of(2026, 12, 12), ZoneId.of("Europe/Paris"),
        )
        assertTrue(curve.hasData)
        // PV = PV1 + PV2 = 600 + 400 = 1000 W ; CT2 = réseau -200.
        assertEquals(1000.0, curve.points[0].pvW!!, 0.001)
        assertEquals(-200.0, curve.points[0].gridW!!, 0.001)
        assertEquals(55.0, curve.points[0].socPercent!!, 0.001)
        assertEquals(
            55.0, curve.socSeriesByKey["batterie-1"]!![0].second, 0.001,
        )
        assertEquals(300.0, curve.points[1].batteryW!!, 0.001)
        // Forme : canaux nommés, aucune série, aucune valeur.
        val shape = curve.shape!!
        assertEquals("0", shape.code)
        assertEquals("ok", shape.msg)
        assertTrue("PV1" in shape.extraPvNames)
        assertTrue("CT2" in shape.extraPvNames)
        assertEquals("chaîne", shape.extraKeys["deviceSn"])
        val diag = fr.sos82.isycloudbuddy.domain
            .cloudHistoryDiagnostic(
                Period.DAY, "2026-12-12", null, null, curve, null,
                reportState = "jamais lancé",
                curveState = "terminé OK",
            )
        assertFalse(diag.contains("SERIESECRETE"))
        assertFalse(diag.contains("123456"))
        assertFalse(diag.contains("1000"))
        assertTrue(diag.contains("pvExtra="))
        assertTrue(diag.contains("état=jamais lancé"))
    }

    @Test
    fun `courbe colonnes paralleles et series paires`() {
        val columns = IzyParser.parseLayoutCurve(
            parse(
                """{"code":0,"data":{"time":["09:00","10:00"],
                  "power":[800,1200],"grid_power":[-100,50],
                  "soc":[40,45]}}""",
            ),
            LocalDate.of(2026, 12, 12), ZoneId.of("Europe/Paris"),
        )
        assertEquals(2, columns.points.size)
        assertEquals(1200.0, columns.points[1].pvW!!, 0.001)
        assertEquals(50.0, columns.points[1].gridW!!, 0.001)
        assertEquals(45.0, columns.points[1].socPercent!!, 0.001)
        val series = IzyParser.parseLayoutCurve(
            parse(
                """{"data":{"series":[
                  {"name":"Production solaire","data":[
                    ["09:00",700],["10:00",1100]]},
                  {"name":"Consommation","data":[300,350]}]}}""",
            ),
            LocalDate.of(2026, 12, 12), ZoneId.of("Europe/Paris"),
        )
        assertEquals(1100.0, series.points[1].pvW!!, 0.001)
        assertEquals(350.0, series.points[1].consumptionW!!, 0.001)
    }

    @Test
    fun `enveloppe code msg data forme diagnostic`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(
                """{"code":200,"msg":"success","data":{
                  "meter_energy_p":7.63,"total_consumption":10.91}}""",
            ),
            Period.DAY, "2026-12-12",
        )
        assertTrue(report.hasData)
        val shape = report.shape!!
        assertEquals("200", shape.code)
        assertEquals("success", shape.msg)
        assertEquals("nombre", shape.rootKeys["code"])
        assertEquals("objet", shape.dataKeys["meter_energy_p"]
            ?.let { "objet" } ?: shape.dataKeys["meter_energy_p"])
        assertEquals("nombre", shape.dataKeys["meter_energy_p"])
        val diag = fr.sos82.isycloudbuddy.domain
            .cloudHistoryDiagnostic(
                Period.DAY, "2026-12-12", report, null, null,
                "vide", reportState = "terminé OK",
                curveState = "terminé vide ou erreur",
            )
        assertTrue(diag.contains("code=200"))
        assertTrue(diag.contains("msg=«success»"))
        assertFalse(diag.contains("7.63"))
        assertFalse(diag.contains("10.91"))
    }

    @Test
    fun `etats chargement distincts et timeout`() {
        val state: (Boolean, Boolean, String?, Boolean, Long?, Long) -> String =
            ::cloudLoadState
        assertEquals(
            "jamais lancé",
            state(false, false, null, false, null, 100_000L),
        )
        assertEquals(
            "en cours depuis 7s",
            state(false, false, null, true, 93_000L, 100_000L),
        )
        assertEquals(
            "terminé OK",
            state(true, true, null, false, null, 100_000L),
        )
        assertEquals(
            "terminé vide ou erreur",
            state(true, false, "vide", false, null, 100_000L),
        )
        assertEquals(
            "erreur délai dépassé",
            state(
                true, false, "Délai dépassé (20 s)",
                false, null, 100_000L,
            ),
        )
        assertEquals(
            20_000L,
            fr.sos82.isycloudbuddy.domain.CLOUD_HISTORY_TIMEOUT_MS,
        )
    }

    @Test
    fun `source puissances du jour persistee et sans compte`() {
        val encode: (fr.sos82.isycloudbuddy.domain.DayCurveSource)
            -> String =
            { fr.sos82.isycloudbuddy.domain.encodeDayCurveSource(it) }
        val decode: (String?)
            -> fr.sos82.isycloudbuddy.domain.DayCurveSource =
            { fr.sos82.isycloudbuddy.domain.decodeDayCurveSource(it) }
        val effective: (
            fr.sos82.isycloudbuddy.domain.DayCurveSource, Boolean,
        ) -> fr.sos82.isycloudbuddy.domain.DayCurveSource =
            { src, avail ->
                fr.sos82.isycloudbuddy.domain
                    .effectiveDayCurveSource(src, avail)
            }
        val cloud =
            fr.sos82.isycloudbuddy.domain.DayCurveSource.CLOUD
        val local =
            fr.sos82.isycloudbuddy.domain.DayCurveSource.LOCAL
        // Aller-retour persistance.
        assertEquals(cloud, decode(encode(cloud)))
        assertEquals(local, decode(encode(local)))
        // Jamais réglé ou valeur inconnue : Local par défaut.
        assertEquals(local, decode(null))
        assertEquals(local, decode("nimporte"))
        // Avec compte : le choix est respecté.
        assertEquals(cloud, effective(cloud, true))
        assertEquals(local, effective(local, true))
        // Sans compte : Local fait foi, choix non effacé.
        assertEquals(local, effective(cloud, false))
    }

    @Test
    fun `cache courbe cloud jour courant expire a la cadence`() {
        val usable: (Boolean, Boolean, Long, Long, Int, Boolean)
            -> Boolean =
            { today, data, fetched, now, refresh, force ->
                fr.sos82.isycloudbuddy.domain
                    .cloudDayCurveCacheUsable(
                        today, data, fetched, now, refresh, force,
                    )
            }
        val t0 = 1_000_000L
        // Jour passé avec données : conservé (inchangé).
        assertTrue(usable(false, true, t0, t0 + 86_400_000L, 3, false))
        // Jour courant, cadence 3 min : frais puis périmé.
        assertTrue(usable(true, true, t0, t0 + 2 * 60_000L, 3, false))
        assertFalse(usable(true, true, t0, t0 + 3 * 60_000L, 3, false))
        // Cadence réglée plus longue respectée.
        assertTrue(usable(true, true, t0, t0 + 9 * 60_000L, 10, false))
        assertFalse(usable(true, true, t0, t0 + 10 * 60_000L, 10, false))
        // Plancher 3 min même si réglage aberrant.
        assertFalse(usable(true, true, t0, t0 + 3 * 60_000L, 1, false))
        // Vide du jour courant : TTL court, jamais figé.
        assertTrue(usable(true, false, t0, t0 + 60_000L, 3, false))
        assertFalse(
            usable(
                true, false, t0,
                t0 + fr.sos82.isycloudbuddy.domain
                    .EMPTY_CACHE_TTL_MS + 1, 3, false,
            ),
        )
        // Relecture forcée : toujours relue.
        assertFalse(usable(true, true, t0, t0, 3, true))
        assertFalse(usable(false, true, t0, t0, 3, true))
    }
}
