package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class StatsTest {

    private val min = 60_000L

    @Test
    fun `app stats aggregate sessions per package`() {
        val stats = AppStats.from(
            listOf(
                Session("ig", 0, 10 * min),
                Session("yt", 10 * min, 40 * min),
                Session("ig", 50 * min, 54 * min),
            ),
        )
        val ig = stats.first { it.packageName == "ig" }
        assertEquals(14 * min, ig.totalMs)
        assertEquals(2, ig.sessions)
        assertEquals(7 * min, ig.averageMs)
        assertEquals(10 * min, ig.longestMs)
        assertEquals(0L, ig.firstUsed)
        assertEquals(54 * min, ig.lastUsed)
        // sorted by time spent, biggest first
        assertEquals("yt", stats.first().packageName)
    }

    @Test
    fun `sessions crossing midnight are split at the day boundary`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val day = DayWindow.of(LocalDateTime.of(2026, 3, 10, 12, 0).atZone(zone).toInstant().toEpochMilli(), zone)
        val start = day.start - 20 * min
        val clipped = listOf(Session("ig", start, day.start + 15 * min)).clipTo(day.start, day.end)
        assertEquals(15 * min, clipped.single().durationMs)
    }

    @Test
    fun `day window is 24h on a normal day`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val t = LocalDateTime.of(2026, 3, 10, 9, 30).atZone(zone).toInstant().toEpochMilli()
        val d = DayWindow.of(t, zone)
        assertEquals(24 * 60 * min, d.end - d.start)
    }

    @Test
    fun `day window follows DST so a spring-forward day is 23h`() {
        val zone = ZoneId.of("Europe/London")
        val t = LocalDateTime.of(2026, 3, 29, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val d = DayWindow.of(t, zone)
        assertEquals(23 * 60 * min, d.end - d.start)
    }

    @Test
    fun `change reports absolute and percentage difference`() {
        val c = Change.between(current = 90 * min, previous = 120 * min)
        assertEquals(-30 * min, c.deltaMs)
        assertEquals(-25, c.percent)
    }

    @Test
    fun `no percentage when there is nothing to compare against`() {
        val c = Change.between(current = 30 * min, previous = 0)
        assertEquals(30 * min, c.deltaMs)
        assertNull(c.percent)
    }

    @Test
    fun `same time yesterday window ends at the same clock time`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = LocalDateTime.of(2026, 3, 10, 14, 45).atZone(zone).toInstant().toEpochMilli()
        val w = DayWindow.sameTimeYesterday(now, zone)
        val endLocal = java.time.Instant.ofEpochMilli(w.end).atZone(zone).toLocalDateTime()
        assertEquals(LocalDateTime.of(2026, 3, 9, 14, 45), endLocal)
        assertEquals(LocalDateTime.of(2026, 3, 9, 0, 0), java.time.Instant.ofEpochMilli(w.start).atZone(zone).toLocalDateTime())
    }

    @Test
    fun `goal progress is a plain ratio rounded down`() {
        assertEquals(79, GoalMath.percent(loggedMs = 95 * min, targetMs = 120 * min))
        assertEquals(100, GoalMath.percent(loggedMs = 150 * min, targetMs = 120 * min))
        assertEquals(0, GoalMath.percent(loggedMs = 10 * min, targetMs = 0))
    }

    @Test
    fun `durations read like a person wrote them`() {
        assertEquals("5h 24m", Durations.short(5 * 60 * min + 24 * min))
        assertEquals("49m", Durations.short(49 * min + 20_000))
        assertEquals("2h", Durations.short(120 * min))
        assertEquals("<1m", Durations.short(25_000))
        assertEquals("0m", Durations.short(0))
    }

    @Test
    fun `quiet hours can wrap past midnight`() {
        val q = QuietHours(LocalTime.of(22, 30), LocalTime.of(7, 0))
        assertEquals(true, q.contains(LocalTime.of(23, 0)))
        assertEquals(true, q.contains(LocalTime.of(6, 59)))
        assertEquals(false, q.contains(LocalTime.of(7, 0)))
        assertEquals(false, q.contains(LocalTime.of(15, 0)))
    }

    @Test
    fun `nudge fires once per threshold step, not every tick`() {
        val p = NudgePolicy(thresholdMs = 20 * min)
        assertEquals(false, p.shouldNudge(sessionMs = 19 * min, alreadySent = 0))
        assertEquals(true, p.shouldNudge(sessionMs = 20 * min, alreadySent = 0))
        assertEquals(false, p.shouldNudge(sessionMs = 25 * min, alreadySent = 1))
        assertEquals(true, p.shouldNudge(sessionMs = 40 * min, alreadySent = 1))
    }

    @Test
    fun `time reclaimed projects four weeks from a daily difference`() {
        val r = Reclaimed.project(baselineDailyMs = 120 * min, recentDailyMs = 90 * min)
        assertEquals(30 * min, r.dailyMs)
        assertEquals(14 * 60 * min, r.fourWeeksMs)
    }

    @Test
    fun `no reclaimed time when usage went up`() {
        val r = Reclaimed.project(baselineDailyMs = 60 * min, recentDailyMs = 90 * min)
        assertEquals(0L, r.dailyMs)
    }
}
