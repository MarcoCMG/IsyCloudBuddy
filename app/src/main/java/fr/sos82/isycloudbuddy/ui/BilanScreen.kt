package fr.sos82.isycloudbuddy.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.EnergyMath
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.balanceDirectionLabel
import fr.sos82.isycloudbuddy.domain.economicBalance
import fr.sos82.isycloudbuddy.domain.formatSignedEur
import fr.sos82.isycloudbuddy.domain.estimatePeriodCost
import fr.sos82.isycloudbuddy.domain.PvSample
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.earliestHistoryDate
import fr.sos82.isycloudbuddy.domain.integrateSamples
import fr.sos82.isycloudbuddy.domain.subscriptionForPeriod
import fr.sos82.isycloudbuddy.domain.pastDayEnergies
import java.time.LocalDate
import java.time.ZoneId
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.util.Locale

/**
 * Module Bilan : énergies et taux par période, export CSV du bilan affiché,
 * économies estimées si les prix sont renseignés dans les Réglages.
 *
 * Sources : production = extraData.production (info centrale) ;
 * autres énergies et taux = rapport cloud de la période, affichés tels
 * quels. Borne additive, hors consommation maison.
 *
 * Coûts selon le contrat (Base / HP-HC / Tempo) : le cloud ne donne pas
 * la répartition HP/HC, donc deux méthodes toujours libellées —
 * relevé local (intégration des échantillons horodatés, couverture
 * affichée) si la couverture suffit, sinon estimation (répartition
 * observée ou théorique) appliquée aux énergies cloud.
 * Bilan = autoconsommation valorisée au prix moyen d'import
 *       + injection × prix de revente − coût d'import.
 * Hors abonnement.
 */
@Composable
fun BilanScreen(
    station: Station,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
    demo: Boolean,
    expert: Boolean = false,
    standalone: Boolean = false,
    pvSamples: List<PvSample> = emptyList(),
    pvSources: List<PvSourceConfig> = emptyList(),
    pastShellyDays: Map<String, PastShellyDay> = emptyMap(),
    pastShellyLoading: String? = null,
    onLoadPastShellyDay: (LocalDate) -> Unit = {},
    pastCloudPeriods: Map<String, PastCloudPeriod> = emptyMap(),
    pastCloudLoading: String? = null,
    pastCloudLoadingSinceMs: Long? = null,
    pastCloudCurveLoading: String? = null,
    pastCloudCurveLoadingSinceMs: Long? = null,
    onLoadPastCloudPeriod: (Long, Period, LocalDate) -> Unit = { _, _, _ -> },
    cloudKey: (Long, Period, LocalDate) -> String = { id, p, d ->
        "$id|${p.name}|$d"
    },
    statsSelection: Set<String> = emptySet(),
    onToggleStatsSelection: (String) -> Unit = {},
    meterSources: List<fr.sos82.isycloudbuddy.domain.MeterSourceConfig> =
        emptyList(),
    meterData: List<fr.sos82.isycloudbuddy.domain.MeterData> =
        emptyList(),
    gridChoice: fr.sos82.isycloudbuddy.domain.GridMeterChoice =
        fr.sos82.isycloudbuddy.domain.GridMeterChoice.ISYPOWER,
    pastDeviceStats: Map<String, PastDeviceStats> = emptyMap(),
    pastDeviceStatsLoading: String? = null,
    onLoadDeviceStats: (Long, LocalDate) -> Unit = { _, _ -> },
    pastMeterDays: Map<String, PastMeterDay> = emptyMap(),
    onLoadMeterDays: (LocalDate) -> Unit = {},
    pastCloudCurves: Map<String, PastCloudCurve> = emptyMap(),
    onLoadPastCloudCurve: (Long, LocalDate) -> Unit =
        { _, _ -> },
    onRetryPastCloud: (Long, Period, LocalDate) -> Unit =
        { _, _, _ -> },
    /** Routeurs F1ATB (v0.3.30) : information, jamais additionnés. */
    f1atbData: List<fr.sos82.isycloudbuddy.domain.F1atbData> =
        emptyList(),
) {
    var period by remember { mutableStateOf(Period.DAY) }
    // Navigation périodes passées : depuis la v0.3.12, le passé
    // est d'abord LU dans le cloud Isypower (jour/mois/année,
    // comme l'application officielle) ; l'historique local et la
    // mémoire d'un Shelly local restent en complément/contrôle.
    // Sans compte ou en démo : comportement v0.3.11 inchangé.
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var selectedDate by remember { mutableStateOf(today) }
    var monthAnchor by remember {
        mutableStateOf(today.withDayOfMonth(1))
    }
    var yearAnchor by remember {
        mutableStateOf(today.withDayOfYear(1))
    }
    val anchor = when (period) {
        Period.MONTH -> monthAnchor
        Period.YEAR -> yearAnchor
        else -> selectedDate
    }
    val isPastDay = period == Period.DAY && selectedDate != today
    val isPastPeriod = period != Period.TOTAL &&
        !fr.sos82.isycloudbuddy.domain.isCurrentPeriod(
            period, anchor, today,
        )
    val hasCloud = !demo && !standalone
    LaunchedEffect(selectedDate, period) {
        if (isPastDay && !demo) onLoadPastShellyDay(selectedDate)
    }
    LaunchedEffect(period, anchor, station.stationId, hasCloud) {
        if (isPastPeriod && hasCloud) {
            onLoadPastCloudPeriod(station.stationId, period, anchor)
            if (period == Period.DAY) {
                onLoadPastCloudCurve(station.stationId, anchor)
            }
        }
    }
    val energy = station.energy(period)
    val rates = station.rates(period)
    val check = EnergyMath.periodCheck(energy)
    val presence = fr.sos82.isycloudbuddy.domain
        .InstallationPresence.of(station)
    val hasEvse = presence.hasEvse
    val hasBattery = presence.hasBattery
    val hasShelly = meterSources.any {
        it.enabled && it.kind ==
            fr.sos82.isycloudbuddy.domain.MeterSourceKind.SHELLY
    }
    val hasExternalPv = pvSources.any { it.enabled }
    val context = LocalContext.current
    var exportMessage by remember { mutableStateOf<String?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            val csv = buildBilanCsv(station, period, tariff, tempoColors, history)
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(csv.toByteArray(Charsets.UTF_8))
                }
                exportMessage = "Bilan ${period.label.lowercase()} exporté en CSV."
            } catch (e: Exception) {
                exportMessage = "Export impossible : ${e.message ?: "erreur d'écriture"}"
            }
        }
    }

    val barInsets = LocalBarInsets.current
    // Style verre fourni à la racine (v0.3.75-dev) : fond
    // dégradé et cartes verre comme tous les écrans.
    Box(modifier = Modifier.fillMaxSize()) {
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Period.entries.forEach { candidate ->
                FilterChip(
                    selected = period == candidate,
                    onClick = { period = candidate },
                    label = { ButtonLabel(candidate.label, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                        containerColor = IsyColors.Surface,
                        labelColor = IsyColors.TextSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (period != Period.TOTAL) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                when (period) {
                    Period.DAY -> DateNavBar(
                        selected = selectedDate,
                        today = today,
                        earliestWithData = earliestHistoryDate(
                            history, pvSamples, zone,
                        ),
                        onSelect = { selectedDate = it },
                    )
                    Period.MONTH -> PeriodNavBar(
                        period = period,
                        anchor = monthAnchor,
                        today = today,
                        onSelect = { monthAnchor = it },
                    )
                    Period.YEAR -> PeriodNavBar(
                        period = period,
                        anchor = yearAnchor,
                        today = today,
                        onSelect = { yearAnchor = it },
                    )
                    Period.TOTAL -> Unit
                }
                Text(
                    if (hasCloud) {
                        "Périodes passées : énergies et répartitions " +
                            "lues dans le cloud Isypower, comme " +
                            "l'application officielle" +
                            (if (hasExternalPv) {
                                " (périmètre Isypower : votre " +
                                    "production externe n'y " +
                                    "figure pas, elle est " +
                                    "affichée séparément quand " +
                                    "l'historique local la connaît)"
                            } else "") + "."
                    } else {
                        "Jours passés : énergies calculées depuis " +
                            "vos relevés locaux (depuis " +
                            "l'installation, 40 jours)" +
                            (if (hasShelly) {
                                " et import/export lus dans la " +
                                    "mémoire de votre compteur " +
                                    "Shelly local"
                            } else "") + "."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }

        // Boutons stats par appareil / par compteur (v0.3.12).
        val statsCloudEnergy = if (isPastPeriod && hasCloud) {
            pastCloudPeriods[
                cloudKey(station.stationId, period, anchor)
            ]?.report?.energy
        } else {
            energy.copy(
                gridImportKwh = energy.gridImportCloudKwh
                    ?: energy.gridImportKwh,
                gridExportKwh = energy.gridExportCloudKwh
                    ?: energy.gridExportKwh,
            )
        }
        if (isPastPeriod && hasCloud) {
            val key = cloudKey(station.stationId, period, anchor)
            CloudPeriodBilanCard(
                previousEnergy = fr.sos82.isycloudbuddy.domain
                    .previousPeriodAnchor(period, anchor)
                    ?.let { previous ->
                        pastCloudPeriods[
                            cloudKey(
                                station.stationId, period, previous,
                            )
                        ]?.report?.energy
                    },
                station = station,
                period = period,
                anchor = anchor,
                tariff = tariff,
                tempoColors = tempoColors,
                history = history,
                pvSamples = pvSamples,
                pvSources = pvSources,
                expert = expert,
                entry = pastCloudPeriods[key],
                loading = pastCloudLoading == key,
                loadingSinceMs = pastCloudLoadingSinceMs,
                curveLoading = pastCloudCurveLoading ==
                    anchor.toString(),
                curveLoadingSinceMs = pastCloudCurveLoadingSinceMs,
                shellyDay = if (period == Period.DAY) {
                    pastShellyDays[selectedDate.toString()]
                } else {
                    null
                },
                shellyLoading = period == Period.DAY &&
                    pastShellyLoading == selectedDate.toString(),
                curveEntry = if (period == Period.DAY) {
                    pastCloudCurves[anchor.toString()]
                } else {
                    null
                },
                onRetry = {
                    onRetryPastCloud(
                        station.stationId, period, anchor,
                    )
                },
            )
        } else if (isPastPeriod && period != Period.DAY) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.BarChart,
                    "Énergies — ${formatPeriodLabel(period, anchor, today)}",
                    IsyColors.Solar,
                )
                Text(
                    "Sans compte Isypower, les mois et années " +
                        "passés ne sont pas remontés : seuls le " +
                        "jour et votre historique local font foi, " +
                        "rien n'est inventé.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextSecondary,
                )
            }
        } else if (isPastDay) {
            PastDayBilanCard(
                station = station,
                date = selectedDate,
                tariff = tariff,
                tempoColors = tempoColors,
                history = history,
                pvSamples = pvSamples,
                pvSources = pvSources,
                shellyDay = pastShellyDays[selectedDate.toString()],
                shellyLoading = pastShellyLoading ==
                    selectedDate.toString(),
                demo = demo,
            )
        } else {
        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.BarChart, "Énergies — ${period.label.lowercase()}", IsyColors.Solar)
            SensorRow("Production", formatEnergyKwh(energy.productionKwh))
            if (period == Period.DAY && energy.productionDetail.isNotEmpty()) {
                energy.productionDetail.forEach { row ->
                    SensorRow(
                        "  " + row.label +
                            if (row.included) "" else " (hors total)",
                        formatEnergyKwh(row.kwh),
                    )
                    row.note?.let { note ->
                        Text(
                            "  $note",
                            style = MaterialTheme.typography.bodySmall,
                            color = IsyColors.TextSecondary,
                        )
                    }
                }
                val includedSum = energy.productionDetail
                    .filter { it.included }
                    .mapNotNull { it.kwh }.sum()
                SensorRow(
                    "  Somme des sources incluses",
                    formatEnergyKwh(includedSum),
                )
            }
            SensorRow("Consommation maison", formatEnergyKwh(energy.consumptionKwh))
            // Routeur F1ATB (v0.3.30) : déjà dans la
            // consommation maison, information seulement.
            f1atbData.filter { it.connected }.forEach { router ->
                SensorRow(
                    "  Dont routée (${router.label}, info)",
                    formatEnergyKwh(router.routedTodayKwh),
                )
            }
            if (hasEvse) {
                SensorRow("Borne de recharge", formatEnergyKwh(energy.evKwh))
                val totalLoad = (energy.consumptionKwh ?: 0.0) + (energy.evKwh ?: 0.0)
                SensorRow("Charges totales (maison + borne)", formatEnergyKwh(totalLoad))
            }
            SensorRow(
                "Consommation depuis PV",
                check.consumptionFromPvKwh?.let { formatEnergyKwh(it) }
                    ?: "non disponible",
            )
            SensorRow("Import réseau", formatEnergyKwh(energy.gridImportKwh))
            SensorRow("Export réseau", formatEnergyKwh(energy.gridExportKwh))
            if (hasBattery) {
                SensorRow("Charge batterie", formatEnergyKwh(energy.batteryChargeKwh))
                SensorRow("Décharge batterie", formatEnergyKwh(energy.batteryDischargeKwh))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Bilan : production + import" +
                    (if (hasBattery) " + décharge batterie" else "") +
                    " = consommation maison" +
                    (if (hasEvse) " + borne" else "") +
                    " + export" +
                    (if (hasBattery) " + charge batterie" else "") + ".",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            // Résidu (v0.3.18) : positif compatible avec la
            // charge DC Titan non ventilée = expliqué, pas
            // d'alerte orange ; négatif ou incompatible =
            // alerte conservée. Valeur jamais masquée.
            val hasTitanDc = station.live.dcPvPowerW != null ||
                station.devices.any { it.pvStrings.isNotEmpty() }
            val residualVerdict = EnergyMath.residualVerdict(
                check, energy, hasTitanDc,
            )
            check.residualKwh?.let { residual ->
                Text(
                    "Résidu du bilan : " +
                        String.format(Locale.FRANCE, "%+.1f kWh", residual) +
                        when (residualVerdict) {
                            EnergyMath.ResidualVerdict.COHERENT ->
                                " (cohérent, aux arrondis et " +
                                    "pertes près)."
                            EnergyMath.ResidualVerdict.EXPLAINED_DC ->
                                " — expliqué : compatible avec " +
                                    "la charge DC des panneaux " +
                                    "Titan, incluse dans " +
                                    "Production mais non ventilée " +
                                    "par le cloud dans Charge " +
                                    "batterie. Valeur affichée " +
                                    "telle quelle."
                            EnergyMath.ResidualVerdict.INCOHERENT ->
                                " — incohérent : une source est " +
                                    "fausse ou manquante, vérifiez " +
                                    "le détail par source " +
                                    "ci-dessus et les rôles des " +
                                    "connecteurs."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (
                        residualVerdict ==
                        EnergyMath.ResidualVerdict.INCOHERENT
                    ) {
                        IsyColors.Warning
                    } else {
                        IsyColors.TextSecondary
                    },
                )
            }
            energy.gridSourceLabel?.let { label ->
                Text(
                    "Import/export selon : $label.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            if (period == Period.DAY && energy.gridDayFromDevice) {
                Text(
                    "Import/export du jour lus dans l'historique " +
                        "interne du compteur (depuis minuit), pas " +
                        "calculés par l'application.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            if (period == Period.DAY && energy.gridDayPartial) {
                val since = if (energy.gridDayPartialSinceMs > 0) {
                    java.time.Instant.ofEpochMilli(
                        energy.gridDayPartialSinceMs,
                    ).atZone(ZoneId.systemDefault())
                        .format(
                            java.time.format.DateTimeFormatter
                                .ofPattern("HH:mm"),
                        )
                } else {
                    null
                }
                Text(
                    "Import/export du jour calculés par delta " +
                        "d'index" +
                        (since?.let { " depuis $it" } ?: "") +
                        " (base de minuit non connue pour ce " +
                        "compteur) : journée partielle, la valeur " +
                        "complète reviendra demain ou via " +
                        "l'historique de l'appareil en local.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
            }
            if (hasBattery && check.residualKwh != null &&
                residualVerdict ==
                EnergyMath.ResidualVerdict.INCOHERENT &&
                check.residualKwh > 0
            ) {
                Text(
                    "Un résidu positif peut aussi venir des " +
                        "panneaux Titan au sol : leur production " +
                        "du jour est incluse dans Production, mais " +
                        "leur charge DC des batteries n'est pas " +
                        "ventilée par le cloud dans Charge " +
                        "batterie. Le résidu reste affiché tel " +
                        "quel, jamais masqué.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            if ((expert || energy.gridDayPartial) &&
                energy.gridImportCloudKwh != null
            ) {
                SensorRow(
                    "Import cloud Isypower (contrôle)",
                    formatEnergyKwh(energy.gridImportCloudKwh),
                )
                SensorRow(
                    "Export cloud Isypower (contrôle)",
                    formatEnergyKwh(energy.gridExportCloudKwh),
                )
            }
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.Percent, "Taux — ${period.label.lowercase()}", IsyColors.AccentGreen)
            SensorRow("Couverture", formatPercent1(check.coverPercent))
            SensorRow("Autoconsommation", formatPercent1(check.selfConsumptionPercent))
            SensorRow("Consommation depuis PV", formatPercent1(check.consumptionFromPvPercent))
            SensorRow("Import réseau", formatPercent1(rates.gridImportPercent))
            SensorRow("Export réseau", formatPercent1(rates.gridExportPercent))
            if (hasBattery) {
                SensorRow("Charge batterie", formatPercent1(rates.batteryChargePercent))
                SensorRow("Décharge batterie", formatPercent1(rates.batteryDischargePercent))
            }
            if (hasEvse) {
                SensorRow("Borne", formatPercent1(rates.evPercent))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (standalone) {
                    "Sans compte Isypower : taux recalculés " +
                        "depuis les énergies de vos compteurs et " +
                        "sources connectées (bornés 0–100 %). " +
                        "Mois et année ne sont pas remontés sans " +
                        "cloud : seuls le jour et votre historique " +
                        "local font foi, rien n'est inventé."
                } else {
                    "Couverture et autoconsommation recalculées depuis " +
                        "les énergies ci-dessus (bornées 0–100 %) ; les " +
                        "autres taux viennent du cloud Isypower."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            if (expert) {
                SensorRow(
                    "Couverture cloud (brut)",
                    formatPercent1(rates.coverPercent),
                )
                SensorRow(
                    "Autoconsommation cloud (brut)",
                    formatPercent1(rates.selfConsumptionPercent),
                )
            }
        }

        // Camemberts de répartition (v0.3.17) : seulement si
        // les composantes lues se recoupent avec le total.
        SplitChartsCard(
            production = fr.sos82.isycloudbuddy.domain
                .productionSplit(energy, hasBattery, hasEvse),
            consumption = fr.sos82.isycloudbuddy.domain
                .consumptionSplit(energy, hasBattery),
            perimeterLabel = period.label.lowercase() +
                if (hasExternalPv) {
                    " (périmètre des répartitions lues)"
                } else {
                    ""
                },
        )

        TariffNowCard(tariff, tempoColors, demo)

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(
                Icons.Filled.Euro,
                "Coûts et économies — ${period.label.lowercase()}",
                IsyColors.AccentGreen,
            )
            val zone = ZoneId.systemDefault()
            val nowMs = System.currentTimeMillis()
            val today = LocalDate.now(zone)
            val fromMs = when (period) {
                Period.DAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
                Period.MONTH -> today.withDayOfMonth(1).atStartOfDay(zone)
                    .toInstant().toEpochMilli()
                Period.YEAR -> today.withDayOfYear(1).atStartOfDay(zone)
                    .toInstant().toEpochMilli()
                Period.TOTAL -> history.minOfOrNull { it.atMs } ?: nowMs
            }
            val stationHistory = history.filter { it.stationId == station.stationId }
            val observed = integrateSamples(
                stationHistory, tariff, tempoColors, zone, fromMs, nowMs,
            )
            val production = energy.productionKwh ?: 0.0
            // Jour compteur partiel (v0.3.10) : les coûts utilisent
            // le contrôle cloud Isypower, jamais un delta partiel
            // (ni, pire, un index brut) comme import du jour.
            val partialDay = period == Period.DAY &&
                energy.gridDayPartial &&
                energy.gridImportCloudKwh != null
            val export = if (partialDay) {
                energy.gridExportCloudKwh ?: energy.gridExportKwh ?: 0.0
            } else {
                energy.gridExportKwh ?: 0.0
            }
            val import = if (partialDay) {
                energy.gridImportCloudKwh ?: 0.0
            } else {
                energy.gridImportKwh ?: 0.0
            }
            // Relevé local seulement si la couverture est suffisante et
            // cohérente avec l'import cloud de la période.
            val useObserved = !demo && observed.coverage >= 0.75 &&
                observed.importCostEur != null &&
                (import <= 0.05 || observed.importKwh >= 0.6 * import)
            val estimate = if (useObserved) null else estimatePeriodCost(
                import, export, production, tariff,
                observed = observed.takeIf { !demo },
            )
            val breakdown = if (useObserved) observed else estimate!!.breakdown
            val balance = economicBalance(
                if (useObserved) observed.productionKwh else production,
                if (useObserved) observed.exportKwh else export,
                breakdown,
                tariff.feedInPrice,
                subscriptionForPeriod(
                    tariff.subscriptionMonthlyEur, period,
                    java.time.LocalDate.now(),
                ),
            )

            if (partialDay) {
                Text(
                    "Import du jour du compteur partiel : coûts " +
                        "calculés sur le contrôle cloud Isypower " +
                        "pour ne pas fausser le bilan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                when {
                    demo -> "Mode démo : chiffres fictifs, méthode d'estimation."
                    useObserved ->
                        "Relevé local : intégration de vos échantillons " +
                            "horodatés (couverture " +
                            "${(observed.coverage * 100).toInt()} % de la période)."
                    else -> estimate!!.methodLabel
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            breakdown.importKwhByPost.entries
                .sortedByDescending { it.value }
                .forEach { (label, kwh) ->
                    SensorRow("Import $label", formatEnergyKwh(kwh))
                }
            SensorRow("Import total", formatEnergyKwh(breakdown.importKwh))
            if (breakdown.unknownColorKwh > 0.0005) {
                Text(
                    "Une part de l'import est en couleur Tempo inconnue : " +
                        "le coût total ne peut pas être calculé honnêtement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
            }
            if (balance != null) {
                Spacer(Modifier.height(6.dp))
                SensorRow(
                    "Prix moyen d'import",
                    formatPrice(balance.averageImportPrice),
                )
                SensorRow(
                    "Autoconsommation valorisée",
                    formatEur(balance.selfValuedEur),
                )
                SensorRow("Gain injection", formatEur(balance.feedInGainEur))
                SensorRow("Coût import", formatEur(balance.importCostEur))
                if (balance.subscriptionEur > 0.0) SensorRow(
                    "Abonnement (proratisé)",
                    formatEur(balance.subscriptionEur),
                )
                SensorRow(
                    "Bilan net — ${period.label.lowercase()}" +
                        (if (balance.subscriptionEur > 0.0) {
                            ", dont abonnement"
                        } else {
                            ""
                        }) + " (" +
                        balanceDirectionLabel(balance.balanceEur) +
                        ")",
                    formatSignedEur(balance.balanceEur),
                    valueColor = if (balance.balanceEur >= 0) {
                        IsyColors.AccentGreen
                    } else {
                        IsyColors.Warning
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Contrat ${tariff.contract.label}, prix TTC éditables dans " +
                    "les Réglages" +
                    (if (tariff.subscriptionMonthlyEur > 0.0) {
                        ", abonnement proratisé inclus. "
                    } else {
                        ", hors abonnement. "
                    }) +
                    "Autoconsommation valorisée au prix moyen d'import, " +
                    "injection à ${formatPrice(tariff.feedInPrice)}. " +
                    "Coût et gains en positif ; bilan net signé : " +
                    "positif = en votre faveur, négatif = à payer " +
                    "(gains − coût = bilan).",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }

        BentoCard(modifier = Modifier.fillMaxWidth()) {
            CardTitle(Icons.Filled.FileDownload, "Export", IsyColors.Accent)
            GhostButton(
                text = "Exporter le bilan en CSV",
                compact = true,
                onClick = {
                    csvLauncher.launch(
                        "isycloudbuddy-bilan-${period.apiTimeType}.csv"
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            exportMessage?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        }

        // Barres 7 jours (v0.3.17) : rapports cloud datés
        // déjà en cache de session (lecture à l'ouverture du
        // Bilan, un jour = un rapport), repli relevés locaux
        // intégrés si couverture suffisante, jour courant lu.
        LaunchedEffect(hasCloud, station.stationId) {
            if (hasCloud) {
                for (back in 1..6) {
                    onLoadPastCloudPeriod(
                        station.stationId, Period.DAY,
                        today.minusDays(back.toLong()),
                    )
                }
            }
        }
        val sevenKnown = mutableMapOf<
            LocalDate, fr.sos82.isycloudbuddy.domain.DayBars,
            >()
        val todayEnergy = station.energy(Period.DAY)
        sevenKnown[today] =
            fr.sos82.isycloudbuddy.domain.DayBars(
                today, todayEnergy.productionKwh,
                todayEnergy.consumptionKwh,
                "aujourd'hui lu",
            )
        for (back in 1..6) {
            val date = today.minusDays(back.toLong())
            val cloudReport = if (hasCloud) {
                pastCloudPeriods[
                    cloudKey(station.stationId, Period.DAY, date)
                ]?.report
            } else {
                null
            }
            if (cloudReport != null && cloudReport.hasData) {
                sevenKnown[date] =
                    fr.sos82.isycloudbuddy.domain.DayBars(
                        date,
                        cloudReport.energy.productionKwh,
                        cloudReport.energy.consumptionKwh,
                        "jours passés lus dans le cloud Isypower",
                    )
            } else {
                val local = pastDayEnergies(
                    history, station.stationId, date, tariff,
                    zone, tempoColors,
                )
                if (local.hasData && local.coverage >= 0.5) {
                    sevenKnown[date] =
                        fr.sos82.isycloudbuddy.domain.DayBars(
                            date, local.productionKwh,
                            local.consumptionKwh,
                            "relevés locaux intégrés " +
                                "(couverture ≥ 50 %)",
                        )
                }
            }
        }
        SevenDayCard(
            fr.sos82.isycloudbuddy.domain
                .lastSevenDays(today, sevenKnown),
        )

        StatsByDeviceCard(
            station = station,
            period = period,
            anchor = anchor,
            today = today,
            demo = demo,
            standalone = standalone,
            pvSources = pvSources,
            pvSamples = pvSamples,
            selection = statsSelection,
            onToggle = onToggleStatsSelection,
            deviceStats = pastDeviceStats[anchor.toString()],
            deviceStatsLoading = pastDeviceStatsLoading ==
                anchor.toString(),
            onLoadDeviceStats = onLoadDeviceStats,
            cloudEnergy = statsCloudEnergy,
        )
        MeterCompareCard(
            period = period,
            anchor = anchor,
            today = today,
            demo = demo,
            standalone = standalone,
            cloudEnergy = statsCloudEnergy,
            meterSources = meterSources,
            meterData = meterData,
            gridChoice = gridChoice,
            selection = statsSelection,
            onToggle = onToggleStatsSelection,
            pastMeterDays = pastMeterDays,
            onLoadMeterDays = onLoadMeterDays,
        )
        // Lignes mesurées Shelly (v0.3.16) : seulement si des
        // sous-compteurs existent, jamais additionnées au bilan.
        val lineMeters = meterData.filter { it.error == null }
            .flatMap { it.lineMeters }
        if (lineMeters.isNotEmpty() && !isPastPeriod) {
            BentoCard(modifier = Modifier.fillMaxWidth()) {
                CardTitle(
                    Icons.Filled.ElectricMeter,
                    "Lignes mesurées",
                    IsyColors.Accent,
                )
                Text(
                    "Hors bilan, déjà comptées dans l'arrivée : " +
                        "ces lignes sont en aval de la pince réseau, " +
                        "elles ne s'ajoutent ni à la consommation " +
                        "ni à l'import.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                lineMeters.forEach { line ->
                    SensorRow(
                        line.name,
                        formatPowerAbsW(line.powerW),
                    )
                    SensorRow(
                        "  Énergie du jour",
                        formatEnergyKwh(line.importDayKwh) +
                            if (line.dayFromDevice) {
                                " (lu dans le compteur)"
                            } else {
                                " (calculé, delta d'index)"
                            },
                    )
                    SensorRow(
                        "  Index total",
                        formatEnergyKwh(line.importTotalKwh),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
    }
}

/** kWh à 2 décimales : les répartitions cloud se recoupent au centième. */
private fun formatKwh2(kwh: Double?): String =
    if (kwh == null) "—"
    else String.format(Locale.FRANCE, "%,.2f kWh", kwh)


/**
 * Diagnostic ciblé historique cloud (v0.3.14, Expert) :
 * période, searchTime, réussite/message, noms des champs,
 * lignes de courbe. Copiable. Aucun identifiant, aucune
 * valeur de télémétrie.
 */
@Composable
fun CloudDiagnosticLine(
    period: Period,
    anchor: LocalDate,
    entry: PastCloudPeriod?,
    curveEntry: PastCloudCurve?,
    reportLoading: Boolean = false,
    reportLoadingSinceMs: Long? = null,
    curveLoading: Boolean = false,
    curveLoadingSinceMs: Long? = null,
    reportExpected: Boolean = true,
    curveExpected: Boolean = true,
) {
    val reportState = fr.sos82.isycloudbuddy.domain
        .cloudLoadState(
            hasEntry = entry != null,
            hasData = entry?.report?.hasData == true,
            message = entry?.message,
            loading = reportLoading,
            loadingSinceMs = reportLoadingSinceMs,
            nowMs = System.currentTimeMillis(),
        )
    val curveState = fr.sos82.isycloudbuddy.domain
        .cloudLoadState(
            hasEntry = curveEntry != null,
            hasData = curveEntry?.curve?.hasData == true,
            message = curveEntry?.message,
            loading = curveLoading,
            loadingSinceMs = curveLoadingSinceMs,
            nowMs = System.currentTimeMillis(),
        )
    val diagnostic =
        fr.sos82.isycloudbuddy.domain.cloudHistoryDiagnostic(
            period = period,
            searchTime = fr.sos82.isycloudbuddy.domain
                .cloudSearchTime(period, anchor),
            report = entry?.report,
            reportMessage = entry?.message,
            curve = curveEntry?.curve,
            curveMessage = curveEntry?.message,
            reportState = reportState,
            curveState = curveState,
        )
    val clipboard = androidx.compose.ui.platform
        .LocalClipboardManager.current
    var copied by remember(diagnostic) { mutableStateOf(false) }
    // V0.3.18 : rapport et courbe OK = ligne discrète
    // repliée ; déplié seulement en erreur ou vide.
    // V0.3.26 : un écart de recoupement des répartitions
    // ne déplie plus le bloc (capture terrain : bloc entier
    // affiché alors que rapport et courbe étaient OK,
    // à cause de l'écart production expliqué hors
    // périmètre). Recalculé à chaque changement d'état.
    val expandedByDefault = fr.sos82.isycloudbuddy.domain
        .cloudDiagnosticExpandedByDefault(
            reportExpected, reportState,
            curveExpected, curveState,
        )
    var expanded by remember(expandedByDefault) {
        mutableStateOf(expandedByDefault)
    }
    Column {
        // V0.3.26 : libellés entiers à 360 dp — le titre sur
        // sa rangée, les deux boutons sur la suivante avec
        // des largeurs suffisantes (« Mas... » et « Copier
        // le dia... » tronqués sur la capture terrain).
        Text(
            "Diagnostic (Expert)",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment =
                androidx.compose.ui.Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            GhostButton(
                text = if (expanded) "Masquer" else "Afficher",
                compact = true,
                onClick = { expanded = !expanded },
                modifier = Modifier.weight(1f),
            )
            GhostButton(
                text = if (copied) {
                    "Diagnostic copié"
                } else {
                    "Copier le diagnostic"
                },
                compact = true,
                onClick = {
                    clipboard.setText(
                        androidx.compose.ui.text.AnnotatedString(
                            diagnostic,
                        ),
                    )
                    copied = true
                },
                modifier = Modifier.weight(1.6f),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            Text(
                diagnostic,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
    }
}

/**
 * Bilan d'une période passée LU dans le cloud Isypower
 * (v0.3.12), prioritaire sur le calcul local v0.3.11 qui devient
 * contrôle secondaire en Expert. Périmètre Isypower dit sur la
 * carte ; Shelly lu affiché à côté avec écarts, jamais mélangé ;
 * sources externes séparées, jamais additionnées au total cloud.
 */
@Composable
private fun CloudPeriodBilanCard(
    station: Station,
    period: Period,
    anchor: LocalDate,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
    pvSamples: List<PvSample>,
    pvSources: List<PvSourceConfig>,
    expert: Boolean,
    entry: PastCloudPeriod?,
    loading: Boolean,
    loadingSinceMs: Long? = null,
    curveLoading: Boolean = false,
    curveLoadingSinceMs: Long? = null,
    shellyDay: PastShellyDay?,
    shellyLoading: Boolean,
    curveEntry: PastCloudCurve? = null,
    onRetry: () -> Unit = {},
    /** Période précédente complète déjà lue (style verre :
     *  pastilles de variation, null = aucune pastille). */
    previousEnergy: fr.sos82.isycloudbuddy.domain
        .PeriodEnergy? = null,
) {
    val zone = ZoneId.systemDefault()
    val label = if (period == Period.DAY) {
        formatDayLabel(anchor)
    } else {
        formatPeriodLabel(period, anchor)
    }
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.BarChart,
            "Énergies — $label",
            IsyColors.Solar,
        )
        val report = entry?.report
        if (expert) {
            CloudDiagnosticLine(
                period = period,
                anchor = anchor,
                entry = entry,
                curveEntry = curveEntry,
                reportLoading = loading,
                reportLoadingSinceMs = loadingSinceMs,
                curveLoading = curveLoading,
                curveLoadingSinceMs = curveLoadingSinceMs,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (report == null || !report.hasData) {
            Text(
                when {
                    loading -> "Lecture du cloud Isypower…"
                    entry == null ->
                        "Lecture cloud pas encore lancée."
                    else -> entry.message
                        ?: "Aucune donnée cloud pour cette période."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (loading) {
                    IsyColors.Accent
                } else {
                    IsyColors.TextSecondary
                },
            )
            if (!loading) {
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "Réessayer la lecture cloud",
                    compact = true,
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!loading && entry != null && period == Period.DAY) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Contrôle local ci-dessous si vos relevés " +
                        "couvrent ce jour.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                LocalPastDayControl(
                    station, anchor, tariff, tempoColors, history,
                    pvSamples, pvSources, shellyDay, shellyLoading,
                )
            }
            return@BentoCard
        }
        val e = report.energy
        val rates = report.rates
        val presence = fr.sos82.isycloudbuddy.domain
            .InstallationPresence.of(station)
        Text(
            "Lu dans le cloud Isypower" +
                (if (pvSources.any { it.enabled }) {
                    " (périmètre Isypower : votre production " +
                        "externe non incluse)"
                } else "") + ".",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SensorRow(
            "Production (lue)", formatKwh2(e.productionKwh),
            variationPercent = fr.sos82.isycloudbuddy.domain
                .variationPercent(
                    e.productionKwh,
                    previousEnergy?.productionKwh,
                ),
        )
        if (!report.productionReadFromField) {
            Text(
                "  Total = somme des répartitions lues " +
                    "ci-dessous (le rapport ne donne pas de champ " +
                    "production pour une période passée).",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        SensorRow("  Vers la maison", formatKwh2(e.consumptionFromPvKwh))
        if (presence.hasBattery) SensorRow("  Vers la batterie", formatKwh2(e.batteryChargeKwh))
        if (presence.hasEvse) SensorRow("  Vers le chargeur", formatKwh2(e.evKwh))
        SensorRow("  Vers le réseau", formatKwh2(e.gridExportKwh))
        SensorRow(
            "  Somme des répartitions",
            formatKwh2(report.productionSplitKwh),
        )
        report.productionSplitGapKwh?.let { gap ->
            // V0.3.26 : écart positif expliqué hors périmètre
            // (charge DC Titan incluse dans « Vers la
            // batterie », hors Production lue) = texte
            // neutre ; écart inexpliqué = orange conservé.
            val hasTitanDc = station.live.dcPvPowerW != null ||
                station.devices.any { it.pvStrings.isNotEmpty() }
            val verdict = report.productionGapVerdict(hasTitanDc)
            Text(
                "  Recoupement production : somme − total = " +
                    String.format(Locale.FRANCE, "%+.2f kWh", gap) +
                    when (verdict) {
                        fr.sos82.isycloudbuddy.domain
                            .CloudPeriodReport
                            .ProductionGapVerdict.COHERENT ->
                            " (cohérent, aux arrondis près)."
                        fr.sos82.isycloudbuddy.domain
                            .CloudPeriodReport
                            .ProductionGapVerdict
                            .EXPLAINED_OUT_OF_SCOPE ->
                            " — expliqué : « Vers la batterie » " +
                                "inclut la charge hors " +
                                "production lue ci-dessus " +
                                "(panneaux Titan au sol en " +
                                "charge DC), non comprise dans " +
                                "Production (lue). Valeurs " +
                                "lues affichées telles quelles."
                        fr.sos82.isycloudbuddy.domain
                            .CloudPeriodReport
                            .ProductionGapVerdict.UNEXPLAINED ->
                            " — écart signalé, valeurs lues " +
                                "affichées telles quelles."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = if (
                    verdict == fr.sos82.isycloudbuddy.domain
                        .CloudPeriodReport
                        .ProductionGapVerdict.UNEXPLAINED
                ) {
                    IsyColors.Warning
                } else {
                    IsyColors.TextSecondary
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        SensorRow(
            "Consommation maison (lue)",
            formatKwh2(e.consumptionKwh),
            variationPercent = fr.sos82.isycloudbuddy.domain
                .variationPercent(
                    e.consumptionKwh,
                    previousEnergy?.consumptionKwh,
                ),
            variationGoodWhenDown = true,
        )
        SensorRow(
            "  Depuis la production",
            formatKwh2(e.consumptionFromPvKwh),
        )
        if (presence.hasBattery) SensorRow(
            "  Depuis la batterie",
            formatKwh2(e.batteryDischargeKwh),
        )
        SensorRow("  Depuis le réseau", formatKwh2(e.gridImportKwh))
        SensorRow(
            "  Somme des répartitions",
            formatKwh2(report.consumptionSplitKwh),
        )
        report.consumptionSplitGapKwh?.let { gap ->
            val coherent = report.splitCoherent(gap, e.consumptionKwh)
            Text(
                "  Recoupement consommation : somme − total = " +
                    String.format(Locale.FRANCE, "%+.2f kWh", gap) +
                    if (coherent) {
                        " (cohérent, aux arrondis près)."
                    } else {
                        " — écart signalé, valeurs lues affichées " +
                            "telles quelles."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = if (coherent) {
                    IsyColors.TextSecondary
                } else {
                    IsyColors.Warning
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        SensorRow(
            "Import réseau (lu)", formatKwh2(e.gridImportKwh),
            variationPercent = fr.sos82.isycloudbuddy.domain
                .variationPercent(
                    e.gridImportKwh,
                    previousEnergy?.gridImportKwh,
                ),
            variationGoodWhenDown = true,
        )
        SensorRow("Export réseau (lu)", formatKwh2(e.gridExportKwh))
        if (presence.hasBattery) {
            SensorRow("Charge batterie (lue)", formatKwh2(e.batteryChargeKwh))
            SensorRow(
                "Décharge batterie (lue)",
                formatKwh2(e.batteryDischargeKwh),
            )
        }
        if (presence.hasEvse) {
            SensorRow("Borne de recharge (lue)", formatKwh2(e.evKwh))
        }
        Spacer(Modifier.height(8.dp))
        SensorRow(
            "Autoconsommation (lue)",
            formatPercent1(rates.selfConsumptionPercent),
        )
        SensorRow(
            "Autonomie / couverture (lue)",
            formatPercent1(rates.coverPercent),
        )
        e.selfConsumptionKwh?.let { selfKwh ->
            SensorRow(
                "Autoconsommation (énergie lue)",
                formatKwh2(selfKwh),
            )
        }
        Text(
            "Contrôle recalculé depuis les énergies lues " +
                "(borné 0–100 %) : autoconsommation " +
                formatPercent1(report.selfConsumptionCheckPercent) +
                ", autonomie " +
                formatPercent1(report.autonomyCheckPercent) + ".",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (expert) {
            SensorRow(
                "Consommation depuis PV (taux lu)",
                formatPercent1(rates.consumptionFromPvPercent),
            )
            if (presence.hasBattery) SensorRow(
                "Charge batterie (taux lu)",
                formatPercent1(rates.batteryChargePercent),
            )
            SensorRow(
                "Export réseau (taux lu)",
                formatPercent1(rates.gridExportPercent),
            )
            SensorRow(
                "Import réseau (taux lu)",
                formatPercent1(rates.gridImportPercent),
            )
            if (presence.hasBattery) SensorRow(
                "Décharge batterie (taux lu)",
                formatPercent1(rates.batteryDischargePercent),
            )
            if (presence.hasEvse) {
                SensorRow(
                    "Borne (taux lu)",
                    formatPercent1(rates.evPercent),
                )
            }
        }
        // Camemberts depuis les répartitions lues (v0.3.17).
        val prodSplit = fr.sos82.isycloudbuddy.domain
            .productionSplit(
                e, presence.hasBattery, presence.hasEvse,
            )
        val consSplit = fr.sos82.isycloudbuddy.domain
            .consumptionSplit(e, presence.hasBattery)
        if (prodSplit != null || consSplit != null) {
            Spacer(Modifier.height(14.dp))
            prodSplit?.let {
                SplitDonut(
                    "Répartition de la production", it,
                    "production",
                )
            }
            if (prodSplit != null && consSplit != null) {
                Spacer(Modifier.height(16.dp))
            }
            consSplit?.let {
                SplitDonut(
                    "Répartition de la consommation", it,
                    "consommation",
                )
            }
            Text(
                "Périmètre Isypower : répartitions lues dans " +
                    "le rapport cloud de la période.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        // Shelly lu à côté, écarts signalés, jamais mélangé.
        // Absent de l'installation : aucune mention (v0.3.15).
        if (period == Period.DAY &&
            (shellyLoading || shellyDay?.meterLabel != null)
        ) {
            Spacer(Modifier.height(8.dp))
            when {
                shellyLoading -> Text(
                    "Lecture de l'historique du compteur Shelly…",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Accent,
                )
                shellyDay?.importKwh != null -> {
                    SensorRow(
                        "Import réseau (lu chez " +
                            "${shellyDay.meterLabel})",
                        formatKwh2(shellyDay.importKwh),
                    )
                    SensorRow(
                        "Export réseau (lu chez " +
                            "${shellyDay.meterLabel})",
                        formatKwh2(shellyDay.exportKwh),
                    )
                    val impGap = (shellyDay.importKwh ?: 0.0) -
                        (e.gridImportKwh ?: 0.0)
                    val expGap = (shellyDay.exportKwh ?: 0.0) -
                        (e.gridExportKwh ?: 0.0)
                    Text(
                        "Écart Shelly − cloud Isypower : import " +
                            String.format(
                                Locale.FRANCE, "%+.2f kWh", impGap,
                            ) + ", export " +
                            String.format(
                                Locale.FRANCE, "%+.2f kWh", expGap,
                            ) + ". Deux compteurs, deux périmètres : " +
                            "aucun mélange, à vous de juger lequel " +
                            "fait foi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
                shellyDay?.message != null -> Text(
                    shellyDay.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        // Sources externes du jour passé, séparées du total cloud.
        if (period == Period.DAY) {
            val dayStartMs = anchor.atStartOfDay(zone).toInstant()
                .toEpochMilli()
            val dayEndMs = anchor.plusDays(1).atStartOfDay(zone)
                .toInstant().toEpochMilli()
            val external = pvSamples
                .filter {
                    it.atMs in dayStartMs until dayEndMs &&
                        !it.sourceKey.startsWith("isypower:")
                }
                .groupBy { it.sourceKey }
            val rows = external.entries.mapNotNull { (key, samples) ->
                val readYield = samples.sortedBy { it.atMs }
                    .lastOrNull { it.yieldDayKwh != null }
                    ?.yieldDayKwh ?: return@mapNotNull null
                val sourceLabel = pvSources
                    .firstOrNull { it.sourceId == key }?.label ?: key
                sourceLabel to readYield
            }
            if (rows.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Production externe ce jour-là (hors total " +
                        "cloud ci-dessus, non additionnée) :",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                rows.forEach { (sourceLabel, kwh) ->
                    SensorRow(
                        "$sourceLabel — jour lu chez la source",
                        formatKwh2(kwh),
                    )
                }
            }
        }
        // Coûts : estimation libellée sur les énergies lues.
        Spacer(Modifier.height(8.dp))
        val estimate = estimatePeriodCost(
            e.gridImportKwh ?: 0.0,
            e.gridExportKwh ?: 0.0,
            e.productionKwh ?: 0.0,
            tariff,
            observed = null,
            referenceDate = anchor,
        )
        val balance = economicBalance(
            e.productionKwh ?: 0.0,
            e.gridExportKwh ?: 0.0,
            estimate.breakdown,
            tariff.feedInPrice,
            subscriptionForPeriod(
                tariff.subscriptionMonthlyEur, Period.DAY, anchor,
            ),
        )
        Text(
            "Coûts estimés sur les énergies lues : " +
                estimate.methodLabel,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (balance != null) {
            SensorRow(
                "Coût import (estimation)",
                formatEur(balance.importCostEur),
            )
            SensorRow(
                "Bilan net de la période (estimation, " +
                    balanceDirectionLabel(balance.balanceEur) + ")",
                formatSignedEur(balance.balanceEur),
                valueColor = if (balance.balanceEur >= 0) {
                    IsyColors.AccentGreen
                } else {
                    IsyColors.Warning
                },
            )
        }
        // Contrôle local secondaire, Expert seulement.
        if (expert && period == Period.DAY) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Contrôle local (Expert) — calculé depuis vos " +
                    "relevés, ne remplace pas les valeurs lues " +
                    "ci-dessus :",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = androidx.compose.ui.text.font
                    .FontWeight.Bold,
                color = IsyColors.TextPrimary,
            )
            LocalPastDayControl(
                station, anchor, tariff, tempoColors, history,
                pvSamples, pvSources, null, false,
            )
        }
    }
}

/** Contrôle local d'un jour passé (intégration v0.3.11), compact. */
@Composable
private fun LocalPastDayControl(
    station: Station,
    date: LocalDate,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
    pvSamples: List<PvSample>,
    pvSources: List<PvSourceConfig>,
    shellyDay: PastShellyDay?,
    shellyLoading: Boolean,
) {
    val zone = ZoneId.systemDefault()
    val past = pastDayEnergies(
        history, station.stationId, date, tariff, zone, tempoColors,
    )
    if (!past.hasData) {
        Text(
            "Aucun relevé local ce jour-là (historique depuis " +
                "l'installation, 40 jours).",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    } else {
        Text(
            "${past.sampleCount} relevés, couverture " +
                "${(past.coverage * 100).toInt()} % de la journée.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        SensorRow(
            "Production (calculée)",
            formatKwh2(past.productionKwh),
        )
        SensorRow(
            "Consommation maison (calculée)",
            formatKwh2(past.consumptionKwh),
        )
        SensorRow(
            "Import réseau (calculé)",
            formatKwh2(past.gridImportKwh),
        )
        SensorRow(
            "Export réseau (calculé)",
            formatKwh2(past.gridExportKwh),
        )
        SensorRow(
            "Charge batterie (calculée)",
            formatKwh2(past.batteryChargeKwh),
        )
        SensorRow(
            "Décharge batterie (calculée)",
            formatKwh2(past.batteryDischargeKwh),
        )
    }
    if (shellyLoading) {
        Text(
            "Lecture de l'historique du compteur Shelly…",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.Accent,
        )
    } else if (shellyDay?.importKwh != null) {
        SensorRow(
            "Import réseau (lu chez ${shellyDay.meterLabel})",
            formatKwh2(shellyDay.importKwh),
        )
        SensorRow(
            "Export réseau (lu chez ${shellyDay.meterLabel})",
            formatKwh2(shellyDay.exportKwh),
        )
    }
}

/**
 * Bilan d'un jour passé (v0.3.11). Chaque valeur porte sa source :
 * lue chez l'appareil (Shelly, énergie du jour d'une source PV),
 * calculée depuis les relevés locaux (intégration, couverture
 * affichée), ou absente honnêtement. Jamais le jour courant
 * présenté comme un jour passé.
 */
@Composable
private fun PastDayBilanCard(
    station: Station,
    date: LocalDate,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
    pvSamples: List<PvSample>,
    pvSources: List<PvSourceConfig>,
    shellyDay: PastShellyDay?,
    shellyLoading: Boolean,
    demo: Boolean,
) {
    val zone = ZoneId.systemDefault()
    val past = pastDayEnergies(
        history, station.stationId, date, tariff, zone, tempoColors,
    )
    val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = date.plusDays(1).atStartOfDay(zone)
        .toInstant().toEpochMilli()
    val pvThatDay = pvSamples
        .filter { it.atMs in dayStartMs until dayEndMs }
        .groupBy { it.sourceKey }
    val shellyRead = shellyDay?.importKwh != null
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(
            Icons.Filled.BarChart,
            "Énergies — ${formatDayLabel(date)}",
            IsyColors.Solar,
        )
        if (!past.hasData && !shellyRead && pvThatDay.isEmpty()) {
            Text(
                "Aucune donnée ce jour-là. L'historique local " +
                    "commence à l'installation de l'application " +
                    "(40 jours de relevés, 7 jours de courbes par " +
                    "source) : avant, il n'y a rien à montrer et " +
                    "rien n'est inventé. Avec un compte Isypower, " +
                    "les jours passés sont lus dans le cloud.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextSecondary,
            )
            if (shellyLoading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Lecture de l'historique du compteur Shelly…",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Accent,
                )
            } else {
                shellyDay?.message?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
            return@BentoCard
        }
        if (past.hasData) {
            Text(
                "Calculé depuis vos relevés locaux du jour " +
                    "(${past.sampleCount} relevés, couverture " +
                    "${(past.coverage * 100).toInt()} % de la " +
                    "journée, trous exclus) : ce sont des " +
                    "intégrations de puissances, pas des compteurs " +
                    "lus.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            SensorRow(
                "Production (calculée)",
                formatEnergyKwh(past.productionKwh),
            )
            SensorRow(
                "Consommation maison (calculée)",
                formatEnergyKwh(past.consumptionKwh),
            )
            if (past.evKwh != null && past.evKwh > 0.001) {
                SensorRow(
                    "Borne de recharge (calculée)",
                    formatEnergyKwh(past.evKwh),
                )
            }
            SensorRow(
                "Charge batterie (calculée)",
                formatEnergyKwh(past.batteryChargeKwh),
            )
            SensorRow(
                "Décharge batterie (calculée)",
                formatEnergyKwh(past.batteryDischargeKwh),
            )
        }
        // Production par source : énergie du jour lue chez la
        // source quand elle l'expose (dernier relevé du jour).
        pvThatDay.entries.sortedBy { it.key }.forEach { (key, samples) ->
            val label = when (key) {
                "isypower:roof" -> "PV toit Isypower"
                "isypower:ground" -> "PV sol Titan"
                else -> pvSources.firstOrNull { it.sourceId == key }
                    ?.label ?: key
            }
            val readYield = samples
                .sortedBy { it.atMs }
                .lastOrNull { it.yieldDayKwh != null }
                ?.yieldDayKwh
            if (readYield != null) {
                SensorRow(
                    "$label — jour lu chez la source",
                    formatEnergyKwh(readYield),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        when {
            shellyLoading -> Text(
                "Lecture de l'historique du compteur Shelly…",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
            shellyRead -> {
                SensorRow(
                    "Import réseau (lu chez ${shellyDay?.meterLabel})",
                    formatEnergyKwh(shellyDay?.importKwh),
                )
                SensorRow(
                    "Export réseau (lu chez ${shellyDay?.meterLabel})",
                    formatEnergyKwh(shellyDay?.exportKwh),
                )
                Text(
                    "Lu dans la mémoire interne du compteur, y " +
                        "compris si ce jour précède l'installation " +
                        "de l'application.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                if (past.hasData) {
                    SensorRow(
                        "Import (contrôle, calculé local)",
                        formatEnergyKwh(past.gridImportKwh),
                    )
                    SensorRow(
                        "Export (contrôle, calculé local)",
                        formatEnergyKwh(past.gridExportKwh),
                    )
                }
            }
            past.hasData -> {
                SensorRow(
                    "Import réseau (calculé)",
                    formatEnergyKwh(past.gridImportKwh),
                )
                SensorRow(
                    "Export réseau (calculé)",
                    formatEnergyKwh(past.gridExportKwh),
                )
                shellyDay?.message?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
        }
        val breakdown = past.breakdown
        if (past.hasData && breakdown != null && !demo) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Coûts calculés depuis les relevés locaux, " +
                    "découpés à chaque frontière HP/HC" +
                    (if (tariff.hcSeasonalEnabled) {
                        " (plages ${tariff.seasonAt(date).label.lowercase()})"
                    } else {
                        ""
                    }) +
                    " :",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            breakdown.importKwhByPost.entries
                .sortedByDescending { it.value }
                .forEach { (label, kwh) ->
                    SensorRow("Import $label", formatEnergyKwh(kwh))
                }
            val balance = economicBalance(
                past.productionKwh ?: 0.0,
                past.gridExportKwh ?: 0.0,
                breakdown,
                tariff.feedInPrice,
                subscriptionForPeriod(
                    tariff.subscriptionMonthlyEur, Period.DAY, date,
                ),
            )
            if (balance != null) {
                SensorRow(
                    "Coût import (calculé)",
                    formatEur(balance.importCostEur),
                )
                SensorRow(
                    "Bilan net du jour (calculé, " +
                        balanceDirectionLabel(balance.balanceEur) +
                        ")",
                    formatSignedEur(balance.balanceEur),
                    valueColor = if (balance.balanceEur >= 0) {
                        IsyColors.AccentGreen
                    } else {
                        IsyColors.Warning
                    },
                )
            } else if (breakdown.unknownColorKwh > 0.0005) {
                Text(
                    "Couleur Tempo de ce jour inconnue : coût non " +
                        "calculable honnêtement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
            }
        }
    }
}

fun formatEur(value: Double): String =
    String.format(Locale.FRANCE, "%,.2f €", value)

fun formatPrice(eurPerKwh: Double): String =
    String.format(Locale.FRANCE, "%.4f €/kWh", eurPerKwh)

private fun buildBilanCsv(
    station: Station,
    period: Period,
    tariff: TariffSettings,
    tempoColors: Map<LocalDate, TempoColor>,
    history: List<HistorySample>,
): String {
    val energy = station.energy(period)
    val rates = station.rates(period)
    val check = EnergyMath.periodCheck(energy)
    fun num(value: Double?): String =
        value?.let { String.format(Locale.US, "%.3f", it) } ?: ""
    val presence = fr.sos82.isycloudbuddy.domain
        .InstallationPresence.of(station)
    val lines = mutableListOf(
        "centrale;periode;grandeur;valeur;unite",
        "${station.name};${period.label};Production;${num(energy.productionKwh)};kWh",
        "${station.name};${period.label};Consommation maison;${num(energy.consumptionKwh)};kWh",
    )
    if (presence.hasEvse) lines +=
        "${station.name};${period.label};Borne de recharge;${num(energy.evKwh)};kWh"
    lines += listOf(
        "${station.name};${period.label};Consommation depuis PV;${num(energy.consumptionFromPvKwh)};kWh",
        "${station.name};${period.label};Import reseau;${num(energy.gridImportKwh)};kWh",
        "${station.name};${period.label};Export reseau;${num(energy.gridExportKwh)};kWh",
    )
    if (presence.hasBattery) lines += listOf(
        "${station.name};${period.label};Charge batterie;${num(energy.batteryChargeKwh)};kWh",
        "${station.name};${period.label};Decharge batterie;${num(energy.batteryDischargeKwh)};kWh",
    )
    lines += listOf(
        "${station.name};${period.label};Taux couverture;${num(rates.coverPercent)};%",
        "${station.name};${period.label};Taux autoconsommation;${num(rates.selfConsumptionPercent)};%",
        "${station.name};${period.label};Taux import;${num(rates.gridImportPercent)};%",
        "${station.name};${period.label};Taux export;${num(rates.gridExportPercent)};%",
    )
    if (presence.hasBattery) lines += listOf(
        "${station.name};${period.label};Taux charge batterie;${num(rates.batteryChargePercent)};%",
        "${station.name};${period.label};Taux decharge batterie;${num(rates.batteryDischargePercent)};%",
    )
    if (presence.hasEvse) lines +=
        "${station.name};${period.label};Taux borne;${num(rates.evPercent)};%"
    lines +=
        "${station.name};${period.label};Contrat;${tariff.contract.label};"
    val zone = ZoneId.systemDefault()
    val nowMs = System.currentTimeMillis()
    val today = LocalDate.now(zone)
    val fromMs = when (period) {
        Period.DAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
        Period.MONTH -> today.withDayOfMonth(1).atStartOfDay(zone)
            .toInstant().toEpochMilli()
        Period.YEAR -> today.withDayOfYear(1).atStartOfDay(zone)
            .toInstant().toEpochMilli()
        Period.TOTAL -> history.minOfOrNull { it.atMs } ?: nowMs
    }
    val observed = integrateSamples(
        history.filter { it.stationId == station.stationId },
        tariff, tempoColors, zone, fromMs, nowMs,
    )
    val production = energy.productionKwh ?: 0.0
    val export = energy.gridExportKwh ?: 0.0
    val import = energy.gridImportKwh ?: 0.0
    val useObserved = observed.coverage >= 0.75 &&
        observed.importCostEur != null &&
        (import <= 0.05 || observed.importKwh >= 0.6 * import)
    val estimate = if (useObserved) null else estimatePeriodCost(
        import, export, production, tariff, observed,
    )
    val breakdown = if (useObserved) observed else estimate!!.breakdown
    lines += "${station.name};${period.label};Methode cout;" +
        (if (useObserved) "releve local" else "estimation") + ";"
    for ((label, kwh) in breakdown.importKwhByPost) {
        lines += "${station.name};${period.label};Import $label;${num(kwh)};kWh"
    }
    val balance = economicBalance(
        if (useObserved) observed.productionKwh else production,
        if (useObserved) observed.exportKwh else export,
        breakdown,
        tariff.feedInPrice,
        subscriptionForPeriod(tariff.subscriptionMonthlyEur, period, today),
    )
    if (balance != null) {
        lines += "${station.name};${period.label};Cout import;${num(balance.importCostEur)};EUR"
        if (balance.subscriptionEur > 0.0) lines +=
            "${station.name};${period.label};Abonnement proratisé;${num(balance.subscriptionEur)};EUR"
        lines += "${station.name};${period.label};Gain injection;${num(balance.feedInGainEur)};EUR"
        lines += "${station.name};${period.label};Autoconsommation valorisee;${num(balance.selfValuedEur)};EUR"
        lines += "${station.name};${period.label};Bilan;${num(balance.balanceEur)};EUR"
    }
    return lines.joinToString("\n") + "\n"
}
