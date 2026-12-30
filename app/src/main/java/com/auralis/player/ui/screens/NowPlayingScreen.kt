package com.auralis.player.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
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
import androidx.core.view.WindowCompat
import com.auralis.player.data.model.ArtworkCornerStyle
import com.auralis.player.data.model.AudioDiagnostics
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.LyricsData
import com.auralis.player.data.model.NowPlayingStyle
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.PlayerControlLayout
import com.auralis.player.data.model.RepeatMode as AuralisRepeatMode
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.formatSampleRateKhz
import com.auralis.player.data.online.AppleCanvasEngine
import com.auralis.player.ui.components.AuraColors
import com.auralis.player.ui.components.autoContrastOn
import com.auralis.player.ui.components.rememberArtworkAura
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.PlusJakartaSans
import com.auralis.player.ui.theme.SpaceGrotesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Auralis v6.0 Flagship Now Playing Screen:
 * - Real AGSL swirling fluid artwork backdrop (with API 28–30 CPU blur fallback)
 * - SimpMusic-style **inline live synced lyric preview** directly beneath Artwork/Vinyl/Wave!
 * - Real **512-pt FFT RadialSpectrumStage** via `spectrumProvider`
 * - Density-scaled swipe-to-skip, dark-backdrop light system icons, responsive 360dp top switcher
 * - Safe `BoxWithConstraints` sizing & scrollable Player Studio sheet
 */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    track: TrackItem,
    isPlaying: Boolean,
    isLoadingStream: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: AuralisRepeatMode,
    audioConfig: AudioEngineConfig,
    audioDiagnostics: AudioDiagnostics,
    preferredStyle: NowPlayingStyle,
    controlLayout: PlayerControlLayout,
    seekbarStyle: SeekbarStyle,
    bgStyle: PlayerBgStyle,
    cornerStyle: ArtworkCornerStyle,
    hapticsEnabled: Boolean,
    lyricsFontSizeSp: Float,
    lyricsBlurInactive: Boolean,
    tabletFloatingPanel: Boolean,
    lyrics: LyricsData?,
    isLoadingLyrics: Boolean,
    positionProvider: () -> Long,
    spectrumProvider: () -> FloatArray = { FloatArray(0) },
    onSetStyle: (NowPlayingStyle) -> Unit,
    onSetControlLayout: (PlayerControlLayout) -> Unit,
    onSetSeekbarStyle: (SeekbarStyle) -> Unit,
    onSaveCustomization: (PlayerBgStyle, ArtworkCornerStyle, Boolean, Float, Boolean, Boolean) -> Unit,
    onSwitchToVideo: () -> Unit,
    onDownload: () -> Unit,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenMixer: () -> Unit,
    onOpenLyricsPicker: () -> Unit,
    onOpenMore: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val density = LocalDensity.current
    val aura = rememberArtworkAura(track.artworkUri, Color(0xFF4BE4C8))
    var canvasVideoUrl by remember(track.id) { mutableStateOf<String?>(null) }
    var showCustomizeSheet by remember { mutableStateOf(false) }

    val onNextLatest by rememberUpdatedState(onNext)
    val onPrevLatest by rememberUpdatedState(onPrev)
    val hapticsLatest by rememberUpdatedState(hapticsEnabled)
    val posGetter by rememberUpdatedState(positionProvider)

    // Ensure status/nav icons are crisp light over the dark fluid backdrop
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val ctrl = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = ctrl?.isAppearanceLightStatusBars ?: false
        val prevNav = ctrl?.isAppearanceLightNavigationBars ?: false
        ctrl?.isAppearanceLightStatusBars = false
        ctrl?.isAppearanceLightNavigationBars = false
        onDispose {
            ctrl?.isAppearanceLightStatusBars = prevStatus
            ctrl?.isAppearanceLightNavigationBars = prevNav
        }
    }

    // Fetch Apple Motion Canvas only when in Artwork mode (saves network/battery in Vinyl/Wave/Lyrics!)
    LaunchedEffect(track.id, preferredStyle) {
        if (preferredStyle != NowPlayingStyle.CANVAS) return@LaunchedEffect
        if (canvasVideoUrl != null) return@LaunchedEffect
        canvasVideoUrl = try {
            AppleCanvasEngine.fetchCanvasVideoUrl(track.title, track.artist)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    // Live single-line synced lyric preview (SimpMusic signature touch)
    var previewLyric by remember(track.id, lyrics?.trackKey) { mutableStateOf("") }
    val showInlineLyric = lyrics?.isSynced == true && preferredStyle != NowPlayingStyle.SPLIT_LYRICS
    LaunchedEffect(lyrics, showInlineLyric, isPlaying) {
        if (!showInlineLyric) {
            previewLyric = ""
            return@LaunchedEffect
        }
        val lines = lyrics?.lines.orEmpty()
        while (isActive) {
            val now = posGetter() + (lyrics?.offsetMs ?: 0L)
            var found = ""
            for (i in lines.indices) {
                if (now >= lines[i].startMs) found = lines[i].text else break
            }
            if (found != previewLyric) previewLyric = found
            if (!isPlaying) break
            delay(180L)
        }
    }

    val hapticTap: () -> Unit = {
        if (hapticsLatest) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val diagBadge = remember(audioDiagnostics, audioConfig) {
        buildString {
            append(audioDiagnostics.activeCodec)
            val sr = formatSampleRateKhz(audioDiagnostics.sourceSampleRateHz)
            if (sr.isNotBlank()) {
                append(" · ")
                append(sr)
            }
            if (audioDiagnostics.activeSourceLabel.isNotBlank() && audioDiagnostics.activeSourceLabel != "—") {
                append(" · ")
                append(audioDiagnostics.activeSourceLabel)
            }
            if (audioConfig.eqEnabled) append(" · EQ")
        }
    }

    val seed = remember(track.id, track.title) { fluidSeed(track) }
    val showingLyricsOnly = preferredStyle == NowPlayingStyle.SPLIT_LYRICS
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF06070B))
            .pointerInput(track.id, swipeThresholdPx) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onHorizontalDrag = { _, d -> dragAccum += d },
                    onDragCancel = { dragAccum = 0f },
                    onDragEnd = {
                        when {
                            dragAccum < -swipeThresholdPx -> {
                                hapticTap()
                                onNextLatest()
                            }
                            dragAccum > swipeThresholdPx -> {
                                hapticTap()
                                onPrevLatest()
                            }
                        }
                        dragAccum = 0f
                    }
                )
            }
    ) {
        val isWideLandscape = maxWidth >= 820.dp && maxWidth > maxHeight
        val isCompactPhone = maxWidth < 390.dp

        PlayerBackdrop(
            bgStyle = bgStyle,
            artworkUri = track.artworkUri,
            aura = aura,
            isPlaying = isPlaying,
            dimForLyrics = showingLyricsOnly,
            seed = seed
        )

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = if (isWideLandscape) 32.dp else 18.dp, vertical = 10.dp)
        ) {
            // Top Bar (Minimize | Mode Switcher | Studio | More)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircleBtn(contentDescription = "Minimize player", onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                }

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Black.copy(0.28f),
                    border = BorderStroke(
                        0.8.dp,
                        Brush.verticalGradient(listOf(Color.White.copy(0.24f), Color.White.copy(0.06f)))
                    ),
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)
                ) {
                    LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(NowPlayingStyle.entries, key = { it.name }) { st ->
                            val sel = preferredStyle == st
                            Surface(
                                onClick = { hapticTap(); onSetStyle(st) },
                                shape = RoundedCornerShape(18.dp),
                                color = if (sel) Color.White else Color.Transparent,
                                modifier = Modifier.semantics {
                                    role = Role.Tab
                                    selected = sel
                                }
                            ) {
                                Text(
                                    st.label,
                                    style = MonoNumericStyle.copy(
                                        fontSize = if (isCompactPhone) 9.5.sp else 10.5.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (sel) Color(0xFF07080C) else Color.White.copy(0.84f),
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = if (isCompactPhone) 8.dp else 11.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassCircleBtn(contentDescription = "Player Studio", onClick = { showCustomizeSheet = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                    GlassCircleBtn(contentDescription = "More options", onClick = onOpenMore) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Responsive Center Stage
            if (isWideLandscape) {
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BoxWithConstraints(Modifier.weight(0.48f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val sz = minOf(maxWidth * 0.88f, maxHeight * 0.86f).coerceAtMost(460.dp)
                        RenderStage(
                            mode = if (showingLyricsOnly) NowPlayingStyle.CANVAS else preferredStyle,
                            track = track,
                            sizeDp = sz,
                            cornerStyle = cornerStyle,
                            isPlaying = isPlaying,
                            aura = aura,
                            canvasVideoUrl = canvasVideoUrl,
                            positionProvider = positionProvider,
                            spectrumProvider = spectrumProvider
                        )
                    }
                    Box(Modifier.weight(0.52f).fillMaxHeight()) {
                        AppleLyricsStage(
                            lyrics = lyrics,
                            isLoading = isLoadingLyrics,
                            fontSizeSp = lyricsFontSizeSp,
                            blurInactive = lyricsBlurInactive,
                            positionProvider = positionProvider,
                            onSeek = onSeek,
                            onOpenPicker = onOpenLyricsPicker
                        )
                    }
                }
            } else {
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = preferredStyle,
                            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                            label = "npStageV6"
                        ) { mode ->
                            if (mode == NowPlayingStyle.SPLIT_LYRICS) {
                                AppleLyricsStage(
                                    lyrics = lyrics,
                                    isLoading = isLoadingLyrics,
                                    fontSizeSp = lyricsFontSizeSp,
                                    blurInactive = lyricsBlurInactive,
                                    positionProvider = positionProvider,
                                    onSeek = onSeek,
                                    onOpenPicker = onOpenLyricsPicker
                                )
                            } else {
                                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    val sz = minOf(maxWidth * 0.88f, maxHeight * 0.88f).coerceAtMost(440.dp)
                                    RenderStage(mode, track, sz, cornerStyle, isPlaying, aura, canvasVideoUrl, positionProvider, spectrumProvider)
                                }
                            }
                        }
                    }

                    // SimpMusic-style inline live lyric preview line (tap jumps into Lyrics!)
                    AnimatedVisibility(
                        visible = showInlineLyric && previewLyric.isNotBlank(),
                        enter = fadeIn(tween(220)),
                        exit = fadeOut(tween(160))
                    ) {
                        Surface(
                            onClick = { hapticTap(); onSetStyle(NowPlayingStyle.SPLIT_LYRICS) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        ) {
                            Text(
                                previewLyric,
                                fontFamily = PlusJakartaSans,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.90f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .widthIn(max = 360.dp)
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Unified Control Dock
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            fontFamily = SpaceGrotesk,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                            letterSpacing = (-0.4).sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.basicMarquee(iterations = if (isPlaying) Int.MAX_VALUE else 0)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            track.artist,
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.5.sp,
                            color = Color.White.copy(0.74f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    GlassCircleBtn(
                        contentDescription = if (track.isFavorite) "Remove from Favorites" else "Add to Favorites",
                        onClick = { hapticTap(); onToggleFavorite() }
                    ) {
                        Icon(
                            if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (track.isFavorite) Color(0xFFFF5E8E) else Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                AuralisMultiSeekbar(
                    style = seekbarStyle,
                    trackSeed = track.id,
                    positionProvider = positionProvider,
                    durationMs = track.durationMs,
                    isPlaying = isPlaying,
                    aura = aura,
                    onSeek = onSeek,
                    hapticsEnabled = hapticsEnabled,
                    centerBadgeText = diagBadge,
                    onClickBadge = onOpenMixer
                )

                FlagshipTransportRow(
                    layout = controlLayout,
                    isPlaying = isPlaying,
                    isLoading = isLoadingStream,
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    accent = aura.tertiary,
                    onToggleShuffle = { hapticTap(); onToggleShuffle() },
                    onPrev = { hapticTap(); onPrev() },
                    onTogglePlayPause = { hapticTap(); onTogglePlayPause() },
                    onNext = { hapticTap(); onNext() },
                    onCycleRepeat = { hapticTap(); onCycleRepeat() }
                )

                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    item(key = "act_lyrics") {
                        ActionPill(
                            label = "Lyrics",
                            icon = Icons.Rounded.Lyrics,
                            active = showingLyricsOnly
                        ) {
                            hapticTap()
                            onSetStyle(if (showingLyricsOnly) NowPlayingStyle.CANVAS else NowPlayingStyle.SPLIT_LYRICS)
                        }
                    }
                    item(key = "act_video") {
                        ActionPill("Video", Icons.Rounded.MusicVideo, false) { hapticTap(); onSwitchToVideo() }
                    }
                    item(key = "act_audio") {
                        ActionPill(
                            label = if (audioConfig.eqEnabled) audioConfig.eqPresetName else "Audio",
                            icon = Icons.Rounded.Tune,
                            active = audioConfig.eqEnabled || audioConfig.dualOutputEnabled
                        ) { hapticTap(); onOpenMixer() }
                    }
                    if (track.isOnlineOnly) {
                        item(key = "act_save") {
                            ActionPill("Save", Icons.Rounded.Download, false) { hapticTap(); onDownload() }
                        }
                    }
                    item(key = "act_queue") {
                        ActionPill("Queue", Icons.AutoMirrored.Rounded.QueueMusic, false) { hapticTap(); onOpenQueue() }
                    }
                }
            }
        }
    }

    if (showCustomizeSheet) {
        var fontDraft by remember(lyricsFontSizeSp) { mutableFloatStateOf(lyricsFontSizeSp) }
        ModalBottomSheet(
            onDismissRequest = { showCustomizeSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF0E1018)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Player Studio", fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Color.White)

                SheetLabel("BUTTON LAYOUT")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlayerControlLayout.entries, key = { it.name }) { lay ->
                        FilterChip(selected = controlLayout == lay, onClick = { onSetControlLayout(lay) }, label = { Text(lay.label) })
                    }
                }

                SheetLabel("SEEKBAR STYLE")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SeekbarStyle.entries, key = { it.name }) { sb ->
                        FilterChip(selected = seekbarStyle == sb, onClick = { onSetSeekbarStyle(sb) }, label = { Text(sb.label) })
                    }
                }

                SheetLabel("BACKGROUND")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlayerBgStyle.entries, key = { it.name }) { bg ->
                        FilterChip(
                            selected = bgStyle == bg,
                            onClick = { onSaveCustomization(bg, cornerStyle, hapticsEnabled, fontDraft, lyricsBlurInactive, tabletFloatingPanel) },
                            label = { Text(bg.label) }
                        )
                    }
                }

                SheetLabel("ARTWORK SHAPE")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ArtworkCornerStyle.entries, key = { it.name }) { cor ->
                        FilterChip(
                            selected = cornerStyle == cor,
                            onClick = { onSaveCustomization(bgStyle, cor, hapticsEnabled, fontDraft, lyricsBlurInactive, tabletFloatingPanel) },
                            label = { Text(cor.label) }
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tactile Haptics", color = Color.White)
                    Switch(hapticsEnabled, { onSaveCustomization(bgStyle, cornerStyle, it, fontDraft, lyricsBlurInactive, tabletFloatingPanel) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Blur Inactive Lyrics", color = Color.White)
                    Switch(lyricsBlurInactive, { onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, fontDraft, it, tabletFloatingPanel) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Landscape Tablet Panel", color = Color.White)
                    Switch(tabletFloatingPanel, { onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, fontDraft, lyricsBlurInactive, it) })
                }
                Text("Lyrics Font Size · ${fontDraft.toInt()}sp", style = MonoNumericStyle, color = Color.White.copy(0.75f))
                Slider(
                    value = fontDraft,
                    onValueChange = { fontDraft = it },
                    onValueChangeFinished = {
                        onSaveCustomization(bgStyle, cornerStyle, hapticsEnabled, fontDraft, lyricsBlurInactive, tabletFloatingPanel)
                    },
                    valueRange = 18f..34f
                )
            }
        }
    }
}

@Composable
private fun FlagshipTransportRow(
    layout: PlayerControlLayout,
    isPlaying: Boolean,
    isLoading: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: AuralisRepeatMode,
    accent: Color,
    onToggleShuffle: () -> Unit,
    onPrev: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    val playShape: Shape = when (layout) {
        PlayerControlLayout.CLASSIC -> RoundedCornerShape(24.dp)
        PlayerControlLayout.ORBIT -> CircleShape
        PlayerControlLayout.MOSAIC -> RoundedCornerShape(topStart = 28.dp, topEnd = 12.dp, bottomEnd = 28.dp, bottomStart = 12.dp)
        PlayerControlLayout.FOCUS -> CircleShape
        PlayerControlLayout.GALLERY -> RoundedCornerShape(18.dp)
    }
    val playWidth = when (layout) {
        PlayerControlLayout.CLASSIC -> 88.dp
        PlayerControlLayout.MOSAIC -> 78.dp
        else -> 68.dp
    }
    val playHeight = if (layout == PlayerControlLayout.FOCUS) 68.dp else 64.dp
    val sideBtnShape: Shape = when (layout) {
        PlayerControlLayout.GALLERY -> RoundedCornerShape(14.dp)
        else -> CircleShape
    }
    val showSideTonal = layout != PlayerControlLayout.FOCUS
    val playDesc = if (isPlaying) "Pause" else "Play"
    val repeatDesc = when (repeatMode) {
        AuralisRepeatMode.OFF -> "Repeat off"
        AuralisRepeatMode.ALL -> "Repeat all"
        AuralisRepeatMode.ONE -> "Repeat one"
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.Shuffle,
                contentDescription = if (shuffleEnabled) "Shuffle on" else "Shuffle off",
                tint = if (shuffleEnabled) accent else Color.White.copy(0.64f),
                modifier = Modifier.size(22.dp)
            )
        }

        if (showSideTonal) {
            Surface(
                onClick = onPrev,
                shape = sideBtnShape,
                color = Color.White.copy(0.11f),
                border = BorderStroke(0.7.dp, Color.White.copy(0.16f)),
                modifier = Modifier.size(50.dp).semantics { contentDescription = "Previous track" }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        } else {
            IconButton(onClick = onPrev, modifier = Modifier.size(54.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track", tint = Color.White, modifier = Modifier.size(38.dp))
            }
        }

        if (layout == PlayerControlLayout.FOCUS) {
            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(playWidth, playHeight).semantics { contentDescription = playDesc }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isLoading) CircularProgressIndicator(Modifier.size(30.dp), color = Color.White, strokeWidth = 2.5.dp)
                    else Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(54.dp))
                }
            }
        } else {
            val fill = Color.White
            Surface(
                onClick = onTogglePlayPause,
                shape = playShape,
                color = fill,
                shadowElevation = 14.dp,
                modifier = Modifier.size(playWidth, playHeight).semantics { contentDescription = playDesc }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isLoading) CircularProgressIndicator(Modifier.size(26.dp), color = autoContrastOn(fill), strokeWidth = 2.5.dp)
                    else Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, tint = autoContrastOn(fill), modifier = Modifier.size(36.dp))
                }
            }
        }

        if (showSideTonal) {
            Surface(
                onClick = onNext,
                shape = sideBtnShape,
                color = Color.White.copy(0.11f),
                border = BorderStroke(0.7.dp, Color.White.copy(0.16f)),
                modifier = Modifier.size(50.dp).semantics { contentDescription = "Next track" }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        } else {
            IconButton(onClick = onNext, modifier = Modifier.size(54.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next track", tint = Color.White, modifier = Modifier.size(38.dp))
            }
        }

        IconButton(onClick = onCycleRepeat, modifier = Modifier.size(48.dp)) {
            Icon(
                if (repeatMode == AuralisRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                contentDescription = repeatDesc,
                tint = if (repeatMode != AuralisRepeatMode.OFF) accent else Color.White.copy(0.64f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun NowPlayingSidePanel(
    track: TrackItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    cornerStyle: ArtworkCornerStyle,
    preferredStyle: NowPlayingStyle,
    seekbarStyle: SeekbarStyle,
    lyrics: LyricsData?,
    isLoadingLyrics: Boolean,
    lyricsFontSizeSp: Float,
    lyricsBlurInactive: Boolean,
    hapticsEnabled: Boolean,
    codecBadge: String,
    positionProvider: () -> Long,
    spectrumProvider: () -> FloatArray = { FloatArray(0) },
    onSetStyle: (NowPlayingStyle) -> Unit,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyricsPicker: () -> Unit,
    onSwitchToVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val aura = rememberArtworkAura(track.artworkUri, Color(0xFF4BE4C8))
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(356.dp)
            .padding(end = 12.dp, top = 12.dp, bottom = 12.dp),
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
        border = BorderStroke(
            0.9.dp,
            Brush.verticalGradient(listOf(Color.White.copy(0.24f), Color.White.copy(0.06f)))
        ),
        shadowElevation = 20.dp
    ) {
        Box(Modifier.fillMaxSize()) {
            PlayerBackdrop(
                bgStyle = PlayerBgStyle.FLUID_ARTWORK,
                artworkUri = track.artworkUri,
                aura = aura,
                isPlaying = isPlaying,
                dimForLyrics = preferredStyle == NowPlayingStyle.SPLIT_LYRICS,
                seed = fluidSeed(track)
            )
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(0.28f),
                        border = BorderStroke(0.7.dp, Color.White.copy(0.14f))
                    ) {
                        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            NowPlayingStyle.entries.forEach { st ->
                                val sel = preferredStyle == st
                                Surface(
                                    onClick = { onSetStyle(st) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (sel) Color.White else Color.Transparent,
                                    modifier = Modifier.semantics {
                                        role = Role.Tab
                                        selected = sel
                                    }
                                ) {
                                    Text(
                                        st.label,
                                        style = MonoNumericStyle.copy(
                                            fontSize = 9.5.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (sel) Color(0xFF07080C) else Color.White.copy(0.8f),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = onExpand, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.OpenInFull, "Expand player", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }

                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (preferredStyle == NowPlayingStyle.SPLIT_LYRICS) {
                        AppleLyricsStage(
                            lyrics = lyrics,
                            isLoading = isLoadingLyrics,
                            fontSizeSp = (lyricsFontSizeSp - 5f).coerceAtLeast(18f),
                            blurInactive = lyricsBlurInactive,
                            positionProvider = positionProvider,
                            onSeek = onSeek,
                            onOpenPicker = onOpenLyricsPicker
                        )
                    } else {
                        val sz = minOf(maxWidth * 0.85f, maxHeight * 0.85f).coerceAtMost(240.dp)
                        RenderStage(preferredStyle, track, sz, cornerStyle, isPlaying, aura, null, positionProvider, spectrumProvider)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(42.dp)) {
                            Icon(
                                if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (track.isFavorite) "Remove from Favorites" else "Add to Favorites",
                                tint = if (track.isFavorite) Color(0xFFFF5E8E) else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    AuralisMultiSeekbar(seekbarStyle, track.id, positionProvider, track.durationMs, isPlaying, aura, onSeek, hapticsEnabled, codecBadge, onExpand)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPrev, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.SkipPrevious, "Previous track", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = Color.White,
                            modifier = Modifier.size(54.dp).semantics { contentDescription = if (isPlaying) "Pause" else "Play" }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isLoading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
                                else Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(30.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.SkipNext, "Next track", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        PanelFooterChip("LYRICS") {
                            onSetStyle(if (preferredStyle == NowPlayingStyle.SPLIT_LYRICS) NowPlayingStyle.CANVAS else NowPlayingStyle.SPLIT_LYRICS)
                        }
                        PanelFooterChip("VIDEO", onSwitchToVideo)
                        PanelFooterChip("QUEUE", onOpenQueue)
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderStage(
    mode: NowPlayingStyle,
    track: TrackItem,
    sizeDp: Dp,
    cornerStyle: ArtworkCornerStyle,
    isPlaying: Boolean,
    aura: AuraColors,
    canvasVideoUrl: String?,
    positionProvider: () -> Long,
    spectrumProvider: () -> FloatArray
) {
    when (mode) {
        NowPlayingStyle.VINYL -> VinylPlatterStage(track, sizeDp, isPlaying, aura, positionProvider)
        NowPlayingStyle.SPECTRUM -> RadialSpectrumStage(track, sizeDp, isPlaying, aura, spectrumProvider)
        else -> CrispArtworkStage(track, sizeDp, cornerStyle, isPlaying, aura, canvasVideoUrl)
    }
}

@Composable
private fun GlassCircleBtn(
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.White.copy(0.11f),
        border = BorderStroke(0.7.dp, Brush.verticalGradient(listOf(Color.White.copy(0.24f), Color.White.copy(0.06f)))),
        modifier = Modifier.size(44.dp).semantics { this.contentDescription = contentDescription }
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun ActionPill(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (active) Color.White else Color.White.copy(0.11f),
        border = BorderStroke(0.7.dp, Color.White.copy(if (active) 0.9f else 0.16f))
    ) {
        Row(Modifier.padding(horizontal = 13.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (active) Color(0xFF07080C) else Color.White, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MonoNumericStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (active) Color(0xFF07080C) else Color.White
            )
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text,
        style = MonoNumericStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp),
        color = Color.White.copy(0.55f)
    )
}

@Composable
private fun PanelFooterChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(0.10f)
    ) {
        Text(
            label,
            style = MonoNumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White.copy(0.88f),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
