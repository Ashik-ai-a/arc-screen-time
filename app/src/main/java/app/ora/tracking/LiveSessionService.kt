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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

    // The island is rebuilt if the user switches between the tappable and display-only modes.
    private var island: IslandOverlay? = null
    private var snoozedUntil = 0L
    private var milestoneSession: String? = null
    private var lastMilestone = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)

    // Today's totals are recomputed at most once a minute; the current session every tick.
    private var totalsAt = 0L
    private var totalToday = 0L
    private var watchedToday = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        val placeholder = Notifications.live(this, "ORA", "Watching your session time", null)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.ID_LIVE, placeholder, type)
        scope.launch { ShortVideo.swipes.collect { wake.trySend(Unit) } }
        scope.launch { loop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        wake.trySend(Unit) // settings may have changed; refresh now
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        island?.hide()
        super.onDestroy()
    }

    /** Tappable island if the "ORA island" accessibility service is on, display-only if only the overlay permission is. */
    private fun islandHost(): IslandOverlay? {
        val host = IslandService.instance
        val tappable = host != null
        val current = island
        if (current != null && current.tappable == tappable) return current.takeIf { it.canShow() }
        current?.hide()
        val next = IslandOverlay(host ?: this, tappable, onOpen = ::openOra, onSnooze = ::snoozeIsland)
        island = next
        return next.takeIf { it.canShow() }
    }

    private fun hideIsland() {
        island?.hide()
    }

    private fun openOra() {
        val i = Intent(this, app.ora.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(i)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't open ORA from the island", e)
        }
    }

    private fun snoozeIsland() {
        snoozedUntil = System.currentTimeMillis() + SNOOZE_MS
        hideIsland()
    }

    private suspend fun loop() {
        val power = getSystemService(PowerManager::class.java)
        while (scope.isActive) {
            val fast = graph.settings.now().islandOn
            if (power.isInteractive) {
                runCatching { tick() }.onFailure { Log.w(TAG, "tick failed", it) }
            } else {
                withContext(Dispatchers.Main) { hideIsland() }
            }
            // Wake early when a swipe is counted so the numbers move as you scroll.
            withTimeoutOrNull(if (fast) FAST_TICK_MS else TICK_MS) { wake.receive() }
        }
    }

    private suspend fun tick() {
        val settings = graph.settings.now()
        if (!settings.indicatorOn || settings.paused || !graph.usageSource.hasAccess()) {
            withContext(Dispatchers.Main) { hideIsland() }
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val overrides = graph.usage.overridesNow()
        val watched = settings.watched

        if (now - totalsAt > 60_000) {
            val today = graph.usageSource.sessions(DayWindow.of(now, zone).start, now)
            totalToday = today.sumOf { it.durationMs }
            watchedToday = today.filter { graph.usage.category(it.packageName, overrides) in watched }.sumOf { it.durationMs }
            totalsAt = now
        }
        val current = graph.usageSource.currentSession(now)
        val currentCategory = current?.let { graph.usage.category(it.packageName, overrides) }

        val counting = current != null && current.packageName in ShortVideo.packages && ShortVideo.counterEnabled(this)
        val swipes = if (counting) graph.db.swipes().count(current!!.packageName, current.start, now + 1) else null
        val noun = current?.let { ShortVideo.noun(it.packageName) } ?: "videos"

        val n = if (current != null) {
            val label = graph.apps.label(current.packageName)
            val running = Durations.short(current.durationMs)
            val counted = swipes?.let { " · $it $noun" } ?: ""
            val subtitle = if (currentCategory in watched) {
                "${currentCategory!!.label} today · ${Durations.short(watchedToday)}"
            } else {
                "Screen time today · ${Durations.short(totalToday)}"
            }
            Notifications.live(this, "$label · $running$counted", subtitle, running)
        } else {
            Notifications.live(this, "ORA", "Screen time today · ${Durations.short(totalToday)}", null)
        }
        getSystemService(NotificationManager::class.java).notify(Notifications.ID_LIVE, n)

        val nudging = current != null && currentCategory in watched && settings.checkInMinutes > 0 &&
            current.durationMs >= settings.checkInMinutes * 60_000L
        withContext(Dispatchers.Main) {
            val host = if (settings.islandOn && current != null && now >= snoozedUntil) islandHost() else null
            if (host != null && current != null) {
                val label = graph.apps.label(current.packageName)
                host.show(IslandOverlay.Content(label, current.start, swipes, noun, settings.islandStyle, nudging))
                // Every tenth video, expand for a moment — the closest thing to a nudge mid-scroll.
                val key = "${current.packageName}@${current.start}"
                if (key != milestoneSession) {
                    milestoneSession = key
                    lastMilestone = 0
                }
                val milestone = (swipes ?: 0) / 10 * 10
                if (milestone > lastMilestone) {
                    lastMilestone = milestone
                    host.pulse("$milestone $noun in $label", "${Durations.short(current.durationMs)} this session")
                }
            } else {
                hideIsland()
            }
        }

        if (current != null && currentCategory in watched) {
            maybeCheckIn(current, settings.checkInMinutes, settings.quietHours, settings.headsUp, swipes?.let { "$it $noun" })
        }
    }

    private fun maybeCheckIn(s: Session, minutes: Int, quiet: app.ora.core.QuietHours?, headsUp: Boolean, extra: String?) {
        if (minutes <= 0) return
        if (quiet?.contains(LocalTime.now()) == true) return
        val key = "${s.packageName}@${s.start}"
        if (key != nudgedSession) {
            nudgedSession = key
            nudgesSent = 0
        }
        if (NudgePolicy(minutes * 60_000L).shouldNudge(s.durationMs, nudgesSent)) {
            nudgesSent++
            val label = graph.apps.label(s.packageName)
            Notifications.checkIn(this, label, s.durationMs / 60_000, headsUp, extra)
            scope.launch(Dispatchers.Main) { island?.pulse("${s.durationMs / 60_000} min in $label", "Still intentional?") }
        }
    }

    companion object {
        private const val TAG = "LiveSession"
        private const val TICK_MS = 30_000L
        private const val FAST_TICK_MS = 5_000L
        private const val SNOOZE_MS = 30 * 60_000L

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
