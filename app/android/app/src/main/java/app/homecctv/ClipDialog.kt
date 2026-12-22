package app.homecctv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

private val lengths = listOf(15 to "15 s", 30 to "30 s", 60 to "1 min", 120 to "2 min")

private sealed interface ClipState {
    data object Choosing : ClipState
    data class Saving(val received: Long, val total: Long) : ClipState
    data class Saved(val clip: Clips.Saved) : ClipState
    data class Failed(val reason: String) : ClipState
}

/**
 * Save a clip starting at [from]. [freeSlot] stops one of the playing recordings if they
 * fill every playback slot, so the NVR is never asked for more than it allows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipDialog(
    cams: List<Camera>, initial: Camera?, from: Instant,
    freeSlot: suspend () -> Unit, onFinished: () -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var camera by remember { mutableStateOf(initial ?: cams.first()) }
    var seconds by remember { mutableStateOf(30) }
    var state by remember { mutableStateOf<ClipState>(ClipState.Choosing) }
    var job by remember { mutableStateOf<Job?>(null) }
    val cancelled = remember { AtomicBoolean(false) }
    val at = from.atZone(zone).format(DateTimeFormatter.ofPattern("h:mm:ss a, d MMM"))

    fun start() {
        cancelled.set(false)
        state = ClipState.Saving(0, -1)
        job = scope.launch {
            try {
                freeSlot()
                io { Clips.save(context, camera.id, from, seconds, cancelled::get) { got, total -> state = ClipState.Saving(got, total) } }
                    .onSuccess { state = ClipState.Saved(it) }
                    .onFailure { if (!cancelled.get()) state = ClipState.Failed(it.message ?: "could not save the clip") }
            } finally {
                // Runs once the server has finished with the clip, even after Cancel,
                // so the screen only takes the playback slot back when it is really free.
                onFinished()
            }
        }
    }
    fun close() {
        cancelled.set(true)
        job?.cancel()
        onClose()
    }

    AlertDialog(
        onDismissRequest = { if (state !is ClipState.Saving) close() },
        title = { Text("Save a clip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (val s = state) {
                    ClipState.Choosing -> {
                        Text("From $at", color = Brand.TextMuted)
                        Text("Camera", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            cams.forEach { c -> Choice(c.name, c == camera) { camera = c } }
                        }
                        Text("Length", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            lengths.forEach { (secs, label) -> Choice(label, secs == seconds) { seconds = secs } }
                        }
                    }
                    is ClipState.Saving -> {
                        Text("Saving ${lengths.first { it.first == seconds }.second} of ${camera.name} from $at.")
                        if (s.received == 0L) {
                            // The server plays the recording at normal speed before sending anything.
                            Text("This takes about as long as the clip itself.", color = Brand.TextMuted)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            Text("Downloading… ${s.received / 1_000_000} MB", color = Brand.TextMuted)
                            if (s.total > 0) LinearProgressIndicator({ s.received.toFloat() / s.total }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                    is ClipState.Saved -> Text(
                        if (s.clip.uri != null) "Saved to Movies/Kaavalu as ${s.clip.name}."
                        else "Saved in Kaavalu's own Movies folder as ${s.clip.name}."
                    )
                    is ClipState.Failed -> Text("Couldn't save the clip: ${s.reason}.")
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                ClipState.Choosing -> TextButton(onClick = { start() }) { Text("Save") }
                is ClipState.Saving -> {}
                is ClipState.Saved -> s.clip.uri?.let { uri ->
                    TextButton(onClick = { Clips.share(context, uri) }) { Text("Share") }
                    TextButton(onClick = { Clips.open(context, uri) }) { Text("Open") }
                }
                is ClipState.Failed -> TextButton(onClick = { start() }) { Text("Try again") }
            }
        },
        dismissButton = {
            TextButton(onClick = { close() }) { Text(if (state is ClipState.Saving) "Cancel" else "Close") }
        },
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected, onClick = onClick, label = { Text(label) }, shape = RoundedCornerShape(50),
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Brand.Navy, selectedLabelColor = Color.White),
)
