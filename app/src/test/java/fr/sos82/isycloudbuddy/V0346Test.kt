package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.TitanLed
import fr.sos82.isycloudbuddy.domain.TitanLedMode
import fr.sos82.isycloudbuddy.domain.UpgradeSnooze
import fr.sos82.isycloudbuddy.domain.parseTitanLed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json

/**
 * v0.3.46-dev : sélecteur LED 35005 retiré, état LED lu en
 * local (7171) affiché sur les boutons cloud, inconnu dit
 * honnêtement sans lecture locale.
 */
class V0346Test {

    @Test
    fun parsingEtatLedLocal() {
        assertEquals(TitanLedMode.OFF, parseTitanLed(0.0))
        assertEquals(TitanLedMode.ON, parseTitanLed(1.0))
        assertEquals(TitanLedMode.ON, parseTitanLed(2.0))
        assertNull(parseTitanLed(null))
        assertNull(parseTitanLed(3.0))
        assertNull(parseTitanLed(0.5))
    }

    @Test
    fun boutonBasculeSansMessageNi50Pourcent() {
        // État lu sur le bouton seul, allumé/éteint seulement :
        // le 50 % n'existe pas sur les Titan.
        assertEquals(
            "Éteindre les LED",
            TitanLed.buttonText(TitanLedMode.ON, null, null),
        )
        assertEquals(
            "Allumer les LED",
            TitanLed.buttonText(TitanLedMode.OFF, null, null),
        )
        assertTrue(
            !TitanLed.buttonText(TitanLedMode.ON, null, null)
                .contains("50"),
        )
    }

    @Test
    fun miseAJourFirmwareLueParAppareil() {
        // Forme lue en lecture seule (api/v3/device/upgrade) :
        // sn texte ou nombre, needUpgrade booléen ou 1/0.
        val upgrade = IzyParser.parseUpgradeBySerial(
            Json.parseToJsonElement(
                "{\"data\":[{\"sn\":\"FAKE1\"," +
                    "\"needUpgrade\":true}," +
                    "{\"sn\":12345,\"needUpgrade\":0}," +
                    "{\"sn\":\"FAKE2\",\"needUpgrade\":1}]}",
            ),
        )
        assertEquals(true, upgrade["FAKE1"])
        assertEquals(false, upgrade["12345"])
        assertEquals(true, upgrade["FAKE2"])
        assertTrue(
            IzyParser.parseUpgradeBySerial(null).isEmpty(),
        )
    }

    @Test
    fun oublierMiseAJourPourLaJournee() {
        val keys = setOf(UpgradeSnooze.key("2026-12-15", 42L))
        assertTrue(
            UpgradeSnooze.isSnoozed(keys, "2026-12-15", 42L),
        )
        // Le lendemain, l'alerte réapparaît si toujours vraie.
        assertTrue(
            !UpgradeSnooze.isSnoozed(keys, "2026-12-16", 42L),
        )
        // Un autre appareil n'est pas masqué.
        assertTrue(
            !UpgradeSnooze.isSnoozed(keys, "2026-12-15", 43L),
        )
        assertTrue(
            UpgradeSnooze.prune(keys, "2026-12-16").isEmpty(),
        )
    }

    @Test
    fun aucuneEcritureLedLocale35005() {
        // Le sélecteur 35005 reste retiré et non réessayé.
        // Depuis v0.3.78-dev, l'écriture locale LED passe
        // par le point 7265 de Khirale, jamais 35005.
        assertEquals(7171, TitanLed.READ_REGISTER)
        assertEquals(7265, TitanLed.WRITE_REGISTER_LOCAL)
        assertTrue(
            !TitanLed.localSetDataPath(1).contains("35005"),
        )
    }
}
