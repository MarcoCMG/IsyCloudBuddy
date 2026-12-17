package fr.sos82.isycloudbuddy.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.CommandWait
import fr.sos82.isycloudbuddy.domain.CommandWaitPhase
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlinx.coroutines.delay

/**
 * Animations d'attente des commandes (v0.3.79-dev) : halo
 * pulsé pendant l'envoi et la relecture, éclair quand l'état
 * relu confirme, retour discret sinon. Même langage pour la
 * LED Titan, les panneaux de commandes Titan et Borne et le
 * limiteur Deye. Purement visuel : aucun délai ajouté, aucun
 * blocage, les contrôles gardent leurs règles d'activation.
 */

/** Animations système réduites (échelle d'animation à 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
        CommandWait.reducedMotion(scale)
    }
}

/**
 * Phase d'attente d'un panneau de commandes.
 *
 * [waiting] : envoi et/ou relecture en cours.
 * [outcomeSeq] / [outcomeConfirmed] : résultat de la dernière
 * commande terminée (compteur incrémenté à chaque fin, pour
 * distinguer deux commandes successives). L'éclair ou le
 * retour discret ne se déclenche que si le résultat arrive
 * pendant que ce panneau attendait : un ancien résultat ne
 * rejoue jamais à l'ouverture de l'écran.
 */
@Composable
fun rememberCommandWaitPhase(
    waiting: Boolean,
    outcomeSeq: Long,
    outcomeConfirmed: Boolean?,
): CommandWaitPhase {
    var phase by remember {
        mutableStateOf(CommandWaitPhase.IDLE)
    }
    var seqAtWaitStart by remember { mutableLongStateOf(-1L) }
    var wasWaiting by remember { mutableStateOf(false) }

    LaunchedEffect(waiting, outcomeSeq) {
        when {
            waiting -> {
                if (!wasWaiting) seqAtWaitStart = outcomeSeq
                wasWaiting = true
                phase = CommandWaitPhase.WAITING
            }
            wasWaiting -> {
                wasWaiting = false
                phase = if (outcomeSeq != seqAtWaitStart) {
                    CommandWait.outcomePhase(outcomeConfirmed)
                } else {
                    // Attente terminée sans résultat publié :
                    // retour discret, jamais un faux succès.
                    CommandWaitPhase.UNCONFIRMED
                }
                delay(CommandWait.FLASH_MS)
                if (!waiting) phase = CommandWaitPhase.IDLE
            }
        }
    }
    return if (waiting) CommandWaitPhase.WAITING else phase
}

/**
 * Halo d'attente autour d'un bouton ou d'un panneau.
 * WAITING : pulsation douce (fixe si animations réduites).
 * CONFIRMED : éclair vert bref. UNCONFIRMED : contour orange
 * discret. IDLE : aucun effet, mise en page inchangée.
 */
@Composable
fun Modifier.commandWaitHalo(
    phase: CommandWaitPhase,
    shape: Shape,
    waitingColor: Color = IsyColors.Accent,
): Modifier {
    if (phase == CommandWaitPhase.IDLE) return this
    val reduced = rememberReducedMotion()
    val pulse = if (
        phase == CommandWaitPhase.WAITING && !reduced
    ) {
        val transition = rememberInfiniteTransition(
            label = "commandWait",
        )
        val fraction by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = CommandWait.PULSE_PERIOD_MS,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "commandWaitPulse",
        )
        CommandWait.pulseAlpha(fraction)
    } else {
        // Attente sans mouvement, ou retour bref : niveau fixe.
        0.55f
    }
    // Éclair de confirmation : fort au départ, éteint en
    // douceur sur sa durée (fixe si animations réduites).
    val flash = if (
        phase == CommandWaitPhase.CONFIRMED && !reduced
    ) {
        val animatable = remember(phase) { Animatable(0f) }
        LaunchedEffect(animatable) {
            animatable.animateTo(
                1f,
                tween(
                    durationMillis =
                        CommandWait.FLASH_MS.toInt(),
                    easing = LinearEasing,
                ),
            )
        }
        CommandWait.flashAlpha(animatable.value)
    } else {
        0.9f
    }
    val (color, alpha, elevation) = when (phase) {
        CommandWaitPhase.WAITING ->
            Triple(waitingColor, pulse, 10.dp + 8.dp * pulse)
        CommandWaitPhase.CONFIRMED ->
            Triple(IsyColors.AccentGreen, flash, 18.dp)
        CommandWaitPhase.UNCONFIRMED ->
            Triple(IsyColors.Warning, 0.45f, 8.dp)
        CommandWaitPhase.IDLE ->
            Triple(Color.Transparent, 0f, 0.dp)
    }
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = color.copy(alpha = alpha),
            spotColor = color.copy(alpha = alpha),
        )
        .border(
            width = if (
                phase == CommandWaitPhase.CONFIRMED
            ) {
                2.dp
            } else {
                1.dp
            },
            color = color.copy(alpha = alpha),
            shape = shape,
        )
}
