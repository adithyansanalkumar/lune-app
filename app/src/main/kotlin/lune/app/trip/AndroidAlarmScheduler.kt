package lune.app.trip

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import lune.app.MainActivity
import lune.app.alarm.BackupAlarmReceiver
import lune.core.trip.AlarmScheduler

/**
 * System alarm clocks that fire even if Lune's process has been killed or the CPU is asleep:
 * - the user's backup timer;
 * - the "wake estimate": when the timetable says it's time to wake, refreshed during the trip.
 * Times are saved so a reboot can re-arm them (see BootReceiver).
 */
class AndroidAlarmScheduler(private val context: Context) : AlarmScheduler {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun fireIntent(kind: String) = PendingIntent.getBroadcast(
        context, if (kind == KIND_BACKUP) 1 else 3,
        Intent(context, BackupAlarmReceiver::class.java).putExtra(BackupAlarmReceiver.EXTRA_KIND, kind),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun set(kind: String, atMs: Long) {
        val show = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), fireIntent(kind))
        } catch (e: SecurityException) {
            // Exact alarms not allowed: an inexact wake-up alarm is better than nothing.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, fireIntent(kind))
        }
        prefs.edit().putLong(kind, atMs).apply()
    }

    private fun clear(kind: String) {
        alarmManager.cancel(fireIntent(kind))
        prefs.edit().remove(kind).apply()
    }

    override fun scheduleBackup(atMs: Long) = set(KIND_BACKUP, atMs)
    override fun cancelBackup() = clear(KIND_BACKUP)

    fun scheduleWakeEstimate(atMs: Long) = set(KIND_ESTIMATE, atMs)
    fun cancelWakeEstimate() = clear(KIND_ESTIMATE)

    fun canScheduleExact(): Boolean =
        android.os.Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()

    /** After a reboot: re-arm alarms still in the future. */
    fun rearmAfterBoot() {
        val now = System.currentTimeMillis()
        listOf(KIND_BACKUP, KIND_ESTIMATE).forEach { kind ->
            val at = prefs.getLong(kind, 0L)
            if (at > now) set(kind, at) else if (at != 0L) prefs.edit().remove(kind).apply()
        }
    }

    fun markTripActive(placeName: String?) {
        prefs.edit().apply { if (placeName == null) remove(TRIP_PLACE) else putString(TRIP_PLACE, placeName) }.apply()
    }

    fun activeTripPlace(): String? = prefs.getString(TRIP_PLACE, null)

    companion object {
        const val PREFS = "lune_alarms"
        const val KIND_BACKUP = "backup"
        const val KIND_ESTIMATE = "estimate"
        const val TRIP_PLACE = "trip_place"
    }
}
