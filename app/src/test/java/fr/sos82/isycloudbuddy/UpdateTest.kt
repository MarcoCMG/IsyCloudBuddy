package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.update.UpdateLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mise à jour testeurs (v0.3.20) : parsing du dossier GitHub,
 * comparaison numérique des versions, garde-fous (release Play
 * inerte, quota 5 min, « Plus tard »), intégrité SHA-256.
 */
class UpdateTest {

    private fun v(text: String) = UpdateLogic.AppVersion.parse(text)!!

    private val contentsJson = """
        [
          {"name":"IsyCloudBuddy-0.3.9-debug.apk","type":"file",
           "size":17408086,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/IsyCloudBuddy-0.3.9-debug.apk"},
          {"name":"IsyCloudBuddy-0.3.19-debug.apk","type":"file",
           "size":17850538,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/IsyCloudBuddy-0.3.19-debug.apk"},
          {"name":"IsyCloudBuddy-0.3.19-debug.apk.sha256","type":"file",
           "size":100,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/IsyCloudBuddy-0.3.19-debug.apk.sha256"},
          {"name":"IsyCloudBuddy-0.3.10-debug.apk","type":"file",
           "size":17424470,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/IsyCloudBuddy-0.3.10-debug.apk"},
          {"name":"README.md","type":"file","size":10,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/README.md"},
          {"name":"IsyCloudBuddy-0.3.21-release.apk","type":"file",
           "size":17000000,
           "download_url":"https://raw.githubusercontent.com/MarcoCMG/IsyCloudBuddy/main/download/IsyCloudBuddy-0.3.21-release.apk"},
          {"name":"sous-dossier","type":"dir","size":0,
           "download_url":null}
        ]
    """.trimIndent()

    @Test
    fun `comparaison numerique des versions`() {
        assertTrue(v("0.3.9") < v("0.3.10"))
        assertTrue(v("0.3.10") < v("0.3.19"))
        assertTrue(v("0.3.19") < v("0.3.20"))
        assertEquals(v("0.3.19"), v("0.3.19"))
        assertTrue(v("1.0.0") > v("0.9.9"))
        assertNull(UpdateLogic.AppVersion.parse("0.3"))
        assertNull(UpdateLogic.AppVersion.parse("abc"))
        assertNull(UpdateLogic.AppVersion.parse("0.3.x"))
    }

    @Test
    fun `parsing du dossier et choix de la plus haute`() {
        val candidates = UpdateLogic.parseContents(contentsJson)!!
        // Seuls les APK debug au schéma attendu : ni README, ni
        // release, ni dossier.
        assertEquals(3, candidates.size)
        val outcome = UpdateLogic.decide(candidates, v("0.3.18"))
        val available = outcome as UpdateLogic.CheckOutcome.Available
        assertEquals(v("0.3.19"), available.candidate.version)
        assertEquals(17850538L, available.candidate.sizeBytes)
        // Compagnon .sha256 rattaché au bon APK.
        assertTrue(
            available.candidate.sha256Url!!.endsWith(".apk.sha256"),
        )
        val older = candidates.first { it.version == v("0.3.10") }
        assertNull(older.sha256Url)
    }

    @Test
    fun `egale ou inferieure jamais proposee`() {
        val candidates = UpdateLogic.parseContents(contentsJson)!!
        val equal = UpdateLogic.decide(candidates, v("0.3.19"))
        assertEquals(
            UpdateLogic.CheckOutcome.UpToDate(v("0.3.19")), equal,
        )
        val newerInstalled = UpdateLogic.decide(candidates, v("0.3.20"))
        assertTrue(newerInstalled is UpdateLogic.CheckOutcome.UpToDate)
    }

    @Test
    fun `reponses vides ou illisibles`() {
        assertEquals(
            UpdateLogic.CheckOutcome.UpToDate(null),
            UpdateLogic.decide(emptyList(), v("0.3.19")),
        )
        assertEquals(0, UpdateLogic.parseContents("[]")!!.size)
        assertNull(UpdateLogic.parseContents("pas du json"))
        // Objet d'erreur GitHub (404/quota) : pas une liste.
        assertNull(
            UpdateLogic.parseContents(
                """{"message":"Not Found","status":"404"}""",
            ),
        )
    }

    @Test
    fun `garde-fou release Play aucune verification`() {
        val now = 1_000_000_000_000L
        // Release : jamais, même en manuel, même jamais contrôlé.
        assertFalse(
            UpdateLogic.shouldCheck(
                testerBuild = false, autoEnabled = true,
                lastCheckMs = 0L, nowMs = now, manual = true,
            ),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                testerBuild = false, autoEnabled = true,
                lastCheckMs = 0L, nowMs = now, manual = false,
            ),
        )
    }

    @Test
    fun `automatique toutes les 5 minutes et interrupteur`() {
        val now = 1_000_000_000_000L
        val day = UpdateLogic.AUTO_CHECK_INTERVAL_MS
        assertTrue(
            UpdateLogic.shouldCheck(true, true, 0L, now, manual = false),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                true, true, now - day + 1, now, manual = false,
            ),
        )
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, now - day, now, manual = false,
            ),
        )
        // Interrupteur coupé : pas d'auto, manuel toujours possible.
        assertFalse(
            UpdateLogic.shouldCheck(true, false, 0L, now, manual = false),
        )
        assertTrue(
            UpdateLogic.shouldCheck(true, false, now, now, manual = true),
        )
    }

    @Test
    fun `retour au premier plan decouvre un depot recent`() {
        // Scénario du retour utilisateur du 2026-12-14 : la
        // 0.3.26 déposée, relance de la 0.3.24 quelques minutes
        // après son dernier contrôle, aucune pastille avec
        // l'intervalle d'1 h. À 5 min : dernier contrôle réussi
        // il y a 6 min, dépôt entre-temps, retour au premier
        // plan, le contrôle part. Il y a 2 min : pas encore.
        val now = 1_000_000_000_000L
        val interval = UpdateLogic.AUTO_CHECK_INTERVAL_MS
        assertEquals(5L * 60L * 1000L, interval)
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, now - 6 * 60L * 1000L, now, manual = false,
            ),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                true, true, now - 2 * 60L * 1000L, now, manual = false,
            ),
        )
    }

    @Test
    fun `manuel puis depot decouverte auto non bloquee`() {
        // Un contrôle manuel ne réarme aucun délai auto : dans
        // UpdateManager, seul un contrôle automatique écrit les
        // horodatages. Ici, dernier succès auto il y a 6 min et
        // vérification manuelle à l'instant : le prochain retour
        // au premier plan contrôle quand même.
        val now = 1_000_000_000_000L
        val hour = UpdateLogic.AUTO_CHECK_INTERVAL_MS
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, now, now, manual = true,
            ),
        )
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, now - 6 * 60L * 1000L, now, manual = false,
                lastFailureMs = 0L,
            ),
        )
    }

    @Test
    fun `echec reseau reessai apres 5 min sans long blocage`() {
        val now = 1_000_000_000_000L
        val retry = UpdateLogic.AUTO_RETRY_AFTER_FAILURE_MS
        assertEquals(5L * 60L * 1000L, retry)
        // Échec il y a 2 min : pas de boucle de retry immédiate.
        assertFalse(
            UpdateLogic.shouldCheck(
                true, true, 0L, now, manual = false,
                lastFailureMs = now - 2 * 60L * 1000L,
            ),
        )
        // Échec il y a 6 min : réessai au premier plan, même si
        // aucun contrôle n'a jamais réussi.
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, 0L, now, manual = false,
                lastFailureMs = now - retry - 60_000L,
            ),
        )
        // Le manuel reste immédiat après un échec auto.
        assertTrue(
            UpdateLogic.shouldCheck(
                true, true, 0L, now, manual = true,
                lastFailureMs = now,
            ),
        )
    }

    @Test
    fun `plus tard masque 24 h cette version seulement`() {
        val now = 1_000_000_000_000L
        val until = now + UpdateLogic.SNOOZE_MS
        assertTrue(
            UpdateLogic.isSnoozed(v("0.3.20"), v("0.3.20"), until, now),
        )
        // Version encore plus récente : réapparaît immédiatement.
        assertFalse(
            UpdateLogic.isSnoozed(v("0.3.21"), v("0.3.20"), until, now),
        )
        // Délai écoulé : reproposée.
        assertFalse(
            UpdateLogic.isSnoozed(v("0.3.20"), v("0.3.20"), until, until),
        )
        assertFalse(
            UpdateLogic.isSnoozed(v("0.3.20"), null, until, now),
        )
    }

    @Test
    fun `sha256 lecture et comparaison`() {
        val hex = UpdateLogic.sha256Hex("IsyCloudBuddy".toByteArray())
        assertEquals(64, hex.length)
        // Format sha256sum : empreinte + deux espaces + nom.
        assertEquals(
            hex,
            UpdateLogic.parseSha256File(
                "$hex  IsyCloudBuddy-0.3.20-debug.apk\n",
            ),
        )
        assertEquals(hex, UpdateLogic.parseSha256File(hex.uppercase()))
        assertNull(UpdateLogic.parseSha256File("pas une empreinte"))
        assertTrue(UpdateLogic.sha256Matches(hex.uppercase(), hex))
        assertFalse(
            UpdateLogic.sha256Matches(
                hex, UpdateLogic.sha256Hex("autre".toByteArray()),
            ),
        )
    }

    @Test
    fun `pastille du titre selon etat connu`() {
        val badge = UpdateLogic::titleBadge
        // Disponible non téléchargée : pastille cyan.
        assertEquals(
            UpdateLogic.TitleBadge.TO_DOWNLOAD,
            badge(true, v("0.3.21"), v("0.3.22"), false),
        )
        // Téléchargée prête : pastille verte jusqu'à installation.
        assertEquals(
            UpdateLogic.TitleBadge.READY_TO_INSTALL,
            badge(true, v("0.3.21"), v("0.3.22"), true),
        )
        // À jour / rien de connu / déjà installée : aucune.
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            badge(true, v("0.3.22"), v("0.3.22"), true),
        )
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            badge(true, v("0.3.22"), null, false),
        )
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            badge(true, v("0.3.22"), v("0.3.21"), false),
        )
        // Release Play : jamais, même si un état traînait.
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            badge(false, v("0.3.21"), v("0.3.22"), false),
        )
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            badge(false, v("0.3.21"), v("0.3.22"), true),
        )
    }

    @Test
    fun `pastille persistante malgre plus tard et auto coupee`() {
        // Simulation entre lancements : seul l'état persisté
        // (version connue + téléchargée ou non) décide, ni le
        // « Plus tard » de la bande ni l'interrupteur auto
        // n'entrent dans le calcul de la pastille.
        val now = 1_000_000L
        val until = now + UpdateLogic.SNOOZE_MS
        assertTrue(
            UpdateLogic.isSnoozed(v("0.3.22"), v("0.3.22"), until, now),
        )
        assertEquals(
            UpdateLogic.TitleBadge.TO_DOWNLOAD,
            UpdateLogic.titleBadge(true, v("0.3.21"), v("0.3.22"), false),
        )
        assertFalse(
            UpdateLogic.shouldCheck(
                testerBuild = true, autoEnabled = false,
                lastCheckMs = 0L, nowMs = now, manual = false,
            ),
        )
        assertEquals(
            UpdateLogic.TitleBadge.TO_DOWNLOAD,
            UpdateLogic.titleBadge(true, v("0.3.21"), v("0.3.22"), false),
        )
        // Après installation de la 0.3.22, le même état persisté
        // ne lève plus de pastille.
        assertEquals(
            UpdateLogic.TitleBadge.NONE,
            UpdateLogic.titleBadge(true, v("0.3.22"), v("0.3.22"), true),
        )
    }

    @Test
    fun `telechargement uniquement depuis GitHub`() {
        assertTrue(
            UpdateLogic.isTrustedDownloadUrl(
                "https://raw.githubusercontent.com/MarcoCMG/" +
                    "IsyCloudBuddy/main/download/x.apk",
            ),
        )
        assertFalse(
            UpdateLogic.isTrustedDownloadUrl(
                "https://exemple-malveillant.test/x.apk",
            ),
        )
        assertFalse(UpdateLogic.isTrustedDownloadUrl("pas une url"))
    }
}
