package app.ora.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ora.AppGraph
import app.ora.core.Buckets
import app.ora.core.Category
import app.ora.core.Change
import app.ora.core.DayWindow
import app.ora.core.Patterns
import app.ora.core.Period
import app.ora.core.PeriodKind
import app.ora.core.Periods
import app.ora.core.clipTo
import app.ora.ui.Report
import app.ora.ui.firstDayOfWeek
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class AnalyticsViewModel(private val g: AppGraph) : ViewModel() {

    data class State(
        val loading: Boolean = true,
        val access: Boolean = true,
        val kind: PeriodKind = PeriodKind.DAY,
        val offset: Int = 0,
        val period: Period? = null,
        val report: Report = Report.Empty,
        val change: Change? = null,
        val categoryChange: Map<Category, Change> = emptyMap(),
        val bars: List<Long> = emptyList(),
        val barStarts: List<Long> = emptyList(),
        val highlight: Int = -1,
        val daysWithData: Int = 0,
        val quickChecks: Int = 0,
        val lateNight: Long = 0,
        val busiestHour: Int? = null,
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun select(kind: PeriodKind) {
        _state.update { it.copy(kind = kind, offset = 0) }
        refresh()
    }

    fun step(by: Int) {
        val next = (_state.value.offset + by).coerceAtMost(0)
        _state.update { it.copy(offset = next) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            if (!g.usage.hasAccess()) {
                _state.update { it.copy(loading = false, access = false) }
                return@launch
            }
            val s = _state.value
            val zone = ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            val p = Periods.of(s.kind, s.offset, now, zone, firstDayOfWeek())
            val overrides = g.usage.overridesNow()

            val sessions = g.usage.sessions(p.start, p.end)
            val before = g.usage.sessions(p.comparison.start, p.comparison.end)
            val report = Report.build(sessions, g, overrides)
            val prev = Report.build(before, g, overrides)

            val (bars, starts) = when (s.kind) {
                PeriodKind.DAY -> Buckets.byHour(sessions, p.start).toList() to (0 until 24).map { p.start + it * HOUR }
                else -> {
                    val all = fullPeriodDays(p, zone)
                    Buckets.byDay(sessions, all) to all.map { it.start }
                }
            }
            val todayIndex = starts.indexOfLast { it <= now }

            val catChange = Category.entries.associateWith { c ->
                Change.between(report.msIn(setOf(c)), prev.msIn(setOf(c)))
            }.filterValues { it.deltaMs != 0L }

            val lateNight = p.days.sumOf { d ->
                // 11 PM to 5 AM, attributed to the day the night started on.
                sessions.clipTo(d.start + 23 * HOUR, d.start + 29 * HOUR).sumOf { it.durationMs }
            }
            val hours = Buckets.byHour(sessions.map { it.alignedToDay(zone) }, 0)
            val busiest = hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0 }

            _state.update {
                it.copy(
                    loading = false,
                    access = true,
                    period = p,
                    report = report,
                    change = if (before.isEmpty()) null else Change.between(report.total, prev.total),
                    categoryChange = if (before.isEmpty()) emptyMap() else catChange,
                    bars = bars,
                    barStarts = starts,
                    highlight = if (p.inProgress && s.kind != PeriodKind.DAY) todayIndex else -1,
                    daysWithData = p.days.count { d -> sessions.any { x -> x.end > d.start && x.start < d.end } },
                    quickChecks = Patterns.quickChecks(sessions),
                    lateNight = lateNight,
                    busiestHour = busiest,
                )
            }
        }
    }

    // A week chart always shows seven slots, even if some days haven't happened yet.
    private fun fullPeriodDays(p: Period, zone: ZoneId): List<DayWindow> {
        val out = ArrayList<DayWindow>()
        var d = DayWindow.of(p.start, zone)
        val end = when (p.kind) {
            PeriodKind.WEEK -> Instant.ofEpochMilli(p.start).atZone(zone).plusWeeks(1).toInstant().toEpochMilli()
            else -> Instant.ofEpochMilli(p.start).atZone(zone).plusMonths(1).toInstant().toEpochMilli()
        }
        while (d.start < end) {
            out += d
            d = DayWindow.of(d.end, zone)
        }
        return out
    }

    private fun app.ora.core.Session.alignedToDay(zone: ZoneId): app.ora.core.Session {
        // Shift a session so its time-of-day sits on a single 0..24h axis, for "busiest hour" across many days.
        val dayStart = DayWindow.of(start, zone).start
        return copy(start = start - dayStart, end = end - dayStart)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
