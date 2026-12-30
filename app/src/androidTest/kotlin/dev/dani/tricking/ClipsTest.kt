package dev.dani.tricking

import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.Reel
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every clip in the app plays on this device, and has as many frames as where its moments were looked up: in parts, which several can share. */
@RunWith(Parameterized::class)
class ClipsTest(private val part: Int) {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App

    @Test fun everyClipPlays() {
        val all = (app.catalogue.tricks.mapNotNull { it.clip } + app.catalogue.glossary.flatMap { it.terms }.mapNotNull { it.clip }).map { it.id }.distinct()
        val clips = all.filterIndexed { i, _ -> i % PARTS == part }
        val bad = mutableListOf<String>()
        val next = AtomicInteger()
        List(4) { Thread { generateSequence { clips.getOrNull(next.getAndIncrement()) }.mapNotNull(::fault).forEach { synchronized(bad) { bad += it } } } }.onEach(Thread::start).forEach(Thread::join)
        assertEquals("of ${clips.size}", emptyList<String>(), bad)
    }

    /** What keeps a clip from showing its first picture and, going back from there, its last; null if nothing does. */
    private fun fault(id: String): String? {
        val lock = Object()
        val reel = Reel({ app.assets.openFd("clips/$id.mp4") }, 0, true) { synchronized(lock) { lock.notify() } }
        fun there() = reel.frames > 0 && 0 in reel && reel.frames - 1 in reel
        val end = System.currentTimeMillis() + 300_000 // long, for a computer that has other things to do. That a decoder stands still, the reel says itself
        reel.start()
        synchronized(lock) { while (!there() && !reel.failed && System.currentTimeMillis() < end) lock.wait(1_000) }
        return (if (reel.failed) "$id failed" else if (!there()) "$id: no picture in five minutes" else in3D(id, reel.frames)).also { reel.end() }
    }

    /** What is wrong with the tricks in 3D that this clip shows, which has so many frames. */
    private fun in3D(clip: String, frames: Int) = runBlocking {
        app.catalogue.tricks.filter { it.clip?.id == clip && it in app.figures }.firstNotNullOfOrNull { trick ->
            val figure = app.figures.load(trick.id)
            val moments = app.figures.moments(trick)
            if (figure == null) "${trick.id} can't be read" else if (moments != null && moments.frames != listOf(frames, figure.frames)) "${trick.id}: its moments are of another clip" else null
        }
    }

    companion object {
        private const val PARTS = 4

        @JvmStatic
        @Parameterized.Parameters
        fun parts() = (0 until PARTS).toList()
    }
}
