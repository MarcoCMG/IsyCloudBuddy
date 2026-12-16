package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.MicroInverterDetail
import fr.sos82.isycloudbuddy.domain.PvConnectorData
import fr.sos82.isycloudbuddy.domain.PvPlacement
import fr.sos82.isycloudbuddy.domain.PvRoleMode
import fr.sos82.isycloudbuddy.domain.PvSourceConfig
import fr.sos82.isycloudbuddy.domain.PvSourceKind
import fr.sos82.isycloudbuddy.domain.PvString
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.applyInverterAliases
import fr.sos82.isycloudbuddy.domain.applyPvSources
import fr.sos82.isycloudbuddy.domain.decodePlacement
import fr.sos82.isycloudbuddy.domain.encodePlacement
import fr.sos82.isycloudbuddy.domain.inverterAliasKey
import fr.sos82.isycloudbuddy.domain.groundPvW
import fr.sos82.isycloudbuddy.domain.resolveGroundPv
import fr.sos82.isycloudbuddy.domain.withResolvedGroundPv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PV sol par Titan (v0.3.4) : la 2e Titan ne doit plus manquer. */
class GroundPvTest {

    private fun titan(id: Long, name: String, vararg strings: Double) = Device(
        deviceId = id, name = name, typeCode = "battery",
        placement = PvPlacement.GROUND,
        pvStrings = strings.mapIndexed { i, w -> PvString("PV${i + 1}", w) },
    )

    private val vm = Device(
        deviceId = 9L, name = "Micro-onduleur toit", typeCode = "vm",
        pvStrings = listOf(PvString("PV1", 45.0)),
    )

    @Test
    fun `deux Titan detail complet agrégat station incomplet`() {
        // Cas utilisateur : toit 45, T1 130, T2 90, agrégat station
        // ne couvrant que T1 (130). Sol = 220, total = 265.
        val devices = listOf(vm, titan(1, "T1", 80.0, 50.0), titan(2, "T2", 90.0))
        val live = LivePower(
            pvPowerW = 45.0, batteryPvPowerW = 130.0, batteryPvStationW = 130.0,
        ).withResolvedGroundPv(devices)
        assertEquals(220.0, live.batteryPvPowerW!!, 0.001)
        assertEquals(265.0, live.totalPvPowerW!!, 0.001)
        // Agrégat conservé en contrôle, jamais additionné (pas 350).
        assertEquals(130.0, live.batteryPvStationW!!, 0.001)
        val r = resolveGroundPv(130.0, devices)
        assertTrue(r.detailComplete)
        assertEquals(90.0, r.discrepancyW!!, 0.001)
    }

    @Test
    fun `agrégat station cohérent avec le détail`() {
        val devices = listOf(titan(1, "T1", 130.0), titan(2, "T2", 90.0))
        val r = resolveGroundPv(220.0, devices)
        assertEquals(220.0, r.groundW!!, 0.001)
        assertEquals(0.0, r.discrepancyW!!, 0.001)
    }

    @Test
    fun `détail partiel agrégat plus grand fait foi sans addition`() {
        // T2 sans chaînes remontées, station à 220 : on garde 220,
        // on n'additionne pas 130 + 220.
        val devices = listOf(titan(1, "T1", 130.0), titan(2, "T2"))
        val r = resolveGroundPv(220.0, devices)
        assertEquals(220.0, r.groundW!!, 0.001)
        assertEquals(false, r.detailComplete)
    }

    @Test
    fun `détail partiel plus grand que station`() {
        val devices = listOf(titan(1, "T1", 130.0), titan(2, "T2"))
        assertEquals(130.0, resolveGroundPv(90.0, devices).groundW!!, 0.001)
    }

    @Test
    fun `aucun détail agrégat station seul comme avant`() {
        val r = resolveGroundPv(221.0, listOf(vm, titan(1, "T1"), titan(2, "T2")))
        assertEquals(221.0, r.groundW!!, 0.001)
        assertNull(r.detailW)
    }

    @Test
    fun `aucune mesure sol inconnu pas zéro inventé`() {
        val live = LivePower(pvPowerW = 45.0).withResolvedGroundPv(listOf(vm))
        assertNull(live.batteryPvPowerW)
        assertEquals(45.0, live.totalPvPowerW!!, 0.001)
    }

    @Test
    fun `chaînes du micro-onduleur toit jamais dans le sol`() {
        assertNull(vm.groundPvW)
        val r = resolveGroundPv(null, listOf(vm, titan(1, "T1", 130.0)))
        assertEquals(130.0, r.groundW!!, 0.001)
    }

    @Test
    fun `nuit détail à zéro complet sol zéro`() {
        val devices = listOf(titan(1, "T1", 0.0), titan(2, "T2", 0.0))
        val r = resolveGroundPv(0.0, devices)
        assertEquals(0.0, r.groundW!!, 0.001)
        assertTrue(r.detailComplete)
    }

    @Test
    fun `emplacements Deye sol Hoymiles pergola T2 sol total recoupe`() {
        // Base Isypower : toit 45, T1 130 sol, T2 90 sol.
        val devices = listOf(
            vm,
            titan(1, "T1", 130.0).copy(placement = PvPlacement.GROUND),
            titan(2, "T2", 90.0).copy(placement = PvPlacement.GROUND),
        )
        val base = Snapshot(
            stations = listOf(
                Station(
                    stationId = 1L, name = "Maison",
                    live = LivePower(
                        pvPowerW = 45.0, batteryPvPowerW = 130.0,
                        batteryPvStationW = 130.0,
                        gridPowerW = -100.0, consumptionW = 200.0,
                        batteryPowerW = 0.0,
                    ),
                    devices = devices,
                ),
            ),
        )
        val configs = listOf(
            PvSourceConfig(
                "deye", PvSourceKind.SOLARMAN_LOCAL, "Deye",
                roleMode = PvRoleMode.ADD_TO_ROOF,
                placement = PvPlacement.GROUND,
            ),
            PvSourceConfig(
                "hoymiles", PvSourceKind.OPENDTU, "Hoymiles",
                roleMode = PvRoleMode.ADD_TO_ROOF,
                placement = PvPlacement.OTHER,
                placementLabel = "Pergola",
            ),
        )
        val data = listOf(
            PvConnectorData("deye", PvSourceKind.SOLARMAN_LOCAL, "Deye",
                totalPowerW = 300.0),
            PvConnectorData("hoymiles", PvSourceKind.OPENDTU, "Hoymiles",
                totalPowerW = 500.0),
        )
        val live = applyPvSources(base, configs, data).stations[0].live
        // Toit 45 + Sol (220 DC + 300 AC) + Pergola 500 = 1065.
        assertEquals(
            listOf("Toit" to 45.0, "Sol" to 520.0, "Pergola" to 500.0),
            live.pvByPlacementW,
        )
        assertEquals(1065.0, live.totalPvPowerW!!, 0.001)
        // AC = 45 + 300 + 500 ; DC Titan = 220, bilan cohérent.
        assertEquals(845.0, live.acPvPowerW!!, 0.001)
        assertEquals(220.0, live.dcPvPowerW!!, 0.001)
    }

    @Test
    fun `Titan place en autre libelle libre`() {
        val devices = listOf(
            titan(1, "T1", 130.0).copy(placement = PvPlacement.GROUND),
            titan(2, "T2", 90.0).copy(
                placement = PvPlacement.OTHER, placementLabel = "Garage",
            ),
        )
        val live = LivePower(
            pvPowerW = 45.0, batteryPvStationW = 130.0,
        ).withResolvedGroundPv(devices)
        assertEquals(130.0, live.batteryPvPowerW!!, 0.001)
        assertEquals(90.0, live.pvOtherDcW!!, 0.001)
        assertEquals(265.0, live.totalPvPowerW!!, 0.001)
        assertEquals(
            listOf("Toit" to 45.0, "Sol" to 130.0, "Garage" to 90.0),
            live.pvByPlacementW,
        )
    }

    @Test
    fun `encodage emplacement persistant`() {
        assertEquals(
            PvPlacement.OTHER to "Pergola",
            decodePlacement(encodePlacement(PvPlacement.OTHER, "Pergola")),
        )
        assertEquals(
            PvPlacement.GROUND to null,
            decodePlacement(encodePlacement(PvPlacement.GROUND, null)),
        )
        // Ancienne valeur absente : défaut Toit, migration douce.
        assertEquals(PvPlacement.ROOF to null, decodePlacement(null))
    }

    @Test
    fun `renommage local onduleur externe et reinitialisation`() {
        val inverter = MicroInverterDetail(
            name = "HMS-2000", originalName = "HMS-2000", serial = "ABC123",
        )
        val data = listOf(
            PvConnectorData(
                "hoymiles", PvSourceKind.OPENDTU, "Hoymiles",
                inverters = listOf(inverter),
            ),
        )
        val key = inverterAliasKey("hoymiles", inverter)
        val renamed = applyInverterAliases(data, mapOf(key to "Pergola Ouest"))
        assertEquals("Pergola Ouest", renamed[0].inverters[0].name)
        // Alias retiré : nom d'origine restauré.
        val reset = applyInverterAliases(renamed, emptyMap())
        assertEquals("HMS-2000", reset[0].inverters[0].name)
    }
}
