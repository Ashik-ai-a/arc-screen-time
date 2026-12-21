package app.ora.ui.today

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.core.Category
import app.ora.core.Durations
import app.ora.ui.AppIcon
import app.ora.ui.BigDuration
import app.ora.ui.Dot
import app.ora.ui.Eyebrow
import app.ora.ui.Formats
import app.ora.ui.Hairline
import app.ora.ui.ListRow
import app.ora.ui.Note
import app.ora.ui.PrimaryButton
import app.ora.ui.ProgressLine
import app.ora.ui.QuietButton
import app.ora.ui.Report
import app.ora.ui.Ring
import app.ora.ui.Section
import app.ora.ui.StackedBar
import app.ora.ui.describe
import app.ora.ui.openUsageAccessSettings
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type

@Composable
fun TodayScreen(
    vm: TodayViewModel,
    onOpenApp: (String) -> Unit,
    onOpenGrowth: () -> Unit,
    onOpenLimits: () -> Unit = {},
    banner: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val formats = remember { Formats(context) }
    val s by vm.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        vm.refresh(formats)
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 28.dp, bottom = 32.dp),
    ) {
        Text(formats.greeting(s.now), style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
        Text(formats.longDate(s.now), style = Type.body, color = Ora.colors.muted)
        banner()

        when {
            s.loading -> Spacer(Modifier.height(200.dp))
            s.paused -> PausedBlock(onResume = { vm.resume(formats) })
            !s.access -> NoAccessBlock(onGrant = { openUsageAccessSettings(context) })
            else -> UsageBlock(s, formats, onOpenApp)
        }

        if (s.limits.isNotEmpty() && s.access && !s.paused) LimitsBlock(s.limits, onOpenLimits)
        GoalsBlock(s, onOpenGrowth)

        Spacer(Modifier.height(32.dp))
        Note(
            "Screen time comes from Android's usage access and counts the time an app was on screen. " +
                "Time you log yourself lives in Growth and is always marked as logged. " +
                "Reel and short counts only appear if you turn on the experimental counter in Profile, and are estimates.",
        )
    }
}

@Composable
private fun UsageBlock(s: TodayViewModel.State, formats: Formats, onOpenApp: (String) -> Unit) {
    val r = s.report
    Spacer(Modifier.height(32.dp))
    Eyebrow("Screen time so far")
    BigDuration(r.total, Modifier.padding(top = 4.dp))
    Text(
        s.vsYesterday?.describe("yesterday by this time") ?: "No data from yesterday to compare with yet.",
        style = Type.small,
        color = Ora.colors.muted,
    )

    if (r.sessions.isEmpty()) {
        Spacer(Modifier.height(24.dp))
        Note("Nothing tracked yet today. Usage shows up here a minute or so after you use an app.")
        return
    }

    Spacer(Modifier.height(24.dp))
    StackedBar(r.categories.map { Ora.colors.of(it.category) to it.ms })
    Spacer(Modifier.height(8.dp))
    CategoryList(r, s.watched, onOpenApp)

    Spacer(Modifier.height(20.dp))
    Hairline()
    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
        Stat("Sessions", r.sessions.size.toString(), Modifier.weight(1f))
        Stat("Typical length", Durations.short(r.total / r.sessions.size.coerceAtLeast(1)), Modifier.weight(1f))
        Stat("Longest", s.longest?.let { Durations.short(it.durationMs) } ?: "—", Modifier.weight(1f))
    }
    Hairline()
    s.shortVideos?.let { n ->
        ListRow(title = "Reels & shorts swiped", subtitle = "Experimental estimate", value = n.toString())
        Hairline()
    }

    if (s.insights.isNotEmpty()) {
        Section("Worth noticing") {
            s.insights.forEach { line ->
                Row(Modifier.padding(vertical = 6.dp).height(IntrinsicSize.Min)) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(Ora.colors.accent))
                    Spacer(Modifier.width(12.dp))
                    Text(line, style = Type.body, color = Ora.colors.ink)
                }
            }
        }
    }

    Section("Most used") {
        r.apps.take(5).forEach { a ->
            ListRow(
                title = a.label,
                subtitle = "${a.stats.sessions} ${if (a.stats.sessions == 1) "session" else "sessions"} · ${a.category.label}",
                value = Durations.short(a.stats.totalMs),
                leading = { AppIcon(a.pkg) },
                onClick = { onOpenApp(a.pkg) },
            )
        }
    }
}

@Composable
private fun CategoryList(r: Report, watched: Set<Category>, onOpenApp: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    r.categories.forEach { line ->
        val expanded = open == line.category.name
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { open = if (expanded) null else line.category.name }
                    .heightIn(min = 44.dp)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(Ora.colors.of(line.category))
                Spacer(Modifier.width(12.dp))
                Text(line.category.label, style = Type.body, color = Ora.colors.ink, modifier = Modifier.weight(1f))
                if (line.category in watched) {
                    Text("watched", style = Type.small, color = Ora.colors.faint)
                    Spacer(Modifier.width(10.dp))
                }
                Text(Durations.short(line.ms), style = Type.number, color = Ora.colors.ink)
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 20.dp)) {
                    r.apps.filter { it.category == line.category }.forEach { a ->
                        ListRow(
                            title = a.label,
                            value = Durations.short(a.stats.totalMs),
                            leading = { AppIcon(a.pkg, 22.dp) },
                            onClick = { onOpenApp(a.pkg) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = Type.numberLarge, color = Ora.colors.ink)
        Text(label, style = Type.small, color = Ora.colors.muted)
    }
}

/** The limits you set, against today: how much is left, or how much extra you took and what it cost. */
@Composable
private fun LimitsBlock(rows: List<TodayViewModel.LimitRow>, onOpenLimits: () -> Unit) {
    Section("Today's limits", trailing = { QuietButton("Edit", onOpenLimits, color = Ora.colors.accent) }) {
        rows.forEach { r ->
            val over = r.usedMs >= r.limitMs
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(r.pkg)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, style = Type.body, color = Ora.colors.ink, modifier = Modifier.weight(1f))
                        Text("${Durations.short(r.usedMs)} / ${Durations.short(r.limitMs)}", style = Type.number, color = Ora.colors.ink)
                    }
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(r.usedMs.toFloat() / r.limitMs, color = if (over) Ora.colors.warm else Ora.colors.accent)
                    Spacer(Modifier.height(6.dp))
                    val detail = when {
                        r.extraMin > 0 -> "${Durations.short(r.extraMin * 60_000L)} extra taken" + if (r.rupees > 0) " · ₹${r.rupees}" else " · free"
                        over -> "Limit reached"
                        else -> "${Durations.short(r.limitMs - r.usedMs)} left today"
                    }
                    Text(detail, style = Type.small, color = if (over) Ora.colors.warm else Ora.colors.muted)
                }
            }
        }
    }
}

@Composable
private fun GoalsBlock(s: TodayViewModel.State, onOpenGrowth: () -> Unit) {
    Section("Your goals", trailing = { QuietButton(if (s.goals.isEmpty()) "Add" else "Open", onOpenGrowth, color = Ora.colors.accent) }) {
        if (s.goals.isEmpty()) {
            Note("Nothing set. Goals are things you want to make time for — studying, reading, a side project. ARC won't assume what those are.")
        }
        s.goals.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Ring(row.percent / 100f)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.goal.title, style = Type.body, color = Ora.colors.ink)
                    Text(
                        "${Durations.short(row.loggedMs)} of ${Durations.short(row.goal.targetMinutes * 60_000L)} ${if (row.goal.weekly) "this week" else "today"} · logged",
                        style = Type.small,
                        color = Ora.colors.muted,
                    )
                }
                Text("${row.percent}%", style = Type.number, color = Ora.colors.ink)
            }
        }
    }
}

@Composable
private fun NoAccessBlock(onGrant: () -> Unit) {
    Column(Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ARC can't see your usage yet", style = Type.heading, color = Ora.colors.ink)
        Text(
            "To show where your time goes, Android needs you to switch on Usage access for ARC. " +
                "It shares which app was on screen and for how long — never what you did inside it.",
            style = Type.body,
            color = Ora.colors.muted,
        )
        PrimaryButton("Open usage access settings", onGrant)
        Note("You can still set goals and log time in Growth without it.")
    }
}

@Composable
private fun PausedBlock(onResume: () -> Unit) {
    Column(Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ARC is paused", style = Type.heading, color = Ora.colors.ink)
        Text(
            "While paused, ARC doesn't read usage, show the live notification or send check-ins. " +
                "Android keeps its own usage log either way.",
            style = Type.body,
            color = Ora.colors.muted,
        )
        PrimaryButton("Resume", onResume)
    }
}
