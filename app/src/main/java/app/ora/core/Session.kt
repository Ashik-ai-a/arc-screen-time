package app.ora.core

data class UsageEvent(val packageName: String, val timestamp: Long, val kind: Kind) {
    enum class Kind { RESUMED, PAUSED, SCREEN_OFF }
}

data class Session(
    val packageName: String,
    val start: Long,
    val end: Long,
    val ongoing: Boolean = false,
) {
    val durationMs: Long get() = end - start
}

/**
 * Turns the raw foreground/background event stream into sessions.
 *
 * Android only tells us when activities resume and pause, so a "session" here means
 * one continuous stretch where an app's UI was in front. A pause followed by a resume
 * of the same app within [mergeGapMs] is treated as an in-app screen change, not a new visit.
 */
class SessionBuilder(
    private val ignored: Set<String> = emptySet(),
    private val mergeGapMs: Long = 2_000,
) {
    fun build(events: List<UsageEvent>, windowStart: Long, windowEnd: Long): List<Session> {
        val out = ArrayList<Session>()
        var openPkg: String? = null
        var openAt = 0L
        var first = true

        fun close(at: Long, ongoing: Boolean = false) {
            val pkg = openPkg ?: return
            openPkg = null
            val start = maxOf(openAt, windowStart)
            val end = minOf(at, windowEnd)
            if (end <= start) return
            val last = out.lastOrNull()
            if (last != null && last.packageName == pkg && start - last.end <= mergeGapMs) {
                out[out.lastIndex] = last.copy(end = end, ongoing = ongoing)
            } else {
                out += Session(pkg, start, end, ongoing)
            }
        }

        for (e in events.sortedBy { it.timestamp }) {
            when (e.kind) {
                UsageEvent.Kind.RESUMED -> {
                    // The launcher and system UI blink RESUMED over apps (shade, gestures)
                    // without the app pausing, so only a real app taking over ends a session.
                    if (e.packageName == openPkg || e.packageName in ignored) continue
                    close(e.timestamp)
                    openPkg = e.packageName
                    openAt = e.timestamp
                }
                UsageEvent.Kind.PAUSED -> {
                    if (e.packageName == openPkg) {
                        close(e.timestamp)
                    } else if (first && openPkg == null && e.packageName !in ignored) {
                        // The app was already in front when our window began.
                        openPkg = e.packageName
                        openAt = windowStart
                        close(e.timestamp)
                    }
                }
                UsageEvent.Kind.SCREEN_OFF -> close(e.timestamp)
            }
            first = false
        }
        close(windowEnd, ongoing = true)
        return out
    }
}

fun List<Session>.clipTo(start: Long, end: Long): List<Session> = mapNotNull { s ->
    val a = maxOf(s.start, start)
    val b = minOf(s.end, end)
    if (b > a) s.copy(start = a, end = b) else null
}
