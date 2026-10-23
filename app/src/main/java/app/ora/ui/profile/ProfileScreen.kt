package app.ora.ui.profile

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ora.AppGraph
import app.ora.BuildConfig
import app.ora.core.Category
import app.ora.core.IslandStyle
import app.ora.data.DataExport
import app.ora.data.Settings
import app.ora.data.ThemeMode
import app.ora.tracking.LiveSessionService
import app.ora.tracking.Notifications
import app.ora.tracking.ShortVideo
import app.ora.ui.Eyebrow
import app.ora.ui.Hairline
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.QuietButton
import app.ora.ui.Section
import app.ora.ui.Segmented
import app.ora.ui.island.IslandPreview
import app.ora.ui.island.IslandSetupDialog
import app.ora.ui.island.describePhone
import app.ora.ui.island.islandServiceEnabled
import app.ora.ui.island.overlayAllowed
import app.ora.ui.island.rememberPhoneTop
import app.ora.ui.openAccessibilitySettings
import app.ora.ui.openAppInfo
import app.ora.ui.openNotificationSettings
import app.ora.ui.openOverlaySettings
import app.ora.ui.openUsageAccessSettings
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(graph: AppGraph) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by graph.settings.settings.collectAsStateWithLifecycle(Settings(onboarded = true))
    var usageOn by remember { mutableStateOf(graph.usageSource.hasAccess()) }
    var notifOn by remember { mutableStateOf(Notifications.canPost(context)) }
    var editingQuiet by remember { mutableIntStateOf(0) } // 0 none, 1 from, 2 to
    var confirmDelete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var overlayOk by remember { mutableStateOf(overlayAllowed(context)) }
    var tappableOk by remember { mutableStateOf(islandServiceEnabled(context)) }
    var wantIsland by remember { mutableStateOf(false) }
    var chooseIsland by remember { mutableStateOf(false) }
    val phoneTop = rememberPhoneTop()
    var counterOn by remember { mutableStateOf(ShortVideo.counterEnabled(context)) }
    var disclose by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        usageOn = graph.usageSource.hasAccess()
        notifOn = Notifications.canPost(context)
        overlayOk = overlayAllowed(context)
        tappableOk = islandServiceEnabled(context)
        counterOn = ShortVideo.counterEnabled(context)
        onPauseOrDispose { }
    }

    fun update(change: (Settings) -> Settings) = scope.launch {
        graph.settings.update(change)
        val now = graph.settings.now()
        if (now.indicatorOn && !now.paused && graph.usageSource.hasAccess()) LiveSessionService.start(context) else LiveSessionService.stop(context)
    }

    LaunchedEffect(overlayOk, tappableOk, wantIsland) {
        if (wantIsland && (overlayOk || tappableOk)) {
            wantIsland = false
            update { it.copy(islandOn = true, indicatorOn = true) }
        }
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifOn = granted
        if (granted) update { it.copy(indicatorOn = true) }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { DataExport.write(graph.db, it) } ?: error("Couldn't open file")
                }
                "Exported."
            }.getOrElse { "Export failed: ${it.message}" }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 28.dp, bottom = 40.dp),
    ) {
        Text("Profile", style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })

        Section("Permissions") {
            StatusRow("Usage access", if (usageOn) "On" else "Off", if (usageOn) "Change" else "Turn on") { openUsageAccessSettings(context) }
            Hairline()
            StatusRow("Notifications", if (notifOn) "Allowed" else "Off", if (notifOn) "Change" else "Allow") {
                if (!notifOn && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings(context)
            }
        }

        Section("Live indicator") {
            Toggle(
                "Show my current session in notifications",
                "A silent, ongoing notification with the app you're in and how long you've been there.",
                s.indicatorOn,
            ) { on ->
                if (on && !notifOn && Build.VERSION.SDK_INT >= 33) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    update { it.copy(indicatorOn = on) }
                }
            }
            if (s.indicatorOn && !usageOn) Note("Needs usage access to know which app you're in.")
            Note(liveIndicatorNote(), Modifier.padding(top = 4.dp))
        }

        Section("Floating island") {
            Note("A tiny pill around your front camera. It shows session time at a glance and expands by itself for check-ins and every 10 reels.")
            Spacer(Modifier.height(10.dp))
            IslandPreview(phoneTop, s.islandStyle)
            Spacer(Modifier.height(6.dp))
            Note(describePhone(phoneTop))
            Toggle("Show the island", null, s.islandOn) { on ->
                if (!on) {
                    update { it.copy(islandOn = false) }
                } else if (tappableOk || overlayOk) {
                    update { it.copy(islandOn = true, indicatorOn = true) }
                } else {
                    chooseIsland = true
                }
            }
            if (s.islandOn) {
                Eyebrow("Shows")
                Spacer(Modifier.height(8.dp))
                Segmented(
                    listOf("Dot only", "Time", "Time + reels"),
                    s.islandStyle.ordinal,
                    { i -> update { it.copy(islandStyle = IslandStyle.entries[i]) } },
                )
                Spacer(Modifier.height(10.dp))
                StatusRow(
                    "Tap to open ORA",
                    if (tappableOk) "On · long-press hides it for 30 min" else "Off · display only",
                    if (tappableOk) "Change" else "Turn on",
                ) { if (tappableOk) openAccessibilitySettings(context) else chooseIsland = true }
            }
            Note("Hidden on the home screen, inside ORA and in landscape, so it never sits over full-screen video. The dot turns amber once a session passes your check-in time.")
        }

        Section("Short-video counter · experimental") {
            StatusRow("Count reels and shorts", if (counterOn) "On" else "Off", if (counterOn) "Settings" else "Turn on") {
                if (counterOn) openAccessibilitySettings(context) else disclose = true
            }
            Note(
                "Counts each move to the next video in Instagram Reels, YouTube Shorts, TikTok, Facebook Reels, Snapchat Spotlight, Moj and Josh. " +
                    "In testing it caught 75 of 76 swipes on a pager built like Reels. It hasn't been verified inside Instagram, YouTube or TikTok themselves, and they change often — treat the number as an estimate.",
            )
        }

        Section("Check-ins") {
            Note("A gentle notification when a session in a watched category runs long. It never closes the app or stops you.")
            Spacer(Modifier.height(12.dp))
            Eyebrow("After")
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 10, 15, 20, 30, 45).forEach { m ->
                    Pill(if (m == 0) "Off" else "$m min", s.checkInMinutes == m, { update { it.copy(checkInMinutes = m) } })
                }
            }
            Spacer(Modifier.height(16.dp))
            Eyebrow("Watch these categories")
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Category.entries.filter { it != Category.OTHER }.forEach { c ->
                    Pill(c.label, c in s.watched, { update { it.copy(watched = if (c in it.watched) it.watched - c else it.watched + c) } })
                }
            }
            Spacer(Modifier.height(8.dp))
            Toggle("Pop up over the current app", "Off means check-ins arrive silently in the notification shade.", s.headsUp) { on ->
                update { it.copy(headsUp = on) }
            }
            Toggle("Quiet hours", "No check-ins during these hours.", s.quietOn) { on -> update { it.copy(quietOn = on) } }
            AnimatedVisibility(s.quietOn) {
                Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("From ${fmt(context, s.quietFrom)}", false, { editingQuiet = 1 })
                    Pill("To ${fmt(context, s.quietTo)}", false, { editingQuiet = 2 })
                }
            }
            if (s.checkInMinutes > 0 && !s.indicatorOn) {
                Note("Check-ins need the live indicator to be on, because that's what keeps an eye on session length.", Modifier.padding(top = 8.dp))
            }
        }

        Section("Tracking") {
            Toggle("Pause ORA", "Stops reading usage, the live notification and check-ins until you resume.", s.paused) { on ->
                update { it.copy(paused = on) }
            }
        }

        Section("Appearance") {
            Segmented(listOf("System", "Light", "Dark"), s.theme.ordinal, { i -> update { it.copy(theme = ThemeMode.entries[i]) } })
        }

        Section("Your data") {
            PrivacyText()
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                QuietButton("Export as JSON", { exporter.launch("ora-export.json") }, color = Ora.colors.accent)
                QuietButton("Delete everything", { confirmDelete = true }, color = Ora.colors.warm)
            }
            message?.let { Note(it) }
        }

        Section("About") {
            Note(
                "ORA ${BuildConfig.VERSION_NAME}. Built to help you notice where your time goes — not to judge it.\n\n" +
                    "Known limits: times come from Android's usage log, which can lag by a minute and occasionally miss " +
                    "an app switch on some phones. Battery savers on some brands may stop the live notification; " +
                    "reopening ORA brings it back. Reels and shorts aren't counted.",
            )
        }
    }

    if (editingQuiet != 0) {
        QuietTimeDialog(
            initial = if (editingQuiet == 1) s.quietFrom else s.quietTo,
            onDismiss = { editingQuiet = 0 },
        ) { t ->
            val which = editingQuiet
            update { if (which == 1) it.copy(quietFrom = t) else it.copy(quietTo = t) }
            editingQuiet = 0
        }
    }

    if (chooseIsland) {
        IslandSetupDialog(
            onDismiss = { chooseIsland = false },
            onTappable = {
                chooseIsland = false
                wantIsland = true
                openAccessibilitySettings(context)
            },
            onDisplayOnly = {
                chooseIsland = false
                wantIsland = true
                openOverlaySettings(context)
            },
            onAppInfo = { openAppInfo(context) },
        )
    }

    if (disclose) {
        AlertDialog(
            onDismissRequest = { disclose = false },
            containerColor = Ora.colors.raised,
            title = { Text("Before you turn this on", style = Type.heading, color = Ora.colors.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "To count reels and shorts, ORA uses Android's Accessibility API. Android will show a strong warning, because this permission can be powerful.",
                        style = Type.body, color = Ora.colors.ink,
                    )
                    Note("What ORA uses it for: noticing when a full-screen video list in a short-video app moves to the next item, and saving the time it happened.")
                    Note("What it never does: read text, captions, comments, messages or what you type; look at any app outside the list above; or send anything off your phone.")
                    Note("This isn't an accessibility tool, and you can turn it off any time in Android's Accessibility settings.")
                    Note("Installed from a file and the switch is greyed out? Open ORA's app info, tap ⋮ and choose “Allow restricted settings”.")
                }
            },
            confirmButton = {
                QuietButton("Continue to settings", {
                    disclose = false
                    openAccessibilitySettings(context)
                }, color = Ora.colors.accent)
            },
            dismissButton = { QuietButton("Not now", { disclose = false }, color = Ora.colors.muted) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ora.colors.raised,
            title = { Text("Delete everything?", style = Type.heading, color = Ora.colors.ink) },
            text = {
                Text(
                    "This removes your goals, logged time, reflections, saved history and settings from this phone. It can't be undone. " +
                        "Android's own usage log isn't affected.",
                    style = Type.body,
                    color = Ora.colors.muted,
                )
            },
            confirmButton = {
                QuietButton("Delete", {
                    confirmDelete = false
                    scope.launch {
                        LiveSessionService.stop(context)
                        NotificationManagerCompat.from(context).cancelAll()
                        withContext(Dispatchers.IO) { graph.db.clearAllTables() }
                        graph.settings.clear()
                    }
                }, color = Ora.colors.warm)
            },
            dismissButton = { QuietButton("Cancel", { confirmDelete = false }, color = Ora.colors.muted) },
        )
    }
}

@Composable
private fun PrivacyText() {
    var open by remember { mutableStateOf(false) }
    Text(
        if (open) "Hide what ORA collects" else "What ORA collects",
        style = Type.bodyStrong,
        color = Ora.colors.ink,
        modifier = Modifier.clickable(role = Role.Button) { open = !open }.heightIn(min = 40.dp).padding(vertical = 10.dp),
    )
    AnimatedVisibility(open) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note("Collected: which app was on screen, when, and for how long — read from Android's usage access. Plus anything you type into Growth.")
            Note("Never collected: messages, what's on screen, keystrokes, passwords, browsing, location, contacts.")
            Note("Where it lives: only on this phone. ORA has no account, no servers, no analytics and no internet permission, so it can't send your data anywhere.")
            Note("Backups: ORA opts out of Android cloud backup. Use Export if you want a copy.")
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.body, color = Ora.colors.ink)
            Text(value, style = Type.small, color = if (value == "Off") Ora.colors.warm else Ora.colors.muted)
        }
        QuietButton(action, onClick, color = Ora.colors.accent)
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .heightIn(min = 56.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body, color = Ora.colors.ink)
            if (subtitle != null) Text(subtitle, style = Type.small, color = Ora.colors.muted)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ora.colors.raised,
        text = {
            TimePicker(
                state,
                colors = TimePickerDefaults.colors(
                    clockDialColor = Ora.colors.line,
                    selectorColor = Ora.colors.accent,
                    timeSelectorSelectedContainerColor = Ora.colors.accent.copy(alpha = 0.18f),
                    timeSelectorSelectedContentColor = Ora.colors.ink,
                    periodSelectorSelectedContainerColor = Ora.colors.accent.copy(alpha = 0.18f),
                ),
            )
        },
        confirmButton = { QuietButton("Set", { onPick(LocalTime.of(state.hour, state.minute)) }, color = Ora.colors.accent) },
        dismissButton = { QuietButton("Cancel", onDismiss, color = Ora.colors.muted) },
    )
}

private fun fmt(context: Context, t: LocalTime): String =
    t.format(DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"))

fun liveIndicatorNote(): String = when {
    Build.VERSION.SDK_INT >= 36 ->
        "On Android 16 and later, ORA asks for a Live Update, so the session time can also appear as a small chip in the status bar. " +
            "You can turn that off in Android's notification settings."
    else ->
        "On this Android version it's a regular silent notification — swipe down to see it. " +
            "Newer versions (16+) can also show it as a status bar chip."
}
