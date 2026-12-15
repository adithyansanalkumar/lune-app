package lune.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import lune.core.network.RerNetwork

/** Loads the bundled RER network once and keeps it in memory. */
class NetworkRepository(private val context: Context) {
    private val mutex = Mutex()
    @Volatile private var cached: RerNetwork? = null

    suspend fun network(): RerNetwork = cached ?: mutex.withLock {
        cached ?: withContext(Dispatchers.IO) {
            RerNetwork.fromJson(context.assets.open("rer_network.json").bufferedReader().use { it.readText() })
        }.also { cached = it }
    }
}
