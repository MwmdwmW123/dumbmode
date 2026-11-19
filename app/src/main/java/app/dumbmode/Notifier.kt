package app.dumbmode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The only thing Dumb Mode shows in smart mode: a countdown in the
 * notification shade, with a button to go straight back to dumb mode.
 */
object Notifier {
    private const val CHANNEL = "smart"
    private const val ID = 1

    fun show(ctx: Context, until: Long) {
        val left = until - System.currentTimeMillis()
        if (left <= 0) return
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Smart mode", NotificationManager.IMPORTANCE_LOW)
            )
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val dumb = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, DumbReceiver::class.java), flags)
            val setup = PendingIntent.getActivity(
                ctx, 2,
                Intent(ctx, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                flags,
            )
            val n = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Smart mode")
                .setContentText("Closes itself when the timer ends")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(until)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(left)
                .setContentIntent(setup)
                .addAction(Notification.Action.Builder(null, "Back to dumb mode", dumb).build())
                .addAction(Notification.Action.Builder(null, "Setup", setup).build())
                .build()
            nm.notify(ID, n)
        } catch (e: Exception) {
            // Without notifications you still get back by the app icon or when the timer ends.
        }
    }

    fun cancel(ctx: Context) {
        try {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(ID)
        } catch (e: Exception) {
            // Nothing to cancel.
        }
    }
}

/** The "Back to dumb mode" button on the notification. */
class DumbReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Mode.endSmart(context, Prefs(context))
    }
}
