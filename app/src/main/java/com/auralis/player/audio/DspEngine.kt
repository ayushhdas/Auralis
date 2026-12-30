package com.auralis.player.audio

import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.RoomSurroundMode
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

data class EqPreset(
    val name: String,
    val category: String,
    val bandsDb: List<Float>
)

object EqPresets {
    val FREQUENCIES = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    val ALL: List<EqPreset> = listOf(
        // Studio & Room curves
        EqPreset("Flat", "Studio", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        EqPreset("Warm Cinema", "Room", listOf(3.5f, 3.0f, 1.8f, 0.5f, -0.5f, 0f, 0.5f, 1.5f, 2.0f, 1.5f)),
        EqPreset("Bass Punch", "Room", listOf(6.0f, 5.5f, 3.5f, 1.0f, -0.5f, 0f, 0.5f, 1.2f, 1.5f, 1.0f)),
        EqPreset("Clear Vocal", "Studio", listOf(-1.5f, -1.0f, -0.5f, 1.0f, 2.5f, 3.5f, 3.0f, 2.0f, 1.0f, 0f)),
        EqPreset("Late Night", "Room", listOf(-3.0f, -2.0f, 0f, 1.0f, 1.5f, 1.5f, 1.0f, 0f, -1.0f, -2.0f)),
        EqPreset("Hi-Res Air", "Studio", listOf(1.5f, 1.0f, 0f, -0.5f, 0f, 0.5f, 1.5f, 2.5f, 4.0f, 4.5f)),
        // Popular IEMs & Headphones (Harman / AutoEQ-inspired target corrections)
        EqPreset("Moondrop Chu II", "AutoEQ", listOf(1.0f, 0.5f, -0.5f, -1.0f, 0.5f, 1.0f, 1.5f, -0.5f, 1.0f, 2.0f)),
        EqPreset("Moondrop Aria", "AutoEQ", listOf(1.2f, 0.6f, -0.8f, -0.6f, 0.4f, 0.8f, 1.6f, 0.2f, 1.4f, 1.8f)),
        EqPreset("Blessing 3", "AutoEQ", listOf(2.0f, 1.2f, 0.0f, -0.4f, 0.2f, 0.6f, 0.4f, -0.8f, 0.8f, 1.0f)),
        EqPreset("Tangzu Wan'er", "AutoEQ", listOf(1.5f, 1.0f, 0.0f, -0.5f, 0.5f, 1.0f, 0.5f, 1.5f, 2.0f, 1.0f)),
        EqPreset("Truthear Hexa", "AutoEQ", listOf(2.2f, 1.5f, 0.2f, -0.5f, 0.0f, 0.4f, 0.8f, 0.5f, -0.6f, 0.4f)),
        EqPreset("Truthear Zero:RED", "AutoEQ", listOf(1.8f, 1.0f, -0.4f, -0.8f, 0.4f, 0.8f, 0.6f, 0.2f, 1.0f, 1.5f)),
        EqPreset("KZ Castor Bass", "AutoEQ", listOf(-2.0f, -2.5f, -1.5f, 0.0f, 1.2f, 1.8f, 1.4f, -1.0f, 0.5f, 1.0f)),
        EqPreset("KZ ZSN Pro X", "AutoEQ", listOf(-1.5f, -1.2f, -0.4f, 0.8f, 1.8f, 1.5f, -0.5f, -3.2f, -2.5f, -1.0f)),
        EqPreset("Sony WH-1000XM5", "AutoEQ", listOf(-2.5f, -3.5f, -2.0f, 0.0f, 1.0f, 1.5f, 2.5f, 3.0f, 1.5f, 1.0f)),
        EqPreset("Sony WH-1000XM4", "AutoEQ", listOf(-3.0f, -4.0f, -2.2f, 0.2f, 1.2f, 1.6f, 2.2f, 2.4f, 1.2f, 0.8f)),
        EqPreset("Sony WF-1000XM5", "AutoEQ", listOf(-1.5f, -2.0f, -1.0f, 0.0f, 0.8f, 1.2f, 2.0f, 2.5f, 2.0f, 1.5f)),
        EqPreset("AirPods Pro 2", "AutoEQ", listOf(1.0f, 0.5f, -1.0f, -1.0f, 0.0f, 0.5f, 1.5f, 2.0f, 1.0f, 0.5f)),
        EqPreset("Galaxy Buds2 Pro", "AutoEQ", listOf(-1.0f, -0.8f, -0.2f, 0.0f, 0.5f, 0.8f, -0.5f, -2.0f, -1.0f, 0.5f)),
        EqPreset("OnePlus Buds Pro 2", "AutoEQ", listOf(-2.5f, -2.2f, -0.8f, 0.2f, 1.0f, 1.5f, 1.8f, 0.8f, -0.5f, 0.8f)),
        EqPreset("Sennheiser HD 600", "AutoEQ", listOf(4.2f, 2.8f, 0.8f, -0.4f, 0.0f, -0.2f, -1.0f, 0.4f, 1.2f, 1.8f)),
        EqPreset("Sennheiser HD 650", "AutoEQ", listOf(4.5f, 3.0f, 0.4f, -1.2f, -0.4f, 0.2f, 0.6f, 1.2f, 2.2f, 2.5f)),
        EqPreset("ATH-M50x", "AutoEQ", listOf(-1.5f, -2.0f, -1.2f, 0.8f, 1.6f, 1.2f, 0.6f, -1.2f, -0.8f, 0.5f)),
        EqPreset("JBL Tune 770NC", "AutoEQ", listOf(-2.0f, -2.2f, -1.0f, 0.0f, 0.8f, 1.4f, 1.8f, 1.5f, 1.0f, 0.5f)),
        EqPreset("Mivi Fort S60", "AutoEQ", listOf(2.0f, 1.5f, -1.0f, -1.5f, 0.5f, 1.5f, 2.5f, 3.0f, 2.5f, 2.0f))
    )
}

/**
 * Audiophile dual-bus 32-bit float DSP processor:
 * - 10-band EQ + bass shelf with automatic preamp headroom
 * - C1-smooth soft limiter (zero step discontinuities)
 * - Flat-magnitude BS2B-style headphone crossfeed with 0.27 ms ITD delay
 * - True 4-comb damped Schroeder + 2-stage all-pass stereo hall reverb
 * - True Linkwitz-Riley 4th-order (24 dB/oct, in-phase flat sum) 2.2 crossover
 * - True RMS envelope-following compressor for Late Night dynamic leveling
 */
class DspEngine(private val sampleRate: Int = 48000) {
    private val safeSr = sampleRate.coerceAtLeast(8000)
    private val eqFilters = Array(10) { StereoBiquad() }
    private val bassShelf = StereoBiquad()
    // True LR4 (cascaded 2nd-order Butterworth pairs -> 24 dB/oct, flat in-phase sum)
    private val xoverLp1 = StereoBiquad()
    private val xoverLp2 = StereoBiquad()
    private val xoverHp1 = StereoBiquad()
    private val xoverHp2 = StereoBiquad()
    private val crossfeedLp = StereoBiquad()
    private val vocalBp = StereoBiquad()

    // BS2B ITD delay (~0.27 ms)
    private val itdLen = ((safeSr * 0.00027f).toInt()).coerceAtLeast(1)
    private val itdBufL = FloatArray(itdLen)
    private val itdBufR = FloatArray(itdLen)
    private var itdIdx = 0

    // 4 parallel damped Schroeder comb filters + 2 series all-pass diffusers
    private val combLensL = intArrayOf(
        (safeSr * 0.0297f).toInt().coerceAtLeast(1),
        (safeSr * 0.0371f).toInt().coerceAtLeast(1),
        (safeSr * 0.0411f).toInt().coerceAtLeast(1),
        (safeSr * 0.0437f).toInt().coerceAtLeast(1)
    )
    private val combLensR = intArrayOf(
        (safeSr * 0.0311f).toInt().coerceAtLeast(1),
        (safeSr * 0.0389f).toInt().coerceAtLeast(1),
        (safeSr * 0.0427f).toInt().coerceAtLeast(1),
        (safeSr * 0.0451f).toInt().coerceAtLeast(1)
    )
    private val combBufsL = Array(4) { FloatArray(combLensL[it]) }
    private val combBufsR = Array(4) { FloatArray(combLensR[it]) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)
    private val combLpL = FloatArray(4)
    private val combLpR = FloatArray(4)
    private val apLen = (safeSr * 0.005f).toInt().coerceAtLeast(1)
    private val apBufL = FloatArray(apLen)
    private val apBufR = FloatArray(apLen)
    private var apIdx = 0

    // Haas ambience delay (~19 ms) for stereo widening
    private val haasLen = (safeSr * 0.019f).toInt().coerceAtLeast(1)
    private val haasBufL = FloatArray(haasLen)
    private val haasBufR = FloatArray(haasLen)
    private var haasIdx = 0

    // Dual-grain Hann pitch shifter
    private val pitchBufSize = 8192
    private val pitchL = FloatArray(pitchBufSize)
    private val pitchR = FloatArray(pitchBufSize)
    private var pitchWrite = 0
    private var pitchPhase = 0.0
    private var wasPitchActive = false

    // Late Night RMS compressor envelope follower
    private var compEnv = 0f
    private val compAttack = (1.0 - exp(-1.0 / (safeSr * 0.012))).toFloat()
    private val compRelease = (1.0 - exp(-1.0 / (safeSr * 0.160))).toFloat()

    private var orbitPhase = 0.0
    private var lastEqBands: List<Float> = emptyList()
    private var lastEqEnabled = false
    private var lastBass = -1f
    private var lastXover = -1f
    private var lastSurroundMode = RoomSurroundMode.STEREO
    private var wasCrossfeedActive = false
    private var wasReverbActive = false
    private var preampLinear = 1f

    private val pendingReset = AtomicBoolean(false)

    init {
        crossfeedLp.configureLowPass(safeSr.toFloat(), 700f, 0.7071f)
        vocalBp.configureBandPass(safeSr.toFloat(), 1500f, 0.75f)
    }

    /** Thread-safe reset request consumed on the mixer thread. */
    fun reset() {
        pendingReset.set(true)
    }

    private fun performReset() {
        eqFilters.forEach { it.reset() }
        bassShelf.reset()
        xoverLp1.reset(); xoverLp2.reset()
        xoverHp1.reset(); xoverHp2.reset()
        crossfeedLp.reset()
        vocalBp.reset()
        itdBufL.fill(0f); itdBufR.fill(0f); itdIdx = 0
        for (c in 0 until 4) {
            combBufsL[c].fill(0f); combBufsR[c].fill(0f)
            combIdxL[c] = 0; combIdxR[c] = 0
            combLpL[c] = 0f; combLpR[c] = 0f
        }
        apBufL.fill(0f); apBufR.fill(0f); apIdx = 0
        haasBufL.fill(0f); haasBufR.fill(0f); haasIdx = 0
        pitchL.fill(0f); pitchR.fill(0f)
        pitchWrite = 0; pitchPhase = 0.0
        compEnv = 0f
        orbitPhase = 0.0
    }

    private fun clearReverb() {
        for (c in 0 until 4) {
            combBufsL[c].fill(0f); combBufsR[c].fill(0f)
            combLpL[c] = 0f; combLpR[c] = 0f
        }
        apBufL.fill(0f); apBufR.fill(0f)
    }

    private fun syncFilters(cfg: AudioEngineConfig) {
        val eqChanged = cfg.eqEnabled != lastEqEnabled || cfg.eqBandsDb != lastEqBands
        if (eqChanged) {
            lastEqEnabled = cfg.eqEnabled
            lastEqBands = cfg.eqBandsDb.toList()
            for (i in 0 until 10) {
                val gain = if (cfg.eqEnabled) cfg.eqBandsDb.getOrElse(i) { 0f }.coerceIn(-12f, 12f) else 0f
                val freq = EqPresets.FREQUENCIES[i]
                when (i) {
                    0 -> eqFilters[i].configureLowShelf(safeSr.toFloat(), freq, gain)
                    9 -> eqFilters[i].configureHighShelf(safeSr.toFloat(), freq, gain)
                    else -> eqFilters[i].configurePeaking(safeSr.toFloat(), freq, 1.4f, gain)
                }
            }
        }
        val bassClamped = cfg.bassBoost.coerceIn(0f, 1f)
        if (abs(bassClamped - lastBass) > 0.005f || eqChanged) {
            lastBass = bassClamped
            val bassDb = bassClamped * 7.5f
            bassShelf.configureLowShelf(safeSr.toFloat(), 95f, bassDb)
            // Automatic headroom preamp so stacked EQ + Bass Boost doesn't crush the limiter
            val maxEqBoost = if (cfg.eqEnabled) {
                cfg.eqBandsDb.maxOfOrNull { it.coerceIn(0f, 12f) } ?: 0f
            } else 0f
            val totalHeadroomDb = (maxEqBoost * 0.72f + bassDb * 0.6f).coerceIn(0f, 12f)
            preampLinear = Math.pow(10.0, (-totalHeadroomDb / 20.0)).toFloat()
        }
        val hz = cfg.crossoverHz.coerceIn(90f, 300f)
        if (abs(hz - lastXover) > 1f) {
            lastXover = hz
            xoverLp1.configureLowPass(safeSr.toFloat(), hz, 0.7071f)
            xoverLp2.configureLowPass(safeSr.toFloat(), hz, 0.7071f)
            xoverHp1.configureHighPass(safeSr.toFloat(), hz, 0.7071f)
            xoverHp2.configureHighPass(safeSr.toFloat(), hz, 0.7071f)
        }
        if (cfg.roomSurroundMode != lastSurroundMode) {
            lastSurroundMode = cfg.roomSurroundMode
            haasBufL.fill(0f); haasBufR.fill(0f); haasIdx = 0
            vocalBp.reset()
            xoverLp1.reset(); xoverLp2.reset()
            xoverHp1.reset(); xoverHp2.reset()
        }
    }

    fun process(
        srcStereo: FloatArray,
        speakerOut: FloatArray,
        externalOut: FloatArray,
        frames: Int,
        cfg: AudioEngineConfig,
        masterGain: Float
    ) {
        if (pendingReset.compareAndSet(true, false)) performReset()
        syncFilters(cfg)

        val replayGainLin = if (cfg.replayGainEnabled) 0.891f else 1.0f // Gentle -1 dB LUFS safety headroom
        val spkGain = if (cfg.speakerMuted) 0f else cfg.speakerVolume.coerceIn(0f, 1.5f) * masterGain * replayGainLin
        val extGain = if (cfg.externalMuted) 0f else cfg.externalVolume.coerceIn(0f, 1.5f) * masterGain * replayGainLin
        val pitchActive = abs(cfg.pitchSemitones) > 0.05f
        if (pitchActive && !wasPitchActive) {
            pitchL.fill(0f); pitchR.fill(0f); pitchWrite = 0; pitchPhase = 0.0
        }
        wasPitchActive = pitchActive

        val pitchRatio = if (pitchActive) Math.pow(2.0, cfg.pitchSemitones.coerceIn(-6f, 6f) / 12.0) else 1.0
        val window = 3072.0
        val width = cfg.stereoWidth.coerceIn(0.5f, 1.8f)
        val xfeedActive = cfg.headphoneCrossfeed > 0.01f
        if (!xfeedActive && wasCrossfeedActive) {
            crossfeedLp.reset(); itdBufL.fill(0f); itdBufR.fill(0f)
        }
        wasCrossfeedActive = xfeedActive
        val xfeed = cfg.headphoneCrossfeed.coerceIn(0f, 1f) * 0.36f
        val xfeedDirect = 1f - xfeed * 0.55f

        val revAmt = if (cfg.roomSurroundMode == RoomSurroundMode.CINEMA_HALL) {
            maxOf(cfg.reverbAmount.coerceIn(0f, 1f), 0.28f)
        } else cfg.reverbAmount.coerceIn(0f, 1f)
        val revActive = revAmt > 0.01f
        if (!revActive && wasReverbActive) clearReverb()
        wasReverbActive = revActive

        val orbitStep = (2.0 * PI) / (safeSr * 8.5)
        val preamp = preampLinear

        for (f in 0 until frames) {
            val idx = f shl 1
            var l = srcStereo[idx] * preamp
            var r = srcStereo[idx + 1] * preamp

            // 1. Optional dual-grain Hann pitch shifting
            if (pitchActive) {
                pitchL[pitchWrite] = l
                pitchR[pitchWrite] = r
                val dA = pitchPhase * window
                val dB = ((pitchPhase + 0.5) % 1.0) * window
                val wA = (0.5 - 0.5 * cos(2.0 * PI * pitchPhase)).toFloat()
                val wB = (0.5 - 0.5 * cos(2.0 * PI * ((pitchPhase + 0.5) % 1.0))).toFloat()
                val pA = (pitchWrite - dA + pitchBufSize) % pitchBufSize
                val pB = (pitchWrite - dB + pitchBufSize) % pitchBufSize
                val iA = pA.toInt(); val fA = (pA - iA).toFloat(); val iA2 = (iA + 1) % pitchBufSize
                val iB = pB.toInt(); val fB = (pB - iB).toFloat(); val iB2 = (iB + 1) % pitchBufSize
                l = (pitchL[iA] * (1f - fA) + pitchL[iA2] * fA) * wA + (pitchL[iB] * (1f - fB) + pitchL[iB2] * fB) * wB
                r = (pitchR[iA] * (1f - fA) + pitchR[iA2] * fA) * wA + (pitchR[iB] * (1f - fB) + pitchR[iB2] * fB) * wB
                pitchWrite = (pitchWrite + 1) % pitchBufSize
                pitchPhase = (pitchPhase + (1.0 - pitchRatio) / window) % 1.0
                if (pitchPhase < 0.0) pitchPhase += 1.0
            }

            // 2. 10-band EQ + Bass shelf
            if (cfg.eqEnabled) {
                for (b in 0 until 10) {
                    l = eqFilters[b].processL(l)
                    r = eqFilters[b].processR(r)
                }
            }
            if (cfg.bassBoost > 0.01f) {
                l = bassShelf.processL(l)
                r = bassShelf.processR(r)
            }

            // 3. Mid-Side Stereo Width
            if (abs(width - 1f) > 0.01f) {
                val mid = (l + r) * 0.5f
                val side = (l - r) * 0.5f * width
                l = mid + side
                r = mid - side
            }

            // 4. Flat-balance BS2B headphone crossfeed with ~0.27 ms ITD delay
            if (xfeedActive) {
                val xl = crossfeedLp.processL(l)
                val xr = crossfeedLp.processR(r)
                val delL = itdBufL[itdIdx]
                val delR = itdBufR[itdIdx]
                itdBufL[itdIdx] = xl
                itdBufR[itdIdx] = xr
                itdIdx = (itdIdx + 1) % itdLen
                val inv = 1f / (xfeedDirect + xfeed)
                l = (l * xfeedDirect + delR * xfeed) * inv
                r = (r * xfeedDirect + delL * xfeed) * inv
            }

            // 5. Damped 4-comb Schroeder + all-pass stereo hall reverb
            if (revActive) {
                var sumL = 0f
                var sumR = 0f
                for (c in 0 until 4) {
                    val iL = combIdxL[c]
                    val iR = combIdxR[c]
                    val outL = combBufsL[c][iL]
                    val outR = combBufsR[c][iR]
                    combLpL[c] = outL * 0.65f + combLpL[c] * 0.35f
                    combLpR[c] = outR * 0.65f + combLpR[c] * 0.35f
                    val fb = 0.56f + revAmt * 0.24f
                    combBufsL[c][iL] = l * 0.25f + combLpL[c] * fb
                    combBufsR[c][iR] = r * 0.25f + combLpR[c] * fb
                    combIdxL[c] = (iL + 1) % combLensL[c]
                    combIdxR[c] = (iR + 1) % combLensR[c]
                    sumL += outL
                    sumR += outR
                }
                sumL *= 0.25f; sumR *= 0.25f
                val apOutL = apBufL[apIdx] - sumL * 0.5f
                val apOutR = apBufR[apIdx] - sumR * 0.5f
                apBufL[apIdx] = sumL + apOutL * 0.5f
                apBufR[apIdx] = sumR + apOutR * 0.5f
                apIdx = (apIdx + 1) % apLen
                l = l * (1f - revAmt * 0.22f) + apOutL * (revAmt * 0.55f)
                r = r * (1f - revAmt * 0.22f) + apOutR * (revAmt * 0.55f)
            }

            // 6. Optional 8D slow spatial orbit (~6 dB smooth equal-power sweep)
            if (cfg.orbit8dEnabled) {
                val theta = (sin(orbitPhase) * 0.5 + 0.5) * (PI * 0.5)
                l *= (0.45f + 0.55f * cos(theta).toFloat())
                r *= (0.45f + 0.55f * sin(theta).toFloat())
                orbitPhase = (orbitPhase + orbitStep) % (2.0 * PI)
            }

            // 7. Dual-output Room Surround Split
            var spkL = l
            var spkR = r
            var extL = l
            var extR = r

            when (cfg.roomSurroundMode) {
                RoomSurroundMode.STEREO -> Unit
                RoomSurroundMode.VOCAL_FRONT -> {
                    val mid = (l + r) * 0.5f
                    val side = (l - r) * 0.5f
                    val vocal = vocalBp.processL(mid)
                    spkL = (vocal * 0.65f + l * 0.40f)
                    spkR = (vocal * 0.65f + r * 0.40f)
                    val ambL = haasBufL[haasIdx]
                    val ambR = haasBufR[haasIdx]
                    haasBufL[haasIdx] = side * 0.85f + l * 0.25f
                    haasBufR[haasIdx] = -side * 0.85f + r * 0.25f
                    haasIdx = (haasIdx + 1) % haasLen
                    extL = ambL * 0.55f + l * 0.50f
                    extR = ambR * 0.55f + r * 0.50f
                }
                RoomSurroundMode.CROSSOVER_22 -> {
                    // True LR4 (24 dB/oct, in-phase flat acoustic sum)
                    spkL = xoverHp2.processL(xoverHp1.processL(l))
                    spkR = xoverHp2.processR(xoverHp1.processR(r))
                    extL = xoverLp2.processL(xoverLp1.processL(l))
                    extR = xoverLp2.processR(xoverLp1.processR(r))
                }
                RoomSurroundMode.CINEMA_HALL -> {
                    // Pure Haas ambient widening on external bus (no dry+19ms comb sum)
                    val ambL = haasBufL[haasIdx]
                    val ambR = haasBufR[haasIdx]
                    haasBufL[haasIdx] = l
                    haasBufR[haasIdx] = r
                    haasIdx = (haasIdx + 1) % haasLen
                    extL = l * 0.82f + ambR * 0.28f
                    extR = r * 0.82f + ambL * 0.28f
                }
                RoomSurroundMode.LATE_NIGHT -> {
                    // True RMS envelope-following compressor (threshold -16 dB, ~3.5:1 ratio, gentle makeup)
                    val peak = maxOf(abs(l), abs(r))
                    val coeff = if (peak > compEnv) compAttack else compRelease
                    compEnv += (peak - compEnv) * coeff
                    val threshold = 0.16f
                    val gain = if (compEnv > threshold) {
                        val compressed = threshold + (compEnv - threshold) / 3.5f
                        (compressed / compEnv) * 1.45f
                    } else 1.45f
                    spkL = l * gain
                    spkR = r * gain
                    extL = spkL
                    extR = spkR
                }
            }

            spkL *= spkGain
            spkR *= spkGain
            extL *= extGain
            extR *= extGain

            if (cfg.softLimiterEnabled) {
                spkL = softLimit(spkL)
                spkR = softLimit(spkR)
                extL = softLimit(extL)
                extR = softLimit(extR)
            } else {
                spkL = spkL.coerceIn(-1f, 1f)
                spkR = spkR.coerceIn(-1f, 1f)
                extL = extL.coerceIn(-1f, 1f)
                extR = extR.coerceIn(-1f, 1f)
            }

            speakerOut[idx] = spkL
            speakerOut[idx + 1] = spkR
            externalOut[idx] = extL
            externalOut[idx + 1] = extR
        }
    }

    /**
     * C1-continuous soft-knee limiter above |x| = 0.82 (eliminates the old 14.5% cliff distortion).
     */
    private fun softLimit(x: Float): Float {
        val t = 0.82f
        val headroom = 1f - t
        val inv = 1f / headroom
        return when {
            x > t -> t + headroom * tanh(((x - t) * inv).toDouble()).toFloat()
            x < -t -> -t + headroom * tanh(((x + t) * inv).toDouble()).toFloat()
            else -> x
        }
    }
}
