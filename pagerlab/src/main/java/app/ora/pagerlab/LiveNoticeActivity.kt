package app.ora.pagerlab

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle

/**
 * Stand-in for another app with something live in the phone's island (a running timer): ongoing, with a
 * chronometer, category "stopwatch". Lets ARC's "make room for other islands" be tested end to end.
 *  - `am start -n app.ora.pagerlab/.LiveNoticeActivity`            → post it
 *  - `am start -n app.ora.pagerlab/.LiveNoticeActivity --ez stop true` → take it down
 */
class LiveNoticeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val nm = getSystemService(NotificationManager::class.java)
        if (intent.getBooleanExtra("stop", false)) {
            nm.cancel(ID)
        } else {
            nm.createNotificationChannel(NotificationChannel("live", "Live test", NotificationManager.IMPORTANCE_LOW))
            val n = Notification.Builder(this, "live")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Test timer")
                .setOngoing(true)
                .setUsesChronometer(true)
                .setWhen(System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_STOPWATCH)
                .build()
            nm.notify(ID, n)
        }
        finish()
    }

    private companion object {
        const val ID = 7
    }
}
