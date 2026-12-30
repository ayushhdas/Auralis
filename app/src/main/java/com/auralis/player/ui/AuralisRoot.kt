package com.auralis.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.VideoItem
import com.auralis.player.data.model.formatSampleRateKhz
import com.auralis.player.data.prefs.PreferencesRepository
import com.auralis.player.data.prefs.UserPreferences
import com.auralis.player.service.AuralisPlaybackController
import com.auralis.player.ui.components.LivingAuraBackground
import com.auralis.player.ui.components.LyricsPickerSheet
import com.auralis.player.ui.components.MiniPlayerBar
import com.auralis.player.ui.components.QueueBottomSheet
import com.auralis.player.ui.components.QuickMixerSheet
import com.auralis.player.ui.components.TrackMoreSheet
import com.auralis.player.ui.components.rememberArtworkAura
import com.auralis.player.ui.screens.AudioStudioScreen
import com.auralis.player.ui.screens.HomeScreen
import com.auralis.player.ui.screens.LibraryScreen
import com.auralis.player.ui.screens.NowPlayingScreen
import com.auralis.player.ui.screens.NowPlayingSidePanel
import com.auralis.player.ui.screens.SettingsScreen
import com.auralis.player.ui.screens.VideoPlayerScreen
import com.auralis.player.ui.screens.VideosScreen
import com.auralis.player.ui.screens.YtMusicLoginScreen
import com.auralis.player.ui.theme.AuralisTheme
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.SpaceGrotesk
import kotlinx.coroutines.launch

enum class AuralisTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    VIDEOS("Videos", Icons.Rounded.Movie),
    AUDIO("Audio", Icons.Rounded.GraphicEq),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@Composable
fun AuralisRoot(
    controller: AuralisPlaybackController,
    prefsRepo: PreferencesRepository,
    isInPip: Boolean,
    incomingVideo: VideoItem?,
    onConsumeIncomingVideo: () -> Unit,
    onVideoAspectChanged: (Float) -> Unit = {},
    onEnterPip: () -> Unit,
    onRequestMediaPermission: () -> Unit = {}
) {
    val prefs by prefsRepo.prefs.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val playback by controller.playback.collectAsStateWithLifecycle()
    val audioConfig by controller.audioConfig.collectAsStateWithLifecycle()
    val audioDiag by controller.audioDiagnostics.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()

    var activeTabName by rememberSaveable { mutableStateOf(AuralisTab.HOME.name) }
    val activeTab = remember(activeTabName) {
        AuralisTab.entries.firstOrNull { it.name == activeTabName } ?: AuralisTab.HOME
    }
    fun setTab(tab: AuralisTab) { activeTabName = tab.name }

    var searchTrigger by rememberSaveable { mutableIntStateOf(0) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var activeVideo by remember { mutableStateOf<VideoItem?>(null) }
    var showYtLogin by rememberSaveable { mutableStateOf(false) }

    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showMixerSheet by rememberSaveable { mutableStateOf(false) }
    var showLyricsPicker by rememberSaveable { mutableStateOf(false) }
    var moreTrackTarget by remember { mutableStateOf<TrackItem?>(null) }

    LaunchedEffect(incomingVideo) {
        if (incomingVideo != null) {
            controller.pauseForVideo()
            showYtLogin = false
            showQueueSheet = false
            showMixerSheet = false
            showLyricsPicker = false
            moreTrackTarget = null
            activeVideo = incomingVideo
            onConsumeIncomingVideo()
        }
    }

    LaunchedEffect(Unit) {
        controller.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val backEnabled = showYtLogin || activeVideo != null ||
        (showNowPlaying && playback.currentTrack != null) || activeTab != AuralisTab.HOME
    BackHandler(enabled = backEnabled) {
        when {
            showYtLogin -> showYtLogin = false
            activeVideo != null -> activeVideo = null
            showNowPlaying && playback.currentTrack != null -> showNowPlaying = false
            activeTab != AuralisTab.HOME -> setTab(AuralisTab.HOME)
        }
    }

    AuralisTheme(themeMode = prefs.themeMode, accentPreset = prefs.accentPreset) {
        val tokens = LocalAuralisTokens.current
        val bgAura = rememberArtworkAura(playback.currentTrack?.artworkUri, tokens.accent)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Require tablet-class height so landscape PHONES (~880x395dp) stay on mobile layout!
            val isLandscapeTablet = maxWidth >= 840.dp && maxHeight >= 550.dp && maxWidth > maxHeight
            val isFullOverlayVisible = (showNowPlaying && playback.currentTrack != null) || activeVideo != null || showYtLogin
            val showSidePanel = isLandscapeTablet && prefs.tabletFloatingPanel && playback.currentTrack != null && !isFullOverlayVisible

            val sidePanelCodecBadge = remember(audioDiag, audioConfig.eqEnabled) {
                buildString {
                    append(audioDiag.activeCodec)
                    val sr = formatSampleRateKhz(audioDiag.sourceSampleRateHz)
                    if (sr.isNotBlank()) {
                        append(" · ")
                        append(sr)
                    }
                    if (audioConfig.eqEnabled) append(" · EQ")
                }
            }

            // Pause expensive infinite animation whenever full-screen player/video/PiP covers the shell
            LivingAuraBackground(
                aura = bgAura,
                intensity = 0.44f,
                animate = !isFullOverlayVisible && !isInPip,
                showGrain = true
            )

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    AnimatedVisibility(
                        visible = !isLandscapeTablet && !isFullOverlayVisible,
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(180)),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(140))
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.38f to tokens.bg.copy(alpha = 0.62f),
                                        1f to tokens.bg.copy(alpha = 0.94f)
                                    )
                                )
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(top = 14.dp, bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            playback.currentTrack?.let { tr ->
                                Box(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
                                    MiniPlayerBar(
                                        track = tr,
                                        aura = bgAura,
                                        isPlaying = playback.isPlaying,
                                        isLoading = playback.isLoadingStream,
                                        positionProvider = { controller.telemetry.positionMs.get() },
                                        onOpenPlayer = { showNowPlaying = true },
                                        onTogglePlayPause = { controller.togglePlayPause() },
                                        onNext = { controller.skipNext() },
                                        onPrev = { controller.skipPrevious() }
                                    )
                                }
                            }
                            // Flagship Metrolist/SimpMusic Floating Glass Pill + Detached Search Circle
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 14.dp, vertical = 2.dp)
                                    .widthIn(max = 580.dp)
                                    .fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(30.dp),
                                    color = tokens.navPillBg,
                                    border = BorderStroke(
                                        0.9.dp,
                                        Brush.verticalGradient(
                                            if (tokens.isDark) listOf(Color.White.copy(0.24f), Color.White.copy(0.06f))
                                            else listOf(Color(0x280C1222), Color(0x140C1222))
                                        )
                                    ),
                                    shadowElevation = 18.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .selectableGroup()
                                            .padding(horizontal = 6.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AuralisTab.entries.forEach { tab ->
                                            val selected = activeTab == tab
                                            Surface(
                                                shape = RoundedCornerShape(22.dp),
                                                color = if (selected) tokens.accent.copy(alpha = if (tokens.isDark) 0.20f else 0.14f) else Color.Transparent,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(22.dp))
                                                    .selectable(
                                                        selected = selected,
                                                        role = Role.Tab,
                                                        onClick = { setTab(tab) }
                                                    )
                                            ) {
                                                Column(
                                                    Modifier.padding(vertical = 7.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Icon(
                                                        tab.icon,
                                                        contentDescription = null,
                                                        tint = if (selected) tokens.accent else tokens.textMuted,
                                                        modifier = Modifier.size(21.dp)
                                                    )
                                                    Spacer(Modifier.height(2.dp))
                                                    Text(
                                                        tab.label,
                                                        fontFamily = SpaceGrotesk,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        fontSize = 10.sp,
                                                        color = if (selected) tokens.accent else tokens.textMuted,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Detached circular quick-search pill (Metrolist / SimpMusic signature touch)
                                Surface(
                                    onClick = {
                                        setTab(AuralisTab.LIBRARY)
                                        searchTrigger++
                                    },
                                    shape = CircleShape,
                                    color = tokens.navPillBg,
                                    border = BorderStroke(0.9.dp, tokens.glassBorder),
                                    shadowElevation = 18.dp,
                                    modifier = Modifier.size(54.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.Search,
                                            contentDescription = "Search music",
                                            tint = tokens.textPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { _ ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .displayCutoutPadding()
                ) {
                    if (isLandscapeTablet) {
                        NavigationRail(
                            containerColor = Color.Transparent,
                            modifier = Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding()
                        ) {
                            Spacer(Modifier.weight(1f))
                            AuralisTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = activeTab == tab,
                                    onClick = { setTab(tab) },
                                    icon = { Icon(tab.icon, contentDescription = null) },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = tokens.accent,
                                        selectedTextColor = tokens.accent,
                                        indicatorColor = tokens.accent.copy(alpha = 0.16f),
                                        unselectedIconColor = tokens.textMuted,
                                        unselectedTextColor = tokens.textMuted
                                    )
                                )
                            }
                            Spacer(Modifier.weight(1f))
                        }
                    }

                    // Bottom content padding passed cleanly so lists scroll behind the translucent glass pill
                    val listBottomClearance = if (isLandscapeTablet) {
                        if (!showSidePanel && playback.currentTrack != null) 96.dp else 24.dp
                    } else {
                        if (playback.currentTrack != null) 196.dp else 112.dp
                    }

                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Box(Modifier.weight(1f).statusBarsPadding()) {
                            Crossfade(targetState = activeTab, animationSpec = tween(190), label = "tabFade") { tab ->
                                stateHolder.SaveableStateProvider(tab.name) {
                                    when (tab) {
                                        AuralisTab.HOME -> {
                                            val libraryTracks by controller.libraryTracks.collectAsStateWithLifecycle()
                                            val discoverShelves by controller.discoverShelves.collectAsStateWithLifecycle()
                                            val homeChips by controller.homeChips.collectAsStateWithLifecycle()
                                            val ytPlaylists by controller.ytPlaylists.collectAsStateWithLifecycle()
                                            val refreshingDiscover by controller.isRefreshingDiscover.collectAsStateWithLifecycle()
                                            val activeChip by controller.activeMoodChip.collectAsStateWithLifecycle()
                                            HomeScreen(
                                                libraryTracks = libraryTracks,
                                                discoverShelves = discoverShelves,
                                                homeChips = homeChips,
                                                ytPlaylists = ytPlaylists,
                                                activeMoodChip = activeChip,
                                                currentTrack = playback.currentTrack,
                                                isPlaying = playback.isPlaying,
                                                ytSignedIn = prefs.isYtSignedIn,
                                                ytPhotoUrl = prefs.ytPhotoUrl,
                                                isRefreshingDiscover = refreshingDiscover,
                                                bottomContentPadding = listBottomClearance,
                                                onPlayList = { list, idx ->
                                                    controller.playTrackList(list, idx)
                                                    if (!isLandscapeTablet || !prefs.tabletFloatingPanel) {
                                                        showNowPlaying = true
                                                    }
                                                },
                                                onOpenYtPlaylist = { pl -> controller.playYtPlaylist(pl) },
                                                onMoreTrack = { moreTrackTarget = it },
                                                onSelectMoodChip = { chip ->
                                                    controller.selectActiveMoodChip(chip)
                                                    controller.fetchMoodChipShelves(chip)
                                                },
                                                onOpenSearch = {
                                                    setTab(AuralisTab.LIBRARY)
                                                    searchTrigger++
                                                },
                                                onOpenAudioStudio = { setTab(AuralisTab.AUDIO) },
                                                onRefreshDiscover = { controller.refreshDiscover() },
                                                onOpenLibrary = { setTab(AuralisTab.LIBRARY) },
                                                onOpenSettings = { setTab(AuralisTab.SETTINGS) }
                                            )
                                        }
                                        AuralisTab.LIBRARY -> {
                                            val libraryTracks by controller.libraryTracks.collectAsStateWithLifecycle()
                                            val playlists by controller.playlists.collectAsStateWithLifecycle()
                                            val ytPlaylists by controller.ytPlaylists.collectAsStateWithLifecycle()
                                            val downloads by controller.downloads.collectAsStateWithLifecycle()
                                            LibraryScreen(
                                                tracks = libraryTracks,
                                                playlists = playlists,
                                                ytPlaylists = ytPlaylists,
                                                downloads = downloads,
                                                currentTrackId = playback.currentTrack?.id,
                                                focusSearchTrigger = searchTrigger,
                                                showHiddenFolders = playback.showHiddenFolders,
                                                bottomContentPadding = listBottomClearance,
                                                onToggleShowHidden = { controller.toggleShowHiddenFolders() },
                                                onSearchOnline = { controller.onlineRepo.searchMusic(it) },
                                                onLoadYtPlaylist = { controller.loadYtPlaylistTracks(it) },
                                                onPlayList = { list, idx -> controller.playTrackList(list, idx) },
                                                onToggleFavorite = { controller.toggleFavorite(it) },
                                                onDownload = { controller.downloadTrackOffline(it) },
                                                onMoreTrack = { moreTrackTarget = it },
                                                onCreatePlaylist = { controller.createPlaylist(it) },
                                                onDeletePlaylist = { controller.deletePlaylist(it) },
                                                onRescanLocal = { controller.refreshLocalLibrary() },
                                                onRequestPermission = onRequestMediaPermission
                                            )
                                        }
                                        AuralisTab.VIDEOS -> {
                                            val videos by controller.videos.collectAsStateWithLifecycle()
                                            val videoProg by controller.videoProgressMap.collectAsStateWithLifecycle()
                                            VideosScreen(
                                                localVideos = videos,
                                                progressMap = videoProg,
                                                bottomContentPadding = listBottomClearance,
                                                onSearchOnlineVideos = { controller.onlineRepo.searchVideos(it) },
                                                onOpenVideo = { vid ->
                                                    controller.pauseForVideo()
                                                    activeVideo = vid
                                                },
                                                onRescan = { controller.refreshLocalLibrary() },
                                                onRequestPermission = onRequestMediaPermission
                                            )
                                        }
                                        AuralisTab.AUDIO -> {
                                            val clickActive by controller.clickTestActive.collectAsStateWithLifecycle()
                                            val autoSyncStatus by controller.autoSyncStatus.collectAsStateWithLifecycle()
                                            val isAutoSyncing by controller.isAutoSyncing.collectAsStateWithLifecycle()
                                            AudioStudioScreen(
                                                config = audioConfig,
                                                diagnostics = audioDiag,
                                                clickTestActive = clickActive,
                                                autoSyncStatus = autoSyncStatus,
                                                isAutoSyncing = isAutoSyncing,
                                                bottomContentPadding = listBottomClearance,
                                                onUpdateConfig = { controller.updateAudioConfig(it) },
                                                onToggleClickTest = { controller.toggleSyncClickTest() },
                                                onRunMicAutoSync = { controller.runMicAutoSync() }
                                            )
                                        }
                                        AuralisTab.SETTINGS -> {
                                            val stats by controller.stats.collectAsStateWithLifecycle()
                                            val dupCount by controller.duplicateCount.collectAsStateWithLifecycle()
                                            val isScanning by controller.isScanningLibrary.collectAsStateWithLifecycle()
                                            SettingsScreen(
                                                themeMode = prefs.themeMode,
                                                accentPreset = prefs.accentPreset,
                                                controlLayout = prefs.controlLayout,
                                                seekbarStyle = prefs.seekbarStyle,
                                                bgStyle = prefs.playerBgStyle,
                                                cornerStyle = prefs.artCornerStyle,
                                                hapticsEnabled = prefs.hapticsEnabled,
                                                lyricsFontSizeSp = prefs.lyricsFontSizeSp,
                                                lyricsBlurInactive = prefs.lyricsBlurInactive,
                                                tabletFloatingPanel = prefs.tabletFloatingPanel,
                                                stats = stats,
                                                ytSignedIn = prefs.isYtSignedIn,
                                                ytAccountName = prefs.ytAccountName,
                                                ytChannelHandle = prefs.ytChannelHandle,
                                                ytPhotoUrl = prefs.ytPhotoUrl,
                                                subdlApiKey = prefs.subdlApiKey,
                                                duplicateCount = dupCount,
                                                isScanning = isScanning,
                                                bottomContentPadding = listBottomClearance,
                                                onSetTheme = { m -> scope.launch { prefsRepo.setTheme(m) } },
                                                onSetAccent = { a -> scope.launch { prefsRepo.setAccent(a) } },
                                                onSetControlLayout = { lay -> scope.launch { prefsRepo.setControlLayout(lay) } },
                                                onSetSeekbarStyle = { sb -> scope.launch { prefsRepo.setSeekbarStyle(sb) } },
                                                onSaveCustomization = { bg, cor, hap, lsz, lbr, pnl ->
                                                    scope.launch {
                                                        prefsRepo.setPlayerCustomization(bg, cor, hap, lsz, lbr, pnl)
                                                    }
                                                },
                                                onConnectYtMusic = { showYtLogin = true },
                                                onSignOutYtMusic = { controller.signOutYtMusic() },
                                                onSaveSubdlKey = { k ->
                                                    scope.launch {
                                                        prefsRepo.setSubdlApiKey(k)
                                                        controller.showMessage(if (k.isBlank()) "Cleared SubDL key" else "Saved SubDL key")
                                                    }
                                                },
                                                onExportBackup = { uri -> controller.exportBackup(uri) },
                                                onImportBackup = { uri -> controller.importBackup(uri) },
                                                onRescanMedia = { controller.refreshLocalLibrary() }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isLandscapeTablet && !showSidePanel) {
                            playback.currentTrack?.let { tr ->
                                Box(Modifier.navigationBarsPadding()) {
                                    MiniPlayerBar(
                                        track = tr,
                                        aura = bgAura,
                                        isPlaying = playback.isPlaying,
                                        isLoading = playback.isLoadingStream,
                                        positionProvider = { controller.telemetry.positionMs.get() },
                                        onOpenPlayer = { showNowPlaying = true },
                                        onTogglePlayPause = { controller.togglePlayPause() },
                                        onNext = { controller.skipNext() },
                                        onPrev = { controller.skipPrevious() }
                                    )
                                }
                            }
                        }
                    }

                    if (showSidePanel) {
                        val lyrics by controller.currentLyrics.collectAsStateWithLifecycle()
                        val loadingLyrics by controller.isLoadingLyrics.collectAsStateWithLifecycle()
                        playback.currentTrack?.let { tr ->
                            NowPlayingSidePanel(
                                track = tr,
                                isPlaying = playback.isPlaying,
                                isLoading = playback.isLoadingStream,
                                cornerStyle = prefs.artCornerStyle,
                                preferredStyle = prefs.nowPlayingStyle,
                                seekbarStyle = prefs.seekbarStyle,
                                lyrics = lyrics,
                                isLoadingLyrics = loadingLyrics,
                                lyricsFontSizeSp = prefs.lyricsFontSizeSp,
                                lyricsBlurInactive = prefs.lyricsBlurInactive,
                                hapticsEnabled = prefs.hapticsEnabled,
                                codecBadge = sidePanelCodecBadge,
                                positionProvider = { controller.telemetry.positionMs.get() },
                                spectrumProvider = { controller.telemetry.spectrumBars },
                                onSetStyle = { st -> scope.launch { prefsRepo.setNowPlayingStyle(st) } },
                                onExpand = { showNowPlaying = true },
                                onTogglePlayPause = { controller.togglePlayPause() },
                                onNext = { controller.skipNext() },
                                onPrev = { controller.skipPrevious() },
                                onSeek = { controller.seekTo(it) },
                                onToggleFavorite = { controller.toggleFavorite(tr) },
                                onOpenQueue = { showQueueSheet = true },
                                onOpenLyricsPicker = { showLyricsPicker = true },
                                onSwitchToVideo = {
                                    controller.launchMusicVideoLookup(tr) { vid ->
                                        controller.pauseForVideo()
                                        activeVideo = vid
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Full-Screen Flagship Now Playing Overlay
            AnimatedVisibility(
                visible = showNowPlaying && playback.currentTrack != null && activeVideo == null && !showYtLogin,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(220)),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
            ) {
                val lyrics by controller.currentLyrics.collectAsStateWithLifecycle()
                val loadingLyrics by controller.isLoadingLyrics.collectAsStateWithLifecycle()
                val lastTrack = remember { mutableStateOf<TrackItem?>(null) }
                if (playback.currentTrack != null) lastTrack.value = playback.currentTrack
                lastTrack.value?.let { tr ->
                    NowPlayingScreen(
                        track = tr,
                        isPlaying = playback.isPlaying,
                        isLoadingStream = playback.isLoadingStream,
                        shuffleEnabled = playback.shuffleEnabled,
                        repeatMode = playback.repeatMode,
                        audioConfig = audioConfig,
                        audioDiagnostics = audioDiag,
                        preferredStyle = prefs.nowPlayingStyle,
                        controlLayout = prefs.controlLayout,
                        seekbarStyle = prefs.seekbarStyle,
                        bgStyle = prefs.playerBgStyle,
                        cornerStyle = prefs.artCornerStyle,
                        hapticsEnabled = prefs.hapticsEnabled,
                        lyricsFontSizeSp = prefs.lyricsFontSizeSp,
                        lyricsBlurInactive = prefs.lyricsBlurInactive,
                        tabletFloatingPanel = prefs.tabletFloatingPanel,
                        lyrics = lyrics,
                        isLoadingLyrics = loadingLyrics,
                        positionProvider = { controller.telemetry.positionMs.get() },
                        spectrumProvider = { controller.telemetry.spectrumBars },
                        onSetStyle = { st -> scope.launch { prefsRepo.setNowPlayingStyle(st) } },
                        onSetControlLayout = { lay -> scope.launch { prefsRepo.setControlLayout(lay) } },
                        onSetSeekbarStyle = { sb -> scope.launch { prefsRepo.setSeekbarStyle(sb) } },
                        onSaveCustomization = { bg, cor, hap, lsz, lbr, pnl ->
                            scope.launch {
                                prefsRepo.setPlayerCustomization(bg, cor, hap, lsz, lbr, pnl)
                            }
                        },
                        onSwitchToVideo = {
                            controller.launchMusicVideoLookup(tr) { vid ->
                                controller.pauseForVideo()
                                activeVideo = vid
                            }
                        },
                        onDownload = { controller.downloadTrackOffline(tr) },
                        onClose = { showNowPlaying = false },
                        onTogglePlayPause = { controller.togglePlayPause() },
                        onNext = { controller.skipNext() },
                        onPrev = { controller.skipPrevious() },
                        onSeek = { controller.seekTo(it) },
                        onToggleFavorite = { controller.toggleFavorite(tr) },
                        onToggleShuffle = { controller.toggleShuffle() },
                        onCycleRepeat = { controller.cycleRepeat() },
                        onOpenQueue = { showQueueSheet = true },
                        onOpenMixer = { showMixerSheet = true },
                        onOpenLyricsPicker = { showLyricsPicker = true },
                        onOpenMore = { moreTrackTarget = tr }
                    )
                }
            }

            // Full-Screen Cinema Video Player
            AnimatedVisibility(
                visible = activeVideo != null,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160))
            ) {
                activeVideo?.let { vid ->
                    VideoPlayerScreen(
                        video = vid,
                        ambientMode = prefs.ambientEffectMode,
                        ambientIntensity = prefs.ambientIntensity,
                        ambientSpread = prefs.ambientSpread,
                        ambientSmoothing = prefs.ambientSmoothing,
                        ambientFloatingFrame = prefs.ambientFloatingFrame,
                        ambientPerfProfile = prefs.ambientPerfProfile,
                        ambientAutoDimBattery = prefs.ambientAutoDimBattery,
                        colorPreset = prefs.videoColorPreset,
                        subtitleSizeSp = prefs.subtitleSizeSp,
                        subtitleBoxed = prefs.subtitleBoxed,
                        subdlApiKey = prefs.subdlApiKey,
                        isInPip = isInPip,
                        onVideoAspectChanged = onVideoAspectChanged,
                        onResolveOnlineVideo = { controller.onlineRepo.resolveVideoStream(it) },
                        onSaveAmbient = { m, i, s, sm -> scope.launch { prefsRepo.setAmbient(m, i, s, sm) } },
                        onSaveAmbientOptions = { fr, pf, ad -> scope.launch { prefsRepo.setAmbientOptions(fr, pf, ad) } },
                        onSaveColorPreset = { p -> scope.launch { prefsRepo.setVideoColor(p) } },
                        onSaveSubtitleStyle = { sz, bx -> scope.launch { prefsRepo.setSubtitleStyle(sz, bx) } },
                        onSaveProgress = { v, pos, dur, sub, dly, aid -> controller.saveVideoProgress(v, pos, dur, sub, dly, aid) },
                        onEnterPip = onEnterPip,
                        onClose = { activeVideo = null }
                    )
                }
            }

            // On-Device YouTube Music WebView Sign-In
            AnimatedVisibility(
                visible = showYtLogin,
                enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(tween(180)),
                exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut(tween(150))
            ) {
                YtMusicLoginScreen(
                    onConnected = { cookie, name, handle, photo, authUser, pageId, visitorData, clientVersion ->
                        scope.launch {
                            com.auralis.player.data.online.YtMusicAuthEngine.configureSession(
                                authUser = authUser,
                                pageId = pageId,
                                visitorData = visitorData,
                                clientVersion = clientVersion
                            )
                            prefsRepo.saveYtSession(cookie, name, handle, photo, authUser, pageId, visitorData, clientVersion)
                            showYtLogin = false
                            controller.showMessage("Signed in as $name")
                            controller.refreshDiscover()
                        }
                    },
                    onClose = { showYtLogin = false }
                )
            }

            // Overlay SnackbarHost sits ABOVE full-screen players & login so every message is always visible!
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = if (isFullOverlayVisible) 24.dp else 90.dp, start = 16.dp, end = 16.dp)
            )

            // Sheets
            if (showQueueSheet) {
                QueueBottomSheet(
                    queue = playback.queue,
                    queueEntryIds = playback.queueEntryIds,
                    currentIndex = playback.queueIndex,
                    onSelectIndex = { controller.playQueueIndex(it) },
                    onMoveItem = { from, to -> controller.moveQueueItem(from, to) },
                    onRemoveItem = { idx -> controller.removeQueueItem(idx) },
                    onClearQueue = { controller.clearQueue() },
                    onSaveAsPlaylist = { name -> controller.saveQueueAsPlaylist(name) },
                    onDismiss = { showQueueSheet = false }
                )
            }
            if (showMixerSheet) {
                val clickActive by controller.clickTestActive.collectAsStateWithLifecycle()
                QuickMixerSheet(
                    config = audioConfig,
                    diagnostics = audioDiag,
                    clickTestActive = clickActive,
                    onUpdateConfig = { controller.updateAudioConfig(it) },
                    onToggleClickTest = { controller.toggleSyncClickTest() },
                    onOpenFullAudioStudio = {
                        showNowPlaying = false
                        setTab(AuralisTab.AUDIO)
                    },
                    onDismiss = { showMixerSheet = false }
                )
            }
            if (showLyricsPicker) {
                val lyrics by controller.currentLyrics.collectAsStateWithLifecycle()
                playback.currentTrack?.let { tr ->
                    LyricsPickerSheet(
                        track = tr,
                        currentOffsetMs = lyrics?.offsetMs ?: 0L,
                        onSearch = { q, a -> controller.lyricsEngine.searchCandidates(q, a) },
                        onPick = { controller.selectManualLyrics(it) },
                        onNudgeOffset = { controller.nudgeLyricsOffset(it) },
                        onResetOffset = { controller.resetLyricsOffset() },
                        onDismiss = { showLyricsPicker = false }
                    )
                }
            }
            moreTrackTarget?.let { target ->
                val playlists by controller.playlists.collectAsStateWithLifecycle()
                TrackMoreSheet(
                    track = target,
                    sleepMinutes = playback.sleepTimerRemainingMin,
                    speed = audioConfig.playbackSpeed,
                    pitch = audioConfig.pitchSemitones,
                    playlists = playlists,
                    onPlayNext = { controller.addToQueueNext(target) },
                    onEditMetadata = { t, a, al -> controller.updateTrackMetadata(target.id, t, a, al) },
                    onDownload = { controller.downloadTrackOffline(target) },
                    onSetSleep = { controller.setSleepTimer(it) },
                    onSetSpeed = { sp -> controller.updateAudioConfig { it.copy(playbackSpeed = sp) } },
                    onSetPitch = { pt -> controller.updateAudioConfig { it.copy(pitchSemitones = pt) } },
                    onAddToPlaylist = { pid -> controller.addTrackToPlaylist(pid, target) },
                    onCreatePlaylist = { name -> controller.createPlaylist(name, target) },
                    onDismiss = { moreTrackTarget = null }
                )
            }
        }
    }
}
