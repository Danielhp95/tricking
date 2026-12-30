package dev.dani.tricking

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** How a body moves: in each frame the place of the [hips], and the [turns] of all its bones, each on the one it hangs on, as a quaternion with w first. */
class Movement(val fps: Float, val hips: FloatArray, val turns: FloatArray)

// The rest reads a movement's file, as packed() in tools/moves.py writes it, with the same tables. Every second frame is guessed from the two
// such before it, and those between from both sides. What a guess lacks is there in whole steps, three numbers for the hips' place and three
// for each bone.

private const val BONES = 28

/** How long the steps are for the hips' place, and around each axis of each bone: the less one sees of them, the longer. */
private val LONG = List(3) { 1.5f } + "5754a44a45954a54a56b688a88a575aabaab9b9a77a77797b55b55b55b55baabaabbbbbbbbbbbbbaabaa".map { 2f.pow(it.digitToInt(12) / 2f) }

/** The part of the body that the hips' place and each bone belong to. Each part has finer steps where it needs them. */
private val PART = "00123123123123453454545454545".map { it.digitToInt() }

/** From which frames one is guessed, and how much they weigh: the first of these that are all there. */
private val EVEN = listOf(listOf(-2 to 1.6f, -4 to -.6f), listOf(-2 to 1f), emptyList())
private val ODD = listOf(listOf(-1 to 9 / 16f, 1 to 9 / 16f, -3 to -1 / 16f, 3 to -1 / 16f), listOf(-1 to .5f, 1 to .5f), listOf(-1 to 1f))

/** From which frames one tells how large the numbers may be, and how much they weigh. */
private val LIKE_EVEN = listOf(-2 to 2, -4 to 2)
private val LIKE_ODD = listOf(-2 to 4, -4 to 2, -1 to 1, 1 to 1)

fun movement(bytes: ByteArray): Movement {
    val head = opened(ByteBuffer.wrap(bytes), "MOV2")
    require(head.int == CRC32().apply { update(bytes, 8, bytes.size - 8) }.value.toInt()) { "a damaged movement" }
    val fps = head.float
    val frames = head.short.toInt() and 0xFFFF
    require(head.get().toInt() == BONES) { "another body's movement" }
    val shortest = (head.get().toInt() and 0xFF) / 40_000f
    val numbers = Numbers(bytes, head.position())
    val hips = FloatArray(frames * 3)
    val turns = FloatArray(frames * BONES * 4)
    val sizes = Array(frames) { IntArray(LONG.size) } // of the numbers in each frame, in quarters of a step
    val row = IntArray(LONG.size)
    for (frame in (0 until frames step 2) + (1 until frames step 2)) {
        val odd = frame % 2
        val fine = IntArray(6) { numbers.next(21 + it) }
        val like = (if (odd == 1) LIKE_ODD else LIKE_EVEN).mapNotNull { (by, weight) -> sizes.getOrNull(frame + by)?.to(weight) }
        for (i in LONG.indices) {
            val unit = 4 shr fine[PART[i / 3]]
            var size = like.sumOf { (there, weight) -> there[i] * weight } / unit
            if (odd == 1) for (k in 1..i % 3) size += 2 * k * abs(row[i - k]) // and as around the axes before
            row[i] = numbers.next(if (frame == 0) 20 else odd * 10 + min(9, 32 - size.countLeadingZeroBits()))
            if (frame > 0) sizes[frame][i] = abs(row[i]) * unit
        }
        fun lack(i: Int) = row[i] * shortest * LONG[i] / (1 shl fine[PART[i / 3]])
        val near = (if (odd == 1) ODD else EVEN).first { all -> all.all { (by, _) -> frame + by in 0 until frames } }
        for (k in 0..2) {
            for ((by, weight) in near) hips[frame * 3 + k] += hips[(frame + by) * 3 + k] * weight
            hips[frame * 3 + k] += lack(k)
        }
        for (bone in 0 until BONES) {
            val at = (frame * BONES + bone) * 4
            if (near.isEmpty()) turns[at] = 1f
            for ((by, weight) in near) {
                val from = at + by * BONES * 4
                var along = 0f
                for (k in 0..3) along += turns[from + k] * turns[at + near[0].first * BONES * 4 + k]
                for (k in 0..3) turns[at + k] += turns[from + k] * if (along < 0) -weight else weight // a turn and its negative are the same
            }
            turn(turns, at, lack(3 + bone * 3), lack(4 + bone * 3), lack(5 + bone * 3))
        }
    }
    return Movement(fps, hips, turns)
}

/** Turns the quaternion [at] this place in [all] a little more, by the quaternion 1, x, y, z. */
private fun turn(all: FloatArray, at: Int, x: Float, y: Float, z: Float) {
    val w = all[at]
    val a = all[at + 1]
    val b = all[at + 2]
    val c = all[at + 3]
    all[at] = w - a * x - b * y - c * z
    all[at + 1] = a + w * x + b * z - c * y
    all[at + 2] = b + w * y + c * x - a * z
    all[at + 3] = c + w * z + a * y - b * x
    val length = sqrt((at..at + 3).sumOf { (all[it] * all[it]).toDouble() }).toFloat()
    for (k in at..at + 3) all[k] /= length
}

/** Whole numbers, small more often than not, in as few bits as they are easy to guess: a range coder whose odds learn from the answers before, as in LZMA. */
private class Numbers(private val data: ByteArray, private var at: Int) {
    private var range = 0xFFFF_FFFFL
    private var low = 0L
    private val odds = IntArray(27 * 64) { 32_768 } // for each kind of number and each question about it
    private val asked = IntArray(odds.size) // how often, and the more often, the less an answer changes the odds

    init { repeat(4) { shift() } }

    private fun shift() {
        low = low shl 8 or (data.getOrElse(at++) { 0 }.toLong() and 0xFF) // zeros at the end are left out
    }

    /** Whether something is so. [about] is how likely that was, of 65,536. */
    private fun yes(about: Int): Boolean {
        val cut = (range shr 16) * about
        val yes = low < cut
        if (yes) range = cut
        else {
            low -= cut
            range -= cut
        }
        while (range < 1 shl 24) {
            range = range shl 8
            shift()
        }
        return yes
    }

    private fun learnt(question: Int): Boolean {
        val about = odds[question]
        val fast = 131_072 / (2 * asked[question] + 3)
        val yes = yes(about)
        odds[question] = if (yes) about + ((65_536 - about) * fast ushr 16) else about - (about * fast ushr 16)
        if (asked[question] < 127) asked[question]++
        return yes
    }

    /** Asks how many bits it has, then for each after the first, of which only the second is learnt, and for its sign. */
    fun next(kind: Int): Int {
        var size = 0
        while (learnt(kind * 64 + size)) size++
        if (size == 0) return 0
        var number = 1
        for (bit in 2..size) number = number * 2 + if (if (bit == 2) learnt(kind * 64 + 32 + size) else yes(32_768)) 1 else 0
        return if (yes(32_768)) -number else number
    }
}
