package fr.sos82.isycloudbuddy.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min
import kotlinx.serialization.Serializable

/**
 * Prévision de production photovoltaïque depuis l'irradiance prévue.
 *
 * Modèle volontairement simple et affiché comme estimation :
 *   puissance prévue (W) = GTI (W/m²) / 1000 × puissance crête (Wc)
 *                          × (1 − pertes)
 *   énergie d'une heure  = puissance moyenne de l'heure × 1 h
 * Open-Meteo fournit `global_tilted_irradiance` en moyenne de l'heure
 * précédente (W/m²) pour l'inclinaison/orientation choisies : l'énergie
 * horaire est donc directement GTI/1000 × kWc × (1 − pertes) kWh.
 * La puissance est plafonnée à la puissance crête (onduleur).
 * Exemple : GTI 800 W/m², 6 kWc, pertes 14 % → 800/1000×6×0,86
 * = 4,128 kWh sur l'heure, pic 4 128 W.
 */

/** Champs de panneaux configurables (extensible : toit, sol/Titan…). */
enum class PanelFieldId(val label: String) {
    ROOF("Toit (micro-onduleurs)"),
    GROUND("Sol (panneaux Titan)"),
}

/**
 * Configuration d'un champ de panneaux, déclarée par l'utilisateur pour
 * correspondre à la réalité de son installation : présent ou absent,
 * puissance crête, orientation boussole, inclinaison, pertes propres
 * (null = pertes globales). Un champ décoché est exclu de la
 * prévision et retiré de l'Accueil (v0.3.53-dev, retour testeur :
 * le réglage fait foi pour l'affichage, même si une production est
 * mesurée ; le total PV reste le total réel, part masquée signalée
 * génériquement, voir HeroPvDisplay).
 */
@Serializable
data class PanelFieldConfig(
    val present: Boolean = true,
    val peakKwp: Double = 0.0,
    val tiltDeg: Double = 30.0,
    /** Orientation boussole : 180 = plein sud, 90 = est, 270 = ouest. */
    val orientationDeg: Double = 180.0,
    /** Pertes propres au champ, % ; null = pertes globales. */
    val lossesPercent: Double? = null,
) {
    val openMeteoAzimuth: Double get() = orientationDeg - 180.0
    val isActive: Boolean get() = present && peakKwp > 0
}

/**
 * Séparation production toit/sol (v0.3.61-dev) : par appareil
 * (existant, précis) ou partage simple au prorata des kWc
 * déclarés pour un même appareil toit+sol, libellé estimé.
 */
@Serializable
enum class RoofGroundSplitMode(val label: String) {
    PER_DEVICE("Par appareil (précis)"),
    SIMPLE_PRORATA("Partage simple (estimé)"),
}

@Serializable
data class ForecastSettings(
    val enabled: Boolean = false,
    /** Libellé du lieu choisi (ville), affiché dans les Réglages. */
    val placeLabel: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Puissance crête installée, kWc. Par défaut, celle déclarée dans
     *  la station (`installedCapacity`) ; [peakKwpManual] passe à vrai dès
     *  que l'utilisateur saisit sa propre valeur, alors prioritaire. */
    val peakKwp: Double = 6.0,
    val peakKwpManual: Boolean = false,
    /** Inclinaison des panneaux, degrés (0 = horizontal). */
    val tiltDeg: Double = 30.0,
    /** Orientation boussole : 180 = plein sud, 90 = est, 270 = ouest. */
    val orientationDeg: Double = 180.0,
    /** Pertes système (onduleur, câbles, température, salissures), %. */
    val lossesPercent: Double = 14.0,
    /**
     * Configuration par champ de panneaux (v0.2.2). Tant que
     * [fieldsConfigured] est faux, la prévision garde l'ancien modèle
     * à un seul champ (migration sans perte depuis le réglage unique
     * ci-dessus) et l'app invite discrètement à déclarer la répartition
     * toit/sol. Dès l'enregistrement du setup, le calcul se fait champ
     * par champ et la somme fait le total.
     */
    val fieldsConfigured: Boolean = false,
    val roofField: PanelFieldConfig = PanelFieldConfig(),
    val groundField: PanelFieldConfig = PanelFieldConfig(),
    /** Défaut = comportement actuel, par appareil. */
    val splitMode: RoofGroundSplitMode =
        RoofGroundSplitMode.PER_DEVICE,
) {
    val isConfigured: Boolean
        get() = enabled && latitude != null && longitude != null &&
            if (fieldsConfigured) {
                roofField.isActive || groundField.isActive
            } else {
                peakKwp > 0
            }

    /** Azimut au format Open-Meteo : 0 = sud, −90 = est, +90 = ouest. */
    val openMeteoAzimuth: Double get() = orientationDeg - 180.0

    /** kWc effectif : saisie manuelle si elle existe, sinon capacité
     *  déclarée dans la station (W → kWc), sinon la valeur stockée. */
    fun effectivePeakKwp(stationCapacityW: Double?): Double =
        if (peakKwpManual) peakKwp
        else stationCapacityW?.takeIf { it > 0 }?.div(1000.0) ?: peakKwp

    /** Copie avec le kWc effectif, pour le calcul de prévision. */
    fun withEffectivePeak(stationCapacityW: Double?): ForecastSettings =
        copy(peakKwp = effectivePeakKwp(stationCapacityW))

    fun field(id: PanelFieldId): PanelFieldConfig = when (id) {
        PanelFieldId.ROOF -> roofField
        PanelFieldId.GROUND -> groundField
    }

    /** Somme des kWc des champs présents (contrôle vs station). */
    fun configuredTotalKwp(): Double =
        listOf(roofField, groundField).filter { it.present }.sumOf { it.peakKwp }

    /**
     * Champs actifs pour le calcul : configuration par champ si elle a
     * été enregistrée, sinon l'ancien modèle unique (un pseudo-champ
     * toit au kWc effectif, inclinaison/orientation historiques).
     */
    fun effectiveFields(
        stationCapacityW: Double?,
    ): List<Pair<PanelFieldId, PanelFieldConfig>> =
        if (fieldsConfigured) {
            PanelFieldId.entries
                .map { it to field(it) }
                .filter { (_, config) -> config.isActive }
        } else {
            listOf(
                PanelFieldId.ROOF to PanelFieldConfig(
                    present = true,
                    peakKwp = effectivePeakKwp(stationCapacityW),
                    tiltDeg = tiltDeg,
                    orientationDeg = orientationDeg,
                ),
            )
        }

    /**
     * Brouillon de setup pré-rempli sans perte : le toit hérite de
     * l'ancien réglage unique (kWc effectif, inclinaison, orientation),
     * le sol est proposé présent si le cloud mesure des panneaux Titan,
     * à 0 kWc — à l'utilisateur de répartir le total entre les champs.
     */
    fun migratedDraft(
        stationCapacityW: Double?,
        groundMeasured: Boolean,
    ): ForecastSettings = if (fieldsConfigured) this else copy(
        roofField = PanelFieldConfig(
            present = true,
            peakKwp = effectivePeakKwp(stationCapacityW),
            tiltDeg = tiltDeg,
            orientationDeg = orientationDeg,
        ),
        groundField = PanelFieldConfig(present = groundMeasured, peakKwp = 0.0),
    )
}

/**
 * Analyse une saisie décimale française : virgule ou point, espaces
 * tolérés. Retourne null si vide, illisible ou hors bornes — l'appelant
 * affiche alors un retour visuel sans écraser la saisie en cours.
 * Exemples : « 9,6 » → 9.6 ; « 9.6 » → 9.6 ; « » → null ; « abc » → null.
 */
fun parseDecimalInput(text: String, min: Double, max: Double): Double? {
    val cleaned = text.trim().replace(" ", "").replace(',', '.')
    if (cleaned.isEmpty()) return null
    val value = cleaned.toDoubleOrNull() ?: return null
    return value.takeIf { it in min..max }
}

/** Un point horaire de prévision : irradiance sur plan incliné, W/m². */
@Serializable
data class ForecastHour(
    /** Début de l'heure locale concernée (epoch ms). La valeur Open-Meteo
     *  est la moyenne de l'heure précédente : le point daté 13 h couvre
     *  12 h – 13 h ; l'appelant décale d'une heure à l'analyse. */
    val startMs: Long,
    val tiltedIrradianceWm2: Double,
    val cloudCoverPercent: Double? = null,
)

@Serializable
data class ForecastData(
    val fetchedAtMs: Long = 0L,
    val placeLabel: String? = null,
    /** Heures du modèle historique à un champ (ou du champ toit). */
    val hours: List<ForecastHour> = emptyList(),
    /** Vrai pour la prévision fictive du mode démo (aucun réseau). */
    val demo: Boolean = false,
    /**
     * Irradiance par champ de panneaux (clé = nom d'enum PanelFieldId),
     * un appel Open-Meteo par champ avec son tilt/azimuth. Vide pour les
     * caches antérieurs à la v0.2.2 : on retombe alors sur [hours].
     */
    val fieldHours: Map<String, List<ForecastHour>> = emptyMap(),
)

data class ForecastDay(
    val date: LocalDate,
    val energyKwh: Double,
    val peakPowerW: Double,
    val peakAtMs: Long?,
    /** Puissance moyenne prévue par heure (W), clé = heure locale 0..23. */
    val hourlyPowerW: Map<Int, Double>,
)

/** Puissance prévue (W) pour une irradiance donnée. */
fun forecastPowerW(
    tiltedIrradianceWm2: Double,
    peakKwp: Double,
    lossesPercent: Double,
): Double {
    if (tiltedIrradianceWm2 <= 0 || peakKwp <= 0) return 0.0
    val raw = tiltedIrradianceWm2 / 1000.0 * peakKwp * 1000.0 *
        (1.0 - lossesPercent.coerceIn(0.0, 90.0) / 100.0)
    return min(raw, peakKwp * 1000.0)
}

/** Regroupe les heures prévues par journée locale et intègre l'énergie. */
fun forecastDays(
    data: ForecastData,
    settings: ForecastSettings,
    zone: ZoneId,
): List<ForecastDay> = forecastDaysForHours(
    data.hours, settings.peakKwp, settings.lossesPercent, zone,
)

private fun forecastDaysForHours(
    allHours: List<ForecastHour>,
    peakKwp: Double,
    lossesPercent: Double,
    zone: ZoneId,
): List<ForecastDay> {
    val byDate = sortedMapOf<LocalDate, MutableList<ForecastHour>>()
    for (hour in allHours) {
        val date = Instant.ofEpochMilli(hour.startMs).atZone(zone).toLocalDate()
        byDate.getOrPut(date) { mutableListOf() } += hour
    }
    return byDate.map { (date, hours) ->
        var energyKwh = 0.0
        var peakW = 0.0
        var peakAt: Long? = null
        val hourly = sortedMapOf<Int, Double>()
        for (hour in hours.sortedBy { it.startMs }) {
            val powerW = forecastPowerW(
                hour.tiltedIrradianceWm2, peakKwp, lossesPercent,
            )
            energyKwh += powerW / 1000.0 // 1 heure
            val localHour = Instant.ofEpochMilli(hour.startMs).atZone(zone).hour
            hourly[localHour] = (hourly[localHour] ?: 0.0) + powerW
            if (powerW > peakW) {
                peakW = powerW
                peakAt = hour.startMs
            }
        }
        ForecastDay(date, energyKwh, peakW, peakAt, hourly)
    }
}

/**
 * Prévision par champ de panneaux : chaque champ actif est calculé avec
 * son irradiance propre (tilt/azimuth), sa puissance crête et ses pertes
 * (propres ou globales). Sans configuration par champ, un seul pseudo-
 * champ toit porte l'ancien modèle — le total est inchangé.
 */
fun forecastFieldDays(
    data: ForecastData,
    settings: ForecastSettings,
    stationCapacityW: Double?,
    zone: ZoneId,
): Map<PanelFieldId, List<ForecastDay>> =
    settings.effectiveFields(stationCapacityW).associate { (id, config) ->
        val hours = data.fieldHours[id.name]
            ?: if (id == PanelFieldId.ROOF) data.hours else emptyList()
        id to forecastDaysForHours(
            hours,
            config.peakKwp,
            config.lossesPercent ?: settings.lossesPercent,
            zone,
        )
    }

/**
 * Prévision totale = somme des champs, jour par jour : énergies et
 * puissances horaires additionnées, pic = maximum de la courbe sommée
 * (pas la somme des pics, qui peuvent tomber à des heures différentes).
 * Exemple testé : toit 4 kWc et sol 2 kWc sous 800 W/m², pertes 14 % →
 * 2 752 W + 1 376 W = 4 128 W, comme un champ unique de 6 kWc.
 */
fun forecastTotalDays(
    data: ForecastData,
    settings: ForecastSettings,
    stationCapacityW: Double?,
    zone: ZoneId,
): List<ForecastDay> {
    val byField = forecastFieldDays(data, settings, stationCapacityW, zone)
    val dates = byField.values.flatMap { days -> days.map { it.date } }
        .toSortedSet()
    return dates.map { date ->
        var energyKwh = 0.0
        val hourly = sortedMapOf<Int, Double>()
        val peakAtByHour = mutableMapOf<Int, Long>()
        for (days in byField.values) {
            val day = days.firstOrNull { it.date == date } ?: continue
            energyKwh += day.energyKwh
            for ((hour, powerW) in day.hourlyPowerW) {
                hourly[hour] = (hourly[hour] ?: 0.0) + powerW
            }
            // Heure de début de chaque créneau, pour dater le pic total.
            val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
            for (hour in day.hourlyPowerW.keys) {
                peakAtByHour.putIfAbsent(hour, dayStartMs + hour * 3600_000L)
            }
        }
        val peakEntry = hourly.maxByOrNull { it.value }
        ForecastDay(
            date = date,
            energyKwh = energyKwh,
            peakPowerW = peakEntry?.value ?: 0.0,
            peakAtMs = peakEntry?.let { peakAtByHour[it.key] },
            hourlyPowerW = hourly,
        )
    }
}


