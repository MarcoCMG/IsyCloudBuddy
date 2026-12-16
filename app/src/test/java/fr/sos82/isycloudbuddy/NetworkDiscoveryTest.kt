package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DetectedDevice
import fr.sos82.isycloudbuddy.domain.DetectedKind
import fr.sos82.isycloudbuddy.domain.classifyMr1
import fr.sos82.isycloudbuddy.domain.classifyOpenDtu
import fr.sos82.isycloudbuddy.domain.classifyShelly
import fr.sos82.isycloudbuddy.domain.classifyTitan
import fr.sos82.isycloudbuddy.domain.isAlreadyConfigured
import fr.sos82.isycloudbuddy.domain.mergeDetected
import fr.sos82.isycloudbuddy.domain.subnetHosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Détection automatique des IP locales (v0.3.9) : logique pure. */
class NetworkDiscoveryTest {

    // ---------- Sous-réseau ----------

    @Test
    fun subnet24ExcludesSelfNetworkBroadcast() {
        val hosts = subnetHosts("192.168.1.42", 24)
        assertEquals(253, hosts.size)
        assertFalse(hosts.contains("192.168.1.42"))
        assertFalse(hosts.contains("192.168.1.0"))
        assertFalse(hosts.contains("192.168.1.255"))
        assertTrue(hosts.contains("192.168.1.1"))
        assertTrue(hosts.contains("192.168.1.254"))
    }

    @Test
    fun largerNetworkIsBoundedToPhoneSlash24() {
        // /16 : jamais scanné en entier, borné au /24 du téléphone.
        val hosts = subnetHosts("10.0.5.42", 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.startsWith("10.0.5.") })
    }

    @Test
    fun smallerSubnetRespected() {
        val hosts = subnetHosts("192.168.1.130", 25)
        assertEquals(125, hosts.size)
        assertTrue(hosts.contains("192.168.1.129"))
        assertTrue(hosts.contains("192.168.1.254"))
        assertFalse(hosts.contains("192.168.1.1"))
    }

    @Test
    fun invalidIpGivesNoHosts() {
        assertTrue(subnetHosts("pas-une-ip", 24).isEmpty())
        assertTrue(subnetHosts("192.168.1.999", 24).isEmpty())
        assertTrue(subnetHosts("192.168.1.42", 31).isEmpty())
    }

    // ---------- Fusion mDNS + scan ----------

    @Test
    fun mergeDeduplicatesByIpAndKindPreferringNamed() {
        val merged = mergeDetected(
            listOf(
                DetectedDevice(
                    "192.168.1.50", 80, DetectedKind.SHELLY,
                    viaMdns = true,
                ),
                DetectedDevice(
                    "192.168.1.50", 80, DetectedKind.SHELLY,
                    name = "Pro 3EM",
                ),
                DetectedDevice(
                    "192.168.1.60", 8080, DetectedKind.TITAN,
                    name = "Titan · SOC 42 %",
                ),
                // Même IP, type différent : conservés tous les deux.
                DetectedDevice(
                    "192.168.1.50", 8080, DetectedKind.MR1,
                    name = "MR1-D5-W",
                ),
            ),
        )
        assertEquals(3, merged.size)
        val shelly = merged.first { it.kind == DetectedKind.SHELLY }
        assertEquals("Pro 3EM", shelly.name)
        assertTrue(shelly.viaMdns)
    }

    @Test
    fun alreadyConfiguredMatchesCaseInsensitive() {
        assertTrue(
            isAlreadyConfigured(
                "192.168.1.50",
                listOf(" 192.168.1.50 ", "opendtu.local"),
            ),
        )
        assertFalse(
            isAlreadyConfigured("192.168.1.51", listOf("192.168.1.50")),
        )
    }

    // ---------- Empreintes ----------

    @Test
    fun shellyGen2Fingerprint() {
        val body = """{"name":null,"id":"shellypro3em-abc","mac":"AABB", """ +
            """"model":"SPEM-003CEBEU","app":"Pro3EM","fw_id":"2024"}"""
        assertNotNull(classifyShelly(body))
        assertTrue(classifyShelly(body)!!.contains("Pro3EM"))
    }

    @Test
    fun shellyGen1Fingerprint() {
        // Gen1 : /shelly renvoie type + mac + fw.
        val named = classifyShelly(
            """{"type":"SHEM","mac":"AABBCC","auth":false,"fw":"2023"}""",
        )
        assertNotNull(named)
        assertNull(classifyShelly("""{"hello":"world"}"""))
        assertNull(classifyShelly("pas du json"))
        assertNull(classifyShelly("""{"type":"SHEM"}"""))
    }

    @Test
    fun openDtuFingerprint() {
        val body = """{"inverters":[{"serial":"123","name":"HM-800"}],""" +
            """"total":{"Power":{"v":420.0}},"hints":{}}"""
        val named = classifyOpenDtu(body)
        assertNotNull(named)
        assertTrue(named!!.contains("1 micro-onduleur"))
        assertNull(classifyOpenDtu("""{"inverters":[]}"""))
        assertNull(classifyOpenDtu("""{"total":{}}"""))
    }

    @Test
    fun titanFingerprint() {
        val named = classifyTitan("""{"6009":42.0,"6000":120.0,"6001":1001}""")
        assertNotNull(named)
        assertTrue(named!!.contains("SOC 42 %"))
        assertNotNull(classifyTitan("""{"6000":-300.0}"""))
        assertNull(classifyTitan("""{"1234":1.0}"""))
        assertNull(classifyTitan("""{}"""))
    }

    @Test
    fun mr1Fingerprint() {
        val body = """{"active power":274.0,"voltage":230.1,""" +
            """"total_act_energy":1234.5,"total_act_ret_energy":56.0}"""
        assertNotNull(classifyMr1(body))
        assertNull(classifyMr1("""{"active power":274.0}"""))
        assertNull(classifyMr1("""{"total_act_energy":1.0}"""))
    }
}
