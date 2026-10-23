package app.ora.ui.analytics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ora.AppGraph
import app.ora.core.AppStats
import app.ora.core.Category
import app.ora.core.Change
import app.ora.core.Durations
import app.ora.core.PeriodKind
import app.ora.core.Periods
import app.ora.core.Session
import app.ora.tracking.ShortVideo
import app.ora.ui.AppIcon
import app.ora.ui.Dot
import app.ora.ui.Eyebrow
import app.ora.ui.Formats
import app.ora.ui.Hairline
import app.ora.ui.ListRow
import app.ora.ui.Note
import app.ora.ui.QuietButton
import app.ora.ui.Section
import app.ora.ui.describe
import app.ora.ui.firstDayOfWeek
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.launch
import java.time.ZoneId

private data class Detail(
    val label: String,
    val category: Category,
    val overridden: Boolean,
    val stats: AppStats?,
    val sessions: List<Session>,
    val change: Change?,
    val periodLabel: String,
    val swipes: Int?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(graph: AppGraph, pkg: String, kind: PeriodKind, offset: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val f = remember { Formats(context) }
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<Detail?>(null) }
    var picking by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(pkg, reload) {
        val now = System.currentTimeMillis()
        val p = Periods.of(kind, offset, now, ZoneId.systemDefault(), firstDayOfWeek())
        val mine = graph.usage.sessions(p.start, p.end).filter { it.packageName == pkg }
        val before = graph.usage.sessions(p.comparison.start, p.comparison.end).filter { it.packageName == pkg }
        val overrides = graph.usage.overridesNow()
        detail = Detail(
            label = graph.apps.label(pkg),
            category = graph.usage.category(pkg, overrides),
            overridden = pkg in overrides,
            stats = AppStats.from(mine).firstOrNull(),
            sessions = mine.sortedByDescending { it.start },
            change = if (before.isEmpty()) null else Change.between(mine.sumOf { it.durationMs }, before.sumOf { it.durationMs }),
            periodLabel = periodTitle(kind, offset, p.start, p.end, f),
            swipes = if (pkg in ShortVideo.packages && ShortVideo.counterEnabled(context)) graph.db.swipes().count(pkg, p.start, p.end + 1) else null,
        )
    }

    val d = detail
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 12.dp, bottom = 32.dp),
    ) {
        QuietButton("‹ Back", onBack, Modifier.padding(start = 0.dp))
        if (d == null) return@Column

        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(d.label, style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
                Text(d.periodLabel, style = Type.small, color = Ora.colors.muted)
            }
        }

        Section("Category", trailing = { QuietButton("Change", { picking = true }, color = Ora.colors.accent) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(Ora.colors.of(d.category))
                Spacer(Modifier.width(10.dp))
                Text(d.category.label + if (d.overridden) " (your choice)" else " (default)", style = Type.body, color = Ora.colors.ink)
            }
        }

        val st = d.stats
        Section("Numbers") {
            if (st == null) {
                Note("Not used in this period.")
            } else {
                Num("Total", Durations.short(st.totalMs))
                Num("Sessions", st.sessions.toString())
                Num("Typical session", Durations.short(st.averageMs))
                Num("Longest session", Durations.short(st.longestMs))
                Num("First opened", f.time(st.firstUsed) + if (kind != PeriodKind.DAY) " · ${f.shortDate(st.firstUsed)}" else "")
                Num("Last used", f.time(st.lastUsed) + if (kind != PeriodKind.DAY) " · ${f.shortDate(st.lastUsed)}" else "")
            }
            Note(d.change?.describe("the period before") ?: "No earlier data to compare with.", Modifier.padding(top = 6.dp))
        }

        if (pkg in ShortVideo.packages) {
            Section("${ShortVideo.noun(pkg).replaceFirstChar { it.uppercase() }} swiped") {
                if (d.swipes != null) {
                    Num("Counted", d.swipes.toString())
                    if (st != null && d.swipes > 0) Num("Average time each", Durations.short(st.totalMs / d.swipes).let { if (it == "<1m") "${st.totalMs / d.swipes / 1000}s" else it })
                    Note("Experimental estimate — counts each move to the next full-screen video. Time spent in the app is the more reliable number.")
                } else {
                    Note("Not counted. Turn on the experimental counter in Profile if you'd like an estimate.")
                }
            }
        }

        if (d.sessions.isNotEmpty()) {
            Section("Sessions") {
                d.sessions.take(60).forEach { s ->
                    ListRow(
                        title = f.range(s.start, s.end) + if (s.ongoing) " · now" else "",
                        subtitle = if (kind != PeriodKind.DAY) f.weekday(s.start) else null,
                        value = Durations.short(s.durationMs),
                    )
                    Hairline()
                }
                if (d.sessions.size > 60) Note("Showing the latest 60 of ${d.sessions.size}.", Modifier.padding(top = 8.dp))
            }
        }
    }

    if (picking && d != null) {
        ModalBottomSheet(onDismissRequest = { picking = false }, containerColor = Ora.colors.raised) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                Eyebrow("Count ${d.label} as")
                Spacer(Modifier.height(8.dp))
                Category.entries.forEach { c ->
                    ListRow(
                        title = c.label,
                        value = if (c == d.category) "✓" else null,
                        leading = { Dot(Ora.colors.of(c)) },
                        onClick = {
                            scope.launch {
                                graph.usage.setCategory(pkg, c)
                                picking = false
                                reload++
                            }
                        },
                    )
                }
                if (d.overridden) {
                    QuietButton("Use the default", {
                        scope.launch {
                            graph.usage.setCategory(pkg, null)
                            picking = false
                            reload++
                        }
                    }, color = Ora.colors.accent)
                }
            }
        }
    }
}

@Composable
private fun Num(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(label, style = Type.body, color = Ora.colors.muted, modifier = Modifier.weight(1f))
        Text(value, style = Type.number, color = Ora.colors.ink)
    }
}
