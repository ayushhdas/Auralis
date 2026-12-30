package com.auralis.player.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auralis.player.audio.EqPresets
import com.auralis.player.data.model.AudioDiagnostics
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.RoomSurroundMode
import com.auralis.player.data.model.formatSampleRateKhz
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import java.util.Locale

private val EQ_CATEGORIES = listOf("All", "Studio", "Room", "AutoEQ")

@Composable
fun AudioStudioScreen(
    config: AudioEngineConfig,
    diagnostics: AudioDiagnostics,
    clickTestActive: Boolean,
    autoSyncStatus: String,
    isAutoSyncing: Boolean = false,
    bottomContentPadding: Dp = 160.dp,
    onUpdateConfig: ((AudioEngineConfig) -> AudioEngineConfig) -> Unit,
    onToggleClickTest: () -> Unit,
    onRunMicAutoSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val context = LocalContext.current

    var micDenied by remember { mutableStateOf(false) }
    var eqCategory by remember { mutableStateOf("All") }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micDenied = !granted
        if (granted) onRunMicAutoSync()
    }

    val safeBands = remember(config.eqBandsDb) {
        List(10) { idx -> config.eqBandsDb.getOrElse(idx) { 0f }.takeIf { it.isFinite() }?.coerceIn(-12f, 12f) ?: 0f }
    }

    val filteredPresets = remember(eqCategory) {
        if (eqCategory == "All") EqPresets.ALL
        else EqPresets.ALL.filter { it.category.equals(eqCategory, ignoreCase = true) }
    }

    val externalDevices = remember(diagnostics.connectedOutputs) {
        diagnostics.connectedOutputs.filter { !it.isBuiltInSpeaker }
    }

    val autoSyncIsError = remember(autoSyncStatus) {
        autoSyncStatus.contains("fail", true) ||
            autoSyncStatus.contains("denied", true) ||
            autoSyncStatus.contains("low", true) ||
            autoSyncStatus.contains("no ", true) ||
            autoSyncStatus.contains("couldn", true)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 12.dp,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "studio_header") {
            Column {
                Text("Audio Studio", style = MaterialTheme.typography.displayMedium, color = tokens.textPrimary)
                Text(
                    "32-bit float DSP · Dual-Output Sync · AutoEQ Headphone Engine",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        }

        // Card 0: Live Audio Diagnostics
        item(key = "studio_diag") {
            StudioCard {
                Text("Live Audio Diagnostics", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DiagCell("CODEC", diagnostics.activeCodec, tokens.accent, Modifier.weight(1f))
                    DiagCell(
                        "SAMPLE RATE",
                        formatSampleRateKhz(diagnostics.sourceSampleRateHz).ifBlank { "—" },
                        tokens.textPrimary,
                        Modifier.weight(1f)
                    )
                    DiagCell("DEPTH / RATE", diagnostics.activeBitDepth, tokens.success, Modifier.weight(1.2f))
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DiagCell("SOURCE", diagnostics.activeSourceLabel, tokens.textPrimary, Modifier.weight(1f))
                    DiagCell(
                        "EQ / AUTOEQ",
                        diagnostics.activeEqLabel,
                        if (config.eqEnabled) tokens.warning else tokens.textSecondary,
                        Modifier.weight(1f)
                    )
                    DiagCell(
                        "REPLAYGAIN",
                        if (diagnostics.replayGainActive) "Active (-1 dB headroom)" else "Off",
                        if (diagnostics.replayGainActive) tokens.success else tokens.textSecondary,
                        Modifier.weight(1.2f)
                    )
                }
            }
        }

        // Card 1: Dual-Output Sync
        item(key = "studio_dual") {
            StudioCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = config.dualOutputEnabled,
                            role = Role.Switch,
                            onValueChange = { on -> onUpdateConfig { it.copy(dualOutputEnabled = on) } }
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Speaker, null, tint = tokens.accent, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Dual-Output Sync", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                            Text("Device speaker + Bluetooth soundbar together", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                        }
                    }
                    Switch(checked = config.dualOutputEnabled, onCheckedChange = null)
                }

                if (externalDevices.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(externalDevices, key = { it.id }) { dev ->
                            FilterChip(
                                selected = config.selectedExternalDeviceId == dev.id ||
                                    (config.selectedExternalDeviceId == null && dev.isBluetooth),
                                onClick = { onUpdateConfig { it.copy(selectedExternalDeviceId = dev.id) } },
                                leadingIcon = {
                                    Icon(
                                        if (dev.isBluetooth) Icons.Rounded.BluetoothAudio else Icons.Rounded.Headphones,
                                        null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(dev.name) }
                            )
                        }
                    }
                }

                if (diagnostics.halWarning != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = tokens.warning.copy(alpha = if (tokens.isDark) 0.14f else 0.12f)
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, null, tint = tokens.warning, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(diagnostics.halWarning, style = MaterialTheme.typography.bodyMedium, color = tokens.warning)
                        }
                    }
                }

                if (!config.dualOutputEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = tokens.cardHigh
                    ) {
                        Text(
                            "Dual-output routing is off · Delay & per-bus controls apply when Dual-Output Sync is enabled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                VolumeMuteRow(
                    label = "Device Speaker",
                    value = config.speakerVolume,
                    muted = config.speakerMuted,
                    color = tokens.accent,
                    onToggleMute = { onUpdateConfig { it.copy(speakerMuted = !it.speakerMuted) } },
                    onChange = { v ->
                        onUpdateConfig {
                            if (it.volumesLinked) it.copy(speakerVolume = v, externalVolume = v)
                            else it.copy(speakerVolume = v)
                        }
                    }
                )
                VolumeMuteRow(
                    label = diagnostics.externalRoutedName.ifBlank { "Bluetooth Output" },
                    value = config.externalVolume,
                    muted = config.externalMuted,
                    color = tokens.warning,
                    onToggleMute = { onUpdateConfig { it.copy(externalMuted = !it.externalMuted) } },
                    onChange = { v ->
                        onUpdateConfig {
                            if (it.volumesLinked) it.copy(externalVolume = v, speakerVolume = v)
                            else it.copy(externalVolume = v)
                        }
                    }
                )

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = config.volumesLinked,
                            role = Role.Switch,
                            onValueChange = { linked -> onUpdateConfig { it.copy(volumesLinked = linked) } }
                        )
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Link, null, tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Link Volumes", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    }
                    Switch(checked = config.volumesLinked, onCheckedChange = null)
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speaker Delay Compensation", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            enabled = config.delayMs > 0,
                            onClick = { onUpdateConfig { it.copy(delayMs = (it.delayMs - 1).coerceAtLeast(0)) } }
                        ) { Text("-1") }
                        Text(
                            "${config.delayMs} ms",
                            style = MonoNumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = tokens.accent
                        )
                        TextButton(
                            enabled = config.delayMs < 500,
                            onClick = { onUpdateConfig { it.copy(delayMs = (it.delayMs + 1).coerceAtMost(500)) } }
                        ) { Text("+1") }
                    }
                }
                Slider(
                    value = config.delayMs.toFloat(),
                    onValueChange = { v -> onUpdateConfig { it.copy(delayMs = v.toInt().coerceIn(0, 500)) } },
                    valueRange = 0f..500f,
                    colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0, 120, 180, 220, 260, 320), key = { it }) { preset ->
                        FilterChip(
                            selected = config.delayMs == preset,
                            onClick = { onUpdateConfig { it.copy(delayMs = preset) } },
                            label = { Text("${preset}ms") }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onToggleClickTest, modifier = Modifier.weight(1f)) {
                        Text(if (clickTestActive) "Stop Click" else "120 BPM Click")
                    }
                    Button(
                        enabled = !isAutoSyncing,
                        onClick = {
                            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (ok) {
                                micDenied = false
                                onRunMicAutoSync()
                            } else {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        )
                    ) {
                        if (isAutoSyncing) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = tokens.onAccent
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Syncing…")
                        } else {
                            Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto-Sync")
                        }
                    }
                }
                if (micDenied) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Microphone permission denied — grant it in Settings or dial the delay manually.",
                        style = MonoNumericStyle,
                        color = tokens.warning
                    )
                } else if (autoSyncStatus.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        autoSyncStatus,
                        style = MonoNumericStyle,
                        color = if (autoSyncIsError) tokens.error else tokens.success
                    )
                }
            }
        }

        // Card 2: Surround & Spatial Stage
        item(key = "studio_spatial") {
            StudioCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SurroundSound, null, tint = tokens.accent)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Surround & Spatial Stage", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                        Text("Tuned for soundbars, Bluetooth headphones & wired IEMs", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(RoomSurroundMode.entries, key = { it.name }) { mode ->
                        FilterChip(
                            selected = config.roomSurroundMode == mode,
                            onClick = { onUpdateConfig { it.copy(roomSurroundMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(config.roomSurroundMode.description, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                Spacer(Modifier.height(10.dp))

                SimpleLevelRow("Bass Boost", config.bassBoost, tokens.accent, max = 1f) { v ->
                    onUpdateConfig { it.copy(bassBoost = v) }
                }
                SimpleLevelRow(
                    "Stereo Width",
                    ((config.stereoWidth - 0.5f) / 1.3f).coerceIn(0f, 1f),
                    tokens.accent,
                    max = 1f,
                    labelOverride = "${(config.stereoWidth * 100).toInt()}%"
                ) { v ->
                    onUpdateConfig { it.copy(stereoWidth = 0.5f + v * 1.3f) }
                }
                SimpleLevelRow("IEM Crossfeed (BS2B)", config.headphoneCrossfeed, tokens.warning, max = 1f) { v ->
                    onUpdateConfig { it.copy(headphoneCrossfeed = v) }
                }
                SimpleLevelRow("Concert Reverb", config.reverbAmount, tokens.accent, max = 1f) { v ->
                    onUpdateConfig { it.copy(reverbAmount = v) }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = config.orbit8dEnabled,
                            role = Role.Switch,
                            onValueChange = { on -> onUpdateConfig { it.copy(orbit8dEnabled = on) } }
                        )
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("8D Slow Orbit Effect", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    Switch(checked = config.orbit8dEnabled, onCheckedChange = null)
                }
            }
        }

        // Card 3: 10-Band EQ & AutoEQ with Live Horizontal Curve + Category Filters
        item(key = "studio_eq") {
            StudioCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = config.eqEnabled,
                            role = Role.Switch,
                            onValueChange = { on -> onUpdateConfig { it.copy(eqEnabled = on) } }
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = tokens.accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("10-Band EQ & AutoEQ", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                            Text("Preset: ${config.eqPresetName}", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                        }
                    }
                    Switch(checked = config.eqEnabled, onCheckedChange = null)
                }

                Spacer(Modifier.height(10.dp))
                // Live smooth EQ response curve
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.bg)
                ) {
                    val padX = 14.dp.toPx()
                    val padY = 16.dp.toPx()
                    val w = (size.width - padX * 2f).coerceAtLeast(1f)
                    val h = (size.height - padY * 2f).coerceAtLeast(1f)
                    val midY = padY + h / 2f
                    val gridColor = tokens.textMuted.copy(alpha = 0.22f)
                    drawLine(gridColor, Offset(padX, midY), Offset(padX + w, midY), strokeWidth = 1.dp.toPx())
                    drawLine(gridColor.copy(alpha = 0.12f), Offset(padX, padY), Offset(padX + w, padY), strokeWidth = 0.75.dp.toPx())
                    drawLine(gridColor.copy(alpha = 0.12f), Offset(padX, padY + h), Offset(padX + w, padY + h), strokeWidth = 0.75.dp.toPx())

                    val pts = safeBands.mapIndexed { i, db ->
                        Offset(padX + w * (i.toFloat() / 9f), midY - (db / 12f) * (h * 0.48f))
                    }
                    if (pts.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 0 until pts.lastIndex) {
                                val cx = (pts[i].x + pts[i + 1].x) / 2f
                                cubicTo(cx, pts[i].y, cx, pts[i + 1].y, pts[i + 1].x, pts[i + 1].y)
                            }
                        }
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(pts.last().x, midY)
                            lineTo(pts.first().x, midY)
                            close()
                        }
                        val activeAlpha = if (config.eqEnabled) 0.22f else 0.08f
                        drawPath(
                            fillPath,
                            brush = Brush.verticalGradient(
                                listOf(tokens.accent.copy(alpha = activeAlpha), Color.Transparent)
                            )
                        )
                        drawPath(
                            linePath,
                            brush = if (config.eqEnabled) {
                                Brush.horizontalGradient(listOf(tokens.accent, tokens.warning))
                            } else {
                                Brush.horizontalGradient(listOf(tokens.textMuted, tokens.textMuted))
                            },
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                        pts.forEach { pt ->
                            drawCircle(
                                color = if (config.eqEnabled) tokens.accent else tokens.textMuted,
                                radius = 3.2.dp.toPx(),
                                center = pt
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(EQ_CATEGORIES, key = { it }) { cat ->
                            FilterChip(
                                selected = eqCategory == cat,
                                onClick = { eqCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            onUpdateConfig {
                                it.copy(eqPresetName = "Flat", eqBandsDb = List(10) { 0f })
                            }
                        },
                        modifier = Modifier.semantics { }
                    ) {
                        Icon(Icons.Rounded.RestartAlt, "Reset EQ to Flat", tint = tokens.textSecondary)
                    }
                }
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filteredPresets, key = { it.name }) { preset ->
                        FilterChip(
                            selected = config.eqPresetName == preset.name,
                            onClick = {
                                onUpdateConfig {
                                    it.copy(
                                        eqEnabled = true,
                                        eqPresetName = preset.name,
                                        eqBandsDb = preset.bandsDb.toList()
                                    )
                                }
                            },
                            label = { Text(preset.name) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    for (i in 0 until 10) {
                        val db = safeBands[i]
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${EqPresets.LABELS[i]}Hz",
                                style = MonoNumericStyle,
                                color = tokens.textSecondary,
                                modifier = Modifier.width(46.dp)
                            )
                            Slider(
                                value = db,
                                onValueChange = { v ->
                                    val copy = safeBands.toMutableList()
                                    copy[i] = v.coerceIn(-12f, 12f)
                                    onUpdateConfig {
                                        it.copy(eqEnabled = true, eqPresetName = "Custom", eqBandsDb = copy)
                                    }
                                },
                                valueRange = -12f..12f,
                                colors = SliderDefaults.colors(
                                    thumbColor = tokens.accent,
                                    activeTrackColor = tokens.accent
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                String.format(Locale.US, "%+.1f", db),
                                style = MonoNumericStyle,
                                color = if (db == 0f) tokens.textMuted else tokens.textPrimary,
                                modifier = Modifier.width(42.dp)
                            )
                        }
                    }
                }
            }
        }

        // Card 4: Playback Transitions
        item(key = "studio_transitions") {
            StudioCard {
                Text("Playback Transitions", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = config.gaplessEnabled,
                            role = Role.Switch,
                            onValueChange = { on -> onUpdateConfig { it.copy(gaplessEnabled = on) } }
                        )
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("True Gapless Playback", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Text("Pre-buffers next track for zero silence on albums", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                    }
                    Switch(checked = config.gaplessEnabled, onCheckedChange = null)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Crossfade Transition", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    Text(
                        if (config.crossfadeSeconds == 0) "Off" else "${config.crossfadeSeconds}s",
                        style = MonoNumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        color = tokens.accent
                    )
                }
                Slider(
                    value = config.crossfadeSeconds.toFloat(),
                    onValueChange = { v -> onUpdateConfig { it.copy(crossfadeSeconds = v.toInt().coerceIn(0, 12)) } },
                    valueRange = 0f..12f,
                    steps = 11
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = config.replayGainEnabled,
                            role = Role.Switch,
                            onValueChange = { on -> onUpdateConfig { it.copy(replayGainEnabled = on) } }
                        )
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Headroom / Loudness Guard", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Text("Applies -1 dB ceiling headroom to prevent clipping", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                    }
                    Switch(checked = config.replayGainEnabled, onCheckedChange = null)
                }
            }
        }
    }
}

@Composable
private fun StudioCard(content: @Composable () -> Unit) {
    val tokens = LocalAuralisTokens.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = tokens.card,
        border = BorderStroke(0.8.dp, tokens.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp)) { content() }
    }
}

@Composable
private fun DiagCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val tokens = LocalAuralisTokens.current
    Column(modifier) {
        Text(label, style = MonoNumericStyle.copy(fontSize = 9.sp, letterSpacing = 0.8.sp), color = tokens.textMuted)
        Text(value, style = MonoNumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = color, maxLines = 1)
    }
}

@Composable
private fun VolumeMuteRow(
    label: String,
    value: Float,
    muted: Boolean,
    color: Color,
    onToggleMute: () -> Unit,
    onChange: (Float) -> Unit
) {
    val tokens = LocalAuralisTokens.current
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (muted) "Unmute $label" else "Mute $label",
                        tint = if (muted) tokens.error else color,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(label, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary, maxLines = 1)
            }
            Text(
                if (muted) "Muted" else "${(value * 100).toInt()}%",
                style = MonoNumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                color = if (muted) tokens.error else color
            )
        }
        Slider(
            value = value.coerceIn(0f, 1.5f),
            onValueChange = onChange,
            valueRange = 0f..1.5f,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color)
        )
    }
}

@Composable
private fun SimpleLevelRow(
    label: String,
    value: Float,
    color: Color,
    max: Float = 1f,
    labelOverride: String? = null,
    onChange: (Float) -> Unit
) {
    val tokens = LocalAuralisTokens.current
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary)
            Text(
                labelOverride ?: "${(value * 100).toInt()}%",
                style = MonoNumericStyle.copy(fontSize = 12.sp),
                color = color
            )
        }
        Slider(
            value = value.coerceIn(0f, max),
            onValueChange = onChange,
            valueRange = 0f..max,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color)
        )
    }
}
