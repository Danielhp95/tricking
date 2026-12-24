package dev.dani.tricking

import dev.dani.tricking.ui.Camera
import dev.dani.tricking.ui.Side
import dev.dani.tricking.ui.nearest
import dev.dani.tricking.ui.placeNames
import dev.dani.tricking.ui.rows
import dev.dani.tricking.ui.wrap
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphMathTest {
    private val camera = Camera(x = 10f, y = 20f, scale = 2f, width = 400f, height = 800f)

    @Test fun `a place goes to the screen and back`() {
        assertEquals(200f to 400f, camera.screenX(10f) to camera.screenY(20f)) // the middle
        assertEquals(210f to 390f, camera.screenX(15f) to camera.screenY(15f))
        assertEquals(15f to 15f, camera.graphX(210f) to camera.graphY(390f))
    }

    @Test fun `zooming keeps what is under the fingers there`() {
        val near = camera.zoom(3f, atX = 100f, atY = 700f, least = .1f, most = 50f)
        assertEquals(6f, near.scale, 1e-4f)
        assertEquals(camera.graphX(100f), near.graphX(100f), 1e-3f)
        assertEquals(camera.graphY(700f), near.graphY(700f), 1e-3f)
        assertEquals("no further than allowed", 50f, camera.zoom(1000f, 100f, 700f, .1f, 50f).scale, 0f)
        assertEquals(.1f, camera.zoom(.0001f, 100f, 700f, .1f, 50f).scale, 0f)
    }

    @Test fun `moving follows the finger, and never loses the graph`() {
        val moved = camera.move(30f, -10f)
        assertEquals(camera.screenX(0f) + 30f, moved.screenX(0f), 1e-3f)
        assertEquals(camera.screenY(0f) - 10f, moved.screenY(0f), 1e-3f)
        val far = camera.move(1e6f, 1e6f).within(0f, 0f, 100f, 100f)
        assertTrue("$far", far.x in 0f..100f && far.y in 0f..100f)
    }

    @Test fun `a part of the graph fits on the screen`() {
        val all = camera.fit(0f, 0f, 100f, 100f, edge = 20f, most = 50f)
        assertEquals(3.6f, all.scale, 1e-3f) // 400 wide, less an edge on both sides
        assertEquals(50f to 50f, all.x to all.y)
        assertEquals("one trick alone is not blown up", 5f, camera.fit(7f, 7f, 7f, 7f, 20f, most = 5f).scale, 0f)
        val little = camera.copy(width = 30f).fit(0f, 0f, 9f, 9f, 20f, most = 5f).scale
        assertTrue("a screen smaller than its edges doesn't turn it over, and still has all of it: $little", little > 0 && 9 * little <= 30)
    }

    /** The middle of a name at a scale, with dots that have grown by [grown] of the way from their least to their most. */
    private fun middle(at: Float, scale: Float, way: Int, near: Float, far: Float, half: Float, grown: Float) = at * scale + way * (near + (far - near) * grown + half)

    @Test fun `names shown at the same time never overlap, on whichever side of their dots`() {
        val random = Random(3)
        val n = 300
        val x = FloatArray(n) { random.nextFloat() * 100 }
        val y = FloatArray(n) { random.nextFloat() * 100 }
        val w = FloatArray(n) { 60 + random.nextFloat() * 160 }
        val near = FloatArray(n) { if (it < 10) 0f else 3f + random.nextFloat() * 5 }
        val far = FloatArray(n) { if (it < 10) 0f else near[it] + 9 }
        val names = placeNames(x, y, w, 30f, near, far, least = .5f, dots = FloatArray(n), over = n) { i, side -> if ((side == Side.On) == (i < 10)) 1f else Float.POSITIVE_INFINITY }
        assertEquals("the first always has room", 0f, names.from[0], 0f)
        for (scale in listOf(1f, 3f, 8f, 20f, 60f)) for (grown in listOf(0f, .5f, 1f)) {
            val shown = (0 until n).filter { names.from[it] <= scale }
            for (i in shown) for (j in shown) if (i < j) {
                val (a, b) = listOf(i, j).map { middle(x[it], scale, names.side[it].x, near[it], far[it], w[it] / 2, grown) }
                val (c, d) = listOf(i, j).map { middle(y[it], scale, names.side[it].y, near[it], far[it], 15f, grown) }
                assertTrue("$i and $j at $scale", abs(a - b) >= (w[i] + w[j]) / 2 - .02f || abs(c - d) >= 30f - .02f)
            }
        }
        val counts = listOf(1f, 3f, 8f, 20f, 60f).map { s -> names.from.count { it <= s } }
        assertEquals("more names the closer you are", counts.sorted(), counts)
        assertTrue("$counts", counts.first() in 1..25 && counts.last() > 270)
        assertTrue("sides are used", names.side.toSet().size >= 4)
    }

    @Test fun `a small name waits until it covers no dot`() {
        val random = Random(5)
        val n = 200
        val x = FloatArray(n) { random.nextFloat() * 100 }
        val y = FloatArray(n) { random.nextFloat() * 100 }
        val w = FloatArray(n) { 60 + random.nextFloat() * 100 }
        val dots = FloatArray(n) { 3 + random.nextFloat() * 8 }
        val names = placeNames(x, y, w, 30f, dots, dots, least = .5f, dots = dots, over = 20) { _, side -> if (side == Side.On) Float.POSITIVE_INFINITY else 1f }
        for (scale in listOf(1f, 3f, 8f, 20f, 60f)) for (i in 20 until n) if (names.from[i] <= scale) for (j in 0 until n) if (i != j) {
            val across = abs(middle(x[i], scale, names.side[i].x, dots[i], dots[i], w[i] / 2, 0f) - x[j] * scale)
            val down = abs(middle(y[i], scale, names.side[i].y, dots[i], dots[i], 15f, 0f) - y[j] * scale)
            assertTrue("$i on the dot of $j at $scale", across >= w[i] / 2 + dots[j] - .02f || down >= 15f + dots[j] - .02f)
        }
        assertTrue("the big ones don't wait for that", (0 until 20).count { names.from[it] <= 1f } > (20 until n).count { names.from[it] <= 1f })
        assertTrue("close by there is room for nearly all", names.from.count { it <= 60f } > 180)
    }

    @Test fun `a big name takes the side that covers fewest dots`() {
        fun side(vararg dots: Pair<Float, Float>) = placeNames(
            floatArrayOf(0f, *dots.map { it.first }.toFloatArray()), floatArrayOf(0f, *dots.map { it.second }.toFloatArray()), FloatArray(dots.size + 1) { 50f }, 10f,
            FloatArray(dots.size + 1) { 3f }, FloatArray(dots.size + 1) { 3f }, least = 1f, dots = FloatArray(dots.size + 1) { 3f }, over = 1,
        ) { _, side -> if (side == Side.On) Float.POSITIVE_INFINITY else 1f }.side[0]
        assertEquals(Side.Right, side())
        assertEquals(Side.Left, side(20f to 0f))
        assertEquals("one covered is better than two", Side.Left, side(20f to 0f, 40f to 1f, -30f to 0f, 0f to 8f, 10f to 9f, 0f to -8f, 10f to -9f))
    }

    @Test fun `a long name breaks into even lines that fit`() {
        fun wrap(name: String, room: Int) = wrap(name, room.toFloat()) { it.length.toFloat() }
        assertEquals(listOf("Full Twist"), wrap("Full Twist", 10))
        assertEquals(listOf("Double Butterfly", "Twist Hyper"), wrap("Double Butterfly Twist Hyper", 20))
        assertEquals(listOf("Dragonfly", "Corkscrew", "Sidewinder", "Late Round"), wrap("Dragonfly Corkscrew Sidewinder Late Round", 12))
        assertEquals("a word longer than a line stays whole", listOf("Hyper", "Shurikenhook"), wrap("Hyper Shurikenhook", 8))
    }

    @Test fun `a name keeps clear of its own lines, unless the free side is taken`() {
        fun side(vararg lines: Pair<Float, Float>, neighbours: Int = 0) = placeNames(
            FloatArray(1 + neighbours) { if (it == neighbours) 0f else 30f }, FloatArray(1 + neighbours), FloatArray(1 + neighbours) { 50f }, 10f,
            FloatArray(1 + neighbours) { 3f }, FloatArray(1 + neighbours) { 3f }, least = 1f, dots = FloatArray(1 + neighbours), over = 0,
        ) { i, side -> if (side == Side.On) Float.POSITIVE_INFINITY else if (i < neighbours) 1f else 1 + 2f * lines.count { side.meets(it.first, it.second) } }.side.last()
        assertEquals(Side.Left, side(10f to 1f))
        assertEquals(Side.Right, side(-10f to 1f))
        assertEquals("a line down and one to each side leave the top", Side.Above, side(10f to 0f, -10f to 0f, 0f to 10f))
        assertEquals("no room to the right for a while", Side.Below, side(0f to -10f, -10f to 0f, neighbours = 1))
    }

    @Test fun `rows around a picked trick don't touch, and no line passes a name`() {
        for (n in 1..24) for (up in listOf(true, false)) {
            val random = Random(n)
            val w = FloatArray(n) { 60 + random.nextFloat() * 100 }
            val h = FloatArray(n) { if (random.nextInt(4) == 0) 40f else 26f }
            val rows = rows(w, h, spread = 44f, first = 14f, up = up)
            for (i in 0 until n) {
                assertTrue("on its own side", if (up) rows.y[i] + h[i] / 2 <= -13.9f else rows.y[i] - h[i] / 2 >= 13.9f)
                assertTrue("within reach", abs(rows.y[i]) + h[i] / 2 <= rows.reach + .01f)
                for (j in 0 until n) if (i != j && rows.x[i] * rows.x[j] > 0) {
                    assertTrue("$i and $j of $n", abs(rows.y[i] - rows.y[j]) >= (h[i] + h[j]) / 2 - .01f)
                    val along = rows.y[j] / rows.y[i] // where the line to i is level with j
                    if (along < 1) assertTrue("the line to $i passes inside $j of $n", abs(rows.x[i] * along) < abs(rows.x[j]) - 1)
                }
            }
        }
        assertEquals(0f, rows(FloatArray(0), FloatArray(0), 44f, 14f, true).reach, 0f)
    }

    @Test fun `a tap picks the dot under it, or the nearest within reach`() {
        fun tap(at: Float) = nearest(floatArrayOf(200f, 220f, 260f), floatArrayOf(400f, 400f, 400f), floatArrayOf(4f, 12f, 4f), atX = at, atY = 400f, reach = 20f)
        assertEquals(0, tap(196f))
        assertEquals("the edge of the big dot is nearer than the middle of the small one", 1, tap(209f))
        assertEquals(2, tap(275f))
        assertEquals(-1, tap(290f))
    }

    @Test fun `two tricks in the same place don't stop the rest`() {
        val names = placeNames(floatArrayOf(5f, 5f, 80f), floatArrayOf(5f, 5f, 80f), floatArrayOf(50f, 50f, 50f), 20f, FloatArray(3), FloatArray(3), .1f, FloatArray(3), 0) { _, side -> if (side == Side.On) 1f else Float.POSITIVE_INFINITY }
        assertEquals(Float.POSITIVE_INFINITY, names.from[1], 0f)
        assertTrue(names.from[2] < 1f)
    }
}
