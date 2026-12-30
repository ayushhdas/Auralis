package com.auralis.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.player.data.model.AudioDiagnostics
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.LyricsCandidate
import com.auralis.player.data.model.PlaylistSummary
import com.auralis.player.data.model.RoomSurroundMode
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.online.LyricsEngine
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    queue: List<TrackItem>,
    queueEntryIds: List<Long> = emptyList(),
    currentIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveAsPlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var saveName by rememberSaveable { mutableStateOf("") }
    var showSaveBox by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun dismissSmooth() {
        scope.launch {
            sheetState.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surface,
        scrimColor = tokens.bg.copy(alpha = 0.65f)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Up Next", style = MaterialTheme.typography.headlineMedium, color = tokens.textPrimary)
                    Text(
                        "${queue.size} ${if (queue.size == 1) "track" else "tracks"} in queue",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { showSaveBox = !showSaveBox }, enabled = queue.isNotEmpty()) {
                        Text("Save")
                    }
                    TextButton(onClick = { confirmClear = true }, enabled = queue.size > 1) {
                        Text("Clear upcoming", color = tokens.warning)
                    }
                }
            }

            AnimatedVisibility(visible = showSaveBox) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = saveName,
                        onValueChange = { saveName = it },
                        placeholder = { Text("Playlist name") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (saveName.isNotBlank()) {
                                onSaveAsPlaylist(saveName.trim())
                                saveName = ""
                                showSaveBox = false
                            }
                        }),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = saveName.isNotBlank(),
                        onClick = {
                            onSaveAsPlaylist(saveName.trim())
                            saveName = ""
                            showSaveBox = false
                        }
                    ) { Text("Create") }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (queue.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 42.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = tokens.textMuted, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Your queue is empty", style = MaterialTheme.typography.titleMedium, color = tokens.textSecondary)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = queue,
                        key = { idx, t -> queueEntryIds.getOrNull(idx) ?: "${t.id}_$idx" }
                    ) { idx, track ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                TrackRow(
                                    track = track,
                                    isCurrent = idx == currentIndex,
                                    onClick = {
                                        onSelectIndex(idx)
                                        dismissSmooth()
                                    }
                                )
                            }
                            IconButton(
                                onClick = { onMoveItem(idx, idx - 1) },
                                enabled = idx > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "Move ${track.title} up",
                                    tint = if (idx > 0) tokens.textSecondary else tokens.hairline
                                )
                            }
                            IconButton(
                                onClick = { onMoveItem(idx, idx + 1) },
                                enabled = idx < queue.lastIndex,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Move ${track.title} down",
                                    tint = if (idx < queue.lastIndex) tokens.textSecondary else tokens.hairline
                                )
                            }
                            IconButton(
                                onClick = { onRemoveItem(idx) },
                                enabled = idx != currentIndex,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Remove ${track.title} from queue",
                                    tint = if (idx != currentIndex) tokens.warning else Color.Transparent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = tokens.surface,
            title = { Text("Clear upcoming queue?", color = tokens.textPrimary) },
            text = { Text("The currently playing track will remain in your queue.", color = tokens.textSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearQueue() }) {
                    Text("Clear", color = tokens.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickMixerSheet(
    config: AudioEngineConfig,
    diagnostics: AudioDiagnostics,
    clickTestActive: Boolean,
    onUpdateConfig: ((AudioEngineConfig) -> AudioEngineConfig) -> Unit,
    onToggleClickTest: () -> Unit,
    onOpenFullAudioStudio: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surface,
        scrimColor = tokens.bg.copy(alpha = 0.65f)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Output & Sync Mixer", style = MaterialTheme.typography.headlineMedium, color = tokens.textPrimary)
                    Text(
                        if (diagnostics.externalConnected) "Connected: ${diagnostics.externalRoutedName}" else "Device speaker active",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = config.dualOutputEnabled,
                    onCheckedChange = { on -> onUpdateConfig { it.copy(dualOutputEnabled = on) } }
                )
            }

            if (config.dualOutputEnabled && !diagnostics.externalConnected) {
                Surface(shape = RoundedCornerShape(12.dp), color = tokens.warning.copy(alpha = 0.14f)) {
                    Text(
                        "No Bluetooth or external audio device connected. Connect one to play dual output.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.warning,
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    )
                }
            }

            // Primary Device Speakers
            Column(Modifier.alpha(if (config.speakerMuted) 0.55f else 1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onUpdateConfig { it.copy(speakerMuted = !it.speakerMuted) } }) {
                        Icon(
                            if (config.speakerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (config.speakerMuted) "Unmute device speakers" else "Mute device speakers",
                            tint = tokens.accent
                        )
                    }
                    Text("Device Speakers", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                    Text("${(config.speakerVolume * 100).toInt()}%", style = MonoNumericStyle.copy(color = tokens.accent, fontSize = 12.sp))
                }
                Slider(
                    value = config.speakerVolume,
                    onValueChange = { v ->
                        onUpdateConfig {
                            if (it.volumesLinked) {
                                val delta = v - it.speakerVolume
                                it.copy(speakerVolume = v, externalVolume = (it.externalVolume + delta).coerceIn(0f, 1.5f))
                            } else it.copy(speakerVolume = v)
                        }
                    },
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent)
                )
            }

            if (config.dualOutputEnabled) {
                // External BT / Soundbar volume
                Column(Modifier.alpha(if (config.externalMuted) 0.55f else 1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onUpdateConfig { it.copy(externalMuted = !it.externalMuted) } }) {
                            Icon(
                                if (config.externalMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (config.externalMuted) "Unmute external output" else "Mute external output",
                                tint = tokens.warning
                            )
                        }
                        Text(
                            diagnostics.externalRoutedName.ifBlank { "External Audio" },
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(onClick = { onUpdateConfig { it.copy(volumesLinked = !it.volumesLinked) } }) {
                            Icon(
                                if (config.volumesLinked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                                contentDescription = if (config.volumesLinked) "Unlink volumes" else "Link volumes",
                                tint = if (config.volumesLinked) tokens.accent else tokens.textMuted
                            )
                        }
                        Text("${(config.externalVolume * 100).toInt()}%", style = MonoNumericStyle.copy(color = tokens.warning, fontSize = 12.sp))
                    }
                    Slider(
                        value = config.externalVolume,
                        onValueChange = { v ->
                            onUpdateConfig {
                                if (it.volumesLinked) {
                                    val delta = v - it.externalVolume
                                    it.copy(externalVolume = v, speakerVolume = (it.speakerVolume + delta).coerceIn(0f, 1.5f))
                                } else it.copy(externalVolume = v)
                            }
                        },
                        valueRange = 0f..1.5f,
                        colors = SliderDefaults.colors(thumbColor = tokens.warning, activeTrackColor = tokens.warning)
                    )
                }

                // Delay Sync
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Speaker Sync Delay", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { onUpdateConfig { it.copy(delayMs = (it.delayMs - 1).coerceAtLeast(0)) } },
                            enabled = config.delayMs > 0
                        ) { Text("-1") }
                        Text("${config.delayMs} ms", style = MonoNumericStyle.copy(color = tokens.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp))
                        TextButton(
                            onClick = { onUpdateConfig { it.copy(delayMs = (it.delayMs + 1).coerceAtMost(500)) } },
                            enabled = config.delayMs < 500
                        ) { Text("+1") }
                    }
                    Slider(
                        value = config.delayMs.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(delayMs = v.toInt()) } },
                        valueRange = 0f..500f,
                        colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(RoomSurroundMode.entries, key = { it.id }) { m ->
                            FilterChip(
                                selected = config.roomSurroundMode == m,
                                onClick = { onUpdateConfig { it.copy(roomSurroundMode = m) } },
                                label = { Text(m.label) }
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onToggleClickTest,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (clickTestActive) tokens.warning else tokens.cardHigh,
                        contentColor = if (clickTestActive) autoContrastOn(tokens.warning) else tokens.textPrimary
                    )
                ) {
                    Text(if (clickTestActive) "Stop Click" else "Sync Click")
                }
                Button(
                    onClick = {
                        scope.launch {
                            sheetState.hide()
                            onDismiss()
                            onOpenFullAudioStudio()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Full Studio")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsPickerSheet(
    track: TrackItem,
    currentOffsetMs: Long,
    onSearch: suspend (String, String) -> List<LyricsCandidate>,
    onPick: (LyricsCandidate) -> Unit,
    onNudgeOffset: (Long) -> Unit,
    onResetOffset: () -> Unit = { onNudgeOffset(-currentOffsetMs) },
    onDismiss: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val initialPair = remember(track.id) { LyricsEngine.normalizeTitleAndArtist(track.title, track.artist) }
    var query by rememberSaveable(track.id) { mutableStateOf(initialPair.first) }
    var artist by rememberSaveable(track.id) { mutableStateOf(initialPair.second) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<LyricsCandidate>>(emptyList()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank()) return
        searchJob?.cancel()
        searchJob = scope.launch {
            loading = true
            searched = true
            errorMsg = null
            try {
                candidates = onSearch(q, artist.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                candidates = emptyList()
                errorMsg = "Search failed — check your connection and retry."
            } finally {
                loading = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surface,
        scrimColor = tokens.bg.copy(alpha = 0.65f)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Lyrics & Sync", style = MaterialTheme.typography.headlineMedium, color = tokens.textPrimary)

            Surface(shape = RoundedCornerShape(14.dp), color = tokens.card) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Timing Offset", style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onNudgeOffset(-100L) }) { Text("-0.1s") }
                    Text(
                        "${if (currentOffsetMs >= 0) "+" else ""}${currentOffsetMs}ms",
                        style = MonoNumericStyle.copy(color = tokens.accent, fontSize = 12.sp)
                    )
                    TextButton(onClick = { onNudgeOffset(+100L) }) { Text("+0.1s") }
                    if (currentOffsetMs != 0L) {
                        IconButton(onClick = onResetOffset, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset offset to zero", tint = tokens.textMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Song title") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artist (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = ::runSearch,
                enabled = !loading && query.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Search Synced Lyrics")
            }

            when {
                loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = tokens.accent)
                }
                errorMsg != null -> Surface(shape = RoundedCornerShape(14.dp), color = tokens.error.copy(alpha = 0.14f)) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodyMedium, color = tokens.error, modifier = Modifier.fillMaxWidth().padding(14.dp))
                }
                searched && candidates.isEmpty() -> Surface(shape = RoundedCornerShape(14.dp), color = tokens.card) {
                    Text(
                        "No matches found. Try clearing the Artist box or keeping only the main song name.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(14.dp)
                    )
                }
                candidates.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(candidates, key = { it.id }) { c ->
                        val badgeColor = when {
                            c.isWordSynced -> tokens.accent
                            c.isLineSynced -> tokens.warning
                            else -> tokens.textMuted
                        }
                        Surface(
                            onClick = {
                                onPick(c)
                                scope.launch { sheetState.hide(); onDismiss() }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.card,
                            border = BorderStroke(1.dp, tokens.hairline)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${c.title} — ${c.artist}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Surface(shape = RoundedCornerShape(6.dp), color = badgeColor.copy(alpha = 0.16f)) {
                                        Text(
                                            when {
                                                c.isWordSynced -> "WORD"
                                                c.isLineSynced -> "SYNCED"
                                                else -> "PLAIN"
                                            },
                                            style = MonoNumericStyle.copy(fontSize = 10.sp, color = badgeColor, fontWeight = FontWeight.Bold),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    "${c.provider}${if (c.durationSec > 0) " · ${c.durationSec}s" else ""}",
                                    style = MonoNumericStyle.copy(fontSize = 11.sp, color = tokens.textMuted)
                                )
                                if (c.preview.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(c.preview, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMoreSheet(
    track: TrackItem,
    sleepMinutes: Int?,
    speed: Float,
    pitch: Float,
    playlists: List<PlaylistSummary>,
    onPlayNext: () -> Unit,
    onEditMetadata: (String, String, String) -> Unit,
    onDownload: () -> Unit,
    onSetSleep: (Int?) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onAddToPlaylist: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var newPlName by rememberSaveable { mutableStateOf("") }
    var editingMeta by rememberSaveable(track.id) { mutableStateOf(false) }
    var editTitle by rememberSaveable(track.id, track.title) { mutableStateOf(track.title) }
    var editArtist by rememberSaveable(track.id, track.artist) { mutableStateOf(track.artist) }
    var editAlbum by rememberSaveable(track.id, track.album) { mutableStateOf(track.album) }

    fun dismissSmooth() {
        scope.launch {
            sheetState.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surface,
        scrimColor = tokens.bg.copy(alpha = 0.65f)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkImage(track.artworkUri, null, size = 50.dp, cornerRadius = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${track.artist} · ${track.formatBadge}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = { editingMeta = !editingMeta }) {
                    Text(if (editingMeta) "Close" else "Edit")
                }
            }

            AnimatedVisibility(visible = editingMeta) {
                Surface(shape = RoundedCornerShape(14.dp), color = tokens.card) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = editArtist, onValueChange = { editArtist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = editAlbum, onValueChange = { editAlbum = it }, label = { Text("Album") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(
                            enabled = editTitle.isNotBlank(),
                            onClick = {
                                onEditMetadata(editTitle.trim(), editArtist.trim(), editAlbum.trim())
                                editingMeta = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save Metadata") }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onPlayNext(); dismissSmooth() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.SkipNext, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play Next")
                }
                if (track.isOnlineOnly) {
                    Button(
                        onClick = { onDownload(); dismissSmooth() },
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Offline")
                    }
                }
            }

            // Sleep timer
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (sleepMinutes != null) "Sleep Timer ($sleepMinutes min left)" else "Sleep Timer",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.textPrimary
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "off") { FilterChip(selected = sleepMinutes == null, onClick = { onSetSleep(null) }, label = { Text("Off") }) }
                items(listOf(10, 20, 30, 45, 60), key = { it }) { m ->
                    FilterChip(selected = sleepMinutes == m, onClick = { onSetSleep(m) }, label = { Text("${m}m") })
                }
            }

            // Speed & Pitch
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Speed, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Speed", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                    if (kotlin.math.abs(speed - 1.0f) > 0.02f) {
                        TextButton(onClick = { onSetSpeed(1.0f) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Reset") }
                    }
                    Text(String.format(Locale.US, "%.2fx", speed), style = MonoNumericStyle.copy(color = tokens.accent, fontSize = 12.sp))
                }
                Slider(
                    value = speed,
                    onValueChange = onSetSpeed,
                    valueRange = 0.5f..1.8f,
                    colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent)
                )

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Pitch Shift", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, modifier = Modifier.weight(1f))
                    if (kotlin.math.abs(pitch) > 0.05f) {
                        TextButton(onClick = { onSetPitch(0f) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Reset") }
                    }
                    Text(
                        String.format(Locale.US, "%+.1f st", pitch),
                        style = MonoNumericStyle.copy(color = tokens.accent, fontSize = 12.sp)
                    )
                }
                Slider(
                    value = pitch,
                    onValueChange = onSetPitch,
                    valueRange = -6f..6f,
                    colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent)
                )
            }

            // Playlists
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add to Playlist", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            }
            if (playlists.isEmpty()) {
                Text("No playlists yet — create one below.", style = MaterialTheme.typography.bodySmall, color = tokens.textMuted)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        OutlinedButton(
                            onClick = { onAddToPlaylist(pl.id); dismissSmooth() },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) { Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPlName,
                    onValueChange = { newPlName = it },
                    placeholder = { Text("New playlist name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (newPlName.isNotBlank()) { onCreatePlaylist(newPlName.trim()); newPlName = "" }
                    }),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newPlName.isNotBlank(),
                    onClick = { onCreatePlaylist(newPlName.trim()); newPlName = "" }
                ) { Text("Create") }
            }
        }
    }
}
