package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.TITAN_LOCAL_REGISTERS
import fr.sos82.isycloudbuddy.domain.TitanBackup
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.52-dev : micro-onduleur sur prise backup Titan.
 * Relevé réel de référence : 667 = -154 W, 11039 = 1,
 * 2278 = 257 W, 11034 = 3 804 Wh, 11035 = 1 252 Wh.
 */
class V0352Test {

    private val reel = parseTitanLocal(
        deviceId = 1L,
        label = "Titan",
        jsonText = """{"667":-154,"11039":1,"2278":257,""" +
            """"11034":3804,"11035":1252}""",
        fetchedAtMs = 0L,
        backupMicroOptIn = true,
    )

    @Test
    fun registresLusEtSigneInverse() {
        assertTrue(
            TITAN_LOCAL_REGISTERS.containsAll(
                listOf(667, 11039, 11035, 11034, 2278),
            ),
        )
        assertTrue(reel.backupMicroDetected)
        // -154 W entrant = 154 W de production affichée.
        assertEquals(154.0, reel.backupMicroProductionW!!, 0.0)
        assertEquals(1252.0, reel.backupMicroDayWh!!, 0.0)
        assertEquals(3804.0, reel.backupMicroTotalWh!!, 0.0)
        assertEquals(257.0, reel.acOutW!!, 0.0)
    }

    @Test
    fun detectionParEnergieJourSeule() {
        val data = TitanLocalData(
            deviceId = 1L, label = "Titan",
            backupPowerW = 0.0, backupMicroDayWh = 12.0,
            backupMicroOptIn = true,
        )
        assertTrue(data.backupMicroDetected)
        assertEquals(0.0, data.backupMicroProductionW!!, 0.0)
    }

    @Test
    fun absentAucuneMention() {
        val data = TitanLocalData(
            deviceId = 1L, label = "Titan",
            backupPowerW = 0.0, backupMode = 0,
            backupMicroDayWh = 0.0,
        )
        assertFalse(data.backupMicroDetected)
        assertNull(data.backupMicroProductionW)
        assertTrue(
            TitanBackup.rows(
                data, expert = true,
                powerText = { "$it W" },
                energyText = { "$it Wh" },
            ).isEmpty(),
        )
        assertNull(TitanBackup.totalProductionW(listOf(data)))
    }

    @Test
    fun lignesSimpleEtExpert() {
        val simple = TitanBackup.rows(
            reel, expert = false,
            powerText = { "${it.toInt()} W" },
            energyText = { "${it.toInt()} Wh" },
        )
        assertEquals(
            listOf(
                "Micro-onduleur (prise backup)" to "154 W",
                "Énergie micro du jour (lue)" to "1252 Wh",
            ),
            simple,
        )
        val expert = TitanBackup.rows(
            reel, expert = true,
            powerText = { "${it.toInt()} W" },
            energyText = { "${it.toInt()} Wh" },
        )
        assertEquals(4, expert.size)
        assertEquals(
            "Énergie micro cumulée (lue)" to "3804 Wh",
            expert[2],
        )
        assertEquals(
            "Sortie AC totale (local)" to "257 W",
            expert[3],
        )
    }

    @Test
    fun consommationAfficheeCommeTelle() {
        val data = TitanLocalData(
            deviceId = 1L, label = "Titan",
            backupPowerW = 80.0, backupMode = 1,
            backupMicroOptIn = true,
        )
        val rows = TitanBackup.rows(
            data, expert = false,
            powerText = { "${it.toInt()} W" },
            energyText = { "${it.toInt()} Wh" },
        )
        assertEquals(
            "Prise backup (consommation)" to "80 W",
            rows.first(),
        )
    }

    @Test
    fun diagnosticBilanAvecSansMicro() {
        // Résidu +154 sans micro, 0 en l'ajoutant aux
        // sources : production non comptée.
        assertEquals(
            0.0, TitanBackup.residualWithMicro(154.0, 154.0),
            0.0,
        )
        assertTrue(
            TitanBackup.verdictText(154.0, 154.0)
                .contains("pas encore comptée"),
        )
        // Résidu 0 sans micro, -154 avec : déjà comptée.
        assertEquals(
            -154.0, TitanBackup.residualWithMicro(0.0, 154.0),
            0.0,
        )
        assertTrue(
            TitanBackup.verdictText(0.0, 154.0)
                .contains("déjà comptée"),
        )
        // Les deux loin de 0 : non tranché, dit honnêtement.
        assertTrue(
            TitanBackup.verdictText(600.0, 154.0)
                .contains("non tranché"),
        )
    }

    @Test
    fun totalPlusieursTitan() {
        val autre = TitanLocalData(
            deviceId = 2L, label = "Titan 2",
            backupPowerW = -46.0, backupMode = 1,
            backupMicroOptIn = true,
        )
        // 154 + 46 = 200 W, recoupable à la main.
        assertEquals(
            200.0,
            TitanBackup.totalProductionW(listOf(reel, autre))!!,
            0.0,
        )
    }
    @Test
    fun optInDesactiveParDefautRienAffiche() {
        // Même relevé réel, sans opt-in : présent en brut
        // (proposable dans le réglage) mais ni affiché,
        // ni compté, ni historisé.
        val sansOptIn = parseTitanLocal(
            deviceId = 1L,
            label = "Titan",
            jsonText = """{"667":-154,"11039":1,""" +
                """"11035":1252}""",
            fetchedAtMs = 0L,
        )
        assertTrue(sansOptIn.backupMicroPresent)
        assertFalse(sansOptIn.backupMicroDetected)
        assertNull(sansOptIn.backupMicroProductionW)
        assertTrue(
            TitanBackup.rows(
                sansOptIn, expert = true,
                powerText = { "$it W" },
                energyText = { "$it Wh" },
            ).isEmpty(),
        )
        assertNull(
            TitanBackup.totalProductionW(listOf(sansOptIn)),
        )
        // Config par défaut : désactivé.
        assertFalse(
            fr.sos82.isycloudbuddy.domain.TitanLocalConfig(
                deviceId = 1L, label = "Titan", host = "x",
            ).backupMicroEnabled,
        )
    }
}
