package com.auralis.player.service

import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.room.withTransaction
import com.auralis.player.audio.AuralisAudioEngine
import com.auralis.player.audio.AudioTelemetryBus
import com.auralis.player.audio.BuiltInAudioSource
import com.auralis.player.audio.EqPresets
import com.auralis.player.data.backup.BackupManager
import com.auralis.player.data.db.AuralisDatabase
import com.auralis.player.data.db.BluetoothSyncProfileEntity
import com.auralis.player.data.db.ListeningEventEntity
import com.auralis.player.data.db.PlaylistEntity
import com.auralis.player.data.db.PlaylistTrackCrossRef
import com.auralis.player.data.db.TrackEntity
import com.auralis.player.data.db.VideoProgressEntity
import com.auralis.player.data.library.LocalMediaRepository
import com.auralis.player.data.model.AudioDiagnostics
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.DownloadState
import com.auralis.player.data.model.DuplicateGroup
import com.auralis.player.data.model.HomeShelf
import com.auralis.player.data.model.ListeningStats
import com.auralis.player.data.model.LyricsCandidate
import com.auralis.player.data.model.LyricsData
import com.auralis.player.data.model.PlaylistSummary
import com.auralis.player.data.model.RepeatMode
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.VideoItem
import com.auralis.player.data.model.YtMoodChip
import com.auralis.player.data.model.YtPlaylistItem
import com.auralis.player.data.online.LyricsEngine
import com.auralis.player.data.online.NewPipeBootstrap
import com.auralis.player.data.online.OnlineMusicRepository
import com.auralis.player.data.online.RecommendationEngine
import com.auralis.player.data.online.YtMusicAuthEngine
import com.auralis.player.data.prefs.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ln

data class PlaybackUiState(
    val currentTrack: TrackItem? = null,
    val queue: List<TrackItem> = emptyList(),
    val queueEntryIds: List<Long> = emptyList(),
    val queueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoadingStream: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.ALL,
    val sleepTimerRemainingMin: Int? = null,
    val showHiddenFolders: Boolean = false,
    val statusMessage: String? = null
)

/**
 * Auralis v6.0 Hybrid Playback Controller:
 * - Default Single-Output Mode: Media3 ExoPlayer + per-stream headers (VisionOS UA safe!)
 * - Dual-Output Sync Mode: 32-bit float PCM Dual-Output engine with sample-accurate sync
 * - Deterministic shuffle order, safe stream-expiry recovery, zero nested Flow deadlocks
 */
class AuralisPlaybackController(
    private val context: Context,
    private val db: AuralisDatabase,
    private val prefsRepo: PreferencesRepository,
    val localRepo: LocalMediaRepository,
    val onlineRepo: OnlineMusicRepository,
    val lyricsEngine: LyricsEngine,
    val audioEngine: AuralisAudioEngine
) {
    companion object {
        private const val TAG = "AuralisController"
        private const val MAX_CONSECUTIVE_ERRORS = 3
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueIdSeq = AtomicLong(1L)

    val telemetry: AudioTelemetryBus get() = audioEngine.telemetry
    private val _richDiagnostics = MutableStateFlow(AudioDiagnostics())
    val audioDiagnostics: StateFlow<AudioDiagnostics> = _richDiagnostics.asStateFlow()
    val clickTestActive: StateFlow<Boolean> get() = audioEngine.clickTestActive
    val autoSyncStatus: StateFlow<String> get() = audioEngine.autoSyncStatus

    private val _isAutoSyncing = MutableStateFlow(false)
    val isAutoSyncing: StateFlow<Boolean> = _isAutoSyncing.asStateFlow()

    private val _seekEvents = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    val seekEvents: SharedFlow<Long> = _seekEvents.asSharedFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var hardwareEq: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var lastAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var currentSourceLabel: String = "Local"
    private var crossfadeTriggeredForId: String? = null
    private var fadeInNextTrack = false
    private var retriedTrackId: String? = null
    private var consecutiveErrors = 0
    private var lastErrorSkipSuppressed = false
    private var lastExternalProfileKey: String? = null

    private var shuffleOrder: List<Int> = emptyList()
    private val shuffleHistory = ArrayDeque<Int>()
    private var preloadedNextIdx: Int = -1

    private val _playback = MutableStateFlow(PlaybackUiState())
    val playback: StateFlow<PlaybackUiState> = _playback.asStateFlow()

    private val _audioConfig = MutableStateFlow(AudioEngineConfig())
    val audioConfig: StateFlow<AudioEngineConfig> = _audioConfig.asStateFlow()

    private val _libraryTracks = MutableStateFlow<List<TrackItem>>(emptyList())
    val libraryTracks: StateFlow<List<TrackItem>> = _libraryTracks.asStateFlow()

    private val _rawVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos.asStateFlow()

    private val _discoverShelves = MutableStateFlow<List<HomeShelf>>(emptyList())
    val discoverShelves: StateFlow<List<HomeShelf>> = _discoverShelves.asStateFlow()

    private val _homeChips = MutableStateFlow<List<YtMoodChip>>(emptyList())
    val homeChips: StateFlow<List<YtMoodChip>> = _homeChips.asStateFlow()

    private val _ytPlaylists = MutableStateFlow<List<YtPlaylistItem>>(emptyList())
    val ytPlaylists: StateFlow<List<YtPlaylistItem>> = _ytPlaylists.asStateFlow()

    private val _isRefreshingDiscover = MutableStateFlow(false)
    val isRefreshingDiscover: StateFlow<Boolean> = _isRefreshingDiscover.asStateFlow()

    private val _isScanningLibrary = MutableStateFlow(false)
    val isScanningLibrary: StateFlow<Boolean> = _isScanningLibrary.asStateFlow()

    private val _duplicateCount = MutableStateFlow(0)
    val duplicateCount: StateFlow<Int> = _duplicateCount.asStateFlow()

    private val _currentLyrics = MutableStateFlow<LyricsData?>(null)
    val currentLyrics: StateFlow<LyricsData?> = _currentLyrics.asStateFlow()

    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    private val _playlists = MutableStateFlow<List<PlaylistSummary>>(emptyList())
    val playlists: StateFlow<List<PlaylistSummary>> = _playlists.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    private val _stats = MutableStateFlow(ListeningStats())
    val stats: StateFlow<ListeningStats> = _stats.asStateFlow()

    private val _videoProgressMap = MutableStateFlow<Map<String, VideoProgressEntity>>(emptyMap())
    val videoProgressMap: StateFlow<Map<String, VideoProgressEntity>> = _videoProgressMap.asStateFlow()

    private val _activeMoodChip = MutableStateFlow(YtMoodChip("All"))
    val activeMoodChip: StateFlow<YtMoodChip> = _activeMoodChip.asStateFlow()

    private var usingExo = true
    private var exoInitialized = false
    private val exoOkHttpFactory: OkHttpDataSource.Factory by lazy {
        OkHttpDataSource.Factory(NewPipeBootstrap.sharedHttpClient)
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
    }
    private val exoPlayer: ExoPlayer by lazy {
        exoInitialized = true
        val dataSourceFactory = DefaultDataSource.Factory(context, exoOkHttpFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            // Single owner for noisy unplug handling lives in AuralisPlaybackService (plus Exo fallback when service stopped)
            .setHandleAudioBecomingNoisy(true)
            .build().also { p ->
                p.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!usingExo) return
                        _playback.update { it.copy(isPlaying = isPlaying) }
                        if (isPlaying) {
                            consecutiveErrors = 0
                            if (playStartMs <= 0L) playStartMs = System.currentTimeMillis()
                            attachHardwareFxIfNeeded(p.audioSessionId)
                            refreshRichDiagnostics()
                            ensureMediaServiceStarted()
                        } else {
                            recordListeningSlice()
                        }
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (!usingExo) return
                        when (state) {
                            Player.STATE_READY -> {
                                attachHardwareFxIfNeeded(p.audioSessionId)
                                val d = p.duration.coerceAtLeast(0L)
                                if (d > 0L) {
                                    telemetry.durationMs.set(d)
                                    _playback.update { st ->
                                        val curId = st.currentTrack?.id
                                        st.copy(
                                            isLoadingStream = false,
                                            currentTrack = st.currentTrack?.let { tr ->
                                                if (tr.durationMs <= 0L) tr.copy(durationMs = d) else tr
                                            },
                                            queue = if (curId != null) {
                                                st.queue.map { if (it.id == curId && it.durationMs <= 0L) it.copy(durationMs = d) else it }
                                            } else st.queue
                                        )
                                    }
                                } else {
                                    _playback.update { it.copy(isLoadingStream = false) }
                                }
                                refreshRichDiagnostics()
                            }
                            Player.STATE_BUFFERING -> _playback.update { it.copy(isLoadingStream = true) }
                            Player.STATE_IDLE -> _playback.update { it.copy(isLoadingStream = false) }
                            Player.STATE_ENDED -> {
                                val st = _playback.value
                                if (st.repeatMode == RepeatMode.ONE) {
                                    p.seekTo(0L)
                                    p.play()
                                } else {
                                    launchAdvance(auto = true)
                                }
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (!usingExo) return
                        Log.e(TAG, "ExoPlayer error: ${error.errorCodeName}", error)
                        recordListeningSlice()
                        val cur = _playback.value.currentTrack
                        if (cur != null && cur.source == TrackSource.ONLINE && retriedTrackId != cur.id) {
                            retriedTrackId = cur.id
                            onlineRepo.invalidateStreamCache(cur.id)
                            showMessage("Refreshing stream for \"${cur.title}\"…")
                            playTrackInternal(cur, autoPlay = true, incrementPlayCount = false)
                            return
                        }
                        consecutiveErrors++
                        _playback.update { it.copy(isLoadingStream = false, isPlaying = false) }
                        if (cur != null && consecutiveErrors < MAX_CONSECUTIVE_ERRORS && _playback.value.queue.size > 1) {
                            showMessage("Stream unavailable — skipping to next track")
                            launchAdvance(auto = true)
                        } else {
                            showMessage("Playback error — tap another track to play")
                        }
                    }
                })
            }
    }

    private var sleepJob: Job? = null
    private var playStartMs: Long = 0L
    private var loadJob: Job? = null
    private var lyricsJob: Job? = null
    private var advanceJob: Job? = null
    private var preloadJob: Job? = null
    private var scanJob: Job? = null
    private var saveConfigJob: Job? = null
    private var videoLookupJob: Job? = null
    private var metadataOverridesCache: Map<String, Triple<String, String, String>> = emptyMap()

    init {
        audioEngine.onTrackEnded = {
            if (!usingExo) {
                if (lastErrorSkipSuppressed) {
                    lastErrorSkipSuppressed = false
                } else {
                    launchAdvance(auto = true)
                }
            }
        }
        audioEngine.onTrackTransitionedToNext = {
            if (!usingExo) scope.launch { onGaplessPromoted() }
        }
        audioEngine.onPlaybackError = { msg ->
            if (!usingExo) {
                recordListeningSlice()
                lastErrorSkipSuppressed = true
                _playback.update { it.copy(isPlaying = false, isLoadingStream = false) }
                showMessage(msg)
            }
        }

        scope.launch {
            audioEngine.diagnostics.collect { base ->
                refreshRichDiagnostics(base)
                // Restore saved per-device Bluetooth sync profile when reconnecting
                val key = base.externalRoutedName.takeIf { it.isNotBlank() && it != "None" }
                if (base.externalConnected && key != null && key != lastExternalProfileKey) {
                    lastExternalProfileKey = key
                    val profile = withContext(Dispatchers.IO) { db.bluetoothProfileDao().get(key) }
                    if (profile != null) {
                        val cur = _audioConfig.value
                        if (cur.delayMs != profile.delayMs) {
                            val updated = cur.copy(
                                delayMs = profile.delayMs.coerceIn(0, 500),
                                externalVolume = profile.externalVolume.coerceIn(0f, 1.5f)
                            )
                            _audioConfig.value = updated
                            audioEngine.updateConfig(updated)
                            showMessage("Restored ${profile.delayMs} ms sync for $key")
                        }
                    }
                } else if (!base.externalConnected) {
                    lastExternalProfileKey = null
                }
            }
        }

        scope.launch {
            val saved = prefsRepo.prefs.first()
            val eqList = saved.eqBandsCsv.split(",")
                .mapNotNull { it.trim().toFloatOrNull()?.takeIf { f -> f.isFinite() } }
                .let { if (it.size == 10) it.map { v -> v.coerceIn(-12f, 12f) } else List(10) { 0f } }
            val initialCfg = AudioEngineConfig(
                dualOutputEnabled = saved.dualOutputEnabled,
                selectedExternalDeviceId = saved.selectedExternalDeviceId,
                speakerVolume = saved.speakerVolume,
                externalVolume = saved.externalVolume,
                volumesLinked = saved.volumesLinked,
                gaplessEnabled = saved.gaplessEnabled,
                crossfadeSeconds = saved.crossfadeSeconds,
                replayGainEnabled = saved.replayGainEnabled,
                delayMs = saved.btDelayMs,
                eqEnabled = saved.eqEnabled,
                eqPresetName = saved.eqPresetName,
                eqBandsDb = eqList,
                roomSurroundMode = saved.roomSurroundMode,
                bassBoost = saved.bassBoost,
                stereoWidth = saved.stereoWidth,
                headphoneCrossfeed = saved.crossfeed,
                reverbAmount = saved.reverbAmount,
                orbit8dEnabled = saved.orbit8dEnabled
            )
            _audioConfig.value = initialCfg
            audioEngine.updateConfig(initialCfg)
            refreshRichDiagnostics()
        }

        // Only poll ExoPlayer clock while actively playing (keeps exoPlayer truly lazy & saves battery!)
        scope.launch {
            _playback.map { it.isPlaying }.distinctUntilChanged().collectLatest { playing ->
                if (!playing) return@collectLatest
                while (currentCoroutineContext().isActive && usingExo && exoInitialized) {
                    if (exoPlayer.isPlaying) {
                        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        telemetry.positionMs.set(pos)
                        val dur = exoPlayer.duration
                        if (dur > 0L) {
                            telemetry.durationMs.set(dur)
                            val xfMs = _audioConfig.value.crossfadeSeconds * 1000L
                            val st = _playback.value
                            val curId = st.currentTrack?.id
                            val hasNext = computeNextIndex(st, auto = true) in st.queue.indices
                            if (xfMs >= 1000L && dur > xfMs + 3000L) {
                                val remain = dur - pos
                                if (remain in 1L..xfMs && hasNext) {
                                    exoPlayer.volume = (remain.toFloat() / xfMs.toFloat()).coerceIn(0.05f, 1f)
                                    if (remain < 450L && crossfadeTriggeredForId != curId) {
                                        crossfadeTriggeredForId = curId
                                        fadeInNextTrack = true
                                        launchAdvance(auto = true)
                                    }
                                } else if (pos < xfMs && fadeInNextTrack) {
                                    exoPlayer.volume = (pos.toFloat() / xfMs.toFloat()).coerceIn(0.15f, 1f)
                                } else if (exoPlayer.volume < 0.99f) {
                                    fadeInNextTrack = false
                                    exoPlayer.volume = 1f
                                }
                            } else if (exoPlayer.volume < 0.99f) {
                                fadeInNextTrack = false
                                exoPlayer.volume = 1f
                            }
                        }
                    }
                    delay(60L)
                }
            }
        }

        scope.launch {
            audioEngine.isPlaying.collect { playing ->
                if (!usingExo) {
                    _playback.update { it.copy(isPlaying = playing) }
                    if (playing) {
                        consecutiveErrors = 0
                        if (playStartMs <= 0L) playStartMs = System.currentTimeMillis()
                        ensureMediaServiceStarted()
                    } else {
                        recordListeningSlice()
                    }
                }
            }
        }

        // Load metadata overrides on IO once and observe tracks cleanly off Main thread
        scope.launch {
            metadataOverridesCache = withContext(Dispatchers.IO) {
                BackupManager.loadMetadataOverrides(context)
            }
            db.trackDao().observeAll()
                .map { entities ->
                    val overrides = metadataOverridesCache
                    val mapped = entities.map { e ->
                        val ov = overrides[e.id]
                        val m = e.toModel()
                        if (ov != null) m.copy(
                            title = ov.first.ifBlank { m.title },
                            artist = ov.second.ifBlank { m.artist },
                            album = ov.third.ifBlank { m.album }
                        ) else m
                    }
                    val includeHidden = _playback.value.showHiddenFolders
                    val filtered = if (includeHidden) mapped else mapped.filter { it.source != TrackSource.BUILT_IN }
                    val sorted = filtered.sortedWith(
                        compareByDescending<TrackItem> { it.source == TrackSource.LOCAL && it.artist != "Unknown Artist" }
                            .thenByDescending { it.dateAddedSec }
                    )
                    val finalTracks = sorted.ifEmpty { BuiltInAudioSource.REFERENCE_TRACKS }
                    val dupCount = finalTracks
                        .filter { it.source == TrackSource.LOCAL }
                        .groupBy { "${LocalMediaRepository.cleanTitle(it.title).lowercase(Locale.ROOT)}|${it.durationMs / 3000L}" }
                        .count { it.value.size > 1 }
                    finalTracks to dupCount
                }
                .flowOn(Dispatchers.Default)
                .collect { (tracks, dups) ->
                    _libraryTracks.value = tracks
                    _duplicateCount.value = dups
                }
        }

        // FIXED: combine() instead of nested infinite Room Flow collect!
        scope.launch {
            combine(
                db.playlistDao().observePlaylists(),
                db.playlistDao().observeAllCrossRefs(),
                _libraryTracks
            ) { lists, refs, tracks ->
                val grouped = refs.groupBy { it.playlistId }
                val trackById = tracks.associateBy { it.id }
                lists.map { p ->
                    val ids = grouped[p.id]?.sortedBy { it.position }?.map { it.trackId }.orEmpty()
                    PlaylistSummary(p.id, p.name, ids, ids.firstOrNull()?.let { trackById[it]?.artworkUri }, p.createdAtMs)
                }
            }.flowOn(Dispatchers.Default)
                .collect { _playlists.value = it }
        }

        scope.launch {
            db.videoProgressDao().observeAll().collect { list ->
                _videoProgressMap.value = list.associateBy { it.videoId }
            }
        }

        // Reactive videos list combining scan output + live resume progress
        scope.launch {
            combine(_rawVideos, _videoProgressMap) { vids, prog ->
                vids.map { v -> v.copy(lastPositionMs = prog[v.id]?.positionMs ?: 0L) }
            }.collect { _videos.value = it }
        }

        // Listening stats with SQL aggregates so history never truncates at 500
        scope.launch {
            combine(
                db.listeningEventDao().observeRecent(),
                db.listeningEventDao().observeTotalMs(),
                db.listeningEventDao().observeTotalPlays(),
                db.listeningEventDao().observeUniqueTrackCount()
            ) { events, totalMs, totalPlays, uniqueTracks ->
                val topT = events.groupBy { it.title }.entries
                    .sortedByDescending { it.value.size }.take(5).map { it.key to it.value.size }
                val topA = events.groupBy { it.artist }.entries
                    .sortedByDescending { it.value.size }.take(5).map { it.key to it.value.size }
                ListeningStats(totalMs / 60_000L, totalPlays, uniqueTracks, topT, topA)
            }.flowOn(Dispatchers.Default)
                .collect { _stats.value = it }
        }

        refreshDiscover()
    }

    fun selectActiveMoodChip(chip: YtMoodChip) {
        _activeMoodChip.value = chip
    }

    fun toggleShowHiddenFolders() {
        val next = !_playback.value.showHiddenFolders
        _playback.update { it.copy(showHiddenFolders = next) }
        refreshLocalLibrary()
        showMessage(if (next) "Showing all audio folders" else "Hiding junk, SFX & voice-note folders")
    }

    fun refreshLocalLibrary() {
        scanJob?.cancel()
        scanJob = scope.launch {
            _isScanningLibrary.value = true
            try {
                val includeJunk = _playback.value.showHiddenFolders
                val audioResult = localRepo.scanAudioTracks(includeJunk = includeJunk)
                audioResult.onSuccess { scanned ->
                    withContext(Dispatchers.IO) {
                        val existing = db.trackDao().getAllOnce().associateBy { it.id }
                        if (scanned.isNotEmpty()) {
                            val merged = scanned.map { s ->
                                val prev = existing[s.id]
                                s.copy(
                                    isFavorite = prev?.isFavorite ?: false,
                                    playCount = prev?.playCount ?: 0
                                ).toEntity()
                            }
                            db.trackDao().upsertAll(merged)
                            db.trackDao().pruneMissingLocalSafe(scanned.mapTo(HashSet()) { it.id })
                        } else if (includeJunk) {
                            // Only prune to empty when user explicitly has all-folders scan succeed with 0 tracks
                            db.trackDao().pruneMissingLocalSafe(emptySet())
                        }
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Audio scan failed; skipping DB prune to protect user data", err)
                }

                localRepo.scanVideos().onSuccess { vids ->
                    _rawVideos.value = vids
                }.onFailure { err ->
                    Log.w(TAG, "Video scan failed", err)
                }
                audioEngine.refreshDevicesAndRoutes()
            } finally {
                _isScanningLibrary.value = false
            }
        }
    }

    fun refreshDiscover() {
        if (!_isRefreshingDiscover.compareAndSet(false, true)) return
        scope.launch {
            try {
                val p = prefsRepo.prefs.first()
                val merged = mutableListOf<HomeShelf>()
                val seenTitles = HashSet<String>()
                val seenKeys = HashSet<String>()
                var ytLikes: List<TrackItem> = emptyList()

                fun addShelfUnique(sh: HomeShelf) {
                    val key = sh.title.trim().lowercase(Locale.ROOT)
                    if (sh.tracks.isEmpty() || key in seenTitles) return
                    seenTitles.add(key)
                    sh.tracks.forEach { seenKeys.add(YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)) }
                    merged.add(sh)
                }

                // 1. Connected YouTube Music Home + Liked Songs + ALL User Playlists
                if (p.isYtSignedIn) {
                    val bundle = runCatching { YtMusicAuthEngine.fetchFullPersonalizedHome(p.ytCookie) }.getOrNull()
                    if (bundle != null) {
                        if (bundle.chips.isNotEmpty()) {
                            _homeChips.value = bundle.chips
                                .filterNot { it.title.equals("All", ignoreCase = true) }
                                .distinctBy { it.title.trim().lowercase(Locale.ROOT) }
                        }
                        if (bundle.playlists.isNotEmpty()) {
                            _ytPlaylists.value = bundle.playlists
                        }
                        if (bundle.likedSongs.isNotEmpty()) {
                            ytLikes = bundle.likedSongs
                            addShelfUnique(HomeShelf("Your YouTube Likes", "Filtered music · Ad-free", tracks = bundle.likedSongs))
                        }
                        bundle.shelves.forEach(::addShelfUnique)
                    }
                }

                // 2. Spotify + YouTube Music combined Smart Recommendations (RDAMVM Radio, Daily Mixes, Discover Weekly, Charts)
                val seedLibrary = _libraryTracks.value.ifEmpty {
                    runCatching {
                        db.trackDao().observeAll().first().map { it.toModel() }
                    }.getOrDefault(emptyList())
                }
                val smartShelves = runCatching {
                    RecommendationEngine.buildSmartShelves(
                        onlineRepo = onlineRepo,
                        libraryTracks = seedLibrary,
                        ytLikes = ytLikes,
                        ytCookie = if (p.isYtSignedIn) p.ytCookie else null,
                        existingKeys = seenKeys
                    )
                }.getOrDefault(emptyList())
                smartShelves.forEach(::addShelfUnique)

                // 3. Curated JioSaavn / global live charts fallback (only if shelves are sparse)
                if (merged.size < 4) {
                    val curated = runCatching { onlineRepo.fetchDiscoverShelves() }.getOrDefault(emptyList())
                    curated.forEach { sh ->
                        val clean = YtMusicAuthEngine.diversifyArtwork(
                            sh.tracks.filterNot { YtMusicAuthEngine.isLikelyNonMusic(it.title, it.artist) }
                        )
                        addShelfUnique(sh.copy(tracks = if (clean.size >= 3) clean else sh.tracks))
                    }
                }

                if (merged.isNotEmpty()) _discoverShelves.value = merged
            } finally {
                _isRefreshingDiscover.value = false
            }
        }
    }

    suspend fun loadYtPlaylistTracks(playlist: YtPlaylistItem): List<TrackItem> {
        val p = prefsRepo.prefs.first()
        val cookie = if (p.isYtSignedIn) p.ytCookie else null
        return runCatching { YtMusicAuthEngine.fetchPlaylistTracks(cookie, playlist.playlistId) }
            .getOrDefault(emptyList())
    }

    fun playYtPlaylist(playlist: YtPlaylistItem) {
        scope.launch {
            showMessage("Loading \"${playlist.title}\"…")
            val tracks = loadYtPlaylistTracks(playlist)
            if (tracks.isEmpty()) {
                showMessage("Couldn't load tracks from \"${playlist.title}\"")
            } else {
                playTrackList(tracks, 0)
            }
        }
    }

    suspend fun fetchMoodChipShelves(chip: YtMoodChip): List<HomeShelf> {
        val p = prefsRepo.prefs.first()
        if (p.isYtSignedIn && (chip.params.isNotBlank() || chip.browseId != "FEmusic_home")) {
            val ytShelves = runCatching { YtMusicAuthEngine.fetchHomeChip(p.ytCookie, chip) }.getOrDefault(emptyList())
            if (ytShelves.isNotEmpty()) return ytShelves
        }
        val tracks = runCatching { onlineRepo.searchMusic("${chip.title} music hits") }.getOrDefault(emptyList())
            .filterNot { YtMusicAuthEngine.isLikelyNonMusic(it.title, it.artist) }
        return if (tracks.isNotEmpty()) {
            listOf(HomeShelf("${chip.title} Mix", "Curated live for you", tracks = tracks))
        } else emptyList()
    }

    private fun rebuildShuffleOrder(size: Int, anchorIdx: Int) {
        if (size <= 1) {
            shuffleOrder = if (size == 1) listOf(0) else emptyList()
            return
        }
        val rest = (0 until size).filter { it != anchorIdx }.shuffled()
        shuffleOrder = listOf(anchorIdx.coerceIn(0, size - 1)) + rest
    }

    fun playTrackList(tracks: List<TrackItem>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val copy = tracks.toList()
        val entryIds = List(copy.size) { queueIdSeq.getAndIncrement() }
        val idx = startIndex.coerceIn(0, copy.lastIndex)
        shuffleHistory.clear()
        rebuildShuffleOrder(copy.size, idx)
        preloadedNextIdx = -1
        retriedTrackId = null
        consecutiveErrors = 0
        _playback.update { it.copy(queue = copy, queueEntryIds = entryIds, queueIndex = idx) }
        playTrackInternal(copy[idx], autoPlay = true)
    }

    fun playQueueIndex(index: Int) {
        val st = _playback.value
        if (index !in st.queue.indices) return
        if (st.queueIndex in st.queue.indices && st.queueIndex != index) {
            shuffleHistory.addLast(st.queueIndex)
            while (shuffleHistory.size > 50) shuffleHistory.removeFirst()
        }
        retriedTrackId = null
        consecutiveErrors = 0
        _playback.update { it.copy(queueIndex = index) }
        playTrackInternal(st.queue[index], autoPlay = true)
    }

    fun playSingleTrack(track: TrackItem) {
        val currentQueue = _playback.value.queue
        val idx = currentQueue.indexOfFirst { it.id == track.id }
        if (idx >= 0) playQueueIndex(idx)
        else playTrackList(listOf(track) + currentQueue, 0)
    }

    fun addToQueueNext(track: TrackItem) {
        _playback.update { st ->
            if (st.queue.isEmpty()) {
                return@update st.copy(
                    queue = listOf(track),
                    queueEntryIds = listOf(queueIdSeq.getAndIncrement()),
                    queueIndex = 0
                )
            }
            val insertAt = (st.queueIndex + 1).coerceIn(0, st.queue.size)
            val mutable = st.queue.toMutableList()
            val ids = st.queueEntryIds.toMutableList()
            while (ids.size < mutable.size) ids.add(queueIdSeq.getAndIncrement())
            mutable.add(insertAt, track)
            ids.add(insertAt, queueIdSeq.getAndIncrement())
            val newCur = if (insertAt <= st.queueIndex) st.queueIndex + 1 else st.queueIndex
            rebuildShuffleOrder(mutable.size, newCur.coerceAtLeast(0))
            st.copy(queue = mutable, queueEntryIds = ids, queueIndex = newCur)
        }
        preloadNextTrack()
        showMessage("Added \"${track.title}\" up next")
    }

    fun moveQueueItem(from: Int, to: Int) {
        _playback.update { st ->
            if (from !in st.queue.indices || to !in st.queue.indices || from == to) return@update st
            val list = st.queue.toMutableList()
            val ids = st.queueEntryIds.toMutableList()
            while (ids.size < list.size) ids.add(queueIdSeq.getAndIncrement())
            val item = list.removeAt(from)
            val eid = ids.removeAt(from)
            list.add(to, item)
            ids.add(to, eid)
            val newIdx = when {
                st.queueIndex == from -> to
                from < st.queueIndex && to >= st.queueIndex -> st.queueIndex - 1
                from > st.queueIndex && to <= st.queueIndex -> st.queueIndex + 1
                else -> st.queueIndex
            }.coerceIn(0, list.lastIndex)
            rebuildShuffleOrder(list.size, newIdx)
            st.copy(queue = list, queueEntryIds = ids, queueIndex = newIdx)
        }
        preloadNextTrack()
    }

    fun removeQueueItem(index: Int) {
        _playback.update { st ->
            if (index !in st.queue.indices) return@update st
            val list = st.queue.toMutableList()
            val ids = st.queueEntryIds.toMutableList()
            while (ids.size < list.size) ids.add(queueIdSeq.getAndIncrement())
            list.removeAt(index)
            ids.removeAt(index)
            val newIdx = when {
                list.isEmpty() -> -1
                index == st.queueIndex -> -1
                index < st.queueIndex -> st.queueIndex - 1
                else -> st.queueIndex.coerceAtMost(list.lastIndex)
            }
            if (newIdx >= 0) rebuildShuffleOrder(list.size, newIdx) else shuffleOrder = emptyList()
            st.copy(queue = list, queueEntryIds = ids, queueIndex = newIdx)
        }
        preloadNextTrack()
    }

    fun clearQueue() {
        _playback.update { st ->
            val cur = st.currentTrack
            if (cur != null) {
                shuffleOrder = listOf(0)
                st.copy(queue = listOf(cur), queueEntryIds = listOf(queueIdSeq.getAndIncrement()), queueIndex = 0)
            } else {
                shuffleOrder = emptyList()
                st.copy(queue = emptyList(), queueEntryIds = emptyList(), queueIndex = -1)
            }
        }
        preloadedNextIdx = -1
        audioEngine.setNextQueuedTrack(null, 0L)
        showMessage("Cleared upcoming queue")
    }

    fun saveQueueAsPlaylist(name: String) {
        val trimmed = name.trim()
        val uniqueTracks = _playback.value.queue.distinctBy { it.id }
        if (trimmed.isBlank() || uniqueTracks.isEmpty()) return
        scope.launch {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    val id = db.playlistDao().insertPlaylist(
                        PlaylistEntity(name = trimmed, createdAtMs = System.currentTimeMillis())
                    )
                    uniqueTracks.forEachIndexed { idx, t ->
                        if (db.trackDao().getById(t.id) == null) db.trackDao().upsert(t.toEntity())
                        db.playlistDao().addTrack(PlaylistTrackCrossRef(id, t.id, idx))
                    }
                }
            }
            showMessage("Saved ${uniqueTracks.size} songs to \"$trimmed\"")
        }
    }

    fun updateTrackMetadata(trackId: String, newTitle: String, newArtist: String, newAlbum: String) {
        val t = newTitle.trim().ifBlank { return }
        val a = newArtist.trim().ifBlank { "Unknown Artist" }
        val al = newAlbum.trim()
        scope.launch {
            withContext(Dispatchers.IO) {
                BackupManager.saveMetadataOverride(context, trackId, t, a, al)
                metadataOverridesCache = metadataOverridesCache + (trackId to Triple(t, a, al))
                db.trackDao().updateMetadata(trackId, t, a, al)
            }
            _playback.update { st ->
                st.copy(
                    currentTrack = st.currentTrack?.let { if (it.id == trackId) it.copy(title = t, artist = a, album = al) else it },
                    queue = st.queue.map { if (it.id == trackId) it.copy(title = t, artist = a, album = al) else it }
                )
            }
            showMessage("Updated metadata for \"$t\"")
        }
    }

    fun findDuplicateGroups(): List<DuplicateGroup> {
        return _libraryTracks.value
            .filter { it.source == TrackSource.LOCAL }
            .groupBy { "${LocalMediaRepository.cleanTitle(it.title).lowercase(Locale.ROOT)}|${it.durationMs / 3000L}" }
            .filter { it.value.size > 1 }
            .map { (k, list) ->
                DuplicateGroup(
                    key = k,
                    label = list.first().title,
                    tracks = list.sortedByDescending { it.sizeBytes }
                )
            }
    }

    fun launchMusicVideoLookup(track: TrackItem, onFound: (VideoItem) -> Unit) {
        videoLookupJob?.cancel()
        val reqId = track.id
        showMessage("Finding official music video…")
        videoLookupJob = scope.launch {
            val q = "${track.title} ${track.artist} official music video"
            val vid = runCatching { onlineRepo.searchVideos(q).firstOrNull() }.getOrNull()
            if (_playback.value.currentTrack?.id != reqId) return@launch
            if (vid != null) {
                onFound(vid)
            } else {
                showMessage("No music video found for \"${track.title}\"")
            }
        }
    }

    private fun resolveOfflineFile(track: TrackItem): File? {
        val p = track.localCachePath?.takeIf { it.isNotBlank() } ?: return null
        val f = File(p)
        return if (f.exists() && f.length() > 16_000L) f else null
    }

    private fun playTrackInternal(
        track: TrackItem,
        autoPlay: Boolean,
        startMs: Long = 0L,
        incrementPlayCount: Boolean = true
    ) {
        loadJob?.cancel()
        recordListeningSlice()
        playStartMs = 0L
        crossfadeTriggeredForId = null
        lastErrorSkipSuppressed = false
        val safeStart = startMs.coerceAtLeast(0L)

        // Check if cached offline file still exists; otherwise seamlessly fall back to online streaming
        val validOffline = if (track.source == TrackSource.ONLINE) resolveOfflineFile(track) else null
        val needOnlineResolve = track.source == TrackSource.ONLINE && validOffline == null

        _playback.update {
            it.copy(
                currentTrack = track,
                isLoadingStream = needOnlineResolve,
                statusMessage = null
            )
        }
        _currentLyrics.value = null

        // Pause previous engine immediately so stale track never keeps playing if online resolution fails
        if (needOnlineResolve) {
            if (exoInitialized) runCatching { exoPlayer.pause() }
            audioEngine.pause(abandonFocus = false)
        }

        loadJob = scope.launch {
            withContext(Dispatchers.IO) {
                if (track.source == TrackSource.ONLINE && !track.localCachePath.isNullOrBlank() && validOffline == null) {
                    db.trackDao().setLocalCachePath(track.id, null)
                }
                if (db.trackDao().getById(track.id) == null) db.trackDao().upsert(track.toEntity())
                if (incrementPlayCount) db.trackDao().recordPlay(track.id, System.currentTimeMillis())
                prefsRepo.saveLastTrackId(track.id)
            }

            loadLyricsFor(track, force = false)

            val uriToPlay: String
            var headers: Map<String, String> = emptyMap()
            var durationMs = track.durationMs.coerceAtLeast(0L)
            var resolvedBitrate = track.bitrateKbps

            if (needOnlineResolve) {
                val resolved = runCatching { onlineRepo.resolveAudioStream(track) }.getOrNull()
                coroutineContext.ensureActive()
                if (resolved == null) {
                    _playback.update { it.copy(isLoadingStream = false, isPlaying = false) }
                    showMessage("Couldn't stream \"${track.title}\" — try another result.")
                    return@launch
                }
                uriToPlay = resolved.url
                headers = resolved.headers
                currentSourceLabel = resolved.providerLabel
                if (resolved.durationMs > 0L) durationMs = resolved.durationMs
                resolvedBitrate = resolved.bitrateKbps
                val updatedTrack = track.copy(bitrateKbps = resolvedBitrate, durationMs = durationMs)
                _playback.update { st ->
                    st.copy(
                        currentTrack = updatedTrack,
                        queue = st.queue.map { if (it.id == track.id) updatedTrack else it }
                    )
                }
            } else if (validOffline != null) {
                uriToPlay = Uri.fromFile(validOffline).toString()
                currentSourceLabel = "Offline Cache"
            } else {
                val eff = track.effectiveUri
                uriToPlay = if (eff.startsWith("/")) Uri.fromFile(File(eff)).toString() else eff
                currentSourceLabel = if (track.source == TrackSource.BUILT_IN) "Built-in PCM" else "Local File"
            }

            coroutineContext.ensureActive()
            refreshRichDiagnostics()

            val useDualEngine = _audioConfig.value.dualOutputEnabled || BuiltInAudioSource.isBuiltIn(uriToPlay)
            if (useDualEngine) {
                usingExo = false
                if (exoInitialized) {
                    runCatching { exoPlayer.stop(); exoPlayer.clearMediaItems() }
                }
                audioEngine.loadTrack(uriToPlay, durationMs, autoPlay = autoPlay, startMs = safeStart, headers = headers)
                if (autoPlay) playStartMs = System.currentTimeMillis()
            } else {
                usingExo = true
                audioEngine.resetForExternalPlayer()
                exoOkHttpFactory.setDefaultRequestProperties(headers)
                exoPlayer.volume = if (fadeInNextTrack) 0.15f else 1f
                telemetry.durationMs.set(durationMs)
                telemetry.positionMs.set(safeStart)
                val item = MediaItem.fromUri(Uri.parse(uriToPlay))
                exoPlayer.setMediaItem(item, safeStart)
                exoPlayer.setPlaybackSpeed(_audioConfig.value.playbackSpeed.coerceIn(0.5f, 2.0f))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = autoPlay
                if (autoPlay) playStartMs = System.currentTimeMillis()
            }
            coroutineContext.ensureActive()
            preloadNextTrack()
        }
    }

    private fun preloadNextTrack() {
        preloadJob?.cancel()
        val st = _playback.value
        val nextIdx = computeNextIndex(st, auto = true)
        preloadedNextIdx = nextIdx
        val next = st.queue.getOrNull(nextIdx)
        if (next == null) {
            audioEngine.setNextQueuedTrack(null, 0L)
            return
        }
        val validOffline = if (next.source == TrackSource.ONLINE) resolveOfflineFile(next) else null
        val isOnlineOnly = next.source == TrackSource.ONLINE && validOffline == null
        if (!usingExo && !isOnlineOnly) {
            val uri = if (validOffline != null) Uri.fromFile(validOffline).toString() else {
                val eff = next.effectiveUri
                if (eff.startsWith("/")) Uri.fromFile(File(eff)).toString() else eff
            }
            audioEngine.setNextQueuedTrack(uri, next.durationMs)
        } else {
            audioEngine.setNextQueuedTrack(null, 0L)
            if (isOnlineOnly) {
                preloadJob = scope.launch {
                    runCatching { onlineRepo.resolveAudioStream(next) }
                }
            }
        }
    }

    private fun onGaplessPromoted() {
        val st = _playback.value
        val nextIdx = if (preloadedNextIdx in st.queue.indices) preloadedNextIdx else computeNextIndex(st, auto = true)
        if (nextIdx !in st.queue.indices) return
        val next = st.queue[nextIdx]
        recordListeningSlice()
        playStartMs = System.currentTimeMillis()
        _playback.update { it.copy(currentTrack = next, queueIndex = nextIdx) }
        scope.launch {
            withContext(Dispatchers.IO) {
                db.trackDao().recordPlay(next.id, System.currentTimeMillis())
            }
            loadLyricsFor(next, force = false)
            preloadNextTrack()
        }
    }

    fun play() {
        val st = _playback.value
        if (st.currentTrack == null) {
            val list = _libraryTracks.value
            if (list.isNotEmpty()) playTrackList(list, 0)
            return
        }
        if (usingExo) {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
                exoPlayer.play()
            } else if (exoPlayer.playbackState == Player.STATE_IDLE) {
                playTrackInternal(st.currentTrack, autoPlay = true)
            } else {
                exoPlayer.play()
            }
        } else {
            audioEngine.play()
        }
    }

    fun pause() {
        recordListeningSlice()
        if (usingExo && exoInitialized) {
            runCatching { exoPlayer.pause() }
        } else {
            audioEngine.pause()
        }
        _playback.update { it.copy(isPlaying = false) }
    }

    fun togglePlayPause() {
        val st = _playback.value
        if (st.currentTrack == null) {
            val list = _libraryTracks.value
            if (list.isNotEmpty()) playTrackList(list, 0)
            return
        }
        if (usingExo) {
            if (exoPlayer.playWhenReady && exoPlayer.playbackState != Player.STATE_ENDED) {
                pause()
            } else {
                play()
            }
        } else {
            if (st.isPlaying) pause() else play()
        }
    }

    fun pauseForVideo() {
        loadJob?.cancel()
        advanceJob?.cancel()
        recordListeningSlice()
        if (exoInitialized) runCatching { exoPlayer.pause() }
        audioEngine.pause(abandonFocus = true)
        _playback.update { it.copy(isPlaying = false, isLoadingStream = false) }
    }

    fun seekTo(ms: Long) {
        val dur = telemetry.durationMs.get().takeIf { it > 0L } ?: _playback.value.currentTrack?.durationMs ?: 0L
        val clamped = if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
        telemetry.positionMs.set(clamped)
        if (usingExo) exoPlayer.seekTo(clamped) else audioEngine.seekTo(clamped)
        _seekEvents.tryEmit(clamped)
    }

    private fun launchAdvance(auto: Boolean) {
        advanceJob?.cancel()
        advanceJob = scope.launch { advanceTrack(auto = auto) }
    }

    fun skipNext() {
        launchAdvance(auto = false)
    }

    fun skipPrevious() {
        val pos = telemetry.positionMs.get()
        if (pos > 4000L) {
            seekTo(0L); return
        }
        val st = _playback.value
        if (st.queue.isEmpty()) return
        if (st.shuffleEnabled && shuffleHistory.isNotEmpty()) {
            val prevIdx = shuffleHistory.removeLast()
            if (prevIdx in st.queue.indices) {
                _playback.update { it.copy(queueIndex = prevIdx) }
                playTrackInternal(st.queue[prevIdx], autoPlay = true)
                return
            }
        }
        val target = when {
            st.queueIndex > 0 -> st.queueIndex - 1
            st.repeatMode == RepeatMode.ALL -> st.queue.lastIndex
            else -> {
                seekTo(0L); return
            }
        }
        playQueueIndex(target)
    }

    private fun computeNextIndex(st: PlaybackUiState, auto: Boolean): Int {
        if (st.queue.isEmpty()) return -1
        if (auto && st.repeatMode == RepeatMode.ONE) return st.queueIndex
        if (st.shuffleEnabled && st.queue.size > 1) {
            if (shuffleOrder.size != st.queue.size) rebuildShuffleOrder(st.queue.size, st.queueIndex.coerceAtLeast(0))
            val posInOrder = shuffleOrder.indexOf(st.queueIndex)
            return if (posInOrder >= 0 && posInOrder + 1 < shuffleOrder.size) {
                shuffleOrder[posInOrder + 1]
            } else if (st.repeatMode == RepeatMode.ALL) {
                shuffleOrder.firstOrNull() ?: 0
            } else -1
        }
        return if (st.queueIndex + 1 < st.queue.size) st.queueIndex + 1
        else if (st.repeatMode == RepeatMode.ALL) 0
        else -1
    }

    private suspend fun advanceTrack(auto: Boolean) {
        val st = _playback.value
        if (st.queue.isEmpty()) return
        val nextIdx = computeNextIndex(st, auto = auto)
        if (nextIdx in st.queue.indices) {
            playQueueIndex(nextIdx)
        } else if (auto && st.currentTrack != null && st.currentTrack.source == TrackSource.ONLINE) {
            val reqTrackId = st.currentTrack.id
            _playback.update { it.copy(isLoadingStream = true) }
            val related = runCatching { onlineRepo.fetchRelatedTracks(st.currentTrack) }.getOrDefault(emptyList())
            if (_playback.value.currentTrack?.id != reqTrackId) return
            if (related.isNotEmpty()) {
                val curQueue = _playback.value.queue
                val additions = related.filter { r -> curQueue.none { it.id == r.id } }
                if (additions.isNotEmpty()) {
                    val merged = curQueue + additions
                    playTrackList(merged, curQueue.size)
                    return
                }
            }
            _playback.update { it.copy(isLoadingStream = false, isPlaying = false) }
            pause()
        } else {
            pause()
        }
    }

    fun toggleShuffle() {
        _playback.update { st ->
            val next = !st.shuffleEnabled
            if (next && st.queue.isNotEmpty()) rebuildShuffleOrder(st.queue.size, st.queueIndex.coerceAtLeast(0))
            st.copy(shuffleEnabled = next)
        }
        preloadNextTrack()
    }

    fun cycleRepeat() {
        _playback.update {
            val next = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = next)
        }
        preloadNextTrack()
    }

    fun toggleFavorite(track: TrackItem) {
        scope.launch {
            val nextFav = withContext(Dispatchers.IO) {
                val row = db.trackDao().getById(track.id)
                val target = !(row?.isFavorite ?: track.isFavorite)
                if (row == null) db.trackDao().upsert(track.copy(isFavorite = target).toEntity())
                else db.trackDao().setFavorite(track.id, target)
                target
            }
            _playback.update { st ->
                st.copy(
                    currentTrack = st.currentTrack?.let { if (it.id == track.id) it.copy(isFavorite = nextFav) else it },
                    queue = st.queue.map { if (it.id == track.id) it.copy(isFavorite = nextFav) else it }
                )
            }
        }
    }

    fun downloadTrackOffline(track: TrackItem) {
        if (track.source != TrackSource.ONLINE || resolveOfflineFile(track) != null || _downloads.value.containsKey(track.id)) return
        scope.launch {
            _downloads.update { it + (track.id to DownloadState(track.id, 0.02f, "Starting…")) }
            var lastEmitMs = 0L
            try {
                val path = onlineRepo.downloadTrackOffline(track) { p ->
                    val now = SystemClock.elapsedRealtime()
                    if (p >= 0.99f || now - lastEmitMs >= 150L) {
                        lastEmitMs = now
                        _downloads.update { it + (track.id to DownloadState(track.id, p.coerceIn(0f, 1f), "${(p * 100).toInt()}%")) }
                    }
                }
                if (path != null) {
                    withContext(Dispatchers.IO) {
                        if (db.trackDao().getById(track.id) == null) db.trackDao().upsert(track.copy(localCachePath = path).toEntity())
                        else db.trackDao().setLocalCachePath(track.id, path)
                    }
                    _playback.update { st ->
                        st.copy(
                            currentTrack = st.currentTrack?.let { if (it.id == track.id) it.copy(localCachePath = path, isDownloaded = true) else it },
                            queue = st.queue.map { if (it.id == track.id) it.copy(localCachePath = path, isDownloaded = true) else it }
                        )
                    }
                    showMessage("Saved \"${track.title}\" for offline playback")
                } else {
                    showMessage("Download failed — check connection")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Offline download error", e)
                showMessage("Download failed — ${e.localizedMessage ?: "error"}")
            } finally {
                _downloads.update { it - track.id }
            }
        }
    }

    fun createPlaylist(name: String, initialTrack: TrackItem? = null) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        scope.launch {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = trimmed, createdAtMs = System.currentTimeMillis()))
                    initialTrack?.let {
                        if (db.trackDao().getById(it.id) == null) db.trackDao().upsert(it.toEntity())
                        db.playlistDao().addTrack(PlaylistTrackCrossRef(id, it.id, 0))
                    }
                }
            }
            showMessage("Created playlist \"$trimmed\"")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: TrackItem) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (db.trackDao().getById(track.id) == null) db.trackDao().upsert(track.toEntity())
                db.playlistDao().appendTrack(playlistId, track.id)
            }
            showMessage("Added to playlist")
        }
    }

    fun deletePlaylist(playlistId: Long) {
        scope.launch(Dispatchers.IO) { db.playlistDao().deletePlaylist(playlistId) }
    }

    fun loadLyricsFor(track: TrackItem, force: Boolean = false) {
        lyricsJob?.cancel()
        val reqId = track.id
        lyricsJob = scope.launch {
            _isLoadingLyrics.value = true
            try {
                val data = runCatching { lyricsEngine.getLyrics(track, forceRefresh = force) }.getOrNull()
                if (_playback.value.currentTrack?.id == reqId) {
                    _currentLyrics.value = data
                }
            } finally {
                if (_playback.value.currentTrack?.id == reqId) {
                    _isLoadingLyrics.value = false
                }
            }
        }
    }

    fun nudgeLyricsOffset(deltaMs: Long) {
        val cur = _currentLyrics.value ?: return
        val next = (cur.offsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
        _currentLyrics.value = cur.copy(offsetMs = next)
        scope.launch(Dispatchers.IO) { lyricsEngine.updateOffset(cur.trackKey, next) }
    }

    fun resetLyricsOffset() {
        val cur = _currentLyrics.value ?: return
        _currentLyrics.value = cur.copy(offsetMs = 0L)
        scope.launch(Dispatchers.IO) { lyricsEngine.updateOffset(cur.trackKey, 0L) }
    }

    fun selectManualLyrics(candidate: LyricsCandidate) {
        val track = _playback.value.currentTrack ?: return
        val reqId = track.id
        scope.launch {
            val saved = lyricsEngine.saveManualChoice(track, candidate)
            if (_playback.value.currentTrack?.id == reqId) {
                _currentLyrics.value = saved
                showMessage("Switched lyrics to ${candidate.provider}")
            }
        }
    }

    fun updateAudioConfig(transform: (AudioEngineConfig) -> AudioEngineConfig) {
        val prev = _audioConfig.value
        val next = transform(prev)
        _audioConfig.value = next
        audioEngine.updateConfig(next)
        if (usingExo && exoInitialized && prev.playbackSpeed != next.playbackSpeed) {
            runCatching { exoPlayer.setPlaybackSpeed(next.playbackSpeed.coerceIn(0.5f, 2.0f)) }
        }
        applyHardwareFx(next)
        refreshRichDiagnostics()

        // Switch engine cleanly & deterministically at the exact current position (no delay(300) race!)
        val cur = _playback.value.currentTrack
        if (prev.dualOutputEnabled != next.dualOutputEnabled && cur != null) {
            val pos = telemetry.positionMs.get()
            val wasPlaying = _playback.value.isPlaying
            playTrackInternal(cur, autoPlay = wasPlaying, startMs = pos, incrementPlayCount = false)
        }

        // Debounce DataStore & Room writes so slider drags stay butter-smooth
        saveConfigJob?.cancel()
        saveConfigJob = scope.launch {
            delay(250L)
            prefsRepo.saveAudioSettings(
                gapless = next.gaplessEnabled,
                crossfadeSec = next.crossfadeSeconds,
                replayGain = next.replayGainEnabled,
                btDelayMs = next.delayMs,
                eqEnabled = next.eqEnabled,
                eqPreset = next.eqPresetName,
                eqBands = next.eqBandsDb,
                surround = next.roomSurroundMode,
                bass = next.bassBoost,
                width = next.stereoWidth,
                crossfeed = next.headphoneCrossfeed,
                reverbAmount = next.reverbAmount,
                orbit8dEnabled = next.orbit8dEnabled,
                dualOutputEnabled = next.dualOutputEnabled,
                selectedExternalDeviceId = next.selectedExternalDeviceId,
                speakerVolume = next.speakerVolume,
                externalVolume = next.externalVolume,
                volumesLinked = next.volumesLinked
            )
            val extName = audioDiagnostics.value.externalRoutedName
            if (next.dualOutputEnabled && extName.isNotBlank() && extName != "None") {
                withContext(Dispatchers.IO) {
                    db.bluetoothProfileDao().upsert(
                        BluetoothSyncProfileEntity(extName, next.delayMs, next.externalVolume, next.eqPresetName, System.currentTimeMillis())
                    )
                }
            }
        }
    }

    private fun attachHardwareFxIfNeeded(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        if (sessionId != lastAudioSessionId) {
            runCatching { hardwareEq?.release() }
            runCatching { loudnessEnhancer?.release() }
            hardwareEq = runCatching { Equalizer(0, sessionId) }.getOrNull()
            loudnessEnhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
            if (hardwareEq != null || loudnessEnhancer != null) {
                lastAudioSessionId = sessionId
            }
        }
        applyHardwareFx(_audioConfig.value)
    }

    private fun applyHardwareFx(cfg: AudioEngineConfig) {
        runCatching {
            val eq = hardwareEq ?: return@runCatching
            eq.enabled = usingExo && cfg.eqEnabled
            if (usingExo && cfg.eqEnabled) {
                val range = eq.bandLevelRange
                val minMb = range[0].toInt()
                val maxMb = range[1].toInt()
                val numBands = eq.numberOfBands.toInt()
                for (b in 0 until numBands) {
                    val centerHz = (eq.getCenterFreq(b.toShort()) / 1000f).coerceAtLeast(1f)
                    // Logarithmic (octave) distance mapping so high bands map accurately
                    var bestIdx = 0
                    var bestDist = Float.MAX_VALUE
                    for (i in EqPresets.FREQUENCIES.indices) {
                        val d = abs(ln(EqPresets.FREQUENCIES[i] / centerHz))
                        if (d < bestDist) { bestDist = d; bestIdx = i }
                    }
                    val db = cfg.eqBandsDb.getOrElse(bestIdx) { 0f }
                    val mb = (db * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                    eq.setBandLevel(b.toShort(), mb)
                }
            }
        }
        runCatching {
            val le = loudnessEnhancer ?: return@runCatching
            le.enabled = usingExo && cfg.replayGainEnabled
            if (usingExo && cfg.replayGainEnabled) {
                le.setTargetGain(250) // Gentle nominal +2.5 dB loudness lift
            }
        }
    }

    private fun refreshRichDiagnostics(base: AudioDiagnostics = audioEngine.diagnostics.value) {
        val cfg = _audioConfig.value
        val track = _playback.value.currentTrack
        val fmt = if (usingExo && exoInitialized) runCatching { exoPlayer.audioFormat }.getOrNull() else null
        val sr = fmt?.sampleRate?.takeIf { it > 0 }
            ?: track?.sampleRateHz?.takeIf { it > 0 }
            ?: base.sourceSampleRateHz
        val codec = when {
            fmt?.sampleMimeType?.contains("flac", true) == true || track?.mimeType?.contains("flac", true) == true -> "FLAC"
            fmt?.sampleMimeType?.contains("opus", true) == true || track?.mimeType?.contains("opus", true) == true -> "OPUS"
            fmt?.sampleMimeType?.contains("mp4a", true) == true || track?.mimeType?.contains("audio/mp4", true) == true -> "AAC-LC"
            fmt?.sampleMimeType?.contains("mpeg", true) == true || track?.mimeType?.contains("mpeg", true) == true -> "MP3"
            fmt?.sampleMimeType?.contains("vorbis", true) == true -> "OGG"
            fmt?.sampleMimeType != null -> fmt.sampleMimeType!!.substringAfter('/').uppercase(Locale.ROOT)
            else -> track?.formatBadge?.substringBefore(" ") ?: "PCM"
        }
        val bitDepth = when {
            codec == "FLAC" && sr >= 88200 -> "24-bit Hi-Res"
            codec == "FLAC" || codec == "WAV" -> "16/24-bit Lossless"
            track != null && track.bitrateKbps > 0 -> "${track.bitrateKbps} kbps"
            else -> "32-bit float DSP"
        }
        _richDiagnostics.value = base.copy(
            sourceSampleRateHz = sr,
            sourceChannels = fmt?.channelCount?.takeIf { it > 0 } ?: base.sourceChannels,
            activeCodec = codec,
            activeBitDepth = bitDepth,
            activeSourceLabel = currentSourceLabel,
            activeEqLabel = if (cfg.eqEnabled) cfg.eqPresetName else "Off",
            replayGainActive = cfg.replayGainEnabled && (!usingExo || loudnessEnhancer != null),
            crossfadeActive = cfg.crossfadeSeconds >= 1
        )
    }

    fun toggleSyncClickTest() {
        if (exoInitialized) runCatching { exoPlayer.pause() }
        audioEngine.toggleClickTest()
    }

    fun runMicAutoSync() {
        if (_isAutoSyncing.value) return
        if (exoInitialized) runCatching { exoPlayer.pause() }
        scope.launch {
            _isAutoSyncing.value = true
            try {
                audioEngine.runMicAutoSync { ms ->
                    scope.launch(Dispatchers.Main.immediate) {
                        updateAudioConfig { it.copy(delayMs = ms, dualOutputEnabled = true) }
                    }
                }
            } finally {
                _isAutoSyncing.value = false
            }
        }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _playback.update { it.copy(sleepTimerRemainingMin = null) }
            return
        }
        val deadlineMs = SystemClock.elapsedRealtime() + minutes * 60_000L
        _playback.update { it.copy(sleepTimerRemainingMin = minutes) }
        sleepJob = scope.launch {
            while (currentCoroutineContext().isActive) {
                val remainMs = deadlineMs - SystemClock.elapsedRealtime()
                if (remainMs <= 0L) break
                val remainMin = ((remainMs + 59_999L) / 60_000L).toInt()
                _playback.update { it.copy(sleepTimerRemainingMin = remainMin) }
                delay(minOf(30_000L, remainMs))
            }
            _playback.update { it.copy(sleepTimerRemainingMin = null) }
            pauseForVideo()
            showMessage("Sleep timer paused playback")
        }
    }

    fun saveVideoProgress(
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        externalSubUri: String? = null,
        subtitleDelayMs: Long = 0L,
        audioTrackId: Int = -1
    ) {
        scope.launch(Dispatchers.IO) {
            db.videoProgressDao().upsert(
                VideoProgressEntity(
                    videoId = video.id,
                    title = video.title,
                    contentUri = video.contentUri,
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = durationMs.coerceAtLeast(0L),
                    externalSubtitleUri = externalSubUri,
                    subtitleDelayMs = subtitleDelayMs,
                    audioTrackId = audioTrackId,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun recordListeningSlice() {
        val cur = _playback.value.currentTrack ?: return
        if (playStartMs <= 0L) return
        val elapsed = (System.currentTimeMillis() - playStartMs).coerceIn(0L, 600_000L)
        playStartMs = 0L
        if (elapsed >= 15_000L) {
            scope.launch(Dispatchers.IO) {
                db.listeningEventDao().insert(
                    ListeningEventEntity(
                        trackId = cur.id,
                        title = cur.title,
                        artist = cur.artist,
                        durationListenedMs = elapsed,
                        timestampMs = System.currentTimeMillis()
                    )
                )
                db.listeningEventDao().pruneOldEvents()
            }
        }
    }

    fun showMessage(msg: String?) {
        _playback.update { it.copy(statusMessage = msg) }
        if (!msg.isNullOrBlank()) _toastEvents.tryEmit(msg)
    }

    fun clearMessageIf(expected: String) {
        _playback.update { if (it.statusMessage == expected) it.copy(statusMessage = null) else it }
    }

    fun exportBackup(uri: Uri) {
        scope.launch {
            val res = BackupManager.exportToUri(context, uri, db, prefsRepo)
            showMessage(res.getOrElse { "Backup failed: ${it.message}" })
        }
    }

    fun importBackup(uri: Uri) {
        scope.launch {
            val res = BackupManager.importFromUri(context, uri, db, prefsRepo)
            if (res.isSuccess) {
                val saved = prefsRepo.prefs.first()
                val eqList = saved.eqBandsCsv.split(",")
                    .mapNotNull { it.trim().toFloatOrNull()?.takeIf { f -> f.isFinite() } }
                    .let { if (it.size == 10) it else List(10) { 0f } }
                val cfg = _audioConfig.value.copy(
                    dualOutputEnabled = saved.dualOutputEnabled,
                    speakerVolume = saved.speakerVolume,
                    externalVolume = saved.externalVolume,
                    volumesLinked = saved.volumesLinked,
                    gaplessEnabled = saved.gaplessEnabled,
                    crossfadeSeconds = saved.crossfadeSeconds,
                    replayGainEnabled = saved.replayGainEnabled,
                    delayMs = saved.btDelayMs,
                    eqEnabled = saved.eqEnabled,
                    eqPresetName = saved.eqPresetName,
                    eqBandsDb = eqList,
                    roomSurroundMode = saved.roomSurroundMode,
                    bassBoost = saved.bassBoost,
                    stereoWidth = saved.stereoWidth,
                    headphoneCrossfeed = saved.crossfeed,
                    reverbAmount = saved.reverbAmount,
                    orbit8dEnabled = saved.orbit8dEnabled
                )
                _audioConfig.value = cfg
                audioEngine.updateConfig(cfg)
                applyHardwareFx(cfg)
                metadataOverridesCache = withContext(Dispatchers.IO) { BackupManager.loadMetadataOverrides(context) }
                refreshLocalLibrary()
            }
            showMessage(res.getOrElse { "Restore failed: ${it.message}" })
        }
    }

    fun signOutYtMusic() {
        scope.launch {
            YtMusicAuthEngine.clearSession()
            prefsRepo.clearYtSession()
            _homeChips.value = emptyList()
            _ytPlaylists.value = emptyList()
            _activeMoodChip.value = YtMoodChip("All")
            runCatching {
                val cm = android.webkit.CookieManager.getInstance()
                cm.removeAllCookies { cm.flush() }
            }
            showMessage("Signed out of YouTube Music")
            refreshDiscover()
        }
    }

    private fun ensureMediaServiceStarted() {
        if (AuralisPlaybackService.isRunning) return
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, AuralisPlaybackService::class.java))
        }.onFailure {
            Log.w(TAG, "startForegroundService failed", it)
        }
    }

    fun release() {
        scope.cancel()
        runCatching { hardwareEq?.release() }
        runCatching { loudnessEnhancer?.release() }
        hardwareEq = null
        loudnessEnhancer = null
        if (exoInitialized) runCatching { exoPlayer.release() }
        audioEngine.release()
    }

    private fun TrackEntity.toModel() = TrackItem(
        id = id, title = title, artist = artist, album = album,
        durationMs = durationMs, contentUri = contentUri, artworkUri = artworkUri,
        folderPath = folderPath, mimeType = mimeType, bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz, sizeBytes = sizeBytes, dateAddedSec = dateAddedSec,
        source = runCatching { TrackSource.valueOf(source) }.getOrDefault(TrackSource.LOCAL),
        onlineVideoId = onlineVideoId, isFavorite = isFavorite,
        isDownloaded = !localCachePath.isNullOrBlank(), localCachePath = localCachePath, playCount = playCount
    )

    private fun TrackItem.toEntity() = TrackEntity(
        id = id, title = title, artist = artist, album = album,
        durationMs = durationMs, contentUri = contentUri, artworkUri = artworkUri,
        folderPath = folderPath, mimeType = mimeType, bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz, sizeBytes = sizeBytes, dateAddedSec = dateAddedSec,
        source = source.name, onlineVideoId = onlineVideoId, isFavorite = isFavorite,
        localCachePath = localCachePath, playCount = playCount, lastPlayedAtMs = System.currentTimeMillis()
    )
}
