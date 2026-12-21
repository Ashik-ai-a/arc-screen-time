package app.ora.core

/**
 * What ARC looks at in another app's notification to decide whether the phone is showing it in its own
 * island (or status-bar chip). Flags and the category only — never the title, text or anything else.
 */
data class NoticeShape(
    val ongoing: Boolean,
    val foregroundService: Boolean,
    /** Notification.category, e.g. "call", "navigation", "transport", "stopwatch". */
    val category: String?,
    val hasMediaSession: Boolean,
    val usesChronometer: Boolean,
    /** Android 16's "Live Update" promotion. */
    val promoted: Boolean,
)

object LiveItems {

    private val liveCategories = setOf("call", "navigation", "transport", "stopwatch", "alarm", "progress", "workout", "location_sharing")

    /**
     * True for the kinds of notification phones lift into their island: a promoted Live Update, a call,
     * playing media, navigation, a running timer or stopwatch. Only ongoing ones — a finished download or a
     * paused song's leftover card doesn't take the island.
     */
    fun isLive(n: NoticeShape): Boolean {
        if (n.promoted) return true
        if (!n.ongoing && !n.foregroundService) return false
        return n.category in liveCategories || n.hasMediaSession || n.usesChronometer
    }
}
