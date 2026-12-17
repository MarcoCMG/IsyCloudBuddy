package fr.sos82.isycloudbuddy.domain

import kotlin.math.abs

/**
 * Animation des flux du Hero (v0.3.82-dev, écarts audit
 * design) : strictement informative. La transition infinie
 * ne tourne que si au moins un flux affiché dépasse le seuil
 * quasi nul et si les animations système ne sont pas
 * réduites. À ~0 W partout : traces atténuées fixes, aucun
 * redessin en boucle. Animations réduites : flux actifs
 * dessinés avec points fixes, sans mouvement.
 */

/** Seuil en deçà duquel un flux est considéré nul. */
const val HERO_FLOW_THRESHOLD_W = 5.0

/** Un flux est actif au-delà du seuil, dans les deux sens. */
fun heroFlowActive(watts: Double?): Boolean =
    watts != null && watts.isFinite() &&
        abs(watts) > HERO_FLOW_THRESHOLD_W

/**
 * La transition des points lumineux doit-elle tourner ?
 * Non si tous les flux affichés sont quasi nuls, non si
 * l'utilisateur a réduit les animations système.
 */
fun heroFlowAnimationRunning(
    displayedPowersW: List<Double?>,
    reducedMotion: Boolean,
): Boolean = !reducedMotion &&
    displayedPowersW.any { heroFlowActive(it) }

/**
 * Chiffres tabulaires (v0.3.82-dev) : largeur fixe par
 * chiffre, les valeurs qui changent à chaque tick ne font
 * plus bouger la mise en page. Appliqué à toute la
 * typographie du thème et aux valeurs explicites du Hero.
 */
const val TABULAR_NUMBERS_FEATURE = "tnum"

/**
 * Couleurs des switches SOS82 (v0.3.82-dev) : piste cyan
 * (ou jaune solaire pour les réglages tarifaires), pouce
 * sombre. Même paire partout, y compris Planificateur,
 * Titan local et alerte Tempo, alignés sur les autres.
 */
const val SOS_SWITCH_TRACK_RGB = 0x22D3EE
const val SOS_SWITCH_SOLAR_TRACK_RGB = 0xFBBF24
const val SOS_SWITCH_THUMB_RGB = 0x0B0F14
