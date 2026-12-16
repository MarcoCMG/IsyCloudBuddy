package fr.sos82.isycloudbuddy.domain

/**
 * Logique d'état du mode live (commande « refresh » de l'application
 * officielle) : une activation dure exactement [DURATION_MS] (2 minutes),
 * sans renouvellement automatique, pour ne pas surcharger le cloud —
 * contrairement à l'intégration Home Assistant amont, qui renouvelle
 * toutes les 90 s tant que son switch est actif (switches d'ailleurs
 * volontairement désactivés en amont). Ici, un toucher = 2 minutes,
 * un second toucher = arrêt immédiat, relance manuelle ensuite.
 *
 * Horloge injectable pour les tests unitaires. Cette classe ne fait
 * aucun réseau : elle arbitre seulement les transitions d'état.
 */
class LiveModeController(
    private val clock: () -> Long = System::currentTimeMillis,
    private val durationMs: Long = DURATION_MS,
) {
    enum class Phase { IDLE, ACTIVATING, ACTIVE }

    var phase: Phase = Phase.IDLE
        private set

    private var endsAtMs: Long = 0L

    val isBusy: Boolean get() = phase != Phase.IDLE
    val isActive: Boolean get() = phase == Phase.ACTIVE

    /**
     * Réserve l'activation. Renvoie false si un live est déjà en cours
     * d'activation ou actif (anti-double activation).
     */
    fun tryBeginActivation(): Boolean {
        if (phase != Phase.IDLE) return false
        phase = Phase.ACTIVATING
        return true
    }

    /** Activation confirmée par le cloud : le compte à rebours démarre. */
    fun markActive() {
        if (phase != Phase.ACTIVATING) return
        phase = Phase.ACTIVE
        endsAtMs = clock() + durationMs
    }

    /** Échec d'activation : retour au repos, le refresh normal continue. */
    fun markFailed() {
        if (phase == Phase.ACTIVATING) phase = Phase.IDLE
    }

    /** Arrêt manuel immédiat (ou déconnexion / changement de centrale). */
    fun stop() {
        phase = Phase.IDLE
        endsAtMs = 0L
    }

    /** Millisecondes restantes, 0 hors mode actif. */
    fun remainingMs(): Long =
        if (phase == Phase.ACTIVE) (endsAtMs - clock()).coerceAtLeast(0L) else 0L

    /** Secondes restantes arrondies au supérieur (affichage mm:ss). */
    fun remainingSeconds(): Int =
        ((remainingMs() + 999L) / 1000L).toInt()

    /**
     * À appeler périodiquement : renvoie true une seule fois, au moment
     * où la durée expire (transition ACTIVE → IDLE), pour que l'appelant
     * arrête le poll et revienne au rythme normal.
     */
    fun pollExpired(): Boolean {
        if (phase == Phase.ACTIVE && clock() >= endsAtMs) {
            phase = Phase.IDLE
            endsAtMs = 0L
            return true
        }
        return false
    }

    companion object {
        /** Durée d'une activation live : 2 minutes, comme l'app officielle. */
        const val DURATION_MS = 120_000L

        /** Cadence de rafraîchissement pendant le live, comme l'amont. */
        const val POLL_INTERVAL_MS = 6_000L

        /** Compte à rebours « mm:ss » (ex. 2:00, 0:07). */
        fun formatCountdown(remainingSeconds: Int): String {
            val s = remainingSeconds.coerceAtLeast(0)
            return "%d:%02d".format(s / 60, s % 60)
        }
    }
}

/**
 * Auto-effacement des messages d'état du mode live (retour utilisateur
 * v0.2.2 : le message au-dessus de l'écran doit disparaître tout seul
 * quelques secondes après le retour au mode live off).
 * - message d'information (actif, arrêté, terminé) : [INFO_MS] = 4 s ;
 * - vraie erreur d'activation ou lectures en échec : [ERROR_MS] = 12 s,
 *   le temps de la lire, puis effacement aussi.
 * Le jeton empêche un effacement programmé d'effacer un message plus
 * récent affiché entre-temps.
 */
object LiveMessagePolicy {
    const val INFO_MS = 4_000L
    const val ERROR_MS = 12_000L

    fun delayMs(isError: Boolean): Long = if (isError) ERROR_MS else INFO_MS

    /** Vrai si l'effacement programmé pour [scheduledText] peut s'appliquer
     *  au message courant (même texte, délai écoulé). */
    fun shouldClear(
        currentText: String?,
        scheduledText: String,
        shownAtMs: Long,
        nowMs: Long,
        isError: Boolean,
    ): Boolean =
        currentText == scheduledText && nowMs - shownAtMs >= delayMs(isError)
}
