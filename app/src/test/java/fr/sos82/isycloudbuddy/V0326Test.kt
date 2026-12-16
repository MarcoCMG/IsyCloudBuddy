package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.CloudPeriodReport
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.cloudDiagnosticExpandedByDefault
import fr.sos82.isycloudbuddy.domain.visibleModuleNames
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.26 : diagnostic Bilan jour passé replié quand tout
 * est OK, écart production expliqué hors périmètre, et
 * ordre des modules pour le glissement horizontal.
 * Chiffres de la capture terrain du 2026-12-14 (mercredi
 * 9 décembre 2026) : Production (lue) 1,50 ; vers la
 * maison 0,00 ; vers la batterie 4,30 ; vers le chargeur
 * 0,00 ; vers le réseau 0,21 ; somme 4,51 ; écart +3,01.
 */
class V0326Test {

    private fun parse(text: String) = Json.parseToJsonElement(text)

    private val capture9Dec = """
        {
          "energy": 1.50,
          "consumption": 0.00,
          "storage_in": 4.30,
          "ev": 0.00,
          "meter_energy_n": 0.21
        }
    """.trimIndent()

    @Test
    fun `ecart capture explique avec Titan DC`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(capture9Dec), Period.DAY, "2026-12-09",
        )
        // 0,00 + 4,30 + 0,00 + 0,21 = 4,51 ; 4,51 − 1,50 = +3,01.
        assertEquals(4.51, report.productionSplitKwh!!, 0.001)
        assertEquals(3.01, report.productionSplitGapKwh!!, 0.001)
        // +3,01 ≤ charge batterie 4,30 : compatible avec la
        // charge DC Titan hors Production lue.
        assertEquals(
            CloudPeriodReport.ProductionGapVerdict
                .EXPLAINED_OUT_OF_SCOPE,
            report.productionGapVerdict(hasTitanDc = true),
        )
    }

    @Test
    fun `ecart capture inexplique sans Titan DC`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(capture9Dec), Period.DAY, "2026-12-09",
        )
        assertEquals(
            CloudPeriodReport.ProductionGapVerdict.UNEXPLAINED,
            report.productionGapVerdict(hasTitanDc = false),
        )
    }

    @Test
    fun `ecart superieur a la charge reste inexplique`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(
                """{"energy": 1.0, "consumption": 0.0,
                    "storage_in": 1.0, "ev": 0.0,
                    "meter_energy_n": 5.0}""",
            ),
            Period.DAY, "2026-12-09",
        )
        // Somme 6,00, écart +5,00 > charge 1,00 : signalé.
        assertEquals(
            CloudPeriodReport.ProductionGapVerdict.UNEXPLAINED,
            report.productionGapVerdict(hasTitanDc = true),
        )
    }

    @Test
    fun `ecart negatif reste inexplique`() {
        val report = IzyParser.parseCloudPeriodReport(
            parse(
                """{"energy": 10.0, "consumption": 1.0,
                    "storage_in": 1.0, "ev": 0.0,
                    "meter_energy_n": 0.5}""",
            ),
            Period.DAY, "2026-12-09",
        )
        assertEquals(
            CloudPeriodReport.ProductionGapVerdict.UNEXPLAINED,
            report.productionGapVerdict(hasTitanDc = true),
        )
    }

    @Test
    fun `diagnostic replie quand rapport et courbe OK`() {
        // Le cas de la capture : OK des deux côtés, aucun
        // bloc déplié, quel que soit le jour.
        assertFalse(
            cloudDiagnosticExpandedByDefault(
                true, "terminé OK", true, "terminé OK",
            ),
        )
        // Erreur ou vide : déplié, repliable.
        assertTrue(
            cloudDiagnosticExpandedByDefault(
                true, "terminé vide ou erreur",
                true, "terminé OK",
            ),
        )
        assertTrue(
            cloudDiagnosticExpandedByDefault(
                true, "terminé OK", true, "terminé vide",
            ),
        )
    }

    @Test
    fun `ordre des modules avec et sans Borne`() {
        assertEquals(
            listOf(
                "HOME", "PRODUCTION", "BATTERIES", "EVSE",
                "BILAN", "DEVICES",
            ),
            visibleModuleNames(hasBattery = true, hasEvse = true),
        )
        assertEquals(
            listOf(
                "HOME", "PRODUCTION", "BATTERIES", "BILAN",
                "DEVICES",
            ),
            visibleModuleNames(hasBattery = true, hasEvse = false),
        )
        assertEquals(
            listOf("HOME", "PRODUCTION", "BILAN", "DEVICES"),
            visibleModuleNames(hasBattery = false, hasEvse = false),
        )
    }
}
