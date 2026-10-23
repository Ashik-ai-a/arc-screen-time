package app.ora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ora.OraApp
import app.ora.core.Change
import app.ora.core.Durations
import app.ora.ui.theme.Ora
import app.ora.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Ora.colors.muted) {
    Text(text.uppercase(), style = Type.eyebrow, color = color, modifier = modifier)
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Ora.colors.line))
}

/** "5h 24m" with the units set smaller than the numbers. */
@Composable
fun BigDuration(ms: Long, modifier: Modifier = Modifier, color: Color = Ora.colors.ink) {
    val text = Durations.short(ms)
    val styled = buildAnnotatedString {
        text.forEach { ch ->
            when {
                ch.isLetter() -> withStyle(SpanStyle(fontFamily = Type.heroUnit.fontFamily, fontSize = Type.heroUnit.fontSize, color = Ora.colors.muted)) { append(ch) }
                ch == ' ' -> append("  ")
                else -> append(ch)
            }
        }
    }
    Text(styled, style = Type.hero, color = color, modifier = modifier.semantics { contentDescription = spoken(ms) })
}

fun spoken(ms: Long): String {
    val m = ms / 60_000
    val h = m / 60
    val r = m % 60
    return when {
        m == 0L -> "less than a minute"
        h == 0L -> "$r minutes"
        r == 0L -> "$h hours"
        else -> "$h hours $r minutes"
    }
}

/** Neutral wording: more or less isn't good or bad until the user says what they want. */
fun Change.describe(against: String): String? {
    if (deltaMs == 0L) return "Same as $against"
    val amount = Durations.short(kotlin.math.abs(deltaMs))
    val word = if (deltaMs < 0) "less" else "more"
    val pct = percent?.let { " (${if (it > 0) "+" else ""}$it%)" } ?: ""
    return "$amount $word than $against$pct"
}

@Composable
fun StackedBar(parts: List<Pair<Color, Long>>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val total = parts.sumOf { it.second }.coerceAtLeast(1)
    val gap = with(LocalDensity.current) { 2.dp.toPx() }
    val empty = Ora.colors.line
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2))) {
        if (parts.isEmpty()) {
            drawRect(empty)
            return@Canvas
        }
        var x = 0f
        parts.forEach { (color, v) ->
            val w = size.width * v / total
            if (w > gap) drawRect(color, Offset(x, 0f), Size(w - gap, size.height))
            x += w
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** Simple vertical bars. Used for hours of a day and days of a week/month. */
@Composable
fun Bars(
    values: List<Long>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    highlight: Int = -1,
    height: Dp = 120.dp,
    description: String,
) {
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1)
    val c = Ora.colors
    Column(modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = (slot * 0.62f).coerceAtMost(28.dp.toPx())
            val r = (barW / 2).coerceAtMost(4.dp.toPx())
            // baseline
            drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            values.forEachIndexed { i, v ->
                val h = size.height * v / max
                if (h <= 0f) return@forEachIndexed
                val x = i * slot + (slot - barW) / 2
                drawRoundRect(
                    color = if (i == highlight || highlight < 0) c.accent else c.accent.copy(alpha = 0.35f),
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            labels.forEach {
                Text(it, style = Type.eyebrow, color = c.faint, modifier = Modifier.weight(1f), maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, color: Color = Ora.colors.accent) {
    val track = Ora.colors.line
    Canvas(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))) {
        drawRect(track)
        drawRect(color, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
    }
}

@Composable
fun Ring(fraction: Float, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val c = Ora.colors
    Canvas(modifier.size(size)) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(c.line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(c.accent, -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

@Composable
fun AppIcon(pkg: String, size: Dp = 28.dp) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    // Decoding icons is slow enough to drop frames while scrolling, so do it off the main thread.
    val bmp by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { (context.applicationContext as OraApp).graph.apps.icon(pkg, px) }
    }
    val b = bmp
    if (b != null) {
        Image(b, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(Ora.colors.line))
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ora.colors
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(if (selected) Modifier.background(c.ink) else Modifier.border(1.dp, c.line, RoundedCornerShape(20.dp)))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.small, color = if (selected) c.bg else c.ink)
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Ora.colors
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) c.ink else c.line)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.bodyStrong, color = if (enabled) c.bg else c.faint)
    }
}

/** Full-width, low-emphasis action that sits under a [PrimaryButton]. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.bodyStrong, color = Ora.colors.muted)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Ora.colors.ink) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.bodyStrong, color = color)
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Type.small, color = Ora.colors.muted, modifier = modifier)
}

/** One line in a list: leading content, title + subtitle, trailing value. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    valueSub: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body, color = Ora.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Type.small, color = Ora.colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(value, style = Type.number, color = Ora.colors.ink)
                if (valueSub != null) Text(valueSub, style = Type.small, color = Ora.colors.faint)
            }
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Ora.colors
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(c.line.copy(alpha = 0.6f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) c.raised else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = Type.small, color = if (on) c.ink else c.muted)
            }
        }
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Eyebrow(title, Modifier.weight(1f))
            trailing?.invoke()
        }
        content()
    }
}
