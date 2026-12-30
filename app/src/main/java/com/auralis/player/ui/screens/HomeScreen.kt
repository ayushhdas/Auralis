package com.auralis.player.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.auralis.player.data.model.HomeShelf
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.YtMoodChip
import com.auralis.player.data.model.YtPlaylistItem
import com.auralis.player.data.online.YtMusicAuthEngine
import com.auralis.player.ui.components.ArtworkImage
import com.auralis.player.ui.components.AuralisWordmark
import com.auralis.player.ui.components.SectionHeader
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.PlusJakartaSans
import com.auralis.player.ui.theme.SpaceGrotesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Calendar

private val DEFAULT_MOOD_CHIPS = listOf(
    YtMoodChip("Relax"),
    YtMoodChip("Workout"),
    YtMoodChip("Romance"),
    YtMoodChip("Feel good"),
    YtMoodChip("Energize"),
    YtMoodChip("Focus"),
    YtMoodChip("Party"),
    YtMoodChip("Late night")
)

/**
 * Auralis v7.0 Flagship Home Feed:
 * - Fixed SectionHeader right-aligned actions ("Library" & "Play all" ALWAYS visible!)
 * - Full-width responsive Quick Dial grid: 3×3 phone, 4×2 portrait tablet, 5×2 landscape tablet
 *   with `verticalAlignment = Alignment.Top` (ZERO empty void on page 2, ZERO dead right column!)
 * - Artwork-diversified Quick Dial (no repeated album covers!) + clean display titles
 * - Synced **Your YouTube Music Playlists** shelf when connected
 * - Spotify + YouTube Music combined **Daily Mixes, Discover Weekly, RDAMVM Radio & Charts**
 */
@Composable
fun HomeScreen(
    libraryTracks: List<TrackItem>,
    discoverShelves: List<HomeShelf>,
    homeChips: List<YtMoodChip>,
    ytPlaylists: List<YtPlaylistItem> = emptyList(),
    activeMoodChip: YtMoodChip = YtMoodChip("All"),
    currentTrack: TrackItem?,
    isPlaying: Boolean,
    ytSignedIn: Boolean,
    ytPhotoUrl: String = "",
    isRefreshingDiscover: Boolean,
    bottomContentPadding: Dp = 196.dp,
    onPlayList: (List<TrackItem>, Int) -> Unit,
    onOpenYtPlaylist: (YtPlaylistItem) -> Unit = {},
    onMoreTrack: (TrackItem) -> Unit,
    onSelectMoodChip: suspend (YtMoodChip) -> List<HomeShelf>,
    onOpenSearch: () -> Unit,
    onOpenAudioStudio: () -> Unit,
    onRefreshDiscover: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night listening"
        }
    }

    val allChips = remember(homeChips) {
        val base = if (homeChips.isNotEmpty()) homeChips else DEFAULT_MOOD_CHIPS
        (listOf(YtMoodChip("All")) + base).distinctBy { it.title.lowercase() }
    }

    var activeChipTitle by remember(activeMoodChip.title) { mutableStateOf(activeMoodChip.title) }
    var chipShelves by remember { mutableStateOf<List<HomeShelf>>(emptyList()) }
    var chipLoading by remember { mutableStateOf(false) }
    var chipError by remember { mutableStateOf(false) }
    var chipJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { chipJob?.cancel() }
    }

    fun selectChip(chip: YtMoodChip) {
        chipJob?.cancel()
        activeChipTitle = chip.title
        chipError = false
        if (chip.title.equals("All", ignoreCase = true)) {
            chipLoading = false
            chipShelves = emptyList()
            return
        }
        chipLoading = true
        chipJob = scope.launch {
            try {
                val res = onSelectMoodChip(chip)
                chipShelves = res
                chipError = res.isEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                chipShelves = emptyList()
                chipError = true
            } finally {
                chipLoading = false
            }
        }
    }

    val isAll = activeChipTitle.equals("All", ignoreCase = true)
    val displayedShelves = remember(isAll, discoverShelves, chipShelves) {
        (if (isAll) discoverShelves else chipShelves).filter { shelf ->
            shelf.tracks.isNotEmpty() && !(isAll && shelf.title.equals("Quick picks", ignoreCase = true))
        }
    }

    // Build clean, artwork-diversified Quick Dial pool prioritizing YT Likes + Favorites + Smart Mixes!
    val quickDialTracks = remember(libraryTracks, discoverShelves) {
        val ytLikes = discoverShelves.firstOrNull { it.title.contains("likes", true) }?.tracks.orEmpty()
        val quickShelf = discoverShelves.firstOrNull { it.title.contains("quick", true) }?.tracks.orEmpty()
        val radioShelf = discoverShelves.firstOrNull { it.title.contains("because you", true) }?.tracks.orEmpty()
        val favs = libraryTracks.filter { it.isFavorite }
        val pool = (ytLikes.take(8) + radioShelf.take(6) + favs.take(6) + quickShelf.take(8) + libraryTracks.sortedByDescending { it.playCount }.take(8))
            .filterNot { YtMusicAuthEngine.isLikelyNonMusic(it.title, it.artist) }
            .distinctBy { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) }
        val diversified = YtMusicAuthEngine.diversifyArtwork(
            YtMusicAuthEngine.diversify(pool, maxPerArtist = 2),
            maxPerCover = 1
        )
        diversified.take(20)
    }

    val dialKeys = remember(quickDialTracks) {
        quickDialTracks.mapTo(HashSet()) { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) }
    }

    // Quick picks: prioritize real smart recommendations & YT shelves over raw local files
    val quickPicks = remember(isAll, discoverShelves, chipShelves, dialKeys, libraryTracks) {
        if (!isAll) {
            val pool = chipShelves.flatMap { it.tracks }
                .filterNot { YtMusicAuthEngine.isLikelyNonMusic(it.title, it.artist) }
                .distinctBy { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) }
            YtMusicAuthEngine.diversifyArtwork(YtMusicAuthEngine.diversify(pool, maxPerArtist = 2)).take(15)
        } else {
            val fromShelf = discoverShelves.firstOrNull { it.title.contains("quick", true) }?.tracks.orEmpty()
            val onlineFirst = discoverShelves.flatMap { it.tracks }
            val base = (if (fromShelf.size >= 6) fromShelf else onlineFirst + libraryTracks)
                .filterNot { YtMusicAuthEngine.isLikelyNonMusic(it.title, it.artist) }
                .distinctBy { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) }
            val fresh = base.filter { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) !in dialKeys }
            YtMusicAuthEngine.diversifyArtwork(
                YtMusicAuthEngine.diversify(if (fresh.size >= 6) fresh else base, maxPerArtist = 2)
            ).take(15)
        }
    }

    val quickPickColumns = remember(quickPicks) { quickPicks.chunked(3) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 1. Flagship Header Bar
        item(key = "home_header") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AuralisWordmark()
                    Spacer(Modifier.weight(1f))
                    HeaderCircleIcon(Icons.Rounded.GraphicEq, "Audio Studio", onOpenAudioStudio)
                    Spacer(Modifier.width(6.dp))
                    RefreshCircleIcon(
                        isRefreshing = isRefreshingDiscover,
                        onClick = {
                            if (isAll) onRefreshDiscover()
                            else allChips.firstOrNull { it.title == activeChipTitle }?.let(::selectChip)
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        color = tokens.cardHigh.copy(alpha = 0.72f),
                        border = BorderStroke(0.75.dp, tokens.glassBorder),
                        modifier = Modifier
                            .size(44.dp)
                            .semantics {
                                contentDescription = if (ytSignedIn) "Account & Settings" else "Settings"
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (ytSignedIn && ytPhotoUrl.isNotBlank()) {
                                val req = remember(ytPhotoUrl) {
                                    ImageRequest.Builder(context)
                                        .data(ytPhotoUrl)
                                        .size(96)
                                        .crossfade(true)
                                        .build()
                                }
                                AsyncImage(
                                    model = req,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = if (ytSignedIn) tokens.accent else tokens.textPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    greeting,
                    style = MaterialTheme.typography.displayMedium,
                    color = tokens.textPrimary
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (ytSignedIn) tokens.success else tokens.accent)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (ytSignedIn) "YOUTUBE MUSIC + SMART MIXES · AD-FREE" else "SMART RADIO & PERSONAL MIXES",
                        style = MonoNumericStyle.copy(fontSize = 10.sp, letterSpacing = 1.0.sp),
                        color = tokens.textSecondary
                    )
                }
            }
        }

        // 2. Mood & Context Chips
        item(key = "home_mood_chips") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    allChips,
                    key = { idx, c -> "${idx}_${c.title}_${c.params.hashCode()}" }
                ) { _, chip ->
                    val sel = activeChipTitle.equals(chip.title, ignoreCase = true)
                    Surface(
                        onClick = { selectChip(chip) },
                        shape = RoundedCornerShape(22.dp),
                        color = if (sel) tokens.textPrimary else tokens.card.copy(alpha = if (tokens.isDark) 0.72f else 0.9f),
                        border = BorderStroke(0.8.dp, if (sel) tokens.textPrimary else tokens.hairline),
                        modifier = Modifier.semantics {
                            role = Role.Tab
                            selected = sel
                        }
                    ) {
                        Text(
                            chip.title,
                            fontFamily = SpaceGrotesk,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = if (sel) tokens.bg else tokens.textPrimary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // 3. Responsive Full-Width Quick Dial (ZERO empty gap, ZERO dead right column!)
        if (isAll && quickDialTracks.isNotEmpty()) {
            item(key = "home_quick_dial") {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val cols = when {
                        maxWidth >= 900.dp -> 5
                        maxWidth >= 600.dp -> 4
                        else -> 3
                    }
                    val rows = if (cols >= 4) 2 else 3
                    val perPage = cols * rows
                    // Keep only full/balanced pages (at least half a page on page 2+) to eliminate huge blank voids!
                    val rawPages = (quickDialTracks.size + perPage - 1) / perPage
                    val pages = if (rawPages > 1 && quickDialTracks.size % perPage < cols) rawPages - 1 else rawPages.coerceAtLeast(1)
                    val pagerState = rememberPagerState { pages }

                    Column(Modifier.fillMaxWidth()) {
                        SectionHeader(
                            title = "Quick dial",
                            subtitle = if (pages > 1) "Swipe for more favorites" else "Jump right back in",
                            actionLabel = "Library",
                            onAction = onOpenLibrary,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        HorizontalPager(
                            state = pagerState,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            pageSpacing = 12.dp,
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth()
                        ) { page ->
                            val start = page * perPage
                            val end = minOf(start + perPage, quickDialTracks.size)
                            val slice = quickDialTracks.subList(start, end)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                for (r in slice.indices step cols) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        for (c in 0 until cols) {
                                            val idx = r + c
                                            val tr = slice.getOrNull(idx)
                                            if (tr == null) {
                                                Spacer(Modifier.weight(1f))
                                            } else {
                                                val isCur = currentTrack?.id == tr.id
                                                val cleanTitle = remember(tr.title, tr.artist) {
                                                    YtMusicAuthEngine.cleanDisplayTitle(tr.title, tr.artist)
                                                }
                                                Box(
                                                    Modifier
                                                        .weight(1f)
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .clickable(
                                                            onClickLabel = "Play $cleanTitle",
                                                            onClick = { onPlayList(quickDialTracks, start + idx) }
                                                        )
                                                        .semantics {
                                                            contentDescription = "$cleanTitle by ${tr.artist}"
                                                        }
                                                ) {
                                                    ArtworkImage(
                                                        uri = tr.artworkUri,
                                                        contentDescription = null,
                                                        cornerRadius = 14.dp,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                    Box(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .align(Alignment.BottomCenter)
                                                            .background(
                                                                Brush.verticalGradient(
                                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))
                                                                )
                                                            )
                                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                                    ) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            if (isCur && isPlaying) {
                                                                MiniEqualizerBars(true, tokens.accent)
                                                                Spacer(Modifier.width(5.dp))
                                                            }
                                                            Text(
                                                                cleanTitle,
                                                                fontFamily = PlusJakartaSans,
                                                                fontWeight = FontWeight.SemiBold,
                                                                fontSize = 12.sp,
                                                                color = Color.White,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    if (isCur) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxSize()
                                                                .background(tokens.accent.copy(alpha = 0.14f))
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (pages > 1) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(pages) { i ->
                                    val active = pagerState.currentPage == i
                                    Box(
                                        Modifier
                                            .padding(horizontal = 3.dp)
                                            .size(width = if (active) 20.dp else 6.dp, height = 5.dp)
                                            .clip(CircleShape)
                                            .background(if (active) tokens.accent else tokens.textMuted.copy(alpha = 0.35f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Synced YouTube Music Playlists Shelf (when signed in!)
        if (isAll && ytPlaylists.isNotEmpty()) {
            item(key = "home_yt_playlists") {
                Column {
                    SectionHeader(
                        title = "Your YouTube Music Playlists",
                        subtitle = "Synced straight from your account",
                        actionLabel = "All",
                        onAction = onOpenLibrary,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(ytPlaylists, key = { idx, pl -> "ytpl_${idx}_${pl.id}" }) { _, pl ->
                            Surface(
                                onClick = { onOpenYtPlaylist(pl) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Transparent,
                                modifier = Modifier.width(156.dp)
                            ) {
                                Column {
                                    Box {
                                        ArtworkImage(
                                            uri = pl.artworkUri,
                                            contentDescription = null,
                                            size = 156.dp,
                                            cornerRadius = 16.dp
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.62f),
                                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                        ) {
                                            Box(Modifier.padding(6.dp)) {
                                                Icon(
                                                    Icons.AutoMirrored.Rounded.QueueMusic,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        pl.title,
                                        fontFamily = PlusJakartaSans,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        pl.trackCountLabel.ifBlank { pl.subtitle },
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
        }

        // Loading indicator for mood switch / initial refresh
        if (chipLoading || (isRefreshingDiscover && displayedShelves.isEmpty() && quickDialTracks.isEmpty())) {
            item(key = "home_loading") {
                Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = tokens.accent, strokeWidth = 2.6.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (chipLoading) "Loading $activeChipTitle…" else "Personalizing your mixes…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary
                        )
                    }
                }
            }
        }

        // 5. Compact 3-Row Quick Picks Carousel (with visible "Play all" button!)
        if (quickPicks.size >= 3 && !chipLoading) {
            item(key = "home_quick_picks") {
                Column {
                    SectionHeader(
                        title = if (isAll) "Quick picks" else "$activeChipTitle picks",
                        subtitle = "Start radio from any song",
                        actionLabel = "Play all",
                        onAction = { onPlayList(quickPicks, 0) },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            quickPickColumns,
                            key = { colIdx, col -> "qp_${activeChipTitle}_${colIdx}_${col.firstOrNull()?.id.orEmpty()}" }
                        ) { colIdx, colTracks ->
                            Column(
                                Modifier.width(300.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                colTracks.forEachIndexed { rowIdx, tr ->
                                    val globalIdx = colIdx * 3 + rowIdx
                                    val active = currentTrack?.id == tr.id
                                    val cleanTitle = remember(tr.title, tr.artist) {
                                        YtMusicAuthEngine.cleanDisplayTitle(tr.title, tr.artist)
                                    }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (active) tokens.accent.copy(alpha = if (tokens.isDark) 0.16f else 0.12f)
                                                else Color.Transparent
                                            )
                                            .clickable(
                                                onClickLabel = "Play $cleanTitle",
                                                onClick = { onPlayList(quickPicks, globalIdx) }
                                            )
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ArtworkImage(
                                            uri = tr.artworkUri,
                                            contentDescription = null,
                                            size = 52.dp,
                                            cornerRadius = 10.dp
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                cleanTitle,
                                                fontFamily = PlusJakartaSans,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                                fontSize = 14.5.sp,
                                                color = if (active) tokens.accent else tokens.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                tr.artist,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMoreTrack(tr) },
                                            modifier = Modifier.size(44.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "More options for $cleanTitle",
                                                tint = tokens.textMuted,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Personalized Daily Mixes, Because You Listened To, Discover Weekly & Charts
        if (!chipLoading) {
            itemsIndexed(
                displayedShelves,
                key = { idx, s -> "${activeChipTitle}_${idx}_${s.title}" }
            ) { _, shelf ->
                Column {
                    SectionHeader(
                        title = shelf.title,
                        subtitle = shelf.subtitle,
                        actionLabel = "Play",
                        onAction = { onPlayList(shelf.tracks, 0) },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            shelf.tracks,
                            key = { tIdx, tr -> "${shelf.title}_${tIdx}_${tr.id}" }
                        ) { idx, tr ->
                            val isCur = currentTrack?.id == tr.id
                            val cleanTitle = remember(tr.title, tr.artist) {
                                YtMusicAuthEngine.cleanDisplayTitle(tr.title, tr.artist)
                            }
                            Column(
                                Modifier
                                    .width(152.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(
                                        onClickLabel = "Play $cleanTitle",
                                        onClick = { onPlayList(shelf.tracks, idx) }
                                    )
                            ) {
                                Box {
                                    ArtworkImage(
                                        uri = tr.artworkUri,
                                        contentDescription = null,
                                        size = 152.dp,
                                        cornerRadius = 14.dp
                                    )
                                    if (isCur && isPlaying) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.66f),
                                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                        ) {
                                            Box(Modifier.padding(6.dp)) {
                                                MiniEqualizerBars(true, tokens.accent)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    cleanTitle,
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.5.sp,
                                    color = if (isCur) tokens.accent else tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    tr.artist,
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

        // 7. Empty / Error Retry States
        if (!chipLoading && !isRefreshingDiscover && (chipError || (displayedShelves.isEmpty() && quickPicks.isEmpty() && (!isAll || quickDialTracks.isEmpty())))) {
            item(key = "home_empty") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = tokens.card,
                    border = BorderStroke(0.8.dp, tokens.hairline),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                ) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.MusicNote, null, tint = tokens.accent, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (isAll) "Your stage is ready" else "No mixes found for $activeChipTitle",
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (isAll) "Connect YouTube Music, scan local tracks, or search any song to unlock Daily Mixes and Radio."
                            else "Check your connection and retry, or switch back to All.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    if (isAll) onRefreshDiscover()
                                    else allChips.firstOrNull { it.title == activeChipTitle }?.let(::selectChip)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.onAccent)
                            ) { Text("Retry") }
                            OutlinedButton(onClick = if (isAll) onOpenSearch else ({ selectChip(YtMoodChip("All")) })) {
                                Text(if (isAll) "Search Music" else "Back to All")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderCircleIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = tokens.cardHigh.copy(alpha = 0.72f),
        border = BorderStroke(0.75.dp, tokens.glassBorder),
        modifier = Modifier.size(44.dp).semantics { contentDescription = label }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tokens.textPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun RefreshCircleIcon(
    isRefreshing: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val rotation = if (isRefreshing) {
        val inf = rememberInfiniteTransition(label = "refreshSpin")
        val deg by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "refreshDeg"
        )
        deg
    } else 0f

    Surface(
        onClick = onClick,
        enabled = !isRefreshing,
        shape = CircleShape,
        color = tokens.cardHigh.copy(alpha = 0.72f),
        border = BorderStroke(0.75.dp, tokens.glassBorder),
        modifier = Modifier.size(44.dp).semantics { contentDescription = if (isRefreshing) "Refreshing feed" else "Refresh feed" }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                tint = if (isRefreshing) tokens.accent else tokens.textPrimary,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }
            )
        }
    }
}
