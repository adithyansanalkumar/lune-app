package lune.core.transit

import lune.core.geo.LatLon
import java.time.Duration
import java.time.LocalDateTime

enum class VehicleState { NOT_STARTED, AT_STOP, MOVING, FINISHED }

/**
 * Where a vehicle is estimated to be. [lastIndex]/[nextIndex] index into the journey's stop times;
 * they're equal when the vehicle is at a stop (or hasn't started / has finished).
 */
data class VehiclePosition(
    val pos: LatLon?,
    val state: VehicleState,
    val lastIndex: Int,
    val nextIndex: Int,
    val fraction: Double,
    val secondsToNext: Int,
)

/**
 * Live vehicle positions estimated from real-time arrival times: Île-de-France Mobilités publishes
 * predicted times, not GPS positions, so Lune places the vehicle between the stops it's travelling
 * between, in proportion to the time elapsed. With a delay, the whole timetable shifts by it.
 */
object VehicleEstimator {

    /**
     * Midnight of the journey's service day, worked out from a known departure at [stopPointId]
     * (so journeys running past midnight line up). Falls back to the departure's own date.
     */
    fun serviceStart(journey: VehicleJourney, stopPointId: String?, baseDeparture: LocalDateTime): LocalDateTime {
        val secondsOfDay = baseDeparture.toLocalTime().toSecondOfDay()
        val call = journey.stopTimes.firstOrNull { it.stopPointId == stopPointId }
            ?: journey.stopTimes.minByOrNull { minOf(kotlin.math.abs(it.departureS % 86_400 - secondsOfDay), kotlin.math.abs(it.arrivalS % 86_400 - secondsOfDay)) }
            ?: return baseDeparture.toLocalDate().atStartOfDay()
        val diff = (call.departureS - secondsOfDay).toLong()
        // The call's time of day should equal the departure's: whole days of difference are the service-day offset.
        val days = Math.floorDiv(diff + 43_200, 86_400L)
        return baseDeparture.toLocalDate().atStartOfDay().minusDays(days)
    }

    fun estimate(journey: VehicleJourney, serviceStart: LocalDateTime, delaySeconds: Int, now: LocalDateTime): VehiclePosition {
        val st = journey.stopTimes
        if (st.isEmpty()) return VehiclePosition(null, VehicleState.NOT_STARTED, 0, 0, 0.0, 0)
        val t = Duration.between(serviceStart, now).seconds.toInt() - delaySeconds

        if (t < st.first().departureS) {
            return VehiclePosition(st.first().pos, VehicleState.NOT_STARTED, 0, 0, 0.0, st.first().departureS - t)
        }
        val last = st.lastIndex
        if (t >= st[last].arrivalS) return VehiclePosition(st[last].pos, VehicleState.FINISHED, last, last, 0.0, 0)

        for (i in st.indices) {
            val s = st[i]
            if (t in s.arrivalS..s.departureS) {
                return VehiclePosition(s.pos, VehicleState.AT_STOP, i, i, 0.0, s.departureS - t)
            }
            if (i < last) {
                val n = st[i + 1]
                if (t > s.departureS && t < n.arrivalS) {
                    val span = (n.arrivalS - s.departureS).coerceAtLeast(1)
                    val f = (t - s.departureS).toDouble() / span
                    return VehiclePosition(interpolate(s.pos, n.pos, f), VehicleState.MOVING, i, i + 1, f, n.arrivalS - t)
                }
            }
        }
        return VehiclePosition(st[last].pos, VehicleState.FINISHED, last, last, 0.0, 0)
    }

    /** Predicted arrival at each stop, with the delay applied. */
    fun arrivals(journey: VehicleJourney, serviceStart: LocalDateTime, delaySeconds: Int): List<LocalDateTime> =
        journey.stopTimes.map { serviceStart.plusSeconds((it.arrivalS + delaySeconds).toLong()) }

    private fun interpolate(a: LatLon?, b: LatLon?, f: Double): LatLon? = when {
        a == null -> b
        b == null -> a
        else -> LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
    }
}
