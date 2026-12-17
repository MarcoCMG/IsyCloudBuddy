package fr.sos82.isycloudbuddy.domain

import java.text.Normalizer

/**
 * Index des Réglages (v0.3.70-dev) : 8 entrées sur un écran,
 * recherche par mots-clés, sous-pages courtes. Logique pure
 * et testée ; aucun réglage n'est supprimé, seuls les seuils
 * SOC rejoignent Notifications, où ils ont leur place.
 */
enum class SettingsSection(
    val title: String,
    val keywords: String,
) {
    ACCOUNT_SOURCES(
        "Compte et sources",
        "compte isypower sources deye solarman shelly compteur " +
            "qui fait foi titan local enphase hoymiles opendtu " +
            "f1atb mr1 micro onduleur connexion sans compte demo",
    ),
    TARIFF(
        "Contrat et tarifs",
        "contrat tarif prix tempo abonnement heures creuses " +
            "pleines hp hc super creuses revente injection euro " +
            "kwh bleu blanc rouge saison ete hiver",
    ),
    DISPLAY_WALL(
        "Affichage et mode mural",
        "affichage simple expert mural tablette sobre epure " +
            "luminosite nuit heure pastilles chiffres droite " +
            "bandeaux translucides opaque transparence verre glass " +
            "style partout barre flottante navigation bas",
    ),
    HOUSE(
        "Maison personnalisée",
        "maison photo image pastilles epingles placement " +
            "transparence opacite equipements villa toit sol",
    ),
    FORECAST(
        "Prévision solaire",
        "prevision solaire champs panneaux toit sol position " +
            "ville code postal kwc inclinaison orientation pertes " +
            "partage estime",
    ),
    NOTIFICATIONS(
        "Notifications et alertes",
        "notifications alertes seuils soc batterie basse pleine " +
            "appareil hors ligne tempo rouge surveillance renforcee " +
            "micro onduleur journee alarme titan",
    ),
    REFRESH_DATA(
        "Rafraîchissement et données",
        "rafraichissement cadence intervalle minutes diagnostic " +
            "donnees copie aide cloud lenteur",
    ),
    GUIDE(
        "Guide et à propos",
        "guide aide a propos version licence credits mises a " +
            "jour testeurs sos82",
    ),
}

/** Minuscules sans accents, pour une recherche tolérante. */
fun normalizeSettingsQuery(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

/**
 * Sections correspondant à la recherche : chaque mot tapé doit
 * figurer dans le titre ou les mots-clés (accents ignorés).
 * Recherche vide = les 8 entrées, dans l'ordre de l'index.
 */
fun searchSettingsSections(query: String): List<SettingsSection> {
    val tokens = normalizeSettingsQuery(query)
        .split(' ')
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return SettingsSection.entries
    return SettingsSection.entries.filter { section ->
        val haystack = normalizeSettingsQuery(
            section.title + " " + section.keywords,
        )
        tokens.all { it in haystack }
    }
}

/**
 * Contrôles batteries/borne/appareils (v0.3.70-dev) : actifs
 * pendant un rafraîchissement (lecture), grisés seulement
 * pendant l'envoi d'une commande. Avant, tout cycle de
 * lecture cloud grisait les réglages batteries le temps de
 * l'instantané complet.
 */
fun controlsEnabled(sending: Boolean, refreshing: Boolean): Boolean =
    !sending
