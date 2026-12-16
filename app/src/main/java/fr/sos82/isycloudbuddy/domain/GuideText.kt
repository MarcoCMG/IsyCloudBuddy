package fr.sos82.isycloudbuddy.domain

/**
 * Lisibilité du Guide (v0.3.61-dev) : les textes ramassés en un
 * seul bloc sont découpés en paragraphes aérés. Les paragraphes
 * explicites (\n\n) et les étapes numérotées sont conservés tels
 * quels ; sinon, deux phrases par paragraphe.
 */
fun guideParagraphs(body: String): List<String> {
    val explicit = body.split("\n\n").map { it.trim() }
        .filter { it.isNotEmpty() }
    if (explicit.size > 1 || body.contains("\n")) return explicit
    val sentences = Regex("(?<=[.!?])\\s+(?=[A-ZÀ-Þ«0-9])")
        .split(body.trim()).map { it.trim() }.filter { it.isNotEmpty() }
    if (sentences.size <= 2) return listOf(body.trim())
    return sentences.chunked(2).map { it.joinToString(" ") }
}

/** Personnalisation du mode mural / tablette (v0.3.61-dev). */
data class WallCustomization(
    val showForecast: Boolean = true,
    val showTariff: Boolean = true,
    val showClock: Boolean = true,
    val showChips: Boolean = true,
    val showDetail: Boolean = true,
) {
    /** Aperçu textuel des éléments visibles, pour les Réglages. */
    fun previewLines(): List<String> = buildList {
        add("Maison et flux : toujours affichés")
        add("Pastilles sur la maison : " + ouiNon(showChips))
        add("Prévision solaire : " + ouiNon(showForecast))
        add("Heure et date : " + ouiNon(showClock))
        add("Tarif en cours : " + ouiNon(showTariff))
        add("Gros chiffres à droite : " + ouiNon(showDetail))
    }

    private fun ouiNon(value: Boolean): String =
        if (value) "affichée" else "masquée"
}
