package lune.app.transit

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import lune.app.LuneApp
import lune.app.MainActivity
import lune.app.R
import lune.app.trip.Notifications
import lune.core.transit.ApiResult
import lune.core.transit.LineAlert
import lune.core.transit.LineAlerts
import lune.core.transit.NearbyLines
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Checks the user's lines for problems at the times they chose (07:00 and 17:00 by default) and notifies
 * each new problem once. Uses one inexact system alarm per check, so nothing runs in between.
 */
object LineAlertChecks {
    const val CHANNEL = "line_alerts"
    private const val RETRY_MINUTES = 20L

    private fun intent(context: Context, retry: Boolean) = PendingIntent.getBroadcast(
        context, if (retry) 31 else 30,
        Intent(context, LineAlertReceiver::class.java).putExtra(LineAlertReceiver.EXTRA_RETRY, retry),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Arms the next check, or cancels it when alerts are off, no line is chosen or there's no key. */
    fun schedule(context: Context) {
        val app = LuneApp.instance
        val p = app.transit.prefs.value
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(intent(context, retry = false))
        val hasKey = !app.places.settings.value.primApiKey.isNullOrBlank()
        if (!p.lineAlerts || p.favoriteLines.isEmpty() || !hasKey) {
            am.cancel(intent(context, retry = true))
            return
        }
        val next = LineAlerts.nextCheck(p.alertTimes, LocalDateTime.now()) ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis(next), intent(context, retry = false))
    }

    private fun scheduleRetry(context: Context) {
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + RETRY_MINUTES * 60_000, intent(context, retry = true),
        )
    }

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** One check: fetch the traffic, notify what's new, remember it. False when the data couldn't be fetched. */
    suspend fun check(context: Context): Boolean {
        val app = LuneApp.instance
        val p = app.transit.prefs.value
        if (!p.lineAlerts || p.favoriteLines.isEmpty()) return true
        val reports = when (val r = app.traffic.get(force = true)) {
            is ApiResult.Ok -> r.value
            ApiResult.NoKey, ApiResult.Unauthorized -> return true
            else -> return false
        }
        val alerts = LineAlerts.newAlerts(p.favoriteLines, reports, p.notifiedDisruptions, LocalDateTime.now())
        val nm = NotificationManagerCompat.from(context)
        if (nm.areNotificationsEnabled()) alerts.forEach { notify(context, it) }
        app.transit.markNotified(
            sent = alerts.flatMap { a -> a.disruptions.map { it.id } },
            stillActive = reports.flatMap { r -> r.disruptions.map { it.id } },
        )
        return true
    }

    @android.annotation.SuppressLint("MissingPermission") // checked with areNotificationsEnabled()
    private fun notify(context: Context, alert: LineAlert) {
        val open = PendingIntent.getActivity(
            context, 40,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "traffic")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val blocking = alert.disruptions.any { it.blocking }
        val title = "${alert.line.label}: " + if (blocking) "interrupted" else "disrupted"
        val body = alert.disruptions.joinToString("\n\n") { d ->
            listOfNotNull(d.title, d.message.takeIf { it != d.title }).joinToString("\n")
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle(title)
            .setContentText(LineAlerts.summary(alert))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_BASE + (NearbyLines.lineKey(alert.line).hashCode() and 0xFFF), n)
    }

    private const val NOTIFICATION_BASE = 1000

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            android.app.NotificationChannel(CHANNEL, "Problems on my lines", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Disruptions and works on the lines you chose in Traffic, checked at the times set in Settings."
            },
        )
    }

    internal fun onAlarm(context: Context, retry: Boolean, done: () -> Unit) {
        LuneApp.instance.appScope.launch {
            try {
                val ok = withTimeoutOrNull(25_000) { check(context) } ?: false
                if (!ok && !retry) scheduleRetry(context)
            } finally {
                if (!retry) schedule(context)
                done()
            }
        }
    }
}

class LineAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        LineAlertChecks.onAlarm(context.applicationContext, intent.getBooleanExtra(EXTRA_RETRY, false)) { pending.finish() }
    }

    companion object {
        const val EXTRA_RETRY = "retry"
    }
}
