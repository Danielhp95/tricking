package dev.dani.tricking.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The part of the map on a screen of [width] by [height] pixels: the place in its middle, and how many pixels a unit of the map takes. */
data class Camera(val x: Float, val y: Float, val scale: Float, val width: Float, val height: Float) {
    fun screenX(at: Float) = width / 2 + (at - x) * scale
    fun screenY(at: Float) = height / 2 + (at - y) * scale
    fun mapX(at: Float) = x + (at - width / 2) / scale
    fun mapY(at: Float) = y + (at - height / 2) / scale

    fun move(dx: Float, dy: Float) = copy(x = x - dx / scale, y = y - dy / scale)

    /** Closer or further, with the place at [atX], [atY] on the screen staying there. */
    fun zoom(by: Float, atX: Float, atY: Float, least: Float, most: Float): Camera {
        val next = copy(scale = (scale * by).coerceIn(least, most))
        return next.copy(x = mapX(atX) - (atX - width / 2) / next.scale, y = mapY(atY) - (atY - height / 2) / next.scale)
    }

    /** The same, with its middle kept on the map. */
    fun within(left: Float, top: Float, right: Float, bottom: Float) = copy(x = x.coerceIn(left, right), y = y.coerceIn(top, bottom))

    /** All of a part of the map, with [edge] pixels around it. */
    fun fit(left: Float, top: Float, right: Float, bottom: Float, edge: Float, most: Float) = copy(
        x = (left + right) / 2, y = (top + bottom) / 2,
        scale = min((width - 2 * edge) / (right - left), (height - 2 * edge) / (bottom - top)).let { if (it.isFinite()) min(it, most) else most },
    )
}

/**
 * From which scale on each name has room. Names keep their size while the map grows, and the first ones come first: a
 * name waits until it can no longer touch one before it, so none comes and goes as the map moves.
 * [down] is how many pixels below its place the middle of a name stands, at most.
 */
fun roomFor(x: FloatArray, y: FloatArray, widths: FloatArray, down: FloatArray, height: Float): FloatArray {
    val from = FloatArray(x.size)
    for (i in x.indices) for (j in 0 until i) {
        // They stand clear of each other once they are far enough apart either across or down.
        val dy = y[i] - y[j]
        val closer = max(0f, (down[j] - down[i]) * if (dy < 0) -1 else 1)
        val clear = min((widths[i] + widths[j]) / 2 / abs(x[i] - x[j]), (height + closer) / abs(dy))
        if (from[j] < clear) from[i] = max(from[i], clear)
    }
    return from
}

/** The place whose dot is nearest to a tap, of those within [reach] pixels of its edge, or -1. */
fun nearest(camera: Camera, x: FloatArray, y: FloatArray, radius: FloatArray, atX: Float, atY: Float, reach: Float): Int {
    var best = -1
    var least = reach
    for (i in x.indices) {
        val away = hypot(camera.screenX(x[i]) - atX, camera.screenY(y[i]) - atY) - radius[i]
        if (away <= least) {
            best = i
            least = away
        }
    }
    return best
}
