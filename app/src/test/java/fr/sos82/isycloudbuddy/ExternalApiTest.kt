package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.data.ExternalApi
import fr.sos82.isycloudbuddy.domain.TempoColor
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.Json
import fr.sos82.isycloudbuddy.data.parseCreTariffs
import fr.sos82.isycloudbuddy.domain.TariffSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalApiTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    @Test
    fun `analyse couleur Tempo`() {
        val element = json.parseToJsonElement(
            """{"dateJour":"2026-12-12","codeJour":3,"libelle":"Rouge"}"""
        )
        val parsed = ExternalApi.parseTempoDay(element)!!
        assertEquals(LocalDate.of(2026, 12, 12), parsed.first)
        assertEquals(TempoColor.RED, parsed.second)
        // Code 0 = inconnu, pas de couleur inventée.
        assertNull(
            ExternalApi.parseTempoDay(
                json.parseToJsonElement(
                    """{"dateJour":"2026-12-13","codeJour":0,"libelle":"Inconnu"}"""
                )
            )
        )
        assertNull(ExternalApi.parseTempoDay(null))
    }

    @Test
    fun `analyse geocodage Open-Meteo`() {
        val element = json.parseToJsonElement(
            """{"results":[{"name":"Montauban","latitude":44.02,"longitude":1.35,
               "admin1":"Occitanie","postcodes":["82000"],"country":"France"}]}"""
        )
        val places = ExternalApi.parsePlaces(element)
        assertEquals(1, places.size)
        assertEquals("Montauban · 82000 · Occitanie", places[0].label)
        assertEquals(44.02, places[0].latitude, 1e-9)
    }

    @Test
    fun `analyse prevision decalee d une heure`() {
        // global_tilted_irradiance = moyenne de l'heure précédente :
        // le point 13 h couvre 12 h – 13 h, début ramené à 12 h.
        val element = json.parseToJsonElement(
            """{"hourly":{"time":["2026-12-12T12:00","2026-12-12T13:00"],
               "global_tilted_irradiance":[400.0,800.0],
               "cloud_cover":[20,10]}}"""
        )
        val hours = ExternalApi.parseForecastHours(element, zone)
        assertEquals(2, hours.size)
        val expectedStart = LocalDate.of(2026, 12, 12).atTime(11, 0)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedStart, hours[0].startMs)
        assertEquals(800.0, hours[1].tiltedIrradianceWm2, 1e-9)
        assertEquals(10.0, hours[1].cloudCoverPercent!!, 1e-9)
    }

    @Test fun creCsvTarifsEnVigueur() {
        val base = "DATE_DEBUT;DATE_FIN;P_SOUSCRITE;PART_FIXE_HT;PART_FIXE_TTC;PART_VARIABLE_HT;PART_VARIABLE_TTC\n" +
            "01/02/2026;31/07/2026;9;1;2;0,1;0,19\n01/08/2026;;9;1;2;0,1;0,1985"
        val hphc = "DATE_DEBUT;DATE_FIN;P_SOUSCRITE;PART_FIXE_HT;PART_FIXE_TTC;PART_VARIABLE_HC_HT;PART_VARIABLE_HC_TTC;PART_VARIABLE_HP_HT;PART_VARIABLE_HP_TTC\n" +
            "01/08/2026;;9;1;2;0,1;0,1589;0,12;0,2142"
        val tempo = "DATE_DEBUT;DATE_FIN;P_SOUSCRITE;PART_FIXE_HT;PART_FIXE_TTC;PART_VARIABLE_HCBleu_HT;PART_VARIABLE_HCBleu_TTC;PART_VARIABLE_HPBleu_HT;PART_VARIABLE_HPBleu_TTC;PART_VARIABLE_HCBlanc_HT;PART_VARIABLE_HCBlanc_TTC;PART_VARIABLE_HPBlanc_HT;PART_VARIABLE_HPBlanc_TTC;PART_VARIABLE_HCRouge_HT;PART_VARIABLE_HCRouge_TTC;PART_VARIABLE_HPRouge_HT;PART_VARIABLE_HPRouge_TTC\n" +
            "01/08/2026;;9;1;2;0,1;0,1356;0,11;0,1654;0,12;0,1536;0,13;0,1921;0,14;0,1615;0,6;0,7295"
        val (t, debut) = parseCreTariffs(base, hphc, tempo, TariffSettings())!!
        assertEquals(0.1985, t.basePrice, 1e-9)
        assertEquals(0.2142, t.hpPrice, 1e-9)
        assertEquals(0.7295, t.tempoRedHp, 1e-9)
        assertEquals("01/08/2026", debut)
    }
}
