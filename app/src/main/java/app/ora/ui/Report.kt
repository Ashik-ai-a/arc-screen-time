package app.ora.ui

import android.content.Context
import android.text.format.DateFormat
import app.ora.AppGraph
import app.ora.core.AppStats
import app.ora.core.Category
import app.ora.core.GoalMath
import app.ora.core.Periods
import app.ora.core.PeriodKind
import app.ora.core.Session
import app.ora.data.ActivityLog
import app.ora.data.Goal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

data class AppLine(val pkg: String, val label: String, val category: Category, val stats: AppStats)
data class CategoryLine(val category: Category, val ms: Long)

data class Report(
    val sessions: List<Session>,
    val apps: List<AppLine>,
    val categories: List<CategoryLine>,
) {
    val total: Long get() = sessions.sumOf { it.durationMs }
    fun msIn(cats: Set<Category>) = categories.filter { it.category in cats }.sumOf { it.ms }

    companion object {
        val Empty = Report(emptyList(), emptyList(), emptyList())

        // Label and category lookups hit PackageManager; keep them off the main thread.
        suspend fun build(sessions: List<Session>, graph: AppGraph, overrides: Map<String, Category>): Report =
            withContext(Dispatchers.Default) { buildNow(sessions, graph, overrides) }

        private fun buildNow(sessions: List<Session>, graph: AppGraph, overrides: Map<String, Category>): Report {
            val apps = AppStats.from(sessions).map {
                AppLine(it.packageName, graph.apps.label(it.packageName), graph.usage.category(it.packageName, overrides), it)
            }
            val cats = apps.groupBy { it.category }
                .map { (c, list) -> CategoryLine(c, list.sumOf { it.stats.totalMs }) }
                .sortedByDescending { it.ms }
            return Report(sessions, apps, cats)
        }
    }
}

fun firstDayOfWeek(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

fun watchedLabel(watched: Set<Category>): String = when {
    watched.isEmpty() -> "watched apps"
    watched == setOf(Category.SOCIAL, Category.VIDEO) -> "social and video"
    watched.size == 1 -> watched.first().label.lowercase()
    else -> "your watched categories"
}

class Formats(context: Context) {
    private val zone = ZoneId.systemDefault()
    private val time = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a")
    private val day = DateTimeFormatter.ofPattern("EEEE, d MMMM")
    private val shortDay = DateTimeFormatter.ofPattern("d MMM")
    private val weekday = DateTimeFormatter.ofPattern("EEE d MMM")
    private val dow = DateTimeFormatter.ofPattern("EEEEE")
    private val month = DateTimeFormatter.ofPattern("MMMM yyyy")

    private fun z(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    fun time(ms: Long): String = time.format(z(ms))
    fun longDate(ms: Long): String = day.format(z(ms))
    fun shortDate(ms: Long): String = shortDay.format(z(ms))
    fun weekday(ms: Long): String = weekday.format(z(ms))
    fun dayInitial(ms: Long): String = dow.format(z(ms))
    fun dayOfMonth(ms: Long): String = z(ms).dayOfMonth.toString()
    fun month(ms: Long): String = month.format(z(ms))
    fun range(a: Long, b: Long): String = "${time(a)} – ${time(b)}"

    fun greeting(now: Long): String = when (z(now).hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
}

/** Progress for each goal in its own period (today for daily goals, this week for weekly ones). */
data class GoalRow(val goal: Goal, val loggedMs: Long, val percent: Int, val daysHit: Int?, val daysCounted: Int)

fun goalRows(goals: List<Goal>, logs: List<ActivityLog>, now: Long): List<GoalRow> {
    val zone = ZoneId.systemDefault()
    val day = Periods.of(PeriodKind.DAY, 0, now, zone, firstDayOfWeek())
    val week = Periods.of(PeriodKind.WEEK, 0, now, zone, firstDayOfWeek())
    return goals.map { g ->
        val from = if (g.weekly) week.start else day.start
        val logged = logs.filter { it.goalId == g.id && it.start >= from }.sumOf { it.durationMs }
        val target = g.targetMinutes * 60_000L
        // For daily goals: of the last seven days that the goal existed, how many hit the target.
        val days = (0 until 7)
            .map { back -> Periods.of(PeriodKind.DAY, -back, now, zone, firstDayOfWeek()) }
            .filter { it.end > g.createdAt }
        val hit = if (g.weekly) null else days.count { d ->
            logs.filter { it.goalId == g.id && it.start >= d.start && it.start < d.end }.sumOf { it.durationMs } >= target
        }
        GoalRow(g, logged, GoalMath.percent(logged, target), hit, days.size)
    }
}
