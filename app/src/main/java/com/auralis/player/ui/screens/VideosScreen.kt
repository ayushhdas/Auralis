package com.auralis.player.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.auralis.player.R
import com.auralis.player.data.db.VideoProgressEntity
import com.auralis.player.data.model.VideoItem
import com.auralis.player.data.model.formatTimeMs
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VideosScreen(
    localVideos: List<VideoItem>,
    progressMap: Map<String, VideoProgressEntity>,
    bottomContentPadding: Dp = 160.dp,
    onSearchOnlineVideos: suspend (String) -> List<VideoItem>,
    onOpenVideo: (VideoItem) -> Unit,
    onRescan: () -> Unit,
    onRequestPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var onlineVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var onlineSearched by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf(false) }
    var selectedFolder by rememberSaveable { mutableStateOf("All") }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { searchJob?.cancel() }
    }

    val folders = remember(localVideos) {
        listOf("All") + localVideos.map { it.folderPath }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val visibleLocal = remember(localVideos, query, selectedFolder) {
        val q = query.trim().lowercase(Locale.ROOT)
        localVideos.filter { v ->
            (selectedFolder == "All" || v.folderPath == selectedFolder) &&
                (q.isEmpty() || v.title.lowercase(Locale.ROOT).contains(q) || v.folderPath.lowercase(Locale.ROOT).contains(q))
        }.distinctBy { it.id }
    }

    fun clearOnline() {
        searchJob?.cancel()
        query = ""
        onlineVideos = emptyList()
        searching = false
        onlineSearched = false
        onlineError = false
    }

    fun triggerOnline() {
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) return
        searchJob = scope.launch {
            searching = true
            onlineError = false
            try {
                val res = onSearchOnlineVideos(q).distinctBy { it.id }
                onlineVideos = res
                onlineSearched = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                onlineVideos = emptyList()
                onlineError = true
                onlineSearched = true
            } finally {
                searching = false
            }
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Videos", style = MaterialTheme.typography.displayMedium, color = tokens.textPrimary)
                Text(
                    "Cinema player with 5 Ambilight modes & subtitles",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 2
                )
            }
            IconButton(onClick = onRescan) {
                Icon(Icons.Rounded.Refresh, "Rescan videos", tint = tokens.textSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                if (it.isBlank()) {
                    searchJob?.cancel()
                    onlineVideos = emptyList()
                    searching = false
                    onlineSearched = false
                    onlineError = false
                }
            },
            placeholder = { Text("Search local videos or YouTube…") },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = tokens.textMuted) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searching) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tokens.accent)
                        Spacer(Modifier.width(4.dp))
                    } else if (query.isNotBlank()) {
                        TextButton(onClick = ::triggerOnline) { Text("YouTube") }
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = ::clearOnline) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = tokens.textMuted)
                        }
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { triggerOnline() }),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        if (onlineVideos.isEmpty() && !onlineSearched) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(folders, key = { it }) { f ->
                    FilterChip(selected = selectedFolder == f, onClick = { selectedFolder = f }, label = { Text(f) })
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        val showingOnline = onlineVideos.isNotEmpty() || onlineSearched
        val itemsToShow = if (showingOnline) onlineVideos else visibleLocal

        if (itemsToShow.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding.coerceAtLeast(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Rounded.Movie, null, tint = tokens.textMuted, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            onlineError -> "YouTube search failed"
                            onlineSearched -> "No YouTube videos found"
                            localVideos.isEmpty() -> "No videos on device"
                            else -> "No matching videos"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            onlineError -> "Check your connection and retry."
                            onlineSearched -> "Try a different keyword or clear search to browse local videos."
                            localVideos.isEmpty() -> "Grant video permission to scan MP4 / MKV files, or search YouTube above."
                            else -> "Try clearing your search or switching folder filters."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            when {
                                onlineError -> triggerOnline()
                                onlineSearched || query.isNotBlank() -> clearOnline()
                                else -> {
                                    onRequestPermission()
                                    onRescan()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        )
                    ) {
                        Text(
                            when {
                                onlineError -> "Retry"
                                onlineSearched || query.isNotBlank() -> "Clear Search"
                                else -> "Grant Access & Scan"
                            }
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 230.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = bottomContentPadding)
            ) {
                items(itemsToShow, key = { it.id }) { vid ->
                    val prog = progressMap[vid.id]
                    val resumeFrac = if (prog != null && prog.durationMs > 1000L) {
                        (prog.positionMs.toFloat() / prog.durationMs).coerceIn(0f, 1f)
                    } else 0f
                    val isWatched = resumeFrac >= 0.98f
                    VideoCard(vid, resumeFrac, isWatched) {
                        val resumeAt = if (isWatched) 0L else (prog?.positionMs ?: 0L)
                        onOpenVideo(vid.copy(lastPositionMs = resumeAt))
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCard(
    video: VideoItem,
    resumeFraction: Float,
    isWatched: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val context = LocalContext.current
    val imageRequest = remember(video.thumbnailUri) {
        ImageRequest.Builder(context)
            .data(video.thumbnailUri ?: R.drawable.default_album_cover)
            .size(640, 360)
            .error(R.drawable.default_album_cover)
            .crossfade(true)
            .build()
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = tokens.card,
        border = BorderStroke(0.8.dp, tokens.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                ) {
                    Text(
                        if (video.isOnline) "ONLINE · ${video.resolutionBadge}" else video.resolutionBadge,
                        style = MonoNumericStyle.copy(fontSize = 10.sp),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (video.sidecarSubtitlePath != null || isWatched) {
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isWatched) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.74f)
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = tokens.success, modifier = Modifier.size(12.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Watched", style = MonoNumericStyle.copy(fontSize = 9.5.sp), color = Color.White)
                                }
                            }
                        }
                        if (video.sidecarSubtitlePath != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.74f)
                            ) {
                                Box(Modifier.padding(4.dp)) {
                                    Icon(Icons.Rounded.Subtitles, "Subtitles available", tint = Color.White, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
                if (video.durationMs > 0L) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.74f),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    ) {
                        Text(
                            formatTimeMs(video.durationMs),
                            style = MonoNumericStyle.copy(fontSize = 10.sp),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (resumeFraction > 0.02f && !isWatched) {
                    LinearProgressIndicator(
                        progress = { resumeFraction },
                        modifier = Modifier.fillMaxWidth().height(3.5.dp).align(Alignment.BottomCenter),
                        color = tokens.accent,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                }
            }
            Column(Modifier.padding(12.dp)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (video.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        video.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
