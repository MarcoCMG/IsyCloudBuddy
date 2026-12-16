package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.CloudDeleteVariant
import fr.sos82.isycloudbuddy.domain.CloudProgramApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.44 : suppression de programme cloud.
 * POST delete/{sn}/{index} refusé en réel (méthode
 * incorrecte) ; voie principale DELETE même chemin
 * corps vide, variantes Expert séparées jamais
 * enchaînées, aucun identifiant dans les textes.
 */
class V0344Test {

    @Test
    fun `voie principale DELETE sn index sans corps`() {
        val main = CloudDeleteVariant.MAIN
        assertEquals("DELETE", main.method)
        assertEquals(
            "/api/v2/deleteBatteryProgram/{sn}/{index}",
            main.template,
        )
        assertEquals(CloudProgramApi.DELETE_TEMPLATE, main.template)
        assertFalse(main.withIndexBody)
    }

    @Test
    fun `variantes expert distinctes et completes`() {
        val expert = CloudDeleteVariant.expert
        assertEquals(4, expert.size)
        assertFalse(expert.contains(CloudDeleteVariant.MAIN))
        assertEquals(
            listOf(
                "PUT" to
                    "/api/v2/deleteBatteryProgram/{sn}/{index}",
                "DELETE" to
                    "/api/v2/deleteBatteryProgram/{sn}",
                "POST" to
                    "/api/v2/deleteBatteryProgram/{sn}",
                "DELETE" to
                    "/api/v2/deleteBatteryProgram/{index}",
            ),
            expert.map { it.method to it.template },
        )
        // Corps {index} uniquement pour les formes
        // sans index dans le chemin, sauf delete/{index}.
        assertEquals(
            listOf(false, true, true, false),
            expert.map { it.withIndexBody },
        )
        // Aucune forme POST delete/{sn}/{index} refusée.
        assertFalse(
            CloudDeleteVariant.entries.any {
                it.method == "POST" &&
                    it.template.endsWith("/{index}")
            },
        )
    }

    @Test
    fun `corps index exact`() {
        assertEquals(
            "{\"index\":2}",
            CloudProgramApi.indexBody(2).toString(),
        )
        assertEquals(
            "{}",
            CloudProgramApi.emptyBody().toString(),
        )
    }

    @Test
    fun `confirmation nomme le programme sans identifiant`() {
        CloudDeleteVariant.entries.forEach { variant ->
            val text = variant.confirmation(
                "HC nuit + auto jour", "T1 99",
            )
            assertTrue(text.contains("HC nuit + auto jour"))
            assertTrue(text.contains("T1 99"))
            assertTrue(text.contains("définitive"))
            assertTrue(text.contains("Un seul envoi"))
            // Libellé sans numéro de série réel : seuls
            // les gabarits {sn}/{index} apparaissent.
            assertFalse(text.contains("123456789"))
            assertTrue(variant.label.contains("delete/"))
        }
    }
}
