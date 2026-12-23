package dev.dani.tricking

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The index the app ships, read the way the app reads it. */
val shipped: Catalogue by lazy { Catalogue.parse(File("src/main/assets/index.json").readText()) }

class CatalogueTest {
    @Test fun `holds every trick on the site`() {
        assertEquals(568, shipped.tricks.size)
        assertEquals(568, shipped.byId.size)
    }

    @Test fun `has the site's five categories in its order`() {
        assertEquals(
            listOf("Vertical Kicks", "Backward Tricks", "Forward Tricks", "Inside Tricks", "Outside Tricks"),
            shipped.categories.map { it.name },
        )
        assertEquals(listOf("Butterfly", "Aerial", "Masterswing", "Wrap", "Tak"), shipped.categories[3].groups)
        val places = shipped.categories.flatMap { c -> c.groups.map { c.name to it } }
        assertEquals(places, shipped.tricks.map { it.category to it.group }.distinct())
    }

    @Test fun `every link leads to a trick`() {
        for (t in shipped.tricks) {
            for (id in t.needs.mapNotNull { it.id } + listOfNotNull(t.base)) assertNotNull("${t.id} -> $id", shipped.byId[id])
        }
        assertEquals(listOf(Need("Butterfly Kick", "butterfly-kick")), shipped.byId.getValue("butterfly-twist").needs)
    }

    @Test fun `follow-ups are the tricks that need this one`() {
        fun trick(id: String, vararg needs: String) = Trick(id, id, "Category", "Group", needs = needs.map { Need(it, it.takeUnless { n -> n == "gone" }) })
        val some = Catalogue(emptyList(), listOf(trick("kick"), trick("twist", "kick", "gone"), trick("round", "kick"), trick("double", "twist", "twist")), emptyMap(), emptyList())
        fun after(id: String) = some.followUps(some.byId.getValue(id)).map { it.id }
        assertEquals(listOf("twist", "round"), after("kick"))
        assertEquals("named twice, there once", listOf("double"), after("twist"))
        assertEquals(emptyList<String>(), after("double"))
    }

    @Test fun `follow-ups and prerequisites say the same thing`() {
        val forward = shipped.tricks.flatMap { t -> t.needs.mapNotNull { it.id }.map { it to t.id } }.toSet()
        val back = shipped.tricks.flatMap { t -> shipped.followUps(t).map { t.id to it.id } }
        assertEquals(forward, back.toSet())
        assertEquals("none twice", back.size, back.toSet().size)
        assertTrue("butterfly-twist-round" in shipped.followUps(shipped.byId.getValue("butterfly-twist")).map { it.id })
    }

    @Test fun `has what the site says about a trick`() {
        assertEquals("A Butterfly Kick with an extra 360° rotation done in the air before landing on the horizontal axis.", shipped.byId.getValue("butterfly-twist").about)
        assertEquals(listOf("360-dive-roll", "720-dive-roll", "front-full"), shipped.tricks.filter { it.about.isBlank() }.map { it.id }.sorted())
    }

    @Test fun `every clip in the glossary names the trick it shows`() {
        for (term in shipped.glossary.flatMap { it.terms }) assertEquals(term.term, term.clip != null, shipped.byId[term.trick] != null)
    }

    @Test fun `a trick comes after its prerequisites in the same group`() {
        val place = shipped.tricks.withIndex().associate { (i, t) -> t.id to i }
        for (t in shipped.tricks) for (need in t.needs.mapNotNull { shipped.byId[it.id] }) {
            if (need.group == t.group) assertTrue("${need.name} before ${t.name}", place.getValue(need.id) < place.getValue(t.id))
        }
    }

    @Test fun `the glossary explains the terms asked for`() {
        val terms = shipped.glossary.flatMap { it.terms }.associate { it.term to it.text }
        for (term in listOf("Hyper", "Snapu", "Complete", "Mega", "Semi")) assertTrue(term, terms[term].orEmpty().isNotBlank())
    }
}
