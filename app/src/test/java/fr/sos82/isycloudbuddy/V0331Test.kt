package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.provider.isypower.IzyParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.31 : diagnostic Expert « forme seule » de device/cmd
 * (plan §9). Clés et types récursifs, aucune valeur, aucun
 * numéro de série, clés ressemblant à un identifiant écartées.
 */
class V0331Test {

    private fun parse(text: String): JsonElement =
        Json.parseToJsonElement(text)

    @Test
    fun `forme seule cles et types sans aucune valeur`() {
        val cmd = parse(
            """{"code":0,"msg":"ok-secret","data":{
              "min_soc":10,"hasMeter":true,
              "mode":{"ctr_mode":2},
              "manual":{"mode":1,"power":800},
              "calendar":{"periods":[
                {"start":"22:00","end":"06:00","act":1,
                 "power":1000,"endSoc":100},
                {"start":"06:00","end":"07:00","act":2,
                 "power":200,"endSoc":20}]},
              "sn":"FAKE123456789",
              "12345678901":{"nested":42}
            }}"""
        )
        val shape = IzyParser.batteryCmdShape(cmd)!!
        // Les clés, y compris inconnues et imbriquées, sont là.
        assertTrue(shape.contains("racine.data.mode.ctr_mode : nombre"))
        assertTrue(shape.contains("racine.data.hasMeter : booléen"))
        assertTrue(shape.contains("racine.data.sn : chaîne"))
        assertTrue(
            shape.contains(
                "racine.data.calendar.periods : tableau (2 éléments)"
            )
        )
        assertTrue(
            shape.contains(
                "racine.data.calendar.periods[].start : chaîne"
            )
        )
        assertTrue(
            shape.contains(
                "racine.data.calendar.periods[].power : nombre"
            )
        )
        // Aucune valeur, aucun identifiant.
        assertFalse(shape.contains("ok-secret"))
        assertFalse(shape.contains("FAKE123456789"))
        assertFalse(shape.contains("22:00"))
        assertFalse(shape.contains("1000"))
        assertFalse(shape.contains("12345678901"))
        // parseBatteryCmd conserve la forme à côté des champs lus.
        val parsed = IzyParser.parseBatteryCmd(cmd, clusterMode = 1002)!!
        assertEquals(2, parsed.controlMode)
        assertEquals(shape, parsed.cmdShape)
    }

    @Test
    fun `forme seule reponse absente ou sans data`() {
        assertNull(IzyParser.batteryCmdShape(null))
        assertNull(IzyParser.batteryCmdShape(parse("""[1,2]""")))
        // Sans objet data, le comportement existant est inchangé :
        // pas de BatteryCmd, donc pas de contrôles proposés.
        assertNull(
            IzyParser.parseBatteryCmd(
                parse("""{"code":0}"""), clusterMode = 1002,
            )
        )
    }
}
