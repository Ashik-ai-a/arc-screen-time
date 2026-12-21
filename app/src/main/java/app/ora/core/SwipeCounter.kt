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
    /** How far the list moved, in pixels (positive = towards the next video), or 0 when not reported. */
    val deltaY: Int = 0,
    /** Height of one full-screen video, in pixels, or 0 when unknown. */
    val pageHeight: Int = 0,
    /** Identity of the video filling the screen, or null when none does. Views are reused, so ids repeat. */
    val pageId: Long? = null,
)

/**
 * Decides when a scroll means "moved on to another short video".
 *
 * Reels/Shorts/TikTok all show one video per screen in a paging list. Apps report that differently, so
 * three readings are tried in order:
 *  1. **Index** — the first visible item's position goes up (Instagram, most pagers).
 *  2. **Distance** — the list has travelled most of a screen further than ever before (YouTube's Shorts
 *     list reports no index, but does report how far it scrolled).
 *  3. **The video on screen** — a different full-screen item has taken over, when neither is reported.
 *
 * Only new videos count: swiping back to rewatch and forward again isn't another one (readings 1 and 2).
 */
class SwipeCounter(
    private val packages: Set<String>,
    private val minPageFraction: Float = 0.7f,
    private val debounceMs: Long = 300,
) {
    private var list: String? = null
    private var furthest = -1
    private var lastCountAt = Long.MIN_VALUE / 2

    // Reading 2: distance travelled in this list, and the furthest page reached.
    private var travelled = 0L
    private var furthestPage = 0L

    // Reading 3: the video last seen filling the screen.
    private var lastPage: Long? = null

    fun onScroll(s: ScrollSignal): Boolean {
        if (s.packageName !in packages || s.pageFraction < minPageFraction) return false
        if (s.listKey != list) {
            list = s.listKey
            furthest = s.index
            travelled = 0
            furthestPage = 0
            lastPage = s.pageId
            return false
        }
        val moved = when {
            s.index >= 0 -> byIndex(s.index)
            s.deltaY != 0 && s.pageHeight > 0 -> byDistance(s.deltaY, s.pageHeight)
            s.pageId != null -> byPage(s.pageId)
            else -> false
        }
        if (!moved || s.at - lastCountAt < debounceMs) return false
        lastCountAt = s.at
        return true
    }

    private fun byIndex(index: Int): Boolean {
        if (index <= furthest) return false
        furthest = index
        return true
    }

    private fun byDistance(deltaY: Int, pageHeight: Int): Boolean {
        travelled += deltaY
        // Counts once you're 60 % of the way into a page you haven't reached before.
        val page = Math.floorDiv(travelled + pageHeight * 4 / 10, pageHeight.toLong())
        if (page <= furthestPage) return false
        furthestPage = page
        return true
    }

    private fun byPage(pageId: Long): Boolean {
        if (pageId == lastPage) return false
        lastPage = pageId
        return true
    }
}
