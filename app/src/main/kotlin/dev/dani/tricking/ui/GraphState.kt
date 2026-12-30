package dev.dani.tricking.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.dani.tricking.Catalogue
import dev.dani.tricking.Trick
import dev.dani.tricking.TrickCollection
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** From one trick to one that needs it, both by their place in [GraphData.tricks]. */
class Link(val from: Int, val to: Int)

/** The tricks and their links as plain arrays, worked out once. The tricks that most others build on come first. */
class GraphData(private val catalogue: Catalogue, val wide: Boolean = false) {
    /**
     * The same graph on its side, for a screen that is. Turn the phone to the left and every dot stays where it was on
     * the glass; only the names stand up again.
     */
    val turned by lazy { GraphData(catalogue, wide = true) }

    private fun place(x: Float, y: Float) = if (wide) y to -x else x to y
    val regions = catalogue.regions.map { r -> place(r.x, r.y).let { (x, y) -> r.copy(x = x, y = y) } }
    val tricks = catalogue.tricks.sortedByDescending { catalogue.followUps(it).size }
    val index = tricks.withIndex().associate { (i, trick) -> trick.id to i }
    val x = FloatArray(tricks.size) { place(tricks[it].x, tricks[it].y).first }
    val y = FloatArray(tricks.size) { place(tricks[it].x, tricks[it].y).second }
    val links = tricks.flatMapIndexed { to, trick -> trick.needs.mapNotNull { index[it.id] }.distinct().map { Link(it, to) } }

    /** The links to what each trick needs, and to what needs it. */
    val needs = links.groupBy { it.to }.let { all -> List(tricks.size) { all[it].orEmpty() } }
    val next = links.groupBy { it.from }.let { all -> List(tricks.size) { all[it].orEmpty() } }
    val left = x.min()
    val right = x.max()
    val top = y.min()
    val bottom = y.max()

    private var art: GraphArt? = null

    /** What the graph is drawn with. Finding room for all the names takes a moment, so the last one is kept. */
    @Synchronized internal fun art(density: Density, colors: ColorScheme) =
        art?.takeIf { it.density == density && it.colors == colors } ?: GraphArt(this, density, colors).also { art = it }
}

/** How close the graph can be seen, in dp for each of its units, and how much of that it goes to on its own. */
internal const val CLOSEST = 1.7f
internal const val GOING = .6f

/** Gets the graph ready while something else is on the screen, so that it opens at once. */
@Composable
fun PrepareGraph(graph: () -> GraphData) {
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val wide = isWide()
    LaunchedEffect(density, colors, wide) {
        delay(400) // the list comes first
        withContext(Dispatchers.Default) { graph().let { if (wide) it.turned else it }.art(density, colors) }
    }
}

@Composable
private fun isWide() = LocalConfiguration.current.run { screenWidthDp > screenHeightDp }

/** What stands out on the graph. The rest steps back, the more the further it is. */
class Lit(
    /** The picked trick, or every trick on the way between two. */
    val way: List<Int>,
    /** The links to what the picked trick needs. */
    val needs: List<Link>,
    /** The links to what needs it, or those the way takes. */
    val next: List<Link>,
    /** How many links away each trick is, or [FAR]. */
    val steps: IntArray,
    /** Whether another trick is being asked for: then nothing steps back. */
    val anywhere: Boolean = false,
) {
    companion object { const val FAR = 99 }
}

/** What is highlighted: by trick, the colours of the collections it is in, or that it is one step ahead of. */
class Marks(val inside: Map<Int, List<Int>>, val ahead: Map<Int, List<Int>>, /** Between the tricks of a collection, and on to those ahead. */ val links: List<Pair<Link, Int>>)

/** Where the graph is, and what is picked on it. */
@Stable
class GraphState(
    private val catalogue: Catalogue, private val upright: GraphData, chosen: String? = null, to: String? = null, measuring: Boolean = false,
    kept: Camera? = null, wide: Boolean = false, marked: List<String> = emptyList(), ahead: Boolean = false,
) {
    var data by mutableStateOf(if (wide) upright.turned else upright)
        private set

    /** Null while the whole graph is in sight: it stays so when the search field or the card change. */
    private var moved by mutableStateOf(kept)
    private var width by mutableFloatStateOf(0f)
    private var height by mutableFloatStateOf(0f)

    /** Null until the size of the screen is known. */
    val camera get() = if (width == 0f) null else moved?.copy(width = width, height = height) ?: all(Camera(0f, 0f, 1f, width, height))
    var chosen by mutableStateOf(chosen)
        private set

    /** Looking for the way from [chosen] to another trick, [to]. */
    var measuring by mutableStateOf(measuring)
        private set
    var to by mutableStateOf(to)
        private set

    /** Goes up with every pick, so that the graph moves there once, and not again when the page comes back. */
    var picks by mutableIntStateOf(if (chosen != null) 1 else 0)
        private set

    // Pixels that the search field and the card cover, and that the rows around the picked trick take over and under it.
    var coveredTop by mutableFloatStateOf(0f)
    var coveredBottom by mutableFloatStateOf(0f)
    var coveredRight by mutableFloatStateOf(0f)
    var rowsUp by mutableFloatStateOf(0f)
    var rowsDown by mutableFloatStateOf(0f)

    /** How wide the part of the screen beside the card is. */
    val free get() = width - coveredRight
    private var closest = 1f
    private var edge = 0f
    private var opening = chosen != null
    private val moves = MutatorMutex()

    /** The highlighted collections, by id, and whether the tricks one step ahead of them are too. */
    var marked by mutableStateOf(marked)
        private set
    var ahead by mutableStateOf(ahead)

    fun mark(id: String) { marked = if (id in marked) marked - id else marked + id }

    fun marks(collections: List<TrickCollection>): Marks? {
        val inside = mutableMapOf<Int, List<Int>>()
        val next = mutableMapOf<Int, List<Int>>()
        val links = mutableListOf<Pair<Link, Int>>()
        for (collection in collections) if (collection.id in marked) {
            val tricks = collection.tricks.mapNotNull(data.index::get).toSet()
            for (i in tricks) {
                inside[i] = inside[i].orEmpty() + collection.color
                for (link in data.next[i]) if (link.to in tricks || ahead) {
                    links += link to collection.color
                    if (link.to !in tricks && collection.color !in next[link.to].orEmpty()) next[link.to] = next[link.to].orEmpty() + collection.color
                }
            }
        }
        return if (inside.isEmpty()) null else Marks(inside, next - inside.keys, links)
    }

    val picked: Trick? get() = catalogue.byId[chosen]
    val way: List<String>? get() = chosen?.let { from -> to?.let { catalogue.links.way(from, it) } }

    val lit by derivedStateOf { light() }

    private fun light(): Lit? {
        val from = data.index[chosen] ?: return null
        if (measuring && to == null) return Lit(listOf(from), emptyList(), emptyList(), IntArray(data.tricks.size), anywhere = true)
        val way = if (measuring) way?.map(data.index::getValue) ?: listOf(from, data.index.getValue(to!!)) else listOf(from)
        val away = catalogue.links.steps(way.map { data.tricks[it].id })
        val steps = IntArray(data.tricks.size) { away[data.tricks[it].id] ?: Lit.FAR }
        if (!measuring) return Lit(way, data.needs[from], data.next[from], steps)
        return Lit(way, emptyList(), way.zipWithNext().flatMap { (a, b) -> (data.next[a] + data.needs[a]).filter { it.from == b || it.to == b } }, steps)
    }

    /** A tap on the graph, or a trick found by name. Null is a tap beside everything. */
    fun pick(id: String?) {
        if (measuring) {
            if (id == null && to != null) return undo()
            if (id == null || id == chosen) return // a tap that missed
            to = id
        } else if (id != chosen) {
            stay()
            chosen = id
        }
        if (id != null) picks++
    }

    fun measure() {
        stay()
        measuring = true
        picks++
    }

    /** The graph moves only once it is told to, and not already because the card takes more room, or leaves it. */
    private fun stay() { moved = camera }

    /** One thing less: the way, then the trick. */
    fun undo() {
        if (measuring) {
            measuring = false
            to = null
            picks++
        } else {
            stay()
            chosen = null
        }
    }

    fun size(width: Float, height: Float, closest: Float, edge: Float) {
        this.closest = closest
        this.edge = edge
        this.width = width
        this.height = height
    }

    /** Lays the graph on its side with the phone, or stands it up again. */
    fun turn(wide: Boolean) {
        if (wide == data.wide) return
        // The same place stays in the middle, unless the whole graph or a pick is shown anew.
        // Before the size is known, as after a turn on another page, nobody can say how close it is.
        moved = if (chosen == null && (width == 0f || closer)) moved?.run { if (wide) copy(x = y, y = -x) else copy(x = -y, y = x) } else null
        data = if (wide) upright.turned else upright
        if (chosen != null) picks++
    }

    /** The scale at which the graph as good as fills the screen. */
    fun whole(on: Camera) = on.fit(data.left, data.top, data.right, data.bottom, edge, closest).scale

    /** Whether it is closer than the whole graph, or has much of it off the screen. */
    val closer: Boolean get() {
        val on = camera.takeIf { moved != null } ?: return false
        val all = all(on)
        return on.scale > all.scale * 1.1f || hypot(on.x - all.x, on.y - all.y) * on.scale > min(on.width, on.height) / 4
    }

    private fun all(on: Camera) = fitted(on, data.left, data.top, data.right, data.bottom, edge)

    /** A part of the graph, where the search field and the card leave it free. */
    private fun fitted(on: Camera, left: Float, top: Float, right: Float, bottom: Float, edge: Float): Camera {
        val free = on.copy(width = on.width - coveredRight, height = on.height - coveredTop - coveredBottom).fit(left, top, right, bottom, edge, closest * GOING)
        return on.copy(x = free.x + coveredRight / 2 / free.scale, y = free.y + (coveredBottom - coveredTop) / 2 / free.scale, scale = free.scale)
    }

    /** Where to look at what is picked from. */
    private fun around(on: Camera, lit: Lit): Camera {
        if (measuring && to == null) return all(on)
        if (measuring) {
            val x = lit.way.map { data.x[it] }
            val y = lit.way.map { data.y[it] }
            return fitted(on, x.min(), y.min(), x.max(), y.max(), edge * 2)
        }
        val scale = on.scale.coerceIn(whole(on) * GATHERED, max(whole(on) * GATHERED, closest * GOING))
        val free = on.height - coveredTop - coveredBottom - rowsUp - rowsDown
        val y = if (free > 0) coveredTop + free / 2 + rowsUp else on.height - coveredBottom - rowsDown
        val i = lit.way[0]
        return on.copy(x = data.x[i] + coveredRight / 2 / scale, y = data.y[i] - (y - on.height / 2) / scale, scale = scale)
    }

    /** How far the linked tricks have come to the picked one: not at all with the whole graph in sight, all the way closer by. */
    fun gathering(on: Camera): Float {
        val t = ((on.scale / whole(on) - 1.25f) / (GATHERED - .1f - 1.25f)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** With its middle kept on the graph, or as far beside it as the card needs. If it was further out [before], it is not pulled back. */
    private fun Camera.held(before: Camera) = within(
        min(data.left, before.x), min(data.top, before.y), max(data.right + coveredRight / 2 / scale, before.x), max(data.bottom, before.y),
    )
    private fun Camera.zoomed(by: Float, x: Float, y: Float) = zoom(by, x, y, min(scale, all(this).scale * .85f), closest) // further out than that only if it was

    fun drag(dx: Float, dy: Float, by: Float, x: Float, y: Float) {
        moved = camera?.let { it.move(dx, dy).zoomed(by, x, y).held(it) }
    }

    /** Whether it still runs on, for the eye, after the finger has left it. */
    var running = false
        private set

    suspend fun fling(vx: Float, vy: Float) = moves.mutate {
        val speed = hypot(vx, vy)
        var last = 0f
        try {
            if (speed > 0) AnimationState(0f, speed).animateDecay(exponentialDecay(2.2f)) {
                val gone = value
                moved = camera?.let { it.move((gone - last) * vx / speed, (gone - last) * vy / speed).held(it) }
                last = gone
                running = velocity > 2 * edge
            }
        } finally {
            running = false
        }
    }

    suspend fun zoomTo(by: Float, x: Float, y: Float) = moves.mutate {
        var last = 1f
        animate(0f, 1f, animationSpec = tween(160)) { t, _ ->
            val now = by.pow(t)
            moved = camera?.let { it.zoomed(now / last, x, y).held(it) }
            last = now
        }
    }

    suspend fun stop() = moves.mutate { }

    /** The whole graph, with nothing picked. */
    suspend fun start() {
        measuring = false
        to = null
        chosen = null
        showAll()
    }

    suspend fun showAll() = moves.mutate {
        glide(300, ::all)
        moved = null
    }

    /** Moves to these tricks, all of them in sight. */
    suspend fun show(tricks: Collection<Int>, wait: Long = 150) = moves.mutate {
        if (tricks.isEmpty()) return@mutate
        snapshotFlow { camera }.first { it != null }
        delay(wait) // the whole graph first
        glide(450) { on -> fitted(on, tricks.minOf { data.x[it] }, tricks.minOf { data.y[it] }, tricks.maxOf { data.x[it] }, tricks.maxOf { data.y[it] }, edge * 2) }
    }

    /** Moves only if some of these tricks are out of sight. */
    suspend fun reveal(tricks: Collection<Int>) {
        val hidden = camera?.run { tricks.any { screenX(data.x[it]) !in 0f..width - coveredRight || screenY(data.y[it]) !in coveredTop..height - coveredBottom } }
        if (hidden == true) show(tricks, 0)
    }

    /** Moves to what is picked now. A page that opens on a trick shows for a moment where it is on the whole graph. */
    suspend fun showPicked() = moves.mutate {
        val first = opening
        opening = false
        snapshotFlow { camera }.first { it != null }
        if (first) delay(250)
        glide(if (first) 550 else 300) { on -> lit?.let { around(on, it) } }
    }

    /** Stays with what is picked while the keyboard and the card still move, if they take longer than the graph did. */
    suspend fun settle() = moves.mutate {
        withTimeoutOrNull(600) { snapshotFlow { listOf(width, height, coveredTop, coveredBottom, coveredRight, rowsUp, rowsDown) }.drop(1).collect { camera?.let { on -> lit?.let { moved = around(on, it) } } } }
    }

    /** The goal is worked out anew on the way, because the keyboard and the card may still be moving. Once it is null, the graph stays where it is. */
    private suspend fun glide(time: Int, goal: (Camera) -> Camera?) {
        val from = camera ?: return
        animate(0f, 1f, animationSpec = tween(time, easing = FastOutSlowInEasing)) { t, _ ->
            val now = camera ?: return@animate
            val to = goal(now.copy(scale = from.scale)) ?: return@animate
            val zoom = ln(to.scale / from.scale)
            val scale = from.scale * exp(zoom * t)
            // While it zooms, the place moves in step with the scale, so that the goal comes in on a straight line.
            val share = if (abs(zoom) < .01f) t else (1 / scale - 1 / from.scale) / (1 / to.scale - 1 / from.scale)
            moved = now.copy(x = from.x + (to.x - from.x) * share, y = from.y + (to.y - from.y) * share, scale = scale)
        }
    }

    companion object {
        /** From this many times the whole graph on, the linked tricks stand around the picked one. */
        private const val GATHERED = 2.1f

        fun saver(catalogue: Catalogue, graph: GraphData) = listSaver<GraphState, Any?>(
            save = { s -> listOf(s.chosen, s.to, s.measuring, s.data.wide, s.ahead, ArrayList(s.marked)) + s.moved?.run { listOf(x, y, scale) }.orEmpty() },
            restore = { v ->
                val camera = v.drop(6).map { it as Float }.takeIf { it.size == 3 }?.let { (x, y, scale) -> Camera(x, y, scale, 0f, 0f) }
                // Left open while the app was updated, it may name a trick that is gone.
                val chosen = (v[0] as String?)?.takeIf { it in graph.index }
                val to = (v[1] as String?)?.takeIf { it in graph.index && chosen != null }
                GraphState(catalogue, graph, chosen, to, v[2] as Boolean && chosen != null, camera, v[3] as Boolean, (v[5] as List<*>).map { it as String }, v[4] as Boolean).apply {
                    picks = 0
                    opening = false
                }
            },
        )
    }
}

@Composable
fun rememberGraph(catalogue: Catalogue, graph: GraphData, id: String? = null, marked: List<String> = emptyList()): GraphState {
    val wide = isWide()
    return rememberSaveable(saver = GraphState.saver(catalogue, graph)) { GraphState(catalogue, graph, id, wide = wide, marked = marked) }.also { it.turn(wide) }
}
