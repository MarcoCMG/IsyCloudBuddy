package fr.sos82.isycloudbuddy.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.sos82.isycloudbuddy.MainActivity
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.domain.NotificationEvent

/**
 * Notifications locales (aucun serveur push) : canal unique « Alertes
 * IsyCloudBuddy », émises lors des rafraîchissements quand une règle
 * franchit son seuil. Permission POST_NOTIFICATIONS demandée à
 * l'activation dans les Réglages (Android 13+).
 */
object Notifications {

    const val CHANNEL_ID = "isy_alertes"

    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Alertes IsyCloudBuddy",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Batterie, appareils, Tempo rouge, borne de recharge"
                }
            )
        }
    }

    fun post(context: Context, events: List<NotificationEvent>) {
        if (events.isEmpty() || !permissionGranted(context)) return
        ensureChannel(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = NotificationManagerCompat.from(context)
        for (event in events) {
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(event.title)
                .setContentText(event.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(event.body))
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            try {
                manager.notify(event.ruleId.hashCode(), notification)
            } catch (e: SecurityException) {
                // Permission retirée entre-temps : ignorer silencieusement.
            }
        }
    }
}
