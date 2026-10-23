package app.ora.core

import kotlin.math.abs

object Buckets {
    private const val HOUR = 3_600_000L

    /** Time used in each hour of the day. Hours are counted from [dayStart], so DST days are approximate. */
    fun byHour(sessions: List<Session>, dayStart: Long): LongArray {
        val out = LongArray(24)
        for (h in 0 until 24) {
            val a = dayStart + h * HOUR
            out[h] = sessions.clipTo(a, a + HOUR).sumOf { it.durationMs }
        }
        return out
    }

    fun byDay(sessions: List<Session>, days: List<DayWindow>): List<Long> =
        days.map { d -> sessions.clipTo(d.start, d.end).sumOf { it.durationMs } }
}

object Patterns {
    fun quickChecks(sessions: List<Session>): Int = sessions.count { it.durationMs < 60_000 }
}

/** Everything the insight rules are allowed to look at. Built by the caller from real data only. */
data class DailyFacts(
    val watchedLabel: String,
    val watchedToday: Long,
    val watchedSameTimeYesterday: Long,
    val longestSession: Session?,
    val longestStartLabel: String,
    val lateNightLastNight: Long,
    val quickChecksToday: Int,
)

/**
 * Plain observations, never verdicts. Each rule has a floor so we don't narrate noise,
 * and the home screen only ever shows the first two.
 */
object Insights {
    private const val MIN = 60_000L

    fun daily(f: DailyFacts): List<String> = buildList {
        val delta = f.watchedToday - f.watchedSameTimeYesterday
        if (f.watchedSameTimeYesterday > 0 && abs(delta) >= 10 * MIN) {
            val word = if (delta < 0) "less" else "more"
            add("${Durations.short(abs(delta))} $word on ${f.watchedLabel} than yesterday by this time.")
        }
        f.longestSession?.takeIf { it.durationMs >= 20 * MIN }?.let {
            add("Your longest stretch today was ${Durations.short(it.durationMs)} in ${it.packageName}, from ${f.longestStartLabel}.")
        }
        if (f.lateNightLastNight >= 15 * MIN) {
            add("${Durations.short(f.lateNightLastNight)} on your phone after 11 PM last night.")
        }
        if (f.quickChecksToday >= 25) {
            add("${f.quickChecksToday} quick checks today — app visits under a minute.")
        }
    }.take(2)
}
