package app.ridecompanion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GroupTest {

    // ~0.009 degrees of latitude is about 1 km.
    private fun beacon(lat: Double, speed: Int = 40, t: Long = 0, movingAt: Long = t, heading: Float? = 0f) =
        Beacon(lat, 73.85, speed, heading, t, movingAt)

    @Test fun codesAreSixReadableCharacters() {
        val random = Random(7)
        repeat(200) {
            val code = GroupCode.generate(random)
            assertTrue(code, GroupCode.isValid(code))
            assertFalse(code.any { it in "0O1IL" })
        }
    }

    @Test fun typedCodesAreCleanedUp() {
        assertEquals("NH48KX", GroupCode.normalize(" nh4-8kx "))
        assertTrue(GroupCode.isValid(GroupCode.normalize("nh48kx")))
        assertFalse(GroupCode.isValid("NH48K"))
        assertFalse(GroupCode.isValid("NH48K0"))
    }

    @Test fun distanceAndBearing() {
        val d = Geo.distanceM(18.50, 73.85, 18.51, 73.85)
        assertEquals(1112.0, d, 5.0)
        assertEquals(0f, Geo.bearingDeg(18.50, 73.85, 18.51, 73.85), 0.5f)
        assertEquals(90f, Geo.bearingDeg(18.50, 73.85, 18.50, 73.86), 0.5f)
        // Heading east, a rider due north is 90 degrees to the left (270).
        assertEquals(270f, Geo.relativeDeg(0f, 90f), 0.01f)
    }

    @Test fun distancesReadLikeRoadSigns() {
        assertEquals("400 m", Geo.formatDistance(410.0))
        assertEquals("1.2 km", Geo.formatDistance(1_230.0))
        assertEquals("12 km", Geo.formatDistance(12_300.0))
    }

    @Test fun beaconWaitsForDistanceOrTime() {
        val last = beacon(18.50, t = 0)
        assertTrue(BeaconSchedule.shouldSend(null, last))
        // Too soon, even though far.
        assertFalse(BeaconSchedule.shouldSend(last, beacon(18.51, t = 4_000)))
        // 5 s later and 100+ m on.
        assertTrue(BeaconSchedule.shouldSend(last, beacon(18.501, t = 5_000)))
        // Crawling: barely moved, but 30 s passed.
        assertFalse(BeaconSchedule.shouldSend(last, beacon(18.5002, t = 20_000)))
        assertTrue(BeaconSchedule.shouldSend(last, beacon(18.5002, t = 30_000)))
    }

    @Test fun stoppedRidersSendOnceAMinute() {
        val last = beacon(18.50, speed = 0, t = 0)
        assertFalse(BeaconSchedule.shouldSend(last, beacon(18.50, speed = 0, t = 45_000)))
        assertTrue(BeaconSchedule.shouldSend(last, beacon(18.50, speed = 0, t = 60_000)))
    }

    @Test fun hotPhoneSlowsDown() {
        val last = beacon(18.50, t = 0)
        val far = beacon(18.51, t = 20_000)
        assertTrue(BeaconSchedule.shouldSend(last, far))
        assertFalse(BeaconSchedule.shouldSend(last, far, heat = Heat.WARM))
        assertFalse(BeaconSchedule.shouldSend(last, far, lowBattery = true))
        assertFalse(BeaconSchedule.shouldSend(last, beacon(18.51, t = 45_000), heat = Heat.HOT))
        assertTrue(BeaconSchedule.shouldSend(last, beacon(18.51, t = 60_000), heat = Heat.HOT))
    }

    private fun group(vararg beacons: Pair<String, Beacon>) = GroupState(
        code = "NH48KX", leadId = "arjun", myId = "me", expiresAtMs = Long.MAX_VALUE,
        riders = listOf("me", "arjun", "meera", "rahul").associateWith { Rider(it, it, null) },
        beacons = beacons.toMap(), events = emptyList(),
    )

    @Test fun fellBehindFiresOnceUntilTheyCatchUp() {
        val watch = GroupWatch()
        val far = group("arjun" to beacon(18.53), "me" to beacon(18.52), "meera" to beacon(18.50))
        val alerts = watch.newAlerts(far, 0)
        assertEquals(listOf("meera"), alerts.map { it.riderId })
        assertTrue(alerts.single() is GroupAlert.FellBehind)
        assertTrue(watch.newAlerts(far, 1_000).isEmpty())
        // Back within 1.5 km of the lead, then dropping back again: a new alert.
        watch.newAlerts(group("arjun" to beacon(18.53), "me" to beacon(18.52), "meera" to beacon(18.52)), 2_000)
        assertEquals(1, watch.newAlerts(far, 3_000).size)
    }

    @Test fun stoppedAwayFromMeAlertsAfterTwoMinutes() {
        val watch = GroupWatch()
        fun at(now: Long) = group(
            "arjun" to beacon(18.52, t = now), "me" to beacon(18.52, t = now),
            "rahul" to beacon(18.515, speed = 0, t = now, movingAt = 0),
        )
        assertTrue(watch.newAlerts(at(60_000), 60_000).isEmpty())
        val alerts = watch.newAlerts(at(130_000), 130_000)
        assertTrue(alerts.single() is GroupAlert.Stopped)
        assertTrue(watch.views(at(130_000), 130_000).first { it.rider.id == "rahul" }.alert)
    }

    @Test fun stoppedTogetherIsNotAnAlert() {
        val watch = GroupWatch()
        val state = group(
            "arjun" to beacon(18.52), "me" to beacon(18.52, speed = 0, movingAt = 0),
            "rahul" to beacon(18.5201, speed = 0, t = 0, movingAt = 0),
        )
        assertTrue(watch.newAlerts(state, 300_000).isEmpty())
    }

    @Test fun theLeadSeesAheadByDirection() {
        val state = group("arjun" to beacon(18.53), "me" to beacon(18.52), "meera" to beacon(18.50)).copy(leadId = "me")
        val views = GroupWatch().views(state, 0)
        assertTrue(views.first { it.rider.id == "arjun" }.ahead)
        assertFalse(views.first { it.rider.id == "meera" }.ahead)
    }

    @Test fun viewsSortNearestFirstAndKnowWhoIsAhead() {
        val views = GroupWatch().views(
            group("arjun" to beacon(18.53), "me" to beacon(18.52), "meera" to beacon(18.50), "rahul" to beacon(18.525)),
            0,
        )
        assertEquals(listOf("rahul", "arjun", "meera"), views.map { it.rider.id })
        assertTrue(views.first { it.rider.id == "rahul" }.ahead)
        assertFalse(views.first { it.rider.id == "meera" }.ahead)
        // Heading north: Meera (south) is behind me, arrow pointing down.
        assertEquals(180f, views.first { it.rider.id == "meera" }.arrowDeg!!, 1f)
    }
}
