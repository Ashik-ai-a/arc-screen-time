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
import app.ora.ui.ArcLogo
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.PrimaryButton
import app.ora.ui.SecondaryButton
import app.ora.ui.island.ISLAND_STYLES
import app.ora.ui.island.IslandPreview
import app.ora.ui.island.describeStyle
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var islandStyle by rememberSaveable { mutableStateOf(IslandStyle.PEEK) }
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
        // Saving "onboarded" swaps this screen out, which cancels this scope. Without NonCancellable the
        // service start below never ran, and the island only appeared the next time ARC was opened.
        withContext(NonCancellable) {
            graph.settings.update {
                it.copy(
                    onboarded = true, focus = focus, checkInMinutes = checkIn, indicatorOn = wantsLive,
                    islandOn = islandOn, islandStyle = islandStyle,
                )
            }
            if (wantsLive) LiveSessionService.start(context)
        }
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
        StepDots(step, 7)
        Spacer(Modifier.height(40.dp))
        AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "onboarding") { current ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (current) {
                    0 -> {
                        ArcLogo(size = 72.dp)
                        Text("ARC", style = Type.display, color = Ora.colors.ink)
                        Text("Your time. Your trajectory.", style = Type.title, color = Ora.colors.ink)
                        Text(
                            "A screen-time app that keeps your time where you can see it, and lets you put a price on the time you didn't plan to spend.",
                            style = Type.body, color = Ora.colors.muted,
                        )
                        Spacer(Modifier.height(24.dp))
                        PrimaryButton("See what it does", { step = 1 })
                    }

                    1 -> {
                        Heading("What ARC does")
                        Feature("Counts your time", "Every app, every day: how long, how often, and how many reels or shorts you swiped through.")
                        Feature("Shows it as you go", "A small island round your front camera (or your phone's own island) shows the app you're in and its time today.")
                        Feature("Limits you can see coming", "Give an app a daily limit. Past half of it, liquid drips from the island. When it's spent, a dark see-through wall covers the app.")
                        Feature("More time costs what you decide", "From the wall you can take 10 more minutes or an hour, at a price you set (₹1 and ₹6 to start, or free). Your UPI app pays it to a UPI ID you choose: your savings, a friend, a charity. ARC never touches the money.")
                        Feature("Gentle check-ins", "After a long scroll, a quiet note asks if it's still how you want to spend the time.")
                        Spacer(Modifier.height(4.dp))
                        Heading("What it never does")
                        Note("No account, no ads, no internet permission: nothing leaves this phone. It never reads your messages or what's on screen, and it never closes an app. Everything can be switched off.")
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton("Set it up", { step = 2 })
                    }

                    2 -> {
                        Heading("What would you like help with?")
                        Text("Pick any that fit. This only shapes suggestions — nothing is assumed.", style = Type.body, color = Ora.colors.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            focusOptions.forEach { o -> Pill(o, o in focus, { focus = if (o in focus) focus - o else focus + o }) }
                        }
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton(if (focus.isEmpty()) "Skip" else "Continue", { step = 3 })
                    }

                    3 -> {
                        Heading("Before we ask for anything")
                        Text(
                            "ARC needs Android's Usage access to see which app is on screen and for how long. That's all it reads.",
                            style = Type.body,
                            color = Ora.colors.ink,
                        )
                        Fact("It sees", "App names, open and close times.")
                        Fact("It never sees", "Messages, what's on screen, what you type, passwords, browsing or location.")
                        Fact("It keeps it", "On this phone only. ARC has no account and no internet permission.")
                        Fact("If you say no", "You can still set goals and log time yourself. Turn it on later in Profile.")
                        Spacer(Modifier.height(8.dp))
                        if (usageOn) {
                            Text("Usage access is on.", style = Type.bodyStrong, color = Ora.colors.accent)
                            PrimaryButton("Continue", { step = 4 })
                        } else {
                            PrimaryButton("Open usage access settings", { openUsageAccessSettings(context) })
                            Note("Find ARC in the list and switch it on, then come back here.")
                            SecondaryButton("Continue without it", { step = 4 })
                        }
                    }

                    4 -> {
                        Heading("Gentle check-ins")
                        Text(
                            "If a social or video session runs long, ARC can send a quiet notification asking if it's still how you want to spend the time. It never closes apps.",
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
                            SecondaryButton("Not now", { step = 5 })
                        } else {
                            PrimaryButton("Continue", { step = 5 })
                        }
                    }

                    5 -> {
                        Heading("Your phone's island")
                        if (Build.VERSION.SDK_INT >= 36) {
                            // Android 16 phones draw Live Updates in their own island (OnePlus: Live Alerts).
                            // That is the real thing — the phone's size, animations and swipes — so it comes first.
                            Text(
                                "Your phone has its own island. ARC can show there: the app you're in, its time today, and a dot that moves along each minute. " +
                                    "It sits beside music or a call and never covers notifications.",
                                style = Type.body,
                                color = Ora.colors.ink,
                            )
                            Note("On OnePlus: Settings → Notifications & Quick Settings → Live Alerts → turn on ARC. On other phones it shows in the status bar by itself.")
                            if (!wantIsland) {
                                PrimaryButton("Use my phone's island", { step = 6 })
                                Spacer(Modifier.height(4.dp))
                                Text("Or ARC's own floating pill, for phones that don't show Live Updates:", style = Type.small, color = Ora.colors.muted)
                            }
                        }
                        if (!phoneTop.fits) {
                            Note(describePhone(phoneTop))
                            PrimaryButton("Continue", { step = 6 })
                        } else {
                        Text(
                            "ARC can wrap a tiny pill around your front camera, like a Dynamic Island. It shows the app you're in and its screen time today, " +
                                "with a dot that moves round the outside each minute.",
                            style = Type.body,
                            color = Ora.colors.muted,
                        )
                        IslandPreview(phoneTop, islandStyle)
                        Note(describePhone(phoneTop))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ISLAND_STYLES
                                .forEach { (label, st) -> Pill(label, islandStyle == st, { islandStyle = st }) }
                        }
                        Note(describeStyle(islandStyle))
                        Fact("Tap or hold", "Opens a card with this app's time today.")
                        Fact("Swipe", "Jumps back to the app you used before.")
                        Fact("Needs", "Usage access, plus one switch in Android's settings — we'll show you which.")
                        Spacer(Modifier.height(4.dp))
                        when {
                            wantIsland && islandOk -> {
                                Text("The island is ready.", style = Type.bodyStrong, color = Ora.colors.accent)
                                if (!usageOn) Note("It also needs Usage access, which you skipped. Turn that on in Profile and the island will start.")
                                PrimaryButton("Continue", { step = 6 })
                            }
                            wantIsland -> {
                                Note("Not switched on yet. Turn on “ARC island” in Accessibility settings, then come back here.")
                                PrimaryButton("Choose again", { chooseIsland = true })
                                SecondaryButton("Continue without it", { wantIsland = false; step = 6 })
                            }
                            else -> {
                                PrimaryButton("Turn it on", { chooseIsland = true })
                                SecondaryButton("Not now", { step = 6 })
                                Note("Off by default. You can turn it on any time in Profile.")
                            }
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
                        Fact("Limits", "Profile → Limits: pick apps, set a daily limit, the prices and your UPI ID.")
                        Fact("Set-up guide", "Profile → Permissions → Set-up guide: every switch, with pictures for your phone's brand.")
                        Fact("Widget", "Hold your home screen → Widgets → ARC, for today's time at a glance.")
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
private fun Feature(title: String, text: String) {
    Row {
        Box(Modifier.padding(top = 7.dp).size(7.dp).clip(CircleShape).background(Ora.colors.accent))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyStrong, color = Ora.colors.ink)
            Text(text, style = Type.small, color = Ora.colors.muted)
        }
    }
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

