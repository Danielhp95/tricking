package dev.dani.tricking

import android.app.UiAutomation
import android.content.res.AssetFileDescriptor
import android.content.res.Configuration
import android.content.res.loader.AssetsProvider
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeRight
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Frame by frame and full screen, on the twist's own page but with a clip whose 150 frames carry their number. */
@RequiresApi(30)
class PlayerTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val device = InstrumentationRegistry.getInstrumentation()
    private val app get() = rule.activity.application as App
    private val twist = "Butterfly Twist clip"

    // The app finds the test's clip where the twist's would be.
    private var rate = "30"
    private var broken = false
    private val swap = ResourcesLoader().apply {
        addProvider(ResourcesProvider.empty(object : AssetsProvider {
            override fun loadAssetFd(path: String, mode: Int): AssetFileDescriptor? {
                if (!path.endsWith("clips/butterfly-twist.mp4")) return null
                val whole = device.context.assets.openFd("numbers-$rate.mp4")
                return if (broken) AssetFileDescriptor(whole.parcelFileDescriptor, whole.startOffset + 99, 99) else whole
            }
        }))
    }

    @Before fun setUp() {
        app.resources.addLoaders(swap)
        device.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
    }

    @After fun tidyUp() {
        app.resources.removeLoaders(swap)
        device.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
    }

    @Test fun aStepIsOneFrameAt24() = aStepIsOneFrame("24")
    @Test fun aStepIsOneFrameAt25() = aStepIsOneFrame("25")
    @Test fun aStepIsOneFrameAt30() = aStepIsOneFrame("30")
    @Test fun aStepIsOneFrameAt2997() = aStepIsOneFrame("29.97") // what most of the clips have
    @Test fun aStepIsOneFrameAt60() = aStepIsOneFrame("60")

    private fun aStepIsOneFrame(at: String) {
        rate = at
        openTwist()
        var n = pause()
        repeat(20) { tap("Frame forward"); n = moves(n, 1) }
        repeat(20) { tap("Frame back"); n = moves(n, -1) }
        goTo(1)
        n = 1
        repeat(3) { tap("Frame back"); n = moves(n, -1) } // the clip loops, so 1, 0, 149, 148
        repeat(3) { tap("Frame forward"); n = moves(n, 1) }
        assertEquals(1, n)
    }

    @Test fun tenQuickTapsLandTenFramesFurther() {
        openTwist()
        pause()
        goTo(125) // where a step takes longest
        rule.onNodeWithContentDescription("Frame forward").performTouchInput { repeat(10) { click(); advanceEventTime(60) } }
        shows(135)
        rule.onNodeWithContentDescription("Frame back").performTouchInput { repeat(10) { click(); advanceEventTime(60) } }
        shows(125)
    }

    @Test fun theFirstFrameComesBackAfterGoingOnFromIt() {
        openTwist()
        pause()
        goTo(50)
        goTo(0)
        tap("Frame forward")
        moves(0, 1)
        tap("Frame back")
        moves(1, -1)
        goTo(5)
        goTo(0)
        assertEquals(0, still())
    }

    /** This clip has a second keyframe at 80, and the frames just before that one come after it in the file. */
    @Test fun theFramesBeforeAKeyframeComeToo() {
        rate = "30-keyframe"
        openTwist()
        pause()
        goTo(82)
        var n = 82
        repeat(8) {
            tap("Frame back")
            n = moves(n, -1)
        }
    }

    @Test fun aTapAtTheSideOfTheClipIsAStep() {
        openTwist()
        fun at(share: Float) = rule.onNodeWithContentDescription(twist).performTouchInput { click(Offset(width * share, centerY)) }
        at(.5f)
        waitFor("Paused")
        var n = still()
        for ((share, by) in listOf(.9f to 1, .7f to 1, .1f to -1, .3f to -1, .3f to -1)) {
            at(share)
            n = moves(n, by)
        }
        tap("Full screen")
        isLandscape(true)
        at(.8f)
        n = moves(n, 1)
        at(.2f)
        moves(n, -1)
        at(.5f)
        waitFor("Playing")
        at(.9f) // while it plays, it stops there
        waitFor("Paused")
    }

    @Test fun aStepWhilePlayingPausesFirst() {
        openTwist()
        val before = number()!!
        tap("Frame forward")
        waitFor("Paused")
        val n = still()
        assertTrue("from $before to $n", (n - before).mod(150) in 1..20)
        tap("Frame back")
        moves(n, -1)
    }

    @Test fun afterGoingForwardItPlaysOnFromThereAtOnce() {
        openTwist()
        pause()
        for (n in listOf(20, 50, 80, 110)) goTo(n)
        tap("Play")
        rule.waitUntil(1_500) { number() != 110 } // and not once the clock has caught up, 3 seconds later
        assertTrue(number() in 111..149)
    }

    @Test fun holdingAStepButtonKeepsGoing() {
        openTwist()
        pause()
        goTo(20)
        for ((name, there) in listOf("Frame forward" to 30, "Frame back" to 20)) {
            val button = rule.onNodeWithContentDescription(name)
            button.performTouchInput { down(center) }
            rule.waitUntil(20_000) { number() == there }
            button.performTouchInput { up() }
            val n = still()
            assertTrue("$name stopped at $n", n in there - 2..there + 2)
            shows(n)
        }
    }

    @Test fun holdingASideOfTheClipKeepsGoing() {
        openTwist()
        val clip = rule.onNodeWithContentDescription(twist)
        fun hold(share: Float, there: Int) {
            val by = if (share > .5f) 1 else -1
            val seen = mutableListOf<Int?>()
            fun reach(n: Int) = try { // or past it: a busy computer looks too seldom to see each frame
                rule.waitUntil(20_000) { number().also { if (it != seen.lastOrNull()) seen += it }.let { it != null && (it - n) * by in 0..40 } }
            } catch (e: Throwable) { throw AssertionError("held at $share for $n, it showed $seen", e) }
            clip.performTouchInput { down(Offset(width * share, centerY)) }
            reach(there)
            clip.performTouchInput { moveBy(Offset(0f, 60f)) } // a finger is never quite still: it goes on, and the page stays
            val end = seen.last()!! + 4 * by
            reach(end)
            clip.performTouchInput { up() }
            val n = still() // so it stops with the finger
            assertTrue("held at $share until $end it stopped at $n", (n - end) * by in 0..40)
            shows(n) // letting go is no tap, and nothing goes on
        }
        pause()
        goTo(50)
        hold(.9f, 60)
        goTo(90)
        hold(.1f, 80)
        tap("Full screen")
        isLandscape(true)
        goTo(50)
        hold(.85f, 60)
        goTo(90)
        hold(.15f, 80)
    }

    @Test fun holdingASideWhilePlayingPausesAndTheMiddleOnlyPauses() {
        openTwist()
        val clip = rule.onNodeWithContentDescription(twist)
        clip.performTouchInput { longClick(center) }
        waitFor("Paused")
        val n = still()
        shows(n)
        tap(twist)
        waitFor("Playing")
        clip.performTouchInput { longClick(Offset(width * .9f, centerY), 1_000) }
        waitFor("Paused")
        shows(still())
    }

    @Test fun theLineShowsTheFramesUnderTheFingerAndLeavesTheClipAsItWas() {
        openTwist()
        for (state in listOf("Playing", "Paused")) {
            if (state == "Paused") pause()
            line().performTouchInput { down(centerLeft); moveTo(center) }
            val half = still()
            assertTrue("halfway is $half", half in 70..80)
            line().performTouchInput { moveTo(Offset(width * .75f, centerY)) }
            val further = still()
            assertTrue("three quarters is $further", further in 107..117)
            line().performTouchInput { up() }
            waitFor(state)
            if (state == "Playing") plays() else shows(further)
        }
        line().performTouchInput { click(center) }
        assertTrue(still() in 70..80)
        waitFor("Paused")
    }

    @Test fun theLineIsNamedAndSaysWhichFrameItIs() {
        openTwist()
        pause()
        goTo(41)
        line().assertIsDisplayed()
        assertEquals("42 of 150", says())
        val range = line().fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(ProgressBarRangeInfo(41f, 0f..149f), range)
    }

    @Test fun fullScreenKeepsTheFrameAndThePause() {
        openTwist()
        pause()
        goTo(77)
        tap("Full screen")
        isLandscape(true)
        waitFor("Paused")
        sees(77)
        tap("Frame forward")
        moves(77, 1)
        tap("Leave full screen")
        isLandscape(false)
        waitFor("Paused")
        sees(78)
        rule.onNodeWithContentDescription("Leave full screen").assertDoesNotExist()
    }

    @Test fun fullScreenPlaysOn() {
        openTwist()
        tap("Full screen")
        isLandscape(true)
        waitFor("Playing")
        plays()
        tap("Leave full screen")
        isLandscape(false)
        waitFor("Playing")
        plays()
    }

    @Test fun backLeavesFullScreenButNotThePage() {
        openTwist()
        pause()
        goTo(77)
        rule.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 90f) }
        rule.waitForIdle()
        val place = rule.onNodeWithContentDescription(twist).fetchSemanticsNode().boundsInWindow
        tap("Full screen")
        isLandscape(true)
        back()
        isLandscape(false)
        rule.waitUntil(5_000) { rule.onNodeWithContentDescription(twist).fetchSemanticsNode().boundsInWindow == place }
        sees(77)
        waitFor("Paused")
        back()
        rule.onNodeWithContentDescription("Search tricks").assertIsDisplayed()
    }

    @Test fun oneSwipeBackLeavesFullScreenAndKeepsTheFrame() {
        assumeTrue("the phone goes back by swiping", shell("settings get secure navigation_mode").trim() == "2")
        shell("settings put secure immersive_mode_confirmations confirmed") // Android's own word about full screen has been read
        openTwist()
        pause()
        goTo(77)
        tap("Full screen")
        isLandscape(true)
        rule.waitUntil(5_000) { !bars() }
        Thread.sleep(700) // Android needs a moment after the turn until it sees swipes from the new edges
        val (w, h) = rule.runOnUiThread { rule.activity.window.decorView.run { width to height } }
        shell("input swipe 2 ${h / 2} ${w / 3} ${h / 2} 150")
        isLandscape(false)
        sees(77)
        waitFor("Paused")
    }

    @Test fun aSwipeInFullScreenIsNoTap() {
        openTwist()
        pause()
        goTo(77)
        tap("Full screen")
        isLandscape(true)
        for (swipe in listOf<TouchInjectionScope.() -> Unit>({ swipeRight() }, { swipeDown() }))
            rule.onNodeWithContentDescription(twist).performTouchInput(swipe)
        waitFor("Paused")
        sees(77)
        rule.onNodeWithContentDescription(twist).performClick()
        waitFor("Playing")
    }

    @Test fun fullScreenHidesTheBarsAndKeepsTheScreenOn() {
        fun View.staysOn(): Boolean = keepScreenOn || (this as? ViewGroup)?.children.orEmpty().any { it.staysOn() }
        openTwist()
        assertTrue(bars() && !rule.activity.window.decorView.staysOn())
        tap("Full screen")
        rule.waitUntil(5_000) { !bars() && rule.activity.window.decorView.staysOn() }
        rule.runOnUiThread { WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        rule.waitUntil(5_000) { bars() } // as a swipe from the top does
        tap(twist)
        rule.waitUntil(5_000) { !bars() }
        tap("Leave full screen")
        rule.waitUntil(5_000) { bars() && !rule.activity.window.decorView.staysOn() }
    }

    @Test fun aSquareClipDoesNotTurnThePhone() {
        open("Slice")
        tap("Full screen")
        rule.onNodeWithContentDescription("Leave full screen").assertIsDisplayed()
        Thread.sleep(1_000)
        isLandscape(false)
        val (w, h) = rule.runOnUiThread { picture()!!.run { width to height } }
        assertEquals(1f, w.toFloat() / h, .01f)
        assertEquals(rule.activity.window.decorView.width, w)
    }

    @Test fun theRowFadesWhilePlayingAndATapBringsItBack() {
        openTwist()
        tap("Full screen")
        isLandscape(true)
        rule.mainClock.advanceTimeBy(3_000)
        line().assertDoesNotExist()
        waitFor("Playing")
        tap(twist)
        waitFor("Paused")
        rule.mainClock.advanceTimeBy(6_000)
        line().assertIsDisplayed()
        tap("Play")
        rule.mainClock.advanceTimeBy(1_500)
        line().performTouchInput { click(center) }
        plays()
        rule.mainClock.advanceTimeBy(1_200)
        line().assertIsDisplayed() // for 2 more seconds since the touch
        rule.mainClock.advanceTimeBy(3_000)
        line().assertDoesNotExist()
    }

    @Test fun turningThePhoneKeepsThePageTheFrameAndThePause() {
        openTwist()
        pause()
        goTo(50)
        val activity = rule.activity
        for (sideways in listOf(true, false)) {
            device.uiAutomation.setRotation(if (sideways) UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0)
            isLandscape(sideways)
            waitFor("Paused")
            sees(50)
            assertSame(activity, rule.activity)
        }
        rule.onNode(isHeading() and hasText("Butterfly Twist")).assertExists()
    }

    @Test fun leavingTheAppAndReturningKeepsTheFrameAndThePause() {
        openTwist()
        pause()
        goTo(50)
        for (full in listOf(false, true)) {
            if (full) tap("Full screen").also { isLandscape(true) }
            leaveAndReturn()
            waitFor("Paused")
            sees(50)
            tap("Frame forward")
            moves(50, 1)
            tap("Frame back")
            moves(51, -1)
            if (full) rule.onNodeWithContentDescription("Leave full screen").assertIsDisplayed()
        }
        tap("Play")
        leaveAndReturn()
        waitFor("Playing")
        plays()
    }

    @Test fun aClipThatFailedIsTriedAgainOnReturning() {
        broken = true
        open("Butterfly Twist", "Failed")
        line().assertDoesNotExist()
        broken = false
        leaveAndReturn()
        waitFor("Playing")
        plays()
        line().assertIsDisplayed()
    }

    @Test fun theFrameIsKeptWhenAndroidHasEndedTheAppMeanwhile() {
        openTwist()
        pause()
        goTo(50)
        rule.activityRule.scenario.recreate()
        waitFor("Paused")
        sees(50)
        tap("Frame forward")
        moves(50, 1)
    }

    @Test fun theGlossarysClipHasNoRow() {
        rule.onNodeWithText("Glossary").performClick()
        rule.onNodeWithContentDescription("Search terms").performTextReplacement("hyper")
        rule.onAllNodes(hasText("Hyper") and hasClickAction() and !hasSetTextAction())[0].performClick()
        waitFor("Playing", "Hyper clip")
        for (name in listOf("Play", "Pause", "Frame", "Frame back", "Frame forward", "Full screen")) {
            rule.onNodeWithContentDescription(name).assertDoesNotExist()
        }
        tap("Hyper clip")
        waitFor("Paused", "Hyper clip")
    }

    private fun open(trick: String, state: String = "Playing") {
        rule.onNodeWithContentDescription("Search tricks").performTextReplacement(trick)
        rule.onAllNodes(hasText(trick) and hasClickAction() and !hasSetTextAction())[0].performClick()
        waitFor(state, "$trick clip")
    }

    private fun openTwist() = open("Butterfly Twist")
    private fun tap(name: String) = rule.onNodeWithContentDescription(name).performClick()
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun line() = rule.onNodeWithContentDescription("Frame")
    private fun says() = line().fetchSemanticsNode().config[SemanticsProperties.StateDescription]
    private fun pause(): Int = tap(twist).let { waitFor("Paused"); still() }
    private fun goTo(n: Int) {
        line().performSemanticsAction(SemanticsActions.SetProgress) { it(n.toFloat()) }
        shows(n)
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(device.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
    private fun bars() = WindowInsetsCompat.toWindowInsetsCompat(rule.activity.window.decorView.rootWindowInsets)
        .run { isVisible(WindowInsetsCompat.Type.statusBars()) || isVisible(WindowInsetsCompat.Type.navigationBars()) }
    private fun leaveAndReturn() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(300)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun waitFor(state: String, clip: String = twist) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription(clip) and hasStateDescription(state)).fetchSemanticsNodes().size == 1 }

    private fun isLandscape(yes: Boolean) = rule.waitUntil(10_000) {
        rule.runOnUiThread { rule.activity.window.decorView.run { width > height } && rule.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE } == yes
    }

    private fun View.picture(): TextureView? = this as? TextureView ?: (this as? ViewGroup)?.children?.firstNotNullOfOrNull { it.picture() }
    private fun picture() = rule.activity.window.decorView.picture()

    /**
     * The number in the picture, or null if it is not all there. Its bits, the lowest at the left, are eight columns, white for 1,
     * and under them the same the other way round. Each clip is made as tools/clips.py makes the real ones, from
     * -f lavfi -i color=black:s=320x180:r=30 -frames:v 150 -vf format=yuv420p,geq=lum='if(eq(mod(floor(N/pow(2,floor(X*8/W))),2),lt(Y,H/2)),235,16)':cb=128:cr=128
     */
    private fun Bitmap.number(left: Int = 0, top: Int = 0, w: Int = width, h: Int = height): Int? {
        if (left + w > width || top + .55f * h >= height) return null // as while the screen turns
        fun bits(y: Float) = (0..7).sumOf { if (Color.luminance(getPixel(left + ((it + .5f) / 8 * w).toInt(), top + (y * h).toInt())) > .5f) 1 shl it else 0 }
        return bits(.25f).takeIf { it + bits(.55f) == 255 }
    }

    /** The frame the clip shows now. */
    private fun number() = rule.runOnUiThread { picture()?.bitmap?.number() }

    /** The frame the clip shows once it no longer moves, which is also the one the line says. */
    private fun still(): Int {
        var last = number()
        repeat(80) {
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(100)
            val now = number()
            if (now != null && now == last && says() == "${now + 1} of 150") return now
            last = now
        }
        throw AssertionError("the clip does not stand still: it shows $last, and the line says ${says()}")
    }

    private fun plays() {
        val before = number()
        rule.waitUntil(5_000) { number().let { it != null && it != before } }
    }

    /** One step leads from [n] to its neighbour, by way of no other frame, and the line says so too. */
    private fun moves(n: Int, by: Int): Int {
        val want = (n + by).mod(150)
        shows(want, from = n)
        Thread.sleep(40)
        assertEquals(want, number())
        return want
    }

    private fun shows(n: Int, from: Int? = null) {
        val seen = linkedSetOf<Int?>()
        val end = System.nanoTime() + 8_000_000_000
        while (number().also { seen += it } != n) {
            if (System.nanoTime() > end) throw AssertionError("frame $n never came, only $seen; the line says ${says()}")
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
        }
        if (from != null) assertTrue("from $from to $n by way of $seen", (seen - setOf(from, n, null)).isEmpty())
        rule.waitForIdle()
        assertEquals("${n + 1} of 150", says())
    }

    /** The frame [n] is what the eye sees, with nothing over it, where the clip's picture is on the screen. */
    private fun sees(n: Int) {
        rule.waitUntil(5_000) {
            val (x, y, w, h) = rule.runOnUiThread { picture()?.run { IntArray(2).also(::getLocationOnScreen) + width + height } } ?: return@waitUntil false
            device.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).number(x, y, w, h) == n
        }
        shows(n)
    }
}
