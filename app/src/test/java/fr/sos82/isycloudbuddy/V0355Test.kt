package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.visibleModuleNames
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.3.55-dev : page mal calée au clic barre du bas.
 * Le pager est l'unique source de vérité ; ces tests
 * verrouillent l'ordre et les index cibles des clics,
 * modules conditionnels présents ou absents.
 */
class V0355Test {

    @Test
    fun septModulesIndexCibles() {
        val tabs = visibleModuleNames(true, true, true)
        assertEquals(7, tabs.size)
        assertEquals(3, tabs.indexOf("EVSE"))
        assertEquals(5, tabs.indexOf("BILAN"))
        assertEquals(6, tabs.indexOf("DEVICES"))
    }

    @Test
    fun sansBorneNiRouteurAucunePageVide() {
        val tabs = visibleModuleNames(true, false, false)
        assertEquals(
            listOf("HOME", "PRODUCTION", "BATTERIES", "BILAN", "DEVICES"),
            tabs,
        )
        assertEquals(-1, tabs.indexOf("EVSE"))
        assertEquals(3, tabs.indexOf("BILAN"))
    }

    @Test
    fun sansBatterieIndexDecalesProprement() {
        val tabs = visibleModuleNames(false, true, false)
        assertEquals(2, tabs.indexOf("EVSE"))
        assertEquals(4, tabs.indexOf("DEVICES"))
    }
}
