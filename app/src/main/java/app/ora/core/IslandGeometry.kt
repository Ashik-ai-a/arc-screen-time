package app.ora.core

import kotlin.math.abs

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

/**
 * [PEEK]: the full pill for a few seconds when something changes (a new app, each quarter hour, a check-in),
 * then just a ring round the camera, so the status-bar icons on either side of it stay visible. A pill that
 * stays full width covers whatever Android puts beside the camera; the phone's own island can push those
 * icons aside, an app can't.
 */
enum class IslandStyle { DOT, TIME, TIME_AND_COUNT, PEEK }

enum class CutoutKind { NONE, CENTRED, CORNER }

/**
 * [ring]: just a black circle round the camera hole, for spots where nothing fits beside the lens.
 * [companion]: a small circle beside the phone's own island, while that is showing something else.
 */
data class CollapsedLayout(val box: Box, val showText: Boolean, val ring: Boolean = false, val companion: Boolean = false)

/**
 * Where the island goes and how big it is, from the phone's real camera cutout.
 * Pure maths, no Android, so every kind of phone can be tested from a desk.
 */
object IslandGeometry {

    /** A cutout this far from the middle is a corner camera; text there would cover status icons. */
    private const val CENTRED_TOLERANCE = 0.12f

    /** Half the width of the app icon (or ARC mark) on the left of the pill, in dp. */
    const val MARK_RADIUS = 10f

    /** Gap between the camera and whatever is drawn beside it, in dp. */
    private const val GAP = 6f

    /** Room between the icon or the time and the rounded end of the pill, in dp. */
    private const val END = 8f

    /** Black above and below the camera hole, in dp. Just enough to frame the lens: thin, not a blob. */
    const val RIM = 1.5f

    /** Room outside the pill for the minute dot riding its border, in dp (dot + glow). */
    const val ORBIT = 6f

    // The phone's own island, measured on a OnePlus Nord 6 home screen (705 px wide screenshot): the music
    // pill is 187 × 56 px — about 104 × 31 dp — a full capsule centred on the camera, with ~23 dp artwork
    // 4 dp in from the left. Kept as fractions of the screen width so ARC's pill lands on the system one at
    // any resolution.
    private const val SYSTEM_W = 187f / 705f
    private const val SYSTEM_H = 56f / 705f
    private const val ICON = 23f / 31f
    private const val INSET_LEFT = 4f / 31f
    private const val INSET_RIGHT = 10f / 31f
    private const val BORDER = 1.2f / 31f

    /** Where the camera is, in terms that matter for the island: nothing, in the middle, or off in a corner. */
    fun kind(cutout: Box?, screenW: Int): CutoutKind = when {
        cutout == null -> CutoutKind.NONE
        abs(cutout.centerX - screenW / 2) <= screenW * CENTRED_TOLERANCE -> CutoutKind.CENTRED
        else -> CutoutKind.CORNER
    }

    /**
     * Many phones report the camera as a band the full height of the status bar (a Pixel says 110×142 px
     * for an 84 px hole). Sizing the island from that made it fat. When the real outline isn't available,
     * a box clearly taller than it is wide is taken to be a round hole sitting in the middle of that band.
     */
    fun hole(reported: Box): Box {
        if (reported.height <= reported.width * 1.1f) return reported
        val d = (reported.width * 0.76f).toInt()
        val left = reported.centerX - d / 2
        val top = reported.centerY - d / 2
        return Box(left, top, left + d, top + d)
    }

    enum class DotSide { LEFT, RIGHT }

    /** Which side of the camera the mark goes: the open side of a corner camera, else the left. */
    fun dotSide(cutout: Box, screenW: Int, textShown: Boolean): DotSide =
        if (!textShown && cutout.centerX < screenW / 2 && kind(cutout, screenW) == CutoutKind.CORNER) DotSide.RIGHT else DotSide.LEFT

    /**
     * The resting island: a true capsule (ends are half-circles) hugging the camera hole, with the mark on
     * one side and the time on the other. [cutout] should be the hole itself, not the band Android reports.
     */
    fun collapsed(cutout: Box?, screenW: Int, statusBarH: Int, density: Float, style: IslandStyle, textW: Int): CollapsedLayout {
        fun dp(v: Float) = (v * density).toInt()
        val markW = dp(2 * MARK_RADIUS)

        if (cutout == null) {
            // No cutout: float a small pill in the middle of the status bar, where nothing else lives.
            val h = minOf(dp(24f), statusBarH).coerceAtLeast(dp(20f))
            val top = ((statusBarH - h) / 2).coerceAtLeast(0)
            val showText = style != IslandStyle.DOT
            val w = if (showText) dp(26f + END) + textW else dp(26f)
            val left = screenW / 2 - w / 2
            return CollapsedLayout(Box(left, top, left + w, top + h), showText)
        }

        // A round corner camera has the clock or status icons right beside it, so nothing can go next to it:
        // the island is a black circle round the lens, with the minute dot orbiting it. "Arc only" does the
        // same on a centred hole.
        if (isRound(cutout) && (kind(cutout, screenW) == CutoutKind.CORNER || style == IslandStyle.DOT)) {
            val r = maxOf(cutout.width, cutout.height) / 2 + dp(RIM + 1f)
            val cx = cutout.centerX
            val cy = cutout.centerY
            return CollapsedLayout(Box(cx - r, cy - r, cx + r, cy + r), showText = false, ring = true)
        }

        val showText = kind(cutout, screenW) == CutoutKind.CENTRED && style != IslandStyle.DOT
        if (showText) {
            // Sized and placed like the phone's own island, so the two sit on top of each other. Only grows
            // past that if the camera is unusually big or the label unusually long.
            val h = maxOf((screenW * SYSTEM_H).toInt(), cutout.height + dp(2 * RIM))
            val half = cutout.width / 2 + dp(GAP) + maxOf((h * ICON).toInt(), textW) + (h * INSET_RIGHT).toInt()
            val w = maxOf((screenW * SYSTEM_W).toInt(), 2 * half)
            val top = (cutout.centerY - h / 2).coerceAtLeast(0)
            val left = (cutout.centerX - w / 2).coerceAtLeast(0)
            val right = (left + w).coerceAtMost(screenW)
            return CollapsedLayout(Box(left, top, right, top + h), showText = true)
        }
        // Same room on both sides, so the camera stays in the middle of the pill.
        val side = dp(GAP + END) + markW
        val extra = if (showText) maxOf(side, dp(GAP + END) + textW) else side
        val h = maxOf(cutout.height + dp(2 * RIM), dp(20f))
        val top = (cutout.centerY - h / 2).coerceAtLeast(0)
        // A camera at the very edge gets padding on its open side only; the pill never leaves the screen.
        val left = (cutout.left - extra).coerceAtLeast(0)
        val right = (cutout.right + extra).coerceAtMost(screenW)
        return CollapsedLayout(Box(left, top, right, top + h), showText)
    }

    /**
     * While the phone's own island is busy (music from another app, a call), ARC steps aside: a small circle
     * just right of where the system pill sits — the way phones show a second live item — rather than on top.
     */
    fun companion(cutout: Box?, screenW: Int, statusBarH: Int, density: Float): CollapsedLayout {
        val h = maxOf((screenW * SYSTEM_H).toInt(), (20 * density).toInt())
        val cx = cutout?.centerX ?: (screenW / 2)
        val cy = cutout?.centerY ?: (statusBarH / 2)
        val left = (cx + (screenW * SYSTEM_W).toInt() / 2 + (h * 0.2f).toInt()).coerceAtMost(screenW - h)
        val top = (cy - h / 2).coerceAtLeast(0)
        return CollapsedLayout(Box(left, top, left + h, top + h), showText = false, companion = true)
    }

    /** Radius of the app icon on the left of the pill, in pixels. */
    fun iconRadius(layout: CollapsedLayout, cutout: Box?, density: Float): Float {
        val h = layout.box.height
        return when {
            layout.companion -> h * 0.3f
            layout.showText && cutout != null -> h * ICON / 2
            else -> minOf(MARK_RADIUS * density, h / 2f - 3 * density)
        }
    }

    /** Width of the grey border, in pixels: the system island's proportion, never thinner than 1.2 dp. */
    fun border(layout: CollapsedLayout, density: Float): Float = maxOf(1.2f * density, layout.box.height * BORDER)

    /**
     * Whether this phone's top suits an island. Only a wide notch hanging from the top edge is ruled out: a
     * pill there just looks like a bigger notch, so those phones get ARC in the notification instead.
     *
     * Everything else gets the island, including when the cutout can't be read at all. An earlier rule that
     * also demanded a gap above the camera hid the island on phones whose hole outline starts at the very
     * top edge — a missing island is far worse than a pill on a phone that didn't strictly need one.
     */
    fun fits(cutout: Box?): Boolean = cutout == null || cutout.top > 0 || cutout.width <= cutout.height * NOTCH_RATIO

    /** Wider than tall by this much, at the top edge: a notch rather than a camera hole. */
    private const val NOTCH_RATIO = 1.6f

    /** A punch hole rather than a notch: about as wide as it is tall. */
    fun isRound(cutout: Box): Boolean = abs(cutout.width - cutout.height) <= maxOf(cutout.width, cutout.height) * 0.2f

    /** Centre x of the ARC mark in screen pixels. Beside the camera, on its open side when there's no text. */
    fun markX(layout: CollapsedLayout, cutout: Box?, screenW: Int, density: Float): Float {
        val box = layout.box
        val r = MARK_RADIUS * density
        if (layout.companion) return box.centerX.toFloat()
        if (layout.ring && cutout != null) return cutout.centerX.toFloat()
        if (layout.showText && cutout != null) {
            // Where the system island puts its picture, unless that would touch the camera.
            val ir = iconRadius(layout, cutout, density)
            return minOf(box.left + box.height * INSET_LEFT + ir, cutout.left - GAP * density - ir)
        }
        val x = when {
            cutout == null -> box.left + 13 * density
            dotSide(cutout, screenW, false) == DotSide.RIGHT -> cutout.right + GAP * density + r
            else -> cutout.left - GAP * density - r
        }
        return x.coerceIn(box.left + r, box.right - r)
    }

    /**
     * Left edge of the time label in screen pixels. Beside a camera it is right-aligned where the system
     * island ends its own content; without one it follows the mark.
     */
    fun textX(layout: CollapsedLayout, cutout: Box?, density: Float, textW: Float = 0f): Float =
        if (cutout != null) layout.box.right - layout.box.height * INSET_RIGHT - textW else layout.box.left + 26 * density

    /**
     * The card the pill opens into — on a tap, a check-in or a milestone. Grows from the camera, clears the
     * status bar, stays on screen, with room for one row of details and a row of two buttons.
     */
    fun expanded(cutout: Box?, screenW: Int, statusBarH: Int, density: Float): Box {
        fun dp(v: Int) = (v * density).toInt()
        val margin = dp(8)
        val w = minOf((screenW * 0.86f).toInt(), dp(360))
        val cx = cutout?.centerX ?: (screenW / 2)
        val left = (cx - w / 2).coerceIn(margin, screenW - margin - w)
        // Same top edge as the resting pill, so the shape stretches down rather than jumping.
        val top = cutout?.let { (it.centerY - maxOf(it.height + (2 * RIM * density).toInt(), dp(20)) / 2).coerceAtLeast(0) } ?: 0
        val bottom = maxOf(statusBarH, top + dp(24)) + dp(104)
        return Box(left, top, left + w, bottom)
    }
}
