package fr.sos82.isycloudbuddy.domain

/**
 * Ordre des modules principaux (v0.3.26) : barre d'onglets
 * du bas et glissement horizontal du doigt partagent cette
 * même liste. Un module absent de l'installation (Batteries
 * sans batterie, Borne sans borne) n'y figure pas : ni
 * onglet, ni page vide dans le glissement.
 */
fun visibleModuleNames(
    hasBattery: Boolean,
    hasEvse: Boolean,
    hasRouter: Boolean = false,
): List<String> = buildList {
    add("HOME")
    add("PRODUCTION")
    if (hasBattery) add("BATTERIES")
    if (hasEvse) add("EVSE")
    // Routeur F1ATB local (v0.3.30) : seulement si ajouté.
    if (hasRouter) add("ROUTER")
    add("BILAN")
    add("DEVICES")
}
