package fr.sos82.isycloudbuddy.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.priceAt
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Mode mural plein écran : paysage forcé, écran maintenu allumé, barres
 * système masquées, Hero et gros chiffres lisibles de loin. Sortie par
 * appui long n'importe où ou bouton discret en haut à droite.
 * Luminosité réduite la nuit (22 h – 6 h) si l'option est activée.
 * Le rafraîchissement suit le rythme réglé dans l'application.
 */
@Composable
fun WallScreen(
    station: Station,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    nightDim: Boolean,
    onExit: () -> Unit,
    liveActivating: Boolean = false,
    liveActive: Boolean = false,
    liveRemainingSec: Int = 0,
    onToggleLive: () -> Unit = {},
    forecast: fr.sos82.isycloudbuddy.domain.ForecastData? = null,
    forecastSettings: fr.sos82.isycloudbuddy.domain.ForecastSettings =
        fr.sos82.isycloudbuddy.domain.ForecastSettings(),
    demo: Boolean = false,
    onNavigate: ((HeroTarget) -> Unit)? = null,
    heroCustom: fr.sos82.isycloudbuddy.domain.HeroCustomization =
        fr.sos82.isycloudbuddy.domain.HeroCustomization(),
    heroPhoto: androidx.compose.ui.graphics.ImageBitmap? = null,
    custom: fr.sos82.isycloudbuddy.domain.WallCustomization =
        fr.sos82.isycloudbuddy.domain.WallCustomization(),
) {
    val context = LocalContext.current
    val activity = context as? Activity

    DisposableEffect(activity) {
        val window = activity?.window
        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            activity?.requestedOrientation =
                previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val live = station.live
    val isNight = now.hour >= 22 || now.hour < 6

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IsyColors.Background)
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onExit() })
            }
            .padding(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1.25f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
            ) {
                HeroScene(
                    station,
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .align(Alignment.CenterHorizontally),
                    panelSettings = forecastSettings,
                    onNavigate = onNavigate,
                    custom = heroCustom,
                    photo = heroPhoto,
                    showChips = custom.showChips,
                )
                // Prévision mural : seulement si choisie dans la
                // personnalisation ET si un résumé existe. Avant,
                // la barre était toujours composée (placeholder
                // « non configurée » ou tronquée en paysage) :
                // reste parasite signalé en v0.3.58.
                val wallForecast = if (custom.showForecast) {
                    heroForecastSummary(
                        forecast, forecastSettings, station, demo,
                    )
                } else {
                    null
                }
                if (wallForecast != null) {
                    Spacer(Modifier.height(6.dp))
                    HeroForecastCard(
                        forecast = wallForecast,
                        configured = true,
                        onClick = onNavigate?.let { nav ->
                            { nav(HeroTarget.PRODUCTION) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveButton(
                        activating = liveActivating,
                        active = liveActive,
                        remainingSec = liveRemainingSec,
                        onToggle = onToggleLive,
                    )
                    Spacer(Modifier.padding(horizontal = 6.dp))
                    Text(
                        station.name + " · appui long pour quitter le mode mural",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (custom.showClock || tariff.contract == ContractType.TEMPO) Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (custom.showClock) {
                        Text(
                            now.format(DateTimeFormatter.ofPattern("HH:mm")),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Bold,
                            color = IsyColors.TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            now.format(
                                DateTimeFormatter.ofPattern(
                                    "EEEE d MMMM", Locale.FRANCE,
                                )
                            ).replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodyMedium,
                            color = IsyColors.TextSecondary,
                            maxLines = 1,
                        )
                        }
                    }
                    if (custom.showTariff &&
                        tariff.contract == ContractType.TEMPO
                    ) {
                        val today = tempoDateAt(Instant.ofEpochMilli(nowMs), zone)
                        TempoDot(tempoColors[today], "Aujourd'hui")
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        TempoDot(tempoColors[today.plusDays(1)], "Demain")
                    }
                }
                if (custom.showDetail) WallMetric("Production PV totale", formatPowerAbsW(live.totalPvPowerW), IsyColors.Solar)
                if (custom.showDetail) WallMetric("Maison", formatPowerAbsW(live.consumptionW), IsyColors.Accent)
                if (custom.showDetail) WallMetric(
                    EnergyMath.gridLabel(live.gridPowerW),
                    formatPowerAbsW(live.gridPowerW),
                    IsyColors.AccentBlue,
                )
                if (custom.showDetail && station.devices.any { it.isBattery }) WallMetric(
                    "Batterie · " + EnergyMath.batteryLabel(live)
                        .substringAfter("· ").trim(),
                    formatPercent(live.batterySocPercent) +
                        " · " + formatPowerAbsW(
                            EnergyMath.batteryDisplay(live).powerW
                        ),
                    IsyColors.AccentGreen,
                )
                if (custom.showDetail && station.devices.any { it.isEvse }) {
                    WallMetric(
                        "Borne de recharge",
                        formatPowerAbsW(live.evPowerW),
                        Color(0xFFA78BFA),
                    )
                }
                val price = priceAt(
                    tariff, Instant.ofEpochMilli(nowMs), zone, tempoColors,
                )
                if (custom.showTariff && price.priceEurKwh != null) {
                    Text(
                        "Prix en cours : ${price.label} · " +
                            String.format(
                                Locale.FRANCE, "%.4f €/kWh", price.priceEurKwh,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = IsyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        IconButton(
            onClick = onExit,
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Quitter le mode mural",
                tint = IsyColors.TextSecondary,
            )
        }
        if (nightDim && isNight) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
            )
        }
    }
}

@Composable
private fun WallMetric(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = IsyColors.TextSecondary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        Text(
            value,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun TempoDot(color: TempoColor?, label: String) {
    val dotColor = when (color) {
        TempoColor.BLUE -> Color(0xFF38BDF8)
        TempoColor.WHITE -> Color(0xFFF1F5F9)
        TempoColor.RED -> Color(0xFFF87171)
        null -> IsyColors.Border
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(dotColor)
                .padding(9.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = IsyColors.TextSecondary,
            maxLines = 1,
        )
    }
}
