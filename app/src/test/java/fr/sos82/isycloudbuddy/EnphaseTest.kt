package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.Period
import fr.sos82.isycloudbuddy.domain.PeriodEnergy
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.domain.classifyEnphase
import fr.sos82.isycloudbuddy.domain.meterDayDelta
import fr.sos82.isycloudbuddy.provider.enphase.EnphaseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V0.3.19 : connecteur Enphase local. Réponses d'exemple
 * reconstituées d'après la documentation publique de l'API locale
 * Envoy / IQ Gateway (production.json, /info, inverters) — aucune
 * donnée réelle.
 */
class EnphaseTest {

    private val infoXml = """
        <?xml version='1.0' encoding='UTF-8'?>
        <envoy_info>
          <time>1767101818</time>
          <device>
            <sn>122312097987</sn>
            <pn>800-00654-r08</pn>
            <software>D7.0.88</software>
            <imeter>true</imeter>
          </device>
          <web-tokens>true</web-tokens>
        </envoy_info>
    """.trimIndent()

    /** Passerelle avec pinces CT : jour lu (whToday). */
    private val productionMetered = """
        {"production":[
          {"type":"inverters","activeCount":10,
           "readingTime":1708669112,"wNow":1450,
           "whLifetime":213793},
          {"type":"eim","activeCount":1,
           "measurementType":"production",
           "readingTime":1708669797,"wNow":1420.5,
           "whLifetime":211819.958,"whToday":2208.958,
           "whLastSevenDays":15454.958}],
         "consumption":[
          {"type":"eim","activeCount":1,
           "measurementType":"total-consumption",
           "readingTime":1708669797,"wNow":953.426,
           "whLifetime":203423.787,"whToday":7989.787},
          {"type":"eim","activeCount":1,
           "measurementType":"net-consumption",
           "readingTime":1708669797,"wNow":-467.074,
           "whLifetime":1822982.198,"whToday":0}],
         "storage":[{"type":"acb","activeCount":1,
           "readingTime":1708669797,"wNow":0,"whNow":5000,
           "percentFull":62}]}
    """.trimIndent()

    /** Passerelle sans pince : agrégat seul, pas de whToday. */
    private val productionUnmetered = """
        {"production":[
          {"type":"inverters","activeCount":8,
           "readingTime":1708669112,"wNow":980,
           "whLifetime":514857}],
         "consumption":[],"storage":[]}
    """.trimIndent()

    private val inverters = """
        [{"serialNumber":"121234567890","lastReportDate":1708669000,
          "devType":1,"lastReportWatts":150,"maxReportWatts":290},
         {"serialNumber":"121234567891","lastReportDate":1708669000,
          "devType":1,"lastReportWatts":132,"maxReportWatts":275}]
    """.trimIndent()

    @Test
    fun infoFirmwareEtSerie() {
        val info = EnphaseParser.parseInfo(infoXml)
        assertNotNull(info)
        assertEquals("122312097987", info!!.serial)
        assertEquals(7, info.firmwareMajor)
        assertTrue(info.metered)
        assertNull(EnphaseParser.parseInfo("<html>box</html>"))
        assertNotNull(classifyEnphase(infoXml))
        assertTrue(classifyEnphase(infoXml)!!.contains("D7.0.88"))
        assertNull(classifyEnphase("{\"production\":[]}"))
    }

    @Test
    fun jourLuAvecPinceCt() {
        val reading = EnphaseParser.parseProduction(
            productionMetered, inverters, "enphase_1", "Enphase", 1000L,
        )
        assertNotNull(reading)
        val data = reading!!.data
        // Pince préférée à l'agrégat : 1420,5 W, jour lu 2,209 kWh.
        assertEquals(1420.5, data.totalPowerW!!, 0.001)
        assertEquals(2.208958, data.yieldDayKwh!!, 0.000001)
        assertEquals(211.819958, data.yieldTotalKwh!!, 0.000001)
        assertEquals(2.208958, reading.dayReadKwh!!, 0.000001)
        assertTrue(data.dayNote!!.contains("lue dans la passerelle"))
        // Pinces consommation/réseau : information, signe import +.
        assertEquals(953.426, data.consumptionW!!, 0.001)
        assertEquals(-467.074, data.gridPowerW!!, 0.001)
        assertTrue(data.dayNote!!.contains("export 467 W"))
        assertTrue(data.dayNote!!.contains("Batterie IQ : 62 %"))
        // Détail par micro-onduleur, série masquée dans le nom.
        assertEquals(2, data.inverters.size)
        assertEquals("Micro-onduleur …7890", data.inverters[0].name)
        assertEquals(150.0, data.inverters[0].powerW!!, 0.001)
        // maxReportWatts n'est pas la nominale.
        assertNull(data.inverters[0].nominalPowerW)
        assertNull(data.inverters[0].yieldDayKwh)
    }

    @Test
    fun sansPinceJourACalculerPasIndexBrut() {
        val reading = EnphaseParser.parseProduction(
            productionUnmetered, null, "enphase_1", "Enphase", 1000L,
        )!!
        val data = reading.data
        assertEquals(980.0, data.totalPowerW!!, 0.001)
        assertEquals(514.857, data.yieldTotalKwh!!, 0.001)
        // Jour inconnu à ce stade : jamais l'index cumulé.
        assertNull(data.yieldDayKwh)
        assertNull(reading.dayReadKwh)
        assertTrue(data.dayNote!!.contains("delta d'index"))
        // Ligne agrégée honnête avec le nombre de micro-onduleurs.
        assertEquals(1, data.inverters.size)
        assertTrue(data.inverters[0].name.contains("(8)"))
    }

    @Test
    fun deltaIndexRobustePremiereLecture() {
        // Première lecture du jour à 10 h, index 514,857 kWh :
        // jour partiel à 0, pas 514,857.
        val dayStart = 1_700_000_000_000L
        val first = meterDayDelta(
            null, "2026-12-13", 514.857, null,
            nowMs = dayStart + 10 * 3600_000L,
            dayStartMs = dayStart,
        )
        assertEquals(0.0, first.importDayKwh!!, 0.001)
        assertTrue(first.partial)
        // Deuxième lecture +1,250 kWh d'index : jour = 1,250.
        val second = meterDayDelta(
            first.baseline, "2026-12-13", 516.107, null,
            nowMs = dayStart + 11 * 3600_000L,
            dayStartMs = dayStart,
        )
        assertEquals(1.25, second.importDayKwh!!, 0.001)
    }

    @Test
    fun puissanceNegativeNuitBornee() {
        val body = """
            {"production":[
              {"type":"eim","activeCount":1,
               "measurementType":"production","wNow":-1.943,
               "whLifetime":211819.958,"whToday":2208.958}],
             "consumption":[],"storage":[]}
        """.trimIndent()
        val data = EnphaseParser.parseProduction(
            body, null, "enphase_1", "Enphase", 1000L,
        )!!.data
        assertEquals(0.0, data.totalPowerW!!, 0.001)
    }

    @Test
    fun fusionSansDoubleComptage() {
        val base = Snapshot(
            stations = listOf(
                Station(
                    stationId = 1L,
                    name = "Station",
                    live = LivePower(pvPowerW = 1000.0),
                    energies = mapOf(
                        Period.DAY.name to PeriodEnergy(
                            productionKwh = 5.0,
                            productionCloudKwh = 5.0,
                        ),
                        Period.TOTAL.name to PeriodEnergy(
                            productionKwh = 100.0,
                            productionCloudKwh = 100.0,
                        ),
                    ),
                ),
            ),
        )
        val data = EnphaseParser.parseProduction(
            productionMetered, inverters, "enphase_1", "Enphase", 1000L,
        )!!.data
        fun config(role: PvRoleMode) = PvSourceConfig(
            sourceId = "enphase_1",
            kind = PvSourceKind.ENPHASE_LOCAL,
            label = "Enphase",
            roleMode = role,
            host = "192.168.1.50",
            port = 443,
        )
        // Affichage seul : totaux inchangés.
        val display = applyPvSources(
            base, listOf(config(PvRoleMode.DISPLAY_ONLY)), listOf(data),
        )
        assertEquals(
            1000.0,
            display.stations[0].live.pvPowerW!!, 0.001,
        )
        assertEquals(
            5.0,
            display.stations[0].energy(Period.DAY).productionKwh!!,
            0.001,
        )
        // Champ distinct : 1000 + 1420,5 = 2420,5 W ;
        // jour 5 + 2,209 = 7,209 kWh.
        val added = applyPvSources(
            base, listOf(config(PvRoleMode.ADD_TO_ROOF)), listOf(data),
        )
        assertEquals(
            2420.5,
            added.stations[0].live.pvPowerW!!, 0.001,
        )
        assertEquals(
            7.208958,
            added.stations[0].energy(Period.DAY).productionKwh!!,
            0.000001,
        )
        // Remplacement : la passerelle fait foi pour le toit.
        val replaced = applyPvSources(
            base,
            listOf(config(PvRoleMode.REPLACE_ROOF)),
            listOf(data),
        )
        assertEquals(
            1420.5,
            replaced.stations[0].live.pvPowerW!!, 0.001,
        )
        assertEquals(
            2.208958,
            replaced.stations[0].energy(Period.DAY).productionKwh!!,
            0.000001,
        )
    }

    @Test
    fun reponsesIllisibles() {
        assertNull(
            EnphaseParser.parseProduction(
                "pas du json", null, "e", "Enphase", 0L,
            ),
        )
        assertNull(
            EnphaseParser.parseProduction(
                "{\"production\":[]}", null, "e", "Enphase", 0L,
            ),
        )
        assertTrue(EnphaseParser.parseInverters("[]").isEmpty())
        assertTrue(EnphaseParser.parseInverters("oups").isEmpty())
    }
}
