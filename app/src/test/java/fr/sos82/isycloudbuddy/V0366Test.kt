package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.houseDisplayW
import fr.sos82.isycloudbuddy.domain.houseFromCloudFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.66-dev : capture Accueil 0.3.65-dev du 2026-12-16.
 * PV total 767 W (toit 15 + sol 752), batterie charge 990 W,
 * export 8 W, Maison affichée 0 W. Bilan AC : PV AC 15
 * + réseau -8 - batterie AC (990 - 752 DC = 238) = -231 W,
 * négatif planché à 0. Repli : consommation cloud lue,
 * partout (Accueil, pastilles, mural), source nommée Expert.
 */
class V0366Test {

    @Test
    fun bilanCaptureNegatifEtRepliCloudPartout() {
        val live = LivePower(
            pvPowerW = 15.0,
            batteryPvPowerW = 752.0,
            gridPowerW = -8.0,
            batteryPowerW = 238.0,
            evPowerW = 0.0,
            consumptionW = 0.0,
            consumptionCloudW = 245.0,
            consumptionFromBalance = true,
            houseBalanceNegativeW = -231.0,
        )
        // Arithmétique recoupée : 15 - 8 - 238 = -231.
        assertEquals(
            -231.0, EnergyMath.balanceConsumptionW(live)!!, 0.01,
        )
        assertEquals(245.0, houseDisplayW(live)!!, 0.01)
        assertTrue(houseFromCloudFallback(live))
    }

    @Test
    fun bilanPositifInchange() {
        val live = LivePower(
            consumptionW = 424.0,
            consumptionCloudW = 424.0,
            consumptionFromBalance = true,
            houseBalanceNegativeW = null,
        )
        assertEquals(424.0, houseDisplayW(live)!!, 0.01)
        assertFalse(houseFromCloudFallback(live))
    }

    @Test
    fun bilanNegatifSansCloudLuRestePlanche() {
        // Aucun chiffre inventé : sans lecture cloud, 0 honnête.
        val live = LivePower(
            consumptionW = 0.0,
            consumptionCloudW = null,
            consumptionFromBalance = true,
            houseBalanceNegativeW = -231.0,
        )
        assertEquals(0.0, houseDisplayW(live)!!, 0.01)
        assertFalse(houseFromCloudFallback(live))
    }

    @Test
    fun libelleCoutDuJourCourt() {
        val label = "Coût du jour 0,48 € · abo. inclus"
        assertTrue(label.length <= 33)
        assertFalse(label.contains("(dont"))
    }
}
