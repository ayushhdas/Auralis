package com.auralis.player.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.auralis.player.data.model.AudioDiagnostics
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.ConnectedAudioDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Isolated real-time telemetry bus read only inside leaf Canvas / Seekbar / Lyrics composables
 * so 60-144 Hz visual updates never trigger top-level Compose recompositions.
 */
class AudioTelemetryBus {
    val positionMs = AtomicLong(0L)
    val durationMs = AtomicLong(0L)
    @Volatile var spectrumBars = FloatArray(32)
    @Volatile var rmsLevel: Float = 0f
    @Volatile var beatEnergy: Float = 0f
    @Volatile var speakerRms: Float = 0f
    @Volatile var externalRms: Float = 0f
}

/**
 * Audiophile Dual-Deck, Dual-Output 32-bit Float PCM Audio Engine.
 * - True sample-accurate gapless playback & equal-power overlapping crossfade
 * - Wait-free epoch-safe SPSC ring buffers (zero seek deadlocks or stale audio bursts)
 * - Real 512-point Hann-windowed FFT & stereo RMS telemetry
 * - Safe thread teardown & AudioTrack lifecycle management
 */
class AuralisAudioEngine(
    private val context: Context,
    val telemetry: AudioTelemetryBus = AudioTelemetryBus()
) {
    companion object {
        private const val TAG = "AuralisAudioEngine"
        const val OUTPUT_SR = 48000
        private const val CHUNK_FRAMES = 512
        private const val RING_FLOATS = 65536
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private data class QueuedTrack(
        val uri: String,
        val durationMs: Long,
        val headers: Map<String, String>
    )

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val configRef = AtomicReference(AudioEngineConfig())
    private val running = AtomicBoolean(false)
    private val playing = AtomicBoolean(false)
    private val clickActive = AtomicBoolean(false)
    private val autoSyncRunning = AtomicBoolean(false)
    private val trackEpoch = AtomicLong(0L)
    private val seekTargetMs = AtomicLong(-1L)
    private val speakerFramesWritten = AtomicLong(0L)
    private val externalFramesWritten = AtomicLong(0L)

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _diagnostics = MutableStateFlow(AudioDiagnostics())
    val diagnostics: StateFlow<AudioDiagnostics> = _diagnostics.asStateFlow()

    private val _clickTestActive = MutableStateFlow(false)
    val clickTestActive: StateFlow<Boolean> = _clickTestActive.asStateFlow()

    private val _autoSyncStatus = MutableStateFlow("")
    val autoSyncStatus: StateFlow<String> = _autoSyncStatus.asStateFlow()

    @Volatile var onTrackTransitionedToNext: (() -> Unit)? = null
    @Volatile var onTrackEnded: (() -> Unit)? = null
    @Volatile var onPlaybackError: ((String) -> Unit)? = null

    private val speakerRing = SpscFloatRingBuffer(RING_FLOATS)
    private val externalRing = SpscFloatRingBuffer(RING_FLOATS)
    private val delayLine = DynamicDelayLine(OUTPUT_SR, maxDelayMs = 550)
    private val dsp = DspEngine(OUTPUT_SR)
    private val fft = RealFft512()
    private val fftWorkBars = FloatArray(32)

    private val trackLock = Any()
    private val deckLock = Any()
    private var speakerTrack: AudioTrack? = null
    private var externalTrack: AudioTrack? = null
    @Volatile private var builtinSpeakerDevice: AudioDeviceInfo? = null
    @Volatile private var externalDevice: AudioDeviceInfo? = null
    @Volatile private var externalHealthy: Boolean = true
    private var speakerWriter: Thread? = null
    private var externalWriter: Thread? = null
    private var mixerThread: Thread? = null

    private inner class DeckState(val name: String) {
        @Volatile var uri: String = ""
        @Volatile var headers: Map<String, String> = emptyMap()
        @Volatile var durationMs: Long = 0L
        @Volatile var active: Boolean = false
        @Volatile var eof: Boolean = false
        @Volatile var failed: Boolean = false
        @Volatile var decodedPosMs: Long = 0L
        @Volatile var sampleRate: Int = OUTPUT_SR
        @Volatile var channels: Int = 2
        @Volatile var epoch: Long = 0L
        val pcmRing = SpscFloatRingBuffer(32768)
        var worker: Thread? = null
    }

    private val deckA = DeckState("A")
    private val deckB = DeckState("B")
    @Volatile private var primaryIsA = true
    private val queuedNextRef = AtomicReference<QueuedTrack?>(null)
    @Volatile private var crossfadeProgress: Float = 0f
    @Volatile private var inTransition: Boolean = false
    @Volatile private var activeCrossfadeDurationSec: Int = 0
    @Volatile private var resumeOnFocus = false
    @Volatile private var focusDuckTarget = 1f
    private var focusDuckSmooth = 1f

    // Reusable mixer buffers
    private val bufA = FloatArray(CHUNK_FRAMES * 2)
    private val bufB = FloatArray(CHUNK_FRAMES * 2)
    private val mixBuf = FloatArray(CHUNK_FRAMES * 2)
    private val spkBuf = FloatArray(CHUNK_FRAMES * 2)
    private val extBuf = FloatArray(CHUNK_FRAMES * 2)
    private val spkDelayed = FloatArray(CHUNK_FRAMES * 2)
    private val timestamp = AudioTimestamp()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                focusDuckTarget = 1f
                if (resumeOnFocus) {
                    resumeOnFocus = false
                    play()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> focusDuckTarget = 0.25f
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing.get()) {
                resumeOnFocus = true
                pause(abandonFocus = false, keepResumeOnFocus = true)
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                if (playing.get()) pause(abandonFocus = true)
            }
        }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener(focusListener)
        .build()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevicesAndRoutes()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevicesAndRoutes()
        }
    }

    init {
        delayLine.setDelayMs(configRef.get().delayMs)
        runCatching {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        }.onFailure { Log.w(TAG, "registerAudioDeviceCallback failed", it) }
        refreshDevicesAndRoutes()
    }

    fun updateConfig(cfg: AudioEngineConfig) {
        val old = configRef.getAndSet(cfg)
        delayLine.setDelayMs(cfg.delayMs)
        if (old.dualOutputEnabled != cfg.dualOutputEnabled ||
            old.selectedExternalDeviceId != cfg.selectedExternalDeviceId
        ) {
            refreshDevicesAndRoutes()
            if (cfg.dualOutputEnabled) {
                delayLine.requestReset()
                externalRing.requestFlush()
                synchronized(trackLock) {
                    ensureTracksInitializedLocked()
                    flushTrackLocked(externalTrack, externalFramesWritten)
                    if (playing.get() && externalDevice != null) {
                        runCatching { externalTrack?.play() }
                        externalHealthy = true
                    }
                }
            } else {
                externalRing.requestFlush()
                synchronized(trackLock) {
                    runCatching { externalTrack?.pause() }
                    flushTrackLocked(externalTrack, externalFramesWritten)
                }
            }
        }
    }

    fun setNextQueuedTrack(uri: String?, durationMs: Long, headers: Map<String, String> = emptyMap()) {
        if (uri.isNullOrBlank()) {
            queuedNextRef.set(null)
        } else {
            queuedNextRef.set(QueuedTrack(uri, durationMs.coerceAtLeast(0L), headers))
        }
    }

    fun loadTrack(
        uri: String,
        durationMs: Long,
        autoPlay: Boolean = true,
        startMs: Long = 0L,
        headers: Map<String, String> = emptyMap()
    ) {
        if (clickActive.get()) stopClickTest(restore = false)
        val epoch = trackEpoch.incrementAndGet()
        val p: DeckState
        val s: DeckState
        synchronized(deckLock) {
            p = primaryDeck()
            s = secondaryDeck()
            s.active = false
            s.eof = false
            s.failed = false
            s.epoch = epoch
            s.uri = ""
            s.headers = emptyMap()
            s.worker?.interrupt()
            s.worker = null
            s.pcmRing.requestFlush()

            p.active = false
            p.eof = false
            p.failed = false
            p.epoch = epoch
            p.uri = uri
            p.headers = headers
            p.durationMs = durationMs.coerceAtLeast(0L)
            p.decodedPosMs = if (p.durationMs > 0L) startMs.coerceIn(0L, p.durationMs) else startMs.coerceAtLeast(0L)
            p.worker?.interrupt()
            p.worker = null
            p.pcmRing.requestFlush()
        }

        inTransition = false
        crossfadeProgress = 0f
        activeCrossfadeDurationSec = 0
        // startMs is passed directly into spawnDecoder, so do NOT trigger a duplicate seekTargetMs!
        seekTargetMs.set(-1L)

        telemetry.durationMs.set(p.durationMs)
        telemetry.positionMs.set(p.decodedPosMs)

        speakerRing.requestFlush()
        externalRing.requestFlush()
        delayLine.requestReset()
        dsp.reset()
        _diagnostics.update { it.copy(crossfadeActive = false) }

        synchronized(trackLock) {
            if (running.get()) {
                flushTrackLocked(speakerTrack, speakerFramesWritten)
                flushTrackLocked(externalTrack, externalFramesWritten)
            }
        }

        if (autoPlay) startEngineIfNeeded()
        spawnDecoder(p, p.decodedPosMs, epoch)
        if (autoPlay) play() else pause(abandonFocus = false)
    }

    fun seekTo(ms: Long) {
        val p: DeckState
        val clamped: Long
        var needRespawn = false
        val epoch: Long
        synchronized(deckLock) {
            p = primaryDeck()
            clamped = if (p.durationMs > 0L) ms.coerceIn(0L, p.durationMs) else ms.coerceAtLeast(0L)
            epoch = p.epoch
            p.decodedPosMs = clamped
            p.pcmRing.requestFlush()
            if (p.eof || !p.active || p.worker?.isAlive != true) {
                p.eof = false
                p.failed = false
                needRespawn = p.uri.isNotBlank()
            } else {
                seekTargetMs.set(clamped)
            }
            val s = secondaryDeck()
            s.active = false
            s.eof = false
            s.failed = false
            s.uri = ""
            s.worker?.interrupt()
            s.worker = null
            s.pcmRing.requestFlush()
        }

        telemetry.positionMs.set(clamped)
        inTransition = false
        crossfadeProgress = 0f
        activeCrossfadeDurationSec = 0
        speakerRing.requestFlush()
        externalRing.requestFlush()
        delayLine.requestReset()
        dsp.reset()
        _diagnostics.update { it.copy(crossfadeActive = false) }

        synchronized(trackLock) {
            val wasPlaying = playing.get()
            flushTrackLocked(speakerTrack, speakerFramesWritten)
            flushTrackLocked(externalTrack, externalFramesWritten)
            if (wasPlaying) {
                runCatching { speakerTrack?.play() }
                if (configRef.get().dualOutputEnabled && externalDevice != null) {
                    runCatching { externalTrack?.play() }
                }
            }
        }
        if (needRespawn) {
            seekTargetMs.set(-1L)
            spawnDecoder(p, clamped, epoch)
        }
    }

    fun play() {
        if (clickActive.get()) stopClickTest(restore = false)
        val focusRes = runCatching { audioManager.requestAudioFocus(focusRequest) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        when (focusRes) {
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                resumeOnFocus = true
                return
            }
            AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
                Log.w(TAG, "Audio focus denied; refusing to play")
                return
            }
        }
        focusDuckTarget = 1f
        resumeOnFocus = false
        startEngineIfNeeded()
        playing.set(true)
        _isPlaying.value = true
        synchronized(trackLock) {
            ensureTracksInitializedLocked()
            runCatching { speakerTrack?.play() }
            if (configRef.get().dualOutputEnabled && externalDevice != null) {
                runCatching { externalTrack?.play() }
                externalHealthy = true
            }
        }
    }

    fun pause(abandonFocus: Boolean = true, keepResumeOnFocus: Boolean = false) {
        if (!keepResumeOnFocus) resumeOnFocus = false
        playing.set(false)
        _isPlaying.value = false
        synchronized(trackLock) {
            runCatching { speakerTrack?.pause() }
            runCatching { externalTrack?.pause() }
        }
        if (abandonFocus) runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
    }

    /** Clean teardown when handing off playback to ExoPlayer so no focus/queued deck leaks. */
    fun resetForExternalPlayer() {
        resumeOnFocus = false
        queuedNextRef.set(null)
        inTransition = false
        crossfadeProgress = 0f
        synchronized(deckLock) {
            listOf(deckA, deckB).forEach { d ->
                d.active = false
                d.eof = false
                d.uri = ""
                d.worker?.interrupt()
                d.worker = null
                d.pcmRing.requestFlush()
            }
        }
        pause(abandonFocus = true)
        speakerRing.requestFlush()
        externalRing.requestFlush()
        synchronized(trackLock) {
            flushTrackLocked(speakerTrack, speakerFramesWritten)
            flushTrackLocked(externalTrack, externalFramesWritten)
        }
    }

    fun toggleClickTest() {
        if (clickActive.get()) stopClickTest(restore = true) else startClickTest()
    }

    private fun startClickTest() {
        if (autoSyncRunning.get()) return
        startEngineIfNeeded()
        clickActive.set(true)
        _clickTestActive.value = true
        speakerRing.requestFlush()
        externalRing.requestFlush()
        delayLine.requestReset()
        synchronized(trackLock) {
            ensureTracksInitializedLocked()
            flushTrackLocked(speakerTrack, speakerFramesWritten)
            flushTrackLocked(externalTrack, externalFramesWritten)
            runCatching { speakerTrack?.play() }
            if (externalDevice != null) runCatching { externalTrack?.play() }
        }
    }

    private fun stopClickTest(restore: Boolean) {
        clickActive.set(false)
        _clickTestActive.value = false
        speakerRing.requestFlush()
        externalRing.requestFlush()
        synchronized(trackLock) {
            flushTrackLocked(speakerTrack, speakerFramesWritten)
            flushTrackLocked(externalTrack, externalFramesWritten)
            if (!restore || !playing.get()) {
                runCatching { speakerTrack?.pause() }
                runCatching { externalTrack?.pause() }
            } else if (!configRef.get().dualOutputEnabled) {
                runCatching { externalTrack?.pause() }
            }
        }
        if (!restore) pause(abandonFocus = false)
    }

    /**
     * 1-Tap Microphone Auto-Sync: plays two crisp audible chirps (600 ms apart) —
     * first through Tablet Speaker, second through external audio — records mic input,
     * and computes millisecond compensation via normalized cross-correlation.
     */
    @SuppressLint("MissingPermission")
    suspend fun runMicAutoSync(onDelayMeasured: (Int) -> Unit) = withContext(Dispatchers.IO) {
        if (autoSyncRunning.getAndSet(true)) return@withContext
        if (clickActive.get()) stopClickTest(restore = false)

        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _autoSyncStatus.value = "Grant microphone permission first to measure delay."
            autoSyncRunning.set(false)
            return@withContext
        }
        if (externalDevice == null) {
            _autoSyncStatus.value = "Connect a Bluetooth speaker, soundbar, or USB output first."
            autoSyncRunning.set(false)
            return@withContext
        }

        val wasPlaying = playing.get()
        pause(abandonFocus = false)
        _autoSyncStatus.value = "Listening… keep device speakers & external output audible."

        val sr = OUTPUT_SR
        val chirp = BuiltInAudioSource.generateSyncChirp(sr, durationMs = 35)
        val totalSamples = sr * 2
        val recorded = FloatArray(totalSamples)
        var recorder: AudioRecord? = null
        var spkTest: AudioTrack? = null
        var btTest: AudioTrack? = null

        try {
            val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 4, 16384)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                _autoSyncStatus.value = "Could not open microphone."
                return@withContext
            }

            val chirpStereo = ShortArray(chirp.size * 2)
            for (i in chirp.indices) {
                val s = (chirp[i] * 28000f).toInt().coerceIn(-32767, 32767).toShort()
                chirpStereo[i * 2] = s
                chirpStereo[i * 2 + 1] = s
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(sr)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()

            spkTest = AudioTrack.Builder()
                .setAudioAttributes(attrs).setAudioFormat(fmt)
                .setBufferSizeInBytes(chirpStereo.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC).build()
            btTest = AudioTrack.Builder()
                .setAudioAttributes(attrs).setAudioFormat(fmt)
                .setBufferSizeInBytes(chirpStereo.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC).build()

            if (spkTest.state != AudioTrack.STATE_INITIALIZED || btTest.state != AudioTrack.STATE_INITIALIZED) {
                _autoSyncStatus.value = "Could not initialize calibration audio tracks."
                return@withContext
            }

            builtinSpeakerDevice?.let { spkTest.preferredDevice = it }
            externalDevice?.let { btTest.preferredDevice = it }
            val w1 = spkTest.write(chirpStereo, 0, chirpStereo.size)
            val w2 = btTest.write(chirpStereo, 0, chirpStereo.size)
            if (w1 < chirpStereo.size || w2 < chirpStereo.size) {
                _autoSyncStatus.value = "Calibration buffer write failed. Try again."
                return@withContext
            }

            recorder.startRecording()
            val shortChunk = ShortArray(1024)
            var written = 0
            val startNs = System.nanoTime()
            val timeoutNs = 4_500_000_000L
            var fired1 = false
            var fired2 = false
            val spkRef = spkTest
            val btRef = btTest

            // Dedicated chirp scheduler thread avoids blocking recorder.read() jitter
            val scheduler = Thread({
                try {
                    val wait1 = 150L - (System.nanoTime() - startNs) / 1_000_000L
                    if (wait1 > 0L) Thread.sleep(wait1)
                    fired1 = true
                    runCatching { spkRef.play() }
                    val wait2 = 750L - (System.nanoTime() - startNs) / 1_000_000L
                    if (wait2 > 0L) Thread.sleep(wait2)
                    fired2 = true
                    runCatching { btRef.play() }
                } catch (_: InterruptedException) {}
            }, "AuralisChirpSched").apply { start() }

            try {
                while (written < totalSamples && currentCoroutineContext().isActive) {
                    if (System.nanoTime() - startNs > timeoutNs) break
                    val read = recorder.read(shortChunk, 0, minOf(shortChunk.size, totalSamples - written))
                    if (read <= 0) {
                        Log.w(TAG, "AudioRecord.read returned $read during auto-sync")
                        break
                    }
                    for (i in 0 until read) recorded[written + i] = shortChunk[i] / 32768f
                    written += read
                }
            } finally {
                scheduler.interrupt()
                runCatching { scheduler.join(200) }
            }

            if (!fired1 || !fired2 || written < sr) {
                _autoSyncStatus.value = "Auto-Sync interrupted or mic unavailable."
                return@withContext
            }

            val est = BuiltInAudioSource.estimateDelayMsFromRecording(recorded, chirp, sr, nominalGapMs = 600)
            if (est != null) {
                val (ms, conf) = est
                val pct = (conf * 100).toInt()
                _autoSyncStatus.value = "Detected $ms ms delay ($pct% confidence) — applied!"
                withContext(Dispatchers.Main.immediate) {
                    onDelayMeasured(ms)
                }
            } else {
                _autoSyncStatus.value = "Could not detect both chirps clearly. Turn volume up slightly and retry."
            }
        } catch (e: Exception) {
            _autoSyncStatus.value = "Auto-Sync failed: ${e.localizedMessage ?: "unknown error"}"
        } finally {
            runCatching { spkTest?.release() }
            runCatching { btTest?.release() }
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            autoSyncRunning.set(false)
            if (wasPlaying) {
                withContext(Dispatchers.Main.immediate) { play() }
            }
        }
    }

    private fun primaryDeck(): DeckState = if (primaryIsA) deckA else deckB
    private fun secondaryDeck(): DeckState = if (primaryIsA) deckB else deckA

    private fun startEngineIfNeeded() {
        if (running.getAndSet(true)) return
        synchronized(trackLock) { ensureTracksInitializedLocked() }
        speakerWriter = Thread({ writerLoop(speakerRing, isSpeaker = true) }, "AuralisSpkWriter").apply { start() }
        externalWriter = Thread({ writerLoop(externalRing, isSpeaker = false) }, "AuralisExtWriter").apply { start() }
        mixerThread = Thread({ mixerLoop() }, "AuralisMixer").apply { start() }
    }

    private fun flushTrackLocked(track: AudioTrack?, framesWritten: AtomicLong) {
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) return
        val wasPlaying = track.playState == AudioTrack.PLAYSTATE_PLAYING
        runCatching {
            if (wasPlaying) track.pause()
            track.flush()
            framesWritten.set(0L)
        }
    }

    private fun buildFloatTrack(preferred: AudioDeviceInfo?): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SR,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(4096)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(OUTPUT_SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { track ->
                if (preferred != null) {
                    val ok = track.setPreferredDevice(preferred)
                    if (!ok) Log.w(TAG, "preferredDevice rejected for ${preferred.productName}")
                }
            }
    }

    private fun ensureTracksInitializedLocked() {
        val dual = configRef.get().dualOutputEnabled
        if (speakerTrack == null || speakerTrack?.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { speakerTrack?.release() }
            speakerFramesWritten.set(0L)
            speakerTrack = runCatching {
                buildFloatTrack(if (dual) builtinSpeakerDevice else null)
            }.onFailure { Log.e(TAG, "Failed creating speakerTrack", it) }.getOrNull()
        }
        if (externalTrack == null || externalTrack?.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { externalTrack?.release() }
            externalFramesWritten.set(0L)
            externalTrack = runCatching {
                buildFloatTrack(externalDevice)
            }.onFailure { Log.e(TAG, "Failed creating externalTrack", it) }.getOrNull()
            externalHealthy = externalTrack != null
        }
    }

    fun refreshDevicesAndRoutes() {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val connectedList = mutableListOf<ConnectedAudioDevice>()
        var spk: AudioDeviceInfo? = null
        val selectedId = configRef.get().selectedExternalDeviceId
        var wiredDetected = false

        for (d in devices) {
            val type = d.type
            val isBt = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            val isWired = type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_DEVICE
            val isSpk = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            if (isSpk && spk == null) spk = d
            if (isWired) wiredDetected = true

            if (isBt || isWired || isSpk) {
                val label = when {
                    isSpk -> "Speaker"
                    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
                    isWired -> if (type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE) "USB DAC" else "Wired IEM"
                    else -> "LE Audio"
                }
                val name = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: label
                connectedList.add(ConnectedAudioDevice(d.id, name, label, isBt, isWired, isSpk))
            }
        }

        val ext: AudioDeviceInfo? = devices.firstOrNull { it.id == selectedId && it.id != spk?.id }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: devices.firstOrNull { Build.VERSION.SDK_INT >= 31 && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER) }
            ?: devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }

        val prevExt = externalDevice
        builtinSpeakerDevice = spk
        externalDevice = ext

        val dual = configRef.get().dualOutputEnabled
        synchronized(trackLock) {
            if (dual) {
                spk?.let { speakerTrack?.preferredDevice = it }
            } else {
                speakerTrack?.preferredDevice = null
            }
            if (ext != null) {
                if (running.get()) ensureTracksInitializedLocked()
                externalTrack?.preferredDevice = ext
                if (dual && playing.get() && (prevExt == null || prevExt.id != ext.id)) {
                    externalRing.requestFlush()
                    flushTrackLocked(externalTrack, externalFramesWritten)
                    runCatching { externalTrack?.play() }
                    externalHealthy = true
                }
            } else {
                externalTrack?.preferredDevice = null
                runCatching { externalTrack?.pause() }
                externalRing.requestFlush()
            }
        }

        val extIsWireless = ext?.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= 31 && (ext?.type == AudioDeviceInfo.TYPE_BLE_HEADSET || ext?.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        val halWarn = if (wiredDetected && dual && !extIsWireless) {
            "On many Android devices, wired headphones + built-in speaker simultaneously are restricted by the hardware audio driver. Bluetooth + Speaker works seamlessly."
        } else null

        _diagnostics.update {
            it.copy(
                speakerRoutedName = spk?.productName?.toString()?.ifBlank { "Device Speaker" } ?: "Device Speaker",
                externalRoutedName = ext?.productName?.toString()?.ifBlank { "External Audio" } ?: "None",
                externalConnected = ext != null,
                halWarning = halWarn,
                connectedOutputs = connectedList
            )
        }
    }

    private fun writerLoop(ring: SpscFloatRingBuffer, isSpeaker: Boolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val scratch = FloatArray(CHUNK_FRAMES * 2)
        val framesCounter = if (isSpeaker) speakerFramesWritten else externalFramesWritten

        while (running.get()) {
            if (!playing.get() && !clickActive.get()) {
                ring.applyFlushIfRequested()
                try { Thread.sleep(12) } catch (_: InterruptedException) { break }
                continue
            }
            if (!isSpeaker && (!configRef.get().dualOutputEnabled || externalDevice == null) && !clickActive.get()) {
                ring.applyFlushIfRequested()
                try { Thread.sleep(20) } catch (_: InterruptedException) { break }
                continue
            }
            val read = ring.read(scratch, 0, scratch.size)
            if (read <= 0) {
                try { Thread.sleep(3) } catch (_: InterruptedException) { break }
                continue
            }
            val track = synchronized(trackLock) { if (isSpeaker) speakerTrack else externalTrack }
            if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                var offset = 0
                var failed = false
                while (offset < read && running.get()) {
                    val written = track.write(scratch, offset, read - offset, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) {
                        Log.w(TAG, "AudioTrack.write failed ($written) isSpeaker=$isSpeaker")
                        if (!isSpeaker) externalHealthy = false
                        if (written == AudioTrack.ERROR_DEAD_OBJECT) {
                            synchronized(trackLock) {
                                runCatching { track.release() }
                                if (isSpeaker) speakerTrack = null else externalTrack = null
                                ensureTracksInitializedLocked()
                                val rebuilt = if (isSpeaker) speakerTrack else externalTrack
                                if (playing.get()) runCatching { rebuilt?.play() }
                            }
                        }
                        failed = true
                        try { Thread.sleep(8) } catch (_: InterruptedException) { return }
                        break
                    }
                    offset += written
                    framesCounter.addAndGet((written / 2).toLong())
                    if (written == 0) {
                        try { Thread.sleep(2) } catch (_: InterruptedException) { return }
                        break
                    }
                }
                if (!failed && !isSpeaker) externalHealthy = true
                if (isSpeaker) {
                    val hwUnderruns = runCatching { track.underrunCount.toLong() }.getOrDefault(0L)
                    _diagnostics.update { if (it.underrunCount != hwUnderruns) it.copy(underrunCount = hwUnderruns) else it }
                }
            } else {
                try { Thread.sleep(8) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun mixerLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val clickWave = BuiltInAudioSource.generateTestClick(OUTPUT_SR, 18)
        val clickPeriod = OUTPUT_SR / 2
        var clickPhase = 0
        var telemetryTick = 0
        var diagTick = 0

        while (running.get()) {
            if (clickActive.get()) {
                val cfg = configRef.get()
                if (speakerRing.availableToWrite() < CHUNK_FRAMES * 2) {
                    try { Thread.sleep(4) } catch (_: InterruptedException) { break }
                    continue
                }
                val sG = if (cfg.speakerMuted) 0f else cfg.speakerVolume.coerceIn(0f, 1.5f)
                val eG = if (cfg.externalMuted) 0f else cfg.externalVolume.coerceIn(0f, 1.5f)
                for (f in 0 until CHUNK_FRAMES) {
                    val v = if (clickPhase < clickWave.size) clickWave[clickPhase] else 0f
                    val i = f shl 1
                    spkBuf[i] = v * sG; spkBuf[i + 1] = v * sG
                    extBuf[i] = v * eG; extBuf[i + 1] = v * eG
                    clickPhase = (clickPhase + 1) % clickPeriod
                }
                delayLine.process(spkBuf, spkDelayed, CHUNK_FRAMES)
                speakerRing.write(spkDelayed, 0, CHUNK_FRAMES * 2)
                if (externalDevice != null && externalRing.availableToWrite() >= CHUNK_FRAMES * 2) {
                    externalRing.write(extBuf, 0, CHUNK_FRAMES * 2)
                }
                continue
            } else {
                clickPhase = 0
            }

            if (!playing.get()) {
                try { Thread.sleep(14) } catch (_: InterruptedException) { break }
                continue
            }

            val cfg = configRef.get()
            if (speakerRing.availableToWrite() < CHUNK_FRAMES * 2) {
                try { Thread.sleep(3) } catch (_: InterruptedException) { break }
                continue
            }

            val primary: DeckState
            val secondary: DeckState
            synchronized(deckLock) {
                primary = primaryDeck()
                secondary = secondaryDeck()
            }

            // Trigger gapless/crossfade preload safely when approaching end of primary track
            val queued = queuedNextRef.get()
            val remMs = if (primary.durationMs > 0L) (primary.durationMs - primary.decodedPosMs).coerceAtLeast(0L) else Long.MAX_VALUE
            val cfMs = if (cfg.crossfadeSeconds > 0 && queued != null) cfg.crossfadeSeconds * 1000L else 0L
            val preloadThreshold = maxOf(cfMs + 2500L, 4500L)
            if (!secondary.active && queued != null && primary.durationMs > 2000L && remMs <= preloadThreshold &&
                (cfg.gaplessEnabled || cfg.crossfadeSeconds > 0)
            ) {
                synchronized(deckLock) {
                    if (!secondary.active && !secondary.failed) {
                        secondary.uri = queued.uri
                        secondary.headers = queued.headers
                        secondary.durationMs = queued.durationMs
                        secondary.eof = false
                        secondary.failed = false
                        secondary.decodedPosMs = 0L
                        secondary.epoch = primary.epoch
                        secondary.worker?.interrupt()
                        secondary.worker = null
                        secondary.pcmRing.requestFlush()
                        secondary.active = true
                        spawnDecoder(secondary, 0L, primary.epoch)
                    }
                }
            }

            // Start overlapping crossfade using estimated audible remaining time
            val estLat = estimateHardwareLatencyMs(cfg, updateDiag = false)
            val audibleRemMs = if (primary.durationMs > 0L) (remMs + estLat) else Long.MAX_VALUE
            if (cfMs > 0L && secondary.active && !secondary.failed && audibleRemMs <= cfMs && !inTransition) {
                inTransition = true
                crossfadeProgress = 0f
                activeCrossfadeDurationSec = cfg.crossfadeSeconds.coerceAtLeast(1)
                _diagnostics.update { it.copy(crossfadeActive = true) }
            }

            val readA = primary.pcmRing.read(bufA, 0, CHUNK_FRAMES * 2)
            if (readA <= 0) {
                if (primary.eof && speakerRing.availableToRead() < 2048) {
                    handleNaturalEnd(primary, secondary)
                } else {
                    try { Thread.sleep(4) } catch (_: InterruptedException) { break }
                }
                continue
            }

            val framesA = readA ushr 1
            if (inTransition && secondary.active && !secondary.failed) {
                val readB = secondary.pcmRing.read(bufB, 0, framesA * 2)
                if (readB <= 0 && !secondary.eof) {
                    // Hold fade gently while secondary decoder buffers initial frames
                    System.arraycopy(bufA, 0, mixBuf, 0, readA)
                } else {
                    val fadeSec = activeCrossfadeDurationSec.coerceAtLeast(1)
                    val stepPerFrame = 1.0f / (OUTPUT_SR * fadeSec).toFloat()
                    for (f in 0 until framesA) {
                        val p = crossfadeProgress.coerceIn(0f, 1f)
                        val gA = cos(p * Math.PI * 0.5).toFloat()
                        val gB = sin(p * Math.PI * 0.5).toFloat()
                        val idx = f shl 1
                        val bL = if (idx < readB) bufB[idx] else 0f
                        val bR = if (idx + 1 < readB) bufB[idx + 1] else 0f
                        mixBuf[idx] = bufA[idx] * gA + bL * gB
                        mixBuf[idx + 1] = bufA[idx + 1] * gA + bR * gB
                        crossfadeProgress = (crossfadeProgress + stepPerFrame).coerceAtMost(1f)
                    }
                    if (crossfadeProgress >= 0.999f) {
                        promoteSecondaryDeck()
                    }
                }
            } else {
                System.arraycopy(bufA, 0, mixBuf, 0, readA)
            }

            // Smooth ducking ramp (~30 ms per transition) to eliminate step clicks
            focusDuckSmooth += (focusDuckTarget - focusDuckSmooth) * 0.22f
            dsp.process(mixBuf, spkBuf, extBuf, framesA, cfg, masterGain = focusDuckSmooth)

            val floats = framesA shl 1
            if (cfg.dualOutputEnabled && externalDevice != null) {
                delayLine.process(spkBuf, spkDelayed, framesA)
                speakerRing.write(spkDelayed, 0, floats)
                // Never block primary tablet speaker if secondary Bluetooth device stalls!
                if (externalHealthy && externalRing.availableToWrite() >= floats) {
                    externalRing.write(extBuf, 0, floats)
                }
            } else {
                speakerRing.write(spkBuf, 0, floats)
            }

            diagTick++
            val hwLatencyMs = estimateHardwareLatencyMs(cfg, updateDiag = (diagTick % 10 == 0))
            val curPos = if (primary.durationMs > 0L) {
                (primary.decodedPosMs - hwLatencyMs).coerceIn(0L, primary.durationMs)
            } else (primary.decodedPosMs - hwLatencyMs).coerceAtLeast(0L)
            telemetry.positionMs.set(curPos)
            telemetry.durationMs.set(primary.durationMs)

            telemetryTick++
            if (telemetryTick % 2 == 0) {
                updateTelemetry(mixBuf, spkBuf, extBuf, framesA)
            }
        }
    }

    private fun handleNaturalEnd(primary: DeckState, secondary: DeckState) {
        val wantPromote = secondary.active && !secondary.failed && secondary.uri.isNotBlank() &&
            (inTransition || configRef.get().gaplessEnabled)
        if (wantPromote) {
            promoteSecondaryDeck()
        } else {
            val wasFailed = primary.failed
            primary.eof = false
            primary.active = false
            if (!wasFailed) {
                scope.launch(Dispatchers.Main) { onTrackEnded?.invoke() }
            }
        }
    }

    private fun promoteSecondaryDeck() {
        val nowPrimary: DeckState
        val promotedUri: String
        synchronized(deckLock) {
            val finished = primaryDeck()
            finished.active = false
            finished.uri = ""
            finished.headers = emptyMap()
            finished.worker?.interrupt()
            finished.worker = null
            finished.pcmRing.requestFlush()
            primaryIsA = !primaryIsA
            nowPrimary = primaryDeck()
            promotedUri = nowPrimary.uri
        }
        inTransition = false
        crossfadeProgress = 0f
        activeCrossfadeDurationSec = 0
        // Only clear queuedNextRef if it matches the URI we just promoted
        queuedNextRef.updateAndGet { cur -> if (cur?.uri == promotedUri) null else cur }
        telemetry.durationMs.set(nowPrimary.durationMs)
        telemetry.positionMs.set(nowPrimary.decodedPosMs)
        _diagnostics.update {
            it.copy(
                crossfadeActive = false,
                sourceSampleRateHz = nowPrimary.sampleRate,
                sourceChannels = nowPrimary.channels
            )
        }
        scope.launch(Dispatchers.Main) { onTrackTransitionedToNext?.invoke() }
    }

    private fun estimateHardwareLatencyMs(cfg: AudioEngineConfig, updateDiag: Boolean): Long {
        val ringFrames = speakerRing.availableToRead() / 2
        val delayFrames = if (cfg.dualOutputEnabled && externalDevice != null) {
            DynamicDelayLine.framesForMs(cfg.delayMs, OUTPUT_SR)
        } else 0
        var trackLat = 60L
        synchronized(trackLock) {
            val spk = speakerTrack
            if (spk != null && spk.state == AudioTrack.STATE_INITIALIZED) {
                runCatching {
                    val playedFrames = if (spk.getTimestamp(timestamp)) {
                        val dtNs = (System.nanoTime() - timestamp.nanoTime).coerceAtLeast(0L)
                        timestamp.framePosition + (dtNs * OUTPUT_SR / 1_000_000_000L)
                    } else {
                        spk.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    }
                    val written = speakerFramesWritten.get()
                    val est = ((written - playedFrames) * 1000L) / OUTPUT_SR
                    if (est in 10L..600L) trackLat = est
                }
            }
        }
        val pitchLat = if (abs(cfg.pitchSemitones) > 0.05f) 32L else 0L
        val total = ((ringFrames + delayFrames) * 1000L / OUTPUT_SR) + trackLat + pitchLat
        if (updateDiag) {
            _diagnostics.update {
                if (abs(it.estimatedLatencyMs - total.toInt()) > 4) it.copy(estimatedLatencyMs = total.toInt()) else it
            }
        }
        return total
    }

    private fun updateTelemetry(mix: FloatArray, spk: FloatArray, ext: FloatArray, frames: Int) {
        if (frames <= 0) return
        val totalSamples = frames shl 1
        var sumSq = 0f; var spkSq = 0f; var extSq = 0f
        var i = 0
        while (i < totalSamples) {
            val m = mix[i]; sumSq += m * m
            val sk = spk[i]; spkSq += sk * sk
            val ex = ext[i]; extSq += ex * ex
            i++
        }
        val inv = 1f / totalSamples.toFloat()
        val rms = sqrt(sumSq * inv).coerceIn(0f, 1f)
        telemetry.rmsLevel = rms
        telemetry.speakerRms = sqrt(spkSq * inv).coerceIn(0f, 1f)
        telemetry.externalRms = sqrt(extSq * inv).coerceIn(0f, 1f)
        telemetry.beatEnergy = telemetry.beatEnergy * 0.78f + rms * 0.22f

        // Real 512-point Hann-windowed FFT, swapped atomically for UI readers
        fft.computeBars32(mix, frames, fftWorkBars)
        telemetry.spectrumBars = fftWorkBars.copyOf()
    }

    private fun spawnDecoder(deck: DeckState, startMs: Long, epoch: Long) {
        val uri = deck.uri
        val headers = deck.headers
        if (uri.isBlank()) return
        val worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE)
            synchronized(deckLock) {
                if (deck.epoch != epoch || !running.get()) return@Thread
                deck.active = true
            }
            if (BuiltInAudioSource.isBuiltIn(uri)) {
                decodeBuiltIn(deck, uri, startMs, epoch)
            } else {
                decodeMediaCodec(deck, uri, headers, startMs, epoch)
            }
        }, "AuralisDec-${deck.name}")
        synchronized(deckLock) {
            deck.worker?.interrupt()
            deck.worker = worker
        }
        worker.start()
    }

    private fun decodeBuiltIn(deck: DeckState, uri: String, startMs: Long, epoch: Long) {
        val resampler = AntiAliasedResampler(OUTPUT_SR)
        val raw = FloatArray(CHUNK_FRAMES * 2)
        val res = FloatArray(CHUNK_FRAMES * 4)
        var cursor = (startMs * OUTPUT_SR) / 1000L
        val totalFrames = (deck.durationMs * OUTPUT_SR) / 1000L

        if (deck.epoch == epoch) {
            deck.sampleRate = OUTPUT_SR
            deck.channels = 2
            if (deck === primaryDeck()) {
                _diagnostics.update { it.copy(sourceSampleRateHz = OUTPUT_SR, sourceChannels = 2) }
            }
        }

        while (running.get() && deck.active && deck.epoch == epoch) {
            if (deck === primaryDeck()) {
                val s = seekTargetMs.getAndSet(-1L)
                if (s >= 0L) {
                    cursor = (s * OUTPUT_SR) / 1000L
                    resampler.reset()
                }
            }
            if (deck.pcmRing.availableToWrite() < CHUNK_FRAMES * 2) {
                try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                continue
            }
            BuiltInAudioSource.renderFrames(uri, cursor, raw, CHUNK_FRAMES, OUTPUT_SR)
            val speed = configRef.get().playbackSpeed.coerceIn(0.5f, 2.0f)
            val outF = resampler.resample(raw, CHUNK_FRAMES, OUTPUT_SR, 2, res, speed)
            var off = 0
            val totalFloats = outF * 2
            while (off < totalFloats && running.get() && deck.active && deck.epoch == epoch) {
                val w = deck.pcmRing.write(res, off, totalFloats - off)
                if (w == 0) try { Thread.sleep(3) } catch (_: InterruptedException) { return }
                off += w
            }
            cursor += CHUNK_FRAMES
            if (deck.epoch == epoch) {
                deck.decodedPosMs = if (deck.durationMs > 0L) {
                    ((cursor * 1000L) / OUTPUT_SR).coerceIn(0L, deck.durationMs)
                } else (cursor * 1000L) / OUTPUT_SR
            }
            if (totalFrames > 0L && cursor >= totalFrames) {
                if (deck.epoch == epoch) deck.eof = true
                break
            }
        }
    }

    private fun decodeMediaCodec(
        deck: DeckState,
        uriString: String,
        headers: Map<String, String>,
        startMs: Long,
        epoch: Long
    ) {
        val extractor = MediaExtractor()
        val resampler = AntiAliasedResampler(OUTPUT_SR)
        var codec: MediaCodec? = null
        try {
            when {
                uriString.startsWith("http://") || uriString.startsWith("https://") -> {
                    val reqHeaders = headers.ifEmpty { mapOf("User-Agent" to DEFAULT_UA) }
                    extractor.setDataSource(uriString, reqHeaders)
                }
                uriString.startsWith("file://") -> extractor.setDataSource(Uri.parse(uriString).path ?: uriString)
                uriString.startsWith("/") -> extractor.setDataSource(uriString)
                else -> extractor.setDataSource(context, Uri.parse(uriString), null)
            }

            var audioIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioIdx = i; fmt = f; break
                }
            }
            if (audioIdx < 0 || fmt == null) {
                if (deck.epoch == epoch) {
                    deck.failed = true
                    deck.eof = true
                    if (deck === primaryDeck()) {
                        scope.launch(Dispatchers.Main) { onPlaybackError?.invoke("No audio stream found in file") }
                    }
                }
                return
            }
            extractor.selectTrack(audioIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return
            var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else OUTPUT_SR
            var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else 2
            var enc = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT

            if (startMs > 0L) extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var floatScratch = FloatArray(16384)
            var resOut = FloatArray(32768)
            var frameAnchorMs = extractor.sampleTime.takeIf { it >= 0L }?.div(1000L) ?: startMs
            var decodedFramesTotal = 0L
            var consecutiveTryAgain = 0

            if (deck.epoch == epoch) {
                deck.sampleRate = sr
                deck.channels = ch
                if (deck === primaryDeck()) {
                    _diagnostics.update { it.copy(sourceSampleRateHz = sr, sourceChannels = ch) }
                }
            }

            while (running.get() && deck.active && deck.epoch == epoch && !outputDone) {
                if (deck === primaryDeck()) {
                    val seekMs = seekTargetMs.getAndSet(-1L)
                    if (seekMs >= 0L) {
                        extractor.seekTo(seekMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        resampler.reset()
                        frameAnchorMs = extractor.sampleTime.takeIf { it >= 0L }?.div(1000L) ?: seekMs
                        decodedFramesTotal = 0L
                        inputDone = false
                        outputDone = false
                        consecutiveTryAgain = 0
                    }
                }

                if (!playing.get()) {
                    try { Thread.sleep(16) } catch (_: InterruptedException) { break }
                    continue
                }

                if (deck.pcmRing.availableToWrite() < 4096) {
                    try { Thread.sleep(4) } catch (_: InterruptedException) { break }
                    continue
                }

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000L)
                    if (inIdx >= 0) {
                        val ib = codec.getInputBuffer(inIdx)
                        if (ib != null) {
                            val sz = extractor.readSampleData(ib, 0)
                            if (sz < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sz, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        consecutiveTryAgain++
                        if (consecutiveTryAgain > 800) {
                            Log.w(TAG, "Decoder stall timeout for $uriString")
                            break
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        consecutiveTryAgain = 0
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        if (deck.epoch == epoch) {
                            deck.sampleRate = sr
                            deck.channels = ch
                            if (deck === primaryDeck()) {
                                _diagnostics.update { it.copy(sourceSampleRateHz = sr, sourceChannels = ch) }
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        consecutiveTryAgain = 0
                        val ob = codec.getOutputBuffer(outIdx)
                        if (ob != null && info.size > 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            ob.order(ByteOrder.LITTLE_ENDIAN)

                            val neededFloats = when (enc) {
                                AudioFormat.ENCODING_PCM_8BIT -> info.size + 64
                                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> info.size / 4 + 64
                                else -> info.size / 2 + 64
                            }
                            if (floatScratch.size < neededFloats) floatScratch = FloatArray(neededFloats)
                            val decFrames = pcmToFloat(ob, info.size, enc, ch, floatScratch)

                            val neededOut = ((decFrames.toDouble() * OUTPUT_SR / sr.coerceAtLeast(8000)) * 2.2).toInt() * 2 + 128
                            if (resOut.size < neededOut) resOut = FloatArray(neededOut)
                            val speed = configRef.get().playbackSpeed.coerceIn(0.5f, 2.0f)
                            val outFrames = resampler.resample(floatScratch, decFrames, sr, ch, resOut, speed)

                            var off = 0
                            val totalFloats = outFrames * 2
                            while (off < totalFloats && running.get() && deck.active && deck.epoch == epoch) {
                                val w = deck.pcmRing.write(resOut, off, totalFloats - off)
                                if (w == 0) try { Thread.sleep(2) } catch (_: InterruptedException) { return }
                                off += w
                            }

                            decodedFramesTotal += decFrames
                            val ptsMs = info.presentationTimeUs / 1000L
                            val monoMs = frameAnchorMs + (decodedFramesTotal * 1000L) / sr.coerceAtLeast(8000)
                            if (deck.epoch == epoch) {
                                deck.decodedPosMs = if (ptsMs >= 0L && abs(ptsMs - monoMs) < 3000L) ptsMs else monoMs
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            if (outputDone && deck.epoch == epoch) {
                deck.eof = true
            }
        } catch (_: InterruptedException) {
            // Expected on skip/release
        } catch (e: Exception) {
            Log.e(TAG, "Decode failed for $uriString", e)
            if (deck.epoch == epoch) {
                deck.failed = true
                deck.eof = true
                if (deck === primaryDeck()) {
                    scope.launch(Dispatchers.Main) {
                        onPlaybackError?.invoke("Could not decode audio: ${e.localizedMessage ?: e.javaClass.simpleName}")
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun pcmToFloat(buf: java.nio.ByteBuffer, size: Int, enc: Int, ch: Int, dst: FloatArray): Int {
        return when (enc) {
            AudioFormat.ENCODING_PCM_8BIT -> {
                val n = minOf(size, dst.size)
                for (i in 0 until n) dst[i] = ((buf.get().toInt() and 0xFF) - 128) / 128f
                n / ch
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val n = minOf(size / 4, dst.size)
                buf.asFloatBuffer().get(dst, 0, n)
                n / ch
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val n = minOf(size / 3, dst.size)
                for (i in 0 until n) {
                    val b0 = buf.get().toInt() and 0xFF
                    val b1 = buf.get().toInt() and 0xFF
                    val b2 = buf.get().toInt()
                    dst[i] = ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                }
                n / ch
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val n = minOf(size / 4, dst.size)
                val ib = buf.asIntBuffer()
                for (i in 0 until n) dst[i] = ib.get(i) / 2147483648f
                n / ch
            }
            else -> {
                val n = minOf(size / 2, dst.size)
                val sb = buf.asShortBuffer()
                for (i in 0 until n) dst[i] = sb.get(i) / 32768f
                n / ch
            }
        }
    }

    fun release() {
        running.set(false)
        playing.set(false)
        onTrackTransitionedToNext = null
        onTrackEnded = null
        onPlaybackError = null
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }

        val threadsToJoin = synchronized(deckLock) {
            listOfNotNull(deckA.worker, deckB.worker, mixerThread, speakerWriter, externalWriter).also {
                deckA.active = false; deckB.active = false
                deckA.worker = null; deckB.worker = null
                mixerThread = null; speakerWriter = null; externalWriter = null
            }
        }
        threadsToJoin.forEach { it.interrupt() }
        threadsToJoin.forEach { runCatching { it.join(350) } }

        synchronized(trackLock) {
            runCatching { speakerTrack?.pause() }
            runCatching { externalTrack?.pause() }
            runCatching { speakerTrack?.release() }
            runCatching { externalTrack?.release() }
            speakerTrack = null
            externalTrack = null
        }
        scope.cancel()
    }
}
