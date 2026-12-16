package fr.sos82.isycloudbuddy

import android.content.Context
import android.os.Build
import fr.sos82.isycloudbuddy.domain.StartupJournal
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Filet de sécurité anti-crash muet.
 *
 * v0.1.1 : handler installé dans Application.onCreate — trop tard si le
 * crash survient dans un ContentProvider (androidx.startup/EmojiCompat
 * tournent AVANT Application.onCreate) : aucun diagnostic n'était écrit.
 * v0.1.2 : handler installé par [CrashGuardProvider], un ContentProvider
 * à initOrder élevé qui s'exécute avant androidx.startup, plus un journal
 * des étapes de démarrage. Au lancement suivant, un écran d'erreur simple
 * propose de copier le diagnostic (version, Android, étapes atteintes,
 * trace tronquée — aucun identifiant, aucun mot de passe, aucune donnée
 * personnelle) au lieu de fermer l'application sans explication.
 */
object CrashGuard {

    private const val CRASH_FILE = "crash_last.txt"
    private const val JOURNAL_FILE = "startup_journal.txt"
    private const val PREVIOUS_JOURNAL_FILE = "startup_previous.txt"
    private const val MAX_TRACE_CHARS = 6000
    const val STEP_INTERFACE = StartupJournal.STEP_INTERFACE

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        rotateJournal(appContext)
        // Version en tête du journal : une mise à jour entre deux
        // lancements ne doit jamais être prise pour une interruption.
        step(appContext, StartupJournal.versionLine(BuildConfig.VERSION_CODE))
        step(appContext, "crashguard_installe")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
                    .toString().take(MAX_TRACE_CHARS)
                val journal = readFile(appContext, JOURNAL_FILE) ?: "(journal vide)"
                val text = buildString {
                    appendLine("IsyCloudBuddy ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    appendLine("Fil : ${thread.name}")
                    appendLine("Étapes de démarrage atteintes :")
                    appendLine(journal)
                    appendLine(trace)
                }
                File(appContext.filesDir, CRASH_FILE).writeText(text)
            } catch (_: Exception) {
                // Ne jamais masquer le crash d'origine.
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Note une étape de démarrage dans le journal (écriture synchrone). */
    fun step(context: Context, name: String) {
        try {
            File(context.applicationContext.filesDir, JOURNAL_FILE)
                .appendText("$name\n")
        } catch (_: Exception) {
            // Le journal ne doit jamais faire planter le démarrage.
        }
    }

    private fun rotateJournal(context: Context) {
        try {
            val journal = File(context.filesDir, JOURNAL_FILE)
            val previous = File(context.filesDir, PREVIOUS_JOURNAL_FILE)
            if (journal.exists()) {
                previous.writeText(journal.readText())
                journal.delete()
            }
        } catch (_: Exception) {
            // Idem.
        }
    }

    private fun readFile(context: Context, name: String): String? {
        val file = File(context.filesDir, name)
        return try {
            if (file.exists()) file.readText().takeIf { it.isNotBlank() } else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Diagnostic à afficher au lancement : trace du crash précédent, ou,
     * à défaut, journal du lancement précédent seulement s'il s'agit
     * d'un vrai lancement d'interface de la même version interrompu
     * avant la première composition (voir [StartupJournal] : un
     * processus d'arrière-plan — widget, alarme, boot — ou une mise
     * à jour entre-temps ne déclenchent aucune alerte).
     */
    fun pendingDiagnostic(context: Context): String? {
        readFile(context, CRASH_FILE)?.let { return it }
        val previous = readFile(context, PREVIOUS_JOURNAL_FILE) ?: return null
        if (!StartupJournal.shouldAlert(previous, BuildConfig.VERSION_CODE)) {
            return null
        }
        return buildString {
            appendLine("IsyCloudBuddy ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Le lancement précédent s'est interrompu avant l'affichage")
            appendLine("de l'interface, sans trace d'erreur enregistrée.")
            appendLine("Étapes de démarrage atteintes :")
            appendLine(previous)
        }
    }

    fun clear(context: Context) {
        try {
            File(context.filesDir, CRASH_FILE).delete()
            File(context.filesDir, PREVIOUS_JOURNAL_FILE).delete()
        } catch (_: Exception) {
            // Rien à faire.
        }
    }
}
