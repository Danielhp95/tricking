package dev.dani.tricking

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.saveable.SaverScope
import dev.dani.tricking.ui.GraphData
import dev.dani.tricking.ui.GraphState
import dev.dani.tricking.ui.Lit
import kotlin.math.hypot
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The graph of the shipped index on a screen of 1000 by 2000, with a search field of 200 over it and a card of 400 under it. */
class GraphStateTest {
    private val graph = GraphData(shipped)
    private val twist = graph.index.getValue("butterfly-twist")

    /** A screen whose frames come as fast as they are asked for. */
    private class Frames : MonotonicFrameClock {
        var count = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            return onFrame(++count * 16_000_000L)
        }
    }

    private fun moving(block: suspend () -> Unit) = runBlocking(Frames()) { block() }
    private fun state(id: String? = null) = GraphState(shipped, graph, id).onScreen()
    private fun GraphState.onScreen(width: Float = 1000f, height: Float = 2000f) = apply {
        size(width, height, closest = 4f, edge = 80f)
        coveredTop = 200f
        if (chosen != null) coveredBottom = 400f
    }

    private fun assertAllInSight(state: GraphState, bottom: Float) {
        val camera = state.camera!!
        for (i in state.data.tricks.indices) {
            assertTrue(camera.screenX(state.data.x[i]) in 79f..camera.width - 79f)
            assertTrue(camera.screenY(state.data.y[i]) in 279f..bottom - 79f)
        }
        assertFalse(state.closer)
        assertEquals("everything in its own place", 0f, state.gathering(camera), 0f)
    }

    @Test fun `opens on the whole graph, and keeps it in sight when the card comes`() {
        val state = state()
        assertAllInSight(state, bottom = 2000f)
        state.coveredBottom = 400f
        assertAllInSight(state, bottom = 1600f)
    }

    @Test fun `a picked trick goes to the middle of what is free, with room for its rows`() = moving {
        val state = state()
        state.pick("butterfly-twist")
        state.rowsUp = 700f
        state.rowsDown = 100f
        state.coveredBottom = 400f
        state.showPicked()
        val camera = state.camera!!
        assertEquals(500f, camera.screenX(graph.x[twist]), 1f)
        assertEquals("rows and trick from 500 to 1300, between 200 and 1600", 1200f, camera.screenY(graph.y[twist]), 1f)
        assertEquals("its links stand around it", 1f, state.gathering(camera), 0f)
        assertTrue(state.closer)
        state.showAll()
        assertAllInSight(state, bottom = 1600f)
    }

    @Test fun `the graph follows a finger, and stays where it was left`() {
        val state = state()
        val before = state.camera!!
        state.drag(0f, 0f, by = 3f, x = 500f, y = 900f)
        val closer = state.camera!!
        assertEquals(before.scale * 3, closer.scale, 1e-3f)
        assertEquals(before.graphY(900f), closer.graphY(900f), 1f)
        state.drag(-50f, 20f, by = 1f, x = 500f, y = 900f)
        state.coveredBottom = 400f
        assertEquals(closer.screenX(1000f) - 50, state.camera!!.screenX(1000f), .5f)
        assertEquals(closer.screenY(1000f) + 20, state.camera!!.screenY(1000f), .5f)
    }

    @Test fun `picking, asking the way and letting go`() {
        val state = state()
        state.pick("butterfly-twist")
        assertEquals("butterfly-twist", state.picked?.id)
        assertEquals(shipped.byId.getValue("butterfly-twist").let { it.needs.size to shipped.followUps(it).size }, state.lit!!.run { needs.size to next.size })
        state.measure()
        assertTrue("any trick may be the other end", state.lit!!.anywhere)
        state.pick(null)
        state.pick("butterfly-twist")
        assertNull("not a way: beside everything, and the trick itself", state.to)
        state.pick("full-twist")
        val lit = state.lit!!
        assertEquals(shipped.links.way("butterfly-twist", "full-twist"), lit.way.map { graph.tricks[it].id })
        assertEquals("a line for every step", lit.way.size - 1, lit.next.size)
        assertEquals(lit.way.toSet(), lit.steps.withIndex().filter { it.value == 0 }.map { it.index }.toSet())
        state.pick("corkscrew")
        assertEquals("another end", "corkscrew", state.to)
        state.pick(null)
        assertEquals("the trick is still picked", "butterfly-twist" to false, state.chosen to state.measuring)
        state.undo()
        assertNull(state.lit)
    }

    @Test fun `closing the card moves nothing`() = moving {
        val state = state("butterfly-twist")
        state.showAll()
        val before = state.camera!!
        state.undo()
        state.coveredBottom = 0f
        assertEquals(before, state.camera)
        assertFalse(state.closer)
        state.start() // the open tab, tapped again
        assertAllInSight(state, bottom = 2000f)
    }

    @Test fun `picking, letting go and asking the way move nothing by themselves, also when the card comes or goes`() = moving {
        val state = state()
        fun assertStays(card: Float, touch: () -> Unit) {
            val before = state.camera
            touch()
            state.coveredBottom = card
            assertEquals(before, state.camera)
        }
        assertStays(card = 400f) { state.pick("butterfly-twist") }
        state.showAll()
        assertStays(card = 150f) { state.measure() }
        state.start()
        state.coveredBottom = 0f
        state.pick("butterfly-twist")
        state.coveredBottom = 400f
        state.showAll()
        assertStays(card = 0f) { state.pick(null) }
    }

    @Test fun `once the card has gone, a touch does not bring a graph far out closer`() {
        for (letGo in listOf<GraphState.() -> Unit>({ undo() }, { pick(null) })) {
            val state = state("butterfly-twist")
            repeat(40) { state.drag(0f, 0f, by = .9f, x = 500f, y = 900f) } // as far out as it goes
            state.letGo()
            state.coveredBottom = 0f
            val before = state.camera!!.scale
            for (by in listOf(1f, .9f)) {
                state.drag(1f, 0f, by, x = 500f, y = 900f)
                assertEquals(before, state.camera!!.scale, 1e-4f)
            }
        }
    }

    @Test fun `a trick that is gone after an update is let go`() {
        val saver = GraphState.saver(shipped, graph)
        for ((chosen, to) in listOf("gone" to null, "butterfly-twist" to "gone", "gone" to "butterfly-twist")) {
            val again = saver.restore(listOf(chosen, to, to != null, false, false, emptyList<String>()))!!.onScreen()
            assertEquals(chosen.takeIf { it != "gone" }, again.chosen)
            assertEquals(again.chosen != null, again.lit != null)
            assertNull(again.way)
        }
    }

    @Test fun `tricks that nothing connects have no way, and both stay lit`() {
        val alone = graph.tricks.first { shipped.links.steps(listOf(it.id)).size == 1 }
        val state = state("butterfly-twist")
        state.measure()
        state.pick(alone.id)
        assertNull(state.way)
        assertEquals(listOf(twist, graph.index.getValue(alone.id)), state.lit!!.way)
        assertTrue(Lit.FAR !in state.lit!!.way.map { state.lit!!.steps[it] })
    }

    @Test fun `comes back as it was left, without moving again`() = moving {
        val state = state("butterfly-twist")
        assertEquals("a page that opens on a trick goes there", 1, state.picks)
        state.showPicked()
        val again = kept(state).onScreen()
        assertEquals(listOf("butterfly-twist", null, false), listOf(again.chosen, again.to, again.measuring))
        assertEquals(0, again.picks)
        assertEquals(state.camera!!.scale, again.camera!!.scale, 1e-4f)
        assertEquals(state.camera!!.screenX(graph.x[twist]), again.camera!!.screenX(graph.x[twist]), .5f)
        assertAllInSight(kept(state()).onScreen(), bottom = 2000f)
    }

    private fun kept(state: GraphState): GraphState {
        val saver = GraphState.saver(shipped, graph)
        return saver.restore(with(saver) { SaverScope { true }.save(state) }!!)!!
    }

    @Test fun `once it was left and opened again, a pick is as quick as before`() {
        fun GraphState.framesTo(id: String) = Frames().also { runBlocking(it) { pick(id); showPicked() } }.count
        val state = state()
        state.framesTo("butterfly-twist")
        assertEquals(state.framesTo("corkscrew"), kept(state).onScreen().framesTo("full-twist"))
    }

    @Test fun `with nothing picked, a turn keeps the place`() {
        val state = state()
        state.drag(0f, 0f, by = 4f, x = 500f, y = 1000f)
        fun fromTheMiddle() = state.camera!!.run { hypot(screenX(state.data.x[twist]) - width / 2, screenY(state.data.y[twist]) - height / 2) / scale }
        val before = fromTheMiddle()
        for (wide in listOf(true, false)) {
            state.turn(wide)
            if (wide) state.onScreen(2000f, 1000f) else state.onScreen()
            assertTrue(state.closer)
            assertEquals(before, fromTheMiddle(), 1f)
        }
    }

    @Test fun `pushed mostly off the screen, the whole graph is offered`() {
        val state = state()
        state.drag(-60f, 40f, by = 1f, x = 500f, y = 1000f)
        assertFalse(state.closer)
        state.drag(-800f, -1500f, by = 1f, x = 500f, y = 1000f)
        assertTrue(state.closer)
    }

    @Test fun `collections stand out, with what follows on them if asked for`() {
        val mine = TrickCollection("a", "Mine", 2, listOf("butterfly-twist", "corkscrew", "gone"))
        val other = TrickCollection("b", "Other", 4, listOf("corkscrew"))
        val state = state()
        assertNull(state.marks(listOf(mine, other)))
        state.mark("a")
        val cork = graph.index.getValue("corkscrew")
        assertEquals(mapOf(twist to listOf(2), cork to listOf(2)), state.marks(listOf(mine, other))!!.inside)
        assertEquals(emptyMap<Int, List<Int>>(), state.marks(listOf(mine, other))!!.ahead)
        state.mark("b")
        state.ahead = true
        val again = kept(state).onScreen()
        val marks = again.marks(listOf(mine, other))!!
        assertEquals("both colours", listOf(2, 4), marks.inside[cork])
        assertEquals(shipped.ahead(mine.tricks).map { graph.index.getValue(it.first.id) }.toSet(), marks.ahead.keys)
        assertTrue(marks.links.all { (link, _) -> link.from in marks.inside })
        again.mark("a")
        again.mark("b")
        assertNull(again.marks(listOf(mine, other)))
        assertNull("an empty one marks nothing", state().apply { mark("c") }.marks(listOf(TrickCollection("c", "Empty", 0))))
    }

    @Test fun `lies on its side with the phone, and shows the picked trick again`() = moving {
        val state = state("butterfly-twist")
        state.showPicked()
        val picks = state.picks
        state.turn(wide = true)
        state.onScreen(2000f, 1000f)
        assertEquals(picks + 1, state.picks)
        assertAllInSight(state, bottom = 600f)
        val (a, b) = twist to graph.index.getValue("full-twist")
        assertEquals("a turn changes no distance", hypot(graph.x[a] - graph.x[b], graph.y[a] - graph.y[b]), state.data.run { hypot(x[a] - x[b], y[a] - y[b]) }, 1f)
        assertTrue("wide now", state.data.run { right - left > bottom - top })
        state.turn(wide = true)
        assertEquals("nothing new", picks + 1, state.picks)
        assertEquals("left on its side, comes back on its side", state.data.x[a], kept(state).data.x[a], 0f)
    }

    @Test fun `a touch moves the graph from where it is, also with a trick at its edge`() = moving {
        for (wide in listOf(false, true)) for (trick in shipped.tricks) {
            val state = GraphState(shipped, graph, wide = wide).apply { pick(trick.id) } // opening on it would wait a moment
            fun card() = if (wide) state.coveredRight = 1000f else state.coveredBottom = 400f
            if (wide) state.onScreen(2000f, 1000f).coveredBottom = 0f else state.onScreen()
            card()
            state.rowsUp = 300f
            state.showPicked()
            val i = state.data.index.getValue(trick.id)
            fun here() = state.camera!!.run { screenX(state.data.x[i]) to screenY(state.data.y[i]) }
            fun assertStays(what: String, before: Pair<Float, Float>) {
                assertEquals("${trick.name}, $what", before.first, here().first, 2f)
                assertEquals("${trick.name}, $what", before.second, here().second, 2f)
            }
            val before = here()
            state.drag(0f, 0f, by = 1f, x = 500f, y = 500f)
            assertStays("touched", before)
            state.undo()
            state.coveredRight = 0f
            state.coveredBottom = 0f
            state.drag(0f, 0f, by = 1f, x = 500f, y = 500f)
            assertStays("touched once the card is closed", before)
        }
    }

    @Test fun `on its side, any trick can be dragged out from under the card`() {
        val state = GraphState(shipped, graph, wide = true).onScreen(2000f, 1000f)
        state.drag(0f, 0f, by = 5f, x = 1000f, y = 500f)
        state.coveredRight = 1000f
        state.drag(-1e6f, 0f, by = 1f, x = 500f, y = 500f)
        assertEquals("the last one, in the middle of what is free", 500f, state.camera!!.screenX(state.data.right), 1f)
    }

    @Test fun `with nothing picked, a turn on another page keeps the place too`() {
        val state = state()
        state.drag(0f, 0f, by = 4f, x = 500f, y = 1000f)
        val before = state.camera!!
        val again = kept(state).apply { turn(wide = true) }.onScreen(2000f, 1000f)
        assertTrue(again.closer)
        assertEquals(before.scale, again.camera!!.scale, 1e-3f)
        assertEquals(before.y, again.camera!!.x, .5f)
        assertEquals(before.x, -again.camera!!.y, .5f)
    }

    @Test fun `back while the graph is on its way to a trick leaves it where it has come to`() {
        val state = state()
        state.pick("butterfly-twist")
        val frames = Frames()
        var left: Pair<Float, Float>? = null
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                if (frames.count == 13) {
                    state.undo()
                    left = state.camera!!.run { x to scale }
                }
                return frames.withFrameNanos(onFrame)
            }
        }
        runBlocking(clock) { state.showPicked() }
        assertEquals(left, state.camera!!.run { x to scale })
    }

    @Test fun `where the keyboard leaves no room, the whole graph does not come closer`() {
        val state = state()
        val before = state.camera!!.scale
        for (height in listOf(500f, 360f, 300f, 200f)) {
            state.onScreen(height = height)
            assertTrue("$height", state.camera!!.scale in 0f..before)
        }
    }
}
