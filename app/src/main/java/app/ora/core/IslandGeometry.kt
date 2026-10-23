package app.ora.core

import kotlin.math.abs

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

enum class IslandStyle { DOT, TIME, TIME_AND_COUNT }

enum class CutoutKind { NONE, CENTRED, CORNER }

data class CollapsedLayout(val box: Box, val showText: Boolean)

/**
 * Where the island goes and how big it is, from the phone's real camera cutout.
 * Pure maths, no Android, so every kind of phone can be tested from a desk.
 */
object IslandGeometry {

    /** A cutout this far from the middle is a corner camera; text there would cover status icons. */
    private const val CENTRED_TOLERANCE = 0.12f

    /** Where the camera is, in terms that matter for the island: nothing, in the middle, or off in a corner. */
    fun kind(cutout: Box?, screenW: Int): CutoutKind = when {
        cutout == null -> CutoutKind.NONE
        abs(cutout.centerX - screenW / 2) <= screenW * CENTRED_TOLERANCE -> CutoutKind.CENTRED
        else -> CutoutKind.CORNER
    }

    enum class DotSide { LEFT, RIGHT }

    /** Which side of the camera the status dot goes: the open side of a corner camera, else the left. */
    fun dotSide(cutout: Box, screenW: Int, textShown: Boolean): DotSide =
        if (!textShown && cutout.centerX < screenW / 2 && kind(cutout, screenW) == CutoutKind.CORNER) DotSide.RIGHT else DotSide.LEFT

    fun collapsed(cutout: Box?, screenW: Int, statusBarH: Int, density: Float, style: IslandStyle, textW: Int): CollapsedLayout {
        fun dp(v: Int) = (v * density).toInt()

        if (cutout == null) {
            // No cutout: float a small pill in the middle of the status bar, where nothing else lives.
            val h = minOf(dp(22), statusBarH).coerceAtLeast(dp(14))
            val top = ((statusBarH - h) / 2).coerceAtLeast(0)
            val showText = style != IslandStyle.DOT
            val w = if (showText) dp(30) + textW else dp(36)
            val left = screenW / 2 - w / 2
            return CollapsedLayout(Box(left, top, left + w, top + h), showText)
        }

        val showText = kind(cutout, screenW) == CutoutKind.CENTRED && style != IslandStyle.DOT
        val extra = if (showText) maxOf(dp(14), textW + dp(8)) else dp(8)
        val h = maxOf(cutout.height + dp(6), dp(24))
        val top = (cutout.centerY - h / 2).coerceAtLeast(0)
        // A camera at the very edge gets padding on its open side only; the pill never leaves the screen.
        val left = (cutout.left - extra).coerceAtLeast(0)
        val right = (cutout.right + extra).coerceAtMost(screenW)
        return CollapsedLayout(Box(left, top, right, top + h), showText)
    }

    /** The card shown for check-ins and milestones: grows from the camera, clears the status bar, stays on screen. */
    fun expanded(cutout: Box?, screenW: Int, statusBarH: Int, density: Float): Box {
        fun dp(v: Int) = (v * density).toInt()
        val margin = dp(8)
        val w = minOf((screenW * 0.86f).toInt(), dp(360))
        val cx = cutout?.centerX ?: (screenW / 2)
        val left = (cx - w / 2).coerceIn(margin, screenW - margin - w)
        val top = cutout?.let { (it.centerY - maxOf(it.height + dp(6), dp(24)) / 2).coerceAtLeast(0) } ?: 0
        val bottom = maxOf(statusBarH, top + dp(24)) + dp(58)
        return Box(left, top, left + w, bottom)
    }
}
