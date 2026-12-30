package dev.dani.tricking

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.collectionColorNames
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class CollectionsTest {
    @get:Rule val rule = createAndroidComposeRule<TrickingActivity>()
    private val app get() = rule.activity.application as App
    private val kept get() = CollectionStore(File(app.filesDir, "collections.json")).all.value // as the next start reads it
    private val twist get() = app.catalogue.byId.getValue("butterfly-twist")

    @Before @After fun forgetCollections() = app.collections.all.value.forEach { app.collections.remove(it.id) }
    @After fun standUpAgain() = rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    private fun openList() = rule.onNodeWithText("Collections").performClick()
    private fun name() = rule.onNodeWithContentDescription("Name")
    private fun tap(text: String) = rule.onNodeWithText(text).performClick()
    private fun row(name: String) = rule.onNode(hasText(name) and hasClickAction() and !hasSetTextAction())
    private fun bookmark() = rule.onNodeWithContentDescription("Add to a collection")
    private fun onPage(name: String) = rule.onNode(isHeading() and hasText(name)).assertIsDisplayed()
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun recreate() = rule.activityRule.scenario.recreate()
    private fun add(name: String, color: Int = 0, vararg tricks: String): TrickCollection = rule.runOnUiThread {
        app.collections.add(name, color)
        val made = app.collections.all.value.last()
        for (trick in tricks) app.collections.toggle(made.id, trick)
        app.collections.all.value.last()
    }.also { rule.waitForIdle() }
    private fun openInGraph(name: String) {
        openList()
        row(name).performClick()
        rule.onNodeWithContentDescription("See in graph").performClick()
    }
    private fun openTwist() {
        rule.onNodeWithContentDescription("Search tricks").performTextReplacement("b twist")
        rule.onAllNodes(hasText("Butterfly Twist") and hasClickAction())[0].performClick()
        onPage("Butterfly Twist")
    }

    @Test fun collectionsComeBeforeTheGlossary() {
        val tabs = listOf("Tricks", "Graph", "Collections", "Glossary")
        assertEquals(tabs, tabs.sortedBy { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.left })
    }

    @Test fun aCollectionIsMadeWithANameAndAColour() {
        openList()
        rule.onNodeWithText("No collections yet.").assertIsDisplayed()
        tap("New collection")
        name().assertIsFocused().performTextInput("  Next   up ")
        rule.onNodeWithContentDescription("Red").assertIsSelected() // the first one that is free
        rule.onNodeWithContentDescription("Teal").assertTouchHeightIsEqualTo(48.dp).assertWidthIsAtLeast(48.dp).performClick().assertIsSelected()
        tap("Save")
        name().assertDoesNotExist()
        row("Next up").assertTextContains("No tricks").assertIsDisplayed()
        rule.onNodeWithText("No collections yet.").assertDoesNotExist()
        assertEquals(listOf("Next up" to collectionColorNames.indexOf("Teal")), kept.map { it.name to it.color })
    }

    @Test fun aNewOneStartsWithTheFirstColourThatIsFree() {
        add("a", 0); add("b", 2)
        openList()
        tap("New collection")
        rule.onNodeWithContentDescription("Amber").assertIsSelected()
        for (color in collectionColorNames) rule.onNodeWithContentDescription(color).assertExists()
    }

    @Test fun theKeyboardComesAtOnceAndItsKeySaves() {
        openList()
        tap("New collection")
        rule.waitUntil(5_000) { keyboard() }
        name().performTextInput("Winter")
        name().performImeAction()
        row("Winter").assertIsDisplayed()
    }

    @Test fun aNameCannotBeEmpty() {
        openList()
        tap("New collection")
        for (empty in listOf("", "   ")) {
            name().performTextReplacement(empty)
            rule.onNodeWithText("Save").assertIsNotEnabled()
            name().performImeAction()
            name().assertExists()
        }
        name().performTextReplacement("x")
        rule.onNodeWithText("Save").assertIsEnabled()
        tap("Cancel")
        name().assertDoesNotExist()
        assertEquals(emptyList<TrickCollection>(), kept)
    }

    @Test fun aDoubleTapSavesOneAndOpensOne() {
        openList()
        tap("New collection")
        name().performTextInput("Winter")
        rule.onNodeWithText("Save").performTouchInput { doubleClick() }
        assertEquals(1, kept.size)
        row("Winter").performTouchInput { doubleClick() }
        onPage("Winter")
        back()
        rule.onNodeWithText("New collection").assertIsDisplayed()
    }

    @Test fun aCollectionIsRenamedAndRecoloured() {
        add("Winter", 1, twist.id)
        openList()
        row("Winter").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        name().assertTextContains("Winter")
        rule.onNodeWithContentDescription("Amber").assertIsSelected()
        name().performTextReplacement("Summer")
        rule.onNodeWithContentDescription("Pink").performClick()
        tap("Save")
        onPage("Summer")
        assertEquals(listOf(Triple("Summer", 7, listOf(twist.id))), kept.map { Triple(it.name, it.color, it.tricks) })
    }

    @Test fun aDeletedOneComesBackWhereItWas() {
        for (name in listOf("a", "b", "c")) add(name)
        val before = kept
        openList()
        row("b").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        tap("Delete")
        rule.onNodeWithText("Deleted b").assertIsDisplayed()
        assertEquals(listOf("a", "c"), kept.map { it.name })
        recreate() // the phone may end the app meanwhile
        tap("Undo")
        rule.onNodeWithText("Deleted b").assertDoesNotExist()
        assertEquals(before, kept)
    }

    @Test fun whatWasDeletedIsForgottenOnceTheListIsLeft() {
        add("a")
        openList()
        row("a").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        tap("Delete")
        rule.onNodeWithText("Deleted a").assertIsDisplayed()
        tap("Glossary")
        tap("Collections")
        rule.onNodeWithText("No collections yet.").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun theFirstCollectionIsMadeFromATricksPage() {
        openTwist()
        bookmark().assertTouchHeightIsEqualTo(48.dp).performClick()
        name().performTextInput("Winter") // with none to choose from, straight to making one
        rule.onNodeWithContentDescription("Blue").performClick()
        tap("Save")
        assertEquals(listOf("Winter" to listOf(twist.id)), kept.map { it.name to it.tricks })
        rule.onNode(hasContentDescription("Add to a collection") and hasStateDescription("In Winter")).assertIsDisplayed()
        assertFilledWith(0xFF1D66C1, 0xFF62B0FF)
    }

    @Test fun aTapPutsATrickInAndTakesItOut() {
        add("a", 0); add("b", 3)
        openTwist()
        fun check(name: String) = rule.onNode(hasText(name) and isToggleable())
        bookmark().performClick()
        check("a").assertIsOff()
        check("b").assertIsOff().performClick().assertIsOn()
        assertEquals(listOf(emptyList(), listOf(twist.id)), kept.map { it.tricks }) // at once
        closeChoice()
        assertFilledWith(0xFF1B7F45, 0xFF59CC82)
        bookmark().performClick()
        check("a").performClick().assertIsOn()
        closeChoice()
        assertFilledWith(0xFFC2303A, 0xFFF4727A) // in several: the first one's
        bookmark().performClick()
        check("a").performClick()
        check("b").performClick().assertIsOff()
        closeChoice()
        rule.onNode(hasContentDescription("Add to a collection") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).assertDoesNotExist()
        assertEquals(listOf(emptyList<String>(), emptyList()), kept.map { it.tricks })
    }

    @Test fun anotherCollectionIsMadeFromTheChoice() {
        add("a", 0)
        openTwist()
        bookmark().performClick()
        tap("New collection")
        rule.onNodeWithContentDescription("Amber").assertIsSelected()
        name().performTextInput("b")
        tap("Save")
        name().assertDoesNotExist()
        assertEquals(listOf("a" to emptyList(), "b" to listOf(twist.id)), kept.map { it.name to it.tricks })
    }

    @Test fun aCollectionShowsItsTricksAndWhatComesNext() {
        val ids = listOf("corkscrew", "butterfly-twist")
        add("Winter", 5, *ids.toTypedArray(), "gone-after-an-update")
        openList()
        row("Winter").assertTextContains("2 tricks").performClick()
        onPage("Winter")
        rule.onNodeWithText("2 tricks").assertIsDisplayed()
        for (id in ids) row(app.catalogue.byId.getValue(id).name).assertIsDisplayed()
        val show = rule.onNodeWithText("Show follow-ups").assertIsOff()
        rule.onAllNodes(hasText("from ", substring = true)).assertCountEquals(0)
        show.performClick().assertIsOn()
        val ahead = app.catalogue.ahead(ids)
        assertTrue(ahead.isNotEmpty())
        for ((trick, from) in ahead) rule.onNode(hasText(trick.name) and hasText("from " + from.joinToString(", ") { it.name }) and hasClickAction()).assertExists()
        val next = ahead.last().first.name
        row(next).performScrollTo().performClick()
        onPage(next)
        back()
        row(next).assertIsDisplayed() // where you were
        assertEquals("kept for when it is back", ids + "gone-after-an-update", kept.single().tricks)
    }

    @Test fun eachCollectionRemembersWhetherItShowsFollowUps() {
        add("Winter", 0, twist.id)
        add("Summer", 1, twist.id)
        openList()
        row("Winter").performClick()
        rule.onNodeWithText("Show follow-ups").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        row("Summer").performClick()
        rule.onNodeWithText("Show follow-ups").assertIsOff()
        rule.onNodeWithContentDescription("Back").performClick()
        row("Winter").performClick()
        recreate()
        rule.onNodeWithText("Show follow-ups").assertIsOn().performClick().assertIsOff()
        rule.onAllNodes(hasText("from ", substring = true)).assertCountEquals(0)
    }

    @Test fun anEmptyCollectionSaysHowToFillIt() {
        add("Winter")
        openList()
        row("Winter").performClick()
        rule.onNodeWithText("No tricks yet.").assertIsDisplayed()
        rule.onNodeWithText("Show follow-ups").assertDoesNotExist()
        rule.onNodeWithContentDescription("See in graph").assertDoesNotExist()
    }

    @Test fun tricksAreAddedFromTheCollectionsPage() {
        add("Winter")
        openList()
        row("Winter").performClick()
        tap("+ Add trick")
        val search = rule.onNodeWithContentDescription("Find a trick").assertIsFocused()
        fun trick(name: String) = rule.onNode(hasText(name) and isToggleable())
        for ((query, name) in listOf("b twist" to "Butterfly Twist", "cork" to "Corkscrew", "raiz" to "Raiz")) {
            search.performTextReplacement(query)
            trick(name).assertIsOff().performClick().assertIsOn()
        }
        trick("Raiz").performClick().assertIsOff() // a second tap takes it out again
        rule.onNodeWithContentDescription("Back").performClick()
        onPage("Winter")
        rule.onNodeWithText("2 tricks").assertIsDisplayed()
        rule.onNodeWithText("Corkscrew").assertIsDisplayed()
        assertEquals(listOf("butterfly-twist", "corkscrew"), app.collections.all.value.single().tricks)
    }

    @Test fun whatIsSearchedToAddStaysWhenTheAppIsRecreated() {
        add("Winter", 0, twist.id)
        openList()
        row("Winter").performClick()
        tap("+ Add trick")
        rule.onNodeWithContentDescription("Find a trick").performTextReplacement("b twist")
        recreate()
        rule.onNode(hasText("Butterfly Twist") and isToggleable()).assertIsOn()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNode(hasText(app.catalogue.tricks[0].name) and isToggleable()).assertIsOff() // without a search, all of them
    }

    @Test fun aCollectionLeadsToTheGraphAndBackReturns() {
        add("Winter", 5, twist.id)
        add("Summer", 2, twist.id)
        openList()
        row("Winter").performClick()
        rule.onNodeWithContentDescription("See in graph").performClick()
        rule.onNodeWithContentDescription("Find a trick").assertIsDisplayed()
        rule.onNode(hasText("Winter") and isToggleable()).assertIsOn()
        rule.onNode(hasText("Summer") and isToggleable()).assertIsOff()
        rule.onNodeWithText("+ Follow-ups").performClick().assertIsOn()
        back()
        onPage("Winter")
    }

    @Test fun backLeavesThePickBeforeTheGraphOfACollection() {
        add("Winter", 5, "full-twist")
        openInGraph("Winter")
        rule.onNodeWithText("+ Follow-ups").performClick()
        rule.onNodeWithContentDescription("Find a trick").performTextReplacement("wackknife")
        rule.onAllNodes(hasText("Wackknife") and hasClickAction() and !hasSetTextAction())[0].performClick()
        rule.onNodeWithText("+ Follow-ups").assertDoesNotExist() // the picked trick's card is there
        back()
        rule.onNodeWithText("+ Follow-ups").assertIsOn()
        back()
        onPage("Winter")
    }

    @Test fun aGraphTouchedWhileItOpensStaysWhereItIs() {
        add("Winter", 5, "full-twist", "corkscrew")
        openList()
        row("Winter").performClick()
        onPage("Winter")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("See in graph").performClick()
        while (rule.onAllNodesWithContentDescription("Graph of ${app.catalogue.tricks.size} tricks").fetchSemanticsNodes().none { it.boundsInRoot.width > 0 }) rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithContentDescription("Graph of ${app.catalogue.tricks.size} tricks").performTouchInput { click(percentOffset(.02f, .5f)) }
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Zoom out").assertDoesNotExist() // stopped with the whole graph in sight
        recreate()
        rule.onNodeWithText("+ Follow-ups").assertExists()
        rule.onNodeWithText("Zoom out").assertDoesNotExist()
    }

    @Test fun collectionsAreThereAfterReopening() {
        add("Winter", 5, twist.id)
        openList()
        row("Winter").performClick()
        recreate()
        onPage("Winter")
        row("Butterfly Twist").assertIsDisplayed()
        back()
        row("Winter").assertTextContains("1 trick").assertIsDisplayed()
    }

    @Test fun whatIsTypedStaysWhenThePhoneTurnsOrEndsTheApp() {
        openList()
        tap("New collection")
        name().performTextInput("Winter")
        rule.onNodeWithContentDescription("Violet").performClick()
        recreate()
        name().assertTextContains("Winter")
        rule.onNodeWithContentDescription("Violet").assertIsSelected()
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(8_000) { rule.activity.resources.configuration.run { screenWidthDp > screenHeightDp } }
        name().assertTextContains("Winter")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf("Winter" to 6), kept.map { it.name to it.color })
    }

    @Test fun onItsSideTheDialogStaysAboveTheKeyboard() {
        openList()
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(8_000) { rule.activity.resources.configuration.run { screenWidthDp > screenHeightDp } }
        tap("New collection")
        rule.waitUntil(5_000) { keyboard() }
        val phone = InstrumentationRegistry.getInstrumentation().uiAutomation
        phone.serviceInfo = phone.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        rule.waitUntil("Save is above the keyboard", 5_000) { // which takes its time to come in
            val bottom = rule.onNodeWithText("Save").performScrollTo().fetchSemanticsNode().run { positionOnScreen.y + size.height }
            phone.windows.find { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { bottom <= Rect().also(it::getBoundsInScreen).top } == true
        }
        name().performTextInput("Winter")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        row("Winter").assertExists()
    }

    @Test fun aPageWhoseCollectionIsGoneLeadsBackByItself() { // it could not be stored before Android ended the app
        for (further in listOf(false, true)) {
            val id = add("a").id
            openList()
            row("a").performClick()
            if (further) tap("+ Add trick")
            rule.runOnUiThread { app.collections.remove(id) }
            recreate()
            rule.onNodeWithText("No collections yet.").assertIsDisplayed()
        }
    }

    @Test fun theChoiceIsStillOpenAfterTheAppWasEnded() {
        add("a")
        openTwist()
        bookmark().performClick()
        recreate()
        rule.onNode(hasText("a") and isToggleable()).assertIsDisplayed()
    }

    @Test fun aVeryLongNameLeavesRoomForTheRest() {
        val long = "Everything I would like to land before the end of next winter ".repeat(5).trim()
        add(long, 4, twist.id)
        openList()
        rule.onNodeWithText("New collection").assertIsDisplayed()
        row(long).assertTextContains("1 trick").performClick()
        onPage(long)
        for (icon in listOf("Back", "See in graph", "Edit")) rule.onNodeWithContentDescription(icon).assertInSight()
        rule.onNodeWithContentDescription("Edit").performClick()
        for (word in listOf("Delete", "Cancel", "Save")) rule.onNodeWithText(word).performScrollTo().assertIsDisplayed()
        tap("Cancel")
        row("Butterfly Twist").performClick()
        bookmark().performClick()
        rule.onNode(hasText(long) and isToggleable()).assertIsOn()
        rule.onNodeWithText("New collection").assertIsDisplayed()
        rule.onAllNodesWithText(long).assertCountEquals(1)
    }

    private fun keyboard() = InstrumentationRegistry.getInstrumentation().uiAutomation
        .executeShellCommand("dumpsys input_method").let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use { r -> "mInputShown=true" in r.readText() } }

    /** With the back key, which goes to the dialog. */
    private fun closeChoice() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(3_000) { rule.onAllNodes(isToggleable()).fetchSemanticsNodes().isEmpty() }
    }

    /** The bookmark in the bar has the colour with these values, on a light page and on a dark one. */
    private fun assertFilledWith(light: Long, dark: Long) {
        rule.waitForIdle()
        val picture = bookmark().captureToImage().toPixelMap()
        val middle = picture[picture.width / 2, picture.height / 2]
        val expected = listOf(light, dark).map { androidx.compose.ui.graphics.Color(it) }
        assertTrue("$middle, not one of $expected", expected.any { c -> listOf(c.red - middle.red, c.green - middle.green, c.blue - middle.blue).all { kotlin.math.abs(it) < .02f } })
    }
}
