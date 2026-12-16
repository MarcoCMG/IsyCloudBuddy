package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * Alerte veille de jour Tempo rouge (v0.3.45-dev) : logique
 * pure et testée, aucun réseau ici.
 *
 * Principe : jamais de bascule silencieuse. Quand la couleur
 * du lendemain est rouge (source Tempo existante, connue en
 * général vers 10 h 35) et que le programme Tempo désigné
 * n'est pas le programme actif (sélectionné + mode
 * Calendrier ctr_mode = 2), l'application propose — bandeau
 * dans Batteries → Planification et notification une fois
 * par date — de l'activer, ou de passer cette fois. Après le
 * jour rouge, si le programme Tempo est toujours actif, elle
 * propose le retour au programme habituel désigné (ou au
 * pilotage Intelligent). Aucune action n'est envoyée sans
 * confirmation de l'utilisateur.
 *
 * Réglages par Titan (clé = deviceId) : programme Tempo et
 * programme habituel désignés par nom + index. Le nom fait
 * foi à la résolution (un index peut glisser après une
 * suppression), l'index n'est qu'un repli si le nom ne
 * correspond plus. À défaut de désignation, un programme
 * dont le nom contient « tempo » est reconnu comme le
 * programme Tempo ; sinon la création depuis le modèle
 * « Tempo rouge » existant est proposée.
 *
 * Activée par défaut : elle ne se manifeste que les veilles
 * de jour rouge (et le lendemain), uniquement si une
 * batterie et ses programmes cloud sont lisibles ; la
 * notification reste en plus soumise à l'interrupteur
 * général des notifications. Désactivation en un geste
 * dans la carte Batteries → Planification.
 */
@Serializable
data class TempoAlertTitanChoice(
    /** Programme Tempo désigné (nom + index au moment du choix). */
    val tempoProgramName: String? = null,
    val tempoProgramIndex: Int? = null,
    /** Programme habituel désigné, pour le retour après rouge. */
    val usualProgramName: String? = null,
    val usualProgramIndex: Int? = null,
    /** Retour habituel = pilotage Intelligent (ctr_mode = 0). */
    val usualIntelligent: Boolean = false,
)

@Serializable
data class TempoAlertSettings(
    val enabled: Boolean = true,
    /** Choix par Titan, clé = deviceId en texte. */
    val perTitan: Map<String, TempoAlertTitanChoice> = emptyMap(),
) {
    fun choiceFor(deviceId: Long): TempoAlertTitanChoice =
        perTitan[deviceId.toString()] ?: TempoAlertTitanChoice()

    fun withChoice(
        deviceId: Long,
        choice: TempoAlertTitanChoice,
    ): TempoAlertSettings = copy(
        perTitan = perTitan + (deviceId.toString() to choice),
    )
}

/**
 * État persisté anti-répétition, par Titan (clé = deviceId),
 * valeurs = dates ISO du jour rouge concerné.
 */
@Serializable
data class TempoAlertState(
    /** Alerte veille déjà notifiée pour ce jour rouge. */
    val notifiedFor: Map<String, String> = emptyMap(),
    /** « Pas cette fois » pour ce jour rouge. */
    val dismissedFor: Map<String, String> = emptyMap(),
    /**
     * Programme Tempo activé depuis l'alerte pour ce jour
     * rouge : le retour au programme habituel sera proposé
     * dès le lendemain, même si l'application n'est rouverte
     * que plus tard.
     */
    val pendingReturnFor: Map<String, String> = emptyMap(),
    /** Retour déjà notifié pour ce jour rouge. */
    val returnNotifiedFor: Map<String, String> = emptyMap(),
    /** Retour refusé (« Pas cette fois ») pour ce jour rouge. */
    val returnDismissedFor: Map<String, String> = emptyMap(),
)

enum class TempoAlertKind {
    /** Rien à proposer. */
    NONE,

    /** Demain rouge, programme Tempo existant mais non actif. */
    ACTIVATE_TEMPO,

    /** Demain rouge, aucun programme Tempo désigné/existant. */
    CREATE_TEMPO,

    /** Jour rouge passé, retour au programme habituel. */
    RETURN_USUAL,

    /** Jour rouge passé, retour au pilotage Intelligent. */
    RETURN_INTELLIGENT,
}

data class TempoAlertDecision(
    val kind: TempoAlertKind = TempoAlertKind.NONE,
    val deviceId: Long,
    /** Jour rouge concerné (demain, ou jour passé pour le retour). */
    val redDate: LocalDate? = null,
    /** Index du programme à activer (Tempo ou habituel). */
    val programIndex: Int? = null,
    val programName: String? = null,
    /** Notification à émettre (une fois par date et par Titan). */
    val shouldNotify: Boolean = false,
) {
    val isActionable: Boolean get() = kind != TempoAlertKind.NONE
}

/** Résout un programme désigné : nom d'abord, index en repli. */
fun resolveDesignatedProgram(
    list: BatteryProgramList,
    name: String?,
    index: Int?,
): Int? {
    if (name != null) {
        val byName = list.programs.indexOfFirst {
            it.name.equals(name, ignoreCase = true)
        }
        if (byName >= 0) return byName
    }
    return index?.takeIf { it in list.programs.indices }
}

/**
 * Programme Tempo d'une Titan : désigné, sinon premier
 * programme dont le nom contient « tempo », sinon null.
 */
fun tempoProgramIndex(
    list: BatteryProgramList,
    choice: TempoAlertTitanChoice,
): Int? = resolveDesignatedProgram(
    list, choice.tempoProgramName, choice.tempoProgramIndex,
) ?: list.programs.indexOfFirst {
    it.name.contains("tempo", ignoreCase = true)
}.takeIf { it >= 0 }

/**
 * Décision d'alerte pour une Titan. Entrées inconnues =
 * rien : couleur du lendemain inconnue, programmes non lus
 * ([programs] null) ou mode inconnu ne déclenchent jamais
 * d'alerte devinée.
 *
 * [today]/[todayColor]/[tomorrowColor] sont en dates Tempo
 * (journée 6 h → 6 h, voir tempoDateAt). [controlMode] :
 * ctr_mode lu dans le cloud, 2 = Calendrier.
 */
fun evaluateTempoAlert(
    deviceId: Long,
    today: LocalDate,
    todayColor: TempoColor?,
    tomorrowColor: TempoColor?,
    programs: BatteryProgramList?,
    controlMode: Int?,
    settings: TempoAlertSettings,
    state: TempoAlertState,
): TempoAlertDecision {
    val none = TempoAlertDecision(deviceId = deviceId)
    if (!settings.enabled || programs == null) return none
    val choice = settings.choiceFor(deviceId)
    val key = deviceId.toString()
    val tempoIndex = tempoProgramIndex(programs, choice)
    val tempoActive = tempoIndex != null &&
        controlMode == 2 && programs.selected == tempoIndex

    // Veille de jour rouge : demain rouge connu.
    if (tomorrowColor == TempoColor.RED) {
        val redDate = today.plusDays(1)
        if (state.dismissedFor[key] == redDate.toString()) {
            return none
        }
        if (tempoIndex == null) {
            return TempoAlertDecision(
                kind = TempoAlertKind.CREATE_TEMPO,
                deviceId = deviceId,
                redDate = redDate,
                shouldNotify =
                    state.notifiedFor[key] != redDate.toString(),
            )
        }
        if (tempoActive) return none
        return TempoAlertDecision(
            kind = TempoAlertKind.ACTIVATE_TEMPO,
            deviceId = deviceId,
            redDate = redDate,
            programIndex = tempoIndex,
            programName = programs.programs[tempoIndex].name,
            shouldNotify =
                state.notifiedFor[key] != redDate.toString(),
        )
    }

    // Retour après jour rouge : le programme Tempo est
    // toujours actif, aujourd'hui n'est pas rouge (ou sa
    // couleur est inconnue mais l'activation depuis l'alerte
    // date d'un jour rouge passé), et un retour est désigné.
    if (!tempoActive || todayColor == TempoColor.RED) return none
    val pending = state.pendingReturnFor[key]
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.takeIf { it.isBefore(today) }
    // Sans pending, pas de retour deviné : la variante avec
    // couleur d'hier couvre l'activation hors alerte, le
    // lendemain immédiat du jour rouge seulement.
    val redDate = pending ?: return none
    if (state.returnDismissedFor[key] == redDate.toString()) {
        return none
    }
    if (choice.usualIntelligent) {
        return TempoAlertDecision(
            kind = TempoAlertKind.RETURN_INTELLIGENT,
            deviceId = deviceId,
            redDate = redDate,
            shouldNotify =
                state.returnNotifiedFor[key] != redDate.toString(),
        )
    }
    val usualIndex = resolveDesignatedProgram(
        programs, choice.usualProgramName, choice.usualProgramIndex,
    )?.takeIf { it != tempoIndex } ?: return none
    return TempoAlertDecision(
        kind = TempoAlertKind.RETURN_USUAL,
        deviceId = deviceId,
        redDate = redDate,
        programIndex = usualIndex,
        programName = programs.programs[usualIndex].name,
        shouldNotify =
            state.returnNotifiedFor[key] != redDate.toString(),
    )
}

/**
 * Variante avec couleur d'hier connue : le retour est aussi
 * proposé le lendemain immédiat d'un jour rouge même si le
 * programme Tempo avait été activé hors alerte (application
 * officielle, carte programmes). Le pending (activation
 * depuis l'alerte) reste prioritaire et couvre les
 * réouvertures tardives.
 */
fun evaluateTempoAlert(
    deviceId: Long,
    today: LocalDate,
    todayColor: TempoColor?,
    tomorrowColor: TempoColor?,
    yesterdayColor: TempoColor?,
    programs: BatteryProgramList?,
    controlMode: Int?,
    settings: TempoAlertSettings,
    state: TempoAlertState,
): TempoAlertDecision {
    val base = evaluateTempoAlert(
        deviceId, today, todayColor, tomorrowColor,
        programs, controlMode, settings, state,
    )
    if (base.isActionable || tomorrowColor == TempoColor.RED ||
        yesterdayColor != TempoColor.RED ||
        todayColor == TempoColor.RED || programs == null ||
        !settings.enabled
    ) {
        return base
    }
    // Même décision que le pending, datée d'hier : on la
    // reconstruit en injectant un pending éphémère.
    val key = deviceId.toString()
    if (state.pendingReturnFor[key] != null) return base
    val withPending = state.copy(
        pendingReturnFor = state.pendingReturnFor +
            (key to today.minusDays(1).toString()),
    )
    return evaluateTempoAlert(
        deviceId, today, todayColor, tomorrowColor,
        programs, controlMode, settings, withPending,
    )
}

/** Marque la notification veille/retour comme émise. */
fun TempoAlertState.markNotified(
    decision: TempoAlertDecision,
): TempoAlertState {
    val redDate = decision.redDate?.toString() ?: return this
    val key = decision.deviceId.toString()
    return when (decision.kind) {
        TempoAlertKind.ACTIVATE_TEMPO,
        TempoAlertKind.CREATE_TEMPO,
        -> copy(notifiedFor = notifiedFor + (key to redDate))
        TempoAlertKind.RETURN_USUAL,
        TempoAlertKind.RETURN_INTELLIGENT,
        -> copy(
            returnNotifiedFor =
                returnNotifiedFor + (key to redDate),
        )
        TempoAlertKind.NONE -> this
    }
}

/** « Pas cette fois » : silence pour ce jour rouge. */
fun TempoAlertState.dismiss(
    decision: TempoAlertDecision,
): TempoAlertState {
    val redDate = decision.redDate?.toString() ?: return this
    val key = decision.deviceId.toString()
    return when (decision.kind) {
        TempoAlertKind.ACTIVATE_TEMPO,
        TempoAlertKind.CREATE_TEMPO,
        -> copy(dismissedFor = dismissedFor + (key to redDate))
        TempoAlertKind.RETURN_USUAL,
        TempoAlertKind.RETURN_INTELLIGENT,
        -> copy(
            returnDismissedFor =
                returnDismissedFor + (key to redDate),
            pendingReturnFor = pendingReturnFor - key,
        )
        TempoAlertKind.NONE -> this
    }
}

/**
 * Activation du programme Tempo depuis l'alerte : arme la
 * proposition de retour après le jour rouge.
 */
fun TempoAlertState.markTempoActivated(
    deviceId: Long,
    redDate: LocalDate,
): TempoAlertState = copy(
    pendingReturnFor =
        pendingReturnFor + (deviceId.toString() to redDate.toString()),
    dismissedFor = dismissedFor - deviceId.toString(),
)

/** Retour effectué : plus rien en attente pour cette Titan. */
fun TempoAlertState.markReturned(
    deviceId: Long,
): TempoAlertState = copy(
    pendingReturnFor = pendingReturnFor - deviceId.toString(),
)

/**
 * Texte de notification d'une décision (vouvoiement).
 * Null si rien à notifier. La notification ouvre
 * l'application ; l'action elle-même se confirme dans
 * Batteries → Planification, jamais depuis la notification.
 */
fun tempoAlertNotification(
    decision: TempoAlertDecision,
    deviceName: String,
): NotificationEvent? {
    if (!decision.shouldNotify) return null
    return when (decision.kind) {
        TempoAlertKind.ACTIVATE_TEMPO -> NotificationEvent(
            ruleId = "tempo_alert_${decision.deviceId}",
            title = "Demain : jour Tempo rouge",
            body = "Votre programme « ${decision.programName} » " +
                "n'est pas actif sur $deviceName. Ouvrez " +
                "Batteries → Planification pour l'activer, " +
                "ou passer cette fois.",
        )
        TempoAlertKind.CREATE_TEMPO -> NotificationEvent(
            ruleId = "tempo_alert_${decision.deviceId}",
            title = "Demain : jour Tempo rouge",
            body = "Aucun programme Tempo n'est désigné pour " +
                "$deviceName. Ouvrez Batteries → " +
                "Planification pour en créer un depuis le " +
                "modèle, ou passer cette fois.",
        )
        TempoAlertKind.RETURN_USUAL -> NotificationEvent(
            ruleId = "tempo_return_${decision.deviceId}",
            title = "Jour rouge terminé",
            body = "Votre programme Tempo est toujours actif " +
                "sur $deviceName. Ouvrez Batteries → " +
                "Planification pour revenir à " +
                "« ${decision.programName} », ou passer " +
                "cette fois.",
        )
        TempoAlertKind.RETURN_INTELLIGENT -> NotificationEvent(
            ruleId = "tempo_return_${decision.deviceId}",
            title = "Jour rouge terminé",
            body = "Votre programme Tempo est toujours actif " +
                "sur $deviceName. Ouvrez Batteries → " +
                "Planification pour revenir au pilotage " +
                "Intelligent, ou passer cette fois.",
        )
        TempoAlertKind.NONE -> null
    }
}

/**
 * Faut-il lire les programmes cloud pour évaluer l'alerte ?
 * Borne les lectures : uniquement veille de rouge non
 * réglée, ou retour en attente / lendemain de rouge.
 * [alreadyNotified] évite de relire en arrière-plan une
 * fois la notification émise (le bandeau, lui, relit à
 * l'ouverture de la carte programmes).
 */
fun tempoAlertNeedsPrograms(
    deviceId: Long,
    today: LocalDate,
    todayColor: TempoColor?,
    tomorrowColor: TempoColor?,
    yesterdayColor: TempoColor?,
    settings: TempoAlertSettings,
    state: TempoAlertState,
): Boolean {
    if (!settings.enabled) return false
    val key = deviceId.toString()
    if (tomorrowColor == TempoColor.RED) {
        val redDate = today.plusDays(1).toString()
        return state.dismissedFor[key] != redDate &&
            state.notifiedFor[key] != redDate
    }
    if (todayColor == TempoColor.RED) return false
    val pending = state.pendingReturnFor[key]
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val redDate = when {
        pending != null && pending.isBefore(today) -> pending
        yesterdayColor == TempoColor.RED -> today.minusDays(1)
        else -> return false
    }
    return state.returnDismissedFor[key] != redDate.toString() &&
        state.returnNotifiedFor[key] != redDate.toString()
}
