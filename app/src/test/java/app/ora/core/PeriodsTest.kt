package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class PeriodsTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()

    // Thursday 22 Oct 2026, 3 PM
    private val now = at(2026, 10, 22, 15)

    @Test
    fun `current week runs from the first day of the week up to now`() {
        val p = Periods.of(PeriodKind.WEEK, offset = 0, now = now, zone = zone, firstDay = DayOfWeek.MONDAY)
        assertEquals(LocalDateTime.of(2026, 10, 19, 0, 0), local(p.start))
        assertEquals(now, p.end)
        assertTrue(p.inProgress)
        assertEquals(4, p.days.size)
    }

    @Test
    fun `an unfinished week is compared with the same point last week`() {
        val p = Periods.of(PeriodKind.WEEK, 0, now, zone, DayOfWeek.MONDAY)
        val c = p.comparison
        assertEquals(LocalDateTime.of(2026, 10, 12, 0, 0), local(c.start))
        assertEquals(LocalDateTime.of(2026, 10, 15, 15, 0), local(c.end))
    }

    @Test
    fun `a finished week is compared with the whole week before`() {
        val p = Periods.of(PeriodKind.WEEK, -1, now, zone, DayOfWeek.MONDAY)
        assertFalse(p.inProgress)
        assertEquals(7, p.days.size)
        assertEquals(LocalDateTime.of(2026, 10, 5, 0, 0), local(p.comparison.start))
        assertEquals(LocalDateTime.of(2026, 10, 12, 0, 0), local(p.comparison.end))
    }

    @Test
    fun `month so far compares with the same date last month`() {
        val p = Periods.of(PeriodKind.MONTH, 0, now, zone, DayOfWeek.MONDAY)
        assertEquals(LocalDateTime.of(2026, 10, 1, 0, 0), local(p.start))
        assertEquals(LocalDateTime.of(2026, 9, 1, 0, 0), local(p.comparison.start))
        assertEquals(LocalDateTime.of(2026, 9, 22, 15, 0), local(p.comparison.end))
    }

    @Test
    fun `today is compared with yesterday up to the same time`() {
        val p = Periods.of(PeriodKind.DAY, 0, now, zone, DayOfWeek.MONDAY)
        assertEquals(LocalDateTime.of(2026, 10, 21, 15, 0), local(p.comparison.end))
        assertEquals(1, p.days.size)
    }

    @Test
    fun `week can start on sunday`() {
        val p = Periods.of(PeriodKind.WEEK, 0, now, zone, DayOfWeek.SUNDAY)
        assertEquals(LocalDateTime.of(2026, 10, 18, 0, 0), local(p.start))
    }
}
