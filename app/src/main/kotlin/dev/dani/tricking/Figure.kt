package dev.dani.tricking

import android.graphics.Bitmap
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/** Some pieces of the body and its clothes, each in one of the colours. The [cloth] on its chest is light, dark or bright, counted from 1, and has the print in inks that go with it. */
class Outfit(val name: String, val cloth: Int, val pieces: IntArray, val colors: IntArray)

/**
 * The body that every figure has: a skin of points, each held by up to four bones. Up is y, and lengths are in metres.
 * It is made by tools/body.py. The [print] for the chest says how much there is of each of two inks, in red and in green.
 */
class Body(bytes: ByteArray, val print: Bitmap? = null) {
    val points: Int
    val bones: Int

    // From here to the faces it is all in direct buffers, which OpenGL takes as they are.

    /** Where each point is on the body as it was made, in steps of so many metres. */
    val places: ShortBuffer
    val scale: Float

    /** For each point the way out of the skin there, from -127 to 127, and a 0. */
    val outside: ByteBuffer

    /** Four bones for each point, and how much each of them holds it, from 0 to 255. */
    val holders: ByteBuffer
    val holds: ByteBuffer

    /** The points at the three corners of each triangle, as shorts or as ints. */
    val faces: Buffer

    /** The bone each one hangs on, and where its joint is on the body as it was made. */
    internal val parents: IntArray
    internal val joints: FloatArray

    /** Where the faces of each piece start, and how many corners they have. */
    internal val starts: IntArray
    internal val counts: IntArray
    val outfits: List<Outfit>

    init { // which alone knows how the file is written
        val data = opened(ByteBuffer.allocateDirect(bytes.size).put(bytes), "BODY")
        points = data.int
        bones = data.int
        val corners = data.int
        fun next(size: Int) = data.slice().order(data.order()).also { it.limit(size); data.position(data.position() + size) }
        places = next(points * 6).asShortBuffer()
        scale = 1 / 10_000f
        outside = next(points * 4)
        holders = next(points * 4)
        holds = next(points * 4)
        faces = next(corners * 4).asIntBuffer()
        parents = IntArray(bones) { data.short.toInt() }
        joints = FloatArray(bones * 3) { data.float }
        fun byte() = data.get().toInt() and 0xFF
        counts = IntArray(byte()) { data.int }
        starts = IntArray(counts.size) { counts.take(it).sum() }
        outfits = List(byte()) {
            val name = ByteArray(byte()).also(data::get).decodeToString()
            val cloth = byte()
            val worn = List(byte()) { byte() to byte() }
            Outfit(name, cloth, IntArray(worn.size) { worn[it].first }, IntArray(worn.size) { worn[it].second })
        }
    }

    // A thousand of the points, or a few more, show well enough how far the body reaches. Of each of them the same as above, as numbers.
    private val every = (points / 1_000).coerceAtLeast(1)
    internal val some = (points - 1) / every + 1
    internal val somePlaces = FloatArray(some * 3) { places.get(it / 3 * every * 3 + it % 3) * scale }
    internal val someHolders = IntArray(some * 4) { holders.get(it / 4 * every * 4 + it % 4).toInt() and 0xFF }
    internal val someHolds = FloatArray(some * 4) { (holds.get(it / 4 * every * 4 + it % 4).toInt() and 0xFF) / 255f }

    /** The outfit with this [name], or the first if there is none. */
    fun outfit(name: String?) = outfits.find { it.name == name } ?: outfits.first()
}

/** How the [body] moves in one trick. [frames] count from 0, and a time may lie between two of them. */
class Figure(val body: Body, movement: Movement) {
    constructor(body: Body, bytes: ByteArray) : this(body, movement(bytes))

    val frames = movement.hips.size / 3
    val fps = movement.fps

    // Of every bone in every frame, in the world: its turn as a quaternion, and the place of its joint.
    private val turns = movement.turns.copyOf()
    private val places = FloatArray(frames * body.bones * 3)

    /** Where to look: the hips' x, height and z in every frame, on a calmer way than their own, and a little lower, so that the shadow is in the picture too. */
    private val middle: FloatArray

    /** A ball that the body never leaves, whatever it wears: how high its middle is, over the place to look at, and how far out it goes. */
    val height: Float
    val reach: Float

    /** How far the body gets from there to a side. */
    val wide: Float

    /** How far out the ball goes if its middle is the place to look at itself, which goes up and down with the hips. */
    val span: Float

    init {
        val bones = body.bones
        require(frames > 0 && fps in 1f..1_000f) { "$frames frames at $fps a second" }
        require(turns.size == frames * bones * 4) { "another body's movement" }
        for (frame in 0 until frames) {
            for (k in 0..2) places[frame * bones * 3 + k] = movement.hips[frame * 3 + k]
            for (bone in 0 until bones) hang(frame, bone)
        }
        middle = calm()

        val up = FloatArray(frames * body.some)
        val out = FloatArray(up.size)
        val rows = FloatArray(bones * 12)
        wide = sqrt((0 until frames).maxOf { measure(it, rows, up, out) })
        fun ball(height: Float) = sqrt((0 until frames).maxOf { farthest(it, height, up, out) })
        // Never lower than the hips of someone who stands, and from there up for as long as the ball gets smaller: above its best place it only grows.
        var height = 1.03f
        var reach = ball(height)
        for (higher in 105..203 step 2) {
            val size = ball(higher / 100f)
            if (size >= reach) break
            height = higher / 100f
            reach = size
        }
        this.height = height
        this.reach = reach
        span = sqrt((0 until frames).maxOf { farthest(it, middle[it * 3 + 1], up, out) })
    }

    /** Takes a [bone] out into the world: it was turned on the one it hangs on, which is there already. */
    private fun hang(frame: Int, bone: Int) {
        val b = (frame * body.bones + bone) * 4
        val bw = turns[b]
        val bx = turns[b + 1]
        val by = turns[b + 2]
        val bz = turns[b + 3]
        require(bw * bw + bx * bx + by * by + bz * bz > .5f) { "no turn" }
        val on = body.parents[bone]
        if (on < 0) return
        val a = (frame * body.bones + on) * 4
        val w = turns[a]
        val x = turns[a + 1]
        val y = turns[a + 2]
        val z = turns[a + 3]
        turns[b] = w * bw - x * bx - y * by - z * bz
        turns[b + 1] = w * bx + x * bw + y * bz - z * by
        turns[b + 2] = w * by - x * bz + y * bw + z * bx
        turns[b + 3] = w * bz + x * by - y * bx + z * bw
        val dx = body.joints[bone * 3] - body.joints[on * 3]
        val dy = body.joints[bone * 3 + 1] - body.joints[on * 3 + 1]
        val dz = body.joints[bone * 3 + 2] - body.joints[on * 3 + 2]
        val tx = 2 * (y * dz - z * dy)
        val ty = 2 * (z * dx - x * dz)
        val tz = 2 * (x * dy - y * dx)
        val from = (frame * body.bones + on) * 3
        val to = (frame * body.bones + bone) * 3
        places[to] = places[from] + (dx + w * tx + y * tz - z * ty)
        places[to + 1] = places[from + 1] + (dy + w * ty + z * tx - x * tz)
        places[to + 2] = places[from + 2] + (dz + w * tz + x * ty - y * tx)
    }

    /** Writes down how high [up] some of the points are in a [frame], and how far [out] to a side from the place to look at, squared. The farthest out comes back. */
    private fun measure(frame: Int, rows: FloatArray, up: FloatArray, out: FloatArray): Float {
        pose(frame.toFloat(), rows)
        val places = body.somePlaces
        val holders = body.someHolders
        val holds = body.someHolds
        val middleX = middle[frame * 3]
        val middleZ = middle[frame * 3 + 2]
        var most = 0f
        for (point in 0 until body.some) {
            val px = places[point * 3]
            val py = places[point * 3 + 1]
            val pz = places[point * 3 + 2]
            var x = -middleX
            var y = 0f
            var z = -middleZ
            for (i in point * 4 until point * 4 + 4) {
                val hold = holds[i]
                if (hold == 0f) continue
                val row = holders[i] * 12
                x += hold * (rows[row] * px + rows[row + 1] * py + rows[row + 2] * pz + rows[row + 3])
                y += hold * (rows[row + 4] * px + rows[row + 5] * py + rows[row + 6] * pz + rows[row + 7])
                z += hold * (rows[row + 8] * px + rows[row + 9] * py + rows[row + 10] * pz + rows[row + 11])
            }
            val far = x * x + z * z
            if (far > most) most = far
            up[frame * body.some + point] = y
            out[frame * body.some + point] = far
        }
        return most
    }

    /** How far the farthest of them is in a [frame] from a middle at this [height], squared. */
    private fun farthest(frame: Int, height: Float, up: FloatArray, out: FloatArray): Float {
        var most = 0f
        for (i in frame * body.some until (frame + 1) * body.some) {
            val over = up[i] - height
            val far = out[i] + over * over
            if (far > most) most = far
        }
        return most
    }

    private fun calm() = FloatArray(frames * 3).also { calm ->
        val reach = (fps * .5f).toInt()
        val weights = FloatArray(reach * 2 + 1) { exp(-4f * (it - reach) * (it - reach) / (reach * reach).coerceAtLeast(1)) }
        val all = weights.sum()
        for (frame in 0 until frames) {
            for (by in -reach..reach) {
                val at = (frame + by).coerceIn(0, frames - 1) * body.bones * 3
                for (k in 0..2) calm[frame * 3 + k] += places[at + k] * weights[by + reach]
            }
            for (k in 0..2) calm[frame * 3 + k] /= all
            calm[frame * 3 + 1] -= .08f
        }
    }

    /** The frame before [time], the one after, and how far it is between them. After the last there is none. */
    private inline fun <T> between(time: Float, use: (Int, Int, Float) -> T): T {
        val a = time.toInt().coerceIn(0, frames - 1)
        return use(a, min(a + 1, frames - 1), time - a)
    }

    fun middle(time: Float) = between(time) { a, b, share -> FloatArray(3) { middle[a * 3 + it] + (middle[b * 3 + it] - middle[a * 3 + it]) * share } }

    /** Where each bone takes the points it holds at [time]: three rows of a matrix for each. */
    fun pose(time: Float, rows: FloatArray) = between(time) { a, b, share ->
        for (bone in 0 until body.bones) {
            val from = (a * body.bones + bone) * 4
            val to = (b * body.bones + bone) * 4
            // The short way round: a turn and its negative are the same.
            var along = 0f
            for (k in 0..3) along += turns[from + k] * turns[to + k]
            val rest = if (along < 0) -share else share
            var w = turns[from] * (1 - share) + turns[to] * rest
            var x = turns[from + 1] * (1 - share) + turns[to + 1] * rest
            var y = turns[from + 2] * (1 - share) + turns[to + 2] * rest
            var z = turns[from + 3] * (1 - share) + turns[to + 3] * rest
            val length = sqrt(w * w + x * x + y * y + z * z)
            w /= length; x /= length; y /= length; z /= length
            val r = bone * 12
            rows[r] = 1 - 2 * (y * y + z * z); rows[r + 1] = 2 * (x * y - w * z); rows[r + 2] = 2 * (x * z + w * y)
            rows[r + 4] = 2 * (x * y + w * z); rows[r + 5] = 1 - 2 * (x * x + z * z); rows[r + 6] = 2 * (y * z - w * x)
            rows[r + 8] = 2 * (x * z - w * y); rows[r + 9] = 2 * (y * z + w * x); rows[r + 10] = 1 - 2 * (x * x + y * y)
            for (k in 0..2) { // so that the joint ends where it should be
                val place = places[(a * body.bones + bone) * 3 + k] * (1 - share) + places[(b * body.bones + bone) * 3 + k] * share
                val row = r + k * 4
                rows[row + 3] = place - rows[row] * body.joints[bone * 3] - rows[row + 1] * body.joints[bone * 3 + 1] - rows[row + 2] * body.joints[bone * 3 + 2]
            }
        }
    }
}

internal fun opened(file: ByteBuffer, kind: String) = file.order(ByteOrder.LITTLE_ENDIAN).also {
    it.rewind()
    require(ByteArray(4).also(it::get).decodeToString() == kind) { "not a $kind file" }
}
