package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.deleteSourceSummary
import fr.sos82.isycloudbuddy.domain.deleteSourceTitle
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.74-dev : suppression de source trouvable et
 * confirmée. La confirmation nomme la source visée pour
 * ne pas effacer la bonne parmi des doublons.
 */
class V0374Test {

    @Test
    fun confirmationNommeLaSource() {
        assertTrue(
            deleteSourceTitle("Deye local")
                .contains("Deye local"),
        )
        val summary = deleteSourceSummary(
            "Deye local", "Deye · Solarman local",
        )
        assertTrue(summary.contains("Deye local"))
        assertTrue(summary.contains("Solarman local"))
        assertTrue(summary.contains("identifiants chiffrés"))
        assertTrue(summary.contains("effacés"))
    }

    @Test
    fun doublonsDistinguables() {
        // Trois Deye en double : chaque confirmation porte
        // le nom exact du bloc touché.
        val a = deleteSourceTitle("Deye local")
        val b = deleteSourceTitle("Deye local 2")
        assertTrue(a != b)
        assertTrue(b.contains("Deye local 2"))
    }

    @Test
    fun nomVideSansCrash() {
        assertTrue(
            deleteSourceTitle("").contains("cette source"),
        )
        assertTrue(
            deleteSourceSummary("", "Compteur Shelly")
                .contains("Compteur Shelly"),
        )
    }
}
