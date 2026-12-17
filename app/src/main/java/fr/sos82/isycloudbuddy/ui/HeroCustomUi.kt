package fr.sos82.isycloudbuddy.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.DEFAULT_HERO_PINS
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.HeroChipStyle
import fr.sos82.isycloudbuddy.domain.HeroCustomization
import fr.sos82.isycloudbuddy.domain.HeroVilla
import fr.sos82.isycloudbuddy.domain.heroChipBackgroundAlpha
import fr.sos82.isycloudbuddy.domain.heroChipBorderAlpha
import fr.sos82.isycloudbuddy.domain.heroVillaVariant
import fr.sos82.isycloudbuddy.domain.HeroPin
import fr.sos82.isycloudbuddy.domain.HeroPinPos
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import kotlin.math.roundToInt

private fun pinIcon(pin: HeroPin): ImageVector = when (pin) {
    HeroPin.PV_ROOF, HeroPin.PV_GROUND -> Icons.Filled.SolarPower
    HeroPin.HOUSE -> Icons.Filled.Home
    HeroPin.BATTERY -> Icons.Filled.BatteryChargingFull
    HeroPin.EV -> Icons.Filled.ElectricCar
    HeroPin.GRID -> Icons.Filled.Power
    HeroPin.METER -> Icons.Filled.ElectricMeter
}

private fun pinColor(pin: HeroPin): Color = when (pin) {
    HeroPin.PV_ROOF, HeroPin.PV_GROUND -> IsyColors.Solar
    HeroPin.HOUSE -> IsyColors.Accent
    HeroPin.BATTERY -> IsyColors.AccentGreen
    HeroPin.EV -> Color(0xFFA78BFA)
    HeroPin.GRID, HeroPin.METER -> IsyColors.AccentBlue
}

/** Épingles pertinentes pour cette installation. */
fun heroPinsFor(station: Station): List<HeroPin> {
    val live = station.live
    return buildList {
        if (live.pvPowerW != null ||
            station.devices.any {
                it.typeCode.equals("vm", ignoreCase = true)
            }
        ) {
            add(HeroPin.PV_ROOF)
        }
        if (live.batteryPvPowerW != null ||
            station.devices.any { it.isBattery }
        ) {
            add(HeroPin.PV_GROUND)
        }
        add(HeroPin.HOUSE)
        if (station.devices.any { it.isBattery }) {
            add(HeroPin.BATTERY)
        }
        if (station.devices.any { it.isEvse }) {
            add(HeroPin.EV)
        }
        add(HeroPin.GRID)
        if (station.devices.any { it.isMeter } ||
            live.gridSourceLabel != null
        ) {
            add(HeroPin.METER)
        }
    }
}

/**
 * Carte Réglages « Maison personnalisée » (v0.3.13, prototype) :
 * photo propre à l'utilisateur en fond du Hero, 100 % locale,
 * assombrissement réglable, éditeur de placement des épingles.
 */
@Composable
fun HeroCustomSettingsCard(
    vm: MainViewModel,
    onOpenEditor: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val custom = state.heroCustom
    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) vm.importHeroPhoto(uri)
    }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.PhotoCamera,
            "Maison personnalisée",
            IsyColors.Solar,
        )
        Text(
            "Affichez la photo de votre propre maison en fond de " +
                "l'écran d'accueil, puis placez les panneaux, " +
                "batteries, compteur, borne et réseau dessus au " +
                "doigt. La photo reste 100 % sur ce téléphone : " +
                "elle n'est jamais envoyée, et ses métadonnées " +
                "(dont la position GPS éventuelle) sont retirées " +
                "à l'import. Elle est recadrée au centre au " +
                "format de la scène.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        AccentButton(
            text = if (custom.hasPhoto) {
                "Changer la photo de ma maison"
            } else {
                "Choisir la photo de ma maison"
            },
            onClick = { photoLauncher.launch("image/*") },
            modifier = Modifier.fillMaxWidth(),
        )
        if (custom.hasPhoto) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Assombrissement de la photo : ${custom.dimPercent} %",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
            )
            Slider(
                value = custom.dimPercent.toFloat(),
                onValueChange = { vm.setHeroDim(it.roundToInt()) },
                valueRange = 0f..70f,
                steps = 13,
                colors = SliderDefaults.colors(
                    thumbColor = IsyColors.Accent,
                    activeTrackColor = IsyColors.Accent,
                    inactiveTrackColor = IsyColors.SurfaceElevated,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(
                    text = "Pivoter de 90°",
                    compact = true,
                    onClick = { vm.rotateHeroPhoto() },
                    modifier = Modifier.weight(1f),
                )
                GhostButton(
                    text = "Retirer la photo",
                    compact = true,
                    onClick = { vm.deleteHeroPhoto() },
                    modifier = Modifier.weight(1f),
                    contentColor = IsyColors.Error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Retirer la photo revient à l'illustration par " +
                    "défaut ; vos positions d'équipements sont " +
                    "conservées.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Opacité des pastilles : ${custom.chipOpacityPercent} %",
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
        Text(
            "62 % : nouveau réglage léger. 85 % : ancien niveau " +
                "plus opaque. L'aperçu ci-dessous suit le curseur " +
                "immédiatement.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Slider(
            value = custom.chipOpacityPercent.toFloat(),
            onValueChange = { vm.setHeroChipOpacity(it.roundToInt()) },
            valueRange = HeroChipStyle.OPACITY_MIN_PERCENT.toFloat()..
                HeroChipStyle.OPACITY_MAX_PERCENT.toFloat(),
            steps = 49,
            colors = SliderDefaults.colors(
                thumbColor = IsyColors.Accent,
                activeTrackColor = IsyColors.Accent,
                inactiveTrackColor = IsyColors.SurfaceElevated,
            ),
        )
        // Aperçu immédiat : même fond/bordure que les pastilles
        // du Hero, sur un fond clair type villa.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFFE8DCC8),
                            Color(0xFFB7C9D6),
                            Color(0xFF8FAE94),
                        ),
                    ),
                )
                .padding(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Color(0xFF0B0F14).copy(
                            alpha = heroChipBackgroundAlpha(
                                custom.chipOpacityPercent,
                            ),
                        ),
                    )
                    .border(
                        1.dp,
                        IsyColors.Solar.copy(
                            alpha = heroChipBorderAlpha(
                                custom.chipOpacityPercent,
                            ),
                        ),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.SolarPower,
                    contentDescription = null,
                    tint = IsyColors.Solar,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(7.dp))
                Column {
                    Text(
                        "PV TOTAL",
                        fontSize = 8.5.sp,
                        lineHeight = 10.sp,
                        color = IsyColors.TextSecondary,
                    )
                    Text(
                        "2,2 kW",
                        fontSize = 15.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = IsyColors.TextPrimary,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "« Placer les équipements » fonctionne aussi sur " +
                "l'illustration par défaut, sans photo : les " +
                "épingles se déplacent sur la villa affichée " +
                "(toit, sol ou les deux selon vos panneaux " +
                "cochés).",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Placer les équipements",
            onClick = onOpenEditor,
            modifier = Modifier.fillMaxWidth(),
        )
        if (custom.positionsEdited) {
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Réinitialiser les positions",
                compact = true,
                onClick = { vm.resetHeroPins() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Éditeur de placement : épingles déplaçables au doigt sur la
 * photo (ou l'illustration). Pendant le glisser, l'épingle est
 * décalée au-dessus du doigt et un viseur marque le point exact,
 * pour voir où on la pose. Positions en % de l'image,
 * persistées dès le lâcher.
 */
@Composable
fun HeroPlacementEditor(
    vm: MainViewModel,
    station: Station,
    custom: HeroCustomization,
    photo: ImageBitmap?,
    onClose: () -> Unit,
    // Villa affichée sur l'Accueil (toit/sol selon panneaux
    // cochés) : l'éditeur montre la même image, photo par
    // défaut comprise (v0.3.57-dev).
    panelSettings: ForecastSettings? = null,
) {
    val pins = remember(station.stationId) { heroPinsFor(station) }
    var positions by remember(station.stationId) {
        mutableStateOf(custom.positions)
    }
    var selected by remember { mutableStateOf<HeroPin?>(null) }
    var dragging by remember { mutableStateOf<HeroPin?>(null) }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (LocalGlassStyle.current) {
                    androidx.compose.ui.graphics.Color.Transparent
                } else {
                    IsyColors.Background
                },
            )
            .verticalScroll(rememberScrollState())
            .padding(
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                top = 12.dp + barInsets.top,
                bottom = 12.dp + barInsets.bottom,
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Retour",
                    tint = IsyColors.Accent,
                )
            }
            Text(
                "Placer les équipements",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = IsyColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            AccentButton(
                text = "Terminer",
                compact = true,
                onClick = onClose,
            )
        }
        Text(
            "Glissez chaque épingle à sa place réelle sur " +
                if (custom.hasPhoto) {
                    "votre photo"
                } else {
                    "l'illustration par défaut affichée sur " +
                        "l'accueil"
                } +
                ". Pendant le glisser, l'épingle se décale " +
                "au-dessus de votre doigt et le viseur marque le " +
                "point exact. Les pastilles de puissance se " +
                "placeront automatiquement à côté, sans se " +
                "chevaucher.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(832f / 730f)
                .clip(RoundedCornerShape(24.dp))
                .border(1.dp, IsyColors.Border, RoundedCornerShape(24.dp)),
        ) {
            if (photo != null && custom.hasPhoto) {
                Image(
                    bitmap = photo,
                    contentDescription = "Photo de votre maison",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(
                                alpha = custom.dimPercent / 100f,
                            ),
                        ),
                )
            } else {
                val villaRes = when (
                    heroVillaVariant(panelSettings, custom.hasPhoto)
                ) {
                    HeroVilla.ROOF_ONLY -> R.drawable.hero_house_roof
                    HeroVilla.GROUND_ONLY ->
                        R.drawable.hero_house_ground
                    else -> R.drawable.hero_house
                }
                Image(
                    painter = painterResource(villaRes),
                    contentDescription = "Illustration de maison",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }

            // Viseur du point exact pendant le glisser.
            dragging?.let { pin ->
                val pos = positions[pin]
                    ?: DEFAULT_HERO_PINS.getValue(pin)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(
                        size.width * pos.x, size.height * pos.y,
                    )
                    drawCircle(
                        Color.Black.copy(alpha = 0.5f),
                        radius = 9.dp.toPx(), center = center,
                    )
                    drawCircle(
                        pinColor(pin), radius = 5.dp.toPx(),
                        center = center,
                    )
                    drawCircle(
                        Color.White, radius = 2.dp.toPx(),
                        center = center,
                    )
                    drawLine(
                        pinColor(pin),
                        Offset(center.x, center.y - 16.dp.toPx()),
                        Offset(center.x, center.y + 16.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                    drawLine(
                        pinColor(pin),
                        Offset(center.x - 16.dp.toPx(), center.y),
                        Offset(center.x + 16.dp.toPx(), center.y),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
            }

            pins.forEach { pin ->
                val pos = positions[pin]
                    ?: DEFAULT_HERO_PINS.getValue(pin)
                val isDragging = dragging == pin
                val isSelected = selected == pin
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                // Étiquette jamais hors écran, même
                                // épingle au bord (réseau à gauche).
                                x = ((widthPx * pos.x).roundToInt() -
                                    with(density) { 34.dp.toPx() }
                                        .roundToInt())
                                    .coerceIn(
                                        0,
                                        (widthPx - with(density) {
                                            68.dp.toPx()
                                        }).roundToInt()
                                            .coerceAtLeast(0),
                                    ),
                                y = (heightPx * pos.y).roundToInt() -
                                    with(density) {
                                        (if (isDragging) 92.dp else 34.dp)
                                            .toPx()
                                    }.roundToInt(),
                            )
                        }
                        .width(68.dp)
                        .pointerInput(pin) {
                            detectDragGestures(
                                onDragStart = {
                                    selected = pin
                                    dragging = pin
                                },
                                onDragEnd = {
                                    dragging = null
                                    vm.setHeroPins(positions)
                                },
                                onDragCancel = { dragging = null },
                            ) { change, dragAmount ->
                                change.consume()
                                val current = positions[pin]
                                    ?: DEFAULT_HERO_PINS.getValue(pin)
                                positions = positions + (pin to
                                    HeroPinPos(
                                        current.x +
                                            dragAmount.x / widthPx,
                                        current.y +
                                            dragAmount.y / heightPx,
                                    ).clamped())
                            }
                        }
                        .clickable { selected = pin }
                        .padding(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isDragging) 44.dp else 36.dp)
                            .clip(CircleShape)
                            .background(
                                Color(0xFF0B0F14).copy(alpha = 0.88f),
                            )
                            .border(
                                if (isSelected) 2.5.dp else 1.5.dp,
                                pinColor(pin),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            pinIcon(pin),
                            contentDescription = pin.label,
                            tint = pinColor(pin),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        pin.label,
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        fontWeight = if (isSelected) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Normal
                        },
                        color = Color.White,
                        maxLines = 2,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                Color.Black.copy(alpha = 0.55f),
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }

        Text(
            selected?.let { pin ->
                val pos = positions[pin]
                    ?: DEFAULT_HERO_PINS.getValue(pin)
                "${pin.label} : ${(pos.x * 100).roundToInt()} % " +
                    "de la largeur, ${(pos.y * 100).roundToInt()} % " +
                    "de la hauteur."
            } ?: "Touchez une épingle pour la sélectionner, " +
                "glissez-la pour la déplacer.",
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                text = "Réinitialiser les positions",
                compact = true,
                onClick = {
                    positions = DEFAULT_HERO_PINS
                    vm.resetHeroPins()
                },
                modifier = Modifier.weight(1f),
            )
            AccentButton(
                text = "Terminer",
                compact = true,
                onClick = onClose,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "Positions enregistrées sur ce téléphone uniquement, " +
                "en pourcentages de l'image : elles restent justes " +
                "en mode mural et sur un autre écran. Sans " +
                "placement, les positions par défaut de " +
                "l'illustration s'appliquent.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
    }
}
