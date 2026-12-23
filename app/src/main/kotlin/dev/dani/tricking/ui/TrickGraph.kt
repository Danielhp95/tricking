package dev.dani.tricking.ui

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Every trick as a dot, with a line from each one to those it leads to: thick where it starts, thin where it ends. */
@Composable
fun TrickGraph(state: GraphState, modifier: Modifier = Modifier, tap: (String?) -> Unit) {
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val art = remember(density, colors) { GraphArt(state.data, density, colors) }
    val lit = remember(state.chosen, state.to) { state.lit() }
    val names = remember(art, lit) { lit?.let(art::roomForLit) }
    val aside by animateFloatAsState(if (lit == null) 0f else 1f, tween(220))
    val tapped by rememberUpdatedState(tap)
    val scope = rememberCoroutineScope()
    Canvas(
        modifier.onSizeChanged { with(density) { state.size(it.width.toFloat(), it.height.toFloat(), closest = 1.6f.dp.toPx(), edge = 36.dp.toPx()) } }
            .pointerInput(state) {
                gestures(state, scope) { at ->
                    val i = state.camera?.let { nearest(it, state.data.x, state.data.y, art.radii(it), at.x, at.y, 24.dp.toPx()) } ?: -1
                    state.data.tricks.getOrNull(i)?.id.also { if (it != null) tapped(it) }
                }
            }
            .semantics { contentDescription = "Graph of ${state.data.tricks.size} tricks" },
    ) {
        val camera = state.camera ?: return@Canvas
        drawIntoCanvas { art.draw(it.nativeCanvas, camera, lit, names, aside) }
    }
}

/** One finger moves the graph, two zoom, a second tap zooms in, and dragging on that second tap zooms with one finger. */
private suspend fun PointerInputScope.gestures(state: GraphState, scope: CoroutineScope, tap: (Offset) -> String?) {
    var tappedAt = Offset.Zero
    var tappedOn = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        scope.launch { state.stop() }
        val again = down.uptimeMillis - tappedOn < viewConfiguration.doubleTapTimeoutMillis && (down.position - tappedAt).getDistance() < 48.dp.toPx()
        val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var way = Offset.Zero
        var moved = false
        var fingers = 1
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            fingers = maxOf(fingers, pressed.size)
            val pan = event.calculatePan()
            way += pan
            moved = moved || fingers > 1 || way.getDistance() > viewConfiguration.touchSlop
            if (moved) {
                val middle = event.calculateCentroid(useCurrent = false)
                if (again && fingers == 1) state.drag(0f, 0f, exp(pan.y / 160.dp.toPx()), down.position.x, down.position.y)
                else if (middle != Offset.Unspecified) state.drag(pan.x, pan.y, event.calculateZoom(), middle.x, middle.y)
                event.changes.forEach { it.consume() }
            }
            pressed.singleOrNull()?.let { speed.addPosition(it.uptimeMillis, it.position) } ?: speed.resetTracking()
        }
        val up = currentEvent.changes.first()
        when {
            moved -> if (fingers == 1 && !again) speed.calculateVelocity().let { scope.launch { state.fling(it.x, it.y) } }
            again -> scope.launch { state.zoomTo(2.2f, up.position.x, up.position.y) }
            else -> {
                tap(up.position)
                tappedAt = up.position
                tappedOn = up.uptimeMillis
            }
        }
        if (moved || again) tappedOn = 0
    }
}

/** What the graph is drawn with, worked out once for a theme and a text size. */
private class GraphArt(private val data: GraphData, density: Density, private val colors: ColorScheme) {
    private val dp = density.density
    private val n = data.tricks.size
    private val sizes = floatArrayOf(12f, 13f, 14f, 15f).map { with(density) { it.sp.toPx() } }
    private val pens = sizes.mapIndexed { i, size -> pen { textSize = size; textAlign = Paint.Align.CENTER; typeface = if (i < 2) Typeface.DEFAULT else heavier(if (i == 2) 500 else 600) } }
    private val regionPen = pen { textSize = sizes[1]; textAlign = Paint.Align.CENTER; typeface = heavier(600); letterSpacing = .1f }
    private val halo = pen { style = Paint.Style.STROKE; strokeWidth = 3.5f * dp; strokeJoin = Paint.Join.ROUND }
    private val line = pen { style = Paint.Style.STROKE }
    private val fill = pen { }
    private val row = sizes.last() * 1.25f

    private fun pen(set: Paint.() -> Unit) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply(set)
    private fun heavier(weight: Int): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun weight(i: Int) = data.followUps[i].let { if (it >= 11) 3 else if (it >= 7) 2 else if (it >= 3) 1 else 0 }
    private val base = FloatArray(n) { (1.7f + .95f * sqrt(data.followUps[it].toFloat())) * dp }
    private val widths = FloatArray(n) { pens[weight(it)].measureText(data.tricks[it].name) + 8 * dp }
    private val radii = FloatArray(n)
    private var whole = 1f

    /** Dots and lines grow more slowly than the graph. */
    private fun grow(camera: Camera) = sqrt(camera.scale / whole).coerceIn(.8f, GROWTH)

    fun radii(camera: Camera): FloatArray {
        whole = min(camera.width / (data.right - data.left), camera.height / (data.bottom - data.top))
        val by = grow(camera)
        for (i in 0 until n) radii[i] = base[i] * by
        return radii
    }

    private fun below(i: Int) = base[i] * GROWTH + 3 * dp + row / 2

    /** The groups' names come first, then the tricks'. */
    private val room = data.regions.size.let { r ->
        roomFor(
            FloatArray(r + n) { if (it < r) data.regions[it].x else data.x[it - r] },
            FloatArray(r + n) { if (it < r) data.regions[it].y else data.y[it - r] },
            FloatArray(r + n) { if (it < r) regionPen.measureText(data.regions[it].name.uppercase()) + 12 * dp else widths[it - r] },
            FloatArray(r + n) { if (it < r) 0f else below(it - r) }, row,
        )
    }

    /** From which scale on the names of what is picked have room among themselves. */
    fun roomForLit(lit: Lit): FloatArray {
        val t = lit.tricks
        return roomFor(FloatArray(t.size) { data.x[t[it]] }, FloatArray(t.size) { data.y[t[it]] }, FloatArray(t.size) { widths[t[it]] }, FloatArray(t.size) { below(t[it]) }, row)
    }

    /** Every link in [PIECES] pieces, one array for each, so that a few calls draw them all and each gets thinner along its way. */
    private val pieces = listOf(false, true).map { same ->
        val links = data.links.filter { it.sameGroup == same }
        List(PIECES) { k ->
            FloatArray(links.size * 4) { at ->
                val link = links[at / 4]
                val along = if (at % 4 < 2) k / PIECES.toFloat() else min(1f, (k + 1.04f) / PIECES)
                val places = if (at % 2 == 0) data.x else data.y
                places[link.from] + (places[link.to] - places[link.from]) * along
            }
        }
    }

    private fun mix(a: Color, b: Color, t: Float) = lerp(a, b, t.coerceIn(0f, 1f)).toArgb()

    fun draw(canvas: NativeCanvas, camera: Camera, lit: Lit?, names: FloatArray?, aside: Float) {
        val radii = radii(camera)
        val by = grow(camera)
        canvas.save()
        canvas.translate(camera.width / 2, camera.height / 2)
        canvas.scale(camera.scale, camera.scale)
        canvas.translate(-camera.x, -camera.y)
        for ((same, parts) in pieces.withIndex()) {
            line.color = mix(if (same == 1) lerp(colors.outline, colors.onSurfaceVariant, .18f) else colors.outlineVariant, colors.background, aside * .55f)
            for ((k, part) in parts.withIndex()) {
                line.strokeWidth = thickness(k, 1.9f, .45f) * by / camera.scale
                canvas.drawLines(part, line)
            }
        }
        canvas.restore()

        if (lit != null) {
            for (link in lit.before) arrow(canvas, camera, link, radii, mix(colors.background, colors.tertiary, aside * .55f), 2.2f * by, .7f * by, head = 0f)
            for (link in lit.links) arrow(canvas, camera, link, radii, mix(colors.background, colors.primary, aside), 3.4f * by, 1f * by, head = 7f)
        }
        val beforeToo = lit?.before.orEmpty().flatMap { listOf(it.from, it.to) }.toSet()
        val near = lit?.near.orEmpty().toSet()
        val chosen = lit?.chosen.orEmpty().toSet()
        for (i in n - 1 downTo 0) {
            val x = camera.screenX(data.x[i])
            val y = camera.screenY(data.y[i])
            val r = radii[i]
            if (x < -r || y < -r || x > camera.width + r || y > camera.height + r) continue
            val plain = lerp(colors.onSurfaceVariant, colors.onBackground, data.followUps[i] / 8f)
            fill.color = when (i) {
                in chosen -> mix(plain, colors.primary, aside)
                in near -> mix(plain, colors.onBackground, aside)
                in beforeToo -> mix(plain, colors.tertiary, aside)
                else -> mix(plain, colors.background, aside * .7f)
            }
            canvas.drawCircle(x, y, if (i in chosen) r + 2 * dp * aside else r, fill)
        }

        val taken = ArrayList<FloatArray>()
        if (lit != null && names != null) for ((k, i) in lit.tricks.withIndex()) {
            if (names[k] <= camera.scale) taken += name(canvas, camera, i, radii[i] + if (k < lit.chosen.size) 2 * dp else 0f, if (k < lit.chosen.size) colors.primary else colors.onBackground, aside)
        }
        val picked = lit?.tricks.orEmpty().toSet()
        val left = 1 - aside * .62f
        for ((k, region) in data.regions.withIndex()) {
            if (room[k] > camera.scale) continue
            val text = region.name.uppercase()
            write(canvas, text, camera.screenX(region.x), camera.screenY(region.y), regionPen, colors.tertiary, left * soft(camera.scale, room[k]), camera, taken, 60 * dp)
        }
        for (i in 0 until n) {
            val from = room[data.regions.size + i]
            if (from > camera.scale || i in picked) continue
            val y = camera.screenY(data.y[i]) + radii[i] + 3 * dp + row / 2
            write(canvas, data.tricks[i].name, camera.screenX(data.x[i]), y, pens[weight(i)], lerp(colors.onSurfaceVariant, colors.onBackground, data.followUps[i] / 6f), left * soft(camera.scale, from), camera, taken, widths[i] / 2)
        }
    }

    /** A name comes in over a little zooming, not all at once. */
    private fun soft(scale: Float, from: Float) = if (from == 0f) 1f else ((scale / from - 1) / .12f).coerceIn(0f, 1f)

    private fun name(canvas: NativeCanvas, camera: Camera, i: Int, r: Float, color: Color, alpha: Float): FloatArray {
        val x = camera.screenX(data.x[i])
        val y = camera.screenY(data.y[i]) + r + 3 * dp + row / 2
        val pen = pens[maxOf(1, weight(i))]
        write(canvas, data.tricks[i].name, x, y, pen, color, alpha, camera, emptyList(), widths[i])
        return floatArrayOf(x - widths[i] / 2, y - row / 2, x + widths[i] / 2, y + row / 2)
    }

    private fun write(canvas: NativeCanvas, text: String, x: Float, y: Float, pen: Paint, color: Color, alpha: Float, camera: Camera, taken: List<FloatArray>, half: Float) {
        if (alpha <= .01f || x < -half || x > camera.width + half || y < -row || y > camera.height + row) return
        if (taken.any { x + half > it[0] && x - half < it[2] && y + row / 2 > it[1] && y - row / 2 < it[3] }) return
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

    private val tip = Path()

    /** A link that stands out: from the edge of one dot to the edge of the other, thinner on its way, with a head to say where it leads. */
    private fun arrow(canvas: NativeCanvas, camera: Camera, link: Link, radii: FloatArray, color: Int, start: Float, end: Float, head: Float) {
        val x1 = camera.screenX(data.x[link.from])
        val y1 = camera.screenY(data.y[link.from])
        val dx = camera.screenX(data.x[link.to]) - x1
        val dy = camera.screenY(data.y[link.to]) - y1
        val length = hypot(dx, dy)
        val stop = length - radii[link.to] - 2 * dp
        if (stop <= 0) return
        val ux = dx / length
        val uy = dy / length
        val to = if (head > 0 && stop > 2 * head * dp) stop - head * dp * .8f else stop
        line.color = color
        for (k in 0 until PIECES) {
            line.strokeWidth = thickness(k, start, end)
            val a = to * k / PIECES
            val b = to * min(1f, (k + 1.04f) / PIECES)
            canvas.drawLine(x1 + ux * a, y1 + uy * a, x1 + ux * b, y1 + uy * b, line)
        }
        if (to == stop) return
        fill.color = color
        val half = head * dp * .5f
        tip.rewind()
        tip.moveTo(x1 + ux * stop, y1 + uy * stop)
        tip.lineTo(x1 + ux * (stop - head * dp) - uy * half, y1 + uy * (stop - head * dp) + ux * half)
        tip.lineTo(x1 + ux * (stop - head * dp) + uy * half, y1 + uy * (stop - head * dp) - ux * half)
        tip.close()
        canvas.drawPath(tip, fill)
    }

    private companion object {
        const val PIECES = 6
        const val GROWTH = 2.4f
    }
}
