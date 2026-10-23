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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import app.ora.R
import app.ora.core.Durations

/**
 * The optional floating "island": a small black pill drawn around the front camera.
 *
 * Needs "Display over other apps". The window is exactly the size of the pill so it never
 * catches touches meant for the app underneath. Android keeps the status bar window above all
 * app overlays, so a pill sitting around the camera can't be tapped — like the iPhone island,
 * it expands by itself when something happens instead (see [pulse]). Plain Views on purpose — it lives in a
 * service, and a Compose host there would cost more memory than the pill is worth.
 */
class IslandOverlay(private val context: Context) {

    data class Content(val app: String, val sessionStart: Long, val swipes: Int?, val noun: String)

    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: IslandView? = null
    private var params: WindowManager.LayoutParams? = null

    fun allowed(): Boolean = Settings.canDrawOverlays(context)

    fun show(content: Content) {
        if (!allowed() || isLandscape()) {
            hide()
            return
        }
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
        val (cx, top) = anchor()
        val v = IslandView(context, textTop = (statusBarBottom() - top).coerceAtLeast(0)) { w, h -> resize(w, h) }
        val p = WindowManager.LayoutParams(
            v.collapsedW, v.pillH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cx - v.collapsedW / 2
            y = top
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
            v.centerX = cx
            v
        } catch (_: Exception) {
            null // permission revoked, or the system refused the window
        }
    }

    private fun resize(width: Int, height: Int) {
        val v = view ?: return
        val p = params ?: return
        p.width = width
        p.height = height
        p.x = v.centerX - width / 2
        runCatching { wm.updateViewLayout(v, p) }
    }

    /** Where the status bar ends on screen. Its icons draw over us, so expanded text goes below this. */
    private fun statusBarBottom(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = wm.currentWindowMetrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars())
            if (insets.top > 0) return insets.top
        }
        @SuppressLint("InternalInsetsDefinition", "DiscouragedApi")
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else (24 * context.resources.displayMetrics.density).toInt()
    }

    /** Horizontal centre and top of the front camera cutout, or top-centre if there isn't one. */
    private fun anchor(): Pair<Int, Int> {
        val dm = context.resources.displayMetrics
        val fallback = dm.widthPixels / 2 to (6 * dm.density).toInt()
        if (Build.VERSION.SDK_INT < 30) return fallback
        val metrics = wm.currentWindowMetrics
        val cutout = metrics.windowInsets.displayCutout ?: return fallback
        val rect = cutout.boundingRectTop.takeUnless { it.isEmpty } ?: return fallback
        // Sit the pill so it wraps the camera: vertically centred on the hole.
        val pillH = IslandView.pillHeight(context)
        val top = (rect.centerY() - pillH / 2).coerceAtLeast(0)
        return rect.centerX() to top
    }
}

@SuppressLint("ViewConstructor")
private class IslandView(
    context: Context,
    /** Distance from the top of the pill to the bottom of the status bar. */
    private val textTop: Int,
    private val onSize: (Int, Int) -> Unit,
) : View(context) {

    companion object {
        fun pillHeight(context: Context) = (34 * context.resources.displayMetrics.density).toInt()
    }

    private val d = resources.displayMetrics.density
    val pillH = pillHeight(context)
    val collapsedW = (176 * d).toInt()
    private val expandedW = (resources.displayMetrics.widthPixels * 0.86f).toInt().coerceAtMost((360 * d).toInt())
    var centerX = 0
    // Expanded: clear the status bar band, then room for two lines of text.
    private val expandedH = maxOf(textTop, pillH / 2) + (58 * d).toInt()

    private val inter = ResourcesCompat.getFont(context, R.font.inter)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8CC2AE.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1EA.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics).coerceAtMost(15 * d)
        typeface = inter
        fontFeatureSettings = "tnum"
    }
    private val faint = Paint(text).apply { color = 0xFFA29D93.toInt() }
    private val rect = RectF()

    private var progress = 0f // 0 collapsed, 1 expanded
    private var message: Pair<String, String>? = null
    private var animator: ValueAnimator? = null
    private val collapse = Runnable {
        animateTo(0f)
        postDelayed({ message = null }, 400)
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
            contentDescription = value?.let { "${it.app}, ${Durations.short(System.currentTimeMillis() - it.sessionStart)}" }
            invalidate()
        }

    init {
        post(tick)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    fun pulse(title: String, detail: String) {
        message = title to detail
        contentDescription = "$title. $detail" // read out via the polite live region
        animateTo(1f)
    }

    fun stop() {
        removeCallbacks(tick)
        removeCallbacks(collapse)
        animator?.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            performClick()
            return true
        }
        return e.action == MotionEvent.ACTION_DOWN
    }

    override fun performClick(): Boolean {
        super.performClick()
        animateTo(if (progress < 0.5f) 1f else 0f)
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
                onSize(lerp(collapsedW, expandedW, progress), lerp(pillH, expandedH, progress))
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
        c.drawRoundRect(rect, h / 2, h / 2, bg)
        val ct = content ?: return
        val elapsed = Durations.short(System.currentTimeMillis() - ct.sessionStart)
        val pad = 14 * d
        val baseline = pillH / 2f - (text.descent() + text.ascent()) / 2

        if (progress < 0.5f) {
            // Collapsed: time to the left of the camera, swipe count to the right, hole in the gap.
            val a = 1f - progress * 2
            dot.alpha = (255 * a).toInt()
            text.alpha = (255 * a).toInt()
            faint.alpha = (255 * a).toInt()
            val gap = 18 * d
            c.drawCircle(pad, pillH / 2f, 3.5f * d, dot)
            c.drawText(elapsed, w / 2 - gap - text.measureText(elapsed), baseline, text)
            ct.swipes?.let { n -> c.drawText("$n ${ct.noun}", w / 2 + gap, baseline, faint) }
        } else {
            val a = (progress - 0.5f) * 2
            text.alpha = (255 * a).toInt()
            faint.alpha = (255 * a).toInt()
            dot.alpha = (255 * a).toInt()
            // Lines sit below the status bar band; the band itself just frames the system icons.
            val band = maxOf(textTop, pillH / 2).toFloat()
            val lineH = text.descent() - text.ascent()
            val line1 = band + 10 * d - text.ascent()
            val line2 = line1 + lineH * 1.05f
            c.drawCircle(pad + 2 * d, line1 - lineH * 0.32f, 4 * d, dot)
            val x = pad + 14 * d
            val (title, sub) = message ?: ("${ct.app} · $elapsed" to (ct.swipes?.let { "$it ${ct.noun} this session" } ?: "This session"))
            c.drawText(title, x, line1, text)
            c.drawText(sub, x, line2, faint)
        }
    }
}
