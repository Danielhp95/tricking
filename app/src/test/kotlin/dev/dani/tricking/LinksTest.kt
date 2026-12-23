package dev.dani.tricking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    /** "a > b" says that b needs a. */
    private fun links(vararg lines: String): Links {
        val pairs = lines.flatMap { line -> line.split(" > ").zipWithNext() }
        val ids = lines.flatMap { it.split(" > ") }.distinct()
        return Links(ids.map { id -> Trick(id, id, "Category", "Group", needs = pairs.filter { it.second == id }.map { Need(it.first, it.first) }) })
    }

    @Test fun `the way between two tricks is the shortest, up or down the links`() {
        val some = links("kick > twist > double > triple", "kick > round", "roll > flip")
        assertEquals(listOf("kick", "twist", "double"), some.way("kick", "double"))
        assertEquals(listOf("triple", "double", "twist", "kick", "round"), some.way("triple", "round"))
        assertEquals("already there", listOf("twist"), some.way("twist", "twist"))
        assertNull("nothing joins them", some.way("kick", "flip"))
    }

    @Test fun `of two ways as short the one that turns least is taken`() {
        // from a to d: straight on through b, or down to x and up again
        val some = links("a > b > d", "a > c", "d > c")
        assertEquals(listOf("a", "b", "d"), some.way("a", "d"))
        assertEquals(listOf("d", "b", "a"), some.way("d", "a"))
    }

    @Test fun `what a trick builds on and what builds on it, with the steps`() {
        val some = links("kick > twist > double > triple", "run > twist", "kick > double")
        assertEquals(mapOf("twist" to 1, "kick" to 1, "run" to 2), some.before("double"))
        assertEquals(mapOf("twist" to 1, "double" to 1, "triple" to 2), some.after("kick"))
        assertEquals(emptyMap<String, Int>(), some.after("triple"))
    }

    @Test fun `how far every trick is, whichever way the links run`() {
        val some = links("kick > twist > double", "kick > round", "roll > flip")
        assertEquals(mapOf("twist" to 0, "kick" to 1, "double" to 1, "round" to 2), some.steps(listOf("twist")))
        assertEquals("from the nearest of several", mapOf("double" to 0, "kick" to 0, "twist" to 1, "round" to 1), some.steps(listOf("double", "kick")))
    }

    @Test fun `any two connected tricks of the site are at most 12 steps apart`() {
        val site = Links(shipped.tricks)
        val twist = shipped.tricks.mapNotNull { site.way("butterfly-twist", it.id) }
        assertEquals(541, twist.size)
        assertTrue(twist.maxOf { it.size - 1 } <= 12)
        for (way in twist) for ((a, b) in way.zipWithNext()) assertTrue("$a and $b", site.needs(a, b) || site.needs(b, a))
        assertEquals("the same steps both ways", 1, shipped.tricks.mapNotNull { t -> site.way("butterfly-twist", t.id)?.let { it.size - site.way(t.id, "butterfly-twist")!!.size } }.toSet().size)
    }
}
