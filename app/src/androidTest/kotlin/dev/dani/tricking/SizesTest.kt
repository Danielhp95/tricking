package dev.dani.tricking

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.SemanticsNodeInteraction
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
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.HeadingAnd
import dev.dani.tricking.ui.IconTap
import dev.dani.tricking.ui.Page
import dev.dani.tricking.ui.Tabs
import dev.dani.tricking.ui.TrickScreen
import dev.dani.tricking.ui.TrickingTheme
import dev.dani.tricking.ui.TricksScreen
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** Large text and small screens, one screen of the app at a time. */
class SizesTest {
    @get:Rule val rule = createComposeRule()
    private val catalogue = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).catalogue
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
        show(text) { Page(name, "Backward Tricks · Corkscrew", {}, { IconTap(R.drawable.ic_graph, "See in graph") {} }) {} }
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

    @Test fun noLineStartsWithADot() {
        val trick = catalogue.byId.getValue("corkscrew")
        show(2f, smallPhone) { TrickScreen(trick, catalogue, emptyList(), {}, {}, {}, {}) }
        val lines = layout(rule.onNodeWithText(trick.category, substring = true))
        assertEquals("on more than one line", true, lines.lineCount > 1)
        assertEquals(emptyList<Int>(), (0 until lines.lineCount).filter { lines.layoutInput.text[lines.getLineStart(it)] == '·' })
    }

    @Test fun everywhereIsInReachWhenOneCategoryHasNoMatch() {
        val search = catalogue.trickSearch()
        show(2f, DpSize(smallPhone.height, smallPhone.width)) { Tabs("Tricks", {}, {}) { TricksScreen(catalogue, search, rememberLazyListState()) {} } }
        rule.onNodeWithContentDescription("Inside Tricks").performClick()
        rule.onNodeWithContentDescription("Search tricks").performTextInput("cork")
        rule.onNodeWithText("Search all categories").performScrollTo().assertInSight()
    }

    private fun layout(text: SemanticsNodeInteraction) =
        mutableListOf<TextLayoutResult>().also { found -> text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) } }.single()

    private fun TextLayoutResult.isCut() = isLineEllipsized(lineCount - 1)
    private fun TextLayoutResult.breaksAWord() = (1 until lineCount).any { layoutInput.text[getLineStart(it) - 1] != ' ' }
}
