package dev.dani.tricking

import java.io.File
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.serializer

/** The greenlights changed on this phone, by trick. A trick that is not here shows its draft. */
class GreenlightStore(file: File) {
    private val kept = Kept(file, serializer<Map<String, List<String>>>(), emptyMap())
    val edits: StateFlow<Map<String, List<String>>> = kept.now

    /** Keep [lines] for the trick [id], or forget the edit if they are its [draft] again. False if the phone could not write them. */
    fun save(id: String, lines: List<String>, draft: List<String>): Boolean {
        val tidy = lines.map(::tidy).filter(String::isNotEmpty)
        return kept.set(if (tidy == draft) edits.value - id else edits.value + (id to tidy))
    }

    fun reset(id: String): Boolean = kept.set(edits.value - id)
}

/** Without spaces around it, and no more than one between two words. */
fun tidy(text: String) = text.trim().replace(Regex("\\s+"), " ")
