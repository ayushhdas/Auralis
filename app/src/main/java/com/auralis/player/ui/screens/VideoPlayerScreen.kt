package com.auralis.player.ui.screens

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Outline
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import com.auralis.player.data.model.AmbientEffectMode
import com.auralis.player.data.model.AmbientPerfProfile
import com.auralis.player.data.model.VideoColorPreset
import com.auralis.player.data.model.VideoItem
import com.auralis.player.data.model.formatTimeMs
import com.auralis.player.data.online.NewPipeBootstrap
import com.auralis.player.data.online.OnlineCaptionTrack
import com.auralis.player.data.online.ResolvedVideoStream
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.video.AmbientFrame
import com.auralis.player.video.SubtitleCue
import com.auralis.player.video.SubtitleEngine
import com.auralis.player.video.VideoAmbientOverlay
import com.auralis.player.video.VideoAmbientSampler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.net.URLEncoder
import kotlin.math.abs

private enum class AspectChoice(val label: String, val mode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("Zoom", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    FIXED_W("Width", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    RATIO_16_9("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    RATIO_21_9("21:9", AspectRatioFrameLayout.RESIZE_MODE_FIT)
}

private fun Context.findVideoActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Auralis v7.1 Cinema Video Player:
 * - Zero-copy Hardware Composer SurfaceView for stutter-free 4K/HDR10/Dolby Vision playback
 * - Memory-capped 4K-safe ExoPlayer (64 MB buffer ceiling + decoder fallback) & VLC backup engine
 * - Asynchronous HandlerThread PixelCopy 32-zone Ambilight (zero UI-thread stalls, zero shader spam)
 * - Lifecycle-aware pause/save, immersive system bars, restored brightness, dynamic battery listener
 * - Non-teleporting exit-fade gesture HUDs, cumulative double-tap seek, A–B loop, PiP aspect updates
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerScreen(
    video: VideoItem,
    ambientMode: AmbientEffectMode,
    ambientIntensity: Float,
    ambientSpread: Float,
    ambientSmoothing: Float,
    ambientFloatingFrame: Boolean,
    ambientPerfProfile: AmbientPerfProfile,
    ambientAutoDimBattery: Boolean,
    colorPreset: VideoColorPreset,
    subtitleSizeSp: Float,
    subtitleBoxed: Boolean,
    subdlApiKey: String,
    isInPip: Boolean,
    onVideoAspectChanged: (Float) -> Unit = {},
    onResolveOnlineVideo: suspend (String) -> ResolvedVideoStream?,
    onSaveAmbient: (AmbientEffectMode, Float, Float, Float) -> Unit,
    onSaveAmbientOptions: (Boolean, AmbientPerfProfile, Boolean) -> Unit,
    onSaveColorPreset: (VideoColorPreset) -> Unit,
    onSaveSubtitleStyle: (Float, Boolean) -> Unit,
    onSaveProgress: (VideoItem, Long, Long, String?, Long, Int) -> Unit,
    onEnterPip: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findVideoActivity() }
    val audioMgr = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tokens = LocalAuralisTokens.current

    val onAspectLatest by rememberUpdatedState(onVideoAspectChanged)

    val ambientSampler = remember { VideoAmbientSampler() }
    var ambientFrame by remember(video.id) { mutableStateOf(AmbientFrame()) }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    var aspectLayoutRef by remember { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var videoAspect by remember(video.id) { mutableFloatStateOf(0f) }
    var is4KVideo by remember(video.id) { mutableStateOf(false) }
    var videoResBadge by remember(video.id) { mutableStateOf<String?>(null) }
    var boundSurfacePair by remember(video.id) { mutableStateOf<Pair<ExoPlayer, SurfaceView>?>(null) }

    var useVlcFallback by remember(video.id) { mutableStateOf(false) }
    var resumePositionMs by remember(video.id) { mutableLongStateOf(video.lastPositionMs) }
    var isLoading by remember(video.id) { mutableStateOf(true) }
    var isPlaying by remember(video.id) { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var errorMsg by remember(video.id) { mutableStateOf<String?>(null) }
    var posMs by remember(video.id) { mutableLongStateOf(video.lastPositionMs) }
    var durMs by remember(video.id) { mutableLongStateOf(video.durationMs.coerceAtLeast(1L)) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var aspect by remember { mutableStateOf(AspectChoice.FIT) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var isBoosting2x by remember { mutableStateOf(false) }

    // Persist last HUD side/type so exit fade NEVER teleports across the screen!
    var sideGaugeType by remember { mutableStateOf<String?>(null) }
    var lastSideGaugeType by remember { mutableStateOf("vol") }
    var sideGaugeFrac by remember { mutableFloatStateOf(0f) }
    var doubleTapSide by remember { mutableIntStateOf(0) }
    var lastDoubleTapSide by remember { mutableIntStateOf(1) }

    val initialBrightness = remember(activity, context) {
        val winB = activity?.window?.attributes?.screenBrightness ?: -1f
        if (winB > 0f) winB
        else {
            val sys = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(140)
            (sys / 255f).coerceIn(0.08f, 1f)
        }
    }
    var currentBrightness by remember { mutableFloatStateOf(initialBrightness) }

    var showAmbientSheet by remember { mutableStateOf(false) }
    var showSubSheet by remember { mutableStateOf(false) }
    var showAudioSpeedSheet by remember { mutableStateOf(false) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var doubleTapAccumSec by remember { mutableIntStateOf(0) }
    var loopAMs by remember(video.id) { mutableLongStateOf(-1L) }
    var loopBMs by remember(video.id) { mutableLongStateOf(-1L) }

    var exoTextGroups by remember(video.id) { mutableStateOf<List<Pair<Tracks.Group, String>>>(emptyList()) }
    var exoAudioGroups by remember(video.id) { mutableStateOf<List<Pair<Tracks.Group, String>>>(emptyList()) }
    var selectedTextIdx by remember(video.id) { mutableIntStateOf(-1) }
    var selectedAudioIdx by remember(video.id) { mutableIntStateOf(0) }
    var onlineCaptions by remember(video.id) { mutableStateOf<List<OnlineCaptionTrack>>(emptyList()) }
    var nativeCueText by remember { mutableStateOf<String?>(null) }
    var externalCues by remember(video.id) { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var externalSubPath by remember(video.id) { mutableStateOf(video.sidecarSubtitlePath) }
    var subDelayMs by remember(video.id) { mutableLongStateOf(0L) }
    var activeSubText by remember { mutableStateOf<String?>(null) }
    var useExternalSub by remember(video.id) { mutableStateOf(video.sidecarSubtitlePath != null) }

    var exoRef by remember(video.id) { mutableStateOf<ExoPlayer?>(null) }
    var vlcPlayerRef by remember(video.id) { mutableStateOf<VlcMediaPlayer?>(null) }

    // Dynamic battery percentage receiver
    var batteryPct by remember { mutableIntStateOf(100) }
    DisposableEffect(context, ambientAutoDimBattery) {
        if (!ambientAutoDimBattery) return@DisposableEffect onDispose {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
                if (lvl >= 0) batteryPct = (lvl * 100) / scale
            }
        }
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sticky?.let {
            val lvl = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { s -> s > 0 } ?: 100
            if (lvl >= 0) batteryPct = (lvl * 100) / scale
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // Keep screen awake while playing video
    DisposableEffect(view, isPlaying) {
        val prev = view.keepScreenOn
        view.keepScreenOn = isPlaying
        onDispose { view.keepScreenOn = prev }
    }

    // Restore original screen brightness & orientation when leaving player
    DisposableEffect(activity) {
        val prevBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        val prevOrient = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = prevBrightness
                w.attributes = lp
            }
            activity?.requestedOrientation = prevOrient
        }
    }

    // Immersive system bars synced with controls visibility
    DisposableEffect(view, controlsVisible, isInPip) {
        val window = activity?.window
        val ctrl = window?.let { WindowCompat.getInsetsController(it, view) }
        ctrl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl?.isAppearanceLightStatusBars = false
        ctrl?.isAppearanceLightNavigationBars = false
        if (!controlsVisible && !isInPip) {
            ctrl?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            ctrl?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            ctrl?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Lifecycle pause/save when user switches apps (unless entering PiP!)
    DisposableEffect(lifecycleOwner, isInPip) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !isInPip) {
                exoRef?.pause()
                vlcPlayerRef?.pause()
                onSaveProgress(video, posMs, durMs, externalSubPath, subDelayMs, selectedAudioIdx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Reset ambient history on new video
    LaunchedEffect(video.id) {
        ambientSampler.resetHistory()
    }

    // Pick local .srt / .vtt / .ass file (preserves extension, IO read)
    val pickSubtitleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val ext = when {
                mime.contains("vtt") -> ".vtt"
                mime.contains("ass") || mime.contains("ssa") -> ".ass"
                uri.toString().lowercase().endsWith(".vtt") -> ".vtt"
                uri.toString().lowercase().endsWith(".ass") -> ".ass"
                else -> ".srt"
            }
            val cached = SubtitleEngine.copyUriToCache(context, uri, "picked_${video.id.hashCode()}$ext") ?: return@launch
            val cues = withContext(Dispatchers.IO) {
                SubtitleEngine.parseText(runCatching { cached.readText() }.getOrDefault(""))
            }
            externalCues = cues
            externalSubPath = cached.absolutePath
            useExternalSub = cues.isNotEmpty()
        }
    }

    // Auto-load sidecar subtitle on IO thread
    LaunchedEffect(video.id, video.sidecarSubtitlePath) {
        val sidecar = video.sidecarSubtitlePath ?: return@LaunchedEffect
        val cues = withContext(Dispatchers.IO) {
            val f = File(sidecar)
            if (f.exists() && f.canRead()) {
                SubtitleEngine.parseText(runCatching { f.readText() }.getOrDefault(""))
            } else emptyList()
        }
        if (cues.isNotEmpty()) {
            externalCues = cues
            useExternalSub = true
        }
    }

    // Primary Media3 ExoPlayer setup
    DisposableEffect(video.id, useVlcFallback) {
        if (useVlcFallback) return@DisposableEffect onDispose {}
        ambientSampler.start()
        var disposed = false

        val okFactory = OkHttpDataSource.Factory(NewPipeBootstrap.sharedHttpClient)
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
        val dsFactory = DefaultDataSource.Factory(context, okFactory)
        val msFactory = DefaultMediaSourceFactory(dsFactory)

        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                30_000, // maxBufferMs
                2_000,  // bufferForPlaybackMs
                4_000   // bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(64 * 1024 * 1024) // hard 64 MB cap prevents 4K OOM crashes
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(msFactory)
            .setLoadControl(loadControl)
            .build()
        exoRef = player

        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (disposed || exoRef !== player) return
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                    videoAspect = ratio
                    val maxDim = maxOf(videoSize.width, videoSize.height)
                    val minDim = minOf(videoSize.width, videoSize.height)
                    is4KVideo = maxDim >= 2560 || minDim >= 1440
                    videoResBadge = when {
                        maxDim >= 3800 || minDim >= 2100 -> "4K"
                        maxDim >= 2500 || minDim >= 1400 -> "2K"
                        minDim >= 1000 -> "1080p"
                        minDim >= 700 -> "720p"
                        else -> null
                    }
                    onAspectLatest(ratio)
                    if (aspect != AspectChoice.RATIO_16_9 && aspect != AspectChoice.RATIO_21_9) {
                        aspectLayoutRef?.setAspectRatio(ratio)
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (disposed || exoRef !== player) return
                isPlaying = playing
                if (playing) isLoading = false
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (disposed || exoRef !== player) return
                when (state) {
                    Player.STATE_READY -> {
                        isLoading = false
                        if (player.duration > 0L) durMs = player.duration
                    }
                    Player.STATE_BUFFERING -> isLoading = true
                    Player.STATE_ENDED -> isPlaying = false
                    else -> Unit
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (disposed || exoRef !== player) return
                exoTextGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.mapIndexed { idx, g ->
                    val fmt = g.getTrackFormat(0)
                    g to (fmt.label ?: fmt.language?.uppercase() ?: "Subtitle ${idx + 1}")
                }
                exoAudioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.mapIndexed { idx, g ->
                    val fmt = g.getTrackFormat(0)
                    g to (fmt.label ?: fmt.language?.uppercase() ?: "Audio ${idx + 1}")
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                if (!useExternalSub && !disposed) {
                    nativeCueText = cueGroup.cues.mapNotNull { it.text?.toString() }
                        .joinToString("\n")
                        .takeIf { it.isNotBlank() }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (disposed || exoRef !== player) return
                isLoading = false
                errorMsg = if (video.isOnline) {
                    "Stream failed to play. Check your connection and retry."
                } else {
                    "ExoPlayer couldn't decode this format — tap \"Try VLC Engine\" below."
                }
            }
        })

        val job = scope.launch {
            errorMsg = null
            isLoading = true
            try {
                if (video.isOnline && video.onlineVideoId != null) {
                    val resolved = onResolveOnlineVideo(video.onlineVideoId)
                    if (disposed || exoRef !== player) return@launch
                    if (resolved == null) {
                        isLoading = false
                        errorMsg = "Could not load online video stream right now."
                        return@launch
                    }
                    onlineCaptions = resolved.captionUrls
                    if (resolved.durationMs > 0L) durMs = resolved.durationMs
                    val videoSource = msFactory.createMediaSource(MediaItem.fromUri(resolved.videoUrl))
                    if (resolved.audioUrl != null) {
                        val audioSource = msFactory.createMediaSource(MediaItem.fromUri(resolved.audioUrl))
                        player.setMediaSource(MergingMediaSource(videoSource, audioSource))
                    } else {
                        player.setMediaSource(videoSource)
                    }
                } else {
                    player.setMediaItem(MediaItem.fromUri(Uri.parse(video.contentUri)))
                }
                if (disposed || exoRef !== player) return@launch
                if (resumePositionMs > 2000L) player.seekTo(resumePositionMs)
                player.setPlaybackSpeed(speed)
                player.prepare()
                player.playWhenReady = true
                surfaceViewRef?.let { sv ->
                    if (boundSurfacePair?.first !== player || boundSurfacePair?.second !== sv) {
                        player.setVideoSurfaceView(sv)
                        boundSurfacePair = player to sv
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (!disposed && exoRef === player) {
                    isLoading = false
                    errorMsg = "Playback initialization failed."
                }
            }
        }

        onDispose {
            disposed = true
            job.cancel()
            resumePositionMs = posMs
            onSaveProgress(video, posMs, durMs, externalSubPath, subDelayMs, selectedAudioIdx)
            ambientSampler.release()
            boundSurfacePair?.let { (p, sv) -> runCatching { p.clearVideoSurfaceView(sv) } }
            boundSurfacePair = null
            exoRef = null
            runCatching { player.release() }
        }
    }

    val effectiveAmbientIntensity = if (ambientAutoDimBattery && batteryPct in 1..20) {
        (ambientIntensity * 0.45f).coerceAtLeast(0.15f)
    } else ambientIntensity

    // Smooth clock & 4K-aware async HandlerThread PixelCopy Ambilight sampling (never blocks UI!)
    LaunchedEffect(
        useVlcFallback, ambientMode, ambientSpread, ambientSmoothing, ambientPerfProfile,
        useExternalSub, externalCues, subDelayMs, isScrubbing, isPlaying, is4KVideo, isInPip
    ) {
        var lastSampleMs = 0L
        val effectiveDelayMs = if (is4KVideo) maxOf(ambientPerfProfile.delayMs, 220L) else ambientPerfProfile.delayMs
        while (isActive) {
            if (!isScrubbing) {
                val curPos = if (!useVlcFallback) exoRef?.currentPosition?.coerceAtLeast(0L) ?: posMs
                else vlcPlayerRef?.time?.coerceAtLeast(0L) ?: posMs
                posMs = curPos
                if (loopAMs >= 0L && loopBMs > loopAMs + 500L && curPos >= loopBMs) {
                    if (!useVlcFallback) exoRef?.seekTo(loopAMs) else vlcPlayerRef?.time = loopAMs
                    posMs = loopAMs
                }
                if (!useVlcFallback) {
                    val d = exoRef?.duration ?: 0L
                    if (d > 0L) durMs = d
                }
                activeSubText = if (useExternalSub && externalCues.isNotEmpty()) {
                    SubtitleEngine.activeCueText(externalCues, curPos, subDelayMs)
                } else nativeCueText
            }

            val now = System.currentTimeMillis()
            if (now - lastSampleMs >= effectiveDelayMs && isPlaying && !useVlcFallback &&
                ambientMode != AmbientEffectMode.OFF && !isInPip && !isScrubbing
            ) {
                lastSampleMs = now
                surfaceViewRef?.let { sv ->
                    ambientSampler.sampleSurface(sv, ambientMode, ambientSpread, ambientSmoothing) { f ->
                        ambientFrame = f
                    }
                }
            }
            delay(50L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showAmbientSheet, showSubSheet, showAudioSpeedSheet) {
        if (controlsVisible && isPlaying && !isScrubbing && !showAmbientSheet && !showSubSheet && !showAudioSpeedSheet) {
            delay(3800L)
            controlsVisible = false
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) { delay(900L); gestureHudText = null }
    }
    LaunchedEffect(doubleTapSide, doubleTapAccumSec) {
        if (doubleTapSide != 0) {
            delay(750L)
            doubleTapSide = 0
            doubleTapAccumSec = 0
        }
    }
    LaunchedEffect(sideGaugeType, sideGaugeFrac) {
        if (sideGaugeType != null) { delay(1000L); sideGaugeType = null }
    }

    val cornerRadiusDp = if (isInPip || ambientMode == AmbientEffectMode.OFF || !ambientFloatingFrame) 0f else 18f

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoAmbientOverlay(
            mode = if (isInPip) AmbientEffectMode.OFF else ambientMode,
            frame = ambientFrame,
            intensity = effectiveAmbientIntensity,
            spread = ambientSpread,
            modifier = Modifier.fillMaxSize()
        )

        val pad = when {
            isInPip || ambientMode == AmbientEffectMode.OFF || !ambientFloatingFrame -> 0.dp
            ambientMode == AmbientEffectMode.NEON_RIM ||
                ambientMode == AmbientEffectMode.AFTERGLOW_BEAMS ||
                ambientMode == AmbientEffectMode.PHILIPS_360 -> 24.dp
            else -> 16.dp
        }
        val targetAspect = when (aspect) {
            AspectChoice.RATIO_16_9 -> 16f / 9f
            AspectChoice.RATIO_21_9 -> 21f / 9f
            else -> videoAspect
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
            contentAlignment = Alignment.Center
        ) {
            if (!useVlcFallback) {
                AndroidView(
                    factory = { ctx ->
                        AspectRatioFrameLayout(ctx).apply {
                            resizeMode = aspect.mode
                            if (targetAspect > 0f) setAspectRatio(targetAspect)
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                Gravity.CENTER
                            )
                            val sv = SurfaceView(ctx).apply {
                                setZOrderMediaOverlay(false)
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    Gravity.CENTER
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    outlineProvider = object : ViewOutlineProvider() {
                                        override fun getOutline(view: View, outline: Outline) {
                                            val r = (cornerRadiusDp * view.resources.displayMetrics.density).coerceAtLeast(0f)
                                            outline.setRoundRect(0, 0, view.width, view.height, r)
                                        }
                                    }
                                    clipToOutline = cornerRadiusDp > 0f
                                }
                            }
                            addView(sv)
                            surfaceViewRef = sv
                            aspectLayoutRef = this
                            val p = exoRef
                            if (p != null) {
                                p.setVideoSurfaceView(sv)
                                boundSurfacePair = p to sv
                            }
                        }
                    },
                    update = { afl ->
                        afl.resizeMode = aspect.mode
                        if (targetAspect > 0f) afl.setAspectRatio(targetAspect)
                        val sv = afl.getChildAt(0) as? SurfaceView
                        val p = exoRef
                        if (sv != null) {
                            surfaceViewRef = sv
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sv.tag != cornerRadiusDp) {
                                sv.tag = cornerRadiusDp
                                sv.outlineProvider = object : ViewOutlineProvider() {
                                    override fun getOutline(view: View, outline: Outline) {
                                        val r = (cornerRadiusDp * view.resources.displayMetrics.density).coerceAtLeast(0f)
                                        outline.setRoundRect(0, 0, view.width, view.height, r)
                                    }
                                }
                                sv.clipToOutline = cornerRadiusDp > 0f
                                sv.invalidateOutline()
                            }
                            if (p != null && (boundSurfacePair?.first !== p || boundSurfacePair?.second !== sv)) {
                                p.setVideoSurfaceView(sv)
                                boundSurfacePair = p to sv
                            }
                        }
                    },
                    onRelease = { afl ->
                        val sv = afl.getChildAt(0) as? SurfaceView
                        if (sv != null) runCatching { boundSurfacePair?.first?.clearVideoSurfaceView(sv) }
                        if (surfaceViewRef === sv) surfaceViewRef = null
                        boundSurfacePair = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                VlcFallbackViewport(
                    video = video,
                    startPositionMs = resumePositionMs,
                    speed = speed,
                    onReady = { mp -> vlcPlayerRef = mp; isLoading = false; isPlaying = true },
                    onLength = { if (it > 0L) durMs = it },
                    onEnded = { isPlaying = false },
                    onError = { isLoading = false; errorMsg = it }
                )
            }
        }

        // Zero-overhead optical color-grade scrims (keeps SurfaceView on Hardware Composer for 4K!)
        when (colorPreset) {
            VideoColorPreset.NIGHT -> Box(Modifier.fillMaxSize().background(Color(0x3D120A04)))
            VideoColorPreset.CINEMA -> Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        0f to Color(0x0BFFA74D),
                        0.72f to Color.Transparent,
                        1f to Color(0x38000000)
                    )
                )
            )
            VideoColorPreset.VIVID -> Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        0f to Color(0x0CFFFFFF),
                        0.82f to Color.Transparent,
                        1f to Color(0x1C000000)
                    )
                )
            )
            VideoColorPreset.STANDARD -> Unit
        }

        // Touch gestures (disabled inside PiP)
        if (!isInPip) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, speed, durMs) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val isLeft = offset.x < size.width / 2f
                                val side = if (isLeft) -1 else 1
                                val delta = if (isLeft) -10_000L else 10_000L
                                val target = (posMs + delta).coerceIn(0L, durMs)
                                if (!useVlcFallback) exoRef?.seekTo(target) else vlcPlayerRef?.time = target
                                posMs = target
                                doubleTapAccumSec = if (doubleTapSide == side) doubleTapAccumSec + 10 else 10
                                lastDoubleTapSide = side
                                doubleTapSide = side
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onLongPress = {
                                if (isLocked) return@detectTapGestures
                                isBoosting2x = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (!useVlcFallback) exoRef?.setPlaybackSpeed(2.0f)
                                else vlcPlayerRef?.rate = 2.0f
                            },
                            onPress = {
                                try {
                                    awaitRelease()
                                } finally {
                                    if (isBoosting2x) {
                                        isBoosting2x = false
                                        if (!useVlcFallback) exoRef?.setPlaybackSpeed(speed)
                                        else vlcPlayerRef?.rate = speed
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        if (isLocked) return@pointerInput
                        var volAccum = 0f
                        detectVerticalDragGestures(
                            onDragStart = { volAccum = 0f },
                            onVerticalDrag = { change, drag ->
                                change.consume()
                                val delta = -drag / size.height.coerceAtLeast(1)
                                if (change.position.x < size.width / 2f) {
                                    currentBrightness = (currentBrightness + delta * 1.4f).coerceIn(0.05f, 1f)
                                    activity?.window?.let { w ->
                                        val lp = w.attributes
                                        lp.screenBrightness = currentBrightness
                                        w.attributes = lp
                                    }
                                    lastSideGaugeType = "bright"
                                    sideGaugeType = "bright"
                                    sideGaugeFrac = currentBrightness
                                } else {
                                    val maxV = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    volAccum += delta * maxV * 1.25f
                                    if (abs(volAccum) >= 1f) {
                                        val step = volAccum.toInt()
                                        volAccum -= step
                                        val curV = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        val nextV = (curV + step).coerceIn(0, maxV)
                                        audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                        lastSideGaugeType = "vol"
                                        sideGaugeType = "vol"
                                        sideGaugeFrac = nextV.toFloat() / maxV
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, durMs) {
                        if (isLocked) return@pointerInput
                        var startPos = 0L
                        var accum = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { startPos = posMs; accum = 0f; isScrubbing = true },
                            onHorizontalDrag = { c, d ->
                                c.consume()
                                accum += d
                                val shift = ((accum / size.width.coerceAtLeast(1)) * 90_000L).toLong()
                                val target = (startPos + shift).coerceIn(0L, durMs)
                                posMs = target
                                gestureHudText = "${formatTimeMs(target)} / ${formatTimeMs(durMs)}"
                            },
                            onDragCancel = { isScrubbing = false },
                            onDragEnd = {
                                val shift = ((accum / size.width.coerceAtLeast(1)) * 90_000L).toLong()
                                val target = (startPos + shift).coerceIn(0L, durMs)
                                if (!useVlcFallback) exoRef?.seekTo(target) else vlcPlayerRef?.time = target
                                posMs = target
                                isScrubbing = false
                            }
                        )
                    }
            )
        }

        // Subtitles overlay (hidden inside tiny PiP window)
        if (!activeSubText.isNullOrBlank() && !isInPip) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (controlsVisible) 132.dp else 36.dp, start = 28.dp, end = 28.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (subtitleBoxed) Color.Black.copy(alpha = 0.72f) else Color.Transparent
                ) {
                    Text(
                        activeSubText.orEmpty(),
                        style = TextStyle(
                            fontSize = subtitleSizeSp.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            shadow = Shadow(Color.Black, blurRadius = 12f)
                        ),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (isLoading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

        errorMsg?.let { msg ->
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xEE10131C),
                border = BorderStroke(0.9.dp, Color.White.copy(0.2f)),
                modifier = Modifier.align(Alignment.Center).padding(28.dp)
            ) {
                Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(msg, color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!video.isOnline) {
                            OutlinedButton(onClick = {
                                errorMsg = null
                                resumePositionMs = posMs
                                useVlcFallback = !useVlcFallback
                            }) {
                                Text(if (useVlcFallback) "Try ExoPlayer" else "Try VLC Engine")
                            }
                        }
                        Button(onClick = onClose) { Text("Back") }
                    }
                }
            }
        }

        // 2× Boost Pill
        AnimatedVisibility(
            visible = isBoosting2x && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 66.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(0.72f),
                border = BorderStroke(0.8.dp, Color.White.copy(0.24f))
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("2× Speed", style = MonoNumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Double-tap ±10s indicator (anchored via lastDoubleTapSide — zero exit teleport!)
        AnimatedVisibility(
            visible = doubleTapSide != 0 && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (lastDoubleTapSide < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 42.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(0.55f),
                border = BorderStroke(0.8.dp, Color.White.copy(0.22f)),
                modifier = Modifier.size(74.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(if (lastDoubleTapSide < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    val secs = if (doubleTapAccumSec > 0) doubleTapAccumSec else 10
                    Text(if (lastDoubleTapSide < 0) "−${secs}s" else "+${secs}s", style = MonoNumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = Color.White)
                }
            }
        }

        // Side gauge (anchored via lastSideGaugeType — zero exit teleport!)
        AnimatedVisibility(
            visible = sideGaugeType != null && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (lastSideGaugeType == "bright") Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 28.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(0.62f),
                border = BorderStroke(0.8.dp, Color.White.copy(0.22f))
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (lastSideGaugeType == "bright") Icons.Rounded.BrightnessHigh else Icons.AutoMirrored.Rounded.VolumeUp,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(
                        Modifier
                            .width(5.dp)
                            .height(104.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(0.22f)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((104f * sideGaugeFrac.coerceIn(0f, 1f)).dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                    Text("${(sideGaugeFrac * 100).toInt()}%", style = MonoNumericStyle.copy(fontSize = 10.sp), color = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = gestureHudText != null && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(0.75f),
                border = BorderStroke(0.8.dp, Color.White.copy(0.2f))
            ) {
                Text(
                    gestureHudText.orEmpty(),
                    style = MonoNumericStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Floating Cinema Glass Controls
        AnimatedVisibility(controlsVisible && !isInPip, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(0.68f), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoGlassCircle(contentDescription = "Back", onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(video.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val resPart = videoResBadge?.let { " · $it" }.orEmpty()
                        Text("${ambientMode.label} · ${if (useVlcFallback) "VLC" else "ExoPlayer"}$resPart", style = MonoNumericStyle.copy(fontSize = 10.sp), color = Color.White.copy(0.72f))
                    }
                    VideoGlassCircle(contentDescription = if (isLocked) "Unlock controls" else "Lock controls", onClick = { isLocked = !isLocked }) {
                        Icon(if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    if (!isLocked) {
                        VideoGlassCircle(contentDescription = "Rotate screen", onClick = {
                            activity?.let { act ->
                                act.requestedOrientation = if (act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            }
                        }) {
                            Icon(Icons.Rounded.ScreenRotation, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        VideoGlassCircle(contentDescription = "Ambient Effects", onClick = { showAmbientSheet = true }) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = if (ambientMode != AmbientEffectMode.OFF) tokens.accent else Color.White, modifier = Modifier.size(18.dp))
                        }
                        VideoGlassCircle(contentDescription = "Subtitles", onClick = { showSubSheet = true }) {
                            Icon(Icons.Rounded.Subtitles, null, tint = if (!activeSubText.isNullOrBlank()) tokens.accent else Color.White, modifier = Modifier.size(18.dp))
                        }
                        VideoGlassCircle(contentDescription = "Picture in picture", onClick = onEnterPip) {
                            Icon(Icons.Rounded.PictureInPictureAlt, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (!isLocked) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = Color.Black.copy(0.58f),
                        border = BorderStroke(
                            0.8.dp,
                            Brush.verticalGradient(listOf(Color.White.copy(0.24f), Color.White.copy(0.06f)))
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(formatTimeMs(posMs), style = MonoNumericStyle, color = Color.White)
                                Slider(
                                    value = posMs.toFloat().coerceIn(0f, durMs.toFloat()),
                                    onValueChange = {
                                        isScrubbing = true
                                        posMs = it.toLong()
                                    },
                                    onValueChangeFinished = {
                                        if (!useVlcFallback) exoRef?.seekTo(posMs) else vlcPlayerRef?.time = posMs
                                        isScrubbing = false
                                    },
                                    valueRange = 0f..durMs.toFloat(),
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                )
                                val endLabel = if (showRemainingTime) {
                                    "-${formatTimeMs((durMs - posMs).coerceAtLeast(0L))}"
                                } else {
                                    formatTimeMs(durMs)
                                }
                                Surface(
                                    onClick = { showRemainingTime = !showRemainingTime },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.Transparent
                                ) {
                                    Text(
                                        endLabel,
                                        style = MonoNumericStyle,
                                        color = Color.White.copy(0.80f),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                            ) {
                                val abLabel = when {
                                    loopAMs < 0L -> "A–B Loop"
                                    loopBMs < 0L -> "A: ${formatTimeMs(loopAMs)} → Set B"
                                    else -> "Loop ${formatTimeMs(loopAMs)}–${formatTimeMs(loopBMs)}"
                                }
                                val abActive = loopAMs >= 0L
                                Surface(
                                    onClick = {
                                        when {
                                            loopAMs < 0L -> {
                                                loopAMs = posMs
                                                gestureHudText = "Loop A set · ${formatTimeMs(posMs)}"
                                            }
                                            loopBMs < 0L && posMs > loopAMs + 500L -> {
                                                loopBMs = posMs
                                                gestureHudText = "Looping ${formatTimeMs(loopAMs)}–${formatTimeMs(posMs)}"
                                            }
                                            else -> {
                                                loopAMs = -1L
                                                loopBMs = -1L
                                                gestureHudText = "A–B Loop cleared"
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (abActive) tokens.accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                                    border = BorderStroke(0.6.dp, if (abActive) tokens.accent else Color.White.copy(0.16f))
                                ) {
                                    Text(
                                        abLabel,
                                        style = MonoNumericStyle.copy(fontSize = 10.sp),
                                        color = if (abActive) tokens.accent else Color.White.copy(0.85f),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Surface(
                                    onClick = {
                                        val n = (posMs + 85_000L).coerceAtMost(durMs)
                                        if (!useVlcFallback) exoRef?.seekTo(n) else vlcPlayerRef?.time = n
                                        posMs = n
                                        gestureHudText = "Skipped intro (+85s)"
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White.copy(alpha = 0.10f),
                                    border = BorderStroke(0.6.dp, Color.White.copy(0.16f))
                                ) {
                                    Text(
                                        "Skip +85s",
                                        style = MonoNumericStyle.copy(fontSize = 10.sp),
                                        color = Color.White.copy(0.85f),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { showAudioSpeedSheet = true }, modifier = Modifier.size(44.dp)) {
                                        Icon(Icons.Rounded.Audiotrack, "Audio & speed", tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                    TextButton(onClick = {
                                        val all = AspectChoice.entries
                                        aspect = all[(all.indexOf(aspect) + 1) % all.size]
                                        gestureHudText = "Aspect · ${aspect.label}"
                                    }) {
                                        Icon(Icons.Rounded.AspectRatio, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(aspect.label, style = MonoNumericStyle, color = Color.White)
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val n = (posMs - 10_000L).coerceAtLeast(0L)
                                            if (!useVlcFallback) exoRef?.seekTo(n) else vlcPlayerRef?.time = n
                                            posMs = n
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White)
                                    }
                                    Surface(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (!useVlcFallback) exoRef?.let { if (it.isPlaying) it.pause() else it.play() }
                                            else vlcPlayerRef?.let { if (it.isPlaying) it.pause() else it.play() }
                                        },
                                        shape = CircleShape,
                                        color = Color.White,
                                        modifier = Modifier.size(50.dp).semantics {
                                            contentDescription = if (isPlaying) "Pause" else "Play"
                                        }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(28.dp))
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            val n = (posMs + 10_000L).coerceAtMost(durMs)
                                            if (!useVlcFallback) exoRef?.seekTo(n) else vlcPlayerRef?.time = n
                                            posMs = n
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White)
                                    }
                                }

                                TextButton(onClick = { showAudioSpeedSheet = true }) {
                                    Icon(Icons.Rounded.Speed, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("${speed}x", style = MonoNumericStyle, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Ambilight Studio Sheet with live visual preview swatches!
    if (showAmbientSheet && !isInPip) {
        ModalBottomSheet(
            onDismissRequest = { showAmbientSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF10131C)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Ambilight Studio", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text(ambientMode.subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(0.72f))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(AmbientEffectMode.entries, key = { it.name }) { m ->
                        val selected = ambientMode == m
                        val previewColors = when (m) {
                            AmbientEffectMode.NEON_RIM -> listOf(Color(0xFFFF1E56), Color(0xFF1E1E2E), Color(0xFF00D2FF))
                            AmbientEffectMode.AFTERGLOW_BEAMS -> listOf(Color(0xFFFF5500), Color(0xFF030408), Color(0xFF00C6FF))
                            AmbientEffectMode.PHILIPS_360 -> listOf(Color(0xFF00E5FF), Color(0xFFA855F7), Color(0xFFFF9100))
                            AmbientEffectMode.YOUTUBE_SOFT -> listOf(Color(0xFF4F5D75), Color(0xFF2D3142), Color(0xFFE0A458))
                            AmbientEffectMode.MIRROR_GLASS -> listOf(Color(0xFF262A34), Color(0xFF101218), Color(0xFF3A3548))
                            AmbientEffectMode.OFF -> listOf(Color.Black, Color.Black, Color(0xFF161616))
                        }
                        Surface(
                            onClick = { onSaveAmbient(m, ambientIntensity, ambientSpread, ambientSmoothing) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) Color.White.copy(0.14f) else Color(0xFF181C28),
                            border = BorderStroke(if (selected) 1.5.dp else 0.7.dp, if (selected) tokens.accent else Color.White.copy(0.16f)),
                            modifier = Modifier.width(126.dp)
                        ) {
                            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brush.horizontalGradient(previewColors)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .width(66.dp)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color(0xCC07090F))
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    m.label,
                                    style = MonoNumericStyle.copy(fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                                    color = if (selected) tokens.accent else Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Text("Intensity ${(ambientIntensity * 100).toInt()}%", style = MonoNumericStyle, color = Color.White.copy(0.8f))
                Slider(ambientIntensity, { onSaveAmbient(ambientMode, it, ambientSpread, ambientSmoothing) }, valueRange = 0.1f..1f)
                Text("Glow Spread ${(ambientSpread * 100).toInt()}%", style = MonoNumericStyle, color = Color.White.copy(0.8f))
                Slider(ambientSpread, { onSaveAmbient(ambientMode, ambientIntensity, it, ambientSmoothing) }, valueRange = 0.25f..1f)
                Text("Color Tracking Speed", style = MonoNumericStyle, color = Color.White.copy(0.8f))
                Slider(ambientSmoothing, { onSaveAmbient(ambientMode, ambientIntensity, ambientSpread, it) }, valueRange = 0.08f..0.55f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Floating TV Wall Frame", color = Color.White)
                        Text("On = visible wall glow around rounded frame (recommended)", fontSize = 11.sp, color = Color.White.copy(0.6f))
                    }
                    Switch(ambientFloatingFrame, { onSaveAmbientOptions(it, ambientPerfProfile, ambientAutoDimBattery) })
                }
                Text("Battery & Smoothness", style = MaterialTheme.typography.titleMedium, color = Color.White)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AmbientPerfProfile.entries, key = { it.name }) { perf ->
                        FilterChip(selected = ambientPerfProfile == perf, onClick = { onSaveAmbientOptions(ambientFloatingFrame, perf, ambientAutoDimBattery) }, label = { Text(perf.label) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-Dim Glow Below 20% Battery", color = Color.White)
                    Switch(ambientAutoDimBattery, { onSaveAmbientOptions(ambientFloatingFrame, ambientPerfProfile, it) })
                }
                Text("Picture Grade", style = MaterialTheme.typography.titleMedium, color = Color.White)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoColorPreset.entries, key = { it.name }) { p ->
                        FilterChip(selected = colorPreset == p, onClick = { onSaveColorPreset(p) }, label = { Text(p.label) })
                    }
                }
            }
        }
    }

    // Subtitles Sheet (scrollable!)
    if (showSubSheet && !isInPip) {
        ModalBottomSheet(
            onDismissRequest = { showSubSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF10131C)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Subtitles", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { pickSubtitleLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Load .SRT/.VTT")
                    }
                    OutlinedButton(onClick = {
                        if (subdlApiKey.isNotBlank()) {
                            scope.launch {
                                val found = SubtitleEngine.searchSubdl(video.title, subdlApiKey)
                                if (found.isNotEmpty()) onlineCaptions = (found + onlineCaptions).distinctBy { it.url }
                            }
                        } else {
                            val q = URLEncoder.encode(video.title, "UTF-8")
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://subdl.com/search?query=$q"))) }
                        }
                    }, modifier = Modifier.weight(1f)) {
                        Text(if (subdlApiKey.isNotBlank()) "Search SubDL" else "Find Online")
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "sub_off") {
                        FilterChip(
                            selected = !useExternalSub && selectedTextIdx == -1,
                            onClick = {
                                useExternalSub = false
                                selectedTextIdx = -1
                                activeSubText = null
                                nativeCueText = null
                                exoRef?.let { p ->
                                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                        .build()
                                }
                            },
                            label = { Text("Off") }
                        )
                    }
                    itemsIndexed(exoTextGroups, key = { idx, pair -> "sub_${idx}_${pair.second}" }) { idx, (group, label) ->
                        FilterChip(
                            selected = !useExternalSub && selectedTextIdx == idx,
                            onClick = {
                                useExternalSub = false
                                selectedTextIdx = idx
                                exoRef?.let { p ->
                                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                        .build()
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                    if (externalCues.isNotEmpty()) {
                        item(key = "sub_ext") {
                            FilterChip(selected = useExternalSub, onClick = { useExternalSub = true }, label = { Text("Loaded File") })
                        }
                    }
                }
                if (onlineCaptions.isNotEmpty()) {
                    Text("Online Video Captions (CC)", style = MaterialTheme.typography.titleMedium, color = tokens.accent)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(onlineCaptions.take(10), key = { idx, cap -> "cap_${idx}_${cap.url}" }) { _, cap ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        val file = SubtitleEngine.downloadCaption(context, cap) ?: return@launch
                                        val cues = withContext(Dispatchers.IO) {
                                            SubtitleEngine.parseText(runCatching { file.readText() }.getOrDefault(""))
                                        }
                                        externalCues = cues
                                        useExternalSub = cues.isNotEmpty()
                                        showSubSheet = false
                                    }
                                },
                                label = { Text(cap.label) }
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Timing Offset", color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { subDelayMs -= 500L }) { Text("-0.5s") }
                        Text("${subDelayMs}ms", style = MonoNumericStyle, color = tokens.accent)
                        TextButton(onClick = { subDelayMs += 500L }) { Text("+0.5s") }
                    }
                }
                Text("Font Size ${subtitleSizeSp.toInt()}sp", style = MonoNumericStyle, color = Color.White.copy(0.8f))
                Slider(subtitleSizeSp, { onSaveSubtitleStyle(it, subtitleBoxed) }, valueRange = 14f..32f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Dark Subtitle Box", color = Color.White)
                    Switch(subtitleBoxed, { onSaveSubtitleStyle(subtitleSizeSp, it) })
                }
            }
        }
    }

    // Audio, Speed & Decoder Sheet (scrollable!)
    if (showAudioSpeedSheet && !isInPip) {
        ModalBottomSheet(
            onDismissRequest = { showAudioSpeedSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF10131C)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Playback & Audio", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text("Speed", style = MaterialTheme.typography.titleMedium, color = Color.White)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f), key = { it }) { r ->
                        FilterChip(
                            selected = speed == r,
                            onClick = {
                                speed = r
                                exoRef?.setPlaybackSpeed(r)
                                vlcPlayerRef?.rate = r
                            },
                            label = { Text("${r}x") }
                        )
                    }
                }
                if (exoAudioGroups.isNotEmpty()) {
                    Text("Audio Tracks", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(exoAudioGroups, key = { idx, pair -> "aud_${idx}_${pair.second}" }) { idx, (group, label) ->
                            FilterChip(
                                selected = selectedAudioIdx == idx,
                                onClick = {
                                    selectedAudioIdx = idx
                                    exoRef?.let { p ->
                                        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                            .build()
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
                if (!video.isOnline) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Use VLC Backup Engine", style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text("For exotic AVI/DTS/AC3/10-bit files", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(0.65f))
                        }
                        Switch(useVlcFallback, {
                            resumePositionMs = posMs
                            useVlcFallback = it
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun VlcFallbackViewport(
    video: VideoItem,
    startPositionMs: Long,
    speed: Float,
    onReady: (VlcMediaPlayer) -> Unit,
    onLength: (Long) -> Unit,
    onEnded: () -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var vlcLayout by remember(video.id) { mutableStateOf<VLCVideoLayout?>(null) }
    var playerRef by remember(video.id) { mutableStateOf<VlcMediaPlayer?>(null) }

    DisposableEffect(lifecycleOwner, playerRef) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> runCatching { playerRef?.pause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    DisposableEffect(video.id) {
        val vlc = LibVLC(context, arrayListOf("--drop-late-frames", "--skip-frames"))
        val mp = VlcMediaPlayer(vlc)
        var seekedOnce = false
        val pfd = if (video.contentUri.startsWith("content://")) {
            runCatching { context.contentResolver.openFileDescriptor(Uri.parse(video.contentUri), "r") }.getOrNull()
        } else null

        mp.setEventListener { ev ->
            when (ev.type) {
                VlcMediaPlayer.Event.Playing -> {
                    if (!seekedOnce && startPositionMs > 2000L) {
                        seekedOnce = true
                        runCatching { mp.time = startPositionMs }
                    }
                    runCatching { mp.rate = speed }
                    onReady(mp)
                }
                VlcMediaPlayer.Event.LengthChanged -> onLength(mp.length)
                VlcMediaPlayer.Event.EndReached -> onEnded()
                VlcMediaPlayer.Event.EncounteredError -> onError("VLC could not play this file.")
            }
        }

        val media = if (pfd != null) Media(vlc, pfd.fileDescriptor) else Media(vlc, Uri.parse(video.contentUri))
        mp.media = media
        media.release()
        playerRef = mp

        onDispose {
            mp.setEventListener(null)
            playerRef = null
            runCatching { mp.stop() }
            runCatching { if (mp.vlcVout.areViewsAttached()) mp.detachViews() }
            runCatching { mp.release() }
            runCatching { vlc.release() }
            runCatching { pfd?.close() }
        }
    }

    LaunchedEffect(speed, playerRef) {
        runCatching { playerRef?.rate = speed }
    }

    LaunchedEffect(vlcLayout, playerRef) {
        val layout = vlcLayout ?: return@LaunchedEffect
        val mp = playerRef ?: return@LaunchedEffect
        if (!mp.vlcVout.areViewsAttached()) {
            runCatching { mp.attachViews(layout, null, false, false) }
        }
        if (!mp.isPlaying) {
            runCatching { mp.play() }
        }
    }

    AndroidView(
        factory = { ctx -> VLCVideoLayout(ctx).also { vlcLayout = it } },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun VideoGlassCircle(
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(0.45f),
        border = BorderStroke(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(0.24f), Color.White.copy(0.06f)))),
        modifier = Modifier.size(44.dp).semantics { this.contentDescription = contentDescription }
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
