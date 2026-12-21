package app.ora.core

/** The app in front right now (null for the home screen or ARC itself), and when this visit began. */
data class Front(val pkg: String?, val since: Long)

/**
 * Works out the app in front from the last few minutes of usage events, quickly enough to run every second.
 *
 * Session building ([SessionBuilder]) is careful about history; this is about *now*, so it errs the other way:
 * going home or pausing an app is believed after a moment, instead of waiting for another app to take over.
 * Some phones (OnePlus among them) don't always record the home screen coming back, which left an app's icon
 * on the island long after it was closed.
 */
object FrontReader {

    /** A home-screen blink shorter than this (gestures, the shade closing) doesn't count as going home. */
    const val HOME_SETTLE_MS = 700L

    /** An app paused this long with nothing resumed after it has been left. */
    const val LEFT_SETTLE_MS = 1_500L

    /** Leaving and coming back to the same app within this is the same visit (an in-app screen change). */
    private const val SAME_VISIT_MS = 2_000L

    /**
     * [homes]: the launcher and ARC — "no app" in front. [passing]: windows that cover an app without
     * replacing it (system UI, the keyboard). Returns null when the events say nothing either way.
     */
    fun read(events: List<UsageEvent>, now: Long, homes: Set<String>, passing: Set<String>): Front? {
        if (events.isEmpty()) return null
        var app: String? = null
        var since = 0L
        var resumed = false
        var leftAt = 0L
        var homeAt = 0L
        var appAt = 0L
        for (e in events.sortedBy { it.timestamp }) {
            when (e.kind) {
                UsageEvent.Kind.RESUMED -> when (e.packageName) {
                    in passing -> Unit
                    in homes -> homeAt = e.timestamp
                    else -> {
                        val sameVisit = e.packageName == app && (resumed || e.timestamp - leftAt <= SAME_VISIT_MS)
                        if (!sameVisit) since = e.timestamp
                        app = e.packageName
                        resumed = true
                        appAt = e.timestamp
                    }
                }
                UsageEvent.Kind.PAUSED -> if (e.packageName == app && resumed) {
                    resumed = false
                    leftAt = e.timestamp
                }
                UsageEvent.Kind.SCREEN_OFF -> {
                    resumed = false
                    leftAt = e.timestamp
                }
            }
        }
        return when {
            homeAt > appAt && now - homeAt >= HOME_SETTLE_MS -> Front(null, homeAt)
            app == null -> if (homeAt > 0) Front(null, homeAt) else null
            !resumed && now - leftAt >= LEFT_SETTLE_MS -> Front(null, leftAt)
            else -> Front(app, since)
        }
    }
}
