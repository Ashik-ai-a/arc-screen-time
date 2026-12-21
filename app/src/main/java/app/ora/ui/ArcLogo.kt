package app.ora.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ora.ui.theme.Ora
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the ARC mark with android.graphics, so the island (a plain View in a service) and the
 * Compose screens share one drawing: a faint ring, a lit arc from 12 o'clock, and the dot at its head.
 */
class ArcPainter {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private val outline = Path()
    private val lit = Path()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)

    /**
     * [sweep] is degrees clockwise from 12 o'clock (see [app.ora.core.ArcMark]). After a full lap
     * ([laps] > 0) the ring underneath is lit brighter, so a second hour reads differently from the first.
     * [glow] (0-1) swells a soft light round the dot; at 0 there is still a faint one, so the dot looks lit.
     */
    fun draw(
        c: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        stroke: Float,
        dotRadius: Float,
        sweep: Float,
        laps: Int,
        color: Int,
        alpha: Int = 255,
        glow: Float = 0f,
    ) {
        track.strokeWidth = stroke * 0.7f
        track.color = color
        track.alpha = alpha * (if (laps > 0) 160 else 95) / 255
        arc.strokeWidth = stroke
        arc.color = color
        arc.alpha = alpha
        dot.color = color
        dot.alpha = alpha

        c.drawCircle(cx, cy, radius, track)
        if (sweep > 0f) {
            oval.set(cx - radius, cy - radius, cx + radius, cy + radius)
            c.drawArc(oval, -90f, sweep, false, arc)
        }
        val a = Math.toRadians(sweep.toDouble())
        val dx = cx + radius * sin(a).toFloat()
        val dy = cy - radius * cos(a).toFloat()
        halo.color = color
        halo.alpha = (alpha * (0.18f + 0.3f * glow)).toInt()
        c.drawCircle(dx, dy, dotRadius * (1.5f + 0.9f * glow), halo)
        c.drawCircle(dx, dy, dotRadius, dot)
    }

    /**
     * The island's version of the mark: the dot travels round a capsule (left, top, right, bottom — the
     * line it rides, such as the pill's border), starting top centre and going clockwise, with the lit
     * trail behind it. One lap is one hour, as with the ring. [drawTrack] = false when the border is
     * already drawn underneath.
     */
    fun drawOrbit(
        c: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        stroke: Float,
        dotRadius: Float,
        sweep: Float,
        laps: Int,
        color: Int,
        alpha: Int = 255,
        glow: Float = 0f,
        drawTrack: Boolean = true,
    ) {
        val r = minOf(right - left, bottom - top) / 2
        val cx = (left + right) / 2
        outline.reset()
        outline.moveTo(cx, top)
        outline.lineTo(right - r, top)
        outline.arcTo(right - 2 * r, top, right, bottom, -90f, 180f, false)
        outline.lineTo(left + r, bottom)
        outline.arcTo(left, top, left + 2 * r, bottom, 90f, 180f, false)
        outline.close()
        measure.setPath(outline, false)
        val length = measure.length

        track.strokeWidth = stroke * 0.6f
        track.color = color
        track.alpha = alpha * (if (laps > 0) 120 else 55) / 255
        if (drawTrack) c.drawPath(outline, track)

        val head = length * (sweep / 360f).coerceIn(0f, 1f)
        if (head > 0f) {
            lit.reset()
            measure.getSegment(0f, head, lit, true)
            arc.strokeWidth = stroke
            arc.color = color
            arc.alpha = alpha
            c.drawPath(lit, arc)
        }
        measure.getPosTan(head, pos, null)
        halo.color = color
        halo.alpha = (alpha * (0.2f + 0.3f * glow)).toInt()
        c.drawCircle(pos[0], pos[1], dotRadius * (1.4f + 0.7f * glow), halo)
        dot.color = color
        dot.alpha = alpha
        c.drawCircle(pos[0], pos[1], dotRadius, dot)
    }
}

/**
 * The ARC logo. With [sweep] it shows that position; without, the dot slowly goes round,
 * the way it does in the island as the minutes pass.
 */
@Composable
fun ArcLogo(modifier: Modifier = Modifier, size: Dp = 64.dp, color: Color = Ora.colors.accent, sweep: Float? = null) {
    val painter = remember { ArcPainter() }
    val t = rememberInfiniteTransition(label = "arc")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(12_000, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val turning = sweep ?: spin
    val glow by t.animateFloat(0f, 0.6f, infiniteRepeatable(tween(1_400), RepeatMode.Reverse), label = "glow")
    androidx.compose.foundation.Canvas(modifier.size(size).semantics { contentDescription = "ARC logo" }) {
        val s = this.size.minDimension
        drawIntoCanvas {
            painter.draw(
                it.nativeCanvas,
                cx = this.size.width / 2, cy = this.size.height / 2,
                radius = s * 0.36f, stroke = s * 0.075f, dotRadius = s * 0.1f,
                sweep = turning, laps = 0, color = color.toArgb(), glow = glow,
            )
        }
    }
}
