package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeCounterTest {

    private fun scroll(at: Long, index: Int, page: Float = 1f, list: String = "reels", pkg: String = "ig") =
        ScrollSignal(pkg, at, list, index, page)

    private fun SwipeCounter.feed(vararg s: ScrollSignal) = s.count { onScroll(it) }

    @Test
    fun `moving to the next full-screen video counts once`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(1, c.feed(scroll(0, 3), scroll(1_000, 4)))
    }

    @Test
    fun `opening the reels viewer is not a swipe`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(0, c.feed(scroll(0, 0)))
    }

    @Test
    fun `scrolling a normal feed does not count`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(0, c.feed(scroll(0, 1, page = 0.4f), scroll(500, 2, page = 0.4f), scroll(900, 3, page = 0.4f)))
    }

    @Test
    fun `settle events for the same video are not counted again`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(1, c.feed(scroll(0, 3), scroll(1_000, 4), scroll(1_050, 4), scroll(1_400, 4)))
    }

    @Test
    fun `swiping back and forward to a video already seen is not a new one`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(2, c.feed(scroll(0, 3), scroll(1_000, 4), scroll(2_000, 5), scroll(3_000, 4), scroll(4_000, 5)))
    }

    @Test
    fun `two index changes inside the debounce window count once`() {
        val c = SwipeCounter(setOf("ig"), debounceMs = 300)
        assertEquals(1, c.feed(scroll(0, 3), scroll(1_000, 4), scroll(1_100, 5)))
    }

    @Test
    fun `apps outside the list are ignored`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(0, c.feed(scroll(0, 3, pkg = "chat"), scroll(1_000, 4, pkg = "chat")))
    }

    @Test
    fun `a different list starts from its own baseline`() {
        val c = SwipeCounter(setOf("ig"))
        assertEquals(1, c.feed(scroll(0, 3, list = "a"), scroll(1_000, 0, list = "b"), scroll(2_000, 1, list = "b")))
    }

    // YouTube's Shorts list reports no index, only how far it moved.
    private fun moved(at: Long, dy: Int, page: Int = 2400, list: String = "shorts") =
        ScrollSignal("yt", at, list, index = -1, pageFraction = 1f, deltaY = dy, pageHeight = page)

    @Test
    fun `without an index, a full swipe's distance counts once`() {
        val c = SwipeCounter(setOf("yt"))
        // first event sets the baseline; then one swipe arrives as several scroll steps
        assertEquals(1, c.feed(moved(0, 0), moved(1_000, 800), moved(1_050, 900), moved(1_100, 700)))
    }

    @Test
    fun `a small drag that springs back is not a swipe`() {
        val c = SwipeCounter(setOf("yt"))
        assertEquals(0, c.feed(moved(0, 0), moved(1_000, 600), moved(1_200, -600)))
    }

    @Test
    fun `without an index, going back and forward again is not a new video`() {
        val c = SwipeCounter(setOf("yt"))
        val swipes = c.feed(
            moved(0, 0),
            moved(1_000, 2_400), // next
            moved(2_000, 2_400), // next
            moved(3_000, -2_400), // back
            moved(4_000, 2_400), // forward to one already seen
            moved(5_000, 2_400), // a new one
        )
        assertEquals(3, swipes)
    }

    @Test
    fun `with no index or distance, a new video filling the screen counts`() {
        val c = SwipeCounter(setOf("yt"))
        fun page(at: Long, id: Long) = ScrollSignal("yt", at, "shorts", -1, 1f, pageId = id)
        assertEquals(2, c.feed(page(0, 1), page(1_000, 1), page(2_000, 2), page(2_100, 2), page(3_000, 3)))
    }
}
