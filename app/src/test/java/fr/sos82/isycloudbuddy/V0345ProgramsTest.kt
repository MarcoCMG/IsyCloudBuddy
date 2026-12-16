package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryProgram
import fr.sos82.isycloudbuddy.domain.BatteryProgramList
import fr.sos82.isycloudbuddy.domain.BatteryProgramPhase
import fr.sos82.isycloudbuddy.domain.CloudPhaseFunction
import fr.sos82.isycloudbuddy.domain.CloudProgramStatus
import fr.sos82.isycloudbuddy.domain.CloudProgramTemplates
import fr.sos82.isycloudbuddy.domain.cloudProgramStatus
import fr.sos82.isycloudbuddy.domain.orderedEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.45, pièce A : programmes cloud distincts à
 * l'œil (sélectionné/actif en haut, badge d'état,
 * anneau pour chacun côté UI) et modèle Tempo rouge
 * corrigé (charge HC + pilotage automatique HP par
 * défaut, décharge fixe HP en option séparée).
 */
class V0345ProgramsTest {

    private fun program(name: String) = BatteryProgram(
        name = name,
        phases = listOf(
            BatteryProgramPhase(
                start = "22:00",
                end = "06:00",
                function = "charging",
                power = 1000,
            ),
        ),
    )

    private val programs = listOf(
        program("A"), program("B"), program("C"),
    )

    @Test
    fun `etat selon selection et mode calendrier`() {
        // Sélectionné + Calendrier (2) : actif, exécuté.
        assertEquals(
            CloudProgramStatus.ACTIVE,
            cloudProgramStatus(1, selected = 1, controlMode = 2),
        )
        // Sélectionné hors Calendrier : non exécuté.
        listOf(0, 1, null, 7).forEach { mode ->
            assertEquals(
                CloudProgramStatus.SELECTED,
                cloudProgramStatus(
                    1, selected = 1, controlMode = mode,
                ),
            )
        }
        // Non sélectionné : inactif, même en Calendrier.
        assertEquals(
            CloudProgramStatus.INACTIVE,
            cloudProgramStatus(0, selected = 1, controlMode = 2),
        )
        assertEquals(
            CloudProgramStatus.INACTIVE,
            cloudProgramStatus(
                0, selected = null, controlMode = 2,
            ),
        )
        // Badges affichés tels quels sur les cartes.
        assertEquals(
            listOf("Actif", "Sélectionné", "Inactif"),
            CloudProgramStatus.entries.map { it.badgeLabel },
        )
    }

    @Test
    fun `actif en haut index cloud preserves`() {
        val list = BatteryProgramList(programs, selected = 1)
        val entries = list.orderedEntries(controlMode = 2)
        // B (actif) d'abord, A et C ensuite dans leur
        // ordre cloud ; les index d'origine sont gardés
        // pour activer/éditer/supprimer.
        assertEquals(listOf(1, 0, 2), entries.map { it.index })
        assertEquals(
            listOf("B", "A", "C"),
            entries.map { it.program.name },
        )
        assertEquals(
            listOf(
                CloudProgramStatus.ACTIVE,
                CloudProgramStatus.INACTIVE,
                CloudProgramStatus.INACTIVE,
            ),
            entries.map { it.status },
        )
        // Liste lue non modifiée par le tri d'affichage.
        assertEquals(
            listOf("A", "B", "C"),
            list.programs.map { it.name },
        )
    }

    @Test
    fun `selectionne non actif aussi en haut`() {
        val list = BatteryProgramList(programs, selected = 2)
        val entries = list.orderedEntries(controlMode = 0)
        assertEquals(listOf(2, 0, 1), entries.map { it.index })
        assertEquals(
            CloudProgramStatus.SELECTED,
            entries.first().status,
        )
    }

    @Test
    fun `sans selection ordre cloud conserve`() {
        listOf(null, 5).forEach { selected ->
            val entries = BatteryProgramList(
                programs, selected = selected,
            ).orderedEntries(controlMode = 2)
            assertEquals(
                listOf(0, 1, 2), entries.map { it.index },
            )
            assertTrue(
                entries.all {
                    it.status == CloudProgramStatus.INACTIVE
                },
            )
        }
        assertTrue(
            BatteryProgramList(emptyList(), selected = null)
                .orderedEntries(controlMode = 2).isEmpty(),
        )
    }

    @Test
    fun `tempo rouge par defaut sans decharge fixe`() {
        val tempo = CloudProgramTemplates.all
            .first { it.id == "tempo-rouge" }
        val draft = tempo.draft("id", listOf("a", "b"))
        // Une seule phase : charge HC 22 h → 6 h.
        assertEquals(1, draft.phases.size)
        val charge = draft.phases.single()
        assertEquals(
            CloudPhaseFunction.CHARGING, charge.function,
        )
        assertEquals(22 * 60, charge.startMinute)
        assertEquals(6 * 60, charge.endMinute)
        assertEquals(1000, charge.powerW)
        assertFalse(
            draft.phases.any {
                it.function ==
                    CloudPhaseFunction.DISCHARGING
            },
        )
        assertNull(draft.validate())
        // HP en pilotage automatique, dit en clair,
        // aucun avertissement d'injection nécessaire.
        assertTrue(
            tempo.description
                .contains("pilotage automatique"),
        )
        assertTrue(
            tempo.description
                .contains("sans décharge à puissance fixe"),
        )
        assertNull(tempo.warning)
        val sent = draft.toProgram()
        assertEquals(
            listOf("charging"),
            sent.phases.map { it.function },
        )
    }

    @Test
    fun `variante tempo decharge HP en option`() {
        val variant = CloudProgramTemplates.all
            .first { it.id == "tempo-rouge-decharge-hp" }
        // Libellée option et usage rare, pas le défaut.
        assertTrue(variant.title.contains("(option)"))
        assertTrue(
            variant.description.contains("Usage rare"),
        )
        assertNotNull(variant.warning)
        assertTrue(
            variant.warning!!.contains("puissance fixe"),
        )
        assertTrue(variant.warning!!.contains("réseau"))
        val draft = variant.draft("id", listOf("a", "b"))
        assertEquals(2, draft.phases.size)
        assertEquals(
            CloudPhaseFunction.CHARGING,
            draft.phases[0].function,
        )
        val discharge = draft.phases[1]
        assertEquals(
            CloudPhaseFunction.DISCHARGING,
            discharge.function,
        )
        assertEquals(6 * 60, discharge.startMinute)
        assertEquals(22 * 60, discharge.endMinute)
        assertEquals(500, discharge.powerW)
        assertNull(draft.validate())
    }

    @Test
    fun `quatre modeles valides tempo avant sa variante`() {
        assertEquals(
            listOf(
                "hc-nuit",
                "tempo-rouge",
                "tempo-rouge-decharge-hp",
                "decharge-matin",
            ),
            CloudProgramTemplates.all.map { it.id },
        )
        CloudProgramTemplates.all.forEach { template ->
            val draft = template.draft(
                "id-${template.id}", listOf("a", "b"),
            )
            assertNull(template.id, draft.validate())
            assertTrue(draft.name.isNotBlank())
        }
    }
}
