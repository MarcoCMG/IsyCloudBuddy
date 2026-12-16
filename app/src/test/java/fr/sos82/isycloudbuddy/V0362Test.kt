package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.StartupJournal
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.62 : faux diagnostic « lancement précédent interrompu » après
 * mise à jour 0.3.61-dev, étapes crashguard_installe +
 * provider_crashguard seulement. Le journal était armé par tout
 * démarrage de processus, arrière-plan compris (widget, alarme,
 * boot, WorkManager), puis pris pour un crash au lancement suivant.
 */
class V0362Test {

    private fun journal(version: Int, vararg steps: String): String =
        (listOf(StartupJournal.versionLine(version)) + steps)
            .joinToString("\n", postfix = "\n")

    @Test
    fun processusArrierePlanPasAlerte() {
        // Signature exacte du faux positif constaté, même version :
        // provider seul, écran principal jamais atteint.
        val background = journal(
            73, "crashguard_installe", "provider_crashguard",
            "application_oncreate",
        )
        assertFalse(StartupJournal.shouldAlert(background, 73))
    }

    @Test
    fun ancienFormatApresMajPasAlerte() {
        // Journal écrit par la 0.3.61 (sans ligne de version), lu par
        // la 0.3.62 après mise à jour par-dessus, y compris le
        // lancement qui a affiché l'écran de diagnostic.
        val legacy = "crashguard_installe\nprovider_crashguard\n"
        assertFalse(StartupJournal.shouldAlert(legacy, 73))
        val legacyDiagnostic =
            "crashguard_installe\nprovider_crashguard\nmainactivity_oncreate\n"
        assertFalse(StartupJournal.shouldAlert(legacyDiagnostic, 73))
    }

    @Test
    fun autreVersionPasAlerte() {
        // Mise à jour normale entre deux lancements, même interrompue
        // par l'installateur avant l'interface.
        val previousVersion = journal(
            72, "crashguard_installe", "provider_crashguard",
            "application_oncreate", "mainactivity_oncreate",
        )
        assertFalse(StartupJournal.shouldAlert(previousVersion, 73))
    }

    @Test
    fun premierLancementPasAlerte() {
        assertFalse(StartupJournal.shouldAlert(null, 73))
        assertFalse(StartupJournal.shouldAlert("", 73))
        assertFalse(StartupJournal.shouldAlert("\n\n", 73))
    }

    @Test
    fun lancementSainPasAlerte() {
        val healthy = journal(
            73, "crashguard_installe", "provider_crashguard",
            "application_oncreate", "mainactivity_oncreate",
            "avant_setcontent", "activite_visible",
            "premiere_composition", "interface_affichee",
            "chargement_termine",
        )
        assertFalse(StartupJournal.shouldAlert(healthy, 73))
    }

    @Test
    fun fermePendantChargementPasAlerte() {
        // Interface (écran de chargement) affichée, chargement pas
        // terminé : fermeture pendant un chargement lent, pas un crash.
        val loading = journal(
            73, "crashguard_installe", "provider_crashguard",
            "application_oncreate", "mainactivity_oncreate",
            "avant_setcontent", "activite_visible",
            "premiere_composition", "interface_affichee",
        )
        assertFalse(StartupJournal.shouldAlert(loading, 73))
    }

    @Test
    fun vraiCrashAvantInterfaceAlerte() {
        // Même version, écran principal atteint, interface jamais
        // composée : interruption réelle avant l'affichage.
        val interrupted = journal(
            73, "crashguard_installe", "provider_crashguard",
            "application_oncreate", "mainactivity_oncreate",
            "avant_setcontent",
        )
        assertTrue(StartupJournal.shouldAlert(interrupted, 73))
    }

    @Test
    fun cycleMajPuisLancementSainPuisArrierePlan() {
        // Séquence réelle : MAJ 72 -> 73, premier lancement sain,
        // processus d'arrière-plan, relancement : aucune alerte.
        assertFalse(
            StartupJournal.shouldAlert(
                journal(72, "crashguard_installe", "provider_crashguard"),
                73,
            ),
        )
        assertFalse(
            StartupJournal.shouldAlert(
                journal(
                    73, "crashguard_installe", "provider_crashguard",
                    "mainactivity_oncreate", "interface_affichee",
                ),
                73,
            ),
        )
        assertFalse(
            StartupJournal.shouldAlert(
                journal(73, "crashguard_installe", "provider_crashguard"),
                73,
            ),
        )
    }
}
