package dev.dani.tricking

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.Choice
import dev.dani.tricking.ui.ClipWithRow
import dev.dani.tricking.ui.CollectionFields
import dev.dani.tricking.ui.CollectionScreen
import dev.dani.tricking.ui.CollectionsScreen
import dev.dani.tricking.ui.Deleted
import dev.dani.tricking.ui.GraphScreen
import dev.dani.tricking.ui.GraphState
import dev.dani.tricking.ui.HeadingAnd
import dev.dani.tricking.ui.IconTap
import dev.dani.tricking.ui.Page
import dev.dani.tricking.ui.SettingsScreen
import dev.dani.tricking.ui.Tabs
import dev.dani.tricking.ui.TrickScreen
import dev.dani.tricking.ui.TrickingTheme
import dev.dani.tricking.ui.TricksScreen
import dev.dani.tricking.ui.collectionColorNames
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Large text and small screens, one screen of the app at a time. */
class SizesTest {
    @get:Rule(order = 0) val moves = FirstStart(InstrumentationRegistry.getInstrumentation().context.assets)
    @get:Rule(order = 1) val rule = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val catalogue = app.catalogue
    private val phone = DpSize(417.dp, 975.dp)
    private val smallPhone = DpSize(360.dp, 640.dp)

    private fun show(text: Float, size: DpSize = phone, screen: @Composable () -> Unit) = rule.setContent {
        val none = DeviceConfigurationOverride.WindowInsets(WindowInsetsCompat.CONSUMED)
        DeviceConfigurationOverride(none then DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(text)) { TrickingTheme(screen) }
    }

    @Test fun theLongestNamesFitTheBar() = assertFitTheBar(names, 1f)
    @Test fun theLongestNamesFitTheBarInLargeText() = assertFitTheBar(names, 1.3f)
    @Test fun allButTheVeryLongestNamesFitTheBarInTheLargestText() = assertFitTheBar(names.filter { it.length <= 28 }, 2f)

    private val names = catalogue.tricks.map { it.name }.sortedByDescending { it.length }

    /** A page's bar shows all of the name, and no word broken. */
    private fun assertFitTheBar(names: List<String>, text: Float) {
        var name by mutableStateOf("")
        show(text) { Page(name, "Backward Tricks · Corkscrew", {}, {
            IconTap(R.drawable.ic_bookmark, "Add to a collection") {}
            IconTap(R.drawable.ic_graph, "See in graph", Modifier.padding(end = 6.dp)) {}
        }) {} }
        assertEquals(emptyList<String>(), names.take(25).filter {
            name = it
            val lines = layout(rule.onNode(hasText(it) and isHeading()))
            lines.isCut() || lines.breaksAWord()
        })
    }

    @Test fun aTutorialSaysWhoseItIsInTheLargestText() {
        val trick = catalogue.tricks.maxBy { t -> t.tutorials.maxOfOrNull { it.channel.length } ?: 0 }
        show(2f) { TrickScreen(trick, catalogue, emptyList(), {}, {}, {}, {}) }
        for (video in trick.tutorials) assertFalse(video.channel, layout(rule.onAllNodesWithText(video.channel, substring = true, useUnmergedTree = true)[0]).isCut())
    }

    @Test fun anActionThatWrapsBesideItsHeadingEndsAtTheEdge() {
        show(2f, smallPhone) { HeadingAnd("Tutorials", "A longer action") {} }
        val lines = layout(rule.onNodeWithText("A longer action", useUnmergedTree = true))
        assertEquals(List(2) { lines.size.width }, List(lines.lineCount) { lines.getLineRight(it).roundToInt() })
    }

    @Test fun anUprightClipOnAPhoneHeldSidewaysKeepsItsRow() {
        val sideways = DpSize(smallPhone.height, smallPhone.width)
        show(1f, sideways) {
            val window = with(LocalDensity.current) { sideways.toSize().roundToIntSize() }
            CompositionLocalProvider(LocalWindowInfo provides object : WindowInfo { override val isWindowFocused = true; override val containerSize = window }) {
                ClipWithRow(catalogue.byId.getValue("butterfly-twist").copy(clip = ClipInfo("butterfly-twist", 720, 1280)))
            }
        }
        rule.onNodeWithContentDescription("Butterfly Twist clip").assertWidthIsEqualTo(142.dp).assertHeightIsEqualTo(252.dp)
        for (name in listOf("Pause", "Frame back", "Frame forward", "Full screen")) rule.onNodeWithContentDescription(name).assertWidthIsAtLeast(40.dp).assertInSight()
        rule.onNodeWithContentDescription("Frame").assertWidthIsAtLeast(40.dp)
    }

    @Test fun noLineStartsWithADot() {
        val trick = catalogue.byId.getValue("corkscrew")
        show(2f, smallPhone) { TrickScreen(trick, catalogue, emptyList(), {}, {}, {}, {}) }
        val lines = layout(rule.onNodeWithText(trick.category, substring = true))
        assertEquals("on more than one line", true, lines.lineCount > 1)
        assertEquals(emptyList<Int>(), (0 until lines.lineCount).filter { lines.layoutInput.text[lines.getLineStart(it)] == '·' })
    }

    @Test fun everywhereIsInReachWhenOneCategoryHasNoMatch() {
        val search = catalogue.trickSearch()
        show(2f, DpSize(smallPhone.height, smallPhone.width)) { Tabs("Tricks", {}, {}) { TricksScreen(catalogue, search, rememberLazyListState(), {}) {} } }
        rule.onNodeWithContentDescription("Inside Tricks").performClick()
        rule.onNodeWithContentDescription("Search tricks").performTextInput("cork")
        rule.onNodeWithText("Search all categories").performScrollTo().assertInSight()
    }

    @Test fun theTabsFitOneLineInLargeTextOnASmallPhone() = assertTabsFit(1.3f)
    @Test fun theTabsFitOneLineInTheLargestText() = assertTabsFit(2f)

    private fun assertTabsFit(text: Float) {
        show(text, smallPhone) { Tabs("Collections", {}, {}) {} }
        for (tab in listOf("Tricks", "Graph", "Collections", "Glossary")) {
            val lines = layout(rule.onNodeWithText(tab, useUnmergedTree = true))
            assertEquals(tab, 1, lines.lineCount)
            assertTrue("$tab is cut", lines.multiParagraph.maxIntrinsicWidth <= lines.multiParagraph.width)
        }
    }

    @Test fun aCollectionIsChangedInTheLargestTextOnASmallPhone() {
        var saved = false
        show(2f, smallPhone) { CollectionFields(TextFieldValue(long), {}, 3, {}, {}, {}) { saved = true } }
        for (color in collectionColorNames) rule.onNodeWithContentDescription(color).performScrollTo().assertInSight()
        for (word in listOf("Delete", "Cancel", "Save")) {
            val text = rule.onNodeWithText(word, useUnmergedTree = true)
            text.performScrollTo().assertInSight()
            assertEquals(word, 1, layout(text).lineCount)
        }
        rule.onNodeWithText("Save").performClick()
        assertEquals(true, saved)
    }

    @Test fun aCollectionIsChosenInTheLargestTextOnASmallPhone() {
        val many = List(12) { TrickCollection("$it", if (it == 0) long else "Winter $it", it % 8, listOf("raiz")) }
        show(2f, smallPhone) { Choice("raiz", many, {}) {} }
        rule.onNodeWithText("Winter 11").performScrollTo().assertInSight()
        rule.onNodeWithText("New collection").performScrollTo().assertInSight()
    }

    @Test fun theListAndAPageOfACollectionFitInTheLargestTextOnASmallPhone() {
        val winter = TrickCollection("a", "Winter", 2, listOf("butterfly-twist", "corkscrew"))
        var page by mutableStateOf(false)
        show(2f, smallPhone) {
            if (page) CollectionScreen(winter.copy(showsAhead = true), catalogue, {}, {}, {}, {}, { _, _ -> }, {}, {})
            else CollectionsScreen(listOf(winter, winter.copy("b", long)), catalogue, rememberLazyListState(), Deleted(winter.copy("c"), 1), {}, { _, _ -> }, {}, {})
        }
        for (text in listOf("Winter", "Deleted Winter", "Undo", "New collection")) rule.onNodeWithText(text, useUnmergedTree = true).assertInSight()
        assertFalse(layout(rule.onNodeWithText("Winter", useUnmergedTree = true)).breaksAWord())
        page = true
        assertFalse(layout(rule.onNode(hasText("Winter") and isHeading())).isCut())
        rule.onNodeWithText("Show follow-ups").performScrollTo().assertInSight()
    }

    @Test fun anOutfitIsChosenInTheLargestTextOnASmallPhone() {
        val figures = Figures(app.assets, app.getSharedPreferences("figures-test", Context.MODE_PRIVATE))
        val outfits = runBlocking { figures.standing() }.body.outfits.map { it.name }
        show(2f, smallPhone) { SettingsScreen(figures) {} }
        rule.waitUntil(10_000) { rule.onAllNodesWithText(outfits[0]).fetchSemanticsNodes().isNotEmpty() }
        for (outfit in outfits) {
            val name = rule.onNodeWithText(outfit, useUnmergedTree = true)
            name.performScrollTo().assertInSight()
            assertFalse(outfit, layout(name).breaksAWord())
        }
        rule.onNodeWithText(outfits.last()).performClick()
        assertEquals(outfits.last(), figures.outfit)
    }

    @Test fun whatAFollowUpComesFromIsOnItsRight() = assertFollowUps(1f, beside = true)
    @Test fun whatAFollowUpComesFromIsOnItsRightInLargeText() = assertFollowUps(1.3f, beside = true)
    @Test fun whatAFollowUpComesFromIsUnderItInTheLargestText() = assertFollowUps(2f, beside = false)

    /** With every trick that others need in the collection by turns, on a small phone. */
    private fun assertFollowUps(text: Float, beside: Boolean) {
        val needed = catalogue.tricks.filter { catalogue.followUps(it).isNotEmpty() }.map { it.id }.chunked(25)
        var tricks by mutableStateOf(needed[0])
        show(text, smallPhone) { CollectionScreen(TrickCollection("a", "Winter", 2, tricks, showsAhead = true), catalogue, {}, {}, {}, {}, { _, _ -> }, {}, {}) }
        for (some in needed) {
            tricks = some
            rule.waitForIdle()
            for ((trick, from) in catalogue.ahead(some)) {
                val follows = "from " + from.joinToString(", ") { it.name }
                val name = rule.onNode(hasText(trick.name) and hasAnySibling(hasText(follows)), useUnmergedTree = true)
                val right = rule.onNode(hasText(follows) and hasAnySibling(hasText(trick.name)), useUnmergedTree = true)
                val (a, b) = listOf(name, right).map { it.fetchSemanticsNode().run { Rect(positionInRoot, size.toSize()) } } // also of what is off the screen
                assertFalse(trick.name, layout(name).breaksAWord())
                assertFalse(follows, layout(right).breaksAWord())
                if (beside) assertTrue("${trick.name} $a, $follows $b", b.left >= a.right && b.right > a.right && b.top < a.bottom) else assertTrue("${trick.name} $a, $follows $b", b.top >= a.bottom && b.left == a.left)
            }
        }
    }

    @Test fun theCardOnTheGraphFits() = assertCard(1f)
    @Test fun theCardOnTheGraphFitsInLargeText() = assertCard(1.3f)
    @Test fun theCardOnTheGraphFitsInTheLargestText() = assertCard(2f)

    /** Of a trick in 3D, and of those that need the most others and lead to the most. */
    private fun assertCard(text: Float) {
        val state = GraphState(catalogue, app.graph)
        show(text, smallPhone) { GraphScreen(state, catalogue, app.tricks, emptyList(), {}) }
        for (trick in listOf(catalogue.tricks.first { it in app.figures }.id, catalogue.tricks.maxBy { it.needs.size }.id, catalogue.tricks.maxBy { catalogue.followUps(it).size }.id)) {
            rule.runOnIdle { state.pick(trick) }
            for (words in listOf("prerequisite", "follow-up", "Way to another trick", "Zoom out") + if (catalogue.byId.getValue(trick) in app.figures) emptyList() else listOf("No 3D yet")) {
                val lines = layout(rule.onNodeWithText(words, substring = true, useUnmergedTree = true))
                assertFalse("$trick: $words is cut", lines.isCut() || lines.overflows())
                assertFalse("$trick: $words is broken", lines.breaksAWord())
            }
        }
    }

    private val long = "Everything I would like to land before the end of next winter ".repeat(5).trim()

    private fun layout(text: SemanticsNodeInteraction) =
        mutableListOf<TextLayoutResult>().also { found -> text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) } }.single()

    private fun TextLayoutResult.isCut() = isLineEllipsized(lineCount - 1)
    /** Goes by the lines themselves: the width that Compose has for plain words is all that they could have taken. */
    private fun TextLayoutResult.overflows() = didOverflowHeight || (0 until lineCount).any { getLineRight(it) - getLineLeft(it) > size.width + .5f }
    private fun TextLayoutResult.breaksAWord() = (1 until lineCount).any { !layoutInput.text[getLineStart(it) - 1].isWhitespace() }
}
