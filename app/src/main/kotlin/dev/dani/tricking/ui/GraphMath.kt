package dev.dani.tricking.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The part of the graph on a screen of [width] by [height] pixels: the place in its middle, and how many pixels a unit of the graph takes. */
data class Camera(val x: Float, val y: Float, val scale: Float, val width: Float, val height: Float) {
    fun screenX(at: Float) = width / 2 + (at - x) * scale
    fun screenY(at: Float) = height / 2 + (at - y) * scale
    fun graphX(at: Float) = x + (at - width / 2) / scale
    fun graphY(at: Float) = y + (at - height / 2) / scale

    fun move(dx: Float, dy: Float) = copy(x = x - dx / scale, y = y - dy / scale)

    /** Closer or further, with the place at [atX], [atY] on the screen staying there. */
    fun zoom(by: Float, atX: Float, atY: Float, least: Float, most: Float): Camera {
        val next = copy(scale = (scale * by).coerceIn(least, most))
        return next.copy(x = graphX(atX) - (atX - width / 2) / next.scale, y = graphY(atY) - (atY - height / 2) / next.scale)
    }

    /** The same, with its middle kept on the graph. */
    fun within(left: Float, top: Float, right: Float, bottom: Float) = copy(x = x.coerceIn(left, right), y = y.coerceIn(top, bottom))

    /** All of a part of the graph, with [edge] pixels around it, or fewer where they would take more than half of the room. */
    fun fit(left: Float, top: Float, right: Float, bottom: Float, edge: Float, most: Float) = copy(
        x = (left + right) / 2, y = (top + bottom) / 2,
        scale = min(room(width, edge) / (right - left), room(height, edge) / (bottom - top)).let { if (it.isFinite()) min(it, most) else most },
    )

    private fun room(size: Float, edge: Float) = maxOf(size - 2 * edge, size / 2, 1f)
}

/** Where a name stands: beside its dot, or on its place if there is no dot. */
enum class Side(val x: Int, val y: Int) {
    Right(1, 0), Left(-1, 0), Below(0, 1), Above(0, -1), On(0, 0);

    /** Whether a line that leaves the dot this way runs through a name on this side. */
    fun meets(dx: Float, dy: Float) = when (this) {
        Right -> dx > 0 && abs(dy) < dx * .45f
        Left -> dx < 0 && abs(dy) < -dx * .45f
        Below -> dy > abs(dx) * .15f
        Above -> -dy > abs(dx) * .15f
        On -> false
    }
}

/** The side each name stands on, and the scale from which on it has room there. */
class Names(val side: Array<Side>, val from: FloatArray)

/**
 * Finds room for names. They keep their size while the graph grows, and the first ones come first: a name waits until it
 * can no longer touch one before it, so none comes and goes as the graph moves.
 * [near] and [far] are how many pixels a name stands from the middle of its dot, at least and at most, as dots grow too.
 * [toll] is what a side costs: 1 is a good one, 2 has to have room at half the scale to be chosen, infinity is no choice.
 * A name also waits until it covers no other dot, by the most pixels the [dots] reach. Only the first [over] names may
 * cover some, if no side is free at the [least] scale.
 */
fun placeNames(
    x: FloatArray, y: FloatArray, widths: FloatArray, height: Float, near: FloatArray, far: FloatArray, least: Float,
    dots: FloatArray, over: Int, toll: (Int, Side) -> Float,
): Names {
    val n = x.size
    val from = FloatArray(n) { Float.POSITIVE_INFINITY }
    val sides = Array(n) { Side.On }
    // Where the middle of a name can be, from its dot, along one direction.
    fun low(i: Int, way: Int, half: Float) = if (way > 0) near[i] + half else if (way < 0) -far[i] - half else 0f
    fun high(i: Int, way: Int, half: Float) = if (way > 0) far[i] + half else if (way < 0) -near[i] - half else 0f

    /** From which scale on two names are clear of each other along one direction: [d] apart on the graph, [room] needed. */
    fun clear(d: Float, room: Float, lowI: Float, highI: Float, lowJ: Float, highJ: Float): Float {
        val apart = if (d > 0) lowI - highJ else if (d < 0) lowJ - highI else max(lowI - highJ, lowJ - highI)
        return if (apart >= room) 0f else (room - apart) / abs(d) // never, if they are level
    }

    for (i in 0 until n) {
        var best = Float.POSITIVE_INFINITY
        for (side in Side.entries) {
            var toll = toll(i, side)
            if (toll * least >= best || toll.isInfinite()) continue
            val lowX = low(i, side.x, widths[i] / 2)
            val highX = high(i, side.x, widths[i] / 2)
            val lowY = low(i, side.y, height / 2)
            val highY = high(i, side.y, height / 2)
            var scale = 0f
            for (j in 0 until n) if (j != i && dots[j] > 0) {
                val across = clear(x[i] - x[j], widths[i] / 2 + dots[j], lowX, highX, 0f, 0f)
                if (across <= if (i < over) least else scale) continue
                val both = min(across, clear(y[i] - y[j], height / 2 + dots[j], lowY, highY, 0f, 0f))
                if (i >= over) scale = max(scale, both) else if (both > least) toll += .25f
            }
            for (j in 0 until i) {
                val other = sides[j]
                val room = (widths[i] + widths[j]) / 2
                val across = clear(x[i] - x[j], room, lowX, highX, low(j, other.x, widths[j] / 2), high(j, other.x, widths[j] / 2))
                if (across <= scale || across <= from[j]) continue
                val down = clear(y[i] - y[j], height, lowY, highY, low(j, other.y, height / 2), high(j, other.y, height / 2))
                val both = min(across, down)
                if (both > from[j]) scale = max(scale, both)
                if (max(scale, least) * toll >= best) break
            }
            val cost = max(scale, least) * toll
            if (cost < best) {
                best = cost
                from[i] = scale
                sides[i] = side
            }
        }
    }
    return Names(sides, from)
}

/** A name in as few lines as fit into [room], as even as they get. */
fun wrap(name: String, room: Float, width: (String) -> Float): List<String> {
    val words = name.split(' ')
    fun even(from: Int, lines: Int): List<String> =
        if (lines == 1) listOf(words.drop(from).joinToString(" "))
        else (from + 1..words.size - lines + 1).map { listOf(words.subList(from, it).joinToString(" ")) + even(it, lines - 1) }.minBy { it.maxOf(width) }
    return (1..words.size).firstNotNullOfOrNull { lines -> even(0, lines).takeIf { it.maxOf(width) <= room } } ?: words
}

/** Places for tricks in rows on one side of a picked one: pixels from its dot to theirs, and how far the rows reach. */
class Rows(val x: FloatArray, val y: FloatArray, val reach: Float)

/**
 * Two columns over the picked trick, or under it, like the branches of a tree, with every name on the outside of its dot
 * in a row of its own. No line crosses another or passes a name. The shortest names go lowest, where the branches reach
 * furthest out.
 */
fun rows(widths: FloatArray, heights: FloatArray, spread: Float, first: Float, up: Boolean): Rows {
    val n = widths.size
    val x = FloatArray(n)
    val y = FloatArray(n)
    val levels = (n + 1) / 2
    val reach = floatArrayOf(first, first)
    for ((place, i) in widths.indices.sortedBy { widths[it] + heights[it] * 1000 }.withIndex()) {
        val column = place % 2
        val out = sqrt(1 - (place / 2 + .5f) / levels * (place / 2 + .5f) / levels)
        x[i] = spread * max(.22f, out) * if (column == 0) 1 else -1
        y[i] = (reach[column] + heights[i] / 2) * if (up) -1 else 1
        reach[column] += heights[i]
    }
    return Rows(x, y, if (n == 0) 0f else reach.max())
}

/** The place whose dot is nearest to a tap, of those within [reach] pixels of its edge, or -1. */
fun nearest(x: FloatArray, y: FloatArray, radius: FloatArray, atX: Float, atY: Float, reach: Float): Int {
    var best = -1
    var least = reach
    for (i in x.indices) {
        val away = hypot(x[i] - atX, y[i] - atY) - radius[i]
        if (away <= least) {
            best = i
            least = away
        }
    }
    return best
}
