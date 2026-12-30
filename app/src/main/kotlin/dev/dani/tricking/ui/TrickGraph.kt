package dev.dani.tricking.ui

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Trick
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Every trick as a dot, with a line from each one to those it leads to, thick where it starts and thin where it ends.
 * What a picked trick needs gathers under it, and what needs it over it.
 */
@Composable
fun TrickGraph(state: GraphState, modifier: Modifier = Modifier, marks: Marks? = null, open: (Trick) -> Unit = {}, tap: (String?) -> Unit) {
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val data = state.data
    val art = remember(density, colors, data) { data.art(density, colors) }
    val lit = state.lit
    val marked = remember(art, marks) { marks?.let(art::mark) }
    val shown = remember(art, lit, state.free) { lit?.let { art.show(it, state.free) } }
    SideEffect {
        state.rowsUp = shown?.up ?: 0f
        state.rowsDown = shown?.down ?: 0f
    }
    val aside by animateFloatAsState(if (lit == null) 0f else 1f, tween(150))
    val quiet by animateFloatAsState(if (marks == null || lit != null) 0f else 1f, tween(150))
    val coming = remember(lit) { Animatable(if (state.picks == 0) 1f else 0f) }
    val run = remember(lit) { Animatable(0f) } // where the dots are that run along the lit lines
    LaunchedEffect(lit) { coming.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
    LaunchedEffect(lit) {
        if (lit != null) repeat(2) {
            run.snapTo(0f)
            run.animateTo(1f, tween(1500, easing = LinearEasing))
        }
        run.snapTo(0f)
    }
    /** Whether the tap picked a trick. */
    val tapped by rememberUpdatedState { at: Offset ->
        val camera = state.camera
        val near = camera?.let { coming.value * state.gathering(it) } ?: 0f
        val hit = data.tricks.getOrNull(camera?.let { art.find(it, shown, near, at.x, at.y, marked) } ?: -1)
        if (camera != null && shown != null && hit != null && hit == state.picked && !state.measuring && art.onName(camera, shown, near, at.x, at.y)) open(hit).let { false }
        else hit?.id.let { tap(it); it != null }
    }
    val scope = rememberCoroutineScope()
    Box(modifier.clipToBounds()) {
        Canvas(
            Modifier.fillMaxSize().onSizeChanged {
                with(density) { state.size(it.width.toFloat(), it.height.toFloat(), closest = CLOSEST.dp.toPx(), edge = 30.dp.toPx()) }
            }
                .pointerInput(state) { gestures(state, scope) { tapped(it) } }
                .semantics {
                    contentDescription = "Graph of ${data.tricks.size} tricks"
                    stateDescription = state.picked?.name ?: "Nothing picked"
                    state.picked?.let { customActions = listOf(CustomAccessibilityAction("Open ${it.name}") { open(it); true }) }
                },
        ) {
            val camera = state.camera ?: return@Canvas
            drawIntoCanvas { art.draw(it.nativeCanvas, camera, shown, aside, coming.value * state.gathering(camera), marked, quiet) }
        }
        if (shown != null) Canvas(Modifier.matchParentSize().graphicsLayer()) { // in a layer of its own: only these dots are drawn anew while they run
            val camera = state.camera ?: return@Canvas
            if (run.value in .001f..0.999f) drawIntoCanvas { art.run(it.nativeCanvas, camera, shown, aside, coming.value * state.gathering(camera), run.value) }
        }
    }
}

/** One finger moves the graph and two zoom. A second tap zooms in, and dragging on that second tap zooms with one finger. */
private suspend fun PointerInputScope.gestures(state: GraphState, scope: CoroutineScope, tap: (Offset) -> Boolean) {
    var tappedAt = Offset.Zero
    var tappedOn = 0L
    var picked = false
    awaitEachGesture {
        val down = awaitFirstDown()
        val stops = state.running
        scope.launch { state.stop() }
        val again = down.uptimeMillis - tappedOn < viewConfiguration.doubleTapTimeoutMillis && (down.position - tappedAt).getDistance() < 48.dp.toPx()
        val speed = VelocityTracker().apply { addPointerInputChange(down) }
        var way = Offset.Zero
        var moved = false
        var fingers = 1
        while (true) {
            val event = awaitPointerEvent()
            speed.addPointerInputChange(event.changes.first()) // the last one too: a finger that rested before it left has no speed
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            fingers = max(fingers, pressed.size)
            val pan = event.calculatePan()
            way += pan
            moved = moved || fingers > 1 || way.getDistance() > viewConfiguration.touchSlop
            if (moved) {
                val middle = event.calculateCentroid(useCurrent = false)
                if (again && fingers == 1) state.drag(0f, 0f, exp(pan.y / 160.dp.toPx()), down.position.x, down.position.y)
                else if (middle != Offset.Unspecified) state.drag(pan.x, pan.y, event.calculateZoom(), middle.x, middle.y)
                event.changes.forEach { it.consume() }
            }
        }
        val up = currentEvent.changes.first()
        var one = false
        when {
            up.isConsumed -> {} // Android has taken the touch over, as for a swipe back
            moved -> if (fingers == 1 && !again) speed.calculateVelocity().let { scope.launch { state.fling(it.x, it.y) } }
            again && picked -> scope.launch { state.showPicked() } // it is on its way there
            again -> scope.launch { state.zoomTo(2.2f, up.position.x, up.position.y) }
            !stops -> {
                picked = tap(up.position)
                tappedAt = up.position
                one = true
            }
        }
        tappedOn = if (one) up.uptimeMillis else 0
    }
}

/** What is lit, ready to draw: the linked tricks in rows around the picked one, or the names along a way. */
internal class Shown(
    val lit: Lit,
    /** The tricks that gather, what the picked one needs first, and the pixels from its dot to where theirs go. */
    val tricks: IntArray,
    val x: FloatArray,
    val y: FloatArray,
    val labels: List<List<String>>,
    val widths: FloatArray,
    val heights: FloatArray,
    val name: List<String>,
    val up: Float,
    val down: Float,
    /** Where the names along a way have room. */
    val names: Names?,
    /** All other lines, by how much they step back. */
    val strokes: List<Strokes>,
)

/** What is highlighted, ready to draw: the tricks by weight, those of the collections first, and where their names have room. */
internal class Marked(val marks: Marks, val tricks: IntArray, val names: Names)

/** Strokes in [PIECES] pieces, an array for each, so that a few calls draw them all and each line gets thinner on its way. */
internal class Strokes(val pieces: List<FloatArray>, val leaves: Boolean, val steps: Int)

private const val PIECES = 6

/** What the graph is drawn with, worked out once for a theme and a text size. */
internal class GraphArt(private val data: GraphData, val density: Density, val colors: ColorScheme) {
    private val dp = density.density
    private val n = data.tricks.size
    private val sp = dp * min(density.fontScale, 1.3f) // with larger ones hardly a name would have room
    private val pens = listOf(12f to 400, 13f to 400, 14f to 500, 15f to 600).map { (size, weight) -> text(size, weight) }
    private val regionPen = text(12.5f, 600).apply { letterSpacing = .1f }
    private val rowPen = text(14f, 500)
    private val pickedPen = text(16f, 600)
    private val halo = pen { style = Paint.Style.STROKE; strokeWidth = 3.5f * dp; strokeJoin = Paint.Join.ROUND }
    private val line = pen { style = Paint.Style.STROKE }
    private val fill = pen { }
    private val clearing = pen {
        val solid = colors.background
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(solid.copy(alpha = .94f).toArgb(), solid.copy(alpha = .88f).toArgb(), solid.copy(alpha = 0f).toArgb()), floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP)
    }
    private val row = 15 * sp * 1.25f

    private fun pen(set: Paint.() -> Unit) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply(set)
    private fun text(size: Float, weight: Int) = pen {
        textSize = size * sp
        textAlign = Paint.Align.CENTER
        typeface = if (weight == 400) Typeface.DEFAULT else Typeface.create(Typeface.DEFAULT, weight, false)
    }

    private val plain = List(n) { lerp(colors.onSurfaceVariant, colors.onBackground, (data.next[it].size / 8f).coerceAtMost(1f)) }
    private val inks = List(n) { lerp(colors.onSurfaceVariant, colors.onBackground, data.next[it].size / 6f) }

    private fun weight(i: Int) = data.next[i].size.let { if (it >= 11) 3 else if (it >= 7) 2 else if (it >= 3) 1 else 0 }
    private val base = FloatArray(n) { (1.7f + .95f * sqrt(data.next[it].size.toFloat())) * dp }
    private val widths = FloatArray(n) { pens[weight(it)].measureText(data.tricks[it].name) + 6 * dp }
    private val strokes = split(data.links.groupBy { data.next[it.to].isEmpty() to 0 })

    /** About the scale of the whole graph on a phone. */
    private val least = dp * if (data.wide) 220 / (data.bottom - data.top) else 350 / (data.right - data.left)

    // The names of the biggest hubs come first, then the groups', then all others.
    private val groups = data.regions.size
    private val hubs = (0 until n).count { weight(it) == 3 }
    private fun name(i: Int) = if (i < hubs) i else i + groups
    private val groupWidths = FloatArray(groups) { regionPen.measureText(data.regions[it].name.uppercase()) + 8 * dp }
    private val groupX = FloatArray(groups) {
        val half = groupWidths[it] / 2 / least - 22 * dp / least // no more over the side of the graph than there is of the screen
        data.regions[it].x.coerceIn(data.left + half, data.right - half)
    }
    private val room = FloatArray(groups + n).let { none ->
        fun all(group: (Int) -> Float, trick: (Int) -> Float) = none.copyOf().also { all ->
            for (k in 0 until groups) all[hubs + k] = group(k)
            for (i in 0 until n) all[name(i)] = trick(i)
        }
        val tricks = IntArray(groups + n) { -1 }.also { all -> for (i in 0 until n) all[name(i)] = i }
        val gap = 2.5f * dp
        placeNames(
            all({ groupX[it] }, { data.x[it] }), all({ data.regions[it].y }, { data.y[it] }), all({ groupWidths[it] }, { widths[it] }), row,
            all({ 0f }, { base[it] * LEAST + gap }), all({ 0f }, { base[it] * MOST + gap }), least,
            dots = all({ 0f }, { base[it] * LEAST }), over = groups + (0 until n).count { weight(it) >= 2 },
        ) { i, side ->
            val trick = tricks[i]
            if (trick >= 0) toll(trick, side)
            else if (side == Side.On) 1f
            else if (leaves(groupX[i - hubs], 0f, groupWidths[i - hubs], side)) Float.POSITIVE_INFINITY
            else 1.2f
        }
    }

    /** Whether a name on this side of [x] would leave the screen with the whole graph in sight. */
    private fun leaves(x: Float, away: Float, width: Float, side: Side): Boolean {
        if (data.wide) return false
        val middle = side.x * (away + width / 2) / least
        val half = (width / 2 - 24 * dp) / least
        return x + middle - half < data.left || x + middle + half > data.right
    }

    /** What a side of a dot costs a name there: its own lines keep it away. */
    private fun toll(i: Int, side: Side): Float {
        if (side == Side.On || leaves(data.x[i], base[i], widths[i], side)) return Float.POSITIVE_INFINITY
        var lines = 0
        for (link in data.needs[i]) if (side.meets(data.x[link.from] - data.x[i], data.y[link.from] - data.y[i])) lines++
        for (link in data.next[i]) if (side.meets(data.x[link.to] - data.x[i], data.y[link.to] - data.y[i])) lines++
        return 1 + .5f * min(lines, 4) + if (side.x == 0) .1f else 0f
    }

    /** Dots and lines grow more slowly than the graph. */
    private fun grow(camera: Camera) = sqrt(camera.scale * (data.right - data.left) / camera.width).coerceIn(LEAST, MOST)

    private fun split(groups: Map<Pair<Boolean, Int>, List<Link>>) = groups.map { (kind, links) ->
        Strokes(
            List(PIECES) { k ->
                FloatArray(links.size * 4) { at ->
                    val link = links[at / 4]
                    val along = if (at % 4 < 2) k / PIECES.toFloat() else min(1f, (k + 1.04f) / PIECES)
                    val places = if (at % 2 == 0) data.x else data.y
                    places[link.from] + (places[link.to] - places[link.from]) * along
                }
            },
            kind.first, kind.second,
        )
    }

    fun show(lit: Lit, width: Float): Shown {
        val tricks = IntArray(lit.needs.size + if (lit.way.size == 1) lit.next.size else 0) { if (it < lit.needs.size) lit.needs[it].from else lit.next[it - lit.needs.size].to }
        val spread = 46 * dp
        val room = width / 2 - spread - 18 * dp
        val labels = tricks.map { wrap(data.tricks[it].name, room, rowPen::measureText) }
        val wide = FloatArray(tricks.size) { labels[it].maxOf(rowPen::measureText) + 10 * dp }
        val high = FloatArray(tricks.size) { (labels[it].size * 17 + 10) * sp }
        val name = wrap(data.tricks[lit.way[0]].name, width / 2 - 28 * dp, pickedPen::measureText)
        val first = (name.size * 19 / 2f + 6) * sp
        val split = lit.needs.size
        val under = rows(wide.copyOfRange(0, split), high.copyOfRange(0, split), spread, first, up = false)
        val over = rows(wide.copyOfRange(split, wide.size), high.copyOfRange(split, high.size), spread, first, up = true)
        // The way is seen no closer than this at first, so a name that stays on the screen here does so then.
        val (west, east) = lit.way.minOf { data.x[it] } to lit.way.maxOf { data.x[it] }
        val scale = min((width - 120 * dp) / (east - west), CLOSEST * GOING * dp)
        fun cut(i: Int, side: Side): Boolean {
            val half = pens[2].measureText(data.tricks[i].name) / 2 + 3 * dp
            val at = width / 2 + (data.x[i] - (west + east) / 2) * scale + side.x * (base[i] * MOST + 4 * dp + half)
            return at < half || at > width - half
        }
        val ends = listOf(0, lit.way.size - 1) + (1 until lit.way.size - 1) // they get their places first
        val order = ends.map { lit.way[it] }
        val names = if (lit.way.size < 2) null else placeNames(
            FloatArray(order.size) { data.x[order[it]] }, FloatArray(order.size) { data.y[order[it]] },
            FloatArray(order.size) { pens[2].measureText(data.tricks[order[it]].name) + 6 * dp }, row,
            FloatArray(order.size) { base[order[it]] * LEAST + 4 * dp }, FloatArray(order.size) { base[order[it]] * MOST + 4 * dp },
            least = least, dots = FloatArray(order.size), over = 0,
        ) { k, side ->
            val i = order[k]
            val met = lit.next.count { (it.from == i || it.to == i) && (if (it.from == i) it.to else it.from).let { o -> side.meets(data.x[o] - data.x[i], data.y[o] - data.y[i]) } }
            if (side == Side.On || cut(i, side)) Float.POSITIVE_INFINITY else 1 + .6f * met + if (side.x == 0) .1f else 0f
        }.let { found -> Names(Array(order.size) { found.side[ends.indexOf(it)] }, FloatArray(order.size) { found.from[ends.indexOf(it)] }) }
        val bright = (lit.needs + lit.next).toSet()
        return Shown(
            lit, tricks, under.x + over.x, under.y + over.y, labels, wide, high, name, over.reach.coerceAtLeast(first), under.reach.coerceAtLeast(first), names,
            split(data.links.filter { it !in bright }.groupBy { data.next[it.to].isEmpty() to max(lit.steps[it.from], lit.steps[it.to]).coerceAtMost(6) }),
        )
    }

    fun mark(marks: Marks): Marked {
        val tricks = (marks.inside.keys.sorted() + marks.ahead.keys.sorted()).toIntArray()
        val away = { i: Int, by: Float -> markSize(i, by) + 4 * dp }
        return Marked(marks, tricks, placeNames(
            FloatArray(tricks.size) { data.x[tricks[it]] }, FloatArray(tricks.size) { data.y[tricks[it]] },
            FloatArray(tricks.size) { pens[2].measureText(data.tricks[tricks[it]].name) + 6 * dp }, row,
            FloatArray(tricks.size) { away(tricks[it], LEAST) }, FloatArray(tricks.size) { away(tricks[it], MOST) },
            least = least * .75f, dots = FloatArray(tricks.size) { markSize(tricks[it], LEAST) }, over = marks.inside.size,
        ) { k, side ->
            val i = tricks[k]
            if (side == Side.On || leaves(data.x[i], base[i], pens[2].measureText(data.tricks[i].name) + 6 * dp, side)) Float.POSITIVE_INFINITY else 1 + if (side.x == 0) .1f else 0f
        })
    }

    private fun markSize(i: Int, by: Float) = base[i].coerceIn(3.4f * dp, 6 * dp) * by.coerceAtMost(1.7f)

    /** How much of the background a dot or a line takes on, this many links from what is picked. */
    private fun dim(steps: Int) = when (steps) { 0 -> 0f; 1 -> .45f; 2 -> .55f; 3 -> .66f; 4 -> .75f; else -> .82f }

    private fun mix(a: Color, b: Color, t: Float) = (if (t <= 0f) a else lerp(a, b, t.coerceAtMost(1f))).toArgb()

    // Where the picked trick's rows are, from the edge of the screen.
    fun x(camera: Camera, shown: Shown, k: Int, near: Float) = camera.screenX(data.x[shown.tricks[k]]).let { it + (camera.screenX(data.x[shown.lit.way[0]]) + shown.x[k] - it) * near }
    fun y(camera: Camera, shown: Shown, k: Int, near: Float) = camera.screenY(data.y[shown.tricks[k]]).let { it + (camera.screenY(data.y[shown.lit.way[0]]) + shown.y[k] - it) * near }

    /** The trick under a finger, or -1: the one whose dot or name is nearest. A dot, which is small, may be missed by more than a name. */
    fun find(camera: Camera, shown: Shown?, near: Float, atX: Float, atY: Float, marked: Marked? = null): Int {
        val by = grow(camera)
        fun away(name: FloatArray) = maxOf(name[0] - atX, atX - name[2], name[1] - atY, atY - name[3]) // less than 0 inside
        if (shown != null && shown.tricks.isNotEmpty() && near > .9f) {
            for (k in shown.tricks.indices) {
                val x = x(camera, shown, k, near)
                val out = if (shown.x[k] < 0) -1 else 1
                if (abs(atY - y(camera, shown, k, near)) <= shown.heights[k] / 2 && (atX - x) * out in -14 * dp..shown.widths[k] + 14 * dp) return shown.tricks[k]
            }
            val dx = atX - camera.screenX(data.x[shown.lit.way[0]])
            val dy = atY - camera.screenY(data.y[shown.lit.way[0]])
            if (dy in -shown.up..shown.down && abs(dx) < camera.width * .4f) return shown.lit.way[0]
        }
        val across = FloatArray(n) { camera.screenX(data.x[it]) }
        val down = FloatArray(n) { camera.screenY(data.y[it]) }
        shown?.tricks?.forEachIndexed { k, i -> // where they are drawn, also on their way
            across[i] = x(camera, shown, k, near)
            down[i] = y(camera, shown, k, near)
        }
        val picked = shown?.lit?.way?.singleOrNull()
        fun out(i: Int) = hypot(across[i] - atX, down[i] - atY) - when {
            i == picked -> pickedSize(i, by)
            shown != null && i in shown.tricks -> linkedSize(i, by)
            shown != null && i in shown.lit.way -> onWay(i, by) + 8 * dp // on a way, its own tricks are easiest to hit
            shown == null && marked != null && i in marked.tricks -> markSize(i, by)
            else -> base[i] * by
        }
        // No name hides a lit dot, and the picked trick's name lies over all others.
        val dot = data.tricks.indices.minByOrNull(::out) ?: return -1
        if (shown != null && (dot in shown.tricks || dot in shown.lit.way) && out(dot) <= 2 * dp) return dot
        if (picked != null && away(pickedName(camera, shown, near)) <= 0) return picked
        val taken = taken(camera, shown, near, marked)
        var best = -1
        var least = 24 * dp
        for (i in 0 until n) {
            val name = when {
                shown != null && i in shown.lit.way -> if (i == picked) null else nameOnWay(camera, shown, shown.lit.way.indexOf(i))
                shown == null && marked != null && i in marked.tricks -> nameOnMark(camera, marked, marked.tricks.indexOf(i))
                else -> nameOf(i, camera, shown, near, marked, taken)
            }
            val away = min(out(i), name?.let(::away)?.takeIf { it <= 8 * dp } ?: least)
            if (away < least) {
                best = i
                least = away
            }
        }
        return if (least > 8 * dp && picked != null && onName(camera, shown, near, atX, atY)) picked else best
    }

    /** Left, top, right and bottom of the name beside a trick's dot, or null where it has no room, or stands elsewhere. */
    fun nameOf(i: Int, camera: Camera, shown: Shown?, near: Float, marked: Marked?, taken: List<FloatArray> = taken(camera, shown, near, marked)): FloatArray? {
        val elsewhere = if (shown != null) i in shown.lit.way || near > .1f && i in shown.tricks else marked != null && i in marked.tricks
        return if (elsewhere) null else beside(i, camera, room, name(i), base[i] * grow(camera) + 2.5f * dp, widths[i] / 2)?.takeUnless { taken.cover(it) }
    }

    /** The places that names which stand out take from all others. */
    private fun taken(camera: Camera, shown: Shown?, near: Float, marked: Marked?): List<FloatArray> = when {
        shown == null -> marked?.run { tricks.indices.mapNotNull { nameOnMark(camera, this, it) } }.orEmpty()
        shown.lit.way.size > 1 -> shown.lit.way.indices.mapNotNull { nameOnWay(camera, shown, it) }
        near <= .5f || shown.tricks.isEmpty() -> listOf(pickedName(camera, shown, near))
        else -> camera.screenY(data.y[shown.lit.way[0]]).let { listOf(pickedName(camera, shown, near), box(camera.screenX(data.x[shown.lit.way[0]]), it - shown.up, it + shown.down, camera.width / 2)) }
    }

    private fun List<FloatArray>.cover(at: FloatArray) = any { at[2] > it[0] && at[0] < it[2] && at[3] > it[1] && at[1] < it[3] }
    private fun box(x: Float, top: Float, bottom: Float, half: Float) = floatArrayOf(x - half, top, x + half, bottom)

    /** The same for a highlighted trick. */
    fun nameOnMark(camera: Camera, marked: Marked, k: Int) = marked.tricks[k].let { beside(it, camera, marked.names, k, markSize(it, grow(camera)) + 3 * dp, wide(it)) }

    /** The same for one along the way. */
    fun nameOnWay(camera: Camera, shown: Shown, k: Int) = shown.lit.way[k].let { i -> shown.names?.let { beside(i, camera, it, k, onWay(i, grow(camera)) + 3 * dp, wide(i)) } }

    private fun beside(i: Int, camera: Camera, names: Names, k: Int, away: Float, half: Float): FloatArray? {
        if (names.from[k] > camera.scale) return null
        val x = camera.screenX(data.x[i]) + names.side[k].x * (away + half)
        val y = camera.screenY(data.y[i]) + names.side[k].y * (away + row / 2)
        return box(x, y - row / 2, y + row / 2, half)
    }

    /** Half the width of a name that stands out. */
    private fun wide(i: Int) = pens[2].measureText(data.tricks[i].name) / 2 + 3 * dp

    /** Whether a finger is on the name or the dot of the one picked trick, or as near as one may miss them by. */
    fun onName(camera: Camera, shown: Shown, near: Float, atX: Float, atY: Float) = shown.lit.way.size == 1 &&
        pickedName(camera, shown, near).let { (left, top, right, bottom) ->
            val more = max(0f, 44 * dp - (bottom - top)) / 2
            atX in left - 14 * dp..right + 10 * dp && atY in top - more..bottom + more
        }

    /** Left, top, right and bottom of the picked trick's dot with its name, which stands to the right unless that edge is too close. */
    private fun pickedName(camera: Camera, shown: Shown, near: Float): FloatArray {
        val i = shown.lit.way[0]
        val (cx, cy) = camera.screenX(data.x[i]) to camera.screenY(data.y[i])
        val far = nameGap(shown, i, grow(camera)) + shown.name.maxOf(pickedPen::measureText) + 4 * dp
        val out = if (near < .5f && cx + far - 4 * dp > camera.width) -1 else 1
        val half = shown.name.size * 10 * sp
        return floatArrayOf(min(cx, cx + out * far), cy - half, max(cx, cx + out * far), cy + half)
    }

    private fun pickedSize(i: Int, by: Float) = base[i].coerceAtLeast(4 * dp) * by.coerceAtMost(1.5f) + 2 * dp
    private fun pickedNow(i: Int, by: Float, aside: Float) = pickedSize(i, by) - 2 * dp * (1 - aside)
    private fun linkedSize(i: Int, by: Float) = (base[i] * by).coerceAtMost(7 * dp)
    private fun nameGap(shown: Shown, i: Int, by: Float) = pickedSize(i, by) + (if (shown.name.size > 1) 12 else 7) * dp

    fun draw(canvas: NativeCanvas, camera: Camera, shown: Shown?, aside: Float, near: Float, marked: Marked? = null, quiet: Float = 0f) {
        val by = grow(camera)
        val lit = shown?.lit
        canvas.save()
        canvas.translate(camera.width / 2, camera.height / 2)
        canvas.scale(camera.scale, camera.scale)
        canvas.translate(-camera.x, -camera.y)
        for (group in shown?.strokes ?: strokes) {
            line.color = mix(if (group.leaves) colors.outline else lerp(colors.outline, colors.onSurfaceVariant, .3f), colors.background, max(aside * dim(group.steps), quiet * .6f))
            for ((k, piece) in group.pieces.withIndex()) {
                line.strokeWidth = thickness(k, if (group.leaves) 1.4f else 2f, .4f) * by / camera.scale
                canvas.drawLines(piece, line)
            }
        }
        canvas.restore()

        val chosen = lit?.way.orEmpty().toSet()
        val gathered = shown?.tricks?.toSet().orEmpty()
        for (i in n - 1 downTo 0) {
            val color = marked?.marks?.run { inside[i] ?: ahead[i] }?.first()
            if (i in chosen || color != null && lit == null) continue
            val x = camera.screenX(data.x[i])
            val y = camera.screenY(data.y[i])
            val r = base[i] * by
            if (x < -r || y < -r || x > camera.width + r || y > camera.height + r) continue
            fill.color = mix(color?.let(colors::ofCollection) ?: plain[i], colors.background, max(quiet * .72f, aside * if (i in gathered) .6f + .2f * near else dim(lit?.steps?.get(i) ?: 0) * if (color == null) 1f else .5f))
            canvas.drawCircle(x, y, r, fill)
        }

        if (shown == null) marked?.let { marked(canvas, camera, it, quiet, by) }
        else if (shown.lit.way.size == 1) gathered(canvas, camera, shown, aside, near, by)
        else way(canvas, camera, shown, aside, by)
        val taken = taken(camera, shown, near, marked)
        for ((k, region) in data.regions.withIndex()) {
            val side = room.side[hubs + k]
            val left = (1 - if (lit == null || lit.anywhere) 0f else aside * .6f) * (1 - quiet * .5f) * soft(camera.scale, room.from[hubs + k])
            val x = camera.screenX(groupX[k]) + side.x * groupWidths[k] / 2
            val y = camera.screenY(region.y) + side.y * row / 2
            if (!taken.cover(box(x, y - row / 2, y + row / 2, groupWidths[k] / 2))) write(canvas, region.name.uppercase(), x, y, regionPen, colors.tertiary, left, camera, groupWidths[k] / 2)
        }
        for (i in 0 until n) nameOf(i, camera, shown, near, marked, taken)?.let { at ->
            val left = soft(camera.scale, room.from[name(i)]) * (1 - aside * dim(lit?.steps?.get(i) ?: 0) * .9f) * (1 - quiet * .7f)
            write(canvas, i, at, pens[weight(i)], inks[i], left, camera)
        }
    }

    /** The picked trick with its rows, on a clearing. */
    private fun gathered(canvas: NativeCanvas, camera: Camera, shown: Shown, aside: Float, near: Float, by: Float) {
        val i = shown.lit.way[0]
        val cx = camera.screenX(data.x[i])
        val cy = camera.screenY(data.y[i])
        if (near > 0 && shown.tricks.isNotEmpty()) {
            val half = (shown.up + shown.down) / 2
            clearing.alpha = (near * aside * 255).toInt()
            canvas.save()
            canvas.translate(cx, cy + (shown.down - shown.up) / 2)
            canvas.scale(camera.width * .72f, half + 90 * dp)
            canvas.drawCircle(0f, 0f, 1f, clearing)
            canvas.restore()
        }
        for ((k, lead) in leads(camera, shown, aside, near).withIndex()) {
            val needed = k < shown.lit.needs.size
            val color = if (needed) colors.needed else colors.primary
            taper(canvas, lead, mix(colors.background, color, aside), if (needed) 3.4f else (3.8f - .08f * shown.lit.next.size).coerceAtLeast(2.2f))
            fill.color = mix(plain[shown.tricks[k]], color, aside)
            if (needed) canvas.drawCircle(lead.x1, lead.y1, lead.r1, fill) else canvas.drawCircle(lead.x2, lead.y2, lead.r2, fill)
        }
        fill.color = mix(plain[i], colors.primary, aside)
        canvas.drawCircle(cx, cy, pickedNow(i, by, aside), fill)
        for (k in shown.tricks.indices) if (near > .9f) { // on the way they would run over each other
            val out = if (shown.x[k] < 0) -1 else 1
            words(canvas, shown.labels[k], x(camera, shown, k, near) + out * (linkedSize(shown.tricks[k], by) + 6 * dp), y(camera, shown, k, near), 17 * sp, out, rowPen, colors.onBackground, (near - .9f) / .1f * aside, camera)
        }
        val name = pickedName(camera, shown, near)
        val out = if (name[0] < cx) -1 else 1
        words(canvas, shown.name, cx + out * nameGap(shown, i, by), cy, 19 * sp, out, pickedPen, colors.primary, aside, camera)
    }

    /** The highlighted tricks: a disc in each colour of its collections, and a ring for those one step ahead. */
    private fun marked(canvas: NativeCanvas, camera: Camera, marked: Marked, quiet: Float, by: Float) {
        for ((link, color) in marked.marks.links) taper(canvas, lead(camera, link) { markSize(it, by) }, mix(colors.background, colors.ofCollection(color), quiet * .75f), 2.2f)
        for (i in marked.tricks.reversed()) {
            val x = camera.screenX(data.x[i])
            val y = camera.screenY(data.y[i])
            val r = markSize(i, by)
            if (x < -r || y < -r || x > camera.width + r || y > camera.height + r) continue
            val inside = marked.marks.inside[i]
            if (inside == null) {
                fill.color = colors.background.toArgb()
                canvas.drawCircle(x, y, r, fill)
            }
            val of = inside ?: marked.marks.ahead.getValue(i)
            val pen = if (inside != null) fill else line.apply { strokeWidth = 2 * dp }
            val (left, right) = (if (inside != null) r else r - dp).let { -it to it }
            of.forEachIndexed { k, color ->
                pen.color = mix(colors.background, colors.ofCollection(color), quiet)
                canvas.drawArc(x + left, y + left, x + right, y + right, 360f * k / of.size - 90, 360f / of.size, inside != null, pen)
            }
        }
        for ((k, i) in marked.tricks.withIndex()) {
            val at = nameOnMark(camera, marked, k) ?: continue
            val color = if (i in marked.marks.inside) colors.onBackground else colors.onSurfaceVariant
            write(canvas, i, at, pens[2], color, quiet * soft(camera.scale, marked.names.from[k]), camera)
        }
    }

    /** The tricks on the way between two, where they are on the graph. */
    private fun way(canvas: NativeCanvas, camera: Camera, shown: Shown, aside: Float, by: Float) {
        val way = shown.lit.way
        for (lead in leads(camera, shown, aside)) taper(canvas, lead, mix(colors.background, colors.primary, aside), 3.4f)
        for ((k, i) in way.withIndex()) {
            fill.color = mix(plain[i], if (k == 0 || k == way.size - 1) colors.primary else colors.onBackground, aside)
            canvas.drawCircle(camera.screenX(data.x[i]), camera.screenY(data.y[i]), onWay(i, by), fill)
        }
        for ((k, i) in way.withIndex()) {
            val at = nameOnWay(camera, shown, k) ?: continue
            write(canvas, i, at, pens[2], if (k == 0 || k == way.size - 1) colors.primary else colors.onBackground, aside, camera)
        }
    }

    private fun onWay(i: Int, by: Float) = base[i].coerceAtLeast(3 * dp) * by.coerceAtMost(1.6f) + 1 * dp

    /** A name comes in over a little zooming, not all at once. */
    private fun soft(scale: Float, from: Float) = if (from == 0f) 1f else ((scale / from - 1) / .04f).coerceIn(0f, 1f)

    /** A name on one side of [x], in lines around [y]. */
    private fun words(canvas: NativeCanvas, lines: List<String>, x: Float, y: Float, step: Float, out: Int, pen: Paint, color: Color, alpha: Float, camera: Camera) =
        lines.forEachIndexed { k, text ->
            val half = pen.measureText(text) / 2
            write(canvas, text, x + out * half, y + (k - (lines.size - 1) / 2f) * step, pen, color, alpha, camera, half)
        }

    private fun write(canvas: NativeCanvas, i: Int, at: FloatArray, pen: Paint, color: Color, alpha: Float, camera: Camera) =
        write(canvas, data.tricks[i].name, (at[0] + at[2]) / 2, (at[1] + at[3]) / 2, pen, color, alpha, camera, (at[2] - at[0]) / 2)

    private fun write(canvas: NativeCanvas, text: String, x: Float, y: Float, pen: Paint, color: Color, alpha: Float, camera: Camera, half: Float) {
        if (alpha <= .01f || x < -half || x > camera.width + half || y < -row || y > camera.height + row) return
        val foot = y - (pen.ascent() + pen.descent()) / 2
        halo.textSize = pen.textSize
        halo.typeface = pen.typeface
        halo.textAlign = pen.textAlign
        halo.letterSpacing = pen.letterSpacing
        halo.color = colors.background.toArgb()
        halo.alpha = (alpha * 255).toInt()
        canvas.drawText(text, x, foot, halo)
        pen.color = color.toArgb()
        pen.alpha = (alpha * 255).toInt()
        canvas.drawText(text, x, foot, pen)
    }

    private fun thickness(k: Int, start: Float, end: Float) = (start + (end - start) * k / (PIECES - 1)) * dp

    /** A line that stands out, between two dots. */
    private class Lead(val x1: Float, val y1: Float, val r1: Float, val x2: Float, val y2: Float, val r2: Float) {
        val length = hypot(x2 - x1, y2 - y1)

        /** From the edge of one dot, 0, to the edge of the next, 1: the share of the whole length. */
        fun at(t: Float) = (r1 + (length - r1 - r2) * t) / length
        fun x(t: Float) = x1 + (x2 - x1) * at(t)
        fun y(t: Float) = y1 + (y2 - y1) * at(t)
        val there get() = length > r1 + r2
    }

    private fun lead(camera: Camera, link: Link, size: (Int) -> Float) =
        Lead(camera.screenX(data.x[link.from]), camera.screenY(data.y[link.from]), size(link.from), camera.screenX(data.x[link.to]), camera.screenY(data.y[link.to]), size(link.to))

    /** The lines that lead to and from the picked trick, in the order of [Shown.tricks], or along the way. */
    private fun leads(camera: Camera, shown: Shown, aside: Float, near: Float = 0f): List<Lead> {
        val by = grow(camera)
        if (shown.lit.way.size > 1) return shown.lit.next.map { link -> lead(camera, link) { onWay(it, by) } }
        val i = shown.lit.way[0]
        val (cx, cy) = camera.screenX(data.x[i]) to camera.screenY(data.y[i])
        val r = pickedNow(i, by, aside)
        return shown.tricks.mapIndexed { k, trick ->
            val (x, y) = x(camera, shown, k, near) to y(camera, shown, k, near)
            if (k < shown.lit.needs.size) Lead(x, y, linkedSize(trick, by), cx, cy, r) else Lead(cx, cy, r, x, y, linkedSize(trick, by))
        }
    }

    private fun taper(canvas: NativeCanvas, lead: Lead, color: Int, wide: Float) {
        if (!lead.there) return
        line.color = color
        val pieces = PIECES * 2
        for (k in 0 until pieces) {
            val (a, b) = k / pieces.toFloat() to min(1f, (k + 1.05f) / pieces)
            line.strokeWidth = (wide - (wide - .7f) * k / (pieces - 1)) * dp
            canvas.drawLine(lead.x(a), lead.y(a), lead.x(b), lead.y(b), line)
        }
    }

    /** A dot on each line that stands out, all of them [at] the same part of the way from its start, 0, to its end, 1: they say which way the lines lead. */
    fun run(canvas: NativeCanvas, camera: Camera, shown: Shown, aside: Float, near: Float, at: Float) {
        fill.color = colors.onBackground.toArgb()
        for (lead in leads(camera, shown, aside, near)) if (lead.there) canvas.drawCircle(lead.x(at), lead.y(at), 1.8f * dp * min(1f, min(at, 1 - at) * 8), fill)
    }

    private companion object {
        const val LEAST = .8f
        const val MOST = 2.4f
    }
}
