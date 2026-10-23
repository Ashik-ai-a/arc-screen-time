package app.ora.tracking

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.ora.OraApp
import app.ora.core.DayWindow
import app.ora.core.Durations
import app.ora.core.NudgePolicy
import app.ora.core.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId

/**
 * Keeps the live indicator up to date and sends session check-ins.
 *
 * Android has no callback for "the user switched apps" that a normal app may use, so we
 * re-read the usage event log every [TICK_MS] while the screen is on. When the screen is
 * off we skip the work entirely.
 */
class LiveSessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val graph get() = (application as OraApp).graph

    private var nudgedSession: String? = null
    private var nudgesSent = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        val placeholder = Notifications.live(this, "ORA", "Watching your session time", null)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.ID_LIVE, placeholder, type)
        scope.launch { loop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun loop() {
        val power = getSystemService(PowerManager::class.java)
        while (scope.isActive) {
            if (power.isInteractive) {
                runCatching { tick() }.onFailure { Log.w(TAG, "tick failed", it) }
            }
            delay(TICK_MS)
        }
    }

    private suspend fun tick() {
        val settings = graph.settings.now()
        if (!settings.indicatorOn || settings.paused || !graph.usageSource.hasAccess()) {
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = graph.usageSource.sessions(DayWindow.of(now, zone).start, now)
        val current = today.lastOrNull()?.takeIf { it.ongoing }

        val watched = settings.watched
        val overrides = graph.usage.overridesNow()
        val currentCategory = current?.let { graph.usage.category(it.packageName, overrides) }
        val watchedToday = today.filter { graph.usage.category(it.packageName, overrides) in watched }.sumOf { it.durationMs }
        val totalToday = today.sumOf { it.durationMs }

        val n = if (current != null) {
            val label = graph.apps.label(current.packageName)
            val running = Durations.short(current.durationMs)
            val subtitle = if (currentCategory in watched) {
                "${currentCategory!!.label} today · ${Durations.short(watchedToday)}"
            } else {
                "Screen time today · ${Durations.short(totalToday)}"
            }
            Notifications.live(this, "$label · $running", subtitle, running)
        } else {
            Notifications.live(this, "ORA", "Screen time today · ${Durations.short(totalToday)}", null)
        }
        getSystemService(NotificationManager::class.java).notify(Notifications.ID_LIVE, n)

        if (current != null && currentCategory in watched) maybeCheckIn(current, settings.checkInMinutes, settings.quietHours, settings.headsUp)
    }

    private fun maybeCheckIn(s: Session, minutes: Int, quiet: app.ora.core.QuietHours?, headsUp: Boolean) {
        if (minutes <= 0) return
        if (quiet?.contains(LocalTime.now()) == true) return
        val key = "${s.packageName}@${s.start}"
        if (key != nudgedSession) {
            nudgedSession = key
            nudgesSent = 0
        }
        if (NudgePolicy(minutes * 60_000L).shouldNudge(s.durationMs, nudgesSent)) {
            nudgesSent++
            Notifications.checkIn(this, graph.apps.label(s.packageName), s.durationMs / 60_000, headsUp)
        }
    }

    companion object {
        private const val TAG = "LiveSession"
        private const val TICK_MS = 30_000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, LiveSessionService::class.java))
            } catch (e: IllegalStateException) {
                // Android 12+ refuses to start foreground services from the background in some cases.
                // The indicator comes back the next time the app is opened.
                if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                    Log.i(TAG, "Not allowed to start from background right now")
                } else {
                    throw e
                }
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveSessionService::class.java))
        }
    }
}
