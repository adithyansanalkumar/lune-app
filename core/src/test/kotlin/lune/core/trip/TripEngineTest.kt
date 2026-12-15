package lune.core.trip

import lune.core.geo.LatLon
import lune.core.network.fixtureNetwork
import lune.core.place.PinPlace
import lune.core.place.StationPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripEngineTest {
    private val net = fixtureNetwork()
    private val toS5 = StationPlace("w", "Work", "S5")
    private val toS3 = StationPlace("s", "School", "S3")

    private fun fixAt(branch: String, progress: Double, t: Long) = Fix(net.at(branch, progress), 20f, t)

    @Test
    fun alarmsWhenEstimateUnderThreshold() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 0.2, T0))
        e.onFix(fixAt("A-E1", 0.5, T0 + 30_000))
        // 3.5 segments * 120 s = 420 s left > 180 s
        assertEquals(Phase.FINAL_LEG, e.tick(T0 + 30_000).phase)
        assertEquals(7, e.tick(T0 + 30_000).minutesLeft)
        // Dead reckoning: after 250 s, 170 s left <= 180 s
        assertEquals(Phase.ALARM, e.tick(T0 + 280_000).phase)
    }

    @Test
    fun alarmsOnFirstFixWhenAlreadyClose() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 3.6, T0)) // ~400 m before S5
        assertEquals(Phase.ALARM, e.tick(T0).phase)
    }

    @Test
    fun gpsInWakeZoneOverridesDelay() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onDelay(600)
        e.onFix(fixAt("A-E1", 3.5, T0))
        assertEquals(Phase.ALARM, e.tick(T0 + 1_000).phase)
    }

    @Test
    fun pinAlarmsInsideDistance() {
        val pin = PinPlace("p", "Gym", net.stations.getValue("S5").pos)
        val e = TripEngine(pin, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 1.0, T0)) // ~3 km away
        assertEquals(Phase.FINAL_LEG, e.tick(T0).phase)
        assertEquals(3000, e.tick(T0).distanceLeftM!!, "distance") // rounded to 100 m
        e.onFix(fixAt("A-E1", 2.7, T0 + 60_000)) // ~1.3 km away
        assertEquals(Phase.ALARM, e.tick(T0 + 60_000).phase)
    }

    @Test
    fun pinPassedAfterMovingAway() {
        val pin = PinPlace("p", "Gym", net.stations.getValue("S3").pos)
        val e = TripEngine(pin, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 1.8, T0))
        e.onFix(fixAt("A-E1", 2.0, T0 + 30_000))
        e.onFix(fixAt("A-E1", 2.5, T0 + 60_000))
        assertEquals(Phase.PASSED, e.tick(T0 + 60_000).phase)
    }

    @Test
    fun stationPassedMessageExactCopy() {
        val e = TripEngine(toS3, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 0.2, T0))
        e.onFix(fixAt("A-E1", 0.5, T0 + 30_000))
        e.onFix(fixAt("A-E1", 2.5, T0 + 300_000))
        val s = e.tick(T0 + 300_000)
        assertEquals(Phase.PASSED, s.phase)
        assertEquals("You passed Châtelet-Les Halles. Get off at the next stop.", s.passedMessage)
    }

    @Test
    fun pinPassedMessageExactCopy() {
        val pin = PinPlace("p", "Gym", net.stations.getValue("S3").pos)
        val e = TripEngine(pin, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 2.0, T0))
        e.onFix(fixAt("A-E1", 2.6, T0 + 60_000))
        assertEquals("You've passed your stop.", e.tick(T0 + 60_000).passedMessage)
    }

    @Test
    fun dismissThenEndAfterFiveMinutes() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 3.6, T0))
        assertEquals(Phase.ALARM, e.tick(T0).phase)
        e.onDismissed(T0 + 10_000)
        assertEquals(Phase.WATCHING_AFTER_DISMISS, e.tick(T0 + 20_000).phase)
        assertEquals(Phase.ENDED, e.tick(T0 + 10_000 + 5 * 60_000).phase)
    }

    @Test
    fun dismissThenPassDetected() {
        val e = TripEngine(toS3, net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 1.2, T0))
        e.onFix(fixAt("A-E1", 1.5, T0 + 30_000))
        assertEquals(Phase.ALARM, e.tick(T0 + 30_000).phase)
        e.onDismissed(T0 + 40_000)
        e.onFix(fixAt("A-E1", 2.5, T0 + 120_000))
        assertEquals(Phase.PASSED, e.tick(T0 + 120_000).phase)
        e.onDismissed(T0 + 130_000)
        assertEquals(Phase.ENDED, e.tick(T0 + 130_000).phase)
    }

    @Test
    fun undergroundWarningAfterFiveMinutesWithoutFix() {
        val e = TripEngine(toS5, net)
        assertFalse(e.tick(T0).showUndergroundWarning)
        assertFalse(e.tick(T0 + 4 * 60_000).showUndergroundWarning)
        assertTrue(e.tick(T0 + 6 * 60_000).showUndergroundWarning)
        assertEquals(Phase.WAITING_FOR_FINAL_LEG, e.tick(T0 + 6 * 60_000).phase)
    }

    @Test
    fun positionEstimatedWhenDeadReckoning() {
        val e = TripEngine(StationPlace("w", "Work", "S5", wakeMinutes = 1), net)
        e.tick(T0)
        e.onFix(fixAt("A-E1", 0.2, T0))
        e.onFix(fixAt("A-E1", 0.5, T0 + 30_000))
        assertFalse(e.tick(T0 + 40_000).positionEstimated)
        assertTrue(e.tick(T0 + 230_000).positionEstimated)
    }

    @Test
    fun coarseFixInsideWakeZoneStillWakes() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onFix(Fix(net.at("A-E1", 3.6), 900f, T0)) // ~400 m away, poor accuracy
        assertEquals(Phase.ALARM, e.tick(T0).phase)
    }

    @Test
    fun wildPinFixDoesNotMarkPassed() {
        val pin = PinPlace("p", "Gym", net.stations.getValue("S3").pos)
        val e = TripEngine(pin, net)
        e.tick(T0)
        e.onFix(Fix(net.at("A-E1", 2.0), 1200f, T0))          // wild fix right on the pin
        e.onFix(Fix(net.at("A-E1", 1.0), 20f, T0 + 30_000))   // real position, 1 km before
        assertTrue(e.tick(T0 + 30_000).phase != Phase.PASSED)
    }

    @Test
    fun unknownStationNeedsBackupAndIsFlagged() {
        val e = TripEngine(StationPlace("x", "Gone", "NOPE"), net)
        assertFalse(e.destinationKnown)
        assertTrue(e.needsBackupPrompt)
        assertTrue(TripEngine(toS5, net).destinationKnown)
    }

    @Test
    fun cancelEnds() {
        val e = TripEngine(toS5, net)
        e.tick(T0)
        e.onCancelled()
        assertEquals(Phase.ENDED, e.tick(T0).phase)
        assertNull(e.tick(T0).passedMessage)
    }

    @Test
    fun needsBackupPromptForTunnelOnlyStation() {
        assertTrue(TripEngine(StationPlace("a", "A", "S5"), net).needsBackupPrompt)
        assertFalse(TripEngine(StationPlace("b", "B", "S2"), net).needsBackupPrompt)
        assertFalse(TripEngine(StationPlace("c", "C", "S5", backupMinutes = 30), net).needsBackupPrompt)
    }
}
