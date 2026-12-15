package lune.app.delay

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.core.delay.DelayParser
import lune.core.delay.PrimClient
import lune.core.trip.TripEngine

/** Polls PRIM for live delays every 60 s, only on the final leg, with a key, while online. */
class DelayPoller(
    private val context: Context,
    private val app: LuneApp,
    private val stationId: String,
    private val engine: TripEngine,
    private val client: PrimClient = PrimClient(),
) {
    @Volatile var finalLeg = false
    private var job: Job? = null

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun start(scope: CoroutineScope) {
        job = scope.launch {
            val network = app.network.network()
            val lineRefs = network.linesServing(stationId).mapNotNull { DelayParser.lineRefFor(it) }
            while (isActive) {
                val key = app.places.settings.value.primApiKey
                if (finalLeg && !key.isNullOrBlank() && online() && lineRefs.isNotEmpty()) {
                    // Several lines may serve the stop: keep the smallest delay (leans toward waking early).
                    val delays = lineRefs.mapNotNull { client.stopDelay(key, stationId, it) }
                    engine.onDelay(delays.minOrNull() ?: 0)
                }
                delay(POLL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        const val POLL_MS = 60_000L
    }
}
