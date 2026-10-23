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
}
