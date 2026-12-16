package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.ui.formatEnergyKwh
import fr.sos82.isycloudbuddy.ui.formatPowerCompactW
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.3.51-dev : prévision sous l'image Hero, valeurs entières. */
class V0351Test {

    @Test
    fun grossesValeursTesteurEntieres() {
        // Capture testeur : 28,1 / 55,3 kWh, pic 5,7 kW.
        assertEquals("28,1 kWh", formatEnergyKwh(28.1))
        assertEquals("55,3 kWh", formatEnergyKwh(55.3))
        assertEquals("5,7 kW", formatPowerCompactW(5700.0))
    }
}
