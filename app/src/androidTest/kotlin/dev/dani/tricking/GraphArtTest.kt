package dev.dani.tricking

import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.GraphArt
import dev.dani.tricking.ui.GraphState
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where names stand and what a tap finds, over many tricks, on a screen like a phone's. */
class GraphArtTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val graph = app.graph
    private val dp = 2.625f
    private val art = GraphArt(graph, Density(dp, 1f), darkColorScheme())

    private class Frames : MonotonicFrameClock {
        private var now = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            now += 16_000_000
            return onFrame(now)
        }
    }

    private fun state() = GraphState(app.catalogue, graph).apply {
        size(1096f, 2233f, closest = 1.7f * dp, edge = 30 * dp)
        coveredTop = 64 * dp
        coveredBottom = 380f
    }

    private fun way(from: String, to: String): Pair<List<FloatArray?>, String> = state().run {
        pick(from)
        measure()
        pick(to)
        runBlocking(Frames()) { showPicked() }
        val shown = art.show(lit()!!, free)
        List(way!!.size) { art.nameOnWay(camera!!, shown, it) } to "$from to $to"
    }

    @Test fun theNamesOnAWayStayOnTheScreen() {
        val random = Random(1)
        val linked = graph.tricks.filterIndexed { i, _ -> graph.needs[i].isNotEmpty() || graph.next[i].isNotEmpty() }
        val pairs = generateSequence { linked.random(random).id to linked.random(random).id }.filter { (a, b) -> a != b && app.catalogue.links.way(a, b).let { it != null && it.size <= 7 } }.take(150)
        val ways = (sequenceOf("butterfly-twist" to "corkscrew", "butterfly-kick" to "cheat-900", "tornado" to "corkscrew") + pairs).map { (a, b) -> way(a, b) }.toList()
        assertEquals("cut off", emptyList<String>(), ways.filter { (names, _) -> names.filterNotNull().any { it[0] < 0 || it[2] > 1096 } }.map { it.second })
        val nameless = ways.filter { (names, _) -> names.first() == null || names.last() == null }.map { it.second }
        assertTrue("an end without a name: $nameless", nameless.size <= 2) // the longest names fit on no side
        val (shown, all) = ways.flatMap { it.first }.run { count { it != null } to size }
        assertTrue("$shown of $all names shown", shown > all * .9)
    }

    @Test fun aSmallCollectionHasAllItsNamesOnTheWholeGraph() {
        val tricks = listOf("butterfly-twist", "corkscrew", "cheat-900", "raiz")
        state().run {
            coveredBottom = 500f
            mark("a")
            val marked = art.mark(marks(listOf(TrickCollection("a", "A", 0, tricks)))!!)
            assertEquals(emptyList<String>(), marked.tricks.filterIndexed { k, _ -> marked.names.from[k] > camera!!.scale }.map { graph.tricks[it].name })
        }
    }

    @Test fun followUpsOutOfSightAreBroughtIn() = state().run {
        val at = graph.index.getValue("pop-tornado")
        val all = graph.next[at].map { it.to } + at
        fun hidden() = all.count { i -> camera!!.run { screenX(graph.x[i]) !in 0f..width || screenY(graph.y[i]) !in 0f..height } }
        runBlocking(Frames()) { show(listOf(at)) }
        assertTrue("some are out of sight at first", hidden() > 0)
        runBlocking(Frames()) { reveal(all) }
        assertEquals(0, hidden())
        val there = camera
        runBlocking(Frames()) { reveal(listOf(at)) }
        assertEquals("what is in sight moves nothing", there, camera)
    }

    @Test fun aTapFindsTheLinkedTrickThatIsDrawnThere() {
        for (closer in listOf(1.4f, 1.6f, 1.8f, 1.9f, 2.1f)) {
            var taps = 0
            var right = 0
            for (i in graph.tricks.indices) state().run {
                pick(graph.tricks[i].id)
                camera!!.let { drag(0f, 0f, closer * whole(it) / it.scale, it.screenX(graph.x[i]), it.screenY(graph.y[i])) }
                val on = camera!!
                val near = gathering(on)
                val shown = art.show(lit()!!, free)
                for (k in shown.tricks.indices) {
                    val x = art.x(on, shown, k, near)
                    val y = art.y(on, shown, k, near)
                    if (x !in 0f..on.width || y !in coveredTop..on.height - coveredBottom) continue
                    taps++
                    if (art.find(on, shown, near, x, y) == shown.tricks[k]) right++
                }
            }
            assertTrue("at $closer times the whole graph $right of $taps", right > taps * .98)
        }
    }
}
