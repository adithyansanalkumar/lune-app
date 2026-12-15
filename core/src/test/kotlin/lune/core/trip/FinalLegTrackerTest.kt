package lune.core.trip

import lune.core.geo.LatLon
import lune.core.network.RerNetwork
import lune.core.network.fixtureNetwork
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Position at [progress] along a branch of the fixture network (linear between stations). */
fun RerNetwork.at(branchId: String, progress: Double): LatLon {
    val ids = branch(branchId).stationIds
    val i = progress.toInt().coerceAtMost(ids.size - 2)
    val f = progress - i
    val a = stations.getValue(ids[i]).pos
    val b = stations.getValue(ids[i + 1]).pos
    return LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
}

const val T0 = 1_000_000L

class FinalLegTrackerTest {
    private val net = fixtureNetwork()

    private fun fix(branch: String, progress: Double, t: Long, acc: Float = 20f) =
        Fix(net.at(branch, progress), acc, t)

    private fun confirmedToward(dest: String): FinalLegTracker =
        FinalLegTracker(net, dest).apply {
            onFix(fix("A-E1", 1.2, T0))
            onFix(fix("A-E1", 1.5, T0 + 30_000))
        }

    @Test
    fun confirmsAfterTwoForwardFixes() {
        val t = FinalLegTracker(net, "S5")
        t.onFix(fix("A-E1", 1.2, T0))
        assertFalse(t.finalLegSeen)
        t.onFix(fix("A-E1", 1.5, T0 + 30_000))
        assertTrue(t.finalLegSeen)
    }

    @Test
    fun ignoresLowAccuracyFixes() {
        val t = FinalLegTracker(net, "S5")
        t.onFix(fix("A-E1", 1.2, T0, acc = 400f))
        t.onFix(fix("A-E1", 1.5, T0 + 30_000, acc = 400f))
        assertFalse(t.finalLegSeen)
        assertEquals(EstimateSource.NONE, t.estimate(T0 + 30_000).source)
    }

    @Test
    fun doesNotConfirmWhenMovingAway() {
        val t = FinalLegTracker(net, "S5")
        t.onFix(fix("A-E1", 1.5, T0))
        t.onFix(fix("A-E1", 1.2, T0 + 30_000))
        t.onFix(fix("A-E1", 0.9, T0 + 60_000))
        assertFalse(t.finalLegSeen)
    }

    @Test
    fun gpsEstimateIgnoresDelay() {
        val t = confirmedToward("S5")
        val e = t.estimate(T0 + 30_000)
        assertEquals(300, e.secondsToArrival)
        assertEquals(EstimateSource.GPS, e.source)
        assertEquals(300, t.estimate(T0 + 30_000, delaySeconds = 120).secondsToArrival)
    }

    @Test
    fun deadReckoningCountsDown() {
        val t = confirmedToward("S5")
        val e = t.estimate(T0 + 30_000 + 200_000)
        assertEquals(100, e.secondsToArrival)
        assertEquals(EstimateSource.DEAD_RECKONING, e.source)
    }

    @Test
    fun deadReckoningAddsDelay() {
        val t = confirmedToward("S5")
        assertEquals(160, t.estimate(T0 + 30_000 + 200_000, delaySeconds = 60).secondsToArrival)
    }

    @Test
    fun trainHeldInTunnelStillReachesZero() {
        val t = confirmedToward("S5")
        assertEquals(0, t.estimate(T0 + 30_000 + 400_000).secondsToArrival)
    }

    @Test
    fun confirmsOnEitherLineServingDestination() {
        val t = FinalLegTracker(net, "S3")
        t.onFix(fix("D-N1", 0.3, T0))
        t.onFix(fix("D-N1", 0.6, T0 + 30_000))
        assertTrue(t.finalLegSeen)
        assertEquals(60, t.estimate(T0 + 30_000).secondsToArrival)
    }

    @Test
    fun detectsPassedDestination() {
        val t = confirmedToward("S3")
        assertFalse(t.lastProgressPastDestination())
        t.onFix(fix("A-E1", 2.5, T0 + 200_000))
        assertTrue(t.lastProgressPastDestination())
    }

    @Test
    fun stopsLeftCounts() {
        assertEquals(2, confirmedToward("S5").estimate(T0 + 30_000).stopsLeft)
    }

    @Test
    fun delayKnownBeforeLastFixIsNotCountedTwice() {
        val t = FinalLegTracker(net, "S5")
        t.setDelay(120)
        t.onFix(fix("A-E1", 1.2, T0))
        t.onFix(fix("A-E1", 1.5, T0 + 30_000))
        // 300 s left at the last fix already includes the 120 s of lateness.
        assertEquals(100, t.estimate(T0 + 30_000 + 200_000, delaySeconds = 120).secondsToArrival)
        // Only lateness added after the last fix extends the estimate.
        assertEquals(160, t.estimate(T0 + 30_000 + 200_000, delaySeconds = 180).secondsToArrival)
    }

    @Test
    fun jitterOnPlatformDoesNotConfirm() {
        val t = FinalLegTracker(net, "S5")
        t.onFix(fix("A-E1", 1.20, T0, acc = 200f))
        t.onFix(fix("A-E1", 1.27, T0 + 30_000, acc = 200f)) // ~70 m, well inside the accuracy circles
        assertFalse(t.finalLegSeen)
    }

    @Test
    fun switchesBranchWhenFixesLeaveConfirmedOne() {
        val t = FinalLegTracker(net, "S3")
        t.onFix(fix("D-N1", 0.3, T0))
        t.onFix(fix("D-N1", 0.6, T0 + 30_000))
        assertTrue(t.finalLegSeen)
        // The real final leg is on line A: fixes are now far from D.
        t.onFix(fix("A-E1", 0.2, T0 + 60_000))
        t.onFix(fix("A-E1", 0.5, T0 + 90_000))
        t.onFix(fix("A-E1", 0.8, T0 + 120_000))
        t.onFix(fix("A-E1", 1.2, T0 + 150_000))
        assertEquals(96, t.estimate(T0 + 150_000).secondsToArrival)
    }

    @Test
    fun destinationNameExposed() {
        assertEquals("Châtelet-Les Halles", FinalLegTracker(net, "S3").destinationName)
    }
}
