package lune.core.transit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import lune.core.geo.LatLon
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Where a journey starts or ends: a coordinate or a Navitia object id (stop area, address…). */
sealed interface Endpoint {
    data class Coord(val pos: LatLon) : Endpoint
    data class Id(val id: String) : Endpoint

    fun param(): String = when (this) {
        is Coord -> coordParam(pos)
        is Id -> id
    }
}

fun coordParam(p: LatLon): String = String.format(Locale.US, "%.6f;%.6f", p.lon, p.lat)

/**
 * Live public transport data for all of Île-de-France (bus, métro, tram, RER, Transilien) through the
 * Navitia API that Île-de-France Mobilités serves on PRIM. Uses the same free key as live RER delays.
 * Never throws: every call returns an [ApiResult].
 */
class NavitiaClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: HttpUrl = "https://prim.iledefrance-mobilites.fr/marketplace/v2/navitia/".toHttpUrl(),
) {
    suspend fun searchPlaces(key: String?, query: String, stopsOnly: Boolean): ApiResult<List<PlaceHit>> =
        get(key, "places", buildList {
            add("q" to query)
            add("count" to "15")
            if (stopsOnly) add("type[]" to "stop_area") else {
                add("type[]" to "stop_area"); add("type[]" to "address"); add("type[]" to "poi"); add("type[]" to "administrative_region")
            }
        }, NavitiaParser::places)

    suspend fun nearbyStops(key: String?, pos: LatLon, radiusM: Int = 600): ApiResult<List<StopRef>> =
        get(key, "coord/${coordParam(pos)}/places_nearby", listOf(
            "type[]" to "stop_area", "distance" to radiusM.toString(), "count" to "25", "depth" to "1",
        ), NavitiaParser::nearbyStops)

    /** Departures from a stop. With [from] in the past, vehicles that have just left are included too. */
    suspend fun departures(key: String?, stopAreaId: String, count: Int = 40, from: LocalDateTime? = null): ApiResult<DeparturesBoard> =
        get(key, "stop_areas/$stopAreaId/departures", buildList {
            add("count" to count.toString()); add("data_freshness" to "realtime"); add("depth" to "1")
            if (from != null) add("from_datetime" to NavitiaParser.formatDateTime(from))
        }, NavitiaParser::departures)

    /** The street-level shape of a route, for drawing the line on a map. */
    suspend fun routeShape(key: String?, routeId: String): ApiResult<List<List<LatLon>>> =
        get(key, "routes/$routeId", listOf("disable_geojson" to "false", "depth" to "0"), NavitiaParser::routeShape)

    suspend fun vehicleJourney(key: String?, id: String): ApiResult<VehicleJourney> =
        get(key, "vehicle_journeys/$id", listOf("depth" to "2")) { body ->
            NavitiaParser.vehicleJourney(body) ?: throw IOException("This vehicle's route isn't available.")
        }

    suspend fun journeys(
        key: String?,
        from: Endpoint,
        to: Endpoint,
        at: LocalDateTime?,
        arriveBy: Boolean,
    ): ApiResult<List<Journey>> = get(key, "journeys", buildList {
        add("from" to from.param())
        add("to" to to.param())
        if (at != null) {
            add("datetime" to NavitiaParser.formatDateTime(at))
            add("datetime_represents" to if (arriveBy) "arrival" else "departure")
        }
        add("data_freshness" to "realtime")
        add("min_nb_journeys" to "4")
        add("depth" to "1")
    }, NavitiaParser::journeys)

    /** Lines whose number or name matches [query], e.g. "91", "B" or "T3a". */
    suspend fun searchLines(key: String?, query: String): ApiResult<List<LineStyle>> =
        get(key, "pt_objects", listOf("q" to query, "type[]" to "line", "count" to "25", "depth" to "1"), NavitiaParser::lines)

    suspend fun lineReports(key: String?): ApiResult<List<LineReport>> =
        get(key, "line_reports", listOf("count" to "200", "depth" to "1"), NavitiaParser::lineReports)

    private suspend fun <T> get(
        key: String?,
        path: String,
        params: List<Pair<String, String>>,
        parse: (String) -> T,
    ): ApiResult<T> {
        if (key.isNullOrBlank()) return ApiResult.NoKey
        return withContext(Dispatchers.IO) {
            try {
                val url = baseUrl.newBuilder().apply {
                    path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
                    params.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
                val req = Request.Builder().url(url).header("apikey", key).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    when {
                        resp.code == 401 || resp.code == 403 -> ApiResult.Unauthorized
                        resp.code == 404 && body.contains("no_solution") -> ApiResult.Failed("No route found for these places.")
                        resp.code == 404 -> ApiResult.Failed("Not found. It may have just left or been cancelled.")
                        resp.code == 429 -> ApiResult.Failed("Too many requests right now. Try again in a minute.")
                        !resp.isSuccessful -> ApiResult.Failed("Live data is unavailable (error ${resp.code}).")
                        else -> ApiResult.Ok(parse(body))
                    }
                }
            } catch (e: IOException) {
                ApiResult.Failed(e.message?.takeIf { "route" in it } ?: "No connection. Check your mobile data.")
            } catch (e: Exception) {
                ApiResult.Failed("Couldn't read the live data.")
            }
        }
    }
}
