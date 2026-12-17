package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedRoute
import fr.sos82.isycloudbuddy.domain.TitanTransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.78-dev : commande LED locale prioritaire au point
 * 7265 (Khirale async_set_register_led + doc Indevolt
 * « Light Setting »), cloud seulement en repli ou en test
 * Expert indépendant. 35005, inefficace en v0.3.45-dev,
 * n'est pas réessayé.
 */
class V0378Test {

    @Test
    fun cheminLocalExact7265() {
        assertEquals(7265, TitanLed.WRITE_REGISTER_LOCAL)
        assertEquals(
            "/rpc/Indevolt.SetData?config=" +
                "{\"f\":16,\"t\":7265,\"v\":[1]}",
            TitanLed.localSetDataPath(1),
        )
        assertEquals(
            "/rpc/Indevolt.SetData?config=" +
                "{\"f\":16,\"t\":7265,\"v\":[0]}",
            TitanLed.localSetDataPath(0),
        )
        assertFalse(
            TitanLed.localSetDataPath(1).contains("35005"),
        )
    }

    @Test
    fun reponseSetDataResult() {
        assertEquals(
            true,
            TitanLed.parseLocalSetDataResult(
                "{\"result\":true}",
            ),
        )
        assertEquals(
            false,
            TitanLed.parseLocalSetDataResult(
                "{\"result\":false}",
            ),
        )
        assertNull(TitanLed.parseLocalSetDataResult("{}"))
        assertNull(TitanLed.parseLocalSetDataResult("ok"))
        assertNull(
            TitanLed.parseLocalSetDataResult(
                "{\"result\":\"oui\"}",
            ),
        )
    }

    @Test
    fun localPrioritaireSaufModeCloud() {
        assertTrue(
            TitanLed.autoUsesLocal(
                TitanTransportMode.AUTO, true,
            ),
        )
        assertTrue(
            TitanLed.autoUsesLocal(
                TitanTransportMode.LOCAL, true,
            ),
        )
        assertFalse(
            TitanLed.autoUsesLocal(
                TitanTransportMode.CLOUD, true,
            ),
        )
        assertFalse(
            TitanLed.autoUsesLocal(
                TitanTransportMode.AUTO, false,
            ),
        )
        assertFalse(TitanLed.autoUsesLocal(null, true))
    }

    @Test
    fun diagnosticDitLaVoieSansIdentifiant() {
        val local = TitanLed.diagnostic(
            target = 1,
            routeResponse =
                "local 7265 accepté (result true)",
            readings = listOf("éteintes", "allumées"),
            confirmed = true,
            localAvailable = true,
        )
        assertTrue(local.contains("voie : local 7265"))
        assertTrue(local.contains("état confirmé en local"))
        val fallback = TitanLed.diagnostic(
            target = 0,
            routeResponse = "local indisponible " +
                "(délai dépassé) → repli cloud accepté " +
                "(code 200)",
            readings = listOf("allumées"),
            confirmed = false,
            localAvailable = true,
        )
        assertTrue(fallback.contains("repli cloud"))
        assertTrue(
            TitanLedRoute.LOCAL_ONLY.label
                .contains("test Expert"),
        )
        assertTrue(
            TitanLedRoute.CLOUD_ONLY.label
                .contains("test Expert"),
        )
    }
}
