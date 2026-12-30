package com.auralis.player.audio

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Wait-free single-producer single-consumer circular float buffer.
 * Uses a monotonically advancing flushEpoch counter so ONLY the consumer thread mutates
 * readIdx while the producer thread can still write cleanly without dropping chunks.
 */
class SpscFloatRingBuffer(capacityFloats: Int) {
    private val capacity: Int = nextPowerOfTwo(capacityFloats.coerceIn(2048, 1 shl 22))
    private val mask: Int = capacity - 1
    private val data = FloatArray(capacity)

    @Volatile private var writeIdx: Long = 0L
    @Volatile private var readIdx: Long = 0L
    private val flushEpoch = AtomicInteger(0)
    @Volatile private var seenConsumerEpoch: Int = 0

    fun availableToRead(): Int {
        if (seenConsumerEpoch != flushEpoch.get()) return 0
        return (writeIdx - readIdx).toInt().coerceIn(0, capacity)
    }

    fun availableToWrite(): Int {
        if (seenConsumerEpoch != flushEpoch.get()) return capacity
        return (capacity - (writeIdx - readIdx).toInt()).coerceIn(0, capacity)
    }

    /** Safe from any thread; consumer drains up to current writeIdx on next read/apply. */
    fun requestFlush() {
        flushEpoch.incrementAndGet()
    }

    /** Consumer-side flush application. Must only be called from the single consumer thread. */
    fun applyFlushIfRequested(): Boolean {
        val targetEpoch = flushEpoch.get()
        if (seenConsumerEpoch == targetEpoch) return false
        readIdx = writeIdx
        seenConsumerEpoch = targetEpoch
        return true
    }

    /** Only safe when both producer and consumer threads are stopped/joined. */
    fun hardReset() {
        val e = flushEpoch.incrementAndGet()
        seenConsumerEpoch = e
        readIdx = 0L
        writeIdx = 0L
    }

    fun write(src: FloatArray, offset: Int, length: Int): Int {
        if (length <= 0) return 0
        val w = writeIdx
        val r = readIdx
        val free = (capacity - (w - r).toInt()).coerceIn(0, capacity)
        val count = min(length, free)
        if (count <= 0) return 0
        val start = (w and mask.toLong()).toInt()
        val first = min(count, capacity - start)
        System.arraycopy(src, offset, data, start, first)
        val second = count - first
        if (second > 0) System.arraycopy(src, offset + first, data, 0, second)
        writeIdx = w + count
        return count
    }

    fun read(dst: FloatArray, offset: Int, length: Int): Int {
        if (length <= 0) return 0
        if (applyFlushIfRequested()) return 0
        val r = readIdx
        val w = writeIdx
        val avail = (w - r).toInt().coerceIn(0, capacity)
        val count = min(length, avail)
        if (count <= 0) return 0
        val start = (r and mask.toLong()).toInt()
        val first = min(count, capacity - start)
        System.arraycopy(data, start, dst, offset, first)
        val second = count - first
        if (second > 0) System.arraycopy(data, 0, dst, offset + first, second)
        readIdx = r + count
        return count
    }

    companion object {
        private fun nextPowerOfTwo(v: Int): Int {
            var n = (v - 1).coerceAtLeast(1)
            n = n or (n shr 1)
            n = n or (n shr 2)
            n = n or (n shr 4)
            n = n or (n shr 8)
            n = n or (n shr 16)
            return n + 1
        }
    }
}

/**
 * Click-free stereo circular delay line with thread-safe target delay & reset flags
 * and smooth 14 ms linear crossfade between delay taps.
 */
class DynamicDelayLine(
    private val sampleRate: Int = 48000,
    private val maxDelayMs: Int = 550
) {
    private val safeSr = sampleRate.coerceAtLeast(8000)
    private val maxFrames = framesForMs(maxDelayMs.coerceAtLeast(1), safeSr) + 128
    private val capacity = maxFrames + 1024
    private val ringL = FloatArray(capacity)
    private val ringR = FloatArray(capacity)
    private val xfadeLen = ((safeSr.toLong() * 14L) / 1000L).toInt().coerceAtLeast(1)

    private val targetDelayFrames = AtomicInteger(0)
    private val pendingReset = AtomicBoolean(false)

    private var writePos = 0
    private var currentDelay = 0
    private var oldDelay = 0
    private var xfadeLeft = 0

    fun setDelayMs(ms: Int) {
        val target = framesForMs(ms.coerceIn(0, maxDelayMs), safeSr).coerceIn(0, maxFrames - 1)
        targetDelayFrames.set(target)
    }

    fun requestReset() {
        pendingReset.set(true)
    }

    fun reset() {
        pendingReset.set(true)
    }

    fun process(inStereo: FloatArray, outStereo: FloatArray, frames: Int) {
        if (pendingReset.compareAndSet(true, false)) {
            ringL.fill(0f)
            ringR.fill(0f)
            writePos = 0
            currentDelay = targetDelayFrames.get()
            oldDelay = currentDelay
            xfadeLeft = 0
        }

        val desired = targetDelayFrames.get()
        if (desired != currentDelay && xfadeLeft == 0) {
            oldDelay = currentDelay
            currentDelay = desired
            xfadeLeft = xfadeLen
        }

        val cap = capacity
        var w = writePos
        for (f in 0 until frames) {
            val idx = f shl 1
            ringL[w] = inStereo[idx]
            ringR[w] = inStereo[idx + 1]

            var rNew = w - currentDelay
            if (rNew < 0) rNew += cap

            if (xfadeLeft > 0) {
                var rOld = w - oldDelay
                if (rOld < 0) rOld += cap
                val alpha = 1f - (xfadeLeft.toFloat() / xfadeLen.toFloat())
                outStereo[idx] = ringL[rOld] * (1f - alpha) + ringL[rNew] * alpha
                outStereo[idx + 1] = ringR[rOld] * (1f - alpha) + ringR[rNew] * alpha
                xfadeLeft--
            } else {
                outStereo[idx] = ringL[rNew]
                outStereo[idx + 1] = ringR[rNew]
            }
            w++
            if (w >= cap) w = 0
        }
        writePos = w
    }

    companion object {
        fun framesForMs(ms: Int, sr: Int): Int = ((sr.toLong() * ms.toLong()) / 1000L).toInt()
    }
}

/**
 * High-precision Double-internal stereo RBJ Biquad filter (Transposed Direct Form II)
 * with denormal flushing and clean bypass resets to eliminate clicks.
 */
class StereoBiquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var z1L = 0.0
    private var z2L = 0.0
    private var z1R = 0.0
    private var z2R = 0.0
    private var isBypass = true

    fun reset() {
        z1L = 0.0; z2L = 0.0; z1R = 0.0; z2R = 0.0
    }

    fun configurePeaking(sr: Float, freqHz: Float, q: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            setBypass(); return
        }
        val safeSr = sr.coerceAtLeast(8000f)
        val a = Math.pow(10.0, gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(20f, safeSr * 0.45f) / safeSr
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.15f))
        val cosW = cos(w0)
        val norm = 1.0 / (1.0 + alpha / a)
        b0 = (1.0 + alpha * a) * norm
        b1 = (-2.0 * cosW) * norm
        b2 = (1.0 - alpha * a) * norm
        a1 = (-2.0 * cosW) * norm
        a2 = (1.0 - alpha / a) * norm
        isBypass = false
    }

    fun configureBandPass(sr: Float, centerHz: Float, q: Float = 0.85f) {
        val safeSr = sr.coerceAtLeast(8000f)
        val w0 = 2.0 * PI * centerHz.coerceIn(80f, safeSr * 0.42f) / safeSr
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.2f))
        val cosW = cos(w0)
        val norm = 1.0 / (1.0 + alpha)
        b0 = alpha * norm
        b1 = 0.0
        b2 = -alpha * norm
        a1 = (-2.0 * cosW) * norm
        a2 = (1.0 - alpha) * norm
        isBypass = false
    }

    fun configureLowShelf(sr: Float, freqHz: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            setBypass(); return
        }
        val safeSr = sr.coerceAtLeast(8000f)
        val a = Math.pow(10.0, gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(20f, safeSr * 0.45f) / safeSr
        val cosW = cos(w0)
        val sinW = sin(w0)
        val sqrtA = sqrt(a)
        val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0)
        val norm = 1.0 / ((a + 1.0) + (a - 1.0) * cosW + 2.0 * sqrtA * alpha)
        b0 = a * ((a + 1.0) - (a - 1.0) * cosW + 2.0 * sqrtA * alpha) * norm
        b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW) * norm
        b2 = a * ((a + 1.0) - (a - 1.0) * cosW - 2.0 * sqrtA * alpha) * norm
        a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW) * norm
        a2 = ((a + 1.0) + (a - 1.0) * cosW - 2.0 * sqrtA * alpha) * norm
        isBypass = false
    }

    fun configureHighShelf(sr: Float, freqHz: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            setBypass(); return
        }
        val safeSr = sr.coerceAtLeast(8000f)
        val a = Math.pow(10.0, gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz.coerceIn(20f, safeSr * 0.45f) / safeSr
        val cosW = cos(w0)
        val sinW = sin(w0)
        val sqrtA = sqrt(a)
        val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0)
        val norm = 1.0 / ((a + 1.0) - (a - 1.0) * cosW + 2.0 * sqrtA * alpha)
        b0 = a * ((a + 1.0) + (a - 1.0) * cosW + 2.0 * sqrtA * alpha) * norm
        b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW) * norm
        b2 = a * ((a + 1.0) + (a - 1.0) * cosW - 2.0 * sqrtA * alpha) * norm
        a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW) * norm
        a2 = ((a + 1.0) - (a - 1.0) * cosW - 2.0 * sqrtA * alpha) * norm
        isBypass = false
    }

    fun configureLowPass(sr: Float, cutoffHz: Float, q: Float = 0.7071f) {
        val safeSr = sr.coerceAtLeast(8000f)
        val w0 = 2.0 * PI * cutoffHz.coerceIn(20f, safeSr * 0.47f) / safeSr
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.1f))
        val norm = 1.0 / (1.0 + alpha)
        b0 = ((1.0 - cosW) * 0.5) * norm
        b1 = (1.0 - cosW) * norm
        b2 = ((1.0 - cosW) * 0.5) * norm
        a1 = (-2.0 * cosW) * norm
        a2 = (1.0 - alpha) * norm
        isBypass = false
    }

    fun configureHighPass(sr: Float, cutoffHz: Float, q: Float = 0.7071f) {
        val safeSr = sr.coerceAtLeast(8000f)
        val w0 = 2.0 * PI * cutoffHz.coerceIn(20f, safeSr * 0.47f) / safeSr
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.1f))
        val norm = 1.0 / (1.0 + alpha)
        b0 = ((1.0 + cosW) * 0.5) * norm
        b1 = -(1.0 + cosW) * norm
        b2 = ((1.0 + cosW) * 0.5) * norm
        a1 = (-2.0 * cosW) * norm
        a2 = (1.0 - alpha) * norm
        isBypass = false
    }

    fun setBypass() {
        if (!isBypass) {
            reset()
            isBypass = true
        }
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
    }

    fun processL(x: Float): Float {
        if (isBypass) return x
        val xd = x.toDouble()
        val y = b0 * xd + z1L
        var nz1 = b1 * xd - a1 * y + z2L
        var nz2 = b2 * xd - a2 * y
        if (abs(nz1) < 1e-18) nz1 = 0.0
        if (abs(nz2) < 1e-18) nz2 = 0.0
        z1L = nz1; z2L = nz2
        return y.toFloat()
    }

    fun processR(x: Float): Float {
        if (isBypass) return x
        val xd = x.toDouble()
        val y = b0 * xd + z1R
        var nz1 = b1 * xd - a1 * y + z2R
        var nz2 = b2 * xd - a2 * y
        if (abs(nz1) < 1e-18) nz1 = 0.0
        if (abs(nz2) < 1e-18) nz2 = 0.0
        z1R = nz1; z2R = nz2
        return y.toFloat()
    }
}

/**
 * Anti-aliased 4-point Catmull-Rom stereo PCM resampler with ITU-R BS.775 multi-channel
 * stereo downmixing, non-mutating scratch filtering, and exact input-frame accounting.
 */
class AntiAliasedResampler(private val outputRate: Int = 48000) {
    private val aaFilter1 = StereoBiquad()
    private val aaFilter2 = StereoBiquad()
    private var lastFilterRate = -1
    private var lastFilterSpeed = -1f
    private var aaActive = false
    private var stereoScratch = FloatArray(0)

    private var prevL2 = 0f; private var prevR2 = 0f
    private var prevL1 = 0f; private var prevR1 = 0f
    private var fracPos = 0.0

    fun reset() {
        prevL2 = 0f; prevR2 = 0f; prevL1 = 0f; prevR1 = 0f
        fracPos = 0.0
        aaFilter1.reset()
        aaFilter2.reset()
        aaActive = false
    }

    fun resample(
        input: FloatArray,
        inputFrames: Int,
        inputRate: Int,
        inputChannels: Int,
        outputStereo: FloatArray,
        speed: Float = 1.0f
    ): Int {
        if (inputFrames <= 0 || inputRate <= 0 || inputChannels <= 0) return 0
        val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
        val step = (inputRate.toDouble() / outputRate.toDouble()) * clampedSpeed.toDouble()
        val maxOut = outputStereo.size ushr 1
        if (maxOut <= 0) return 0

        // Fast exact pass-through when native stereo rate matches output
        if (inputRate == outputRate && clampedSpeed == 1.0f && inputChannels == 2 && fracPos == 0.0) {
            val frames = min(inputFrames, maxOut)
            System.arraycopy(input, 0, outputStereo, 0, frames shl 1)
            saveHistoryStereo(outputStereo, frames)
            aaActive = false
            return frames
        }

        // Convert to interleaved stereo scratch (properly downmixing 5.1/7.1 surround)
        val needed = inputFrames shl 1
        if (stereoScratch.size < needed) stereoScratch = FloatArray(needed)
        downmixToStereo(input, inputFrames, inputChannels, stereoScratch)

        // Pre-filter on scratch buffer when downsampling to prevent aliasing
        if (step > 1.02) {
            if (!aaActive || lastFilterRate != inputRate || abs(lastFilterSpeed - clampedSpeed) > 0.02f) {
                val cutoff = (outputRate * 0.44 / clampedSpeed).toFloat().coerceIn(4000f, inputRate * 0.46f)
                aaFilter1.configureLowPass(inputRate.toFloat(), cutoff, 0.5412f)
                aaFilter2.configureLowPass(inputRate.toFloat(), cutoff, 1.3065f)
                if (!aaActive || lastFilterRate != inputRate) {
                    aaFilter1.reset()
                    aaFilter2.reset()
                }
                lastFilterRate = inputRate
                lastFilterSpeed = clampedSpeed
                aaActive = true
            }
            for (f in 0 until inputFrames) {
                val base = f shl 1
                stereoScratch[base] = aaFilter2.processL(aaFilter1.processL(stereoScratch[base]))
                stereoScratch[base + 1] = aaFilter2.processR(aaFilter1.processR(stereoScratch[base + 1]))
            }
        } else {
            aaActive = false
        }

        var outF = 0
        var pos = fracPos
        while (pos < inputFrames.toDouble() && outF < maxOut) {
            val i = floor(pos).toInt()
            val t = (pos - i).toFloat()
            val l0 = sampleAtStereo(stereoScratch, inputFrames, i - 1, 0)
            val l1 = sampleAtStereo(stereoScratch, inputFrames, i, 0)
            val l2 = sampleAtStereo(stereoScratch, inputFrames, i + 1, 0)
            val l3 = sampleAtStereo(stereoScratch, inputFrames, i + 2, 0)

            val r0 = sampleAtStereo(stereoScratch, inputFrames, i - 1, 1)
            val r1 = sampleAtStereo(stereoScratch, inputFrames, i, 1)
            val r2 = sampleAtStereo(stereoScratch, inputFrames, i + 1, 1)
            val r3 = sampleAtStereo(stereoScratch, inputFrames, i + 2, 1)

            val o = outF shl 1
            outputStereo[o] = catmullRom(l0, l1, l2, l3, t)
            outputStereo[o + 1] = catmullRom(r0, r1, r2, r3, t)
            outF++
            pos += step
        }

        // Track actual consumed frames so unread samples aren't silently dropped
        val consumed = floor(pos).toInt().coerceIn(0, inputFrames)
        fracPos = (pos - consumed.toDouble()).coerceAtLeast(0.0)
        if (consumed > 0) saveHistoryStereo(stereoScratch, consumed)
        return outF
    }

    private fun downmixToStereo(input: FloatArray, frames: Int, ch: Int, out: FloatArray) {
        when (ch) {
            1 -> for (f in 0 until frames) {
                val s = input[f]
                val o = f shl 1
                out[o] = s; out[o + 1] = s
            }
            2 -> System.arraycopy(input, 0, out, 0, frames shl 1)
            else -> {
                // ITU-R BS.775 stereo downmix with gentle normalization to prevent clipping
                val cGain = 0.7071f
                val sGain = 0.7071f
                val norm = 0.72f
                for (f in 0 until frames) {
                    val b = f * ch
                    val fl = input[b]
                    val fr = input[b + 1]
                    val fc = if (ch >= 3) input[b + 2] else 0f
                    val sl = if (ch >= 5) input[b + 4] else 0f
                    val sr = if (ch >= 6) input[b + 5] else 0f
                    val bl = if (ch >= 7) input[b + 6] else 0f
                    val br = if (ch >= 8) input[b + 7] else 0f
                    val o = f shl 1
                    out[o] = (fl + fc * cGain + (sl + bl) * sGain) * norm
                    out[o + 1] = (fr + fc * cGain + (sr + br) * sGain) * norm
                }
            }
        }
    }

    private fun saveHistoryStereo(buf: FloatArray, frames: Int) {
        if (frames >= 2) {
            val i2 = (frames - 2) shl 1
            val i1 = (frames - 1) shl 1
            prevL2 = buf[i2]; prevR2 = buf[i2 + 1]
            prevL1 = buf[i1]; prevR1 = buf[i1 + 1]
        } else if (frames == 1) {
            prevL2 = prevL1; prevR2 = prevR1
            prevL1 = buf[0]; prevR1 = buf[1]
        }
    }

    private fun sampleAtStereo(buf: FloatArray, frames: Int, idx: Int, ch: Int): Float = when {
        idx == -2 -> if (ch == 0) prevL2 else prevR2
        idx == -1 -> if (ch == 0) prevL1 else prevR1
        idx < -2 -> if (ch == 0) prevL2 else prevR2
        idx >= frames -> buf[((frames - 1) shl 1) + ch]
        else -> buf[(idx shl 1) + ch]
    }

    private fun catmullRom(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3
        val a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
        val a2 = -0.5f * y0 + 0.5f * y2
        return ((a0 * t + a1) * t + a2) * t + y1
    }
}

/**
 * Lightweight zero-allocation 512-point radix-2 Cooley-Tukey FFT with Hann window
 * producing 32 log-spaced frequency magnitude bars from stereo-summed audio.
 */
class RealFft512 {
    private val n = 512
    private val real = FloatArray(n)
    private val imag = FloatArray(n)
    private val window = FloatArray(n) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))).toFloat() }
    private val bitRev = IntArray(n)
    private val barBins = IntArray(33)

    init {
        val logN = 9
        for (i in 0 until n) {
            var x = i
            var r = 0
            for (b in 0 until logN) {
                r = (r shl 1) or (x and 1)
                x = x ushr 1
            }
            bitRev[i] = r
        }
        // Log-spaced bin edges from ~45 Hz (bin 1) to ~18 kHz (bin 192)
        val minBin = 1.0
        val maxBin = 192.0
        for (b in 0..32) {
            val frac = b / 32.0
            val edge = (minBin * Math.pow(maxBin / minBin, frac)).toInt().coerceIn(1, n / 2)
            barBins[b] = edge
        }
        for (b in 1..32) {
            if (barBins[b] <= barBins[b - 1]) barBins[b] = (barBins[b - 1] + 1).coerceAtMost(n / 2)
        }
    }

    fun computeBars32(stereo: FloatArray, frames: Int, outBars: FloatArray) {
        if (frames <= 0) {
            for (i in outBars.indices) outBars[i] *= 0.85f
            return
        }
        val count = min(frames, n)
        for (i in 0 until n) {
            val dst = bitRev[i]
            val s = if (i < count) {
                val idx = i shl 1
                (stereo[idx] + stereo[idx + 1]) * 0.5f * window[i]
            } else 0f
            real[dst] = s
            imag[dst] = 0f
        }

        var size = 2
        while (size <= n) {
            val half = size ushr 1
            val angleStep = -2.0 * PI / size
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val ang = angleStep * k
                    val wr = cos(ang).toFloat()
                    val wi = sin(ang).toFloat()
                    val even = start + k
                    val odd = even + half
                    val tr = wr * real[odd] - wi * imag[odd]
                    val ti = wr * imag[odd] + wi * real[odd]
                    real[odd] = real[even] - tr
                    imag[odd] = imag[even] - ti
                    real[even] += tr
                    imag[even] += ti
                }
                start += size
            }
            size = size shl 1
        }

        val scale = 2.0f / n
        for (b in 0 until min(32, outBars.size)) {
            val from = barBins[b]
            val to = barBins[b + 1].coerceAtLeast(from + 1).coerceAtMost(n / 2)
            var peak = 0f
            for (bin in from until to) {
                val mag = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin]) * scale
                if (mag > peak) peak = mag
            }
            // Gentle psychoacoustic high-frequency tilt & perceptual dB-like curve
            val tilt = 1f + (b / 32f) * 1.4f
            val norm = sqrt((peak * tilt * 3.8f).coerceIn(0f, 1f))
            val prev = outBars[b]
            outBars[b] = if (norm > prev) prev * 0.25f + norm * 0.75f else prev * 0.80f + norm * 0.20f
        }
    }
}
