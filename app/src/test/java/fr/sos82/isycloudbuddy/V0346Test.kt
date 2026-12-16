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
        assertEquals(TitanLedMode.LOW_50, parseTitanLed(2.0))
        assertNull(parseTitanLed(null))
        assertNull(parseTitanLed(3.0))
        assertNull(parseTitanLed(0.5))
    }

    @Test
    fun textesEtatDistinctsEtHonnets() {
        assertTrue(
            TitanLed.currentText(TitanLedMode.ON)
                .contains("allumées (lu en local"),
        )
        assertTrue(
            TitanLed.currentText(TitanLedMode.OFF)
                .contains("éteintes (lu en local)"),
        )
        assertTrue(
            TitanLed.currentText(TitanLedMode.LOW_50)
                .contains("50 %"),
        )
        val inconnu = TitanLed.currentText(null)
        assertTrue(inconnu.contains("non remonté par le cloud"))
        assertTrue(inconnu.contains("mode local"))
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
    fun aucuneEcritureLedLocale() {
        // Le sélecteur 35005 est retiré : TitanLed ne porte
        // plus que la lecture 7171, aucun chemin SetData.
        assertEquals(7171, TitanLed.READ_REGISTER)
        val methodes = TitanLed::class.java.methods.map { it.name }
        assertTrue(methodes.none { it.contains("setData") })
        val champs = TitanLed::class.java.fields.map { it.name }
        assertTrue(champs.none { it.contains("WRITE") })
    }
}
