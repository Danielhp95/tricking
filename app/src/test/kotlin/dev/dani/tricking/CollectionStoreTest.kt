package dev.dani.tricking

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CollectionStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "collections.json") }

    @Test fun `a collection is made, filled and changed, and is still there later`() {
        val store = CollectionStore(file)
        assertTrue(store.add("  Next   up ", 3, "raiz"))
        val id = store.all.value.single().id
        store.toggle(id, "corkscrew")
        store.toggle(id, "raiz")
        store.change(id, "Winter", 5)
        assertEquals(listOf(TrickCollection(id, "Winter", 5, listOf("corkscrew"))), CollectionStore(file).all.value)
        store.showAhead(id, true)
        assertEquals(true, CollectionStore(file).all.value.single().showsAhead)
    }

    @Test fun `one kept by an older version is read as it was, without follow-ups`() {
        file.writeText("""[{"id":"a","name":"Winter","color":5,"tricks":["raiz"]}]""")
        assertEquals(listOf(TrickCollection("a", "Winter", 5, listOf("raiz"), showsAhead = false)), CollectionStore(file).all.value)
    }

    @Test fun `a removed one comes back to its place, once`() {
        val store = CollectionStore(file)
        for (name in listOf("a", "b", "c")) store.add(name, 0)
        val b = store.all.value[1]
        store.remove(b.id)
        assertEquals(listOf("a", "c"), store.all.value.map { it.name })
        repeat(2) { store.restore(b, 1) }
        assertEquals(listOf("a", "b", "c"), CollectionStore(file).all.value.map { it.name })
    }

    @Test fun `a damaged file is put aside once there is something new to write`() {
        fun aside() = folder.root.listFiles()!!.filter { ".damaged-" in it.name }.map { it.readText() }
        file.writeText("[{")
        val store = CollectionStore(file)
        assertEquals(emptyList<TrickCollection>(), store.all.value)
        assertEquals(emptyList<String>(), aside())
        repeat(2) { store.add("Winter", 0) }
        assertEquals(listOf("[{"), aside())
        assertEquals(2, CollectionStore(file).all.value.size)
    }

    @Test fun `one that can't be read for now is there again the next time`() {
        CollectionStore(file).add("Winter", 0)
        file.setReadable(false)
        assertEquals(emptyList<TrickCollection>(), CollectionStore(file).all.value)
        file.setReadable(true)
        assertEquals(listOf("Winter"), CollectionStore(file).all.value.map { it.name })
    }

    @Test fun `one step ahead of some tricks`() {
        val ahead = shipped.ahead(listOf("butterfly-twist", "corkscrew"))
        val ids = ahead.map { it.first.id }
        val expected = listOf("butterfly-twist", "corkscrew").flatMap { shipped.followUps(shipped.byId.getValue(it)) }.map { it.id }.toSet() - setOf("butterfly-twist", "corkscrew")
        assertEquals(expected, ids.toSet())
        assertEquals("each once", ids.size, ids.toSet().size)
        for ((trick, from) in ahead) assertEquals(trick.needs.mapNotNull { it.id }.toSet().intersect(setOf("butterfly-twist", "corkscrew")), from.map { it.id }.toSet())
        assertEquals(emptyList<Any>(), shipped.ahead(emptyList()))
    }
}
