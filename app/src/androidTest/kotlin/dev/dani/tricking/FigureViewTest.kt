package dev.dani.tricking

import android.graphics.Bitmap
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Tricks in 3D, on their page and on the graph, and what the body wears there, with a made-up movement of 55 frames from tools/made_up.py. */
class FigureViewTest {
    @get:Rule(order = 0) val start = FirstStart(InstrumentationRegistry.getInstrumentation().context.assets)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<TrickingActivity>()
    private val app get() = rule.activity.application as App
    private val twist = "Butterfly Twist in 3D"

    @Test fun itTakesTheClipsPlaceAndGoesFrameByFrame() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        val n = frame()
        tap("Frame forward")
        assertEquals((n + 1) % 55, frame())
        rule.onNodeWithContentDescription(twist).performTouchInput { click(Offset(width * .1f, height / 2f)) }
        assertEquals(n, frame())
        rule.onNodeWithContentDescription(twist).performTouchInput { click(Offset(width * .9f, height * .8f)) }
        assertEquals((n + 1) % 55, frame())
        rule.onNodeWithText("Clip").performClick()
        waitFor("Paused", "Butterfly Twist clip")
        rule.onNodeWithContentDescription(twist).assertDoesNotExist()
    }

    @Test fun itPlaysAndAHeldSideGoesOn() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        val from = frame()
        val before = System.nanoTime()
        tap(twist)
        waitFor("Playing")
        val begun = System.nanoTime()
        Thread.sleep(600) // it plays by the screen's own clock
        val stopping = System.nanoTime()
        tap(twist)
        waitFor("Paused")
        val gone = (frame() - from).mod(55) // of 30 a second
        assertTrue("$gone in ${(stopping - begun) / 1e9} to ${(System.nanoTime() - before) / 1e9} seconds", gone >= (stopping - begun) / 1e9 * 30 - 3 && gone <= (System.nanoTime() - before) / 1e9 * 30 + 1)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription(twist).performTouchInput { down(Offset(width * .9f, height / 2f)) }
        rule.mainClock.advanceTimeBy(600)
        val held = frame()
        rule.mainClock.advanceTimeBy(800)
        assertTrue("$held, then ${frame()}", (frame() - held).mod(55) in 5..11)
        rule.onNodeWithContentDescription(twist).performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        val left = frame()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(left, frame())
    }

    @Test fun aFingerTurnsItAndThePageStaysWhereItIs() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        val top = rule.onNodeWithContentDescription(twist).fetchSemanticsNode().positionInRoot
        val n = frame()
        val seen = mutableListOf(drawn())
        for (way in listOf<TouchInjectionScope.() -> Unit>(
            { swipe(center, center + Offset(250f, 0f), 200) }, // around it
            { swipe(center, center + Offset(0f, 250f), 200) }, // over it, which would scroll the page anywhere else
            { pinch(center - Offset(60f, 0f), center - Offset(200f, 0f), center + Offset(60f, 0f), center + Offset(200f, 0f), 200) }, // closer
        )) {
            rule.onNodeWithContentDescription(twist).performTouchInput(way)
            val now = drawn()
            assertTrue("nothing turned", now.differsFrom(seen.last()) > .01f)
            seen += now
        }
        assertEquals(top, rule.onNodeWithContentDescription(twist).fetchSemanticsNode().positionInRoot)
        waitFor("Paused")
        assertEquals("a turn is no tap", n, frame())
        assertNotEquals(Look().around, app.figures.look.around)
        assertEquals("the next trick is seen whole", 1f, app.figures.look.close)
    }

    @Test fun theNextTrickOpensLikeThisOne() {
        openTwist()
        rule.onNode(hasText("Butterfly Kick") and hasClickAction()).performClick()
        waitFor("Playing", "Butterfly Kick in 3D")
        assertEquals("no clip is fetched for it", 0, reels())
        rule.onNodeWithText("Clip").performClick()
        waitFor("Playing", "Butterfly Kick clip")
        back()
        waitFor("Playing") // as it was left
        back()
        open("Butterfly Twist")
        waitFor("Playing", "Butterfly Twist clip")
    }

    @Test fun fullScreenKeepsTheMomentAndTheSide() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        rule.onNodeWithContentDescription(twist).performTouchInput { swipe(center, center + Offset(250f, 0f), 200) }
        val n = frame()
        val look = app.figures.look
        tap("Full screen")
        rule.onNodeWithContentDescription("Leave full screen").assertIsDisplayed()
        assertEquals(n, frame())
        assertTrue(drawn().run { height > width })
        tap("Leave full screen")
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().size == 1 }
        waitFor("Paused")
        assertEquals(n, frame())
        assertEquals(look, app.figures.look)
    }

    @Test fun itIsStillThereAfterLeavingTheApp() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        val before = drawn()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(300)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("Paused")
        assertTrue(drawn().differsFrom(before) < .001f)
    }

    @Test fun pickingATrickOnTheGraphShowsIt() {
        openTwist()
        tap("See in graph")
        waitFor("Playing")
        drawn(playing = true)
        tap(twist)
        waitFor("Paused")
        rule.onNodeWithContentDescription("Graph of ${app.catalogue.tricks.size} tricks").assert(hasStateDescription("Butterfly Twist")) // the tap stayed on the card
        rule.onNodeWithContentDescription("Find a trick").performTextReplacement("Butterfly Kick")
        rule.onAllNodes(hasText("Butterfly Kick") and hasClickAction() and !hasSetTextAction())[0].performClick()
        waitFor("Playing", "Butterfly Kick in 3D")
        drawn(playing = true)
        rule.onNodeWithText("No 3D yet").assertDoesNotExist()
        rule.onNodeWithText("Way to another trick").performClick()
        rule.onNodeWithContentDescription("Butterfly Kick in 3D").assertDoesNotExist()
    }

    @Test fun aTrickWithoutAFigureSaysSoOnTheGraph() {
        open("Corkscrew")
        tap("See in graph")
        rule.onNodeWithText("No 3D yet").assertIsDisplayed()
        rule.onNodeWithText("Way to another trick").assertIsDisplayed()
    }

    @Test fun aMovementThatCannotBeReadSaysSo() { // Raiz has some text in its place
        open("Raiz")
        rule.onNodeWithText("3D").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("This phone can't show it in 3D.")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Clip").performClick()
        waitFor("Playing", "Raiz clip")
        back()
        openTwist() // and the others are there as ever
    }

    @Test fun theOutfitChosenInSettingsIsWornInEveryTrick() {
        openTwist()
        tap(twist)
        waitFor("Paused")
        val before = drawn()
        back()
        rule.onNodeWithContentDescription("Settings").assertDoesNotExist() // there is a search, which can be cleared
        tap("Clear")
        tap("Settings")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Tank")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Tank").assertIsSelected()
        rule.onNodeWithText("Wukong").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithText("Tank").assertIsNotSelected()
        assertEquals("Wukong", start.again().outfit) // also when the app is opened the next time
        back()
        open("Butterfly Twist")
        waitFor("Playing")
        tap(twist)
        waitFor("Paused")
        while (frame() != 0) tap("Frame forward")
        val monkey = drawn()
        rule.runOnUiThread { app.figures.wear(Outfit("Tank", 0, IntArray(0), IntArray(0))) }
        val tank = drawn()
        assertTrue("both look the same", monkey.differsFrom(tank) > .005f)
        assertTrue(before.width == monkey.width)
    }

    @Test fun everyOutfitIsShownAndNoTwoAreAlike() {
        tap("Settings")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Tank")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(2_000)
        val all = rule.runOnUiThread { rule.activity.window.decorView.pictures().mapNotNull { it.bitmap } }
        assertTrue("${all.size} pictures", all.size >= 6)
        all.forEachIndexed { k, one ->
            assertTrue("no body in $k", one.body() > .02f)
            all.drop(k + 1).forEach { assertTrue("$k has a double", one.differsFrom(it) > .01f) }
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assert(what: androidx.compose.ui.test.SemanticsMatcher) = assertTrue(what.matches(fetchSemanticsNode()))
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun tap(name: String) = rule.onNodeWithContentDescription(name).performClick()
    private fun open(trick: String) {
        rule.onNodeWithContentDescription("Search tricks").performTextReplacement(trick)
        rule.onAllNodes(hasText(trick) and hasClickAction() and !hasSetTextAction())[0].performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(isHeading() and hasText(trick)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun openTwist() {
        open("Butterfly Twist")
        rule.onNodeWithText("3D").performClick()
        waitFor("Playing")
        drawn(playing = true)
    }

    private fun waitFor(state: String, what: String = twist) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(what) and hasStateDescription(state)).fetchSemanticsNodes().size == 1 }

    /** The frame that the line says, from 0. */
    private fun frame() = rule.onNodeWithContentDescription("Frame").fetchSemanticsNode().config[SemanticsProperties.StateDescription].substringBefore(" of 55").toInt() - 1

    private fun View.pictures(): List<TextureView> = if (this is TextureView) listOf(this) else (this as? ViewGroup)?.children?.flatMap { it.pictures() }?.toList().orEmpty()

    /** What is drawn: a body, with the page's own colour around it. If it isn't [playing], then once that no longer changes. */
    private fun drawn(playing: Boolean = false): Bitmap {
        var last: Bitmap? = null
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(50)
            val now = rule.runOnUiThread { rule.activity.window.decorView.pictures().lastOrNull()?.takeIf { it.isAvailable }?.bitmap }
            if (now != null && (playing || last?.sameAs(now) == true) && now.body() > .01f) return now
            last = now
        }
        throw AssertionError("no body is drawn")
    }

    private fun Bitmap.share(of: (Int, Int) -> Boolean): Float {
        var n = 0
        for (x in 0 until width step 6) for (y in 0 until height step 6) if (of(x, y)) n++
        return n / (width / 6f * height / 6f)
    }
    private fun light(color: Int) = android.graphics.Color.luminance(color)
    private fun Bitmap.body() = share { x, y -> kotlin.math.abs(light(getPixel(x, y)) - light(getPixel(3, 3))) > .15f }
    private fun Bitmap.differsFrom(other: Bitmap) = share { x, y -> kotlin.math.abs(light(getPixel(x, y)) - light(other.getPixel(x, y))) > .1f }
}
