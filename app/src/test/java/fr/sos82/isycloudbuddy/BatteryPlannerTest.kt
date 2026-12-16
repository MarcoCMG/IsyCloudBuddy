package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryPlannerEngine
import fr.sos82.isycloudbuddy.domain.BatteryRule
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HcRange
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.PlannerConditionKind
import fr.sos82.isycloudbuddy.domain.PlannerJournalEntry
import fr.sos82.isycloudbuddy.domain.PlannerState
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Planificateur batteries v0.3.27 : plages traversant minuit,
 * jours, conditions Tempo jour/lendemain/inconnue, HC/HP,
 * priorité, cible SOC, fin de plage, suspension, journal borné.
 * Horaires explicites : lundi 14 décembre 2026.
 */
class BatteryPlannerTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")
    private val tempoTariff = TariffSettings(
        contract = ContractType.TEMPO,
        tempoHcRanges = listOf(HcRange(22 * 60, 6 * 60)),
    )

    private fun at(
        day: Int, hour: Int, minute: Int = 0,
    ): LocalDateTime = LocalDateTime.of(2026, 12, day, hour, minute)

    private fun chargeRule(
        id: String = "r1",
        start: Int = 22 * 60,
        end: Int = 6 * 60,
        days: List<Int> = emptyList(),
        condition: PlannerConditionKind = PlannerConditionKind.NONE,
        color: TempoColor? = null,
        priority: Int = 0,
        target: Int = 90,
        serials: List<String> = emptyList(),
        returnIntelligent: Boolean = true,
    ) = BatteryRule(
        id = id,
        name = "Règle $id",
        startMinute = start,
        endMinute = end,
        days = days,
        condition = condition.name,
        tempoColor = color?.name,
        action = PlannerActionKind.CHARGE.name,
        powerW = 1500,
        targetSocPercent = target,
        batterySerials = serials,
        priority = priority,
        returnToIntelligent = returnIntelligent,
    )

    private fun desired(
        state: PlannerState,
        now: LocalDateTime,
        soc: Double? = 40.0,
        colors: Map<LocalDate, TempoColor> = emptyMap(),
        serial: String = "SN1",
    ) = BatteryPlannerEngine.desiredFor(
        serial, soc, state, now, tempoTariff, colors, zone,
    )

    @Test
    fun `plage traversant minuit et jour du debut`() {
        // Lundi 14/12 22 h -> mardi 15/12 6 h, cochée lundi (1).
        val rule = chargeRule(days = listOf(1))
        assertFalse(
            BatteryPlannerEngine.windowActive(rule, at(14, 21, 59)),
        )
        assertTrue(
            BatteryPlannerEngine.windowActive(rule, at(14, 22, 0)),
        )
        assertTrue(
            BatteryPlannerEngine.windowActive(rule, at(15, 5, 59)),
        )
        assertFalse(
            BatteryPlannerEngine.windowActive(rule, at(15, 6, 0)),
        )
        // Mardi soir : jour de début mardi, non coché.
        assertFalse(
            BatteryPlannerEngine.windowActive(rule, at(15, 23, 0)),
        )
    }

    @Test
    fun `plage de jour bornes debut incluse fin exclue`() {
        val rule = chargeRule(start = 6 * 60, end = 22 * 60)
        assertFalse(
            BatteryPlannerEngine.windowActive(rule, at(14, 5, 59)),
        )
        assertTrue(
            BatteryPlannerEngine.windowActive(rule, at(14, 6, 0)),
        )
        assertTrue(
            BatteryPlannerEngine.windowActive(rule, at(14, 21, 59)),
        )
        assertFalse(
            BatteryPlannerEngine.windowActive(rule, at(14, 22, 0)),
        )
    }

    @Test
    fun `condition tempo demain rouge connue ou inconnue`() {
        val rule = chargeRule(
            condition = PlannerConditionKind.TEMPO_TOMORROW,
            color = TempoColor.RED,
        )
        val state = PlannerState(rules = listOf(rule))
        // Lundi 23 h : journée Tempo du lundi (6 h -> 6 h),
        // demain = mardi 15/12.
        val red = mapOf(LocalDate.of(2026, 12, 15) to TempoColor.RED)
        val blue = mapOf(LocalDate.of(2026, 12, 15) to TempoColor.BLUE)
        assertEquals(
            PlannerActionKind.CHARGE,
            desired(state, at(14, 23), colors = red)?.action,
        )
        assertNull(desired(state, at(14, 23), colors = blue))
        // Couleur inconnue : jamais d'action supposée.
        assertNull(desired(state, at(14, 23), colors = emptyMap()))
    }

    @Test
    fun `condition tempo du jour bascule a 6 h`() {
        val rule = chargeRule(
            start = 0, end = 23 * 60,
            condition = PlannerConditionKind.TEMPO_TODAY,
            color = TempoColor.RED,
        )
        val state = PlannerState(rules = listOf(rule))
        val colors = mapOf(
            LocalDate.of(2026, 12, 14) to TempoColor.BLUE,
            LocalDate.of(2026, 12, 15) to TempoColor.RED,
        )
        // Mardi 5 h : encore la journée Tempo du lundi (bleue).
        assertNull(desired(state, at(15, 5), colors = colors))
        // Mardi 7 h : journée Tempo du mardi (rouge).
        assertEquals(
            PlannerActionKind.CHARGE,
            desired(state, at(15, 7), colors = colors)?.action,
        )
    }

    @Test
    fun `conditions heures creuses et pleines`() {
        val hc = chargeRule(
            start = 0, end = 23 * 60 + 59,
            condition = PlannerConditionKind.HC,
        )
        val hp = chargeRule(
            id = "r2", start = 0, end = 23 * 60 + 59,
            condition = PlannerConditionKind.HP,
        )
        // HC Tempo 22 h - 6 h : 23 h en HC, 12 h en HP.
        assertEquals(
            "r1",
            desired(
                PlannerState(rules = listOf(hc)), at(14, 23),
            )?.rule?.id,
        )
        assertNull(
            desired(PlannerState(rules = listOf(hc)), at(14, 12)),
        )
        assertEquals(
            "r2",
            desired(
                PlannerState(rules = listOf(hp)), at(14, 12),
            )?.rule?.id,
        )
        assertNull(
            desired(PlannerState(rules = listOf(hp)), at(14, 23)),
        )
    }

    @Test
    fun `priorite tranche un conflit et le journalise`() {
        val low = chargeRule(id = "basse", priority = 1)
        val high = chargeRule(id = "haute", priority = 5)
        val result = desired(
            PlannerState(rules = listOf(low, high)), at(14, 23),
        )
        assertEquals("haute", result?.rule?.id)
        assertEquals(1, result?.beatenRules)
    }

    @Test
    fun `cible soc atteinte retour intelligent ou veille`() {
        val withReturn = PlannerState(rules = listOf(chargeRule()))
        val reached = desired(withReturn, at(14, 23), soc = 92.0)
        assertEquals(PlannerActionKind.INTELLIGENT, reached?.action)
        assertTrue(reached!!.note.contains("90 %"))

        val noReturn = PlannerState(
            rules = listOf(chargeRule(returnIntelligent = false)),
        )
        assertEquals(
            PlannerActionKind.STANDBY,
            desired(noReturn, at(14, 23), soc = 90.0)?.action,
        )
        // Sous la cible : charge normale.
        assertEquals(
            PlannerActionKind.CHARGE,
            desired(withReturn, at(14, 23), soc = 89.0)?.action,
        )
    }

    @Test
    fun `decharge jusqu au plancher`() {
        val rule = chargeRule(target = 20).copy(
            action = PlannerActionKind.DISCHARGE.name,
            startMinute = 6 * 60, endMinute = 22 * 60,
        )
        val state = PlannerState(rules = listOf(rule))
        assertEquals(
            PlannerActionKind.DISCHARGE,
            desired(state, at(14, 12), soc = 55.0)?.action,
        )
        assertEquals(
            PlannerActionKind.INTELLIGENT,
            desired(state, at(14, 12), soc = 20.0)?.action,
        )
    }

    @Test
    fun `suspension globale et regle inactive`() {
        val rule = chargeRule()
        assertNull(
            desired(
                PlannerState(rules = listOf(rule), suspended = true),
                at(14, 23),
            ),
        )
        assertNull(
            desired(
                PlannerState(
                    rules = listOf(rule.copy(enabled = false)),
                ),
                at(14, 23),
            ),
        )
    }

    @Test
    fun `batteries concernees toutes ou selection`() {
        val only = PlannerState(
            rules = listOf(chargeRule(serials = listOf("SN2"))),
        )
        assertNull(desired(only, at(14, 23), serial = "SN1"))
        assertEquals(
            PlannerActionKind.CHARGE,
            desired(only, at(14, 23), serial = "SN2")?.action,
        )
    }

    @Test
    fun `fin de plage retour intelligent selon signature`() {
        val state = PlannerState(rules = listOf(chargeRule()))
        val signature = desired(state, at(14, 23))!!.signature()
        assertTrue(
            BatteryPlannerEngine.shouldReturnToIntelligent(signature),
        )
        val noReturn = PlannerState(
            rules = listOf(chargeRule(returnIntelligent = false)),
        )
        assertFalse(
            BatteryPlannerEngine.shouldReturnToIntelligent(
                desired(noReturn, at(14, 23))!!.signature(),
            ),
        )
        assertFalse(
            BatteryPlannerEngine.shouldReturnToIntelligent(null),
        )
    }

    @Test
    fun `prochaine echeance debut fin et publication tempo`() {
        val state = PlannerState(rules = listOf(chargeRule()))
        // Lundi 12 h : prochaine échéance le début à 22 h.
        assertEquals(
            at(14, 22),
            BatteryPlannerEngine.nextTransition(
                state, at(14, 12), tempoTariff,
            ),
        )
        // Lundi 23 h : la fin mardi 6 h.
        assertEquals(
            at(15, 6),
            BatteryPlannerEngine.nextTransition(
                state, at(14, 23), tempoTariff,
            ),
        )
        // Règle Tempo demain : réévaluation après publication
        // de la couleur (10 h 35) si c'est la plus proche.
        val tempoState = PlannerState(
            rules = listOf(
                chargeRule(
                    condition = PlannerConditionKind.TEMPO_TOMORROW,
                    color = TempoColor.RED,
                ),
            ),
        )
        assertEquals(
            at(14, 10, 35),
            BatteryPlannerEngine.nextTransition(
                tempoState, at(14, 9), tempoTariff,
            ),
        )
        // Suspension : aucune échéance.
        assertNull(
            BatteryPlannerEngine.nextTransition(
                state.copy(suspended = true), at(14, 12), tempoTariff,
            ),
        )
    }

    @Test
    fun `journal borne et validation`() {
        var state = PlannerState()
        repeat(105) { i ->
            state = BatteryPlannerEngine.appendJournal(
                state,
                PlannerJournalEntry(
                    atMs = i.toLong(), ruleName = "r",
                    batteryName = "b", actionLabel = "a",
                    success = true,
                ),
            )
        }
        assertEquals(100, state.journal.size)
        assertEquals(5L, state.journal.first().atMs)

        assertNull(BatteryPlannerEngine.validate(chargeRule()))
        assertTrue(
            BatteryPlannerEngine.validate(
                chargeRule().copy(name = " "),
            ) != null,
        )
        assertTrue(
            BatteryPlannerEngine.validate(
                chargeRule(start = 600, end = 600),
            ) != null,
        )
        assertTrue(
            BatteryPlannerEngine.validate(
                chargeRule(
                    condition = PlannerConditionKind.TEMPO_TODAY,
                    color = null,
                ),
            ) != null,
        )
    }

    @Test
    fun `resume lisible de la regle tempo rouge`() {
        val rule = chargeRule(
            condition = PlannerConditionKind.TEMPO_TOMORROW,
            color = TempoColor.RED,
        ).copy(name = "Charge avant Tempo rouge")
        assertEquals(
            "22 h 00 – 6 h 00, tous les jours, si Tempo rouge " +
                "demain : charger à 1500 W jusqu'à 90 %, retour " +
                "Intelligent ensuite.",
            rule.summary(),
        )
    }
}
