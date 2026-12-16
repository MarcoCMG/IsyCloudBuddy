package fr.sos82.isycloudbuddy

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.sos82.isycloudbuddy.ui.App
import fr.sos82.isycloudbuddy.ui.theme.IsyCloudBuddyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Si le lancement précédent s'est terminé par un crash, afficher un
        // écran d'erreur simple (vues Android classiques, sans Compose,
        // pour rester affichable même si l'interface est en cause).
        CrashGuard.step(this, "mainactivity_oncreate")
        val crash = CrashGuard.pendingDiagnostic(this)
        if (crash != null) {
            showCrashScreen(crash)
            return
        }
        CrashGuard.step(this, "avant_setcontent")
        enableEdgeToEdge()
        setContent {
            IsyCloudBuddyTheme {
                App()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CrashGuard.step(this, "activite_visible")
    }

    private fun showCrashScreen(diagnostic: String) {
        val padding = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(Color.rgb(11, 15, 20))
        }
        layout.addView(TextView(this).apply {
            text = "L'application s'est arrêtée au lancement précédent"
            textSize = 20f
            setTextColor(Color.rgb(241, 245, 249))
        })
        layout.addView(TextView(this).apply {
            text = "\nVeuillez copier le diagnostic ci-dessous et le transmettre " +
                "au développeur : il contient la version, la version d'Android " +
                "et la trace technique de l'erreur, sans vos identifiants ni " +
                "vos données personnelles. Vous pouvez ensuite continuer : " +
                "si l'erreur se reproduit, cet écran réapparaîtra.\n"
            textSize = 15f
            setTextColor(Color.rgb(148, 163, 184))
        })
        layout.addView(Button(this).apply {
            text = "Copier le diagnostic"
            setOnClickListener {
                val clipboard =
                    getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("Diagnostic IsyCloudBuddy", diagnostic)
                )
                Toast.makeText(
                    this@MainActivity, "Diagnostic copié", Toast.LENGTH_SHORT
                ).show()
            }
        })
        layout.addView(Button(this).apply {
            text = "Continuer"
            setOnClickListener {
                CrashGuard.clear(this@MainActivity)
                recreate()
            }
        })
        layout.addView(TextView(this).apply {
            text = "\n$diagnostic"
            textSize = 11f
            setTextColor(Color.rgb(100, 116, 139))
            gravity = Gravity.START
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
}
