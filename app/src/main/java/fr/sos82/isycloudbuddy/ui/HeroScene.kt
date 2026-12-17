package fr.sos82.isycloudbuddy.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.HERO_FLOW_THRESHOLD_W
import fr.sos82.isycloudbuddy.domain.TABULAR_NUMBERS_FEATURE
import fr.sos82.isycloudbuddy.domain.heroFlowAnimationRunning
import fr.sos82.isycloudbuddy.domain.houseDisplayW
import fr.sos82.isycloudbuddy.domain.DEFAULT_HERO_PINS
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HeroCustomization
import fr.sos82.isycloudbuddy.domain.HeroPin
import fr.sos82.isycloudbuddy.domain.HeroPinPos
import fr.sos82.isycloudbuddy.domain.placeHeroChips
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.gridMeterDisplayName
import fr.sos82.isycloudbuddy.domain.HeroVilla
import fr.sos82.isycloudbuddy.domain.heroPvDisplay
import fr.sos82.isycloudbuddy.domain.heroVillaVariant
import fr.sos82.isycloudbuddy.domain.HeroChipStyle
import fr.sos82.isycloudbuddy.domain.heroChipDetail
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Scène Hero illustrée avec flux énergétiques en surimpression (refonte v0.1.3).
 *
 * L'illustration fournie (864×1152) est recadrée sur la maison
 * (x 16..848, y 210..940 → 832×730, ratio 1,1397) et affichée dans une
 * carte de même ratio : aucun recadrage supplémentaire, les coordonnées
 * relatives ci-dessous restent donc justes à toute largeur d'écran.
 * Nœuds (points d'ancrage sur l'image, vérifiés par rendu annoté) :
 * - PV toit (panneaux) ......... (0,474 ; 0,226)
 * - PV sol (panneaux au sol) ... (0,425 ; 0,805)
 * - Maison (centre) ............ (0,462 ; 0,521)
 * - Batterie (unités murales) .. (0,636 ; 0,596)
 * - Borne / VE (garage) ........ (0,822 ; 0,671)
 * - Réseau (bord de la scène) .. (0,065 ; 0,616)
 *
 * Pastilles allégées (v0.3.56-dev) : translucides, compactes,
 * valeur d'abord, détail secondaire en Expert seulement (détail
 * essentiel PV conservé en Simple), ancrées aux coins pour dégager
 * toit, panneaux, maison et garage : PV haut-gauche, Maison et Réseau
 * bas-gauche, Batterie haut-droit,
 * Borne bas-droit. Flux fins.
 *
 * Flux : un rayon par source, du nœud vers le centre Maison (ou l'inverse
 * selon le signe réel). Conventions inchangées : réseau positif = import
 * (flux Réseau → Maison), batterie positive = charge (flux Maison →
 * Batterie), PV → Maison, Maison → Borne (additif, hors consommation
 * maison). À puissance nulle, le rayon reste visible en trace atténuée,
 * sans animation ; dès qu'il y a de la puissance, des points lumineux
 * défilent dans le sens du flux, d'autant plus vite que la puissance est
 * élevée. La borne n'apparaît que si une borne est découverte ou si
 * `ev_power` est fourni.
 */
// Nœuds par défaut = épingles de l'illustration (HeroLayout).
private val PvNode = DEFAULT_HERO_PINS.getValue(HeroPin.PV_ROOF)
private val GroundPvNode = DEFAULT_HERO_PINS.getValue(HeroPin.PV_GROUND)
private val HouseNode = DEFAULT_HERO_PINS.getValue(HeroPin.HOUSE)
private val BatteryNode = DEFAULT_HERO_PINS.getValue(HeroPin.BATTERY)
private val EvNode = DEFAULT_HERO_PINS.getValue(HeroPin.EV)
private val GridNode = DEFAULT_HERO_PINS.getValue(HeroPin.GRID)
private val MeterNode = DEFAULT_HERO_PINS.getValue(HeroPin.METER)

private val EvColor = Color(0xFFA78BFA)

/** Module cible d'une pastille du Hero (navigation au toucher). */
enum class HeroTarget(val label: String) {
    PRODUCTION("Production"),
    BILAN("Bilan"),
    BATTERIES("Batteries"),
    DEVICES("Appareils"),
    EVSE("Borne"),
}

/** Seuil quasi nul des flux : domaine, testé (v0.3.82-dev). */
private const val FLOW_THRESHOLD_W = HERO_FLOW_THRESHOLD_W

@Composable
fun HeroScene(
    station: Station,
    modifier: Modifier = Modifier,
    panelSettings: ForecastSettings? = null,
    onNavigate: ((HeroTarget) -> Unit)? = null,
    // Maison personnalisée (v0.3.13) : photo locale + épingles.
    custom: HeroCustomization = HeroCustomization(),
    photo: ImageBitmap? = null,
    // Simple = essentiel, Expert = détail secondaire des pastilles.
    expert: Boolean = false,
    // Mode mural personnalisé : pastilles masquables.
    showChips: Boolean = true,
) {
    val live = station.live
    val hasEvse = station.devices.any { it.isEvse } // borne détectée seulement (v0.3.15)
    // Sans batterie déclarée (mode sans compte sans Titan), pas de
    // pastille ni de flux batterie fantômes.
    val hasBattery = station.devices.any { it.isBattery }
    // Champs de panneaux selon la configuration déclarée
    // (v0.3.53-dev, retour testeur) : un champ décoché disparaît de
    // l'Accueil (flux, pastille, détail) même si une production est
    // mesurée ; le total PV reste le total réel, part masquée
    // signalée génériquement. Voir domain/HeroPvDisplay.kt.
    val pvDisplay = heroPvDisplay(
        settings = panelSettings,
        placements = live.pvByPlacementW,
        roofW = live.pvPowerW,
        groundW = live.batteryPvPowerW,
    )
    val showRoof = pvDisplay.showRoof
    val showGround = pvDisplay.showGround

    // Épingles : positions personnalisées si photo ou placement
    // édité, sinon nœuds historiques de l'illustration.
    val pvNode = if (custom.isCustom) custom.pos(HeroPin.PV_ROOF) else PvNode
    val groundNode = if (custom.isCustom) {
        custom.pos(HeroPin.PV_GROUND)
    } else {
        GroundPvNode
    }
    val houseNode = if (custom.isCustom) custom.pos(HeroPin.HOUSE) else HouseNode
    val batteryNode = if (custom.isCustom) {
        custom.pos(HeroPin.BATTERY)
    } else {
        BatteryNode
    }
    val evNode = if (custom.isCustom) custom.pos(HeroPin.EV) else EvNode
    val gridNode = if (custom.isCustom) custom.pos(HeroPin.GRID) else GridNode
    val meterNode = if (custom.isCustom) {
        custom.pos(HeroPin.METER)
    } else {
        MeterNode
    }

    // Animation strictement informative (v0.3.82-dev) : la
    // transition infinie ne tourne que si un flux affiché
    // dépasse le seuil quasi nul et si les animations
    // système ne sont pas réduites. Sinon phase fixe :
    // traces atténuées à ~0 W, points fixes si flux actif
    // sans mouvement, aucun redessin en boucle.
    val displayedPowers = buildList<Double?> {
        if (showRoof) add(live.acPvPowerW)
        if (showGround) add(live.dcPvPowerW)
        add(live.gridPowerW)
        if (hasBattery) add(live.batteryPowerW)
        if (hasEvse) add(live.evPowerW)
    }
    val flowAnimating = heroFlowAnimationRunning(
        displayedPowers,
        rememberReducedMotion(),
    )
    val phase = if (flowAnimating) {
        val transition = rememberInfiniteTransition(label = "flux")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 2400,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "phase",
        )
        animated
    } else {
        0f
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(832f / 730f)
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, IsyColors.Border, RoundedCornerShape(24.dp))
    ) {
        if (photo != null && custom.hasPhoto) {
            Image(
                bitmap = photo,
                contentDescription = "Photo de votre maison",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Assombrissement réglable : pastilles et flux lisibles
            // sur n'importe quelle photo.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = custom.dimPercent / 100f,
                        ),
                    )
            )
        } else {
            // Villa suivant les panneaux cochés (v0.3.54-dev) :
            // automatique, inactive si photo personnalisée
            // (branche ci-dessus). Même cadrage pour les trois
            // variantes, flux et pastilles inchangés.
            val villaRes = when (
                heroVillaVariant(panelSettings, custom.hasPhoto)
            ) {
                HeroVilla.ROOF_ONLY -> R.drawable.hero_house_roof
                HeroVilla.GROUND_ONLY -> R.drawable.hero_house_ground
                else -> R.drawable.hero_house
            }
            Image(
                painter = painterResource(villaRes),
                contentDescription = "Illustration de votre maison : panneaux solaires, batterie, borne de recharge",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Dégradés sombres légers pour détacher pastilles et flux du ciel/sol.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.10f),
                        0.35f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.16f),
                    )
                )
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            fun point(node: HeroPinPos) = Offset(size.width * node.x, size.height * node.y)

            /**
             * Rayon de flux from → to. [watts] est la puissance signée dans
             * le sens from → to : si elle est négative, le flux réel va de
             * to vers from (animation et flèche inversées). À puissance
             * quasi nulle : trace atténuée visible, sans animation.
             */
            fun flow(from: HeroPinPos, to: HeroPinPos, watts: Double, color: Color, bend: Float) {
                val start = point(from)
                val end = point(to)
                val mid = Offset((start.x + end.x) / 2f, (start.y + end.y) / 2f)
                val dx = end.x - start.x
                val dy = end.y - start.y
                val control = Offset(mid.x - dy * bend, mid.y + dx * bend)
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    quadraticBezierTo(control.x, control.y, end.x, end.y)
                }
                val power = abs(watts)
                val active = power > FLOW_THRESHOLD_W
                val thickness = if (active) {
                    (1.9f + sqrt(power.toFloat()) / 30f).coerceAtMost(3.4f).dp.toPx()
                } else {
                    1.3f.dp.toPx()
                }

                // Halo sombre sous le trait pour le détacher de l'illustration.
                drawPath(
                    path,
                    color = Color.Black.copy(alpha = if (active) 0.30f else 0.16f),
                    style = Stroke(width = thickness + 2.2f.dp.toPx(), cap = StrokeCap.Round),
                )
                // Trait principal : plein et lumineux en puissance,
                // trace discrète mais visible à 0 W.
                drawPath(
                    path,
                    color = color.copy(alpha = if (active) 0.88f else 0.26f),
                    style = Stroke(width = thickness, cap = StrokeCap.Round),
                )

                if (!active) return

                // Point de la courbe de Bézier quadratique au paramètre t.
                fun curvePoint(t: Float): Offset {
                    val u = 1f - t
                    return Offset(
                        u * u * start.x + 2f * u * t * control.x + t * t * end.x,
                        u * u * start.y + 2f * u * t * control.y + t * t * end.y,
                    )
                }

                // Points lumineux défilant dans le sens réel du flux ;
                // vitesse croissante avec la puissance.
                val speed = 0.55f + min(power, 4000.0).toFloat() / 1800f
                val forward = watts > 0
                for (i in 0 until 3) {
                    var t = (phase * speed + i / 3f) % 1f
                    if (!forward) t = 1f - t
                    val p = curvePoint(t)
                    drawCircle(color.copy(alpha = 0.30f), radius = 4.2f.dp.toPx(), center = p)
                    drawCircle(color, radius = 2.4f.dp.toPx(), center = p)
                    drawCircle(Color.White, radius = 1.1f.dp.toPx(), center = p)
                }

                // Pointe de flèche à l'arrivée, dans le sens réel du flux :
                // direction de déplacement à l'extrémité = extrémité − contrôle.
                val tip = if (forward) end else start
                val angle = atan2(tip.y - control.y, tip.x - control.x)
                val arrowLength = 9f.dp.toPx()
                val spread = 0.46f
                val p1 = Offset(
                    tip.x - arrowLength * cos(angle - spread),
                    tip.y - arrowLength * sin(angle - spread),
                )
                val p2 = Offset(
                    tip.x - arrowLength * cos(angle + spread),
                    tip.y - arrowLength * sin(angle + spread),
                )
                drawPath(
                    Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(p1.x, p1.y)
                        lineTo(p2.x, p2.y)
                        close()
                    },
                    color = color,
                )
            }

            fun nodeDot(node: HeroPinPos, color: Color) {
                val center = point(node)
                drawCircle(Color.Black.copy(alpha = 0.38f), radius = 4.4f.dp.toPx(), center = center)
                drawCircle(color, radius = 3.3f.dp.toPx(), center = center)
                drawCircle(Color.White, radius = 1.4f.dp.toPx(), center = center)
            }

            // Un rayon par source, vers le centre Maison. Le signe porte
            // le sens : réseau + = import (Réseau → Maison), batterie + =
            // charge, donc flux Maison → Batterie (signe inversé ici).
            if (showRoof) {
                flow(
                    pvNode, houseNode, live.acPvPowerW ?: 0.0,
                    IsyColors.Solar, bend = 0.10f,
                )
            }
            // Panneaux au sol (Titan) : flux vers la batterie, leur point
            // de raccordement ; le surplus alimente la maison via l'onduleur.
            if (showGround) {
                flow(
                    groundNode, batteryNode, live.dcPvPowerW ?: 0.0,
                    IsyColors.Solar, bend = -0.14f,
                )
            }
            flow(gridNode, houseNode, live.gridPowerW ?: 0.0, IsyColors.AccentBlue, bend = -0.10f)
            if (hasBattery) {
                flow(batteryNode, houseNode, -(live.batteryPowerW ?: 0.0), IsyColors.AccentGreen, bend = 0.12f)
            }
            if (hasEvse) {
                flow(houseNode, evNode, live.evPowerW ?: 0.0, EvColor, bend = 0.10f)
            }

            if (showRoof) nodeDot(pvNode, IsyColors.Solar)
            if (showGround) nodeDot(groundNode, IsyColors.Solar)
            nodeDot(houseNode, IsyColors.Accent)
            if (hasBattery) nodeDot(batteryNode, IsyColors.AccentGreen)
            nodeDot(gridNode, IsyColors.AccentBlue)
            if (hasEvse) nodeDot(evNode, EvColor)
            if (custom.isCustom) {
                nodeDot(meterNode, IsyColors.AccentBlue)
            }
        }

        // Pastilles compactes, largeur ajustée au contenu.
        // Aucune troncature silencieuse (v0.3.7) : les
        // sous-libellés se replient sur plusieurs lignes et la
        // pastille grandit en hauteur plutôt que de couper un
        // ensemble de panneaux ou le nom du compteur.
        // Sans personnalisation : ancrage historique aux coins.
        // Scène personnalisée (v0.3.13) : pastilles décalées
        // automatiquement autour de leur épingle, traits de
        // rappel, jamais hors écran ni chevauchées (tailles
        // mesurées, placement du domaine testé).
        val chipMaxWidth = maxWidth * HeroChipStyle.MAX_WIDTH_FRACTION
        val pvChipMaxWidth = maxWidth * HeroChipStyle.PV_MAX_WIDTH_FRACTION
        val batteryDisplay = fr.sos82.isycloudbuddy.domain.EnergyMath
            .batteryDisplay(live)

        data class ChipSpec(
            val pin: HeroPin,
            val pos: HeroPinPos,
            val icon: ImageVector,
            val label: String,
            val value: String,
            val detail: String?,
            val essentialDetail: Boolean = false,
            val color: Color,
            val target: HeroTarget,
            val maxWidthFraction: Float,
        )
        val chips = buildList {
            add(
                ChipSpec(
                    pin = if (showRoof) HeroPin.PV_ROOF
                    else HeroPin.PV_GROUND,
                    pos = if (showRoof) pvNode else groundNode,
                    icon = Icons.Filled.SolarPower,
                    label = "PV total",
                    value = formatPowerCompactW(live.totalPvPowerW),
                    detail = run {
                        val lines = pvDisplay.detailPlacements.map {
                            val name = when (it.first) {
                                "Toit" -> "toit"
                                "Sol" -> "sol"
                                else -> it.first
                            }
                            "$name " + formatPowerCompactW(it.second)
                        }.chunked(2).map { it.joinToString(" · ") }
                            .toMutableList()
                        if (pvDisplay.hasHiddenPart) {
                            lines += "part masquée incluse"
                        }
                        lines.joinToString("\n").ifEmpty { null }
                    },
                    essentialDetail = true,
                    color = IsyColors.Solar,
                    target = HeroTarget.PRODUCTION,
                    maxWidthFraction = HeroChipStyle.PV_MAX_WIDTH_FRACTION,
                ),
            )
            add(
                ChipSpec(
                    pin = HeroPin.HOUSE,
                    pos = houseNode,
                    icon = Icons.Filled.Home,
                    label = "Maison",
                    value = formatPowerCompactW(houseDisplayW(live)),
                    // Compteur qui fait foi nommé (v0.3.7).
                    detail = "compteur : " +
                        gridMeterDisplayName(live.gridSourceLabel),
                    color = IsyColors.Accent,
                    target = HeroTarget.BILAN,
                    maxWidthFraction = HeroChipStyle.MAX_WIDTH_FRACTION,
                ),
            )
            add(
                ChipSpec(
                    pin = HeroPin.GRID,
                    pos = gridNode,
                    icon = Icons.Filled.Power,
                    label = gridShortLabel(live.gridPowerW),
                    value = formatPowerCompactW(
                        live.gridPowerW?.let { abs(it) },
                    ),
                    detail = null,
                    color = IsyColors.AccentBlue,
                    target = HeroTarget.BILAN,
                    maxWidthFraction = HeroChipStyle.MAX_WIDTH_FRACTION,
                ),
            )
            if (hasBattery) {
                add(
                    ChipSpec(
                        pin = HeroPin.BATTERY,
                        pos = batteryNode,
                        icon = Icons.Filled.BatteryChargingFull,
                        label = batteryDisplay.label,
                        value = formatPowerCompactW(
                            batteryDisplay.powerW,
                        ) + (live.batterySocPercent?.let {
                            " · ${formatPercent(it)}"
                        } ?: ""),
                        detail = batteryDisplay.detail,
                        color = IsyColors.AccentGreen,
                        target = HeroTarget.BATTERIES,
                        maxWidthFraction = HeroChipStyle.MAX_WIDTH_FRACTION,
                    ),
                )
            }
            if (hasEvse) {
                add(
                    ChipSpec(
                        pin = HeroPin.EV,
                        pos = evNode,
                        icon = Icons.Filled.ElectricCar,
                        label = "Borne",
                        value = formatPowerCompactW(live.evPowerW),
                        detail = null,
                        color = EvColor,
                        target = HeroTarget.EVSE,
                        maxWidthFraction = HeroChipStyle.MAX_WIDTH_FRACTION,
                    ),
                )
            }
        }

        if (!showChips) {
            // Pastilles masquées (personnalisation mural) :
            // maison et flux seuls, aucun reste.
        } else if (!custom.isCustom) {
            // Ancrage historique aux coins (inchangé).
            chips.forEach { chip ->
                val anchor = when (chip.pin) {
                    HeroPin.PV_ROOF, HeroPin.PV_GROUND ->
                        Modifier.align(Alignment.TopStart)
                            .offset(x = 10.dp, y = 10.dp)
                    HeroPin.HOUSE ->
                        // Au-dessus du Réseau, bas-gauche : le centre
                        // de la maison et son décor restent dégagés.
                        Modifier.align(Alignment.BottomStart)
                            .offset(x = 10.dp, y = (-62).dp)
                    HeroPin.GRID ->
                        Modifier.align(Alignment.BottomStart)
                            .offset(x = 10.dp, y = (-10).dp)
                    HeroPin.BATTERY ->
                        Modifier.align(Alignment.TopEnd)
                            .offset(x = (-10).dp, y = 10.dp)
                    else ->
                        Modifier.align(Alignment.BottomEnd)
                            .offset(x = (-10).dp, y = (-10).dp)
                }
                HeroChip(
                    icon = chip.icon,
                    label = chip.label,
                    value = chip.value,
                    detail = heroChipDetail(chip.detail, expert, chip.essentialDetail),
                    color = chip.color,
                    onClick = onNavigate?.let { nav ->
                        { nav(chip.target) }
                    },
                    navLabel = chip.target.label,
                    opacityPercent = custom.chipOpacityPercent,
                    modifier = anchor.widthIn(
                        max = maxWidth * chip.maxWidthFraction,
                    ),
                )
            }
        } else {
            // Tailles mesurées des pastilles (fractions du Hero),
            // estimations au premier affichage puis mesure réelle.
            val density = LocalDensity.current
            var chipSizes by remember {
                mutableStateOf<Map<HeroPin, Pair<Float, Float>>>(
                    emptyMap(),
                )
            }
            val estimated = chips.associate { chip ->
                chip.pin to (chipSizes[chip.pin] ?: (
                    chip.maxWidthFraction to
                        if (heroChipDetail(chip.detail, expert, chip.essentialDetail) != null) 0.18f else 0.14f
                    ))
            }
            val reservedBottom = with(density) {
                (20.dp.toPx() / (maxHeight.toPx())).coerceIn(0.05f, 0.15f)
            }
            val placed = placeHeroChips(
                pins = chips.map { it.pin to it.pos },
                chipSizes = estimated,
                reservedBottom = reservedBottom,
            )
            // Traits de rappel épingle → pastille.
            Canvas(modifier = Modifier.fillMaxSize()) {
                chips.forEach { chip ->
                    val rect = placed[chip.pin] ?: return@forEach
                    val from = Offset(
                        size.width * chip.pos.x,
                        size.height * chip.pos.y,
                    )
                    val to = Offset(
                        size.width * rect.centerX.coerceIn(
                            rect.left, rect.right,
                        ),
                        size.height * rect.centerY.coerceIn(
                            rect.top, rect.bottom,
                        ),
                    )
                    // Point d'arrivée : bord de la pastille le
                    // plus proche de l'épingle.
                    val edge = Offset(
                        from.x.coerceIn(
                            size.width * rect.left,
                            size.width * rect.right,
                        ),
                        from.y.coerceIn(
                            size.height * rect.top,
                            size.height * rect.bottom,
                        ),
                    )
                    drawLine(
                        color = Color.Black.copy(alpha = 0.45f),
                        start = from, end = edge,
                        strokeWidth = 3.5f.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = chip.color.copy(alpha = 0.85f),
                        start = from, end = edge,
                        strokeWidth = 1.6f.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        chip.color, radius = 3.5f.dp.toPx(), center = from,
                    )
                }
                // Épingle compteur étiquetée (pas de pastille propre :
                // le compteur qui fait foi est nommé sur Maison).
                val meterPoint = Offset(
                    size.width * meterNode.x,
                    size.height * meterNode.y,
                )
                drawCircle(
                    IsyColors.AccentBlue,
                    radius = 3.5f.dp.toPx(), center = meterPoint,
                )
            }
            chips.forEach { chip ->
                val rect = placed[chip.pin] ?: return@forEach
                HeroChip(
                    icon = chip.icon,
                    label = chip.label,
                    value = chip.value,
                    detail = heroChipDetail(chip.detail, expert, chip.essentialDetail),
                    color = chip.color,
                    onClick = onNavigate?.let { nav ->
                        { nav(chip.target) }
                    },
                    navLabel = chip.target.label,
                    opacityPercent = custom.chipOpacityPercent,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(
                            x = maxWidth * rect.left,
                            y = maxHeight * rect.top,
                        )
                        .widthIn(max = maxWidth * chip.maxWidthFraction)
                        .onSizeChanged { size ->
                            val w = size.width.toFloat() /
                                with(density) { maxWidth.toPx() }
                            val h = size.height.toFloat() /
                                with(density) { maxHeight.toPx() }
                            val old = chipSizes[chip.pin]
                            if (old == null ||
                                abs(old.first - w) > 0.01f ||
                                abs(old.second - h) > 0.01f
                            ) {
                                chipSizes = chipSizes +
                                    (chip.pin to (w to h))
                            }
                        },
                )
            }
        }
    }
}

/**
 * Prévision estimée sous la scène Hero (v0.3.51-dev, retours
 * utilisateur : « le bandeau n'a pas de raison d'être sur l'image »,
 * conserver les infos actuelles sans défilement supplémentaire) :
 * ligne unique discrète de 32 dp, hauteur compensée par une image
 * légèrement réduite à l'accueil et en mode mural. Détail toit/sol
 * et mini-courbe restent dans le module Production. Non configurée :
 * invitation discrète, pas d'erreur. Toucher → module Production.
 * Calcul de prévision inchangé.
 */
@Composable
fun HeroForecastCard(
    forecast: HeroForecast?,
    configured: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IsyColors.Surface)
            .border(
                1.dp, IsyColors.Solar.copy(alpha = 0.55f),
                RoundedCornerShape(12.dp),
            )
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics {
                            contentDescription = "Ouvrir le module Production"
                        }
                        .clickable { onClick() }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.WbSunny,
            contentDescription = null,
            tint = IsyColors.Solar,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (forecast != null) {
                "Prévision" +
                    (if (forecast.demo) " (démo)" else "") +
                    " · Auj. ${formatEnergyKwh(forecast.todayKwh)}" +
                    (forecast.tomorrowKwh?.let {
                        " · Dem. ${formatEnergyKwh(it)}"
                    } ?: "") +
                    " · Pic ${formatPowerCompactW(forecast.peakPowerW)}" +
                    (forecast.peakHourLabel?.let { " $it" } ?: "")
            } else if (configured) {
                "Prévision solaire en cours de récupération…"
            } else {
                "Prévision solaire non configurée · touchez pour régler"
            },
            style = TextStyle(fontFeatureSettings = TABULAR_NUMBERS_FEATURE),
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            color = IsyColors.TextPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Libellé réseau court avec sens (positif = import, négatif = export). */
private fun gridShortLabel(gridPowerW: Double?): String = when {
    gridPowerW == null -> "Réseau"
    gridPowerW > FLOW_THRESHOLD_W -> "Réseau ↓ import"
    gridPowerW < -FLOW_THRESHOLD_W -> "Réseau ↑ export"
    else -> "Réseau"
}

@Composable
private fun HeroChip(
    icon: ImageVector,
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onClick: (() -> Unit)? = null,
    navLabel: String? = null,
    opacityPercent: Int = HeroChipStyle.OPACITY_DEFAULT_PERCENT,
) {
    Row(
        modifier = modifier
            .heightIn(min = HeroChipStyle.MIN_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Color(0xFF0B0F14).copy(
                    alpha = fr.sos82.isycloudbuddy.domain
                        .heroChipBackgroundAlpha(opacityPercent),
                ),
            )
            .border(
                1.dp,
                color.copy(
                    alpha = fr.sos82.isycloudbuddy.domain
                        .heroChipBorderAlpha(opacityPercent),
                ),
                RoundedCornerShape(14.dp),
            )
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics {
                            contentDescription = "Ouvrir le module ${navLabel ?: label}"
                        }
                        .clickable { onClick() }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Icône dans un léger halo teinté : repère couleur sans
        // alourdir la pastille.
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                label.uppercase(),
                fontSize = 8.5.sp,
                lineHeight = 10.sp,
                letterSpacing = 0.4.sp,
                color = IsyColors.TextSecondary,
                maxLines = 2,
                softWrap = true,
            )
            Text(
                value,
                style = TextStyle(fontFeatureSettings = TABULAR_NUMBERS_FEATURE),
                fontSize = if (value.length > 10) 13.sp else 15.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                maxLines = 2,
                softWrap = true,
            )
            if (detail != null) {
                Text(
                    detail,
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    color = IsyColors.TextSecondary,
                    // Repli multi-ligne : jamais de « … » silencieux
                    // sur un ensemble PV ou un nom de compteur.
                    maxLines = 4,
                    softWrap = true,
                )
            }
        }
    }
}

/** kWh sans unité, virgule française (bandeau prévision compact). */
private fun formatKwhShort(kwh: Double): String =
    String.format(java.util.Locale.FRANCE, "%.1f", kwh)
