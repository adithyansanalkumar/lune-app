package lune.app.trip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import lune.app.MainActivity
import lune.app.R
import lune.app.ui.alarm.AlarmActivity

object Notifications {
    const val TRIP_CHANNEL = "trip"
    const val ALARM_CHANNEL = "wake_up_alarm"
    const val TRIP_ID = 1
    const val ALARM_ID = 2
    const val INTERRUPTED_ID = 3
    const val FALLBACK_CHANNEL = "wake_up_fallback"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(TRIP_CHANNEL, "Trip in progress", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(ALARM_CHANNEL, "Wake-up alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                setBypassDnd(true)
                setSound(null, null) // the alarm sound is played by AlarmPlayer
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        // Used only when the alarm service can't start: the notification itself rings as an alarm.
        nm.createNotificationChannel(
            NotificationChannel(FALLBACK_CHANNEL, "Wake-up alarm (backup)", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    fun fallbackAlarm(context: Context, message: String): Notification {
        val open = PendingIntent.getActivity(context, 13, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, FALLBACK_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle("Wake up")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(open, true)
            .setAutoCancel(true)
            .build()
    }

    fun interrupted(context: Context, message: String): Notification {
        val open = PendingIntent.getActivity(context, 14, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle("Trip interrupted")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    }

    fun tripText(placeName: String, minutesLeft: Int?): String =
        if (minutesLeft == null) "Trip to $placeName" else "Trip to $placeName · ~$minutesLeft min"

    fun trip(context: Context, text: String): Notification {
        val open = PendingIntent.getActivity(
            context, 10, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, TRIP_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle(text)
            .setContentText("Sleep well. Lune will wake you.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()
    }

    fun alarm(context: Context, placeName: String, message: String): Notification {
        val full = PendingIntent.getActivity(
            context, 11,
            Intent(context, AlarmActivity::class.java)
                .putExtra(AlarmActivity.EXTRA_PLACE, placeName)
                .putExtra(AlarmActivity.EXTRA_MESSAGE, message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getService(
            context, 12, Intent(context, TripService::class.java).setAction(TripService.ACTION_DISMISS),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle(placeName)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .addAction(0, "I'm awake", dismiss)
            .setOngoing(true)
            .build()
    }
}
