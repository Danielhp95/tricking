package dev.dani.tricking.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.dani.tricking.ClipInfo
import dev.dani.tricking.R
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val ClipInfo.shape get() = w.toFloat() / h

/** A clip from the app's files, looping without sound. A tap pauses it. */
@Composable
fun Clip(clip: ClipInfo, label: String, modifier: Modifier = Modifier) = key(clip.id) {
    val player = ClipPlayer.of(clip)
    Box(modifier.asWideAsFits(clip).aspectRatio(clip.shape).taps(player, label), Alignment.Center) {
        Picture(player, Modifier.fillMaxSize())
        if (!player.playing) {
            Icon(
                painterResource(R.drawable.ic_play), null,
                Modifier.background(Color(0x99000000), CircleShape).padding(14.dp).size(32.dp), tint = Color.White,
            )
        }
    }
}

/** A clip with a row under it, to go through it frame by frame and to see it on the full screen. */
@Composable
fun ClipWithRow(clip: ClipInfo, label: String, modifier: Modifier = Modifier) = key(clip.id) {
    val player = ClipPlayer.of(clip)
    if (player.full) OverPage { FullScreen(player, label) }
    var height by remember { mutableIntStateOf(0) }
    // The picture can only be in one place, and changes it within one frame. The page keeps its room, or it would scroll up.
    if (covered) Spacer(Modifier.height(with(LocalDensity.current) { height.toDp() }))
    else Column(Modifier.onSizeChanged { height = it.height }.then(modifier).asWideAsFits(clip)) {
        Picture(player, Modifier.aspectRatio(clip.shape).taps(player, label))
        if (player.state != "Failed") PlayerRow(player, "Full screen", R.drawable.ic_full) { player.full = true }
    }
}

/** As wide as the page, but on a phone held sideways no taller than most of the screen. */
@Composable
private fun Modifier.asWideAsFits(clip: ClipInfo): Modifier {
    val widest = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * .7f * clip.shape).toDp() }
    return fillMaxWidth().wrapContentWidth().widthIn(max = widest)
}

/** A tap in the middle plays or pauses. On the left it goes one frame back, and on the right one further; held there, it goes on. */
@Composable
private fun Modifier.taps(player: ClipPlayer, label: String): Modifier {
    var going by remember(player) { mutableIntStateOf(0) }
    val buzz = LocalHapticFeedback.current
    Steps(player, going)
    return pointerInput(player) {
        fun side(at: Offset) = if (at.x < size.width / 3f) -1 else if (at.x > size.width * 2 / 3f) 1 else 0
        fun tap(at: Offset) = side(at).let { if (it == 0) player.toggle() else player.step(it) }
        detectTapGestures(
            onPress = {
                try { tryAwaitRelease() } finally { going = 0 }
            },
            onLongPress = { at ->
                going = side(at)
                if (going == 0) tap(at) else buzz.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onTap = ::tap,
        )
    }.semantics(mergeDescendants = true) { // one thing of its own, also in a row that can be tapped
        contentDescription = label
        onClick(if (player.playing) "Pause" else "Play") { player.toggle(); true }
        stateDescription = if (player.state != "Ready") player.state else if (player.playing) "Playing" else "Paused"
    }
}

/** Goes on [by] frames at a time, each once the one before has come. With 0 it rests. */
@Composable
private fun Steps(player: ClipPlayer, by: Int) = LaunchedEffect(player, by) {
    while (by != 0) {
        player.step(by)
        delay(80)
        snapshotFlow { player.arrived }.first { it }
    }
}

@Composable
private fun Picture(player: ClipPlayer, modifier: Modifier) {
    val cover by animateFloatAsState(if (player.state == "Ready") 0f else 1f, tween(180))
    val background = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.background(background), Alignment.Center) {
        AndroidView({ Screen(it, player.texture) }, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(background)) // gone once the first picture is there
        if (player.state == "Failed") Quiet("This clip won't play on this phone.", Modifier.padding(EDGE))
    }
}

/** Shows a player's own surface, and leaves it to the player afterwards. */
private class Screen(context: Context, private val texture: SurfaceTexture) : TextureView(context), TextureView.SurfaceTextureListener {
    init { surfaceTextureListener = this }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (surfaceTexture == null) setSurfaceTexture(texture)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = false
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}

/** The clip over the whole page, on black. A wide one turns the phone. */
@Composable
private fun FullScreen(player: ClipPlayer, label: String) {
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    val size = LocalWindowInfo.current.containerSize
    val before = remember { size }
    val bars = remember { WindowCompat.getInsetsController(activity.window, view) }
    var leaving by remember { mutableStateOf(false) }
    BackHandler { leaving = true }
    if (!leaving) LaunchedEffect(player.still) { // a swipe from the top brings the bars, and the next tap takes them away again
        bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    if (!leaving) DisposableEffect(Unit) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT // so that the first swipe back goes back
        if (player.clip.w > player.clip.h) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    } else LaunchedEffect(size) { // the page comes back once the phone has turned back, if it does
        if (size != before) delay(400)
        player.full = false
    }

    var row by remember { mutableStateOf(true) }
    LaunchedEffect(player.still, player.arrived) {
        row = true
        if (!player.still) {
            delay(2_000)
            row = false
        }
    }
    WhiteOnBlack {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // A swipe is no tap, wherever it ends.
            Box(Modifier.fillMaxSize().taps(player, label).pointerInput(Unit) { detectDragGestures { _, _ -> } }, Alignment.Center) {
                Picture(player, Modifier.aspectRatio(player.clip.shape))
            }
            AnimatedVisibility(row, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
                Box(Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))).windowInsetsPadding(BARS)) {
                    PlayerRow(player, "Leave full screen", R.drawable.ic_full_leave) { leaving = true }
                }
            }
        }
    }
}

/** What the clip can do, with [turn] to go into full screen or out of it. */
@Composable
private fun PlayerRow(player: ClipPlayer, turnLabel: String, @DrawableRes turnIcon: Int, turn: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = EDGE - 18.dp, end = EDGE - 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play, if (player.playing) "Pause" else "Play", tap = player::toggle)
        Line(player, Modifier.weight(1f))
        StepTap(R.drawable.ic_frame_back, "Frame back", player, -1)
        StepTap(R.drawable.ic_frame_forward, "Frame forward", player, 1)
        // Without a ripple, which would go on drawing the old place of the picture after it has left.
        Box(Modifier.size(48.dp).clickable(null, null, role = Role.Button, onClick = turn), Alignment.Center) {
            Icon(painterResource(turnIcon), turnLabel, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

/** How far the clip is. A finger on it goes to any other frame, and the clip is held still for as long as it drags. */
@Composable
private fun Line(player: ClipPlayer, modifier: Modifier) {
    val played = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outline
    val dot = with(LocalDensity.current) { 5.dp.toPx() }
    fun go(x: Float, width: Int) {
        val last = (player.frames - 1).coerceAtLeast(0)
        player.goTo(((x - dot) / (width - 2 * dot) * last).roundToInt().coerceIn(0, last))
    }
    DisposableEffect(player) { onDispose { player.hold(false) } } // a finger may still be on it when it goes
    Spacer(
        modifier.height(48.dp)
            .semantics {
                contentDescription = "Frame"
                if (player.frames == 0) return@semantics
                // A screen reader is not told of every frame while the clip plays.
                val frame = if (player.still) player.frame else Snapshot.withoutReadObservation { player.frame }
                stateDescription = "${frame + 1} of ${player.frames}"
                progressBarRangeInfo = ProgressBarRangeInfo(frame.toFloat(), 0f..player.frames - 1f)
                setProgress { player.goTo(it.roundToInt()); true }
            }
            .pointerInput(player) {
                detectHorizontalDragGestures({ player.hold(true) }, { player.hold(false) }, { player.hold(false) }) { finger, _ -> go(finger.position.x, size.width) }
            }
            .pointerInput(player) { detectTapGestures { go(it.x, size.width) } }
            .drawBehind {
                val here = Offset(dot + (size.width - 2 * dot) * player.frame / (player.frames - 1).coerceAtLeast(1), center.y)
                drawLine(rest, Offset(dot, center.y), Offset(size.width - dot, center.y), 2.dp.toPx(), StrokeCap.Round)
                drawLine(played, Offset(dot, center.y), here, 2.dp.toPx(), StrokeCap.Round)
                drawCircle(played, dot, here)
            },
    )
}

/** One frame further or back. Held, it goes on, a frame at a time as they come. */
@Composable
private fun StepTap(@DrawableRes icon: Int, label: String, player: ClipPlayer, by: Int) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    var going by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) { if (!pressed) going = false }
    Steps(player, if (going) by else 0)
    Box(
        Modifier.minimumInteractiveComponentSize().size(40.dp).clip(CircleShape)
            .combinedClickable(role = Role.Button, onLongClick = { going = true }, interactionSource = touch) { player.step(by) },
        Alignment.Center,
    ) { Icon(painterResource(icon), label, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}
