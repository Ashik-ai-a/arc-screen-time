package app.ora.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

data class AppStats(
    val packageName: String,
    val totalMs: Long,
    val sessions: Int,
    val longestMs: Long,
    val firstUsed: Long,
    val lastUsed: Long,
) {
    val averageMs: Long get() = if (sessions == 0) 0 else totalMs / sessions

    companion object {
        fun from(sessions: List<Session>): List<AppStats> =
            sessions.groupBy { it.packageName }
                .map { (pkg, list) ->
                    AppStats(
                        packageName = pkg,
                        totalMs = list.sumOf { it.durationMs },
                        sessions = list.size,
                        longestMs = list.maxOf { it.durationMs },
                        firstUsed = list.minOf { it.start },
                        lastUsed = list.maxOf { it.end },
                    )
                }
                .sortedByDescending { it.totalMs }
    }
}

/** A local calendar day. Not always 24h — DST days are 23h or 25h. */
data class DayWindow(val start: Long, val end: Long) {
    companion object {
        fun of(atMillis: Long, zone: ZoneId): DayWindow {
            val date = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate()
            return DayWindow(
                date.atStartOfDay(zone).toInstant().toEpochMilli(),
                date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            )
        }

        /** Yesterday from midnight up to the current clock time, for fair "so far today" comparisons. */
        fun sameTimeYesterday(now: Long, zone: ZoneId): DayWindow {
            val y = Instant.ofEpochMilli(now).atZone(zone).minusDays(1)
            return DayWindow(y.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(), y.toInstant().toEpochMilli())
        }
    }
}

data class Change(val deltaMs: Long, val percent: Int?) {
    companion object {
        fun between(current: Long, previous: Long): Change = Change(
            deltaMs = current - previous,
            percent = if (previous <= 0) null else ((current - previous) * 100.0 / previous).roundToInt(),
        )
    }
}

object GoalMath {
    fun percent(loggedMs: Long, targetMs: Long): Int =
        if (targetMs <= 0) 0 else minOf(100L, loggedMs * 100 / targetMs).toInt()
}

object Durations {
    /** As short as possible, for the tiny pill beside a camera: "<1m", "42m", "1h05", "2h". */
    fun compact(ms: Long): String {
        if (ms < 60_000) return "<1m"
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "${m}m"
            m == 0L -> "${h}h"
            else -> "${h}h%02d".format(m)
        }
    }

    fun short(ms: Long): String {
        if (ms <= 0) return "0m"
        if (ms < 60_000) return "<1m"
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "${m}m"
            m == 0L -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }
}

data class QuietHours(val from: LocalTime, val to: LocalTime) {
    fun contains(t: LocalTime): Boolean = when {
        from == to -> false
        from < to -> t >= from && t < to
        else -> t >= from || t < to
    }
}

/** First nudge at the threshold, then again each time another threshold's worth has passed. */
class NudgePolicy(private val thresholdMs: Long) {
    fun shouldNudge(sessionMs: Long, alreadySent: Int): Boolean =
        thresholdMs > 0 && sessionMs >= thresholdMs * (alreadySent + 1)
}

data class Reclaimed(val dailyMs: Long, val fourWeeksMs: Long) {
    companion object {
        fun project(baselineDailyMs: Long, recentDailyMs: Long): Reclaimed {
            val daily = (baselineDailyMs - recentDailyMs).coerceAtLeast(0)
            return Reclaimed(daily, daily * 28)
        }
    }
}
