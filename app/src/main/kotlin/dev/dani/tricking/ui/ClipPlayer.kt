package dev.dani.tricking.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import dev.dani.tricking.ClipInfo
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/** Plays one clip in a loop, and goes through it frame by frame. The frames count from 0. */
@Stable
@OptIn(UnstableApi::class)
class ClipPlayer(context: Context, val clip: ClipInfo, private val start: Long = 0, playing: Boolean = true, full: Boolean = false) {
    var state by mutableStateOf("Loading")
        private set
    var playing by mutableStateOf(playing)
        private set
    var full by mutableStateOf(full)

    /** The frame on screen, or the one on its way there. */
    var frame by mutableIntStateOf(0)
        private set
    var arrived by mutableStateOf(true)
        private set

    /** How many there are, and 0 until the first one is there. */
    var frames by mutableIntStateOf(0)
        private set

    /** Whether it stands still: paused, or held by a finger on the line. */
    val still get() = held || !playing
    private var held by mutableStateOf(false)

    private var ahead = false // the picture has gone on without the player's clock
    private var fps = 0f
    private var visible = false

    // The player's own surface, whichever view shows it: a paused clip that moves to another view or is resized keeps its
    // picture. With a new surface a paused player shows the next frame.
    val texture = SurfaceTexture(false)
    private val surface = Surface(texture)
    private val main = Handler(Looper.getMainLooper())
    private val player = ExoPlayer.Builder(context) { handler, listener, _, _, _ ->
        arrayOf(FrameRenderer(MediaCodecVideoRenderer.Builder(context).setEventHandler(handler).setEventListener(listener)) { main.post { came(it) } })
    }.setMediaSourceFactory(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context), ExtractorsFactory { arrayOf(ClipExtractor()) })).build().apply {
        setVideoSurface(surface)
        setMediaItem(MediaItem.fromUri("asset:///clips/${clip.id}.mp4"), start)
        repeatMode = Player.REPEAT_MODE_ONE
        addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { state = "Ready" }
            override fun onPlayerError(error: PlaybackException) { state = "Failed" }
        })
        prepare()
    }

    private fun came(us: Long) {
        fps = player.videoFormat?.frameRate ?: return
        frames = (player.duration * fps / 1000).roundToInt()
        val n = (us * fps / 1_000_000).roundToInt()
        if (arrived || n == frame || ahead && n > frame) {
            frame = n
            arrived = true
        }
    }

    fun toggle() {
        playing = !playing
        settle()
    }

    /** The next frame, or with -1 the one before: from the one on screen, or from the one on its way there. */
    fun step(by: Int) {
        if (playing) toggle()
        goTo(frame + by)
    }

    /** Shows frame [n]. After the last comes the first. */
    fun goTo(n: Int) {
        if (frames == 0) return
        val by = n.mod(frames) - frame
        if (by == 0) return
        frame += by
        if (still && by in 1..30 && (arrived || ahead)) { // a short way forward takes no seek
            ahead = true
            arrived = false
            player.createMessage(player.getRenderer(0)).setType(FrameRenderer.GO_ON).setPayload(by).send()
        } else {
            seek()
        }
    }

    private fun seek() {
        ahead = false
        arrived = false
        // The first frame shown is the first one after the place, so any place between two frames will do. But the player
        // ignores a seek to the millisecond it is at: of two such places, the one further off.
        val place = listOf(.25f, .75f).map(::before).maxBy { abs(it - player.currentPosition) }
        if (place == player.currentPosition) player.seekTo(place + 1) // the first frame has only one place, so it leaves that first
        player.seekTo(place)
    }

    fun hold(still: Boolean) {
        held = still
        settle()
    }

    fun onScreen(yes: Boolean) {
        visible = yes
        if (yes && player.playerError != null) { // another app may have taken the decoder meanwhile, so try again
            state = "Loading"
            if (frames > 0) seek()
            player.prepare()
        }
        settle()
    }

    private fun settle() {
        if (!still && ahead) seek() // or it would stand still until the clock is there too
        player.isScrubbingModeEnabled = still // seeks then wait for each other, and none is lost
        player.playWhenReady = playing && visible
    }

    /** A place [by] of a frame before the one on screen. */
    private fun before(by: Float) = ((frame - by) * 1000 / fps).toLong().coerceAtLeast(0)

    /** Where to start to have the same frame again. */
    private fun place() = if (fps == 0f) start else before(.5f)

    private fun release() {
        player.release()
        surface.release()
        texture.release()
    }

    companion object {
        @Composable
        fun of(clip: ClipInfo): ClipPlayer {
            val context = LocalContext.current
            val saver = listSaver<ClipPlayer, Any>({ listOf(it.place(), it.playing, it.full) }) { (start, playing, full) ->
                ClipPlayer(context, clip, start as Long, playing as Boolean, full as Boolean)
            }
            val player = rememberSaveable(clip.id, saver = saver) { ClipPlayer(context, clip) }
            DisposableEffect(player) { onDispose { player.release() } }
            LifecycleStartEffect(player) {
                player.onScreen(true)
                onStopOrDispose { player.onScreen(false) }
            }
            return player
        }
    }
}

/**
 * Tells of each frame it shows, and shows the next ones while paused too when told to [GO_ON]. They are decoded already, while a
 * seek starts again from the last keyframe, which in these clips can be 250 frames back.
 */
@OptIn(UnstableApi::class)
private class FrameRenderer(builder: Builder, private val came: (Long) -> Unit) : MediaCodecVideoRenderer(builder) {
    private var more = 0
    private var seeking = true

    override fun handleMessage(type: Int, message: Any?) {
        if (type == GO_ON) more += message as Int else super.handleMessage(type, message)
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        more = 0
        seeking = true
    }

    override fun processOutputBuffer(
        positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?, bufferIndex: Int, bufferFlags: Int,
        sampleCount: Int, timeUs: Long, isDecodeOnly: Boolean, isLast: Boolean, format: Format,
    ): Boolean {
        if (more == 0 || seeking || codec == null) {
            return super.processOutputBuffer(
                positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, sampleCount, timeUs, isDecodeOnly, isLast, format,
            )
        }
        more--
        renderOutputBufferV21(codec, bufferIndex, timeUs - outputStreamOffsetUs, System.nanoTime())
        return true
    }

    override fun renderOutputBufferV21(codec: MediaCodecAdapter, index: Int, timeUs: Long, releaseNs: Long) {
        super.renderOutputBufferV21(codec, index, timeUs, releaseNs)
        seeking = false
        came(timeUs)
    }

    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long, isListenerRegistered: Boolean) =
        if (more > 0) Renderer.DEFAULT_DURATION_TO_PROGRESS_US else super.getDurationToProgressUs(positionUs, elapsedRealtimeUs, isListenerRegistered)

    companion object {
        const val GO_ON = Renderer.MSG_CUSTOM_BASE
    }
}

/**
 * The last frames before a keyframe come after it in the file, and Media3 1.8.0 may then start from that keyframe, which is too late
 * to show them. So it looks for the keyframe from a little earlier.
 */
@OptIn(UnstableApi::class)
private class ClipExtractor(private val mp4: Extractor = Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED)) : Extractor by mp4 {
    override fun seek(position: Long, timeUs: Long) = mp4.seek(position, (timeUs - 300_000).coerceAtLeast(0))
}
