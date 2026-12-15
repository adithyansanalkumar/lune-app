package lune.core.transit

import lune.core.geo.LatLon
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class VehicleEstimatorTest {
    private fun st(id: String, arr: Int, dep: Int, lat: Double) = StopTime(id, id, LatLon(lat, 2.0), arr, dep)

    // A at 08:00 (departs 08:00), B arrives 08:10 departs 08:11, C arrives 08:21.
    private val vj = VehicleJourney(
        "vj", "C", listOf(st("a", 28_800, 28_800, 48.0), st("b", 29_400, 29_460, 48.1), st("c", 30_060, 30_060, 48.2)),
    )
    private val day = LocalDateTime.of(2026, 12, 15, 0, 0)

    @Test
    fun beforeStartAtStopMovingAndFinished() {
        val before = VehicleEstimator.estimate(vj, day, 0, day.plusSeconds(28_700))
        assertEquals(VehicleState.NOT_STARTED, before.state)
        assertEquals(100, before.secondsToNext)

        val moving = VehicleEstimator.estimate(vj, day, 0, day.plusSeconds(28_800 + 300))
        assertEquals(VehicleState.MOVING, moving.state)
        assertEquals(0, moving.lastIndex)
        assertEquals(1, moving.nextIndex)
        assertEquals(0.5, moving.fraction, 1e-9)
        assertEquals(48.05, moving.pos!!.lat, 1e-9)
        assertEquals(300, moving.secondsToNext)

        val atB = VehicleEstimator.estimate(vj, day, 0, day.plusSeconds(29_430))
        assertEquals(VehicleState.AT_STOP, atB.state)
        assertEquals(1, atB.lastIndex)

        assertEquals(VehicleState.FINISHED, VehicleEstimator.estimate(vj, day, 0, day.plusSeconds(31_000)).state)
    }

    @Test
    fun delayShiftsTheWholeTimetable() {
        // 5 min late: at 08:05 it is still at A.
        val p = VehicleEstimator.estimate(vj, day, 300, day.plusSeconds(28_800 + 300))
        assertEquals(VehicleState.AT_STOP, p.state)
        assertEquals(0, p.lastIndex)
        assertEquals(day.plusSeconds(29_400 + 300), VehicleEstimator.arrivals(vj, day, 300)[1])
    }

    @Test
    fun serviceStartHandlesJourneysPastMidnight() {
        // Stop c is called at 24:10 on the service day of the 14th, i.e. 00:10 on the 15th.
        val late = VehicleJourney("vj", null, listOf(st("a", 84_600, 84_600, 48.0), st("c", 87_000, 87_000, 48.2)))
        val start = VehicleEstimator.serviceStart(late, "c", LocalDateTime.of(2026, 12, 15, 0, 10))
        assertEquals(LocalDateTime.of(2026, 12, 14, 0, 0), start)
        assertEquals(VehicleState.MOVING, VehicleEstimator.estimate(late, start, 0, LocalDateTime.of(2026, 12, 15, 0, 0)).state)

        val normal = VehicleEstimator.serviceStart(vj, "b", LocalDateTime.of(2026, 12, 15, 8, 11))
        assertEquals(day, normal)
        // Unknown stop: matched by closest time of day.
        assertEquals(day, VehicleEstimator.serviceStart(vj, "zz", LocalDateTime.of(2026, 12, 15, 8, 11)))
    }
}
