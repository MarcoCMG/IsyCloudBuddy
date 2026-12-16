package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.ContractType
import fr.sos82.isycloudbuddy.domain.HcRange
import fr.sos82.isycloudbuddy.domain.HistorySample
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import fr.sos82.isycloudbuddy.domain.economicBalance
import fr.sos82.isycloudbuddy.domain.estimatePeriodCost
import fr.sos82.isycloudbuddy.domain.integrateSamples
import fr.sos82.isycloudbuddy.domain.HcSeason
import fr.sos82.isycloudbuddy.domain.hcRangesOverlap
import fr.sos82.isycloudbuddy.domain.hcUnionMinutes
import fr.sos82.isycloudbuddy.domain.SUPER_OFF_PEAK_LABEL
import fr.sos82.isycloudbuddy.domain.TariffBreakdown
import fr.sos82.isycloudbuddy.domain.nextTariffChange
import fr.sos82.isycloudbuddy.domain.priceAt
import fr.sos82.isycloudbuddy.domain.priceForPostLabel
import fr.sos82.isycloudbuddy.domain.tempoDateAt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TariffsTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    private fun ms(dateTime: String): Long =
        LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    private fun sample(at: String, gridW: Double, pvW: Double = 0.0) =
        HistorySample(
            stationId = 1L, atMs = ms(at), pvPowerW = pvW,
            consumptionW = gridW, gridPowerW = gridW,
            batteryPowerW = 0.0, evPowerW = 0.0, batterySocPercent = 50.0,
        )

    @Test
    fun `prix en cours HP HC et Tempo`() {
        val hphc = TariffSettings(
            contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
            hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
        )
        assertEquals(
            0.20,
            priceAt(hphc, Instant.ofEpochMilli(ms("2026-12-12T12:00")), zone, emptyMap())
                .priceEurKwh!!, 1e-9,
        )
        assertEquals(
            0.10,
            priceAt(hphc, Instant.ofEpochMilli(ms("2026-12-12T23:30")), zone, emptyMap())
                .priceEurKwh!!, 1e-9,
        )
        assertEquals(
            0.10,
            priceAt(hphc, Instant.ofEpochMilli(ms("2026-12-12T05:59")), zone, emptyMap())
                .priceEurKwh!!, 1e-9,
        )
        val tempo = TariffSettings(
            contract = ContractType.TEMPO,
            tempoRedHp = 0.65, tempoRedHc = 0.15,
        )
        val colors = mapOf(LocalDate.of(2026, 12, 12) to TempoColor.RED)
        val redHp = priceAt(
            tempo, Instant.ofEpochMilli(ms("2026-12-12T12:00")), zone, colors,
        )
        assertEquals(0.65, redHp.priceEurKwh!!, 1e-9)
        assertEquals("Tempo rouge · HP", redHp.label)
        // Avant 6 h : couleur de la veille (inconnue ici).
        val night = priceAt(
            tempo, Instant.ofEpochMilli(ms("2026-12-12T05:00")), zone, colors,
        )
        assertNull(night.priceEurKwh)
        assertTrue(night.tempoUnknown)
        assertEquals(
            LocalDate.of(2026, 12, 11),
            tempoDateAt(Instant.ofEpochMilli(ms("2026-12-12T05:59")), zone),
        )
        assertEquals(
            LocalDate.of(2026, 12, 12),
            tempoDateAt(Instant.ofEpochMilli(ms("2026-12-12T06:00")), zone),
        )
    }

    @Test
    fun `integration decoupee a la frontiere HC`() {
        // 21 h 50 → 22 h 10, import constant 1 000 W, HC dès 22 h.
        // 10 min HP + 10 min HC = 1/6 + 1/6 kWh ; coût
        // 1/6×0,20 + 1/6×0,10 = 0,05 € exactement.
        val settings = TariffSettings(
            contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
            hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
        )
        val samples = listOf(
            sample("2026-12-12T21:50", 1000.0),
            sample("2026-12-12T22:10", 1000.0),
        )
        val result = integrateSamples(
            samples, settings, emptyMap(), zone,
            ms("2026-12-12T21:50"), ms("2026-12-12T22:10"),
        )
        assertEquals(1.0 / 3.0, result.importKwh, 1e-9)
        assertEquals(1.0 / 6.0, result.importKwhByPost["HP"]!!, 1e-9)
        assertEquals(1.0 / 6.0, result.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(0.05, result.importCostEur!!, 1e-9)
        assertEquals(1.0, result.coverage, 1e-9)
    }

    @Test
    fun `integration changement de couleur Tempo a 6 h`() {
        // 05 h 50 → 06 h 10, import 1 200 W constant.
        // Avant 6 h : journée Tempo du 11, rouge HC (0,15) ;
        // après 6 h : journée du 12, bleu HP (0,16).
        // Chaque segment : 1 200 W × 10 min = 0,2 kWh.
        // Coût : 0,2×0,15 + 0,2×0,16 = 0,062 €.
        val settings = TariffSettings(
            contract = ContractType.TEMPO,
            tempoRedHc = 0.15, tempoBlueHp = 0.16,
        )
        val colors = mapOf(
            LocalDate.of(2026, 12, 11) to TempoColor.RED,
            LocalDate.of(2026, 12, 12) to TempoColor.BLUE,
        )
        val samples = listOf(
            sample("2026-12-12T05:50", 1200.0),
            sample("2026-12-12T06:10", 1200.0),
        )
        val result = integrateSamples(
            samples, settings, colors, zone,
            ms("2026-12-12T05:50"), ms("2026-12-12T06:10"),
        )
        assertEquals(0.4, result.importKwh, 1e-9)
        assertEquals(0.2, result.importKwhByPost["Tempo rouge · HC"]!!, 1e-9)
        assertEquals(0.2, result.importKwhByPost["Tempo bleu · HP"]!!, 1e-9)
        assertEquals(0.062, result.importCostEur!!, 1e-9)
    }

    @Test
    fun `trou dans l historique non integre`() {
        val settings = TariffSettings(contract = ContractType.BASE, basePrice = 0.20)
        val samples = listOf(
            sample("2026-12-12T10:00", 1000.0),
            sample("2026-12-12T12:00", 1000.0),
        )
        val result = integrateSamples(
            samples, settings, emptyMap(), zone,
            ms("2026-12-12T10:00"), ms("2026-12-12T12:00"),
        )
        assertEquals(0.0, result.importKwh, 1e-9)
        assertEquals(0.0, result.coverage, 1e-9)
    }

    @Test
    fun `estimation theorique HP HC`() {
        // HC 22 h–6 h = 8 h/24 = 1/3. Import cloud 90 kWh →
        // HP 60 kWh × 0,20 + HC 30 kWh × 0,10 = 12 + 3 = 15 €.
        val settings = TariffSettings(
            contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
            hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
        )
        val estimate = estimatePeriodCost(90.0, 10.0, 100.0, settings, null)
        assertEquals(60.0, estimate.breakdown.importKwhByPost["HP"]!!, 1e-9)
        assertEquals(30.0, estimate.breakdown.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(15.0, estimate.breakdown.importCostEur!!, 1e-9)
        assertTrue(estimate.methodLabel.startsWith("Estimation"))
    }

    @Test
    fun `bilan economique se recoupe`() {
        // Production 100, export 10, import 90 (coût 15 €, prix moyen 1/6).
        // Autoconsommation 90 × 1/6 = 15 € ; injection 10 × 0,04 = 0,40 ;
        // bilan = 15 + 0,40 − 15 = 0,40 €.
        val settings = TariffSettings(
            contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
            feedInPrice = 0.04,
        )
        val estimate = estimatePeriodCost(90.0, 10.0, 100.0, settings, null)
        val balance = economicBalance(100.0, 10.0, estimate.breakdown, 0.04)!!
        assertEquals(15.0, balance.selfValuedEur, 1e-9)
        assertEquals(0.40, balance.feedInGainEur, 1e-9)
        assertEquals(15.0, balance.importCostEur, 1e-9)
        assertEquals(0.40, balance.balanceEur, 1e-9)
    }
    // --- v0.3.11 : double plage HC + saisons été/hiver ---

    private fun seasonalSettings() = TariffSettings(
        contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
        // Hiver : 22 h–6 h + 12 h–14 h = 8 + 2 = 10 h HC.
        hcRanges = listOf(
            HcRange(22 * 60, 6 * 60), HcRange(12 * 60, 14 * 60),
        ),
        hcSeasonalEnabled = true,
        // Été : 23 h–7 h + 13 h–15 h = 8 + 2 = 10 h HC.
        hcRangesSummer = listOf(
            HcRange(23 * 60, 7 * 60), HcRange(13 * 60, 15 * 60),
        ),
        summerStartMonth = 4, summerStartDay = 1,
        winterStartMonth = 11, winterStartDay = 1,
    )

    @Test
    fun `double plage et saisons prix en cours`() {
        val settings = seasonalSettings()
        fun price(at: String) = priceAt(
            settings, Instant.ofEpochMilli(ms(at)), zone, emptyMap(),
        ).priceEurKwh!!
        // Hiver (15 janvier) : midi HC dès 12 h, 6 h 30 déjà HP.
        assertEquals(0.10, price("2026-01-15T12:30"), 1e-9)
        assertEquals(0.20, price("2026-01-15T06:30"), 1e-9)
        assertEquals(0.10, price("2026-01-15T23:30"), 1e-9)
        // Été (15 juillet) : midi HC seulement dès 13 h, nuit jusqu'à 7 h.
        assertEquals(0.20, price("2026-07-15T12:30"), 1e-9)
        assertEquals(0.10, price("2026-07-15T13:30"), 1e-9)
        assertEquals(0.10, price("2026-07-15T06:30"), 1e-9)
        assertEquals(0.20, price("2026-07-15T22:30"), 1e-9)
        // Bornes de saison : 31 mars hiver, 1er avril été,
        // 31 octobre été, 1er novembre hiver.
        assertEquals(
            HcSeason.WINTER, settings.seasonAt(LocalDate.of(2026, 3, 31)),
        )
        assertEquals(
            HcSeason.SUMMER, settings.seasonAt(LocalDate.of(2026, 4, 1)),
        )
        assertEquals(
            HcSeason.SUMMER, settings.seasonAt(LocalDate.of(2026, 10, 31)),
        )
        assertEquals(
            HcSeason.WINTER, settings.seasonAt(LocalDate.of(2026, 11, 1)),
        )
        // Total HC : 10 h dans les deux saisons, sans double compte.
        assertEquals(600, settings.hcMinutesPerDay(LocalDate.of(2026, 1, 15)))
        assertEquals(600, settings.hcMinutesPerDay(LocalDate.of(2026, 7, 15)))
    }

    @Test
    fun `chevauchement detecte et union sans double compte`() {
        // 22 h–6 h (8 h) + 5 h–7 h (2 h) : union 22 h–7 h = 9 h.
        val ranges = listOf(
            HcRange(22 * 60, 6 * 60), HcRange(5 * 60, 7 * 60),
        )
        assertTrue(hcRangesOverlap(ranges))
        assertEquals(540, hcUnionMinutes(ranges))
    }

    @Test
    fun `integration decoupee a la frontiere de saison`() {
        val settings = seasonalSettings()
        // 31 mars (hiver) 12 h 50 → 13 h 10, import 1 000 W :
        // tout en HC de midi (12–14 h) : 1/3 kWh × 0,10 = 0,0333 €.
        val winter = integrateSamples(
            listOf(
                sample("2026-03-31T12:50", 1000.0),
                sample("2026-03-31T13:10", 1000.0),
            ),
            settings, emptyMap(), zone,
            ms("2026-03-31T12:50"), ms("2026-03-31T13:10"),
        )
        assertEquals(1.0 / 3.0, winter.importKwh, 1e-9)
        assertEquals(1.0 / 30.0, winter.importCostEur!!, 1e-9)
        // 1er avril (été), mêmes heures : HC de midi dès 13 h,
        // donc 10 min HP (1/6 kWh × 0,20) + 10 min HC
        // (1/6 kWh × 0,10) = 0,05 €. Recoupé à la main.
        val summer = integrateSamples(
            listOf(
                sample("2026-04-01T12:50", 1000.0),
                sample("2026-04-01T13:10", 1000.0),
            ),
            settings, emptyMap(), zone,
            ms("2026-04-01T12:50"), ms("2026-04-01T13:10"),
        )
        assertEquals(1.0 / 3.0, summer.importKwh, 1e-9)
        assertEquals(0.05, summer.importCostEur!!, 1e-9)
        assertEquals(
            1.0 / 6.0, summer.importKwhByPost["HP"]!!, 1e-9,
        )
        assertEquals(
            1.0 / 6.0, summer.importKwhByPost["HC"]!!, 1e-9,
        )
    }

    @Test
    fun `prochain changement tarifaire selon la saison`() {
        val settings = seasonalSettings()
        // Hiver 11 h → HC à 12 h. Été 11 h → HC à 13 h.
        val winter = nextTariffChange(
            settings,
            Instant.ofEpochMilli(ms("2026-01-15T11:00")),
            zone, emptyMap(),
        )!!
        assertEquals(ms("2026-01-15T12:00"), winter.first)
        assertEquals("HC", winter.second.label)
        val summer = nextTariffChange(
            settings,
            Instant.ofEpochMilli(ms("2026-07-15T11:00")),
            zone, emptyMap(),
        )!!
        assertEquals(ms("2026-07-15T13:00"), summer.first)
        assertEquals("HC", summer.second.label)
        // Base : aucun changement.
        assertNull(
            nextTariffChange(
                TariffSettings(contract = ContractType.BASE),
                Instant.ofEpochMilli(ms("2026-01-15T11:00")),
                zone, emptyMap(),
            ),
        )
    }

    @Test
    fun `estimation theorique double plage`() {
        // HC 10 h/24 : import 24 kWh → HC 10, HP 14 ;
        // coût 14 × 0,20 + 10 × 0,10 = 2,80 + 1,00 = 3,80 €.
        val estimate = estimatePeriodCost(
            24.0, 0.0, 0.0, seasonalSettings(), null,
            referenceDate = LocalDate.of(2026, 1, 15),
        )
        assertEquals(14.0, estimate.breakdown.importKwhByPost["HP"]!!, 1e-9)
        assertEquals(10.0, estimate.breakdown.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(3.80, estimate.breakdown.importCostEur!!, 1e-9)
    }

    @Test
    fun `migration douce anciens reglages une plage`() {
        // JSON d'avant la v0.3.11 : aucun champ saison, une plage.
        val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
        }
        val decoded = json.decodeFromString<TariffSettings>(
            """{"contract":"HPHC","hpPrice":0.21,"hcPrice":0.16,""" +
                """"hcRanges":[{"startMinute":1320,"endMinute":360}]}""",
        )
        assertEquals(0.21, decoded.hpPrice, 1e-9)
        assertEquals(1, decoded.hcRanges.size)
        assertEquals(1320, decoded.hcRanges[0].startMinute)
        assertTrue(!decoded.hcSeasonalEnabled)
        assertTrue(decoded.hcRangesSummer.isEmpty())
        // Comportement inchangé : 23 h 30 HC, 12 h HP, toute l'année.
        assertTrue(
            decoded.isHcAt(
                LocalDateTime.of(2026, 7, 15, 23, 30),
            ),
        )
        assertTrue(
            !decoded.isHcAt(
                LocalDateTime.of(2026, 7, 15, 12, 0),
            ),
        )
    }

    // --- Heures super creuses : poste optionnel, désactivé par défaut ---

    private fun superSettings(
        range: HcRange = HcRange(2 * 60, 4 * 60),
    ) = TariffSettings(
        contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
        hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
        superOffPeakEnabled = true,
        superOffPeakPrice = 0.05,
        superOffPeakRange = range,
    )

    @Test
    fun `super creuses desactivees chiffres strictement inchanges`() {
        // Mêmes réglages, avec prix/plage super creuses renseignés
        // mais poste désactivé, contre réglages sans le poste :
        // prix, intégration, estimation et prochain changement
        // doivent être identiques au centime près.
        val without = TariffSettings(
            contract = ContractType.HPHC, hpPrice = 0.20, hcPrice = 0.10,
            hcRanges = listOf(HcRange(22 * 60, 6 * 60)),
        )
        val disabled = without.copy(
            superOffPeakEnabled = false,
            superOffPeakPrice = 0.05,
            superOffPeakRange = HcRange(2 * 60, 4 * 60),
        )
        assertNull(disabled.activeSuperOffPeakRange())
        assertEquals(0, disabled.superOffPeakMinutesPerDay())
        for (at in listOf(
            "2026-12-12T01:00", "2026-12-12T03:00",
            "2026-12-12T12:00", "2026-12-12T23:30",
        )) {
            assertEquals(
                priceAt(without, Instant.ofEpochMilli(ms(at)), zone, emptyMap()),
                priceAt(disabled, Instant.ofEpochMilli(ms(at)), zone, emptyMap()),
            )
        }
        val samples = listOf(
            sample("2026-12-12T01:00", 1000.0),
            sample("2026-12-12T05:00", 1000.0),
        )
        val args = Triple(
            ms("2026-12-12T01:00"), ms("2026-12-12T05:00"), 5 * 3_600_000L,
        )
        assertEquals(
            integrateSamples(
                samples, without, emptyMap(), zone,
                args.first, args.second, args.third,
            ),
            integrateSamples(
                samples, disabled, emptyMap(), zone,
                args.first, args.second, args.third,
            ),
        )
        assertEquals(
            estimatePeriodCost(
                90.0, 10.0, 100.0, without, null,
                referenceDate = LocalDate.of(2026, 12, 12),
            ),
            estimatePeriodCost(
                90.0, 10.0, 100.0, disabled, null,
                referenceDate = LocalDate.of(2026, 12, 12),
            ),
        )
        assertEquals(
            nextTariffChange(
                without, Instant.ofEpochMilli(ms("2026-12-12T01:00")),
                zone, emptyMap(),
            ),
            nextTariffChange(
                disabled, Instant.ofEpochMilli(ms("2026-12-12T01:00")),
                zone, emptyMap(),
            ),
        )
        // Base désactivé : aucun prochain changement, comme avant.
        assertNull(
            nextTariffChange(
                TariffSettings(
                    contract = ContractType.BASE,
                    superOffPeakPrice = 0.05,
                ),
                Instant.ofEpochMilli(ms("2026-12-12T01:00")),
                zone, emptyMap(),
            ),
        )
    }

    @Test
    fun `super creuses actives decoupe des couts`() {
        // HC 22 h–6 h à 0,10, super creuses 2 h–4 h à 0,05,
        // import constant 1 000 W de 1 h à 5 h :
        // 1 h–2 h HC 1 kWh, 2 h–4 h super 2 kWh, 4 h–5 h HC 1 kWh.
        // Coût : 2 × 0,10 + 2 × 0,05 = 0,30 € exactement.
        val settings = superSettings()
        assertEquals(
            HcRange(2 * 60, 4 * 60), settings.activeSuperOffPeakRange(),
        )
        assertEquals(120, settings.superOffPeakMinutesPerDay())
        assertEquals(
            120,
            settings.superOffPeakOverlapHcMinutes(
                LocalDate.of(2026, 12, 12),
            ),
        )
        val price = priceAt(
            settings, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
            zone, emptyMap(),
        )
        assertEquals(0.05, price.priceEurKwh!!, 1e-9)
        assertEquals(SUPER_OFF_PEAK_LABEL, price.label)
        assertTrue(price.isSuperOffPeak)
        val result = integrateSamples(
            listOf(
                sample("2026-12-12T01:00", 1000.0),
                sample("2026-12-12T05:00", 1000.0),
            ),
            settings, emptyMap(), zone,
            ms("2026-12-12T01:00"), ms("2026-12-12T05:00"),
            maxGapMs = 5 * 3_600_000L,
        )
        assertEquals(4.0, result.importKwh, 1e-9)
        assertEquals(2.0, result.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(
            2.0, result.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!, 1e-9,
        )
        assertEquals(0.30, result.importCostEur!!, 1e-9)
        // Prochain changement : entrée en super creuses à 2 h,
        // retour HC à 4 h.
        val entry = nextTariffChange(
            settings, Instant.ofEpochMilli(ms("2026-12-12T01:00")),
            zone, emptyMap(),
        )!!
        assertEquals(ms("2026-12-12T02:00"), entry.first)
        assertEquals(SUPER_OFF_PEAK_LABEL, entry.second.label)
        val exit = nextTariffChange(
            settings, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
            zone, emptyMap(),
        )!!
        assertEquals(ms("2026-12-12T04:00"), exit.first)
        assertEquals("HC", exit.second.label)
    }

    @Test
    fun `super creuses prioritaires sur les heures pleines`() {
        // Super creuses 12 h–14 h, en pleine plage HP (HC 22 h–6 h) :
        // le prix super creuses remplace le prix HP, sans
        // chevauchement HC. Import 1 000 W de 11 h à 15 h :
        // HP 2 kWh × 0,20 + super 2 kWh × 0,05 = 0,50 €.
        val settings = superSettings(HcRange(12 * 60, 14 * 60))
        assertEquals(
            0,
            settings.superOffPeakOverlapHcMinutes(
                LocalDate.of(2026, 12, 12),
            ),
        )
        val price = priceAt(
            settings, Instant.ofEpochMilli(ms("2026-12-12T13:00")),
            zone, emptyMap(),
        )
        assertEquals(0.05, price.priceEurKwh!!, 1e-9)
        assertTrue(price.isSuperOffPeak)
        assertTrue(!price.isHc)
        val result = integrateSamples(
            listOf(
                sample("2026-12-12T11:00", 1000.0),
                sample("2026-12-12T15:00", 1000.0),
            ),
            settings, emptyMap(), zone,
            ms("2026-12-12T11:00"), ms("2026-12-12T15:00"),
            maxGapMs = 5 * 3_600_000L,
        )
        assertEquals(2.0, result.importKwhByPost["HP"]!!, 1e-9)
        assertEquals(
            2.0, result.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!, 1e-9,
        )
        assertEquals(0.50, result.importCostEur!!, 1e-9)
    }

    @Test
    fun `super creuses traversant minuit`() {
        // Super creuses 23 h–1 h à 0,05, HC 22 h–6 h à 0,10.
        // Import 1 000 W de 22 h à 2 h le lendemain :
        // HC 22 h–23 h + 1 h–2 h = 2 kWh, super 23 h–1 h = 2 kWh.
        // Coût : 2 × 0,10 + 2 × 0,05 = 0,30 €.
        val settings = superSettings(HcRange(23 * 60, 1 * 60))
        assertEquals(120, settings.superOffPeakMinutesPerDay())
        fun price(at: String) = priceAt(
            settings, Instant.ofEpochMilli(ms(at)), zone, emptyMap(),
        )
        assertEquals("HC", price("2026-12-12T22:30").label)
        assertEquals(SUPER_OFF_PEAK_LABEL, price("2026-12-12T23:30").label)
        assertEquals(SUPER_OFF_PEAK_LABEL, price("2026-12-13T00:30").label)
        assertEquals("HC", price("2026-12-13T01:00").label)
        val result = integrateSamples(
            listOf(
                sample("2026-12-12T22:00", 1000.0),
                sample("2026-12-13T02:00", 1000.0),
            ),
            settings, emptyMap(), zone,
            ms("2026-12-12T22:00"), ms("2026-12-13T02:00"),
            maxGapMs = 5 * 3_600_000L,
        )
        assertEquals(4.0, result.importKwh, 1e-9)
        assertEquals(2.0, result.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(
            2.0, result.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!, 1e-9,
        )
        assertEquals(0.30, result.importCostEur!!, 1e-9)
    }

    @Test
    fun `estimation theorique avec super creuses sans double compte`() {
        // Journée type : HP 16 h, HC hors super 6 h (8 h − 2 h),
        // super 2 h. Import cloud 24 kWh :
        // HP 16 × 0,20 + HC 6 × 0,10 + super 2 × 0,05
        // = 3,20 + 0,60 + 0,10 = 3,90 €.
        val estimate = estimatePeriodCost(
            24.0, 0.0, 0.0, superSettings(), null,
            referenceDate = LocalDate.of(2026, 12, 12),
        )
        assertEquals(16.0, estimate.breakdown.importKwhByPost["HP"]!!, 1e-9)
        assertEquals(6.0, estimate.breakdown.importKwhByPost["HC"]!!, 1e-9)
        assertEquals(
            2.0,
            estimate.breakdown.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!,
            1e-9,
        )
        assertEquals(
            24.0, estimate.breakdown.importKwhByPost.values.sum(), 1e-9,
        )
        assertEquals(3.90, estimate.breakdown.importCostEur!!, 1e-9)
        assertTrue(estimate.methodLabel.contains("super creuses"))
    }

    @Test
    fun `super creuses en Tempo prix unique prioritaire`() {
        // Choix documenté : en Tempo, le prix super creuses saisi
        // remplace le prix de la couleur pendant la plage, libellé
        // unique sans découpage par couleur.
        val settings = TariffSettings(
            contract = ContractType.TEMPO,
            tempoRedHp = 0.65, tempoRedHc = 0.15,
            tempoBlueHp = 0.20, tempoBlueHc = 0.10,
            tempoWhiteHp = 0.20, tempoWhiteHc = 0.10,
            superOffPeakEnabled = true,
            superOffPeakPrice = 0.05,
            superOffPeakRange = HcRange(2 * 60, 4 * 60),
        )
        // 3 h : journée Tempo du 11, rouge, mais super creuses.
        val colors = mapOf(LocalDate.of(2026, 12, 11) to TempoColor.RED)
        val price = priceAt(
            settings, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
            zone, colors,
        )
        assertEquals(0.05, price.priceEurKwh!!, 1e-9)
        assertEquals(SUPER_OFF_PEAK_LABEL, price.label)
        assertEquals(TempoColor.RED, price.tempoColor)
        // Couleur inconnue : le prix super creuses reste connu.
        val unknownColor = priceAt(
            settings, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
            zone, emptyMap(),
        )
        assertEquals(0.05, unknownColor.priceEurKwh!!, 1e-9)
        assertTrue(!unknownColor.tempoUnknown)
        // Hors plage : retour au prix de la couleur (rouge HC).
        assertEquals(
            0.15,
            priceAt(
                settings, Instant.ofEpochMilli(ms("2026-12-12T05:00")),
                zone, colors,
            ).priceEurKwh!!, 1e-9,
        )
        // Estimation théorique : 36 kWh, super 2 h/24 = 3 kWh,
        // HC hors super 6 h/24 = 9 kWh, HP 16 h/24 = 24 kWh,
        // toutes couleurs confondues. Prix HC 0,10 et HP 0,20
        // uniformisés ci-dessus sauf rouge : on vérifie les
        // volumes et l'absence de double compte.
        val estimate = estimatePeriodCost(
            36.0, 0.0, 0.0, settings, null,
            referenceDate = LocalDate.of(2026, 12, 12),
        )
        val byPost = estimate.breakdown.importKwhByPost
        assertEquals(3.0, byPost[SUPER_OFF_PEAK_LABEL]!!, 1e-9)
        assertEquals(
            9.0,
            byPost.filterKeys { it.endsWith("HC") }.values.sum(), 1e-9,
        )
        assertEquals(
            24.0,
            byPost.filterKeys { it.endsWith("HP") }.values.sum(), 1e-9,
        )
        assertEquals(36.0, byPost.values.sum(), 1e-9)
    }

    @Test
    fun `super creuses en Base et releve observe`() {
        // Base 0,20 + super creuses 2 h–4 h à 0,05 :
        // estimation 24 kWh = Base 22 + super 2,
        // coût 22 × 0,20 + 2 × 0,05 = 4,50 €.
        val settings = TariffSettings(
            contract = ContractType.BASE, basePrice = 0.20,
            superOffPeakEnabled = true,
            superOffPeakPrice = 0.05,
            superOffPeakRange = HcRange(2 * 60, 4 * 60),
        )
        assertEquals(
            SUPER_OFF_PEAK_LABEL,
            priceAt(
                settings, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
                zone, emptyMap(),
            ).label,
        )
        val estimate = estimatePeriodCost(
            24.0, 0.0, 0.0, settings, null,
            referenceDate = LocalDate.of(2026, 12, 12),
        )
        assertEquals(22.0, estimate.breakdown.importKwhByPost["Base"]!!, 1e-9)
        assertEquals(
            2.0,
            estimate.breakdown.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!,
            1e-9,
        )
        assertEquals(4.50, estimate.breakdown.importCostEur!!, 1e-9)
        // Prochain changement en Base avec super creuses.
        val next = nextTariffChange(
            settings, Instant.ofEpochMilli(ms("2026-12-12T01:00")),
            zone, emptyMap(),
        )!!
        assertEquals(ms("2026-12-12T02:00"), next.first)
        assertEquals(SUPER_OFF_PEAK_LABEL, next.second.label)
        // Relevé observé contenant le poste : prix résolu par
        // libellé, parts appliquées au total cloud.
        // Observé HP 2 + HC 2 + super 2 = 6 kWh ; cloud 12 kWh
        // → 4 kWh par poste, coût 4 × (0,20 + 0,10 + 0,05) = 1,40 €.
        assertEquals(
            0.05, priceForPostLabel(superSettings(), SUPER_OFF_PEAK_LABEL)!!,
            1e-9,
        )
        val observed = TariffBreakdown(
            importKwhByPost = mapOf(
                "HP" to 2.0, "HC" to 2.0, SUPER_OFF_PEAK_LABEL to 2.0,
            ),
            importKwh = 6.0,
            importCostEur = 0.70,
        )
        val fromObserved = estimatePeriodCost(
            12.0, 0.0, 0.0, superSettings(), observed,
            referenceDate = LocalDate.of(2026, 12, 12),
        )
        assertEquals(
            4.0,
            fromObserved.breakdown.importKwhByPost[SUPER_OFF_PEAK_LABEL]!!,
            1e-9,
        )
        assertEquals(1.40, fromObserved.breakdown.importCostEur!!, 1e-9)
    }

    @Test
    fun `super creuses validation et migration douce`() {
        // Début = fin refusé : pas de plage de 24 h, repli sur
        // le poste habituel tant que la saisie n'est pas corrigée.
        val invalid = superSettings(HcRange(2 * 60, 2 * 60))
        assertTrue(invalid.superOffPeakError() != null)
        assertNull(invalid.activeSuperOffPeakRange())
        assertEquals(
            "HC",
            priceAt(
                invalid, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
                zone, emptyMap(),
            ).label,
        )
        // Prix négatif refusé de la même façon.
        assertTrue(
            superSettings().copy(superOffPeakPrice = -0.01)
                .superOffPeakError() != null,
        )
        // Anciens réglages sans les champs super creuses :
        // relus désactivés, comportement inchangé.
        val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
        }
        val decoded = json.decodeFromString<TariffSettings>(
            """{"contract":"HPHC","hpPrice":0.21,"hcPrice":0.16,""" +
                """"hcRanges":[{"startMinute":1320,"endMinute":360}]}""",
        )
        assertTrue(!decoded.superOffPeakEnabled)
        assertNull(decoded.activeSuperOffPeakRange())
        assertEquals(
            0.16,
            priceAt(
                decoded, Instant.ofEpochMilli(ms("2026-12-12T03:00")),
                zone, emptyMap(),
            ).priceEurKwh!!, 1e-9,
        )
        // Aller-retour JSON avec le poste activé.
        val roundTrip = json.decodeFromString<TariffSettings>(
            json.encodeToString(
                TariffSettings.serializer(), superSettings(),
            ),
        )
        assertEquals(superSettings(), roundTrip)
    }
}
