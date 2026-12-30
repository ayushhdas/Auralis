package com.auralis.player.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.player.data.model.DownloadState
import com.auralis.player.data.model.PlaylistSummary
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.YtPlaylistItem
import com.auralis.player.ui.components.ArtworkImage
import com.auralis.player.ui.components.TrackRow
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.SpaceGrotesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists"),
    FAVORITES("Favorites"),
    OFFLINE("Offline")
}

private enum class GroupKind { ALBUM, ARTIST, FOLDER, PLAYLIST, YT_PLAYLIST }

private fun countLabel(n: Int, singular: String = "track"): String =
    if (n == 1) "1 $singular" else "$n ${singular}s"

@Composable
fun LibraryScreen(
    tracks: List<TrackItem>,
    playlists: List<PlaylistSummary>,
    ytPlaylists: List<YtPlaylistItem> = emptyList(),
    downloads: Map<String, DownloadState>,
    currentTrackId: String?,
    focusSearchTrigger: Int,
    showHiddenFolders: Boolean,
    bottomContentPadding: Dp = 160.dp,
    onToggleShowHidden: () -> Unit,
    onSearchOnline: suspend (String) -> List<TrackItem>,
    onLoadYtPlaylist: suspend (YtPlaylistItem) -> List<TrackItem> = { emptyList() },
    onPlayList: (List<TrackItem>, Int) -> Unit,
    onToggleFavorite: (TrackItem) -> Unit,
    onDownload: (TrackItem) -> Unit,
    onMoreTrack: (TrackItem) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRescanLocal: () -> Unit,
    onRequestPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }

    var activeTabName by rememberSaveable { mutableStateOf(LibraryTab.SONGS.name) }
    val activeTab = remember(activeTabName) { LibraryTab.valueOf(activeTabName) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var onlineResults by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var searchingOnline by remember { mutableStateOf(false) }
    var onlineSearchCompleted by remember { mutableStateOf(false) }
    var onlineSearchError by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var selectedGroupKindName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedGroupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedGroupTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var ytPlaylistTracks by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var loadingYtPlaylist by remember { mutableStateOf(false) }

    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var playlistPendingDelete by remember { mutableStateOf<PlaylistSummary?>(null) }

    DisposableEffect(Unit) {
        onDispose { searchJob?.cancel() }
    }

    BackHandler(enabled = selectedGroupKey != null) {
        selectedGroupKindName = null
        selectedGroupKey = null
        selectedGroupTitle = null
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchQuery = ""
        onlineResults = emptyList()
        searchingOnline = false
        onlineSearchCompleted = false
        onlineSearchError = false
    }

    fun launchOnlineSearch(rawQuery: String, debounceMs: Long) {
        searchJob?.cancel()
        val q = rawQuery.trim()
        if (q.length < 2) {
            onlineResults = emptyList()
            searchingOnline = false
            onlineSearchCompleted = false
            onlineSearchError = false
            return
        }
        searchJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            searchingOnline = true
            onlineSearchError = false
            try {
                val res = onSearchOnline(q)
                onlineResults = res.distinctBy { it.id }
                onlineSearchCompleted = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                onlineResults = emptyList()
                onlineSearchError = true
                onlineSearchCompleted = true
            } finally {
                searchingOnline = false
            }
        }
    }

    LaunchedEffect(searchQuery) {
        launchOnlineSearch(searchQuery, debounceMs = 420L)
    }

    LaunchedEffect(focusSearchTrigger) {
        if (focusSearchTrigger > 0) {
            activeTabName = LibraryTab.SONGS.name
            selectedGroupKey = null
            selectedGroupKindName = null
            selectedGroupTitle = null
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    // Hoisted map so playlists never allocate per-row!
    val trackMap = remember(tracks) { tracks.associateBy { it.id } }

    val localFiltered = remember(tracks, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT).replace('\u2019', '\'')
        if (q.isEmpty()) tracks
        else tracks.filter {
            it.title.lowercase(Locale.ROOT).replace('\u2019', '\'').contains(q) ||
                it.artist.lowercase(Locale.ROOT).replace('\u2019', '\'').contains(q) ||
                it.album.lowercase(Locale.ROOT).replace('\u2019', '\'').contains(q) ||
                it.folderPath.lowercase(Locale.ROOT).contains(q)
        }
    }

    val favoritesCount = remember(tracks) { tracks.count { it.isFavorite } }
    val offlineCount = remember(tracks) { tracks.count { it.isDownloaded || it.source != TrackSource.ONLINE } }

    // Derive selected group tracks reactively from live library/playlist state
    val selectedGroupTracks = remember(selectedGroupKindName, selectedGroupKey, tracks, playlists, trackMap, ytPlaylistTracks) {
        val kind = selectedGroupKindName?.let { runCatching { GroupKind.valueOf(it) }.getOrNull() }
        val key = selectedGroupKey ?: return@remember emptyList()
        when (kind) {
            GroupKind.ALBUM -> tracks.filter { it.album.ifBlank { "Singles" } == key }
            GroupKind.ARTIST -> tracks.filter { it.artist == key }
            GroupKind.FOLDER -> tracks.filter { it.folderPath.ifBlank { "Music" } == key }
            GroupKind.PLAYLIST -> {
                val id = key.toLongOrNull()
                playlists.firstOrNull { it.id == id }?.trackIds?.mapNotNull { trackMap[it] }.orEmpty()
            }
            GroupKind.YT_PLAYLIST -> ytPlaylistTracks
            null -> emptyList()
        }
    }

    val filteredPlaylists = remember(playlists, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) playlists else playlists.filter { it.name.lowercase(Locale.ROOT).contains(q) }
    }
    val filteredYtPlaylists = remember(ytPlaylists, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) ytPlaylists else ytPlaylists.filter { it.title.lowercase(Locale.ROOT).contains(q) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Library", style = MaterialTheme.typography.displayMedium, color = tokens.textPrimary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !showHiddenFolders,
                    onClick = onToggleShowHidden,
                    label = { Text(if (showHiddenFolders) "All Files" else "Clean") }
                )
                IconButton(onClick = { showNewPlaylistDialog = true }) {
                    Icon(Icons.Rounded.Add, "New Playlist", tint = tokens.accent)
                }
                IconButton(onClick = onRescanLocal) {
                    Icon(Icons.Rounded.Refresh, "Rescan device", tint = tokens.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Unified Local + Online Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search songs, artists, albums, or YT Music…") },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = tokens.textMuted) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searchingOnline) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = tokens.accent
                        )
                        Spacer(Modifier.width(4.dp))
                    } else if (searchQuery.trim().length >= 2) {
                        TextButton(onClick = { launchOnlineSearch(searchQuery, debounceMs = 0L) }) {
                            Text("Online")
                        }
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = ::clearSearch) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = tokens.textMuted)
                        }
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { launchOnlineSearch(searchQuery, debounceMs = 0L) }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(searchFocusRequester)
        )
        Spacer(Modifier.height(12.dp))

        // SimpMusic-style Bento quick-access cards when idle at root
        if (selectedGroupKey == null && searchQuery.isBlank() && activeTab == LibraryTab.SONGS) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BentoCard(
                    icon = Icons.Rounded.Favorite,
                    title = "Favorites",
                    count = countLabel(favoritesCount),
                    accent = tokens.favorite,
                    onClick = { activeTabName = LibraryTab.FAVORITES.name },
                    modifier = Modifier.weight(1f)
                )
                BentoCard(
                    icon = Icons.Rounded.DownloadDone,
                    title = "Offline",
                    count = countLabel(offlineCount),
                    accent = tokens.success,
                    onClick = { activeTabName = LibraryTab.OFFLINE.name },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BentoCard(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    title = "Playlists",
                    count = countLabel(playlists.size, "playlist"),
                    accent = tokens.accent,
                    onClick = { activeTabName = LibraryTab.PLAYLISTS.name },
                    modifier = Modifier.weight(1f)
                )
                BentoCard(
                    icon = Icons.Rounded.Folder,
                    title = "Folders",
                    count = if (showHiddenFolders) "Showing all" else "Clean filter",
                    accent = tokens.warning,
                    onClick = { activeTabName = LibraryTab.FOLDERS.name },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        // Sub-tabs or Group Detail Header
        if (selectedGroupKey == null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibraryTab.entries, key = { it.name }) { tab ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTabName = tab.name },
                        label = { Text(tab.label) }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    selectedGroupKindName = null
                    selectedGroupKey = null
                    selectedGroupTitle = null
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = tokens.textPrimary)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        selectedGroupTitle.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        countLabel(selectedGroupTracks.size),
                        style = MonoNumericStyle,
                        color = tokens.textSecondary
                    )
                }
            }
            if (selectedGroupTracks.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onPlayList(selectedGroupTracks, 0) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        )
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play All")
                    }
                    OutlinedButton(onClick = { onPlayList(selectedGroupTracks.shuffled(), 0) }) {
                        Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Shuffle")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Main content
        if (selectedGroupKey != null) {
            if (loadingYtPlaylist) {
                Box(Modifier.fillMaxSize().padding(bottom = bottomContentPadding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = tokens.accent, strokeWidth = 2.6.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("Loading playlist…", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                    }
                }
            } else if (selectedGroupTracks.isEmpty()) {
                EmptyLibraryHint(
                    title = "Nothing in here yet",
                    subtitle = "Tracks added to this group will show up automatically.",
                    bottomPadding = bottomContentPadding
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding)) {
                    itemsIndexed(selectedGroupTracks, key = { idx, t -> "grp_${idx}_${t.id}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            downloadState = downloads[track.id],
                            onClick = { onPlayList(selectedGroupTracks, idx) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onDownload = { onDownload(track) },
                            onMore = { onMoreTrack(track) }
                        )
                    }
                }
            }
        } else if (searchQuery.trim().length >= 2 && (onlineResults.isNotEmpty() || (onlineSearchCompleted && localFiltered.isEmpty()))) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = bottomContentPadding),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (onlineResults.isNotEmpty()) {
                    item(key = "hdr_online") {
                        Text(
                            "Online Results",
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.accent,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    itemsIndexed(onlineResults, key = { idx, t -> "onl_${idx}_${t.id}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            downloadState = downloads[track.id],
                            onClick = { onPlayList(onlineResults, idx) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onDownload = { onDownload(track) },
                            onMore = { onMoreTrack(track) }
                        )
                    }
                } else if (!searchingOnline) {
                    item(key = "hdr_online_empty") {
                        EmptyLibraryHint(
                            title = if (onlineSearchError) "Online search failed" else "No matching songs",
                            subtitle = if (onlineSearchError) "Check your internet connection and tap Retry."
                            else "Try a different title, artist, or keyword.",
                            actionLabel = if (onlineSearchError) "Retry" else "Clear Search",
                            onAction = {
                                if (onlineSearchError) launchOnlineSearch(searchQuery, debounceMs = 0L)
                                else clearSearch()
                            },
                            bottomPadding = 24.dp
                        )
                    }
                }
                if (localFiltered.isNotEmpty()) {
                    item(key = "hdr_local") {
                        Text(
                            "On Your Device",
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.textPrimary,
                            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
                        )
                    }
                    itemsIndexed(localFiltered, key = { idx, t -> "loc_${idx}_${t.id}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            downloadState = downloads[track.id],
                            onClick = { onPlayList(localFiltered, idx) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onDownload = { onDownload(track) },
                            onMore = { onMoreTrack(track) }
                        )
                    }
                }
            }
        } else {
            when (activeTab) {
                LibraryTab.SONGS -> {
                    if (localFiltered.isEmpty()) {
                        EmptyLibraryHint(
                            title = if (tracks.isEmpty()) "No local songs found" else "No matches in library",
                            subtitle = if (tracks.isEmpty()) "Grant audio permission and rescan, or search online above."
                            else "Try another search or switch folders filter.",
                            actionLabel = if (tracks.isEmpty()) "Grant Access & Scan" else "Clear Search",
                            onAction = {
                                if (tracks.isEmpty()) {
                                    onRequestPermission()
                                    onRescanLocal()
                                } else clearSearch()
                            },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding)) {
                            itemsIndexed(localFiltered, key = { idx, t -> "song_${idx}_${t.id}" }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    isCurrent = track.id == currentTrackId,
                                    downloadState = downloads[track.id],
                                    onClick = { onPlayList(localFiltered, idx) },
                                    onToggleFavorite = { onToggleFavorite(track) },
                                    onDownload = { onDownload(track) },
                                    onMore = { onMoreTrack(track) }
                                )
                            }
                        }
                    }
                }
                LibraryTab.FAVORITES -> {
                    val favs = remember(localFiltered) { localFiltered.filter { it.isFavorite } }
                    if (favs.isEmpty()) {
                        EmptyLibraryHint(
                            title = "No favorites yet",
                            subtitle = "Tap the heart icon on any song to save it here.",
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding)) {
                            itemsIndexed(favs, key = { idx, t -> "fav_${idx}_${t.id}" }) { idx, t ->
                                TrackRow(
                                    track = t,
                                    isCurrent = t.id == currentTrackId,
                                    downloadState = downloads[t.id],
                                    onClick = { onPlayList(favs, idx) },
                                    onToggleFavorite = { onToggleFavorite(t) },
                                    onDownload = { onDownload(t) },
                                    onMore = { onMoreTrack(t) }
                                )
                            }
                        }
                    }
                }
                LibraryTab.OFFLINE -> {
                    val off = remember(localFiltered) {
                        localFiltered.filter { it.isDownloaded || it.source != TrackSource.ONLINE }
                    }
                    if (off.isEmpty()) {
                        EmptyLibraryHint(
                            title = "No offline tracks",
                            subtitle = "Download songs or grant media permission to see local files.",
                            actionLabel = "Scan Device",
                            onAction = {
                                onRequestPermission()
                                onRescanLocal()
                            },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding)) {
                            itemsIndexed(off, key = { idx, t -> "off_${idx}_${t.id}" }) { idx, t ->
                                TrackRow(
                                    track = t,
                                    isCurrent = t.id == currentTrackId,
                                    downloadState = downloads[t.id],
                                    onClick = { onPlayList(off, idx) },
                                    onToggleFavorite = { onToggleFavorite(t) },
                                    onDownload = { onDownload(t) },
                                    onMore = { onMoreTrack(t) }
                                )
                            }
                        }
                    }
                }
                LibraryTab.ALBUMS -> {
                    val albums = remember(localFiltered) {
                        localFiltered.groupBy { it.album.ifBlank { "Singles" } }
                            .entries
                            .sortedByDescending { it.value.size }
                    }
                    if (albums.isEmpty()) {
                        EmptyLibraryHint(
                            title = "No albums yet",
                            subtitle = "Albums appear automatically from your local and saved music.",
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 148.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            items(albums, key = { it.key }) { (name, list) ->
                                Surface(
                                    onClick = {
                                        selectedGroupKindName = GroupKind.ALBUM.name
                                        selectedGroupKey = name
                                        selectedGroupTitle = name
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Transparent
                                ) {
                                    Column {
                                        ArtworkImage(
                                            uri = list.firstOrNull()?.artworkUri,
                                            contentDescription = null,
                                            cornerRadius = 16.dp,
                                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${countLabel(list.size)} · ${list.firstOrNull()?.artist.orEmpty()}",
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
                }
                LibraryTab.ARTISTS -> {
                    val artists = remember(localFiltered) {
                        localFiltered.groupBy { it.artist }.entries.sortedByDescending { it.value.size }
                    }
                    if (artists.isEmpty()) {
                        EmptyLibraryHint("No artists yet", "Scan device audio to organize artists.", bottomPadding = bottomContentPadding)
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            items(artists, key = { it.key }) { (name, list) ->
                                Surface(
                                    onClick = {
                                        selectedGroupKindName = GroupKind.ARTIST.name
                                        selectedGroupKey = name
                                        selectedGroupTitle = name
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = tokens.card,
                                    border = BorderStroke(0.6.dp, tokens.hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Person, null, tint = tokens.accent, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(name, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(countLabel(list.size), style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                LibraryTab.FOLDERS -> {
                    val folders = remember(localFiltered) {
                        localFiltered.groupBy { it.folderPath.ifBlank { "Music" } }
                            .entries
                            .sortedBy { it.key.lowercase(Locale.ROOT) }
                    }
                    if (folders.isEmpty()) {
                        EmptyLibraryHint("No folders found", "Toggle Clean filter or rescan your device.", bottomPadding = bottomContentPadding)
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            items(folders, key = { it.key }) { (name, list) ->
                                Surface(
                                    onClick = {
                                        selectedGroupKindName = GroupKind.FOLDER.name
                                        selectedGroupKey = name
                                        selectedGroupTitle = name
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = tokens.card,
                                    border = BorderStroke(0.6.dp, tokens.hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Folder, null, tint = tokens.accent, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(name, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(countLabel(list.size), style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                LibraryTab.PLAYLISTS -> {
                    if (filteredPlaylists.isEmpty() && filteredYtPlaylists.isEmpty()) {
                        EmptyLibraryHint(
                            title = if (playlists.isEmpty() && ytPlaylists.isEmpty()) "No playlists yet" else "No matching playlists",
                            subtitle = if (playlists.isEmpty() && ytPlaylists.isEmpty()) "Tap + in the top right to build a playlist or connect YouTube Music."
                            else "Try another search query.",
                            actionLabel = if (playlists.isEmpty() && ytPlaylists.isEmpty()) "New Playlist" else null,
                            onAction = { showNewPlaylistDialog = true },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = bottomContentPadding)
                        ) {
                            if (filteredYtPlaylists.isNotEmpty()) {
                                item(key = "hdr_yt_playlists") {
                                    Text(
                                        "YouTube Music Playlists",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = tokens.accent,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                    )
                                }
                                items(filteredYtPlaylists, key = { it.id }) { ytpl ->
                                    Surface(
                                        onClick = {
                                            selectedGroupKindName = GroupKind.YT_PLAYLIST.name
                                            selectedGroupKey = ytpl.playlistId
                                            selectedGroupTitle = ytpl.title
                                            ytPlaylistTracks = emptyList()
                                            loadingYtPlaylist = true
                                            scope.launch {
                                                try {
                                                    ytPlaylistTracks = onLoadYtPlaylist(ytpl)
                                                } finally {
                                                    loadingYtPlaylist = false
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        color = tokens.card,
                                        border = BorderStroke(0.8.dp, tokens.hairline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            ArtworkImage(uri = ytpl.artworkUri, contentDescription = null, size = 48.dp, cornerRadius = 10.dp)
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(ytpl.title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    ytpl.trackCountLabel.ifBlank { ytpl.subtitle },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = tokens.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = tokens.accent, modifier = Modifier.size(22.dp))
                                        }
                                    }
                                }
                            }
                            if (filteredPlaylists.isNotEmpty()) {
                                if (filteredYtPlaylists.isNotEmpty()) {
                                    item(key = "hdr_local_playlists") {
                                        Text(
                                            "On This Device",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = tokens.textPrimary,
                                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                                        )
                                    }
                                }
                                items(filteredPlaylists, key = { it.id }) { pl ->
                                    val list = remember(pl.trackIds, trackMap) { pl.trackIds.mapNotNull { trackMap[it] } }
                                    Surface(
                                        onClick = {
                                            selectedGroupKindName = GroupKind.PLAYLIST.name
                                            selectedGroupKey = pl.id.toString()
                                            selectedGroupTitle = pl.name
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        color = tokens.card,
                                        border = BorderStroke(0.8.dp, tokens.hairline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = tokens.accent, modifier = Modifier.size(28.dp))
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(pl.name, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(countLabel(list.size), style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                                            }
                                            IconButton(onClick = { playlistPendingDelete = pl }) {
                                                Icon(Icons.Rounded.DeleteOutline, "Delete ${pl.name}", tint = tokens.textMuted)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("e.g. Late Night Focus") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newPlaylistName.isNotBlank(),
                    onClick = {
                        onCreatePlaylist(newPlaylistName.trim())
                        newPlaylistName = ""
                        showNewPlaylistDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    playlistPendingDelete?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text("Delete playlist?") },
            text = { Text("Remove \"${pl.name}\" permanently from your library? Your audio files won't be deleted.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.error,
                        contentColor = Color.White
                    ),
                    onClick = {
                        onDeletePlaylist(pl.id)
                        playlistPendingDelete = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun BentoCard(
    icon: ImageVector,
    title: String,
    count: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = tokens.card,
        border = BorderStroke(0.75.dp, tokens.hairline),
        modifier = modifier
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = if (tokens.isDark) 0.18f else 0.13f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    count,
                    style = MonoNumericStyle.copy(fontSize = 10.sp),
                    color = tokens.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryHint(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    bottomPadding: Dp = 140.dp
) {
    val tokens = LocalAuralisTokens.current
    Box(
        Modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = bottomPadding.coerceAtLeast(24.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Album, null, tint = tokens.textMuted, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = tokens.textPrimary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    )
                ) { Text(actionLabel) }
            }
        }
    }
}
