package lune.app

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import lune.app.backup.BackupManager
import lune.app.data.NetworkRepository
import lune.app.trip.AndroidAlarmScheduler
import lune.app.trip.Notifications
import lune.app.trip.TripService
import lune.app.update.Updater
import lune.core.place.Place
import lune.core.place.PlaceJson
import lune.core.store.PlacesStore
import lune.core.trip.TripController
import java.io.File

/** What the trip screen shows besides the engine status. */
data class TripInfo(
    val placeName: String,
    val isPin: Boolean,
    val wakeMinutes: Int?,
    val wakeDistanceM: Int?,
    val lowBatteryPercent: Int?,
)

/** Application object; doubles as a tiny service locator (no DI framework). */
class LuneApp : Application() {
    lateinit var places: PlacesStore
        private set
    lateinit var network: NetworkRepository
        private set
    lateinit var trip: TripController
        private set
    lateinit var backup: BackupManager
        private set
    lateinit var updater: Updater
        private set

    val tripInfo = MutableStateFlow<TripInfo?>(null)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Notifications.createChannels(this)
        places = PlacesStore(File(filesDir, "places.json"))
        network = NetworkRepository(this)
        trip = TripController(
            scheduler = AndroidAlarmScheduler(this),
            startService = { place -> startTripService(place) },
            stopService = {
                startService(Intent(this, TripService::class.java).setAction(TripService.ACTION_STOP))
            },
            rememberPlace = { place -> appScope.launch { places.upsert(place) } },
            clock = System::currentTimeMillis,
        )
        backup = BackupManager(places)
        startAutoBackup()
        updater = Updater(this, places, appScope)
        updater.cleanUp()
        updater.check(quiet = true)
    }

    /** Pushes a backup 5 s after places or settings change, when signed in and no trip is running. */
    @OptIn(FlowPreview::class)
    private fun startAutoBackup() {
        val sync = backup.sync ?: return
        appScope.launch {
            combine(places.places, places.settings) { p, s -> p to s }
                .drop(1)
                .debounce(5_000)
                .collect { (_, settings) ->
                    if (settings.backupEnabled && trip.state.value == null) sync.pushNow()
                }
        }
    }

    private fun startTripService(place: Place) {
        val intent = Intent(this, TripService::class.java)
            .setAction(TripService.ACTION_START)
            .putExtra(TripService.EXTRA_PLACE, PlaceJson.encodeToString(Place.serializer(), place))
        ContextCompat.startForegroundService(this, intent)
    }

    companion object {
        lateinit var instance: LuneApp
            private set
    }
}
