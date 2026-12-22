package app.homecctv

import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.SystemUpdate
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant

private sealed interface Screen {
    data object Home : Screen
    data class Live(val cam: Camera) : Screen
    data class Playback(val focus: Camera?, val start: Instant, val from: Screen) : Screen
}

// A moment to open from a Telegram alert: kaavalu://open?camera=gate&t=<unix seconds>.
private data class WatchLink(val camera: String, val at: Instant)

private fun watchLink(intent: android.content.Intent?): WatchLink? {
    val uri = intent?.data?.takeIf { it.scheme == "kaavalu" && it.host == "open" } ?: return null
    val camera = uri.getQueryParameter("camera") ?: return null
    val seconds = uri.getQueryParameter("t")?.toLongOrNull() ?: return null
    return WatchLink(camera, Instant.ofEpochSecond(seconds))
}

class MainActivity : ComponentActivity() {
    private var installStatus: android.content.BroadcastReceiver? = null
    private var link by mutableStateOf<WatchLink?>(null)

    // singleTask: a link that arrives while the app is open comes here, not to a new copy.
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        watchLink(intent)?.let { link = it }
    }

    override fun onDestroy() {
        installStatus?.let { unregisterReceiver(it) }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installStatus = Updates.register(this)
        if (savedInstanceState == null) link = watchLink(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Brand.Background.toArgb()),
        )
        setContent {
            HomeCctvTheme {
                // Surface sets white as the default text/icon colour on every screen.
                Surface(Modifier.fillMaxSize(), color = Brand.Background, contentColor = Color.White) {
                    App(link, onLinkOpened = { link = null })
                }
            }
        }
    }
}

@Composable
private fun App(link: WatchLink?, onLinkOpened: () -> Unit) {
    val context = LocalContext.current
    var needsSetup by remember { mutableStateOf(Tailnet.needsSetup(context)) }
    if (needsSetup) {
        SetupScreen(onDone = { needsSetup = false })
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    var cameras by remember { mutableStateOf<List<Camera>?>(null) }
    var earliest by remember { mutableStateOf<Map<String, Instant>>(emptyMap()) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        io { Tailnet.connect(context); Api.cameras() }
            .onSuccess { cameras = it }
            .onFailure { failed = true }
        io { Api.recordingStart() }.onSuccess { earliest = it }
    }
    val cams = cameras
    if (cams == null) {
        Connecting(failed, onRetry = { attempt++ }, onChangeServer = {
            Tailnet.forgetServer(context)
            needsSetup = true
        })
        return
    }

    var update by remember { mutableStateOf<Updates.Release?>(null) }
    LaunchedEffect(Unit) { update = io { Updates.available() }.getOrNull() }

    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var tab by remember { mutableIntStateOf(0) }
    // Open the alert's camera 10 s before the detection, as Next event does. An unknown
    // camera (renamed since the alert) opens all cameras at that moment.
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        // Not later than 20 s ago: the NVR needs a moment to have the recording ready.
        val start = minOf(l.at.minusSeconds(10), Instant.now().minusSeconds(20))
        screen = Screen.Playback(cams.find { it.id == l.camera }, start, Screen.Home)
        onLinkOpened()
    }
    BackHandler(enabled = screen != Screen.Home) {
        screen = (screen as? Screen.Playback)?.from ?: Screen.Home
    }
    when (val s = screen) {
        is Screen.Live -> LiveScreen(s.cam, onBack = { screen = Screen.Home }) {
            screen = Screen.Playback(s.cam, Instant.now().minusSeconds(600), s)
        }
        is Screen.Playback -> PlaybackScreen(cams, s.focus, s.start, earliest, onBack = { screen = s.from })
        Screen.Home -> {
            // Narrow screens get a bottom bar, wide ones (landscape, tablets) a side rail.
            // The tab content keeps the same place in the tree either way, so rotating
            // doesn't reconnect the camera videos.
            val rail = LocalConfiguration.current.screenWidthDp >= 600
            val items = listOf(Icons.Default.Videocam to "Cameras", Icons.Default.Notifications to "Events")
            Row(Modifier.fillMaxSize()) {
                if (rail) {
                    NavigationRail(containerColor = Brand.Surface) {
                        Spacer(Modifier.weight(1f))
                        items.forEachIndexed { i, (icon, label) ->
                            NavigationRailItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = Brand.Navy,
                                    unselectedIconColor = Brand.TextMuted, unselectedTextColor = Brand.TextMuted))
                            Spacer(Modifier.height(12.dp))
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    update?.let { UpdateBar(it, Modifier.statusBarsPadding()) }
                    Box(Modifier.weight(1f).fillMaxWidth().then(if (update == null) Modifier.statusBarsPadding() else Modifier)
                        .then(if (rail) Modifier.navigationBarsPadding() else Modifier)) {
                        if (tab == 0) CamerasScreen(cams, onOpen = { screen = Screen.Live(it) },
                            onRecordings = { screen = Screen.Playback(null, Instant.now().minusSeconds(600), Screen.Home) })
                        else EventsScreen(cams) { cam, at -> screen = Screen.Playback(cam, at, Screen.Home) }
                    }
                    if (!rail) {
                        NavigationBar(containerColor = Brand.Surface) {
                            items.forEachIndexed { i, (icon, label) ->
                                NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = Brand.Navy,
                                        unselectedIconColor = Brand.TextMuted, unselectedTextColor = Brand.TextMuted))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Connecting(failed: Boolean, onRetry: () -> Unit, onChangeServer: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!failed) {
            CircularProgressIndicator()
            Spacer(Modifier.height(20.dp))
            Text("Connecting to home…", style = MaterialTheme.typography.titleMedium)
        } else {
            Icon(Icons.Default.CloudOff, null, tint = Brand.TextMuted, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(16.dp))
            Text("Can't reach the home cameras", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Check that the phone has internet, then try again.", color = Brand.TextMuted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRetry, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(52.dp)) { Text("Try again") }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onChangeServer) { Text("Change server address") }
        }
    }
}

/** "Update available" bar on the home screen. One tap downloads and installs it. */
@Composable
private fun UpdateBar(release: Updates.Release, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val busy = Updates.progress
    Surface(color = Brand.Navy, contentColor = Color.White, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.SystemUpdate, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Update available", style = MaterialTheme.typography.titleSmall)
                Text(busy ?: Updates.error ?: "Version ${release.versionName}",
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
            }
            if (busy == null) {
                Button(onClick = {
                    if (!Updates.canInstall(context)) Updates.openInstallPermission(context)
                    else scope.launch { io { Updates.install(context) } }
                }, shape = RoundedCornerShape(50)) { Text("Update") }
            } else CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
        }
    }
}
