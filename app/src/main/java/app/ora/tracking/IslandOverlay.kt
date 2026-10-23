package app.ora.tracking

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import app.ora.R
import app.ora.core.Box
import app.ora.core.CollapsedLayout
import app.ora.core.Durations
import app.ora.core.IslandGeometry
import app.ora.core.IslandStyle

/**
 * The optional floating island: a small black pill wrapped around the front camera.
 *
 * Size and position come from the phone's real display cutout ([IslandGeometry]); phones without
 * one get a small pill at the top centre.
 *
 * Two ways to draw it:
 *  - [tappable] = true: an accessibility overlay, hosted by [IslandService]. Android layers these
 *    above the status bar, so the pill receives touches — tap opens ORA, long-press snoozes it.
 *  - otherwise a normal "Display over other apps" overlay. The status bar window sits above those
 *    and swallows touches, so this mode is display-only.
 *
 * Plain Views on purpose: this lives in a service, and a Compose host there would cost more memory
 * than the pill is worth.
 */
class IslandOverlay(
    private val context: Context,
    val tappable: Boolean,
    private val onOpen: () -> Unit,
    private val onSnooze: () -> Unit,
) {

    data class Content(
        val app: String,
        val sessionStart: Long,
        val swipes: Int?,
        val noun: String,
        val style: IslandStyle,
        /** True once the session has passed the user's check-in time. Turns the dot warm. */
        val nudging: Boolean,
    )

    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: IslandView? = null
    private var params: WindowManager.LayoutParams? = null

    fun canShow(): Boolean = tappable || Settings.canDrawOverlays(context)

    fun show(content: Content) {
        if (!canShow() || isLandscape()) {
            hide()
            return
        }
        // A foldable opening, or any change of display, can move the camera: measure again and rebuild if so.
        // Also rebuild if Android tore the window down (service restart, display change): a stale view would never redraw.
        if (view != null && (view?.isAttachedToWindow != true || view?.environment != environment())) hide()
        val v = view ?: attach() ?: return
        v.content = content
    }

    /** Briefly expand with a message: a check-in, or a swipe milestone. */
    fun pulse(title: String, detail: String) {
        view?.pulse(title, detail)
    }

    fun hide() {
        view?.let { v ->
            v.stop()
            runCatching { wm.removeView(v) }
        }
        view = null
        params = null
    }

    private fun isLandscape() = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun attach(): IslandView? {
        val env = environment()
        val v = IslandView(context, env, onOpen, onSnooze) { box -> moveTo(box) }
        val start = v.collapsedBox
        val p = WindowManager.LayoutParams(
            start.width, start.height,
            if (tappable) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = start.left
            y = start.top
            // Cutout modes arrived in Android 9; on 8.x there is no cutout API to opt in to.
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            title = "ORA island"
        }
        return try {
            wm.addView(v, p)
            view = v
            params = p
            v
        } catch (_: Exception) {
            null // permission revoked, or the system refused the window
        }
    }

    private fun moveTo(box: Box) {
        val v = view ?: return
        val p = params ?: return
        p.x = box.left
        p.y = box.top
        p.width = box.width
        p.height = box.height
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun environment(): Environment {
        val dm = context.resources.displayMetrics
        var screenW = dm.widthPixels
        var statusBar = statusBarFallback(dm.density)
        var cutout: Box? = null
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            screenW = metrics.bounds.width()
            val insets = metrics.windowInsets
            insets.getInsets(WindowInsets.Type.statusBars()).top.takeIf { it > 0 }?.let { statusBar = it }
            cutout = insets.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }?.let { Box(it.left, it.top, it.right, it.bottom) }
        }
        // Android 9–10 can't hand a service the cutout rectangle, so those phones get the top-centre pill.
        return Environment(cutout, screenW, statusBar, dm.density)
    }

    @SuppressLint("DiscouragedApi")
    private fun statusBarFallback(density: Float): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else (24 * density).toInt()
    }
}

private data class Environment(val cutout: Box?, val screenW: Int, val statusBarH: Int, val density: Float)

@SuppressLint("ViewConstructor")
private class IslandView(
    context: Context,
    val environment: Environment,
    private val onOpen: () -> Unit,
    private val onSnooze: () -> Unit,
    private val onFrame: (Box) -> Unit,
) : View(context) {

    private val env = environment
    private val d = env.density
    private val inter = ResourcesCompat.getFont(context, R.font.inter)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val calm = 0xFF8CC2AE.toInt()
    private val warm = 0xFFE0A15F.toInt()
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = calm }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1EA.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics).coerceAtMost(13 * d)
        typeface = inter
        fontFeatureSettings = "tnum"
    }
    private val text = Paint(small).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics).coerceAtMost(15 * d)
    }
    private val faint = Paint(text).apply { color = 0xFFA29D93.toInt() }
    private val rect = RectF()

    private var collapsed: CollapsedLayout = layoutFor(IslandStyle.TIME, "")
    private var expanded: Box = IslandGeometry.expanded(env.cutout, env.screenW, env.statusBarH, d)
    val collapsedBox: Box get() = collapsed.box

    private var frame: Box = collapsed.box
    private var progress = 0f // 0 collapsed, 1 expanded
    private var message: Pair<String, String>? = null
    private var animator: ValueAnimator? = null
    private var longPressed = false

    private val collapse = Runnable {
        animateTo(0f)
        postDelayed({ message = null }, 400)
    }
    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onSnooze()
    }
    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 1_000)
        }
    }

    var content: IslandOverlay.Content? = null
        set(value) {
            field = value
            if (value != null) {
                dot.color = if (value.nudging) warm else calm
                val next = layoutFor(value.style, collapsedLabel(value))
                if (next != collapsed) {
                    collapsed = next
                    if (progress == 0f) {
                        frame = collapsed.box
                        onFrame(frame)
                    }
                }
                contentDescription = "${value.app}, ${Durations.short(System.currentTimeMillis() - value.sessionStart)}. Tap to open ORA."
            }
            invalidate()
        }

    init {
        post(tick)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun collapsedLabel(c: IslandOverlay.Content): String {
        val time = Durations.compact(System.currentTimeMillis() - c.sessionStart)
        return when {
            c.style == IslandStyle.TIME_AND_COUNT && c.swipes != null -> "$time  ${c.swipes}"
            else -> time
        }
    }

    private fun layoutFor(style: IslandStyle, label: String): CollapsedLayout =
        IslandGeometry.collapsed(env.cutout, env.screenW, env.statusBarH, d, style, small.measureText(label.ifEmpty { "00m" }).toInt())

    fun pulse(title: String, detail: String) {
        message = title to detail
        contentDescription = "$title. $detail" // read out via the polite live region
        animateTo(1f)
    }

    fun stop() {
        removeCallbacks(tick)
        removeCallbacks(collapse)
        removeCallbacks(longPress)
        animator?.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressed = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!longPressed) performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onOpen()
        return true
    }

    private fun animateTo(target: Float) {
        removeCallbacks(collapse)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 320
            // Springy-ish ease, close to the iOS island feel without overshooting the screen edge.
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                frame = Box(
                    lerp(collapsed.box.left, expanded.left, progress),
                    lerp(collapsed.box.top, expanded.top, progress),
                    lerp(collapsed.box.right, expanded.right, progress),
                    lerp(collapsed.box.bottom, expanded.bottom, progress),
                )
                onFrame(frame)
                invalidate()
            }
            start()
        }
        if (target == 1f) postDelayed(collapse, 4_500)
    }

    private fun lerp(a: Int, b: Int, t: Float) = (a + (b - a) * t).toInt()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0f, 0f, w, h)
        val radius = minOf(h / 2, 26 * d)
        c.drawRoundRect(rect, radius, radius, bg)
        val ct = content ?: return
        val elapsed = Durations.short(System.currentTimeMillis() - ct.sessionStart)

        if (progress < 0.5f) {
            drawCollapsed(c, ct, 1f - progress * 2)
        } else {
            val a = (progress - 0.5f) * 2
            text.alpha = (255 * a).toInt()
            faint.alpha = (255 * a).toInt()
            dot.alpha = (255 * a).toInt()
            // Lines sit below the status bar band; the band itself just frames the system icons.
            val band = maxOf(env.statusBarH - frame.top, collapsed.box.height).toFloat()
            val lineH = text.descent() - text.ascent()
            val line1 = band + 10 * d - text.ascent()
            val line2 = line1 + lineH * 1.05f
            val pad = 14 * d
            c.drawCircle(pad + 2 * d, line1 - lineH * 0.32f, 4 * d, dot)
            val x = pad + 14 * d
            val (title, sub) = message ?: ("${ct.app} · $elapsed" to (ct.swipes?.let { "$it ${ct.noun} this session" } ?: "Tap to open ORA"))
            c.drawText(title, x, line1, text)
            c.drawText(sub, x, line2, faint)
        }
    }

    private fun drawCollapsed(c: Canvas, ct: IslandOverlay.Content, alpha: Float) {
        val a = (255 * alpha).toInt()
        dot.alpha = a
        small.alpha = a
        val box = collapsed.box
        val cut = env.cutout
        val midY = box.centerY - frame.top
        val ox = frame.left
        val baseline = midY - (small.descent() + small.ascent()) / 2
        val r = 2.6f * d

        if (cut != null) {
            val dotX = when {
                collapsed.showText -> (box.left + cut.left) / 2f
                IslandGeometry.dotSide(cut, env.screenW, false) == IslandGeometry.DotSide.RIGHT -> cut.right + 4 * d
                else -> cut.left - 4 * d
            }.coerceIn(box.left + r, box.right - r)
            c.drawCircle(dotX - ox, midY.toFloat(), r, dot)
            if (collapsed.showText) c.drawText(collapsedLabel(ct), cut.right + 4 * d - ox, baseline, small)
        } else {
            c.drawCircle(box.left + 10 * d - ox, midY.toFloat(), r, dot)
            if (collapsed.showText) c.drawText(collapsedLabel(ct), box.left + 18 * d - ox, baseline, small)
        }
    }
}
