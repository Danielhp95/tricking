package dev.dani.tricking

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** What the graph makes of touches: it stands alone here, with its state at hand. */
class GraphTouchTest {
    @get:Rule val rule = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val state = GraphState(app.catalogue, app.graph)
    private val picks = mutableListOf<String?>()
    private val graph get() = rule.onNodeWithContentDescription("Graph of 568 tricks")
    private val fullTwist get() = app.graph.index.getValue("full-twist").let { Offset(state.camera!!.screenX(app.graph.x[it]), state.camera!!.screenY(app.graph.y[it])) }

    @Before fun show() = rule.setContent { TrickingTheme { TrickGraph(state, Modifier.fillMaxSize()) { picks += it } } }

    @Test fun aTapPicksTheDotUnderIt() {
        graph.performTouchInput { click(fullTwist) }
        rule.runOnIdle { assertEquals(listOf("full-twist"), picks) }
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
