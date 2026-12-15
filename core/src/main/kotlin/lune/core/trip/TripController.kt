package lune.core.trip

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace

/** Schedules the location-independent backup alarm (on Android: AlarmManager.setAlarmClock). */
interface AlarmScheduler {
    fun scheduleBackup(atMs: Long)
    fun cancelBackup()
}

/** Start/cancel API used by the UI; owns the backup timer and the published trip status. */
class TripController(
    private val scheduler: AlarmScheduler,
    private val startService: (Place) -> Unit,
    private val stopService: () -> Unit,
    private val rememberPlace: (Place) -> Unit,
    private val clock: () -> Long,
) {
    private val _state = MutableStateFlow<TripStatus?>(null)
    val state: StateFlow<TripStatus?> = _state.asStateFlow()

    fun start(place: Place, backupMinutes: Int?) {
        val minutes = backupMinutes?.takeIf { it > 0 }
        val withBackup = if (minutes == null) place else when (place) {
            is StationPlace -> place.copy(backupMinutes = minutes)
            is PinPlace -> place.copy(backupMinutes = minutes)
        }
        if (minutes != null) {
            scheduler.scheduleBackup(clock() + minutes * 60_000L)
            if (place.backupMinutes != minutes) rememberPlace(withBackup)
        }
        startService(withBackup)
    }

    fun cancel() {
        scheduler.cancelBackup()
        stopService()
        _state.value = null
    }

    fun dismissed() {
        scheduler.cancelBackup()
    }

    /** Called by the trip service on every tick; null when the trip has ended. */
    fun publish(status: TripStatus?) {
        _state.value = status
    }
}
