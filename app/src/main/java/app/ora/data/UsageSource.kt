package app.ora.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.view.inputmethod.InputMethodManager
import app.ora.core.Front
import app.ora.core.FrontReader
import app.ora.core.Session
import app.ora.core.SessionBuilder
import app.ora.core.UsageEvent
import app.ora.core.clipTo

/**
 * The only place ARC reads device usage. Everything comes from Android's own
 * UsageStatsManager — we see which app was in front and when, nothing inside it.
 */
class UsageSource(private val context: Context) {

    private val usm = context.getSystemService(UsageStatsManager::class.java)

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION") // replacement only exists on API 36+
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    private val launchers: Set<String> by lazy {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toSet()
    }

    /** Launchers, the system UI and ARC itself aren't "using an app". */
    val ignored: Set<String> by lazy { launchers + setOf(context.packageName, "com.android.systemui", "android") }

    // For [front]: the home screen and ARC mean "no app"; system UI and keyboards cover an app without replacing it.
    private val homes: Set<String> by lazy { launchers + context.packageName }
    private val passing: Set<String> by lazy {
        val keyboards = context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        keyboards.toSet() + setOf("com.android.systemui", "android")
    }

    /** The app in front right now, from the last few minutes of events — cheap enough to call every second. */
    fun front(now: Long): Front? {
        if (!hasAccess()) return null
        return FrontReader.read(readEvents(now - FRONT_LOOKBACK_MS, now + 1), now, homes, passing)
    }

    fun sessions(from: Long, to: Long): List<Session> {
        if (!hasAccess() || to <= from) return emptyList()
        // Look back a little so an app that was already open at `from` gets its real start.
        val lookBack = from - LOOKBACK_MS
        val events = readEvents(lookBack, to)
        return SessionBuilder(ignored).build(events, lookBack, to).clipTo(from, to)
    }

    /** The app in front right now and when that visit started (unclipped, up to 6h back). */
    fun currentSession(now: Long): Session? {
        if (!hasAccess()) return null
        val from = now - 6 * 60 * 60 * 1000L
        return SessionBuilder(ignored).build(readEvents(from, now), from, now).lastOrNull()?.takeIf { it.ongoing }
    }

    private fun readEvents(from: Long, to: Long): List<UsageEvent> {
        val out = ArrayList<UsageEvent>(512)
        val raw = runCatching { usm.queryEvents(from, to) }.getOrNull() ?: return out
        val e = UsageEvents.Event()
        while (raw.hasNextEvent()) {
            raw.getNextEvent(e)
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEvent.Kind.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageEvent.Kind.PAUSED
                SCREEN_NON_INTERACTIVE, KEYGUARD_SHOWN, DEVICE_SHUTDOWN -> UsageEvent.Kind.SCREEN_OFF
                else -> null
            } ?: continue
            out += UsageEvent(e.packageName ?: "", e.timeStamp, kind)
        }
        return out
    }

    private companion object {
        const val LOOKBACK_MS = 3 * 60 * 60 * 1000L
        const val FRONT_LOOKBACK_MS = 10 * 60 * 1000L
        // Constants added after API 26; the values are stable and older devices simply never send them.
        const val SCREEN_NON_INTERACTIVE = 16
        const val KEYGUARD_SHOWN = 17
        const val DEVICE_SHUTDOWN = 26
    }
}
