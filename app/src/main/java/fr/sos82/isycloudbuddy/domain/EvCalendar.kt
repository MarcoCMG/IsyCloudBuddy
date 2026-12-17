package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Planificateur borne cloud (v0.3.85-dev).
 *
 * Lecture prouvée en réel par l'utilisateur le
 * 2026-12-17 : GET /api/v2/getEvCalendarV2/{série},
 * HTTP 200, code métier 200, data.programs[] avec
 * enabled/name/timePhases(2)/weekdays(7), puis écriture
 * prouvée le même jour : POST
 * /api/v2/saveEvCalendar/{série} avec data relu, HTTP
 * 200, code métier 200, relecture identique. Les
 * candidats centrale, device/ev/, PUT et sans suffixe
 * ont été refusés et ne sont pas réessayés.
 *
 * L'intérieur des phases n'ayant été prouvé qu'en
 * forme, l'édition modifie les champs reconnus dans
 * les objets relus et préserve tous les autres champs
 * tels quels : aucun champ inconnu n'est perdu. Un
 * programme nouveau reprend la forme du premier
 * programme relu quand il existe ; sinon la forme
 * {enabled,name,timePhases,weekdays} lue, avec des
 * phases {start,end,function}. Chaque envoi est
 * confirmé, unique, puis relu et comparé au résultat
 * attendu ; un refus n'est jamais réessayé.
 */
data class EvCalendarPhase(
    val startMinute: Int?,
    val endMinute: Int?,
    val summary: String,
    /** Fonction brute lue, traduite à l'affichage. */
    val function: String? = null,
    /** Phase brute relue, champs inconnus compris. */
    val raw: JsonObject = JsonObject(emptyMap()),
) {
    val durationMinutes: Int?
        get() {
            val start = startMinute ?: return null
            val end = endMinute ?: return null
            if (start == end) return null
            if (end == 1440) return 1440 - start
            return (end - start + 1440) % 1440
        }

    val functionLabel: String
        get() = EvCalendar.functionLabel(function)
}

data class EvCalendarProgram(
    val name: String,
    val enabled: Boolean?,
    val weekdaysLabel: String,
    val phases: List<EvCalendarPhase>,
    /** Programme brut relu, champs inconnus compris. */
    val raw: JsonObject = JsonObject(emptyMap()),
    /** Jours actifs lundi→dimanche, si décodables. */
    val weekdays: List<Boolean>? = null,
) {
    val plannedMinutes: Int
        get() = phases.sumOf { it.durationMinutes ?: 0 }
}

data class EvCalendarData(
    val programs: List<EvCalendarProgram>,
    /** data brut relu, jamais affiché tel quel. */
    val rawData: JsonObject,
) {
    /** Forme canonique pour comparer avant/après. */
    val canonical: String
        get() = EvCalendar.canonical(rawData)
}

enum class EvCalendarWriteCandidate(
    val label: String,
    val method: String,
    val template: String,
    val bodyKind: BodyKind,
) {
    POST_SN_DATA(
        "POST saveEvCalendar/{série} · data relu",
        "POST",
        "/api/v2/saveEvCalendar/{sn}",
        BodyKind.DATA,
    ),
    POST_SN_PROGRAMS(
        "POST saveEvCalendar/{série} · programs relus",
        "POST",
        "/api/v2/saveEvCalendar/{sn}",
        BodyKind.PROGRAMS,
    ),
    PUT_SN_DATA(
        "PUT saveEvCalendar/{série} · data relu",
        "PUT",
        "/api/v2/saveEvCalendar/{sn}",
        BodyKind.DATA,
    ),
    POST_DATA(
        "POST saveEvCalendar · data relu",
        "POST",
        "/api/v2/saveEvCalendar",
        BodyKind.DATA,
    ),
    ;

    enum class BodyKind { DATA, PROGRAMS }

    fun body(data: EvCalendarData): JsonObject =
        when (bodyKind) {
            BodyKind.DATA -> data.rawData
            BodyKind.PROGRAMS -> JsonObject(
                mapOf(
                    "programs" to
                        (data.rawData["programs"]
                            ?: JsonArray(emptyList())),
                ),
            )
        }

    fun confirmationSummary(): String =
        "Vous allez tester « $label » en Expert. " +
            "Le calendrier sera d'abord relu, puis " +
            "réécrit à l'identique, sans changer " +
            "aucun programme, aucun jour ni aucune " +
            "période, en un seul envoi sans réessai. " +
            "Il sera ensuite relu et comparé à la " +
            "lecture initiale. Si le cloud refuse " +
            "cette forme, rien ne sera réessayé " +
            "automatiquement."
}

/** Fonction d'une période du planificateur borne. */
enum class EvPhaseFunction(
    val apiValue: String,
    val label: String,
) {
    MANUAL("manual", "Manuel"),
    STANDBY("standby", "Veille"),
    INTELLIGENT("intelligent", "Intelligent"),
    ;

    companion object {
        fun fromApi(value: String?): EvPhaseFunction? =
            when (value?.trim()?.lowercase()) {
                "manual", "manuel", "charging",
                "charge" -> MANUAL
                "standby", "veille" -> STANDBY
                "intelligent", "auto" -> INTELLIGENT
                else -> null
            }
    }
}

/** Période en édition, identifiant stable. */
data class EvPhaseDraft(
    val id: String,
    val function: EvPhaseFunction =
        EvPhaseFunction.MANUAL,
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 6 * 60,
    /** Phase relue d'origine, préservée à l'envoi. */
    val raw: JsonObject? = null,
) {
    val durationMinutes: Int
        get() = if (endMinute == 1440) {
            1440 - startMinute
        } else {
            (endMinute - startMinute + 1440) % 1440
        }

    fun summary(): String =
        "${function.label} " +
            "${formatCloudMinute(startMinute)} → " +
            if (endMinute == 1440) {
                "24:00"
            } else {
                formatCloudMinute(endMinute)
            }

    companion object {
        fun from(
            id: String,
            phase: EvCalendarPhase,
        ): EvPhaseDraft = EvPhaseDraft(
            id = id,
            function = EvPhaseFunction
                .fromApi(phase.function)
                ?: EvPhaseFunction.MANUAL,
            startMinute = phase.startMinute ?: 22 * 60,
            endMinute = phase.endMinute ?: 6 * 60,
            raw = phase.raw,
        )
    }
}

/**
 * Brouillon de programme borne : source de vérité
 * unique du formulaire, remplacé par copie à chaque
 * champ modifié, identifiant stable pendant toute
 * l'édition. [index] null = création.
 */
data class EvProgramDraft(
    val id: String,
    val index: Int? = null,
    val name: String = "",
    val enabled: Boolean = true,
    /** Lundi→dimanche. */
    val weekdays: List<Boolean> =
        List(7) { true },
    val phases: List<EvPhaseDraft> = emptyList(),
    /** Programme relu d'origine, préservé à l'envoi. */
    val raw: JsonObject? = null,
) {
    fun validate(): String? {
        if (name.isBlank()) {
            return "Donnez un nom au programme."
        }
        if (weekdays.none { it }) {
            return "Choisissez au moins un jour."
        }
        if (phases.isEmpty()) {
            return "Ajoutez au moins une période."
        }
        phases.forEachIndexed { i, phase ->
            if (phase.startMinute !in 0..1439 ||
                phase.endMinute !in 0..1440 ||
                phase.durationMinutes == 0
            ) {
                return "Période ${i + 1} : début et " +
                    "fin identiques, durée nulle ou " +
                    "journée entière ambiguë."
            }
        }
        val owners = IntArray(1440) { -1 }
        phases.forEachIndexed { i, phase ->
            var minute = phase.startMinute
            repeat(phase.durationMinutes) {
                val other = owners[minute]
                if (other >= 0) {
                    return "Périodes ${other + 1} et " +
                        "${i + 1} se chevauchent à " +
                        formatCloudMinute(minute) + "."
                }
                owners[minute] = i
                minute = (minute + 1) % 1440
            }
        }
        return null
    }

    fun summaryLines(): List<String> =
        listOf(
            "« ${name.trim()} » · " +
                if (enabled) "activé" else "désactivé",
            "Jours : " + EvCalendar.weekdaysText(weekdays),
        ) + phases.map { "• ${it.summary()}" } +
            "Hors plages : intelligent, solaire d'abord."

    companion object {
        fun from(
            id: String,
            index: Int,
            program: EvCalendarProgram,
            phaseIds: List<String>,
        ): EvProgramDraft = EvProgramDraft(
            id = id,
            index = index,
            name = program.name,
            enabled = program.enabled ?: true,
            weekdays = program.weekdays
                ?: List(7) { true },
            phases = program.phases.mapIndexed { i, phase ->
                EvPhaseDraft.from(
                    phaseIds.getOrElse(i) { "$id-$i" },
                    phase,
                )
            },
            raw = program.raw,
        )
    }
}

/** Action de gestion du calendrier borne. */
sealed interface EvCalendarAction {
    val summary: String

    data class Save(
        val draft: EvProgramDraft,
    ) : EvCalendarAction {
        override val summary: String
            get() = (if (draft.index == null) {
                "Créer le programme"
            } else {
                "Modifier le programme"
            }) + " " + draft.summaryLines()
                .joinToString("\n")
    }

    data class SetEnabled(
        val index: Int,
        val name: String,
        val enabled: Boolean,
    ) : EvCalendarAction {
        override val summary: String
            get() = (if (enabled) {
                "Activer"
            } else {
                "Désactiver"
            }) + " le programme « $name »."
    }

    data class Delete(
        val index: Int,
        val name: String,
    ) : EvCalendarAction {
        override val summary: String
            get() = "Supprimer le programme " +
                "« $name » du cloud."
    }
}

object EvCalendar {
    /** Planificateur accessible en mode Hybride seul. */
    fun accessibleInMode(controlMode: Int?): Boolean =
        controlMode == 2

    const val GET_TEMPLATE =
        "/api/v2/getEvCalendarV2/{sn}"

    fun parse(root: JsonElement?): EvCalendarData? {
        val data = (root as? JsonObject)
            ?.get("data") as? JsonObject ?: return null
        val programsJson = data["programs"] as? JsonArray
            ?: return null
        val programs = programsJson.mapNotNull { item ->
            val obj = item as? JsonObject
                ?: return@mapNotNull null
            val name = primitiveText(obj["name"])
                ?.takeIf { it.isNotBlank() }
                ?: "Programme sans nom remonté"
            val enabled = (obj["enabled"] as? JsonPrimitive)
                ?.contentOrNull?.lowercase()
                ?.let {
                    when (it) {
                        "true", "1" -> true
                        "false", "0" -> false
                        else -> null
                    }
                }
            val phases = (obj["timePhases"] as? JsonArray)
                ?.mapNotNull { phaseItem ->
                    (phaseItem as? JsonObject)
                        ?.let(::parsePhase)
                } ?: emptyList()
            EvCalendarProgram(
                name = name,
                enabled = enabled,
                weekdaysLabel = weekdaysLabel(
                    obj["weekdays"] ?: obj["weekday"],
                ),
                phases = phases,
                raw = obj,
                weekdays = decodeWeekdays(
                    obj["weekdays"] ?: obj["weekday"],
                ),
            )
        }
        return EvCalendarData(programs, data)
    }

    private fun parsePhase(obj: JsonObject): EvCalendarPhase {
        val start = minuteValue(
            obj, listOf(
                "start", "startTime", "begin",
                "beginTime", "startMinute",
            ),
        )
        val end = minuteValue(
            obj, listOf(
                "end", "endTime", "finish",
                "finishTime", "endMinute",
            ),
        )
        val function = primitiveText(
            obj["function"] ?: obj["mode"] ?: obj["type"],
        )
        val details = obj.entries
            .filterNot { (key, _) -> isIdField(key) }
            .mapNotNull { (key, value) ->
                primitiveSummary(value)?.let { raw ->
                    val shown = when (key) {
                        "function", "mode", "type" ->
                            functionLabel(raw)
                        "power", "powerW" ->
                            if (raw.toIntOrNull() != null) {
                                "$raw W"
                            } else {
                                raw
                            }
                        else -> raw
                    }
                    "${fieldLabel(key)} : $shown"
                }
            }
        val range = if (start != null && end != null) {
            "${formatCloudMinute(start)} → " +
                if (end == 1440) {
                    "24:00"
                } else {
                    formatCloudMinute(end)
                }
        } else {
            null
        }
        val summary = listOfNotNull(range)
            .plus(details.filterNot {
                range != null &&
                    (it.startsWith("début :") ||
                        it.startsWith("fin :"))
            })
            .joinToString(" · ")
            .ifBlank {
                "Période lue, champs non reconnus"
            }
        return EvCalendarPhase(start, end, summary, function, obj)
    }

    private fun minuteValue(
        obj: JsonObject,
        keys: List<String>,
    ): Int? {
        keys.forEach { key ->
            val text = primitiveText(obj[key])
                ?: return@forEach
            if (text.trim() == "24:00") return 1440
            parseCloudMinute(text)?.let { return it }
            val number = text.toIntOrNull()
                ?: return@forEach
            when {
                key.endsWith("Minute") &&
                    number in 0..1439 -> return number
                number in 0..23 -> return number * 60
            }
        }
        return null
    }

    /**
     * Fonction de période en clair. Formes relevées
     * sur la capture officielle utilisateur du
     * 2026-12-17 : manuel, veille, hors plages
     * intelligent solaire d'abord. Inconnu affiché
     * tel quel, jamais deviné.
     */
    fun functionLabel(function: String?): String =
        when (function?.trim()?.lowercase()) {
            "manual", "manuel" -> "Manuel"
            "standby", "veille" -> "Veille"
            "charging", "charge" -> "Charge"
            "intelligent", "auto" ->
                "Intelligent, solaire d'abord"
            null, "" -> "fonction non remontée"
            else -> function.trim()
        }

    fun weekdaysLabel(value: JsonElement?): String {
        val array = value as? JsonArray
            ?: return "jours non remontés"
        val texts = array.mapNotNull {
            primitiveText(it)?.trim()
        }.filter { it.isNotEmpty() }
        if (texts.isEmpty()) return "jours non remontés"
        val booleans = texts.map {
            when (it.lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
        }
        if (booleans.all { it != null } &&
            texts.size == 7
        ) {
            val active = booleans.mapIndexedNotNull {
                index, active ->
                if (active == true) index + 1 else null
            }
            return when {
                active.size == 7 -> "tous les jours"
                active.isEmpty() -> "aucun jour actif"
                else -> "jours actifs (positions " +
                    "cloud) : ${active.joinToString(", ")}"
            }
        }
        if (texts.toSet().size >= 7) {
            return "tous les jours"
        }
        return "jours (codes cloud) : " +
            texts.joinToString(", ")
    }

    private fun primitiveText(
        value: JsonElement?,
    ): String? = (value as? JsonPrimitive)
        ?.contentOrNull

    private fun primitiveSummary(
        value: JsonElement,
    ): String? = when (value) {
        JsonNull -> null
        is JsonPrimitive -> value.contentOrNull
        is JsonArray -> value.mapNotNull {
            primitiveText(it)
        }.takeIf { it.isNotEmpty() }
            ?.joinToString(", ", "[", "]")
        else -> null
    }

    private fun fieldLabel(key: String): String =
        when (key) {
            "start", "startTime", "begin",
            "beginTime", "startMinute" -> "début"
            "end", "endTime", "finish",
            "finishTime", "endMinute" -> "fin"
            "function", "mode", "type" -> "fonction"
            "power", "powerW" -> "puissance"
            "enabled" -> "activée"
            else -> key
        }

    private fun isIdField(key: String): Boolean {
        val k = key.lowercase()
        return k == "id" || k.endsWith("id") ||
            k.contains("serial") || k == "sn"
    }


    const val SAVE_TEMPLATE =
        "/api/v2/saveEvCalendar/{sn}"

    val WEEKDAY_LABELS = listOf(
        "lundi", "mardi", "mercredi", "jeudi",
        "vendredi", "samedi", "dimanche",
    )

    fun weekdaysText(weekdays: List<Boolean>): String {
        val active = weekdays.mapIndexedNotNull { i, on ->
            if (on) WEEKDAY_LABELS.getOrNull(i) else null
        }
        return when {
            active.size == 7 -> "tous les jours"
            active.isEmpty() -> "aucun jour"
            else -> active.joinToString(", ")
        }
    }

    /**
     * Jours relus → lundi→dimanche. Formes décodées :
     * 7 booléens (ou 0/1) dans l'ordre, ou codes
     * présents 0-6 / 1-7. Toute autre forme rend null :
     * l'écran le dit au lieu de deviner.
     */
    fun decodeWeekdays(
        value: JsonElement?,
    ): List<Boolean>? {
        val array = value as? JsonArray ?: return null
        val texts = array.map {
            primitiveText(it)?.trim()?.lowercase()
        }
        if (texts.size == 7 && texts.all {
                it in setOf("true", "false")
            }
        ) {
            return texts.map { it == "true" }
        }
        val numbers = texts.map { it?.toIntOrNull() }
        if (numbers.any { it == null }) return null
        val values = numbers.filterNotNull()
        if (values.size == 7 &&
            values.all { it == 0 || it == 1 } &&
            values.toSet().size < 7
        ) {
            // 7 positions 0/1 : ordre lundi→dimanche.
            // [0,1,2,3,4,5,6] ne passe pas ici.
            return values.map { it == 1 }
        }
        if (values.all { it in 0..6 } &&
            values.toSet().size == values.size
        ) {
            return List(7) { it in values }
        }
        if (values.all { it in 1..7 } &&
            values.toSet().size == values.size
        ) {
            return List(7) { it + 1 in values }
        }
        return null
    }

    /**
     * Réencode les jours dans la forme relue quand
     * elle est connue (booléens, positions 0/1, codes
     * 0-6 ou 1-7), sinon codes 0-6 lundi=0.
     */
    private fun encodeWeekdays(
        weekdays: List<Boolean>,
        original: JsonElement?,
    ): JsonArray {
        val array = original as? JsonArray
        val texts = array?.map {
            primitiveText(it)?.trim()?.lowercase()
        } ?: emptyList()
        val numbers = texts.map { it?.toIntOrNull() }
        return when {
            texts.size == 7 && texts.all {
                it in setOf("true", "false")
            } -> JsonArray(
                weekdays.map { JsonPrimitive(it) },
            )
            numbers.size == 7 &&
                numbers.all { it == 0 || it == 1 } &&
                numbers.filterNotNull()
                    .toSet().size < 7 ->
                JsonArray(
                    weekdays.map {
                        JsonPrimitive(if (it) 1 else 0)
                    },
                )
            numbers.isNotEmpty() &&
                numbers.all { it != null && it in 1..7 } &&
                numbers.none { it == 0 } &&
                numbers.filterNotNull()
                    .toSet().size == numbers.size &&
                // [1..7] complet ou codes 1-7 sans 0 :
                // seulement si un code > 6 tranche.
                numbers.any { (it ?: 0) > 6 } ->
                JsonArray(
                    weekdays.mapIndexedNotNull { i, on ->
                        if (on) JsonPrimitive(i + 1)
                        else null
                    },
                )
            else -> JsonArray(
                weekdays.mapIndexedNotNull { i, on ->
                    if (on) JsonPrimitive(i) else null
                },
            )
        }
    }

    private fun phaseJson(
        phase: EvPhaseDraft,
        template: JsonObject?,
    ): JsonObject {
        val base = LinkedHashMap<String, JsonElement>(
            phase.raw ?: template ?: emptyMap(),
        )
        val startKey = listOf(
            "start", "startTime", "begin",
            "beginTime", "startMinute",
        ).firstOrNull { it in base } ?: "start"
        val endKey = listOf(
            "end", "endTime", "finish",
            "finishTime", "endMinute",
        ).firstOrNull { it in base } ?: "end"
        val functionKey = listOf(
            "function", "mode", "type",
        ).firstOrNull { it in base } ?: "function"
        fun minuteJson(key: String, minute: Int) =
            if (key.endsWith("Minute")) {
                JsonPrimitive(minute % 1440)
            } else if (minute == 1440) {
                JsonPrimitive("24:00")
            } else {
                JsonPrimitive(formatCloudMinute(minute))
            }
        base[startKey] =
            minuteJson(startKey, phase.startMinute)
        base[endKey] = minuteJson(endKey, phase.endMinute)
        // Fonction relue du même libellé conservée
        // telle quelle (ex. charging) ; sinon valeur
        // de l'énumération.
        val originalFunction =
            primitiveText(base[functionKey])
        base[functionKey] = JsonPrimitive(
            if (EvPhaseFunction.fromApi(
                    originalFunction,
                ) == phase.function &&
                originalFunction != null
            ) {
                originalFunction
            } else {
                phase.function.apiValue
            },
        )
        return JsonObject(base)
    }

    private fun programJson(
        draft: EvProgramDraft,
        template: JsonObject?,
    ): JsonObject {
        val base = LinkedHashMap<String, JsonElement>(
            draft.raw ?: template ?: emptyMap(),
        )
        val phaseTemplate = draft.raw
            ?.get("timePhases")?.let { it as? JsonArray }
            ?.firstOrNull() as? JsonObject
            ?: template?.get("timePhases")
                ?.let { it as? JsonArray }
                ?.firstOrNull() as? JsonObject
        base["name"] = JsonPrimitive(draft.name.trim())
        base["enabled"] = JsonPrimitive(draft.enabled)
        val weekdaysKey =
            if ("weekdays" in base ||
                "weekday" !in base
            ) {
                "weekdays"
            } else {
                "weekday"
            }
        base[weekdaysKey] = encodeWeekdays(
            draft.weekdays, base[weekdaysKey],
        )
        base["timePhases"] = JsonArray(
            draft.phases.map {
                phaseJson(it, phaseTemplate)
            },
        )
        return JsonObject(base)
    }

    /**
     * Corps data complet après action, construit sur
     * le calendrier relu : autres programmes et champs
     * inconnus préservés tels quels. Null si l'index
     * visé n'existe plus dans la lecture fraîche.
     */
    fun applyAction(
        calendar: EvCalendarData,
        action: EvCalendarAction,
    ): JsonObject? {
        val rawPrograms =
            (calendar.rawData["programs"] as? JsonArray)
                ?.toMutableList() ?: mutableListOf()
        val template = rawPrograms
            .firstOrNull() as? JsonObject
        when (action) {
            is EvCalendarAction.Save -> {
                val json = programJson(
                    action.draft, template,
                )
                val index = action.draft.index
                if (index == null) {
                    rawPrograms.add(json)
                } else {
                    if (index !in rawPrograms.indices) {
                        return null
                    }
                    rawPrograms[index] = json
                }
            }
            is EvCalendarAction.SetEnabled -> {
                if (action.index !in
                    rawPrograms.indices
                ) {
                    return null
                }
                val current = rawPrograms[action.index]
                    as? JsonObject ?: return null
                rawPrograms[action.index] = JsonObject(
                    current + ("enabled" to
                        JsonPrimitive(action.enabled)),
                )
            }
            is EvCalendarAction.Delete -> {
                if (action.index !in
                    rawPrograms.indices
                ) {
                    return null
                }
                rawPrograms.removeAt(action.index)
            }
        }
        return JsonObject(
            calendar.rawData +
                ("programs" to JsonArray(rawPrograms)),
        )
    }

    /**
     * Comparaison après relecture : le calendrier relu
     * correspond-il au corps envoyé ? Les programmes
     * sont comparés champ par champ sur les champs
     * gérés (nom, activé, jours décodés, périodes
     * début/fin/fonction), car le cloud peut
     * normaliser les formes ; le reste est dit
     * différent sans faux succès.
     */
    fun matchesExpected(
        expectedBody: JsonObject,
        reread: EvCalendarData,
    ): Boolean {
        val expected = parse(
            JsonObject(mapOf("data" to expectedBody)),
        ) ?: return false
        if (expected.programs.size !=
            reread.programs.size
        ) {
            return false
        }
        return expected.programs.zip(reread.programs)
            .all { (want, got) ->
                want.name == got.name &&
                    want.enabled == got.enabled &&
                    want.weekdays == got.weekdays &&
                    want.phases.size == got.phases.size &&
                    want.phases.zip(got.phases)
                        .all { (w, g) ->
                            w.startMinute ==
                                g.startMinute &&
                                w.endMinute ==
                                    g.endMinute &&
                                EvPhaseFunction.fromApi(
                                    w.function,
                                ) == EvPhaseFunction
                                    .fromApi(g.function)
                        }
            }
    }

    /** JSON canonique : clés triées récursivement. */
    fun canonical(element: JsonElement): String =
        when (element) {
            is JsonObject -> element.entries
                .sortedBy { it.key }
                .joinToString(",", "{", "}") {
                    "\"${it.key}\":" +
                        canonical(it.value)
                }
            is JsonArray -> element.joinToString(
                ",", "[", "]",
            ) { canonical(it) }
            else -> element.toString()
        }
}
