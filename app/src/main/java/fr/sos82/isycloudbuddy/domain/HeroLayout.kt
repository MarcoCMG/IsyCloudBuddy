package fr.sos82.isycloudbuddy.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Personnalisation de la maison du Hero (v0.3.13, prototype) :
 * photo propre à l'utilisateur en fond (100 % locale, jamais
 * envoyée) et épingles déplaçables pour chaque équipement.
 *
 * Les positions sont des fractions de l'image affichée
 * (x, y dans 0..1) : elles restent justes à toute largeur
 * d'écran, en portrait comme en mode mural. Sans placement
 * personnalisé, les positions par défaut sont celles de
 * l'illustration fournie (nœuds vérifiés par rendu annoté
 * en v0.1.3) : le comportement historique est inchangé.
 */
enum class HeroPin(val label: String) {
    PV_ROOF("Panneaux toit"),
    PV_GROUND("Panneaux sol"),
    HOUSE("Maison"),
    BATTERY("Batteries"),
    EV("Borne"),
    GRID("Réseau"),
    METER("Compteur"),
}

/** Position d'une épingle, en fractions de l'image (0..1). */
data class HeroPinPos(val x: Float, val y: Float) {
    fun clamped(): HeroPinPos = HeroPinPos(
        x.coerceIn(0.02f, 0.98f),
        y.coerceIn(0.02f, 0.98f),
    )
}

/** Positions par défaut = nœuds de l'illustration (v0.1.3). */
val DEFAULT_HERO_PINS: Map<HeroPin, HeroPinPos> = mapOf(
    HeroPin.PV_ROOF to HeroPinPos(0.474f, 0.226f),
    HeroPin.PV_GROUND to HeroPinPos(0.425f, 0.805f),
    HeroPin.HOUSE to HeroPinPos(0.462f, 0.521f),
    HeroPin.BATTERY to HeroPinPos(0.636f, 0.596f),
    HeroPin.EV to HeroPinPos(0.822f, 0.671f),
    HeroPin.GRID to HeroPinPos(0.065f, 0.616f),
    // Compteur : entre le réseau et la maison, près du mur.
    HeroPin.METER to HeroPinPos(0.205f, 0.620f),
)

/**
 * Réglages de personnalisation persistés localement.
 * [photoVersion] : 0 = illustration par défaut, sinon horodatage
 * d'import de la photo (sert aussi à recharger l'image).
 * [dimPercent] : assombrissement de la photo (0..70 %) pour
 * garder pastilles et flux lisibles.
 * [positionsEdited] : vrai dès que l'utilisateur a déplacé une
 * épingle ; les positions s'appliquent alors aussi à
 * l'illustration par défaut (placement possible sans photo,
 * v0.3.57-dev : l'éditeur montre la variante de villa
 * correspondante).
 * [chipOpacityPercent] : opacité du fond des pastilles
 * (45..95 %, défaut 62, ancien niveau 85).
 */
data class HeroCustomization(
    val photoVersion: Long = 0L,
    val dimPercent: Int = 25,
    val positions: Map<HeroPin, HeroPinPos> = DEFAULT_HERO_PINS,
    val positionsEdited: Boolean = false,
    val chipOpacityPercent: Int =
        HeroChipStyle.OPACITY_DEFAULT_PERCENT,
) {
    val hasPhoto: Boolean get() = photoVersion != 0L
    /** Scène personnalisée : photo ou positions déplacées. */
    val isCustom: Boolean get() = hasPhoto || positionsEdited

    fun pos(pin: HeroPin): HeroPinPos =
        (positions[pin] ?: DEFAULT_HERO_PINS.getValue(pin)).clamped()
}

/** Encodage persistant « PV_ROOF:0.474,0.226;HOUSE:… ». */
fun encodeHeroPins(positions: Map<HeroPin, HeroPinPos>): String =
    HeroPin.entries.mapNotNull { pin ->
        positions[pin]?.let { pos ->
            val p = pos.clamped()
            "${pin.name}:${p.x},${p.y}"
        }
    }.joinToString(";")

/** Décodage robuste : entrées invalides ignorées, défauts gardés. */
fun decodeHeroPins(text: String?): Map<HeroPin, HeroPinPos> {
    if (text.isNullOrBlank()) return DEFAULT_HERO_PINS
    val result = DEFAULT_HERO_PINS.toMutableMap()
    text.split(";").forEach { entry ->
        val parts = entry.split(":", limit = 2)
        if (parts.size != 2) return@forEach
        val pin = HeroPin.entries.firstOrNull { it.name == parts[0] }
            ?: return@forEach
        val coords = parts[1].split(",")
        if (coords.size != 2) return@forEach
        val x = coords[0].toFloatOrNull() ?: return@forEach
        val y = coords[1].toFloatOrNull() ?: return@forEach
        if (x.isNaN() || y.isNaN()) return@forEach
        result[pin] = HeroPinPos(x, y).clamped()
    }
    return result
}

/** Rectangle en fractions du Hero (pastille placée). */
data class HeroRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f

    /** Aire de recouvrement avec un autre rectangle (0 si aucun). */
    fun overlapArea(other: HeroRect): Float {
        val w = min(right, other.right) - max(left, other.left)
        val h = min(bottom, other.bottom) - max(top, other.top)
        return if (w > 0f && h > 0f) w * h else 0f
    }

    fun inside(margin: Float): Boolean =
        left >= margin && top >= margin &&
            right <= 1f - margin && bottom <= 1f - margin
}

/**
 * Placement automatique des pastilles autour de leur épingle
 * (scène personnalisée) : candidates à droite, à gauche,
 * au-dessus, en dessous et en diagonale de l'épingle, décalées
 * pour ne pas la couvrir ; on garde la première candidate
 * entièrement dans le Hero et sans recouvrement avec les
 * pastilles déjà placées ni avec la zone réservée du bas
 * (bandeau prévision). Si aucune ne convient, on choisit celle
 * qui recouvre le moins, bornée dans le Hero : jamais de
 * pastille hors écran. L'ordre d'entrée fait foi (PV d'abord).
 *
 * [chipSizes] : tailles mesurées en fractions (largeur, hauteur).
 * [reservedBottom] : fraction de hauteur réservée en bas.
 */
fun placeHeroChips(
    pins: List<Pair<HeroPin, HeroPinPos>>,
    chipSizes: Map<HeroPin, Pair<Float, Float>>,
    reservedBottom: Float = 0.16f,
    margin: Float = 0.02f,
    gap: Float = 0.03f,
): Map<HeroPin, HeroRect> {
    // Zone du bandeau prévision : pleine largeur en bas.
    val reserved = HeroRect(
        0f, 1f - reservedBottom, 1f, reservedBottom,
    )
    // Candidates par pastille, triées par proximité de l'épingle.
    val candidatesByPin: List<Pair<HeroPin, List<HeroRect>>> =
        pins.map { (pin, pos) ->
            val (w, h) = chipSizes[pin] ?: (0.38f to 0.16f)
            val width = w.coerceIn(0.10f, 1f - 2f * margin)
            val height = h.coerceIn(
                0.06f, 1f - reservedBottom - 2f * margin,
            )
            val corners = listOf(
                (pos.x + gap) to (pos.y - height / 2f),
                (pos.x - gap - width) to (pos.y - height / 2f),
                (pos.x - width / 2f) to (pos.y - gap - height),
                (pos.x - width / 2f) to (pos.y + gap),
                (pos.x + gap) to (pos.y - gap - height),
                (pos.x - gap - width) to (pos.y - gap - height),
                (pos.x + gap) to (pos.y + gap),
                (pos.x - gap - width) to (pos.y + gap),
                (if (pos.x < 0.5f) margin else 1f - margin - width) to
                    (if (pos.y < 0.5f) margin else
                        1f - reservedBottom - margin - height),
            ) + gridCandidates(width, height, reservedBottom, margin)
            val rects = corners.map { (left, top) ->
                HeroRect(
                    left.coerceIn(margin, 1f - margin - width),
                    top.coerceIn(
                        margin,
                        1f - reservedBottom - margin - height,
                    ),
                    width, height,
                )
            }.distinct().sortedBy { rect ->
                abs(rect.centerX - pos.x) + abs(rect.centerY - pos.y)
            }
            pin to rects
        }

    // Recherche avec retour arrière : première combinaison sans
    // aucun recouvrement (ni entre pastilles, ni avec le bandeau
    // prévision), candidates essayées de la plus proche de
    // l'épingle à la plus éloignée. Budget borné ; à défaut, le
    // placement glouton ci-dessous (recouvrement minimal).
    var budget = 20000
    val chosen = mutableListOf<HeroRect>()
    fun search(index: Int): Boolean {
        if (index == candidatesByPin.size) return true
        if (budget-- <= 0) return false
        for (rect in candidatesByPin[index].second) {
            if (rect.overlapArea(reserved) > 0f) continue
            if (chosen.any { rect.overlapArea(it) > 0f }) continue
            chosen += rect
            if (search(index + 1)) return true
            chosen.removeAt(chosen.lastIndex)
        }
        return false
    }
    if (search(0)) {
        return candidatesByPin.mapIndexed { index, (pin, _) ->
            pin to chosen[index]
        }.toMap()
    }

    // Repli glouton : recouvrement minimal, jamais hors écran.
    val placed = mutableListOf<HeroRect>()
    val result = linkedMapOf<HeroPin, HeroRect>()
    candidatesByPin.forEach { (pin, rects) ->
        val best = rects.minByOrNull { rect ->
            placed.sumOf { rect.overlapArea(it).toDouble() }
                .toFloat() * 100f +
                rect.overlapArea(reserved) * 100f
        } ?: rects.first()
        placed += best
        result[pin] = best
    }
    return result
}

/**
 * Emplacements candidats en grille (coins et bords) : quand les
 * épingles sont regroupées au centre, les candidates autour de
 * l'épingle se recouvrent toutes ; la grille offre des places
 * libres que le score départage (recouvrement d'abord, puis
 * proximité de l'épingle, trait de rappel à l'appui).
 */
private fun gridCandidates(
    width: Float,
    height: Float,
    reservedBottom: Float,
    margin: Float,
): List<Pair<Float, Float>> {
    val maxLeft = 1f - margin - width
    val maxTop = 1f - reservedBottom - margin - height
    val lefts = listOf(margin, 0.125f, 0.25f, 0.375f, 0.5f, maxLeft)
        .map { it.coerceIn(margin, maxLeft) }.distinct()
    val tops = listOf(margin, 0.10f, 0.20f, 0.30f, 0.40f, 0.50f, 0.60f, maxTop)
        .map { it.coerceIn(margin, maxTop) }.distinct()
    return lefts.flatMap { left -> tops.map { top -> left to top } }
}
