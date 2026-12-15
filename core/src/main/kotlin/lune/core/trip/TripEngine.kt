package lune.core.trip

import lune.core.geo.distanceMeters
import lune.core.network.RerNetwork
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class Phase { WAITING_FOR_FINAL_LEG, FINAL_LEG, ALARM, PASSED, WATCHING_AFTER_DISMISS, ENDED }

data class TripStatus(
    val phase: Phase,
    val minutesLeft: Int?,
    val stopsLeft: Int?,
    val positionEstimated: Boolean,
    val showUndergroundWarning: Boolean,
    val passedMessage: String?,
    /** Pins only: straight-line distance to the pin, rounded to 100 m. */
    val distanceLeftM: Int? = null,
)

/**
 * The whole trip decision: when to wake, when the stop was missed, and when to end.
 * Time is passed in by the caller; the engine starts its clock on the first [tick].
 */
class TripEngine(private val place: Place, private val network: RerNetwork) {

    private val tracker: FinalLegTracker? =
        (place as? StationPlace)?.let { FinalLegTracker(network, it.stationId) }
    private val destPos = when (place) {
        is StationPlace -> network.stations[place.stationId]?.pos
        is PinPlace -> place.pos
    }

    private var phase = Phase.WAITING_FOR_FINAL_LEG
    private var startMs: Long? = null
    private var lastAcceptedFixMs: Long? = null
    private var delaySeconds = 0
    private var nearDestination = false
    private var dismissedAtMs = 0L

    // Pins
    private var lastDistanceM: Double? = null
    private var minDistanceM = Double.MAX_VALUE
    private var pinInside = false
    private var pinPassed = false

    /** False when a saved station is no longer in the bundled network (e.g. after a data refresh). */
    val destinationKnown: Boolean = place !is StationPlace || network.stations.containsKey(place.stationId)

    val needsBackupPrompt: Boolean =
        place is StationPlace && place.backupMinutes == null &&
            (!destinationKnown || network.tunnelOnlyApproach(place.stationId))

    fun onFix(fix: Fix) {
        if (phase == Phase.ENDED) return
        when (place) {
            is StationPlace -> {
                tracker!!.onFix(fix)
                if (fix.accuracyM <= FinalLegTracker.MAX_ACCURACY_M) lastAcceptedFixMs = fix.timeMs
                // Any fix inside the wake zone wakes, whatever its accuracy: early is fine, late is not.
                val d = destPos?.let { distanceMeters(fix.pos, it) }
                if (d != null && d <= STATION_WAKE_ZONE_M) nearDestination = true
            }
            is PinPlace -> {
                val d = distanceMeters(fix.pos, place.pos)
                if (d <= place.wakeDistanceM) pinInside = true // waking early on a rough fix is fine
                // "Passed" ends the trip once dismissed, so only trust accurate fixes for it.
                if (fix.accuracyM <= FinalLegTracker.MAX_ACCURACY_M) {
                    lastAcceptedFixMs = fix.timeMs
                    lastDistanceM = d
                    if (d < minDistanceM) minDistanceM = d
                    if (pinInside && minDistanceM <= place.wakeDistanceM && d > minDistanceM + PIN_PASSED_MARGIN_M) pinPassed = true
                }
            }
        }
    }

    fun onDelay(seconds: Int) {
        delaySeconds = seconds.coerceAtLeast(0)
        tracker?.setDelay(delaySeconds)
    }

    fun onDismissed(nowMs: Long) {
        phase = when (phase) {
            Phase.ALARM -> {
                dismissedAtMs = nowMs
                Phase.WATCHING_AFTER_DISMISS
            }
            Phase.PASSED -> Phase.ENDED
            else -> phase
        }
    }

    fun onCancelled() {
        phase = Phase.ENDED
    }

    private fun passed(): Boolean = when (place) {
        is StationPlace -> tracker!!.lastProgressPastDestination()
        is PinPlace -> pinPassed
    }

    private fun wakeNow(estimate: Estimate): Boolean = when (place) {
        is StationPlace -> nearDestination ||
            (estimate.secondsToArrival != null && estimate.secondsToArrival <= place.wakeMinutes * 60)
        is PinPlace -> pinInside
    }

    fun tick(nowMs: Long): TripStatus {
        val start = startMs ?: nowMs.also { startMs = it }
        val estimate = tracker?.estimate(nowMs, delaySeconds) ?: Estimate(null, null, EstimateSource.NONE)

        phase = when (phase) {
            Phase.ENDED -> Phase.ENDED
            Phase.PASSED -> Phase.PASSED
            Phase.WATCHING_AFTER_DISMISS -> when {
                passed() -> Phase.PASSED
                nowMs - dismissedAtMs >= WATCH_AFTER_DISMISS_MS -> Phase.ENDED
                else -> Phase.WATCHING_AFTER_DISMISS
            }
            Phase.ALARM -> if (passed()) Phase.PASSED else Phase.ALARM
            Phase.WAITING_FOR_FINAL_LEG, Phase.FINAL_LEG -> when {
                passed() -> Phase.PASSED
                wakeNow(estimate) -> Phase.ALARM
                tracker?.finalLegSeen == true || (place is PinPlace && lastDistanceM != null) -> Phase.FINAL_LEG
                else -> Phase.WAITING_FOR_FINAL_LEG
            }
        }

        val sinceFix = lastAcceptedFixMs?.let { nowMs - it }
        val showWarning = place is StationPlace && (
            (phase == Phase.WAITING_FOR_FINAL_LEG && nowMs - start > NO_FIX_WARNING_MS &&
                (sinceFix == null || sinceFix > NO_FIX_WARNING_MS)) ||
                (phase == Phase.FINAL_LEG && estimate.source == EstimateSource.DEAD_RECKONING &&
                    sinceFix != null && sinceFix > LONG_DEAD_RECKONING_MS)
            )

        val message = if (phase != Phase.PASSED) null else when (place) {
            is StationPlace -> "You passed ${tracker!!.destinationName}. Get off at the next stop."
            is PinPlace -> "You've passed your stop."
        }

        return TripStatus(
            phase = phase,
            minutesLeft = estimate.secondsToArrival?.let { ceil(it / 60.0).toInt() },
            stopsLeft = estimate.stopsLeft,
            positionEstimated = estimate.source == EstimateSource.DEAD_RECKONING,
            showUndergroundWarning = showWarning,
            passedMessage = message,
            distanceLeftM = lastDistanceM?.let { (it / 100).roundToInt() * 100 },
        )
    }

    companion object {
        const val STATION_WAKE_ZONE_M = 600.0
        const val PIN_PASSED_MARGIN_M = 400.0
        const val WATCH_AFTER_DISMISS_MS = 5 * 60_000L
        const val NO_FIX_WARNING_MS = 5 * 60_000L
        const val LONG_DEAD_RECKONING_MS = 10 * 60_000L
    }
}
