package lune.app.alarm

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import lune.app.trip.AndroidAlarmScheduler
import lune.app.trip.Notifications
import lune.app.trip.TripService

/** Receives Lune's alarm clocks (backup timer, wake estimate) and hands them to TripService. */
class BackupAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(EXTRA_KIND) ?: AndroidAlarmScheduler.KIND_BACKUP
        val action = if (kind == AndroidAlarmScheduler.KIND_ESTIMATE) TripService.ACTION_ESTIMATE_FIRED else TripService.ACTION_BACKUP_FIRED
        try {
            ContextCompat.startForegroundService(context, Intent(context, TripService::class.java).setAction(action))
        } catch (e: Exception) {
            // Android refused to start the service (e.g. inexact alarm on Android 12): ring with a notification instead.
            Notifications.createChannels(context)
            context.getSystemService(NotificationManager::class.java)
                .notify(Notifications.ALARM_ID, Notifications.fallbackAlarm(context, TripService.BACKUP_MESSAGE))
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
    }
}
