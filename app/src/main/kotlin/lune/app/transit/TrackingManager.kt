package lune.app.transit

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lune.app.LuneApp
import lune.core.transit.ApiResult
import lune.core.transit.Departure
import lune.core.transit.LineStyle
import lune.core.transit.VehicleEstimator
import lune.core.transit.VehicleJourney
import lune.core.transit.VehiclePosition
import lune.core.transit.problem
import java.time.LocalDateTime
import java.time.ZoneId

val PARIS: ZoneId = ZoneId.of("Europe/Paris")

fun parisNow(): LocalDateTime = LocalDateTime.now(PARIS)

/** A departure the user chose to follow live. */
data class TrackRequest(
    val vehicleJourneyId: String,
    val stopAreaId: String,
    val stopPointId: String?,
    val stopName: String,
    val line: LineStyle,
    val direction: String,
    val baseDeparture: LocalDateTime,
    val delaySeconds: Int,
    val realtime: Boolean,
)

fun Departure.toTrackRequest(stopAreaId: String, stopName: String): TrackRequest? = vehicleJourneyId?.let {
    TrackRequest(it, stopAreaId, stopPointId, stopName, line, direction, baseTime ?: time, delaySeconds, realtime)
}

data class TrackState(
    val request: TrackRequest,
    val journey: VehicleJourney? = null,
    val serviceStart: LocalDateTime? = null,
    val delaySeconds: Int = request.delaySeconds,
    val realtime: Boolean = request.realtime,
    val position: VehiclePosition? = null,
    val arrivals: List<LocalDateTime> = emptyList(),
    val error: String? = null,
    val updatedAt: LocalDateTime? = null,
)

/**
 * The vehicle being followed. Screens that show it drive [tick] (cheap, local) and [refresh]
 * (network) only while they're visible, so nothing runs in the background.
 */
class TrackingManager(private val app: LuneApp) {
    private val _state = MutableStateFlow<TrackState?>(null)
    val state: StateFlow<TrackState?> = _state.asStateFlow()

    fun start(request: TrackRequest) {
        if (_state.value?.request?.vehicleJourneyId == request.vehicleJourneyId) return
        _state.value = TrackState(request)
    }

    fun stop() {
        _state.value = null
    }

    private val key get() = app.places.settings.value.primApiKey

    /** Loads the route once, then refreshes the live delay from the stop's departures board. */
    suspend fun refresh() {
        val s = _state.value ?: return
        var next = s
        if (s.journey == null) {
            when (val r = app.navitia.vehicleJourney(key, s.request.vehicleJourneyId)) {
                is ApiResult.Ok -> next = next.copy(
                    journey = r.value,
                    serviceStart = VehicleEstimator.serviceStart(r.value, s.request.stopPointId, s.request.baseDeparture),
                    error = null,
                )
                else -> next = next.copy(error = r.problem())
            }
        } else {
            val board = app.navitia.departures(key, s.request.stopAreaId).valueOrNull()
            val match = board?.departures?.firstOrNull { it.vehicleJourneyId == s.request.vehicleJourneyId }
            if (match != null) next = next.copy(delaySeconds = match.delaySeconds, realtime = match.realtime, updatedAt = parisNow())
        }
        if (_state.value?.request == s.request) {
            _state.value = next
            tick()
        }
    }

    fun tick() {
        val s = _state.value ?: return
        val j = s.journey ?: return
        val start = s.serviceStart ?: return
        _state.value = s.copy(
            position = VehicleEstimator.estimate(j, start, s.delaySeconds, parisNow()),
            arrivals = VehicleEstimator.arrivals(j, start, s.delaySeconds),
        )
    }
}
