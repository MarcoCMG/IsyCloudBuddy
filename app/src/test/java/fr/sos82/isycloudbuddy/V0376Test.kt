package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DeviceAlertLevel
import fr.sos82.isycloudbuddy.domain.PvSimpleState
import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import fr.sos82.isycloudbuddy.domain.deviceAlertLevel
import fr.sos82.isycloudbuddy.domain.lastReadingLabel
import fr.sos82.isycloudbuddy.domain.pvSimpleAlertLevel
import fr.sos82.isycloudbuddy.domain.pvSimpleAlertSubtitle
import fr.sos82.isycloudbuddy.domain.pvSimpleState
import fr.sos82.isycloudbuddy.domain.wifiRssiLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.3.76-dev : Appareils Simple compact, couleur d'alerte,
 * valeur Wi-Fi, Deye hors ligne explicite sans invention.
 */
class V0376Test {

    @Test
    fun alerteHorsLigneEtMiseAJour() {
        assertEquals(
            DeviceAlertLevel.ERROR,
            deviceAlertLevel(onlineState = 0, upgradeAvailable = false),
        )
        assertEquals(
            DeviceAlertLevel.WARNING,
            deviceAlertLevel(onlineState = 1, upgradeAvailable = true),
        )
        assertEquals(
            DeviceAlertLevel.NONE,
            deviceAlertLevel(onlineState = 1, upgradeAvailable = false),
        )
        // Hors ligne prime sur la mise à jour.
        assertEquals(
            DeviceAlertLevel.ERROR,
            deviceAlertLevel(onlineState = 0, upgradeAvailable = true),
        )
    }

    @Test
    fun valeurWifiSeulementSiPlausible() {
        assertEquals("-58 dBm", wifiRssiLabel(-58.4))
        assertEquals("-63 dBm", wifiRssiLabel(-62.6))
        assertNull(wifiRssiLabel(null))
        // 0 ou positif = non remonté, jamais une mesure affichée.
        assertNull(wifiRssiLabel(0.0))
        assertNull(wifiRssiLabel(12.0))
        assertNull(wifiRssiLabel(-200.0))
    }

    @Test
    fun deyeHorsLigneExplicite() {
        val state = pvSimpleState(
            enabled = true,
            hasData = true,
            error = "logger injoignable",
            inverterCount = 0,
        )
        assertEquals(PvSimpleState.OFFLINE, state)
        assertEquals(DeviceAlertLevel.ERROR, pvSimpleAlertLevel(state))
        assertEquals(
            "Deye · Solarman local · Hors ligne · " +
                "dernière lecture 18:42",
            pvSimpleAlertSubtitle(
                "Deye · Solarman local", state, 1_700_000_000_000L, "18:42",
            ),
        )
    }

    @Test
    fun boutonLedUniqueBasculeSelonEtatLu() {
        // Allumées -> proposer d'éteindre (jamais de 50 % Titan).
        assertEquals(0, TitanLed.toggleTarget(TitanLedMode.ON, null))
        assertEquals(
            "Éteindre les LED",
            TitanLed.buttonText(TitanLedMode.ON, null, null),
        )
        // Éteintes -> proposer d'allumer, texte corrigé.
        assertEquals(1, TitanLed.toggleTarget(TitanLedMode.OFF, null))
        assertEquals(
            "Allumer les LED",
            TitanLed.buttonText(TitanLedMode.OFF, null, null),
        )
        // Non remonté : dernière commande, sinon allumer.
        assertEquals(1, TitanLed.toggleTarget(null, null))
        assertEquals(0, TitanLed.toggleTarget(null, 1))
        assertEquals(1, TitanLed.toggleTarget(null, 0))
        // En cours : libellé honnête, confirmation nommée.
        assertEquals(
            "LED : en cours…",
            TitanLed.buttonText(TitanLedMode.OFF, null, 1),
        )
        assertEquals("Allumer les LED", TitanLed.confirmTitle(1))
        assertEquals("Éteindre les LED", TitanLed.confirmTitle(0))
    }

    @Test
    fun aucuneLectureConnueSansInvention() {
        assertEquals(
            "aucune lecture connue",
            lastReadingLabel(0L, "18:42"),
        )
        assertEquals(
            PvSimpleState.NO_DATA,
            pvSimpleState(
                enabled = true, hasData = false,
                error = null, inverterCount = 0,
            ),
        )
        assertEquals(
            PvSimpleState.INACTIVE,
            pvSimpleState(
                enabled = false, hasData = true,
                error = "x", inverterCount = 2,
            ),
        )
        assertEquals(
            PvSimpleState.OK,
            pvSimpleState(
                enabled = true, hasData = true,
                error = null, inverterCount = 1,
            ),
        )
    }
}
