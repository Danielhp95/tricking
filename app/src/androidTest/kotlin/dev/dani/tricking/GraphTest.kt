package dev.dani.tricking

import android.content.pm.ActivityInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.GraphData
import dev.dani.tricking.ui.GraphState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Two tricks are there in 3D, both made up, and the others are not. */
class GraphTest {
    @get:Rule(order = 0) val start = FirstStart(InstrumentationRegistry.getInstrumentation().context.assets)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<TrickingActivity>()
    private val app get() = rule.activity.application as App
    private val whole get() = "Graph of ${app.catalogue.tricks.size} tricks"
    private val graph get() = rule.onNodeWithContentDescription(whole)

    @After fun standUpAgain() = rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun onPage(name: String) = rule.onNode(isHeading() and hasText(name)).assertIsDisplayed()
    private fun find(text: String, name: String, field: String = "Find a trick") {
        rule.onNodeWithContentDescription(field).performTextReplacement(text)
        rule.onAllNodes(hasText(name) and hasClickAction() and !hasSetTextAction())[0].performClick()
    }
    private fun assertPicked(name: String) = rule.waitUntil(5_000) {
        rule.onAllNodes(hasContentDescription(whole) and hasStateDescription(name)).fetchSemanticsNodes().size == 1
    }
    private fun openGraph() {
        rule.onNodeWithText("Graph").performClick()
        graph.assertIsDisplayed()
        assertPicked("Nothing picked")
    }

    /** As a screen reader does it. GraphTouchTest taps the name itself. */
    private fun openPicked(name: String) {
        val open = graph.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Open $name" }
        rule.runOnUiThread { open.action() }
    }

    /** What the card says of the Butterfly Twist, in two boxes. */
    private val counts get() = listOf("1\nprerequisite", "${app.catalogue.run { followUps(byId.getValue("butterfly-twist")).size }}\nfollow-ups")

    @Test fun aTrickIsFoundOnTheGraphAndOpened() {
        openGraph()
        find("b twist", "Butterfly Twist")
        assertPicked("Butterfly Twist")
        for (text in counts) rule.onNodeWithText(text).assertIsDisplayed()
        openPicked("Butterfly Twist")
        onPage("Butterfly Twist")
        back()
        assertPicked("Butterfly Twist") // as it was left
        back()
        assertPicked("Nothing picked")
        rule.onNodeWithText("Way to another trick").assertDoesNotExist()
        back()
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed() // the list of tricks
    }

    @Test fun theBestMatchStaysOnTopWhileTyping() {
        openGraph()
        for (letter in "butterfly twist") rule.onNodeWithContentDescription("Find a trick").performTextInput(letter.toString())
        rule.onNode(hasText("Butterfly Twist") and hasClickAction() and !hasSetTextAction()).assertIsDisplayed()
    }

    @Test fun seeInGraphShowsWhereATrickIsAndBackReturns() {
        find("b twist", "Butterfly Twist", "Search tricks")
        rule.onNodeWithContentDescription("See in graph").performClick()
        assertPicked("Butterfly Twist")
        find("cork", "Corkscrew") // looking on from there
        assertPicked("Corkscrew")
        back()
        onPage("Butterfly Twist")
        rule.onNodeWithContentDescription("See in graph").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        onPage("Butterfly Twist")
    }

    @Test fun theWayBetweenTwoTricks() {
        val way = app.catalogue.links.way("butterfly-twist", "full-twist")!!
        openGraph()
        find("b twist", "Butterfly Twist")
        rule.onNodeWithText("Way to another trick").performClick()
        rule.onNodeWithText("Way from Butterfly Twist: tap another trick, or find it by name.").assertIsDisplayed()
        find("full twist", "Full Twist", "Way to which trick?")
        val steps = rule.onNode(hasText("→", substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("").removePrefix("${way.size - 1} steps: ")
        assertEquals(way.map { app.catalogue.byId.getValue(it).name }, steps.replace('\u00A0', ' ').replace('\u2011', '-').split(" → ", " ← "))
        back()
        rule.onNodeWithText("Way to another trick").assertIsDisplayed()
        assertPicked("Butterfly Twist")
    }

    @Test fun aTapPicksADotAndTheWholeGraphComesBack() {
        openGraph()
        val size = graph.fetchSemanticsNode().size
        val field = rule.onNodeWithContentDescription("Find a trick").fetchSemanticsNode().boundsInRoot
        val density = rule.density.density
        // where the dot has to be on the whole graph, under the search field
        val where = GraphState(app.catalogue, app.graph).apply {
            size(size.width.toFloat(), size.height.toFloat(), closest = 1.7f * density, edge = 30 * density)
            coveredTop = field.bottom - graph.fetchSemanticsNode().boundsInRoot.top + 20 * density
        }.camera!!
        val dot = app.graph.index.getValue("full-twist")
        graph.performTouchInput { down(Offset(where.screenX(app.graph.x[dot]), where.screenY(app.graph.y[dot]))); up() }
        assertPicked("Full Twist")
        rule.onNodeWithText("Zoom out").performClick()
        assertPicked("Full Twist")
        rule.onNodeWithText("Graph").performClick() // the open tab: as at the start
        assertPicked("Nothing picked")
    }

    @Test fun whatLiesOverTheGraphKeepsItsTaps() {
        openGraph()
        find("b twist", "Butterfly Twist")
        assertPicked("Butterfly Twist")
        for (text in counts) {
            rule.onNodeWithText(text).performTouchInput { click() }
            rule.waitForIdle()
            assertPicked("Butterfly Twist")
        }
        val field = rule.onNodeWithContentDescription("Find a trick")
        field.performTouchInput { click(Offset(-20.dp.toPx(), centerY)) } // the magnifier
        field.assertIsFocused()
        assertPicked("Butterfly Twist")
        field.performTextReplacement("zzzz")
        rule.onNodeWithText("No match for “zzzz”").performTouchInput { click(center + Offset(0f, 200.dp.toPx())) }
        rule.onNodeWithText("No match for “zzzz”").assertIsDisplayed()
        assertPicked("Butterfly Twist")
    }

    @Test fun besideTheTagTheGraphMoves() {
        openGraph()
        val without = app.catalogue.tricks.first { it !in app.figures && it.name.length < 24 }
        find(without.name, without.name)
        assertPicked(without.name)
        val tag = rule.onNodeWithText("No 3D yet").fetchSemanticsNode().boundsInRoot
        val top = graph.fetchSemanticsNode().boundsInRoot.top
        fun picture() = rule.onRoot().captureToImage().toPixelMap().let { all -> List(all.height / 4) { all[(tag.left / 2).toInt(), it * 4] } }
        rule.waitForIdle()
        val before = picture()
        graph.performTouchInput { down(Offset(tag.left / 2, tag.center.y - top)); repeat(6) { moveBy(Offset(0f, -60f)) }; advanceEventTime(200); up() }
        rule.waitForIdle()
        assertNotEquals("the graph has moved", before, picture())
        assertPicked(without.name)
    }

    @Test fun twoFingersZoomAndOneMoves() {
        openGraph()
        rule.onNodeWithText("Zoom out").assertDoesNotExist()
        graph.performTouchInput { pinch(center - Offset(60f, 0f), center - Offset(300f, 0f), center + Offset(60f, 0f), center + Offset(300f, 0f)) }
        rule.onNodeWithText("Zoom out").assertIsDisplayed()
        graph.performTouchInput { down(center); repeat(5) { moveBy(Offset(60f, 60f)) }; up() }
        assertPicked("Nothing picked") // a finger that moves doesn't pick
        rule.onNodeWithText("Zoom out").performClick()
        rule.onNodeWithText("Zoom out").assertDoesNotExist()
    }

    @Test fun collectionsAreHighlightedOnTheGraph() {
        rule.runOnUiThread { app.collections.run { add("Test one", 3, "butterfly-twist"); add("Test two", 5, "corkscrew") } }
        try {
            openGraph()
            rule.onNodeWithText("Test one").assertDoesNotExist()
            rule.onNodeWithContentDescription("Highlight collections").performClick()
            rule.onNodeWithText("+ Follow-ups").assertDoesNotExist()
            rule.onNodeWithText("Test one").performClick().assertIsOn()
            rule.onNodeWithText("+ Follow-ups").performClick().assertIsOn()
            rule.onNodeWithText("Test two").assertIsOff()
            find("full twist", "Full Twist")
            rule.onNodeWithText("Test one").assertDoesNotExist() // the picked trick's card is there
            back()
            rule.onNodeWithText("Test one").assertIsOn()
            back()
            rule.onNodeWithText("Test one").assertDoesNotExist()
            rule.onNodeWithContentDescription("Highlight collections").performClick()
            rule.onNodeWithText("Test one").performClick().assertIsOff()
        } finally {
            rule.runOnUiThread { app.collections.run { all.value.filter { it.name.startsWith("Test ") }.forEach { remove(it.id) } } }
        }
    }

    @Test fun whatIsPickedStaysWhenThePhoneIsTurned() {
        openGraph()
        find("b twist", "Butterfly Twist")
        assertPicked("Butterfly Twist")
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(8_000) { graph.fetchSemanticsNode().size.run { width > height } }
        assertPicked("Butterfly Twist")
        for (text in counts) rule.onNodeWithText(text).assertIsDisplayed()
        assertTrue(GraphData(app.catalogue, wide = true).run { right - left > bottom - top })
    }
}
