package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ArcMarkTest {

    private fun min(m: Long) = m * 60_000L

    @Test
    fun `the dot starts at twelve o'clock`() {
        assertEquals(0f, ArcMark.sweep(0), 0f)
        assertEquals(0f, ArcMark.sweep(59_000), 0f) // under a minute: not moved yet
    }

    @Test
    fun `each minute moves the dot six degrees`() {
        assertEquals(6f, ArcMark.sweep(min(1)), 0f)
        assertEquals(90f, ArcMark.sweep(min(15)), 0f)
        assertEquals(354f, ArcMark.sweep(min(59) + 59_000), 0f)
    }

    @Test
    fun `an hour is one lap and the dot starts over`() {
        assertEquals(0, ArcMark.laps(min(59)))
        assertEquals(1, ArcMark.laps(min(60)))
        assertEquals(0f, ArcMark.sweep(min(60)), 0f)
        assertEquals(30f, ArcMark.sweep(min(125)), 0f)
        assertEquals(2, ArcMark.laps(min(125)))
    }

    @Test
    fun `a clock that jumped backwards never draws a negative arc`() {
        assertEquals(0f, ArcMark.sweep(-5_000), 0f)
        assertEquals(0, ArcMark.laps(-5_000))
    }
}
