package dev.dani.tricking

import dev.dani.tricking.ui.FigurePlayer
import dev.dani.tricking.ui.Look
import dev.dani.tricking.ui.OPEN
import dev.dani.tricking.ui.farEnough
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** An arm of two bones: one from 0 to 1 along x, and one from 1 to 2 that turns up around z. */
class FigureTest {
    private fun bytes(write: ByteBuffer.() -> Unit) = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN).apply(write).run { array().copyOf(position()) }
    private fun ByteBuffer.shorts(vararg all: Number) = all.forEach { putShort(it.toInt().toShort()) }
    private fun ByteBuffer.ints(vararg all: Int) = all.forEach(::putInt)

    private val points = listOf(0f to 0f, 1f to 0f, 2f to 0f, 2f to .1f)
    private val whole = bytes {
        put("BODY".toByteArray())
        ints(points.size, 2, 3)
        for ((x, y) in points) shorts(x * 10_000, y * 10_000, 0)
        repeat(points.size) { put(byteArrayOf(0, 0, 127, 0)) }
        for (bone in listOf(0, 0, 1, 1)) put(byteArrayOf(bone.toByte(), 0, 0, 0))
        repeat(points.size) { put(byteArrayOf(-1, 0, 0, 0)) }
        ints(1, 2, 3)
        shorts(-1, 0)
        for (at in listOf(0f, 0f, 0f, 1f, 0f, 0f)) putFloat(at)
        put(1); putInt(3) // its one piece
        put(2)
        put(4); put("Bare".toByteArray()); put(byteArrayOf(0, 1, 0, 0))
        put(4); put("Tank".toByteArray()); put(byteArrayOf(2, 1, 0, 4))
    }
    private val body = Body(whole)

    /** The second bone turned up by so many degrees in each frame, the first one standing at x and so high, and turned to a side. */
    private fun move(vararg frames: Pair<Float, Float>, flipped: Set<Int> = emptySet(), fps: Float = 10f, high: Float = 0f, side: Double = 0.0) = Movement(
        fps, frames.flatMap { (x, _) -> listOf(x, high, 0f) }.toFloatArray(),
        frames.flatMapIndexed { k, (_, degrees) ->
            val half = degrees * PI / 360
            val sign = if (k in flipped) -1 else 1
            listOf(cos(side), 0.0, sin(side), 0.0, cos(half) * sign, 0.0, 0.0, sin(half) * sign).map { it.toFloat() }
        }.toFloatArray(),
    )
    private fun arm(vararg frames: Pair<Float, Float>, flipped: Set<Int> = emptySet(), high: Float = 0f, side: Double = 0.0) =
        Figure(body, move(*frames, flipped = flipped, high = high, side = side))

    private fun Figure.hand(time: Float): FloatArray {
        val rows = FloatArray(24).also { pose(time, it) }
        return FloatArray(3) { rows[12 + it * 4] * 2 + rows[12 + it * 4 + 3] } // the point at x = 2, held by the second bone
    }

    /** Where a [point] of the body is when its bones are at [rows]. */
    private fun place(point: Int, rows: FloatArray) = FloatArray(3) { k ->
        (point * 4 until point * 4 + 4).sumOf { i ->
            val row = body.holders[i] * 12 + k * 4
            val there = (0..2).sumOf { rows[row + it] * body.places[point * 3 + it].toDouble() * body.scale } + rows[row + 3]
            there * (body.holds[i].toInt() and 0xFF) / 255
        }.toFloat()
    }

    @Test fun aPointGoesWhereItsBoneTakesIt() {
        val arm = arm(0f to 0f, 3f to 90f)
        assertArrayEquals(floatArrayOf(2f, 0f, 0f), arm.hand(0f), 1e-3f)
        assertArrayEquals(floatArrayOf(4f, 1f, 0f), arm.hand(1f), 1e-3f)
    }

    @Test fun aBoneTurnsWithTheOneItHangsOn() {
        fun times(a: List<Double>, b: List<Double>) = listOf( // quaternions with w first
            a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3], a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
            a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1], a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
        )
        fun turned(q: List<Double>, way: List<Double>) = times(times(q, listOf(0.0) + way), listOf(q[0], -q[1], -q[2], -q[3])).drop(1)
        val random = Random(3)
        repeat(20) {
            val (first, second) = List(2) { List(4) { random.nextDouble(-1.0, 1.0) }.let { q -> q.map { it / sqrt(q.sumOf { it * it }) } } }
            val arm = Figure(body, Movement(30f, FloatArray(3), (first + second).map { it.toFloat() }.toFloatArray()))
            val fromTheElbow = turned(second, listOf(1.0, 0.0, 0.0))
            val hand = turned(first, listOf(1 + fromTheElbow[0], fromTheElbow[1], fromTheElbow[2]))
            assertArrayEquals(hand.map { it.toFloat() }.toFloatArray(), arm.hand(0f), 1e-3f)
        }
    }

    @Test fun betweenTwoFramesItIsBetweenThem() {
        val half = cos(PI / 4).toFloat()
        assertArrayEquals(floatArrayOf(1 + half, half, 0f), arm(0f to 0f, 0f to 90f).hand(.5f), 1e-3f)
        assertArrayEquals(floatArrayOf(1 + half, half, 0f), arm(0f to 0f, 0f to 90f, flipped = setOf(1)).hand(.5f), 1e-3f) // the same turn, written the other way
    }

    @Test fun theLastFrameDoesNotSlideBackToTheFirst() {
        assertArrayEquals(floatArrayOf(1f, 1f, 0f), arm(0f to 0f, 0f to 90f).hand(1.7f), 1e-3f)
    }

    @Test fun theEyeFollowsMoreCalmlyThanTheHipsMove() {
        val jump = arm(*Array(20) { (if (it == 10) 1f else 0f) to 0f })
        assertTrue(jump.middle(10f)[0] in .01f..0.5f)
        assertEquals(.7f, arm(.7f to 0f, .7f to 0f).middle(.5f)[0], 1e-3f)
    }

    @Test fun nothingOfItIsCutOffFromAnySide() {
        val arm = arm(0f to 0f, .2f to 60f, .1f to 90f, 0f to 120f, .3f to 250f)
        val rows = FloatArray(24)
        for (goesAlong in listOf(false, true)) for (shape in listOf(.45f, 1f, 2.2f)) for (time in 0 until arm.frames) {
            arm.pose(time.toFloat(), rows)
            val (x, hips, z) = arm.middle(time.toFloat())
            for (point in 0 until body.points) for (a in 0 until 24) for (up in listOf(-.4f, 0f, .14f, .5f, 1f, 1.5f)) {
                val around = a * PI.toFloat() / 12
                val at = place(point, rows).let { floatArrayOf(it[0] - x, it[1] - (if (goesAlong) hips else arm.height), it[2] - z) }
                fun along(vararg way: Float) = at[0] * way[0] + at[1] * way[1] + at[2] * way[2]
                val far = farEnough(arm, shape, goesAlong) - along(cos(up) * sin(around), sin(up), cos(up) * cos(around))
                val right = along(cos(around), 0f, -sin(around)) / far / tan(OPEN / 2)
                val high = along(-sin(up) * sin(around), cos(up), -sin(up) * cos(around)) / far / tan(OPEN / 2)
                assertTrue("point $point at $time from $around, $up in $shape: $right, $high", abs(right) <= shape && abs(high) <= .96f)
            }
        }
    }

    @Test fun theBallIsAsSmallAsItCanBe() {
        for (high in listOf(0f, .7f, 1.3f)) {
            val arm = arm(0f to 0f, .2f to 60f, .1f to 90f, 0f to 120f, .3f to 250f, high = high, side = .4)
            val rows = FloatArray(24)
            val all = (0 until arm.frames).flatMap { frame -> // how far out, how high, and how high the hips are
                arm.pose(frame.toFloat(), rows)
                val (x, hips, z) = arm.middle(frame.toFloat())
                (0 until body.points).map { point -> place(point, rows).let { Triple(hypot(it[0] - x, it[2] - z), it[1], hips) } }
            }
            fun ball(height: Float) = all.maxOf { (out, up) -> hypot(out, up - height) }
            assertEquals(ball(arm.height), arm.reach, 1e-4f)
            assertEquals((103..203 step 2).minOf { ball(it / 100f) }, arm.reach, 1e-4f)
            assertEquals(all.maxOf { it.first }, arm.wide, 1e-4f)
            assertEquals(all.maxOf { (out, up, hips) -> hypot(out, up - hips) }, arm.span, 1e-4f)
        }
    }

    @Test fun outfitsAreReadWithTheirPiecesAndColours() {
        assertEquals(listOf("Bare", "Tank"), body.outfits.map { it.name })
        val tank = body.outfits[1]
        assertEquals(2 to 4, tank.cloth to tank.colors.single())
        assertEquals(0 to 3, body.starts[tank.pieces.single()] to body.counts[tank.pieces.single()])
    }

    @Test fun anOutfitThatIsGoneMakesWayForTheFirst() = assertEquals(listOf("Tank", "Bare", "Bare"), listOf("Tank", "Cape", null).map { body.outfit(it).name })

    @Test fun aBodyCutShortIsRefused() { for (size in whole.indices) assertThrows("$size bytes", RuntimeException::class.java) { Body(whole.copyOf(size)) } }

    /** A movement that tools/made_up.py wrote. */
    private val madeUp = File("src/androidTest/assets/figures/butterfly-kick.bin").readBytes()

    @Test fun aMovementIsReadAsTheToolsReadIt() {
        val read = movement(madeUp)
        assertEquals(30f to 55, read.fps to read.hips.size / 3)
        val written = File("src/test/resources/made-up.txt").readLines().map { line -> line.split(' ').map { it.toFloat() } }
        for (numbers in written) { // a frame, and all that is in it
            val frame = numbers[0].toInt()
            val now = List(3) { read.hips[frame * 3 + it] } + List(28 * 4) { read.turns[(frame * 28) * 4 + it] }
            assertArrayEquals("frame $frame", numbers.drop(1).toFloatArray(), now.toFloatArray(), 1e-5f)
        }
        assertEquals(listOf(0f, 54f), written.map { it[0] }.let { listOf(it.first(), it.last()) })
    }

    @Test fun aBrokenMovementIsRefused() {
        fun refused(what: String, read: () -> Unit) { assertThrows(what, RuntimeException::class.java) { read() } }
        for (size in madeUp.indices) refused("cut short after $size bytes") { movement(madeUp.copyOf(size)) }
        refused("no movement") { movement("Here is some text, which is no movement at all.".toByteArray()) }
        refused("one of the first version") { movement(madeUp.copyOf().also { it[3] = 'E'.code.toByte() }) }
        refused("another body's") { Figure(body, madeUp) }
        refused("empty") { arm() }
        for (fps in listOf(0f, -30f, 1e9f, Float.NaN, Float.POSITIVE_INFINITY)) refused("$fps frames a second") { Figure(body, move(0f to 0f, fps = fps)) }
        refused("a turn that is none") { Figure(body, move(0f to 0f, .1f to 90f).also { it.turns.fill(0f, 12) }) }
        val random = Random(1)
        repeat(5_000) {
            val bytes = madeUp.copyOf().apply { repeat(random.nextInt(1, 9)) { set(random.nextInt(size), random.nextInt().toByte()) } }
            if (!bytes.contentEquals(madeUp)) refused("damaged") { movement(bytes) }
        }
    }

    @Test fun theAppsOwnBodyHoldsTogether() {
        val body = Body(File("src/main/assets/body.bin").readBytes())
        val faces = body.faces
        for (i in 0 until faces.capacity()) assertTrue((if (faces is ShortBuffer) faces[i].toInt() and 0xFFFF else (faces as IntBuffer)[i]) < body.points)
        for (point in 0 until body.points) {
            val holders = point * 4 until point * 4 + 4
            assertTrue(holders.all { body.holders[it] < body.bones })
            assertEquals(255, holders.sumOf { body.holds[it].toInt() and 0xFF })
        }
        assertTrue(body.bones == body.parents.size && body.parents.withIndex().all { (bone, on) -> on < bone }) // so that each comes after the one it hangs on
        for (outfit in body.outfits) assertTrue(outfit.name, outfit.pieces.all { body.starts[it] + body.counts[it] <= faces.capacity() })
        val standing = Figure(body, File("src/main/assets/standing.bin").readBytes())
        assertEquals(1, standing.frames)
        assertTrue("${standing.reach}", standing.reach in .9f..1.2f) // half of someone who stands, and a little more
    }

    /** All that are there, and whoever has only the code has none. One that was written wrongly jumps, never touches the floor, or is of another size. */
    @Test fun everyMovementInTheAppIsSound() {
        val body = Body(File("src/main/assets/body.bin").readBytes())
        val files = File("src/main/assets/figures").listFiles { it.extension == "bin" }.orEmpty().toList()
        assertEquals(emptyList<String>(), files.parallelStream().map { file -> faults(file, body).map { "${file.name}: $it" } }.toList().flatten())
    }

    private fun faults(file: File, body: Body): List<String> {
        val figure = try { Figure(body, file.readBytes()) } catch (e: RuntimeException) { return listOf("$e") }
        val rows = FloatArray(body.bones * 12)
        val joints = List(figure.frames) { frame -> // where each is
            figure.pose(frame.toFloat(), rows)
            FloatArray(body.bones * 3) { i -> (i / 3 * 12 + i % 3 * 4).let { row -> rows[row + 3] + (0..2).sumOf { rows[row + it] * body.joints[i / 3 * 3 + it].toDouble() }.toFloat() } }
        }
        fun far(x: Float, y: Float, z: Float = 0f) = sqrt(x * x + y * y + z * z)
        val places = 0 until body.bones * 3 step 3
        return listOf(
            Triple("frames", figure.frames.toFloat(), 20f..600f),
            Triple("frames a second", figure.fps, 20f..61f),
            Triple("m from its middle outwards", figure.reach, .95f..2.2f),
            Triple("m over the floor where it is lowest", joints.minOf { frame -> places.minOf { frame[it + 1] } }, -.1f..0.25f),
            Triple("m from the middle of the floor", joints.maxOf { frame -> places.maxOf { far(frame[it], frame[it + 2]) } }, 0f..10f),
            Triple("m a second where it is fastest", figure.fps * (joints.zipWithNext { a, b -> places.maxOf { far(b[it] - a[it], b[it + 1] - a[it + 1], b[it + 2] - a[it + 2]) } }.maxOrNull() ?: 0f), 0f..30f),
        ).filter { (_, size, usual) -> size !in usual }.map { (what, size) -> "$size $what" } + listOf("no such trick").filter { file.nameWithoutExtension !in shipped.byId }
    }

    private fun player(start: Float = 0f, turned: (Look) -> Unit = {}) = FigurePlayer(start, turned = turned).apply { figure = arm(*Array(10) { 0f to it * 9f }) }

    @Test fun itPlaysInALoop() {
        val player = player(9.5f)
        player.pass(.1f) // a frame, at 10 a second
        assertEquals(.5f, player.time, 1e-3f)
        assertEquals(0, player.frame)
    }

    @Test fun aStepPausesOnAWholeFrame() {
        val player = player(3.7f)
        player.step(1)
        assertFalse(player.playing)
        assertEquals(4f, player.time, 0f)
        repeat(6) { player.step(1) }
        assertEquals(0, player.frame)
        player.step(-1)
        assertEquals(9, player.frame)
        player.pass(1f)
        assertEquals(9f, player.time, 0f)
    }

    @Test fun aFingerOnTheLineHoldsIt() {
        val player = player()
        player.hold(true)
        player.goTo(6)
        player.pass(.2f)
        assertEquals(6f, player.time, 0f)
        player.hold(false)
        player.pass(.2f)
        assertEquals(8f, player.time, 1e-3f)
        assertTrue(player.playing)
    }

    @Test fun itGoesOnToWhereItIsToStopAndWaitsThere() {
        val player = player(8f)
        assertEquals("beyond the end", 1f, player.stopIn(.3f), 1e-4f)
        player.pass(.1f)
        assertEquals("until then as ever", 9f, player.time, 1e-4f)
        repeat(3) { player.pass(.5f) }
        assertEquals(1f, player.time, 1e-4f)
        player.goOn()
        player.pass(.2f)
        assertEquals(3f, player.time, 1e-3f)
        player.toggle()
        assertEquals("paused it is there already", 3f, player.stopIn(.3f), 0f)
    }

    @Test fun whatTakesAnothersPlaceWaitsThereUntilThen() {
        val player = FigurePlayer() // its movement is still being read
        player.waitAt(3.5f, playing = true)
        assertEquals(3.5f, player.time, 0f)
        player.figure = arm(*Array(10) { 0f to it * 9f })
        repeat(3) { player.pass(.2f) }
        assertEquals(3.5f, player.time, 0f)
        player.goOn()
        player.pass(.1f)
        assertEquals(4.5f, player.time, 1e-3f)
        player.waitAt(6f, playing = false)
        player.goOn()
        player.pass(.1f)
        assertEquals("it rests as the other one did", 6f, player.time, 0f)
    }

    @Test fun onlyWhatIsDoneByHandCountsAsThat() {
        val player = player()
        for (byItself in listOf<() -> Unit>({ player.pass(.1f) }, { player.stopIn(.3f) }, { player.waitAt(2f, playing = true) }, player::goOn)) byItself()
        assertEquals(0, player.touched)
        for (byHand in listOf<() -> Unit>(player::toggle, { player.step(1) }, { player.goTo(3) }, { player.hold(true) }, { player.hold(false) })) {
            val before = player.touched
            byHand()
            assertTrue(player.touched > before)
        }
    }

    @Test fun itIsSeenFromAnySideButNeverUpsideDown() {
        var last = Look()
        val player = player { last = it }
        repeat(10) { player.turn(1f, .4f, 1.5f) }
        assertEquals(1.5f, player.look.up, 0f) // from above
        assertEquals(4f, player.look.close, 0f)
        assertEquals(player.look, last)
        repeat(10) { player.turn(1f, -.4f, .5f) }
        assertEquals(-1.5f, player.look.up, 0f) // and from below
        assertEquals(.6f, player.look.close, 0f)
    }
}
