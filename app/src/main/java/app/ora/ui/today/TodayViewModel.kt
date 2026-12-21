package app.ora.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ora.AppGraph
import app.ora.core.Category
import app.ora.core.Change
import app.ora.core.DailyFacts
import app.ora.core.DayWindow
import app.ora.core.Insights
import app.ora.core.Patterns
import app.ora.core.Session
import app.ora.tracking.ShortVideo
import app.ora.ui.Formats
import app.ora.ui.GoalRow
import app.ora.ui.Report
import app.ora.ui.goalRows
import app.ora.ui.watchedLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

class TodayViewModel(private val g: AppGraph) : ViewModel() {

    data class State(
        val loading: Boolean = true,
        val access: Boolean = true,
        val paused: Boolean = false,
        val now: Long = System.currentTimeMillis(),
        val report: Report = Report.Empty,
        val vsYesterday: Change? = null,
        val watched: Set<Category> = emptySet(),
        val insights: List<String> = emptyList(),
        val goals: List<GoalRow> = emptyList(),
        val longest: Session? = null,
        val shortVideos: Int? = null,
        val limits: List<LimitRow> = emptyList(),
    )

    /** One app with a daily limit, as it stands today. */
    data class LimitRow(val pkg: String, val label: String, val usedMs: Long, val limitMs: Long, val extraMin: Int, val rupees: Int)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val since = System.currentTimeMillis() - 8 * DAY
            combine(g.db.growth().goals(), g.db.growth().logsSince(since)) { goals, logs ->
                goalRows(goals, logs, System.currentTimeMillis())
            }.collect { rows -> _state.update { it.copy(goals = rows) } }
        }
    }

    fun refresh(formats: Formats) = viewModelScope.launch {
        val settings = g.settings.now()
        val now = System.currentTimeMillis()
        if (settings.paused) {
            _state.update { it.copy(loading = false, paused = true, now = now) }
            return@launch
        }
        if (!g.usage.hasAccess()) {
            _state.update { it.copy(loading = false, paused = false, access = false, now = now) }
            return@launch
        }

        val zone = ZoneId.systemDefault()
        val day = DayWindow.of(now, zone)
        val overrides = g.usage.overridesNow()

        val today = g.usage.sessions(day.start, now)
        val yWindow = DayWindow.sameTimeYesterday(now, zone)
        val yesterday = g.usage.sessions(yWindow.start, yWindow.end)

        val report = Report.build(today, g, overrides)
        val yReport = Report.build(yesterday, g, overrides)
        val longest = today.maxByOrNull { it.durationMs }

        // "Last night" = 11 PM to 5 AM. Only talk about it once it's over.
        val lateNight = if (now > day.start + 5 * HOUR) {
            g.usage.sessions(day.start - HOUR, day.start + 5 * HOUR).sumOf { it.durationMs }
        } else {
            0L
        }

        val insights = Insights.daily(
            DailyFacts(
                watchedLabel = watchedLabel(settings.watched),
                watchedToday = report.msIn(settings.watched),
                watchedSameTimeYesterday = yReport.msIn(settings.watched),
                longestSession = longest?.copy(packageName = g.apps.label(longest.packageName)),
                longestStartLabel = longest?.let { formats.time(it.start) } ?: "",
                lateNightLastNight = lateNight,
                quickChecksToday = Patterns.quickChecks(today),
            ),
        )

        // Each limit against today's use, with any extra time taken.
        val limits = if (settings.limitsActive) {
            val unlocks = g.db.unlocks().from(day.start).groupBy { it.packageName }
            settings.limits.map { (pkg, min) ->
                val taken = unlocks[pkg].orEmpty()
                LimitRow(
                    pkg, g.apps.label(pkg),
                    usedMs = report.apps.firstOrNull { it.pkg == pkg }?.stats?.totalMs ?: 0L,
                    limitMs = min * 60_000L,
                    extraMin = taken.sumOf { it.minutes },
                    rupees = taken.sumOf { it.rupees },
                )
            }.sortedByDescending { it.usedMs.toFloat() / it.limitMs }
        } else {
            emptyList()
        }

        _state.update {
            it.copy(
                loading = false,
                limits = limits,
                access = true,
                paused = false,
                now = now,
                report = report,
                vsYesterday = if (yesterday.isEmpty()) null else Change.between(report.total, yReport.total),
                watched = settings.watched,
                insights = insights,
                longest = longest,
                shortVideos = if (ShortVideo.counterEnabled(g.app)) g.db.swipes().count(day.start, now + 1) else null,
            )
        }
    }

    fun resume(formats: Formats) = viewModelScope.launch {
        g.settings.update { it.copy(paused = false) }
        refresh(formats)
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
