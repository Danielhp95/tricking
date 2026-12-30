package dev.dani.tricking.ui

import android.content.pm.ActivityInfo
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.dani.tricking.ClipInfo
import dev.dani.tricking.R
import dev.dani.tricking.Trick
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

private val ClipInfo.shape get() = w.toFloat() / h
private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
private const val NO_3D = "This phone can't show it in 3D."
private const val AHEAD = .3f // seconds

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

/** A trick's clip, or the trick in 3D in its place, with a row under it to go through it frame by frame and to see it on the full screen. */
@Composable
fun ClipWithRow(trick: Trick) = key(trick.id) {
    val clip = trick.clip ?: ClipInfo(trick.id, 4, 3)
    val figures = figures
    val both = trick.clip != null && trick in figures
    var figure by rememberSaveable { mutableStateOf(figures.first) }
    val solid = if (both) figure else trick.clip == null
    var shown by remember { mutableStateOf(solid) } // the one before stays until this one's picture is there
    val film = trick.clip?.let { ClipPlayer.of(it, here = !solid || !shown) }
    val model = if (solid || shown) FigurePlayer.of(trick.id) else null
    val player = (if (shown) model else film)!!
    val next = if (solid == shown) null else if (solid) model else film
    val fading = remember(player) { Animatable(1f) }
    var left by rememberSaveable { mutableStateOf<Pair<Float, Float>?>(null) } // where the clip and the figure were when one last took the other's place
    LaunchedEffect(player, next) {
        fading.snapTo(1f) // whoever changed their mind sees it as before
        player.goOn()
        if (film == null || model == null || next == null) return@LaunchedEffect
        val moments = figures.moments(trick)
        val (from, to) = left?.run { if (shown) second to first else this } ?: (null to 0f)
        fun place(time: Float) = when {
            time == from || player.frames == 0 || moments?.fit(film.frames, model.frames) != true -> to // nothing has moved since, or nobody knows better
            shown -> moments.clip(time, last = left?.first)
            else -> moments.figure(time)
        }.let { if (player.still) round(it) else it }
        snapshotFlow { listOf(player.touched, player.full, film.frames, model.frames) }.collectLatest {
            player.goOn()
            if (player.full) return@collectLatest
            // A clip takes a while to come. So it waits a little further on, and the figure goes on to there at most: the clip might never catch up with it.
            next.waitAt(place(player.stopIn(if (next === film) AHEAD else 0f)), player.playing)
            snapshotFlow { next.state == "Failed" || next.has(place(player.time).toInt()) }.first { it }
            next.waitAt(place(player.time), player.playing)
            next.goOn()
            left = film.time to model.time
            fading.animateTo(0f, tween(80))
            shown = solid
        }
    }
    // A finger that starts at the edge of the screen turns the figure too, and doesn't go back.
    val edges = if (shown) Modifier.systemGestureExclusion() else Modifier
    WithRow(player, clip, if (shown) "${trick.name} in 3D" else "${trick.name} clip", edges, next, fading::value) {
        if (both) Other(if (solid) "Clip" else "3D") {
            figure = !solid
            figures.first = !solid // the next trick opens like this one
        }
    }
}

/** What else there is to see here, in a corner of the picture. */
@Composable
private fun BoxScope.Other(name: String, tap: () -> Unit) = Box(Modifier.align(Alignment.TopEnd).clickable(null, null, role = Role.Button, onClick = tap).padding(10.dp)) {
    Text(name, Modifier.background(Color(0x99000000), CORNERS).padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
}

/** A trick in 3D, looping, to be paused, stepped and turned like the one on its page, but from closer by. While it is paused, a small sign in the corner says so. */
@Composable
fun FigureAlone(trick: Trick, modifier: Modifier) {
    val player = FigurePlayer.of(trick.id)
    Box(modifier.taps(player, "${trick.name} in 3D"), Alignment.BottomEnd) {
        FigurePlayer.Picture(player, Modifier.fillMaxSize(), along = true, MaterialTheme.colorScheme.surface)
        if (player.state == "Failed") Quiet(NO_3D, Modifier.align(Alignment.Center))
        else if (!player.playing) Icon(painterResource(R.drawable.ic_play), null, Modifier.padding(4.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WithRow(player: FramePlayer, clip: ClipInfo, label: String, edges: Modifier, next: FramePlayer?, share: () -> Float, corner: @Composable BoxScope.() -> Unit) {
    if (player.full) OverPage { FullScreen(player, label) }
    var height by remember { mutableIntStateOf(0) }
    // The page keeps the room of what the full screen shows, or it would scroll up.
    if (covered) Spacer(Modifier.height(with(LocalDensity.current) { height.toDp() }))
    else Column(Modifier.onSizeChanged { height = it.height }.asWideAsFits(clip, least = 250.dp)) { // the row needs it, also under an upright clip
        Box(Modifier.asWideAsFits(clip)) {
            Picture(player, edges.aspectRatio(clip.shape).taps(player, label), next, share)
            corner()
        }
        if (player.state != "Failed") PlayerRow(player, "Full screen", R.drawable.ic_full) { player.full = true }
    }
}

/** As wide as the page, but on a phone held sideways no taller than most of the screen. */
@Composable
private fun Modifier.asWideAsFits(clip: ClipInfo, least: Dp = 0.dp): Modifier {
    val widest = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * .7f * clip.shape).toDp() }
    return fillMaxWidth().wrapContentWidth().widthIn(max = widest.coerceAtLeast(least))
}

/** A tap in the middle plays or pauses. On the left it goes one frame back, and on the right one further; held there, it goes on. */
@Composable
private fun Modifier.taps(player: FramePlayer, label: String): Modifier {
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
    }.then(if (player is FigurePlayer) Modifier.turns(player) else Modifier).semantics(mergeDescendants = true) { // one thing of its own, also in a row that can be tapped
        contentDescription = label
        onClick(if (player.playing) "Pause" else "Play") { player.toggle(); true }
        stateDescription = if (player.state != "Ready") player.state else if (player.playing) "Playing" else "Paused"
    }
}

/** Goes on [by] frames at a time, each once the one before has come. With 0 it rests. */
@Composable
private fun Steps(player: FramePlayer, by: Int) = LaunchedEffect(player, by) {
    while (by != 0) {
        player.step(by)
        delay(80)
        snapshotFlow { player.arrived }.first { it }
    }
}

/** What a [player] shows. The one that is [next] in its place is there already, under it, and seen as far as its own picture's [share] goes down. */
@Composable
private fun Picture(player: FramePlayer, modifier: Modifier, next: FramePlayer? = null, share: () -> Float = { 1f }) {
    val cover by animateFloatAsState(if (player.state == "Ready") 0f else 1f, tween(80))
    val background = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.background(background), Alignment.Center) {
        for (each in listOfNotNull(next, player)) key(each) {
            val place = Modifier.fillMaxSize().graphicsLayer { alpha = if (each === next) 1f else share() }
            when (each) {
                is ClipPlayer -> Spacer(place.testTag("clip").drawBehind {
                    each.shot?.let { drawContext.canvas.nativeCanvas.drawBitmap(it.picture, null, RectF(0f, 0f, size.width, size.height), SMOOTH) }
                })
                is FigurePlayer -> FigurePlayer.Picture(each, place)
            }
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(background)) // gone once the first picture is there
        if (player.state == "Failed") Quiet(if (player is ClipPlayer) "This clip won't play on this phone." else NO_3D, Modifier.padding(EDGE))
    }
}

/** The clip over the whole page, on black. A wide one turns the phone. */
@Composable
private fun FullScreen(player: FramePlayer, label: String) {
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
        if (player is ClipPlayer && player.clip.w > player.clip.h) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
    LaunchedEffect(player) { // whether it has arrived is not read while composing, or that would start again with every picture
        snapshotFlow { player.still to player.arrived }.collectLatest { (still, _) ->
            row = true
            if (!still) {
                delay(2_000)
                row = false
            }
        }
    }
    WhiteOnBlack {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // A swipe is no tap, wherever it ends.
            Box(Modifier.fillMaxSize().taps(player, label).pointerInput(Unit) { detectDragGestures { _, _ -> } }, Alignment.Center) {
                Picture(player, if (player is ClipPlayer) Modifier.aspectRatio(player.clip.shape) else Modifier.fillMaxSize())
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
private fun PlayerRow(player: FramePlayer, turnLabel: String, @DrawableRes turnIcon: Int, turn: () -> Unit) =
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
private fun Line(player: FramePlayer, modifier: Modifier) {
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
private fun StepTap(@DrawableRes icon: Int, label: String, player: FramePlayer, by: Int) {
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
