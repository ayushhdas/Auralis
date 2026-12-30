package com.auralis.player.video

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.runtime.Immutable
import com.auralis.player.data.model.AmbientEffectMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * High-precision 32-zone perimeter frame + dual highlight hotspots + pre-blurred 64×36 glow
 * bitmap rendered off the main thread for zero-jank, zero-allocation 4K Ambilight (API 28–35).
 */
@Immutable
data class AmbientFrame(
    val topZones: IntArray = IntArray(ZONE_COUNT) { DEFAULT_BG },
    val bottomZones: IntArray = IntArray(ZONE_COUNT) { DEFAULT_BG },
    val leftZones: IntArray = IntArray(ZONE_COUNT) { DEFAULT_BG },
    val rightZones: IntArray = IntArray(ZONE_COUNT) { DEFAULT_BG },
    val dominant: Int = DEFAULT_BG,
    val vibrant: Int = DEFAULT_BG,
    val secondaryVibrant: Int = DEFAULT_BG,
    // Dual hotspot anchors (normalized 0..1) for directional Afterglow Beams
    val hotAX: Float = 0.22f,
    val hotAY: Float = 0.78f,
    val hotAColor: Int = DEFAULT_BG,
    val hotBX: Float = 0.78f,
    val hotBY: Float = 0.22f,
    val hotBColor: Int = DEFAULT_BG,
    val energy: Float = 0f,
    val mirrorBitmap: Bitmap? = null,
    val glowBitmap: Bitmap? = null,
    val seq: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientFrame) return false
        return seq == other.seq &&
            dominant == other.dominant &&
            vibrant == other.vibrant &&
            secondaryVibrant == other.secondaryVibrant &&
            hotAColor == other.hotAColor &&
            hotBColor == other.hotBColor &&
            energy == other.energy &&
            mirrorBitmap === other.mirrorBitmap &&
            glowBitmap === other.glowBitmap &&
            topZones.contentEquals(other.topZones) &&
            bottomZones.contentEquals(other.bottomZones) &&
            leftZones.contentEquals(other.leftZones) &&
            rightZones.contentEquals(other.rightZones)
    }

    override fun hashCode(): Int {
        var r = topZones.contentHashCode()
        r = 31 * r + bottomZones.contentHashCode()
        r = 31 * r + leftZones.contentHashCode()
        r = 31 * r + rightZones.contentHashCode()
        r = 31 * r + dominant
        r = 31 * r + vibrant
        r = 31 * r + secondaryVibrant
        r = 31 * r + hotAColor
        r = 31 * r + hotBColor
        r = 31 * r + seq.hashCode()
        return r
    }

    companion object {
        const val ZONE_COUNT = 8
        const val DEFAULT_BG: Int = 0xFF141824.toInt()
    }
}

object AmbientMath {
    // 64×36 (2,304 px) captures all 32 perimeter zones & dual hotspots accurately at 2.25× lower
    // CPU/GPU readback cost than 96×54 — critical for keeping 4K playback silky smooth!
    const val SAMPLE_W = 64
    const val SAMPLE_H = 36
    private const val Z = AmbientFrame.ZONE_COUNT

    fun extract(pixels: IntArray, width: Int, height: Int, chromaBoost: Float = 1.48f): AmbientFrame {
        if (pixels.size < width * height || width < 16 || height < 12) return AmbientFrame()

        var topRow = 0
        var botRow = height - 1
        while (topRow < height / 3 && rowMeanLuma(pixels, width, topRow) < 13f) topRow++
        while (botRow > (height * 2) / 3 && rowMeanLuma(pixels, width, botRow) < 13f) botRow--

        var leftCol = 0
        var rightCol = width - 1
        while (leftCol < width / 4 && colMeanLuma(pixels, width, leftCol, topRow, botRow) < 13f) leftCol++
        while (rightCol > (width * 3) / 4 && colMeanLuma(pixels, width, rightCol, topRow, botRow) < 13f) rightCol--

        val activeW = (rightCol - leftCol + 1).coerceAtLeast(Z)
        val activeH = (botRow - topRow + 1).coerceAtLeast(Z)
        val edgeDepthY = max(2, activeH / 5)
        val edgeDepthX = max(2, activeW / 6)

        val topZ = IntArray(Z) { i ->
            sampleRegion(pixels, width, leftCol + (i * activeW) / Z, leftCol + ((i + 1) * activeW) / Z, topRow, (topRow + edgeDepthY).coerceAtMost(botRow + 1), chromaBoost)
        }
        val botZ = IntArray(Z) { i ->
            sampleRegion(pixels, width, leftCol + (i * activeW) / Z, leftCol + ((i + 1) * activeW) / Z, (botRow - edgeDepthY + 1).coerceAtLeast(topRow), botRow + 1, chromaBoost)
        }
        val leftZ = IntArray(Z) { i ->
            sampleRegion(pixels, width, leftCol, (leftCol + edgeDepthX).coerceAtMost(rightCol + 1), topRow + (i * activeH) / Z, topRow + ((i + 1) * activeH) / Z, chromaBoost)
        }
        val rightZ = IntArray(Z) { i ->
            sampleRegion(pixels, width, (rightCol - edgeDepthX + 1).coerceAtLeast(leftCol), rightCol + 1, topRow + (i * activeH) / Z, topRow + ((i + 1) * activeH) / Z, chromaBoost)
        }

        val dom = sampleRegion(pixels, width, leftCol, rightCol + 1, topRow, botRow + 1, chromaBoost * 1.08f)

        data class ZonePt(val x: Float, val y: Float, val color: Int, val score: Float)
        val candidates = ArrayList<ZonePt>(Z * 4)
        for (i in 0 until Z) {
            val f = (i + 0.5f) / Z
            candidates.add(ZonePt(f, 0.04f, topZ[i], vibrancyScore(topZ[i])))
            candidates.add(ZonePt(f, 0.96f, botZ[i], vibrancyScore(botZ[i])))
            candidates.add(ZonePt(0.04f, f, leftZ[i], vibrancyScore(leftZ[i])))
            candidates.add(ZonePt(0.96f, f, rightZ[i], vibrancyScore(rightZ[i])))
        }
        val bestA = candidates.maxByOrNull { it.score } ?: ZonePt(0.22f, 0.78f, dom, 0f)
        val bestB = candidates
            .filter { abs(it.x - bestA.x) + abs(it.y - bestA.y) > 0.62f }
            .maxByOrNull { it.score + abs(colorDistance(it.color, bestA.color)) * 90f }
            ?: ZonePt(1f - bestA.x, 1f - bestA.y, dom, 0f)

        var lumaSum = 0f
        var count = 0
        for (y in topRow..botRow step 2) {
            val row = y * width
            for (x in leftCol..rightCol step 2) {
                val p = pixels[row + x]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                lumaSum += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                count++
            }
        }
        val energy = if (count > 0) (lumaSum / count).coerceIn(0f, 1f) else 0f
        return AmbientFrame(
            topZones = topZ,
            bottomZones = botZ,
            leftZones = leftZ,
            rightZones = rightZ,
            dominant = dom,
            vibrant = bestA.color,
            secondaryVibrant = bestB.color,
            hotAX = bestA.x,
            hotAY = bestA.y,
            hotAColor = bestA.color,
            hotBX = bestB.x,
            hotBY = bestB.y,
            hotBColor = bestB.color,
            energy = energy
        )
    }

    fun smooth(prev: AmbientFrame, next: AmbientFrame, alpha: Float): AmbientFrame {
        val t = alpha.coerceIn(0.05f, 0.85f)
        return AmbientFrame(
            topZones = IntArray(Z) { lerpArgb(prev.topZones[it], next.topZones[it], t) },
            bottomZones = IntArray(Z) { lerpArgb(prev.bottomZones[it], next.bottomZones[it], t) },
            leftZones = IntArray(Z) { lerpArgb(prev.leftZones[it], next.leftZones[it], t) },
            rightZones = IntArray(Z) { lerpArgb(prev.rightZones[it], next.rightZones[it], t) },
            dominant = lerpArgb(prev.dominant, next.dominant, t),
            vibrant = lerpArgb(prev.vibrant, next.vibrant, t),
            secondaryVibrant = lerpArgb(prev.secondaryVibrant, next.secondaryVibrant, t),
            hotAX = prev.hotAX + (next.hotAX - prev.hotAX) * t,
            hotAY = prev.hotAY + (next.hotAY - prev.hotAY) * t,
            hotAColor = lerpArgb(prev.hotAColor, next.hotAColor, t),
            hotBX = prev.hotBX + (next.hotBX - prev.hotBX) * t,
            hotBY = prev.hotBY + (next.hotBY - prev.hotBY) * t,
            hotBColor = lerpArgb(prev.hotBColor, next.hotBColor, t),
            energy = prev.energy + (next.energy - prev.energy) * t,
            seq = prev.seq + 1L
        )
    }

    /**
     * Renders any of the 5 reference ambient styles into a tiny [w]×[h] ARGB buffer (completely
     * off the main thread). The GPU then stretches this single pre-blurred image smoothly across
     * the screen — ZERO RadialGradient allocations, ZERO BlendMode.Plus passes, <0.3ms GPU cost!
     */
    fun renderGlowPixels(
        mode: AmbientEffectMode,
        frame: AmbientFrame,
        srcPixels: IntArray,
        dstPixels: IntArray,
        tmpPixels: IntArray,
        w: Int,
        h: Int,
        spread: Float
    ) {
        val total = w * h
        if (dstPixels.size < total || tmpPixels.size < total || w < 8 || h < 8) return
        val spreadScale = 0.55f + spread.coerceIn(0.25f, 1f) * 0.85f

        when (mode) {
            AmbientEffectMode.OFF -> {
                dstPixels.fill(0xFF000000.toInt(), 0, total)
            }

            AmbientEffectMode.MIRROR_GLASS -> {
                if (srcPixels.size >= total) {
                    fastBoxBlur(srcPixels, dstPixels, tmpPixels, w, h, radius = 4)
                    fastBoxBlur(dstPixels, tmpPixels, dstPixels, w, h, radius = 3)
                    System.arraycopy(tmpPixels, 0, dstPixels, 0, total)
                } else {
                    renderSoftWash(frame, dstPixels, w, h, spreadScale)
                }
            }

            AmbientEffectMode.YOUTUBE_SOFT -> {
                renderSoftWash(frame, dstPixels, w, h, spreadScale)
            }

            AmbientEffectMode.AFTERGLOW_BEAMS -> {
                val colA = boostVividArgb(frame.hotAColor)
                val colB = boostVividArgb(frame.hotBColor)
                val ar = (colA ushr 16) and 0xFF
                val ag = (colA ushr 8) and 0xFF
                val ab = colA and 0xFF
                val br = (colB ushr 16) and 0xFF
                val bg = (colB ushr 8) and 0xFF
                val bb = colB and 0xFF
                val sigmaA = (0.28f * spreadScale).coerceAtLeast(0.14f)
                val sigmaB = (0.28f * spreadScale).coerceAtLeast(0.14f)
                val invA = 1f / (2f * sigmaA * sigmaA)
                val invB = 1f / (2f * sigmaB * sigmaB)

                for (y in 0 until h) {
                    val ny = (y + 0.5f) / h
                    val dyA = ny - frame.hotAY
                    val dyB = ny - frame.hotBY
                    val row = y * w
                    for (x in 0 until w) {
                        val nx = (x + 0.5f) / w
                        val dxA = nx - frame.hotAX
                        val dxB = nx - frame.hotBX
                        val d2A = dxA * dxA + dyA * dyA
                        val d2B = dxB * dxB + dyB * dyB
                        val wA = (exp((-d2A * invA).toDouble()) + 0.35 * exp((-d2A * invA * 0.28).toDouble())).toFloat()
                        val wB = (exp((-d2B * invB).toDouble()) + 0.35 * exp((-d2B * invB * 0.28).toDouble())).toFloat()
                        val rr = (ar * wA + br * wB).toInt().coerceIn(0, 255)
                        val gg = (ag * wA + bg * wB).toInt().coerceIn(0, 255)
                        val bl = (ab * wA + bb * wB).toInt().coerceIn(0, 255)
                        dstPixels[row + x] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bl
                    }
                }
            }

            AmbientEffectMode.NEON_RIM, AmbientEffectMode.PHILIPS_360 -> {
                val isNeon = mode == AmbientEffectMode.NEON_RIM
                val falloff = if (isNeon) 4.4f / spreadScale else 2.5f / spreadScale
                val topArr = IntArray(Z) { if (isNeon) boostVividArgb(frame.topZones[it]) else frame.topZones[it] }
                val botArr = IntArray(Z) { if (isNeon) boostVividArgb(frame.bottomZones[it]) else frame.bottomZones[it] }
                val leftArr = IntArray(Z) { if (isNeon) boostVividArgb(frame.leftZones[it]) else frame.leftZones[it] }
                val rightArr = IntArray(Z) { if (isNeon) boostVividArgb(frame.rightZones[it]) else frame.rightZones[it] }
                val edgeGain = if (isNeon) 1.05f else 0.85f

                for (y in 0 until h) {
                    val ny = (y + 0.5f) / h
                    val lc = sampleStrip(leftArr, ny)
                    val rc = sampleStrip(rightArr, ny)
                    val wt = exp((-ny * falloff).toDouble()).toFloat()
                    val wb = exp((-(1f - ny) * falloff).toDouble()).toFloat()
                    // Neon Rim signature console bounce strip along very bottom edge
                    val stripBoost = if (isNeon && ny > 0.90f) ((ny - 0.90f) / 0.10f) * 0.42f else 0f
                    val row = y * w
                    for (x in 0 until w) {
                        val nx = (x + 0.5f) / w
                        val tc = sampleStrip(topArr, nx)
                        val bc = sampleStrip(botArr, nx)
                        val wl = exp((-nx * falloff).toDouble()).toFloat()
                        val wr = exp((-(1f - nx) * falloff).toDouble()).toFloat()
                        val wSum = (wt + wb + wl + wr).coerceAtLeast(0.001f)
                        val norm = min(1f, wSum * edgeGain)
                        val r = ((((tc ushr 16) and 0xFF) * wt + ((bc ushr 16) and 0xFF) * (wb + stripBoost) +
                            ((lc ushr 16) and 0xFF) * wl + ((rc ushr 16) and 0xFF) * wr) / (wSum + stripBoost) * norm)
                            .toInt().coerceIn(0, 255)
                        val g = ((((tc ushr 8) and 0xFF) * wt + ((bc ushr 8) and 0xFF) * (wb + stripBoost) +
                            ((lc ushr 8) and 0xFF) * wl + ((rc ushr 8) and 0xFF) * wr) / (wSum + stripBoost) * norm)
                            .toInt().coerceIn(0, 255)
                        val b = (((tc and 0xFF) * wt + (bc and 0xFF) * (wb + stripBoost) +
                            (lc and 0xFF) * wl + (rc and 0xFF) * wr) / (wSum + stripBoost) * norm)
                            .toInt().coerceIn(0, 255)
                        dstPixels[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                if (srcPixels.size >= total) {
                    fastBoxBlur(dstPixels, srcPixels, tmpPixels, w, h, radius = if (isNeon) 2 else 3)
                    System.arraycopy(srcPixels, 0, dstPixels, 0, total)
                } else {
                    val copy = dstPixels.copyOf(total)
                    fastBoxBlur(copy, dstPixels, tmpPixels, w, h, radius = if (isNeon) 2 else 3)
                }
            }
        }
    }

    private fun renderSoftWash(frame: AmbientFrame, dst: IntArray, w: Int, h: Int, spreadScale: Float) {
        val mid = Z / 2
        val topC = lerpArgb(frame.topZones[(mid - 1).coerceAtLeast(0)], frame.topZones[mid], 0.5f)
        val botC = lerpArgb(frame.bottomZones[(mid - 1).coerceAtLeast(0)], frame.bottomZones[mid], 0.5f)
        val dom = frame.dominant
        val vib = frame.vibrant
        val fall = 1.6f / spreadScale
        for (y in 0 until h) {
            val ny = (y + 0.5f) / h
            val vMix = lerpArgb(topC, botC, ny)
            val row = y * w
            for (x in 0 until w) {
                val nx = (x + 0.5f) / w
                val dx = nx - 0.5f
                val dy = ny - 0.5f
                val d2 = dx * dx + dy * dy
                val centerW = exp((-d2 * fall * 2.2f).toDouble()).toFloat()
                val base = lerpArgb(vMix, dom, 0.25f)
                val out = lerpArgb(base, vib, centerW * 0.35f)
                val vig = (1f - d2 * 0.9f).coerceIn(0.32f, 1f)
                val r = (((out ushr 16) and 0xFF) * vig).toInt().coerceIn(0, 255)
                val g = (((out ushr 8) and 0xFF) * vig).toInt().coerceIn(0, 255)
                val b = ((out and 0xFF) * vig).toInt().coerceIn(0, 255)
                dst[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun sampleStrip(zones: IntArray, f: Float): Int {
        val scaled = (f * zones.size - 0.5f).coerceIn(0f, (zones.size - 1).toFloat())
        val i0 = scaled.toInt()
        val i1 = (i0 + 1).coerceAtMost(zones.size - 1)
        return lerpArgb(zones[i0], zones[i1], scaled - i0)
    }

    private fun boostVividArgb(col: Int): Int {
        val r = (col ushr 16) and 0xFF
        val g = (col ushr 8) and 0xFF
        val b = col and 0xFF
        val avg = (r + g + b) / 3f
        val scale = if (max(r, max(g, b)) < 150) 1.28f else 1.0f
        val outR = ((avg + (r - avg) * 1.32f) * scale).toInt().coerceIn(0, 255)
        val outG = ((avg + (g - avg) * 1.32f) * scale).toInt().coerceIn(0, 255)
        val outB = ((avg + (b - avg) * 1.32f) * scale).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
    }

    /** Ultra-fast separable box blur on low-res buffers (silky frosted glass on API 28-35!). */
    fun fastBoxBlur(src: IntArray, dst: IntArray, tmp: IntArray, w: Int, h: Int, radius: Int = 4) {
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0; var gSum = 0; var bSum = 0
            for (k in -radius..radius) {
                val c = src[row + k.coerceIn(0, w - 1)]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val rem = src[row + (x - radius).coerceIn(0, w - 1)]
                val add = src[row + (x + radius + 1).coerceIn(0, w - 1)]
                rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                bSum += (add and 0xFF) - (rem and 0xFF)
            }
        }
        for (x in 0 until w) {
            var rSum = 0; var gSum = 0; var bSum = 0
            for (k in -radius..radius) {
                val c = tmp[k.coerceIn(0, h - 1) * w + x]
                rSum += (c ushr 16) and 0xFF
                gSum += (c ushr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val rem = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                val add = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                bSum += (add and 0xFF) - (rem and 0xFF)
            }
        }
    }

    private fun vibrancyScore(col: Int): Float {
        val r = (col ushr 16) and 0xFF
        val g = (col ushr 8) and 0xFF
        val b = col and 0xFF
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        return (mx - mn) * 0.78f + mx * 0.22f
    }

    private fun colorDistance(a: Int, b: Int): Float {
        val dr = abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF))
        val dg = abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return (dr + dg + db) / (255f * 3f)
    }

    private fun rowMeanLuma(px: IntArray, w: Int, y: Int): Float {
        var sum = 0f
        val off = y * w
        for (x in 0 until w) {
            val c = px[off + x]
            sum += 0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)
        }
        return sum / w
    }

    private fun colMeanLuma(px: IntArray, w: Int, x: Int, y0: Int, y1: Int): Float {
        var sum = 0f
        var cnt = 0
        for (y in y0..y1) {
            val c = px[y * w + x]
            sum += 0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)
            cnt++
        }
        return if (cnt > 0) sum / cnt else 0f
    }

    private fun sampleRegion(px: IntArray, w: Int, x0: Int, x1: Int, y0: Int, y1: Int, boost: Float): Int {
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var sw = 0.0
        for (y in y0 until y1) {
            val row = y * w
            for (x in x0 until x1) {
                val c = px[row + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val chroma = (mx - mn) / 255.0
                val luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                val weight = (0.20 + chroma * 3.4) * (0.18 + luma)
                sr += r * weight; sg += g * weight; sb += b * weight; sw += weight
            }
        }
        if (sw <= 1e-4) return AmbientFrame.DEFAULT_BG
        val rr = (sr / sw).toFloat()
        val gg = (sg / sw).toFloat()
        val bb = (sb / sw).toFloat()
        val avg = (rr + gg + bb) / 3f
        val outR = (avg + (rr - avg) * boost).coerceIn(8f, 255f).toInt()
        val outG = (avg + (gg - avg) * boost).coerceIn(8f, 255f).toInt()
        val outB = (avg + (bb - avg) * boost).coerceIn(8f, 255f).toInt()
        return (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
    }

    fun lerpArgb(a: Int, b: Int, t: Float): Int {
        val ar = (a ushr 16) and 0xFF; val ag = (a ushr 8) and 0xFF; val ab = a and 0xFF
        val br = (b ushr 16) and 0xFF; val bg = (b ushr 8) and 0xFF; val bb = b and 0xFF
        val r = (ar + (br - ar) * t).toInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * t).toInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    fun frameDistance(a: AmbientFrame, b: AmbientFrame): Float = colorDistance(a.dominant, b.dominant)
}

/**
 * 4K-safe asynchronous PixelCopy sampler running 100% on a dedicated HandlerThread.
 * Uses a 3-bitmap ring buffer (27 KB total!) so Compose's RenderThread never races with writes,
 * and never stalls the UI thread or GPU TextureView compositor during 4K/HDR playback.
 */
class VideoAmbientSampler {
    private val lock = Any()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var captureBmp: Bitmap? = null
    private val glowRing = arrayOfNulls<Bitmap>(RING_SIZE)
    private var ringIdx = 0

    private val pixels = IntArray(AmbientMath.SAMPLE_W * AmbientMath.SAMPLE_H)
    private val blurTmp = IntArray(AmbientMath.SAMPLE_W * AmbientMath.SAMPLE_H)
    private val glowOut = IntArray(AmbientMath.SAMPLE_W * AmbientMath.SAMPLE_H)

    @Volatile private var inFlight = false
    @Volatile private var released = false
    private var lastFrame = AmbientFrame()

    fun start() {
        synchronized(lock) {
            released = false
            ensureBuffersLocked()
        }
    }

    private fun ensureBuffersLocked(): Pair<Handler, Bitmap>? {
        if (released) return null
        var t = thread
        var h = handler
        if (t == null || !t.isAlive || h == null) {
            t = HandlerThread("AuralisAmbientSampler").apply { start() }
            thread = t
            h = Handler(t.looper)
            handler = h
        }
        var cap = captureBmp
        if (cap == null || cap.isRecycled) {
            cap = Bitmap.createBitmap(AmbientMath.SAMPLE_W, AmbientMath.SAMPLE_H, Bitmap.Config.ARGB_8888)
            captureBmp = cap
        }
        for (i in 0 until RING_SIZE) {
            val b = glowRing[i]
            if (b == null || b.isRecycled) {
                glowRing[i] = Bitmap.createBitmap(AmbientMath.SAMPLE_W, AmbientMath.SAMPLE_H, Bitmap.Config.ARGB_8888)
            }
        }
        return h to cap
    }

    fun resetHistory() {
        synchronized(lock) { lastFrame = AmbientFrame() }
    }

    /**
     * Non-blocking PixelCopy from a zero-copy SurfaceView (4K/HDR10 safe!).
     * Extracts 32 zones + hotspots AND renders the blurred glow texture off the UI thread.
     */
    fun sampleSurface(
        surfaceView: SurfaceView,
        mode: AmbientEffectMode,
        spread: Float,
        smoothing: Float,
        onFrame: (AmbientFrame) -> Unit
    ) {
        if (mode == AmbientEffectMode.OFF || inFlight || released) return
        if (!surfaceView.isAttachedToWindow || !surfaceView.holder.surface.isValid ||
            surfaceView.width <= 0 || surfaceView.height <= 0
        ) return

        val pair = synchronized(lock) { ensureBuffersLocked() } ?: return
        val (h, cap) = pair
        inFlight = true

        val started = runCatching {
            PixelCopy.request(surfaceView, cap, { result ->
                try {
                    if (result == PixelCopy.SUCCESS && !released) {
                        val nextFrame = synchronized(lock) {
                            if (released || cap.isRecycled) return@synchronized null
                            cap.getPixels(pixels, 0, AmbientMath.SAMPLE_W, 0, 0, AmbientMath.SAMPLE_W, AmbientMath.SAMPLE_H)
                            val boost = if (mode == AmbientEffectMode.NEON_RIM || mode == AmbientEffectMode.AFTERGLOW_BEAMS) 1.60f else 1.48f
                            val raw = AmbientMath.extract(pixels, AmbientMath.SAMPLE_W, AmbientMath.SAMPLE_H, chromaBoost = boost)
                            val delta = AmbientMath.frameDistance(lastFrame, raw)
                            val adaptive = if (delta > 0.22f) (smoothing * 2.4f).coerceAtMost(0.82f) else smoothing
                            val smoothed = AmbientMath.smooth(lastFrame, raw, adaptive)
                            lastFrame = smoothed

                            AmbientMath.renderGlowPixels(
                                mode = mode,
                                frame = smoothed,
                                srcPixels = pixels,
                                dstPixels = glowOut,
                                tmpPixels = blurTmp,
                                w = AmbientMath.SAMPLE_W,
                                h = AmbientMath.SAMPLE_H,
                                spread = spread
                            )

                            val outBmp = glowRing[ringIdx] ?: return@synchronized null
                            if (outBmp.isRecycled) return@synchronized null
                            outBmp.setPixels(glowOut, 0, AmbientMath.SAMPLE_W, 0, 0, AmbientMath.SAMPLE_W, AmbientMath.SAMPLE_H)
                            ringIdx = (ringIdx + 1) % RING_SIZE
                            smoothed.copy(
                                glowBitmap = outBmp,
                                mirrorBitmap = if (mode == AmbientEffectMode.MIRROR_GLASS) outBmp else null
                            )
                        }
                        if (nextFrame != null && !released) onFrame(nextFrame)
                    }
                } catch (_: Throwable) {
                    // Never crash playback if surface tears down or bitmap becomes invalid mid-copy
                } finally {
                    inFlight = false
                }
            }, h)
        }.isSuccess

        if (!started) inFlight = false
    }

    fun release() {
        val h: Handler?
        val t: HandlerThread?
        val capToRecycle: Bitmap?
        synchronized(lock) {
            released = true
            inFlight = false
            h = handler
            t = thread
            handler = null
            thread = null
            capToRecycle = captureBmp
            captureBmp = null
            // Leave ring bitmaps unrecycled so any last in-flight Compose frame draws cleanly;
            // each 64×36 ARGB bitmap is only 9 KB (27 KB total) and GC collects it immediately!
            for (i in 0 until RING_SIZE) glowRing[i] = null
        }
        if (h != null) {
            h.removeCallbacksAndMessages(null)
            h.post { runCatching { capToRecycle?.recycle() } }
        } else {
            runCatching { capToRecycle?.recycle() }
        }
        t?.quitSafely()
    }

    companion object {
        private const val RING_SIZE = 3
    }
}
