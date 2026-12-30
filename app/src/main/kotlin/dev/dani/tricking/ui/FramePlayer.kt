package dev.dani.tricking.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.withContext

/** What plays in a loop and can be gone through frame by frame: a clip, or a trick in 3D. The frames count from 0. */
@Stable
abstract class FramePlayer(start: Float, playing: Boolean, full: Boolean) {
    /** "Loading", "Ready" or "Failed". */
    var state by mutableStateOf("Loading")
        protected set
    var playing by mutableStateOf(playing)
        private set
    var full by mutableStateOf(full)

    /** How many there are, and 0 until that is known. */
    abstract val frames: Int
    protected abstract val fps: Float

    /** Where it is, in frames. While it plays it is also between two of them. */
    val time get() = if (frames > 0) at % frames else at // a kept place may be beyond the end of a new clip
    private var at by mutableFloatStateOf(start)

    /** The frame on screen, or the one on its way there. */
    val frame by derivedStateOf { time.toInt() }
    open val arrived get() = true

    /** Whether it stands still: paused, or held by a finger on the line. */
    val still get() = held || !playing
    private var held by mutableStateOf(false)

    fun toggle() {
        playing = !playing
        rest()
    }

    /** The next frame, or with -1 the one before: from the one on screen, or from the one on its way there. */
    fun step(by: Int) {
        if (playing) toggle()
        goTo(frame + by)
    }

    /** Shows frame [n]. After the last comes the first. */
    fun goTo(n: Int) {
        touched++
        if (frames > 0) at = n.mod(frames).toFloat()
        moved()
    }

    fun hold(still: Boolean) {
        held = still
        rest()
    }

    private fun rest() {
        touched++
        if (still) at = frame.toFloat()
        moved()
    }

    /** How often somebody has stopped it, let it go on or taken it elsewhere. */
    var touched by mutableIntStateOf(0)
        private set

    /** Where it waits although it plays, because another one takes its place there or because it is to take another one's place from there. */
    private var stop: Float? = null

    /** Goes on for that many [seconds] if it plays, and then waits. Returns where that is. */
    fun stopIn(seconds: Float): Float = (if (still || frames == 0) time else (time + seconds * fps) % frames).also { stop = it }

    /** Waits at this [time], paused or to play on from there. */
    fun waitAt(time: Float, playing: Boolean) {
        this.playing = playing
        at = time
        stop = this.time
        moved()
    }

    fun goOn() { stop = null }

    /** Whether frame [n] is there, to be seen or, if it plays, to go on from. */
    abstract fun has(n: Int): Boolean

    /** Goes on by as much as has passed, unless it stands still or the frame there is not [ready]. */
    fun pass(seconds: Float) {
        if (still || frames == 0) return
        val next = stop?.takeIf { (it - time).mod(frames.toFloat()) <= seconds * fps } ?: ((time + seconds * fps) % frames)
        if (next.toInt() != frame && !ready(next.toInt())) return
        Snapshot.withMutableSnapshot { // nobody sees it at the new frame with the picture of the old one
            at = next
            moved()
        }
    }

    protected open fun ready(n: Int) = true

    /** It is at another frame, or it stands still now or no longer does. */
    protected open fun moved() = Unit

    companion object {
        /** Lets [player] go on for as long as it plays and is on the screen. The time is the screen's own: in a test Compose's clock stands still. */
        @Composable
        fun Play(player: FramePlayer) {
            val owner = LocalLifecycleOwner.current
            if (!player.still) LaunchedEffect(player, owner) {
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    withContext(AndroidUiDispatcher.Main) {
                        var last = 0L
                        while (true) withFrameNanos { now ->
                            if (last != 0L) player.pass((now - last) / 1e9f)
                            last = now
                        }
                    }
                }
            }
        }
    }
}
