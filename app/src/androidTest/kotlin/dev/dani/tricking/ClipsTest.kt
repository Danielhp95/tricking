package dev.dani.tricking

import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every clip in the app opens and shows a picture on this device. */
class ClipsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun everyClipPlays() {
        val app = instrumentation.targetContext.applicationContext as App
        val clips = (app.catalogue.tricks.mapNotNull { it.clip } + app.catalogue.glossary.flatMap { it.terms }.mapNotNull { it.clip }).map { it.id }.distinct()
        val bad = mutableListOf<String>()
        clips.chunked(clips.size / 4 + 1).map { some -> Thread { some.mapNotNull(::fault).let { synchronized(bad) { bad += it } } }.apply { start() } }.forEach { it.join() }
        assertEquals("of ${clips.size}", emptyList<String>(), bad)
    }

    /** What keeps a clip from showing a picture; null if nothing does. */
    private fun fault(id: String): String? {
        val shown = CountDownLatch(1)
        var error: PlaybackException? = null
        lateinit var player: ExoPlayer
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(instrumentation.targetContext).build().apply {
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() = shown.countDown()
                    override fun onPlayerError(e: PlaybackException) { error = e; shown.countDown() }
                })
                setVideoSurface(surface)
                setMediaItem(MediaItem.fromUri("asset:///clips/$id.mp4"))
                prepare()
            }
        }
        val inTime = shown.await(15, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { player.release() }
        surface.release()
        texture.release()
        return error?.let { "$id: ${it.errorCodeName}" } ?: if (inTime) null else "$id: no picture in 15 s"
    }
}
