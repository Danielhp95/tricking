package dev.dani.tricking.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import dev.dani.tricking.App
import dev.dani.tricking.Figure
import dev.dani.tricking.Figures
import kotlin.math.PI

/** Plays a trick in 3D in a loop, goes through it frame by frame, and is looked at from wherever a finger turns it. */
@Stable
class FigurePlayer(start: Float = 0f, playing: Boolean = true, full: Boolean = false, look: Look = Look(), private val turned: (Look) -> Unit = {}) :
    FramePlayer(start, playing, full) {
    var figure by mutableStateOf<Figure?>(null)
    override val frames get() = figure?.frames ?: 0
    override val fps get() = figure?.fps ?: 0f
    var look by mutableStateOf(look)
        private set

    /** Goes on around it and further up by so many radians, and this many times closer. */
    fun turn(around: Float, up: Float, closer: Float) {
        look = Look((look.around + around) % (2 * PI.toFloat()), (look.up + up).coerceIn(-HIGHEST, HIGHEST), (look.close * closer).coerceIn(.6f, 4f))
        turned(look)
    }

    private fun came(drawn: Boolean) { state = if (drawn) "Ready" else "Failed" }
    override fun has(n: Int) = state == "Ready"

    companion object {
        private const val HIGHEST = 1.5f // almost straight from above, or from below

        @Composable
        fun of(id: String, start: Float = 0f): FigurePlayer {
            val figures = figures
            val turned = { look: Look -> figures.look = look.copy(close = 1f) } // the next trick is seen from the same side, and all of it
            val saver = listSaver<FigurePlayer, Any>({ listOf(it.time, it.playing, it.full, it.look.around, it.look.up, it.look.close) }) { kept ->
                FigurePlayer(kept[0] as Float, kept[1] as Boolean, kept[2] as Boolean, Look(kept[3] as Float, kept[4] as Float, kept[5] as Float), turned)
            }
            val player = rememberSaveable(id, saver = saver) { FigurePlayer(start, look = figures.look, turned = turned) }
            LaunchedEffect(player) { figures.load(id)?.let { player.figure = it } ?: player.came(false) }
            Play(player)
            return player
        }

        @Composable
        internal fun Picture(player: FigurePlayer, modifier: Modifier, along: Boolean = false, behind: Color = MaterialTheme.colorScheme.surfaceVariant, outfit: String? = figures.outfit) {
            val colors = MaterialTheme.colorScheme
            val now by rememberUpdatedState(player) // the picture of one trick stays until the next one's is there
            AndroidView({ context -> FigureView(context) { figure, drawn -> ContextCompat.getMainExecutor(context).execute { if (now.figure === figure) now.came(drawn) } } }, modifier) { view ->
                player.figure?.let { view.show(Scene(it, it.body.outfit(outfit), player.time, player.look, colors.dyes, colors.outline, behind, along)) }
            }
        }
    }
}

val figures: Figures @Composable get() = (LocalContext.current.applicationContext as App).figures

/** One finger turns the figure, by a degree for each dp, and two bring it closer. */
fun Modifier.turns(player: FigurePlayer) = pointerInput(player) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var way = Offset.Zero
        var moved = false
        do {
            val event = awaitPointerEvent()
            val pan = event.calculatePan()
            way += pan
            moved = moved || event.changes.count { it.pressed } > 1 || way.getDistance() > viewConfiguration.touchSlop
            if (moved) {
                val by = PI.toFloat() / 180 / density
                player.turn(-pan.x * by, pan.y * by, event.calculateZoom())
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Where a figure is drawn. */
@SuppressLint("ViewConstructor")
private class FigureView(context: Context, private val came: (Figure, Boolean) -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private var screen: Stage.Screen? = null
    private var scene: Scene? = null

    init { surfaceTextureListener = this }

    fun show(scene: Scene) {
        this.scene = scene
        screen?.show(scene)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        screen = Stage.Screen(surface, width, height, came).also { on -> scene?.let(on::show) }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) { screen?.size(width, height) }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        screen?.end()
        screen = null
        return false // the screen lets go of it once nothing is drawn there any more
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
