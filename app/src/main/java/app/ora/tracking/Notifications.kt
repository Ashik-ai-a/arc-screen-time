package app.ora.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.ora.MainActivity
import app.ora.R

object Notifications {
    const val CH_LIVE = "live"
    const val CH_CHECKIN_QUIET = "checkin_quiet"
    const val CH_CHECKIN = "checkin"

    const val ID_LIVE = 1
    const val ID_CHECKIN = 2

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_LIVE, "Live indicator", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "The quiet notification that shows your current session."
                    setShowBadge(false)
                },
                NotificationChannel(CH_CHECKIN_QUIET, "Check-ins (silent)", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Session check-ins that appear without sound."
                },
                NotificationChannel(CH_CHECKIN, "Check-ins (pop-up)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Session check-ins that briefly appear over the app you're in."
                },
            ),
        )
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context) = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun broadcast(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        context, code,
        Intent(context, ActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * The live indicator. On Android 16+ we ask for a promoted ("Live Update") notification,
     * which the system can show as a small chip in the status bar. Older versions ignore
     * the request and show a normal, silent ongoing notification instead.
     */
    fun live(context: Context, title: String, text: String, chip: String?): Notification =
        NotificationCompat.Builder(context, CH_LIVE)
            .setSmallIcon(R.drawable.ic_stat_ora)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp(context))
            .setRequestPromotedOngoing(true)
            .apply { if (chip != null) setShortCriticalText(chip) }
            .addAction(0, "Turn off", broadcast(context, ActionReceiver.STOP_INDICATOR, 1))
            .build()

    fun checkIn(context: Context, appLabel: String, minutes: Long, headsUp: Boolean, extra: String? = null) {
        if (!canPost(context)) return
        val goHome = PendingIntent.getActivity(
            context, 3,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, if (headsUp) CH_CHECKIN else CH_CHECKIN_QUIET)
            .setSmallIcon(R.drawable.ic_stat_ora)
            .setContentTitle("$minutes min in $appLabel" + (extra?.let { " · $it" } ?: ""))
            .setContentText("Still intentional?")
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000L)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openApp(context))
            .addAction(0, "Keep going", broadcast(context, ActionReceiver.DISMISS_CHECKIN, 2))
            .addAction(0, "Take a break", goHome)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_CHECKIN, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post — nothing to do.
        }
    }
}
