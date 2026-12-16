package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.BatteryPlannerEngine
import fr.sos82.isycloudbuddy.domain.BatteryRule
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HcRange
import fr.sos82.isycloudbuddy.domain.PlannerActionKind
import fr.sos82.isycloudbuddy.domain.PlannerConditionKind
import fr.sos82.isycloudbuddy.domain.PlannerDayChart
import fr.sos82.isycloudbuddy.domain.PlannerReliability
import fr.sos82.isycloudbuddy.domain.PlannerRuleDraft
import fr.sos82.isycloudbuddy.domain.PlannerState
import fr.sos82.isycloudbuddy.domain.PlannerTemplates
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.TitanLocalLabels
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v0.3.28 : bug formulaire règles (brouillon persistant champ
 * par champ), modèles Tempo, camembert des plages (arithmétique
 * explicite, somme 24 h), échéances manquées, alarmes exactes,
 * registres Titan cycles/cluster/compteur.
 * Lundi 14 décembre 2026.
 */
class V0328Test {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")
    private val monday: LocalDate = LocalDate.of(2026, 12, 14)
    private val tempoTariff = TariffSettings(
        contract = ContractType.TEMPO,
        tempoHcRanges = listOf(HcRange(22 * 60, 6 * 60)),
    )

    // --- 1. Formulaire : chaque champ modifié persiste ---

    @Test
    fun draftEveryFieldPersistsThroughRecompositions() {
        // Création : identifiant stable, créé une seule fois.
        var draft = PlannerRuleDraft(id = "stable-id")
        // Chaque modification remplace le brouillon par copie ;
        // entre deux, on relit le brouillon comme le ferait une
        // recomposition (le tick d'1 s de l'interface) : rien
        // ne doit revenir à la valeur par défaut.
        draft = draft.copy(name = "Charge nuit rouge")
        assertEquals("Charge nuit rouge", draft.name)
        draft = draft.copy(startMinute = 21 * 60 + 30)
        assertEquals("Charge nuit rouge", draft.name)
        draft = draft.copy(endMinute = 5 * 60 + 30)
        draft = draft.copy(days = setOf(1, 2, 3, 4, 5))
        draft = draft.copy(
            condition = PlannerConditionKind.TEMPO_TOMORROW,
        )
        draft = draft.copy(tempoColor = TempoColor.WHITE)
        draft = draft.copy(action = PlannerActionKind.DISCHARGE)
        draft = draft.copy(powerW = 2300)
        draft = draft.copy(targetSocPercent = 25)
        draft = draft.copy(minSocPercent = 65)
        draft = draft.copy(batterySerials = setOf("SN-A", "SN-B"))
        draft = draft.copy(priority = 7)
        draft = draft.copy(returnToIntelligent = false)
        draft = draft.copy(enabled = false)
        // Relectures répétées : identiques.
        repeat(5) {
            assertEquals("Charge nuit rouge", draft.name)
            assertEquals(21 * 60 + 30, draft.startMinute)
            assertEquals(5 * 60 + 30, draft.endMinute)
        }
        // La règle enregistrée porte chaque valeur du formulaire.
        val rule = draft.toRule()
        assertEquals("stable-id", rule.id)
        assertEquals("Charge nuit rouge", rule.name)
        assertFalse(rule.enabled)
        assertEquals(21 * 60 + 30, rule.startMinute)
        assertEquals(5 * 60 + 30, rule.endMinute)
        assertEquals(listOf(1, 2, 3, 4, 5), rule.days)
        assertEquals(
            PlannerConditionKind.TEMPO_TOMORROW.name, rule.condition,
        )
        assertEquals(TempoColor.WHITE.name, rule.tempoColor)
        assertEquals(PlannerActionKind.DISCHARGE.name, rule.action)
        assertEquals(2300, rule.powerW)
        assertEquals(25, rule.targetSocPercent)
        assertEquals(65, rule.minSocPercent)
        assertEquals(
            setOf("SN-A", "SN-B"), rule.batterySerials.toSet(),
        )
        assertEquals(7, rule.priority)
        assertFalse(rule.returnToIntelligent)
        assertNull(BatteryPlannerEngine.validate(rule))
        // Aller-retour édition : le brouillon relu de la règle
        // enregistrée est identique, champ par champ.
        assertEquals(draft, PlannerRuleDraft.from(rule))
    }

    @Test
    fun draftTempoColorDroppedWhenConditionNotTempo() {
        val draft = PlannerRuleDraft(id = "x", name = "HC")
            .copy(condition = PlannerConditionKind.HC)
            .copy(tempoColor = TempoColor.RED)
        assertNull(draft.toRule().tempoColor)
    }

    // --- 2. Fiabilité : échéances manquées, alarmes exactes ---

    @Test
    fun missedDeadlineDetection() {
        val deadline = 1_000_000L
        // Évaluée après l'échéance : pas manquée.
        assertNull(
            PlannerReliability.missedDeadlineMs(
                deadline, deadline + 60_000L, deadline + 3_600_000L,
            ),
        )
        // Dans la grâce de 10 min : pas encore manquée.
        assertNull(
            PlannerReliability.missedDeadlineMs(
                deadline, 0L, deadline + 9 * 60_000L,
            ),
        )
        // Échéance passée depuis 1 h sans évaluation : manquée.
        assertEquals(
            deadline,
            PlannerReliability.missedDeadlineMs(
                deadline, deadline - 3_600_000L,
                deadline + 3_600_000L,
            ),
        )
        // Aucune échéance armée : rien.
        assertNull(
            PlannerReliability.missedDeadlineMs(0L, 0L, deadline),
        )
    }

    @Test
    fun exactAlarmDecision() {
        // Avant Android 12 : pas d'autorisation requise.
        assertTrue(PlannerReliability.exactAlarmUsable(30, false))
        // Android 12+ : autorisation de l'utilisateur requise.
        assertTrue(PlannerReliability.exactAlarmUsable(31, true))
        assertFalse(PlannerReliability.exactAlarmUsable(31, false))
        assertFalse(PlannerReliability.exactAlarmUsable(35, false))
    }

    @Test
    fun missedWindowDoesNotActRetroactively() {
        // Règle 22 h – 6 h ; appareil rallumé à 8 h : aucune
        // action souhaitée (plage terminée), pas de rattrapage.
        val rule = BatteryRule(
            id = "r1", name = "Nuit",
            startMinute = 22 * 60, endMinute = 6 * 60,
            action = PlannerActionKind.CHARGE.name,
            powerW = 1500, targetSocPercent = 90,
        )
        val desired = BatteryPlannerEngine.desiredFor(
            serial = "SN-A", socPercent = 40.0,
            state = PlannerState(rules = listOf(rule)),
            now = LocalDateTime.of(2026, 12, 15, 8, 0),
            tariff = tempoTariff, tempoColors = emptyMap(),
            zone = zone,
        )
        assertNull(desired)
        // Rallumé pendant la plage (23 h) : état actuel appliqué.
        val during = BatteryPlannerEngine.desiredFor(
            serial = "SN-A", socPercent = 40.0,
            state = PlannerState(rules = listOf(rule)),
            now = LocalDateTime.of(2026, 12, 14, 23, 0),
            tariff = tempoTariff, tempoColors = emptyMap(),
            zone = zone,
        )
        assertEquals(PlannerActionKind.CHARGE, during?.action)
    }

    // --- 3. Modèles Tempo ---

    @Test
    fun tempoRedTomorrowTemplate() {
        val template = PlannerTemplates.all
            .first { it.id == "tempo_rouge_demain" }
        val rules = template.build(
            listOf("a", "b"), powerW = 2000, targetSocPercent = 95,
        )
        assertEquals(2, rules.size)
        val charge = rules[0]
        assertEquals(
            PlannerConditionKind.TEMPO_TOMORROW, charge.conditionKind,
        )
        assertEquals(TempoColor.RED.name, charge.tempoColor)
        assertEquals(PlannerActionKind.CHARGE, charge.actionKind)
        assertEquals(2000, charge.powerW)
        assertEquals(95, charge.targetSocPercent)
        assertEquals(22 * 60, charge.startMinute)
        assertEquals(6 * 60, charge.endMinute)
        val discharge = rules[1]
        assertEquals(
            PlannerConditionKind.TEMPO_TODAY,
            discharge.conditionKind,
        )
        assertEquals(PlannerActionKind.DISCHARGE, discharge.actionKind)
        rules.forEach {
            assertTrue(it.enabled)
            assertNull(BatteryPlannerEngine.validate(it))
        }
        // Couleur de demain inconnue : aucune action.
        val state = PlannerState(rules = rules)
        assertNull(
            BatteryPlannerEngine.desiredFor(
                "SN-A", 40.0, state,
                LocalDateTime.of(2026, 12, 14, 23, 0),
                tempoTariff, emptyMap(), zone,
            ),
        )
        // Demain rouge connu : charge de nuit.
        val tomorrow = LocalDate.of(2026, 12, 15)
        val desired = BatteryPlannerEngine.desiredFor(
            "SN-A", 40.0, state,
            LocalDateTime.of(2026, 12, 14, 23, 0),
            tempoTariff, mapOf(tomorrow to TempoColor.RED), zone,
        )
        assertEquals(PlannerActionKind.CHARGE, desired?.action)
    }

    @Test
    fun whiteRedMinSocTemplate() {
        val template = PlannerTemplates.all
            .first { it.id == "tempo_blanc_rouge_min" }
        val rules = template.build(listOf("a", "b"), minSocPercent = 60)
        assertEquals(2, rules.size)
        assertEquals(
            setOf(TempoColor.WHITE.name, TempoColor.RED.name),
            rules.map { it.tempoColor }.toSet(),
        )
        rules.forEach {
            assertEquals(PlannerActionKind.MIN_SOC, it.actionKind)
            assertEquals(60, it.minSocPercent)
            assertNull(BatteryPlannerEngine.validate(it))
        }
    }

    @Test
    fun hcHpTemplate() {
        val template = PlannerTemplates.all
            .first { it.id == "hc_hp_quotidien" }
        val rules = template.build(listOf("a", "b"))
        assertEquals(PlannerConditionKind.HC, rules[0].conditionKind)
        assertEquals(PlannerActionKind.CHARGE, rules[0].actionKind)
        assertEquals(80, rules[0].targetSocPercent)
        assertEquals(PlannerConditionKind.HP, rules[1].conditionKind)
        assertEquals(
            PlannerActionKind.INTELLIGENT, rules[1].actionKind,
        )
        rules.forEach {
            assertNull(BatteryPlannerEngine.validate(it))
        }
    }

    // --- 4. Camembert : arithmétique explicite ---

    @Test
    fun dayChartSumsTo24h() {
        // Charge 22 h – 6 h = 8 h = 480 min (360 avant minuit
        // côté 0 h–6 h, 120 côté 22 h–24 h).
        // Décharge 6 h – 22 h = 16 h = 960 min.
        // 480 + 960 = 1 440 min = 24 h, aucun trou.
        val rules = PlannerTemplates.all
            .first { it.id == "tempo_rouge_demain" }
            .build(listOf("a", "b"))
        val segments = PlannerDayChart.segmentsForDay(
            rules, monday, tempoTariff,
        )
        assertEquals(
            1440, segments.sumOf { it.durationMinutes },
        )
        assertEquals(1440, PlannerDayChart.plannedMinutes(segments))
        val chargeMinutes = segments
            .filter { it.rule?.id == "a" }
            .sumOf { it.durationMinutes }
        assertEquals(480, chargeMinutes)
        val dischargeMinutes = segments
            .filter { it.rule?.id == "b" }
            .sumOf { it.durationMinutes }
        assertEquals(960, dischargeMinutes)
        // Conditions Tempo : segments conditionnels.
        assertTrue(segments.all { it.conditional })
    }

    @Test
    fun dayChartGapAndHcResolution() {
        // HC 22 h – 6 h, règle charge 21 h – 7 h condition HC :
        // effective seulement 22 h – 6 h = 480 min planifiées,
        // 960 min sans règle ; 480 + 960 = 1 440.
        val rule = BatteryRule(
            id = "hc", name = "Charge HC",
            startMinute = 21 * 60, endMinute = 7 * 60,
            condition = PlannerConditionKind.HC.name,
            action = PlannerActionKind.CHARGE.name,
            powerW = 1500, targetSocPercent = 90,
        )
        val segments = PlannerDayChart.segmentsForDay(
            listOf(rule), monday, tempoTariff,
        )
        assertEquals(1440, segments.sumOf { it.durationMinutes })
        assertEquals(480, PlannerDayChart.plannedMinutes(segments))
        assertTrue(segments.none { it.conditional })
    }

    @Test
    fun dayChartPriorityAndDays() {
        // Deux règles superposées 10 h – 12 h : la priorité 5
        // gagne les 120 min ; le reste (1 320 min) est libre.
        val low = BatteryRule(
            id = "low", name = "Basse",
            startMinute = 10 * 60, endMinute = 12 * 60,
            action = PlannerActionKind.STANDBY.name, priority = 0,
        )
        val high = BatteryRule(
            id = "high", name = "Haute",
            startMinute = 10 * 60, endMinute = 12 * 60,
            action = PlannerActionKind.CHARGE.name, priority = 5,
        )
        val segments = PlannerDayChart.segmentsForDay(
            listOf(low, high), monday, tempoTariff,
        )
        assertEquals(1440, segments.sumOf { it.durationMinutes })
        assertEquals(
            120,
            segments.filter { it.rule?.id == "high" }
                .sumOf { it.durationMinutes },
        )
        assertEquals(
            0,
            segments.filter { it.rule?.id == "low" }
                .sumOf { it.durationMinutes },
        )
        // Règle du mardi seulement : rien le lundi.
        val tuesdayOnly = high.copy(days = listOf(2))
        val mondaySegments = PlannerDayChart.segmentsForDay(
            listOf(tuesdayOnly), monday, tempoTariff,
        )
        assertEquals(0, PlannerDayChart.plannedMinutes(mondaySegments))
        val tuesdaySegments = PlannerDayChart.segmentsForDay(
            listOf(tuesdayOnly), monday.plusDays(1), tempoTariff,
        )
        assertEquals(
            120, PlannerDayChart.plannedMinutes(tuesdaySegments),
        )
        // Règle désactivée : jamais dans le camembert.
        val disabled = PlannerDayChart.segmentsForDay(
            listOf(high.copy(enabled = false)), monday, tempoTariff,
        )
        assertEquals(0, PlannerDayChart.plannedMinutes(disabled))
    }

    @Test
    fun durationLabels() {
        assertEquals("8 h", PlannerDayChart.durationLabel(480))
        assertEquals("1 h 30", PlannerDayChart.durationLabel(90))
        assertEquals("45 min", PlannerDayChart.durationLabel(45))
        assertEquals("24 h", PlannerDayChart.durationLabel(1440))
    }

    // --- 5. Registres Titan cycles / cluster / compteur ---

    @Test
    fun titanNewRegistersParsed() {
        val data = parseTitanLocal(
            deviceId = 1L, label = "Titan",
            jsonText = """
                {"6009": 82, "9003": 214, "9019": 198,
                 "9038": 0, "9057": 45, "7120": 1000,
                 "11016": 640, "606": 1000, "8100": 0}
            """.trimIndent(),
            fetchedAtMs = 0L,
        )
        assertEquals(214, data.batteryCycles)
        // Module à 0 cycle / absent : non mentionné.
        assertEquals(listOf(198, 45), data.moduleCycles)
        assertEquals(true, data.meterConnected)
        assertEquals(640.0, data.meterPowerW!!, 0.001)
        assertEquals(1000, data.clusterState)
        assertEquals("Maître", TitanLocalLabels.clusterLabel(1000))
        assertEquals("Esclave", TitanLocalLabels.clusterLabel(1001))
        assertNull(TitanLocalLabels.clusterLabel(1002))
        assertNull(TitanLocalLabels.clusterLabel(null))
        assertEquals(
            listOf(
                "Cycles batterie" to "214 cycles",
                "Cycles module 1" to "198 cycles",
                "Cycles module 2" to "45 cycles",
            ),
            TitanLocalLabels.cyclesRows(data),
        )
        assertEquals(
            "Compteur connecté · 640 W",
            TitanLocalLabels.meterLabel(data, "640 W"),
        )
    }

    @Test
    fun titanAbsentRegistersNoMention() {
        val data = parseTitanLocal(
            deviceId = 1L, label = "Titan",
            jsonText = """{"6009": 50}""",
            fetchedAtMs = 0L,
        )
        assertNull(data.batteryCycles)
        assertTrue(data.moduleCycles.isEmpty())
        assertNull(data.meterConnected)
        assertNull(data.meterPowerW)
        assertNull(data.clusterState)
        assertTrue(TitanLocalLabels.cyclesRows(data).isEmpty())
        assertNull(TitanLocalLabels.meterLabel(data, null))
        // Compteur déconnecté : dit, sans puissance.
        val disconnected = parseTitanLocal(
            deviceId = 1L, label = "Titan",
            jsonText = """{"7120": 1001, "11016": 999}""",
            fetchedAtMs = 0L,
        )
        assertEquals(false, disconnected.meterConnected)
        assertEquals(
            "Compteur non connecté",
            TitanLocalLabels.meterLabel(disconnected, "999 W"),
        )
        // Code compteur inconnu : aucune mention.
        val unknown = parseTitanLocal(
            deviceId = 1L, label = "Titan",
            jsonText = """{"7120": 1234}""",
            fetchedAtMs = 0L,
        )
        assertNull(unknown.meterConnected)
    }
}
