package fr.sos82.isycloudbuddy

import fr.sos82.isycloudbuddy.domain.DayCurveSource
import fr.sos82.isycloudbuddy.domain.Device
import fr.sos82.isycloudbuddy.domain.LivePower
import fr.sos82.isycloudbuddy.domain.NotificationSettings
import fr.sos82.isycloudbuddy.domain.NotificationState
import fr.sos82.isycloudbuddy.domain.Snapshot
import fr.sos82.isycloudbuddy.domain.SolarTimes
import fr.sos82.isycloudbuddy.domain.Station
import fr.sos82.isycloudbuddy.domain.TitanAlarm
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import fr.sos82.isycloudbuddy.domain.dayCurveScopeText
import fr.sos82.isycloudbuddy.domain.dayCurveSegmentForSource
import fr.sos82.isycloudbuddy.domain.dayCurveSourceForSegment
import fr.sos82.isycloudbuddy.domain.evaluateNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v0.3.27 : correspondance Local/Cloud de Puissances du jour
 * (bug d'inversion signalé le 2026-12-14) et alertes
 * micro-onduleurs seulement en journée.
 */
class V0327Test {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    @Test
    fun `segment 0 local segment 1 cloud sans inversion`() {
        assertEquals(
            DayCurveSource.LOCAL, dayCurveSourceForSegment(0),
        )
        assertEquals(
            DayCurveSource.CLOUD, dayCurveSourceForSegment(1),
        )
        assertEquals(0, dayCurveSegmentForSource(DayCurveSource.LOCAL))
        assertEquals(1, dayCurveSegmentForSource(DayCurveSource.CLOUD))
    }

    @Test
    fun `perimetre local nomme ses sources cloud ne les nomme pas`() {
        val labels = listOf("OpenDTU toit", "Shelly maison", "Titan sol (local)")
        val local = dayCurveScopeText(DayCurveSource.LOCAL, labels)
        // Vue Local : sources externes/locales incluses et nommées.
        assertTrue(local.contains("Historique local"))
        assertTrue(local.contains("sources incluses"))
        labels.forEach { assertTrue(local.contains(it)) }

        val cloud = dayCurveScopeText(DayCurveSource.CLOUD, labels)
        // Vue Cloud : périmètre Isypower, aucun appareil local nommé.
        assertTrue(cloud.contains("cloud Isypower"))
        assertTrue(cloud.contains("périmètre Isypower uniquement"))
        labels.forEach { assertFalse(cloud.contains(it)) }
    }

    private fun snapshot(devices: List<Device>) = Snapshot(
        stations = listOf(
            Station(
                stationId = 1L, name = "Test",
                live = LivePower(
                    pvPowerW = 0.0, gridPowerW = 0.0,
                    consumptionW = 300.0, batteryPowerW = 0.0,
                    evPowerW = 0.0, batterySocPercent = 50.0,
                ),
                devices = devices,
            ),
        ),
        fetchedAtMs = 0L,
    )

    private val micro = Device(
        deviceId = 11L, name = "Micro-onduleur toit",
        typeCode = "vm", onlineState = 0,
    )
    private val battery = Device(
        deviceId = 12L, name = "Titan 1",
        typeCode = "battery", onlineState = 0,
    )

    private fun evalAt(
        hour: Int,
        minute: Int = 0,
        settings: NotificationSettings = NotificationSettings(
            enabled = true,
        ),
        state: NotificationState = NotificationState(),
        devices: List<Device> = listOf(micro),
        sunrise: Int? = 8 * 60 + 30,
        sunset: Int? = 17 * 60,
    ): Pair<List<String>, NotificationState> {
        val now = LocalDateTime.of(2026, 12, 14, hour, minute)
            .atZone(zone).toInstant().toEpochMilli()
        val (events, newState) = evaluateNotifications(
            snapshot = snapshot(devices),
            settings = settings,
            previous = state,
            socLowPercent = 15,
            socHighPercent = 95,
            tempoTomorrow = null,
            tempoTomorrowDate = null,
            nowMs = now,
            sunriseMinute = sunrise,
            sunsetMinute = sunset,
            zone = zone,
        )
        return events.map { it.ruleId } to newState
    }

    @Test
    fun `micro hors ligne la nuit pas d alerte le matin oui`() {
        // Lever 8 h 30, coucher 17 h, marge 30 min :
        // fenêtre d'alerte 9 h 00 – 16 h 30.
        val (night, nightState) = evalAt(23, 0)
        assertTrue(night.isEmpty())
        // Non marqué signalé : pas d'alerte rétroactive, mais
        // alerte le matin s'il est toujours absent.
        assertTrue(nightState.offlineDeviceIds.isEmpty())
        val (morning, _) = evalAt(9, 15, state = nightState)
        assertEquals(listOf("offline_11"), morning)
    }

    @Test
    fun `marges lever coucher`() {
        // 8 h 45 : lever + 15 min, dans la marge, pas d'alerte.
        assertTrue(evalAt(8, 45).first.isEmpty())
        // 9 h 00 : marge écoulée, alerte.
        assertEquals(listOf("offline_11"), evalAt(9, 0).first)
        // 16 h 45 : coucher - 15 min, marge, pas d'alerte.
        assertTrue(evalAt(16, 45).first.isEmpty())
        // 16 h 30 : encore dans la fenêtre.
        assertEquals(listOf("offline_11"), evalAt(16, 30).first)
    }

    @Test
    fun `option desactivee alerte a toute heure`() {
        val settings = NotificationSettings(
            enabled = true, microOfflineDaytimeOnly = false,
        )
        assertEquals(
            listOf("offline_11"),
            evalAt(23, 0, settings = settings).first,
        )
    }

    @Test
    fun `autres appareils alertent la nuit comme avant`() {
        val (events, _) = evalAt(
            23, 0, devices = listOf(micro, battery),
        )
        assertEquals(listOf("offline_12"), events)
    }

    @Test
    fun `repli sans position fenetre par defaut`() {
        // Sans position : 7 h 30 – 20 h 30 (défaut 7 h – 21 h,
        // marge 30 min), dit dans les Réglages.
        assertTrue(
            evalAt(23, 0, sunrise = null, sunset = null)
                .first.isEmpty(),
        )
        assertEquals(
            listOf("offline_11"),
            evalAt(12, 0, sunrise = null, sunset = null).first,
        )
        assertFalse(
            SolarTimes.inProductionWindow(7 * 60 + 29, null, null),
        )
        assertTrue(
            SolarTimes.inProductionWindow(7 * 60 + 30, null, null),
        )
    }

    @Test
    fun `alarme titan mapping et inconnu honnete`() {
        assertEquals("Aucune alarme", TitanAlarm.label(0))
        assertEquals(
            "Connexion au réseau déconnectée", TitanAlarm.label(2),
        )
        assertEquals("Défaut de terre", TitanAlarm.label(11))
        assertEquals(
            "Alarme inconnue (code 87)", TitanAlarm.label(87),
        )
        assertEquals(null, TitanAlarm.displayText(0))
        assertEquals(null, TitanAlarm.displayText(null))
        assertEquals(
            "Alarme Titan : Surchauffe de l'onduleur (code 13)",
            TitanAlarm.displayText(13),
        )
        // Registre 8100 lu dans la réponse RPC locale.
        val parsed = parseTitanLocal(
            5L, "Titan 1", "{\"6009\": 55, \"8100\": 11}", 0L,
        )
        assertEquals(11, parsed.alarmCode)
    }

    @Test
    fun `alarme titan notifiee une fois puis rearmee`() {
        fun snap(code: Int?) = snapshot(emptyList()).copy(
            titanConnectors = listOf(
                TitanLocalData(
                    deviceId = 5L, label = "Titan 1",
                    alarmCode = code,
                ),
            ),
        )
        fun eval(code: Int?, state: NotificationState) =
            evaluateNotifications(
                snapshot = snap(code),
                settings = NotificationSettings(enabled = true),
                previous = state,
                socLowPercent = 15, socHighPercent = 95,
                tempoTomorrow = null, tempoTomorrowDate = null,
                nowMs = 0L, zone = zone,
            )
        val (e1, s1) = eval(11, NotificationState())
        assertEquals(listOf("titan_alarm_5"), e1.map { it.ruleId })
        // Même code relu : pas de répétition.
        val (e2, s2) = eval(11, s1)
        assertTrue(e2.isEmpty())
        // Changement de code : nouvelle alerte.
        val (e3, s3) = eval(13, s2)
        assertEquals(listOf("titan_alarm_5"), e3.map { it.ruleId })
        // Retour à 0 : silencieux, réarmé.
        val (e4, s4) = eval(0, s3)
        assertTrue(e4.isEmpty())
        val (e5, _) = eval(13, s4)
        assertEquals(listOf("titan_alarm_5"), e5.map { it.ruleId })
    }

    @Test
    fun `lever coucher paris mi decembre plausibles`() {
        // Paris 48,85 / 2,35, 14 décembre : lever vers 8 h 35,
        // coucher vers 16 h 55 (tolérance large, algorithme
        // approché assumé).
        val solar = SolarTimes.sunriseSunsetMinutes(
            48.85, 2.35, LocalDate.of(2026, 12, 14), zone,
        )
        assertTrue(solar != null)
        val (sunrise, sunset) = solar!!
        assertTrue(sunrise in 8 * 60..9 * 60 + 10)
        assertTrue(sunset in 16 * 60 + 20..17 * 60 + 30)
    }
}
