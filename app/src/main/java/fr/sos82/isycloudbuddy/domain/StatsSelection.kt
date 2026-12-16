package fr.sos82.isycloudbuddy.domain

/**
 * Boutons d'ajout de statistiques par appareil et par compteur
 * (v0.3.12) : chaque appareil (Titan individuellement,
 * micro-onduleur Isypower, borne, Deye, Hoymiles) et chaque
 * compteur réseau peut être ajouté/retiré de l'affichage des
 * stats de la période choisie. Sélection persistante.
 *
 * Clés : `device:{deviceId}`, `pv:{sourceId}`,
 * `meter:isypower`, `meter:{sourceId}`.
 * Aucun mélange : chaque ligne porte sa source (cloud lu /
 * local lu / calculé) et les écarts compteur sont calculés
 * face au compteur qui fait foi, sans toucher aux totaux.
 */

/** Sélection par défaut : comparaison des compteurs affichée. */
val DEFAULT_STATS_SELECTION: Set<String> = setOf("meter:isypower")

/** Encodage persistant (une clé par ligne, trié, stable). */
fun encodeStatsSelection(selection: Set<String>): String =
    selection.sorted().joinToString("\n")

/** Décodage tolérant ; null = jamais réglé (défauts). */
fun decodeStatsSelection(text: String?): Set<String>? =
    text?.split("\n")?.map { it.trim() }
        ?.filter { it.isNotEmpty() }?.toSet()

/** Bascule une clé dans la sélection (ajout/retrait). */
fun toggleStatsSelection(
    selection: Set<String>,
    key: String,
): Set<String> =
    if (key in selection) selection - key else selection + key

/** Stat cloud d'un appareil à une date (component daté). */
data class DeviceCloudStat(
    /** Somme des chaînes PV lues pour cet appareil (W). */
    val pvChainsW: Double? = null,
    val pvChainCount: Int = 0,
    /** Énergie du jour lue si le composant l'expose (kWh). */
    val energyDayKwh: Double? = null,
    /** Canaux CT layoutPower du jour (W), par nom. */
    val ctW: Map<String, Double> = emptyMap(),
) {
    val hasData: Boolean
        get() = pvChainsW != null || energyDayKwh != null ||
            ctW.isNotEmpty()
}

/** Une ligne de comparaison compteur, étiquetée, jamais mélangée. */
data class MeterCompareRow(
    val key: String,
    val label: String,
    /** Source libellée : cloud lu, local lu, calculé… */
    val sourceLabel: String,
    val importKwh: Double? = null,
    val exportKwh: Double? = null,
    /** Message si pas de stats pour la période (pas de zéro inventé). */
    val note: String? = null,
    val isAuthority: Boolean = false,
    /** Écarts face au compteur qui fait foi (kWh), si calculables. */
    val gapImportKwh: Double? = null,
    val gapExportKwh: Double? = null,
)

/**
 * Calcule les écarts de chaque compteur face à celui qui fait
 * foi. Le compteur qui fait foi a un écart nul par construction ;
 * un compteur sans valeur garde un écart null (pas de zéro
 * inventé). Les totaux affichés ailleurs ne sont pas modifiés.
 */
fun meterComparisonWithGaps(
    rows: List<MeterCompareRow>,
    authorityKey: String,
): List<MeterCompareRow> {
    val authority = rows.firstOrNull { it.key == authorityKey }
    return rows.map { row ->
        val isAuthority = row.key == authorityKey
        row.copy(
            isAuthority = isAuthority,
            gapImportKwh = when {
                isAuthority -> if (row.importKwh != null) 0.0 else null
                row.importKwh != null && authority?.importKwh != null ->
                    row.importKwh - authority.importKwh
                else -> null
            },
            gapExportKwh = when {
                isAuthority -> if (row.exportKwh != null) 0.0 else null
                row.exportKwh != null && authority?.exportKwh != null ->
                    row.exportKwh - authority.exportKwh
                else -> null
            },
        )
    }
}

/** Clé du compteur qui fait foi selon le choix utilisateur. */
fun authorityMeterKey(
    choice: GridMeterChoice,
    meterSources: List<MeterSourceConfig>,
): String = when (choice) {
    GridMeterChoice.ISYPOWER -> "meter:isypower"
    GridMeterChoice.SHELLY -> meterSources
        .firstOrNull { it.kind == MeterSourceKind.SHELLY }
        ?.let { "meter:${it.sourceId}" } ?: "meter:isypower"
    GridMeterChoice.SOLARMAN -> meterSources
        .firstOrNull { it.kind == MeterSourceKind.SOLARMAN_MR1 }
        ?.let { "meter:${it.sourceId}" } ?: "meter:isypower"
}
