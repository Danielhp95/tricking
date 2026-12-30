package dev.dani.tricking

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.GraphState
import dev.dani.tricking.ui.TrickGraph
import dev.dani.tricking.ui.TrickingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** What the graph makes of touches: it stands alone here, with its state at hand. */
class GraphTouchTest {
    @get:Rule val rule = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val state = GraphState(app.catalogue, app.graph)
    private val picks = mutableListOf<String?>()
    private val opened = mutableListOf<String>()
    private val graph get() = rule.onNodeWithContentDescription("Graph of ${app.catalogue.tricks.size} tricks")
    private val fullTwist get() = app.graph.index.getValue("full-twist").let { Offset(state.camera!!.screenX(app.graph.x[it]), state.camera!!.screenY(app.graph.y[it])) }

    @Before fun show() = rule.setContent { TrickingTheme { TrickGraph(state, Modifier.fillMaxSize(), open = { opened += it.id }) { picks += it } } }

    @Test fun aTapPicksTheDotUnderIt() {
        graph.performTouchInput { click(fullTwist) }
        rule.runOnIdle { assertEquals(listOf("full-twist"), picks) }
    }

    @Test fun aSecondTapOnAPickedTrickLeavesItsPlaceAlone() {
        val before = state.camera
        graph.performTouchInput { doubleClick(fullTwist) }
        rule.runOnIdle {
            assertEquals(listOf("full-twist"), picks)
            assertEquals(before, state.camera)
        }
        graph.performTouchInput { doubleClick(Offset(40f, 40f)) } // beside the graph it zooms
        rule.runOnIdle { assertNotEquals(before!!.scale, state.camera!!.scale) }
    }

    @Test fun aTapOnThePickedNameOpensItsPage() {
        rule.runOnIdle { state.pick("full-twist") }
        for (right in listOf(0f, 40f)) graph.performTouchInput { advanceEventTime(1_000); click(fullTwist + Offset(right * density, 0f)) }
        rule.runOnIdle { assertEquals(listOf("full-twist", "full-twist") to emptyList<String?>(), opened to picks) }
        rule.runOnIdle { state.measure() } // now it is where a way starts
        graph.performTouchInput { click(fullTwist) }
        rule.runOnIdle { assertEquals(2, opened.size) }
    }

    @Test fun aTapOnTheRowUnderThePickedNamePicksThatTrick() {
        val i = app.graph.index.getValue("wackknife")
        rule.runOnIdle { state.pick("wackknife") }
        rule.runOnIdle { state.camera!!.let { state.drag(0f, 0f, 2.2f * state.whole(it) / it.scale, it.screenX(app.graph.x[i]), it.screenY(app.graph.y[i])) } }
        graph.performTouchInput { click(state.camera!!.run { Offset(screenX(app.graph.x[i]) + 45 * density, screenY(app.graph.y[i]) + 20 * density) }) } // its middle is 29 dp under the name's
        rule.runOnIdle { assertEquals(listOf("tornado") to emptyList<String>(), picks to opened) }
    }

    @Test fun aTapOnALinkedTrickPicksItThoughThePickedNameIsNear() {
        val i = app.graph.index.getValue("full-twist")
        rule.runOnIdle { state.pick("full-twist") }
        val camera = state.camera!!
        val dp = rule.density.density
        val (near, at) = (app.graph.next[i].map { it.to } + app.graph.needs[i].map { it.from }).map { it to Offset(camera.screenX(app.graph.x[it]), camera.screenY(app.graph.y[it])) }.minBy { (_, dot) -> (dot - fullTwist).getDistance() }
        assertTrue("close, but not on the picked dot: ${(at - fullTwist).getDistance() / dp} dp", (at - fullTwist).getDistance() / dp in 12f..48f)
        graph.performTouchInput { click(at) }
        rule.runOnIdle { assertEquals(listOf(app.graph.tricks[near].id) to emptyList<String>(), picks to opened) }
    }

    @Test fun aGraphThatIsHeldStillBeforeItIsLetGoStays() {
        rule.runOnIdle { state.drag(0f, 0f, 4f, 500f, 900f) }
        graph.performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(0f, 40f)) }
        }
        val there = rule.runOnIdle { state.camera }
        graph.performTouchInput { advanceEventTime(500); up() }
        rule.runOnIdle { assertEquals(there, state.camera) }
    }

    @Test fun aTouchThatAndroidTakesOverPicksNothing() { // as it does when you swipe back from the edge
        graph.performTouchInput { down(fullTwist); cancel() }
        rule.runOnIdle { assertEquals(emptyList<String?>(), picks) }
    }

    @Test fun aTouchThatStopsTheGraphPicksNothing() {
        rule.runOnIdle { state.drag(0f, 0f, 4f, 500f, 900f) }
        rule.mainClock.autoAdvance = false
        graph.performTouchInput { swipe(center, center + Offset(0f, 400f), 80) }
        rule.mainClock.advanceTimeBy(48)
        val there = state.camera
        rule.mainClock.advanceTimeBy(48)
        assertNotEquals("it runs on", there, state.camera)
        graph.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList<String?>(), picks)
        graph.performTouchInput { click() } // at rest it counts again
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, picks.size)
    }
}
