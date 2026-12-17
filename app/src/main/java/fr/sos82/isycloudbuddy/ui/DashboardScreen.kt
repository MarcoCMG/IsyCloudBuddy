package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ElectricCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import java.time.LocalDate
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.gridMeterDisplayName
import fr.sos82.isycloudbuddy.domain.heroPvDisplay
import fr.sos82.isycloudbuddy.domain.houseDisplayW
import fr.sos82.isycloudbuddy.domain.houseFromCloudFallback
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    station: Station,
    fetchedAtMs: Long,
    fromCache: Boolean,
    demo: Boolean,
    history: List<fr.sos82.isycloudbuddy.domain.HistorySample> = emptyList(),
    socLowPercent: Int = 15,
    socHighPercent: Int = 95,
    tariff: TariffSettings = TariffSettings(),
    tempoColors: Map<LocalDate, TempoColor> = emptyMap(),
    onOpenWall: () -> Unit = {},
    liveActivating: Boolean = false,
    liveActive: Boolean = false,
    liveRemainingSec: Int = 0,
    onToggleLive: () -> Unit = {},
    forecast: fr.sos82.isycloudbuddy.domain.ForecastData? = null,
    forecastSettings: fr.sos82.isycloudbuddy.domain.ForecastSettings =
        fr.sos82.isycloudbuddy.domain.ForecastSettings(),
    onNavigate: ((HeroTarget) -> Unit)? = null,
    expert: Boolean = false,
    standalone: Boolean = false,
    hasSources: Boolean = true,
    heroCustom: fr.sos82.isycloudbuddy.domain.HeroCustomization =
        fr.sos82.isycloudbuddy.domain.HeroCustomization(),
    heroPhoto: androidx.compose.ui.graphics.ImageBitmap? = null,
    onExpertChange: (Boolean) -> Unit = {},
    dayCurveHidden: Set<String> = emptySet(),
    onToggleDayCurve: (String) -> Unit = {},
    // Puissances du jour Local / Cloud (v0.3.25).
    dayCurveSource: fr.sos82.isycloudbuddy.domain.DayCurveSource =
        fr.sos82.isycloudbuddy.domain.DayCurveSource.LOCAL,
    dayCurveCloudAvailable: Boolean = false,
    dayCurveCloudEntry: PastCloudCurve? = null,
    dayCurveCloudLoading: Boolean = false,
    dayCurveExternalLabels: List<String> = emptyList(),
    refreshMinutes: Int = 3,
    onDayCurveSourceChange: (
        fr.sos82.isycloudbuddy.domain.DayCurveSource,
    ) -> Unit = {},
    onLoadDayCurveCloud: () -> Unit = {},
    onRetryDayCurveCloud: () -> Unit = {},
    smartMeter: fr.sos82.isycloudbuddy.domain
        .IsySmartMeterSettings =
        fr.sos82.isycloudbuddy.domain.IsySmartMeterSettings(),
    titanData: List<fr.sos82.isycloudbuddy.domain
        .TitanLocalData> = emptyList(),
    /** Note Expert discrète pendant une pause cloud 429/503. */
    cloudRateLimitNote: String? = null,
) {
    val live = station.live
    val day = station.energy(Period.DAY)
    val dayCheck = EnergyMath.periodCheck(day)
    val evse = station.devices.firstOrNull { it.isEvse }

    val barInsets = LocalBarInsets.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = PAGE_SIDE_MARGIN_DP, end = PAGE_SIDE_MARGIN_DP,
                top = 12.dp + barInsets.top,
                bottom = 12.dp + barInsets.bottom,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Sélecteur Simple/Expert en première page (v0.3.14) :
        // il était perdu dans les Réglages. Simple = l'essentiel
        // pour tout le monde ; Expert = maximum d'informations
        // (Wi-Fi par appareil, champs bruts, écarts, diagnostic).
        // Bascule immédiate partout, aucun chiffre ne change.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment =
                androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Affichage",
                    style = MaterialTheme.typography.titleSmall,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                )
                Text(
                    if (expert) {
                        "Détail complet"
                    } else {
                        "L'essentiel"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                )
            }
            DisplayModeToggle(
                expert = expert,
                onChange = onExpertChange,
            )
            Spacer(Modifier.width(8.dp))
            // Bouton mode mural en première page, à droite du
            // sélecteur Simple/Expert (v0.3.64-dev) : plus besoin
            // d'aller en bas des Réglages pour le réactiver.
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(IsyColors.Surface)
                    .border(1.dp, IsyColors.Border, RoundedCornerShape(50))
                    .clickable { onOpenWall() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Filled.Tv,
                    contentDescription = "Ouvrir le mode mural",
                    tint = IsyColors.Accent,
                    modifier = Modifier.height(18.dp),
                )
                Text(
                    "Mural",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }

        // Pause cloud demandée par le serveur (429/503) : note
        // discrète en Expert seulement, les valeurs affichées
        // restent les dernières connues (v0.3.63).
        if (expert && cloudRateLimitNote != null) {
            Text(
                cloudRateLimitNote,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        // Image maison aussi large que les modules du bas
        // (v0.3.80-dev) : même marge de page 12 dp, pastilles
        // et flux en coordonnées relatives recalés d'eux-mêmes.
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment =
                androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                HeroScene(
                    station,
                    modifier = Modifier.fillMaxWidth(),
                    panelSettings = forecastSettings,
                    onNavigate = onNavigate,
                    custom = heroCustom,
                    photo = heroPhoto,
                    expert = expert,
                )
            }
            HeroForecastCard(
                forecast = heroForecastSummary(
                    forecast, forecastSettings, station, demo,
                ),
                configured = forecastSettings.isConfigured || demo,
                onClick = onNavigate?.let { nav ->
                    { nav(HeroTarget.PRODUCTION) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (standalone && !hasSources) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.Home,
                    "Bienvenue, sans compte Isypower",
                    IsyColors.Accent,
                )
                Text(
                    "Ajoutez votre premier équipement dans le module " +
                        "Appareils, bouton « Ajouter un appareil » : " +
                        "micro-onduleur Deye ou Hoymiles pour la " +
                        "production, compteur Shelly ou Solarman " +
                        "pour le réseau et la maison, batterie Titan " +
                        "en mode local. Chaque source se teste avant " +
                        "enregistrement. Vous pourrez ajouter un " +
                        "compte Isypower plus tard, depuis les " +
                        "Réglages, sans rien perdre.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        // Commande refresh « Live » (2 minutes) + heure de mise à jour,
        // juste sous la maison, bien visibles. Sans compte, pas de
        // Live cloud : les sources locales se relisent en continu.
        if (!standalone) Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            LiveButton(
                activating = liveActivating,
                active = liveActive,
                remainingSec = liveRemainingSec,
                onToggle = onToggleLive,
            )
            // Coût du jour discret à côté du Live (v0.3.65),
            // remplace « Mis à jour à … » : import estimé du
            // jour + abonnement proratisé si renseigné.
            // Détail des rafraîchements : Expert uniquement.
            val daySubscription = fr.sos82.isycloudbuddy.domain
                .subscriptionForPeriod(
                    tariff.subscriptionMonthlyEur, Period.DAY,
                    java.time.LocalDate.now(),
                )
            val dayImportCost = fr.sos82.isycloudbuddy.domain
                .estimatePeriodCost(
                    day.gridImportKwh ?: 0.0,
                    day.gridExportKwh ?: 0.0,
                    day.productionKwh ?: 0.0,
                    tariff, observed = null,
                ).breakdown.importCostEur
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (dayImportCost != null) {
                    "Coût du jour " +
                        formatEur(dayImportCost + daySubscription) +
                        if (daySubscription > 0.0) {
                            " · abo. inclus"
                        } else {
                            ""
                        }
                } else {
                    ""
                },
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = IsyColors.TextSecondary,
                maxLines = 1,
            )
            if (expert && liveActive) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "Valeurs en direct, ~6 s",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }

        // FlowRow : les pastilles d'état passent à la ligne au lieu de se
        // compresser ou de déborder sur écran étroit.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (demo) StatusChip("Mode démo", IsyColors.Warning)
            if (standalone) {
                StatusChip("Sans compte Isypower", IsyColors.Accent)
            }
            if (fromCache && !demo) StatusChip("Données en cache", IsyColors.Warning)
            if (station.upgradeAvailable == true) {
                StatusChip("⬆ Mise à jour Isypower disponible", IsyColors.Warning)
            }
        }

        AlertsCard(station, socLowPercent, socHighPercent)

        TariffNowCard(tariff, tempoColors, demo)

        HistoryCard(
            station, history, demo,
            hiddenSeries = dayCurveHidden,
            onToggleSeries = onToggleDayCurve,
            source = dayCurveSource,
            cloudAvailable = dayCurveCloudAvailable,
            cloudEntry = dayCurveCloudEntry,
            cloudLoading = dayCurveCloudLoading,
            externalSourceLabels = dayCurveExternalLabels,
            refreshMinutes = refreshMinutes,
            onSourceChange = onDayCurveSourceChange,
            onLoadCloud = onLoadDayCurveCloud,
            onRetryCloud = onRetryDayCurveCloud,
            smartMeter = smartMeter,
        )

        // Puissances instantanées : une seule source (info centrale).
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.SolarPower, "Puissances instantanées", IsyColors.Solar)
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(formatPowerAbsW(live.totalPvPowerW), "Production PV totale", IsyColors.Solar)
                }
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(formatPowerAbsW(houseDisplayW(live)), "Consommation maison", IsyColors.Accent)
                }
            }
            Spacer(Modifier.height(10.dp))
            SensorRow(EnergyMath.gridLabel(live.gridPowerW), formatPowerAbsW(live.gridPowerW))
            live.gridSourceLabel?.let { label ->
                SensorRow("Compteur qui fait foi", label)
            }
            if (expert && live.gridPowerIsypowerW != null &&
                live.gridPowerW != null &&
                live.gridPowerIsypowerW != live.gridPowerW
            ) {
                SensorRow(
                    "Compteur Isypower (comparaison)",
                    formatPowerAbsW(live.gridPowerIsypowerW) +
                        " · écart " + formatPowerW(
                            live.gridPowerW - live.gridPowerIsypowerW,
                        ),
                )
            }
            val presence = fr.sos82.isycloudbuddy.domain
                .InstallationPresence.of(station)
            if (presence.hasBattery) {
                val batteryDisplay = EnergyMath.batteryDisplay(live)
                SensorRow(
                    batteryDisplay.label,
                    formatPowerAbsW(batteryDisplay.powerW),
                )
                batteryDisplay.detail?.let {
                    SensorRow("Détail charge", it)
                }
            }
            // Champs décochés retirés de l'Accueil (v0.3.53-dev),
            // total PV réel inchangé, part masquée signalée.
            val pvDisplay = heroPvDisplay(
                settings = forecastSettings,
                placements = live.pvByPlacementW,
                roofW = live.pvPowerW,
                groundW = live.batteryPvPowerW,
            )
            if (live.pvByPlacementW.isNotEmpty()) {
                pvDisplay.detailPlacements.forEach { (name, watts) ->
                    SensorRow("PV $name", formatPowerAbsW(watts))
                }
            } else {
                if (presence.hasMicroInverter && pvDisplay.showRoof) {
                    SensorRow(
                        "PV toit (micro-onduleurs)",
                        formatPowerAbsW(live.pvPowerW),
                    )
                }
                if (presence.hasBattery && pvDisplay.showGround) {
                    SensorRow(
                        "PV sol (panneaux Titan)",
                        formatPowerAbsW(live.batteryPvPowerW),
                    )
                }
            }
            if (pvDisplay.hasHiddenPart) {
                SensorRow(
                    "PV part masquée (incluse au total)",
                    formatPowerAbsW(pvDisplay.hiddenW),
                )
            }
            if (evse != null) {
                SensorRow("Borne de recharge", formatPowerAbsW(live.evPowerW))
                SensorRow(
                    "Charges totales (maison + borne)",
                    formatPowerAbsW(
                        (houseDisplayW(live) ?: 0.0) + (live.evPowerW ?: 0.0)
                    ),
                )
            }
            station.installedCapacityW?.let {
                SensorRow("Capacité installée", formatPowerAbsW(it))
            }
            val balance = EnergyMath.balanceConsumptionW(live)
            if (expert && balance != null) {
                // Équation chiffrée du moment (v0.3.5), recoupable à
                // la main : PV AC + réseau signé − batterie AC − borne.
                SensorRow(
                    "Équation maison : PV AC ${formatPowerW(live.acPvPowerW)}" +
                        " + réseau ${formatPowerW(live.gridPowerW)}" +
                        (if (presence.hasBattery) {
                            " − batterie AC " +
                                formatPowerW(live.batteryPowerW)
                        } else "") +
                        (if (evse != null) {
                            " − borne " +
                                formatPowerW(live.evPowerW ?: 0.0)
                        } else "") +
                        " · compteur : " +
                        gridMeterDisplayName(live.gridSourceLabel),
                    "= ${formatPowerW(balance)}",
                )
                if (houseFromCloudFallback(live)) {
                    SensorRow(
                        "Maison affichée : consommation cloud lue " +
                            "(repli, bilan AC négatif)",
                        formatPowerAbsW(houseDisplayW(live)),
                    )
                } else if (live.consumptionFromBalance) {
                    SensorRow(
                        "Maison recalculée depuis le bilan AC (source externe)",
                        formatPowerAbsW(live.consumptionW),
                    )
                }
                live.houseBalanceNegativeW?.let { negative ->
                    SensorRow(
                        if (houseFromCloudFallback(live)) {
                            "Incohérence : bilan AC négatif, " +
                                "repli cloud lu"
                        } else {
                            "Incohérence : bilan AC négatif, " +
                                "maison planchée à 0"
                        },
                        formatPowerW(negative),
                        valueColor = IsyColors.Warning,
                    )
                }
                if (expert && live.consumptionCloudW != null) {
                    SensorRow(
                        "Maison cloud brute (sans production externe)",
                        formatPowerAbsW(live.consumptionCloudW),
                    )
                    SensorRow(
                        "Écart maison corrigée − cloud",
                        formatPowerW(
                            (houseDisplayW(live) ?: 0.0) -
                                (live.consumptionCloudW ?: 0.0),
                        ),
                    )
                }
            }
            if (expert && balance != null &&
                live.consumptionW != null &&
                !live.consumptionFromBalance
            ) {
                val residual = live.consumptionW - balance
                SensorRow(
                    "Contrôle bilan AC (maison − PV AC − réseau" +
                        (if (presence.hasBattery) " + batterie AC" else "") +
                        (if (evse != null) " + borne" else "") + ")",
                    formatPowerW(residual),
                    valueColor = if (abs(residual) <= 100.0) {
                        IsyColors.AccentGreen
                    } else {
                        IsyColors.Warning
                    },
                )
                // Micro prise backup (v0.3.52-dev) : trancher
                // si sa production est déjà comptée. Attente
                // simple : le résidu le plus proche de 0.
                val microW = fr.sos82.isycloudbuddy.domain
                    .TitanBackup.totalProductionW(
                        titanData.filter { data ->
                            station.devices.any { device ->
                                device.isBattery &&
                                    device.deviceId ==
                                    data.deviceId
                            }
                        },
                    )
                if (microW != null && microW > 0.0) {
                    SensorRow(
                        "Micro backup (info, hors total PV)",
                        formatPowerAbsW(microW),
                    )
                    SensorRow(
                        "Résidu si micro ajouté aux sources",
                        formatPowerW(
                            fr.sos82.isycloudbuddy.domain
                                .TitanBackup
                                .residualWithMicro(
                                    residual, microW,
                                ),
                        ),
                    )
                    Text(
                        fr.sos82.isycloudbuddy.domain
                            .TitanBackup.verdictText(
                                residual, microW,
                            ),
                        style = MaterialTheme.typography
                            .bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }

        // Batterie : SOC + jauge, seulement si une batterie existe.
        if (station.devices.any { it.isBattery }
        ) BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.BatteryChargingFull, "Batterie", IsyColors.AccentGreen)
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(formatPercent(live.batterySocPercent), "État de charge", IsyColors.AccentGreen)
                }
                Column(modifier = Modifier.weight(1f)) {
                    BigMetric(
                        formatPowerAbsW(EnergyMath.batteryDisplay(live).powerW),
                        EnergyMath.batteryLabel(live).substringAfter("· ").trim()
                            .replaceFirstChar { it.uppercase() },
                        IsyColors.TextPrimary,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Gauge(
                fraction = ((live.batterySocPercent ?: 0.0) / 100.0).toFloat(),
                color = IsyColors.AccentGreen,
            )
        }

        // Borne de recharge, uniquement si découverte.
        if (evse != null) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(Icons.Filled.ElectricCar, "Borne de recharge", IsyColors.AccentBlue)
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        BigMetric(
                            formatPowerAbsW(evse.evseChargingPowerW ?: live.evPowerW),
                            "Puissance en charge",
                            IsyColors.AccentBlue,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        BigMetric(formatPowerAbsW(evse.evseAcPowerW), "Arrivée AC", IsyColors.TextPrimary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                SensorRow(
                    "État",
                    when (evse.evseCmd?.started) {
                        true -> "Démarrée"
                        false -> "Arrêtée"
                        null -> "—"
                    },
                )
                SensorRow("Mode de contrôle", evseModeLabel(evse.evseCmd?.controlMode))
                SensorRow("Énergie du jour", formatEnergyKwh(day.evKwh))
                SensorRow("Priorité de charge", when (station.evsePriority) {
                    true -> "Borne"
                    false -> "Titan"
                    null -> "—"
                })
            }
        }

        // Énergie du jour : production (extraData) + rapport, lignes tracées.
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Today, "Énergie du jour", IsyColors.Accent)
            SensorRow("Production", formatEnergyKwh(day.productionKwh))
            SensorRow("Consommation", formatEnergyKwh(day.consumptionKwh))
            SensorRow("Import réseau", formatEnergyKwh(day.gridImportKwh))
            SensorRow("Export réseau", formatEnergyKwh(day.gridExportKwh))
            if (station.devices.any { it.isBattery }) {
                SensorRow("Charge batterie", formatEnergyKwh(day.batteryChargeKwh))
                SensorRow("Décharge batterie", formatEnergyKwh(day.batteryDischargeKwh))
            }
            if (evse != null) {
                SensorRow("Borne de recharge", formatEnergyKwh(day.evKwh))
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        formatPercent(dayCheck.selfConsumptionPercent),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = IsyColors.Solar,
                    )
                    Text(
                        "Autoconsommation",
                        style = MaterialTheme.typography.labelMedium,
                        color = IsyColors.TextSecondary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        formatPercent(dayCheck.coverPercent),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = IsyColors.AccentGreen,
                    )
                    Text(
                        "Couverture",
                        style = MaterialTheme.typography.labelMedium,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }

        // Expert : paramètres Wi-Fi et détail par appareil,
        // directement sur la première page (v0.3.14).
        if (expert && station.devices.isNotEmpty()) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.Power,
                    "Expert — Wi-Fi et appareils",
                    IsyColors.Accent,
                )
                station.devices.forEach { device ->
                    Text(
                        device.name +
                            (device.typeName?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = IsyColors.TextPrimary,
                        maxLines = 1,
                    )
                    SensorRow(
                        "  Réseau Wi-Fi (SSID)",
                        device.wifiName ?: "non remonté",
                    )
                    SensorRow(
                        "  Signal Wi-Fi",
                        device.wifiRssiDbm?.let {
                            "${it.toInt()} dBm"
                        } ?: "non remonté",
                    )
                    SensorRow(
                        "  Adresse IP",
                        device.ipAddress ?: "non remontée",
                    )
                    SensorRow(
                        "  Canal Wi-Fi",
                        device.wifiChannel?.toString()
                            ?: "non remonté par le cloud",
                    )
                    SensorRow(
                        "  Firmware",
                        device.softwareVersion ?: "non remonté",
                    )
                    SensorRow(
                        "  État",
                        when (device.onlineState) {
                            1 -> "en ligne"
                            0 -> "hors ligne"
                            else -> "inconnu"
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    "Paramètres lus dans le cloud Isypower " +
                        "(device/wifi) ; un champ « non remonté » " +
                        "n'est pas inventé. Séries masquées et " +
                        "détail complet dans Appareils.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Power, "Mise à jour", IsyColors.TextSecondary)
            if (!standalone) {
                SensorRow("Dernière mesure cloud", live.lastUpdate ?: "—")
            }
            SensorRow(
                "Dernière récupération",
                if (fetchedAtMs > 0) {
                    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(fetchedAtMs))
                } else {
                    "—"
                },
            )
            Text(
                if (standalone) {
                    "Sans compte Isypower : les valeurs viennent de " +
                        "vos équipements connectés, relus en continu " +
                        "en local et toutes les ~5 minutes pour les " +
                        "sources cloud externes."
                } else {
                    "Le cloud Isypower actualise ses données environ " +
                        "toutes les 3 minutes : les valeurs affichées " +
                        "ne sont pas en temps réel."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        // Mises à jour firmware Isypower (v0.3.65) : fin
        // d'Accueil, lecture seule vérifiée au lancement,
        // aucun déclenchement, appareil absent jamais mentionné.
        val firmware = fr.sos82.isycloudbuddy.domain
            .firmwareLines(station.devices)
        val firmwareSummary = fr.sos82.isycloudbuddy.domain
            .firmwareSummary(firmware)
        if (firmwareSummary != null) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.Power,
                    "Mises à jour des appareils Isypower",
                    IsyColors.TextSecondary,
                )
                Text(
                    firmwareSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (firmware.any { it.updateAvailable }) {
                        Color(0xFFF59E0B)
                    } else {
                        IsyColors.TextSecondary
                    },
                )
                firmware.forEach { line ->
                    SensorRow(
                        line.name +
                            (line.version?.let { " · v$it" } ?: ""),
                        line.stateLabel,
                    )
                }
                Text(
                    "Vérifié au lancement de l'application, " +
                        "en lecture seule : aucune mise à jour " +
                        "n'est déclenchée ici.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Text(
                "Flux : les points défilent dans le sens de l'énergie, " +
                    "d'autant plus vite que la puissance est élevée ; " +
                    "à 0 W, la ligne reste en trace discrète." +
                    if (standalone) {
                        ""
                    } else {
                        " La borne s'ajoute à la consommation maison."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

fun evseModeLabel(mode: Int?): String = when (mode) {
    0 -> "Intelligent"
    1 -> "Manuel"
    2 -> "Hybride"
    else -> "—"
}

fun batteryControlModeLabel(mode: Int?): String = when (mode) {
    0 -> "Intelligent"
    1 -> "Manuel"
    2 -> "Calendrier"
    else -> "—"
}

fun batteryManualModeLabel(mode: Int?): String = when (mode) {
    0 -> "Veille"
    1 -> "Charge"
    2 -> "Décharge"
    else -> "—"
}

fun clusterModeLabel(mode: Int?): String = when (mode) {
    1000 -> "Maître"
    1001 -> "Esclave"
    1002 -> "Autonome"
    else -> "—"
}
