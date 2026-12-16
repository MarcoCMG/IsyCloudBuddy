package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.balanceDirectionLabel
import fr.sos82.isycloudbuddy.domain.cloudDiagnosticExpandedByDefault
import fr.sos82.isycloudbuddy.domain.formatSignedEur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.18 : finitions d'après captures terrain v0.3.17 —
 * signes des coûts, résidu expliqué DC Titan. Données
 * synthétiques reprenant les chiffres des captures.
 */
class V0318Test {

    @Test
    fun `bilan net signe et libelle`() {
        // Capture période passée : coût 1,40, bilan -0,77.
        assertEquals("à payer", balanceDirectionLabel(-0.77))
        assertEquals(
            "en votre faveur", balanceDirectionLabel(0.50),
        )
        assertEquals("en votre faveur", balanceDirectionLabel(0.0))
        assertTrue(formatSignedEur(-0.77).startsWith("−0,77"))
        assertTrue(formatSignedEur(0.50).startsWith("+0,50"))
        assertTrue(formatSignedEur(-0.19).startsWith("−0,19"))
    }

    @Test
    fun `gains moins cout egal bilan signe`() {
        // Aujourd'hui capture : autoconso 0,77 + injection
        // 0,01 - coût 0,97 = -0,19 (à payer).
        val balance = 0.77 + 0.01 - 0.97
        assertEquals(-0.19, balance, 1e-9)
        assertEquals("à payer", balanceDirectionLabel(balance))
        // Période passée : gains 0,63 - coût 1,40 = -0,77.
        assertEquals(-0.77, 0.63 - 1.40, 1e-9)
    }

    private fun captureDay() = PeriodEnergy(
        productionKwh = 4.0,
        gridImportKwh = 4.8,
        gridExportKwh = 0.2,
        consumptionKwh = 5.1,
        batteryChargeKwh = 2.2,
        batteryDischargeKwh = 0.5,
        evKwh = 0.0,
    )

    @Test
    fun `residu positif Titan DC explique`() {
        // Capture : résidu +1,8/+1,9 kWh, panneaux Titan DC
        // présents, production 4,0 : expliqué, pas d'alerte.
        val energy = captureDay()
        val check = EnergyMath.periodCheck(energy)
        assertEquals(1.8, check.residualKwh!!, 1e-9)
        assertEquals(
            EnergyMath.ResidualVerdict.EXPLAINED_DC,
            EnergyMath.residualVerdict(check, energy, true),
        )
        // Sans panneaux Titan DC : incohérent, alerte gardée.
        assertEquals(
            EnergyMath.ResidualVerdict.INCOHERENT,
            EnergyMath.residualVerdict(check, energy, false),
        )
    }

    @Test
    fun `residu negatif ou incompatible reste alerte`() {
        val negative = captureDay().copy(consumptionKwh = 9.0)
        val negCheck = EnergyMath.periodCheck(negative)
        assertTrue(negCheck.residualKwh!! < 0)
        assertEquals(
            EnergyMath.ResidualVerdict.INCOHERENT,
            EnergyMath.residualVerdict(negCheck, negative, true),
        )
        // Résidu supérieur à la production : incompatible
        // avec la seule charge DC, alerte conservée.
        val huge = captureDay().copy(
            productionKwh = 1.0, gridImportKwh = 10.0,
        )
        val hugeCheck = EnergyMath.periodCheck(huge)
        assertTrue(hugeCheck.residualKwh!! > 1.0)
        assertEquals(
            EnergyMath.ResidualVerdict.INCOHERENT,
            EnergyMath.residualVerdict(hugeCheck, huge, true),
        )
    }

    @Test
    fun `residu coherent inchange`() {
        val energy = PeriodEnergy(
            productionKwh = 3.60,
            gridImportKwh = 7.63,
            gridExportKwh = 0.19,
            consumptionKwh = 10.91,
            batteryChargeKwh = 3.25,
            batteryDischargeKwh = 3.12,
            evKwh = 0.0,
        )
        val check = EnergyMath.periodCheck(energy)
        assertEquals(0.0, check.residualKwh!!, 1e-9)
        assertEquals(
            EnergyMath.ResidualVerdict.COHERENT,
            EnergyMath.residualVerdict(check, energy, true),
        )
    }

    @Test
    fun `diagnostic discret quand rapport et courbe OK`() {
        // Tous les jours précédents OK : aucun gros bloc.
        assertFalse(
            cloudDiagnosticExpandedByDefault(
                true, "terminé OK", true, "terminé OK",
            ),
        )
        // Courbe Production seule, OK : discret aussi.
        assertFalse(
            cloudDiagnosticExpandedByDefault(
                false, "jamais lancé", true, "terminé OK",
            ),
        )
        // Lecture en cours : discret, pas d'alerte prématurée.
        assertFalse(
            cloudDiagnosticExpandedByDefault(
                true, "en cours depuis 3s",
                true, "en cours depuis 3s",
            ),
        )
    }

    @Test
    fun `diagnostic deplie en erreur ou vide seulement`() {
        assertTrue(
            cloudDiagnosticExpandedByDefault(
                true, "terminé vide ou erreur",
                true, "terminé OK",
            ),
        )
        assertTrue(
            cloudDiagnosticExpandedByDefault(
                true, "terminé OK",
                true, "erreur délai dépassé",
            ),
        )
        assertTrue(
            cloudDiagnosticExpandedByDefault(
                false, "jamais lancé", true, "terminé vide",
            ),
        )
        // V0.3.26 : rapport et courbe OK = jamais déplié,
        // même avec un écart de recoupement (expliqué sur
        // la carte, pas dans le diagnostic).
        assertFalse(
            cloudDiagnosticExpandedByDefault(
                true, "terminé OK", true, "terminé OK",
            ),
        )
    }
}
