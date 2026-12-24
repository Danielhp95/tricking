package dev.dani.tricking

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Something that stays on this phone in a [file] of its own. A file that can't be read is put aside, and [empty] takes its place. */
class Kept<T>(private val file: File, private val kind: KSerializer<T>, private val empty: T) {
    private var written = read()
    private val state = MutableStateFlow(written)
    val now: StateFlow<T> = state

    /** False if the phone could not write it. It still holds until the app is closed. */
    fun set(value: T): Boolean {
        state.value = value
        if (value == written) return true
        return try {
            val fresh = File(file.path + ".new")
            FileOutputStream(fresh).use {
                it.write(json.encodeToString(kind, value).toByteArray())
                it.fd.sync() // before it takes the old file's place: a power cut could leave zeros there otherwise
            }
            fresh.renameTo(file).also { if (it) written = value }
        } catch (e: IOException) {
            false
        }
    }

    private fun read(): T {
        if (!file.exists()) return empty
        return try {
            json.decodeFromString(kind, file.readText())
        } catch (e: SerializationException) {
            file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis()))
            empty
        }
    }

    private companion object { val json = Json { ignoreUnknownKeys = true } }
}
