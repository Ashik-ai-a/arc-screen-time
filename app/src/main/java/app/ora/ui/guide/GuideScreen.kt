package app.ora.ui.guide

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.ora.AppGraph
import app.ora.R
import app.ora.tracking.Notifications
import app.ora.ui.Note
import app.ora.ui.Pill
import app.ora.ui.QuietButton
import app.ora.ui.island.islandServiceEnabled
import app.ora.ui.island.overlayAllowed
import app.ora.ui.openAccessibilitySettings
import app.ora.ui.openAppInfo
import app.ora.ui.openNotificationSettings
import app.ora.ui.openOverlaySettings
import app.ora.ui.openUsageAccessSettings
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type

/**
 * Every switch ARC needs, in the order to flip them, each with a picture of the page and the switch
 * circled, a button that opens that page, and a tick once it's done. Android won't let an app turn these
 * on itself, and the pages are hard to find, so this is the short way through.
 *
 * The pictures are from a Pixel. Other phones word and colour these pages a little differently, but the
 * switch is the same; the two pages Pixels don't have (restricted settings, OnePlus Live Alerts) are drawn.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen(graph: AppGraph, onBack: () -> Unit) {
    val context = LocalContext.current
    var usage by remember { mutableStateOf(graph.usageSource.hasAccess()) }
    var island by remember { mutableStateOf(islandServiceEnabled(context)) }
    var overlay by remember { mutableStateOf(overlayAllowed(context)) }
    var notify by remember { mutableStateOf(Notifications.canPost(context)) }
    var promote by remember { mutableStateOf(Notifications.canPromote(context)) }
    var battery by remember { mutableStateOf(runsFreely(context)) }
    var brand by remember { mutableStateOf(PhoneBrand.ofThisPhone()) }

    LifecycleResumeEffect(Unit) {
        usage = graph.usageSource.hasAccess()
        island = islandServiceEnabled(context)
        overlay = overlayAllowed(context)
        notify = Notifications.canPost(context)
        promote = Notifications.canPromote(context)
        battery = runsFreely(context)
        onPauseOrDispose { }
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 16.dp, bottom = 40.dp),
    ) {
        QuietButton("‹ Back", onBack, color = Ora.colors.muted)
        Text("Set-up guide", style = Type.title, color = Ora.colors.ink, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        val done = listOf(usage, island, overlay, notify, battery).count { it }
        Note("Android asks you to switch these on yourself. Tap each button, flip the switch circled in the picture, then come back. $done of 5 done.")
        Spacer(Modifier.height(14.dp))
        Text("Your phone", style = Type.small, color = Ora.colors.muted)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PhoneBrand.entries.forEach { b -> Pill(b.label, brand == b, { brand = b }) }
        }
        Note(
            "Picked for this phone. The buttons open each page directly; the paths are there if a phone opens somewhere else. " +
                "Can't find a page? Type its name into the search bar at the top of Settings.",
            Modifier.padding(top = 8.dp),
        )
        var n = 0

        Step(
            ++n, "Usage access", "So ARC knows which app is open and for how long.",
            "Find ARC, then turn on “Permit access to app usage data”.",
            done = usage, action = "Open usage access", onAction = { openUsageAccessSettings(context) }, path = brand.usage,
        ) { if (brand == PhoneBrand.PIXEL) Shot(R.drawable.guide_usage) else PathMock(brand.usage) }

        Step(
            ++n, "The island switch", "Lets ARC draw the island round your camera and make it tappable.",
            "Under Downloaded apps (on some phones, Installed apps), tap ARC island, then turn on “Use ARC island”.",
            done = island, action = "Open accessibility", onAction = { openAccessibilitySettings(context) }, path = brand.accessibility,
        ) {
            if (brand == PhoneBrand.PIXEL) {
                Shot(R.drawable.guide_accessibility)
                Spacer(Modifier.height(8.dp))
                Shot(R.drawable.guide_accessibility_on)
            } else {
                PathMock(brand.accessibility, last = "Use ARC island")
            }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            Step(
                ++n, "Only if that switch is grey", "Android blocks this switch for apps installed from a file until you allow it once.",
                "Open ARC's App info, tap ⋮ at the top right, then “Allow restricted settings”. Go back and do step 2 again.",
                done = island, action = "Open App info", onAction = { openAppInfo(context) },
            ) { RestrictedMock() }
        }

        Step(
            ++n, "Display over other apps", "Needed for the liquid and the wall, and for the island if step 2 is off.",
            "Find ARC in the list, then turn on “Allow display over other apps”.",
            done = overlay, action = "Open the setting", onAction = { openOverlaySettings(context) }, path = brand.overlay,
        ) { if (brand == PhoneBrand.PIXEL) Shot(R.drawable.guide_overlay) else PathMock(brand.overlay) }

        Step(
            ++n, "Notifications", "ARC's live time, and the island on phones without one, live here.",
            "Tap Allow when asked.",
            done = notify, action = "Allow notifications",
            onAction = {
                if (!notify && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings(context)
            },
        ) { }

        Step(
            ++n, "Keep ARC running", "Phones close apps in the background to save battery. Then the island, the time and the limits stop until you open ARC again.",
            "Allow ARC to run in the background, with no battery restrictions." + (brand.autostart?.let { "\n\nThis phone also has an auto-start switch: $it" } ?: ""),
            done = battery, action = "Allow background use", onAction = { askToRunFreely(context) }, path = brand.battery,
        ) {
            PathMock(brand.battery)
            brand.autostart?.let { Spacer(Modifier.height(8.dp)); PathMock(it) }
        }

        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 gives every app its own "Live updates" switch, and it can start off. Without it the
            // phone's island never shows ARC, whatever else is on.
            Step(
                ++n, "The phone's own island", "Only if you use the phone's island instead of ARC's.",
                "In ARC's notification settings, turn on “Live updates”.",
                done = promote, action = "Open notification settings", onAction = { openNotificationSettings(context) }, path = brand.island,
            ) { Shot(R.drawable.guide_live_updates) }
            if (brand == PhoneBrand.ONEPLUS) Step(
                ++n, "OnePlus: Live Alerts", "OnePlus asks once more, in its own settings.",
                "Settings → Notifications & Quick Settings → Live Alerts → turn on ARC.",
                done = null, action = "Open Settings",
                onAction = { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } },
            ) { LiveAlertsMock() }
        }
    }
}

@Composable
private fun Step(
    n: Int,
    title: String,
    why: String,
    how: String,
    done: Boolean?,
    action: String,
    onAction: () -> Unit,
    path: String? = null,
    picture: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Ora.colors.raised)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(if (done == true) Ora.colors.accent else Ora.colors.line),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (done == true) "✓" else "$n", style = Type.small, color = if (done == true) Ora.colors.onAccent else Ora.colors.ink)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.bodyStrong, color = Ora.colors.ink)
                Text(if (done == true) "Done" else why, style = Type.small, color = if (done == true) Ora.colors.accent else Ora.colors.muted)
            }
        }
        if (done != true) {
            Spacer(Modifier.height(12.dp))
            picture()
            Spacer(Modifier.height(10.dp))
            Text(how, style = Type.body, color = Ora.colors.ink)
            if (path != null) Text(if ("→" in path) "By hand: $path" else path, style = Type.small, color = Ora.colors.muted, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                QuietButton("$action ›", onAction, color = Ora.colors.accent)
            }
        }
    }
}

@Composable
private fun Shot(@DrawableRes id: Int) {
    Image(
        painterResource(id),
        contentDescription = null,
        contentScale = ContentScale.FillWidth,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, Ora.colors.line, RoundedCornerShape(14.dp)),
    )
}

// Drawn stand-ins for the two pages a Pixel doesn't show, in the same look as the screenshots.
private val Page = Color(0xFFEDEBF4)
private val Card = Color(0xFFF7F5FC)
private val Text1 = Color(0xFF1F1F27)
private val Text2 = Color(0xFF5E5C6A)
private val Ring = Color(0xFFE07828)
private val On = Color(0xFF4B5C8C)

@Composable
private fun MockPage(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Page).border(1.dp, Ora.colors.line, RoundedCornerShape(14.dp)).padding(14.dp),
    ) {
        Text(title, fontSize = 20.sp, color = Text1)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun MockRow(text: String, sub: String? = null, toggle: Boolean? = null, circled: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Card)
            .then(if (circled) Modifier.border(3.dp, Ring, RoundedCornerShape(14.dp)) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 15.sp, color = Text1)
            if (sub != null) Text(sub, fontSize = 12.sp, color = Text2)
        }
        if (toggle != null) {
            Box(
                Modifier.size(width = 44.dp, height = 26.dp).clip(CircleShape).background(if (toggle) On else Color(0xFFD9D7E0)).padding(3.dp),
                contentAlignment = if (toggle) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White)) }
        }
    }
}

@Composable
private fun RestrictedMock() = MockPage("App info                                   ⋮") {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(230.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(4.dp)) {
            Text("Uninstall updates", fontSize = 14.sp, color = Text2, modifier = Modifier.padding(10.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(3.dp, Ring, RoundedCornerShape(8.dp))) {
                Text("Allow restricted settings", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Text1, modifier = Modifier.padding(10.dp))
            }
        }
    }
}

@Composable
private fun LiveAlertsMock() = MockPage("Live Alerts") {
    MockRow("Live Alerts", toggle = true)
    Spacer(Modifier.height(6.dp))
    Text("Apps", fontSize = 13.sp, color = On)
    MockRow("ARC", toggle = true, circled = true)
    MockRow("YouTube Music", toggle = true)
}

/** A drawn page for a brand without a screenshot: the menus to open, in order, ending on the switch. */
@Composable
private fun PathMock(path: String, last: String? = null) {
    // Only the route itself: drop the extra sentences and the "(OxygenOS 15: …)" asides.
    val route = path.substringBefore(". ").replace(Regex("\\s*\\([^)]*\\)"), "").trim()
    val parts = route.split("→").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 2) return
    MockPage(parts.first()) {
        // A choice ("Unrestricted", "No restrictions") is picked, not switched, so it gets no switch.
        val choice = parts.last().lowercase().let { it.startsWith("unrestricted") || it.startsWith("no restrictions") || it.startsWith("always allow") || it == "allow" }
        parts.drop(1).forEachIndexed { i, p ->
            val end = i == parts.size - 2 && last == null
            MockRow(p, toggle = if (end && !choice) true else null, circled = end)
        }
        if (last != null) MockRow(last, toggle = true, circled = true)
    }
}

/** True when the phone won't stop ARC in the background to save battery. */
private fun runsFreely(context: android.content.Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

@android.annotation.SuppressLint("BatteryLife") // ARC's island and limits must keep running; the user agrees on the system's own dialog.
private fun askToRunFreely(context: android.content.Context) {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    if (runCatching { context.startActivity(ask) }.isFailure) openAppInfo(context)
}
