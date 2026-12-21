package app.ora.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveItemsTest {

    private fun n(
        ongoing: Boolean = true,
        fgs: Boolean = false,
        category: String? = null,
        media: Boolean = false,
        chrono: Boolean = false,
        promoted: Boolean = false,
    ) = NoticeShape(ongoing, fgs, category, media, chrono, promoted)

    @Test
    fun `playing music takes the island`() = assertTrue(LiveItems.isLive(n(media = true)))

    @Test
    fun `calls, navigation and timers take the island`() {
        assertTrue(LiveItems.isLive(n(category = "call")))
        assertTrue(LiveItems.isLive(n(category = "navigation")))
        assertTrue(LiveItems.isLive(n(chrono = true)))
    }

    @Test
    fun `an Android 16 Live Update always does`() = assertTrue(LiveItems.isLive(n(ongoing = false, promoted = true)))

    @Test
    fun `a paused song's leftover card does not`() = assertFalse(LiveItems.isLive(n(ongoing = false, media = true)))

    @Test
    fun `an ordinary ongoing notification does not`() {
        assertFalse(LiveItems.isLive(n(category = "service")))
        assertFalse(LiveItems.isLive(n()))
    }

    @Test
    fun `a message does not`() = assertFalse(LiveItems.isLive(n(ongoing = false, category = "msg")))
}
