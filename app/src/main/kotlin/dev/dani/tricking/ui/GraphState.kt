package dev.dani.tricking.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.dani.tricking.Catalogue
import dev.dani.tricking.Trick
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

/** The tricks and their links as plain arrays, worked out once. The tricks that most others build on come first. */
class GraphData(catalogue: Catalogue) {
    val regions = catalogue.regions
    val tricks = catalogue.tricks.sortedByDescending { catalogue.followUps(it).size }
    val index = tricks.withIndex().associate { (i, trick) -> trick.id to i }
    val x = FloatArray(tricks.size) { tricks[it].x }
    val y = FloatArray(tricks.size) { tricks[it].y }
    val followUps = IntArray(tricks.size) { catalogue.followUps(tricks[it]).size }

    /** Each link as the trick it starts at, the one it leads to, and whether both are in one group. */
    val links = tricks.flatMapIndexed { to, trick ->
        trick.needs.mapNotNull { index[it.id] }.distinct().map { Link(it, to, tricks[it].group == trick.group) }
    }
    val left = x.min()
    val right = x.max()
    val top = y.min()
    val bottom = y.max()
}

class Link(val from: Int, val to: Int, val sameGroup: Boolean)

/** What stands out on the graph. Everything else steps back. */
class Lit(
    /** The chosen trick, or every trick on the way between two. */
    val chosen: List<Int>,
    /** The tricks linked to it. */
    val near: List<Int>,
    val links: List<Link>,
    /** What leads up to it from further back. */
    val before: List<Link>,
) {
    val tricks = chosen + near
}

/** Where the graph is, and what is picked on it. */
@Stable
class GraphState(private val catalogue: Catalogue, val data: GraphData, chosen: String?, to: String?, private var kept: Camera?) {
    /** Null until the size of the screen is known. */
    var camera by mutableStateOf<Camera?>(null)
        private set
    var chosen by mutableStateOf(chosen)
        private set

    /** The other end, when the graph shows the way between two tricks. */
    var to by mutableStateOf(to)
        private set

    /** Waiting for the other end. */
    var asking by mutableStateOf(false)
        private set

    /** Pixels at the bottom that the card covers. */
    var covered by mutableFloatStateOf(0f)

    val way get() = chosen?.let { from -> to?.let { catalogue.links.way(from, it) } }
    private var closest = 1f
    private var edge = 0f
    private val moves = MutatorMutex()

    /** Links are followed from the start: what a trick needs, all the way back, and what needs it. */
    fun lit(): Lit? {
        val from = data.index[chosen ?: return null] ?: return null
        if (to != null) {
            val steps = way.orEmpty().map(data.index::getValue).ifEmpty { listOf(from, data.index.getValue(to!!)) }
            val pairs = steps.zipWithNext().flatMap { (a, b) -> listOf(a to b, b to a) }.toSet()
            return Lit(steps, emptyList(), data.links.filter { (it.from to it.to) in pairs }, emptyList())
        }
        val links = data.links.filter { it.from == from || it.to == from }
        val before = catalogue.links.before(chosen!!).keys.map(data.index::getValue).toSet()
        return Lit(listOf(from), links.map { if (it.from == from) it.to else it.from }, links, data.links.filter { it.to in before })
    }

    fun size(width: Float, height: Float, closest: Float, edge: Float) {
        this.closest = closest
        this.edge = edge
        val now = camera ?: kept
        camera = when {
            now != null -> now.copy(width = width, height = height)
            else -> all(Camera(0f, 0f, 1f, width, height)).let { whole -> lit()?.let { around(whole, it) } ?: whole }
        }
    }

    private fun all(on: Camera) = on.fit(data.left, data.top, data.right, data.bottom, edge, closest)

    /** The picked tricks and what they are linked to, in the part of the screen that the card leaves free. */
    private fun around(on: Camera, lit: Lit): Camera {
        val x = lit.tricks.map { data.x[it] }
        val y = lit.tricks.map { data.y[it] }
        val free = on.copy(height = on.height - covered)
        val near = free.fit(x.min(), y.min(), x.max(), y.max(), edge * 1.6f, closest * .6f)
        return near.copy(y = near.y + covered / 2 / near.scale, height = on.height)
    }

    private fun Camera.held() = within(data.left, data.top, data.right, data.bottom)
    private fun Camera.zoomed(by: Float, x: Float, y: Float) = zoom(by, x, y, all(this).scale * .85f, closest)

    fun drag(dx: Float, dy: Float, by: Float, x: Float, y: Float) {
        camera = camera?.move(dx, dy)?.zoomed(by, x, y)?.held()
    }

    suspend fun fling(vx: Float, vy: Float) = moves.mutate {
        val speed = hypot(vx, vy)
        var last = 0f
        if (speed > 0) animateDecay(0f, speed, exponentialDecay(2.2f)) { gone, _ ->
            camera = camera?.move((gone - last) * vx / speed, (gone - last) * vy / speed)?.held()
            last = gone
        }
    }

    suspend fun zoomTo(by: Float, x: Float, y: Float) = moves.mutate {
        var last = 1f
        animate(0f, 1f, animationSpec = tween(220)) { t, _ ->
            val now = by.pow(t)
            camera = camera?.zoomed(now / last, x, y)?.held()
            last = now
        }
    }

    suspend fun stop() = moves.mutate { }

    suspend fun showAll() = glide { all(it) }

    /** Moves to what is picked now. After a tap ([stay]) it only moves if some of it is out of sight or too small. */
    suspend fun showPicked(stay: Boolean = false) = glide { on ->
        val lit = lit() ?: return@glide on
        val goal = around(on, lit)
        val seen = lit.tricks.all { on.screenX(data.x[it]) in edge / 2..on.width - edge / 2 && on.screenY(data.y[it]) in edge / 2..on.height - covered - edge / 2 }
        if (stay && seen && on.scale > goal.scale * .6f) on else goal
    }

    private suspend fun glide(goal: (Camera) -> Camera) = moves.mutate {
        withFrameNanos { } // the card has its height by now
        val from = camera ?: return@mutate
        val to = goal(from)
        if (to == from) return@mutate
        val zoom = ln(to.scale / from.scale)
        animate(0f, 1f, animationSpec = tween(420, easing = FastOutSlowInEasing)) { t, _ ->
            val scale = from.scale * exp(zoom * t)
            // While it zooms, the place moves in step with the scale, so the goal comes in on a straight line.
            val share = if (abs(zoom) < .01f) t else (1 / scale - 1 / from.scale) / (1 / to.scale - 1 / from.scale)
            camera = from.copy(x = from.x + (to.x - from.x) * share, y = from.y + (to.y - from.y) * share, scale = scale)
        }
    }

    /** A tap or a search result: the trick to look at, or the other end if one is being asked for. */
    fun pick(id: String?) {
        if (asking && id != null && id != chosen) to = id
        else if (!asking) {
            chosen = id
            to = null
        }
        if (id != null) asking = false
    }

    fun ask() {
        to = null
        asking = true
    }

    /** One thing less: the question, the other end, then the trick itself. */
    fun undo() {
        if (asking) asking = false else if (to != null) to = null else chosen = null
    }

    val picked: Trick? get() = catalogue.byId[chosen]

    companion object {
        fun saver(catalogue: Catalogue, data: GraphData) = listSaver<GraphState, Any?>(
            save = { s -> listOf(s.chosen, s.to) + s.camera?.run { listOf(x, y, scale, width, height) }.orEmpty() },
            restore = { v ->
                val camera = v.drop(2).map { it as Float }.takeIf { it.size == 5 }?.let { (x, y, scale, width, height) -> Camera(x, y, scale, width, height) }
                GraphState(catalogue, data, v[0] as String?, v[1] as String?, camera)
            },
        )
    }
}
