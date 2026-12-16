package fr.sos82.isycloudbuddy.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import fr.sos82.isycloudbuddy.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * État et actions de la mise à jour testeurs (voir [UpdateLogic]).
 *
 * Inerte hors build testeurs : si BuildConfig.TESTER_UPDATES est
 * faux (release Play Store), aucune vérification, aucun
 * téléchargement, aucune interface — la garde est vérifiée à
 * chaque entrée, pas seulement à l'affichage.
 *
 * Vie privée : la vérification ne contacte que api.github.com,
 * le téléchargement que les hôtes GitHub de fichiers ; aucun
 * identifiant ni donnée d'installation n'est envoyé (User-Agent
 * générique, comme les autres services publics de l'application).
 */
class UpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var downloadJob: Job? = null
    private var autoJob: Job? = null
    @Volatile private var foreground = true
    @Volatile private var downloadCall: okhttp3.Call? = null
    @Volatile private var downloadCancelled = false

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    sealed interface State {
        data object Idle : State
        data object Checking : State

        /** Contrôle manuel terminé : déjà à jour. */
        data class UpToDate(val latestSeen: String?) : State

        /**
         * Version supérieure proposée, en attente de décision.
         * [bannerSnoozed] : bande masquée par « Plus tard », mais
         * la pastille du titre et la carte du Guide restent.
         */
        data class Available(
            val candidate: UpdateLogic.ApkCandidate,
            val bannerSnoozed: Boolean = false,
        ) : State

        /** Téléchargement en cours, progression 0..1 (null si inconnue). */
        data class Downloading(
            val candidate: UpdateLogic.ApkCandidate,
            val progress: Float?,
        ) : State

        /**
         * APK téléchargé et vérifié (taille, et SHA-256 si le
         * fichier compagnon existe), prêt à installer sur appui.
         */
        data class ReadyToInstall(
            val candidate: UpdateLogic.ApkCandidate,
            val filePath: String,
            /** true = empreinte vérifiée, false = pas de .sha256 déposé. */
            val shaVerified: Boolean,
            val bannerSnoozed: Boolean = false,
        ) : State

        /** Échec explicite (contrôle manuel, téléchargement, intégrité). */
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Dernier événement automatique, persisté (diagnostic Expert). */
    data class AutoDiagnostic(
        val atMs: Long,
        val trigger: String,
        val decision: String,
        val outcome: String,
    )

    private val _autoDiagnostic = MutableStateFlow(
        prefs.getLong(KEY_DIAG_AT, 0L).takeIf { it > 0L }?.let {
            AutoDiagnostic(
                atMs = it,
                trigger = prefs.getString(KEY_DIAG_TRIGGER, "") ?: "",
                decision = prefs.getString(KEY_DIAG_DECISION, "") ?: "",
                outcome = prefs.getString(KEY_DIAG_OUTCOME, "") ?: "",
            )
        },
    )
    val autoDiagnostic: StateFlow<AutoDiagnostic?> =
        _autoDiagnostic.asStateFlow()

    private fun recordDiagnostic(
        trigger: String,
        decision: String,
        outcome: String,
    ) {
        val diag = AutoDiagnostic(
            System.currentTimeMillis(), trigger, decision, outcome,
        )
        prefs.edit()
            .putLong(KEY_DIAG_AT, diag.atMs)
            .putString(KEY_DIAG_TRIGGER, trigger)
            .putString(KEY_DIAG_DECISION, decision)
            .putString(KEY_DIAG_OUTCOME, outcome)
            .apply()
        _autoDiagnostic.value = diag
    }

    private val _autoEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_AUTO, true),
    )
    val autoEnabled: StateFlow<Boolean> = _autoEnabled.asStateFlow()

    val installedVersion: UpdateLogic.AppVersion? =
        UpdateLogic.AppVersion.parse(BuildConfig.VERSION_NAME)

    /**
     * Pastille discrète du titre (v0.3.22) : reflète le dernier
     * contrôle connu, persisté entre lancements. Reste visible
     * après « Plus tard » et si la vérification automatique est
     * désactivée ensuite ; disparaît quand la version est
     * installée ou qu'un contrôle montre qu'il n'y a plus de
     * version supérieure. Jamais en release Play.
     */
    private val _titleBadge = MutableStateFlow(computeTitleBadge())
    val titleBadge: StateFlow<UpdateLogic.TitleBadge> =
        _titleBadge.asStateFlow()

    /** Version supérieure connue, pour l'accessibilité du titre. */
    private val _knownVersion = MutableStateFlow(
        prefs.getString(KEY_KNOWN_VERSION, null)
            ?.let { UpdateLogic.AppVersion.parse(it) },
    )
    val knownVersion: StateFlow<UpdateLogic.AppVersion?> =
        _knownVersion.asStateFlow()

    init {
        restoreKnownUpdate()
    }

    private fun computeTitleBadge(): UpdateLogic.TitleBadge =
        UpdateLogic.titleBadge(
            testerBuild = BuildConfig.TESTER_UPDATES,
            installed = installedVersion,
            knownVersion = prefs.getString(KEY_KNOWN_VERSION, null)
                ?.let { UpdateLogic.AppVersion.parse(it) },
            downloaded = prefs.getString(KEY_KNOWN_PATH, null)
                ?.let { File(it).exists() } == true,
        )

    private fun refreshTitleBadge() {
        _knownVersion.value = prefs.getString(KEY_KNOWN_VERSION, null)
            ?.let { UpdateLogic.AppVersion.parse(it) }
        _titleBadge.value = computeTitleBadge()
    }

    /** Candidat persisté du dernier contrôle, s'il est exploitable. */
    private fun persistedCandidate(): UpdateLogic.ApkCandidate? {
        val version = prefs.getString(KEY_KNOWN_VERSION, null)
            ?.let { UpdateLogic.AppVersion.parse(it) } ?: return null
        val fileName = prefs.getString(KEY_KNOWN_FILE, null) ?: return null
        val url = prefs.getString(KEY_KNOWN_URL, null) ?: return null
        return UpdateLogic.ApkCandidate(
            version = version,
            fileName = fileName,
            downloadUrl = url,
            sizeBytes = prefs.getLong(KEY_KNOWN_SIZE, 0L),
            sha256Url = prefs.getString(KEY_KNOWN_SHA_URL, null),
        )
    }

    private fun bannerSnoozedFor(version: UpdateLogic.AppVersion): Boolean =
        UpdateLogic.isSnoozed(
            candidate = version,
            snoozedVersion = prefs.getString(KEY_SNOOZE_VERSION, null)
                ?.let { UpdateLogic.AppVersion.parse(it) },
            snoozeUntilMs = prefs.getLong(KEY_SNOOZE_UNTIL, 0L),
            nowMs = System.currentTimeMillis(),
        )

    /**
     * Au lancement, sans aucune requête : si une version
     * supérieure était connue, on restaure la proposition (bande
     * seulement si « Plus tard » a expiré) et la pastille.
     * Si la version connue est désormais installée, on oublie.
     */
    private fun restoreKnownUpdate() {
        if (!BuildConfig.TESTER_UPDATES) return
        val installed = installedVersion ?: return
        val candidate = persistedCandidate() ?: return
        if (candidate.version <= installed) {
            clearKnownUpdate()
            return
        }
        val path = prefs.getString(KEY_KNOWN_PATH, null)
        _state.value = if (path != null && File(path).exists()) {
            State.ReadyToInstall(
                candidate = candidate,
                filePath = path,
                shaVerified = prefs.getBoolean(KEY_KNOWN_SHA_OK, false),
                bannerSnoozed = bannerSnoozedFor(candidate.version),
            )
        } else {
            State.Available(
                candidate,
                bannerSnoozed = bannerSnoozedFor(candidate.version),
            )
        }
        refreshTitleBadge()
    }

    private fun persistKnownUpdate(
        candidate: UpdateLogic.ApkCandidate,
        downloadedPath: String?,
        shaVerified: Boolean,
    ) {
        prefs.edit()
            .putString(KEY_KNOWN_VERSION, candidate.version.toString())
            .putString(KEY_KNOWN_FILE, candidate.fileName)
            .putString(KEY_KNOWN_URL, candidate.downloadUrl)
            .putLong(KEY_KNOWN_SIZE, candidate.sizeBytes)
            .putString(KEY_KNOWN_SHA_URL, candidate.sha256Url)
            .putString(KEY_KNOWN_PATH, downloadedPath)
            .putBoolean(KEY_KNOWN_SHA_OK, shaVerified)
            .apply()
        refreshTitleBadge()
    }

    private fun clearKnownUpdate() {
        prefs.edit()
            .remove(KEY_KNOWN_VERSION)
            .remove(KEY_KNOWN_FILE)
            .remove(KEY_KNOWN_URL)
            .remove(KEY_KNOWN_SIZE)
            .remove(KEY_KNOWN_SHA_URL)
            .remove(KEY_KNOWN_PATH)
            .remove(KEY_KNOWN_SHA_OK)
            .apply()
        refreshTitleBadge()
    }

    fun setAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, enabled).apply()
        _autoEnabled.value = enabled
        if (enabled) checkAutomatically("réglage réactivé") else autoJob?.cancel()
    }

    /** Premier plan : contrôle + reprogrammation ; arrière-plan : pause. */
    fun setForeground(value: Boolean) {
        foreground = value
        if (value) checkAutomatically("retour au premier plan") else autoJob?.cancel()
    }

    private fun scheduleNextAutoCheck() {
        if (!BuildConfig.TESTER_UPDATES || !_autoEnabled.value ||
            !foreground
        ) return
        autoJob?.cancel()
        val delayMs = UpdateLogic.nextAutoCheckDelayMs(
            lastCheckMs = prefs.getLong(KEY_LAST_AUTO_SUCCESS, 0L),
            lastFailureMs = prefs.getLong(KEY_LAST_AUTO_FAILURE, 0L),
            nowMs = System.currentTimeMillis(),
        ).coerceAtLeast(1_000L)
        autoJob = scope.launch {
            delay(delayMs)
            if (foreground) checkAutomatically("échéance programmée")
        }
    }

    /**
     * Vérification automatique au lancement et à chaque retour
     * au premier plan : silencieuse si échec. Au plus une par
     * 5 minutes après un succès, réessai 5 min après un échec.
     */
    fun checkAutomatically(
        trigger: String = "automatique",
        coldLaunch: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val decision = UpdateLogic.autoDecision(
            testerBuild = BuildConfig.TESTER_UPDATES,
            autoEnabled = _autoEnabled.value,
            lastCheckMs = prefs.getLong(KEY_LAST_AUTO_SUCCESS, 0L),
            nowMs = now,
            lastFailureMs = prefs.getLong(KEY_LAST_AUTO_FAILURE, 0L),
            coldLaunch = coldLaunch,
        )
        if (decision != UpdateLogic.AutoDecision.RUN) {
            recordDiagnostic(trigger, decision.label, "non lancé")
            scheduleNextAutoCheck()
            return
        }
        if (_state.value is State.Checking) {
            recordDiagnostic(
                trigger, "contrôle déjà en cours", "non relancé",
            )
            return
        }
        recordDiagnostic(trigger, decision.label, "en cours…")
        check(manual = false, trigger = trigger)
    }

    /** Vérification manuelle : retour explicite dans tous les cas. */
    fun checkManually() {
        if (!BuildConfig.TESTER_UPDATES) return
        if (_state.value is State.Downloading) return
        check(manual = true, trigger = "manuel")
    }

    private fun check(manual: Boolean, trigger: String) {
        val installed = installedVersion ?: return
        if (_state.value is State.Checking) return
        _state.value = State.Checking
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { fetchOutcome(installed) }
            // Seul un contrôle AUTOMATIQUE réarme un délai, et
            // seulement le sien : succès = 5 min, échec = réessai
            // dans 5 min. Un contrôle manuel ne bloque jamais la
            // découverte automatique d'une version déposée ensuite.
            if (!manual) {
                recordDiagnostic(
                    trigger,
                    "contrôle lancé",
                    when (outcome) {
                        is UpdateLogic.CheckOutcome.Available ->
                            "version ${outcome.candidate.version} disponible"
                        is UpdateLogic.CheckOutcome.UpToDate ->
                            "à jour (dernière déposée : " +
                                "${outcome.latestSeen ?: "aucune"})"
                        is UpdateLogic.CheckOutcome.Failed ->
                            "échec : ${outcome.message}"
                    },
                )
                val key = if (outcome is UpdateLogic.CheckOutcome.Failed) {
                    KEY_LAST_AUTO_FAILURE
                } else {
                    KEY_LAST_AUTO_SUCCESS
                }
                prefs.edit()
                    .putLong(key, System.currentTimeMillis())
                    .apply()
                scheduleNextAutoCheck()
            }
            _state.value = when (outcome) {
                is UpdateLogic.CheckOutcome.Available -> {
                    // Fait connu persisté : pastille du titre même
                    // après « Plus tard » ou redémarrage. Si cette
                    // version est déjà téléchargée, on garde
                    // l'état « prête à installer ».
                    val path = prefs.getString(KEY_KNOWN_PATH, null)
                    val alreadyDownloaded =
                        _knownVersion.value == outcome.candidate.version &&
                            path != null && File(path).exists()
                    persistKnownUpdate(
                        outcome.candidate,
                        downloadedPath = if (alreadyDownloaded) path else null,
                        shaVerified = alreadyDownloaded &&
                            prefs.getBoolean(KEY_KNOWN_SHA_OK, false),
                    )
                    val snoozed = !manual &&
                        bannerSnoozedFor(outcome.candidate.version)
                    // « Plus tard » récent : pas de bande, mais
                    // pastille et carte du Guide restent ; le
                    // contrôle manuel réaffiche la proposition.
                    if (alreadyDownloaded && path != null) {
                        State.ReadyToInstall(
                            candidate = outcome.candidate,
                            filePath = path,
                            shaVerified = prefs.getBoolean(
                                KEY_KNOWN_SHA_OK, false,
                            ),
                            bannerSnoozed = snoozed,
                        )
                    } else {
                        State.Available(
                            outcome.candidate,
                            bannerSnoozed = snoozed,
                        )
                    }
                }
                is UpdateLogic.CheckOutcome.UpToDate -> {
                    // Plus de version supérieure : pastille retirée.
                    clearKnownUpdate()
                    if (manual) {
                        State.UpToDate(outcome.latestSeen?.toString())
                    } else {
                        State.Idle
                    }
                }
                // Échec : le fait connu précédent reste affiché
                // par la pastille, on ne l'efface pas sur un
                // simple souci réseau.
                is UpdateLogic.CheckOutcome.Failed -> {
                    if (manual) {
                        State.Failed(outcome.message)
                    } else {
                        // Restaure la proposition connue (pastille
                        // et carte du Guide), bande selon snooze.
                        restoreKnownUpdate()
                        if (_state.value is State.Checking) {
                            State.Idle
                        } else {
                            _state.value
                        }
                    }
                }
            }
        }
    }

    private fun fetchOutcome(
        installed: UpdateLogic.AppVersion,
    ): UpdateLogic.CheckOutcome {
        val request = Request.Builder()
            .url(UpdateLogic.CONTENTS_URL)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "IsyCloudBuddy (SOS82)")
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 403 || response.code == 429 ->
                        UpdateLogic.CheckOutcome.Failed(
                            "GitHub limite temporairement les " +
                                "vérifications (quota atteint). " +
                                "Réessayez dans une heure.",
                        )
                    response.code == 404 ->
                        UpdateLogic.CheckOutcome.Failed(
                            "Dossier de téléchargement introuvable " +
                                "sur GitHub (404).",
                        )
                    !response.isSuccessful ->
                        UpdateLogic.CheckOutcome.Failed(
                            "GitHub a répondu ${response.code}. " +
                                "Réessayez plus tard.",
                        )
                    else -> {
                        val text = response.body?.string()
                        val candidates = text?.let {
                            UpdateLogic.parseContents(it)
                        }
                        if (candidates == null) {
                            UpdateLogic.CheckOutcome.Failed(
                                "Réponse GitHub illisible. " +
                                    "Réessayez plus tard.",
                            )
                        } else {
                            UpdateLogic.decide(candidates, installed)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            UpdateLogic.CheckOutcome.Failed(
                "Vérification impossible : pas de connexion " +
                    "à GitHub. Vérifiez votre réseau, puis réessayez.",
            )
        }
    }

    /** « Plus tard » : masque cette version 24 h (voir UpdateLogic). */
    fun snooze() {
        val current = _state.value as? State.Available ?: return
        prefs.edit()
            .putString(KEY_SNOOZE_VERSION, current.candidate.version.toString())
            .putLong(
                KEY_SNOOZE_UNTIL,
                System.currentTimeMillis() + UpdateLogic.SNOOZE_MS,
            )
            .apply()
        // Bande masquée 24 h, pastille du titre conservée.
        _state.value = current.copy(bannerSnoozed = true)
    }

    /** « Plus tard » après téléchargement : même masquage 24 h. */
    fun snoozeReady() {
        val current = _state.value as? State.ReadyToInstall ?: return
        prefs.edit()
            .putString(KEY_SNOOZE_VERSION, current.candidate.version.toString())
            .putLong(
                KEY_SNOOZE_UNTIL,
                System.currentTimeMillis() + UpdateLogic.SNOOZE_MS,
            )
            .apply()
        _state.value = current.copy(bannerSnoozed = true)
    }

    /** Ferme un message d'état (à jour / échec) sans rien télécharger. */
    fun dismissMessage() {
        if (_state.value is State.UpToDate ||
            _state.value is State.Failed
        ) {
            // Une version supérieure connue reste proposée dans
            // la carte du Guide (bande selon « Plus tard »).
            val candidate = persistedCandidate()
            val installed = installedVersion
            _state.value = if (candidate != null && installed != null &&
                candidate.version > installed
            ) {
                val path = prefs.getString(KEY_KNOWN_PATH, null)
                if (path != null && File(path).exists()) {
                    State.ReadyToInstall(
                        candidate = candidate,
                        filePath = path,
                        shaVerified = prefs.getBoolean(
                            KEY_KNOWN_SHA_OK, false,
                        ),
                        bannerSnoozed = bannerSnoozedFor(candidate.version),
                    )
                } else {
                    State.Available(
                        candidate,
                        bannerSnoozed = bannerSnoozedFor(candidate.version),
                    )
                }
            } else {
                State.Idle
            }
        }
    }

    /**
     * Téléchargement à la demande, progression visible, annulable.
     * Fichier dans le cache privé ; taille comparée à celle de
     * l'API ; SHA-256 vérifié si le compagnon .sha256 est déposé,
     * refus explicite en cas d'écart.
     */
    fun download() {
        if (!BuildConfig.TESTER_UPDATES) return
        val candidate = (_state.value as? State.Available)?.candidate
            ?: return
        if (!UpdateLogic.isTrustedDownloadUrl(candidate.downloadUrl)) {
            _state.value = State.Failed(
                "Adresse de téléchargement inattendue, " +
                    "téléchargement refusé par prudence.",
            )
            return
        }
        downloadCancelled = false
        _state.value = State.Downloading(candidate, null)
        downloadJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    downloadAndVerify(candidate) { progress ->
                        _state.update { current ->
                            if (current is State.Downloading) {
                                current.copy(progress = progress)
                            } else {
                                current
                            }
                        }
                    }
                }
                if (result is State.ReadyToInstall) {
                    // Pastille verte « prête à installer »,
                    // persistée jusqu'à l'installation.
                    persistKnownUpdate(
                        result.candidate,
                        downloadedPath = result.filePath,
                        shaVerified = result.shaVerified,
                    )
                }
                _state.value = result
            } catch (e: CancellationException) {
                _state.value = State.Available(candidate)
                throw e
            }
        }
    }

    fun cancelDownload() {
        downloadCancelled = true
        downloadCall?.cancel()
        downloadJob?.cancel()
        downloadJob = null
    }

    private fun downloadAndVerify(
        candidate: UpdateLogic.ApkCandidate,
        onProgress: (Float?) -> Unit,
    ): State {
        val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, candidate.fileName)
        val partial = File(dir, candidate.fileName + ".part")
        partial.delete()
        val request = Request.Builder()
            .url(candidate.downloadUrl)
            .header("User-Agent", "IsyCloudBuddy (SOS82)")
            .build()
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        try {
            val call = http.newCall(request)
            downloadCall = call
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return State.Failed(
                        "Téléchargement refusé par GitHub " +
                            "(${response.code}). Réessayez plus tard.",
                    )
                }
                val body = response.body ?: return State.Failed(
                    "Réponse vide de GitHub, téléchargement annulé.",
                )
                val total = candidate.sizeBytes.takeIf { it > 0 }
                    ?: body.contentLength().takeIf { it > 0 }
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            written += read
                            onProgress(
                                total?.let {
                                    (written.toFloat() / it).coerceIn(0f, 1f)
                                },
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            partial.delete()
            throw e
        } catch (e: Exception) {
            partial.delete()
            if (downloadCancelled) throw CancellationException()
            return State.Failed(
                "Téléchargement interrompu (réseau). " +
                    "Réessayez quand la connexion est stable.",
            )
        }
        if (candidate.sizeBytes > 0 && written != candidate.sizeBytes) {
            partial.delete()
            return State.Failed(
                "Taille reçue incohérente ($written octets au lieu " +
                    "de ${candidate.sizeBytes}) : fichier écarté, " +
                    "réessayez le téléchargement.",
            )
        }
        val actualSha = digest.digest()
            .joinToString("") { "%02x".format(it) }
        var shaVerified = false
        val shaUrl = candidate.sha256Url
        if (shaUrl != null && UpdateLogic.isTrustedDownloadUrl(shaUrl)) {
            val expected = fetchSha256(shaUrl)
            if (expected == null) {
                partial.delete()
                return State.Failed(
                    "Empreinte SHA-256 illisible sur GitHub : " +
                        "installation refusée par prudence.",
                )
            }
            if (!UpdateLogic.sha256Matches(expected, actualSha)) {
                partial.delete()
                return State.Failed(
                    "Empreinte SHA-256 différente de celle " +
                        "publiée : le fichier téléchargé est " +
                        "écarté, ne l'installez pas. Signalez-le " +
                        "au développeur.",
                )
            }
            shaVerified = true
        }
        target.delete()
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        return State.ReadyToInstall(
            candidate = candidate,
            filePath = target.absolutePath,
            shaVerified = shaVerified,
        )
    }

    private fun fetchSha256(url: String): String? = try {
        http.newCall(
            Request.Builder().url(url)
                .header("User-Agent", "IsyCloudBuddy (SOS82)")
                .build(),
        ).execute().use { response ->
            if (!response.isSuccessful) {
                null
            } else {
                response.body?.string()?.let {
                    UpdateLogic.parseSha256File(it)
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    /** L'utilisateur a-t-il autorisé l'installation par cette application ? */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            appContext.packageManager.canRequestPackageInstalls()

    /** Écran système d'autorisation « installer des applications inconnues ». */
    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    /**
     * Ouvre l'installeur Android standard sur l'APK téléchargé.
     * Installation par-dessus : Android exige la même signature,
     * données et identifiants sont conservés. Aucune installation
     * silencieuse, la confirmation système reste à l'utilisateur.
     */
    fun install() {
        if (!BuildConfig.TESTER_UPDATES) return
        val ready = _state.value as? State.ReadyToInstall ?: return
        val file = File(ready.filePath)
        if (!file.exists()) {
            _state.value = State.Failed(
                "Fichier téléchargé introuvable, " +
                    "relancez le téléchargement.",
            )
            return
        }
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    private companion object {
        const val PREFS_NAME = "tester_updates"
        const val KEY_AUTO = "auto_enabled"
        // v0.3.24 : délais auto séparés (succès/échec). L'ancien
        // "last_check_ms" (24 h, réarmé par tout contrôle) est
        // volontairement abandonné : premier contrôle immédiat
        // après la mise à jour.
        const val KEY_LAST_AUTO_SUCCESS = "last_auto_success_ms"
        const val KEY_LAST_AUTO_FAILURE = "last_auto_failure_ms"
        const val KEY_SNOOZE_VERSION = "snoozed_version"
        const val KEY_SNOOZE_UNTIL = "snooze_until_ms"
        const val KEY_KNOWN_VERSION = "known_version"
        const val KEY_KNOWN_FILE = "known_file"
        const val KEY_KNOWN_URL = "known_url"
        const val KEY_KNOWN_SIZE = "known_size"
        const val KEY_KNOWN_SHA_URL = "known_sha_url"
        const val KEY_KNOWN_PATH = "known_downloaded_path"
        const val KEY_KNOWN_SHA_OK = "known_sha_verified"
        const val KEY_DIAG_AT = "diag_auto_at_ms"
        const val KEY_DIAG_TRIGGER = "diag_auto_trigger"
        const val KEY_DIAG_DECISION = "diag_auto_decision"
        const val KEY_DIAG_OUTCOME = "diag_auto_outcome"
    }
}
