package lune.app.transit

import lune.app.LuneApp
import lune.core.transit.ApiResult
import lune.core.transit.LineReport

/** Line disruption reports, cached a few minutes so the home screen and traffic tab share one fetch. */
class TrafficCache(private val app: LuneApp) {
    private var cached: ApiResult<List<LineReport>>? = null
    private var at = 0L

    suspend fun get(force: Boolean = false): ApiResult<List<LineReport>> {
        val c = cached
        if (!force && c is ApiResult.Ok && System.currentTimeMillis() - at < MAX_AGE_MS) return c
        val r = app.navitia.lineReports(app.places.settings.value.primApiKey)
        if (r is ApiResult.Ok || c !is ApiResult.Ok) {
            cached = r
            at = System.currentTimeMillis()
        }
        return cached ?: r
    }

    companion object {
        const val MAX_AGE_MS = 5 * 60_000L
    }
}
