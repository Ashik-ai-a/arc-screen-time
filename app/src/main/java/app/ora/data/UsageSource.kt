package app.ora.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import app.ora.core.Session
import app.ora.core.SessionBuilder
import app.ora.core.UsageEvent
import app.ora.core.clipTo

/**
 * The only place ORA reads device usage. Everything comes from Android's own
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

    /** Launchers, the system UI and ORA itself aren't "using an app". */
    val ignored: Set<String> by lazy {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = context.packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }
        launchers.toSet() + setOf(context.packageName, "com.android.systemui", "android")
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
        // Constants added after API 26; the values are stable and older devices simply never send them.
        const val SCREEN_NON_INTERACTIVE = 16
        const val KEYGUARD_SHOWN = 17
        const val DEVICE_SHUTDOWN = 26
    }
}
