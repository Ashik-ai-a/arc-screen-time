package app.ora.tracking

import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import app.ora.OraApp
import app.ora.core.DayWindow
import app.ora.core.Durations
import app.ora.core.Front
import app.ora.core.Liquid
import app.ora.core.NudgePolicy
import app.ora.core.Session
import app.ora.data.Unlock
import app.ora.ui.limits.UnlockActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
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
    private var refusedHost: IslandService? = null
    private var refusedAt = 0L
    private val liquid by lazy { LiquidOverlay(this, onMore = ::moreTime, onLeave = ::takeBreak, onSetup = { openOra("limits") }) }
    private var milestoneSession: String? = null
    private var lastMilestone = 0
    private val icons = HashMap<String, Drawable?>()
    private val bitmaps = HashMap<String, Bitmap?>()
    private var lastPosted: String? = null
    private var lastWidget: String? = null

    // For swiping the island: the app in front, and the one used before it. A swipe swaps them at once,
    // so swiping back and forth alternates even before the usage log has caught up.
    @Volatile private var frontApp: String? = null
    @Volatile private var previousApp: String? = null

    // For stepping aside from the phone's own island. Phones show it for music playing from an app that
    // isn't on screen, and for a call when you're elsewhere; ARC can't see other apps' notifications, so
    // it notes which app was in front when the sound or the call started.
    private var audioOwner: String? = null
    private var callOwner: String? = null

    // Steps aside at once, but comes back only after the other island has been gone a few seconds, so a
    // song changing track or a timer being restarted doesn't make ARC jump back and forth.
    private var besideSince = 0L
    private var clearSince = 0L
    private val wake = Channel<Unit>(Channel.CONFLATED)

    // Today's finished sessions are summed at most once a minute, or at once when the app in front changes;
    // the session in progress is added on every tick, so the total counts on smoothly across apps.
    private var totalsAt = 0L
    private var totalsFor: String? = null
    @Volatile private var doneToday = 0L
    @Volatile private var watchedDone = 0L
    @Volatile private var doneByApp: Map<String, Long> = emptyMap()
    @Volatile private var recounting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        val placeholder = Notifications.live(this, "ARC", "Watching your session time", null)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.ID_LIVE, placeholder, type)
        scope.launch {
            ShortVideo.swipes.collect { pkg ->
                wake.trySend(Unit)
                withContext(Dispatchers.Main) { liquid.drip(pkg) }
            }
        }
        // The island service says the moment the app in front changes: refresh straight away.
        scope.launch { IslandService.front.collect { wake.trySend(Unit) } }
        scope.launch { OtherIslands.live.collect { wake.trySend(Unit) } }
        scope.launch { loop() }
        // A rotation hides the island and the drips at once, instead of up to a second later; only a change
        // between upright and sideways counts (a refresh-rate change fires this too, and must not rebuild).
        sideways = isSideways(this)
        getSystemService(DisplayManager::class.java).registerDisplayListener(rotation, Handler(Looper.getMainLooper()))
    }

    private var sideways = false
    private val rotation = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val now = isSideways(this@LiveSessionService)
            if (now == sideways) return
            sideways = now
            island?.hide()
            liquid.hide()
            wake.trySend(Unit)
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        wake.trySend(Unit) // settings may have changed; refresh now
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(rotation)
        _islandStatus.value = IslandStatus.STOPPED
        scope.cancel()
        island?.hide()
        liquid.hide()
        super.onDestroy()
    }

    /** Tappable island if the "ARC island" accessibility service is on, display-only if only the overlay permission is. */
    private fun islandHost(): IslandOverlay? {
        // A tappable island that Android refused means the island service is gone in all but name: draw
        // display-only until the service reconnects (a new instance), rather than showing nothing.
        // A refusal is often only a moment (the service still starting up), so try the tappable island again a
        // few seconds later rather than giving up on it for good — which left no island at all on phones
        // without "Display over other apps".
        val service = IslandService.instance
        val current = island
        val now = android.os.SystemClock.uptimeMillis()
        if (current != null && current.tappable && current.refused) {
            refusedHost = service
            refusedAt = now
        }
        if (service != null && service !== refusedHost) refusedHost = null // reconnected: a fresh instance
        val retry = refusedHost != null && now - refusedAt >= RETRY_ISLAND_MS
        val host = service?.takeIf { it !== refusedHost || retry }
        val tappable = host != null
        if (current != null && current.tappable == tappable && !current.refused) return current.takeIf { it.canShow() }
        current?.hide()
        val next = IslandOverlay(
            host ?: this, tappable,
            onOpen = { openOra() }, onBreak = ::takeBreak, onSwitch = ::switchApp,
        )
        island = next
        return next.takeIf { it.canShow() }
    }

    private fun hideIsland() {
        island?.hide()
        liquid.hide()
    }

    private fun openOra(route: String? = null) {
        val i = Intent(this, app.ora.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (route != null) i.putExtra(app.ora.MainActivity.ROUTE, route)
        try {
            startActivity(i)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't open ARC from the island", e)
        }
    }

    /** A sideways swipe on the island: back to the app used before this one (and again to return). */
    private fun switchApp() {
        val pkg = previousApp ?: return
        previousApp = frontApp
        frontApp = pkg
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return
        try {
            // Brings the app's existing task forward, as it was, rather than restarting it.
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't switch app from the island", e)
        }
        wake.trySend(Unit)
    }

    /** A button on the wall: more time for [pkg], free if the user priced it at nothing, else through their UPI app. */
    private fun moreTime(pkg: String, minutes: Int, rupees: Int) {
        if (rupees <= 0) {
            scope.launch {
                graph.db.unlocks().add(Unlock(packageName = pkg, at = System.currentTimeMillis(), minutes = minutes, rupees = 0))
                wake.trySend(Unit)
            }
            return
        }
        try {
            startActivity(UnlockActivity.intent(this, pkg, minutes, rupees))
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't open the payment screen", e)
        }
    }

    /** "Take a break" on the island's card: straight to the home screen. */
    private fun takeBreak() {
        val home = IslandService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) == true
        if (home) return
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't go home from the island", e)
        }
    }

    private suspend fun loop() {
        val power = getSystemService(PowerManager::class.java)
        while (scope.isActive) {
            // Every second while an island is showing (ARC's or the phone's own), so app switches show at once.
            val s = graph.settings.now()
            val fast = s.islandOn || (s.liquidOn && s.limits.isNotEmpty()) || Notifications.canPromote(this@LiveSessionService)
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
        if (!settings.runs || !graph.usageSource.hasAccess()) {
            _islandStatus.value = IslandStatus.STOPPED
            withContext(Dispatchers.Main) { hideIsland() }
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val overrides = graph.usage.overridesNow()
        val watched = settings.watched

        val dayStart = DayWindow.of(now, zone).start
        // Which app is in front: read every second from the last few minutes of usage events, which also
        // notices going home without waiting for another app. If the island service has seen a switch the
        // log hasn't caught up with yet, its word wins for a moment.
        val fromLog = graph.usageSource.front(now)
        val fromService = IslandService.front.value
            ?.takeIf { IslandService.instance != null && now - it.since < FRONT_TRUST_MS }
            ?.let { Front(it.pkg, it.since) }
        val front = if (fromService != null && fromService.pkg != fromLog?.pkg) fromService else fromLog ?: fromService
        val current = when {
            front == null -> graph.usageSource.currentSession(now) // no recent events at all: fall back to the full log
            front.pkg == null || front.pkg in graph.usageSource.ignored -> null
            else -> Session(front.pkg, front.since, now, ongoing = true)
        }
        val currentKey = current?.let { "${it.packageName}@${it.start}" }
        if ((now - totalsAt > 60_000 || currentKey != totalsFor) && !recounting) {
            // Re-reading the day is the slow part (a second or more on some phones). Do it alongside, and show
            // the switch now with what's already known; the next tick picks up the fresh totals.
            recounting = true
            totalsAt = now
            totalsFor = currentKey
            frontApp = current?.packageName
            scope.launch {
                try {
                    val done = graph.usageSource.sessions(dayStart, now).filterNot { it.ongoing }
                    previousApp = done.lastOrNull { it.packageName != current?.packageName }?.packageName
                    doneToday = done.sumOf { it.durationMs }
                    doneByApp = done.groupBy { it.packageName }.mapValues { (_, list) -> list.sumOf { it.durationMs } }
                    watchedDone = done.filter { graph.usage.category(it.packageName, overrides) in watched }.sumOf { it.durationMs }
                } finally {
                    recounting = false
                }
                wake.trySend(Unit)
            }
        }
        val currentCategory = current?.let { graph.usage.category(it.packageName, overrides) }
        val currentToday = current?.let { now - maxOf(it.start, dayStart) } ?: 0L
        val totalToday = doneToday + currentToday
        val watchedToday = watchedDone + if (currentCategory in watched) currentToday else 0L

        val counting = current != null && current.packageName in ShortVideo.packages && ShortVideo.counterEnabled(this)
        val swipes = if (counting) graph.db.swipes().count(current!!.packageName, current.start, now + 1) else null
        val noun = current?.let { ShortVideo.noun(it.packageName) } ?: "videos"
        val icon = current?.let { s -> icons.getOrPut(s.packageName) { runCatching { packageManager.getApplicationIcon(s.packageName).mutate() }.getOrNull() } }

        // One island only. With the floating island on, the notification stays an ordinary one: promoting it
        // too made Android draw a second chip ("2m") next to ours, and that chip comes and goes as the system likes.
        // A phone with a notch or no camera in the screen has nowhere for an island: it gets the notification.
        val fitsTop = islandFits(this)
        val canDraw = IslandService.instance != null || android.provider.Settings.canDrawOverlays(this)
        val islandOn = settings.islandOn && fitsTop && canDraw

        // In an app: that app's time today — Instagram's in Instagram — carrying on from where it left off.
        // On the home screen and in ARC: all apps' time today.
        val shown = current?.let { (doneByApp[it.packageName] ?: 0L) + currentToday } ?: totalToday
        val label = current?.let { graph.apps.label(it.packageName) }

        // The home-screen widget follows along, redrawn only when its minute or its top app changes.
        val byApp = if (current != null) doneByApp + (current.packageName to shown) else doneByApp
        val top = byApp.maxByOrNull { it.value }
        val widgetKey = "${totalToday / 60_000}|${top?.key}|${top?.value?.div(60_000)}"
        if (widgetKey != lastWidget) {
            lastWidget = widgetKey
            runCatching { ArcWidget.push(this, totalToday, top?.let { graph.apps.label(it.key) to it.value }) }
        }

        // The limit on this app, if it has one: how far through it is, counting any extra time taken today.
        val limitMin = current?.let { settings.limits[it.packageName] }?.takeIf { settings.liquidOn }
        val limit = if (current != null && limitMin != null) {
            val bought = graph.db.unlocks().minutes(current.packageName, dayStart)
            Liquid.state(shown, limitMin * 60_000L, bought * 60_000L)
        } else {
            null
        }
        val title = if (label != null) "$label · ${Durations.short(shown)} today" else "Screen time today · ${Durations.short(totalToday)}"
        val text = if (current != null) {
            listOfNotNull(
                "this visit ${Durations.short(current.durationMs)}",
                swipes?.let { "$it $noun" },
                limit?.let { if (it.wall) "limit reached" else "${Durations.short(it.leftMs)} left today" },
                if (currentCategory in watched) "${currentCategory!!.label} ${Durations.short(watchedToday)}" else "all apps ${Durations.short(totalToday)}",
            ).joinToString(" · ")
        } else {
            "Open an app and ARC keeps count"
        }
        val chip = Durations.compact(shown)
        val minute = ((shown / 60_000) % 60).toInt()
        // Only re-post when something you can see has changed; the phone animates each update.
        val key = "$islandOn|$title|$text|$chip|$minute|${current?.packageName}|${settings.islandOn || settings.limitsActive}"
        if (key != lastPosted) {
            lastPosted = key
            val bitmap = current?.let { s -> bitmaps.getOrPut(s.packageName) { icon?.let { runCatching { it.toBitmap(96, 96) }.getOrNull() } } }
            // No one-tap "Turn off" while limits or the island depend on this service: next to a limit wall it would
            // make the wall a single tap away from gone. They're switched off in ARC instead.
            val offButton = !settings.islandOn && !settings.limitsActive
            val n = Notifications.live(this, title, text, chip, promote = !islandOn, appIcon = bitmap, minute = minute, offButton = offButton)
            getSystemService(NotificationManager::class.java).notify(Notifications.ID_LIVE, n)
        }

        val nudging = current != null && currentCategory in watched && settings.checkInMinutes > 0 &&
            current.durationMs >= settings.checkInMinutes * 60_000L
        val audio = getSystemService(AudioManager::class.java)
        val here = current?.packageName ?: ""
        if (audio.isMusicActive) { if (audioOwner == null) audioOwner = here } else audioOwner = null
        val calling = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        if (calling) { if (callOwner == null) callOwner = here } else callOwner = null
        // With notification access we know exactly which apps have something live; the app in front usually
        // isn't shown in its own island, so it doesn't count. Without it, music and calls are inferred.
        val othersLive = (OtherIslands.live.value - here).isNotEmpty()
        val busy = othersLive || (audioOwner != null && audioOwner != here) || (callOwner != null && callOwner != here)
        if (busy) clearSince = 0L else if (clearSince == 0L) clearSince = now
        if (busy && besideSince == 0L) besideSince = now
        if (!busy && besideSince != 0L && now - clearSince >= BACK_AFTER_MS) besideSince = 0L
        val besideSystem = besideSince != 0L

        withContext(Dispatchers.Main) {
            if (current != null && limit != null && limitMin != null) {
                liquid.show(
                    LiquidOverlay.Content(
                        current.packageName, label ?: current.packageName, shown, limitMin, limit,
                        settings.liquidTint.rgb, settings.wallDepth, settings.priceTen, settings.priceHour, settings.canPay,
                    ),
                )
            } else {
                liquid.hide()
            }
            val host = if (islandOn) islandHost() else null
            host?.show(
                IslandOverlay.Content(
                    current?.packageName, current?.let { graph.apps.label(it.packageName) }, icon,
                    shown, totalToday, current?.durationMs, now,
                    swipes, noun, settings.islandStyle, nudging, besideSystem,
                ),
            )
            if (host != null && current != null) {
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
            } else if (host == null) {
                island?.hide()
            }
            // Said in Profile, so "the island isn't showing" always comes with the reason.
            val landscape = isSideways(this@LiveSessionService)
            _islandStatus.value = when {
                !settings.islandOn -> IslandStatus.OFF
                !fitsTop -> IslandStatus.NOTCH
                !canDraw -> IslandStatus.NEEDS_SWITCH
                landscape -> IslandStatus.LANDSCAPE
                host == null || island?.refused == true -> IslandStatus.RETRYING
                island?.tappable == true -> IslandStatus.SHOWING
                else -> IslandStatus.DISPLAY_ONLY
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

    /** Whether the floating island is up, and if not, why — in words for the user. */
    enum class IslandStatus(val text: String, val ok: Boolean) {
        STOPPED("Not running: needs usage access and the live indicator on", false),
        OFF("Off", false),
        NOTCH("Not shown: your phone has a notch, so ARC uses the notification", false),
        NEEDS_SWITCH("Can't be drawn yet: turn on the ARC island switch (Set-up guide, step 2)", false),
        LANDSCAPE("Hidden while the phone is sideways", true),
        RETRYING("Android refused the window for a moment; trying again", false),
        SHOWING("Showing · tap, hold and swipe work", true),
        DISPLAY_ONLY("Showing, but can't be tapped: turn on the ARC island switch (Set-up guide, step 2)", true),
    }

    companion object {
        private const val TAG = "LiveSession"

        private val _islandStatus = kotlinx.coroutines.flow.MutableStateFlow(IslandStatus.STOPPED)
        val islandStatus: kotlinx.coroutines.flow.StateFlow<IslandStatus> = _islandStatus
        private const val TICK_MS = 30_000L
        private const val FAST_TICK_MS = 1_000L
        private const val FRONT_TRUST_MS = 15_000L
        private const val BACK_AFTER_MS = 5_000L
        private const val RETRY_ISLAND_MS = 3_000L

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
