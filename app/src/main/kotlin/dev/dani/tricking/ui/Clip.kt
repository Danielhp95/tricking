package dev.dani.tricking.ui

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.dani.tricking.ClipInfo
import dev.dani.tricking.R

/** A clip from the app's files, looping without sound. A tap pauses it. */
@OptIn(UnstableApi::class)
@Composable
fun Clip(info: ClipInfo, label: String, modifier: Modifier = Modifier) = key(info.id) {
    val context = LocalContext.current
    var playing by rememberSaveable { mutableStateOf(true) }
    var state by remember { mutableStateOf("Loading") }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri("asset:///clips/${info.id}.mp4"))
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { state = "Ready" }
                override fun onPlayerError(error: PlaybackException) { state = "Failed" }
            })
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleStartEffect(playing) {
        player.playWhenReady = playing
        onStopOrDispose { player.playWhenReady = false }
    }
    val cover by animateFloatAsState(if (state == "Ready") 0f else 1f, tween(180))
    val background = MaterialTheme.colorScheme.surfaceVariant
    // As wide as the screen, but on a phone held sideways no taller than most of it.
    val tallest = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * .7f).toDp() }
    Box(
        modifier.fillMaxWidth().wrapContentWidth().heightIn(max = tallest).aspectRatio(info.w.toFloat() / info.h)
            .background(background)
            .clickable(onClickLabel = if (playing) "Pause" else "Play") { playing = !playing }
            .semantics {
                contentDescription = label
                stateDescription = if (state != "Ready") state else if (playing) "Playing" else "Paused"
            },
        Alignment.Center,
    ) {
        AndroidView({ TextureView(it).also(player::setVideoTextureView) }, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(background)) // gone once the first picture is there
        if (state == "Failed") Quiet("This clip won't play on this phone.", Modifier.padding(EDGE))
        if (!playing) {
            Icon(
                painterResource(R.drawable.ic_play), null,
                Modifier.background(Color(0x99000000), CircleShape).padding(14.dp).size(32.dp), tint = Color.White,
            )
        }
    }
}
