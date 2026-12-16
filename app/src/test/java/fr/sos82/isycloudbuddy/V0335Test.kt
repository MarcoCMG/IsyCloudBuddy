package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ScheduleProbe
import fr.sos82.isycloudbuddy.domain.ScheduleProbeAttempt
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.35 : sonde GET lecture seule des endpoints
 * programmes cloud (Expert). Aucun identifiant dans les
 * fixtures ; les chemins sont des modèles {sn}.
 */
class V0335Test {

    @Test
    fun `liste candidats bornee et documentee`() {
        val candidates = ScheduleProbe.CANDIDATES
        assertTrue(candidates.size in 10..18)
        assertEquals(candidates.size, candidates.toSet().size)
        candidates.forEach { template ->
            assertTrue(template.startsWith("/"))
            assertTrue(template.endsWith("/{sn}"))
        }
        // Familles de schémas connus présentes.
        assertTrue(
            candidates.any {
                it.startsWith("/api/v2/device/yz/battery/")
            },
        )
        assertTrue(
            candidates.any {
                it.startsWith("/izy/v2/battery/")
            },
        )
        // Les deux POST refusés sont sondés en GET aussi.
        assertTrue(
            "/api/v2/device/yz/battery/calendarV2/{sn}" in
                candidates,
        )
        assertTrue(
            "/api/v2/device/yz/battery/calendar/{sn}" in
                candidates,
        )
    }

    @Test
    fun `masquage du numero de serie`() {
        assertEquals(
            "/api/v2/device/yz/battery/schedule/…",
            ScheduleProbe.maskedPath(
                "/api/v2/device/yz/battery/schedule/{sn}",
            ),
        )
        val text = ScheduleProbe.resultText(
            listOf(
                ScheduleProbeAttempt(
                    template =
                        "/api/v2/device/yz/battery/" +
                            "schedule/{sn}",
                    httpCode = 404,
                    apiCode = null,
                    message = null,
                ),
            ),
        )
        assertFalse(text.contains("{sn}"))
        assertTrue(text.contains("schedule/…"))
        assertTrue(text.contains("aucun candidat répondant"))
    }

    @Test
    fun `arret immediat sur 401 403 429`() = runBlocking {
        for (stopCode in listOf(401, 403, 429)) {
            var calls = 0
            var pauses = 0
            val text = ScheduleProbe.run(
                probe = { template ->
                    calls++
                    ScheduleProbeAttempt(
                        template = template,
                        httpCode = if (calls == 3) {
                            stopCode
                        } else {
                            404
                        },
                        apiCode = null,
                        message = null,
                    )
                },
                pause = { pauses++ },
            )
            assertEquals(3, calls)
            assertEquals(2, pauses)
            assertTrue(
                text.contains("arrêté sur HTTP $stopCode"),
            )
        }
    }

    @Test
    fun `sondage complet sans arret`() = runBlocking {
        var calls = 0
        val text = ScheduleProbe.run(
            probe = { template ->
                calls++
                ScheduleProbeAttempt(
                    template = template,
                    httpCode = 404,
                    apiCode = null,
                    message = null,
                )
            },
        )
        assertEquals(ScheduleProbe.CANDIDATES.size, calls)
        assertFalse(text.contains("arrêté"))
    }

    @Test
    fun `candidat repondant en conclusion`() {
        val text = ScheduleProbe.resultText(
            listOf(
                ScheduleProbeAttempt(
                    template =
                        "/api/v2/device/yz/battery/" +
                            "schedule/{sn}",
                    httpCode = 404,
                    apiCode = null,
                    message = null,
                ),
                ScheduleProbeAttempt(
                    template =
                        "/izy/v2/battery/calendar/{sn}",
                    httpCode = 200,
                    apiCode = 200,
                    message = null,
                    shape = listOf(
                        "racine : objet",
                        "racine.data : tableau (2 éléments)",
                    ),
                ),
            ),
        )
        val conclusion = text.lines()[1]
        assertTrue(conclusion.contains("répondant"))
        assertTrue(
            conclusion.contains(
                "/izy/v2/battery/calendar/… (HTTP 200)",
            ),
        )
        assertTrue(text.contains("code métier 200"))
        assertTrue(
            text.contains(
                "    racine.data : tableau (2 éléments)",
            ),
        )
    }

    @Test
    fun `forme seule sans valeurs ni identifiant`() {
        val json = Json.parseToJsonElement(
            """
            {"code":200,"msg":"ok","data":{
              "calendarV2":[{"start":"22:00","power":1000}],
              "sn123456789":"secret",
              "owner":"quelquun"
            }}
            """.trimIndent(),
        )
        val lines = ScheduleProbe.shapeLines(json)
        val joined = lines.joinToString("\n")
        assertTrue(joined.contains("racine.code : nombre"))
        assertTrue(
            joined.contains(
                "racine.data.calendarV2 : tableau " +
                    "(1 éléments)",
            ),
        )
        assertTrue(
            joined.contains(
                "racine.data.calendarV2[].start : chaîne",
            ),
        )
        // Aucune valeur, aucune clé identifiant.
        assertFalse(joined.contains("22:00"))
        assertFalse(joined.contains("1000"))
        assertFalse(joined.contains("secret"))
        assertFalse(joined.contains("quelquun"))
        assertFalse(joined.contains("sn123456789"))
        // Bornée.
        assertTrue(lines.size <= 41)
    }

    @Test
    fun `forme bornee sur reponse enorme`() {
        val big = buildString {
            append("{")
            for (i in 0 until 200) {
                if (i > 0) append(",")
                append("\"k$i\":$i")
            }
            append("}")
        }
        val lines = ScheduleProbe.shapeLines(
            Json.parseToJsonElement(big),
        )
        assertTrue(lines.size <= 41)
        assertTrue(lines.last().contains("tronquée"))
    }
}
