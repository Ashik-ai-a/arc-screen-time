package app.ora.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class PeriodKind { DAY, WEEK, MONTH }

data class Window(val start: Long, val end: Long)

data class Period(
    val kind: PeriodKind,
    val start: Long,
    val end: Long,
    val inProgress: Boolean,
    val days: List<DayWindow>,
    val comparison: Window,
)

/**
 * Calendar periods and what they should be compared with. An unfinished period is only ever
 * compared with the same amount of the previous one — "Thursday 3 PM so far" against
 * "last Thursday 3 PM so far", never against a whole week.
 */
object Periods {
    fun of(kind: PeriodKind, offset: Int, now: Long, zone: ZoneId, firstDay: DayOfWeek): Period {
        val nowZ = Instant.ofEpochMilli(now).atZone(zone)
        val today = nowZ.toLocalDate()
        val first: LocalDate = when (kind) {
            PeriodKind.DAY -> today.plusDays(offset.toLong())
            PeriodKind.WEEK -> today.with(TemporalAdjusters.previousOrSame(firstDay)).plusWeeks(offset.toLong())
            PeriodKind.MONTH -> today.withDayOfMonth(1).plusMonths(offset.toLong())
        }
        val next = step(kind, first, 1)
        val prev = step(kind, first, -1)

        val start = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val fullEnd = next.atStartOfDay(zone).toInstant().toEpochMilli()
        val inProgress = now < fullEnd
        val end = minOf(now, fullEnd)

        val comparisonEnd = if (inProgress) {
            when (kind) {
                PeriodKind.DAY -> nowZ.minusDays(1)
                PeriodKind.WEEK -> nowZ.minusWeeks(1)
                PeriodKind.MONTH -> nowZ.minusMonths(1)
            }.toInstant().toEpochMilli()
        } else {
            start
        }

        val lastDay = minOf(next, today.plusDays(1))
        val days = generateSequence(first) { it.plusDays(1) }
            .takeWhile { it < lastDay }
            .map { DayWindow(it.atStartOfDay(zone).toInstant().toEpochMilli(), it.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) }
            .toList()

        return Period(
            kind = kind,
            start = start,
            end = end,
            inProgress = inProgress,
            days = days,
            comparison = Window(prev.atStartOfDay(zone).toInstant().toEpochMilli(), comparisonEnd),
        )
    }

    private fun step(kind: PeriodKind, d: LocalDate, n: Long): LocalDate = when (kind) {
        PeriodKind.DAY -> d.plusDays(n)
        PeriodKind.WEEK -> d.plusWeeks(n)
        PeriodKind.MONTH -> d.plusMonths(n)
    }
}
