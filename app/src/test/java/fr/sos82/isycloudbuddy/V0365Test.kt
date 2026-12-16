package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.firmwareLines
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.TariffBreakdown
import fr.sos82.isycloudbuddy.domain.economicBalance
import fr.sos82.isycloudbuddy.domain.firmwareSummary
import fr.sos82.isycloudbuddy.domain.subscriptionForPeriod
import fr.sos82.isycloudbuddy.domain.wallHeroWidthDp
import fr.sos82.isycloudbuddy.domain.wallHouseW
import fr.sos82.isycloudbuddy.domain.wallSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.65-dev : mural sobre d'après capture téléphone paysage.
 * Colonne droite entière (heure, 4 données + borne, Live),
 * Hero jamais plus haut que l'écran, Maison cohérente.
 */
class V0365Test {

    @Test
    fun colonneDroiteTientTelephoneEtTablette() {
        // Téléphone paysage ~360 dp, 5 données (borne présente).
        val phone = wallSizing(360f, metricCount = 5, showClock = true, sober = true)
        assertTrue(
            "téléphone ${phone.estimatedHeightDp} <= 336",
            phone.estimatedHeightDp <= 336f,
        )
        // Tablette paysage : heure 110 conservée.
        val tablet = wallSizing(800f, metricCount = 5, showClock = true, sober = true)
        assertEquals(110f, tablet.clockSp, 0.01f)
        assertEquals(46f, tablet.metricSp, 0.01f)
        assertTrue(tablet.estimatedHeightDp <= 776f)
        // Sans borne (4 données) sur téléphone : tient aussi.
        val phone4 = wallSizing(360f, metricCount = 4, showClock = true, sober = true)
        assertTrue(phone4.estimatedHeightDp <= 336f)
    }

    @Test
    fun heroJamaisPlusHautQueEcran() {
        // Colonne téléphone paysage : 530 x 336 dp.
        val w = wallHeroWidthDp(530f, 336f)
        assertTrue("hauteur ${w * 730f / 832f} <= 336", w * 730f / 832f <= 336.01f)
        // Tablette : la largeur de colonne fait foi.
        assertEquals(840f, wallHeroWidthDp(840f, 776f), 0.01f)
    }

    @Test
    fun maisonBilanNegatifAfficheCloudLu() {
        // Capture 2026-12-16 : Maison 0 W (bilan planché),
        // import 71 W, charge batterie 1,80 kW.
        val live = LivePower(
            consumptionW = 0.0,
            consumptionCloudW = 245.0,
            consumptionFromBalance = true,
            houseBalanceNegativeW = -612.0,
            gridPowerW = 71.0,
        )
        assertEquals(245.0, wallHouseW(live)!!, 0.01)
    }

    @Test
    fun carteFirmwareEtatsEtVersion() {
        val lines = firmwareLines(
            listOf(
                Device(1, "Titan 1", "battery",
                    softwareVersion = "1.2.3", upgradeAvailable = false),
                Device(2, "Titan 2", "battery",
                    softwareVersion = null, upgradeAvailable = true),
                // État non remonté : aucune mention.
                Device(3, "Compteur", "meter", upgradeAvailable = null),
            )
        )
        assertEquals(2, lines.size)
        assertEquals("1.2.3", lines[0].version)
        assertEquals("À jour", lines[0].stateLabel)
        assertEquals(null, lines[1].version)
        assertEquals("Mise à jour disponible", lines[1].stateLabel)
        assertEquals(
            "Mise à jour disponible pour 1 appareil(s)",
            firmwareSummary(lines),
        )
        assertEquals(
            "Aucune nouvelle mise à jour",
            firmwareSummary(lines.take(1)),
        )
        assertEquals(null, firmwareSummary(emptyList()))
    }

    @Test
    fun abonnementProratiseEtBilan() {
        val dec = java.time.LocalDate.of(2026, 12, 16)
        // 15,50 €/mois en décembre (31 jours) : 0,50 €/jour.
        assertEquals(
            0.50,
            subscriptionForPeriod(15.50, Period.DAY, dec), 0.001,
        )
        assertEquals(
            15.50,
            subscriptionForPeriod(15.50, Period.MONTH, dec), 0.001,
        )
        assertEquals(
            186.0,
            subscriptionForPeriod(15.50, Period.YEAR, dec), 0.001,
        )
        // Défaut 0 : strictement inchangé.
        assertEquals(
            0.0, subscriptionForPeriod(0.0, Period.DAY, dec), 0.0,
        )
        // Bilan : gains 3,00 - import 2,00 - abonnement 0,50
        // = +0,50 €. Sans abonnement : +1,00 €.
        val breakdown = TariffBreakdown(
            importKwhByPost = mapOf("Base" to 10.0),
            importKwh = 10.0, exportKwh = 0.0,
            productionKwh = 15.0, importCostEur = 2.0,
        )
        val withSub = economicBalance(
            15.0, 0.0, breakdown, 0.0, subscriptionEur = 0.50,
        )!!
        assertEquals(3.0, withSub.selfValuedEur, 0.001)
        assertEquals(0.50, withSub.balanceEur, 0.001)
        val without = economicBalance(15.0, 0.0, breakdown, 0.0)!!
        assertEquals(1.0, without.balanceEur, 0.001)
    }

    @Test
    fun maisonNormaleInchangeeEtRepliBilan() {
        assertEquals(
            424.0,
            wallHouseW(LivePower(consumptionW = 424.0))!!, 0.01,
        )
        // Lecture absente : bilan AC toit 1000 + réseau 200
        // - batterie AC 400 - borne 0 = 800 W.
        val live = LivePower(
            pvPowerW = 1000.0, gridPowerW = 200.0, batteryPowerW = 400.0,
        )
        assertEquals(800.0, wallHouseW(live)!!, 0.01)
    }
}
