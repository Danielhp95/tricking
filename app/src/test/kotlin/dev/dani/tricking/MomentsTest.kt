package dev.dani.tricking

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A clip of 100 frames shows a movement of 40 from frame 60 on, and before that the first half of it, half as fast, after 10 frames and before 9 without any. */
class MomentsTest {
    private val moments = Moments.parse("""{"clip":"raiz","frames":[100,40],"showings":[[[60,0],[99,39]],[[0,0],[10,0],[50,20],[59,20]]],"of":{"video":"raiz.mp4"}}""")

    @Test fun theClipLeadsToTheMoment() {
        for ((clip, figure) in listOf(60f to 0f, 79f to 19f, 99f to 39f, 10f to 0f, 30f to 10f, 31f to 10.5f, 50f to 20f)) assertEquals("$clip", figure, moments.figure(clip), 1e-4f)
        for ((clip, figure) in listOf(0f to 0f, 7f to 0f, 55f to 20f, 59.7f to 20f, 99.9f to 39f)) assertEquals("where nothing goes on, at $clip", figure, moments.figure(clip), 1e-4f)
    }

    @Test fun theMomentLeadsToWhereTheViewerWasLast() {
        assertEquals("at first to what it was made from", 70f, moments.clip(10f, null), 1e-4f)
        assertEquals(70f, moments.clip(10f, 99f), 1e-4f)
        assertEquals(30f, moments.clip(10f, 44f), 1e-4f)
        assertEquals(31f, moments.clip(10.5f, 3f), 1e-4f)
        assertEquals("a little too late for it", 50f, moments.clip(23f, 44f), 1e-4f)
        assertEquals("far too late", 90f, moments.clip(30f, 44f), 1e-4f)
    }

    @Test fun whereTheClipStandsStillItIsWhereItMoves() {
        assertEquals(10f, moments.clip(0f, 3f), 1e-4f)
        assertEquals(50f, moments.clip(20f, 3f), 1e-4f)
    }

    @Test fun thereAndBackIsTheSamePlace() {
        for (n in (10..50) + (60..99)) assertEquals(n.toFloat(), moments.clip(moments.figure(n.toFloat()), n.toFloat()), 1e-3f)
    }

    @Test fun theyFitOnlyTheClipAndTheMovementTheyAreOf() {
        assertTrue(moments.fit(100, 40) && moments.fit(0, 40) && moments.fit(100, 0))
        assertFalse(moments.fit(99, 40) || moments.fit(100, 41))
        assertFalse("the clip shows something else", Moments.parse("""{"clip":"raiz","frames":[100,40],"showings":[]}""").fit(100, 40))
    }

    @Test fun whatIsNoTableIsRefused() {
        for (text in listOf("", "raiz", "{}", """{"clip":"raiz","frames":[100],"showings":[]}""", """{"clip":"raiz","frames":[100,40],"showings":[[]]}""", """{"clip":"raiz","frames":[100,40],"showings":[[[1,2,3]]]}"""))
            assertThrows(text, IllegalArgumentException::class.java) { Moments.parse(text) }
    }

    /** For every movement whose trick has a clip, what tools/moments.py wrote beside it. Whoever has only the code has none. */
    @Test fun theAppsOwnAreOfItsClipsAndLeadThereAndBack() {
        val clips = Json.parseToJsonElement(File("../content/clips.json").readText()).jsonObject
        for (move in File("src/main/assets/figures").listFiles { it.extension == "bin" }.orEmpty()) {
            val id = move.nameWithoutExtension
            val shown = shipped.byId[id]?.clip?.id ?: continue
            val own = Moments.parse(File(move.parentFile, "$id.json").readText())
            assertEquals(id, shown, own.clip)
            val (clip, figure) = own.frames
            assertEquals("$id: as many frames as the clip has now", clips.getValue(shown).jsonObject.getValue("frames").jsonPrimitive.int, clip)
            assertEquals("$id: and as the movement has", movement(move.readBytes()).hips.size / 3, figure)
            if (own.showings.isEmpty()) continue // the clip shows something else
            for (n in 0 until clip) {
                val there = own.figure(n.toFloat())
                assertTrue("$id: $n leads to $there", there in 0f..figure - 1f)
                assertEquals("$id: $n leads to $there, and back to another moment", there, own.figure(own.clip(there, n.toFloat())), .01f)
            }
            for (n in own.showings[0].run { first()[1]..last()[1] }) assertEquals("$id: moment $n", n.toFloat(), own.figure(own.clip(n.toFloat(), null)), .01f)
        }
    }
}
