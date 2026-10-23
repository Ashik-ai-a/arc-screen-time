package app.ora.core

import app.ora.core.UsageEvent.Kind.PAUSED
import app.ora.core.UsageEvent.Kind.RESUMED
import app.ora.core.UsageEvent.Kind.SCREEN_OFF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionBuilderTest {

    private val min = 60_000L
    private fun ev(pkg: String, at: Long, kind: UsageEvent.Kind) = UsageEvent(pkg, at, kind)
    private fun build(vararg events: UsageEvent, from: Long = 0, to: Long = 100 * min) =
        SessionBuilder().build(events.toList(), from, to)

    @Test
    fun `resume then pause makes one session`() {
        val s = build(ev("ig", 1 * min, RESUMED), ev("ig", 11 * min, PAUSED))
        assertEquals(listOf(Session("ig", 1 * min, 11 * min)), s)
    }

    @Test
    fun `switching apps closes the previous session at the switch time`() {
        val s = build(
            ev("ig", 0, RESUMED),
            ev("yt", 5 * min, RESUMED),
            ev("ig", 5 * min + 200, PAUSED), // pause often lands just after the next resume
            ev("yt", 9 * min, PAUSED),
        )
        assertEquals(listOf(Session("ig", 0, 5 * min), Session("yt", 5 * min, 9 * min)), s)
    }

    @Test
    fun `screen off ends whatever is open`() {
        val s = build(ev("ig", 0, RESUMED), ev("", 7 * min, SCREEN_OFF))
        assertEquals(listOf(Session("ig", 0, 7 * min)), s)
    }

    @Test
    fun `activity hop inside the same app stays one session`() {
        val s = build(
            ev("ig", 0, RESUMED),
            ev("ig", 3 * min, PAUSED),
            ev("ig", 3 * min + 800, RESUMED),
            ev("ig", 6 * min, PAUSED),
        )
        assertEquals(listOf(Session("ig", 0, 6 * min)), s)
    }

    @Test
    fun `reopening the same app after a real gap is a new session`() {
        val s = build(
            ev("ig", 0, RESUMED),
            ev("ig", 3 * min, PAUSED),
            ev("ig", 4 * min, RESUMED),
            ev("ig", 6 * min, PAUSED),
        )
        assertEquals(2, s.size)
    }

    @Test
    fun `app already open when the window starts is clipped to the window`() {
        val s = build(ev("ig", 12 * min, PAUSED), from = 10 * min)
        assertEquals(listOf(Session("ig", 10 * min, 12 * min)), s)
    }

    @Test
    fun `app still open at the end is cut at the window end and marked ongoing`() {
        val s = build(ev("ig", 90 * min, RESUMED), to = 95 * min)
        assertEquals(1, s.size)
        assertEquals(95 * min, s[0].end)
        assertTrue(s[0].ongoing)
    }

    @Test
    fun `ignored packages never produce sessions`() {
        val s = SessionBuilder(ignored = setOf("launcher")).build(
            listOf(ev("launcher", 0, RESUMED), ev("launcher", 5 * min, PAUSED)), 0, 10 * min,
        )
        assertTrue(s.isEmpty())
    }

    // Seen on a Pixel image: collapsing the notification shade makes the launcher blink
    // RESUMED/PAUSED while the app underneath never pauses.
    @Test
    fun `a launcher blink over an app does not end the app's session`() {
        val s = SessionBuilder(ignored = setOf("launcher")).build(
            listOf(
                ev("yt", 0, RESUMED),
                ev("launcher", 75_000, RESUMED),
                ev("launcher", 75_000, PAUSED),
                ev("yt", 136_000, PAUSED),
                ev("launcher", 136_000, RESUMED),
            ),
            0, 10 * min,
        )
        assertEquals(listOf(Session("yt", 0, 136_000)), s)
    }

    @Test
    fun `going home still ends the session when the app pauses`() {
        val s = SessionBuilder(ignored = setOf("launcher")).build(
            listOf(ev("yt", 0, RESUMED), ev("launcher", 60_000, RESUMED), ev("yt", 60_100, PAUSED)),
            0, 10 * min,
        )
        assertEquals(listOf(Session("yt", 0, 60_100)), s)
    }

    @Test
    fun `events are handled even if they arrive out of order`() {
        val s = build(ev("ig", 11 * min, PAUSED), ev("ig", 1 * min, RESUMED), from = 0)
        assertEquals(listOf(Session("ig", 1 * min, 11 * min)), s)
    }
}
