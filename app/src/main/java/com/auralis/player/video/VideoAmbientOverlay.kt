package com.auralis.player.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.auralis.player.data.model.AmbientEffectMode
import kotlin.math.roundToInt

/**
 * Auralis v7.1 Zero-Jank 4K Ambient Lighting Overlay.
 *
 * Every ambient mode (Neon Rim, Afterglow Beams, Ambilight 360°, YouTube Soft, Midnight Glass)
 * is pre-rendered into a tiny 64×36 triple-buffered Bitmap off the main thread by
 * [VideoAmbientSampler]. Compose draws ONE single hardware-bilinear image with ZERO per-frame
 * RadialGradient allocations and ZERO BlendMode.Plus passes — keeping 4K playback rock solid!
 */
@Composable
fun VideoAmbientOverlay(
    mode: AmbientEffectMode,
    frame: AmbientFrame,
    intensity: Float,
    spread: Float,
    modifier: Modifier = Modifier
) {
    if (mode == AmbientEffectMode.OFF || intensity <= 0.01f) return

    val strength = intensity.coerceIn(0f, 1f)
    val glowBmp = frame.glowBitmap ?: frame.mirrorBitmap
    val seq = frame.seq
    val imgBmp = remember(glowBmp, seq) {
        if (glowBmp != null && !glowBmp.isRecycled) runCatching { glowBmp.asImageBitmap() }.getOrNull() else null
    }
    val veilBrush = remember(mode) {
        when (mode) {
            AmbientEffectMode.MIRROR_GLASS -> Brush.radialGradient(
                0f to Color.Black.copy(alpha = 0.14f),
                0.68f to Color.Black.copy(alpha = 0.46f),
                1f to Color.Black.copy(alpha = 0.78f)
            )
            AmbientEffectMode.NEON_RIM -> Brush.verticalGradient(
                0f to Color.Transparent,
                0.85f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.22f)
            )
            else -> null
        }
    }

    Box(modifier.fillMaxSize()) {
        if (glowBmp != null && imgBmp != null) {
            Canvas(Modifier.fillMaxSize()) {
                if (!glowBmp.isRecycled) {
                    val targetAlpha = when (mode) {
                        AmbientEffectMode.NEON_RIM -> 0.96f * strength
                        AmbientEffectMode.AFTERGLOW_BEAMS -> 0.98f * strength
                        AmbientEffectMode.PHILIPS_360 -> 0.86f * strength
                        AmbientEffectMode.YOUTUBE_SOFT -> 0.74f * strength
                        AmbientEffectMode.MIRROR_GLASS -> 0.92f * strength
                        AmbientEffectMode.OFF -> 0f
                    }.coerceIn(0f, 1f)

                    drawImage(
                        image = imgBmp,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(
                            size.width.roundToInt().coerceAtLeast(1),
                            size.height.roundToInt().coerceAtLeast(1)
                        ),
                        alpha = targetAlpha,
                        filterQuality = FilterQuality.High
                    )
                }
            }
            if (veilBrush != null) {
                Box(Modifier.fillMaxSize().background(veilBrush))
            }
        } else {
            // Instant ultra-cheap color fallback before first PixelCopy completes
            val fallback = Color(frame.dominant).copy(alpha = (0.36f * strength).coerceIn(0f, 0.55f))
            Box(Modifier.fillMaxSize().background(fallback))
        }
    }
}
