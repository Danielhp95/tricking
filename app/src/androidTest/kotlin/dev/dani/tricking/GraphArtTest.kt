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
        val shown = art.show(lit!!, free)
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

    @Test fun aTapOnANameFindsItsTrick() = state().run {
        val whole = camera!!
        mark("a")
        val marks = art.mark(marks(listOf(TrickCollection("a", "A", 0, listOf("butterfly-twist", "corkscrew", "cheat-900", "raiz"))))!!)
        var names = 0
        val wrong = mutableListOf<String>()
        for (closer in listOf(1f, 2f, 3f)) for (i in graph.tricks.indices) {
            drag(0f, 0f, closer * whole.scale / camera!!.scale, 0f, 0f)
            camera!!.let { drag(it.width / 2 - it.screenX(graph.x[i]), it.height / 2 - it.screenY(graph.y[i]), 1f, 0f, 0f) }
            for (marked in listOf(null, marks)) {
                val on = camera!!
                val own = marked?.tricks?.indexOf(i) ?: -1
                val name = (if (own >= 0) art.nameOnMark(on, marked!!, own) else art.nameOf(i, on, null, 0f, marked)) ?: continue
                names++
                if (art.find(on, null, 0f, (name[0] + name[2]) / 2, (name[1] + name[3]) / 2, marked) != i) wrong += "${graph.tricks[i].name} at $closer"
            }
        }
        assertTrue("$names names", names > 400)
        assertTrue("${wrong.size} of $names: ${wrong.take(20)}", wrong.size <= names / 100) // the dot of another may lie by a name's middle
    }

    @Test fun aTapOnADotFindsItWhereNoNameLiesOverIt() {
        for (picked in listOf(null, "butterfly-twist")) state().run {
            if (picked != null) pick(picked)
            val whole = camera!!.scale
            for (closer in listOf(1f, 1.3f, 2f, 3f)) {
                drag(0f, 0f, closer * whole / camera!!.scale, 0f, 0f)
                var dots = 0
                val wrong = mutableListOf<String>()
                for (i in graph.tricks.indices) {
                    camera!!.let { drag(it.width / 2 - it.screenX(graph.x[i]), it.height / 2 - it.screenY(graph.y[i]), 1f, 0f, 0f) }
                    val on = camera!!
                    val shown = lit?.let { art.show(it, free) }
                    if (shown != null && (i in shown.tricks || i in shown.lit.way)) continue // they gather, and have a test of their own
                    val near = if (shown == null) 0f else gathering(on)
                    val (x, y) = on.screenX(graph.x[i]) to on.screenY(graph.y[i])
                    val names = graph.tricks.indices.mapNotNull { art.nameOf(it, on, shown, near, null) }
                    if (names.any { x in it[0]..it[2] && y in it[1]..it[3] }) continue
                    if (shown != null && (art.onName(on, shown, near, x, y) || near > .1f && y - on.screenY(graph.y[shown.lit.way[0]]) in -shown.up..shown.down)) continue // under its name or its rows
                    dots++
                    if (art.find(on, shown, near, x, y) != i) wrong += graph.tricks[i].name
                }
                assertTrue("at $closer times the whole graph, with $picked picked, ${wrong.size} of $dots: ${wrong.take(20)}", wrong.size <= dots / 25)
            }
        }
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
                val shown = art.show(lit!!, free)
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
