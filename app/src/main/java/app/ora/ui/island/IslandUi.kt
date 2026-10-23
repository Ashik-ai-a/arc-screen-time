package app.ora.ui.island

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.ora.core.Box
import app.ora.core.CutoutKind
import app.ora.core.IslandGeometry
import app.ora.core.IslandStyle
import app.ora.tracking.IslandService
import app.ora.ui.Note
import app.ora.ui.QuietButton
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.delay

/** What the top of this phone looks like, as far as the island is concerned. */
data class PhoneTop(val cutout: Box?, val screenW: Int, val statusBarH: Int, val density: Float) {
    val kind: CutoutKind get() = IslandGeometry.kind(cutout, screenW)
}

@Composable
fun rememberPhoneTop(): PhoneTop {
    val view = LocalView.current
    val dm = LocalContext.current.resources.displayMetrics
    fun read(): PhoneTop {
        val insets = ViewCompat.getRootWindowInsets(view)
        val rect = insets?.displayCutout?.boundingRects
            ?.filter { it.top <= 2 && it.height() < dm.heightPixels / 4 }
            ?.minByOrNull { it.width() * it.height() }
        val status = insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top?.takeIf { it > 0 } ?: (24 * dm.density).toInt()
        return PhoneTop(rect?.let { Box(it.left, it.top, it.right, it.bottom) }, dm.widthPixels, status, dm.density)
    }

    var top by remember { mutableStateOf(read()) }
    // Window insets can arrive a moment after first composition.
    LaunchedEffect(view) {
        delay(250)
        top = read()
    }
    return top
}

/** What to tell the user about *their* phone. */
fun describePhone(top: PhoneTop): String = when (top.kind) {
    CutoutKind.CENTRED -> "Your front camera sits at the top centre, so the island wraps around it."
    CutoutKind.CORNER -> "Your front camera is off to one side. The island becomes a tiny dot beside it, so it never covers your status icons."
    CutoutKind.NONE -> "Your phone has no camera cutout, so the island floats as a small pill at the top centre."
}

/** The island drawn on this phone's real cutout, at close to real size. */
@Composable
fun IslandPreview(top: PhoneTop, style: IslandStyle, modifier: Modifier = Modifier) {
    val c = Ora.colors
    val measurer = rememberTextMeasurer()
    val label = if (style == IslandStyle.TIME_AND_COUNT) "12m  18" else "12m"
    val textStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF4F1EA))
    val textW = remember(label, style) { measurer.measure(label, textStyle).size.width }
    val layout = IslandGeometry.collapsed(top.cutout, top.screenW, top.statusBarH, top.density, style, textW)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(84.dp)
            .semantics { contentDescription = "Preview of the island on your phone. ${describePhone(top)}" },
    ) {
        val f = size.width / top.screenW
        // The label is measured at real size for the geometry, so draw it at real size × the preview scale.
        val scaled = textStyle.copy(fontSize = (11.sp.toPx() * f).toSp())
        fun rr(b: Box, color: Color, radius: Float) = drawRoundRect(
            color, Offset(b.left * f, b.top * f), Size(b.width * f, b.height * f), CornerRadius(radius * f, radius * f),
        )

        // The phone's top edge: taller than the box, then clipped, so only the top corners are round.
        clipRect {
            drawRoundRect(Color(0xFFEDE9DF), Offset.Zero, Size(size.width, size.height * 2), CornerRadius(34f, 34f))
        }
        // Status bar stand-ins: a clock on the left, three small icons on the right.
        val sbMid = top.statusBarH * f / 2 + 4f
        drawRoundRect(Color(0xFFBDB8AC), Offset(28f, sbMid - 4f), Size(46f, 8f), CornerRadius(4f, 4f))
        for (i in 0 until 3) drawCircle(Color(0xFFBDB8AC), 6f, Offset(size.width - 34f - i * 22f, sbMid))

        top.cutout?.let { rr(it, Color.Black, minOf(it.width, it.height) / 2f) }

        val box = layout.box
        rr(box, Color.Black, box.height / 2f)
        val midY = box.centerY * f
        val dotR = 2.6f * top.density * f
        val dotColor = Color(0xFF8CC2AE)
        val cut = top.cutout
        if (cut != null) {
            val dotX = when {
                layout.showText -> (box.left + cut.left) / 2f
                IslandGeometry.dotSide(cut, top.screenW, false) == IslandGeometry.DotSide.RIGHT -> cut.right + 4 * top.density
                else -> cut.left - 4 * top.density
            }.coerceIn(box.left + 2.6f * top.density, box.right - 2.6f * top.density) * f
            drawCircle(dotColor, dotR, Offset(dotX, midY))
            if (layout.showText) {
                val measured = measurer.measure(label, scaled)
                drawText(measurer, label, Offset((cut.right + 4 * top.density) * f, midY - measured.size.height / 2f), scaled)
            }
        } else {
            drawCircle(dotColor, dotR, Offset((box.left + 10 * top.density) * f, midY))
            if (layout.showText) {
                val measured = measurer.measure(label, scaled)
                drawText(measurer, label, Offset((box.left + 18 * top.density) * f, midY - measured.size.height / 2f), scaled)
            }
        }
    }
}

fun islandServiceEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(context, IslandService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
}

fun overlayAllowed(context: Context): Boolean = Settings.canDrawOverlays(context)

/** The island needs one of its two permissions. */
fun islandReady(context: Context): Boolean = islandServiceEnabled(context) || overlayAllowed(context)

/**
 * "How should the island work?" — two honest options. Shown before sending anyone off to Android's settings.
 */
@Composable
fun IslandSetupDialog(
    onDismiss: () -> Unit,
    onTappable: () -> Unit,
    onDisplayOnly: () -> Unit,
    onAppInfo: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ora.colors.raised,
        title = { Text("How should the island work?", style = Type.heading, color = Ora.colors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Option(
                    title = "Tappable (recommended)",
                    body = "Tap the island to open ORA; long-press to hide it for 30 minutes. Uses an Android accessibility switch named “ORA island”. " +
                        "It only draws the pill — it cannot read your screen or see other apps. " +
                        "Android will then show a standard “full control” warning; it shows the same one for every accessibility service.",
                    onClick = onTappable,
                )
                Option(
                    title = "Display only",
                    body = "Shows the island but can't be tapped, because Android puts its status bar above ordinary overlays. " +
                        "Uses “Display over other apps”.",
                    onClick = onDisplayOnly,
                )
                Note("Installed from a file and the switch is greyed out? Open ORA's app info, tap ⋮ and choose “Allow restricted settings”.")
                QuietButton("Open app info", onAppInfo, color = Ora.colors.accent)
            }
        },
        confirmButton = {},
        dismissButton = { QuietButton("Not now", onDismiss, color = Ora.colors.muted) },
    )
}

@Composable
private fun Option(title: String, body: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(title, style = Type.bodyStrong, color = Ora.colors.accent)
        Spacer(Modifier.height(2.dp))
        Text(body, style = Type.small, color = Ora.colors.muted)
    }
}
