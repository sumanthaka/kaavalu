package app.homecctv

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Plays an RTSP URL from cctv-server. Shows a spinner while loading and retries
 * automatically after errors (e.g. when the phone switches networks).
 * [onPlayer] receives the player, e.g. to read the playback position.
 * [reserveMs] is how much video to load before playing, at the start and after a gap.
 */
private const val MAX_RETRIES = 3

@OptIn(UnstableApi::class)
@Composable
fun RtspVideo(
    url: String,
    modifier: Modifier = Modifier,
    muted: Boolean = true,
    reserveMs: Int = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    onPlayer: (ExoPlayer) -> Unit = {},
) {
    val context = LocalContext.current
    var ready by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(false) }
    var failures by remember(url) { mutableStateOf(0) }
    // The server turned this recording away: other devices are using all the slots.
    var busy by remember(url) { mutableStateOf(false) }
    val player = remember(url) {
        val loadControl = DefaultLoadControl.Builder().setBufferDurationsMs(
            DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
            reserveMs, maxOf(reserveMs, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS),
        ).build()
        ExoPlayer.Builder(context).setLoadControl(loadControl).build().apply {
            setMediaSource(
                RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(15_000)
                    .createMediaSource(MediaItem.fromUri(url))
            )
            volume = if (muted) 0f else 1f
            playWhenReady = true
            prepare()
        }
    }
    // Sound follows the enlarged camera without rebuilding the player.
    LaunchedEffect(player, muted) { player.volume = if (muted) 0f else 1f }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) ready = true
                loading = state == Player.STATE_BUFFERING
            }
            override fun onPlayerError(error: PlaybackException) {
                ready = false
                // Media3 reports a refused request as e.g. "OPTIONS 453". Don't retry by
                // itself: that would only take a slot back from another device.
                if (generateSequence<Throwable>(error) { it.cause }.any { it.message?.endsWith(" 453") == true }) busy = true
                else failures++
            }
        }
        player.addListener(listener)
        onPlayer(player)
        onDispose { player.removeListener(listener); player.release() }
    }
    // Stop streaming while the app is in the background; reconnect when it comes back.
    // (Otherwise the stream silently stalls and the tile stays black.)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> { player.stop(); ready = false }
                Lifecycle.Event.ON_START -> if (player.playbackState == Player.STATE_IDLE && !busy) { failures = 0; player.prepare() }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Watchdog: if the picture stops moving for 15 s while it should be playing, reconnect.
    LaunchedEffect(player) {
        var last = -1L
        var still = 0
        while (true) {
            delay(5_000)
            val moving = player.currentPosition != last
            last = player.currentPosition
            still = if (player.playWhenReady && player.playbackState == Player.STATE_READY && !moving) still + 1 else 0
            if (still >= 3 && !busy) { still = 0; ready = false; player.stop(); failures++ }
        }
    }
    // Only forget earlier failures after a minute of smooth playing, so a stream that
    // keeps connecting and then dropping still runs out of retries.
    LaunchedEffect(ready) {
        if (ready) { delay(60_000); failures = 0 }
    }
    // Retry after 2, 4 and 8 seconds; then stop and let the user press Retry,
    // so a broken stream never keeps hammering the NVR.
    LaunchedEffect(failures) {
        if (failures in 1..MAX_RETRIES) {
            delay(1_000L shl failures)
            player.prepare()
        }
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        if (!ready) {
            if (busy) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                    Text("Recordings are playing on another device", color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { busy = false; failures = 0; player.prepare() }, shape = RoundedCornerShape(50)) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
            } else if (failures > MAX_RETRIES) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Can't load video", color = Color.White, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { failures = 0; player.prepare() }, shape = RoundedCornerShape(50)) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
            } else CircularProgressIndicator(color = Color.White)
        } else if (loading) CircularProgressIndicator(color = Color.White)
    }
}
