package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.F1atbDayBaseline
import fr.sos82.isycloudbuddy.domain.classifyF1atb
import fr.sos82.isycloudbuddy.domain.f1atbConfigWithActionField
import fr.sos82.isycloudbuddy.domain.f1atbOpeningForWatts
import fr.sos82.isycloudbuddy.domain.f1atbTodayEnergy
import fr.sos82.isycloudbuddy.domain.f1atbWaveformLabel
import fr.sos82.isycloudbuddy.domain.parseF1atbActions
import fr.sos82.isycloudbuddy.domain.parseF1atbConfig
import fr.sos82.isycloudbuddy.domain.parseF1atbMeasures
import fr.sos82.isycloudbuddy.domain.parseF1atbSystem
import fr.sos82.isycloudbuddy.domain.visibleModuleNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Routeur F1ATB (v0.3.30) : fixtures construites depuis le code
 * de l'intégration de WillSpecIm (MIT) — /ajax_* en texte
 * délimité GS/RS/US, /ParaFixe en JSON à préserver.
 */
class F1atbTest {

    // RS = \u001E, GS = \u001D, US = \u001F
    private val ajaxData =
        "x\u001E2026-12-14 10:30:00\u001ESourceX\u001E\u001E\u001E" +
            "55.5|-127|23.0|-127" +
            "\u001D450\u001E0\u001E\u001E\u001E3200\u001E1500" +
            "\u001D1200\u001E\u001E\u001E\u001E5400\u001E\u001E1234567"

    private val etatActions =
        "10:30:00\u001DSourceX\u001D203.0.113.1\u001D2" +
            "\u001D0\u001EChauffe-eau\u001E65\u001E0" +
            "\u001D1\u001ERelais piscine\u001EOn\u001E720"

    private val paraFixe = """
        {"Routeur":"Routeur solaire","hostname":"RMS-ESP32",
         "VersionStocke":"14.25","ChampInconnu":{"a":1},
         "Source_Temp0":"tempInt","nomTemperature0":"Chauffe-eau",
         "Source_Temp1":"tempNo","nomTemperature1":"",
         "Actions":[
           {"Actif":1,"ForceOuvre":80,
            "Periodes":[{"Vmax":90},{"Vmax":90}]},
           {"Actif":0,"ForceOuvre":100,
            "Periodes":[{"Vmax":100}]}]}
    """.trimIndent()

    @Test
    fun measuresParsees() {
        val m = parseF1atbMeasures(ajaxData)!!
        assertEquals(1200.0, m.routedPowerW!!, 0.001)
        assertEquals(450.0, m.gridImportW!!, 0.001)
        assertEquals(0.0, m.gridExportW!!, 0.001)
        // Compteur cumulé à vie lu ; le journalier firmware
        // (5400 Wh, sur-compté après coupure) n'est pas exposé.
        assertEquals(1234567.0, m.routedTotalWh!!, 0.001)
        assertEquals(listOf(55.5, null, 23.0, null), m.temperatures)
    }

    @Test
    fun measuresIllisibles() {
        assertNull(parseF1atbMeasures("<html>pas un routeur</html>"))
        assertNull(classifyF1atb("<html>box</html>"))
        assertNotNull(classifyF1atb(ajaxData))
    }

    @Test
    fun actionsActivesSeulement() {
        val actions = parseF1atbActions(etatActions)
        assertEquals(2, actions.size)
        assertEquals(0, actions[0].index)
        assertTrue(actions[0].isTriac)
        assertEquals("Chauffe-eau", actions[0].displayName)
        assertEquals(65, actions[0].openingPercent)
        assertEquals(0, actions[0].forceMinutesSigned)
        assertEquals(100, actions[1].openingPercent)
        assertEquals(720, actions[1].forceMinutesSigned)
        // Arrêt forcé + enregistrement tronqué ignoré.
        val arret = parseF1atbActions(
            "t\u001Ds\u001Dip\u001D1" +
                "\u001D2\u001ECharge VE\u001EOff\u001E-30" +
                "\u001D3\u001ETronque",
        )
        assertEquals(1, arret.size)
        assertEquals(0, arret[0].openingPercent)
        assertEquals(-30, arret[0].forceMinutesSigned)
        // Aucune action active = liste vide, pas une erreur.
        assertTrue(
            parseF1atbActions("t\u001Ds\u001Dip\u001D0").isEmpty(),
        )
    }

    @Test
    fun systemeParse() {
        val system = parseF1atbSystem(
            "123.5\u001E\u001E-62\u001E\u001E\u001E\u001E\u001E" +
                "192.168.1.101\u001F192.168.1.1" +
                "\u001E\u001E\u001E\u001E\u001E\u001E180000\u001E150000",
        )
        assertEquals(123.5, system.uptimeHours!!, 0.001)
        assertEquals(-62.0, system.rssiDbm!!, 0.001)
        assertEquals("192.168.1.101", system.ip)
    }

    @Test
    fun configParsee() {
        val config = parseF1atbConfig(paraFixe)!!
        assertEquals("Routeur solaire", config.routerName)
        assertEquals("14.25", config.firmwareVersion)
        assertEquals(Triple(1, 80, 90), config.actionSettings[0])
        assertEquals(Triple(0, 100, 100), config.actionSettings[1])
        // Canal 0 configuré, canal 1 tempNo = absent.
        assertEquals(
            mapOf(0 to "Chauffe-eau"), config.temperatureChannels,
        )
        assertNull(parseF1atbConfig("pas du json"))
    }

    @Test
    fun ecriturePreserveLesChampsInconnus() {
        val config = parseF1atbConfig(paraFixe)!!
        val body = f1atbConfigWithActionField(
            config.root, 0, "ForceOuvre", 60,
        )
        // Document complet re-POSTé sur /ParaNew en text/plain
        // (vérifié dans le code du client HTTP), champs inconnus
        // préservés, seule l'action visée modifiée.
        assertTrue(body.contains("\"ChampInconnu\""))
        val relu = parseF1atbConfig(body)!!
        assertEquals(Triple(1, 60, 90), relu.actionSettings[0])
        assertEquals(Triple(0, 100, 100), relu.actionSettings[1])
        // Vmax écrit dans toutes les périodes.
        val vmax = f1atbConfigWithActionField(
            config.root, 0, "Vmax", 50,
        )
        assertEquals(
            2, vmax.split("\"Vmax\":50").size - 1,
        )
        assertEquals(
            Triple(1, 80, 50),
            parseF1atbConfig(vmax)!!.actionSettings[0],
        )
    }

    @Test
    fun formesOnde() {
        assertEquals("Inactif", f1atbWaveformLabel(0, triac = true))
        assertEquals(
            "Découpe sinus", f1atbWaveformLabel(1, triac = true),
        )
        assertEquals("On/Off", f1atbWaveformLabel(1, triac = false))
        assertEquals("Demi-sinus", f1atbWaveformLabel(5, triac = true))
        assertEquals(
            "Multi-sinus", f1atbWaveformLabel(2, triac = true),
        )
        assertEquals(
            "Train de sinus", f1atbWaveformLabel(3, triac = true),
        )
        assertEquals("PWM", f1atbWaveformLabel(4, triac = true))
        assertNull(f1atbWaveformLabel(9, triac = true))
        assertNull(f1atbWaveformLabel(null, triac = true))
    }

    @Test
    fun marcheForceeEnWatts() {
        // 1500 W sur un max calibré de 3000 W = 50 %.
        assertEquals(50, f1atbOpeningForWatts(1500, 3000))
        assertEquals(100, f1atbOpeningForWatts(5000, 3000))
        assertEquals(0, f1atbOpeningForWatts(0, 3000))
        assertEquals(0, f1atbOpeningForWatts(1000, 0))
    }

    @Test
    fun energieDuJourParDeltaDuCompteurLu() {
        // Premier jour : base prise maintenant, jour partiel 0.
        val (jour1, base1) = f1atbTodayEnergy(
            totalWh = 1_234_567.0, baseline = null,
            todayIso = "2026-12-14", nowMs = 1_000L,
        )
        assertEquals(0.0, jour1!!, 0.001)
        assertEquals(1_234_567.0, base1!!.totalWh, 0.001)
        // Plus tard le même jour : delta du compteur cumulé lu.
        val (jour2, base2) = f1atbTodayEnergy(
            totalWh = 1_237_067.0, baseline = base1,
            todayIso = "2026-12-14", nowMs = 2_000L,
        )
        assertEquals(2.5, jour2!!, 0.001)
        assertEquals(base1, base2)
        // Lendemain : re-base, pas de report de la veille.
        val (jour3, base3) = f1atbTodayEnergy(
            totalWh = 1_240_000.0, baseline = base1,
            todayIso = "2026-12-15", nowMs = 3_000L,
        )
        assertEquals(0.0, jour3!!, 0.001)
        assertEquals("2026-12-15", base3!!.dateIso)
        // Compteur reculé (reset) : re-base honnête.
        val (jour4, _) = f1atbTodayEnergy(
            totalWh = 10.0,
            baseline = F1atbDayBaseline("2026-12-14", 999.0, 1L),
            todayIso = "2026-12-14", nowMs = 4_000L,
        )
        assertEquals(0.0, jour4!!, 0.001)
        // Hors ligne : pas de valeur inventée.
        val (jour5, _) = f1atbTodayEnergy(
            totalWh = null, baseline = base1,
            todayIso = "2026-12-14", nowMs = 5_000L,
        )
        assertNull(jour5)
    }

    @Test
    fun moduleRouteurSeulementSiAjoute() {
        assertEquals(
            listOf("HOME", "PRODUCTION", "BILAN", "DEVICES"),
            visibleModuleNames(
                hasBattery = false, hasEvse = false,
                hasRouter = false,
            ),
        )
        assertEquals(
            listOf(
                "HOME", "PRODUCTION", "BATTERIES", "EVSE",
                "ROUTER", "BILAN", "DEVICES",
            ),
            visibleModuleNames(
                hasBattery = true, hasEvse = true,
                hasRouter = true,
            ),
        )
    }
}
