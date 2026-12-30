package dev.dani.tricking

import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.dani.tricking.ui.Look
import dev.dani.tricking.ui.Stage
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The tricks in 3D: one body from the app's files, and how it moves in each trick, read when it is first looked at. */
class Figures(private val assets: AssetManager, private val settings: SharedPreferences, private val moves: AssetManager = assets) {
    private val body by lazy {
        val print = CompletableFuture.supplyAsync { read("print") { assets.open("figures/print.webp").use(BitmapFactory::decodeStream) } } // while the body is read
        Body(assets.open("body.bin").use { it.readBytes() }, print.get())
    }
    private val kept = LruCache<String, Figure>(12)
    private val there = ConcurrentHashMap<String, Boolean>()

    /** Whether this [trick] is there in 3D. Its file is asked for: a list of them all takes Android 30 ms or more, and the first page would wait for that. */
    operator fun contains(trick: Trick): Boolean = there.getOrPut(trick.id) {
        try { moves.open("figures/${trick.id}.bin").close(); true } catch (_: IOException) { false }
    }

    /** Whether any trick is. Whoever has only the code has none. */
    fun any(catalogue: Catalogue) = catalogue.tricks.any { it in this }

    /** Whether a trick's page opens in 3D: as the last one was left. */
    var first: Boolean
        get() = settings.getBoolean("3D", false)
        set(value) = settings.edit { putBoolean("3D", value) }

    /** What the body wears, by name, in every trick. */
    var outfit by mutableStateOf(settings.getString("outfit", null))
        private set

    fun wear(outfit: Outfit) {
        this.outfit = outfit.name
        settings.edit { putString("outfit", outfit.name) }
    }

    /** The body, which has all the outfits, while it stands. */
    suspend fun standing(): Figure = withContext(Dispatchers.Default) { standing }
    private val standing by lazy { Figure(body, assets.open("standing.bin").use { it.readBytes() }) }

    /** Where the last one was looked at from. */
    var look = Look()

    /** How the body moves in the trick with this [id], or null if that can't be shown. */
    suspend fun load(id: String): Figure? = kept[id] ?: withContext(Dispatchers.Default) {
        read(id) { Figure(body, moves.open("figures/$id.bin").use { it.readBytes() }).also { kept.put(id, it) } }
    }

    /** Which frames of its clip show the same moments as the [trick] in 3D, or null if nobody has found that out. */
    suspend fun moments(trick: Trick): Moments? = withContext(Dispatchers.Default) {
        read("moments") { Moments.parse(moves.open("figures/${trick.id}.json").bufferedReader().use { it.readText() }) }?.takeIf { it.clip == trick.clip?.id }
    }

    /** Does beforehand what the first figure takes longest for, so that it is there at once. If it can't, that figure does it all itself. */
    suspend fun prepare() = withContext<Unit>(Dispatchers.Default) {
        launch { Stage.prepare(null) } // while the body is read
        read("body") { body }?.let { Stage.prepare(it) }
    }

    /** What comes of a file, or null, with a line in the log, if it is not there or no good. */
    private inline fun <T> read(name: String, make: () -> T): T? = try { make() } catch (e: Exception) { Log.w("Figures", "$name: $e"); null }
}
