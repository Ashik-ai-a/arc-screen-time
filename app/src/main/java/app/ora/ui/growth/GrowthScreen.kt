package app.ora.ui.growth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.core.Durations
import app.ora.data.Goal
import app.ora.ui.Eyebrow
import app.ora.ui.Formats
import app.ora.ui.GoalRow
import app.ora.ui.Hairline
import app.ora.ui.ListRow
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.PrimaryButton
import app.ora.ui.ProgressLine
import app.ora.ui.QuietButton
import app.ora.ui.Section
import app.ora.ui.Segmented
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.delay

private val reclaimChoices = listOf("Study", "Read", "Exercise", "Practise a skill", "A project", "Rest", "Family & friends")

@Composable
fun GrowthScreen(vm: GrowthViewModel) {
    val context = LocalContext.current
    val f = remember { Formats(context) }
    val goals by vm.goals.collectAsStateWithLifecycle()
    val logs by vm.recentLogs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val reflection by vm.reflection.collectAsStateWithLifecycle()
    val reclaim by vm.reclaim.collectAsStateWithLifecycle()

    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Goal?>(null) }
    var logging by remember { mutableStateOf<Goal?>(null) }

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 28.dp, bottom = 32.dp),
    ) {
        Text("Growth", style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
        Text("What you want to make time for, in your own words.", style = Type.body, color = Ora.colors.muted)

        settings.timerGoalId?.let { id ->
            val goal = goals.firstOrNull { it.goal.id == id }?.goal
            val started = settings.timerStartedAt
            if (goal != null && started != null) RunningTimer(goal, started, onStop = { vm.stopTimer(true) }, onDiscard = { vm.stopTimer(false) })
        }

        Section("Goals", trailing = { QuietButton("New goal", { adding = true }, color = Ora.colors.accent) }) {
            if (goals.isEmpty()) {
                Note("No goals yet. Try something small and specific — “Read for 20 minutes a day” works better than “Read more”.")
            }
            goals.forEach { row ->
                GoalBlock(
                    row,
                    timerRunning = settings.timerGoalId != null,
                    onStart = { vm.startTimer(row.goal.id) },
                    onLog = { logging = row.goal },
                    onEdit = { editing = row.goal },
                )
                Hairline()
            }
        }

        if (logs.isNotEmpty()) {
            Section("Recently logged") {
                logs.take(8).forEach { l ->
                    val title = goals.firstOrNull { it.goal.id == l.goalId }?.goal?.title ?: "Goal"
                    ListRow(
                        title = title,
                        subtitle = "${f.weekday(l.start)} · ${if (l.fromTimer) "timer" else "added by hand"}" + if (l.note.isNotBlank()) " · ${l.note}" else "",
                        value = Durations.short(l.durationMs),
                    )
                }
                Note("Logged time is what you tell ORA. It isn't checked against app usage.", Modifier.padding(top = 6.dp))
            }
        }

        ReclaimSection(reclaim, settings.reclaimFor, vm::setReclaimFor)

        ReflectionSection(
            wentWell = reflection?.wentWell ?: "",
            change = reflection?.changeTomorrow ?: "",
            saved = reflection != null,
            onSave = vm::saveReflection,
        )
    }

    if (adding) GoalDialog(null, onDismiss = { adding = false }) { t, w, m, n -> vm.addGoal(t, w, m, n); adding = false }
    editing?.let { g ->
        GoalDialog(
            g,
            onDismiss = { editing = null },
            onDelete = { vm.deleteGoal(g); editing = null },
        ) { t, w, m, n -> vm.updateGoal(g.copy(title = t, weekly = w, targetMinutes = m, nextAction = n)); editing = null }
    }
    logging?.let { g -> LogDialog(g, onDismiss = { logging = null }) { m, n -> vm.logTime(g.id, m, n); logging = null } }
}

@Composable
private fun GoalBlock(row: GoalRow, timerRunning: Boolean, onStart: () -> Unit, onLog: () -> Unit, onEdit: () -> Unit) {
    val g = row.goal
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.title, style = Type.bodyStrong, color = Ora.colors.ink, modifier = Modifier.weight(1f))
            Text("${row.percent}%", style = Type.number, color = Ora.colors.ink)
        }
        Spacer(Modifier.height(8.dp))
        ProgressLine(row.percent / 100f)
        Spacer(Modifier.height(6.dp))
        Text(
            "${Durations.short(row.loggedMs)} of ${Durations.short(g.targetMinutes * 60_000L)} ${if (g.weekly) "this week" else "today"}" +
                (row.daysHit?.let { if (row.daysCounted > 1) " · reached on $it of the last ${row.daysCounted} days" else null } ?: ""),
            style = Type.small,
            color = Ora.colors.muted,
        )
        if (g.nextAction.isNotBlank()) Text("Next: ${g.nextAction}", style = Type.small, color = Ora.colors.ink, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!timerRunning) QuietButton("Start timer", onStart, color = Ora.colors.accent)
            QuietButton("Add time", onLog, color = Ora.colors.accent)
            Spacer(Modifier.weight(1f))
            QuietButton("Edit", onEdit, color = Ora.colors.muted)
        }
    }
}

@Composable
private fun RunningTimer(goal: Goal, startedAt: Long, onStop: () -> Unit, onDiscard: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val elapsed = (now - startedAt).coerceAtLeast(0)
    val h = elapsed / 3_600_000
    val m = (elapsed / 60_000) % 60
    val s = (elapsed / 1_000) % 60
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        Eyebrow("Timer · ${goal.title}", color = Ora.colors.accent)
        Text(if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s), style = Type.hero, color = Ora.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Stop and save", onStop, Modifier.weight(1f))
            QuietButton("Discard", onDiscard, color = Ora.colors.muted)
        }
        Note("Keeps running if you leave ORA. Sessions under a minute aren't saved.", Modifier.padding(top = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReclaimSection(state: GrowthViewModel.ReclaimState, choice: String?, onChoose: (String?) -> Unit) {
    Section("Time reclaimed") {
        when (state) {
            GrowthViewModel.ReclaimState.Loading -> Note("Working it out…")
            GrowthViewModel.ReclaimState.NoAccess -> Note("Needs usage access to compare your weeks.")
            is GrowthViewModel.ReclaimState.NotEnoughData -> Note(
                "This compares your last seven days with the seven before. It needs about two weeks of history — ORA has ${state.days} complete ${if (state.days == 1) "day" else "days"} so far.",
            )
            is GrowthViewModel.ReclaimState.Ready -> {
                if (state.result.dailyMs < 60_000) {
                    Text(
                        "Your time on ${state.label} wasn't lower than the week before (${Durations.short(state.recentDaily)} a day vs ${Durations.short(state.baselineDaily)}). Nothing to project this week.",
                        style = Type.body,
                        color = Ora.colors.ink,
                    )
                } else {
                    Text(
                        "About ${Durations.short(state.result.dailyMs)} a day less on ${state.label} than the week before.",
                        style = Type.body,
                        color = Ora.colors.ink,
                    )
                    Text(
                        "If that held for four weeks, it would come to roughly ${Durations.short(state.result.fourWeeksMs)}. That's a projection, not a promise.",
                        style = Type.small,
                        color = Ora.colors.muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text("Where would you like spare time to go?", style = Type.small, color = Ora.colors.muted)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    reclaimChoices.forEach { c -> Pill(c, c == choice, { onChoose(if (c == choice) null else c) }) }
                }
                Note("Rest counts. Not every free minute needs a job.", Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun ReflectionSection(wentWell: String, change: String, saved: Boolean, onSave: (String, String) -> Unit) {
    var a by rememberSaveable(wentWell) { mutableStateOf(wentWell) }
    var b by rememberSaveable(change) { mutableStateOf(change) }
    Section("Today's reflection") {
        Note("Two lines, only if you feel like it.")
        Spacer(Modifier.height(10.dp))
        Field(a, { a = it }, "What went well?", singleLine = false)
        Spacer(Modifier.height(10.dp))
        Field(b, { b = it }, "One thing to try tomorrow", singleLine = false)
        Spacer(Modifier.height(12.dp))
        val dirty = a != wentWell || b != change
        PrimaryButton(if (saved && !dirty) "Saved" else "Save", { onSave(a, b) }, enabled = dirty && (a.isNotBlank() || b.isNotBlank()))
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, singleLine: Boolean = true, keyboard: KeyboardOptions = KeyboardOptions.Default) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        keyboardOptions = keyboard,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Ora.colors.ink,
            unfocusedBorderColor = Ora.colors.line,
            focusedLabelColor = Ora.colors.ink,
            unfocusedLabelColor = Ora.colors.muted,
            cursorColor = Ora.colors.accent,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalDialog(
    existing: Goal?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (title: String, weekly: Boolean, minutes: Int, next: String) -> Unit,
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var weekly by remember { mutableStateOf(existing?.weekly ?: false) }
    var minutes by remember { mutableStateOf(existing?.targetMinutes?.toString() ?: "30") }
    var next by remember { mutableStateOf(existing?.nextAction ?: "") }
    val m = minutes.toIntOrNull()
    val valid = title.isNotBlank() && m != null && m in 1..(if (weekly) 7 * 24 * 60 else 24 * 60)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ora.colors.raised,
        title = { Text(if (existing == null) "New goal" else "Edit goal", style = Type.heading, color = Ora.colors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(title, { title = it }, "What do you want to make time for?")
                Segmented(listOf("Each day", "Each week"), if (weekly) 1 else 0, { weekly = it == 1 })
                Field(minutes, { minutes = it.filter(Char::isDigit).take(5) }, "Minutes", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (weekly) listOf(60, 120, 180, 300) else listOf(15, 30, 60, 120)).forEach { v ->
                        Pill(Durations.short(v * 60_000L), minutes == v.toString(), { minutes = v.toString() })
                    }
                }
                Field(next, { next = it }, "Next small step (optional)")
            }
        },
        confirmButton = { QuietButton("Save", { if (valid) onSave(title, weekly, m!!, next) }, color = if (valid) Ora.colors.accent else Ora.colors.faint) },
        dismissButton = {
            Row {
                if (onDelete != null) QuietButton("Delete", onDelete, color = Ora.colors.warm)
                QuietButton("Cancel", onDismiss, color = Ora.colors.muted)
            }
        },
    )
}

@Composable
private fun LogDialog(goal: Goal, onDismiss: () -> Unit, onSave: (minutes: Int, note: String) -> Unit) {
    var minutes by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val m = minutes.toIntOrNull()
    val valid = m != null && m in 1..(24 * 60)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ora.colors.raised,
        title = { Text("Add time · ${goal.title}", style = Type.heading, color = Ora.colors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(minutes, { minutes = it.filter(Char::isDigit).take(4) }, "Minutes", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                Field(note, { note = it }, "What did you do? (optional)")
                Note("Saved as ending now, and marked as added by hand.")
            }
        },
        confirmButton = { QuietButton("Add", { if (valid) onSave(m!!, note) }, color = if (valid) Ora.colors.accent else Ora.colors.faint) },
        dismissButton = { QuietButton("Cancel", onDismiss, color = Ora.colors.muted) },
    )
}
