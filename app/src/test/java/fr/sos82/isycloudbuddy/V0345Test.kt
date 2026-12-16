package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryProgram
import fr.sos82.isycloudbuddy.domain.BatteryProgramList
import fr.sos82.isycloudbuddy.domain.TITAN_LOCAL_REGISTERS
import fr.sos82.isycloudbuddy.domain.TempoAlertKind
import fr.sos82.isycloudbuddy.domain.TempoAlertSettings
import fr.sos82.isycloudbuddy.domain.TempoAlertState
import fr.sos82.isycloudbuddy.domain.TempoAlertTitanChoice
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.TitanLocalLabels
import fr.sos82.isycloudbuddy.domain.dismiss
import fr.sos82.isycloudbuddy.domain.evaluateTempoAlert
import fr.sos82.isycloudbuddy.domain.markNotified
import fr.sos82.isycloudbuddy.domain.markReturned
import fr.sos82.isycloudbuddy.domain.markTempoActivated
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import fr.sos82.isycloudbuddy.domain.parseTitanSoh
import fr.sos82.isycloudbuddy.domain.tempoAlertNeedsPrograms
import fr.sos82.isycloudbuddy.domain.tempoAlertNotification
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.45-dev (pièce C) : SOH Titan local (registres doc
 * Indevolt 9002 + modules) et alerte veille de jour rouge
 * (logique pure, aucune bascule silencieuse).
 */
class V0345Test {

    // --- SOH ---

    @Test
    fun sohRegistresLusEtAffichesAvecCycles() {
        assertTrue(
            TITAN_LOCAL_REGISTERS.containsAll(
                listOf(9002, 9018, 9037, 9056, 9151, 9204),
            ),
        )
        val data = parseTitanLocal(
            11, "T1",
            """{"6009":82,"9002":98,"9003":214,"9018":97,""" +
                """"9019":198,"9037":96.5,"9038":45}""",
            1_000,
        )
        assertEquals(98.0, data.batterySohPercent!!, 0.001)
        assertEquals(2, data.moduleHealth.size)
        assertEquals(1, data.moduleHealth[0].moduleIndex)
        assertEquals(97.0, data.moduleHealth[0].sohPercent!!, 0.001)
        assertEquals(198, data.moduleHealth[0].cycles)
        assertEquals(
            listOf(
                "Élément maître" to "214 cycles · SOH 98 %",
                "Module 1" to "198 cycles · SOH 97 %",
                "Module 2" to "45 cycles · SOH 96,5 %",
            ),
            TitanLocalLabels.healthRows(data),
        )
    }

    @Test
    fun sohZeroAbsentOuImplausibleJamaisAffiche() {
        assertNull(parseTitanSoh(null))
        assertNull(parseTitanSoh(0.0))
        assertNull(parseTitanSoh(-3.0))
        assertNull(parseTitanSoh(101.0))
        assertEquals(100.0, parseTitanSoh(100.0)!!, 0.001)
        val data = parseTitanLocal(
            11, "T1",
            """{"6009":82,"9002":0,"9018":0,"9037":250}""",
            1_000,
        )
        assertNull(data.batterySohPercent)
        assertTrue(data.moduleHealth.isEmpty())
        assertTrue(TitanLocalLabels.healthRows(data).isEmpty())
    }

    @Test
    fun sohModuleSansCyclesEtNumerotationParEmplacement() {
        // Module 1 absent, module 2 SOH seul : numéroté 2,
        // pas renuméroté en module 1.
        val data = parseTitanLocal(
            11, "T1", """{"6009":82,"9037":95}""", 1_000,
        )
        assertEquals(
            listOf("Module 2" to "SOH 95 %"),
            TitanLocalLabels.healthRows(data),
        )
    }

    // --- Alerte veille jour rouge ---

    private val today: LocalDate = LocalDate.of(2026, 1, 15)
    private val redTomorrow = today.plusDays(1)

    private fun programs(selected: Int?) = BatteryProgramList(
        programs = listOf(
            BatteryProgram("HC nuit + auto jour", emptyList()),
            BatteryProgram("Tempo rouge", emptyList()),
        ),
        selected = selected,
    )

    private fun settings(
        enabled: Boolean = true,
        choice: TempoAlertTitanChoice = TempoAlertTitanChoice(
            tempoProgramName = "Tempo rouge",
            tempoProgramIndex = 1,
            usualProgramName = "HC nuit + auto jour",
            usualProgramIndex = 0,
        ),
    ) = TempoAlertSettings(
        enabled = enabled,
        perTitan = mapOf("11" to choice),
    )

    private fun evaluate(
        todayColor: TempoColor? = TempoColor.BLUE,
        tomorrowColor: TempoColor? = TempoColor.RED,
        yesterdayColor: TempoColor? = TempoColor.BLUE,
        list: BatteryProgramList? = programs(selected = 0),
        controlMode: Int? = 2,
        settings: TempoAlertSettings = settings(),
        state: TempoAlertState = TempoAlertState(),
    ) = evaluateTempoAlert(
        deviceId = 11,
        today = today,
        todayColor = todayColor,
        tomorrowColor = tomorrowColor,
        yesterdayColor = yesterdayColor,
        programs = list,
        controlMode = controlMode,
        settings = settings,
        state = state,
    )

    @Test
    fun rougeDemainProgrammeTempoActifRien() {
        val decision = evaluate(
            list = programs(selected = 1), controlMode = 2,
        )
        assertEquals(TempoAlertKind.NONE, decision.kind)
        assertFalse(decision.shouldNotify)
    }

    @Test
    fun rougeDemainProgrammeTempoInactifAlerte() {
        // Sélectionné mais mode Intelligent : pas actif.
        val intelligent = evaluate(
            list = programs(selected = 1), controlMode = 0,
        )
        assertEquals(
            TempoAlertKind.ACTIVATE_TEMPO, intelligent.kind,
        )
        assertEquals(1, intelligent.programIndex)
        assertEquals(redTomorrow, intelligent.redDate)
        assertTrue(intelligent.shouldNotify)
        // Autre programme sélectionné en mode Calendrier.
        val other = evaluate(list = programs(selected = 0))
        assertEquals(TempoAlertKind.ACTIVATE_TEMPO, other.kind)
        // Notification une fois par date.
        val notified = TempoAlertState().markNotified(other)
        val again = evaluate(state = notified)
        assertEquals(TempoAlertKind.ACTIVATE_TEMPO, again.kind)
        assertFalse(again.shouldNotify)
        assertNull(tempoAlertNotification(again, "Titan 1"))
        assertEquals(
            "Demain : jour Tempo rouge",
            tempoAlertNotification(other, "Titan 1")!!.title,
        )
    }

    @Test
    fun pasCetteFoisSilencePourCeJourRouge() {
        val decision = evaluate()
        val dismissed = TempoAlertState().dismiss(decision)
        assertEquals(
            TempoAlertKind.NONE, evaluate(state = dismissed).kind,
        )
    }

    @Test
    fun aucunProgrammeTempoProposeCreation() {
        val list = BatteryProgramList(
            programs = listOf(
                BatteryProgram("HC nuit + auto jour", emptyList()),
            ),
            selected = 0,
        )
        val decision = evaluate(
            list = list,
            settings = settings(
                choice = TempoAlertTitanChoice(),
            ),
        )
        assertEquals(TempoAlertKind.CREATE_TEMPO, decision.kind)
        assertTrue(decision.shouldNotify)
        // Nom contenant « tempo » reconnu sans désignation.
        val named = evaluate(
            settings = settings(choice = TempoAlertTitanChoice()),
        )
        assertEquals(TempoAlertKind.ACTIVATE_TEMPO, named.kind)
        assertEquals(1, named.programIndex)
    }

    @Test
    fun inconnuOuDesactiveRien() {
        // Couleur du lendemain inconnue.
        assertEquals(
            TempoAlertKind.NONE,
            evaluate(tomorrowColor = null).kind,
        )
        // Programmes non lus.
        assertEquals(
            TempoAlertKind.NONE, evaluate(list = null).kind,
        )
        // Demain non rouge.
        assertEquals(
            TempoAlertKind.NONE,
            evaluate(tomorrowColor = TempoColor.WHITE).kind,
        )
        // Alerte désactivée.
        assertEquals(
            TempoAlertKind.NONE,
            evaluate(settings = settings(enabled = false)).kind,
        )
    }

    @Test
    fun retourHabituelApresJourRouge() {
        // Activé depuis l'alerte : retour proposé dès le
        // lendemain, même couleur du jour inconnue.
        val pending = TempoAlertState()
            .markTempoActivated(11, today.minusDays(1))
        val decision = evaluate(
            todayColor = null,
            tomorrowColor = TempoColor.BLUE,
            list = programs(selected = 1),
            state = pending,
        )
        assertEquals(TempoAlertKind.RETURN_USUAL, decision.kind)
        assertEquals(0, decision.programIndex)
        assertTrue(decision.shouldNotify)
        // Pas cette fois : plus de retour pour ce jour rouge.
        val dismissed = pending.dismiss(decision)
        assertEquals(
            TempoAlertKind.NONE,
            evaluate(
                tomorrowColor = TempoColor.BLUE,
                list = programs(selected = 1),
                state = dismissed,
            ).kind,
        )
        // Retour effectué : pending effacé.
        assertTrue(
            pending.markReturned(11).pendingReturnFor.isEmpty(),
        )
        // Activation hors alerte : lendemain immédiat d'un
        // rouge seulement.
        val yesterday = evaluate(
            tomorrowColor = TempoColor.BLUE,
            yesterdayColor = TempoColor.RED,
            list = programs(selected = 1),
        )
        assertEquals(TempoAlertKind.RETURN_USUAL, yesterday.kind)
        val later = evaluate(
            tomorrowColor = TempoColor.BLUE,
            yesterdayColor = TempoColor.BLUE,
            list = programs(selected = 1),
        )
        assertEquals(TempoAlertKind.NONE, later.kind)
        // Jour rouge encore en cours : pas de retour.
        val stillRed = evaluate(
            todayColor = TempoColor.RED,
            tomorrowColor = TempoColor.BLUE,
            yesterdayColor = TempoColor.RED,
            list = programs(selected = 1),
            state = pending,
        )
        assertEquals(TempoAlertKind.NONE, stillRed.kind)
    }

    @Test
    fun retourIntelligentEtSansHabituelRien() {
        val pending = TempoAlertState()
            .markTempoActivated(11, today.minusDays(1))
        val intelligent = evaluate(
            tomorrowColor = TempoColor.BLUE,
            list = programs(selected = 1),
            settings = settings(
                choice = TempoAlertTitanChoice(
                    tempoProgramName = "Tempo rouge",
                    tempoProgramIndex = 1,
                    usualIntelligent = true,
                ),
            ),
            state = pending,
        )
        assertEquals(
            TempoAlertKind.RETURN_INTELLIGENT, intelligent.kind,
        )
        val noUsual = evaluate(
            tomorrowColor = TempoColor.BLUE,
            list = programs(selected = 1),
            settings = settings(
                choice = TempoAlertTitanChoice(
                    tempoProgramName = "Tempo rouge",
                    tempoProgramIndex = 1,
                ),
            ),
            state = pending,
        )
        assertEquals(TempoAlertKind.NONE, noUsual.kind)
    }

    @Test
    fun lecturesProgrammesBornees() {
        fun needs(
            tomorrow: TempoColor?,
            state: TempoAlertState = TempoAlertState(),
            yesterday: TempoColor? = TempoColor.BLUE,
        ) = tempoAlertNeedsPrograms(
            deviceId = 11,
            today = today,
            todayColor = TempoColor.BLUE,
            tomorrowColor = tomorrow,
            yesterdayColor = yesterday,
            settings = settings(),
            state = state,
        )
        assertTrue(needs(TempoColor.RED))
        assertFalse(needs(TempoColor.BLUE))
        assertFalse(needs(null))
        val notified = TempoAlertState(
            notifiedFor = mapOf("11" to redTomorrow.toString()),
        )
        assertFalse(needs(TempoColor.RED, notified))
        val dismissed = TempoAlertState(
            dismissedFor = mapOf("11" to redTomorrow.toString()),
        )
        assertFalse(needs(TempoColor.RED, dismissed))
        assertTrue(
            needs(TempoColor.BLUE, yesterday = TempoColor.RED),
        )
    }

    @Test
    fun designationParNomSurvitAuGlissementIndex() {
        // Le programme Tempo a glissé de l'index 1 à 0 après
        // une suppression : le nom fait foi.
        val list = BatteryProgramList(
            programs = listOf(
                BatteryProgram("Tempo rouge", emptyList()),
                BatteryProgram("HC nuit + auto jour", emptyList()),
            ),
            selected = 1,
        )
        val decision = evaluate(list = list)
        assertEquals(TempoAlertKind.ACTIVATE_TEMPO, decision.kind)
        assertEquals(0, decision.programIndex)
    }
}
