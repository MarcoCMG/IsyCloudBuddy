package fr.sos82.isycloudbuddy.domain

/**
 * Animations d'attente des commandes (v0.3.79-dev).
 *
 * L'attente après un appui (envoi, propagation, relecture)
 * comporte des temps incompressibles : le halo pulsé la rend
 * lisible au lieu de laisser croire à un blocage, l'éclair
 * signale l'état relu confirmé, et le retour discret signale
 * un état non confirmé sans dramatiser. Logique pure, testée
 * hors interface ; l'animation ne ralentit ni ne bloque
 * jamais l'envoi, elle ne fait que le montrer.
 */
enum class CommandWaitPhase {
    /** Aucune commande en attente, aucun retour récent. */
    IDLE,

    /** Envoi et/ou relecture en cours : halo pulsé. */
    WAITING,

    /** État relu conforme à la cible : éclair bref. */
    CONFIRMED,

    /** Envoi terminé sans confirmation lue : retour discret. */
    UNCONFIRMED,
}

object CommandWait {

    /** Période d'une pulsation du halo, en millisecondes. */
    const val PULSE_PERIOD_MS = 1_400

    /** Durée de l'éclair de confirmation, en millisecondes. */
    const val FLASH_MS = 1_100L

    /**
     * Durée maximale du message de résultat d'une commande
     * (« commande envoyée, état relu… ») : éphémère, il
     * s'efface tout seul, jamais persistant au-dessus du
     * panneau. Le détail reste en diagnostic Expert.
     */
    const val INFO_MESSAGE_MS = 4_000L

    /** N'effacer que le message programmé, pas un plus récent. */
    fun shouldClearInfo(
        current: String?,
        shown: String?,
    ): Boolean = shown != null && current == shown

    /**
     * Phase de retour après la fin d'une attente : confirmé
     * seulement si l'état relu est conforme ; inconnu ou non
     * conforme = non confirmé, jamais présenté comme un succès.
     */
    fun outcomePhase(confirmed: Boolean?): CommandWaitPhase =
        if (confirmed == true) {
            CommandWaitPhase.CONFIRMED
        } else {
            CommandWaitPhase.UNCONFIRMED
        }

    /**
     * Alpha du halo pendant l'attente, pour une fraction de
     * période dans [0, 1) : montée puis descente douce
     * (triangle), bornée entre 0,25 et 0,85 pour rester
     * visible sans éblouir.
     */
    fun pulseAlpha(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        val triangle = if (f < 0.5f) f * 2f else (1f - f) * 2f
        return 0.25f + 0.60f * triangle
    }

    /**
     * Alpha de l'éclair de confirmation, pour une fraction de
     * sa durée dans [0, 1] : fort au départ, éteint à la fin.
     */
    fun flashAlpha(fraction: Float): Float =
        (1f - fraction.coerceIn(0f, 1f)) * 0.9f

    /**
     * Animations système réduites : l'échelle d'animation des
     * réglages Android à 0 signifie « animations désactivées ».
     * Dans ce cas, aucun mouvement : le halo reste fixe et
     * l'éclair devient un simple contour bref.
     */
    fun reducedMotion(animatorDurationScale: Float): Boolean =
        animatorDurationScale == 0f
}
