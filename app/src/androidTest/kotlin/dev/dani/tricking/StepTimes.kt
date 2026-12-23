package dev.dani.tricking

import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

/** Temporary: how long a step takes on real clips. */
class StepTimes {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun says() = rule.onNodeWithContentDescription("Frame").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun tap(n: String) = rule.onNodeWithContentDescription(n).performClick()

    @Test fun measure() {
        for ((trick, places) in listOf("Butterfly Twist" to listOf(5, 90, 170), "Full Shurikane" to listOf(5, 244, 455), "Slice" to listOf(5, 50))) {
            rule.onNodeWithContentDescription("Search tricks").performTextReplacement(trick)
            rule.onAllNodes(hasText(trick) and hasClickAction() and !hasSetTextAction())[0].performClick()
            rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("$trick clip") and hasStateDescription("Playing")).fetchSemanticsNodes().size == 1 }
            Thread.sleep(1500)
            tap("Pause"); Thread.sleep(300)
            for (place in places) for ((name, by) in listOf("Frame forward" to 1, "Frame back" to -1)) {
                rule.onNodeWithContentDescription("Frame").performSemanticsAction(SemanticsActions.SetProgress) { it(place.toFloat()) }
                Thread.sleep(1500)
                Log.i("STEP", "== $trick ${says()} $name")
                repeat(if (by == 1) 8 else 5) { tap(name); Thread.sleep(if (by == 1) 250 else 1600) }
            }
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
    }
}
