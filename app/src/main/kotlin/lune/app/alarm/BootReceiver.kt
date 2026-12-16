package lune.app.alarm

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import lune.app.trip.AndroidAlarmScheduler
import lune.app.trip.Notifications

/** Only does anything if a trip was running when the phone restarted: re-arms alarms and tells the user. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        val scheduler = AndroidAlarmScheduler(context)
        scheduler.rearmAfterBoot()
        lune.app.transit.LineAlertChecks.schedule(context)
        val place = scheduler.activeTripPlace() ?: return
        Notifications.createChannels(context)
        context.getSystemService(NotificationManager::class.java).notify(
            Notifications.INTERRUPTED_ID,
            Notifications.interrupted(context, "A restart interrupted your trip to $place. Open Lune to start it again."),
        )
    }
}
