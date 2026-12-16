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
    /**
     * Rendu sobre (v0.3.64-dev) : maison plein écran, colonne
     * droite épurée centrée, heure en très gros, ni prévision
     * ni tarif ni statistiques. Interrupteur dédié dans les
     * options du mode mural, en plus des choix fins ci-dessus
     * (pastilles, heure, gros chiffres restent réglables).
     * Désactivé par défaut : les choix existants sont conservés.
     */
    val sober: Boolean = false,
) {
    /**
     * Visibilité effective (v0.3.68-dev) : en rendu sobre, la
     * prévision et le tarif sont toujours masqués, quels que
     * soient leurs interrupteurs. Avant, ces interrupteurs
     * restaient visibles et sans effet en sobre, et l'aperçu
     * annonçait « affichée » à tort. Leurs réglages sont
     * conservés tels quels pour le retour au mural normal.
     */
    val effectiveShowForecast: Boolean get() = showForecast && !sober
    val effectiveShowTariff: Boolean get() = showTariff && !sober

    /**
     * Préréglage Épuré appliqué par-dessus le réglage courant :
     * sobre + heure + pastilles + gros chiffres, sans écraser
     * les réglages prévision/tarif du mural normal (avant la
     * v0.3.68, le préréglage les mettait à faux et le retour
     * en normal les avait perdus).
     */
    fun applyEpure(): WallCustomization = copy(
        sober = true,
        showClock = true,
        showChips = true,
        showDetail = true,
    )

    /** Aperçu textuel des éléments visibles, pour les Réglages. */
    fun previewLines(): List<String> = buildList {
        add("Maison et flux : toujours affichés")
        add("Pastilles sur la maison : " + ouiNon(showChips))
        add(
            "Prévision solaire : " + if (sober) {
                "masquée (rendu sobre, réglage conservé)"
            } else {
                ouiNon(showForecast)
            }
        )
        add("Heure et date : " + ouiNon(showClock))
        add(
            "Tarif en cours : " + if (sober) {
                "masqué (rendu sobre, réglage conservé)"
            } else {
                ouiNon(showTariff)
            }
        )
        add(
            "Chiffres à droite : " +
                if (showDetail) "affichés" else "masqués"
        )
        add("Rendu sobre : " + ouiNon(sober))
    }

    private fun ouiNon(value: Boolean): String =
        if (value) "affichée" else "masquée"

    /**
     * Vrai si le rendu courant est le préréglage Épuré. Les
     * réglages prévision/tarif, masqués en sobre, ne comptent
     * pas : ils appartiennent au mural normal.
     */
    val isEpure: Boolean
        get() = sober && showClock && showChips && showDetail

    companion object {
        /**
         * Préréglage « Épuré » depuis les défauts (v0.3.64-dev,
         * demande testeur tablette) : maison, pastilles, heure
         * et les gros chiffres seulement. Ni prévision, ni
         * tarif, ni statistiques à l'écran. Depuis les Réglages,
         * [applyEpure] l'applique sans écraser les réglages du
         * mural normal.
         */
        val EPURE = WallCustomization().applyEpure()
    }
}
