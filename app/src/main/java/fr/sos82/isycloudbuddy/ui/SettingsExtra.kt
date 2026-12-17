package fr.sos82.isycloudbuddy.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import fr.sos82.isycloudbuddy.data.ExternalApi
import fr.sos82.isycloudbuddy.provider.demo.DemoProvider
import fr.sos82.isycloudbuddy.provider.isypower.IsypowerProvider
import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.PanelFieldId
import fr.sos82.isycloudbuddy.domain.parseDecimalInput
import fr.sos82.isycloudbuddy.domain.HcRange
import fr.sos82.isycloudbuddy.domain.HcSeason
import fr.sos82.isycloudbuddy.domain.hcRangesOverlap
import fr.sos82.isycloudbuddy.domain.hcTotalLabel
import fr.sos82.isycloudbuddy.domain.hcUnionMinutes
import fr.sos82.isycloudbuddy.domain.NotificationSettings
import fr.sos82.isycloudbuddy.domain.PvCadence
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvTransportMode
import fr.sos82.isycloudbuddy.domain.RoofGroundSplitMode
import fr.sos82.isycloudbuddy.domain.TariffDefaults
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import fr.sos82.isycloudbuddy.notify.Notifications
import fr.sos82.isycloudbuddy.provider.solarmanlocal.SolarmanLocalProtocol
import fr.sos82.isycloudbuddy.ui.theme.IsyColors
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * Cartes de réglages v0.2.0 : contrat et tarifs, prévision solaire,
 * notifications locales, mode mural. Vouvoiement, libellés une ligne.
 */

@Composable
private fun extraFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = IsyColors.Accent,
    unfocusedBorderColor = IsyColors.Border,
    focusedLabelColor = IsyColors.Accent,
    unfocusedLabelColor = IsyColors.TextSecondary,
    focusedTextColor = IsyColors.TextPrimary,
    unfocusedTextColor = IsyColors.TextPrimary,
    cursorColor = IsyColors.Accent,
)

/**
 * Champ numérique à état de saisie local (correctif v0.2.1).
 * Avant : la valeur affichée était reformatée depuis le modèle à chaque
 * frappe (« 9 » devenait « 9,00 », impossible d'effacer ou de taper la
 * virgule). Ici le texte tapé est conservé tel quel ; le modèle n'est
 * mis à jour que si la saisie est lisible, et un changement externe
 * (récupération CRE, réinitialisation) resynchronise le champ seulement
 * s'il ne correspond pas à la saisie en cours.
 */
@Composable
private fun PriceField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Signale une saisie illisible ou vide (blocage d'enregistrement). */
    onValidityChange: (Boolean) -> Unit = {},
) {
    var text by remember(label) { mutableStateOf(value) }
    LaunchedEffect(value) {
        val external = value.toPriceOrNull()
        val current = text.toPriceOrNull()
        if (external != null && external != current) {
            text = value
            onValidityChange(true)
        }
    }
    val invalid = text.isNotBlank() && text.toPriceOrNull() == null
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            onValidityChange(typed.toPriceOrNull() != null)
            onChange(typed)
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) {
            { Text("Nombre attendu, ex. 9,6", maxLines = 1) }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
        colors = extraFieldColors(),
    )
}

private fun Double.toField(): String =
    String.format(java.util.Locale.FRANCE, "%.4f", this)

private fun String.toPriceOrNull(): Double? =
    replace(',', '.').trim().toDoubleOrNull()?.takeIf { it >= 0 }

@Composable
private fun ContractChips(
    selected: ContractType,
    onSelect: (ContractType) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ContractType.entries.forEach { contract ->
            FilterChip(
                selected = selected == contract,
                onClick = { onSelect(contract) },
                label = { ButtonLabel(contract.label, compact = true) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                    containerColor = IsyColors.SurfaceElevated,
                    labelColor = IsyColors.TextSecondary,
                ),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun TariffSettingsCard(vm: MainViewModel) {
    val state = vm.state.value
    var draft by remember(state.tariff) { mutableStateOf(state.tariff) }
    var saved by remember { mutableStateOf(false) }
    // Saisie super creuses illisible (prix ou heures) : bloque
    // l'enregistrement tant qu'elle n'est pas corrigée.
    var superPriceInvalid by remember { mutableStateOf(false) }
    var superTimeInvalid by remember { mutableStateOf(false) }
    fun edit(transform: (TariffSettings) -> TariffSettings) {
        draft = transform(draft)
        saved = false
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Euro, "Contrat et tarifs", IsyColors.AccentGreen)
        Text(
            "Choisissez votre contrat et ajustez les prix TTC (€/kWh). " +
                TariffDefaults.REFERENCE_LABEL + ". Le bouton ci-dessous " +
                "récupère le tarif réglementé depuis l'open data officiel " +
                "de la CRE ; vos prix restent modifiables selon votre contrat.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = vm::fetchTariffsFromCre, modifier = Modifier.fillMaxWidth()) {
            Text("Récupérer les tarifs réglementés (CRE)", maxLines = 1)
        }
        vm.tariffFetch.collectAsState().value?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = IsyColors.Accent)
        }
        Spacer(Modifier.height(10.dp))
        ContractChips(draft.contract) { edit { s -> s.copy(contract = it) } }
        Spacer(Modifier.height(10.dp))

        when (draft.contract) {
            ContractType.BASE -> {
                PriceField(
                    "Prix Base (€/kWh)",
                    draft.basePrice.toField(),
                    { v -> v.toPriceOrNull()?.let { p -> edit { s -> s.copy(basePrice = p) } } },
                    Modifier.fillMaxWidth(),
                )
            }
            ContractType.HPHC -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PriceField(
                        "Heures pleines",
                        draft.hpPrice.toField(),
                        { v -> v.toPriceOrNull()?.let { p -> edit { s -> s.copy(hpPrice = p) } } },
                        Modifier.weight(1f),
                    )
                    PriceField(
                        "Heures creuses",
                        draft.hcPrice.toField(),
                        { v -> v.toPriceOrNull()?.let { p -> edit { s -> s.copy(hcPrice = p) } } },
                        Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                HcScheduleEditor(
                    title = if (draft.hcSeasonalEnabled) {
                        "Heures creuses d'hiver (selon votre compteur)"
                    } else {
                        "Heures creuses (selon votre compteur)"
                    },
                    ranges = draft.hcRanges,
                    onChange = { ranges ->
                        edit { s -> s.copy(hcRanges = ranges) }
                    },
                )
                SeasonalHcEditor(
                    draft = draft,
                    summerRanges = draft.hcRangesSummer,
                    onEdit = { transform -> edit(transform) },
                    onSummerChange = { ranges ->
                        edit { s -> s.copy(hcRangesSummer = ranges) }
                    },
                )
            }
            ContractType.TEMPO -> {
                TempoPriceRow(
                    "Bleu", draft.tempoBlueHp, draft.tempoBlueHc,
                    onHp = { p -> edit { s -> s.copy(tempoBlueHp = p) } },
                    onHc = { p -> edit { s -> s.copy(tempoBlueHc = p) } },
                )
                Spacer(Modifier.height(10.dp))
                TempoPriceRow(
                    "Blanc", draft.tempoWhiteHp, draft.tempoWhiteHc,
                    onHp = { p -> edit { s -> s.copy(tempoWhiteHp = p) } },
                    onHc = { p -> edit { s -> s.copy(tempoWhiteHc = p) } },
                )
                Spacer(Modifier.height(10.dp))
                TempoPriceRow(
                    "Rouge", draft.tempoRedHp, draft.tempoRedHc,
                    onHp = { p -> edit { s -> s.copy(tempoRedHp = p) } },
                    onHc = { p -> edit { s -> s.copy(tempoRedHc = p) } },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Heures creuses Tempo : 22 h – 6 h, tous les jours " +
                        "dans l'offre actuelle. Modifiables ci-dessous " +
                        "si votre contrat évolue. La couleur du jour et " +
                        "du lendemain est récupérée automatiquement ; " +
                        "en cas d'échec, saisissez-la ici.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                HcScheduleEditor(
                    title = if (draft.hcSeasonalEnabled) {
                        "Heures creuses Tempo d'hiver"
                    } else {
                        "Heures creuses Tempo"
                    },
                    ranges = draft.tempoHcRanges,
                    onChange = { ranges ->
                        edit { s -> s.copy(tempoHcRanges = ranges) }
                    },
                )
                SeasonalHcEditor(
                    draft = draft,
                    summerRanges = draft.tempoHcRangesSummer,
                    onEdit = { transform -> edit(transform) },
                    onSummerChange = { ranges ->
                        edit { s -> s.copy(tempoHcRangesSummer = ranges) }
                    },
                )
                Spacer(Modifier.height(8.dp))
                ManualTempoEditor(draft) { updated -> edit { updated } }
            }
        }

        Spacer(Modifier.height(10.dp))
        SuperOffPeakEditor(
            draft = draft,
            onEdit = { transform -> edit(transform) },
            onPriceValidityChange = { valid ->
                superPriceInvalid = !valid
            },
            onTimeValidityChange = { valid ->
                superTimeInvalid = !valid
            },
        )
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.height(10.dp))
        PriceField(
            "Abonnement (€/mois, 0 = hors abonnement)",
            draft.subscriptionMonthlyEur.toField(),
            { v ->
                v.toPriceOrNull()?.let { p ->
                    edit { s -> s.copy(subscriptionMonthlyEur = p) }
                }
            },
            Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        PriceField(
            "Prix d'injection / revente (€/kWh)",
            draft.feedInPrice.toField(),
            { v -> v.toPriceOrNull()?.let { p -> edit { s -> s.copy(feedInPrice = p) } } },
            Modifier.fillMaxWidth(),
        )
        val overlap = hcRangesOverlap(draft.hcRanges) ||
            hcRangesOverlap(draft.tempoHcRanges) ||
            (draft.hcSeasonalEnabled &&
                (hcRangesOverlap(draft.hcRangesSummer) ||
                    hcRangesOverlap(draft.tempoHcRangesSummer)))
        val seasonDatesInvalid = draft.hcSeasonalEnabled &&
            draft.summerStartMonth == draft.winterStartMonth &&
            draft.summerStartDay == draft.winterStartDay
        val superError = draft.superOffPeakError()
        val superInputInvalid = draft.superOffPeakEnabled &&
            (superPriceInvalid || superTimeInvalid)
        if (overlap || seasonDatesInvalid ||
            superError != null || superInputInvalid
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    overlap ->
                        "Deux plages d'heures creuses se chevauchent : " +
                            "corrigez-les avant d'enregistrer (le total " +
                            "affiché ne compte jamais double)."
                    seasonDatesInvalid ->
                        "Le début d'été et le début d'hiver sont le " +
                            "même jour : choisissez deux dates distinctes."
                    superError != null -> superError +
                        " Corrigez avant d'enregistrer."
                    else ->
                        "Saisie super creuses incomplète ou illisible : " +
                            "corrigez le prix et les heures avant " +
                            "d'enregistrer."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
        }
        Spacer(Modifier.height(12.dp))
        AccentButton(
            text = if (saved) "Tarifs enregistrés" else "Enregistrer les tarifs",
            compact = true,
            enabled = !overlap && !seasonDatesInvalid &&
                superError == null && !superInputInvalid,
            onClick = {
                vm.saveTariffSettings(draft)
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Restaurer la grille de référence",
            compact = true,
            onClick = {
                edit {
                    TariffSettings(
                        contract = draft.contract,
                        hcRanges = draft.hcRanges,
                        tempoHcRanges = draft.tempoHcRanges,
                        manualTempoColors = draft.manualTempoColors,
                        hcSeasonalEnabled = draft.hcSeasonalEnabled,
                        hcRangesSummer = draft.hcRangesSummer,
                        tempoHcRangesSummer = draft.tempoHcRangesSummer,
                        summerStartMonth = draft.summerStartMonth,
                        summerStartDay = draft.summerStartDay,
                        winterStartMonth = draft.winterStartMonth,
                        winterStartDay = draft.winterStartDay,
                        // Hors grille réglementée : votre poste
                        // super creuses est conservé tel quel.
                        superOffPeakEnabled = draft.superOffPeakEnabled,
                        superOffPeakPrice = draft.superOffPeakPrice,
                        superOffPeakRange = draft.superOffPeakRange,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TempoPriceRow(
    colorLabel: String,
    hp: Double,
    hc: Double,
    onHp: (Double) -> Unit,
    onHc: (Double) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PriceField(
            "$colorLabel HP",
            hp.toField(),
            { v -> v.toPriceOrNull()?.let(onHp) },
            Modifier.weight(1f),
        )
        PriceField(
            "$colorLabel HC",
            hc.toField(),
            { v -> v.toPriceOrNull()?.let(onHc) },
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun HcRangeEditor(
    label: String,
    range: HcRange,
    onChange: (HcRange) -> Unit,
    startLabel: String = "Début HC",
    endLabel: String = "Fin HC",
    /** Signale une heure illisible (blocage d'enregistrement). */
    onValidityChange: (Boolean) -> Unit = {},
) {
    var start by remember(range) {
        mutableStateOf("%02d:%02d".format(range.startMinute / 60, range.startMinute % 60))
    }
    var end by remember(range) {
        mutableStateOf("%02d:%02d".format(range.endMinute / 60, range.endMinute % 60))
    }
    fun parse(text: String): Int? {
        val parts = text.trim().replace('h', ':').split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }
    // Resynchronisation externe (restauration, réactivation) :
    // les champs repartent des heures du modèle, valides.
    LaunchedEffect(range) {
        onValidityChange(parse(start) != null && parse(end) != null)
    }
    Text(
        label,
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    Spacer(Modifier.height(6.dp))
    val startInvalid = parse(start) == null
    val endInvalid = parse(end) == null
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = start,
            onValueChange = { value ->
                start = value
                onValidityChange(
                    parse(value) != null && parse(end) != null,
                )
                parse(value)?.let { onChange(range.copy(startMinute = it)) }
            },
            label = { Text(startLabel, maxLines = 1) },
            singleLine = true,
            isError = startInvalid,
            supportingText = if (startInvalid) {
                { Text("Heure attendue : 02:00", maxLines = 2) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            colors = extraFieldColors(),
        )
        OutlinedTextField(
            value = end,
            onValueChange = { value ->
                end = value
                onValidityChange(
                    parse(start) != null && parse(value) != null,
                )
                parse(value)?.let { onChange(range.copy(endMinute = it)) }
            },
            label = { Text(endLabel, maxLines = 1) },
            singleLine = true,
            isError = endInvalid,
            supportingText = if (endInvalid) {
                { Text("Heure attendue : 04:00", maxLines = 2) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            colors = extraFieldColors(),
        )
    }
}

/**
 * Jusqu'à 2 plages HC par jour (v0.3.11) : nuit + jour (ex. midi),
 * total quotidien affiché, chevauchement signalé en orange.
 * Une plage peut traverser minuit (22 h – 6 h).
 */
@Composable
private fun HcScheduleEditor(
    title: String,
    ranges: List<HcRange>,
    onChange: (List<HcRange>) -> Unit,
) {
    val first = ranges.firstOrNull() ?: HcRange(22 * 60, 6 * 60)
    val second = ranges.getOrNull(1)
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        color = IsyColors.TextPrimary,
    )
    Spacer(Modifier.height(6.dp))
    HcRangeEditor(
        label = "Plage 1",
        range = first,
        onChange = { range ->
            onChange(listOfNotNull(range, second))
        },
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Deuxième plage (ex. HC de midi)",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = second != null,
            onCheckedChange = { enabled ->
                onChange(
                    if (enabled) {
                        listOf(first, HcRange(12 * 60, 14 * 60))
                    } else {
                        listOf(first)
                    },
                )
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Solar,
            ),
        )
    }
    if (second != null) {
        Spacer(Modifier.height(6.dp))
        HcRangeEditor(
            label = "Plage 2",
            range = second,
            onChange = { range -> onChange(listOf(first, range)) },
        )
    }
    Spacer(Modifier.height(6.dp))
    val overlap = hcRangesOverlap(ranges)
    Text(
        "Total heures creuses : " +
            hcTotalLabel(hcUnionMinutes(ranges)) + " par jour" +
            if (overlap) " · plages en chevauchement" else "",
        style = MaterialTheme.typography.bodySmall,
        color = if (overlap) IsyColors.Warning else IsyColors.Accent,
    )
}

/**
 * Heures super creuses : troisième poste optionnel, désactivé par
 * défaut, prix et plage entièrement éditables. Prioritaire sur
 * Base / HP / HC et, en Tempo, sur le prix de la couleur pendant
 * sa plage. Le chevauchement avec les HC est donc normal et
 * seulement signalé ; début = fin et saisie illisible bloquent
 * l'enregistrement (voir TariffSettingsCard).
 */
@Composable
private fun SuperOffPeakEditor(
    draft: TariffSettings,
    onEdit: ((TariffSettings) -> TariffSettings) -> Unit,
    onPriceValidityChange: (Boolean) -> Unit,
    onTimeValidityChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Heures super creuses",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
            )
            Text(
                "Poste supplémentaire optionnel, prioritaire sur " +
                    "les autres prix pendant sa plage. Activez-le " +
                    "seulement si votre contrat le prévoit.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Switch(
            checked = draft.superOffPeakEnabled,
            onCheckedChange = { enabled ->
                if (!enabled) {
                    // La saisie en cours ne bloque plus rien.
                    onPriceValidityChange(true)
                    onTimeValidityChange(true)
                }
                onEdit { s -> s.copy(superOffPeakEnabled = enabled) }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Solar,
            ),
        )
    }
    if (draft.superOffPeakEnabled) {
        Spacer(Modifier.height(8.dp))
        PriceField(
            "Prix super creuses (€/kWh)",
            draft.superOffPeakPrice.toField(),
            { v ->
                v.toPriceOrNull()?.let { p ->
                    onEdit { s -> s.copy(superOffPeakPrice = p) }
                }
            },
            Modifier.fillMaxWidth(),
            onValidityChange = onPriceValidityChange,
        )
        Spacer(Modifier.height(8.dp))
        HcRangeEditor(
            label = "Plage super creuses (peut traverser minuit)",
            range = draft.superOffPeakRange,
            onChange = { range ->
                onEdit { s -> s.copy(superOffPeakRange = range) }
            },
            startLabel = "Début",
            endLabel = "Fin",
            onValidityChange = onTimeValidityChange,
        )
        Spacer(Modifier.height(6.dp))
        val error = draft.superOffPeakError()
        if (error != null) {
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
        } else {
            val overlapMinutes = draft.superOffPeakOverlapHcMinutes(
                java.time.LocalDate.now(),
            )
            val overlapInfo = when {
                draft.contract == ContractType.BASE ->
                    "Pendant cette plage, ce prix remplace le prix Base."
                overlapMinutes > 0 ->
                    "Chevauchement avec vos heures creuses : " +
                        hcTotalLabel(overlapMinutes) +
                        " — pendant ce chevauchement, le prix super " +
                        "creuses s'applique en priorité."
                else ->
                    "Aucun chevauchement avec vos heures creuses : " +
                        "pendant cette plage, ce prix remplace le " +
                        "prix des heures pleines."
            }
            val tempoInfo = if (draft.contract == ContractType.TEMPO) {
                " En Tempo, ce prix unique remplace aussi le prix " +
                    "de la couleur pendant la plage."
            } else {
                ""
            }
            Text(
                "Durée : " +
                    hcTotalLabel(draft.superOffPeakMinutesPerDay()) +
                    " par jour. " + overlapInfo + tempoInfo,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }
    }
}

/**
 * Horaires HC distincts été / hiver (v0.3.11), bascule automatique
 * aux dates choisies. Désactivé : un seul jeu toute l'année.
 */
@Composable
private fun SeasonalHcEditor(
    draft: TariffSettings,
    summerRanges: List<HcRange>,
    onEdit: ((TariffSettings) -> TariffSettings) -> Unit,
    onSummerChange: (List<HcRange>) -> Unit,
) {
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Horaires différents été / hiver",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
            )
            Text(
                "Bascule automatique aux dates ci-dessous. " +
                    "Saison en vigueur aujourd'hui : " +
                    draft.seasonAt(java.time.LocalDate.now()).label +
                    ".",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Switch(
            checked = draft.hcSeasonalEnabled,
            onCheckedChange = { enabled ->
                onEdit { s ->
                    s.copy(
                        hcSeasonalEnabled = enabled,
                        // À l'activation, l'été part des plages
                        // actuelles : rien ne change tant que vous
                        // ne les modifiez pas.
                        hcRangesSummer = s.hcRangesSummer
                            .ifEmpty { s.hcRanges },
                        tempoHcRangesSummer = s.tempoHcRangesSummer
                            .ifEmpty { s.tempoHcRanges },
                    )
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Solar,
            ),
        )
    }
    if (draft.hcSeasonalEnabled) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonthDayField(
                label = "Début d'été (JJ/MM)",
                month = draft.summerStartMonth,
                day = draft.summerStartDay,
                onChange = { month, day ->
                    onEdit { s ->
                        s.copy(
                            summerStartMonth = month,
                            summerStartDay = day,
                        )
                    }
                },
                modifier = Modifier.weight(1f),
            )
            MonthDayField(
                label = "Début d'hiver (JJ/MM)",
                month = draft.winterStartMonth,
                day = draft.winterStartDay,
                onChange = { month, day ->
                    onEdit { s ->
                        s.copy(
                            winterStartMonth = month,
                            winterStartDay = day,
                        )
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        HcScheduleEditor(
            title = "Heures creuses d'été",
            ranges = summerRanges.ifEmpty {
                listOf(HcRange(22 * 60, 6 * 60))
            },
            onChange = onSummerChange,
        )
        Text(
            "Les plages d'hiver sont celles ci-dessus. La saison " +
                "d'un jour est celle de sa date : le jour de " +
                "bascule, les nouvelles plages s'appliquent dès " +
                "minuit.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
    }
}

@Composable
private fun MonthDayField(
    label: String,
    month: Int,
    day: Int,
    onChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember(month, day) {
        mutableStateOf("%02d/%02d".format(day, month))
    }
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value
            val parts = value.trim().split("/", "-", ".")
            if (parts.size == 2) {
                val d = parts[0].trim().toIntOrNull()
                val m = parts[1].trim().toIntOrNull()
                if (d != null && m != null &&
                    d in 1..31 && m in 1..12
                ) {
                    onChange(m, d)
                }
            }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
        ),
        modifier = modifier,
        colors = extraFieldColors(),
    )
}

@Composable
private fun ManualTempoEditor(
    draft: TariffSettings,
    onChange: (TariffSettings) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val today = tempoDateAt(Instant.now(), zone)
    listOf("Aujourd'hui" to today, "Demain" to today.plusDays(1)).forEach { (label, date) ->
        Text(
            "$label (saisie manuelle, sinon automatique)",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = draft.manualTempoColors[date.toString()]
            FilterChip(
                selected = current == null,
                onClick = {
                    onChange(
                        draft.copy(
                            manualTempoColors = draft.manualTempoColors - date.toString()
                        )
                    )
                },
                label = { ButtonLabel("Auto", compact = true) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                    containerColor = IsyColors.SurfaceElevated,
                    labelColor = IsyColors.TextSecondary,
                ),
                modifier = Modifier.weight(1f),
            )
            TempoColor.entries.forEach { color ->
                FilterChip(
                    selected = current == color,
                    onClick = {
                        onChange(
                            draft.copy(
                                manualTempoColors =
                                    draft.manualTempoColors + (date.toString() to color)
                            )
                        )
                    },
                    label = { ButtonLabel(color.label, compact = true) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                        containerColor = IsyColors.SurfaceElevated,
                        labelColor = IsyColors.TextSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun ForecastSettingsCard(vm: MainViewModel) {
    val state = vm.state.value
    var draft by remember(state.forecastSettings, state.station?.stationId) {
        mutableStateOf(
            state.forecastSettings.migratedDraft(
                state.station?.installedCapacityW,
                groundMeasured = state.station?.live?.batteryPvPowerW != null,
            )
        )
    }
    var fieldsEdited by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ExternalApi.GeoPlace>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun edit(transform: (ForecastSettings) -> ForecastSettings) {
        draft = transform(draft)
        saved = false
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.WbSunny, "Prévision solaire", IsyColors.Solar)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Activer la prévision (Open-Meteo)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = IsyColors.TextPrimary,
                    maxLines = 1,
                )
                Text(
                    "Votre ville n'est envoyée qu'à Open-Meteo, sans identifiant.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            Switch(
                checked = draft.enabled,
                onCheckedChange = { edit { s -> s.copy(enabled = it) } },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Solar,
                ),
            )
        }
        if (draft.enabled) {
            Spacer(Modifier.height(10.dp))
            Text(
                draft.placeLabel?.let { "Lieu : $it" }
                    ?: "Aucun lieu choisi : recherchez votre ville ou code postal.",
                style = MaterialTheme.typography.bodyMedium,
                color = IsyColors.TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Ville ou code postal", maxLines = 1) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = extraFieldColors(),
                )
                GhostButton(
                    text = if (searching) "Recherche…" else "Rechercher",
                    compact = true,
                    enabled = !searching && query.trim().length >= 2,
                    onClick = {
                        searching = true
                        scope.launch {
                            results = vm.searchPlaces(query)
                            searching = false
                        }
                    },
                )
            }
            results.forEach { place ->
                Spacer(Modifier.height(6.dp))
                GhostButton(
                    text = place.label,
                    compact = true,
                    onClick = {
                        edit {
                            it.copy(
                                placeLabel = place.label,
                                latitude = place.latitude,
                                longitude = place.longitude,
                            )
                        }
                        results = emptyList()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Vos champs de panneaux",
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
            )
            Text(
                if (draft.fieldsConfigured || fieldsEdited) {
                    "Prévision calculée champ par champ, puis additionnée."
                } else {
                    "Déclarez la répartition toit / sol pour une prévision " +
                        "fidèle à votre installation. Sans cela, le total " +
                        "déclaré dans la station est utilisé tel quel."
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Emplacement Autre (Pergola, Garage…) : déclarez ses " +
                    "kWc dans le champ le plus proche (toit ou sol) " +
                    "pour la prévision ; l'emplacement de l'appareil " +
                    "reste celui choisi dans sa fiche.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Séparation production toit / sol",
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.TextPrimary,
                maxLines = 1,
            )
            Text(
                "Par appareil : précis, chaque appareil déclare " +
                    "son emplacement. Partage simple : un même " +
                    "appareil toit+sol est réparti au prorata des " +
                    "kWc déclarés ci-dessous, libellé « estimé », " +
                    "total inchangé. Pergola compte sur le toit " +
                    "pour l'image de la maison.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RoofGroundSplitMode.entries.forEach { mode ->
                    FilterChip(
                        selected = draft.splitMode == mode,
                        onClick = { edit { it.copy(splitMode = mode) } },
                        label = { ButtonLabel(mode.label, compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            PanelFieldEditor(
                title = PanelFieldId.ROOF.label,
                config = draft.roofField,
                onChange = { config ->
                    fieldsEdited = true
                    edit { it.copy(roofField = config) }
                },
            )
            Spacer(Modifier.height(12.dp))
            PanelFieldEditor(
                title = PanelFieldId.GROUND.label,
                config = draft.groundField,
                onChange = { config ->
                    fieldsEdited = true
                    edit { it.copy(groundField = config) }
                },
            )
            Spacer(Modifier.height(8.dp))
            val stationKwp = state.station?.installedCapacityW
                ?.takeIf { it > 0 }?.div(1000.0)
            val fieldsTotal = draft.configuredTotalKwp()
            Text(
                buildString {
                    append(
                        "Somme des champs : " +
                            String.format(java.util.Locale.FRANCE, "%.2f", fieldsTotal) +
                            " kWc"
                    )
                    if (stationKwp != null) {
                        append(
                            " · station : " +
                                String.format(
                                    java.util.Locale.FRANCE, "%.2f", stationKwp,
                                ) + " kWc"
                        )
                        val delta = fieldsTotal - stationKwp
                        if (kotlin.math.abs(delta) > 0.05) {
                            append(
                                " · écart " +
                                    String.format(
                                        java.util.Locale.FRANCE, "%+.2f", delta,
                                    ) + " kWc (votre saisie fait foi)"
                            )
                        } else {
                            append(" · cohérent avec la station")
                        }
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            PriceField(
                "Pertes globales (%)",
                draft.lossesPercent.toInt().toString(),
                { v ->
                    parseDecimalInput(v, 0.0, 50.0)?.let { value ->
                        edit { it.copy(lossesPercent = value) }
                    }
                },
                Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(12.dp))
        AccentButton(
            text = if (saved) "Prévision enregistrée" else "Enregistrer la prévision",
            compact = true,
            onClick = {
                vm.saveForecastSettings(
                    draft.copy(
                        fieldsConfigured = draft.fieldsConfigured || fieldsEdited,
                    )
                )
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Éditeur d'un champ de panneaux : présent/absent, puissance crête,
 * orientation guidée (points cardinaux + degrés), inclinaison.
 * Les pertes restent globales (réglage ci-dessus dans la carte).
 */
@Composable
private fun PanelFieldEditor(
    title: String,
    config: PanelFieldConfig,
    onChange: (PanelFieldConfig) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        Text(
            if (config.present) "Présent" else "Absent",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = config.present,
            onCheckedChange = { onChange(config.copy(present = it)) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Solar,
            ),
        )
    }
    if (config.present) {
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PriceField(
                "Puissance crête (kWc)",
                String.format(java.util.Locale.FRANCE, "%.2f", config.peakKwp),
                { v ->
                    parseDecimalInput(v, 0.0, 100.0)?.let { value ->
                        onChange(config.copy(peakKwp = value))
                    }
                },
                Modifier.weight(1f),
            )
            PriceField(
                "Inclinaison (°)",
                config.tiltDeg.toInt().toString(),
                { v ->
                    parseDecimalInput(v, 0.0, 90.0)?.let { value ->
                        onChange(config.copy(tiltDeg = value))
                    }
                },
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Est" to 90.0, "Sud-est" to 135.0, "Sud" to 180.0,
                "Sud-ouest" to 225.0, "Ouest" to 270.0,
            ).forEach { (label, degrees) ->
                FilterChip(
                    selected = config.orientationDeg == degrees,
                    onClick = { onChange(config.copy(orientationDeg = degrees)) },
                    label = { Text(label, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Solar,
                        selectedLabelColor = IsyColors.Background,
                        containerColor = IsyColors.SurfaceElevated,
                        labelColor = IsyColors.TextSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        PriceField(
            "Orientation précise (° boussole, sud = 180)",
            config.orientationDeg.toInt().toString(),
            { v ->
                parseDecimalInput(v, 0.0, 360.0)?.let { value ->
                    onChange(config.copy(orientationDeg = value))
                }
            },
            Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun NotificationSettingsCard(vm: MainViewModel) {
    val state = vm.state.value
    val context = LocalContext.current
    var draft by remember(state.notificationSettings) {
        mutableStateOf(state.notificationSettings)
    }
    var saved by remember { mutableStateOf(false) }
    var permissionGranted by remember {
        mutableStateOf(Notifications.permissionGranted(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> permissionGranted = granted }
    fun edit(transform: (NotificationSettings) -> NotificationSettings) {
        draft = transform(draft)
        saved = false
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Notifications, "Notifications", IsyColors.Accent)
        Text(
            "Alertes locales sur ce téléphone, sans serveur : vérifiées à " +
                "chaque rafraîchissement et toutes les ~15 minutes en " +
                "arrière-plan. Une alerte ne se répète pas tant que la " +
                "situation dure.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SettingSwitch(
            "Activer les notifications",
            draft.enabled,
        ) { enabled ->
            edit { s -> s.copy(enabled = enabled) }
            if (enabled && Build.VERSION.SDK_INT >= 33 && !permissionGranted) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (draft.enabled && !permissionGranted) {
            Text(
                "Android n'a pas encore autorisé les notifications pour " +
                    "IsyCloudBuddy : activez-les dans les réglages Android " +
                    "de l'application.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Warning,
            )
            Spacer(Modifier.height(6.dp))
        }
        if (draft.enabled) {
            val presence = fr.sos82.isycloudbuddy.domain
                .InstallationPresence.of(state.station)
            if (presence.hasBattery) SettingSwitch(
                "Batterie faible", draft.batteryLow,
            ) {
                edit { s -> s.copy(batteryLow = it) }
            }
            if (presence.hasBattery) SettingSwitch(
                "Batterie pleine", draft.batteryFull,
            ) {
                edit { s -> s.copy(batteryFull = it) }
            }
            SettingSwitch("Alarme Titan (mode local)", draft.titanAlarm) {
                edit { s -> s.copy(titanAlarm = it) }
            }
            SettingSwitch("Appareil hors ligne", draft.deviceOffline) {
                edit { s -> s.copy(deviceOffline = it) }
            }
            if (draft.deviceOffline) {
                SettingSwitch(
                    "Micro-onduleurs : alertes en journée seulement",
                    draft.microOfflineDaytimeOnly,
                ) {
                    edit { s -> s.copy(microOfflineDaytimeOnly = it) }
                }
                val forecast = state.forecastSettings
                val solar = if (
                    forecast.latitude != null &&
                    forecast.longitude != null
                ) {
                    fr.sos82.isycloudbuddy.domain.SolarTimes
                        .sunriseSunsetMinutes(
                            forecast.latitude, forecast.longitude,
                            java.time.LocalDate.now(),
                            java.time.ZoneId.systemDefault(),
                        )
                } else {
                    null
                }
                Text(
                    if (draft.microOfflineDaytimeOnly) {
                        if (solar != null) {
                            "Un micro-onduleur se déconnecte en " +
                                "fin de production, c'est normal : " +
                                "pas d'alerte la nuit. Aujourd'hui, " +
                                "alertes entre " +
                                fr.sos82.isycloudbuddy.domain
                                    .formatMinute(solar.first + 30) +
                                " et " +
                                fr.sos82.isycloudbuddy.domain
                                    .formatMinute(solar.second - 30) +
                                " (lever/coucher à votre position " +
                                "de prévision, marge de 30 min). " +
                                "Toujours absent le matin : " +
                                "l'alerte part alors."
                        } else {
                            "Un micro-onduleur se déconnecte en " +
                                "fin de production, c'est normal : " +
                                "pas d'alerte la nuit. Sans " +
                                "position de prévision configurée, " +
                                "fenêtre par défaut 7 h 30 – " +
                                "20 h 30. Configurez la " +
                                "prévision solaire pour une " +
                                "fenêtre lever/coucher exacte."
                        }
                    } else {
                        "Les micro-onduleurs alertent à toute " +
                            "heure, déconnexion nocturne comprise."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
            SettingSwitch("Jour Tempo rouge demain", draft.tempoRedTomorrow) {
                edit { s -> s.copy(tempoRedTomorrow = it) }
            }
            if (presence.hasEvse) SettingSwitch(
                "Charge du véhicule terminée", draft.evChargeDone,
            ) {
                edit { s -> s.copy(evChargeDone = it) }
            }
            SettingSwitch("Export important prolongé", draft.bigExport) {
                edit { s -> s.copy(bigExport = it) }
            }
            if (draft.bigExport) {
                Spacer(Modifier.height(6.dp))
                PriceField(
                    "Seuil d'export (W, pendant 30 min)",
                    draft.bigExportThresholdW.toString(),
                    { v ->
                        v.toIntOrNull()?.let { p ->
                            edit { s ->
                                s.copy(bigExportThresholdW = p.coerceIn(100, 20000))
                            }
                        }
                    },
                    Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Les seuils SOC faible/plein se règlent dans « Prix et alertes ».",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(12.dp))
        AccentButton(
            text = if (saved) "Notifications enregistrées" else "Enregistrer",
            compact = true,
            onClick = {
                vm.saveNotificationSettings(draft)
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = IsyColors.TextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = IsyColors.Background,
                checkedTrackColor = IsyColors.Accent,
            ),
        )
    }
}

@Composable
fun WallSettingsCard(
    nightDim: Boolean,
    onNightDimChange: (Boolean) -> Unit,
    onOpenWall: () -> Unit,
    custom: fr.sos82.isycloudbuddy.domain.WallCustomization =
        fr.sos82.isycloudbuddy.domain.WallCustomization(),
    onCustomChange: (fr.sos82.isycloudbuddy.domain.WallCustomization) -> Unit = {},
) {
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Tv, "Mode mural", IsyColors.AccentBlue)
        Text(
            "Plein écran paysage, écran maintenu allumé : la maison, les " +
                "flux et les gros chiffres, lisibles de loin. Sortie par " +
                "appui long. Pensez aussi au widget IsyCloudBuddy sur " +
                "votre écran d'accueil Android.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SettingSwitch("Luminosité réduite la nuit", nightDim, onNightDimChange)
        Spacer(Modifier.height(8.dp))
        Text(
            "Personnalisation (tablette / mural) : choisissez ce " +
                "qui s'affiche, le reste disparaît complètement.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        SettingSwitch("Rendu sobre", custom.sober) {
            onCustomChange(custom.copy(sober = it))
        }
        Text(
            "Maison plein écran, colonne droite épurée centrée, " +
                "heure en très gros, ni prévision ni tarif ni " +
                "statistiques. En rendu sobre, les interrupteurs " +
                "prévision et tarif disparaissent : leurs " +
                "réglages sont conservés pour le mural normal.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        AccentButton(
            text = if (custom.isEpure) {
                "Préréglage Épuré actif"
            } else {
                "Préréglage Épuré en un toucher"
            },
            compact = true,
            onClick = {
                // Préréglage non destructif : prévision et
                // tarif du mural normal sont conservés.
                onCustomChange(custom.applyEpure())
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        // En rendu sobre, prévision et tarif sont toujours
        // masqués : leurs interrupteurs, sans effet, ne sont
        // pas affichés (v0.3.68-dev). Réglages conservés.
        if (!custom.sober) {
            SettingSwitch("Prévision solaire", custom.showForecast) {
                onCustomChange(custom.copy(showForecast = it))
            }
            SettingSwitch("Tarif en cours", custom.showTariff) {
                onCustomChange(custom.copy(showTariff = it))
            }
        }
        SettingSwitch("Heure et date", custom.showClock) {
            onCustomChange(custom.copy(showClock = it))
        }
        SettingSwitch("Pastilles sur la maison", custom.showChips) {
            onCustomChange(custom.copy(showChips = it))
        }
        SettingSwitch(
            "Afficher les chiffres à droite", custom.showDetail,
        ) {
            onCustomChange(custom.copy(showDetail = it))
        }
        Text(
            "Activé : les chiffres sont visibles à droite, en " +
                "grand sur tablette et adaptés à l'écran sur " +
                "téléphone. Désactivé : ils sont masqués. " +
                "Vaut pour les deux rendus, normal et sobre.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Aperçu :\n" + custom.previewLines()
                .joinToString("\n") { "• $it" },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        AccentButton(
            text = "Ouvrir le mode mural",
            compact = true,
            onClick = onOpenWall,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Section « Sources » : connecteur principal Isypower et sources PV
 * supplémentaires micro-onduleurs (v0.3.0) : Deye via Solarman Cloud,
 * Hoymiles via OpenDTU local. Le DTU WiFi officiel Hoymiles (HMS-W,
 * DTU-Pro/WLite) est un protocole TCP distinct, annoncé à venir —
 * jamais confondu avec OpenDTU.
 *
 * Anti-double-comptage : une source ajoutée est en « Affichage seul »
 * par défaut ; l'utilisateur choisit explicitement si elle remplace
 * le PV toit Isypower ou s'y ajoute comme champ distinct.
 */
@Composable
fun SourcesCard(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val info = if (state.demo) DemoProvider.info else IsypowerProvider.INFO
    var addingKind by remember { mutableStateOf<PvSourceKind?>(null) }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        CardTitle(Icons.Filled.Cloud, "Sources", IsyColors.Accent)
        SensorRow(
            "Source principale",
            if (state.standalone) {
                "Sans compte Isypower (vos sources connectées)"
            } else {
                info.displayName
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (state.standalone) {
                "Ajoutez un compte Isypower depuis la carte Compte " +
                    "ci-dessus quand vous voulez : vos sources " +
                    "actuelles sont conservées."
            } else {
                "Capacités : " +
                    info.capabilities.joinToString(" · ") { it.label }
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        Spacer(Modifier.height(14.dp))
        Text(
            "Sources PV supplémentaires (micro-onduleurs)",
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (state.standalone) {
                "Sans compte, chaque source activée contribue à " +
                    "son emplacement dans la production totale."
            } else {
                "Par défaut, une source ajoutée est en affichage seul : " +
                    "les totaux restent ceux d'Isypower, aucun double " +
                    "comptage. Choisissez ensuite son rôle ci-dessous."
            },
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )

        state.pvSources.forEach { config ->
            Spacer(Modifier.height(12.dp))
            PvSourceRow(vm, config)
        }

        state.pvMessage?.let { message ->
            Spacer(Modifier.height(10.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.Accent,
            )
        }

        Spacer(Modifier.height(12.dp))
        if (addingKind == null) {
            GhostButton(
                text = "Ajouter Deye — Solarman local (recommandé)",
                compact = true,
                onClick = { addingKind = PvSourceKind.SOLARMAN_LOCAL },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Ajouter Deye — Solarman Cloud",
                compact = true,
                onClick = { addingKind = PvSourceKind.DEYE_SOLARMAN },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Ajouter Hoymiles — OpenDTU (local)",
                compact = true,
                onClick = { addingKind = PvSourceKind.OPENDTU },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Ajouter Enphase — Envoy (local)",
                compact = true,
                onClick = { addingKind = PvSourceKind.ENPHASE_LOCAL },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Ajouter Hoymiles WiFi — HMS-W / DTU-WLite (local)",
                compact = true,
                onClick = { addingKind = PvSourceKind.HOYMILES_WIFI },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            PvSourceForm(
                vm = vm,
                kind = addingKind!!,
                onDone = { addingKind = null },
            )
        }
        MeterSourcesSection(vm)
    }
}


/** Cadence Deye local (Expert uniquement, v0.3.16). */
@Composable
internal fun DeyeRefreshSelector(
    selectedSec: Int,
    onSelect: (Int) -> Unit,
) {
    Text(
        "Expert — cadence de relecture Deye local",
        style = MaterialTheme.typography.bodySmall,
        color = IsyColors.TextSecondary,
    )
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PvCadence.DEYE_REFRESH_CHOICES_SEC.forEach { sec ->
            FilterChip(
                selected = selectedSec == sec,
                onClick = { onSelect(sec) },
                label = {
                    ButtonLabel(
                        if (sec == 30) "30 s (défaut)" else "$sec s",
                        compact = true,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IsyColors.Accent,
                    selectedLabelColor = IsyColors.Background,
                ),
            )
        }
    }
    Text(
        "Réserve : en dessous de 30 s, risque de pilonnage et de " +
            "saturation du logger Solarman, surtout si Home " +
            "Assistant le lit aussi — erreurs et valeurs figées " +
            "possibles. En cas d'erreur, l'app espace ses " +
            "tentatives (délai doublé, plafond 2 min). La voie " +
            "cloud reste à ~5 min.",
        style = MaterialTheme.typography.bodySmall,
        color = if (selectedSec < 30) {
            IsyColors.Warning
        } else {
            IsyColors.TextSecondary
        },
    )
}

@Composable
internal fun PvSourceRow(vm: MainViewModel, config: PvSourceConfig) {
    val state by vm.state.collectAsState()
    val data = state.pvData.firstOrNull { it.sourceId == config.sourceId }
    Column {
        SensorRow(config.label, config.kind.label)
        SensorRow("Emplacement", config.placementDisplay)
        var sourceName by remember(config.sourceId, config.label) {
            mutableStateOf(config.label)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = sourceName,
                onValueChange = { sourceName = it },
                label = { Text("Nom local de la source", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = extraFieldColors(),
            )
            GhostButton(
                text = "Renommer",
                compact = true,
                onClick = { vm.renamePvSource(config.sourceId, sourceName) },
            )
        }
        Text(
            "Renommage et emplacement 100 % locaux : rien n'est " +
                "écrit vers le cloud ou l'appareil.",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        PlacementPicker(
            placement = config.placement,
            label = config.placementLabel,
            onChange = { placement, label ->
                vm.setPvPlacement(config.sourceId, placement, label)
            },
        )
        data?.let {
            Text(
                it.error?.let { error -> "Lecture en échec : $error" }
                    ?: "${it.inverters.size} micro-onduleur(s) · " +
                    formatPowerAbsW(it.totalPowerW) +
                    " · jour ${formatEnergyKwh(it.yieldDayKwh)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (it.error != null) {
                    IsyColors.Warning
                } else {
                    IsyColors.TextSecondary
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Active",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Switch(
                checked = config.enabled,
                onCheckedChange = { vm.setPvEnabled(config.sourceId, it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = IsyColors.Background,
                    checkedTrackColor = IsyColors.Accent,
                ),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Rôle dans les totaux",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PvRoleMode.entries.forEach { mode ->
                FilterChip(
                    selected = config.roleMode == mode,
                    onClick = { vm.setPvRole(config.sourceId, mode) },
                    label = {
                        ButtonLabel(
                            mode.labelFor(config.placementDisplay),
                            compact = true,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                )
            }
        }
        if (config.isDeye) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Voie de lecture",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PvTransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.effectiveTransport == mode,
                        onClick = { vm.setPvTransport(config.sourceId, mode) },
                        label = { ButtonLabel(mode.label, compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
            Text(
                config.effectiveTransport.help +
                    " Si la voie choisie n'a pas encore ses " +
                    "identifiants, supprimez puis rajoutez la " +
                    "source en choisissant cette voie pour les " +
                    "saisir.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            if (config.effectiveTransport != PvTransportMode.CLOUD) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Profil de registres (changeable à tout moment)",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SolarmanLocalProtocol.PROFILES.forEach { (id, name) ->
                        FilterChip(
                            selected = (config.profile
                                ?: SolarmanLocalProtocol
                                    .PROFILE_DEYE_MICRO) == id,
                            onClick = { vm.setPvProfile(config.sourceId, id) },
                            label = { ButtonLabel(name, compact = true) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IsyColors.Accent,
                                selectedLabelColor = IsyColors.Background,
                            ),
                        )
                    }
                }
                config.declaredModel?.let { model ->
                    Text(
                        "Modèle déclaré : $model",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
            }
            if (state.settings.expertMode &&
                config.effectiveTransport != PvTransportMode.CLOUD
            ) {
                Spacer(Modifier.height(8.dp))
                DeyeRefreshSelector(
                    selectedSec = PvCadence.deyeRefreshSec(config),
                    onSelect = {
                        vm.setPvDeyeRefresh(config.sourceId, it)
                    },
                )
            }
        } else if (config.kind == PvSourceKind.ENPHASE_LOCAL) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Voie de lecture : Local uniquement. Le cloud " +
                    "Enphase (API Enlighten v4) exige un compte " +
                    "développeur, des clés personnelles et un " +
                    "quota d'environ 1 appel par heure : en 5G, " +
                    "cette source sera affichée figée avec son " +
                    "âge, sans valeur inventée.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else if (config.kind == PvSourceKind.HOYMILES_WIFI) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Voie de lecture : Local uniquement, sans login, " +
                    "lecture seule, relecture toutes les ~60 s " +
                    "(le DTU impose au moins 32 s entre lectures). " +
                    "Aucune commande n'est proposée, même en Expert.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        } else if (config.kind == PvSourceKind.OPENDTU) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Voie de lecture : Local uniquement pour " +
                    "l'instant (cloud Hoymiles non implémenté).",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        Text(
            config.roleMode.help,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        if (config.kind == PvSourceKind.OPENDTU ||
            config.kind == PvSourceKind.SOLARMAN_LOCAL
        ) {
            Spacer(Modifier.height(8.dp))
            var nominal by remember(config.sourceId, config.nominalOverrideW) {
                mutableStateOf(config.nominalOverrideW?.toString() ?: "")
            }
            Text(
                "Puissance nominale déclarée (W, optionnel) : " +
                    "utilisée seulement si l'appareil ne la rapporte " +
                    "pas encore. La valeur de l'appareil fait foi ; " +
                    "une limite de bridage n'est pas la nominale.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = nominal,
                    onValueChange = { nominal = it.filter { c -> c.isDigit() } },
                    label = { Text("Nominale (W)", maxLines = 1) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                    modifier = Modifier.weight(1f),
                    colors = extraFieldColors(),
                )
                GhostButton(
                    text = "Appliquer",
                    compact = true,
                    onClick = {
                        vm.setPvNominalOverride(
                            config.sourceId,
                            nominal.toIntOrNull(),
                        )
                    },
                )
            }
        }
        // Suppression en bas du bloc, visible, confirmée
        // (v0.3.74-dev) : plus au milieu des réglages.
        DeleteSourceSection(
            label = config.label,
            kindLabel = config.kind.label,
            onDelete = { vm.deletePvSource(config.sourceId) },
        )
    }
}

@Composable
internal fun PvSourceForm(
    vm: MainViewModel,
    kind: PvSourceKind,
    onDone: () -> Unit,
    initialHost: String? = null,
    initialPort: Int? = null,
) {
    val state by vm.state.collectAsState()
    var label by remember(kind) {
        mutableStateOf(
            when (kind) {
                PvSourceKind.SOLARMAN_LOCAL -> "Deye local"
                PvSourceKind.DEYE_SOLARMAN -> "Deye Solarman"
                PvSourceKind.OPENDTU -> "OpenDTU"
                PvSourceKind.ENPHASE_LOCAL -> "Enphase"
                PvSourceKind.HOYMILES_WIFI -> "Hoymiles WiFi"
            },
        )
    }
    var host by remember(kind, initialHost) {
        mutableStateOf(initialHost ?: "")
    }
    var port by remember(kind, initialPort) {
        mutableStateOf(
            initialPort?.toString()
                ?: when (kind) {
                    PvSourceKind.OPENDTU -> "80"
                    PvSourceKind.HOYMILES_WIFI -> "10081"
                    PvSourceKind.ENPHASE_LOCAL -> "443"
                    else -> "8899"
                },
        )
    }
    var profile by remember(kind) {
        mutableStateOf(SolarmanLocalProtocol.PROFILE_DEYE_MICRO)
    }
    var loggerSerial by remember(kind) { mutableStateOf("") }
    var declaredModel by remember(kind) { mutableStateOf("") }
    var appId by remember(kind) { mutableStateOf("") }
    var appSecret by remember(kind) { mutableStateOf("") }
    var email by remember(kind) { mutableStateOf("") }
    var password by remember(kind) { mutableStateOf("") }
    var orgId by remember(kind) { mutableStateOf("") }
    var enphaseToken by remember(kind) { mutableStateOf("") }
    var roleMode by remember(kind) { mutableStateOf(PvRoleMode.DISPLAY_ONLY) }
    var transport by remember(kind) {
        mutableStateOf(
            if (kind == PvSourceKind.DEYE_SOLARMAN) {
                PvTransportMode.CLOUD
            } else {
                PvTransportMode.LOCAL
            },
        )
    }
    val isDeye = kind == PvSourceKind.SOLARMAN_LOCAL ||
        kind == PvSourceKind.DEYE_SOLARMAN
    var deyeRefreshSec by remember(kind) { mutableStateOf(30) }
    var placement by remember(kind) { mutableStateOf(PvPlacement.ROOF) }
    var placementLabel by remember(kind) { mutableStateOf<String?>(null) }
    // Identifiant stable pendant toute la saisie : le test de détection
    // et l'enregistrement portent sur la même source.
    val sourceId = remember(kind) {
        kind.name.lowercase() + "_" + System.currentTimeMillis().toString(36)
    }

    fun build(): Pair<PvSourceConfig, Map<String, String>> {
        val config = PvSourceConfig(
            sourceId = sourceId,
            kind = if (isDeye && transport == PvTransportMode.CLOUD) {
                PvSourceKind.DEYE_SOLARMAN
            } else if (isDeye) {
                PvSourceKind.SOLARMAN_LOCAL
            } else {
                kind
            },
            transportMode = if (isDeye) transport else null,
            label = label.ifBlank { kind.label },
            roleMode = roleMode,
            placement = placement,
            placementLabel = placementLabel,
            host = host.trim().ifBlank { null },
            port = port.toIntOrNull()?.coerceIn(1, 65535)
                ?: when {
                    isDeye -> 8899
                    kind == PvSourceKind.HOYMILES_WIFI -> 10081
                    kind == PvSourceKind.ENPHASE_LOCAL -> 443
                    else -> 80
                },
            profile = if (isDeye) profile else null,
            deyeRefreshSec = deyeRefreshSec,
            declaredModel = declaredModel.trim().ifBlank { null },
        )
        val secrets = when {
            isDeye -> mapOf(
                "loggerSerial" to loggerSerial.filter { it.isDigit() },
                "appId" to appId.trim(),
                "appSecret" to appSecret.trim(),
                "email" to email.trim(),
                "password" to password,
                "orgId" to orgId.trim(),
            )
            kind == PvSourceKind.ENPHASE_LOCAL -> mapOf(
                "email" to email.trim(),
                "password" to password,
                "token" to enphaseToken.trim(),
            )
            // Hoymiles WiFi local : aucun login, aucun secret.
            kind == PvSourceKind.HOYMILES_WIFI -> emptyMap()
            else -> mapOf(
                "username" to "admin",
                "password" to password,
            )
        }
        return config to secrets
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            kind.label,
            style = MaterialTheme.typography.titleSmall,
            color = IsyColors.TextPrimary,
        )
        Text(
            kind.help,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        PvTextField("Nom de la source", label) { label = it }
        if (isDeye) {
            Text(
                "Voie de lecture (même micro-onduleur)",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PvTransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = transport == mode,
                        onClick = { transport = mode },
                        label = { ButtonLabel(mode.label, compact = true) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IsyColors.Accent,
                            selectedLabelColor = IsyColors.Background,
                        ),
                    )
                }
            }
            Text(
                transport.help,
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
            Text(
                "En toute honnêteté : il n'existe pas d'accès " +
                    "officiel Solarman ou Deye par simple login et " +
                    "mot de passe. Les API officielles exigent en " +
                    "plus un appId et un appSecret personnels. " +
                    "Réutiliser ceux extraits de l'application " +
                    "mobile serait fragile et contraire aux " +
                    "conditions d'utilisation : cette application " +
                    "ne le fera pas.",
                style = MaterialTheme.typography.bodySmall,
                color = IsyColors.TextSecondary,
            )
        }
        if (isDeye && transport != PvTransportMode.CLOUD) {
                Text(
                    "Comme dans Home Assistant : adresse IP du logger " +
                        "Solarman sur votre réseau local (même Wi-Fi " +
                        "que le téléphone), port 8899, profil du " +
                        "micro-onduleur. Aucun compte, aucun cloud, " +
                        "lecture seule. Le numéro de série du logger " +
                        "est découvert automatiquement ; ne le " +
                        "saisissez que si la détection échoue " +
                        "(étiquette du stick).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField(
                    "Adresse IP ou nom du logger", host,
                ) { host = it }
                PvTextField("Port", port) { port = it }
                Text(
                    "Profil",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SolarmanLocalProtocol.PROFILES.forEach { (id, name) ->
                        FilterChip(
                            selected = profile == id,
                            onClick = { profile = id },
                            label = { ButtonLabel(name, compact = true) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IsyColors.Accent,
                                selectedLabelColor = IsyColors.Background,
                            ),
                        )
                    }
                }
                PvTextField(
                    "Modèle exact (étiquette, ex. SUN-M80G3)",
                    declaredModel,
                ) { declaredModel = it }
                Text(
                    "Au test et à l'enregistrement, les profils " +
                        "connus sont essayés automatiquement en " +
                        "lecture seule, un par un : le premier qui " +
                        "répond est retenu et nommé. Si aucun ne " +
                        "répond, la source n'est pas enregistrée.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField(
                    "N° de série du logger (avancé, si détection KO)",
                    loggerSerial,
                ) { loggerSerial = it }
                if (state.settings.expertMode) {
                    DeyeRefreshSelector(
                        selectedSec = deyeRefreshSec,
                        onSelect = { deyeRefreshSec = it },
                    )
                }
        }
        if (isDeye && transport != PvTransportMode.LOCAL) {
                Text(
                    "Cloud Solarman : login et mot de passe de " +
                        "votre compte, rien d'autre dans ce " +
                        "formulaire. Ils restent chiffrés dans " +
                        "l'application, sur ce téléphone, et ne " +
                        "sont envoyés qu'au cloud Solarman. " +
                        "Lecture seule, au plus toutes les " +
                        "5 minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField("Login Solarman (email)", email) { email = it }
                PvTextField(
                    "Mot de passe Solarman", password, password = true,
                ) { password = it }
                if (state.settings.expertMode) {
                    Text(
                        "Expert — API officielle Solarman : " +
                            "Solarman impose en plus un appId et " +
                            "un appSecret personnels, délivrés " +
                            "sur demande à service@solarmanpv.com " +
                            "(activation OpenAPI, centre " +
                            "international ; orgId en plus pour " +
                            "les comptes Business). Sans eux, " +
                            "Solarman refuse la connexion cloud : " +
                            "aucun accès par simple login/mot de " +
                            "passe n'existe côté Solarman ni Deye, " +
                            "et réutiliser les identifiants de " +
                            "l'application mobile serait fragile " +
                            "et contraire à ses conditions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                    PvTextField("appId Solarman (Expert)", appId) { appId = it }
                    PvTextField(
                        "appSecret Solarman (Expert)", appSecret,
                        password = true,
                    ) { appSecret = it }
                    PvTextField(
                        "orgId (Business uniquement, sinon vide)", orgId,
                    ) { orgId = it }
                } else {
                    Text(
                        "À savoir : Solarman impose en plus des " +
                            "clés d'API personnelles (appId/" +
                            "appSecret, sur demande à " +
                            "service@solarmanpv.com) ; aucun " +
                            "accès par simple login/mot de passe " +
                            "n'existe côté Solarman ni Deye. Ces " +
                            "clés se saisissent une fois en mode " +
                            "Expert (Appareils ou Réglages), " +
                            "jamais dans ce formulaire simple. " +
                            "Sans elles, la voie Cloud affichera " +
                            "une erreur explicite et la voie " +
                            "Locale continuera de fonctionner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = IsyColors.TextSecondary,
                    )
                }
        }
        if (kind == PvSourceKind.OPENDTU) {
                Text(
                    "Voie de lecture : Local uniquement pour " +
                        "l'instant. Le cloud Hoymiles (S-Miles) " +
                        "n'est pas encore implémenté : en 5G, ce " +
                        "micro-onduleur sera injoignable et affiché " +
                        "figé avec son âge, sans valeur inventée.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Text(
                    "Adresse du boîtier OpenDTU sur votre réseau local " +
                        "(même Wi-Fi que le téléphone). Mot de passe " +
                        "uniquement si l'accès lecture seule est " +
                        "désactivé dans OpenDTU (utilisateur admin).",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField(
                    "Adresse IP ou nom (ex. 192.168.1.50)", host,
                ) { host = it }
                PvTextField("Port HTTP", port) { port = it }
                PvTextField(
                    "Mot de passe OpenDTU (si requis)", password,
                    password = true,
                ) { password = it }
        }
        if (kind == PvSourceKind.HOYMILES_WIFI) {
                Text(
                    "Micro-onduleur Hoymiles à WiFi intégré (HMS-W) " +
                        "ou DTU-WLite officiel relié en radio à vos " +
                        "micro-onduleurs, sur votre réseau local " +
                        "(même Wi-Fi que le téléphone). Aucun login, " +
                        "aucun mot de passe, aucun cloud : seule " +
                        "l'adresse locale compte, port 10081.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Text(
                    "Lecture seule, relecture toutes les ~60 s : " +
                        "le DTU impose au moins 32 s entre lectures, " +
                        "lire plus souvent peut couper son envoi " +
                        "vers le cloud Hoymiles. Aucune commande " +
                        "n'est proposée, même en mode Expert.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Text(
                    "Attention, en connaissance de cause : ce " +
                        "protocole local Hoymiles est sans " +
                        "authentification sur votre réseau " +
                        "domestique, écriture comprise côté " +
                        "appareil. Cette application ne fait que " +
                        "lire, mais tout appareil de votre réseau " +
                        "peut en principe parler au DTU : gardez " +
                        "votre Wi-Fi protégé et n'exposez jamais " +
                        "ce port sur Internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.Warning,
                )
                PvTextField(
                    "Adresse IP ou nom (HMS-W / DTU-WLite)", host,
                ) { host = it }
                PvTextField("Port (10081)", port) { port = it }
        }
        if (kind == PvSourceKind.ENPHASE_LOCAL) {
                Text(
                    "Passerelle Envoy / IQ Gateway sur votre réseau " +
                        "local (même Wi-Fi que le téléphone), " +
                        "lecture seule. Firmware 7 et plus (le cas " +
                        "actuel) : la passerelle exige un jeton " +
                        "d'accès. Deux possibilités, au choix :",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                Text(
                    "1. Login et mot de passe Enlighten (le plus " +
                        "simple) : l'application demande le jeton " +
                        "à Enphase, le conserve chiffré sur ce " +
                        "téléphone et le renouvelle " +
                        "automatiquement. Le mot de passe ne part " +
                        "que vers les serveurs Enphase, jamais " +
                        "vers la passerelle ; ensuite, la lecture " +
                        "est 100 % locale.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField("Adresse IP ou nom de la passerelle", host) {
                    host = it
                }
                PvTextField(
                    "Port (443 firmware 7+, 80 ancien firmware)", port,
                ) { port = it }
                PvTextField("Login Enlighten (email)", email) {
                    email = it
                }
                PvTextField(
                    "Mot de passe Enlighten", password,
                    password = true,
                ) { password = it }
                Text(
                    "2. Ou jeton manuel (compte avec double " +
                        "authentification, ou si vous préférez ne " +
                        "pas saisir votre mot de passe) : ouvrez " +
                        "entrez.enphaseenergy.com, connectez-vous " +
                        "avec votre compte Enphase, sélectionnez " +
                        "votre système et sa passerelle, générez " +
                        "le jeton et collez-le ci-dessous. Validité " +
                        "environ 1 an, à renouveler à la main. " +
                        "Laissez alors login et mot de passe vides.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                PvTextField(
                    "Jeton Enphase (optionnel si login saisi)",
                    enphaseToken,
                    password = true,
                ) { enphaseToken = it }
                Text(
                    "Cloud Enphase : non implémenté, en toute " +
                        "honnêteté — l'API Enlighten v4 exige un " +
                        "compte développeur, une clé API et des " +
                        "identifiants personnels, une autorisation " +
                        "OAuth, et le plan gratuit est limité à " +
                        "1 000 appels par mois (environ 1 par " +
                        "heure). Aucun accès par simple login/mot " +
                        "de passe n'existe côté cloud. En 5G, cette " +
                        "source locale sera affichée figée avec " +
                        "son âge.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
        }
        if ((isDeye && transport != PvTransportMode.CLOUD) ||
            kind == PvSourceKind.OPENDTU ||
            kind == PvSourceKind.HOYMILES_WIFI ||
            kind == PvSourceKind.ENPHASE_LOCAL
        ) {
            DiscoverySection(
                configuredHosts = state.configuredLocalHosts(),
                filterKinds = when (kind) {
                    PvSourceKind.OPENDTU -> setOf(DetectedKind.OPENDTU)
                    PvSourceKind.HOYMILES_WIFI ->
                        setOf(DetectedKind.HOYMILES_WIFI)
                    PvSourceKind.ENPHASE_LOCAL ->
                        setOf(DetectedKind.ENPHASE)
                    else -> setOf(DetectedKind.DEYE_LOGGER)
                },
                onPick = { device ->
                    host = device.ip
                    port = device.port.toString()
                    val (config, secrets) = build()
                    vm.testPvSource(config, secrets)
                },
            )
        }
        LaunchedEffect(initialHost) {
            if (initialHost != null) {
                val (config, secrets) = build()
                vm.testPvSource(config, secrets)
            }
        }
        PlacementPicker(
            placement = placement,
            label = placementLabel,
            onChange = { p, l -> placement = p; placementLabel = l },
        )
        Text(
            "Rôle dans les totaux",
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PvRoleMode.entries.forEach { mode ->
                FilterChip(
                    selected = roleMode == mode,
                    onClick = { roleMode = mode },
                    label = {
                        ButtonLabel(
                            mode.labelFor(
                                fr.sos82.isycloudbuddy.domain.placementDisplay(placement, placementLabel),
                            ),
                            compact = true,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IsyColors.Accent,
                        selectedLabelColor = IsyColors.Background,
                    ),
                )
            }
        }
        Text(
            roleMode.help,
            style = MaterialTheme.typography.bodySmall,
            color = IsyColors.TextSecondary,
        )
        // Détection : micro-onduleurs trouvés par le test, avant tout
        // enregistrement (aucune découverte automatique promise).
        state.pvTestData?.takeIf { it.kind == kind }?.let { detected ->
            Text(
                "Détectés : ${detected.inverters.size} micro-onduleur(s) · " +
                    formatPowerAbsW(detected.totalPowerW),
                style = MaterialTheme.typography.titleSmall,
                color = IsyColors.AccentGreen,
            )
            detected.inverters.forEach { inverter ->
                SensorRow(inverter.name, formatPowerAbsW(inverter.powerW))
                Text(
                    listOfNotNull(
                        inverter.model,
                        inverter.serial?.let { "série …" + it.takeLast(4) },
                        "jour " + formatEnergyKwh(inverter.yieldDayKwh),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
            }
        }
        if (state.settings.expertMode) {
            state.pvProbeDiagnostic?.let { diagnostic ->
                val clipboard = LocalClipboardManager.current
                Text(
                    diagnostic,
                    style = MaterialTheme.typography.bodySmall,
                    color = IsyColors.TextSecondary,
                )
                GhostButton(
                    text = "Copier le diagnostic",
                    compact = true,
                    onClick = {
                        clipboard.setText(AnnotatedString(diagnostic))
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                text = if (state.pvBusy) "Détection…" else "Tester / détecter",
                compact = true,
                enabled = !state.pvBusy,
                onClick = {
                    val (config, secrets) = build()
                    vm.testPvSource(config, secrets)
                },
                modifier = Modifier.weight(1f),
            )
            AccentButton(
                text = "Enregistrer",
                compact = true,
                enabled = !state.pvBusy,
                onClick = {
                    val (config, secrets) = build()
                    vm.savePvSource(config, secrets, onSaved = onDone)
                },
                modifier = Modifier.weight(1f),
            )
        }
        GhostButton(
            text = "Annuler",
            compact = true,
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PvTextField(
    label: String,
    value: String,
    password: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        visualTransformation = if (password) {
            PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) {
                KeyboardType.Password
            } else {
                KeyboardType.Text
            },
        ),
        modifier = Modifier.fillMaxWidth(),
        colors = extraFieldColors(),
    )
}
