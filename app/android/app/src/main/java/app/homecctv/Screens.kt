package app.homecctv

import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.Orientation
import android.app.Activity
import android.content.res.Configuration
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val zone: ZoneId = ZoneId.systemDefault()
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")
private val timeSecFmt = DateTimeFormatter.ofPattern("h:mm:ss a")
private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM")

fun Instant.time(): String = atZone(zone).format(timeFmt)
fun Instant.timeSec(): String = atZone(zone).format(timeSecFmt)
fun LocalDate.label(): String = when (this) {
    LocalDate.now(zone) -> "Today"
    LocalDate.now(zone).minusDays(1) -> "Yesterday"
    else -> format(dayFmt)
}

/** Runs [block] off the main thread. */
suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(block) }

// ---------------------------------------------------------------- shared pieces

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(Brand.Live, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text("LIVE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}

@Composable
fun RoundIcon(icon: ImageVector, onClick: () -> Unit, description: String, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick, modifier = modifier,
        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White),
    ) { Icon(icon, description) }
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Brand.TextMuted)
        }
    }
}

/** Hides the status and navigation bars while shown (used for landscape full screen). */
@Composable
fun ImmersiveMode(enabled: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(enabled) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (enabled) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** True on mobile data (or any metered network): live view then uses the lighter stream. */
@Composable
fun onMeteredNetwork(): Boolean {
    val cm = LocalContext.current.getSystemService(android.net.ConnectivityManager::class.java)
    return remember { cm?.isActiveNetworkMetered ?: false }
}

@Composable
fun isLandscape() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

// ---------------------------------------------------------------- setup

@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val needKey = remember { Tailnet.loginRequired(context) }
    var key by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(Tailnet.server(context) ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Accept "100.1.2.3", "http://100.1.2.3:8080/" or a MagicDNS name.
    val address = server.trim().removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
    val ready = address.isNotEmpty() && ' ' !in address && (!needKey || key.startsWith("tskey-"))
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(72.dp).background(Brand.Navy, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Videocam, null, tint = Brand.Lens, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("Set up Kaavalu", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(if (needKey) "Enter these once. After that, the app opens straight to the cameras."
            else "Enter the server's address. This device is already signed in to Tailscale.",
            color = Brand.TextMuted, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = server, onValueChange = { server = it }, label = { Text("Server address") },
            placeholder = { Text("100.x.y.z") }, singleLine = true,
            supportingText = { Text("The CCTV server's Tailscale address") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
        )
        if (needKey) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = key, onValueChange = { key = it.trim() }, label = { Text("Setup key") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                supportingText = { Text("A Tailscale auth key, starts with tskey-") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = ready && !busy,
            onClick = {
                busy = true; error = null
                scope.launch {
                    io { Tailnet.setUp(context, key, address) }
                        .onSuccess { onDone() }
                        .onFailure { error = it.message ?: "Could not connect"; busy = false }
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Text("Connect", style = MaterialTheme.typography.labelLarge)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
    }
}

// ---------------------------------------------------------------- cameras

@Composable
fun CameraTile(cam: Camera, onOpen: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpen),
    ) {
        RtspVideo(Api.liveUrl(cam.id, main = false), Modifier.fillMaxSize())
        // Gradient so the name stays readable on bright daytime video.
        Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        LiveBadge(Modifier.align(Alignment.TopStart).padding(10.dp))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(cam.name, color = Color.White, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, null, tint = Color.White.copy(alpha = 0.8f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CamerasScreen(cameras: List<Camera>, onOpen: (Camera) -> Unit, onRecordings: () -> Unit) {
    // A plain scrolling column, not a lazy list: lazy lists drop tiles that scroll off
    // screen, which made each camera reconnect when scrolled back. With four cameras,
    // keeping all of them playing is cheap.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Portrait: as many 340 dp columns as fit. Landscape: a 2x2 grid that fits the height.
        val landscape = maxWidth > maxHeight
        val columns = if (landscape) 2 else maxOf(1, ((maxWidth - 32.dp) / 340.dp).toInt())
        val byWidth = (maxWidth - 32.dp - 14.dp * (columns - 1)) / columns - 1.dp // -1 dp: no rounding wrap
        val byHeight = (maxHeight - 76.dp - 14.dp - 16.dp) / 2 * (16f / 9f)
        val tileWidth = if (landscape) minOf(byWidth, byHeight) else byWidth
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
                Row(Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kaavalu", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                        Text("${cameras.size} cameras · live", style = MaterialTheme.typography.bodyMedium, color = Brand.TextMuted)
                    }
                    Button(onClick = onRecordings, shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White)) {
                        Icon(Icons.Default.History, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Recordings", style = MaterialTheme.typography.labelMedium)
                    }
                }
            // All tiles are children of one FlowRow, so a change in the number of columns
            // (rotation, tablet split screen) just moves them: no video reconnects.
            FlowRow(
                Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally),
                maxItemsInEachRow = columns,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                cameras.forEach { cam ->
                    key(cam.id) { Box(Modifier.width(tileWidth)) { CameraTile(cam) { onOpen(cam) } } }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- live

@Composable
fun LiveScreen(cam: Camera, onBack: () -> Unit, onRecordings: () -> Unit) {
    val landscape = isLandscape()
    val main = !onMeteredNetwork()
    ImmersiveMode(landscape)
    // One layout for both orientations, with the video always at the same place in it:
    // rotating only resizes the video, it never reconnects.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().then(if (landscape) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
            if (!landscape) ScreenHeader(cam.name, "Live · turn the phone sideways for full screen", onBack)
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Box(if (landscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    RtspVideo(Api.liveUrl(cam.id, main = main), Modifier.fillMaxSize())
                    if (!landscape) LiveBadge(Modifier.align(Alignment.TopStart).padding(12.dp))
                }
            }
            if (!landscape) {
                Button(
                    onClick = onRecordings,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(20.dp).height(60.dp),
                ) {
                    Icon(Icons.Default.History, null)
                    Spacer(Modifier.width(10.dp))
                    Text("Watch recordings", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (landscape) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, onBack, "Back")
                Spacer(Modifier.width(12.dp))
                Text(cam.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                LiveBadge()
            }
        }
    }
}

// ---------------------------------------------------------------- playback

@Composable
fun PlaybackScreen(
    cams: List<Camera>,
    initialFocus: Camera?,
    initialStart: Instant,
    earliestByCamera: Map<String, Instant>,
    onBack: () -> Unit,
) {
    // All cameras play the same moment, so you can follow someone from camera to camera.
    var start by remember { mutableStateOf(initialStart) }
    var focus by remember { mutableStateOf(initialFocus) }
    val players = remember { mutableMapOf<String, ExoPlayer>() }
    var position by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(initialStart.atZone(zone).toLocalDate()) }
    var events by remember { mutableStateOf<List<Detection>>(emptyList()) }
    val today = LocalDate.now(zone)
    val earliest = earliestByCamera.values.maxOrNull() // the range every camera still has
    val firstDay = earliest?.atZone(zone)?.toLocalDate() ?: today.minusDays(7)
    val landscape = isLandscape()
    ImmersiveMode(landscape && LocalConfiguration.current.screenWidthDp < 840)

    // The server lets only a few recordings play at once (across all devices), so with
    // more cameras than that, only the most recently chosen ones play; the rest show
    // "Tap to play".
    val limit = Api.maxPlaybacks
    val active = remember {
        mutableStateListOf<String>().apply { addAll((listOfNotNull(initialFocus) + cams).map { it.id }.distinct().take(limit)) }
    }
    var waiting by remember { mutableStateOf<String?>(null) }
    // While a clip is being saved it uses one playback slot, so one fewer video may play.
    var clipBusy by remember { mutableStateOf(false) }
    var clipFrom by remember { mutableStateOf<Instant?>(null) }
    val slots = if (clipBusy) limit - 1 else limit
    LaunchedEffect(waiting) {
        val id = waiting ?: return@LaunchedEffect
        delay(600) // let the replaced recording close first, so the server frees its slot
        active.add(id)
        waiting = null
    }
    fun play(cam: Camera) {
        if (cam.id in active || waiting != null || slots < 1) return
        if (active.size >= slots) {
            val out = active.firstOrNull { it != focus?.id } ?: return
            active.remove(out)
            players.remove(out)
        }
        waiting = cam.id
    }

    clipFrom?.let { from ->
        ClipDialog(cams, focus, from,
            freeSlot = {
                // Stop the least important video if the clip would need a fifth playback,
                // then give the server a moment to close it at the NVR.
                clipBusy = true
                var stopped = false
                while (active.size > limit - 1 && active.isNotEmpty()) {
                    val out = active.lastOrNull { it != focus?.id } ?: active.last()
                    active.remove(out)
                    players.remove(out)
                    stopped = true
                }
                if (stopped) delay(1_000)
            },
            onFinished = { clipBusy = false },
            onClose = { clipFrom = null })
    }
    // The clock follows the focused camera (or the first one playing).
    LaunchedEffect(start, focus) {
        while (true) {
            val id = focus?.id?.takeIf { it in active } ?: active.firstOrNull()
            position = (players[id] ?: players.values.firstOrNull())?.currentPosition ?: 0L
            delay(500)
        }
    }
    LaunchedEffect(day, focus) {
        val from = day.atStartOfDay(zone).toInstant()
        events = io { Api.detections(focus?.id, from, from.plus(Duration.ofDays(1)), 1000) }.getOrDefault(emptyList())
    }
    val playingNow = start.plusMillis(position)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var resumeAt: Instant? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) resumeAt = start.plusMillis(position)
            if (event == Lifecycle.Event.ON_START) resumeAt?.let { start = it; resumeAt = null }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Jumps show the new time at once but only reconnect the videos 1 s after the last
    // press or swipe, so tapping "+10 s" five times opens one set of recordings, not five.
    // (Opening too many at once made the NVR restart.)
    var pending by remember { mutableStateOf<Instant?>(null) }
    LaunchedEffect(pending) {
        val target = pending ?: return@LaunchedEffect
        delay(1_000)
        start = target
        pending = null
    }
    fun jump(to: Instant) {
        val latest = Instant.now().minusSeconds(20)
        val target = when {
            to.isAfter(latest) -> latest
            earliest != null && to.isBefore(earliest) -> earliest
            else -> to
        }
        pending = target
        paused = false
        day = target.atZone(zone).toLocalDate()
    }
    val playing = pending ?: playingNow
    fun setFocus(cam: Camera?) { focus = cam } // only the layout changes; streams keep playing
    @Composable
    fun Tile(cam: Camera, modifier: Modifier, big: Boolean) {
        val on = cam.id in active
        Box(modifier.clip(RoundedCornerShape(if (big) 0.dp else 10.dp)).clickable {
            if (on) setFocus(if (big) null else cam) else play(cam)
        }) {
            if (on) {
                RtspVideo(Api.playbackUrl(cam.id, start), Modifier.fillMaxSize(), muted = cam != focus, reserveMs = 5_000) {
                    players[cam.id] = it
                    it.playWhenReady = !paused
                }
            } else {
                Column(Modifier.fillMaxSize().background(Brand.Surface), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (waiting == cam.id) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White)
                    else Icon(Icons.Default.PlayArrow, null, Modifier.size(32.dp), tint = Color.White)
                    Text(if (waiting == cam.id) "Starting…" else "Tap to play", color = Brand.TextMuted, fontSize = 12.sp)
                }
            }
            Text(cam.name.removePrefix("Outside "), color = Color.White, fontSize = if (big) 14.sp else 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
    /**
     * All videos are children of one custom layout, in a fixed order. Enlarging a camera
     * or rotating only changes their sizes and positions, so no video reconnects.
     * Grid: two columns. Enlarged: the chosen camera full width, the others in a row
     * below, three across. Tiles keep their size however many cameras there are: extra
     * rows scroll up and down, extra cameras in the row scroll sideways.
     * When height is limited (landscape) tiles shrink so two rows fit, centred.
     */
    @Composable
    fun Videos(modifier: Modifier, scrollsItself: Boolean) {
        val f = focus
        val down = remember { LayoutScroll() }
        val across = remember { LayoutScroll() }
        Layout(
            content = { cams.forEach { cam -> key(cam.id) { Tile(cam, Modifier, big = cam == f) } } },
            modifier = modifier.clipToBounds()
                .scrollable(down.state, Orientation.Vertical, enabled = scrollsItself && f == null)
                .scrollable(across.state, Orientation.Horizontal, enabled = f != null),
        ) { measurables, c ->
            val gap = 4.dp.roundToPx()
            val n = measurables.size
            val rows = (n + 1) / 2
            val others = maxOf(1, n - 1)
            val across3 = minOf(others, 3)
            fun cell(w: Int) = (w - gap) / 2
            fun thumb(w: Int) = (w - gap * (across3 - 1)) / across3
            fun heightFor(w: Int): Int = if (f == null) {
                val shown = minOf(rows, 2)
                shown * (cell(w) * 9 / 16) + (shown - 1) * gap
            } else {
                w * 9 / 16 + gap + thumb(w) * 9 / 16
            }
            var w = c.maxWidth
            if (c.hasBoundedHeight && heightFor(w) > c.maxHeight) {
                w = (w.toLong() * c.maxHeight / heightFor(w)).toInt()
            }
            val contentH = if (f == null) rows * (cell(w) * 9 / 16 + gap) - gap else heightFor(w)
            val layoutH = if (c.hasBoundedHeight) maxOf(minOf(contentH, c.maxHeight), c.minHeight) else contentH
            down.max = maxOf(0, contentH - layoutH).toFloat()
            val stripW = others * (thumb(w) + gap) - gap
            across.max = if (f == null) 0f else maxOf(0, stripW - w).toFloat()
            val x0 = (c.maxWidth - w) / 2
            val y0 = maxOf(0, (layoutH - contentH) / 2)
            val placed = ArrayList<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>()
            if (f == null) {
                val cw = cell(w)
                val ch = cw * 9 / 16
                measurables.forEachIndexed { i, m ->
                    placed += Triple(m.measure(Constraints.fixed(cw, ch)), x0 + (i % 2) * (cw + gap), y0 + (i / 2) * (ch + gap))
                }
            } else {
                val bigH = w * 9 / 16
                val sw = thumb(w)
                val sh = sw * 9 / 16
                var k = 0
                measurables.forEachIndexed { i, m ->
                    if (cams[i] == f) placed += Triple(m.measure(Constraints.fixed(w, bigH)), x0, y0)
                    else { placed += Triple(m.measure(Constraints.fixed(sw, sh)), x0 + k * (sw + gap), y0 + bigH + gap); k++ }
                }
            }
            layout(c.maxWidth, layoutH) {
                // Offsets are read here, so scrolling only moves the tiles.
                val dy = down.offset.coerceAtMost(down.max).toInt()
                val dx = across.offset.coerceAtMost(across.max).toInt()
                val bigTop = if (f == null) Int.MAX_VALUE else y0 + w * 9 / 16
                placed.forEach { (p, x, y) -> if (y >= bigTop) p.place(x - dx, y) else p.place(x, y - dy) }
            }
        }
    }

    @Composable
    fun Controls() {
        var picking by remember { mutableStateOf(false) }
        var pickingDay by remember { mutableStateOf(false) }
        // Same time of day on another day (clamped to what's recorded).
        fun goToDay(d: LocalDate) = jump(d.atTime(playing.atZone(zone).toLocalTime()).atZone(zone).toInstant())
        val shownDay = playing.atZone(zone).toLocalDate()
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = shownDay.isAfter(firstDay), onClick = { goToDay(shownDay.minusDays(1)) }) {
                Icon(Icons.Default.ChevronLeft, "Previous day")
            }
            Surface(onClick = { pickingDay = true }, shape = RoundedCornerShape(50), color = Brand.SurfaceHigh) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarMonth, null, Modifier.size(18.dp), tint = Brand.Lens)
                    Spacer(Modifier.width(8.dp))
                    Text(shownDay.label(), style = MaterialTheme.typography.labelLarge)
                }
            }
            IconButton(enabled = shownDay.isBefore(today), onClick = { goToDay(shownDay.plusDays(1)) }) {
                Icon(Icons.Default.ChevronRight, "Next day")
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(playing.timeSec(), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { picking = true }, shape = RoundedCornerShape(50)) {
                Icon(Icons.Default.Schedule, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Go to time")
            }
        }
        if (pickingDay) {
            GoToDayDialog(shownDay, firstDay, today, onDismiss = { pickingDay = false }) { d ->
                pickingDay = false
                goToDay(d)
            }
        }
        if (picking) {
            GoToTimeDialog(playing, onDismiss = { picking = false }) { h, m ->
                picking = false
                jump(day.atTime(h, m).atZone(zone).toInstant())
            }
        }
        // Transport controls
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = { jump(playing.minusSeconds(60)) }, Modifier.size(52.dp)) { Icon(Icons.Default.SkipPrevious, "Back 1 minute") }
            FilledTonalIconButton(onClick = { jump(playing.minusSeconds(10)) }, Modifier.size(52.dp)) { Icon(Icons.Default.Replay10, "Back 10 seconds") }
            FilledIconButton(onClick = {
                paused = !paused
                players.values.forEach { it.playWhenReady = !paused }
            }, Modifier.size(68.dp)) {
                Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause, if (paused) "Play" else "Pause", Modifier.size(34.dp))
            }
            FilledTonalIconButton(onClick = { jump(playing.plusSeconds(10)) }, Modifier.size(52.dp)) { Icon(Icons.Default.Forward10, "Forward 10 seconds") }
            FilledTonalIconButton(onClick = { jump(playing.plusSeconds(60)) }, Modifier.size(52.dp)) { Icon(Icons.Default.SkipNext, "Forward 1 minute") }
        }
        Spacer(Modifier.height(12.dp))
        // Jump between detections: usually what you want when checking who came.
        // An event jump lands 10 s before the event, so count from that event, not from
        // the landing point: otherwise Next picks the same event again until the video has
        // played for a while, and repeated taps go nowhere.
        val shown = playing.plusSeconds(10)
        val previous = events.filter { it.time.isBefore(shown.minusSeconds(1)) }.maxByOrNull { it.time }
        val next = events.filter { it.time.isAfter(shown.plusSeconds(1)) }.minByOrNull { it.time }
        val eventButton = ButtonDefaults.buttonColors(
            containerColor = Brand.SurfaceHigh, contentColor = Color.White,
            disabledContainerColor = Brand.Surface, disabledContentColor = Brand.TextMuted.copy(alpha = 0.6f),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = previous != null, onClick = { previous?.let { jump(it.time.minusSeconds(10)) } },
                colors = eventButton, contentPadding = PaddingValues(horizontal = 12.dp),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(50.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Previous event", maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
            Button(enabled = next != null, onClick = { next?.let { jump(it.time.minusSeconds(10)) } },
                colors = eventButton, contentPadding = PaddingValues(horizontal = 12.dp),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(50.dp)) {
                Text("Next event", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { clipFrom = playing }, enabled = !clipBusy, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(46.dp)) {
            Icon(Icons.Default.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (clipBusy) "Saving a clip…" else "Save clip from here", style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(16.dp))
        Timeline(playing, events, earliest) { jump(it) }
        Spacer(Modifier.height(12.dp))
        // Big jumps within the selected day.
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(6, 8, 10, 12, 14, 16, 18, 20, 22)) { h ->
                val at = day.atTime(h, 0).atZone(zone).toInstant()
                val hour = playing.atZone(zone).hour
                FilterChip(
                    selected = playing.atZone(zone).toLocalDate() == day && hour in h until h + 2,
                    enabled = at.isBefore(Instant.now()),
                    // A few seconds past the hour: some cameras' hourly recording files
                    // start at :00:01, and the NVR can't start playback in a file's last second.
                    onClick = { jump(at.plusSeconds(5)) },
                    label = { Text(at.atZone(zone).format(DateTimeFormatter.ofPattern("h a"))) },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Brand.Navy, selectedLabelColor = Color.White),
                )
            }
        }
    }

    // The videos stay at the same place in this tree in every orientation and size:
    // rotating or resizing only re-measures them, it never reopens recordings at the NVR.
    //   phone portrait / tablet portrait: videos, controls below (scrolls)
    //   phone landscape: videos full screen
    //   tablet landscape: videos left, controls right
    val wide = landscape && LocalConfiguration.current.screenWidthDp >= 840
    val fullScreen = landscape && !wide
    Box(Modifier.fillMaxSize().background(if (fullScreen) Color.Black else Color.Transparent)) {
        Row(Modifier.fillMaxSize().then(if (fullScreen) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
            Column(
                Modifier.weight(if (wide) 0.62f else 1f).fillMaxHeight()
                    .then(if (landscape) Modifier else Modifier.widthIn(max = 900.dp).verticalScroll(rememberScrollState()))
            ) {
                if (!fullScreen) {
                    ScreenHeader("Recordings", when {
                    focus != null -> "${focus!!.name} · tap it again to see all"
                    cams.size > limit -> "In sync, $limit at a time · tap one to enlarge or play"
                    else -> "All cameras, in sync · tap one to enlarge"
                }, onBack)
                }
                Videos(
                    when {
                        wide -> Modifier.fillMaxWidth().weight(1f).padding(start = 12.dp, bottom = 12.dp)
                        fullScreen -> Modifier.fillMaxSize()
                        else -> Modifier.fillMaxWidth()
                    },
                    scrollsItself = landscape,
                )
                if (!landscape) Controls()
            }
            if (wide) {
                Column(Modifier.weight(0.38f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(56.dp))
                    Controls()
                }
            }
        }
        if (fullScreen) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, onBack, "Back")
                Spacer(Modifier.width(12.dp))
                Text("${playing.atZone(zone).toLocalDate().label()} ${playing.timeSec()}",
                    color = Color.White, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
}

private val zoomLevels = listOf("24 hours" to 86_400L, "1 hour" to 3_600L, "10 min" to 600L, "1 min" to 60L)

/**
 * A scrollable time ruler with a fixed playhead in the middle. Drag the ruler to pick a
 * time (shown to the second), let go to jump there. Zoom buttons change how much time the
 * ruler shows, down to one minute across the screen for exact seeking.
 * Orange marks are people, blue are vehicles.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Timeline(playing: Instant, events: List<Detection>, earliest: Instant?, onJump: (Instant) -> Unit) {
    var span by remember { mutableLongStateOf(3_600L) }
    var dragCenter by remember { mutableStateOf<Instant?>(null) }
    val center = dragCenter ?: playing
    // The gesture handlers live across recompositions, so read the latest values through these.
    val currentPlaying by rememberUpdatedState(playing)
    val currentOnJump by rememberUpdatedState(onJump)
    val scope = rememberCoroutineScope()
    var fling by remember { mutableStateOf<Job?>(null) }
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Brand.TextMuted, fontSize = 11.sp)
    fun clamp(t: Instant): Instant {
        val latest = Instant.now()
        return when {
            t.isAfter(latest) -> latest
            earliest != null && t.isBefore(earliest) -> earliest
            else -> t
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (dragCenter != null) "Go to ${center.timeSec()}" else "Swipe the ruler to move through time",
                style = if (dragCenter != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                color = if (dragCenter != null) Color.White else Brand.TextMuted,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            Modifier.fillMaxWidth().height(84.dp)
                .pointerInput(span) {
                    detectTapGestures { o ->
                        val secPerPx = span.toFloat() / size.width
                        currentOnJump(clamp((dragCenter ?: currentPlaying).plusMillis(((o.x - size.width / 2f) * secPerPx * 1000).toLong())))
                    }
                }
                .pointerInput(span) {
                    val tracker = VelocityTracker()
                    fun move(px: Float) {
                        val secPerPx = span.toFloat() / size.width
                        dragCenter = clamp((dragCenter ?: currentPlaying).minusMillis((px * secPerPx * 1000).toLong()))
                    }
                    detectHorizontalDragGestures(
                        onDragStart = {
                            fling?.cancel()
                            tracker.resetTracking()
                            if (dragCenter == null) dragCenter = currentPlaying
                        },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            move(dx)
                        },
                        onDragEnd = {
                            // Keep gliding after a quick swipe, then jump to where it stops.
                            val velocity = tracker.calculateVelocity().x
                            fling = scope.launch {
                                var previous = 0f
                                AnimationState(0f, velocity).animateDecay(exponentialDecay(frictionMultiplier = 1.4f)) {
                                    move(value - previous); previous = value
                                }
                                dragCenter?.let(currentOnJump)
                                dragCenter = null
                            }
                        },
                        onDragCancel = { dragCenter = null },
                    )
                },
        ) {
            val w = size.width
            val secPerPx = span.toFloat() / w
            val startSec = center.epochSecond - (span / 2)
            fun xOf(epochSec: Long) = (epochSec - startSec) / secPerPx
            val barTop = 22.dp.toPx() // room for the time labels above the bar
            val barBottom = size.height - 4.dp.toPx()
            drawRoundRect(Brand.SurfaceHigh, Offset(0f, barTop), Size(w, barBottom - barTop), CornerRadius(14f, 14f))
            // Shade times with no video: the future, and before the NVR's oldest recording.
            val nowX = xOf(Instant.now().epochSecond)
            if (nowX < w) drawRect(Color.Black.copy(alpha = 0.45f), Offset(nowX.coerceAtLeast(0f), barTop), Size(w - nowX.coerceAtLeast(0f), barBottom - barTop))
            earliest?.let { e ->
                val ex = xOf(e.epochSecond)
                if (ex > 0) drawRect(Color.Black.copy(alpha = 0.45f), Offset(0f, barTop), Size(ex.coerceAtMost(w), barBottom - barTop))
            }
            // Ticks aligned to local time.
            val (tick, labelEvery) = when (span) {
                86_400L -> 3_600L to 10_800L
                3_600L -> 300L to 900L
                600L -> 60L to 120L
                else -> 5L to 10L
            }
            val offset = zone.rules.getOffset(center).totalSeconds
            var t = Math.floorDiv(startSec + offset, tick) * tick - offset
            while (t <= startSec + span) {
                val x = xOf(t)
                val labelled = Math.floorMod(t + offset, labelEvery) == 0L
                drawLine(Color.White.copy(alpha = if (labelled) 0.35f else 0.12f), Offset(x, barTop), Offset(x, barTop + if (labelled) 18f else 10f), 2f)
                if (labelled) {
                    val txt = Instant.ofEpochSecond(t).atZone(zone).format(
                        DateTimeFormatter.ofPattern(if (span <= 60L) "h:mm:ss" else "h:mm a"))
                    val layout = measurer.measure(txt, labelStyle)
                    drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 0f))
                }
                t += tick
            }
            for (e in events) {
                val x = xOf(e.time.epochSecond)
                if (x in -4f..w + 4f) {
                    drawLine(e.color, Offset(x, barTop + 22f), Offset(x, barBottom - 6f), 5f)
                }
            }
            // Fixed playhead.
            drawLine(Color.White, Offset(w / 2, barTop - 6f), Offset(w / 2, barBottom + 4f), 4f)
            drawCircle(Color.White, 8f, Offset(w / 2, barTop - 6f))
        }
        Spacer(Modifier.height(10.dp))
        Text("Ruler shows", color = Brand.TextMuted, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            zoomLevels.forEachIndexed { i, (label, secs) ->
                SegmentedButton(
                    selected = span == secs, onClick = { span = secs },
                    shape = SegmentedButtonDefaults.itemShape(i, zoomLevels.size),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = Brand.Navy, activeContentColor = Color.White,
                        inactiveContainerColor = Color.Transparent, inactiveContentColor = Brand.TextMuted),
                    icon = {},
                ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(Brand.Person, CircleShape)); Text("  Person", color = Brand.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.size(10.dp).background(Brand.Vehicle, CircleShape)); Text("  Vehicle", color = Brand.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.size(10.dp).background(Brand.Animal, CircleShape)); Text("  Animal", color = Brand.TextMuted, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------- events

@Composable
fun EventsScreen(cameras: List<Camera>, onOpen: (Camera, Instant) -> Unit) {
    var filter by remember { mutableStateOf<String?>(null) }
    var events by remember { mutableStateOf<List<Detection>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(filter) {
        events = null
        io { Api.detections(filter, limit = 5000) }
            .onSuccess { events = it; error = false }
            .onFailure { error = true; events = emptyList() }
    }
    val names = cameras.associate { it.id to it.name }
    Column(Modifier.fillMaxSize().widthIn(max = 900.dp)) {
        ScreenHeader("Events", "People, vehicles and animals the cameras noticed")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All cameras") },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Brand.Navy, selectedLabelColor = Color.White))
            }
            items(cameras) { c ->
                FilterChip(selected = filter == c.id, onClick = { filter = c.id }, label = { Text(c.name.removePrefix("Outside ")) },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Brand.Navy, selectedLabelColor = Color.White))
            }
        }
        val list = events
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error -> Message("Can't load events.\nCheck the internet connection.")
            list.isEmpty() -> Message("Nothing seen yet in the recorded days.")
            else -> {
                // Day buttons jump straight to a day; the one on screen stays highlighted.
                val byDay = list.groupBy { it.time.atZone(zone).toLocalDate() }
                val headerIndex = buildMap {
                    var i = 0
                    byDay.forEach { (d, evs) -> put(d, i); i += 1 + evs.size }
                }
                val listState = rememberLazyListState()
                val scope = rememberCoroutineScope()
                val dayAt = { index: Int -> headerIndex.entries.lastOrNull { it.value <= index }?.key?.label() ?: "" }
                val totalItems = byDay.values.sumOf { it.size + 1 }
                Box(Modifier.fillMaxSize()) {
                LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 28.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    byDay.forEach { (d, dayEvents) ->
                        item(key = d.toString()) {
                            Text("${d.label()} · ${dayEvents.size} events", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        }
                        items(dayEvents, key = { it.camera + it.time }) { e ->
                            EventCard(e, names[e.camera] ?: e.camera) {
                                cameras.firstOrNull { it.id == e.camera }?.let { onOpen(it, e.time.minusSeconds(10)) }
                            }
                        }
                    }
                }
                FastScroller(listState, totalItems, dayAt, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

/**
 * Google Photos-style scroll handle: appears while the list scrolls; drag it to move
 * through the whole list quickly, with a bubble showing the day under your finger.
 */
@Composable
fun FastScroller(state: LazyListState, count: Int, labelAt: (Int) -> String, modifier: Modifier = Modifier) {
    if (count < 30) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) visible = true else { delay(1500); visible = false }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "scroller")
    val listFraction by remember(count) {
        derivedStateOf { state.firstVisibleItemIndex.toFloat() / maxOf(1, count - 1) }
    }
    val fraction = if (dragging) dragFraction else listFraction
    BoxWithConstraints(modifier.fillMaxHeight().width(150.dp)) {
        val density = LocalDensity.current
        val trackH = with(density) { maxHeight.toPx() }
        val thumbH = with(density) { 48.dp.toPx() }
        val y = (fraction * (trackH - thumbH)).coerceAtLeast(0f)
        fun indexAt(f: Float) = (f * (count - 1)).toInt().coerceIn(0, count - 1)
        // Touch strip along the right edge only, so event cards stay tappable.
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxHeight().width(26.dp)
                .pointerInput(count) {
                    detectVerticalDragGestures(
                        onDragStart = { o ->
                            if (alpha < 0.5f) return@detectVerticalDragGestures
                            dragging = true
                            dragFraction = (o.y / trackH).coerceIn(0f, 1f)
                            scope.launch { state.scrollToItem(indexAt(dragFraction)) }
                        },
                        onVerticalDrag = { change, _ ->
                            if (!dragging) return@detectVerticalDragGestures
                            change.consume()
                            dragFraction = (change.position.y / trackH).coerceIn(0f, 1f)
                            scope.launch { state.scrollToItem(indexAt(dragFraction)) }
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    )
                },
        )
        Box(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, y.toInt()) }.padding(end = 3.dp)
                .graphicsLayer { this.alpha = alpha }
                .size(width = if (dragging) 10.dp else 6.dp, height = 48.dp)
                .background(if (dragging) Brand.Lens else Color.White.copy(alpha = 0.55f), RoundedCornerShape(50)),
        )
        if (dragging) {
            Surface(
                Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (y + thumbH / 2).toInt() - with(density) { 20.dp.roundToPx() }) }
                    .padding(end = 26.dp),
                shape = RoundedCornerShape(50), color = Brand.Navy, shadowElevation = 6.dp,
            ) {
                Text(labelAt(indexAt(fraction)), color = Color.White, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Brand.TextMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

private val Detection.color get() = when {
    isPerson -> Brand.Person
    isAnimal -> Brand.Animal
    else -> Brand.Vehicle
}

private val Detection.icon get() = when {
    isPerson -> Icons.AutoMirrored.Filled.DirectionsWalk
    isAnimal -> Icons.Default.Pets
    else -> Icons.Default.DirectionsCar
}

@Composable
private fun EventCard(e: Detection, cameraName: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).background(e.color.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(e.icon, null, tint = e.color)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(e.label, style = MaterialTheme.typography.titleMedium)
                Text("$cameraName · ${e.time.time()}", color = Brand.TextMuted, style = MaterialTheme.typography.bodyMedium)
            }
            Row(
                Modifier.background(Brand.Navy, RoundedCornerShape(50)).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Watch", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoToTimeDialog(current: Instant, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val now = current.atZone(zone)
    val state = rememberTimePickerState(initialHour = now.hour, initialMinute = now.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Go to time") },
        text = { TimePicker(state = state) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoToDayDialog(current: LocalDate, first: LocalDate, last: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val utc = java.time.ZoneOffset.UTC
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay(utc).toInstant().toEpochMilli(),
        yearRange = first.year..last.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val d = Instant.ofEpochMilli(utcTimeMillis).atZone(utc).toLocalDate()
                return !d.isBefore(first) && !d.isAfter(last)
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(utc).toLocalDate()) } ?: onDismiss()
            }) { Text("Go") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state, showModeToggle = false,
            title = { Text("Recordings are kept from ${first.format(dayFmt)}", Modifier.padding(start = 24.dp, top = 16.dp),
                color = Brand.TextMuted) })
    }
}

/** Scroll position for the hand-placed video layout (a scroll container would reparent the videos). */
class LayoutScroll {
    var max = 0f
    var offset by mutableFloatStateOf(0f)
    val state = ScrollableState { delta ->
        val old = offset
        offset = (old - delta).coerceIn(0f, max)
        old - offset
    }
}
