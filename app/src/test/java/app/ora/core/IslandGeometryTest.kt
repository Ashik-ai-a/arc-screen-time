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
        // the system island's size on a 1080 px screen: 187/705 and 56/705 of the width
        assertEquals(286, c.box.width)
        assertEquals(85, c.box.height)
        assertEquals(centeredHole.centerX, c.box.centerX)
        assertTrue(c.box.top >= 0)
        assertTrue(c.box.height >= centeredHole.height)
    }

    @Test
    fun `arc only style is a circle round the lens`() {
        val c = collapsed(centeredHole, style = IslandStyle.DOT)
        assertFalse(c.showText)
        assertTrue(c.ring)
        // hole radius 13 + rim 1.5 + 1 = 15.5 -> 15 each side
        assertEquals(30, c.box.width)
        assertEquals(c.box.width, c.box.height)
        assertEquals(centeredHole.centerX, c.box.centerX)
        assertEquals(centeredHole.centerY, c.box.centerY)
    }

    @Test
    fun `a camera in the corner never gets text, so it cannot cover status icons`() {
        val corner = Box(left = 960, top = 8, right = 986, bottom = 34)
        val c = collapsed(corner, style = IslandStyle.TIME_AND_COUNT)
        assertFalse(c.showText)
        assertTrue("a round corner camera gets the ring round its lens", c.ring)
        assertEquals(corner.centerX, c.box.centerX)
        assertTrue("nothing reaches over the clock beside it", c.box.width <= corner.width + 2 * 3)
    }

    @Test
    fun `a wide notch is wrapped as it is`() {
        val notch = Box(left = 400, top = 0, right = 680, bottom = 30)
        val c = collapsed(notch, style = IslandStyle.DOT)
        assertEquals(280 + 2 * 34, c.box.width)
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
    fun `a notch touching the screen edge never pushes the pill off screen`() {
        val leftEdge = Box(0, 0, 60, 26)
        val l = collapsed(leftEdge, style = IslandStyle.DOT)
        assertFalse(l.ring)
        assertTrue(l.box.left >= 0)
        assertEquals(60 + 34, l.box.width) // padding only on the inner side

        val rightEdge = Box(screenW - 60, 0, screenW, 26)
        val r = collapsed(rightEdge, style = IslandStyle.DOT)
        assertTrue(r.box.right <= screenW)
        assertEquals(60 + 34, r.box.width)
    }

    @Test
    fun `the circle round the lens is centred on it`() {
        for (cut in listOf(centeredHole, Box(960, 8, 986, 34), Box(40, 39, 128, 127))) {
            val c = collapsed(cut, style = IslandStyle.DOT)
            assertTrue(c.ring)
            assertEquals(cut.centerX, c.box.centerX)
            assertEquals(cut.centerY, c.box.centerY)
            assertTrue(c.box.width > cut.width)
        }
    }

    @Test
    fun `the dot sits on the open side of a corner camera`() {
        assertEquals(IslandGeometry.DotSide.RIGHT, IslandGeometry.dotSide(Box(0, 8, 26, 34), screenW, textShown = false))
        assertEquals(IslandGeometry.DotSide.LEFT, IslandGeometry.dotSide(Box(screenW - 26, 8, screenW, 34), screenW, textShown = false))
        // centred cameras keep the dot on the left, with the time on the right
        assertEquals(IslandGeometry.DotSide.LEFT, IslandGeometry.dotSide(centeredHole, screenW, textShown = true))
    }

    @Test
    fun `the arc mark always sits fully inside the pill`() {
        val r = IslandGeometry.MARK_RADIUS * d
        for (cut in listOf(centeredHole, Box(0, 0, 60, 26), Box(screenW - 60, 0, screenW, 26), Box(400, 0, 680, 30), null)) {
            for (style in IslandStyle.entries) {
                val c = collapsed(cut, style = style)
                if (c.ring) continue
                val x = IslandGeometry.markX(c, cut, screenW, d)
                assertTrue("$cut $style", x - r >= c.box.left && x + r <= c.box.right)
                // and never on top of the camera
                if (cut != null) assertTrue("$cut $style", x + r <= cut.left || x - r >= cut.right)
            }
        }
    }

    @Test
    fun `the time starts after the mark when there is no camera`() {
        val c = collapsed(null)
        val markRight = IslandGeometry.markX(c, null, screenW, d) + IslandGeometry.MARK_RADIUS * d
        assertTrue(IslandGeometry.textX(c, null, d) > markRight)
    }

    @Test
    fun `the pill is a slim capsule hugging the hole, not the whole status bar`() {
        // A Pixel 10: 84 px hole centred at y 86.5, reported as a 110 x 142 band; 142 px status bar; 2.625 density.
        val density = 2.625f
        val hole = IslandGeometry.hole(Box(485, 0, 595, 142))
        assertTrue(hole.height < 100)
        val c = IslandGeometry.collapsed(hole, 1080, 142, density, IslandStyle.TIME, 40)
        assertTrue("height ${c.box.height}", c.box.height <= hole.height + (3 * density).toInt() + 1)
        assertTrue(c.box.bottom <= 142)
        assertTrue("wider than tall", c.box.width > c.box.height * 2.5f)
    }

    @Test
    fun `on a OnePlus Nord 6 the pill lands on the system island`() {
        // 1272 px wide, camera hole centred at (636, 83). The system pill is 187/705 x 56/705 of the width:
        // 337 x 101 px, so (468, 33) to (805, 134).
        val hole = Box(616, 63, 656, 103)
        val c = IslandGeometry.collapsed(hole, 1272, 110, 3f, IslandStyle.TIME, 90)
        assertEquals(468f, c.box.left.toFloat(), 2f)
        assertEquals(805f, c.box.right.toFloat(), 2f)
        assertEquals(33f, c.box.top.toFloat(), 2f)
        assertEquals(134f, c.box.bottom.toFloat(), 2f)
        // artwork-sized icon, 23 of 31 dp tall, 4 dp in from the left
        val ir = IslandGeometry.iconRadius(c, hole, 3f)
        assertEquals(101f * 23f / 31f / 2f, ir, 1f)
        assertEquals(468f + 101f * 4f / 31f + ir, IslandGeometry.markX(c, hole, 1272, 3f), 2f)
    }

    @Test
    fun `beside a busy system island ARC is a small circle to its right`() {
        val hole = Box(616, 63, 656, 103)
        val c = IslandGeometry.companion(hole, 1272, 110, 3f)
        assertTrue(c.companion)
        assertEquals(c.box.width, c.box.height)
        assertTrue("clear of the system pill", c.box.left > 811)
        assertTrue(c.box.right <= 1272)
        assertEquals(83f, c.box.centerY.toFloat(), 2f)
    }

    @Test
    fun `a real hole or a wide notch is used as reported`() {
        assertEquals(centeredHole, IslandGeometry.hole(centeredHole))
        val notch = Box(400, 0, 680, 30)
        assertEquals(notch, IslandGeometry.hole(notch))
    }

    @Test
    fun `only a wide notch rules the island out`() {
        assertEquals(true, IslandGeometry.fits(Box(498, 44, 582, 128)))   // punch hole
        assertEquals(true, IslandGeometry.fits(Box(498, 0, 582, 84)))     // punch hole whose outline starts at the top edge
        assertEquals(true, IslandGeometry.fits(Box(490, 0, 590, 88)))     // teardrop
        assertEquals(true, IslandGeometry.fits(null))                     // cutout unknown: never hide the island over it
        assertEquals(false, IslandGeometry.fits(Box(300, 0, 780, 90)))    // notch
    }
}
