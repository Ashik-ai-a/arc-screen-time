package app.ora.core

/** What the accessibility service tells us about one scroll event. Geometry only — no content. */
data class ScrollSignal(
    val packageName: String,
    val at: Long,
    /** Something stable per scrolling list, e.g. window id + view id. */
    val listKey: String,
    /** Index of the first visible item, or -1 when the app doesn't report it. */
    val index: Int,
    /** Height of the tallest visible item as a fraction of the screen. */
    val pageFraction: Float,
)

/**
 * Decides when a scroll means "moved on to another short video".
 *
 * Reels/Shorts/TikTok all show one video per screen in a paging list, so a swipe shows up as
 * the first visible item index going up while the visible item fills most of the screen.
 * Only new items count: swiping back to rewatch and forward again isn't another video.
 */
class SwipeCounter(
    private val packages: Set<String>,
    private val minPageFraction: Float = 0.7f,
    private val debounceMs: Long = 300,
) {
    private var list: String? = null
    private var furthest = -1
    private var lastCountAt = Long.MIN_VALUE / 2

    fun onScroll(s: ScrollSignal): Boolean {
        if (s.packageName !in packages || s.index < 0 || s.pageFraction < minPageFraction) return false
        if (s.listKey != list) {
            list = s.listKey
            furthest = s.index
            return false
        }
        if (s.index <= furthest) return false
        furthest = s.index
        if (s.at - lastCountAt < debounceMs) return false
        lastCountAt = s.at
        return true
    }
}
