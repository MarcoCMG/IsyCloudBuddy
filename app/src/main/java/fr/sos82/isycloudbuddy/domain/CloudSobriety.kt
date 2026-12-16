package fr.sos82.isycloudbuddy.domain

/**
 * Sobriété cloud Isypower (v0.3.63-dev) : politique pure, testable
 * sans réseau ni Android.
 *
 * Constat d'audit : un cycle de rafraîchissement complet envoie
 * 18 à 28 requêtes, dont ~40 % d'endpoints lents (rapports
 * mois/année/total, état firmware, Wi-Fi par appareil, page
 * appareils) relus toutes les 3 minutes alors qu'ils changent à
 * l'heure ou au jour. Ces réponses sont mises en cache avec une
 * durée de vie adaptée ; les valeurs affichées sont les mêmes,
 * simplement relues moins souvent.
 */
object CloudSobriety {

    /** Rapports mois / année / total : 1 heure. */
    const val SLOW_REPORT_TTL_MS = 60 * 60_000L

    /** État firmware et Wi-Fi par appareil : 1 heure. */
    const val SLOW_DEVICE_TTL_MS = 60 * 60_000L

    /**
     * État des mises à jour firmware : vérifié uniquement au
     * lancement de l'application (v0.3.65). Le cache est en
     * mémoire, donc un TTL très long = une seule lecture par
     * processus, jamais à chaque cycle.
     */
    const val UPGRADE_TTL_MS = 7L * 24 * 60 * 60_000L

    /** Page appareils (liste, états en ligne) : 15 minutes. */
    const val DEVICE_PAGE_TTL_MS = 15 * 60_000L

    /**
     * Fenêtre flexible du travail périodique d'arrière-plan
     * (jitter) : les départs ne sont plus synchronisés entre
     * installations, le système choisit l'instant dans la fenêtre.
     */
    const val WORK_FLEX_MINUTES = 5L

    /** Le rapport de cette période peut-il venir du cache lent ? */
    fun isSlowReport(period: Period): Boolean = period != Period.DAY

    /**
     * Pause après un HTTP 429/503 : l'en-tête Retry-After du
     * serveur fait foi quand il est présent et raisonnable,
     * sinon backoff exponentiel borné (1, 2, 4, 8, 15 min max).
     */
    fun cooldownMs(retryAfterMs: Long?, consecutiveRefusals: Int): Long {
        if (retryAfterMs != null && retryAfterMs > 0) {
            return retryAfterMs.coerceIn(5_000L, 60 * 60_000L)
        }
        val shift = consecutiveRefusals.coerceIn(0, 4)
        return (60_000L shl shift).coerceAtMost(15 * 60_000L)
    }

    /**
     * En-tête Retry-After : secondes entières (forme usuelle) ou
     * date HTTP. Retourne la pause en millisecondes, ou null si
     * l'en-tête est absent ou illisible.
     */
    fun parseRetryAfterMs(header: String?, nowMs: Long): Long? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { seconds ->
            return if (seconds >= 0) seconds * 1000L else null
        }
        return try {
            val instant = java.time.ZonedDateTime.parse(
                value,
                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
            ).toInstant()
            (instant.toEpochMilli() - nowMs).takeIf { it > 0 }
        } catch (e: Exception) {
            null
        }
    }

    /** Note Expert discrète affichée pendant la pause 429/503. */
    fun rateLimitNote(untilMs: Long): String {
        val time = java.time.Instant.ofEpochMilli(untilMs)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        return "Cloud Isypower : pause demandée par le serveur " +
            "(trop de requêtes), reprise automatique vers $time. " +
            "Les valeurs affichées restent les dernières connues."
    }
}

/**
 * Cache mémoire borné par durée de vie, partagé entre les
 * instances du dépôt cloud dans le même processus (premier plan,
 * widget, surveillance) : un nouvel objet client ne repart pas
 * de zéro. Seules les réponses réussies sont mises en cache ;
 * un échec sera retenté au cycle suivant, comme avant.
 */
class TtlCache<V> {
    private data class Entry<V>(val value: V, val fetchedAtMs: Long)

    private val entries = mutableMapOf<String, Entry<V>>()

    @Synchronized
    fun get(key: String, ttlMs: Long, nowMs: Long): V? {
        val entry = entries[key] ?: return null
        // Horloge reculée : l'entrée paraît du futur, on la
        // considère périmée plutôt que de la servir indéfiniment.
        val age = nowMs - entry.fetchedAtMs
        if (age < 0 || age >= ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(key: String, value: V, nowMs: Long) {
        entries[key] = Entry(value, nowMs)
        // Borne simple : jamais plus de quelques dizaines de clés
        // en pratique (centrales × appareils), on purge au-delà.
        if (entries.size > 256) {
            val oldest = entries.minByOrNull { it.value.fetchedAtMs }?.key
            if (oldest != null && oldest != key) entries.remove(oldest)
        }
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size
}
