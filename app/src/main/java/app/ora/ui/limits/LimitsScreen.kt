package app.ora.ui.limits

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.AppGraph
import app.ora.core.DayWindow
import app.ora.core.Durations
import app.ora.core.Liquid
import app.ora.data.LiquidTint
import app.ora.data.Settings
import app.ora.tracking.LiveSessionService
import app.ora.ui.AppIcon
import app.ora.ui.Eyebrow
import app.ora.ui.Hairline
import app.ora.ui.ListRow
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.QuietButton
import app.ora.ui.Section
import app.ora.ui.Segmented
import app.ora.ui.island.islandServiceEnabled
import app.ora.ui.island.overlayAllowed
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

private val LIMIT_CHOICES = listOf(5, 15, 30, 45, 60, 90, 120, 180)

/** Daily limits per app, what extra time costs, where that money goes, and how the liquid looks. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LimitsScreen(graph: AppGraph, onBack: () -> Unit, onOpenGuide: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by graph.settings.settings.collectAsStateWithLifecycle(Settings(onboarded = true))
    var canDraw by remember { mutableStateOf(overlayAllowed(context) || islandServiceEnabled(context)) }
    var adding by remember { mutableStateOf(false) }
    val monthStart = remember { DayWindow.of(System.currentTimeMillis() - 29L * 86_400_000, ZoneId.systemDefault()).start }
    val unlocks by remember { graph.db.unlocks().since(monthStart) }.collectAsStateWithLifecycle(emptyList())

    LifecycleResumeEffect(Unit) {
        canDraw = overlayAllowed(context) || islandServiceEnabled(context)
        onPauseOrDispose { }
    }

    fun update(change: (Settings) -> Settings) = scope.launch {
        graph.settings.update(change)
        val now = graph.settings.now()
        if (now.runs && graph.usageSource.hasAccess()) LiveSessionService.start(context)
    }

    Column(
        Modifier
            .fillMaxWidth()
            // Keeps the field being typed in above the keyboard.
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 16.dp, bottom = 40.dp),
    ) {
        QuietButton("‹ Profile", onBack, color = Ora.colors.muted)
        Text("Limits", style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Note(
            "Give an app a daily limit and you'll see it coming. Past half of the limit, liquid gathers round the island and drops start to fall from it — " +
                "more of them the closer you get. When the limit is spent, the liquid covers that app with a dark, see-through wall. " +
                "You can take more time from there, at the price you set below.",
        )

        Switcher("Limits with liquid", "Everything here is yours to change, at any time.", s.liquidOn) { on ->
            // The limits are watched by the same service as the live indicator.
            update { it.copy(liquidOn = on, indicatorOn = it.indicatorOn || on) }
        }
        if (s.liquidOn && !canDraw) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Display over other apps", style = Type.body, color = Ora.colors.ink)
                    Text("Off · the liquid can't be drawn yet", style = Type.small, color = Ora.colors.warm)
                }
                QuietButton("Show me", onOpenGuide, color = Ora.colors.accent)
            }
        }
        if (s.liquidOn && !graph.usageSource.hasAccess()) Note("Needs usage access, to know how long each app has been open today.")

        Section("Apps with a limit") {
            if (s.limits.isEmpty()) Note("None yet. Add the apps that take more of your day than you'd like.")
            s.limits.entries.sortedBy { graph.apps.label(it.key).lowercase() }.forEach { (pkg, minutes) ->
                ListRow(
                    graph.apps.label(pkg),
                    subtitle = "Drips from ${Durations.short((minutes * 60_000L * Liquid.STARTS_AT).toLong())}, wall at ${Durations.short(minutes * 60_000L)}",
                    leading = { AppIcon(pkg) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIMIT_CHOICES.forEach { m ->
                        Pill(Durations.short(m * 60_000L), minutes == m, { update { it.copy(limits = it.limits + (pkg to m)) } })
                    }
                    Pill("Remove", false, { update { it.copy(limits = it.limits - pkg) } })
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Or type minutes", style = Type.small, color = Ora.colors.muted, modifier = Modifier.weight(1f))
                    NumberField(minutes, 1..1440, prefix = null, suffix = "min", width = 128.dp) { v -> update { it.copy(limits = it.limits + (pkg to v)) } }
                }
                Spacer(Modifier.height(10.dp))
                Hairline()
            }
            QuietButton("+ Add an app", { adding = true }, color = Ora.colors.accent)
        }

        Section("How paying works") {
            HowStep("1", "The limit runs out and the wall covers the app.")
            fun cost(r: Int) = if (r > 0) "₹$r" else "free"
            HowStep("2", "Tap “10 more minutes · ${cost(s.priceTen)}” or “1 more hour · ${cost(s.priceHour)}” on the wall.")
            HowStep("3", "Your UPI app opens (Google Pay, PhonePe, Paytm…) with the amount and the UPI ID below filled in. Enter your UPI PIN there.")
            HowStep("4", "When the UPI app says it went through, the wall lifts for the time you paid for. Cancel, and nothing moves.")
        }

        Section("What more time costs") {
            Note(
                "A limit that costs nothing is easy to wave away, and after a week it stops meaning anything. " +
                    "Put even ₹1 on it and you'll stop for a second each time and ask if it's worth it. That second is what you're paying for.",
            )
            Spacer(Modifier.height(6.dp))
            Price("10 more minutes", s.priceTen) { v -> update { it.copy(priceTen = v) } }
            Hairline()
            Price("1 more hour", s.priceHour) { v -> update { it.copy(priceHour = v) } }
            Note("₹0 makes it free. Whatever you set, it's your rule.", Modifier.padding(top = 6.dp))
        }

        Section("Where the money goes") {
            Note(
                "Your choice: your own savings account, someone you trust, a cause you care about. The payment goes straight from your UPI app " +
                    "to this UPI ID. ARC has no internet access, never touches the money and takes nothing.",
            )
            Spacer(Modifier.height(10.dp))
            // Local copies, read once from storage, so typing is never fought by a saved value arriving a
            // moment later. (Keying them on the saved value reset the field mid-word and lost letters.)
            var id by remember { mutableStateOf("") }
            var name by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                val saved = graph.settings.now()
                if (id.isEmpty()) id = saved.payTo
                if (name.isEmpty()) name = saved.payName
            }
            Field(id, { id = it.trim(); update { st -> st.copy(payTo = id) } }, "UPI ID (name@bank)", KeyboardType.Email, ImeAction.Next)
            Spacer(Modifier.height(8.dp))
            Field(name, { name = it; update { st -> st.copy(payName = name.trim()) } }, "Name to show in the UPI app", KeyboardType.Text)
            when {
                id.isEmpty() && (s.priceTen > 0 || s.priceHour > 0) ->
                    Note("Until there's a UPI ID here, the wall will ask you to set one before extra time can be taken.", Modifier.padding(top = 6.dp))
                id.isNotEmpty() && !Liquid.looksLikeUpiId(id) ->
                    Text("That doesn't look like a UPI ID yet.", style = Type.small, color = Ora.colors.warm, modifier = Modifier.padding(top = 6.dp))
                id.isNotEmpty() ->
                    Text("Saved. It's used the next time extra time is paid for.", style = Type.small, color = Ora.colors.accent, modifier = Modifier.padding(top = 6.dp))
            }
            Note(
                "Two things that make a payment fail: a UPI ID on the same bank account you pay from (UPI won't send money to itself), " +
                    "and UPI apps that refuse payment links to personal IDs. A different account, a friend, or a shop's or charity's UPI ID works everywhere.",
                Modifier.padding(top = 6.dp),
            )
        }

        Section("How it looks") {
            Eyebrow("Liquid")
            Spacer(Modifier.height(8.dp))
            Segmented(LiquidTint.entries.map { it.label }, s.liquidTint.ordinal, { i -> update { it.copy(liquidTint = LiquidTint.entries[i]) } })
            Spacer(Modifier.height(14.dp))
            Eyebrow("Wall")
            Spacer(Modifier.height(8.dp))
            Segmented(listOf("Soft", "Medium", "Deep"), s.wallDepth, { i -> update { it.copy(wallDepth = i) } })
        }

        Section("Last 30 days") {
            if (unlocks.isEmpty()) {
                Note("No extra time taken.")
            } else {
                val minutes = unlocks.sumOf { it.minutes }
                val rupees = unlocks.sumOf { it.rupees }
                Text(
                    "${unlocks.size} times · ${Durations.short(minutes * 60_000L)} extra · ₹$rupees",
                    style = Type.bodyStrong, color = Ora.colors.ink,
                )
                unlocks.groupBy { it.packageName }.entries.sortedByDescending { e -> e.value.sumOf { it.minutes } }.take(5).forEach { (pkg, list) ->
                    ListRow(
                        graph.apps.label(pkg),
                        subtitle = "${list.size} times",
                        value = Durations.short(list.sumOf { it.minutes } * 60_000L),
                        valueSub = "₹${list.sumOf { it.rupees }}",
                        leading = { AppIcon(pkg) },
                    )
                }
            }
        }

        Note(
            "This is a promise you make to yourself, not a lock: turning limits off here, or removing ARC's permissions, takes the wall away. " +
                "On phones with a notch there's no island, so the time left shows in ARC's notification instead; the liquid works the same.",
            Modifier.padding(top = 24.dp),
        )
    }

    if (adding) AppPicker(graph, already = s.limits.keys, onDismiss = { adding = false }) { pkg ->
        adding = false
        update { it.copy(limits = it.limits + (pkg to 60), liquidOn = true, indicatorOn = true) }
    }
}

@Composable
private fun Switcher(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body, color = Ora.colors.ink)
            Text(subtitle, style = Type.small, color = Ora.colors.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ora.colors.accent,
                checkedThumbColor = Ora.colors.onAccent,
                uncheckedTrackColor = Ora.colors.line,
                uncheckedThumbColor = Ora.colors.raised,
                uncheckedBorderColor = Ora.colors.line,
            ),
        )
    }
}

@Composable
private fun HowStep(n: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(n, style = Type.bodyStrong, color = Ora.colors.accent, modifier = Modifier.width(22.dp))
        Text(text, style = Type.body, color = Ora.colors.ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Price(label: String, rupees: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.body, color = Ora.colors.ink)
            if (rupees == 0) Text("Free", style = Type.small, color = Ora.colors.muted)
        }
        QuietButton("−", { onChange((rupees - 1).coerceAtLeast(0)) }, color = Ora.colors.accent)
        NumberField(rupees, 0..500, prefix = "₹", suffix = null, width = 96.dp, onCommit = onChange)
        QuietButton("+", { onChange((rupees + 1).coerceAtMost(500)) }, color = Ora.colors.accent)
    }
}

/**
 * A number you can type. The keyboard's Done key (or tapping elsewhere) saves it; a value outside [range]
 * is pulled back into it, and anything that isn't a number leaves the old value alone.
 */
@Composable
private fun NumberField(value: Int, range: IntRange, prefix: String?, suffix: String?, width: Dp, onCommit: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val focus = LocalFocusManager.current
    fun commit() {
        val v = (text.toIntOrNull() ?: value).coerceIn(range)
        text = v.toString()
        if (v != value) onCommit(v)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.filter(Char::isDigit).take(4) },
        singleLine = true,
        prefix = prefix?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
        modifier = Modifier.width(width).onFocusChanged { if (!it.isFocused) commit() },
        colors = fieldColors(),
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Ora.colors.ink,
    unfocusedBorderColor = Ora.colors.line,
    focusedLabelColor = Ora.colors.ink,
    unfocusedLabelColor = Ora.colors.muted,
    cursorColor = Ora.colors.accent,
)

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType, ime: ImeAction = ImeAction.Done) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ime),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }, onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
        modifier = Modifier.fillMaxWidth(),
        colors = fieldColors(),
    )
}

/** Every app with a launcher icon, by name. Read from the phone's own list of apps; nothing is stored. */
@Composable
private fun AppPicker(graph: AppGraph, already: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) { launchable(context, graph) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ora.colors.raised,
        title = { Text("Limit which app?", style = Type.heading, color = Ora.colors.ink) },
        text = {
            val list = apps
            if (list == null) {
                Note("Reading your apps…")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list.filter { it.first !in already }, key = { it.first }) { (pkg, label) ->
                        ListRow(label, onClick = { onPick(pkg) }, leading = { AppIcon(pkg) })
                    }
                }
            }
        },
        confirmButton = { QuietButton("Cancel", onDismiss, color = Ora.colors.muted) },
    )
}

private fun launchable(context: Context, graph: AppGraph): List<Pair<String, String>> {
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return context.packageManager.queryIntentActivities(main, 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != context.packageName }
        .map { it to graph.apps.label(it) }
        .sortedBy { it.second.lowercase() }
}
