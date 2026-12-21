package app.ora.tracking

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.DisplayCutout
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import app.ora.R
import app.ora.core.ArcMark
import app.ora.core.Box
import app.ora.core.CollapsedLayout
import app.ora.core.Durations
import app.ora.core.IslandGeometry
import app.ora.core.IslandStyle
import app.ora.ui.ArcPainter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The optional floating island, sized and styled like the phone's own (measured on a OnePlus Nord 6):
 * a black capsule with a thin grey border round the front camera, the app in front as a rounded-square
 * icon on the left, and that app's screen time today on the right. On the home screen and in ARC it shows
 * the day's total instead. A dot rides the border, one step a minute, one lap an hour.
 *
 * Tap or hold it in any app and it opens into a card — the app's time today, this visit, all apps today,
 * the reel count — with "Open ARC" and "Take a break". Tap outside or wait and it folds back. Swipe it
 * sideways to jump back to the app used before this one, and again to come back.
 *
 * While the phone's own island is busy (music from another app, a call), ARC never sits on top of it:
 * it becomes a small circle just to its right, the way phones show a second live item.
 *
 * Two ways to draw it:
 *  - [tappable] = true: an accessibility overlay, hosted by [IslandService]. Android layers these
 *    above the status bar, so the pill receives touches.
 *  - otherwise a normal "Display over other apps" overlay. The status bar window sits above those
 *    and swallows touches, so this mode is display-only.
 *
 * Smoothness: the window is resized only when the island changes state (resting ↔ card ↔ beside), never
 * per frame; every animation is drawn inside a window that already fits it.
 *
 * Plain Views on purpose: this lives in a service, and a Compose host there would cost more memory
 * than the pill is worth.
 */
class IslandOverlay(
    private val context: Context,
    val tappable: Boolean,
    private val onOpen: () -> Unit,
    private val onBreak: () -> Unit,
    private val onSwitch: () -> Unit,
) {

    data class Content(
        /** Package of the app in front, or null on the home screen and in ARC. */
        val pkg: String?,
        val app: String?,
        val icon: Drawable?,
        /** What the pill shows, as of [at]: this app's time today, or all apps' on the home screen. */
        val shownMs: Long,
        /** All apps today, as of [at]. */
        val todayMs: Long,
        /** How long this visit to the app has lasted, as of [at]; null when no app is in front. */
        val sessionMs: Long?,
        val at: Long,
        val swipes: Int?,
        val noun: String,
        val style: IslandStyle,
        /** True once the session has passed the user's check-in time. Turns the mark warm. */
        val nudging: Boolean,
        /** The phone's own island is showing something else: step aside to a small circle beside it. */
        val besideSystem: Boolean = false,
    ) {
        private fun running(now: Long) = if (pkg != null) (now - at).coerceAtLeast(0) else 0

        fun shown(now: Long): Long = shownMs + running(now)

        fun today(now: Long): Long = todayMs + running(now)

        fun session(now: Long): Long? = sessionMs?.let { it + running(now) }
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: IslandView? = null
    private var params: WindowManager.LayoutParams? = null

    fun canShow(): Boolean = tappable || Settings.canDrawOverlays(context)

    /**
     * Set when Android refused the window. For the tappable kind that means the island service was dropped
     * without being told (some phones do this to save battery); the caller then falls back to display-only.
     */
    var refused = false
        private set

    fun show(content: Content) {
        if (!canShow() || isLandscape()) {
            hide()
            return
        }
        // A foldable opening, or any change of display, can move the camera: measure again and rebuild if so.
        // Also rebuild if Android tore the window down (service restart, display change): a stale view would never redraw.
        // Only a view that *was* attached counts as torn down — a fresh one attaches on the next frame.
        if (view != null && (view?.detached == true || view?.environment != environment())) hide()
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

    private fun isLandscape() = isSideways(context)

    private fun attach(): IslandView? {
        val env = environment()
        val v = IslandView(context, env, onOpen, onBreak, onSwitch) { box -> moveTo(box) }
        val start = v.window
        val p = WindowManager.LayoutParams(
            start.width, start.height,
            if (tappable) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Watch-outside: a tap anywhere else folds the open card back, like a system island.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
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
            title = "ARC island"
        }
        return try {
            wm.addView(v, p)
            view = v
            params = p
            v
        } catch (e: Exception) {
            // Permission revoked, or the system refused the window.
            android.util.Log.w("ArcIsland", "Couldn't add the island (tappable=$tappable)", e)
            refused = true
            null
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
            // Ignoring visibility: full-screen video hides the status bar, and reading the visible inset there made
            // the measurements flip on every app switch, which tore the island down and rebuilt it each time.
            insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.takeIf { it > 0 }?.let { statusBar = it }
            cutout = topCameraHole(insets.displayCutout)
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

/**
 * The camera hole at the top of the screen, in screen pixels: its real outline where Android gives one
 * (12+), else a guess from the reported box. The box alone is often the full height of the status bar.
 */
fun topCameraHole(cutout: DisplayCutout?): Box? {
    if (cutout == null || Build.VERSION.SDK_INT < 29) return null
    val band = cutout.boundingRectTop.takeUnless { it.isEmpty } ?: return null
    if (Build.VERSION.SDK_INT >= 31) {
        cutout.cutoutPath?.let { path ->
            val r = Region().apply { setPath(path, Region(band)) }.bounds
            if (!r.isEmpty) return Box(r.left, r.top, r.right, r.bottom)
        }
    }
    return IslandGeometry.hole(Box(band.left, band.top, band.right, band.bottom))
}

/**
 * Whether the screen is turned sideways right now, read from the display itself. A service's configuration
 * can lag a rotation, and on some phones never catches up, which left the island drawn across a landscape
 * screen in the wrong place. The display's real size is always current.
 */
fun isSideways(context: Context): Boolean {
    val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        ?: return context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val m = android.util.DisplayMetrics()
    @Suppress("DEPRECATION") // the replacement needs a visual context, which a service isn't
    display.getRealMetrics(m)
    return m.widthPixels > m.heightPixels
}

/** Whether this phone has a camera hole an island can sit on; see [IslandGeometry.fits]. */
fun islandFits(context: Context): Boolean {
    // Before Android 11 the cutout can't be read from a service; those phones keep the plain top-centre pill,
    // as does any phone whose cutout can't be read at all.
    if (Build.VERSION.SDK_INT < 30) return true
    // A second reading, from the island service's own window, in case a phone leaves the display's empty.
    val hole = topCameraHole(displayCutout(context)) ?: IslandService.instance?.let { s ->
        topCameraHole(s.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets.displayCutout)
    }
    return IslandGeometry.fits(hole)
}

/** The main display's cutout. Unlike window insets it can be read from any context, a service included. */
fun displayCutout(context: Context): DisplayCutout? =
    if (Build.VERSION.SDK_INT >= 30) {
        context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.cutout
    } else {
        null
    }

/** Seconds between breaths of the dot. */
private const val BREATH_EVERY = 6

/** How long Peek shows the full pill before shrinking to the ring. */
private const val PEEK_MS = 4_000L

private const val QUARTER_HOUR = 15 * 60_000L

private data class Environment(val cutout: Box?, val screenW: Int, val statusBarH: Int, val density: Float)

private fun Box.union(o: Box) = Box(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))

private fun Box.outset(x: Int, y: Int) = Box(left - x, top - y, right + x, bottom + y)

@SuppressLint("ViewConstructor")
private class IslandView(
    context: Context,
    val environment: Environment,
    private val onOpen: () -> Unit,
    private val onBreak: () -> Unit,
    private val onSwitch: () -> Unit,
    private val onWindow: (Box) -> Unit,
) : View(context) {

    private val env = environment
    private val d = env.density
    private val inter = ResourcesCompat.getFont(context, R.font.inter)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val calm = 0xFF8CC2AE.toInt()
    private val warm = 0xFFE0A15F.toInt()
    private var tint = calm
    private val mark = ArcPainter()
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1EA.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics).coerceAtMost(14 * d)
        typeface = inter
        fontFeatureSettings = "tnum"
    }
    private val text = Paint(small).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics).coerceAtMost(15 * d)
    }
    private val faint = Paint(text).apply { color = 0xFFA29D93.toInt() }
    private val big = Paint(text).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, resources.displayMetrics).coerceAtMost(26 * d)
        textAlign = Paint.Align.RIGHT
    }
    private val tiny = Paint(faint).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics).coerceAtMost(13 * d)
        textAlign = Paint.Align.RIGHT
    }
    private val buttonText = Paint(text).apply { textAlign = Paint.Align.CENTER }
    private val buttonBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1F1F21.toInt() }

    /** The thin grey edge system islands have. The minute dot rides along it. */
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF2E2E30.toInt()
    }
    private val rect = RectF()
    private val edge = RectF()
    private val clip = Path()
    private val openButton = RectF()
    private val breakButton = RectF()

    /** Room round the pill for the minute dot riding its border, plus a little for the spring's overshoot. */
    private val margin = (IslandGeometry.ORBIT * d).toInt()
    private val spring = (6 * d).toInt()

    private var collapsed: CollapsedLayout = layoutFor(null)
    private val expanded: Box = IslandGeometry.expanded(env.cutout, env.screenW, env.statusBarH, d)

    /** The resting pill as drawn right now; it morphs towards [collapsed] rather than jumping. */
    private var rest: Box = seed()
    private var restAnim: ValueAnimator? = null
    private var reveal = 0f // 0..1: icon and time fade in as the pill grows out of the camera

    private var progress = 0f // 0 collapsed, 1 expanded
    private var opening = false // the card is open or on its way
    private var message: Pair<String, String>? = null
    private var animator: ValueAnimator? = null
    private var held = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** Where the window is, in screen pixels. Changes only when the island changes state. */
    var window: Box = fitWindow()
        private set

    /** Set once Android has taken the window away. A view that hasn't attached *yet* is not detached. */
    var detached = false
        private set

    private val collapse = Runnable {
        animateTo(0f)
        postDelayed({ message = null }, 400)
    }
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        open()
    }

    // The mark is live: the dot glides to each new minute instead of jumping, and breathes now and then.
    // Between those moments nothing animates, so an always-on overlay doesn't keep the GPU busy.
    private var shownSweep = -1f
    private var glow = 0f
    private var motion: ValueAnimator? = null
    private var beats = 0

    // The figure on the pill never steps backwards within one app (the usage log can lag a switch);
    // a new app, or a new day, starts it afresh.
    private var lastShown = 0L
    private var lastPkg: String? = "-"

    // Icons cross-fade when the app changes, rather than snapping.
    private var iconNow: Drawable? = null
    private var iconOld: Drawable? = null
    private var iconPkg: String? = "-"
    private var iconFade = 1f
    private var iconAnim: ValueAnimator? = null

    private val tick = object : Runnable {
        override fun run() {
            if (content != null) {
                // Each quarter hour in the same app peeks too, so a long stretch doesn't go unnoticed.
                val quarter = shownNow() / QUARTER_HOUR
                if (lastQuarter >= 0 && quarter > lastQuarter) peek()
                lastQuarter = quarter
                val target = ArcMark.sweep(shownNow())
                val moving = motion?.isRunning == true
                when {
                    shownSweep < 0f -> shownSweep = target
                    target != shownSweep && !moving -> glide(target)
                    ++beats % BREATH_EVERY == 0 && !moving -> breathe()
                }
                refreshLayout()
            }
            invalidate()
            postDelayed(this, 1_000)
        }
    }

    /** Move the dot round to [target]. Past 12 o'clock it carries on forward, so a new hour starts at the top. */
    private fun glide(target: Float) {
        val from = shownSweep
        // A new app can be a long way round: go the short way forward, never spin backwards.
        val to = if (target < from) target + 360f else target
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                shownSweep = (from + (to - from) * t) % 360f
                glow = sin(Math.PI * t).toFloat()
                invalidate()
            }
            start()
        }
    }

    /** A soft swell of light round the dot, so the island reads as live while the minute ticks by. */
    private fun breathe() {
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_600
            addUpdateListener {
                glow = 0.6f * sin(Math.PI * (it.animatedValue as Float)).toFloat()
                invalidate()
            }
            start()
        }
    }

    var content: IslandOverlay.Content? = null
        set(value) {
            val first = field == null
            val appChanged = value?.pkg != field?.pkg
            field = value
            if (value != null) {
                // A new app is news: show it in full for a moment (and count quarter hours from here).
                if (first || appChanged) {
                    peek()
                    lastQuarter = value.shown(System.currentTimeMillis()) / QUARTER_HOUR
                }
                tint = if (value.nudging) warm else calm
                if (value.pkg != iconPkg) swapIcon(value)
                if (first) {
                    appear()
                } else {
                    refreshLayout()
                    if (appChanged) {
                        // Straight to the new app's minute, with a glow, rather than waiting for the next tick.
                        motion?.cancel()
                        glide(ArcMark.sweep(shownNow()))
                    }
                }
                val where = value.app?.let { "$it, ${Durations.short(shownNow())} today" } ?: "Screen time today ${Durations.short(shownNow())}"
                contentDescription = "$where. Tap for details, swipe to switch apps."
            }
            invalidate()
        }

    init {
        post(tick)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun swapIcon(ct: IslandOverlay.Content) {
        iconOld = iconNow
        iconNow = ct.icon
        iconPkg = ct.pkg
        iconAnim?.cancel()
        iconAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            addUpdateListener {
                iconFade = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun shownNow(): Long {
        val ct = content ?: return lastShown
        val t = ct.shown(System.currentTimeMillis())
        if (ct.pkg != lastPkg || t >= lastShown || t < lastShown - 10 * 60_000L) {
            lastShown = t
            lastPkg = ct.pkg
        }
        return lastShown
    }

    // Peek: the full pill shows until this moment, then the island shrinks to a ring round the camera.
    private var peekUntil = 0L
    private var lastQuarter = -1L

    private fun peek() {
        peekUntil = SystemClock.uptimeMillis() + PEEK_MS
    }

    /** The style to draw right now: Peek is the full pill while peeking, else the ring. */
    private fun styleNow(ct: IslandOverlay.Content): IslandStyle = when {
        ct.style != IslandStyle.PEEK -> ct.style
        SystemClock.uptimeMillis() < peekUntil -> IslandStyle.TIME
        else -> IslandStyle.DOT
    }

    private fun label(c: IslandOverlay.Content): String {
        val time = Durations.compact(shownNow())
        return if (c.style == IslandStyle.TIME_AND_COUNT && c.swipes != null) "$time  ${c.swipes}" else time
    }

    private fun layoutFor(ct: IslandOverlay.Content?): CollapsedLayout {
        if (ct?.besideSystem == true) return IslandGeometry.companion(env.cutout, env.screenW, env.statusBarH, d)
        val text = ct?.let { label(it) } ?: ""
        return IslandGeometry.collapsed(
            env.cutout, env.screenW, env.statusBarH, d, ct?.let { styleNow(it) } ?: IslandStyle.TIME,
            small.measureText(text.ifEmpty { "00m" }).toInt(),
        )
    }

    /** A pill just the camera's width, which the island grows out of. */
    private fun seed(): Box {
        val b = collapsed.box
        val cx = env.cutout?.centerX ?: b.centerX
        val half = b.height / 2
        return Box(cx - half, b.top, cx + half, b.bottom)
    }

    /** The window that fits everything that may be drawn now: the pill as it is and will be, and the card if open. */
    private fun fitWindow(): Box {
        var b = collapsed.box.union(rest)
        if (opening || progress > 0f) b = b.union(expanded)
        return b.outset(margin + spring, margin)
    }

    /** Resize the window only if what's drawn no longer fits, or the island has settled smaller. */
    private fun syncWindow(settled: Boolean) {
        val want = fitWindow()
        val fits = want.left >= window.left && want.top >= window.top && want.right <= window.right && want.bottom <= window.bottom
        if (!fits || (settled && want != window)) {
            window = want
            onWindow(want)
        }
        invalidate()
    }

    /** Re-measure for the current label or mode; if the pill's size changed, morph to it. */
    private fun refreshLayout() {
        val ct = content ?: return
        val next = layoutFor(ct)
        if (next == collapsed) return
        // Stepping aside for (or back from) a system island always animates; a wider label waits its turn.
        val sideways = next.companion != collapsed.companion
        collapsed = next
        if (sideways || restAnim?.isRunning != true) morph(next.box, if (sideways) 420 else 320, bounce = sideways)
    }

    /** First show: the pill grows sideways out of the camera with a little spring, then the content fades in. */
    private fun appear() {
        val ct = content ?: return
        collapsed = layoutFor(ct)
        rest = seed()
        reveal = 0f
        morph(collapsed.box, 520, bounce = true)
    }

    private fun morph(to: Box, ms: Long, bounce: Boolean) {
        val from = rest
        val revealFrom = reveal
        restAnim?.cancel()
        rest = from
        syncWindow(settled = false) // make room for both ends of the morph up front
        restAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = if (bounce) OvershootInterpolator(1.1f) else PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                rest = lerp(from, to, t)
                reveal = (revealFrom + (1f - revealFrom) * (t * 1.4f - 0.4f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                invalidate()
            }
            doOnEnd { syncWindow(settled = progress == 0f && !opening) }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(block: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = block()
    })

    private fun shape(): Box = if (progress == 0f) rest else lerp(rest, expanded, progress)

    fun pulse(title: String, detail: String) {
        peek()
        message = title to detail
        contentDescription = "$title. $detail" // read out via the polite live region
        animateTo(1f)
    }

    /** A tap or a hold on the pill: open the card with this app's details. */
    private fun open() {
        message = null
        animateTo(1f, holdMs = 6_000)
    }

    override fun onDetachedFromWindow() {
        detached = true
        super.onDetachedFromWindow()
    }

    fun stop() {
        removeCallbacks(tick)
        removeCallbacks(collapse)
        removeCallbacks(hold)
        animator?.cancel()
        motion?.cancel()
        restAnim?.cancel()
        iconAnim?.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                if (opening) animateTo(0f) // tapped elsewhere: fold back, and let the tap through
                return false
            }
            MotionEvent.ACTION_DOWN -> {
                held = false
                downX = e.rawX
                downY = e.rawY
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.rawX - downX, e.rawY - downY) > slop) removeCallbacks(hold)
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                when {
                    held -> Unit
                    !opening && abs(dx) > 24 * d && abs(dx) > abs(dy) -> swipe(dx)
                    else -> tap(e.x, e.y)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }

    /** A sideways swipe: a little nudge in that direction, then back to the previous app. */
    private fun swipe(dx: Float) {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        val nudge = (if (dx > 0) 1 else -1) * 4 * d
        animate().translationX(nudge).setDuration(90).withEndAction {
            animate().translationX(0f).setDuration(180).setInterpolator(OvershootInterpolator(2f)).start()
        }.start()
        onSwitch()
    }

    private fun tap(x: Float, y: Float) {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        when {
            !opening -> open()
            progress < 0.99f -> Unit // still opening: ignore stray taps
            openButton.contains(x, y) -> {
                animateTo(0f)
                onOpen()
            }
            breakButton.contains(x, y) -> {
                animateTo(0f)
                onBreak()
            }
            else -> animateTo(0f)
        }
    }

    /** TalkBack's double-tap: open ARC directly, since the card's buttons aren't separate nodes. */
    override fun performClick(): Boolean {
        super.performClick()
        onOpen()
        return true
    }

    private fun animateTo(target: Float, holdMs: Long = 4_500) {
        removeCallbacks(collapse)
        animator?.cancel()
        opening = target == 1f
        if (opening) syncWindow(settled = false) // grow the window first, then the card grows inside it
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = if (target == 1f) 380 else 300
            // Springy-ish ease, close to the system island's feel without overshooting the screen edge.
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            doOnEnd { if (!opening) syncWindow(settled = true) } // shrink the window once the card has folded
            start()
        }
        if (target == 1f) postDelayed(collapse, holdMs)
    }

    private fun lerp(a: Int, b: Int, t: Float) = (a + (b - a) * t).toInt()

    private fun lerp(a: Box, b: Box, t: Float) =
        Box(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

    private fun sweepNow() = if (shownSweep >= 0f) shownSweep else ArcMark.sweep(shownNow())

    override fun onDraw(c: Canvas) {
        // Draw in window coordinates: screen position minus where the window sits.
        val ox = window.left
        val oy = window.top
        val sh = shape()
        rect.set((sh.left - ox).toFloat(), (sh.top - oy).toFloat(), (sh.right - ox).toFloat(), (sh.bottom - oy).toFloat())
        // A full capsule at rest, easing to the card's softer corners as it opens.
        val radius = minOf(sh.height / 2f, rest.height / 2f + (26 * d - rest.height / 2f) * progress)
        c.drawRoundRect(rect, radius, radius, bg)
        border.strokeWidth = IslandGeometry.border(collapsed, d)
        val half = border.strokeWidth / 2
        edge.set(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
        c.drawRoundRect(edge, radius - half, radius - half, border)
        val ct = content ?: return
        val shown = shownNow()

        if (progress < 0.5f) {
            drawCollapsed(c, ct, shown, 1f - progress * 2)
        } else {
            drawCard(c, ct, shown, ((progress - 0.5f) * 2 * 255).toInt())
        }
    }

    private fun drawIcon(c: Canvas, ic: Drawable, cx: Float, cy: Float, r: Float, corner: Float, alpha: Int) {
        clip.reset()
        clip.addRoundRect(cx - r, cy - r, cx + r, cy + r, corner, corner, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        ic.setBounds((cx - r).toInt(), (cy - r).toInt(), (cx + r).toInt(), (cy + r).toInt())
        ic.alpha = alpha
        ic.draw(c)
        c.restore()
    }

    /** The app's icon, cross-faded from the last one; ARC's own mark when no app is in front. */
    private fun drawAppMark(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Int, beside: Boolean) {
        val now = iconNow.takeUnless { beside }
        val old = iconOld.takeUnless { beside }
        val fadeIn = if (beside) 1f else iconFade
        val corner = r * 0.45f
        if (fadeIn < 1f) {
            val a = (alpha * (1 - fadeIn)).toInt()
            if (old != null) drawIcon(c, old, cx, cy, r, corner, a) else drawArcMark(c, cx, cy, r, a)
        }
        val a = (alpha * fadeIn).toInt()
        if (now != null) drawIcon(c, now, cx, cy, r, corner, a) else drawArcMark(c, cx, cy, r, a)
    }

    private fun drawArcMark(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Int) =
        mark.draw(c, cx, cy, radius = r * 0.62f, stroke = 1.6f * d, dotRadius = 2f * d, sweep = 240f, laps = 0, color = tint, alpha = alpha)

    /** The open card: icon, app and visit on the left, this app's time today on the right, then two buttons. */
    private fun drawCard(c: Canvas, ct: IslandOverlay.Content, shown: Long, a: Int) {
        val oy = window.top
        val pad = 16 * d
        // Content starts below the status bar band and the camera.
        val bandBottom = maxOf(env.statusBarH, collapsed.box.bottom) - oy.toFloat()
        val rowTop = bandBottom + 8 * d
        val iconSize = 40 * d
        val iconLeft = rect.left + pad
        val rowMid = rowTop + iconSize / 2
        drawAppMark(c, iconLeft + iconSize / 2, rowMid, iconSize / 2, a, beside = false)

        val now = System.currentTimeMillis()
        val session = ct.session(now)
        val (title, sub) = message ?: ((ct.app ?: "Screen time today") to listOfNotNull(
            session?.let { "${Durations.short(it)} this visit" },
            ct.swipes?.let { "$it ${ct.noun}" },
            if (ct.pkg != null) "all apps ${Durations.short(ct.today(now))}" else "tap Open ARC for details",
        ).joinToString(" · "))
        text.alpha = a
        faint.alpha = a
        big.alpha = a
        tiny.alpha = a
        val textLeft = iconLeft + iconSize + 12 * d
        val right = rect.right - pad
        val totalText = Durations.compact(shown)
        val totalW = big.measureText(totalText)
        // Title and detail, cut short so they never run under the time on the right.
        val room = right - totalW - 12 * d - textLeft
        c.drawText(fit(title, text, room), textLeft, rowMid - 2 * d, text)
        c.drawText(fit(sub, faint, room), textLeft, rowMid - 2 * d - faint.ascent() + 2 * d, faint)
        c.drawText(totalText, right, rowMid + 2 * d, big)
        c.drawText("today", right, rowMid + 2 * d - tiny.ascent() + 2 * d, tiny)

        // Buttons.
        val bTop = rowTop + iconSize + 12 * d
        val bH = 34 * d
        val gap = 8 * d
        val bW = (right - (rect.left + pad) - gap) / 2
        openButton.set(rect.left + pad, bTop, rect.left + pad + bW, bTop + bH)
        breakButton.set(openButton.right + gap, bTop, right, bTop + bH)
        buttonBg.alpha = a
        buttonText.alpha = a
        for ((r, label) in listOf(openButton to "Open ARC", breakButton to "Take a break")) {
            c.drawRoundRect(r, bH / 2, bH / 2, buttonBg)
            c.drawText(label, r.centerX(), r.centerY() - (buttonText.descent() + buttonText.ascent()) / 2, buttonText)
        }
    }

    private fun fit(s: String, p: Paint, room: Float): String {
        if (p.measureText(s) <= room) return s
        val n = p.breakText(s, true, room - p.measureText("…"), null)
        return s.take(n.coerceAtLeast(0)) + "…"
    }

    private fun drawCollapsed(c: Canvas, ct: IslandOverlay.Content, shown: Long, alpha: Float) {
        val a = (255 * alpha).toInt()
        // The minute dot rides the grey border: one lap an hour, the lit trail behind it.
        mark.drawOrbit(
            c, edge.left, edge.top, edge.right, edge.bottom,
            stroke = 1.8f * d, dotRadius = 2.6f * d, sweep = sweepNow(), laps = ArcMark.laps(shown),
            color = tint, alpha = a, glow = glow, drawTrack = false,
        )
        if (collapsed.ring) return // a circle round a corner camera: nothing fits inside

        val inner = (a * reveal).toInt()
        if (inner <= 0) return
        val ox = window.left
        val oy = window.top
        val midY = collapsed.box.centerY - oy.toFloat()
        c.save()
        c.clipRect(rect) // while the pill is still growing, nothing shows outside the black
        val ix = IslandGeometry.markX(collapsed, env.cutout, env.screenW, d) - ox
        val ir = IslandGeometry.iconRadius(collapsed, env.cutout, d)
        drawAppMark(c, ix, midY, ir, inner, beside = collapsed.companion)
        if (collapsed.showText) {
            small.alpha = inner
            val baseline = midY - (small.descent() + small.ascent()) / 2
            val label = label(ct)
            c.drawText(label, IslandGeometry.textX(collapsed, env.cutout, d, small.measureText(label)) - ox, baseline, small)
        }
        c.restore()
    }
}
