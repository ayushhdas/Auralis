package com.auralis.player.audio

import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Built-in studio synthesized acoustic reference tracks (zero-allocation per-sample render)
 * plus precision click/chirp generators and normalized cross-correlation latency detection.
 */
object BuiltInAudioSource {
    const val SCHEME = "auralis://synth/"

    val REFERENCE_TRACKS: List<TrackItem> = listOf(
        TrackItem(
            id = "builtin_aurora_drift",
            title = "Midnight Aurora",
            artist = "Auralis Reference Studio",
            album = "Spatial Showcase",
            durationMs = 180_000L,
            contentUri = "${SCHEME}aurora",
            mimeType = "audio/x-pcm-float",
            sampleRateHz = 48000,
            bitrateKbps = 3072,
            source = TrackSource.BUILT_IN
        ),
        TrackItem(
            id = "builtin_pulse_check",
            title = "Velvet Sub & Pulse",
            artist = "Auralis Acoustic Lab",
            album = "Spatial Showcase",
            durationMs = 150_000L,
            contentUri = "${SCHEME}pulse",
            mimeType = "audio/x-pcm-float",
            sampleRateHz = 48000,
            bitrateKbps = 3072,
            source = TrackSource.BUILT_IN
        ),
        TrackItem(
            id = "builtin_stereo_orbit",
            title = "Glass Chamber (Stereo Check)",
            artist = "Auralis Acoustic Lab",
            album = "Spatial Showcase",
            durationMs = 120_000L,
            contentUri = "${SCHEME}chamber",
            mimeType = "audio/x-pcm-float",
            sampleRateHz = 48000,
            bitrateKbps = 3072,
            source = TrackSource.BUILT_IN
        )
    )

    private val AURORA_ROOTS = doubleArrayOf(110.0, 146.83, 130.81, 98.0) // Am - Dm - C - G
    private val CHAMBER_NOTES = doubleArrayOf(261.63, 329.63, 392.0, 523.25, 392.0, 329.63)

    fun isBuiltIn(uri: String): Boolean = uri.startsWith(SCHEME)

    fun renderFrames(uri: String, startFrame: Long, outStereo: FloatArray, frameCount: Int, sampleRate: Int = 48000) {
        if (sampleRate <= 0 || frameCount <= 0) return
        val kind = uri.removePrefix(SCHEME)
        val sr = sampleRate.toDouble()
        for (i in 0 until frameCount) {
            val t = ((startFrame + i).coerceAtLeast(0L)) / sr
            val idx = i shl 1
            when (kind) {
                "pulse" -> writePulse(t, outStereo, idx)
                "chamber" -> writeChamber(t, outStereo, idx)
                else -> writeAurora(t, outStereo, idx)
            }
        }
    }

    private fun smoothBarEnv(phaseInBar: Double): Double {
        val fadeIn = (phaseInBar / 0.04).coerceIn(0.0, 1.0)
        val fadeOut = ((1.0 - phaseInBar) / 0.06).coerceIn(0.0, 1.0)
        return fadeIn * fadeOut
    }

    private fun writeAurora(t: Double, out: FloatArray, idx: Int) {
        val bar = t / 4.0
        val chordIdx = bar.toInt() and 3
        val barPhase = bar - bar.toInt()
        val root = AURORA_ROOTS[chordIdx]
        val fifth = root * 1.4983
        val third = root * (if (chordIdx >= 2) 1.2599 else 1.1892)
        val padEnv = (0.72 + 0.28 * sin(2.0 * PI * 0.25 * t)) * smoothBarEnv(barPhase)
        val l = (sin(2.0 * PI * root * t) * 0.16 +
            sin(2.0 * PI * third * t + 0.3) * 0.10 +
            sin(2.0 * PI * fifth * 2.0 * t + sin(t * 0.7) * 0.4) * 0.06) * padEnv
        val r = (sin(2.0 * PI * root * t + 0.15) * 0.16 +
            sin(2.0 * PI * third * t * 1.002) * 0.10 +
            sin(2.0 * PI * fifth * 2.0 * t + 0.8) * 0.06) * padEnv
        out[idx] = l.toFloat()
        out[idx + 1] = r.toFloat()
    }

    private fun writePulse(t: Double, out: FloatArray, idx: Int) {
        val bpm = 104.0
        val beatSec = 60.0 / bpm
        val bt = t % beatSec
        val frac = bt / beatSec
        // Analytical phase integral of f(u) = 50 + 115 * exp(-32 * u / beatSec)
        val k = 32.0 / beatSec
        val kickPhase = 2.0 * PI * (50.0 * bt + (115.0 / k) * (1.0 - exp(-k * bt)))
        val kickAttack = (frac / 0.01).coerceIn(0.0, 1.0)
        val kick = sin(kickPhase) * exp(-frac * 8.5) * kickAttack * 0.36
        val hatFrac = ((t + beatSec * 0.5) % (beatSec * 0.5)) / (beatSec * 0.5)
        val hat = sin(2.0 * PI * 5400.0 * t) * exp(-hatFrac * 42.0) * 0.04
        val bassBar = t / 4.0
        val bassEnv = smoothBarEnv(bassBar - bassBar.toInt())
        val bassFreq = if ((bassBar.toInt() and 1) == 0) 55.0 else 65.41
        val bass = sin(2.0 * PI * bassFreq * t) * 0.14 * bassEnv
        val pad = sin(2.0 * PI * 220.0 * t + sin(t * 1.1) * 0.3) * 0.07
        out[idx] = (kick + bass + hat + pad).toFloat()
        out[idx + 1] = (kick + bass + hat * 0.7 + pad * 0.9 + sin(2.0 * PI * 330.0 * t) * 0.04).toFloat()
    }

    private fun writeChamber(t: Double, out: FloatArray, idx: Int) {
        val pan = sin(2.0 * PI * 0.35 * t)
        val step = t * 3.0
        val noteIdx = step.toInt() % CHAMBER_NOTES.size
        val frac = step - step.toInt()
        val arpNote = CHAMBER_NOTES[noteIdx]
        val attack = (frac / 0.02).coerceIn(0.0, 1.0)
        val pluck = (sin(2.0 * PI * arpNote * t) + 0.35 * sin(4.0 * PI * arpNote * t)) *
            exp(-frac * 6.5) * attack * 0.24
        val drone = sin(2.0 * PI * 130.81 * t) * 0.09
        out[idx] = (pluck * (0.5 - 0.45 * pan) + drone).toFloat()
        out[idx + 1] = (pluck * (0.5 + 0.45 * pan) + drone).toFloat()
    }

    /** Crisp 18 ms wooden metronome click with smooth tail fade for live delay tuning. */
    fun generateTestClick(sampleRate: Int = 48000, durationMs: Int = 18): FloatArray {
        if (sampleRate <= 0 || durationMs <= 0) return FloatArray(0)
        val n = ((sampleRate.toLong() * durationMs) / 1000L).toInt().coerceAtLeast(1)
        val tail = (n / 8).coerceAtLeast(1)
        return FloatArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val env = exp(-i.toDouble() / (n * 0.22))
            val fadeOut = if (i >= n - tail) 0.5 * (1.0 + cos(PI * (i - (n - tail)) / tail)) else 1.0
            ((sin(2.0 * PI * 1680.0 * t) * 0.65 + sin(2.0 * PI * 3360.0 * t) * 0.35) * env * fadeOut).toFloat()
        }
    }

    /** Dual chirp cross-correlation sweep (900 -> 3800 Hz) for 1-tap mic auto-sync. */
    fun generateSyncChirp(sampleRate: Int = 48000, durationMs: Int = 35): FloatArray {
        if (sampleRate <= 0 || durationMs <= 0) return FloatArray(0)
        val n = ((sampleRate.toLong() * durationMs) / 1000L).toInt().coerceAtLeast(1)
        val f0 = 900.0
        val f1 = 3800.0
        val dur = durationMs / 1000.0
        return FloatArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val phase = 2.0 * PI * (f0 * t + (f1 - f0) * t * t / (2.0 * dur))
            val window = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1).coerceAtLeast(1))
            (sin(phase) * window * 0.9).toFloat()
        }
    }

    /**
     * Normalized cross-correlation (NCC) detecting the lag (ms) between Speaker chirp and BT chirp.
     * Coarse stride-2 scan followed by full sample-rate (step=1) refinement around peaks.
     * Returns pair(measuredDelayMs, confidence 0..1) or null if signal/confidence is insufficient.
     */
    fun estimateDelayMsFromRecording(
        recording: FloatArray,
        chirp: FloatArray,
        sampleRate: Int = 48000,
        nominalGapMs: Int = 600
    ): Pair<Int, Float>? {
        if (chirp.isEmpty() || sampleRate <= 0 || recording.size < chirp.size + sampleRate / 2) return null
        var maxEnergy = 0f
        for (s in recording) if (abs(s) > maxEnergy) maxEnergy = abs(s)
        if (maxEnergy < 0.015f) return null

        val chirpNorm = sqrt(chirp.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-5f)

        fun nccAt(idx: Int): Float {
            if (idx < 0 || idx + chirp.size > recording.size) return 0f
            var dot = 0.0
            var winSq = 0.0
            for (j in chirp.indices) {
                val r = recording[idx + j].toDouble()
                dot += r * chirp[j].toDouble()
                winSq += r * r
            }
            val denom = chirpNorm * sqrt(winSq).toFloat()
            return if (denom > 1e-4f) (abs(dot).toFloat() / denom) else 0f
        }

        // Restrict peak1 strictly before nominalGapMs (earliest possible BT arrival)
        val maxFirst = ((sampleRate.toLong() * (nominalGapMs - 80).coerceAtLeast(150)) / 1000L)
            .toInt().coerceAtMost(recording.size - chirp.size)
        if (maxFirst <= 0) return null

        var peak1Idx = 0
        var peak1Val = 0f
        var idx = 0
        while (idx < maxFirst) {
            val s = nccAt(idx)
            if (s > peak1Val) {
                peak1Val = s
                peak1Idx = idx
            }
            idx += 2
        }
        // Refine peak1 at step=1
        for (k in (peak1Idx - 3).coerceAtLeast(0)..(peak1Idx + 3).coerceAtMost(maxFirst - 1)) {
            val s = nccAt(k)
            if (s > peak1Val) {
                peak1Val = s
                peak1Idx = k
            }
        }
        if (peak1Val < 0.16f) return null

        val minSecond = peak1Idx + (sampleRate.toLong() * (nominalGapMs - 40) / 1000L).toInt()
        val maxSecond = (peak1Idx + (sampleRate.toLong() * (nominalGapMs + 520) / 1000L).toInt())
            .coerceAtMost(recording.size - chirp.size)
        if (maxSecond <= minSecond) return null

        var peak2Idx = minSecond
        var peak2Val = 0f
        var sumScore = 0.0
        var countScore = 0
        idx = minSecond
        while (idx < maxSecond) {
            val s = nccAt(idx)
            sumScore += s
            countScore++
            if (s > peak2Val) {
                peak2Val = s
                peak2Idx = idx
            }
            idx += 2
        }
        for (k in (peak2Idx - 3).coerceAtLeast(minSecond)..(peak2Idx + 3).coerceAtMost(maxSecond - 1)) {
            val s = nccAt(k)
            if (s > peak2Val) {
                peak2Val = s
                peak2Idx = k
            }
        }
        if (peak2Val < 0.16f) return null

        val rawDeltaMs = (((peak2Idx - peak1Idx) * 1000.0 / sampleRate) - nominalGapMs).toInt()
        if (rawDeltaMs < -20 || rawDeltaMs > 520) return null
        val measuredMs = rawDeltaMs.coerceIn(0, 500)
        val avg = (if (countScore > 0) (sumScore / countScore).toFloat() else 0.01f).coerceAtLeast(1e-4f)
        val snrConf = (peak2Val / (avg * 6f)).coerceIn(0f, 1f)
        val conf = (peak2Val * 0.65f + snrConf * 0.35f).coerceIn(0f, 1f)
        return measuredMs to conf
    }
}
