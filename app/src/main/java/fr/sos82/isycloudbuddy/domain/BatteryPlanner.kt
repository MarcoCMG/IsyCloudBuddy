package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Planificateur de modes batteries (v0.3.27, v1) : règles locales
 * créées et activées explicitement par l'utilisateur, évaluées sur
 * le téléphone, exécutées par les commandes cloud existantes
 * (mode Intelligent/Manuel, puissance manuelle, niveau min).
 *
 * Le mode « Calendrier » natif des Titan n'expose aucun créneau
 * réglable dans l'intégration de référence (seul le sélecteur
 * ctr_mode y est porté) : ces règles locales ne dépendent donc
 * d'aucun créneau natif. Conséquence honnête, affichée dans
 * l'app : le téléphone doit être allumé et connecté aux heures
 * dites.
 *
 * Ce fichier est pur (aucun Android) : toute la logique de
 * décision est testée unitairement. L'exécution vit dans
 * notify/BatteryPlannerExecutor.kt.
 */

/** Action qu'une règle applique pendant sa plage. */
enum class PlannerActionKind(val label: String) {
    /** Mode Intelligent (nécessite un compteur intelligent). */
    INTELLIGENT("Mode Intelligent"),

    /** Charge manuelle à puissance donnée, jusqu'au SOC cible. */
    CHARGE("Charger"),

    /** Décharge manuelle à puissance donnée, jusqu'au SOC plancher. */
    DISCHARGE("Décharger"),

    /** Veille manuelle : ni charge ni décharge forcées. */
    STANDBY("Veille"),

    /** Relève (ou règle) le niveau min de décharge. */
    MIN_SOC("Niveau min de décharge"),
}

/** Condition tarifaire optionnelle d'une règle. */
enum class PlannerConditionKind(val label: String) {
    NONE("Toujours"),
    TEMPO_TODAY("Tempo du jour"),
    TEMPO_TOMORROW("Tempo de demain"),
    HC("Heures creuses"),
    HP("Heures pleines"),
}

/**
 * Une règle de planification. Heures en minutes depuis minuit
 * (0..1439) ; [endMinute] < [startMinute] = plage traversant
 * minuit, le jour coché est celui du début de plage.
 * [batterySerials] vide = toutes les batteries de la centrale.
 * Priorité : plus elle est haute, plus elle gagne en cas de
 * conflit sur une même batterie.
 */
@Serializable
data class BatteryRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val startMinute: Int,
    val endMinute: Int,
    /** Jours ISO 1 = lundi … 7 = dimanche ; vide = tous les jours. */
    val days: List<Int> = emptyList(),
    val condition: String = PlannerConditionKind.NONE.name,
    /** Couleur Tempo attendue (BLUE/WHITE/RED) si condition Tempo. */
    val tempoColor: String? = null,
    val action: String = PlannerActionKind.CHARGE.name,
    val powerW: Int = 1000,
    /** SOC cible (charge) ou plancher (décharge), en %. */
    val targetSocPercent: Int = 90,
    /** Niveau min de décharge pour l'action MIN_SOC, en %. */
    val minSocPercent: Int = 50,
    val batterySerials: List<String> = emptyList(),
    val priority: Int = 0,
    /** En fin de plage (ou cible atteinte) : retour Intelligent. */
    val returnToIntelligent: Boolean = true,
) {
    val actionKind: PlannerActionKind
        get() = PlannerActionKind.entries.firstOrNull {
            it.name == action
        } ?: PlannerActionKind.STANDBY

    val conditionKind: PlannerConditionKind
        get() = PlannerConditionKind.entries.firstOrNull {
            it.name == condition
        } ?: PlannerConditionKind.NONE

    fun appliesTo(serial: String): Boolean =
        batterySerials.isEmpty() || serial in batterySerials

    /** Résumé lisible, affiché dans la liste et la confirmation. */
    fun summary(): String {
        val daysLabel = if (days.isEmpty() || days.size == 7) {
            "tous les jours"
        } else {
            days.sorted().joinToString(", ") { dayShortLabel(it) }
        }
        val cond = when (conditionKind) {
            PlannerConditionKind.NONE -> ""
            PlannerConditionKind.TEMPO_TODAY ->
                ", si Tempo ${tempoColorLabel()} aujourd'hui"
            PlannerConditionKind.TEMPO_TOMORROW ->
                ", si Tempo ${tempoColorLabel()} demain"
            PlannerConditionKind.HC -> ", en heures creuses"
            PlannerConditionKind.HP -> ", en heures pleines"
        }
        val act = when (actionKind) {
            PlannerActionKind.INTELLIGENT -> "mode Intelligent"
            PlannerActionKind.CHARGE ->
                "charger à $powerW W jusqu'à $targetSocPercent %"
            PlannerActionKind.DISCHARGE ->
                "décharger à $powerW W jusqu'à $targetSocPercent %"
            PlannerActionKind.STANDBY -> "veille"
            PlannerActionKind.MIN_SOC ->
                "niveau min de décharge à $minSocPercent %"
        }
        val back = if (returnToIntelligent &&
            actionKind != PlannerActionKind.INTELLIGENT
        ) {
            ", retour Intelligent ensuite"
        } else {
            ""
        }
        return "${formatMinute(startMinute)} – " +
            "${formatMinute(endMinute)}, $daysLabel$cond : $act$back."
    }

    private fun tempoColorLabel(): String =
        TempoColor.entries.firstOrNull { it.name == tempoColor }
            ?.label?.lowercase() ?: "?"
}

fun dayShortLabel(isoDay: Int): String = when (isoDay) {
    1 -> "lun."
    2 -> "mar."
    3 -> "mer."
    4 -> "jeu."
    5 -> "ven."
    6 -> "sam."
    7 -> "dim."
    else -> "?"
}

fun formatMinute(minuteOfDay: Int): String {
    val m = ((minuteOfDay % 1440) + 1440) % 1440
    return "%d h %02d".format(m / 60, m % 60)
}

/** Une ligne du journal des actions planifiées. */
@Serializable
data class PlannerJournalEntry(
    val atMs: Long,
    val ruleName: String,
    val batteryName: String,
    val actionLabel: String,
    /** true = commande envoyée, false = échec ou information. */
    val success: Boolean,
    val detail: String = "",
)

/**
 * État persistant du planificateur. [applied] : numéro de série →
 * signature de la dernière action appliquée par le planificateur
 * (évite de renvoyer la même commande à chaque évaluation et
 * sait quoi faire en fin de plage). [failures] : signature →
 * nombre d'échecs consécutifs, borné.
 */
@Serializable
data class PlannerState(
    val rules: List<BatteryRule> = emptyList(),
    val suspended: Boolean = false,
    val journal: List<PlannerJournalEntry> = emptyList(),
    val applied: Map<String, String> = emptyMap(),
    val failures: Map<String, Int> = emptyMap(),
    /**
     * Mode tablette toujours connectée (v0.3.28) : service de
     * premier plan optionnel, notification permanente discrète,
     * activé/désactivé explicitement par l'utilisateur.
     */
    val tabletMode: Boolean = false,
    /** Dernière évaluation effective (ms epoch), 0 = jamais. */
    val lastEvaluatedMs: Long = 0L,
    /** Prochaine échéance armée (ms epoch), 0 = aucune. */
    val nextDeadlineMs: Long = 0L,
) {
    val hasEnabledRules: Boolean
        get() = !suspended && rules.any { it.enabled }
}

/** Ce que le planificateur veut appliquer à une batterie, maintenant. */
data class PlannerDesired(
    val rule: BatteryRule,
    /** Action effective (peut différer si cible déjà atteinte). */
    val action: PlannerActionKind,
    val powerW: Int,
    val targetSocPercent: Int,
    val minSocPercent: Int,
    /** Nombre de règles concurrentes battues par la priorité. */
    val beatenRules: Int = 0,
    /** Raison d'un écart à l'action de la règle (cible atteinte…). */
    val note: String = "",
) {
    /**
     * Signature stable : tant qu'elle ne change pas, on ne renvoie
     * pas la commande. Encode aussi le retour Intelligent pour la
     * fin de plage.
     */
    fun signature(): String =
        "${rule.id}|${action.name}|$powerW|$targetSocPercent|" +
            "$minSocPercent|${if (rule.returnToIntelligent) 1 else 0}"

    fun actionLabel(): String = when (action) {
        PlannerActionKind.INTELLIGENT -> "Mode Intelligent"
        PlannerActionKind.CHARGE -> "Charge $powerW W"
        PlannerActionKind.DISCHARGE -> "Décharge $powerW W"
        PlannerActionKind.STANDBY -> "Veille"
        PlannerActionKind.MIN_SOC ->
            "Niveau min $minSocPercent %"
    }
}

object BatteryPlannerEngine {

    /** Nombre maximal de tentatives par action avant abandon journalisé. */
    const val MAX_FAILURES = 3

    /** Journal conservé : les 100 dernières lignes. */
    const val JOURNAL_MAX = 100

    /**
     * La plage de la règle couvre-t-elle [now] ? Plage traversant
     * minuit : le jour coché est celui du début (ex. 22 h – 6 h
     * cochée lundi couvre lundi 22 h → mardi 6 h).
     */
    fun windowActive(rule: BatteryRule, now: LocalDateTime): Boolean {
        if (rule.startMinute == rule.endMinute) return false
        val minute = now.hour * 60 + now.minute
        val startDay: LocalDate = if (rule.startMinute < rule.endMinute) {
            if (minute !in rule.startMinute until rule.endMinute) {
                return false
            }
            now.toLocalDate()
        } else {
            when {
                minute >= rule.startMinute -> now.toLocalDate()
                minute < rule.endMinute -> now.toLocalDate().minusDays(1)
                else -> return false
            }
        }
        if (rule.days.isEmpty()) return true
        return startDay.dayOfWeek.value in rule.days
    }

    /**
     * Condition tarifaire remplie ? Couleur Tempo inconnue =
     * condition non remplie : on n'agit jamais sur une couleur
     * supposée. La journée Tempo court de 6 h à 6 h.
     */
    fun conditionMatches(
        rule: BatteryRule,
        now: LocalDateTime,
        tariff: TariffSettings,
        tempoColors: Map<LocalDate, TempoColor>,
        zone: ZoneId,
    ): Boolean = when (rule.conditionKind) {
        PlannerConditionKind.NONE -> true
        PlannerConditionKind.HC -> tariff.isHcAt(now)
        PlannerConditionKind.HP -> !tariff.isHcAt(now)
        PlannerConditionKind.TEMPO_TODAY -> {
            val today = tempoDateAt(now.atZone(zone).toInstant(), zone)
            tempoColors[today]?.name == rule.tempoColor
        }
        PlannerConditionKind.TEMPO_TOMORROW -> {
            val tomorrow = tempoDateAt(
                now.atZone(zone).toInstant(), zone,
            ).plusDays(1)
            tempoColors[tomorrow]?.name == rule.tempoColor
        }
    }

    /**
     * Action souhaitée pour une batterie à [now], ou null si
     * aucune règle active ne la concerne (ou suspension globale).
     * Conflit : priorité la plus haute, puis règle créée en
     * premier dans la liste (stable et prévisible).
     * Cible SOC déjà atteinte : l'action effective devient le
     * retour prévu (Intelligent si la règle le prévoit, sinon
     * veille), avec la raison dans [PlannerDesired.note].
     */
    fun desiredFor(
        serial: String,
        socPercent: Double?,
        state: PlannerState,
        now: LocalDateTime,
        tariff: TariffSettings,
        tempoColors: Map<LocalDate, TempoColor>,
        zone: ZoneId,
    ): PlannerDesired? {
        if (state.suspended) return null
        val candidates = state.rules.filter { rule ->
            rule.enabled && rule.appliesTo(serial) &&
                windowActive(rule, now) &&
                conditionMatches(rule, now, tariff, tempoColors, zone)
        }
        val winner = candidates.maxByOrNull { it.priority }
            ?: return null
        val beaten = candidates.size - 1
        val soc = socPercent
        val reached = when (winner.actionKind) {
            PlannerActionKind.CHARGE ->
                soc != null && soc >= winner.targetSocPercent
            PlannerActionKind.DISCHARGE ->
                soc != null && soc <= winner.targetSocPercent
            else -> false
        }
        return if (reached) {
            PlannerDesired(
                rule = winner,
                action = if (winner.returnToIntelligent) {
                    PlannerActionKind.INTELLIGENT
                } else {
                    PlannerActionKind.STANDBY
                },
                powerW = 0,
                targetSocPercent = winner.targetSocPercent,
                minSocPercent = winner.minSocPercent,
                beatenRules = beaten,
                note = "Cible de ${winner.targetSocPercent} % " +
                    "déjà atteinte (SOC ${soc?.toInt()} %).",
            )
        } else {
            PlannerDesired(
                rule = winner,
                action = winner.actionKind,
                powerW = winner.powerW.coerceAtLeast(0),
                targetSocPercent = winner.targetSocPercent,
                minSocPercent = winner.minSocPercent,
                beatenRules = beaten,
            )
        }
    }

    /**
     * Fin de plage : signature précédemment appliquée par le
     * planificateur alors qu'aucune règle ne veut plus rien.
     * Retourne true s'il faut repasser en Intelligent.
     */
    fun shouldReturnToIntelligent(previousSignature: String?): Boolean =
        previousSignature != null &&
            previousSignature.substringAfterLast('|') == "1" &&
            !previousSignature.contains(
                "|${PlannerActionKind.INTELLIGENT.name}|",
            )

    /**
     * Prochaine échéance où l'état souhaité peut changer : début
     * ou fin de plage d'une règle activée (8 jours devant, jours
     * cochés respectés), bascule Tempo de 6 h si une condition
     * Tempo existe, frontières HC/HP si une condition HC/HP
     * existe. Null si aucune règle activée ou suspension.
     */
    fun nextTransition(
        state: PlannerState,
        now: LocalDateTime,
        tariff: TariffSettings,
    ): LocalDateTime? {
        if (!state.hasEnabledRules) return null
        val candidates = mutableListOf<LocalDateTime>()
        for (rule in state.rules.filter { it.enabled }) {
            for (offset in 0..8) {
                val day = now.toLocalDate().plusDays(offset.toLong())
                if (rule.days.isNotEmpty() &&
                    day.dayOfWeek.value !in rule.days
                ) {
                    continue
                }
                val start = LocalDateTime.of(
                    day, LocalTime.of(
                        rule.startMinute / 60, rule.startMinute % 60,
                    ),
                )
                var end = LocalDateTime.of(
                    day, LocalTime.of(
                        rule.endMinute / 60, rule.endMinute % 60,
                    ),
                )
                if (rule.endMinute <= rule.startMinute) {
                    end = end.plusDays(1)
                }
                candidates += start
                candidates += end
            }
        }
        val needsTempo = state.rules.any {
            it.enabled && (
                it.conditionKind == PlannerConditionKind.TEMPO_TODAY ||
                    it.conditionKind == PlannerConditionKind.TEMPO_TOMORROW
                )
        }
        if (needsTempo) {
            for (offset in 0..2) {
                candidates += LocalDateTime.of(
                    now.toLocalDate().plusDays(offset.toLong()),
                    LocalTime.of(6, 0),
                )
                // Publication de la couleur de demain vers 10 h 30 :
                // réévaluer juste après pour les règles « demain ».
                candidates += LocalDateTime.of(
                    now.toLocalDate().plusDays(offset.toLong()),
                    LocalTime.of(10, 35),
                )
            }
        }
        val needsHc = state.rules.any {
            it.enabled && (
                it.conditionKind == PlannerConditionKind.HC ||
                    it.conditionKind == PlannerConditionKind.HP
                )
        }
        if (needsHc) {
            for (offset in 0..2) {
                val day = now.toLocalDate().plusDays(offset.toLong())
                tariff.hcRangesAt(day).forEach { range ->
                    candidates += LocalDateTime.of(
                        day, LocalTime.of(
                            range.startMinute / 60,
                            range.startMinute % 60,
                        ),
                    )
                    var end = LocalDateTime.of(
                        day, LocalTime.of(
                            range.endMinute / 60,
                            range.endMinute % 60,
                        ),
                    )
                    if (range.endMinute <= range.startMinute) {
                        end = end.plusDays(1)
                    }
                    candidates += end
                }
            }
        }
        return candidates.filter { it.isAfter(now) }.minOrNull()
    }

    /** Ajoute une ligne au journal, borné aux [JOURNAL_MAX] dernières. */
    fun appendJournal(
        state: PlannerState,
        entry: PlannerJournalEntry,
    ): PlannerState = state.copy(
        journal = (state.journal + entry).takeLast(JOURNAL_MAX),
    )

    /** Validation d'une règle avant enregistrement ; null = valide. */
    fun validate(rule: BatteryRule): String? = when {
        rule.name.isBlank() -> "Donnez un nom à la règle."
        rule.startMinute == rule.endMinute ->
            "L'heure de fin doit différer de l'heure de début."
        rule.actionKind == PlannerActionKind.CHARGE &&
            rule.powerW <= 0 -> "Indiquez une puissance de charge."
        rule.actionKind == PlannerActionKind.DISCHARGE &&
            rule.powerW <= 0 -> "Indiquez une puissance de décharge."
        rule.targetSocPercent !in 5..100 ->
            "Le SOC cible doit être entre 5 et 100 %."
        rule.minSocPercent !in 5..100 ->
            "Le niveau min doit être entre 5 et 100 %."
        (rule.conditionKind == PlannerConditionKind.TEMPO_TODAY ||
            rule.conditionKind == PlannerConditionKind.TEMPO_TOMORROW) &&
            rule.tempoColor == null -> "Choisissez la couleur Tempo."
        else -> null
    }
}

/**
 * Brouillon d'édition d'une règle (v0.3.28). Source de vérité
 * unique du formulaire : un seul objet immuable, remplacé par
 * copie à chaque modification de champ. L'interface le conserve
 * dans un état clé par l'identifiant de la règle, créé une seule
 * fois à l'ouverture du formulaire.
 *
 * Bug v0.3.27 corrigé : en création, la règle initiale était
 * reconstruite à chaque recomposition avec un nouvel UUID, donc
 * chaque état `remember(id)` du formulaire repartait des valeurs
 * par défaut — et l'état global se met à jour chaque seconde
 * (tick), d'où des valeurs qui « revenaient aussitôt ».
 */
data class PlannerRuleDraft(
    val id: String,
    val name: String = "",
    val enabled: Boolean = true,
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 6 * 60,
    val days: Set<Int> = emptySet(),
    val condition: PlannerConditionKind = PlannerConditionKind.NONE,
    val tempoColor: TempoColor = TempoColor.RED,
    val action: PlannerActionKind = PlannerActionKind.CHARGE,
    val powerW: Int = 1000,
    val targetSocPercent: Int = 90,
    val minSocPercent: Int = 50,
    val batterySerials: Set<String> = emptySet(),
    val priority: Int = 0,
    val returnToIntelligent: Boolean = true,
) {
    fun toRule(): BatteryRule = BatteryRule(
        id = id,
        name = name.trim(),
        enabled = enabled,
        startMinute = startMinute,
        endMinute = endMinute,
        days = days.sorted(),
        condition = condition.name,
        tempoColor = if (
            condition == PlannerConditionKind.TEMPO_TODAY ||
            condition == PlannerConditionKind.TEMPO_TOMORROW
        ) {
            tempoColor.name
        } else {
            null
        },
        action = action.name,
        powerW = powerW,
        targetSocPercent = targetSocPercent,
        minSocPercent = minSocPercent,
        batterySerials = batterySerials.toList(),
        priority = priority,
        returnToIntelligent = returnToIntelligent,
    )

    companion object {
        fun from(rule: BatteryRule): PlannerRuleDraft =
            PlannerRuleDraft(
                id = rule.id,
                name = rule.name,
                enabled = rule.enabled,
                startMinute = rule.startMinute,
                endMinute = rule.endMinute,
                days = rule.days.toSet(),
                condition = rule.conditionKind,
                tempoColor = TempoColor.entries.firstOrNull {
                    it.name == rule.tempoColor
                } ?: TempoColor.RED,
                action = rule.actionKind,
                powerW = rule.powerW,
                targetSocPercent = rule.targetSocPercent,
                minSocPercent = rule.minSocPercent,
                batterySerials = rule.batterySerials.toSet(),
                priority = rule.priority,
                returnToIntelligent = rule.returnToIntelligent,
            )
    }
}

/**
 * Modèles de règles prêts à l'emploi (v0.3.28) : pré-remplis,
 * ajustables (puissance, SOC cible, niveau min) avant une
 * confirmation résumée. Un modèle peut créer plusieurs règles.
 * Couleur Tempo inconnue = condition non remplie, aucune action
 * (moteur inchangé).
 */
data class PlannerTemplate(
    val id: String,
    val title: String,
    val description: String,
    /** Avertissement honnête affiché avant activation, si besoin. */
    val warning: String? = null,
    val usesPower: Boolean = true,
    val usesTargetSoc: Boolean = true,
    val usesMinSoc: Boolean = false,
    val defaultPowerW: Int = 1500,
    val defaultTargetSoc: Int = 90,
    val defaultMinSoc: Int = 50,
) {
    /**
     * Règles du modèle, identifiants fournis par l'appelant
     * (UUID côté interface, valeurs fixes en test).
     */
    fun build(
        ids: List<String>,
        powerW: Int = defaultPowerW,
        targetSocPercent: Int = defaultTargetSoc,
        minSocPercent: Int = defaultMinSoc,
    ): List<BatteryRule> = when (id) {
        "tempo_rouge_demain" -> listOf(
            BatteryRule(
                id = ids[0],
                name = "Tempo rouge demain : charge de nuit",
                startMinute = 22 * 60,
                endMinute = 6 * 60,
                condition = PlannerConditionKind.TEMPO_TOMORROW.name,
                tempoColor = TempoColor.RED.name,
                action = PlannerActionKind.CHARGE.name,
                powerW = powerW,
                targetSocPercent = targetSocPercent,
            ),
            BatteryRule(
                id = ids[1],
                name = "Tempo rouge : décharge en heures pleines",
                startMinute = 6 * 60,
                endMinute = 22 * 60,
                condition = PlannerConditionKind.TEMPO_TODAY.name,
                tempoColor = TempoColor.RED.name,
                action = PlannerActionKind.DISCHARGE.name,
                powerW = powerW,
                targetSocPercent = 20,
            ),
        )
        "tempo_blanc_rouge_min" -> listOf(
            BatteryRule(
                id = ids[0],
                name = "Tempo blanc : niveau min relevé",
                startMinute = 6 * 60,
                endMinute = 22 * 60,
                condition = PlannerConditionKind.TEMPO_TODAY.name,
                tempoColor = TempoColor.WHITE.name,
                action = PlannerActionKind.MIN_SOC.name,
                minSocPercent = minSocPercent,
                returnToIntelligent = false,
            ),
            BatteryRule(
                id = ids[1],
                name = "Tempo rouge : niveau min relevé",
                startMinute = 6 * 60,
                endMinute = 22 * 60,
                condition = PlannerConditionKind.TEMPO_TODAY.name,
                tempoColor = TempoColor.RED.name,
                action = PlannerActionKind.MIN_SOC.name,
                minSocPercent = minSocPercent,
                returnToIntelligent = false,
            ),
        )
        else -> listOf(
            BatteryRule(
                id = ids[0],
                name = "Heures creuses : charge de nuit",
                startMinute = 22 * 60,
                endMinute = 6 * 60,
                condition = PlannerConditionKind.HC.name,
                action = PlannerActionKind.CHARGE.name,
                powerW = powerW,
                targetSocPercent = targetSocPercent,
            ),
            BatteryRule(
                id = ids[1],
                name = "Heures pleines : mode Intelligent",
                startMinute = 6 * 60,
                endMinute = 22 * 60,
                condition = PlannerConditionKind.HP.name,
                action = PlannerActionKind.INTELLIGENT.name,
                returnToIntelligent = false,
            ),
        )
    }

    /** Nombre de règles créées par ce modèle. */
    val ruleCount: Int get() = 2
}

object PlannerTemplates {
    val all: List<PlannerTemplate> = listOf(
        PlannerTemplate(
            id = "tempo_rouge_demain",
            title = "Tempo rouge demain",
            description = "Charge la nuit en heures creuses " +
                "jusqu'au SOC cible quand demain est rouge, " +
                "puis décharge en heures pleines le jour rouge.",
            warning = "La décharge est manuelle, à puissance " +
                "fixe : si votre maison consomme moins, le " +
                "surplus part sur le réseau. Ajustez la " +
                "puissance à votre consommation habituelle.",
        ),
        PlannerTemplate(
            id = "tempo_blanc_rouge_min",
            title = "Jour blanc ou rouge : niveau min relevé",
            description = "Relève le niveau min de décharge " +
                "les jours Tempo blanc et rouge, de 6 h à 22 h, " +
                "pour garder une réserve.",
            warning = "Le niveau min réglé reste ensuite en " +
                "place : redescendez-le dans Commandes, ou " +
                "créez une règle inverse les jours bleus.",
            usesPower = false,
            usesTargetSoc = false,
            usesMinSoc = true,
        ),
        PlannerTemplate(
            id = "hc_hp_quotidien",
            title = "HC/HP quotidien",
            description = "Charge la nuit en heures creuses " +
                "jusqu'au SOC cible, mode Intelligent en " +
                "heures pleines.",
            defaultTargetSoc = 80,
        ),
    )
}

/**
 * Un segment du camembert des planifications (v0.3.28) : plage
 * continue de la journée gagnée par une règle (ou aucune).
 * [conditional] : la règle dépend d'une couleur Tempo — elle ne
 * s'appliquera que si la couleur est celle attendue.
 */
data class PlannerDaySegment(
    val startMinute: Int,
    val endMinute: Int,
    val rule: BatteryRule?,
    val conditional: Boolean = false,
) {
    val durationMinutes: Int get() = endMinute - startMinute
    val action: PlannerActionKind?
        get() = rule?.actionKind
}

object PlannerDayChart {

    /**
     * Segments de la journée [date] : pour chaque minute, la
     * règle activée gagnante (fenêtre + jours, priorité puis
     * ordre de liste, comme le moteur), fusionnée en plages
     * continues. Les conditions HC/HP sont résolues avec le
     * tarif (déterministes) ; les conditions Tempo restent
     * affichées comme conditionnelles, car la couleur du jour
     * visé peut ne pas être encore connue — le graphique montre
     * le plan, la légende dit la condition. La somme des durées
     * vaut toujours 1 440 minutes.
     */
    fun segmentsForDay(
        rules: List<BatteryRule>,
        date: LocalDate,
        tariff: TariffSettings,
    ): List<PlannerDaySegment> {
        val enabled = rules.filter { it.enabled }
        val winners = arrayOfNulls<BatteryRule>(1440)
        for (minute in 0 until 1440) {
            val at = LocalDateTime.of(
                date, LocalTime.of(minute / 60, minute % 60),
            )
            winners[minute] = enabled.filter { rule ->
                BatteryPlannerEngine.windowActive(rule, at) &&
                    when (rule.conditionKind) {
                        PlannerConditionKind.HC -> tariff.isHcAt(at)
                        PlannerConditionKind.HP -> !tariff.isHcAt(at)
                        else -> true
                    }
            }.maxByOrNull { it.priority }
        }
        val segments = mutableListOf<PlannerDaySegment>()
        var start = 0
        for (minute in 1..1440) {
            val current = if (minute < 1440) winners[minute] else null
            if (minute == 1440 || current?.id != winners[start]?.id) {
                val rule = winners[start]
                segments += PlannerDaySegment(
                    startMinute = start,
                    endMinute = minute,
                    rule = rule,
                    conditional = rule != null && (
                        rule.conditionKind ==
                            PlannerConditionKind.TEMPO_TODAY ||
                            rule.conditionKind ==
                            PlannerConditionKind.TEMPO_TOMORROW
                        ),
                )
                start = minute
            }
        }
        return segments
    }

    /** Minutes planifiées (couvertes par au moins une règle). */
    fun plannedMinutes(segments: List<PlannerDaySegment>): Int =
        segments.filter { it.rule != null }
            .sumOf { it.durationMinutes }

    /** Durée lisible : « 8 h », « 1 h 30 », « 45 min ». */
    fun durationLabel(minutes: Int): String = when {
        minutes % 60 == 0 -> "${minutes / 60} h"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h %02d".format(minutes % 60)
    }
}

/**
 * Échéances manquées et choix du réveil (v0.3.28), logique pure.
 *
 * Une échéance est « manquée » si elle est passée depuis plus
 * que la grâce, sans évaluation depuis : téléphone éteint,
 * application arrêtée de force, coupure. Au retour, on
 * journalise honnêtement et on évalue l'état ACTUEL — jamais
 * d'action rétroactive surprise pour une plage déjà terminée.
 */
object PlannerReliability {

    /** Grâce avant de déclarer une échéance manquée : 10 min. */
    const val MISSED_GRACE_MS = 10 * 60_000L

    /**
     * Retourne l'échéance manquée (ms epoch) ou null.
     * [nextDeadlineMs] : échéance armée avant l'arrêt ;
     * [lastEvaluatedMs] : dernière évaluation connue.
     */
    fun missedDeadlineMs(
        nextDeadlineMs: Long,
        lastEvaluatedMs: Long,
        nowMs: Long,
    ): Long? {
        if (nextDeadlineMs <= 0L) return null
        if (lastEvaluatedMs >= nextDeadlineMs) return null
        if (nowMs - nextDeadlineMs <= MISSED_GRACE_MS) return null
        return nextDeadlineMs
    }

    /**
     * Réveil exact possible ? Avant Android 12, les alarmes
     * exactes ne demandent pas d'autorisation ; ensuite,
     * l'utilisateur doit l'accorder (réglage système). Refus =
     * repli différé WorkManager, dit dans l'app.
     */
    fun exactAlarmUsable(sdkInt: Int, canScheduleExact: Boolean): Boolean =
        sdkInt < 31 || canScheduleExact
}
