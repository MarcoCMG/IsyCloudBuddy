package fr.sos82.isycloudbuddy.domain

/**
 * Textes de confirmation de suppression d'une source
 * (v0.3.74-dev). Un testeur avait trois Deye en double sans
 * trouver le bouton, et la suppression partait sans
 * confirmation : le résumé nomme toujours la source visée
 * pour ne pas effacer la bonne.
 */
fun deleteSourceTitle(label: String): String =
    "Supprimer « ${label.ifBlank { "cette source" }} » ?"

fun deleteSourceSummary(label: String, kindLabel: String): String {
    val name = label.ifBlank { "Cette source" }
    return "« $name » ($kindLabel) sera supprimée de " +
        "l'application et ses identifiants chiffrés seront " +
        "effacés de ce téléphone. Rien ne sera modifié sur " +
        "l'appareil ni dans son cloud. Vous pourrez la " +
        "rajouter plus tard, identifiants à ressaisir."
}
