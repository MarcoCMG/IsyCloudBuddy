package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.IsyMeterWiring
import fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings
import fr.sos82.isycloudbuddy.domain.ProbeRole
import fr.sos82.isycloudbuddy.domain.decodeSmartMeterSettings
import fr.sos82.isycloudbuddy.domain.encodeSmartMeterSettings
import fr.sos82.isycloudbuddy.domain.integrateSignedKwh
import fr.sos82.isycloudbuddy.domain.smartMeterChannelLabel
import fr.sos82.isycloudbuddy.domain.smartMeterGridW
import fr.sos82.isycloudbuddy.domain.smartMeterProbeSeries
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** v0.3.48-dev : Smart Meter Isypower mono/tri, rôles sondes. */
class V0348Test {

    private val mono = IsySmartMeterSettings(
        wiring = IsyMeterWiring.MONO,
    )
    private val tri = IsySmartMeterSettings(
        wiring = IsyMeterWiring.TRI,
    )

    @Test
    fun nonRegleComportementHistorique() {
        // Somme des pinces lues, comme la v0.3.47.
        val grid = smartMeterGridW(
            mapOf("ct2" to 500.0, "ct3" to -200.0), 0.0,
            IsySmartMeterSettings(),
        )
        assertEquals(300.0, grid!!, 0.001)
        assertTrue(
            smartMeterProbeSeries(
                mapOf("ct2" to 500.0),
                IsySmartMeterSettings(),
            ).isEmpty(),
        )
        assertEquals(
            "ct2",
            smartMeterChannelLabel(
                "ct2", IsySmartMeterSettings(),
            ),
        )
    }

    @Test
    fun monoReseauSondeASeuleProductionBCNommee() {
        // A Linky import 400, B production 900, C production
        // 600 : réseau = 400, jamais 400+900+600 ni 900+600.
        val channels = mapOf(
            "ct1" to 400.0, "ct2" to 900.0, "ct3" to 600.0,
        )
        assertEquals(
            400.0,
            smartMeterGridW(channels, 0.0, mono)!!, 0.001,
        )
        val series = smartMeterProbeSeries(channels, mono)
        assertEquals(900.0, series["prodSondeB"]!!, 0.001)
        assertEquals(600.0, series["prodSondeC"]!!, 0.001)
        assertEquals(
            "Sonde A · Linky (réseau)",
            smartMeterChannelLabel("ct1", mono),
        )
        assertEquals(
            "Sonde B · production",
            smartMeterChannelLabel("ct2", mono),
        )
    }

    @Test
    fun monoSansCt1RepliChampDirectEtSondeNonUtilisee() {
        // Courbe cloud mono réelle : ct2/ct3 seuls dans extra,
        // comptage Linky dans le champ direct.
        val channels = mapOf("ct2" to 900.0, "ct3" to 600.0)
        assertEquals(
            -250.0,
            smartMeterGridW(channels, -250.0, mono)!!, 0.001,
        )
        val cOff = mono.copy(roleC = ProbeRole.UNUSED)
        val series = smartMeterProbeSeries(channels, cOff)
        assertTrue("prodSondeB" in series)
        assertTrue("prodSondeC" !in series)
        assertEquals(
            "Sonde C · non utilisée",
            smartMeterChannelLabel("ct3", cOff),
        )
    }

    @Test
    fun triReseauSommePhasesEtDetail() {
        // L1 1000 + L2 500 + L3 -200 = 1300 import.
        val channels = mapOf(
            "ct1" to 1000.0, "ct2" to 500.0, "ct3" to -200.0,
        )
        assertEquals(
            1300.0,
            smartMeterGridW(channels, 0.0, tri)!!, 0.001,
        )
        val series = smartMeterProbeSeries(channels, tri)
        assertEquals(1000.0, series["phaseL1"]!!, 0.001)
        assertEquals(500.0, series["phaseL2"]!!, 0.001)
        assertEquals(-200.0, series["phaseL3"]!!, 0.001)
        assertEquals(
            "Phase L2 (sonde B)",
            smartMeterChannelLabel("ct2", tri),
        )
    }

    @Test
    fun energieJourParPhaseIntegree() {
        // L1 : 1000 W import pendant 1 h = 1,0 kWh import.
        // Puis -500 W pendant 1 h = 0,5 kWh export.
        val t0 = 0L
        val values = listOf(
            t0 to 1000.0,
            t0 + 3_600_000L to 1000.0,
        )
        // Trou > 45 min ignoré : deux segments séparés.
        val (imp, exp) = integrateSignedKwh(
            listOf(
                t0 to 1000.0,
                t0 + 1_800_000L to 1000.0,
                t0 + 3_600_000L to 1000.0,
            ),
        )
        assertEquals(1.0, imp, 0.001)
        assertEquals(0.0, exp, 0.001)
        val (imp2, exp2) = integrateSignedKwh(
            listOf(
                t0 to -500.0,
                t0 + 1_800_000L to -500.0,
                t0 + 3_600_000L to -500.0,
            ),
        )
        assertEquals(0.0, imp2, 0.001)
        assertEquals(0.5, exp2, 0.001)
        assertTrue(values.size == 2)
    }

    @Test
    fun reglageAllerRetour() {
        val s = mono.copy(roleC = ProbeRole.UNUSED)
        assertEquals(s, decodeSmartMeterSettings(
            encodeSmartMeterSettings(s),
        ))
        assertEquals(
            IsySmartMeterSettings(),
            decodeSmartMeterSettings(null),
        )
        assertEquals(
            IsySmartMeterSettings(),
            decodeSmartMeterSettings("n'importe quoi"),
        )
    }

    @Test
    fun courbeCloudCanauxBrutsConserves() {
        val json = Json.parseToJsonElement(
            """{"code":200,"data":{"data":[
              {"time":"08:00","val":0,"grid_power":400.0,"extra":[
                {"pv":"pv1","dataVal":800.0},
                {"pv":"ct2","dataVal":900.0},
                {"pv":"ct3","dataVal":600.0}]}
            ],"key":"power","name":"Puissance","unit":"W"}}""",
        )
        val curve = IzyParser.parseLayoutCurve(
            json, LocalDate.of(2026, 12, 15),
            ZoneId.of("Europe/Paris"),
        )
        val pt = curve.points.single()
        assertEquals(900.0, pt.channelsW["ct2"]!!, 0.001)
        assertEquals(600.0, pt.channelsW["ct3"]!!, 0.001)
        assertEquals(400.0, pt.directGridW!!, 0.001)
        // En mono réglé : réseau Linky 400, production B/C
        // nommée hors PV (pv reste 800, pas 800+900+600).
        assertEquals(
            400.0,
            smartMeterGridW(
                pt.channelsW, pt.directGridW, mono,
            )!!, 0.001,
        )
        assertEquals(800.0, pt.pvW!!, 0.001)
    }
}
