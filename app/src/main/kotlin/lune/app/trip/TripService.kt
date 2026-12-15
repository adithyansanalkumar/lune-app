package lune.app.trip

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.TripInfo
import lune.app.alarm.AlarmPlayer
import lune.app.delay.DelayPoller
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.PlaceJson
import lune.core.place.StationPlace
import lune.core.trip.LocationPolicy
import lune.core.trip.LocationSpec
import lune.core.trip.Phase
import lune.core.trip.TripEngine

/**
 * Foreground service that exists only while a trip (or a backup alarm) is running.
 * It feeds location fixes into the core TripEngine, ticks it every 5 s, and plays the alarm.
 */
class TripService : LifecycleService() {
    private val app get() = LuneApp.instance
    private var engine: TripEngine? = null
    private var place: Place? = null
    private var location: LocationSource? = null
    private var spec: LocationSpec? = null
    private var lowBattery = false
    private var ticker: Job? = null
    private var delayPoller: DelayPoller? = null
    private val player by lazy { AlarmPlayer(this) }
    private var alarmedFor: Phase? = null
    private val scheduler by lazy { AndroidAlarmScheduler(this) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastWakeEstimateMs = 0L

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> intent.getStringExtra(EXTRA_PLACE)?.let { startTrip(PlaceJson.decodeFromString(Place.serializer(), it)) }
            ACTION_STOP -> endTrip()
            ACTION_DISMISS -> dismiss()
            ACTION_BACKUP_FIRED -> backupFired()
            ACTION_ESTIMATE_FIRED -> estimateFired()
        }
        // If Android kills the service mid-trip, restart it with the same trip.
        return if (engine != null || intent?.action == ACTION_START) START_REDELIVER_INTENT else START_NOT_STICKY
    }

    private fun startForegroundAs(type: Int, text: String) {
        ServiceCompat.startForeground(this, Notifications.TRIP_ID, Notifications.trip(this, text), type)
    }

    private fun startTrip(newPlace: Place) {
        stopTracking()
        place = newPlace
        alarmedFor = null
        lastWakeEstimateMs = 0L
        scheduler.markTripActive(newPlace.name)
        // Keep the CPU running while the trip lasts, so the countdown keeps ticking in tunnels with the screen off.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lune:trip")
            .apply { setReferenceCounted(false); acquire(MAX_TRIP_MS) }
        startForegroundAs(
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            Notifications.tripText(newPlace.name, null),
        )
        val battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        lowBattery = battery in 1 until LOW_BATTERY_PERCENT
        app.tripInfo.value = TripInfo(
            placeName = newPlace.name,
            isPin = newPlace is PinPlace,
            wakeMinutes = (newPlace as? StationPlace)?.wakeMinutes,
            wakeDistanceM = (newPlace as? PinPlace)?.wakeDistanceM,
            lowBatteryPercent = if (lowBattery) battery else null,
        )

        lifecycleScope.launch {
            val e = TripEngine(newPlace, app.network.network())
            engine = e
            val src = FusedLocationSource(this@TripService)
            location = src
            val first = LocationPolicy.choose(null, lowBattery)
            spec = first
            src.start(first) { fix -> e.onFix(fix) }
            if (newPlace is StationPlace) {
                delayPoller = DelayPoller(this@TripService, app, newPlace.stationId, e).also { it.start(lifecycleScope) }
            }
            ticker = launch {
                while (isActive) {
                    tick()
                    delay(TICK_MS)
                }
            }
        }
    }

    private fun tick() {
        val e = engine ?: return
        val p = place ?: return
        val now = System.currentTimeMillis()
        val status = e.tick(now)
        app.trip.publish(status)
        delayPoller?.finalLeg = status.phase == Phase.FINAL_LEG

        val seconds = status.minutesLeft?.times(60)
        val wanted = LocationPolicy.choose(seconds, lowBattery)
        if (wanted != spec) {
            spec = wanted
            location?.update(wanted)
        }

        getSystemService(NotificationManager::class.java)
            .notify(Notifications.TRIP_ID, Notifications.trip(this, Notifications.tripText(p.name, status.minutesLeft)))

        updateWakeEstimate(p, status, now)

        if ((status.phase == Phase.ALARM || status.phase == Phase.PASSED) && alarmedFor != status.phase) {
            alarmedFor = status.phase
            ring(p.name, status.passedMessage ?: "You're nearly there")
        }
        if (status.phase == Phase.ENDED) endTrip()
    }

    /** Keeps a system alarm clock at the timetable's wake-up time, in case this process dies or sleeps. */
    private fun updateWakeEstimate(p: Place, status: lune.core.trip.TripStatus, now: Long) {
        val station = p as? StationPlace ?: return
        val minutes = status.minutesLeft
        if (status.phase != Phase.FINAL_LEG || minutes == null) return
        // minutesLeft is rounded up; take one minute off so this only ever leans early.
        val at = now + ((minutes - 1 - station.wakeMinutes).coerceAtLeast(0)) * 60_000L
        if (kotlin.math.abs(at - lastWakeEstimateMs) > 30_000L) {
            lastWakeEstimateMs = at
            scheduler.scheduleWakeEstimate(at)
        }
    }

    private fun estimateFired() {
        if (engine != null) {
            tick() // the engine decides; this just made sure we were awake to ask it
            return
        }
        // The trip process was lost: ring anyway.
        startForegroundAs(
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            "Wake-up",
        )
        ring(place?.name ?: "Lune", "You should be near your stop.")
    }

    private fun ring(placeName: String, message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(Notifications.ALARM_ID, Notifications.alarm(this, placeName, message))
        player.start()
    }

    private fun silence() {
        player.stop()
        scheduler.cancelWakeEstimate()
        getSystemService(NotificationManager::class.java).cancel(Notifications.ALARM_ID)
    }

    private fun dismiss() {
        silence()
        app.trip.dismissed()
        val e = engine
        if (e == null) {
            // Backup-only alarm with no trip running.
            stopSelfCompletely()
            return
        }
        e.onDismissed(System.currentTimeMillis())
        tick()
    }

    private fun backupFired() {
        if (engine == null) {
            startForegroundAs(
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
                "Backup timer",
            )
        }
        ring(place?.name ?: "Lune", BACKUP_MESSAGE)
    }

    private fun stopTracking() {
        ticker?.cancel()
        ticker = null
        delayPoller?.stop()
        delayPoller = null
        location?.stop()
        location = null
        engine = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun endTrip() {
        engine?.onCancelled()
        silence()
        stopTracking()
        stopSelfCompletely()
    }

    private fun stopSelfCompletely() {
        scheduler.cancelWakeEstimate()
        scheduler.markTripActive(null)
        app.trip.publish(null)
        app.tripInfo.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        player.stop()
        stopTracking()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "lune.app.START"
        const val ACTION_STOP = "lune.app.STOP"
        const val ACTION_DISMISS = "lune.app.DISMISS"
        const val ACTION_BACKUP_FIRED = "lune.app.BACKUP_FIRED"
        const val ACTION_ESTIMATE_FIRED = "lune.app.ESTIMATE_FIRED"
        const val MAX_TRIP_MS = 4 * 60 * 60_000L
        const val EXTRA_PLACE = "place"
        const val TICK_MS = 5_000L
        const val LOW_BATTERY_PERCENT = 15
        const val BACKUP_MESSAGE = "Backup timer: you should be near your stop."
    }
}
