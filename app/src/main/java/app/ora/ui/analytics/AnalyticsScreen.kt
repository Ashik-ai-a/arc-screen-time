package app.ora.ui.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.core.Durations
import app.ora.core.PeriodKind
import app.ora.ui.AppIcon
import app.ora.ui.Bars
import app.ora.ui.BigDuration
import app.ora.ui.Dot
import app.ora.ui.Eyebrow
import app.ora.ui.Formats
import app.ora.ui.Hairline
import app.ora.ui.ListRow
import app.ora.ui.Note
import app.ora.ui.PrimaryButton
import app.ora.ui.QuietButton
import app.ora.ui.Section
import app.ora.ui.Segmented
import app.ora.ui.StackedBar
import app.ora.ui.describe
import app.ora.ui.openUsageAccessSettings
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type

@Composable
fun AnalyticsScreen(vm: AnalyticsViewModel, onOpenApp: (pkg: String, kind: PeriodKind, offset: Int) -> Unit) {
    val context = LocalContext.current
    val f = remember { Formats(context) }
    val s by vm.state.collectAsStateWithLifecycle()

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
        Text("Analytics", style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(16.dp))
        Segmented(listOf("Day", "Week", "Month"), s.kind.ordinal, { vm.select(PeriodKind.entries[it]) })

        if (!s.access) {
            Spacer(Modifier.height(32.dp))
            Text("Usage access is off, so there's nothing to analyse yet.", style = Type.body, color = Ora.colors.muted)
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Open usage access settings", { openUsageAccessSettings(context) })
            return@Column
        }
        val p = s.period ?: return@Column

        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            QuietButton("‹", { vm.step(-1) })
            Text(
                periodTitle(s.kind, s.offset, p.start, p.end, f),
                style = Type.bodyStrong,
                color = Ora.colors.ink,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            QuietButton("›", { vm.step(1) }, color = if (s.offset < 0) Ora.colors.ink else Ora.colors.line)
        }

        val r = s.report
        Spacer(Modifier.height(16.dp))
        Eyebrow(if (p.inProgress) "Screen time so far" else "Screen time")
        BigDuration(r.total)
        val against = when (s.kind) {
            PeriodKind.DAY -> if (p.inProgress) "yesterday by this time" else "the day before"
            PeriodKind.WEEK -> if (p.inProgress) "the same point last week" else "the week before"
            PeriodKind.MONTH -> if (p.inProgress) "the same point last month" else "the month before"
        }
        Text(s.change?.describe(against) ?: "Nothing recorded for $against, so no comparison.", style = Type.small, color = Ora.colors.muted)
        if (s.kind != PeriodKind.DAY && s.daysWithData > 0) {
            Text(
                "About ${Durations.short(r.total / s.daysWithData)} a day across ${s.daysWithData} ${if (s.daysWithData == 1) "day" else "days"} with data" +
                    if (p.inProgress) ", today so far included." else ".",
                style = Type.small,
                color = Ora.colors.muted,
            )
        }

        Spacer(Modifier.height(24.dp))
        val labels = when (s.kind) {
            PeriodKind.DAY -> s.barStarts.mapIndexed { i, t -> if (i % 6 == 0) f.time(t).replace(":00", "") else "" }
            PeriodKind.WEEK -> s.barStarts.map { f.dayInitial(it) }
            PeriodKind.MONTH -> s.barStarts.mapIndexed { i, t -> if (i % 7 == 0) f.dayOfMonth(t) else "" }
        }
        Bars(s.bars, labels, highlight = s.highlight, description = "Usage chart for ${periodTitle(s.kind, s.offset, p.start, p.end, f)}")

        if (r.sessions.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Note("No usage recorded in this period. Android only keeps detailed history for a few days before ARC was installed.")
            return@Column
        }

        Section("By category") {
            StackedBar(r.categories.map { Ora.colors.of(it.category) to it.ms })
            Spacer(Modifier.height(8.dp))
            r.categories.forEach { line ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(Ora.colors.of(line.category))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(line.category.label, style = Type.body, color = Ora.colors.ink)
                        s.categoryChange[line.category]?.let { c ->
                            val sign = if (c.deltaMs > 0) "+" else "−"
                            Text("$sign${Durations.short(kotlin.math.abs(c.deltaMs))} vs $against", style = Type.small, color = Ora.colors.faint)
                        }
                    }
                    Text(Durations.short(line.ms), style = Type.number, color = Ora.colors.ink)
                }
            }
        }

        Section("Patterns") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                PatternRow("Sessions", "${r.sessions.size}")
                PatternRow("Typical session", Durations.short(r.total / r.sessions.size))
                PatternRow("Quick checks (under a minute)", "${s.quickChecks}")
                PatternRow("Late night (11 PM – 5 AM)", Durations.short(s.lateNight))
                s.busiestHour?.let { h ->
                    PatternRow("Busiest hour", f.time(p.start + h * 3_600_000L).replace(":00", ""))
                }
                r.sessions.maxByOrNull { it.durationMs }?.let { longest ->
                    PatternRow("Longest session", "${Durations.short(longest.durationMs)} · ${r.apps.first { it.pkg == longest.packageName }.label}")
                }
            }
        }

        Section("Apps") {
            r.apps.forEach { a ->
                ListRow(
                    title = a.label,
                    subtitle = "${a.stats.sessions} sessions · ${a.category.label}",
                    value = Durations.short(a.stats.totalMs),
                    leading = { AppIcon(a.pkg) },
                    onClick = { onOpenApp(a.pkg, s.kind, s.offset) },
                )
                Hairline()
            }
        }
    }
}

@Composable
private fun PatternRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(label, style = Type.body, color = Ora.colors.muted, modifier = Modifier.weight(1f))
        Text(value, style = Type.number, color = Ora.colors.ink)
    }
}

fun periodTitle(kind: PeriodKind, offset: Int, start: Long, end: Long, f: Formats): String = when (kind) {
    PeriodKind.DAY -> when (offset) {
        0 -> "Today"
        -1 -> "Yesterday"
        else -> f.weekday(start)
    }
    PeriodKind.WEEK -> if (offset == 0) "This week" else "${f.shortDate(start)} – ${f.shortDate(end - 1)}"
    PeriodKind.MONTH -> if (offset == 0) "This month" else f.month(start)
}
