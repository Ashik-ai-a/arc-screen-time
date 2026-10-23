package app.ora.ui.growth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ora.AppGraph
import app.ora.core.DayWindow
import app.ora.core.Reclaimed
import app.ora.data.ActivityLog
import app.ora.data.Goal
import app.ora.data.Reflection
import app.ora.data.Settings
import app.ora.ui.GoalRow
import app.ora.ui.Report
import app.ora.ui.goalRows
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

class GrowthViewModel(private val g: AppGraph) : ViewModel() {

    sealed interface ReclaimState {
        data object Loading : ReclaimState
        data object NoAccess : ReclaimState
        data class NotEnoughData(val days: Int) : ReclaimState
        data class Ready(val baselineDaily: Long, val recentDaily: Long, val result: Reclaimed, val label: String) : ReclaimState
    }

    private val start = System.currentTimeMillis()

    val goals: StateFlow<List<GoalRow>> =
        combine(g.db.growth().goals(), g.db.growth().logsSince(start - 8 * DAY)) { goals, logs ->
            goalRows(goals, logs, System.currentTimeMillis())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentLogs: StateFlow<List<ActivityLog>> =
        g.db.growth().logsSince(start - 8 * DAY).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<Settings> = g.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    private val todayStart = MutableStateFlow(DayWindow.of(start, ZoneId.systemDefault()).start)

    @OptIn(ExperimentalCoroutinesApi::class)
    val reflection: StateFlow<Reflection?> =
        todayStart.flatMapLatest { g.db.growth().reflection(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _reclaim = MutableStateFlow<ReclaimState>(ReclaimState.Loading)
    val reclaim = _reclaim.asStateFlow()

    fun refresh() = viewModelScope.launch {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        todayStart.value = DayWindow.of(now, zone).start
        if (!g.usage.hasAccess()) {
            _reclaim.value = ReclaimState.NoAccess
            return@launch
        }
        // Last seven complete days against the seven before them.
        val today = DayWindow.of(now, zone).start
        val mid = DayWindow.of(today - 7 * DAY + HOUR, zone).start
        val first = DayWindow.of(mid - 7 * DAY + HOUR, zone).start
        val sessions = g.usage.sessions(first, today)
        val watched = g.settings.now().watched
        val overrides = g.usage.overridesNow()

        val baseline = sessions.filter { it.start < mid }
        val recent = sessions.filter { it.start >= mid }
        val daysWithData = sessions.map { DayWindow.of(it.start, zone).start }.distinct().size
        if (daysWithData < 12) {
            _reclaim.value = ReclaimState.NotEnoughData(daysWithData)
            return@launch
        }
        val b = Report.build(baseline, g, overrides).msIn(watched) / 7
        val r = Report.build(recent, g, overrides).msIn(watched) / 7
        _reclaim.value = ReclaimState.Ready(b, r, Reclaimed.project(b, r), app.ora.ui.watchedLabel(watched))
    }

    fun addGoal(title: String, weekly: Boolean, minutes: Int, nextAction: String) = viewModelScope.launch {
        g.db.growth().saveGoal(Goal(title = title.trim(), weekly = weekly, targetMinutes = minutes, nextAction = nextAction.trim(), createdAt = System.currentTimeMillis()))
    }

    fun updateGoal(goal: Goal) = viewModelScope.launch { g.db.growth().saveGoal(goal) }

    fun deleteGoal(goal: Goal) = viewModelScope.launch {
        g.db.growth().deleteGoal(goal.id)
        if (settings.value.timerGoalId == goal.id) g.settings.update { it.copy(timerGoalId = null, timerStartedAt = null) }
    }

    fun logTime(goalId: Long, minutes: Int, note: String) = viewModelScope.launch {
        val ms = minutes * 60_000L
        g.db.growth().log(ActivityLog(goalId = goalId, start = System.currentTimeMillis() - ms, durationMs = ms, fromTimer = false, note = note.trim()))
    }

    fun deleteLog(id: Long) = viewModelScope.launch { g.db.growth().deleteLog(id) }

    fun startTimer(goalId: Long) = viewModelScope.launch {
        g.settings.update { it.copy(timerGoalId = goalId, timerStartedAt = System.currentTimeMillis()) }
    }

    fun stopTimer(save: Boolean) = viewModelScope.launch {
        val s = g.settings.now()
        val goalId = s.timerGoalId
        val startedAt = s.timerStartedAt
        g.settings.update { it.copy(timerGoalId = null, timerStartedAt = null) }
        if (save && goalId != null && startedAt != null) {
            val ms = System.currentTimeMillis() - startedAt
            if (ms >= 60_000) g.db.growth().log(ActivityLog(goalId = goalId, start = startedAt, durationMs = ms, fromTimer = true))
        }
    }

    fun saveReflection(wentWell: String, change: String) = viewModelScope.launch {
        g.db.growth().saveReflection(Reflection(todayStart.value, wentWell.trim(), change.trim(), System.currentTimeMillis()))
    }

    fun setReclaimFor(choice: String?) = viewModelScope.launch { g.settings.update { it.copy(reclaimFor = choice) } }

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
