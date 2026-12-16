package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryProgram
import fr.sos82.isycloudbuddy.domain.BatteryProgramPhase
import fr.sos82.isycloudbuddy.domain.BatteryProgramWrite
import fr.sos82.isycloudbuddy.domain.CloudPhaseDraft
import fr.sos82.isycloudbuddy.domain.CloudPhaseFunction
import fr.sos82.isycloudbuddy.domain.CloudProgramApi
import fr.sos82.isycloudbuddy.domain.CloudProgramDraft
import fr.sos82.isycloudbuddy.domain.CloudProgramTemplates
import fr.sos82.isycloudbuddy.domain.plannedMinutes
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.43 : gestion complète des programmes cloud.
 * Parsing au format prouvé, corps add/update exacts,
 * chemins select/delete, validation phases,
 * chevauchements et minuit, modèles, brouillon stable,
 * aucun identifiant dans les textes.
 */
class V0343Test {

    private val fixture = Json.parseToJsonElement(
        """
        {"code":200,"data":{"selected":2,"programs":[
          {"name":"Hc 2000w dech 200 auto hp","timePhases":[
            {"start":"06:00","end":"07:00",
             "function":"discharging","power":200},
            {"start":"22:00","end":"06:00",
             "function":"charging","power":2000}]},
          {"name":"Charge hc 1000w hp auto","timePhases":[
            {"start":"22:00","end":"06:00",
             "function":"charging","power":1000}]},
          {"name":"Test ","timePhases":[
            {"start":"03:00","end":"05:00",
             "function":"discharging","power":200},
            {"start":"00:00","end":"02:00",
             "function":"charging","power":2000},
            {"start":"06:00","end":"23:30",
             "function":"standby"}]}
        ]}}
        """.trimIndent(),
    )

    @Test
    fun `parsing programmes et selection`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        assertEquals(3, list.programs.size)
        assertEquals(2, list.selected)
        assertEquals("Test ", list.selectedProgram!!.name)
        assertEquals(3, list.selectedProgram!!.phases.size)
        assertNull(list.selectedProgram!!.phases[2].power)
        // 2 h + 2 h + 17 h 30 = 21 h 30 planifiées.
        assertEquals(1290, list.selectedProgram!!.plannedMinutes())
        assertEquals(
            540, list.programs[0].plannedMinutes(),
        )
    }

    @Test
    fun `corps add update exacts et chemins`() {
        val program = BatteryProgram(
            "Test ",
            listOf(
                BatteryProgramPhase(
                    "00:00", "02:00", "charging", 2000,
                ),
                BatteryProgramPhase(
                    "06:00", "23:30", "standby", null,
                ),
            ),
        )
        assertEquals(
            """{"name":"Test ","timePhases":[""" +
                """{"start":"00:00","end":"02:00",""" +
                """"function":"charging","power":2000},""" +
                """{"start":"06:00","end":"23:30",""" +
                """"function":"standby"}]}""",
            CloudProgramApi.programBody(program).toString(),
        )
        assertEquals(
            "{}", CloudProgramApi.emptyBody().toString(),
        )
        assertEquals(
            "/api/v2/getBatteryCalendar/{sn}",
            CloudProgramApi.GET_TEMPLATE,
        )
        assertEquals(
            "/api/v2/addBatteryProgram/{sn}",
            CloudProgramApi.ADD_TEMPLATE,
        )
        assertEquals(
            "/api/v2/updateBatteryProgram/{sn}/{index}",
            CloudProgramApi.UPDATE_TEMPLATE,
        )
        assertEquals(
            "/api/v2/deleteBatteryProgram/{sn}/{index}",
            CloudProgramApi.DELETE_TEMPLATE,
        )
        assertEquals(
            "/api/v2/selectBatteryProgram/{sn}/{index}",
            CloudProgramApi.SELECT_TEMPLATE,
        )
    }

    @Test
    fun `validation phases chevauchements minuit limites`() {
        fun draft(phases: List<CloudPhaseDraft>) =
            CloudProgramDraft(
                id = "d1", name = "Essai", phases = phases,
            )
        val night = CloudPhaseDraft(
            id = "p1",
            function = CloudPhaseFunction.CHARGING,
            startMinute = 22 * 60, endMinute = 6 * 60,
            powerW = 1000,
        )
        // Traversée minuit valide : 8 h, 8,0 kWh.
        assertNull(draft(listOf(night)).validate())
        assertEquals(480, night.durationMinutes)
        assertTrue(night.summary().contains("8,0 kWh"))
        // Chevauchement après minuit détecté.
        val overlap = CloudPhaseDraft(
            id = "p2",
            function = CloudPhaseFunction.DISCHARGING,
            startMinute = 5 * 60, endMinute = 7 * 60,
            powerW = 500,
        )
        assertNotNull(
            draft(listOf(night, overlap)).validate(),
        )
        // Début = fin refusé, nom vide, aucune phase.
        assertNotNull(
            draft(
                listOf(
                    night.copy(
                        startMinute = 60, endMinute = 60,
                    ),
                ),
            ).validate(),
        )
        assertNotNull(
            CloudProgramDraft(id = "d", phases = listOf(night))
                .validate(),
        )
        assertNotNull(
            CloudProgramDraft(id = "d", name = "X")
                .validate(),
        )
        // Limite connue dépassée.
        assertNotNull(
            draft(listOf(night.copy(powerW = 2000)))
                .validate(maxChargeW = 1000),
        )
        assertNull(
            draft(listOf(night.copy(powerW = 2000)))
                .validate(maxDischargeW = 1000),
        )
    }

    @Test
    fun `modeles valides sans SOC cible promis`() {
        // 4 depuis v0.3.45 : variante Tempo décharge HP.
        assertEquals(4, CloudProgramTemplates.all.size)
        CloudProgramTemplates.all.forEach { template ->
            val draft = template.draft(
                "id-${template.id}", listOf("a", "b"),
            )
            assertNull(template.id, draft.validate())
            assertTrue(draft.name.isNotBlank())
            val text = draft.summaryLines().joinToString(" ")
            assertFalse(text.contains("SOC cible"))
            assertTrue(
                text.contains("pilotage automatique"),
            )
        }
        // v0.3.45 : Tempo rouge par défaut sans décharge
        // fixe (pas d'avertissement) ; l'avertissement
        // d'injection vit sur la variante optionnelle.
        val tempo = CloudProgramTemplates.all
            .first { it.id == "tempo-rouge" }
        assertNull(tempo.warning)
        val variant = CloudProgramTemplates.all
            .first { it.id == "tempo-rouge-decharge-hp" }
        assertNotNull(variant.warning)
        assertTrue(
            variant.warning!!.contains("puissance fixe"),
        )
    }

    @Test
    fun `brouillon stable champ par champ`() {
        var draft = CloudProgramDraft(
            id = "stable",
            index = 2,
            name = "Test ",
            phases = listOf(
                CloudPhaseDraft(id = "phase-1"),
            ),
        )
        // Chaque champ modifié tient, id inchangé.
        draft = draft.copy(name = "Nouveau nom")
        draft = draft.copy(
            phases = draft.phases.map {
                it.copy(
                    function =
                    CloudPhaseFunction.DISCHARGING,
                )
            },
        )
        draft = draft.copy(
            phases = draft.phases.map {
                it.copy(startMinute = 6 * 60)
            },
        )
        draft = draft.copy(
            phases = draft.phases.map {
                it.copy(endMinute = 9 * 60, powerW = 700)
            },
        )
        assertEquals("stable", draft.id)
        assertEquals("phase-1", draft.phases[0].id)
        assertEquals("Nouveau nom", draft.name)
        assertEquals(2, draft.index)
        val program = draft.toProgram()
        assertEquals("06:00", program.phases[0].start)
        assertEquals("09:00", program.phases[0].end)
        assertEquals("discharging", program.phases[0].function)
        assertEquals(700, program.phases[0].power)
        // Veille : power absent du corps envoyé.
        val standby = draft.copy(
            phases = draft.phases.map {
                it.copy(
                    function = CloudPhaseFunction.STANDBY,
                )
            },
        ).toProgram()
        assertNull(standby.phases[0].power)
        assertFalse(
            CloudProgramApi.programBody(standby).toString()
                .contains("power"),
        )
    }

    @Test
    fun `aucun identifiant dans les textes`() {
        val list = BatteryProgramWrite.parse(fixture)!!
        val texts = list.displayLines() +
            CloudProgramTemplates.all.flatMap {
                listOf(it.title, it.description) +
                    listOfNotNull(it.warning)
            }
        texts.forEach { text ->
            assertFalse(text.contains("{sn}"))
            assertFalse(text.contains("serialNumber"))
        }
    }
}
