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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import lune.app.backup.BackupManager
import lune.app.data.CurrentLocation
import lune.app.data.NetworkRepository
import lune.app.transit.TrackingManager
import lune.app.transit.WakePlaces
import lune.app.trip.AndroidAlarmScheduler
import lune.app.trip.Notifications
import lune.app.trip.TripService
import lune.app.update.Updater
import lune.core.place.Place
import lune.core.place.PlaceJson
import lune.core.history.TripHistoryStore
import lune.core.history.TripOutcome
import lune.core.history.TripRecord
import lune.core.store.PlacesStore
import lune.core.transit.Journey
import lune.core.transit.NavitiaClient
import lune.core.transit.TransitStore
import lune.core.trip.Phase
import lune.core.trip.TripController
import java.io.File
import java.util.UUID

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
    lateinit var transit: TransitStore
        private set
    lateinit var history: TripHistoryStore
        private set
    lateinit var location: CurrentLocation
        private set
    lateinit var tracking: TrackingManager
        private set
    val navitia = NavitiaClient()
    val traffic by lazy { lune.app.transit.TrafficCache(this) }

    /** A one-off wake-up place built from live data, waiting on the start-trip screen. */
    val pendingPlace = MutableStateFlow<Place?>(null)
    /** The journey opened from the planner's results. */
    val selectedJourney = MutableStateFlow<Journey?>(null)
    /** The line opened from the live map or a stop. */
    val lineView = MutableStateFlow<lune.app.transit.LineView?>(null)
    val liveLines by lazy { lune.app.transit.LiveLines(this) }
    /** A screen to open, asked for by a notification tap (e.g. "traffic"). */
    val pendingOpen = MutableStateFlow<String?>(null)
    @Volatile private var cancelRequested = false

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
            // One-off places from live data aren't saved to the user's list.
            rememberPlace = { place -> if (!WakePlaces.isTransient(place)) appScope.launch { places.upsert(place) } },
            clock = System::currentTimeMillis,
        )
        transit = TransitStore(File(filesDir, "transit.json"))
        history = TripHistoryStore(File(filesDir, "history.json"))
        location = CurrentLocation(this)
        tracking = TrackingManager(this)
        recordHistory()
        keepLineAlertsScheduled()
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

    /** Re-arms the next line check whenever the chosen lines, the alert times or the key change. */
    private fun keepLineAlertsScheduled() {
        lune.app.transit.LineAlertChecks.createChannel(this)
        appScope.launch {
            combine(transit.prefs, places.settings) { p, s -> listOf(p.lineAlerts, p.alertTimes, p.favoriteLines, s.primApiKey.isNullOrBlank()) }
                .distinctUntilChanged()
                .collect { lune.app.transit.LineAlertChecks.schedule(this@LuneApp) }
        }
    }

    /** Call before cancelling a trip from the UI, so the history shows it as cancelled. */
    fun cancelTrip() {
        cancelRequested = true
        trip.cancel()
    }

    /** Logs each trip: started when the trip screen info appears, finished when it goes away. */
    private fun recordHistory() {
        appScope.launch {
            // Trips the process didn't live to finish.
            history.history.value.trips.filter { it.outcome == TripOutcome.RUNNING }.forEach { stale ->
                history.update(stale.id) { it.copy(outcome = TripOutcome.ENDED) }
            }
            var currentId: String? = null
            var alarmed = false
            combine(tripInfo, trip.state) { info, status -> info to status }.collect { (info, status) ->
                if (info != null && currentId == null) {
                    val id = UUID.randomUUID().toString()
                    currentId = id
                    alarmed = false
                    cancelRequested = false
                    history.add(TripRecord(id, info.placeName, info.isPin, System.currentTimeMillis()))
                }
                if (status != null && (status.phase == Phase.ALARM || status.phase == Phase.PASSED)) alarmed = true
                val id = currentId
                if (info == null && id != null) {
                    currentId = null
                    val outcome = when {
                        alarmed -> TripOutcome.WOKEN
                        cancelRequested -> TripOutcome.CANCELLED
                        else -> TripOutcome.ENDED
                    }
                    val wasAlarmed = alarmed
                    history.update(id) { it.copy(endMs = System.currentTimeMillis(), outcome = outcome, alarmed = wasAlarmed) }
                }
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
