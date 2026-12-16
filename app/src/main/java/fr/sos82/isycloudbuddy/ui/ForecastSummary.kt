package fr.sos82.isycloudbuddy.ui

import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.PanelFieldConfig
import fr.sos82.isycloudbuddy.domain.PanelFieldId
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.forecastFieldDays
import fr.sos82.isycloudbuddy.domain.forecastTotalDays
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Résumé de prévision pour le bandeau du Hero : estimé aujourd'hui et
 * demain (total des champs), pic du jour et son heure, détail toit/sol
 * quand la configuration par champ existe, mini-courbe des prochaines
 * heures. Null si la prévision n'est pas configurée ou pas encore
 * récupérée : le Hero affiche alors une invitation discrète.
 */
data class HeroForecast(
    val todayKwh: Double,
    val tomorrowKwh: Double?,
    val peakPowerW: Double,
    val peakHourLabel: String?,
    val roofTodayKwh: Double?,
    val groundTodayKwh: Double?,
    /** Puissances prévues des prochaines heures (mini-courbe). */
    val nextHoursPowerW: List<Double>,
    val demo: Boolean,
)

fun heroForecastSummary(
    forecast: ForecastData?,
    settings: ForecastSettings,
    station: Station,
    demo: Boolean,
): HeroForecast? {
    if (forecast == null || forecast.hours.isEmpty() && forecast.fieldHours.isEmpty()) {
        return null
    }
    if (!demo && !settings.isConfigured) return null
    val zone = ZoneId.systemDefault()
    val effective = if (demo) {
        // Démo : deux champs fictifs 4 kWc toit + 2 kWc sol.
        settings.copy(
            fieldsConfigured = true,
            roofField = PanelFieldConfig(present = true, peakKwp = 4.0),
            groundField = PanelFieldConfig(present = true, peakKwp = 2.0),
            lossesPercent = 14.0,
        )
    } else {
        settings
    }
    val totalDays = forecastTotalDays(
        forecast, effective, station.installedCapacityW, zone,
    )
    val today = LocalDate.now(zone)
    val todayForecast = totalDays.firstOrNull { it.date == today } ?: return null
    val tomorrowForecast = totalDays.firstOrNull { it.date == today.plusDays(1) }
    val byField = forecastFieldDays(
        forecast, effective, station.installedCapacityW, zone,
    )
    fun fieldToday(id: PanelFieldId): Double? =
        if (effective.fieldsConfigured) {
            byField[id]?.firstOrNull { it.date == today }?.energyKwh
        } else {
            null
        }
    val nowHour = Instant.now().atZone(zone).hour
    val nextHours = (0..5).map { offset ->
        val hour = nowHour + offset
        if (hour < 24) {
            todayForecast.hourlyPowerW[hour] ?: 0.0
        } else {
            tomorrowForecast?.hourlyPowerW[hour - 24] ?: 0.0
        }
    }
    return HeroForecast(
        todayKwh = todayForecast.energyKwh,
        tomorrowKwh = tomorrowForecast?.energyKwh,
        peakPowerW = todayForecast.peakPowerW,
        peakHourLabel = todayForecast.peakAtMs?.let {
            Instant.ofEpochMilli(it).atZone(zone)
                .format(DateTimeFormatter.ofPattern("HH:mm"))
        },
        roofTodayKwh = fieldToday(PanelFieldId.ROOF),
        groundTodayKwh = fieldToday(PanelFieldId.GROUND),
        nextHoursPowerW = nextHours,
        demo = forecast.demo,
    )
}
