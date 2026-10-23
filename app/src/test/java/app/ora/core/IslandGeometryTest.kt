package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandGeometryTest {

    // 1 dp = 1 px keeps the sums readable. A 1080-wide phone, 24-px status bar.
    private val d = 1f
    private val screenW = 1080
    private val statusBar = 24

    /** Pixel-style punch hole: 26 wide, centred, 8 px from the top. */
    private val centeredHole = Box(left = 527, top = 8, right = 553, bottom = 34)

    private fun collapsed(
        cutout: Box?,
        style: IslandStyle = IslandStyle.TIME,
        textW: Int = 30,
    ) = IslandGeometry.collapsed(cutout, screenW, statusBar, d, style, textW)

    @Test
    fun `pill wraps a centred camera hole and shows the time beside it`() {
        val c = collapsed(centeredHole)
        assertTrue(c.showText)
        // extra room each side = max(14 dot area, text 30 + 8) = 38
        assertEquals(26 + 2 * 38, c.box.width)
        assertEquals(centeredHole.centerX, c.box.centerX)
        assertEquals(centeredHole.centerY, c.box.centerY)
        assertTrue(c.box.height >= centeredHole.height)
    }

    @Test
    fun `dot style is just a small ring around the hole`() {
        val c = collapsed(centeredHole, style = IslandStyle.DOT)
        assertFalse(c.showText)
        assertEquals(26 + 2 * 8, c.box.width)
    }

    @Test
    fun `a camera in the corner never gets text, so it cannot cover status icons`() {
        val corner = Box(left = 960, top = 8, right = 986, bottom = 34)
        val c = collapsed(corner, style = IslandStyle.TIME_AND_COUNT)
        assertFalse(c.showText)
        assertEquals(26 + 2 * 8, c.box.width)
        assertEquals(corner.centerX, c.box.centerX)
    }

    @Test
    fun `a wide notch is wrapped as it is`() {
        val notch = Box(left = 400, top = 0, right = 680, bottom = 30)
        val c = collapsed(notch, style = IslandStyle.DOT)
        assertEquals(280 + 2 * 8, c.box.width)
    }

    @Test
    fun `without a cutout the pill floats at the top centre inside the status bar`() {
        val c = collapsed(null)
        assertEquals(screenW / 2, c.box.centerX)
        assertTrue(c.box.height <= statusBar)
        assertTrue(c.box.top >= 0 && c.box.bottom <= statusBar)
        assertTrue(c.showText)
    }

    @Test
    fun `no cutout and dot style is tiny`() {
        val c = collapsed(null, style = IslandStyle.DOT)
        assertTrue(c.box.width <= 40)
    }

    @Test
    fun `expanded card stays on screen for a corner camera`() {
        val corner = Box(left = 1040, top = 8, right = 1066, bottom = 34)
        val e = IslandGeometry.expanded(corner, screenW, statusBar, d)
        assertTrue(e.right <= screenW - 8)
        assertTrue(e.left >= 8)
    }

    @Test
    fun `expanded card sits below the status bar band`() {
        val e = IslandGeometry.expanded(centeredHole, screenW, statusBar, d)
        assertTrue(e.bottom > statusBar)
        assertEquals(centeredHole.centerX, e.centerX)
    }

    @Test
    fun `compact durations fit beside a camera`() {
        assertEquals("<1m", Durations.compact(20_000))
        assertEquals("5m", Durations.compact(5 * 60_000L))
        assertEquals("59m", Durations.compact(59 * 60_000L + 40_000))
        assertEquals("1h05", Durations.compact(65 * 60_000L))
        assertEquals("2h", Durations.compact(120 * 60_000L))
    }

    @Test
    fun `phones are classified by where their camera sits`() {
        assertEquals(CutoutKind.NONE, IslandGeometry.kind(null, screenW))
        assertEquals(CutoutKind.CENTRED, IslandGeometry.kind(centeredHole, screenW))
        assertEquals(CutoutKind.CENTRED, IslandGeometry.kind(Box(400, 0, 680, 30), screenW)) // wide notch
        assertEquals(CutoutKind.CORNER, IslandGeometry.kind(Box(960, 8, 986, 34), screenW))
        assertEquals(CutoutKind.CORNER, IslandGeometry.kind(Box(60, 8, 86, 34), screenW))
    }

    @Test
    fun `a camera touching the screen edge never pushes the pill off screen`() {
        val leftEdge = Box(0, 8, 26, 34)
        val l = collapsed(leftEdge, style = IslandStyle.DOT)
        assertTrue(l.box.left >= 0)
        assertEquals(26 + 8, l.box.width) // padding only on the inner side

        val rightEdge = Box(screenW - 26, 8, screenW, 34)
        val r = collapsed(rightEdge, style = IslandStyle.DOT)
        assertTrue(r.box.right <= screenW)
        assertEquals(26 + 8, r.box.width)
    }

    @Test
    fun `the dot sits on the open side of a corner camera`() {
        assertEquals(IslandGeometry.DotSide.RIGHT, IslandGeometry.dotSide(Box(0, 8, 26, 34), screenW, textShown = false))
        assertEquals(IslandGeometry.DotSide.LEFT, IslandGeometry.dotSide(Box(screenW - 26, 8, screenW, 34), screenW, textShown = false))
        // centred cameras keep the dot on the left, with the time on the right
        assertEquals(IslandGeometry.DotSide.LEFT, IslandGeometry.dotSide(centeredHole, screenW, textShown = true))
    }
}
