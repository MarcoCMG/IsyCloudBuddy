package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Détection automatique des appareils locaux (v0.3.9) : logique pure
 * (génération du sous-réseau, fusion mDNS + scan, empreintes HTTP),
 * testable sans Android. La partie réseau vit dans
 * provider/discovery/NetworkScanner.kt.
 *
 * Principes : uniquement sur demande explicite de l'utilisateur,
 * uniquement le réseau local du téléphone, sondes en lecture seule,
 * aucune commande d'écriture, rien n'est envoyé à l'extérieur.
 */

/** Types d'appareils locaux reconnaissables pendant la détection. */
enum class DetectedKind(val label: String, val defaultPort: Int) {
    SHELLY("Shelly Smart Meter", 80),
    OPENDTU("Hoymiles — OpenDTU", 80),
    TITAN("Batterie Titan (mode local)", 8080),
    MR1("Compteur Solarman MR1-D5-W", 8080),
    DEYE_LOGGER("Logger Solarman/Deye probable", 8899),
    ENPHASE("Enphase — Envoy / IQ Gateway", 443),
    F1ATB("Routeur solaire F1ATB", 80),
    HOYMILES_WIFI("Hoymiles WiFi officiel (HMS-W / DTU-WLite)", 10081),
}

/** Un appareil local détecté sur le réseau domestique. */
data class DetectedDevice(
    val ip: String,
    val port: Int,
    val kind: DetectedKind,
    /** Nom ou modèle récupéré (ex. « Pro 3EM », nom OpenDTU). */
    val name: String? = null,
    /** Précision affichée (ex. SOC Titan, « via mDNS »). */
    val detail: String? = null,
    val viaMdns: Boolean = false,
) {
    /** Libellé principal affiché dans la liste des résultats. */
    val displayName: String
        get() = name?.takeIf { it.isNotBlank() } ?: kind.label
}

/** Ports sondés pendant le scan du sous-réseau. */
val DISCOVERY_PORTS = listOf(80, 443, 8080, 8899, 10081)

/**
 * Adresses IPv4 à sonder autour de [localIp] : le sous-réseau réel si
 * son préfixe est >= 24 (borné à 254 hôtes), sinon le /24 du téléphone
 * (un réseau plus grand n'est jamais scanné en entier). L'adresse du
 * téléphone, l'adresse réseau et le broadcast sont exclus.
 */
fun subnetHosts(localIp: String, prefixLength: Int): List<String> {
    val parts = localIp.trim().split(".")
    if (parts.size != 4) return emptyList()
    val octets = parts.map { it.toIntOrNull() ?: return emptyList() }
    if (octets.any { it !in 0..255 }) return emptyList()
    val ip = octets.fold(0L) { acc, o -> (acc shl 8) or o.toLong() }
    val prefix = prefixLength.coerceIn(0, 32)
    val effectivePrefix = maxOf(prefix, 24)
    if (effectivePrefix >= 31) return emptyList()
    val hostBits = 32 - effectivePrefix
    val mask = (0xFFFFFFFFL shl hostBits) and 0xFFFFFFFFL
    val network = ip and mask
    val broadcast = network or ((1L shl hostBits) - 1)
    val hosts = mutableListOf<String>()
    var current = network + 1
    while (current < broadcast) {
        if (current != ip) hosts += longToIpv4(current)
        current++
    }
    return hosts
}

private fun longToIpv4(value: Long): String =
    listOf(24, 16, 8, 0).joinToString(".") { shift ->
        ((value shr shift) and 0xFF).toString()
    }

/**
 * Fusionne les résultats mDNS et scan : déduplication par
 * (IP, type), en préférant l'entrée la plus riche (nom récupéré,
 * puis mDNS). Tri stable par type puis IP.
 */
fun mergeDetected(devices: List<DetectedDevice>): List<DetectedDevice> {
    val byKey = LinkedHashMap<Pair<String, DetectedKind>, DetectedDevice>()
    for (device in devices) {
        val key = device.ip to device.kind
        val existing = byKey[key]
        byKey[key] = when {
            existing == null -> device
            existing.name.isNullOrBlank() && !device.name.isNullOrBlank() ->
                device.copy(viaMdns = existing.viaMdns || device.viaMdns)
            !existing.viaMdns && device.viaMdns ->
                existing.copy(viaMdns = true)
            else -> existing
        }
    }
    return byKey.values.sortedWith(
        compareBy({ it.kind.ordinal }, { ipv4SortKey(it.ip) }),
    )
}

private fun ipv4SortKey(ip: String): Long =
    ip.split(".").fold(0L) { acc, part ->
        (acc shl 8) or (part.toLongOrNull() ?: 0L)
    }

/** Vrai si [ip] correspond déjà à une adresse configurée. */
fun isAlreadyConfigured(ip: String, configuredHosts: Collection<String>): Boolean {
    val target = ip.trim().lowercase()
    return configuredHosts.any { it.trim().lowercase() == target }
}

// ---------- Empreintes HTTP (lecture seule) ----------

private val discoveryJson = Json { ignoreUnknownKeys = true }

private fun jsonObjectOrNull(body: String) = runCatching {
    discoveryJson.parseToJsonElement(body).jsonObject
}.getOrNull()

/**
 * Empreinte Shelly : réponse de GET /rpc/Shelly.GetDeviceInfo
 * (Gen2/Gen3 : id, mac, model/app, fw_id) ou GET /shelly (Gen1 :
 * type, mac). Retourne le modèle/nom, ou null si ce n'est pas un
 * Shelly. Un 401 avec en-tête d'authentification Shelly est géré par
 * l'appelant (appareil présent mais protégé par mot de passe).
 */
fun classifyShelly(body: String): String? {
    val root = jsonObjectOrNull(body) ?: return null
    val model = root["app"]?.jsonPrimitive?.contentOrNull
        ?: root["model"]?.jsonPrimitive?.contentOrNull
        ?: root["type"]?.jsonPrimitive?.contentOrNull
    val id = root["id"]?.jsonPrimitive?.contentOrNull
    val mac = root["mac"]?.jsonPrimitive?.contentOrNull
    if (model == null && id == null) return null
    if (mac == null && root["fw_id"] == null && root["ver"] == null &&
        root["fw"] == null
    ) {
        return null
    }
    val name = root["name"]?.jsonPrimitive?.contentOrNull
        ?.takeIf { it.isNotBlank() }
    return listOfNotNull(name, model).joinToString(" · ")
        .ifBlank { "Shelly" }
}

/**
 * Empreinte OpenDTU : GET /api/livedata/status contient les clés
 * « inverters » et « total » (ou « hints »). Retourne un libellé avec
 * le nombre de micro-onduleurs, ou null.
 */
fun classifyOpenDtu(body: String): String? {
    val root = jsonObjectOrNull(body) ?: return null
    val inverters = root["inverters"] ?: return null
    if (root["total"] == null && root["hints"] == null) return null
    val count = runCatching {
        (inverters as? kotlinx.serialization.json.JsonArray)?.size
    }.getOrNull()
    return if (count != null) {
        "OpenDTU · $count micro-onduleur(s)"
    } else {
        "OpenDTU"
    }
}

/**
 * Empreinte Titan : réponse de POST /rpc/Indevolt.GetData, objet
 * {registre: valeur}. Présence du SOC (6009 ou 6002) ou de la
 * puissance batterie (6000). Retourne le SOC si présent.
 */
fun classifyTitan(body: String): String? {
    val root = jsonObjectOrNull(body) ?: return null
    fun value(register: Int): Double? =
        root[register.toString()]?.jsonPrimitive
            ?.contentOrNull?.toDoubleOrNull()
    val soc = value(6009) ?: value(6002)
    if (soc == null && value(6000) == null && value(6001) == null) {
        return null
    }
    return if (soc != null) {
        "Titan · SOC ${soc.toInt()} %"
    } else {
        "Titan"
    }
}

/**
 * Empreinte MR1 : GET /rpc/Meter.JsonData contient « active power »
 * (ou active_power) et les index total_act_energy. Retourne un
 * libellé, ou null.
 */
fun classifyMr1(body: String): String? {
    val root = jsonObjectOrNull(body) ?: return null
    val hasPower = root["active power"] != null ||
        root["active_power"] != null
    val hasIndex = root["total_act_energy"] != null ||
        root["total_act_ret_energy"] != null
    if (!hasPower || !hasIndex) return null
    return "MR1-D5-W"
}

/**
 * Empreinte Enphase : GET /info (HTTPS firmware 7+, HTTP avant)
 * renvoie un XML <envoy_info> avec série et version logicielle,
 * sans authentification. Retourne un libellé avec le firmware,
 * ou null. Le numéro de série complet n'est pas affiché.
 */
fun classifyEnphase(body: String): String? {
    if (!body.contains("envoy_info")) return null
    val software = Regex("<software>([^<]*)</software>").find(body)
        ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    return if (software != null) {
        "Passerelle Enphase · firmware $software"
    } else {
        "Passerelle Enphase"
    }
}

