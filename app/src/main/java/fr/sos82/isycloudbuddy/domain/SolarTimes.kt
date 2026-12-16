package fr.sos82.isycloudbuddy.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Lever/coucher du soleil approchés (algorithme NOAA simplifié,
 * précision de quelques minutes, largement suffisante pour une
 * fenêtre d'alerte) depuis la position déjà configurée pour la
 * prévision solaire. Aucun appel réseau.
 */
object SolarTimes {

    /** Marge de grâce début/fin de journée pour les alertes. */
    const val GRACE_MINUTES = 30

    /** Fenêtre par défaut sans position configurée, dite dans l'app. */
    const val FALLBACK_SUNRISE_MINUTE = 7 * 60
    const val FALLBACK_SUNSET_MINUTE = 21 * 60

    /**
     * Lever et coucher en minutes depuis minuit locale, ou null
     * si le soleil ne se lève/couche pas ce jour-là à cette
     * latitude (nuit/jour polaire, hors périmètre de l'app).
     */
    fun sunriseSunsetMinutes(
        latitude: Double,
        longitude: Double,
        date: LocalDate,
        zone: ZoneId,
    ): Pair<Int, Int>? {
        val dayOfYear = date.dayOfYear
        // Déclinaison solaire approchée (degrés).
        val declination = -23.44 * cos(
            Math.toRadians(360.0 / 365.0 * (dayOfYear + 10)),
        )
        val latRad = Math.toRadians(latitude)
        val declRad = Math.toRadians(declination)
        // Angle horaire au lever/coucher, soleil à -0,833°.
        val cosHourAngle = (
            sin(Math.toRadians(-0.833)) -
                sin(latRad) * sin(declRad)
            ) / (cos(latRad) * cos(declRad))
        if (cosHourAngle !in -1.0..1.0) return null
        val hourAngleDeg = Math.toDegrees(acos(cosHourAngle))
        // Équation du temps approchée (minutes).
        val b = Math.toRadians(360.0 / 365.0 * (dayOfYear - 81))
        val equationOfTime = 9.87 * sin(2 * b) -
            7.53 * cos(b) - 1.5 * sin(b)
        // Midi solaire local (minutes) : longitude + fuseau.
        val offsetHours = zone.rules
            .getOffset(date.atTime(12, 0)).totalSeconds / 3600.0
        val solarNoon = 720.0 - 4.0 * longitude -
            equationOfTime + offsetHours * 60.0
        val sunrise = solarNoon - hourAngleDeg * 4.0
        val sunset = solarNoon + hourAngleDeg * 4.0
        return sunrise.toInt().coerceIn(0, 1439) to
            sunset.toInt().coerceIn(0, 1439)
    }

    /**
     * Sommes-nous dans la fenêtre de production attendue, marges
     * comprises ? [sunriseMinute]/[sunsetMinute] null = repli
     * horaire par défaut [FALLBACK_SUNRISE_MINUTE] –
     * [FALLBACK_SUNSET_MINUTE], affiché dans les Réglages.
     */
    fun inProductionWindow(
        minuteOfDay: Int,
        sunriseMinute: Int?,
        sunsetMinute: Int?,
        graceMinutes: Int = GRACE_MINUTES,
    ): Boolean {
        val start = (sunriseMinute ?: FALLBACK_SUNRISE_MINUTE) +
            graceMinutes
        val end = (sunsetMinute ?: FALLBACK_SUNSET_MINUTE) -
            graceMinutes
        return minuteOfDay in start..end
    }
}
