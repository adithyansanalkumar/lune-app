package lune.app.transit

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lune.app.LuneApp
import lune.core.geo.LatLon
import lune.core.transit.ApiResult
import lune.core.transit.Departure
import lune.core.transit.NearbyLine
import lune.core.transit.NearbyLines
import lune.core.transit.StopDepartures
import lune.core.transit.VehicleEstimator
import lune.core.transit.VehicleJourney
import lune.core.transit.VehiclePosition
import java.time.LocalDateTime

/** A line opened from the live map or a stop: the chosen direction, plus the line's other directions to switch to. */
data class LineView(val options: List<NearbyLine>, val index: Int = 0) {
    val current: NearbyLine get() = options[index.coerceIn(0, options.lastIndex)]
}

/**
 * Live lines around a place, and the routes and estimated positions of the vehicles on them.
 * Routes and shapes barely change during a day, so they are fetched once and kept in memory.
 */
class LiveLines(private val app: LuneApp) {
    private val journeys = object : LinkedHashMap<String, VehicleJourney>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VehicleJourney>?) = size > 120
    }
    private val shapes = HashMap<String, List<List<LatLon>>>()
    private val lock = Mutex()

    private val key get() = app.places.settings.value.primApiKey

    /** Departures of the closest stops around [pos], as one entry per line and direction. */
    suspend fun nearby(pos: LatLon, radiusM: Int = 500, stops: Int = 5): ApiResult<List<NearbyLine>> {
        val near = app.navitia.nearbyStops(key, pos, radiusM)
        if (near !is ApiResult.Ok) {
            @Suppress("UNCHECKED_CAST")
            return near as ApiResult<List<NearbyLine>>
        }
        val closest = near.value.sortedBy { it.distanceM ?: Int.MAX_VALUE }.take(stops)
        val boards = coroutineScope {
            closest.map { stop -> async { stop to app.navitia.departures(key, stop.id, count = 30) } }.awaitAll()
        }
        val ok = boards.mapNotNull { (stop, r) -> (r as? ApiResult.Ok)?.let { StopDepartures(stop, it.value.departures) } }
        if (ok.isEmpty() && boards.isNotEmpty()) {
            @Suppress("UNCHECKED_CAST")
            return boards.first().second as ApiResult<List<NearbyLine>>
        }
        return ApiResult.Ok(NearbyLines.group(ok, parisNow()))
    }

    /** A vehicle's calls, fetched once. */
    suspend fun journey(id: String): VehicleJourney? {
        lock.withLock { journeys[id] }?.let { return it }
        val j = app.navitia.vehicleJourney(key, id).valueOrNull() ?: return null
        lock.withLock { journeys[id] = j }
        return j
    }

    /** Journeys of several vehicles, fetched in parallel. */
    suspend fun journeys(ids: Collection<String>): Map<String, VehicleJourney> = coroutineScope {
        ids.distinct().map { id -> async { id to journey(id) } }.awaitAll()
            .mapNotNull { (id, j) -> j?.let { id to it } }.toMap()
    }

    /** The street-level shape of a route, fetched once; empty when the API has none. */
    suspend fun shape(routeId: String): List<List<LatLon>> {
        lock.withLock { shapes[routeId] }?.let { return it }
        val r = app.navitia.routeShape(key, routeId)
        val s = r.valueOrNull() ?: return emptyList()
        lock.withLock { shapes[routeId] = s }
        return s
    }
}

/** Where the vehicle making [dep] is now, estimated from its timetable and live delay. */
fun estimate(journey: VehicleJourney, dep: Departure, now: LocalDateTime): VehiclePosition {
    val start = VehicleEstimator.serviceStart(journey, dep.stopPointId, dep.baseTime ?: dep.time)
    return VehicleEstimator.estimate(journey, start, dep.delaySeconds, now)
}

/** Predicted time at each of the journey's stops, for the vehicle making [dep]. */
fun arrivalsFor(journey: VehicleJourney, dep: Departure): List<LocalDateTime> {
    val start = VehicleEstimator.serviceStart(journey, dep.stopPointId, dep.baseTime ?: dep.time)
    return VehicleEstimator.arrivals(journey, start, dep.delaySeconds)
}

/** Index of [dep]'s stop within [journey]. */
fun boardingIndex(journey: VehicleJourney, dep: Departure, stopName: String): Int {
    val byId = journey.stopTimes.indexOfFirst { it.stopPointId == dep.stopPointId }
    if (byId >= 0) return byId
    val byName = journey.stopTimes.indexOfFirst { it.name.equals(stopName, ignoreCase = true) }
    return byName.coerceAtLeast(0)
}
