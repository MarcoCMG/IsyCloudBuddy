package fr.sos82.isycloudbuddy.domain

/**
 * Présence d'équipements dans l'installation (v0.3.15, règle
 * utilisateur) : un appareil absent n'est mentionné nulle part
 * — ni page principale, ni stats, ni modules, ni ligne à zéro,
 * ni chip. Présent mais injoignable ou sans donnée ce jour-là :
 * mention honnête conservée. La présence se juge sur les
 * appareils découverts, jamais sur une valeur de puissance
 * (un champ cloud peut exister sans l'appareil).
 */
data class InstallationPresence(
    val hasBattery: Boolean,
    val hasEvse: Boolean,
    val hasMeter: Boolean,
    val hasMicroInverter: Boolean,
) {
    companion object {
        fun of(station: Station?): InstallationPresence {
            val devices = station?.devices.orEmpty()
            return InstallationPresence(
                hasBattery = devices.any { it.isBattery },
                hasEvse = devices.any { it.isEvse },
                hasMeter = devices.any { it.isMeter },
                hasMicroInverter = devices.any {
                    it.typeCode.equals("vm", ignoreCase = true)
                },
            )
        }
    }
}
