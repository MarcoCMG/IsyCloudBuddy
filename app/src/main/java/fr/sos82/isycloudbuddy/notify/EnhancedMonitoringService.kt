package fr.sos82.isycloudbuddy.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import fr.sos82.isycloudbuddy.MainActivity
import fr.sos82.isycloudbuddy.R
import fr.sos82.isycloudbuddy.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Surveillance renforcée optionnelle (v0.3.15), désactivée par
 * défaut, démarrée uniquement sur action de l'utilisateur
 * (Réglages → Notifications), arrêt depuis les Réglages ou
 * depuis la notification persistante.
 *
 * Type de service : specialUse. dataSync est plafonné par
 * Android 15 à 6 h cumulées par 24 h, incompatible avec une
 * surveillance continue choisie par l'utilisateur ; aucun type
 * standard ne couvre « surveiller son installation énergétique
 * locale et alerter ». Sous-type déclaré dans le manifeste,
 * justification dans le guide et PRIVACY.md, déclaration Play
 * Console à prévoir à la publication.
 *
 * Cadences : sources locales relues chaque minute (Deye local
 * reste à son rythme prudent via ses propres délais), cloud
 * Isypower uniquement à la cadence réglée (~3 min par défaut),
 * jamais plus vite. Anti-spam inchangé (transitions). Démo
 * exclue : sans compte ni mode sans compte, le service s'arrête.
 */
class EnhancedMonitoringService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            scope.launch {
                val store = SecureStore(applicationContext)
                val settings = store.loadNotificationSettings()
                store.saveNotificationSettings(
                    settings.copy(enhancedMonitoring = false),
                )
                // L'arrêt depuis la notification coupe aussi le
                // mode tablette du planificateur (v0.3.28).
                val planner = store.loadPlannerState()
                if (planner.tabletMode) {
                    store.savePlannerState(
                        planner.copy(tabletMode = false),
                    )
                }
                stopSelf()
            }
            return START_NOT_STICKY
        }
        startForegroundCompat(
            tablet = intent?.getBooleanExtra(EXTRA_TABLET, false)
                ?: false,
        )
        if (loop?.isActive != true) {
            loop = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    private suspend fun runLoop() {
        val store = SecureStore(applicationContext)
        var lastCloudMs = 0L
        while (true) {
            val settings = store.loadNotificationSettings()
            val hasAccount = store.loadCredentials() != null
            val standalone = !hasAccount && store.loadStandalone()
            // Deux raisons de rester actif, toutes deux choisies
            // par l'utilisateur : surveillance renforcée, ou
            // mode tablette du planificateur (v0.3.28, compte
            // requis car les commandes passent par le cloud).
            val monitoring = settings.enabled &&
                settings.enhancedMonitoring
            val tablet = hasAccount &&
                store.loadPlannerState().tabletMode
            if ((!monitoring && !tablet) ||
                (!hasAccount && !standalone)
            ) {
                stopSelf()
                return
            }
            val now = System.currentTimeMillis()
            val cloudDue = now - lastCloudMs >=
                store.loadRefreshMinutes().coerceAtLeast(3) * 60_000L
            try {
                BackgroundSync.syncOnce(
                    applicationContext,
                    includeCloud = cloudDue || !hasAccount,
                )
                if (cloudDue) lastCloudMs = now
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    throw e
                }
                // Réseau momentanément absent : on réessaiera au
                // cycle suivant, sans alerte inventée.
            }
            delay(60_000L)
        }
    }

    private fun startForegroundCompat(tablet: Boolean = false) {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Surveillance renforcée",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description =
                        "Surveillance énergétique en continu, " +
                        "à votre demande"
                },
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, EnhancedMonitoringService::class.java)
                .setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(
                if (tablet) {
                    "Planification batteries active"
                } else {
                    "Surveillance renforcée active"
                },
            )
            .setContentText(
                if (tablet) {
                    "Mode tablette : vos règles sont évaluées " +
                        "en continu. Touchez pour ouvrir, ou " +
                        "arrêtez ici."
                } else {
                    "Alertes quasi immédiates. Touchez pour " +
                        "ouvrir, ou arrêtez ici."
                },
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Arrêter", stopIntent)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP =
            "fr.sos82.isycloudbuddy.STOP_ENHANCED_MONITORING"
        const val EXTRA_TABLET = "tablet_mode"
        private const val CHANNEL_ID = "isy_surveillance"
        private const val NOTIFICATION_ID = 4715

        fun start(context: Context, tablet: Boolean = false) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, EnhancedMonitoringService::class.java)
                    .putExtra(EXTRA_TABLET, tablet),
            )
        }

        fun stop(context: Context) {
            context.stopService(
                Intent(context, EnhancedMonitoringService::class.java),
            )
        }
    }
}

/**
 * Reprise après redémarrage (v0.3.28) :
 * - planificateur : règles réarmées (alarme exacte / filet),
 *   état actuel évalué, échéance manquée pendant l'arrêt
 *   journalisée sans action rétroactive ;
 * - surveillance renforcée / mode tablette : service relancé
 *   seulement si l'utilisateur les avait activés. Android
 *   restreint le démarrage de services de premier plan depuis
 *   l'arrière-plan : si le système refuse, reprise à la
 *   prochaine ouverture (réglage conservé, dit dans le guide).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = SecureStore(context)
                val settings = store.loadNotificationSettings()
                val hasAccount = store.loadCredentials() != null
                val usable = hasAccount || store.loadStandalone()
                val planner = store.loadPlannerState()
                if (hasAccount &&
                    (planner.hasEnabledRules ||
                        planner.applied.isNotEmpty())
                ) {
                    try {
                        BackgroundSync.syncOnce(context)
                    } catch (e: Exception) {
                        // Réseau pas encore prêt au démarrage :
                        // réarmer au moins la prochaine échéance,
                        // le filet périodique évaluera ensuite.
                        try {
                            BatteryPlannerExecutor.scheduleNext(
                                context,
                                store.loadPlannerState(),
                                store,
                            )
                        } catch (ignored: Exception) {
                            // Rien de plus à faire ici.
                        }
                    }
                    RefreshWorker.updateSchedule(context)
                }
                val monitoring = settings.enabled &&
                    settings.enhancedMonitoring && usable
                val tablet = hasAccount && planner.tabletMode
                if (monitoring || tablet) {
                    try {
                        EnhancedMonitoringService.start(
                            context, tablet = tablet && !monitoring,
                        )
                    } catch (e: Exception) {
                        // Refus Android (démarrage arrière-plan) :
                        // reprise à l'ouverture, dit dans le guide.
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
