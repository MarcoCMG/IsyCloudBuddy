package fr.sos82.isycloudbuddy.update

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Vérification de mise à jour des builds TESTEURS (debug) uniquement.
 *
 * Le développeur dépose les APK debug dans le dossier `download/`
 * de son dépôt GitHub public (MarcoCMG/IsyCloudBuddy, branche main).
 * L'application lit la liste de ce dossier via l'API GitHub publique
 * non authentifiée, repère les fichiers
 * `IsyCloudBuddy-X.Y.Z-debug.apk` et propose la version la plus
 * haute si elle est strictement supérieure à la version installée.
 * Rien ne se télécharge ni ne s'installe sans appui explicite.
 *
 * Garde-fou Play Store : ce mécanisme est désactivé dans le build
 * release (BuildConfig.TESTER_UPDATES = false). Une application
 * diffusée par le Play Store ne doit ni vérifier ni installer de
 * mise à jour hors Play (motif de rejet) : le code reste présent
 * mais inerte, aucune requête réseau n'est émise.
 *
 * Ce fichier ne contient que de la logique pure, testée en
 * unitaire ; le réseau et l'installation vivent dans
 * [UpdateManager].
 */
object UpdateLogic {

    /** Dossier public des APK testeurs, tel que déposé par le développeur. */
    const val CONTENTS_URL =
        "https://api.github.com/repos/MarcoCMG/IsyCloudBuddy/contents/download?ref=main"

    /**
     * Intervalle minimal entre deux vérifications automatiques
     * réussies : 5 min (v0.3.27, demande utilisateur : découverte
     * quasi immédiate à l'ouverture). Un contrôle = 1 requête,
     * quota GitHub non authentifié 60 requêtes/h et par IP :
     * même à chaque retour au premier plan, on reste très en
     * dessous (le contrôle ne part qu'au premier plan).
     */
    const val AUTO_CHECK_INTERVAL_MS = 5L * 60L * 1000L

    /**
     * Après un échec automatique (réseau, quota), délai avant de
     * réessayer au retour au premier plan : court, pour ne pas
     * repousser la découverte, sans boucle de retry.
     */
    const val AUTO_RETRY_AFTER_FAILURE_MS = 5L * 60L * 1000L

    /** « Plus tard » masque la proposition pendant cette durée. */
    const val SNOOZE_MS = 24L * 60L * 60L * 1000L

    private val APK_NAME = Regex(
        """^IsyCloudBuddy-(\d+)\.(\d+)\.(\d+)-debug\.apk$"""
    )
    private val SHA256_HEX = Regex("""[0-9a-fA-F]{64}""")

    /** Version X.Y.Z comparée numériquement, jamais en texte. */
    data class AppVersion(val major: Int, val minor: Int, val patch: Int) :
        Comparable<AppVersion> {
        override fun compareTo(other: AppVersion): Int =
            compareValuesBy(
                this, other,
                AppVersion::major, AppVersion::minor, AppVersion::patch,
            )

        override fun toString(): String = "$major.$minor.$patch"

        companion object {
            fun parse(text: String): AppVersion? {
                val parts = text.trim().split(".")
                if (parts.size != 3) return null
                val numbers = parts.map { it.toIntOrNull() ?: return null }
                if (numbers.any { it < 0 }) return null
                return AppVersion(numbers[0], numbers[1], numbers[2])
            }
        }
    }

    /** Un APK testeur repéré dans le dossier download/. */
    data class ApkCandidate(
        val version: AppVersion,
        val fileName: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        /** URL du fichier compagnon `<apk>.sha256`, si déposé. */
        val sha256Url: String?,
    )

    sealed interface CheckOutcome {
        /** Aucune version supérieure : déjà à jour. */
        data class UpToDate(val latestSeen: AppVersion?) : CheckOutcome

        /** Version strictement supérieure disponible. */
        data class Available(val candidate: ApkCandidate) : CheckOutcome

        /** Échec (réseau, HTTP, quota…) : message honnête. */
        data class Failed(val message: String) : CheckOutcome
    }

    /**
     * Analyse la réponse JSON de l'API GitHub « contents » du
     * dossier download/. Toute entrée qui n'est pas un APK debug
     * nommé selon le schéma attendu est ignorée. Renvoie null si
     * la réponse n'est pas une liste exploitable.
     */
    fun parseContents(jsonText: String): List<ApkCandidate>? {
        val root = try {
            Json.parseToJsonElement(jsonText)
        } catch (e: Exception) {
            return null
        }
        val array = root as? JsonArray ?: return null
        val shaByApkName = mutableMapOf<String, String>()
        val apks = mutableListOf<ApkCandidate>()
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val name = (obj["name"] as? JsonPrimitive)?.content ?: continue
            val type = (obj["type"] as? JsonPrimitive)?.content
            if (type != null && type != "file") continue
            val downloadUrl = (obj["download_url"] as? JsonPrimitive)
                ?.content?.takeIf { it.isNotBlank() } ?: continue
            if (name.endsWith(".apk.sha256")) {
                shaByApkName[name.removeSuffix(".sha256")] = downloadUrl
                continue
            }
            val match = APK_NAME.matchEntire(name) ?: continue
            val version = AppVersion(
                match.groupValues[1].toInt(),
                match.groupValues[2].toInt(),
                match.groupValues[3].toInt(),
            )
            val size = (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0L
            apks += ApkCandidate(version, name, downloadUrl, size, null)
        }
        return apks.map { candidate ->
            candidate.copy(sha256Url = shaByApkName[candidate.fileName])
        }
    }

    /**
     * Décide à partir de la liste du dossier : la version la plus
     * haute strictement supérieure à [installed] est proposée ;
     * égale ou inférieure = à jour, jamais de retour en arrière.
     */
    fun decide(
        candidates: List<ApkCandidate>,
        installed: AppVersion,
    ): CheckOutcome {
        val latest = candidates.maxByOrNull { it.version }
            ?: return CheckOutcome.UpToDate(null)
        return if (latest.version > installed) {
            CheckOutcome.Available(latest)
        } else {
            CheckOutcome.UpToDate(latest.version)
        }
    }

    /**
     * Faut-il lancer une vérification ?
     * - [testerBuild] faux (release Play) : jamais, ni auto ni manuel.
     * - manuel : toujours (si build testeurs), c'est un geste explicite.
     * - auto (lancement et chaque retour au premier plan) :
     *   seulement si activée, si le dernier contrôle automatique
     *   RÉUSSI date d'au moins [AUTO_CHECK_INTERVAL_MS] et si le
     *   dernier échec automatique date d'au moins
     *   [AUTO_RETRY_AFTER_FAILURE_MS]. Un contrôle manuel ne
     *   réarme aucun des deux délais : une version déposée juste
     *   après une vérification manuelle reste découverte
     *   automatiquement au plus tard 5 min après.
     */
    /** Raison d'une décision automatique, pour le diagnostic Expert. */
    enum class AutoDecision(val label: String) {
        RUN("contrôle lancé"),
        NOT_TESTER("build non testeurs"),
        DISABLED("vérification automatique désactivée"),
        INTERVAL("intervalle de 5 min non écoulé"),
        FAILURE_RETRY("réessai après échec non échu"),
    }

    /**
     * Décision automatique complète (v0.3.60). Au LANCEMENT À
     * FROID, le contrôle part toujours (si activé) : l'intervalle
     * ne doit jamais masquer une version déposée pendant que
     * l'application était fermée, quels que soient les
     * horodatages persistés (succès/échec récents, horloge
     * reculée, réponse GitHub périmée au contrôle précédent).
     * C'est le défaut constaté en 0.3.49 : fermée 1 h, rouverte,
     * rien ; manuel = vu. Le manuel court-circuite tout, lui ;
     * l'automatique à froid fait désormais de même, et chaque
     * décision est journalisée pour le diagnostic Expert.
     */
    fun autoDecision(
        testerBuild: Boolean,
        autoEnabled: Boolean,
        lastCheckMs: Long,
        nowMs: Long,
        lastFailureMs: Long = 0L,
        coldLaunch: Boolean = false,
    ): AutoDecision {
        if (!testerBuild) return AutoDecision.NOT_TESTER
        if (!autoEnabled) return AutoDecision.DISABLED
        if (coldLaunch) return AutoDecision.RUN
        if (lastFailureMs in 1..nowMs &&
            nowMs - lastFailureMs < AUTO_RETRY_AFTER_FAILURE_MS
        ) {
            return AutoDecision.FAILURE_RETRY
        }
        if (lastCheckMs > nowMs) return AutoDecision.RUN
        return if (nowMs - lastCheckMs >= AUTO_CHECK_INTERVAL_MS) {
            AutoDecision.RUN
        } else {
            AutoDecision.INTERVAL
        }
    }

    fun shouldCheck(
        testerBuild: Boolean,
        autoEnabled: Boolean,
        lastCheckMs: Long,
        nowMs: Long,
        manual: Boolean,
        lastFailureMs: Long = 0L,
        coldLaunch: Boolean = false,
    ): Boolean {
        if (!testerBuild) return false
        if (manual) return true
        return autoDecision(
            testerBuild, autoEnabled, lastCheckMs, nowMs,
            lastFailureMs, coldLaunch,
        ) == AutoDecision.RUN
    }

    /**
     * Délai avant le prochain contrôle automatique dû (v0.3.59).
     * Cause du bug constaté en réel (0.3.49 -> 0.3.58 visible
     * seulement en manuel) : un retour au premier plan dans les
     * 5 minutes était refusé par l'intervalle et RIEN ne
     * reprogrammait le contrôle ; application restée ouverte, la
     * version déposée restait invisible indéfiniment. Le manager
     * programme désormais un réveil à cette échéance.
     */
    fun nextAutoCheckDelayMs(
        lastCheckMs: Long,
        lastFailureMs: Long,
        nowMs: Long,
    ): Long {
        var due = nowMs
        if (lastCheckMs in 1..nowMs) {
            due = maxOf(due, lastCheckMs + AUTO_CHECK_INTERVAL_MS)
        }
        if (lastFailureMs in 1..nowMs) {
            due = maxOf(due, lastFailureMs + AUTO_RETRY_AFTER_FAILURE_MS)
        }
        return (due - nowMs).coerceAtLeast(0L)
    }

    /**
     * La proposition doit-elle rester masquée après « Plus tard » ?
     * Masquée 24 h pour cette version précise ; une version encore
     * plus récente réapparaît immédiatement.
     */
    fun isSnoozed(
        candidate: AppVersion,
        snoozedVersion: AppVersion?,
        snoozeUntilMs: Long,
        nowMs: Long,
    ): Boolean =
        snoozedVersion != null &&
            candidate <= snoozedVersion &&
            nowMs < snoozeUntilMs

    /** Pastille discrète accolée à la version dans le titre (v0.3.22). */
    enum class TitleBadge { NONE, TO_DOWNLOAD, READY_TO_INSTALL }

    /**
     * État de la pastille du titre, d'après le dernier contrôle
     * connu (persisté entre lancements, aucune requête en plus) :
     * - release Play : jamais de pastille ;
     * - aucune version supérieure connue, ou version connue déjà
     *   installée (inférieure ou égale) : pas de pastille ;
     * - version supérieure connue non téléchargée : pastille
     *   « à télécharger », même après « Plus tard » et même si la
     *   vérification automatique a été désactivée ensuite ;
     * - téléchargée et prête : pastille « prête à installer »
     *   jusqu'à l'installation effective.
     */
    fun titleBadge(
        testerBuild: Boolean,
        installed: AppVersion?,
        knownVersion: AppVersion?,
        downloaded: Boolean,
    ): TitleBadge {
        if (!testerBuild) return TitleBadge.NONE
        if (installed == null || knownVersion == null) {
            return TitleBadge.NONE
        }
        if (knownVersion <= installed) return TitleBadge.NONE
        return if (downloaded) {
            TitleBadge.READY_TO_INSTALL
        } else {
            TitleBadge.TO_DOWNLOAD
        }
    }

    /** Extrait l'empreinte d'un fichier .sha256 (format sha256sum ou brut). */
    fun parseSha256File(text: String): String? =
        SHA256_HEX.find(text)?.value?.lowercase()

    /** Empreinte SHA-256 hexadécimale minuscule d'un contenu. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Comparaison d'empreintes insensible à la casse et aux espaces. */
    fun sha256Matches(expected: String, actualHex: String): Boolean =
        expected.trim().lowercase() == actualHex.trim().lowercase()

    /**
     * Le téléchargement ne doit partir que vers GitHub : l'URL vient
     * de l'API, mais on refuse tout hôte inattendu par prudence.
     */
    fun isTrustedDownloadUrl(url: String): Boolean {
        val host = try {
            java.net.URI(url).host?.lowercase()
        } catch (e: Exception) {
            null
        } ?: return false
        return host == "raw.githubusercontent.com" ||
            host == "github.com" ||
            host.endsWith(".githubusercontent.com")
    }
}
