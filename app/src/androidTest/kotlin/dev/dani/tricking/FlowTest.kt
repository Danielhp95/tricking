package dev.dani.tricking

import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FlowTest {
    @get:Rule(order = 0) val start = FirstStart()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<TrickingActivity>()
    private val app get() = rule.activity.application as App
    private val twist get() = app.catalogue.byId.getValue("butterfly-twist")
    private val stored get() = GreenlightStore(File(app.filesDir, "greenlights.json")).edits.value

    @Before @After fun forgetEdits() = app.greenlights.edits.value.keys.forEach { app.greenlights.save(it, emptyList(), emptyList()) }
    @After fun standUpAgain() = rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    private fun type(text: String) = rule.onNodeWithContentDescription("Search tricks").performTextReplacement(text)
    private fun onPage(name: String) = rule.onNode(isHeading() and hasText(name)).assertIsDisplayed()
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun tapResult(name: String) = rule.onAllNodes(hasText(name) and hasClickAction() and !hasSetTextAction())[0].performClick()
    private fun tapLink(name: String) = rule.onAllNodes(hasText(name) and hasClickAction())[0].performScrollTo().performClick()
    /** With the back key, as the phone does it: the app must leave that key to the keyboard. */
    private fun closeKeyboard() {
        waitForKeyboard()
        Thread.sleep(300) // it doesn't hear the key while it still comes in
        rule.waitForIdle() // and until here the page hasn't heard of it, for in a test no time goes by while one sleeps
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitForKeyboard(false)
        rule.onNodeWithContentDescription("Clear").assertIsDisplayed() // and the search is still there
    }
    private fun turn() {
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(8_000) { rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size.run { width > height } }
    }
    private fun waitForKeyboard(open: Boolean = true) = rule.waitUntil(5_000) {
        WindowInsetsCompat.toWindowInsetsCompat(rule.activity.window.decorView.rootWindowInsets).isVisible(WindowInsetsCompat.Type.ime()) == open
    }
    private fun openTwist() {
        type("b twist")
        rule.onAllNodes(hasText("Butterfly Twist", substring = true) and hasClickAction())[0].assertTextContains("Butterfly Twist").performClick()
        onPage("Butterfly Twist")
    }
    private fun editTwist() {
        openTwist()
        rule.onNodeWithText("Edit").performScrollTo().performClick()
        rule.onNodeWithText("Add").assertExists()
    }
    private fun field(i: Int) = rule.onAllNodesWithContentDescription("Greenlight")[i]
    private fun fields() = rule.onAllNodesWithContentDescription("Greenlight").fetchSemanticsNodes()
        .map { it.config.getOrNull(SemanticsProperties.EditableText)?.text }

    @Test fun bTwistOpensButterflyTwistWithItsGreenlights() {
        openTwist()
        assertTrue(twist.greenlights.size >= 3)
        for (cue in twist.greenlights) rule.onNodeWithText(cue).performScrollTo().assertIsDisplayed()
    }

    @Test fun prerequisitesLeadOnAndBackReturns() {
        openTwist()
        tapLink("Butterfly Kick")
        onPage("Butterfly Kick")
        back()
        onPage("Butterfly Twist")
        back()
        rule.onNodeWithContentDescription("Search tricks").assertTextContains("b twist")
    }

    @Test fun followUpsLeadOnAndBackReturnsToThem() {
        openTwist()
        rule.onNodeWithText("Leads to").assertExists()
        for (next in app.catalogue.followUps(twist)) rule.onNode(hasText(next.name) and hasClickAction()).assertExists()
        tapLink("Butterfly Twist Round")
        onPage("Butterfly Twist Round")
        rule.onNodeWithText("Needs").assertIsDisplayed()
        rule.onNode(hasText("Butterfly Twist") and hasClickAction()).assertIsDisplayed()
        back()
        rule.onNode(isHeading() and hasText("Butterfly Twist")).assertExists()
        rule.onNode(hasText("Butterfly Twist Round") and hasClickAction()).assertIsDisplayed() // where you were, far down the page
    }

    @Test fun aVariationsGreenlightsLinkToTheTrickItVaries() = assertLinks("Like ", app.catalogue.byId.getValue(borrower.base!!), ", but:")

    @Test fun borrowedTutorialsLinkToTheTrickTheyAreFor(): Unit = app.catalogue.taught(borrower)!!.let { taught ->
        type(borrower.name)
        tapResult(borrower.name)
        rule.onNode(isHeading() and hasText("Tutorials for ${taught.name}")).performScrollTo().assertTouchHeightIsEqualTo(48.dp).performClick()
        onPage(taught.name)
        rule.onNode(isHeading() and hasText("Tutorials")).assertExists()
    }.let {}

    /** A trick that varies one and shows the tutorials of another. */
    private val borrower get() = app.catalogue.run { tricks.first { it.base != null && taught(it) !in listOf(null, it, byId[it.base]) } }

    /** The page of [borrower] has a line with the name of the trick [to]. The name alone looks like a link, and a tap leads there. */
    private fun assertLinks(before: String, to: Trick, after: String = "") {
        type(borrower.name)
        tapResult(borrower.name)
        val line = rule.onNodeWithText(before + to.name + after).performScrollTo().assertTouchHeightIsEqualTo(48.dp)
        val text = look(line)
        val link = text.text.spanStyles.single()
        assertEquals(to.name, text.text.substring(link.start, link.end))
        assertEquals("set apart by its colour alone", null, link.item.textDecoration)
        val button = look(rule.onNodeWithText("Edit")).style.color
        assertTrue("more colourful than a button", colourful(link.item.color) > colourful(button) + .15f)
        line.performClick()
        onPage(to.name)
        back()
        line.assertIsDisplayed()
    }

    private fun colourful(color: Color) = color.run { maxOf(red, green, blue) - minOf(red, green, blue) }

    private fun look(text: SemanticsNodeInteraction) =
        mutableListOf<TextLayoutResult>().also { found -> text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) } }.single().layoutInput

    @Test fun aPageLeavesOutWhatTheTrickLacks() {
        openTwist()
        rule.onNodeWithText("Leads to").assertExists()
        back()
        val bare = app.catalogue.tricks.firstOrNull { it.about.isEmpty() && app.catalogue.followUps(it).isEmpty() } ?: return
        type(bare.name)
        tapResult(bare.name)
        onPage(bare.name)
        rule.onNodeWithText("Leads to").assertDoesNotExist()
        rule.onNode(hasText("")).assertDoesNotExist() // nor a gap where the description would be
    }

    @Test fun aLongChainOfPrerequisitesComesBackPageByPage() {
        val chain = generateSequence(app.catalogue.byId.getValue("double-butterfly-twist-snapu")) { t -> t.needs.firstNotNullOfOrNull { app.catalogue.byId[it.id] } }.toList()
        assertTrue("$chain", chain.size >= 4)
        type(chain.first().name)
        tapResult(chain.first().name)
        for ((_, next) in chain.zipWithNext()) tapLink(next.name).also { onPage(next.name) }
        for (trick in chain.dropLast(1).reversed()) {
            back()
            onPage(trick.name)
            if (trick.clip != null) waitForClip("${trick.name} clip", "Playing")
        }
    }

    @Test fun theMagnifierBringsTheKeyboardBack() {
        type("cork")
        closeKeyboard()
        rule.onNodeWithContentDescription("Search tricks").performTouchInput { click(Offset(-20.dp.toPx(), centerY)) }
        waitForKeyboard()
    }

    @Test fun aCategoryNarrowsTheList() {
        rule.onNodeWithContentDescription("Inside Tricks").performClick()
        rule.onNode(isHeading() and hasText("Butterfly")).assertIsDisplayed()
        rule.onNodeWithText("Butterfly Kick").assertIsDisplayed()
        rule.onNodeWithText("Pop Tornado").assertDoesNotExist()
        rule.onNodeWithContentDescription("Inside Tricks").performClick() // again: everything
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed()
    }

    @Test fun aSearchThatOnlyMatchesElsewhereOffersEverywhere() {
        rule.onNodeWithContentDescription("Inside Tricks").performClick()
        type("cork")
        rule.onNodeWithText("No match for “cork” in Inside Tricks").assertIsDisplayed()
        rule.onNodeWithText("Search all categories").performClick()
        rule.onAllNodes(hasText("Corkscrew") and hasClickAction())[0].assertIsDisplayed()
    }

    @Test fun aSearchWithNoMatchSaysSo() {
        type("zzzqqq")
        rule.onNodeWithText("No match for “zzzqqq”").assertIsDisplayed()
        rule.onNodeWithText("Search all categories").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed()
    }

    @Test fun aLongSearchWithNoMatchIsShownWholeOrVisiblyCut() {
        val long = List(4) { "zzzqqq xxxjjj" }.joinToString(" ") // longer than any name
        for (field in listOf("Search tricks", "Search terms")) {
            if (field == "Search terms") rule.onNodeWithText("Glossary").performClick()
            val search = rule.onNodeWithContentDescription(field)
            search.performTextReplacement(long)
            rule.onNodeWithText("No match for “$long”").assertIsDisplayed()
            search.performTextReplacement("$long $long")
            rule.onNodeWithText("No match for “$long", substring = true).assertTextContains("…”", substring = true)
            search.performTextClearance()
            search.performImeAction() // the keyboard covers the tabs
        }
    }

    @Test fun resultsAreNamesAlone() {
        type("cork")
        rule.onAllNodesWithText("Backward").assertCountEquals(1) // the category to choose
    }

    @Test fun resultsStartAtTheTopAfterScrolling() {
        type("cork")
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performTouchInput { down(center); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(0f, -150f)) }; up() }
        type("b twist")
        rule.onAllNodes(hasText("Butterfly Twist") and hasClickAction())[0].assertIsDisplayed()
    }

    @Test fun resultsShowAboveTheKeyboardOnItsSide() {
        turn()
        type("cork")
        waitForKeyboard()
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Inside Tricks").fetchSemanticsNodes().isEmpty() } // the categories make room a frame later
        rule.onAllNodes(hasText("Corkscrew") and hasClickAction() and !hasSetTextAction())[0].assertInSight()
        closeKeyboard()
        rule.onNodeWithContentDescription("Inside Tricks").assertIsDisplayed()
    }

    @Test fun backClearsTheSearchAndTheCategoryBeforeItLeaves() {
        rule.onNodeWithContentDescription("Inside Tricks").performClick()
        type("b twist")
        closeKeyboard()
        back()
        rule.onNodeWithContentDescription("Clear").assertDoesNotExist()
        rule.onNodeWithText("Butterfly Kick").assertIsDisplayed() // still in Inside Tricks
        back()
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed()
        assertTrue(!rule.activity.isFinishing)
    }

    @Test fun tappingTheOpenTabGoesBackToTheTop() {
        val list = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        list.performScrollToIndex(300)
        rule.onNodeWithText("Pop Tornado").assertDoesNotExist()
        rule.onNodeWithText("Tricks").performClick()
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed()
    }

    @Test fun anEditStaysAfterBackAndAfterReopening() {
        editTwist()
        field(0).performTextReplacement("Chest lower than low")
        back()
        rule.onNodeWithText("Chest lower than low").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("Chest lower than low") + twist.greenlights.drop(1), stored["butterfly-twist"])
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText("Chest lower than low").performScrollTo().assertIsDisplayed()
    }

    @Test fun textTypedJustBeforeTheAppIsClosedIsKept() {
        editTwist()
        rule.onNodeWithText("Add").performScrollTo().performClick()
        field(twist.greenlights.size).performTextInput("Snap the hips")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(twist.greenlights + "Snap the hips", stored["butterfly-twist"])
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    @Test fun textIsKeptWhileStillTyping() { // so an update, a crash or an empty battery loses nothing
        editTwist()
        field(0).performTextReplacement("Chest lower than low")
        rule.waitUntil(3_000) { stored["butterfly-twist"]?.first() == "Chest lower than low" }
    }

    @Test fun aLongGreenlightStaysAboveTheKeyboardWhileTyping() {
        editTwist()
        repeat(10) { rule.onNodeWithText("Add").performScrollTo().performClick() }
        waitForKeyboard()
        val last = field(fields().size - 1)
        for (word in "Snap the hips open and look back over the shoulder until both of the feet are down".split(' ')) {
            last.performTextInput("$word ")
            last.assertInSight()
        }
    }

    @Test fun greenlightsCanBeRemovedAndResetAndTheResetUndone() {
        editTwist()
        val draft = twist.greenlights
        rule.onNodeWithText("Reset").assertDoesNotExist()
        rule.onNodeWithContentDescription("Move “${draft[0]}”").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("Remove “${draft[0]}”").assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(draft.drop(1), fields())
        rule.onNodeWithText("Reset").performClick()
        assertEquals(draft, fields())
        rule.onNodeWithText("Undo").performClick()
        assertEquals(draft.drop(1), fields())
        rule.onNodeWithText("Reset").performClick()
        back()
        onPage("Butterfly Twist")
        assertEquals(null, stored["butterfly-twist"])
    }

    @Test fun yourOwnGreenlightsComeBackAfterAResetAndOneMoreLetter() {
        editTwist()
        field(0).performTextReplacement("Mine")
        val mine = fields()
        rule.onNodeWithText("Reset").performClick()
        field(1).performTextInput("x")
        rule.onNodeWithText("Undo").performClick()
        assertEquals(mine, fields())
        rule.waitUntil(3_000) { stored["butterfly-twist"] == mine }
    }

    @Test fun aRemovedGreenlightComesBackWhereItWas() {
        editTwist()
        rule.onNodeWithContentDescription("Remove “${twist.greenlights[1]}”").performClick()
        field(0).performTextReplacement("Mine") // what is typed since then stays
        rule.onNodeWithText("Add").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Remove “”").performClick() // nothing to bring back there
        rule.onNodeWithText("Undo").performClick()
        assertEquals(listOf("Mine") + twist.greenlights.drop(1), fields())
        rule.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun aRemovedGreenlightComesBackEvenAfterTheAppWasEnded() {
        editTwist()
        rule.onNodeWithContentDescription("Remove “${twist.greenlights[1]}”").performClick()
        rule.activityRule.scenario.recreate()
        assertEquals(twist.greenlights - twist.greenlights[1], fields())
        rule.onNodeWithText("Undo").performClick()
        assertEquals(twist.greenlights, fields())
    }

    @Test fun aLineThatIsRemovedWhileAnotherFingerDragsItIsGone() {
        editTwist()
        val (a, b, c) = twist.greenlights
        val handle = rule.onNodeWithContentDescription("Move “$a”")
        val remove = rule.onNodeWithContentDescription("Remove “$a”").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        handle.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, 8f)) }
        }
        rule.mainClock.autoAdvance = false // its row is still there
        rule.runOnUiThread { remove() }
        handle.performTouchInput {
            repeat(4) { moveBy(Offset(0f, height.toFloat()), delayMillis = 0) }
            up()
        }
        rule.mainClock.autoAdvance = true
        assertEquals(listOf(b, c), fields().take(2))
        rule.onNodeWithText("Undo").performClick()
        assertEquals(twist.greenlights, fields())
    }

    /** The second of two quick taps can come before the line has left the screen. */
    @Test fun aSecondTapOnARemovedGreenlightDoesNothing() {
        editTwist()
        val remove = rule.onNodeWithContentDescription("Remove “${twist.greenlights[1]}”").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { remove(); remove() }
        rule.onNodeWithText("Undo").performClick()
        assertEquals(twist.greenlights, fields())
    }

    @Test fun nextGoesToTheNextLineEveryTime() {
        editTwist()
        repeat(2) {
            field(0).performClick()
            field(0).performImeAction()
            field(1).assertIsFocused()
        }
    }

    @Test fun greenlightsCanBeDraggedIntoAnotherOrder() {
        editTwist()
        val (a, b, c) = twist.greenlights
        rule.onNodeWithContentDescription("Move “$a”").performTouchInput {
            down(center)
            repeat(30) { moveBy(Offset(0f, height * 1.35f / 30)) }
            up()
        }
        assertEquals(listOf(b, a, c), fields().take(3))
        back()
        assertEquals(listOf(b, a, c), stored.getValue("butterfly-twist").take(3))
    }

    @Test fun theClipPlaysAndPauses() {
        openTwist()
        waitForClip("Butterfly Twist clip", "Playing")
        rule.onNodeWithContentDescription("Butterfly Twist clip").performClick()
        waitForClip("Butterfly Twist clip", "Paused")
        rule.onNodeWithContentDescription("Butterfly Twist clip").performClick()
        waitForClip("Butterfly Twist clip", "Playing")
    }

    /** With the app's own clip, which is longer in coming than a test's. */
    @Test fun theClipAndTheTrickIn3DTakeTurnsWhileTheyPlay() {
        if (twist !in app.figures) return // whoever has only the code has none
        openTwist()
        waitForClip("Butterfly Twist clip", "Playing")
        repeat(3) {
            rule.onNodeWithText("3D").performClick()
            waitForClip("Butterfly Twist in 3D", "Playing")
            Thread.sleep(400L * it)
            rule.onNodeWithText("Clip").performClick()
            waitForClip("Butterfly Twist clip", "Playing")
        }
    }

    @Test fun aTrickWithoutAClipSaysSo() {
        val none = app.catalogue.tricks.firstOrNull { it.clip == null && it !in app.figures } ?: return // every trick has one by now
        type(none.name)
        tapResult(none.name)
        rule.onNodeWithText("Loopkicks has no working clip for this trick.").assertIsDisplayed()
    }

    @Test fun tutorialsOpenOutsideTheApp() {
        openTwist()
        assertEquals("https://www.youtube.com/watch?v=${twist.tutorials[0].id}", linkOf(twist.tutorials[0].title))
    }

    @Test fun withoutTutorialsThePageHasNoSuchPart() {
        val none = app.catalogue.tricks.first { app.catalogue.taught(it) == null }
        type(none.name)
        tapResult(none.name)
        rule.onNodeWithText("Greenlights").assertExists()
        rule.onNode(hasText("Tutorials", substring = true)).assertDoesNotExist()
    }

    @Test fun thePageSaysWhatTheSiteSaysAndEndsWithTheWayThere() {
        openTwist()
        rule.onNodeWithText(twist.about).assertIsDisplayed()
        val link = rule.onNodeWithText("From Loopkicks").performScrollTo().assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp).getUnclippedBoundsInRoot()
        val last = rule.onNode(hasText(app.catalogue.followUps(twist).last().name) and hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue("$last, $link", last.bottom <= link.top)
        assertEquals("https://www.loopkickstricking.com/tricks/butterfly-twist", linkOf("From Loopkicks"))
        onPage("Butterfly Twist") // the name stays in the bar
    }

    @Test fun holdingTheLinkToTheSiteCopiesIt() {
        openTwist()
        rule.onNodeWithText("From Loopkicks").performScrollTo().performTouchInput { longClick() }
        val copied = rule.runOnUiThread { rule.activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text }
        assertEquals("https://www.loopkickstricking.com/tricks/butterfly-twist", copied)
        onPage("Butterfly Twist") // and the site stays closed
    }

    @Test fun everyPageHasItsLinkToTheSite() {
        val tricks = app.catalogue.tricks
        val kinds = listOfNotNull(
            tricks.maxBy { it.about.length },
            tricks.firstOrNull { it.about.isEmpty() && it.clip != null },
            tricks.firstOrNull { it.about.isNotEmpty() && it.clip == null },
            tricks.firstOrNull { it.about.isEmpty() && it.clip == null },
        )
        for (trick in kinds) {
            type(trick.name)
            tapResult(trick.name)
            onPage(trick.name)
            rule.onNodeWithText("From Loopkicks").performScrollTo().assertIsDisplayed()
            assertEquals("https://www.loopkickstricking.com/tricks/${trick.id}", linkOf("From Loopkicks"))
            back()
        }
    }

    @Test fun theGlossaryExplainsATermAndShowsIt() {
        rule.onNodeWithText("Glossary").performClick()
        rule.onNode(isHeading() and hasText("Basics")).assertIsDisplayed()
        rule.onNodeWithContentDescription("Search terms").performTextInput("hypper")
        val hyper = app.catalogue.glossary.flatMap { it.terms }.first { it.term == "Hyper" }
        rule.onNodeWithText(hyper.text).assertIsDisplayed()
        rule.onAllNodes(hasText("Hyper") and hasClickAction())[0].performClick()
        waitForClip("Hyper clip", "Playing")
        rule.onNodeWithContentDescription("Search terms").performTextClearance()
        rule.onNodeWithContentDescription("Search terms").performImeAction() // the keyboard covers the tabs
        rule.onNodeWithText("Tricks").performClick()
        rule.onNodeWithText("Pop Tornado").assertIsDisplayed()
    }

    @Test fun aGlossaryClipLeadsToItsTrickAndBackReturnsToIt() {
        rule.onNodeWithText("Glossary").performClick()
        rule.onNodeWithContentDescription("Search terms").performTextInput("vertical kick")
        rule.onNodeWithText("From Cheat 900").assertDoesNotExist() // only with its clip
        rule.onAllNodes(hasText("Vertical kick") and hasClickAction() and !hasSetTextAction())[0].performClick()
        waitForClip("Vertical kick clip", "Playing")
        rule.onNodeWithText("From Cheat 900").assertHeightIsAtLeast(48.dp).performClick()
        onPage("Cheat 900")
        back()
        waitForClip("Vertical kick clip", "Playing")
        rule.onNodeWithText("From Cheat 900").assertIsDisplayed()
    }

    @Test fun aGlossaryClipOpensInSightFromTheBottomOfTheList() {
        rule.onNodeWithText("Glossary").performClick()
        assertLowestClipOpensInSight()
    }

    @Test fun aGlossaryClipFitsItsListOnItsSide() {
        rule.onNodeWithText("Glossary").performClick()
        turn()
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasText("Cheat"))
        assertLowestClipOpensInSight()
    }

    private fun assertLowestClipOpensInSight() {
        val rows = rule.onAllNodes(SemanticsMatcher("shows a clip") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Show clip" })
        val lowest = rows.fetchSemanticsNodes().indexOfLast { it.hidden() == 0 }
        val term = rows[lowest].fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        rows[lowest].performClick()
        waitForClip("$term clip", "Playing")
        val clip = rule.onNodeWithContentDescription("$term clip")
        clip.assertInSight()
        rule.onNode(hasText("From ", substring = true)).assertInSight()
        val headings = rule.onAllNodes(isHeading()).fetchSemanticsNodes().map { "${it.config.getOrNull(SemanticsProperties.Text)} ${it.boundsInRoot}" }
        val where = "clip ${clip.fetchSemanticsNode().boundsInRoot} link ${rule.onNode(hasText("From ", substring = true)).fetchSemanticsNode().boundsInRoot} headings $headings"
        assertTrue("$term is not below the heading: $where", clip.fetchSemanticsNode().boundsInRoot.top >= rule.onAllNodes(isHeading())[0].fetchSemanticsNode().boundsInRoot.bottom)
    }

    /** The link a tap on [row] opens. */
    private fun linkOf(row: String): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var opened = ""
        val monitor = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                opened = intent.dataString.orEmpty()
                return ActivityResult(Activity.RESULT_OK, null) // and do not really leave
            }
        }
        instrumentation.addMonitor(monitor)
        rule.onNodeWithText(row).performScrollTo().performClick()
        rule.waitForIdle()
        instrumentation.removeMonitor(monitor)
        return opened
    }

    private fun waitForClip(label: String, state: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(label) and hasStateDescription(state)).fetchSemanticsNodes().size == 1 }

    /** An installer's "Open" asks for the app in other words than a launcher does, and Android then puts a second one on top of the first. */
    @Test fun thereIsOneOfItHoweverItIsOpened() {
        openTwist()
        var askedAgain = false
        rule.runOnUiThread { rule.activity.addOnNewIntentListener { askedAgain = true } }
        app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName))
        rule.waitUntil(5_000) { askedAgain }
        onPage("Butterfly Twist")
    }
}

/** How much of the height is cut off by the screen's edge, a bar or the keyboard. */
private fun SemanticsNode.hidden() = size.height - boundsInRoot.height.roundToInt()
internal fun SemanticsNodeInteraction.assertInSight() = assertEquals("pixels out of sight", 0, fetchSemanticsNode().hidden())
