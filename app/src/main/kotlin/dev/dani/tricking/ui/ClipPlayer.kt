package dev.dani.tricking.ui

import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.dani.tricking.ClipInfo

/** Plays one clip in a loop, and goes through it frame by frame. */
@Stable
class ClipPlayer(private val assets: AssetManager, val clip: ClipInfo, start: Float = 0f, playing: Boolean = true, full: Boolean = false) :
    FramePlayer(start, playing, full) {
    override var frames by mutableIntStateOf(0)
        private set
    override var fps by mutableFloatStateOf(0f)
        private set

    /** What is on the screen: the frame it is at, or one before that until it comes. */
    var shot by mutableStateOf<Shot?>(null)
        private set
    override val arrived by derivedStateOf { shot?.n == frame }

    private val main = Handler(Looper.getMainLooper())
    private var reel: Reel? = null

    /** While it is out of sight, another app may need the decoder. The picture stays. */
    fun onScreen(yes: Boolean) {
        if (yes == (reel != null)) return
        reel?.end()
        reel = if (yes) reel() else null
    }

    private fun reel(): Reel {
        if (state == "Failed") state = "Loading"
        lateinit var reel: Reel
        reel = Reel({ assets.openFd("clips/${clip.id}.mp4") }, frame, still) { main.post { if (this.reel === reel) told(reel) } }
        return reel.apply { start() }
    }

    private fun told(reel: Reel) {
        if (reel.failed) state = "Failed"
        frames = reel.frames
        fps = reel.fps
        moved()
    }

    override fun ready(n: Int) = arrived && reel?.contains(n) == true
    override fun has(n: Int) = shot?.n == n && still || reel?.contains(n) == true

    override fun moved() {
        reel?.look(frame, still)?.let {
            shot = it
            state = "Ready"
        }
    }

    companion object {
        private var early: ClipPlayer? = null

        /** Starts on a [clip] whose page was just asked for, while that is still being put together. If the page doesn't take it over soon, it ends. */
        fun prepare(assets: AssetManager, clip: ClipInfo) {
            early?.onScreen(false)
            val player = ClipPlayer(assets, clip)
            early = player
            player.onScreen(true)
            player.main.postDelayed({ if (early === player) prepared(clip)?.onScreen(false) }, 1_000)
        }

        private fun prepared(clip: ClipInfo) = early?.takeIf { it.clip == clip }?.also { early = null }

        /** The one for this [clip]. Only while it is [here] it fetches pictures, and otherwise it keeps its place and the last one. */
        @Composable
        fun of(clip: ClipInfo, here: Boolean = true): ClipPlayer {
            val assets = LocalContext.current.applicationContext.assets
            val saver = listSaver<ClipPlayer, Any>({ listOf(it.time, it.playing, it.full) }) { (time, playing, full) ->
                ClipPlayer(assets, clip, time as Float, playing as Boolean, full as Boolean)
            }
            val player = rememberSaveable(clip.id, saver = saver) { prepared(clip) ?: ClipPlayer(assets, clip) }
            if (here) {
                remember(player) { Fetching(player) }
                LifecycleStartEffect(player) {
                    player.onScreen(true)
                    onStopOrDispose { player.onScreen(false) }
                }
                Play(player)
            }
            return player
        }
    }
}

/** Fetches a clip's pictures already while its page is being put together, and no longer once the page is gone or if it never comes. */
private class Fetching(private val player: ClipPlayer) : RememberObserver {
    init { Snapshot.withoutReadObservation { player.onScreen(true) } }

    override fun onRemembered() = Unit
    override fun onForgotten() = player.onScreen(false)
    override fun onAbandoned() = player.onScreen(false)
}
