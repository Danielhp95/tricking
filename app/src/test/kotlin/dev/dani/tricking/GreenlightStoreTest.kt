package dev.dani.tricking

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GreenlightStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "greenlights.json") }
    private val draft = listOf("Chest low", "Arms in")

    @Test fun `an edit is there after reopening`() {
        GreenlightStore(file).save("butterfly-twist", listOf("Chest very low", "Arms in"), draft)
        assertEquals(mapOf("butterfly-twist" to listOf("Chest very low", "Arms in")), GreenlightStore(file).edits.value)
    }

    @Test fun `blank lines are dropped and spaces tidied`() {
        val store = GreenlightStore(file)
        assertTrue(store.save("raiz", listOf("  Step\nfar ", "", "   "), draft))
        assertEquals(listOf("Step far"), store.edits.value["raiz"])
    }

    @Test fun `saving the draft unchanged stores nothing`() {
        val store = GreenlightStore(file)
        store.save("raiz", listOf("Other"), draft)
        store.save("raiz", draft + "", draft)
        assertEquals(emptyMap<String, List<String>>(), store.edits.value)
    }

    @Test fun `every greenlight can be removed`() {
        GreenlightStore(file).save("raiz", emptyList(), draft)
        assertEquals(emptyList<String>(), GreenlightStore(file).edits.value["raiz"])
    }

    @Test fun `the draft's own lines bring it back for that trick only`() {
        val store = GreenlightStore(file)
        store.save("raiz", listOf("A"), draft)
        store.save("aerial", listOf("B"), draft)
        store.save("raiz", draft, draft)
        assertEquals(mapOf("aerial" to listOf("B")), GreenlightStore(file).edits.value)
    }

    @Test fun `a damaged file is set aside, not overwritten`() {
        file.writeText("{\"raiz\": [\"Step f")
        val store = GreenlightStore(file)
        store.save("aerial", listOf("B"), draft)
        assertEquals(mapOf("aerial" to listOf("B")), GreenlightStore(file).edits.value)
        assertTrue(folder.root.listFiles()!!.any { it != file && it.readText() == "{\"raiz\": [\"Step f" })
    }

    @Test fun `one that can't even be opened is set aside too`() {
        file.mkdir()
        GreenlightStore(file).save("aerial", listOf("B"), draft)
        assertEquals(mapOf("aerial" to listOf("B")), GreenlightStore(file).edits.value)
    }

    @Test fun `a save that cannot be written says so and keeps the edit in hand`() {
        val store = GreenlightStore(File(folder.root, "missing/greenlights.json").also { File(folder.root, "missing").writeText("a file, not a folder") })
        assertTrue(!store.save("raiz", listOf("A"), draft))
        assertEquals(listOf("A"), store.edits.value["raiz"])
    }

    @Test fun `a save that failed is tried again, though nothing is new`() {
        val place = File(folder.root, "place").also { it.writeText("a file, not a folder") }
        val store = GreenlightStore(File(place, "greenlights.json"))
        assertTrue(!store.save("raiz", listOf("A"), draft))
        assertTrue("still not written", !store.save("raiz", listOf("A"), draft))
        place.delete() && place.mkdir()
        assertTrue(store.save("raiz", listOf("A"), draft))
        assertEquals(mapOf("raiz" to listOf("A")), GreenlightStore(File(place, "greenlights.json")).edits.value)
    }
}
