package fr.sos82.isycloudbuddy.domain

/**
 * Décision d'alerte « lancement précédent interrompu » (v0.3.62).
 *
 * Le journal de démarrage est armé par le ContentProvider à CHAQUE
 * démarrage de processus, y compris en arrière-plan : widget, alarme
 * du planificateur, démarrage du téléphone, WorkManager, service de
 * surveillance. Un tel processus se termine normalement sans jamais
 * afficher d'interface ; l'ancien critère (« journal précédent sans
 * interface_affichee ») le prenait pour un crash et affichait un faux
 * diagnostic au lancement suivant — signature exacte constatée en
 * 0.3.61-dev après mise à jour : crashguard_installe +
 * provider_crashguard, sans mainactivity_oncreate.
 *
 * Alerte seulement si le lancement précédent était un vrai lancement
 * d'interface de la MÊME version, interrompu avant la première
 * composition :
 * - journal absent ou vide (premier lancement) : pas d'alerte ;
 * - interface atteinte : pas d'alerte ;
 * - écran principal jamais atteint (processus d'arrière-plan) :
 *   pas d'alerte ;
 * - journal d'une autre version, ou ancien format sans version
 *   (écrit avant la v0.3.62) : mise à jour entre-temps, pas d'alerte.
 * Une trace de crash enregistrée reste, elle, toujours affichée :
 * elle n'existe qu'après une vraie erreur non rattrapée.
 */
object StartupJournal {

    const val STEP_INTERFACE = "interface_affichee"
    const val STEP_MAIN_ACTIVITY = "mainactivity_oncreate"
    private const val VERSION_PREFIX = "version_code="

    fun versionLine(versionCode: Int): String = "$VERSION_PREFIX$versionCode"

    fun shouldAlert(previousJournal: String?, currentVersionCode: Int): Boolean {
        val lines = previousJournal
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: return false
        if (lines.isEmpty()) return false
        if (STEP_INTERFACE in lines) return false
        if (STEP_MAIN_ACTIVITY !in lines) return false
        val journalVersion = lines
            .firstOrNull { it.startsWith(VERSION_PREFIX) }
            ?.removePrefix(VERSION_PREFIX)
            ?.toIntOrNull()
            ?: return false
        return journalVersion == currentVersionCode
    }
}
