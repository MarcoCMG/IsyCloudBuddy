package fr.sos82.isycloudbuddy.domain

/**
 * Affichage des champs de panneaux sur l'Accueil (v0.3.53-dev).
 *
 * Retour testeur : les panneaux au sol restaient sur l'Accueil
 * même décochés, parce qu'une production mesurée réaffichait le
 * champ malgré le réglage. Le réglage fait désormais foi pour
 * l'affichage : champ décoché = ni flux, ni pastille, ni mention
 * dans le détail, même si une production est mesurée. Le total PV
 * reste le total réel mesuré ; la part masquée est signalée
 * génériquement (« part masquée incluse ») pour que le détail
 * visible + la part masquée recoupent le total, sans nommer le
 * champ retiré. Emplacements libres (Pergola…) sans case dédiée :
 * toujours affichés.
 */
data class HeroPvDisplay(
    val showRoof: Boolean,
    val showGround: Boolean,
    val detailPlacements: List<Pair<String, Double>>,
    val hiddenW: Double,
    /** Détail estimé au prorata kWc (partage simple). */
    val estimated: Boolean = false,
) {
    /** Part masquée significative à signaler sous le total réel. */
    val hasHiddenPart: Boolean get() = hiddenW > 5.0
}

/**
 * Partage simple toit/sol : total inchangé, réparti au prorata
 * des kWc déclarés. Exemple : total 1 900 W, toit 4 kWc, sol
 * 2 kWc → toit 1 900×4/6 = 1 266,7 W, sol 633,3 W, somme
 * 1 900 W. Pergola et autres emplacements comptent sur le toit
 * pour l'image : aucune variante graphique pergola.
 */
fun splitRoofGroundProrata(
    totalW: Double,
    roofKwp: Double,
    groundKwp: Double,
): Pair<Double, Double>? {
    val sum = roofKwp + groundKwp
    if (sum <= 0 || roofKwp < 0 || groundKwp < 0) return null
    val roof = totalW * roofKwp / sum
    return roof to (totalW - roof)
}

fun heroPvDisplay(
    settings: ForecastSettings?,
    placements: List<Pair<String, Double>>,
    roofW: Double?,
    groundW: Double?,
): HeroPvDisplay {
    val configured = settings?.fieldsConfigured == true
    val roofDeclared = !configured || settings?.roofField?.present == true
    val groundDeclared = !configured || settings?.groundField?.present == true
    fun visible(name: String): Boolean = when {
        name.equals("Toit", ignoreCase = true) -> roofDeclared
        name.equals("Sol", ignoreCase = true) -> groundDeclared
        else -> true
    }
    val detail = placements.filter { visible(it.first) }
    val hiddenFromPlacements = placements
        .filterNot { visible(it.first) }
        .sumOf { it.second }
    // Sans détail par emplacement, la part masquée vient des
    // mesures directes des champs décochés.
    val hidden = if (placements.isNotEmpty()) {
        hiddenFromPlacements
    } else {
        (if (roofDeclared) 0.0 else (roofW ?: 0.0)) +
            (if (groundDeclared) 0.0 else (groundW ?: 0.0))
    }
    if (settings?.splitMode == RoofGroundSplitMode.SIMPLE_PRORATA &&
        roofDeclared && groundDeclared
    ) {
        val total = if (placements.isNotEmpty()) {
            placements.sumOf { it.second }
        } else {
            (roofW ?: 0.0) + (groundW ?: 0.0)
        }
        val split = splitRoofGroundProrata(
            total, settings.roofField.peakKwp,
            settings.groundField.peakKwp,
        )
        if (split != null) {
            return HeroPvDisplay(
                showRoof = true,
                showGround = true,
                detailPlacements = listOf(
                    "Toit (estimé)" to split.first,
                    "Sol (estimé)" to split.second,
                ),
                hiddenW = 0.0,
                estimated = true,
            )
        }
    }
    return HeroPvDisplay(
        showRoof = roofDeclared,
        showGround = groundDeclared && groundW != null,
        detailPlacements = detail,
        hiddenW = hidden,
    )
}

/**
 * Villa Hero suivant les panneaux cochés (v0.3.54-dev, demande
 * utilisateur : « possible de faire suivre la villa
 * correspondante ? option qui n'existera pas si on change la
 * photo »). Automatique, sans réglage supplémentaire : toit+sol
 * = villa historique, toit seul et sol seul = variantes
 * fournies par l'utilisateur, même cadrage. Ni toit ni sol
 * déclarés : variante toit seul (pas de villa sans panneaux).
 * Photo personnalisée insérée : option inactive, retourne null,
 * la photo de l'utilisateur reste affichée telle quelle.
 */
enum class HeroVilla { ROOF_AND_GROUND, ROOF_ONLY, GROUND_ONLY }

fun heroVillaVariant(
    settings: ForecastSettings?,
    hasCustomPhoto: Boolean,
): HeroVilla? {
    if (hasCustomPhoto) return null
    if (settings?.fieldsConfigured != true) {
        return HeroVilla.ROOF_AND_GROUND
    }
    val roof = settings.roofField?.present == true
    val ground = settings.groundField?.present == true
    return when {
        roof && ground -> HeroVilla.ROOF_AND_GROUND
        ground -> HeroVilla.GROUND_ONLY
        else -> HeroVilla.ROOF_ONLY
    }
}
