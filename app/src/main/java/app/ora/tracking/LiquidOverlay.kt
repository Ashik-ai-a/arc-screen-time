package app.ora.tracking

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.ora.core.Durations
import app.ora.core.LiquidState
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The daily limit you can see coming. Past half of an app's limit, liquid gathers at the island and drops
 * start to fall, more of them the closer the limit gets; touches go straight through. When the limit is
 * spent the liquid floods down into a dark, see-through wall over that app, with three ways on: ten more
 * minutes, one more hour (each at the price the user set, paid to the UPI ID they chose), or close the app.
 *
 * Drawn as an ordinary "display over other apps" window where that's allowed: Android layers those under
 * the status bar and the notification shade, so notifications are never covered. Without that permission
 * it falls back to the island service's window, kept below the status bar.
 *
 * Nothing is drawn, and no window exists, until an app with a limit is past half of it.
 */
class LiquidOverlay(
    private val context: Context,
    private val onMore: (pkg: String, minutes: Int, rupees: Int) -> Unit,
    private val onLeave: () -> Unit,
    private val onSetup: () -> Unit,
) {

    data class Content(
        val pkg: String,
        val app: String,
        val usedMs: Long,
        val limitMin: Int,
        val state: LiquidState,
        /** 0xRRGGBB. */
        val tint: Int,
        /** 0 soft, 1 medium, 2 deep. */
        val depth: Int,
        val priceTen: Int,
        val priceHour: Int,
        val canPay: Boolean,
    )

    private var host: Context? = null
    private var root: Root? = null
    private var wallUp = false
    private var content: Content? = null
    private var builtSideways = false

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setOnAudioFocusChangeListener { }.build()

    fun canShow(): Boolean = Settings.canDrawOverlays(context) || IslandService.instance != null

    fun show(c: Content) {
        // Sideways (full-screen video, a game): the drips are measured from the camera at the top, so they wait
        // for the phone to be upright again; the wall still comes up, built for the sideways screen.
        val turned = isSideways(context)
        if ((!c.state.wall && c.state.level <= 0f) || (turned && !c.state.wall)) {
            hide()
            return
        }
        if (root != null && turned != builtSideways) hide()
        builtSideways = turned
        val ordinary = Settings.canDrawOverlays(context)
        val wanted: Context = if (ordinary) context else IslandService.instance ?: run {
            hide()
            return
        }
        if (root != null && (wanted !== host || root?.detached == true)) hide()
        val r = root ?: attach(wanted, ordinary, c.state.wall) ?: return
        content = c
        r.liquid.tint = c.tint
        r.liquid.target = c.state.level
        r.liquid.wallAlpha = when (c.depth) { 0 -> 0.62f; 2 -> 0.9f; else -> 0.78f }
        r.fill(c)
        if (c.state.wall != wallUp) setWall(r, wanted, ordinary, c.state.wall)
    }

    /** A reel was swiped in [pkg]: let a drop fall from the island now, if it's that app's liquid showing. */
    fun drip(pkg: String) {
        if (content?.pkg == pkg && content?.state?.wall == false) root?.liquid?.drip()
    }

    fun hide() {
        root?.let { r -> runCatching { host?.getSystemService(WindowManager::class.java)?.removeView(r) } }
        root = null
        host = null
        content = null
        if (wallUp) audio.abandonAudioFocusRequest(focus)
        wallUp = false
    }

    private fun attach(on: Context, ordinary: Boolean, wall: Boolean): Root? {
        val r = Root(
            on, statusBar(on),
            onTen = { content?.let { c -> if (c.priceTen > 0 && !c.canPay) onSetup() else onMore(c.pkg, 10, c.priceTen) } },
            onHour = { content?.let { c -> if (c.priceHour > 0 && !c.canPay) onSetup() else onMore(c.pkg, 60, c.priceHour) } },
            onLeave = onLeave,
        )
        // The liquid gathers round the island, so it needs to know where that is.
        val d = on.resources.displayMetrics.density
        val hole = topCameraHole(displayCutout(on))
        r.liquid.islandX = hole?.centerX?.toFloat() ?: (on.resources.displayMetrics.widthPixels / 2f)
        r.liquid.islandBottom = hole?.let { it.bottom + 3 * d } ?: (statusBar(on) * 0.8f)
        r.liquid.islandHalfW = maxOf(hole?.let { it.width / 2f + 14 * d } ?: 0f, 52 * d)
        return try {
            on.getSystemService(WindowManager::class.java).addView(r, params(on, ordinary, wall = false))
            host = on
            root = r
            wallUp = false
            r
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't add the liquid window", e)
            null
        }
    }

    private fun setWall(r: Root, on: Context, ordinary: Boolean, wall: Boolean) {
        wallUp = wall
        r.liquid.wall = wall
        // Below the status bar when drawn from the island service, whose windows otherwise sit above it.
        r.liquid.offsetY = if (wall && !ordinary) statusBar(on) else 0
        r.showPanel(wall)
        runCatching { on.getSystemService(WindowManager::class.java).updateViewLayout(r, params(on, ordinary, wall)) }
        // Whatever was playing underneath pauses while the wall is up, and may carry on after.
        if (wall) audio.requestAudioFocus(focus) else audio.abandonAudioFocusRequest(focus)
    }

    private fun params(on: Context, ordinary: Boolean, wall: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (!wall) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            if (ordinary) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = if (wall && !ordinary) statusBar(on) else 0
            // Android 12+ only passes touches through another app's window if it is at most this opaque.
            if (ordinary && !wall) alpha = PASS_THROUGH_ALPHA
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            // Right to the bottom edge, under the gesture bar, rather than stopping above it.
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            title = "ARC limit"
        }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun statusBar(on: Context): Int {
        val id = on.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) on.resources.getDimensionPixelSize(id) else (24 * on.resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val TAG = "ArcLiquid"
        const val PASS_THROUGH_ALPHA = 0.8f
    }
}

/** The liquid, and over it — once the wall is up — the few words and three buttons. */
@SuppressLint("ViewConstructor")
private class Root(
    context: Context,
    statusBarH: Int,
    onTen: () -> Unit,
    onHour: () -> Unit,
    onLeave: () -> Unit,
) : FrameLayout(context) {

    val liquid = LiquidView(context)
    var detached = false
        private set

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()

    private val title = text(22f, Color.WHITE, bold = true)
    private val detail = text(15f, 0xCCFFFFFF.toInt())
    private val nudge = text(14f, 0x99FFFFFF.toInt())
    private val ten = button(filled = true, onTen)
    private val hour = button(filled = false, onHour)
    private val leave = text(15f, 0xCCFFFFFF.toInt()).apply {
        setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        setOnClickListener { onLeave() }
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24f), dp(26f), dp(24f), dp(10f))
        // A darker card behind the words, so the app's own text showing through the wall never mixes with them.
        background = GradientDrawable().apply {
            cornerRadius = dp(28f).toFloat()
            setColor(0xE00B0D10.toInt())
        }
        visibility = GONE
        alpha = 0f
        fun gap(h: Float) = addView(View(context), LinearLayout.LayoutParams(1, dp(h)))
        addView(title)
        gap(8f)
        addView(detail)
        gap(18f)
        addView(nudge)
        gap(26f)
        addView(ten, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        gap(10f)
        addView(hour, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        gap(6f)
        addView(leave)
    }

    init {
        addView(liquid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(20f), statusBarH, dp(20f), 0)
            },
        )
        // The wall swallows touches meant for the app underneath. (Before the wall the window takes none.)
        isClickable = true
    }

    private fun text(sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.SANS_SERIF
    }

    private fun button(filled: Boolean, onClick: () -> Unit) = text(16f, if (filled) 0xFF0B0D10.toInt() else Color.WHITE, bold = true).apply {
        setPadding(dp(18f), dp(15f), dp(18f), dp(15f))
        background = GradientDrawable().apply {
            cornerRadius = dp(28f).toFloat()
            if (filled) setColor(0xFFF2F4F3.toInt()) else setStroke(dp(1.2f), 0x80FFFFFF.toInt())
        }
        setOnClickListener { onClick() }
    }

    fun fill(c: LiquidOverlay.Content) {
        title.text = "${c.app} · ${Durations.short(c.usedMs)} today"
        detail.text = "That's the ${Durations.short(c.limitMin * 60_000L)} you gave it for today."
        val paid = c.priceTen > 0 || c.priceHour > 0
        nudge.text = when {
            !paid -> "More time is one tap away. You decide if it's worth it."
            !c.canPay -> "Choose where your money goes, and extra time starts to cost something."
            else -> "Time you pay for is time you notice."
        }
        ten.text = offer("10 more minutes", c.priceTen, c.canPay)
        hour.text = offer("1 more hour", c.priceHour, c.canPay)
        leave.text = "Close ${c.app}"
    }

    private fun offer(what: String, rupees: Int, canPay: Boolean) = when {
        rupees <= 0 -> what
        canPay -> "$what · ₹$rupees"
        else -> "$what · set up ₹$rupees"
    }

    fun showPanel(show: Boolean) {
        panel.animate().cancel()
        if (show) {
            panel.visibility = VISIBLE
            panel.animate().alpha(1f).setStartDelay(900).setDuration(350).start()
        } else {
            panel.alpha = 0f
            panel.visibility = GONE
        }
    }

    override fun onDetachedFromWindow() {
        detached = true
        super.onDetachedFromWindow()
    }
}

/**
 * The liquid itself. A pool hangs from the top of the screen at the camera and widens as [target] grows;
 * drops let go of it and slide down the glass. With [wall] set it floods to the bottom and stops moving,
 * so a walled screen costs nothing to keep up.
 */
private class LiquidView(context: Context) : View(context) {

    var target = 0f
        set(v) {
            field = v
            invalidate()
        }
    var wall = false
        set(v) {
            field = v
            invalidate()
        }
    var tint = 0x0B0D10
    var wallAlpha = 0.78f
    var offsetY = 0

    // Where the island is: the pool wraps it, and drops let go from underneath.
    var islandX = 0f
    var islandBottom = 0f
    var islandHalfW = 0f

    private class Drop(var x: Float, var y: Float, var v: Float, val r: Float)

    private val d = resources.displayMetrics.density
    private val drops = ArrayList<Drop>()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = 0x38FFFFFF
    }
    private val dark = Paint()
    private var level = 0f
    private var flood = 0f
    private var time = 0f
    private var last = 0L
    private var nextDrop = 0f
    private var sinceDrop = 0f
    private var sinceSwipeDrop = SWIPE_GAP
    private var shaderKey = 0

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** A reel swiped: the next drop falls now, unless one fell a moment ago or scrolling already let one go. */
    fun drip() {
        if (sinceSwipeDrop < SWIPE_GAP || sinceDrop < 2f) return
        sinceSwipeDrop = 0f
        nextDrop = 0f
        invalidate()
    }

    /** Depth of the pool below the top edge at [u] (−1 … 1 across its width). */
    private fun poolY(u: Float, depth: Float): Float {
        // Full across the island and rounding off at the ends, like a bead of liquid hanging from the edge.
        val body = (1f - u * u * u * u).coerceAtLeast(0f).pow(0.5f)
        val wave = sin(u * 5f + time * 1.3f) * 3f * d * level + sin(u * 11f - time * 0.9f) * 1.5f * d
        return (depth * body + wave * body).coerceAtLeast(0f)
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else min((now - last) / 1000f, 0.05f)
        last = now
        time += dt
        level += (target - level) * min(1f, dt * 1.5f)
        flood = if (wall) min(1f, flood + dt / 1.4f) else (flood - dt / 0.7f).coerceAtLeast(0f)

        val w = width.toFloat()
        val h = height.toFloat()
        c.translate(0f, -offsetY.toFloat())

        if (flood < 1f && level > 0.002f) {
            val cx = if (islandX > 0f) islandX else w / 2f
            // Wraps the island with a little to spare, and swells and sags as the limit nears; nothing more.
            val halfW = lerp(islandHalfW + 4f * d, islandHalfW + 22f * d, level)
            val depth = islandBottom + lerp(4f * d, 20f * d, level)
            val key = tint * 31 + depth.toInt()
            if (shaderKey != key) {
                shaderKey = key
                fill.shader = LinearGradient(0f, 0f, 0f, depth * 1.1f, tint or (0xD0 shl 24), tint or (0x8C shl 24), Shader.TileMode.CLAMP)
            }
            path.rewind()
            path.moveTo(cx - halfW, 0f)
            for (i in 0..POINTS) {
                val u = -1f + 2f * i / POINTS
                path.lineTo(cx + u * halfW, poolY(u, depth))
            }
            path.close()
            c.drawPath(path, fill)
            c.drawPath(path, rim)

            nextDrop -= dt
            sinceDrop += dt
            sinceSwipeDrop += dt
            if (nextDrop <= 0f && drops.size < MAX_DROPS) {
                // One drop at a time, every five or six seconds: slow enough to notice, never a downpour.
                nextDrop = DROP_EVERY + Random.nextFloat()
                sinceDrop = 0f
                val u = Random.nextFloat() * 1.2f - 0.6f
                drops += Drop(cx + u * halfW, poolY(u, depth), 6f * d, (2.5f + Random.nextFloat() * 3f) * d)
            }
            val it = drops.iterator()
            while (it.hasNext()) {
                val p = it.next()
                // Slow, like a drop sliding down glass: it gathers speed gently and never races.
                p.v = min(p.v + 40f * d * dt, 110f * d)
                p.y += p.v * dt
                if (p.y - p.r > h) {
                    it.remove()
                    continue
                }
                val fade = 1f - (p.y / h).pow(2)
                fill.alpha = (255 * fade).toInt()
                rim.alpha = (0x38 * fade).toInt()
                // A short taper behind a round drop; anything longer reads as a spike, not as liquid.
                val tail = p.r + min(p.v * 0.02f, 9f * d)
                path.rewind()
                path.moveTo(p.x, p.y - tail)
                path.quadTo(p.x - p.r, p.y - p.r * 0.4f, p.x - p.r, p.y)
                path.arcTo(p.x - p.r, p.y - p.r, p.x + p.r, p.y + p.r, 180f, -180f, false)
                path.quadTo(p.x + p.r, p.y - p.r * 0.4f, p.x, p.y - tail)
                c.save()
                // The drop keeps the pool's shading wherever it has fallen to.
                c.translate(0f, p.y - p.r)
                path.offset(0f, -(p.y - p.r))
                c.drawPath(path, fill)
                c.drawPath(path, rim)
                c.restore()
            }
            fill.alpha = 255
            rim.alpha = 0x38
        } else if (flood >= 1f) {
            drops.clear()
        }

        if (flood > 0f) {
            dark.color = Color.argb((255 * wallAlpha).toInt(), 0, 0, 0)
            if (flood >= 1f) {
                c.drawRect(0f, 0f, w, h + offsetY, dark)
            } else {
                // Ease out, with a wavy front that flattens as it reaches the bottom.
                val t = 1f - (1f - flood).pow(3)
                val amp = 14f * d * (1f - t)
                val front = t * (h + amp)
                path.rewind()
                path.moveTo(0f, 0f)
                for (i in 0..POINTS) {
                    val x = w * i / POINTS
                    path.lineTo(x, front + sin(x / w * 3f * PI.toFloat() + time * 2.2f) * amp)
                }
                path.lineTo(w, 0f)
                path.close()
                c.drawPath(path, dark)
                c.drawPath(path, rim)
            }
        }

        // Keep moving only while there is something to move: a settled wall, or no liquid, draws once.
        val settling = if (wall) flood < 1f else flood > 0f
        val dripping = flood < 1f && (target > 0f || level > 0.002f || drops.isNotEmpty())
        if (settling || dripping) postInvalidateOnAnimation() else last = 0L
    }

    private companion object {
        const val POINTS = 48
        const val MAX_DROPS = 10

        /** Seconds between drops: this, plus up to one more. */
        const val DROP_EVERY = 5f

        /** Swiping reels lets an extra drop go at most this often, in seconds. */
        const val SWIPE_GAP = 10f
    }
}
