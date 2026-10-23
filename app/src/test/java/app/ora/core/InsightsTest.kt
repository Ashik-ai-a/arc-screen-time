package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {

    private val min = 60_000L
    private val hour = 60 * min

    @Test
    fun `hourly buckets split a session across the hour line`() {
        val b = Buckets.byHour(listOf(Session("ig", 9 * hour + 50 * min, 10 * hour + 20 * min)), dayStart = 0)
        assertEquals(10 * min, b[9])
        assertEquals(20 * min, b[10])
        assertEquals(24, b.size)
    }

    @Test
    fun `daily buckets follow the given day windows`() {
        val days = listOf(DayWindow(0, 24 * hour), DayWindow(24 * hour, 48 * hour))
        val b = Buckets.byDay(listOf(Session("ig", 23 * hour, 25 * hour)), days)
        assertEquals(listOf(hour, hour), b)
    }

    @Test
    fun `quick checks are sessions under a minute`() {
        val s = listOf(Session("a", 0, 30_000), Session("b", min, min + 59_000), Session("c", 3 * min, 5 * min))
        assertEquals(2, Patterns.quickChecks(s))
    }

    @Test
    fun `small differences do not produce an insight`() {
        val out = Insights.daily(facts(watchedToday = 62 * min, watchedSameTimeYesterday = 65 * min))
        assertTrue(out.none { it.contains("yesterday") })
    }

    @Test
    fun `a clear drop is reported with the comparison it is based on`() {
        val out = Insights.daily(facts(watchedToday = 40 * min, watchedSameTimeYesterday = 75 * min))
        assertEquals("35m less on social and video than yesterday by this time.", out.first())
    }

    @Test
    fun `no comparison when yesterday has no data`() {
        val out = Insights.daily(facts(watchedToday = 40 * min, watchedSameTimeYesterday = 0))
        assertTrue(out.none { it.contains("yesterday") })
    }

    @Test
    fun `at most two insights so the home screen stays calm`() {
        val out = Insights.daily(
            facts(
                watchedToday = 10 * min, watchedSameTimeYesterday = 90 * min,
                longest = Session("Instagram", 0, 45 * min), lateNightLastNight = 50 * min, quickChecks = 40,
            ),
        )
        assertEquals(2, out.size)
    }

    private fun facts(
        watchedToday: Long = 0,
        watchedSameTimeYesterday: Long = 0,
        longest: Session? = null,
        lateNightLastNight: Long = 0,
        quickChecks: Int = 0,
    ) = DailyFacts(
        watchedLabel = "social and video",
        watchedToday = watchedToday,
        watchedSameTimeYesterday = watchedSameTimeYesterday,
        longestSession = longest,
        longestStartLabel = "10:14 PM",
        lateNightLastNight = lateNightLastNight,
        quickChecksToday = quickChecks,
    )
}
