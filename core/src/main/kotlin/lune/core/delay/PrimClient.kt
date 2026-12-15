package lune.core.delay

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Live arrivals from Île-de-France Mobilités' PRIM API (needs the user's own free API key). */
class PrimClient(
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
    private val baseUrl: HttpUrl = "https://prim.iledefrance-mobilites.fr/marketplace/".toHttpUrl(),
    private val clock: () -> Instant = Instant::now,
) {
    /** Minimum current delay in seconds for [lineRef] trains arriving at the station, or null on any problem. */
    suspend fun stopDelay(apiKey: String, stationId: String, lineRef: String): Int? = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.newBuilder()
                .addPathSegment("stop-monitoring")
                .addQueryParameter("MonitoringRef", monitoringRef(stationId))
                .build()
            val request = Request.Builder().url(url).header("apikey", apiKey).header("Accept", "application/json").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                DelayParser.delaySeconds(response.body?.string() ?: return@withContext null, lineRef, clock())
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** PRIM stop-area reference from a GTFS station id: the trailing number, e.g. "IDFM:71264" -> "STIF:StopArea:SP:71264:". */
        fun monitoringRef(stationId: String): String =
            "STIF:StopArea:SP:${stationId.substringAfterLast(':')}:"
    }
}
