package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Lecture des programmes batterie via le vrai endpoint
 * trouvé dans les chaînes de l'APK officielle fournie par
 * l'utilisateur (v0.3.39, Expert, lecture seule) :
 * GET /api/v2/getBatteryCalendar/{sn}.
 * Endpoints voisins vus : addBatteryProgram,
 * updateBatteryProgram, deleteBatteryProgram,
 * selectBatteryProgram.
 *
 * Résultat copiable sans numéro de série : statut, code
 * métier, forme seule bornée complète, et valeurs des
 * seuls champs de programme (calendarName, name,
 * selected, périodes start/end/function/power/weekday/
 * timePhases). Tout id/programId est signalé présent
 * sans valeur.
 */
object BatteryPrograms {

    const val PATH_TEMPLATE =
        "/api/v2/getBatteryCalendar/{sn}"

    fun confirmationSummary(): String =
        "Vous allez lire les programmes de cette batterie " +
            "dans le cloud Isypower (GET " +
            "getBatteryCalendar, lecture seule, un seul " +
            "essai). Rien ne sera modifié : votre " +
            "programme en place ne peut pas changer. Le " +
            "résultat (statut, forme de la réponse et " +
            "valeurs des champs de programme, sans " +
            "identifiant ni numéro de série) s'affichera " +
            "dans le diagnostic, copiable."

    /** Champs dont la valeur peut être affichée. */
    private val VALUE_FIELDS = setOf(
        "calendarName", "name", "selected",
        "start", "end", "function", "power", "weekday",
    )

    /** Champs identifiant : présence seule, jamais valeur. */
    private fun isIdField(key: String): Boolean {
        val k = key.lowercase()
        return k == "id" || k.endsWith("id") ||
            k.contains("serial") || k == "sn"
    }

    /**
     * Lignes de valeurs de programme, bornées. Parcourt
     * récursivement objets/tableaux ; n'affiche que les
     * champs de programme, signale les id sans valeur,
     * ignore tout le reste.
     */
    fun valueLines(
        root: JsonElement?,
        maxLines: Int = 120,
    ): List<String> {
        if (root == null) return listOf("réponse non JSON")
        val lines = mutableListOf<String>()
        fun prim(el: JsonElement?): String = when (el) {
            null, JsonNull -> "—"
            is JsonPrimitive -> el.contentOrNull ?: "—"
            is JsonArray -> "[" + el.joinToString(", ") {
                prim(it)
            } + "]"
            else -> "…"
        }
        fun walk(path: String, el: JsonElement?, depth: Int) {
            if (lines.size >= maxLines || depth > 6) return
            when (el) {
                is JsonObject -> el.entries
                    .sortedBy { it.key }
                    .forEach { (key, value) ->
                        if (lines.size >= maxLines) return
                        when {
                            isIdField(key) &&
                                value !is JsonNull ->
                                lines += "$path.$key : " +
                                    "id présent (" +
                                    typeName(value) +
                                    ", valeur masquée)"
                            key in VALUE_FIELDS &&
                                value !is JsonObject ->
                                lines += "$path.$key : " +
                                    prim(value)
                            value is JsonObject ||
                                value is JsonArray ->
                                walk(
                                    "$path.$key",
                                    value,
                                    depth + 1,
                                )
                            else -> Unit
                        }
                    }
                is JsonArray -> el.forEachIndexed { i, item ->
                    walk("$path[${i + 1}]", item, depth + 1)
                }
                else -> Unit
            }
        }
        walk("racine", root, 0)
        if (lines.isEmpty()) {
            lines += "aucun champ de programme reconnu " +
                "dans la réponse"
        }
        if (lines.size >= maxLines) {
            lines += "… (valeurs tronquées)"
        }
        return lines
    }

    private fun typeName(el: JsonElement): String =
        when (el) {
            is JsonPrimitive ->
                if (el.isString) "chaîne" else "nombre/booléen"
            is JsonArray -> "tableau"
            is JsonObject -> "objet"
            else -> "autre"
        }

    /** Texte de résultat copiable, sans identifiant. */
    fun resultText(attempt: BatteryProgramsAttempt): String {
        val lines = mutableListOf<String>()
        lines += "Lecture des programmes " +
            "(getBatteryCalendar, lecture seule, Expert) :"
        val http = attempt.httpCode
            ?.let { "HTTP $it" } ?: "réseau injoignable"
        val api = attempt.apiCode
            ?.let { ", code métier $it" } ?: ""
        lines += "GET /api/v2/getBatteryCalendar/… : " +
            "$http$api" +
            (attempt.message
                ?.takeIf { it.isNotBlank() }
                ?.let { " — $it" } ?: "") + "."
        lines += when {
            attempt.httpCode == 404 ->
                "Conclusion : 404, le suffixe {sn} supposé " +
                    "n'est peut-être pas la bonne forme " +
                    "pour cet endpoint."
            attempt.httpCode != null &&
                attempt.httpCode in 200..299 ->
                "Conclusion : endpoint répondant, " +
                    "programmes lus ci-dessous."
            else ->
                "Conclusion : lecture refusée ou " +
                    "injoignable, rien n'a été modifié."
        }
        if (attempt.values.isNotEmpty()) {
            lines += "Valeurs de programme :"
            attempt.values.forEach { lines += "    $it" }
        }
        if (attempt.shape.isNotEmpty()) {
            lines += "Forme seule (clés et types) :"
            attempt.shape.forEach { lines += "    $it" }
        }
        return lines.joinToString("\n")
    }
}

/** Résultat brut du GET, sans identifiant. */
data class BatteryProgramsAttempt(
    val httpCode: Int?,
    val apiCode: Int?,
    val message: String?,
    val values: List<String> = emptyList(),
    val shape: List<String> = emptyList(),
)

/** Une phase horaire de programme (format prouvé). */
data class BatteryProgramPhase(
    val start: String,
    val end: String,
    val function: String,
    val power: Int?,
)

/** Un programme nommé et ses phases. */
data class BatteryProgram(
    val name: String,
    val phases: List<BatteryProgramPhase>,
)

/** Liste lue : programmes + index sélectionné. */
data class BatteryProgramList(
    val programs: List<BatteryProgram>,
    val selected: Int?,
) {
    val selectedProgram: BatteryProgram?
        get() = selected?.let { programs.getOrNull(it) }

    /** Affichage lecture seule, noms et phases. */
    fun displayLines(): List<String> {
        if (programs.isEmpty()) {
            return listOf("Aucun programme lu.")
        }
        val lines = mutableListOf<String>()
        programs.forEachIndexed { i, program ->
            val mark = if (i == selected) {
                " (sélectionné)"
            } else {
                ""
            }
            lines += "${i + 1}. ${program.name}$mark"
            program.phases.forEach { phase ->
                val power = phase.power
                    ?.let { ", $it W" } ?: ""
                lines += "    ${phase.start} → " +
                    "${phase.end}, ${phase.function}$power"
            }
        }
        return lines
    }
}

/**
 * Tests d'écriture à l'identique (v0.3.42, Expert) :
 * suffixe index/nom, un bouton par variante.
 * Refusés 404 en v0.3.40/0.3.41 (16 variantes), jamais
 * réessayés : update/select sans suffixe, suffixe {sn},
 * suffixe station, PUT, serialNumber dans le corps,
 * corps enveloppé/liste. Les chemins de l'APK officielle
 * se terminent par un slash : hypothèse restante, le
 * suffixe est l'index du programme sélectionné, ou son
 * nom encodé URL, seul ou après {sn}. Index et nom sont
 * ceux relus juste avant l'envoi ; {sn} jamais affiché,
 * index et nom affichables. Aucune valeur modifiée.
 */
enum class BatteryProgramWriteTest(
    val label: String,
    val method: String,
    val pathTemplate: String,
    val bodyDescription: String,
) {
    UPDATE_INDEX(
        "V1 POST idx · prog", "POST",
        "/api/v2/updateBatteryProgram/{index}",
        "corps supposé {name, timePhases} du " +
            "programme sélectionné, suffixe index",
    ),
    UPDATE_SN_INDEX(
        "V2 POST sn/idx · prog", "POST",
        "/api/v2/updateBatteryProgram/{sn}/{index}",
        "corps supposé {name, timePhases} du " +
            "programme sélectionné, suffixe série/index",
    ),
    UPDATE_INDEX_SN(
        "V3 POST idx/sn · prog", "POST",
        "/api/v2/updateBatteryProgram/{index}/{sn}",
        "corps supposé {name, timePhases} du " +
            "programme sélectionné, suffixe index/série",
    ),
    UPDATE_NAME(
        "V4 POST nom · prog", "POST",
        "/api/v2/updateBatteryProgram/{name}",
        "corps supposé {name, timePhases} du " +
            "programme sélectionné, suffixe nom encodé",
    ),
    UPDATE_SN_NAME(
        "V5 POST sn/nom · prog", "POST",
        "/api/v2/updateBatteryProgram/{sn}/{name}",
        "corps supposé {name, timePhases} du " +
            "programme sélectionné, suffixe série/nom",
    ),
    UPDATE_INDEX_SERIAL_BODY(
        "V6 POST idx · série+prog", "POST",
        "/api/v2/updateBatteryProgram/{index}",
        "corps supposé {serialNumber, name, " +
            "timePhases}, suffixe index",
    ),
    SELECT_INDEX_EMPTY(
        "W1 POST idx · vide", "POST",
        "/api/v2/selectBatteryProgram/{index}",
        "corps supposé {} vide, suffixe index",
    ),
    SELECT_SN_INDEX_EMPTY(
        "W2 POST sn/idx · vide", "POST",
        "/api/v2/selectBatteryProgram/{sn}/{index}",
        "corps supposé {} vide, suffixe série/index",
    ),
    SELECT_INDEX_BODY(
        "W3 POST idx · selected", "POST",
        "/api/v2/selectBatteryProgram/{index}",
        "corps supposé {selected: index actuel}, " +
            "suffixe index",
    ),
    SELECT_SN_INDEX_BODY(
        "W4 POST sn/idx · sel.", "POST",
        "/api/v2/selectBatteryProgram/{sn}/{index}",
        "corps supposé {selected: index actuel}, " +
            "suffixe série/index",
    ),
}

object BatteryProgramWrite {

    /** Parse data.programs[] + data.selected. */
    fun parse(root: JsonElement?): BatteryProgramList? {
        val data = (root as? JsonObject)
            ?.get("data") as? JsonObject ?: return null
        val programsJson = data["programs"] as? JsonArray
            ?: return null
        fun str(obj: JsonObject, key: String): String? =
            (obj[key] as? JsonPrimitive)?.contentOrNull
        val programs = programsJson.mapNotNull { item ->
            val obj = item as? JsonObject
                ?: return@mapNotNull null
            val name = str(obj, "name")
                ?: return@mapNotNull null
            val phases = (obj["timePhases"] as? JsonArray)
                ?.mapNotNull { phaseItem ->
                    val phase = phaseItem as? JsonObject
                        ?: return@mapNotNull null
                    val start = str(phase, "start")
                    val end = str(phase, "end")
                    val function = str(phase, "function")
                    if (start == null || end == null ||
                        function == null
                    ) {
                        null
                    } else {
                        BatteryProgramPhase(
                            start = start,
                            end = end,
                            function = function,
                            power = str(phase, "power")
                                ?.toIntOrNull(),
                        )
                    }
                } ?: emptyList()
            BatteryProgram(name, phases)
        }
        val selected = (data["selected"] as? JsonPrimitive)
            ?.contentOrNull?.toIntOrNull()
        return BatteryProgramList(programs, selected)
    }

    private fun phaseJson(
        phase: BatteryProgramPhase,
    ): JsonObject {
        val map = linkedMapOf<String, JsonElement>(
            "start" to JsonPrimitive(phase.start),
            "end" to JsonPrimitive(phase.end),
            "function" to JsonPrimitive(phase.function),
        )
        phase.power?.let { map["power"] = JsonPrimitive(it) }
        return JsonObject(map)
    }

    private fun programJson(
        program: BatteryProgram,
    ): JsonObject = JsonObject(
        linkedMapOf(
            "name" to JsonPrimitive(program.name),
            "timePhases" to JsonArray(
                program.phases.map(::phaseJson),
            ),
        ),
    )

    /**
     * Corps exact du test, ou null si rien à réécrire.
     * [serial] ne sert qu'à la variante serialNumber ;
     * il n'est jamais affiché dans les textes.
     */
    fun body(
        test: BatteryProgramWriteTest,
        list: BatteryProgramList,
        serial: String = "",
    ): JsonObject? {
        val selected = list.selected ?: return null
        val program = list.selectedProgram ?: return null
        val prog = programJson(program)
        fun withSerial(
            extra: Map<String, JsonElement>,
        ): JsonObject? =
            if (serial.isBlank()) {
                null
            } else {
                JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "serialNumber" to
                            JsonPrimitive(serial),
                    ) + extra,
                )
            }
        return when (test) {
            BatteryProgramWriteTest.UPDATE_INDEX,
            BatteryProgramWriteTest.UPDATE_SN_INDEX,
            BatteryProgramWriteTest.UPDATE_INDEX_SN,
            BatteryProgramWriteTest.UPDATE_NAME,
            BatteryProgramWriteTest.UPDATE_SN_NAME -> prog
            BatteryProgramWriteTest
                .UPDATE_INDEX_SERIAL_BODY ->
                withSerial(prog)
            BatteryProgramWriteTest.SELECT_INDEX_EMPTY,
            BatteryProgramWriteTest
                .SELECT_SN_INDEX_EMPTY ->
                JsonObject(emptyMap())
            BatteryProgramWriteTest.SELECT_INDEX_BODY,
            BatteryProgramWriteTest
                .SELECT_SN_INDEX_BODY ->
                JsonObject(
                    mapOf(
                        "selected" to
                            JsonPrimitive(selected),
                    ),
                )
        }
    }

    fun confirmationSummary(
        test: BatteryProgramWriteTest,
    ): String =
        "Vous allez tester « ${test.label} » : " +
            test.method + " " +
            test.pathTemplate
                .replace("{sn}", "…")
                .replace("{stationId}", "…")
                .replace("{index}", "index")
                .replace("{name}", "nom") +
            ", " + test.bodyDescription + ". Les " +
            "programmes seront d'abord relus, puis " +
            "réécrits strictement à l'identique (aucun " +
            "nom, aucune phase, aucun index modifié), " +
            "un seul envoi sans réessai, puis relus " +
            "pour comparer avant/après. La forme du " +
            "corps et le suffixe de l'adresse sont des " +
            "hypothèses : en cas de refus, rien ne " +
            "change. Résultat daté et copiable, sans " +
            "identifiant ni numéro de série affiché."

    /** Comparaison avant/après, différences nommées. */
    fun compare(
        before: BatteryProgramList?,
        after: BatteryProgramList?,
    ): String = when {
        before == null ->
            "avant : programmes illisibles, aucun envoi"
        after == null ->
            "après : relecture illisible, vérifiez " +
                "dans l'application officielle"
        before == after ->
            "programmes relus après envoi : identiques " +
                "à ceux d'avant (${before.programs.size} " +
                "programme(s), sélectionné " +
                "${before.selected?.plus(1) ?: "—"})"
        else ->
            "programmes relus après envoi : DIFFÉRENTS " +
                "(avant ${before.programs.size} " +
                "programme(s), sélectionné " +
                "${before.selected?.plus(1) ?: "—"} ; " +
                "après ${after.programs.size}, " +
                "sélectionné " +
                "${after.selected?.plus(1) ?: "—"}). " +
                "Vérifiez dans l'application officielle."
    }
}
