package fr.sos82.isycloudbuddy.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Gestion des programmes batteries cloud Isypower
 * (v0.3.43). Formes prouvées en réel le 2026-12-15 :
 * GET getBatteryCalendar/{sn}, POST
 * updateBatteryProgram/{sn}/{index} corps
 * {name,timePhases}, POST selectBatteryProgram/{sn}/{index},
 * POST addBatteryProgram/{sn} corps {name,timePhases}
 * (ajout prouvé le 2026-12-15). Suppression : POST
 * deleteBatteryProgram/{sn}/{index} refusé le même jour
 * (méthode incorrecte) ; voie principale DELETE même
 * chemin, variantes Expert séparées si refus. Hors phases :
 * pilotage automatique. Aucun SOC cible par phase :
 * l'énergie vaut puissance × durée.
 */

enum class CloudPhaseFunction(
    val apiValue: String,
    val label: String,
) {
    CHARGING("charging", "Charge"),
    DISCHARGING("discharging", "Décharge"),
    STANDBY("standby", "Veille"),
    ;

    companion object {
        fun fromApi(value: String?): CloudPhaseFunction? =
            entries.firstOrNull {
                it.apiValue == value?.trim()?.lowercase()
            }
    }
}

/** Phase en cours d'édition, identifiant stable. */
data class CloudPhaseDraft(
    val id: String,
    val function: CloudPhaseFunction =
        CloudPhaseFunction.CHARGING,
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 6 * 60,
    val powerW: Int = 1000,
) {
    fun toPhase(): BatteryProgramPhase =
        BatteryProgramPhase(
            start = formatCloudMinute(startMinute),
            end = formatCloudMinute(endMinute),
            function = function.apiValue,
            power = if (
                function == CloudPhaseFunction.STANDBY
            ) {
                null
            } else {
                powerW
            },
        )

    /** Durée en minutes, traversée minuit comprise. */
    val durationMinutes: Int
        get() = (endMinute - startMinute + 1440) % 1440

    fun summary(): String {
        val power = if (
            function == CloudPhaseFunction.STANDBY
        ) {
            ""
        } else {
            " à $powerW W"
        }
        val energy = if (
            function == CloudPhaseFunction.STANDBY
        ) {
            ""
        } else {
            val kwh = powerW * durationMinutes / 60000.0
            " (≈ " +
                String.format(
                    java.util.Locale.FRANCE, "%.1f", kwh,
                ) + " kWh)"
        }
        return "${function.label} " +
            "${formatCloudMinute(startMinute)} → " +
            "${formatCloudMinute(endMinute)}$power$energy"
    }

    companion object {
        fun from(
            id: String,
            phase: BatteryProgramPhase,
        ): CloudPhaseDraft = CloudPhaseDraft(
            id = id,
            function = CloudPhaseFunction
                .fromApi(phase.function)
                ?: CloudPhaseFunction.CHARGING,
            startMinute = parseCloudMinute(phase.start)
                ?: 22 * 60,
            endMinute = parseCloudMinute(phase.end)
                ?: 6 * 60,
            powerW = phase.power ?: 1000,
        )
    }
}

/**
 * Brouillon de programme : source de vérité unique du
 * formulaire, remplacé par copie à chaque champ modifié.
 * [id] stable pendant toute l'édition (bug v0.3.27 :
 * identifiant recréé à chaque recomposition, valeurs
 * réinitialisées). [index] null = création.
 */
data class CloudProgramDraft(
    val id: String,
    val index: Int? = null,
    val name: String = "",
    val phases: List<CloudPhaseDraft> = emptyList(),
) {
    fun toProgram(): BatteryProgram = BatteryProgram(
        name = name.trim(),
        phases = phases.map { it.toPhase() },
    )

    fun summaryLines(): List<String> =
        listOf("« ${name.trim()} »") +
            phases.map { "• ${it.summary()}" } +
            "Hors phases : pilotage automatique."

    /**
     * Validation affichée avant envoi. Chevauchements
     * détectés minute par minute, traversée minuit
     * comprise. Puissance bornée par les limites
     * connues quand elles sont remontées.
     */
    fun validate(
        maxChargeW: Int? = null,
        maxDischargeW: Int? = null,
    ): String? {
        if (name.isBlank()) {
            return "Donnez un nom au programme."
        }
        if (phases.isEmpty()) {
            return "Ajoutez au moins une phase."
        }
        phases.forEachIndexed { i, phase ->
            if (phase.startMinute == phase.endMinute) {
                return "Phase ${i + 1} : début et fin " +
                    "identiques, durée nulle ou journée " +
                    "entière ambiguë."
            }
            if (phase.function !=
                CloudPhaseFunction.STANDBY
            ) {
                if (phase.powerW <= 0) {
                    return "Phase ${i + 1} : puissance " +
                        "à régler."
                }
                val limit = when (phase.function) {
                    CloudPhaseFunction.CHARGING ->
                        maxChargeW
                    CloudPhaseFunction.DISCHARGING ->
                        maxDischargeW
                    CloudPhaseFunction.STANDBY -> null
                }
                if (limit != null && limit > 0 &&
                    phase.powerW > limit
                ) {
                    return "Phase ${i + 1} : " +
                        "${phase.powerW} W dépasse la " +
                        "limite connue de $limit W."
                }
            }
        }
        val owners = IntArray(1440) { -1 }
        phases.forEachIndexed { i, phase ->
            var minute = phase.startMinute
            while (minute != phase.endMinute) {
                val other = owners[minute]
                if (other >= 0) {
                    return "Phases ${other + 1} et " +
                        "${i + 1} se chevauchent à " +
                        formatCloudMinute(minute) + "."
                }
                owners[minute] = i
                minute = (minute + 1) % 1440
            }
        }
        return null
    }

    companion object {
        fun from(
            id: String,
            index: Int,
            program: BatteryProgram,
            phaseIds: List<String>,
        ): CloudProgramDraft = CloudProgramDraft(
            id = id,
            index = index,
            name = program.name,
            phases = program.phases.mapIndexed { i, phase ->
                CloudPhaseDraft.from(
                    phaseIds.getOrElse(i) { "$id-$i" },
                    phase,
                )
            },
        )
    }
}

fun formatCloudMinute(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return String.format(
        java.util.Locale.FRANCE, "%02d:%02d", m / 60, m % 60,
    )
}

/** Minutes planifiées d'un programme lu (hors auto). */
fun BatteryProgram.plannedMinutes(): Int =
    CloudDayChart.plannedMinutes(
        CloudDayChart.segments(
            phases.map {
                CalendarPeriod(
                    start = it.start,
                    end = it.end,
                    function = it.function,
                    powerW = it.power,
                )
            },
        ),
    )

/**
 * État d'un programme dans la liste (v0.3.45) :
 * [ACTIVE] = sélectionné et mode Calendrier
 * (ctr_mode = 2), donc exécuté par le cloud ;
 * [SELECTED] = sélectionné mais mode non Calendrier,
 * donc enregistré sans être exécuté ; [INACTIVE] =
 * non sélectionné. Libellés de badge affichés tels
 * quels sur chaque carte.
 */
enum class CloudProgramStatus(val badgeLabel: String) {
    ACTIVE("Actif"),
    SELECTED("Sélectionné"),
    INACTIVE("Inactif"),
}

/** État du programme d'index cloud [index]. */
fun cloudProgramStatus(
    index: Int,
    selected: Int?,
    controlMode: Int?,
): CloudProgramStatus = when {
    index != selected -> CloudProgramStatus.INACTIVE
    controlMode == 2 -> CloudProgramStatus.ACTIVE
    else -> CloudProgramStatus.SELECTED
}

/**
 * Programme prêt à afficher : [index] est l'index
 * cloud d'origine, à conserver tel quel pour
 * activer/éditer/supprimer même après le tri
 * d'affichage.
 */
data class CloudProgramEntry(
    val index: Int,
    val program: BatteryProgram,
    val status: CloudProgramStatus,
)

/**
 * Ordre d'affichage (v0.3.45) : le programme
 * sélectionné (actif ou non) en haut, les autres
 * ensuite dans leur ordre cloud d'origine. Fonction
 * pure : la liste lue n'est pas modifiée et chaque
 * entrée garde son index cloud.
 */
fun BatteryProgramList.orderedEntries(
    controlMode: Int?,
): List<CloudProgramEntry> = programs
    .mapIndexed { index, program ->
        CloudProgramEntry(
            index = index,
            program = program,
            status = cloudProgramStatus(
                index, selected, controlMode,
            ),
        )
    }
    .sortedWith(
        compareBy(
            {
                if (it.status ==
                    CloudProgramStatus.INACTIVE
                ) {
                    1
                } else {
                    0
                }
            },
            { it.index },
        ),
    )

/** Corps exact {name,timePhases}, power absent en veille. */
object CloudProgramApi {

    const val GET_TEMPLATE =
        "/api/v2/getBatteryCalendar/{sn}"
    const val ADD_TEMPLATE =
        "/api/v2/addBatteryProgram/{sn}"
    const val UPDATE_TEMPLATE =
        "/api/v2/updateBatteryProgram/{sn}/{index}"
    const val DELETE_TEMPLATE =
        "/api/v2/deleteBatteryProgram/{sn}/{index}"
    const val SELECT_TEMPLATE =
        "/api/v2/selectBatteryProgram/{sn}/{index}"

    fun programBody(program: BatteryProgram): JsonObject {
        val phases = program.phases.map { phase ->
            val map = linkedMapOf<String, JsonElement>(
                "start" to JsonPrimitive(phase.start),
                "end" to JsonPrimitive(phase.end),
                "function" to JsonPrimitive(phase.function),
            )
            phase.power?.let {
                map["power"] = JsonPrimitive(it)
            }
            JsonObject(map)
        }
        return JsonObject(
            linkedMapOf(
                "name" to JsonPrimitive(program.name),
                "timePhases" to JsonArray(phases),
            ),
        )
    }

    fun emptyBody(): JsonObject = JsonObject(emptyMap())

    /** Corps exact {index} des variantes de suppression. */
    fun indexBody(index: Int): JsonObject = JsonObject(
        mapOf("index" to JsonPrimitive(index)),
    )
}

/**
 * Formes de suppression d'un programme (v0.3.44).
 * [MAIN] est la voie normale ; les variantes Expert ne
 * sont jamais enchaînées automatiquement, chacune est
 * un bouton séparé agissant sur le programme désigné
 * par l'utilisateur, nommé dans la confirmation.
 * Aucun numéro de série dans les libellés.
 */
enum class CloudDeleteVariant(
    val method: String,
    val template: String,
    val withIndexBody: Boolean,
    val label: String,
) {
    MAIN(
        "DELETE", CloudProgramApi.DELETE_TEMPLATE, false,
        "DELETE delete/{sn}/{index}",
    ),
    PUT_SN_INDEX(
        "PUT", CloudProgramApi.DELETE_TEMPLATE, false,
        "PUT delete/{sn}/{index}",
    ),
    DELETE_SN_BODY(
        "DELETE", "/api/v2/deleteBatteryProgram/{sn}", true,
        "DELETE delete/{sn} corps {index}",
    ),
    POST_SN_BODY(
        "POST", "/api/v2/deleteBatteryProgram/{sn}", true,
        "POST delete/{sn} corps {index}",
    ),
    DELETE_INDEX(
        "DELETE", "/api/v2/deleteBatteryProgram/{index}",
        false, "DELETE delete/{index}",
    ),
    ;

    /** Texte de confirmation, programme nommé. */
    fun confirmation(programName: String, batteryName: String): String =
        "« $programName » sera supprimé du cloud pour " +
            "$batteryName, par la forme $label. Cette " +
            "suppression est définitive. Un seul envoi, " +
            "puis relecture ; en cas de refus, rien ne " +
            "sera réessayé automatiquement."

    companion object {
        /** Variantes Expert, hors voie principale. */
        val expert: List<CloudDeleteVariant> =
            entries.filter { it != MAIN }
    }
}

/** Modèle de programme prêt, pré-rempli ajustable. */
data class CloudProgramTemplate(
    val id: String,
    val title: String,
    val description: String,
    val warning: String? = null,
    val draft: (String, List<String>) -> CloudProgramDraft,
)

object CloudProgramTemplates {

    val all: List<CloudProgramTemplate> = listOf(
        CloudProgramTemplate(
            id = "hc-nuit",
            title = "HC nuit + auto jour",
            description = "Charge en heures creuses " +
                "22 h → 6 h, pilotage automatique le " +
                "reste de la journée.",
            draft = { id, phaseIds ->
                CloudProgramDraft(
                    id = id,
                    name = "HC nuit + auto jour",
                    phases = listOf(
                        CloudPhaseDraft(
                            id = phaseIds[0],
                            function =
                            CloudPhaseFunction.CHARGING,
                            startMinute = 22 * 60,
                            endMinute = 6 * 60,
                            powerW = 1000,
                        ),
                    ),
                )
            },
        ),
        // Modèle par défaut (v0.3.45) : charge HC la
        // nuit, puis pilotage automatique en HP. Aucune
        // décharge à puissance fixe : le jour, la
        // batterie suit la consommation de la maison
        // au lieu d'injecter un surplus éventuel.
        CloudProgramTemplate(
            id = "tempo-rouge",
            title = "Tempo rouge",
            description = "Charge la nuit en heures " +
                "creuses 22 h → 6 h, puis pilotage " +
                "automatique en heures pleines : la " +
                "batterie suit votre consommation, " +
                "sans décharge à puissance fixe. À " +
                "activer la veille d'un jour rouge, " +
                "puis retour Intelligent ensuite.",
            draft = { id, phaseIds ->
                CloudProgramDraft(
                    id = id,
                    name = "Tempo rouge",
                    phases = listOf(
                        CloudPhaseDraft(
                            id = phaseIds[0],
                            function =
                            CloudPhaseFunction.CHARGING,
                            startMinute = 22 * 60,
                            endMinute = 6 * 60,
                            powerW = 1000,
                        ),
                    ),
                )
            },
        ),
        // Variante optionnelle, usage rare : décharge
        // HP à puissance fixe, seulement si
        // l'utilisateur la choisit explicitement.
        CloudProgramTemplate(
            id = "tempo-rouge-decharge-hp",
            title = "Tempo rouge + décharge HP (option)",
            description = "Usage rare, seulement si " +
                "vous le souhaitez : charge en heures " +
                "creuses 22 h → 6 h, puis décharge à " +
                "puissance fixe en heures pleines " +
                "6 h → 22 h, au lieu du pilotage " +
                "automatique du modèle Tempo rouge. À " +
                "activer la veille d'un jour rouge, " +
                "puis retour Intelligent ensuite.",
            warning = "Décharge à puissance fixe : si " +
                "la maison consomme moins, le surplus " +
                "peut partir sur le réseau. Aucun SOC " +
                "cible n'existe par phase : réglez " +
                "puissance × durée selon votre batterie.",
            draft = { id, phaseIds ->
                CloudProgramDraft(
                    id = id,
                    name = "Tempo rouge + décharge HP",
                    phases = listOf(
                        CloudPhaseDraft(
                            id = phaseIds[0],
                            function =
                            CloudPhaseFunction.CHARGING,
                            startMinute = 22 * 60,
                            endMinute = 6 * 60,
                            powerW = 1000,
                        ),
                        CloudPhaseDraft(
                            id = phaseIds[1],
                            function =
                            CloudPhaseFunction.DISCHARGING,
                            startMinute = 6 * 60,
                            endMinute = 22 * 60,
                            powerW = 500,
                        ),
                    ),
                )
            },
        ),
        CloudProgramTemplate(
            id = "decharge-matin",
            title = "Décharge matin",
            description = "Décharge 6 h → 9 h pour " +
                "couvrir le matin, pilotage automatique " +
                "ensuite.",
            warning = "Décharge à puissance fixe : si " +
                "la maison consomme moins, le surplus " +
                "peut partir sur le réseau.",
            draft = { id, phaseIds ->
                CloudProgramDraft(
                    id = id,
                    name = "Décharge matin",
                    phases = listOf(
                        CloudPhaseDraft(
                            id = phaseIds[0],
                            function =
                            CloudPhaseFunction.DISCHARGING,
                            startMinute = 6 * 60,
                            endMinute = 9 * 60,
                            powerW = 500,
                        ),
                    ),
                )
            },
        ),
    )
}
