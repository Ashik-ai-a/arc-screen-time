package app.ora.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.ora.AppGraph
import app.ora.core.IslandStyle
import app.ora.tracking.LiveSessionService
import app.ora.tracking.Notifications
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.PrimaryButton
import app.ora.ui.SecondaryButton
import app.ora.ui.island.IslandPreview
import app.ora.ui.island.IslandSetupDialog
import app.ora.ui.island.describePhone
import app.ora.ui.island.islandReady
import app.ora.ui.island.rememberPhoneTop
import app.ora.ui.openAccessibilitySettings
import app.ora.ui.openAppInfo
import app.ora.ui.openOverlaySettings
import app.ora.ui.openUsageAccessSettings
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.launch

private val focusOptions = listOf(
    "Scroll less without thinking",
    "Understand my screen time",
    "Study more consistently",
    "Build a new skill",
    "Get a steadier routine",
    "Find a healthier balance",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Onboarding(graph: AppGraph) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(0) }
    var focus by rememberSaveable { mutableStateOf(setOf<String>()) }
    var checkIn by rememberSaveable { mutableStateOf(20) }
    var indicator by rememberSaveable { mutableStateOf(true) }
    var usageOn by remember { mutableStateOf(graph.usageSource.hasAccess()) }
    var notifOn by remember { mutableStateOf(Notifications.canPost(context)) }
    var wantIsland by rememberSaveable { mutableStateOf(false) }
    var islandStyle by rememberSaveable { mutableStateOf(IslandStyle.TIME) }
    var chooseIsland by remember { mutableStateOf(false) }
    var islandOk by remember { mutableStateOf(islandReady(context)) }
    val phoneTop = rememberPhoneTop()

    LifecycleResumeEffect(Unit) {
        usageOn = graph.usageSource.hasAccess()
        notifOn = Notifications.canPost(context)
        islandOk = islandReady(context)
        onPauseOrDispose { }
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOn = it }

    fun finish() = scope.launch {
        val islandOn = wantIsland && islandOk && usageOn
        val wantsLive = usageOn && (((indicator || checkIn > 0) && notifOn) || islandOn)
        graph.settings.update {
            it.copy(
                onboarded = true, focus = focus, checkInMinutes = checkIn, indicatorOn = wantsLive,
                islandOn = islandOn, islandStyle = islandStyle,
            )
        }
        if (wantsLive) LiveSessionService.start(context)
    }

    BackHandler(enabled = step > 0) { step-- }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ora.colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp)
            .padding(top = 40.dp, bottom = 28.dp),
    ) {
        StepDots(step, 6)
        Spacer(Modifier.height(40.dp))
        AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "onboarding") { current ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (current) {
                    0 -> {
                        Text("ORA", style = Type.display, color = Ora.colors.ink)
                        Text("Your time. Your potential.", style = Type.title, color = Ora.colors.ink)
                        Text("See where your hours actually go, and make room for what matters to you.", style = Type.body, color = Ora.colors.muted)
                        Spacer(Modifier.height(24.dp))
                        PrimaryButton("Get started", { step = 1 })
                    }

                    1 -> {
                        Heading("What would you like help with?")
                        Text("Pick any that fit. This only shapes suggestions — nothing is assumed.", style = Type.body, color = Ora.colors.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            focusOptions.forEach { o -> Pill(o, o in focus, { focus = if (o in focus) focus - o else focus + o }) }
                        }
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton(if (focus.isEmpty()) "Skip" else "Continue", { step = 2 })
                    }

                    2 -> {
                        Heading("Before we ask for anything")
                        Text(
                            "ORA needs Android's Usage access to see which app is on screen and for how long. That's all it reads.",
                            style = Type.body,
                            color = Ora.colors.ink,
                        )
                        Fact("It sees", "App names, open and close times.")
                        Fact("It never sees", "Messages, what's on screen, what you type, passwords, browsing or location.")
                        Fact("It keeps it", "On this phone only. ORA has no account and no internet permission.")
                        Fact("If you say no", "You can still set goals and log time yourself. Turn it on later in Profile.")
                        Spacer(Modifier.height(8.dp))
                        if (usageOn) {
                            Text("Usage access is on.", style = Type.bodyStrong, color = Ora.colors.accent)
                            PrimaryButton("Continue", { step = 3 })
                        } else {
                            PrimaryButton("Open usage access settings", { openUsageAccessSettings(context) })
                            Note("Find ORA in the list and switch it on, then come back here.")
                            SecondaryButton("Continue without it", { step = 3 })
                        }
                    }

                    3 -> {
                        Heading("Gentle check-ins")
                        Text(
                            "If a social or video session runs long, ORA can send a quiet notification asking if it's still how you want to spend the time. It never closes apps.",
                            style = Type.body,
                            color = Ora.colors.muted,
                        )
                        Text("Check in after", style = Type.small, color = Ora.colors.muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0, 15, 20, 30).forEach { m -> Pill(if (m == 0) "Never" else "$m min", checkIn == m, { checkIn = m }) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Live session notification", style = Type.body, color = Ora.colors.ink)
                                Text("Shows the app you're in and how long you've been there.", style = Type.small, color = Ora.colors.muted)
                            }
                            Pill(if (indicator) "On" else "Off", indicator, { indicator = !indicator })
                        }
                        Note("Quiet from 10:30 PM to 7 AM by default. Change anything later in Profile.")
                        Spacer(Modifier.height(8.dp))
                        val needsPermission = (indicator || checkIn > 0) && !notifOn && Build.VERSION.SDK_INT >= 33
                        if (needsPermission) {
                            PrimaryButton("Allow notifications", { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) })
                            SecondaryButton("Not now", { step = 4 })
                        } else {
                            PrimaryButton("Continue", { step = 4 })
                        }
                    }

                    4 -> {
                        Heading("Your phone's island")
                        Text(
                            "ORA can wrap a tiny pill around your front camera, like a Dynamic Island. It shows how long you've been in an app, " +
                                "and expands gently when a session runs long.",
                            style = Type.body,
                            color = Ora.colors.muted,
                        )
                        IslandPreview(phoneTop, islandStyle)
                        Note(describePhone(phoneTop))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Dot only" to IslandStyle.DOT, "Time" to IslandStyle.TIME, "Time + reels" to IslandStyle.TIME_AND_COUNT)
                                .forEach { (label, st) -> Pill(label, islandStyle == st, { islandStyle = st }) }
                        }
                        Fact("Tap", "Opens ORA.")
                        Fact("Long-press", "Hides it for 30 minutes.")
                        Fact("Needs", "Usage access, plus one switch in Android's settings — we'll show you which.")
                        Spacer(Modifier.height(4.dp))
                        when {
                            wantIsland && islandOk -> {
                                Text("The island is ready.", style = Type.bodyStrong, color = Ora.colors.accent)
                                if (!usageOn) Note("It also needs Usage access, which you skipped. Turn that on in Profile and the island will start.")
                                PrimaryButton("Continue", { step = 5 })
                            }
                            wantIsland -> {
                                Note("Not switched on yet. Turn on “ORA island” in Accessibility settings, then come back here.")
                                PrimaryButton("Choose again", { chooseIsland = true })
                                SecondaryButton("Continue without it", { wantIsland = false; step = 5 })
                            }
                            else -> {
                                PrimaryButton("Turn it on", { chooseIsland = true })
                                SecondaryButton("Not now", { step = 5 })
                                Note("Off by default. You can turn it on any time in Profile.")
                            }
                        }
                    }

                    else -> {
                        Heading("You're set")
                        Text(
                            if (usageOn) {
                                "Android keeps a few days of usage history, so you may see some numbers straight away. Comparisons get more meaningful after a week or two."
                            } else {
                                "Without usage access the dashboard will be empty, but goals and logging work. You can switch it on any time."
                            },
                            style = Type.body,
                            color = Ora.colors.muted,
                        )
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton("Go to today", { finish() })
                    }
                }
            }
        }
    }

    IslandChooser(
        show = chooseIsland,
        onDismiss = { chooseIsland = false },
        onChoice = { tappable ->
            chooseIsland = false
            wantIsland = true
            if (tappable) openAccessibilitySettings(context) else openOverlaySettings(context)
        },
    )
}

@Composable
private fun IslandChooser(
    show: Boolean,
    onDismiss: () -> Unit,
    onChoice: (tappable: Boolean) -> Unit,
) {
    val context = LocalContext.current
    if (!show) return
    IslandSetupDialog(
        onDismiss = onDismiss,
        onTappable = { onChoice(true) },
        onDisplayOnly = { onChoice(false) },
        onAppInfo = { openAppInfo(context) },
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Fact(label: String, text: String) {
    Row {
        Text(label, style = Type.small.copy(fontWeight = FontWeight.Medium), color = Ora.colors.ink, modifier = Modifier.width(104.dp))
        Text(text, style = Type.small, color = Ora.colors.muted, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun StepDots(step: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "Step ${step + 1} of $count" }) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(width = if (i == step) 18.dp else 6.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(if (i <= step) Ora.colors.ink else Ora.colors.line),
            )
        }
    }
}

