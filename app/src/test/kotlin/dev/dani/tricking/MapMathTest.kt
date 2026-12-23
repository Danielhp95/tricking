package dev.dani.tricking

import dev.dani.tricking.ui.Camera
import dev.dani.tricking.ui.nearest
import dev.dani.tricking.ui.roomFor
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapMathTest {
    private val camera = Camera(x = 10f, y = 20f, scale = 2f, width = 400f, height = 800f)

    @Test fun `a place goes to the screen and back`() {
        assertEquals(200f to 400f, camera.screenX(10f) to camera.screenY(20f)) // the middle
        assertEquals(210f to 390f, camera.screenX(15f) to camera.screenY(15f))
        assertEquals(15f to 15f, camera.mapX(210f) to camera.mapY(390f))
    }

    @Test fun `zooming keeps what is under the fingers there`() {
        val near = camera.zoom(3f, atX = 100f, atY = 700f, least = .1f, most = 50f)
        assertEquals(6f, near.scale, 1e-4f)
        assertEquals(camera.mapX(100f), near.mapX(100f), 1e-3f)
        assertEquals(camera.mapY(700f), near.mapY(700f), 1e-3f)
        assertEquals("no further than allowed", 50f, camera.zoom(1000f, 100f, 700f, .1f, 50f).scale, 0f)
        assertEquals(.1f, camera.zoom(.0001f, 100f, 700f, .1f, 50f).scale, 0f)
    }

    @Test fun `moving follows the finger, and never loses the map`() {
        val moved = camera.move(30f, -10f)
        assertEquals(camera.screenX(0f) + 30f, moved.screenX(0f), 1e-3f)
        assertEquals(camera.screenY(0f) - 10f, moved.screenY(0f), 1e-3f)
        val far = camera.move(1e6f, 1e6f).within(0f, 0f, 100f, 100f)
        assertTrue("$far", far.x in 0f..100f && far.y in 0f..100f)
    }

    @Test fun `a part of the map fits on the screen`() {
        val all = camera.fit(0f, 0f, 100f, 100f, edge = 20f, most = 50f)
        assertEquals(3.6f, all.scale, 1e-3f) // 400 wide, less an edge on both sides
        assertEquals(50f to 50f, all.x to all.y)
        assertEquals("one trick alone is not blown up", 5f, camera.fit(7f, 7f, 7f, 7f, 20f, most = 5f).scale, 0f)
    }

    @Test fun `names shown at the same time never overlap, and the first ones come first`() {
        val random = Random(3)
        val n = 300
        val x = FloatArray(n) { random.nextFloat() * 100 }
        val y = FloatArray(n) { random.nextFloat() * 100 }
        val w = FloatArray(n) { 60 + random.nextFloat() * 160 }
        val down = FloatArray(n) { if (it < 10) 0f else 12f + random.nextFloat() * 10 } // some names stand on their place, the rest under a dot
        val from = roomFor(x, y, w, down, 30f)
        assertEquals("the first always has room", 0f, from[0], 0f)
        for (scale in listOf(1f, 3f, 8f, 20f, 60f)) {
            val shown = (0 until n).filter { from[it] <= scale }
            for (i in shown) for (j in shown) if (i < j) {
                assertTrue("$i and $j at $scale", abs(x[i] - x[j]) * scale >= (w[i] + w[j]) / 2 - .01f || abs((y[i] - y[j]) * scale + down[i] - down[j]) >= 30f - .01f)
            }
        }
        val counts = listOf(1f, 3f, 8f, 20f, 60f).map { s -> from.count { it <= s } }
        assertEquals("more names the closer you are", counts.sorted(), counts)
        assertTrue("$counts", counts.first() in 1..20 && counts.last() > 250)
    }

    @Test fun `a tap picks the dot under it, or the nearest within reach`() {
        val x = floatArrayOf(0f, 10f, 30f)
        val y = floatArrayOf(0f, 0f, 0f)
        val r = floatArrayOf(4f, 12f, 4f)
        val c = Camera(x = 0f, y = 0f, scale = 2f, width = 400f, height = 800f) // on the screen: 200, 220 and 260 across
        fun tap(at: Float) = nearest(c, x, y, r, atX = at, atY = 400f, reach = 20f)
        assertEquals(0, tap(196f))
        assertEquals("the edge of the big dot is nearer than the middle of the small one", 1, tap(209f))
        assertEquals(2, tap(275f))
        assertEquals(-1, tap(290f))
    }

    @Test fun `two tricks in the same place don't stop the rest`() {
        val from = roomFor(floatArrayOf(5f, 5f, 80f), floatArrayOf(5f, 5f, 80f), floatArrayOf(50f, 50f, 50f), FloatArray(3), 20f)
        assertEquals(Float.POSITIVE_INFINITY, from[1], 0f)
        assertTrue(from[2] < 1f)
    }
}
