package dev.dani.tricking

import dev.dani.tricking.ui.toFetch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelTest {
    @Test fun theWantedFrameComesFirst() {
        assertEquals(40..40, toFetch(40, still = true, 150) { false })
        assertEquals(40..40, toFetch(40, still = false, 150) { it != 40 })
    }

    @Test fun whilePlayingTheNextOnesFollowAndNoneBefore() {
        assertEquals(43..43, toFetch(40, still = false, 150) { it in 40..42 })
        assertEquals(0..0, toFetch(148, still = false, 150) { it in 148..149 }) // it loops
        assertNull(toFetch(40, still = false, 150) { it in 40..45 })
    }

    @Test fun standingStillThoseBeforeComeSomeAtATime() {
        assertEquals(43..43, toFetch(41, still = true, 150) { it in 41..42 })
        assertEquals(32..40, toFetch(41, still = true, 150) { it in 41..43 })
        assertNull("enough for now", toFetch(41, still = true, 150) { it in 36..43 })
        assertEquals("only what is not there", 28..35, toFetch(40, still = true, 150) { it in 36..43 || it == 27 })
        assertEquals("from the start on", 0..3, toFetch(4, still = true, 150) { it in 4..6 })
        assertEquals("before the first is the last", 141..149, toFetch(0, still = true, 150) { it in 0..2 })
    }

    @Test fun aPlaceBeyondTheEndIsOnTheClipToo() = assertEquals(5..5, toFetch(155, still = true, 150) { false })

    @Test fun aClipOfTwoFramesIsSoonAllThere() {
        for (at in 0..1) for (still in listOf(true, false)) {
            val there = mutableSetOf<Int>()
            while (true) there += (toFetch(at, still, 2, there::contains) ?: break).also { assertTrue(it.first !in there) }
            assertEquals(setOf(0, 1), there)
        }
    }
}
