package com.auralis.player.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.auralis.player.BuildConfig
import com.auralis.player.data.model.ArtworkCornerStyle
import com.auralis.player.data.model.ListeningStats
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.PlayerControlLayout
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.ui.theme.AccentPreset
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.ThemeMode
import com.auralis.player.ui.theme.bestContentColor

private fun formatMinutes(minutes: Long): String {
    if (minutes < 60L) return "${minutes}m"
    val h = minutes / 60L
    val m = minutes % 60L
    return if (m == 0L) "${h}h" else "${h}h ${m}m"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    accentPreset: AccentPreset,
    controlLayout: PlayerControlLayout,
    seekbarStyle: SeekbarStyle,
    bgStyle: PlayerBgStyle,
    cornerStyle: ArtworkCornerStyle,
    hapticsEnabled: Boolean,
    lyricsFontSizeSp: Float,
    lyricsBlurInactive: Boolean,
    tabletFloatingPanel: Boolean,
    stats: ListeningStats,
    ytSignedIn: Boolean,
    ytAccountName: String,
    ytChannelHandle: String,
    ytPhotoUrl: String = "",
    subdlApiKey: String,
    duplicateCount: Int,
    isScanning: Boolean = false,
    bottomContentPadding: Dp = 160.dp,
    onSetTheme: (ThemeMode) -> Unit,
    onSetAccent: (AccentPreset) -> Unit,
    onSetControlLayout: (PlayerControlLayout) -> Unit,
    onSetSeekbarStyle: (SeekbarStyle) -> Unit,
    onSaveCustomization: (PlayerBgStyle, ArtworkCornerStyle, Boolean, Float, Boolean, Boolean) -> Unit,
    onConnectYtMusic: () -> Unit,
    onSignOutYtMusic: () -> Unit,
    onSaveSubdlKey: (String) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onRescanMedia: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val context = LocalContext.current

    var subKeyDraft by rememberSaveable(subdlApiKey) { mutableStateOf(subdlApiKey) }
    var revealSubKey by rememberSaveable { mutableStateOf(false) }
    var lyricsSizeDraft by remember(lyricsFontSizeSp) { mutableFloatStateOf(lyricsFontSizeSp) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) onExportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportBackup(uri)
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
        item(key = "settings_header") {
            Text("Settings", style = MaterialTheme.typography.displayMedium, color = tokens.textPrimary)
        }

        // YouTube Music Account
        item(key = "settings_yt") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (ytSignedIn && ytPhotoUrl.isNotBlank()) {
                        val req = remember(ytPhotoUrl) {
                            ImageRequest.Builder(context).data(ytPhotoUrl).size(96).crossfade(true).build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(36.dp).clip(CircleShape)
                        )
                    } else {
                        Icon(Icons.Rounded.AccountCircle, null, tint = tokens.accent, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("YouTube Music Account", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                }
                Spacer(Modifier.height(10.dp))
                if (ytSignedIn) {
                    Text(
                        "Connected as $ytAccountName${if (ytChannelHandle.isNotBlank()) " ($ytChannelHandle)" else ""}\nPersonalized mixes, mood feeds, and Likes stay ad-free. Session data stays excluded from cloud backups.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { showSignOutConfirm = true }) { Text("Sign Out & Clear Session") }
                } else {
                    Text(
                        "Optional: Sign in to pull your personalized YouTube Music mixes, mood feeds, and Likes — played ad-free inside Auralis.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onConnectYtMusic,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.onAccent)
                    ) { Text("Connect YouTube Music") }
                }
            }
        }

        // Player Studio
        item(key = "settings_player") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Style, null, tint = tokens.accent)
                    Spacer(Modifier.width(10.dp))
                    Text("Player Studio", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                }
                Spacer(Modifier.height(12.dp))
                SettingLabel("BUTTON LAYOUT")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlayerControlLayout.entries, key = { it.name }) { lay ->
                        FilterChip(selected = controlLayout == lay, onClick = { onSetControlLayout(lay) }, label = { Text(lay.label) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingLabel("SEEKBAR STYLE")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SeekbarStyle.entries, key = { it.name }) { sb ->
                        FilterChip(selected = seekbarStyle == sb, onClick = { onSetSeekbarStyle(sb) }, label = { Text(sb.label) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingLabel("BACKDROP")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlayerBgStyle.entries, key = { it.name }) { bg ->
                        FilterChip(
                            selected = bgStyle == bg,
                            onClick = { onSaveCustomization(bg, cornerStyle, hapticsEnabled, lyricsSizeDraft, lyricsBlurInactive, tabletFloatingPanel) },
                            label = { Text(bg.label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingLabel("ARTWORK SHAPE")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ArtworkCornerStyle.entries, key = { it.name }) { cor ->
                        FilterChip(
                            selected = cornerStyle == cor,
                            onClick = { onSaveCustomization(bgStyle, cor, hapticsEnabled, lyricsSizeDraft, lyricsBlurInactive, tabletFloatingPanel) },
                            label = { Text(cor.label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsToggleRow(
                    title = "Tactile Haptics",
                    subtitle = "Subtle feedback on play, skip, like & seek",
                    checked = hapticsEnabled,
                    onCheckedChange = { onSaveCustomization(bgStyle, cornerStyle, it, lyricsSizeDraft, lyricsBlurInactive, tabletFloatingPanel) }
                )
                SettingsToggleRow(
                    title = "Blur Inactive Lyrics",
                    subtitle = "Apple Music focus depth on non-active lines",
                    checked = lyricsBlurInactive,
                    onCheckedChange = { onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, lyricsSizeDraft, it, tabletFloatingPanel) }
                )
                SettingsToggleRow(
                    title = "Landscape Tablet Panel",
                    subtitle = "Pinned floating Now Playing glass card on wide screens",
                    checked = tabletFloatingPanel,
                    onCheckedChange = { onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, lyricsSizeDraft, lyricsBlurInactive, it) }
                )
                Spacer(Modifier.height(6.dp))
                Column {
                    Text(
                        "Lyrics Font Size: ${lyricsSizeDraft.toInt()}sp",
                        style = MonoNumericStyle,
                        color = tokens.textSecondary
                    )
                    Slider(
                        value = lyricsSizeDraft,
                        onValueChange = { lyricsSizeDraft = it },
                        onValueChangeFinished = {
                            onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, lyricsSizeDraft, lyricsBlurInactive, tabletFloatingPanel)
                        },
                        valueRange = 18f..34f
                    )
                }
            }
        }

        // Theme & Accent
        item(key = "settings_theme") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Palette, null, tint = tokens.accent)
                    Spacer(Modifier.width(10.dp))
                    Text("Appearance", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ThemeMode.entries, key = { it.name }) { m ->
                        FilterChip(selected = themeMode == m, onClick = { onSetTheme(m) }, label = { Text(m.label) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingLabel("ACCENT · ${accentPreset.label.uppercase()}")
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentPreset.entries.forEach { preset ->
                        val swatchColor = if (tokens.isDark) preset.darkColor else preset.lightColor
                        val isSelected = accentPreset == preset
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onSetAccent(preset) }
                                )
                                .semantics { contentDescription = preset.label },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .then(
                                        if (isSelected) Modifier.border(2.5.dp, tokens.textPrimary, CircleShape)
                                        else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = bestContentColor(swatchColor),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Backup & Restore
        item(key = "settings_backup") {
            SettingsCard {
                Text("Backup & Restore", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Export playlists, favorites, metadata overrides, EQ/DSP studio settings, Ambilight & subtitle preferences to one JSON file. Login cookies are never exported.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
                pickerError?.let { err ->
                    Spacer(Modifier.height(6.dp))
                    Text(err, style = MonoNumericStyle, color = tokens.error)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            pickerError = null
                            runCatching { exportLauncher.launch("auralis-backup.json") }
                                .onFailure { pickerError = "No file picker available to export backup." }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.onAccent)
                    ) {
                        Icon(Icons.Rounded.Backup, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = {
                            pickerError = null
                            runCatching { importLauncher.launch(arrayOf("application/json")) }
                                .onFailure { pickerError = "No file picker available to open backup." }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore")
                    }
                }
            }
        }

        // Optional SubDL Key
        item(key = "settings_subdl") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Subtitles, null, tint = tokens.accent)
                    Spacer(Modifier.width(10.dp))
                    Text("Optional SubDL Key", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Leave empty for zero-setup embedded, sidecar & YouTube CC subtitles. Paste a free subdl.com API key for 1-tap movie subtitles.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = subKeyDraft,
                        onValueChange = { subKeyDraft = it },
                        placeholder = { Text("Paste SubDL key") },
                        singleLine = true,
                        visualTransformation = if (revealSubKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { revealSubKey = !revealSubKey }) {
                                Icon(
                                    if (revealSubKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (revealSubKey) "Hide key" else "Show key"
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onSaveSubdlKey(subKeyDraft.trim()) },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.onAccent)
                    ) { Text("Save") }
                }
            }
        }

        // Listening Stats Summary
        item(key = "settings_stats") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BarChart, null, tint = tokens.accent)
                    Spacer(Modifier.width(10.dp))
                    Text("Listening Stats", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                }
                Spacer(Modifier.height(12.dp))
                if (stats.totalPlays == 0) {
                    Text(
                        "Play a few songs and your listening time, top tracks, and favorite artists will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatMini(formatMinutes(stats.totalMinutes), "Listened")
                        StatMini("${stats.totalPlays}", "Plays")
                        StatMini("${stats.uniqueTracks}", "Songs")
                    }
                    if (stats.topTracks.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        SettingLabel("TOP REPLAYS")
                        stats.topTracks.take(3).forEachIndexed { idx, (name, cnt) ->
                            Text("${idx + 1}. $name ($cnt×)", style = MaterialTheme.typography.bodyMedium, color = tokens.textPrimary)
                        }
                    }
                    if (stats.topArtists.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        SettingLabel("TOP ARTISTS")
                        stats.topArtists.take(3).forEachIndexed { idx, (name, cnt) ->
                            Text("${idx + 1}. $name ($cnt×)", style = MaterialTheme.typography.bodyMedium, color = tokens.textPrimary)
                        }
                    }
                }
            }
        }

        // Library & Engine
        item(key = "settings_engine") {
            SettingsCard {
                Text("Library & Engine", style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Duplicates detected: $duplicateCount groups. Built with 32-bit float DSP, true 512-pt FFT spectrum, Fluid Artwork backdrop, LyricsPlus word sync, AutoEQ presets, and smooth Mirror Glass cinema Ambilight.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    enabled = !isScanning,
                    onClick = onRescanMedia,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.onAccent)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = tokens.onAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("Scanning…")
                    } else {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Rescan Device Audio & Videos")
                    }
                }
            }
        }

        item(key = "settings_version") {
            Text(
                "Auralis v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MonoNumericStyle,
                color = tokens.textMuted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Sign out of YouTube Music?") },
            text = { Text("This clears your local session cookies and removes personalized mixes until you sign in again.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.error, contentColor = Color.White),
                    onClick = {
                        showSignOutConfirm = false
                        onSignOutYtMusic()
                    }
                ) { Text("Sign Out") }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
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
private fun SettingLabel(text: String) {
    val tokens = LocalAuralisTokens.current
    Text(
        text,
        style = MonoNumericStyle.copy(fontSize = 10.sp, letterSpacing = 1.3.sp),
        color = tokens.textMuted
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalAuralisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun StatMini(value: String, label: String) {
    val tokens = LocalAuralisTokens.current
    Column {
        Text(value, style = MonoNumericStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = tokens.accent)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
    }
}
