package fr.sos82.isycloudbuddy.ui

import java.util.Locale
import kotlin.math.abs

/** Formatages français (virgule décimale, espace milliers). */

fun formatPowerW(watts: Double?): String {
    if (watts == null) return "—"
    val absW = abs(watts)
    return if (absW >= 1000.0) {
        String.format(Locale.FRANCE, "%.2f kW", watts / 1000.0)
    } else {
        String.format(Locale.FRANCE, "%.0f W", watts)
    }
}

/** Puissance en valeur absolue, le sens étant porté par le libellé. */
fun formatPowerAbsW(watts: Double?): String =
    if (watts == null) "—" else formatPowerW(abs(watts))

/**
 * Puissance compacte pour les pastilles du Hero : W sous 1 kW,
 * kW avec une seule décimale au-delà (virgule française).
 */
fun formatPowerCompactW(watts: Double?): String {
    if (watts == null) return "—"
    val absW = abs(watts)
    return if (absW >= 999.5) {
        String.format(Locale.FRANCE, "%.1f kW", watts / 1000.0)
    } else {
        String.format(Locale.FRANCE, "%.0f W", watts)
    }
}

fun formatEnergyKwh(kwh: Double?): String {
    if (kwh == null) return "—"
    return if (abs(kwh) >= 1000.0) {
        String.format(Locale.FRANCE, "%,.0f kWh", kwh)
    } else if (abs(kwh) >= 100.0) {
        String.format(Locale.FRANCE, "%.0f kWh", kwh)
    } else {
        String.format(Locale.FRANCE, "%.1f kWh", kwh)
    }
}

fun formatPercent(percent: Double?): String =
    if (percent == null) "—" else String.format(Locale.FRANCE, "%.0f %%", percent)

fun formatPercent1(percent: Double?): String =
    if (percent == null) "—" else String.format(Locale.FRANCE, "%.1f %%", percent)

fun formatTempC(celsius: Double?): String =
    if (celsius == null) "—" else String.format(Locale.FRANCE, "%.1f °C", celsius)

fun formatMinutes(minutes: Double?): String {
    if (minutes == null) return "—"
    val total = minutes.toInt()
    return if (total >= 60) "${total / 60} h ${String.format(Locale.FRANCE, "%02d", total % 60)}"
    else "$total min"
}

/** Numéro de série masqué : seuls les 4 derniers caractères sont montrés. */
fun maskSerial(serial: String?): String = when {
    serial.isNullOrBlank() -> "—"
    serial.length <= 4 -> "••••"
    else -> "••••${serial.takeLast(4)}"
}

/** Nombre décimal français à précision fixe (tension, courant…). */
fun formatDecimalFr(value: Double, decimals: Int): String =
    String.format(Locale.FRANCE, "%.${decimals}f", value)
