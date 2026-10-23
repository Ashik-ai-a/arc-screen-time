package app.ora.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.ora.OraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Buttons on ORA's notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DISMISS_CHECKIN -> NotificationManagerCompat.from(context).cancel(Notifications.ID_CHECKIN)
            STOP_INDICATOR -> {
                val pending = goAsync()
                val graph = (context.applicationContext as OraApp).graph
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        graph.settings.update { it.copy(indicatorOn = false) }
                        LiveSessionService.stop(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val DISMISS_CHECKIN = "app.ora.action.DISMISS_CHECKIN"
        const val STOP_INDICATOR = "app.ora.action.STOP_INDICATOR"
    }
}

/** Brings the indicator back after a reboot or an app update, if the user had it on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val graph = (context.applicationContext as OraApp).graph
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = graph.settings.now()
                if (s.indicatorOn && !s.paused && graph.usageSource.hasAccess()) LiveSessionService.start(context)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Copies finished days into the local database before Android drops the detailed events. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as OraApp).graph
        if (graph.settings.now().paused) return Result.success()
        graph.usage.syncRecentDays()
        return Result.success()
    }
}
