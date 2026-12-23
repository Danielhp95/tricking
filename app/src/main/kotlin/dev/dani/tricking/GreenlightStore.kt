package dev.dani.tricking

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The greenlights changed on this phone, by trick. A trick that is not here shows its draft. */
class GreenlightStore(private val file: File) {
    private var written = read()
    private val state = MutableStateFlow(written)
    val edits: StateFlow<Map<String, List<String>>> = state

    /** Keep [lines] for the trick [id], or forget the edit if they are its [draft] again. False if the phone could not write them. */
    fun save(id: String, lines: List<String>, draft: List<String>): Boolean {
        val kept = lines.map { it.trim().replace(Regex("\\s+"), " ") }.filter(String::isNotEmpty)
        return update(if (kept == draft) state.value - id else state.value + (id to kept))
    }

    fun reset(id: String): Boolean = update(state.value - id)

    private fun update(edits: Map<String, List<String>>): Boolean {
        state.value = edits
        if (edits == written) return true
        return try {
            val fresh = File(file.path + ".new")
            FileOutputStream(fresh).use {
                it.write(Json.encodeToString(edits).toByteArray())
                it.fd.sync() // before it takes the old file's place: a power cut could leave zeros there otherwise
            }
            fresh.renameTo(file).also { if (it) written = edits }
        } catch (e: IOException) {
            false
        }
    }

    private fun read(): Map<String, List<String>> {
        if (!file.exists()) return emptyMap()
        return try {
            Json.decodeFromString(file.readText())
        } catch (e: SerializationException) {
            file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis()))
            emptyMap()
        }
    }
}
