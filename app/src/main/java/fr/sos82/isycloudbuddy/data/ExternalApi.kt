package fr.sos82.isycloudbuddy.data

import fr.sos82.isycloudbuddy.domain.ForecastData
import fr.sos82.isycloudbuddy.domain.ForecastHour
import fr.sos82.isycloudbuddy.domain.ForecastSettings
import fr.sos82.isycloudbuddy.domain.TariffSettings
import fr.sos82.isycloudbuddy.domain.TempoColor
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Services publics gratuits, sans clé, appelés uniquement quand
 * l'utilisateur active la fonction correspondante :
 * - couleur Tempo (jour et lendemain) ;
 * - Open-Meteo : géocodage de la ville saisie + irradiance prévue.
 * Aucun identifiant Isypower n'est jamais envoyé à ces services.
 * La position n'est envoyée qu'à Open-Meteo, et seulement si la
 * prévision solaire est activée. Données météo : Open-Meteo.com,
 * licence CC BY 4.0.
 */
object ExternalApi {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun getJson(url: String): JsonElement? = withContext(Dispatchers.IO) {
        try {
            http.newCall(
                Request.Builder().url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "IsyCloudBuddy (SOS82)")
                    .build()
            ).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val text = response.body?.string() ?: return@withContext null
                try {
                    json.parseToJsonElement(text)
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------- Tempo

    /**
     * Couleurs Tempo connues (aujourd'hui et demain, dates Tempo 6 h→6 h).
     * Source principale : calendrier-tempo.fr (CC BY 4.0), repli
     * api-couleur-tempo.fr. Échec = map vide, l'appelant garde
     * son cache et la saisie manuelle prend le relais.
     */
    suspend fun fetchTempoColors(): Map<LocalDate, TempoColor> {
        val result = mutableMapOf<LocalDate, TempoColor>()
        // Source principale : calendrier-tempo.fr (CC BY 4.0, sans clé,
        // documentation et OpenAPI publics, lendemain dès publication).
        parseTempoDay(getJson("https://www.calendrier-tempo.fr/api/today"))
            ?.let { (date, color) -> result[date] = color }
        parseTempoDay(getJson("https://www.calendrier-tempo.fr/api/tomorrow"))
            ?.let { (date, color) -> result[date] = color }
        if (result.size < 2) {
            // Repli : api-couleur-tempo.fr (service communautaire éprouvé).
            if (result.isEmpty()) {
                parseTempoDay(
                    getJson("https://www.api-couleur-tempo.fr/api/jourTempo/today")
                )?.let { (date, color) -> result[date] = color }
            }
            parseTempoDay(
                getJson("https://www.api-couleur-tempo.fr/api/jourTempo/tomorrow")
            )?.let { (date, color) -> result.putIfAbsent(date, color) }
        }
        return result
    }

    /**
     * Analyse une réponse jourTempo : {"dateJour":"2026-12-12","codeJour":1,
     * "libelle":"Bleu"} — codes 0 inconnu, 1 bleu, 2 blanc, 3 rouge.
     * Tolère aussi un libellé seul.
     */
    fun parseTempoDay(element: JsonElement?): Pair<LocalDate, TempoColor>? {
        val obj = element as? JsonObject ?: return null
        val dateText = (obj["dateJour"] as? JsonPrimitive)?.content
            ?: (obj["date"] as? JsonPrimitive)?.content ?: return null
        val date = try {
            LocalDate.parse(dateText.take(10))
        } catch (e: Exception) {
            return null
        }
        val code = (obj["codeJour"] as? JsonPrimitive)?.intOrNull
            ?: (obj["code"] as? JsonPrimitive)?.intOrNull
        val label = ((obj["libelle"] as? JsonPrimitive)?.content
            ?: (obj["libCouleur"] as? JsonPrimitive)?.content
            ?: (obj["couleur"] as? JsonPrimitive)?.content)?.lowercase()
        val color = when (code) {
            1 -> TempoColor.BLUE
            2 -> TempoColor.WHITE
            3 -> TempoColor.RED
            else -> when {
                label == null -> null
                "bleu" in label -> TempoColor.BLUE
                "blanc" in label -> TempoColor.WHITE
                "rouge" in label -> TempoColor.RED
                else -> null
            }
        } ?: return null
        return date to color
    }

    // --------------------------------------------------------- Open-Meteo

    data class GeoPlace(
        val label: String,
        val latitude: Double,
        val longitude: Double,
    )

    /** Recherche de lieu (ville ou code postal), France en priorité. */
    suspend fun searchPlaces(query: String): List<GeoPlace> {
        if (query.trim().length < 2) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val element = getJson(
            "https://geocoding-api.open-meteo.com/v1/search" +
                "?name=$encoded&count=6&language=fr&format=json&countryCode=FR"
        )
        return parsePlaces(element)
    }

    fun parsePlaces(element: JsonElement?): List<GeoPlace> {
        val results = (element as? JsonObject)?.get("results") as? JsonArray
            ?: return emptyList()
        return results.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val lat = (obj["latitude"] as? JsonPrimitive)?.doubleOrNull
                ?: return@mapNotNull null
            val lon = (obj["longitude"] as? JsonPrimitive)?.doubleOrNull
                ?: return@mapNotNull null
            val admin = (obj["admin1"] as? JsonPrimitive)?.content
            val postcode = ((obj["postcodes"] as? JsonArray)?.firstOrNull()
                as? JsonPrimitive)?.content
            val label = listOfNotNull(
                name,
                postcode,
                admin?.takeIf { it != name },
            ).joinToString(" · ")
            GeoPlace(label, lat, lon)
        }
    }

    /**
     * Prévision d'irradiance sur plan incliné, aujourd'hui et demain.
     * `global_tilted_irradiance` est la moyenne de l'heure précédente :
     * le point daté 13 h couvre 12 h – 13 h, décalé ici d'une heure pour
     * que chaque point désigne le début de l'heure qu'il représente.
     */
    suspend fun fetchForecast(
        settings: ForecastSettings,
        zone: ZoneId,
        stationCapacityW: Double? = null,
    ): ForecastData? {
        val lat = settings.latitude ?: return null
        val lon = settings.longitude ?: return null
        // Un appel par champ actif (tilt/azimuth propres au champ) ;
        // sans configuration par champ, un seul appel comme avant.
        val fields = settings.effectiveFields(stationCapacityW)
        if (fields.isEmpty()) return null
        val fieldHours = mutableMapOf<String, List<ForecastHour>>()
        for ((id, config) in fields) {
            val url = "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$lat&longitude=$lon" +
                "&hourly=global_tilted_irradiance,cloud_cover" +
                "&tilt=${config.tiltDeg}&azimuth=${config.openMeteoAzimuth}" +
                "&timezone=${URLEncoder.encode(zone.id, "UTF-8")}&forecast_days=3"
            val element = getJson(url) ?: continue
            val hours = parseForecastHours(element, zone)
            if (hours.isNotEmpty()) fieldHours[id.name] = hours
        }
        if (fieldHours.isEmpty()) return null
        return ForecastData(
            fetchedAtMs = System.currentTimeMillis(),
            placeLabel = settings.placeLabel,
            hours = fieldHours.values.firstOrNull() ?: emptyList(),
            fieldHours = fieldHours,
        )
    }

    fun parseForecastHours(element: JsonElement?, zone: ZoneId): List<ForecastHour> {
        val hourly = (element as? JsonObject)?.get("hourly") as? JsonObject
            ?: return emptyList()
        val times = hourly["time"] as? JsonArray ?: return emptyList()
        val gti = hourly["global_tilted_irradiance"] as? JsonArray ?: return emptyList()
        val cloud = hourly["cloud_cover"] as? JsonArray
        val result = mutableListOf<ForecastHour>()
        for (i in times.indices) {
            val timeText = (times[i] as? JsonPrimitive)?.content ?: continue
            val value = (gti.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: continue
            val local = try {
                LocalDateTime.parse(timeText)
            } catch (e: Exception) {
                continue
            }
            // Moyenne de l'heure précédente : début réel = heure − 1.
            val startMs = local.minusHours(1).atZone(zone).toInstant().toEpochMilli()
            result += ForecastHour(
                startMs = startMs,
                tiltedIrradianceWm2 = value.coerceAtLeast(0.0),
                cloudCoverPercent = (cloud?.getOrNull(i) as? JsonPrimitive)?.doubleOrNull,
            )
        }
        return result.sortedBy { it.startMs }
    }

    // ------------------------------------------------- Tarifs CRE (CSV)

    private suspend fun getText(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url)
                .header("User-Agent", "IsyCloudBuddy (SOS82)").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.string()
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Récupère le tarif réglementé EDF depuis l'open data officiel de la
     * CRE (fichiers CSV publics, sans clé). Retourne les réglages mis à
     * jour et la date de début de grille, ou null si échec/format inattendu
     * (les prix actuels sont alors conservés).
     */
    suspend fun fetchCreTariffs(current: TariffSettings): Pair<TariffSettings, String>? {
        val base = "https://www.cre.fr/fileadmin/Documents/Open_data/Marches_de_detail/"
        val baseCsv = getText(base + "Option_Base.csv") ?: return null
        val hphcCsv = getText(base + "Option_HPHC.csv") ?: return null
        val tempoCsv = getText(base + "Option_Tempo.csv") ?: return null
        return parseCreTariffs(baseCsv, hphcCsv, tempoCsv, current)
    }
}

/** Analyse les CSV CRE : ligne en vigueur (DATE_FIN vide), 9 kVA de référence. */
fun parseCreTariffs(
    baseCsv: String, hphcCsv: String, tempoCsv: String, current: TariffSettings,
): Pair<TariffSettings, String>? {
    fun currentRow(csv: String): Map<String, String>? {
        val lines = csv.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return null
        val header = lines.first().split(';').map { it.trim() }
        var fallback: Map<String, String>? = null
        for (line in lines.drop(1)) {
            val cells = line.split(';')
            if (cells.size < header.size) continue
            val row = header.zip(cells.map { it.trim() }).toMap()
            if (!row["DATE_FIN"].isNullOrBlank()) continue
            if (row["P_SOUSCRITE"] == "9") return row
            if (fallback == null) fallback = row
        }
        return fallback
    }
    fun price(row: Map<String, String>?, col: String): Double? =
        row?.get(col)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 0.01..2.0 }
    val b = currentRow(baseCsv); val h = currentRow(hphcCsv); val t = currentRow(tempoCsv)
    val updated = current.copy(
        basePrice = price(b, "PART_VARIABLE_TTC") ?: return null,
        hpPrice = price(h, "PART_VARIABLE_HP_TTC") ?: return null,
        hcPrice = price(h, "PART_VARIABLE_HC_TTC") ?: return null,
        tempoBlueHp = price(t, "PART_VARIABLE_HPBleu_TTC") ?: return null,
        tempoBlueHc = price(t, "PART_VARIABLE_HCBleu_TTC") ?: return null,
        tempoWhiteHp = price(t, "PART_VARIABLE_HPBlanc_TTC") ?: return null,
        tempoWhiteHc = price(t, "PART_VARIABLE_HCBlanc_TTC") ?: return null,
        tempoRedHp = price(t, "PART_VARIABLE_HPRouge_TTC") ?: return null,
        tempoRedHc = price(t, "PART_VARIABLE_HCRouge_TTC") ?: return null,
    )
    val debut = t?.get("DATE_DEBUT")?.takeIf { it.isNotBlank() }
        ?: b?.get("DATE_DEBUT").orEmpty()
    return updated to debut
}
