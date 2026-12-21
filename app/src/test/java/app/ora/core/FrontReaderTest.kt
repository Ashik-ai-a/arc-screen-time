package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrontReaderTest {

    private val homes = setOf("launcher", "arc")
    private val passing = setOf("systemui")

    private fun r(pkg: String, at: Long) = UsageEvent(pkg, at, UsageEvent.Kind.RESUMED)
    private fun p(pkg: String, at: Long) = UsageEvent(pkg, at, UsageEvent.Kind.PAUSED)
    private fun read(now: Long, vararg e: UsageEvent) = FrontReader.read(e.toList(), now, homes, passing)

    @Test
    fun `an app that just opened is in front at once`() {
        assertEquals(Front("insta", 10_000), read(10_100, p("launcher", 9_990), r("insta", 10_000)))
    }

    @Test
    fun `going home is believed after a moment, without waiting for another app`() {
        val e = arrayOf(r("insta", 0), p("insta", 60_000), r("launcher", 60_050))
        assertEquals("insta", read(60_300, *e)?.pkg) // a blink so far
        assertEquals(Front(null, 60_050), read(61_000, *e))
    }

    @Test
    fun `a phone that never logs the home screen still lets the app go`() {
        val e = arrayOf(r("insta", 0), p("insta", 60_000))
        assertEquals("insta", read(60_500, *e)?.pkg)
        assertEquals(Front(null, 60_000), read(62_000, *e))
    }

    @Test
    fun `a launcher blink while the shade closes keeps the app`() {
        assertEquals("yt", read(5_000, r("yt", 0), r("launcher", 4_000), r("yt", 4_200))?.pkg)
    }

    @Test
    fun `the notification shade does not count as leaving`() {
        assertEquals("yt", read(9_000, r("yt", 0), r("systemui", 3_000))?.pkg)
    }

    @Test
    fun `an in-app screen change is the same visit`() {
        assertEquals(Front("insta", 0), read(9_000, r("insta", 0), p("insta", 5_000), r("insta", 5_300)))
    }

    @Test
    fun `switching apps starts a new visit`() {
        assertEquals(Front("yt", 5_100), read(9_000, r("insta", 0), p("insta", 5_000), r("yt", 5_100)))
    }

    @Test
    fun `opening ARC counts as no app`() {
        assertNull(read(9_000, r("insta", 0), p("insta", 5_000), r("arc", 5_100))?.pkg)
    }

    @Test
    fun `no events says nothing`() = assertNull(read(1_000))
}
