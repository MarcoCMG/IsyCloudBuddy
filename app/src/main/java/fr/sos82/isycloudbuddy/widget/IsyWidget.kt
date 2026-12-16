package fr.sos82.isycloudbuddy.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import fr.sos82.isycloudbuddy.MainActivity
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.Snapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Widget écran d'accueil (AppWidget classique RemoteViews) : dernier
 * instantané persisté localement à chaque rafraîchissement réussi,
 * application ouverte ou en arrière-plan. Toucher le widget ouvre
 * l'application. Aucune donnée ne quitte le téléphone.
 */
object WidgetData {
    private const val PREFS = "isy_widget"

    fun save(context: Context, snapshot: Snapshot, stationId: Long?) {
        val station = snapshot.stations.firstOrNull { it.stationId == stationId }
            ?: snapshot.stations.firstOrNull() ?: return
        val live = station.live
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("station", station.name)
            .putBoolean("demo", snapshot.demo)
            .putLong("updated_ms", snapshot.fetchedAtMs)
            .putFloat("pv_w", (live.totalPvPowerW ?: Float.NaN.toDouble()).toFloat())
            .putFloat("house_w", (live.consumptionW ?: Float.NaN.toDouble()).toFloat())
            .putFloat("grid_w", (live.gridPowerW ?: Float.NaN.toDouble()).toFloat())
            .putFloat(
                    "soc",
                    if (station.devices.any { it.isBattery }) {
                        (live.batterySocPercent
                            ?: Float.NaN.toDouble()).toFloat()
                    } else {
                        Float.NaN
                    },
                )
            .putFloat(
                    "ev_w",
                    if (station.devices.any { it.isEvse }) {
                        (live.evPowerW
                            ?: Float.NaN.toDouble()).toFloat()
                    } else {
                        Float.NaN
                    },
                )
            .apply()
        IsyWidgetProvider.updateAll(context)
    }

    fun hasWidget(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, IsyWidgetProvider::class.java)
        )
        return ids.isNotEmpty()
    }

    internal fun read(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class IsyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, IsyWidgetProvider::class.java)
            )
            for (id in ids) {
                manager.updateAppWidget(id, buildViews(context))
            }
        }

        private fun power(value: Float): String = when {
            value.isNaN() -> "—"
            abs(value) >= 1000f ->
                String.format(Locale.FRANCE, "%.1f kW", abs(value) / 1000f)
            else -> String.format(Locale.FRANCE, "%.0f W", abs(value))
        }

        private fun buildViews(context: Context): RemoteViews {
            val prefs = WidgetData.read(context)
            val views = RemoteViews(context.packageName, R.layout.widget_isy)
            val demo = prefs.getBoolean("demo", false)
            val station = prefs.getString("station", null)
            views.setTextViewText(
                R.id.widget_title,
                when {
                    station == null -> "IsyCloudBuddy"
                    demo -> "$station · démo"
                    else -> station
                },
            )
            views.setTextViewText(R.id.widget_pv, power(prefs.getFloat("pv_w", Float.NaN)))
            views.setTextViewText(
                R.id.widget_house, power(prefs.getFloat("house_w", Float.NaN)),
            )
            val grid = prefs.getFloat("grid_w", Float.NaN)
            views.setTextViewText(
                R.id.widget_grid_label,
                when {
                    grid.isNaN() -> "Réseau"
                    grid > 5f -> "Réseau · import"
                    grid < -5f -> "Réseau · export"
                    else -> "Réseau · équilibré"
                },
            )
            views.setTextViewText(R.id.widget_grid, power(grid))
            val soc = prefs.getFloat("soc", Float.NaN)
            // Batterie absente : aucun bloc, aucune mention.
            views.setViewVisibility(
                R.id.widget_battery_block,
                if (soc.isNaN()) android.view.View.GONE
                else android.view.View.VISIBLE,
            )
            views.setTextViewText(
                R.id.widget_soc,
                if (soc.isNaN()) "—" else String.format(Locale.FRANCE, "%.0f %%", soc),
            )
            val ev = prefs.getFloat("ev_w", Float.NaN)
            views.setTextViewText(
                R.id.widget_ev,
                if (ev.isNaN()) "" else "Borne ${power(ev)}",
            )
            val updatedMs = prefs.getLong("updated_ms", 0L)
            views.setTextViewText(
                R.id.widget_updated,
                if (updatedMs > 0) {
                    "Mis à jour à " +
                        SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(updatedMs))
                } else {
                    "Ouvrez l'application pour synchroniser"
                },
            )
            val openIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)
            return views
        }
    }
}
