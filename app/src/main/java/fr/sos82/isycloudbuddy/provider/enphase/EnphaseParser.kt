package fr.sos82.isycloudbuddy.provider.enphase

import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Analyse des réponses locales de la passerelle Enphase Envoy /
 * IQ Gateway (v0.3.19). Logique pure, testable sans réseau.
 *
 * Endpoints lus (lecture seule stricte) :
 * - `GET /info` (XML, sans authentification) : numéro de série,
 *   version logicielle — sert aussi d'empreinte de détection.
 * - `GET /production.json` : production (agrégat micro-onduleurs
 *   et, si pinces CT de production, mesure « eim » avec énergie du
 *   jour LUE `whToday`), consommation totale/nette si pinces CT,
 *   stockage si batterie IQ.
 * - `GET /api/v1/production/inverters` : détail par micro-onduleur
 *   (peut exiger un jeton installateur ; son refus ne casse pas la
 *   lecture du total).
 *
 * Règle « lire avant de calculer » : avec pince de production,
 * l'énergie du jour est lue (`whToday`). Sans pince, la passerelle
 * n'expose que l'index cumulé des micro-onduleurs : le jour sera
 * calculé par delta d'index robuste par l'appelant et libellé
 * comme calculé.
 */
object EnphaseParser {

    private val json = Json { ignoreUnknownKeys = true }

    data class GatewayInfo(
        val serial: String?,
        val software: String?,
        /** Version majeure du firmware (7, 8…), null si illisible. */
        val firmwareMajor: Int?,
        val metered: Boolean,
    )

    /** Résultat normalisé d'une lecture passerelle. */
    data class Reading(
        val data: PvConnectorData,
        /** Jour lu chez la passerelle (pince CT), sinon null. */
        val dayReadKwh: Double?,
    )

    fun parseInfo(xml: String): GatewayInfo? {
        if (!xml.contains("envoy_info")) return null
        fun tag(name: String): String? =
            Regex("<$name>([^<]*)</$name>").find(xml)
                ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val software = tag("software")
        val major = software
            ?.removePrefix("D")?.removePrefix("d")
            ?.substringBefore('.')?.toIntOrNull()
        return GatewayInfo(
            serial = tag("sn"),
            software = software,
            firmwareMajor = major,
            metered = tag("imeter")?.equals("true", true) == true,
        )
    }

    private fun obj(body: String): JsonObject? = runCatching {
        json.parseToJsonElement(body).jsonObject
    }.getOrNull()

    private fun JsonObject.num(key: String): Double? =
        this[key]?.jsonPrimitive?.doubleOrNull
            ?: this[key]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun entries(root: JsonObject, key: String): List<JsonObject> =
        (root[key] as? JsonArray)?.mapNotNull {
            runCatching { it.jsonObject }.getOrNull()
        } ?: emptyList()

    /**
     * Détail par micro-onduleur (`/api/v1/production/inverters`) :
     * tableau d'objets {serialNumber, lastReportDate,
     * lastReportWatts, maxReportWatts}. Aucune énergie par
     * micro-onduleur n'y est exposée : jour/total restent null
     * plutôt qu'inventés.
     */
    fun parseInverters(body: String): List<MicroInverterDetail> {
        val array = runCatching {
            json.parseToJsonElement(body).jsonArray
        }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element ->
            val item = runCatching { element.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            val serial = item.str("serialNumber")
                ?: item.str("serial_number") ?: return@mapNotNull null
            val lastW = item.num("lastReportWatts")
            // maxReportWatts (maximum observé) volontairement ignoré :
            // ce n'est ni la nominale ni une limite.
            MicroInverterDetail(
                name = "Micro-onduleur …" + serial.takeLast(4),
                serial = serial,
                model = "Enphase IQ",
                // Un micro-onduleur qui a déjà rapporté est en ligne ;
                // à 0 W la nuit, il reste joignable via la passerelle.
                online = item.num("lastReportDate") != null,
                powerW = lastW,
                nominalPowerW = null,
                limitAbsoluteW = null,
                declaredPanelsWp = null,
                // maxReportWatts est un maximum observé, pas la
                // nominale : jamais présenté comme telle.
                temperatureC = null,
                panels = emptyList(),
                yieldDayKwh = null,
                yieldTotalKwh = null,
            )
        }
    }

    /**
     * Lecture principale depuis `/production.json` (+ détail
     * optionnel). Préférence de mesure : la pince CT de production
     * (« eim ») quand elle existe — puissance et jour lu — sinon
     * l'agrégat micro-onduleurs (« inverters »), jour à calculer.
     */
    fun parseProduction(
        body: String,
        invertersBody: String?,
        sourceId: String,
        label: String,
        fetchedAtMs: Long,
    ): Reading? {
        val root = obj(body) ?: return null
        val production = entries(root, "production")
        if (production.isEmpty()) return null
        val eim = production.firstOrNull {
            it.str("type") == "eim" &&
                (it.str("measurementType") == "production" ||
                    it.str("measurementType") == null)
        }
        val aggregate = production.firstOrNull {
            it.str("type") == "inverters"
        }
        val chosen = eim ?: aggregate ?: production.first()
        // wNow peut être légèrement négatif la nuit (autoconsommation
        // des micro-onduleurs mesurée par la pince) : borné à 0 pour
        // la production, la valeur brute n'est pas un import réseau.
        val powerW = chosen.num("wNow")?.coerceAtLeast(0.0)
        val lifetimeKwh = chosen.num("whLifetime")?.div(1000.0)
        val dayReadKwh = eim?.num("whToday")?.div(1000.0)
            ?.takeIf { it >= 0 }
        val activeCount = chosen.num("activeCount")?.toInt()

        val consumption = entries(root, "consumption")
        val totalConsumption = consumption.firstOrNull {
            it.str("measurementType") == "total-consumption"
        }
        val netConsumption = consumption.firstOrNull {
            it.str("measurementType") == "net-consumption"
        }
        val storage = entries(root, "storage").firstOrNull()

        var inverters = invertersBody?.let { parseInverters(it) }
            ?: emptyList()
        if (inverters.isEmpty()) {
            // Détail refusé (jeton propriétaire) ou ancien firmware :
            // une ligne agrégée honnête plutôt qu'une liste vide qui
            // ferait croire à une absence de micro-onduleurs.
            inverters = listOf(
                MicroInverterDetail(
                    name = "Micro-onduleurs Enphase" +
                        (activeCount?.let { " ($it)" } ?: ""),
                    model = "Total passerelle Envoy",
                    online = true,
                    powerW = powerW,
                    yieldDayKwh = dayReadKwh,
                    yieldTotalKwh = lifetimeKwh,
                ),
            )
        }

        val note = buildString {
            if (dayReadKwh != null) {
                append(
                    "Énergie du jour lue dans la passerelle " +
                        "(pince de production).",
                )
            } else {
                append(
                    "Pas de pince de production : énergie du jour " +
                        "calculée par delta d'index.",
                )
            }
            totalConsumption?.num("wNow")?.let {
                append(
                    " Consommation maison mesurée par la " +
                        "passerelle : ${it.toInt()} W.",
                )
            }
            netConsumption?.num("wNow")?.let {
                // net-consumption positif = import, négatif = export.
                append(
                    if (it >= 0) {
                        " Réseau mesuré : import ${it.toInt()} W."
                    } else {
                        " Réseau mesuré : export ${(-it).toInt()} W."
                    },
                )
            }
            storage?.num("percentFull")?.let {
                append(" Batterie IQ : ${it.toInt()} %.")
            }
        }

        return Reading(
            data = PvConnectorData(
                sourceId = sourceId,
                kind = PvSourceKind.ENPHASE_LOCAL,
                label = label,
                totalPowerW = powerW,
                yieldDayKwh = dayReadKwh,
                yieldTotalKwh = lifetimeKwh,
                inverters = inverters,
                fetchedAtMs = fetchedAtMs,
                transportUsed = "Local",
                dayNote = note,
                consumptionW = totalConsumption?.num("wNow")
                    ?.coerceAtLeast(0.0),
                gridPowerW = netConsumption?.num("wNow"),
            ),
            dayReadKwh = dayReadKwh,
        )
    }
}
