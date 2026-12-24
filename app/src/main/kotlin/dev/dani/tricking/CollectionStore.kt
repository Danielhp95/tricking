package dev.dani.tricking

import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/** Tricks bookmarked together, by id, the latest last. [color] is a place in the theme's collection colours. */
@Serializable
data class TrickCollection(val id: String, val name: String, val color: Int, val tricks: List<String> = emptyList(), val showsAhead: Boolean = false)

/** The collections on this phone, in the order they were made. Every change says whether the phone could write it. */
class CollectionStore(file: File) {
    private val kept = Kept(file, serializer<List<TrickCollection>>(), emptyList())
    val all: StateFlow<List<TrickCollection>> = kept.now

    /** A new collection, with [trick] in it if there is one. */
    fun add(name: String, color: Int, trick: String? = null): Boolean = kept.set(all.value + TrickCollection(UUID.randomUUID().toString(), tidy(name), color, listOfNotNull(trick)))

    fun change(id: String, name: String, color: Int): Boolean = update(id) { it.copy(name = tidy(name), color = color) }

    /** Puts [trick] into a collection, or takes it out. */
    fun toggle(id: String, trick: String): Boolean = update(id) { it.copy(tricks = if (trick in it.tricks) it.tricks - trick else it.tricks + trick) }

    /** Whether its page shows the follow-ups too. */
    fun showAhead(id: String, on: Boolean): Boolean = update(id) { it.copy(showsAhead = on) }

    fun remove(id: String): Boolean = kept.set(all.value.filter { it.id != id })

    /** Brings a removed collection back to its place. */
    fun restore(collection: TrickCollection, at: Int): Boolean =
        if (all.value.any { it.id == collection.id }) true else kept.set(all.value.toMutableList().apply { add(at.coerceIn(0, size), collection) })

    private fun update(id: String, change: (TrickCollection) -> TrickCollection) = kept.set(all.value.map { if (it.id == id) change(it) else it })
}
