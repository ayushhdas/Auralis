package com.auralis.player.ui.screens

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.auralis.player.R
import com.auralis.player.data.model.ArtworkCornerStyle
import com.auralis.player.data.model.LyricLine
import com.auralis.player.data.model.LyricsData
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.formatTimeMs
import com.auralis.player.data.online.NewPipeBootstrap
import com.auralis.player.ui.components.ArtworkImage
import com.auralis.player.ui.components.AuraColors
import com.auralis.player.ui.components.FilmGrainOverlay
import com.auralis.player.ui.theme.JetBrainsMono
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.SpaceGrotesk
import com.auralis.player.video.AmbientMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ──────────────────────────────────────────────────────────────────────────────
// 1. REAL AGSL SWIRLING FLUID ARTWORK BACKDROP + API 28–30 CPU BLUR FALLBACK
// ──────────────────────────────────────────────────────────────────────────────

internal fun fluidSeed(track: TrackItem): Int = track.id.hashCode() * 31 xor track.title.hashCode()

private const val FLUID_AGSL_SHADER = """
    uniform shader curArt;
    uniform shader prevArt;
    uniform float2 curArtSize;
    uniform float2 prevArtSize;
    uniform float fade;

    uniform float4 sides;
    uniform float4 angles;
    uniform float2 centre0;
    uniform float2 centre1;
    uniform float2 centre2;
    uniform float2 centre3;

    uniform float2 twistA;
    uniform float2 twistB;
    uniform float twistRadius;
    uniform float twistAngle;

    uniform float saturation;
    uniform float brightness;
    uniform float contrast;

    float2 twist(float2 coord, float2 offset, float radius, float angle) {
        float2 d = coord - offset;
        float dist = length(d);
        if (dist < radius) {
            float ratio = (radius - dist) / radius;
            float a = ratio * ratio * angle;
            float s = sin(a);
            float c = cos(a);
            d = float2(d.x * c - d.y * s, d.x * s + d.y * c);
        }
        return d + offset;
    }

    float2 localOf(float2 p, float2 centre, float angle, float side) {
        float2 d = p - centre;
        float c = cos(-angle);
        float s = sin(-angle);
        return float2(d.x * c - d.y * s, d.x * s + d.y * c) / side + 0.5;
    }

    bool covers(float2 uv) {
        return uv.x >= 0.0 && uv.x <= 1.0 && uv.y >= 0.0 && uv.y <= 1.0;
    }

    half4 main(float2 fragCoord) {
        float2 p = twist(fragCoord, twistA, twistRadius, twistAngle);
        p = twist(p, twistB, twistRadius, -twistAngle);

        float2 uv = clamp(localOf(p, centre0, angles.x, sides.x), 0.0, 1.0);
        float2 u1 = localOf(p, centre1, angles.y, sides.y);
        float2 u2 = localOf(p, centre2, angles.z, sides.z);
        float2 u3 = localOf(p, centre3, angles.w, sides.w);
        if (covers(u1)) uv = u1;
        if (covers(u2)) uv = u2;
        if (covers(u3)) uv = u3;

        float3 cur = float3(curArt.eval(uv * curArtSize).rgb);
        float3 prv = float3(prevArt.eval(uv * prevArtSize).rgb);
        float3 c = mix(prv, cur, fade);

        float mid = (c.r + c.g + c.b) / 3.0;
        c = float3(mid) + (c - float3(mid)) * saturation;
        c *= brightness;
        c = c * (1.0 + contrast) - float3(0.5 * contrast);
        return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
    }
"""

private data class FluidCopy(val centreX: Float, val centreY: Float, val side: Float, val angle: Float)

private val ROTATION_RATES = floatArrayOf(0.06f, -0.12f, 0.06f, -0.08f)
private val SQRT_2 = sqrt(2f)

private fun startPhase(seed: Int, index: Int): Float =
    (((seed ushr (index * 5)) and 0x1F) / 32f) * (2f * PI.toFloat())

private fun fluidCopies(width: Float, height: Float, seconds: Float, seed: Int): List<FluidCopy> {
    val longest = maxOf(width, height)
    val t = seconds * 2.2f
    val cx = width / 2f
    val cy = height / 2f
    val a1 = 0.045f * t + startPhase(seed, 4)
    val a2 = 0.090f * t + startPhase(seed, 5)
    return listOf(
        FluidCopy(cx, cy, longest * SQRT_2, startPhase(seed, 0) + ROTATION_RATES[0] * t),
        FluidCopy(width / 2.5f, height / 2.5f, longest * 0.8f, startPhase(seed, 1) + ROTATION_RATES[1] * t),
        FluidCopy(cx + width * 0.25f * cos(a1), cy + width * 0.25f * sin(a1), longest * 0.5f, startPhase(seed, 2) + ROTATION_RATES[2] * t),
        FluidCopy(cx + width * 0.10f * cos(a2), cy + width * 0.10f * sin(a2), longest * 0.25f, startPhase(seed, 3) + ROTATION_RATES[3] * t),
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslFluidRenderer {
    private val shader = RuntimeShader(FLUID_AGSL_SHADER.trimIndent())
    private val paint = Paint()
    private var lastCur: Bitmap? = null
    private var lastCurShader: BitmapShader? = null
    private var lastPrev: Bitmap? = null
    private var lastPrevShader: BitmapShader? = null

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        seconds: Float,
        seed: Int,
        current: Bitmap,
        previous: Bitmap,
        fade: Float,
        dimForLyrics: Boolean
    ) {
        if (current.isRecycled || previous.isRecycled) return
        val copies = fluidCopies(width, height, seconds, seed)
        val curShader = if (current === lastCur && lastCurShader != null) {
            lastCurShader!!
        } else {
            lastCur = current
            BitmapShader(current, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { lastCurShader = it }
        }
        val prevShader = if (previous === lastPrev && lastPrevShader != null) {
            lastPrevShader!!
        } else {
            lastPrev = previous
            BitmapShader(previous, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { lastPrevShader = it }
        }
        shader.setInputShader("curArt", curShader)
        shader.setInputShader("prevArt", prevShader)
        shader.setFloatUniform("curArtSize", current.width.toFloat(), current.height.toFloat())
        shader.setFloatUniform("prevArtSize", previous.width.toFloat(), previous.height.toFloat())
        shader.setFloatUniform("fade", fade)
        shader.setFloatUniform("sides", copies[0].side, copies[1].side, copies[2].side, copies[3].side)
        shader.setFloatUniform("angles", copies[0].angle, copies[1].angle, copies[2].angle, copies[3].angle)
        shader.setFloatUniform("centre0", copies[0].centreX, copies[0].centreY)
        shader.setFloatUniform("centre1", copies[1].centreX, copies[1].centreY)
        shader.setFloatUniform("centre2", copies[2].centreX, copies[2].centreY)
        shader.setFloatUniform("centre3", copies[3].centreX, copies[3].centreY)
        shader.setFloatUniform("twistA", width * 0.25f, height)
        shader.setFloatUniform("twistB", width * 0.75f, 0f)
        shader.setFloatUniform("twistRadius", (maxOf(width, height) + minOf(width, height)) * 0.5f)
        shader.setFloatUniform("twistAngle", 1.55f)
        shader.setFloatUniform("saturation", 1.80f)
        shader.setFloatUniform("brightness", if (dimForLyrics) 0.50f else 0.56f)
        shader.setFloatUniform("contrast", 0.24f)
        paint.shader = shader
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

private val fluidTextureCache = LinkedHashMap<String, Bitmap>()
private val blurredFallbackCache = LinkedHashMap<String, Bitmap>()
private var trimRegistered = false

private fun ensureTrimRegistered(context: Context) {
    if (trimRegistered) return
    trimRegistered = true
    context.applicationContext.registerComponentCallbacks(object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                synchronized(fluidTextureCache) { fluidTextureCache.clear() }
                synchronized(blurredFallbackCache) { blurredFallbackCache.clear() }
            }
        }
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            synchronized(fluidTextureCache) { fluidTextureCache.clear() }
            synchronized(blurredFallbackCache) { blurredFallbackCache.clear() }
        }
    })
}

private fun makeSoftBlurredBitmap(source: Bitmap): Bitmap {
    val w = 64
    val h = 64
    val small = Bitmap.createScaledBitmap(source, w, h, true)
    val src = IntArray(w * h)
    val tmp = IntArray(w * h)
    val dst = IntArray(w * h)
    small.getPixels(src, 0, w, 0, 0, w, h)
    AmbientMath.fastBoxBlur(src, dst, tmp, w, h, radius = 6)
    AmbientMath.fastBoxBlur(dst, src, tmp, w, h, radius = 5)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(src, 0, w, 0, 0, w, h)
    if (small !== source) small.recycle()
    return out
}

private suspend fun loadFluidBitmap(context: Context, artworkUri: String?, wantCpuBlur: Boolean): Bitmap? =
    withContext(Dispatchers.IO) {
        ensureTrimRegistered(context)
        val key = artworkUri?.takeIf { it.isNotBlank() } ?: "default_cover"
        val cache = if (wantCpuBlur) blurredFallbackCache else fluidTextureCache
        synchronized(cache) {
            cache.remove(key)?.takeUnless { it.isRecycled }?.also { cache[key] = it }
        }?.let { return@withContext it }

        val req = ImageRequest.Builder(context)
            .data(artworkUri?.takeIf { it.isNotBlank() } ?: R.drawable.default_album_cover)
            .size(256)
            .allowHardware(false)
            .build()
        val res = runCatching { context.imageLoader.execute(req) }.getOrNull()
        val raw = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            ?.takeUnless { it.isRecycled } ?: return@withContext null

        val safe = try {
            if (wantCpuBlur) makeSoftBlurredBitmap(raw)
            else raw.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Throwable) {
            return@withContext null
        }

        synchronized(cache) {
            cache[key] = safe
            while (cache.size > 4) {
                cache.remove(cache.keys.first())
            }
        }
        safe
    }

private fun Modifier.lowResBlurLayer(
    cachedEffect: MutableMap<Int, RenderEffect>,
    sigmaPx: (w: Int, h: Int, scale: Float) -> Float
): Modifier = layout { measurable, constraints ->
    val w = if (constraints.hasBoundedWidth) constraints.maxWidth else 1080
    val h = if (constraints.hasBoundedHeight) constraints.maxHeight else 1920
    val scale = (maxOf(w, h) / 104.dp.toPx()).coerceAtLeast(1f)
    val sw = (w / scale).toInt().coerceAtLeast(1)
    val sh = (h / scale).toInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(sw, sh))
    val blur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val s = sigmaPx(w, h, scale).coerceAtLeast(1f)
        val bucket = s.roundToInt()
        val nativeEff = cachedEffect.getOrPut(bucket) {
            RenderEffect.createBlurEffect(bucket.toFloat(), bucket.toFloat(), Shader.TileMode.CLAMP)
        }
        runCatching { nativeEff.asComposeRenderEffect() }.getOrNull()
    } else null
    layout(w, h) {
        placeable.placeWithLayer(0, 0) {
            scaleX = w.toFloat() / sw
            scaleY = h.toFloat() / sh
            transformOrigin = TransformOrigin(0f, 0f)
            renderEffect = blur
        }
    }
}

@Composable
fun PlayerBackdrop(
    bgStyle: PlayerBgStyle,
    artworkUri: String?,
    aura: AuraColors,
    isPlaying: Boolean,
    dimForLyrics: Boolean = false,
    seed: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hwOk = view.isHardwareAccelerated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var isStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isStarted = when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_STOP -> false
                else -> isStarted
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier.fillMaxSize().background(Color(0xFF06070B))) {
        when (bgStyle) {
            PlayerBgStyle.OLED_BLACK -> {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width * 0.5f, size.height * 0.24f)
                    drawCircle(
                        Brush.radialGradient(listOf(aura.primary.copy(0.16f), Color.Transparent), c, size.width * 0.78f),
                        radius = size.width * 0.78f,
                        center = c
                    )
                }
            }

            PlayerBgStyle.BLURRED_COVER -> {
                var blurredBmp by remember { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(artworkUri) {
                    blurredBmp = loadFluidBitmap(context, artworkUri, wantCpuBlur = true)
                }
                val bmp = blurredBmp
                if (bmp != null && !bmp.isRecycled) {
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Canvas(Modifier.fillMaxSize().alpha(if (dimForLyrics) 0.44f else 0.68f)) {
                        if (!bmp.isRecycled) {
                            drawImage(
                                image = img,
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(aura.primary.copy(0.42f), aura.deep, Color(0xFF06070B)))
                        )
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color(0x4606070B),
                            0.55f to aura.deep.copy(alpha = 0.52f),
                            1f to Color(0xEC06070B)
                        )
                    )
                )
            }

            PlayerBgStyle.FLUID_ARTWORK -> {
                var current by remember { mutableStateOf<Bitmap?>(null) }
                var previous by remember { mutableStateOf<Bitmap?>(null) }
                val crossfade = remember { Animatable(1f) }
                val appear = remember { Animatable(0f) }
                val effectCache = remember { HashMap<Int, RenderEffect>() }
                val agsl = remember(hwOk) {
                    if (hwOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching { AgslFluidRenderer() }.getOrNull()
                    } else null
                }

                LaunchedEffect(artworkUri, hwOk) {
                    val bmp = loadFluidBitmap(context, artworkUri, wantCpuBlur = !hwOk)
                    if (bmp == null) {
                        current = null
                        previous = null
                        return@LaunchedEffect
                    }
                    val showing = current
                    current = bmp
                    if (showing != null && showing !== bmp && !showing.isRecycled) {
                        previous = showing
                        crossfade.snapTo(0f)
                        crossfade.animateTo(1f, tween(1400))
                        previous = null
                    }
                }
                LaunchedEffect(current != null) {
                    if (current != null) appear.animateTo(1f, tween(700))
                }

                var seconds by remember { mutableFloatStateOf(0f) }
                LaunchedEffect(isPlaying, isStarted, hwOk) {
                    if (!isPlaying || !isStarted || !hwOk) return@LaunchedEffect
                    var last = withFrameNanos { it }
                    while (isActive) {
                        delay(62L) // ~16 Hz keeps device cool while fluid blur stays silky
                        val now = withFrameNanos { it }
                        seconds += ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                        last = now
                    }
                }

                // Calm gradient fallback underneath while loading / fading in
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(aura.primary.copy(0.45f), aura.secondary.copy(0.30f), Color(0xFF06070B))
                        )
                    )
                )

                val curBmp = current
                if (curBmp != null && !curBmp.isRecycled) {
                    val curImg = remember(curBmp) { curBmp.asImageBitmap() }
                    val prevBmp = previous?.takeUnless { it.isRecycled }
                    val prevImg = remember(prevBmp) { prevBmp?.asImageBitmap() }

                    if (hwOk) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = appear.value }
                                .lowResBlurLayer(effectCache) { w, h, scale ->
                                    val target = (minOf(w, h) * (if (dimForLyrics) 0.42f else 0.19f))
                                        .coerceIn(if (dimForLyrics) 220f else 85f, if (dimForLyrics) 600f else 360f)
                                    target / scale
                                }
                                .drawBehind {
                                    if (curBmp.isRecycled) return@drawBehind
                                    val safePrev = prevBmp ?: curBmp
                                    if (agsl != null) {
                                        drawIntoCanvas { c ->
                                            agsl.render(
                                                canvas = c.nativeCanvas,
                                                width = size.width,
                                                height = size.height,
                                                seconds = seconds,
                                                seed = seed,
                                                current = curBmp,
                                                previous = safePrev,
                                                fade = crossfade.value,
                                                dimForLyrics = dimForLyrics
                                            )
                                        }
                                    } else {
                                        val copies = fluidCopies(size.width, size.height, seconds, seed)
                                        if (prevImg != null && crossfade.value < 1f) {
                                            drawImage(
                                                image = prevImg,
                                                dstOffset = IntOffset.Zero,
                                                dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                                                alpha = 1f - crossfade.value
                                            )
                                        }
                                        val dimA = if (dimForLyrics) 0.65f else 0.85f
                                        for (copy in copies) {
                                            rotate(
                                                degrees = Math.toDegrees(copy.angle.toDouble()).toFloat(),
                                                pivot = Offset(copy.centreX, copy.centreY)
                                            ) {
                                                drawImage(
                                                    image = curImg,
                                                    dstOffset = IntOffset((copy.centreX - copy.side / 2f).toInt(), (copy.centreY - copy.side / 2f).toInt()),
                                                    dstSize = IntSize(copy.side.toInt().coerceAtLeast(1), copy.side.toInt().coerceAtLeast(1)),
                                                    alpha = crossfade.value * dimA
                                                )
                                            }
                                        }
                                    }
                                }
                        )
                    } else {
                        // API 28–30 smooth CPU-blurred crossfaded backdrop (zero unblurred harsh art!)
                        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value * (if (dimForLyrics) 0.56f else 0.78f) }) {
                            val dst = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
                            if (prevImg != null && crossfade.value < 1f) {
                                drawImage(prevImg, dstSize = dst, alpha = 1f - crossfade.value)
                            }
                            if (!curBmp.isRecycled) {
                                drawImage(curImg, dstSize = dst, alpha = crossfade.value)
                            }
                        }
                    }

                    // Protective readability gradient veil
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color(0x28050609),
                                0.50f to Color(if (dimForLyrics) 0x48050609 else 0x2E050609),
                                1f to Color(0xC2050609)
                            )
                        )
                    )
                }
            }
        }
        if (bgStyle != PlayerBgStyle.OLED_BLACK) {
            FilmGrainOverlay(alpha = 0.012f)
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 2. CRISP ARTWORK STAGE (Spring scale + Crossfade + Optional Apple Canvas)
// ──────────────────────────────────────────────────────────────────────────────

@Composable
fun CrispArtworkStage(
    track: TrackItem,
    sizeDp: Dp,
    cornerStyle: ArtworkCornerStyle,
    isPlaying: Boolean,
    aura: AuraColors,
    canvasVideoUrl: String?,
    modifier: Modifier = Modifier
) {
    val springScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.90f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 260f),
        label = "artSpring"
    )
    val shadowDp by animateDpAsState(
        targetValue = if (isPlaying) 32.dp else 10.dp,
        animationSpec = tween(320),
        label = "artShadow"
    )
    val radius = cornerStyle.radiusDp.dp.coerceAtMost(sizeDp / 2f)

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(sizeDp * 1.15f)
                .alpha(if (isPlaying) 0.42f else 0.16f)
        ) {
            drawCircle(
                Brush.radialGradient(listOf(aura.primary.copy(0.65f), Color.Transparent)),
                radius = size.minDimension * 0.5f
            )
        }

        val shape = RoundedCornerShape(radius)
        Box(
            Modifier
                .size(sizeDp)
                .graphicsLayer {
                    scaleX = springScale
                    scaleY = springScale
                }
                .shadow(shadowDp, shape, ambientColor = Color.Black, spotColor = aura.primary)
                .clip(shape)
                .border(
                    BorderStroke(
                        0.8.dp,
                        Brush.verticalGradient(
                            0f to Color.White.copy(0.28f),
                            0.45f to Color.White.copy(0.08f),
                            1f to Color.White.copy(0.03f)
                        )
                    ),
                    shape
                )
        ) {
            Crossfade(
                targetState = track.artworkUri,
                animationSpec = tween(550),
                label = "coverCrossfade"
            ) { uri ->
                ArtworkImage(
                    uri = uri,
                    contentDescription = track.title,
                    cornerRadius = radius,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (!canvasVideoUrl.isNullOrBlank()) {
                LoopingCanvasVideo(
                    url = canvasVideoUrl,
                    isPlaying = isPlaying,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 3. VINYL PLATTER & REAL 512-PT FFT RADIAL SPECTRUM
// ──────────────────────────────────────────────────────────────────────────────

@Composable
fun VinylPlatterStage(
    track: TrackItem,
    sizeDp: Dp,
    isPlaying: Boolean,
    aura: AuraColors,
    positionProvider: () -> Long,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            isStarted = when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_STOP -> false
                else -> isStarted
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val spinDeg = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isStarted) {
        if (!isPlaying || !isStarted) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                spinDeg.floatValue = (spinDeg.floatValue + dt * 36f) % 360f
                last = now
            }
        }
    }

    val armAngle by animateFloatAsState(
        targetValue = if (isPlaying) 22f else 2f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 180f),
        label = "arm"
    )
    var frac by remember(track.id) { mutableFloatStateOf(0f) }
    val posGetter by rememberUpdatedState(positionProvider)
    LaunchedEffect(track.id, isPlaying, isStarted) {
        frac = (posGetter().toFloat() / track.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (!isPlaying || !isStarted) return@LaunchedEffect
        while (isActive) {
            delay(200L)
            frac = (posGetter().toFloat() / track.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        }
    }

    val sweepBrush = remember(aura) {
        Brush.sweepGradient(listOf(aura.tertiary, aura.primary, aura.secondary, aura.tertiary))
    }

    Box(modifier.size(sizeDp * 1.12f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeW = 3.5.dp.toPx()
            val inset = (strokeW + 1.5.dp.toPx()) / 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            drawArc(Color.White.copy(0.14f), -90f, 360f, false, topLeft, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
            drawArc(sweepBrush, -90f, 360f * frac, false, topLeft, arcSize, style = Stroke(strokeW + 1.dp.toPx(), cap = StrokeCap.Round))
        }

        Box(
            Modifier
                .size(sizeDp)
                .graphicsLayer { rotationZ = spinDeg.floatValue }
                .shadow(28.dp, CircleShape, ambientColor = Color.Black, spotColor = aura.primary)
                .clip(CircleShape)
                .background(Color(0xFF0A0B0F))
                .border(BorderStroke(1.5.dp, Color.White.copy(0.18f)), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val rMax = size.minDimension * 0.49f
                        val rStart = rMax * 0.48f
                        val step = 3.dp.toPx()
                        val stroke = Stroke(0.6.dp.toPx())
                        onDrawBehind {
                            var r = rStart
                            while (r < rMax) {
                                drawCircle(Color.White.copy(0.055f), radius = r, style = stroke)
                                r += step
                            }
                        }
                    }
            )
            ArtworkImage(track.artworkUri, track.title, size = sizeDp * 0.46f, cornerRadius = sizeDp)
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF06070B))
                    .border(1.dp, Color.White.copy(0.45f), CircleShape)
            )
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .size(width = 14.dp, height = sizeDp * 0.42f)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0.08f)
                    rotationZ = armAngle
                }
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFECEFF6), Color(0xFF8C94A8))))
        )
    }
}

@Composable
fun RadialSpectrumStage(
    track: TrackItem,
    sizeDp: Dp,
    isPlaying: Boolean,
    aura: AuraColors,
    spectrumProvider: () -> FloatArray = { FloatArray(0) },
    modifier: Modifier = Modifier
) {
    val barCount = 56
    val smoothBars = remember { FloatArray(barCount) { 0.12f } }
    val fftGetter by rememberUpdatedState(spectrumProvider)
    var frameTick by remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            delay(33L)
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            phase = (phase + dt * 1.6f) % (PI.toFloat() * 2f)

            val fft = fftGetter()
            var energy = 0f
            for (v in fft) energy += v
            val useRealFft = fft.isNotEmpty() && energy > 0.05f
            for (i in 0 until barCount) {
                val target = if (useRealFft) {
                    val mirrored = if (i < barCount / 2) i else (barCount - 1 - i)
                    val bin = ((mirrored.toFloat() / (barCount / 2)) * (fft.size - 1)).roundToInt().coerceIn(0, fft.lastIndex)
                    (0.10f + fft[bin].coerceIn(0f, 1f) * 0.90f)
                } else {
                    val raw = abs(sin(phase * 2.2 + i * 0.42) * cos(phase * 1.2 + i * 0.21)).toFloat()
                    0.18f + raw * 0.62f
                }
                val lerp = if (target > smoothBars[i]) 0.46f else 0.18f
                smoothBars[i] += (target - smoothBars[i]) * lerp
            }
            frameTick++
        }
    }

    val springScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.91f,
        animationSpec = spring(0.68f, 260f),
        label = "specArt"
    )

    Box(modifier.size(sizeDp * 1.15f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION")
            frameTick
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseR = size.minDimension * 0.30f
            val strokeW = 2.6.dp.toPx()
            for (i in 0 until barCount) {
                val ang = (i.toFloat() / barCount) * PI * 2.0
                val amp = if (isPlaying) smoothBars[i] else 0.12f
                val len = size.minDimension * 0.15f * amp
                val sx = cx + (cos(ang) * baseR).toFloat()
                val sy = cy + (sin(ang) * baseR).toFloat()
                val ex = cx + (cos(ang) * (baseR + len)).toFloat()
                val ey = cy + (sin(ang) * (baseR + len)).toFloat()
                val col = when (i % 3) {
                    0 -> Color.White.copy(0.88f)
                    1 -> aura.primary
                    else -> aura.tertiary
                }
                drawLine(col, Offset(sx, sy), Offset(ex, ey), strokeWidth = strokeW, cap = StrokeCap.Round)
            }
        }
        Box(
            Modifier
                .size(sizeDp * 0.64f)
                .graphicsLayer {
                    scaleX = springScale
                    scaleY = springScale
                }
                .shadow(24.dp, CircleShape, ambientColor = Color.Black, spotColor = aura.primary)
                .clip(CircleShape)
                .border(1.5.dp, Color.White.copy(0.26f), CircleShape)
        ) {
            ArtworkImage(track.artworkUri, track.title, cornerRadius = sizeDp, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun MiniEqualizerBars(isPlaying: Boolean, color: Color, modifier: Modifier = Modifier) {
    val h1: Float
    val h2: Float
    val h3: Float
    if (isPlaying) {
        val inf = rememberInfiniteTransition(label = "eqBars")
        val a1 by inf.animateFloat(0.28f, 1f, infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b1")
        val a2 by inf.animateFloat(0.95f, 0.30f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b2")
        val a3 by inf.animateFloat(0.35f, 0.85f, infiniteRepeatable(tween(370, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b3")
        h1 = a1; h2 = a2; h3 = a3
    } else {
        h1 = 0.25f; h2 = 0.25f; h3 = 0.25f
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = modifier.height(14.dp)
    ) {
        listOf(h1, h2, h3).forEach { frac ->
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleY = frac
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun LoopingCanvasVideo(url: String, isPlaying: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var exo by remember(url) { mutableStateOf<ExoPlayer?>(null) }
    var aspectRef by remember(url) { mutableStateOf<AspectRatioFrameLayout?>(null) }
    var boundPair by remember(url) { mutableStateOf<Pair<ExoPlayer, TextureView>?>(null) }
    var hasError by remember(url) { mutableStateOf(false) }
    var isStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            isStarted = when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_STOP -> false
                else -> isStarted
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    DisposableEffect(url) {
        hasError = false
        val okFactory = OkHttpDataSource.Factory(NewPipeBootstrap.sharedHttpClient)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(okFactory))
            .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ false)
            .build().apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                repeatMode = Player.REPEAT_MODE_ONE
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                            aspectRef?.setAspectRatio(ratio)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        hasError = true
                    }
                })
                setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                prepare()
                playWhenReady = isPlaying && isStarted
            }
        exo = player
        onDispose {
            boundPair = null
            exo = null
            runCatching { player.clearVideoTextureView(null) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(isPlaying, isStarted, exo) {
        exo?.playWhenReady = isPlaying && isStarted
    }

    if (hasError) return

    AndroidView(
        factory = { ctx ->
            AspectRatioFrameLayout(ctx).apply {
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                val tv = TextureView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                addView(tv)
                aspectRef = this
                val p = exo
                if (p != null) {
                    p.setVideoTextureView(tv)
                    boundPair = p to tv
                }
            }
        },
        update = { afl ->
            aspectRef = afl
            val tv = afl.getChildAt(0) as? TextureView
            val p = exo
            if (tv != null && p != null && (boundPair?.first !== p || boundPair?.second !== tv)) {
                p.setVideoTextureView(tv)
                boundPair = p to tv
            }
        },
        onRelease = { afl ->
            val tv = afl.getChildAt(0) as? TextureView
            if (tv != null) runCatching { boundPair?.first?.clearVideoTextureView(tv) }
            boundPair = null
        },
        modifier = modifier
    )
}

// ──────────────────────────────────────────────────────────────────────────────
// 4. FLAGSHIP MULTI-STYLE SEEKBAR (Zero-jump overlay pill, TalkBack-ready)
// ──────────────────────────────────────────────────────────────────────────────

private fun Color.boostForDark(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(), hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.35f)
    hsv[2] = hsv[2].coerceAtLeast(0.84f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun wavePhase(seconds: Float, periodSeconds: Float): Float {
    val cycles = seconds / periodSeconds
    return (cycles - floor(cycles)) * (2 * PI).toFloat()
}

private fun smootherstep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * c * (c * (c * 6f - 15f) + 10f)
}

@Composable
fun AuralisMultiSeekbar(
    style: SeekbarStyle,
    trackSeed: String,
    positionProvider: () -> Long,
    durationMs: Long,
    isPlaying: Boolean,
    aura: AuraColors,
    onSeek: (Long) -> Unit,
    hapticsEnabled: Boolean = true,
    centerBadgeText: String? = null,
    onClickBadge: (() -> Unit)? = null,
    accentColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val posGetter by rememberUpdatedState(positionProvider)
    val onSeekLatest by rememberUpdatedState(onSeek)
    val hapticsLatest by rememberUpdatedState(hapticsEnabled)

    var livePosMs by remember(durationMs, trackSeed) { mutableLongStateOf(posGetter()) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(durationMs, trackSeed, isPlaying) {
        if (!isDragging) livePosMs = posGetter()
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            delay(80L)
            if (!isDragging) livePosMs = posGetter()
        }
    }

    val safeDur = durationMs.coerceAtLeast(1000L)
    val displayFrac = if (isDragging) dragFrac else (livePosMs.toFloat() / safeDur).coerceIn(0f, 1f)
    val displayPos = (displayFrac * safeDur).toLong()
    val rem = (safeDur - displayPos).coerceAtLeast(0L)

    // Smooth wave clock persists across pause/resume (never snaps phase!)
    val waveClock = remember { mutableFloatStateOf(0f) }
    val wavesRunning = style == SeekbarStyle.WAVY && isPlaying && !isDragging
    LaunchedEffect(wavesRunning) {
        if (!wavesRunning) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                waveClock.floatValue = (waveClock.floatValue + dt) % 93_600f
                last = now
            }
            delay(32L)
        }
    }

    val wavesActive = isPlaying && !isDragging
    val amp1 by animateFloatAsState(if (wavesActive) 11.0f else 0.8f, tween(220), label = "wa1")
    val amp2 by animateFloatAsState(if (wavesActive) 8.4f else 0.8f, tween(220), label = "wa2")
    val amp3 by animateFloatAsState(if (wavesActive) 5.8f else 0.8f, tween(220), label = "wa3")
    val p1 = remember { Path() }
    val p2 = remember { Path() }
    val p3 = remember { Path() }
    val cPrimary = remember(aura.primary) { aura.primary.boostForDark() }
    val cSecondary = remember(aura.secondary) { aura.secondary.boostForDark() }
    val cTertiary = remember(aura.tertiary) { aura.tertiary.boostForDark() }

    val waveformBars = remember(trackSeed) {
        val rng = java.util.Random(trackSeed.hashCode().toLong())
        FloatArray(46) { i ->
            val env = 0.45f + 0.55f * sin(i / 45f * PI).toFloat()
            (0.18f + rng.nextFloat() * 0.82f) * env
        }
    }

    val classicHeight by animateDpAsState(if (isDragging) 10.dp else 4.5.dp, tween(150), label = "ch")

    Column(modifier.fillMaxWidth()) {
        val barContainerH = if (style == SeekbarStyle.WAVY) 42.dp else 34.dp
        Box(Modifier.fillMaxWidth().height(barContainerH), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .semantics {
                        contentDescription = "Playback position"
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            current = displayPos.toFloat(),
                            range = 0f..safeDur.toFloat()
                        )
                        setProgress { target ->
                            val clamped = target.toLong().coerceIn(0L, safeDur)
                            livePosMs = clamped
                            onSeekLatest(clamped)
                            true
                        }
                    }
                    .pointerInput(safeDur) {
                        detectTapGestures { offset ->
                            val f = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            if (hapticsLatest) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val t = (f * safeDur).toLong()
                            livePosMs = t
                            onSeekLatest(t)
                        }
                    }
                    .pointerInput(safeDur) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                dragFrac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                if (hapticsLatest) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                dragFrac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                val t = (dragFrac * safeDur).toLong()
                                livePosMs = t
                                onSeekLatest(t)
                                isDragging = false
                            },
                            onDragCancel = { isDragging = false }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                when (style) {
                    SeekbarStyle.WAVY -> {
                        Canvas(Modifier.fillMaxSize()) {
                            val w = size.width
                            val cy = size.height / 2f + 6.dp.toPx()
                            val thumbX = (displayFrac * w).coerceIn(0f, w)
                            val trackPx = 4.dp.toPx()
                            val topY = cy - trackPx / 2f

                            drawLine(accentColor.copy(0.22f), Offset(0f, cy), Offset(w, cy), trackPx, StrokeCap.Round)

                            if (thumbX > 1f) {
                                val trans = minOf(40.dp.toPx(), thumbX * 0.45f)
                                val invT = if (trans > 0f) 1f / trans else 0f
                                val step = 1.8.dp.toPx()
                                fun buildWave(path: Path, wlDp: Float, ampDp: Float, phase: Float) {
                                    val amp = ampDp.dp.toPx()
                                    val k = (2 * PI / wlDp.dp.toPx()).toFloat()
                                    path.reset()
                                    path.moveTo(0f, topY)
                                    var x = 0f
                                    while (x < thumbX) {
                                        val env = if (invT > 0f) smootherstep(x * invT) * smootherstep((thumbX - x) * invT) else 1f
                                        path.lineTo(x, topY - (0.5f + 0.5f * sin(x * k - phase)) * amp * env)
                                        x += step
                                    }
                                    path.lineTo(thumbX, topY)
                                }
                                val t = waveClock.floatValue
                                buildWave(p1, 155f, amp1, wavePhase(t, 2.4f) + 2.2f)
                                buildWave(p2, 120f, amp2, wavePhase(t, 1.8f) + 1.2f)
                                buildWave(p3, 92f, amp3, wavePhase(t, 1.3f))
                                val aw = thumbX.coerceAtLeast(1f)
                                clipRect(left = -trackPx, right = thumbX + trackPx) {
                                    drawPath(p1, Brush.horizontalGradient(listOf(cTertiary.copy(0.36f), cTertiary.copy(0.28f)), 0f, aw), style = Stroke(1.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                    drawPath(p2, Brush.horizontalGradient(listOf(cSecondary.copy(0.65f), cSecondary.copy(0.55f)), 0f, aw), style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                    drawPath(p3, Brush.horizontalGradient(listOf(cPrimary.copy(0.95f), Color.White.copy(0.92f)), 0f, aw), style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                    drawLine(Brush.horizontalGradient(listOf(cPrimary, Color.White), 0f, aw), Offset(0f, cy), Offset(thumbX, cy), trackPx, StrokeCap.Round)
                                }
                            }

                            val tr = if (isDragging) 9.dp.toPx() else 6.8.dp.toPx()
                            drawCircle(cPrimary.copy(0.32f), tr + 4.dp.toPx(), Offset(thumbX, cy))
                            drawCircle(Color.White, tr, Offset(thumbX, cy))
                        }
                    }

                    SeekbarStyle.WAVEFORM -> {
                        Canvas(Modifier.fillMaxSize()) {
                            val n = waveformBars.size
                            val slotW = size.width / n
                            val barW = (slotW * 0.56f).coerceAtLeast(2.dp.toPx())
                            val cy = size.height / 2f
                            val playedIdx = (displayFrac * n).toInt()
                            for (i in 0 until n) {
                                val h = (waveformBars[i] * size.height * 0.86f).coerceAtLeast(3.dp.toPx())
                                val x = i * slotW + (slotW - barW) / 2f
                                val lit = displayFrac > 0f && i <= playedIdx
                                val col = if (lit) Color.White else Color.White.copy(0.26f)
                                drawRoundRect(col, Offset(x, cy - h / 2f), Size(barW, h), CornerRadius(barW / 2f, barW / 2f))
                            }
                        }
                    }

                    SeekbarStyle.CLASSIC -> {
                        Canvas(Modifier.fillMaxWidth().height(classicHeight)) {
                            val h = size.height
                            drawRoundRect(accentColor.copy(0.24f), cornerRadius = CornerRadius(h / 2f, h / 2f))
                            val fillW = (size.width * displayFrac).coerceIn(0f, size.width)
                            drawRoundRect(accentColor, size = Size(fillW, h), cornerRadius = CornerRadius(h / 2f, h / 2f))
                            if (isDragging) {
                                val thumbR = h * 0.9f
                                drawCircle(accentColor, radius = thumbR, center = Offset(fillW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR)), h / 2f))
                            }
                        }
                    }
                }
            }

            // Floating overlay scrub timestamp pill — zero vertical layout jump!
            if (isDragging) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    shadowElevation = 8.dp,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = (-24).dp)
                ) {
                    Text(
                        formatTimeMs(displayPos),
                        style = MonoNumericStyle.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF07080C),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(formatTimeMs(displayPos), style = MonoNumericStyle, color = accentColor.copy(0.78f))
            if (!centerBadgeText.isNullOrBlank()) {
                Surface(
                    onClick = { onClickBadge?.invoke() },
                    enabled = onClickBadge != null,
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(0.11f)
                ) {
                    Text(
                        centerBadgeText,
                        style = MonoNumericStyle.copy(fontSize = 9.5.sp, letterSpacing = 0.6.sp),
                        color = accentColor.copy(0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text("-${formatTimeMs(rem)}", style = MonoNumericStyle, color = accentColor.copy(0.78f))
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 5. APPLE MUSIC / BETTERLYRICS PIECE-WISE WORD KARAOKE LYRICS
// ──────────────────────────────────────────────────────────────────────────────

private fun String.hasNonLatinScript(): Boolean = any { ch -> ch.code > 0x058F }

@Composable
fun AppleLyricsStage(
    lyrics: LyricsData?,
    isLoading: Boolean,
    fontSizeSp: Float,
    blurInactive: Boolean,
    positionProvider: () -> Long,
    onSeek: (Long) -> Unit,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val posGetter by rememberUpdatedState(positionProvider)
    var posMs by remember { mutableLongStateOf(posGetter()) }
    var activeIndex by remember { mutableIntStateOf(-1) }
    var userScrolledAtMs by remember { mutableLongStateOf(0L) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    val isDragged by listState.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(isDragged) {
        if (isDragged) {
            userScrolledAtMs = SystemClock.uptimeMillis()
            scrollJob?.cancel()
        }
    }

    val trackKey = lyrics?.trackKey.orEmpty()
    val sortedLines = remember(lyrics) {
        val raw = lyrics?.lines.orEmpty()
        if (lyrics?.isSynced == true && raw.zipWithNext().any { (a, b) -> a.startMs > b.startMs }) {
            raw.sortedBy { it.startMs }
        } else raw
    }

    LaunchedEffect(trackKey) {
        activeIndex = -1
        scrollJob?.cancel()
        runCatching { listState.scrollToItem(0) }
    }

    DisposableEffect(Unit) {
        onDispose { scrollJob?.cancel() }
    }

    // Separate scroll job ensures animateScrollBy never stalls the 30fps karaoke glow!
    LaunchedEffect(lyrics, sortedLines) {
        while (isActive) {
            val nowPos = posGetter() + (lyrics?.offsetMs ?: 0L)
            posMs = nowPos
            if (sortedLines.isNotEmpty() && lyrics?.isSynced == true) {
                var found = -1
                for (i in sortedLines.indices) {
                    if (nowPos >= sortedLines[i].startMs) found = i else break
                }
                if (found != activeIndex) {
                    activeIndex = found
                    val userIdle = SystemClock.uptimeMillis() - userScrolledAtMs > 2800L
                    if (found >= 0 && !isDragged && userIdle) {
                        scrollJob?.cancel()
                        scrollJob = scope.launch {
                            try {
                                val viewportH = listState.layoutInfo.viewportSize.height
                                val anchor = (viewportH * 0.36f).roundToInt()
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == found }
                                if (item != null && viewportH > 0) {
                                    listState.animateScrollBy(
                                        (item.offset - anchor).toFloat(),
                                        tween(440, easing = FastOutSlowInEasing)
                                    )
                                } else {
                                    listState.animateScrollToItem((found - 1).coerceAtLeast(0))
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
            delay(33L)
        }
    }

    Column(modifier.fillMaxSize()) {
        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White.copy(alpha = 0.88f))
            }
        } else if (lyrics == null || sortedLines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No lyrics found yet", style = MaterialTheme.typography.titleLarge, color = Color.White.copy(0.90f))
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        onClick = onOpenPicker,
                        shape = RoundedCornerShape(22.dp),
                        color = Color.White.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, Color.White.copy(0.24f))
                    ) {
                        Text(
                            "Search Lyrics",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        } else {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.10f to Color.Black,
                                0.84f to Color.Black,
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 84.dp, bottom = 140.dp, start = 22.dp, end = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(sortedLines, key = { i, l -> "${trackKey}_${i}_${l.startMs}" }) { idx, line ->
                        val isActive = idx == activeIndex || (!lyrics.isSynced && idx == 0)
                        val dist = if (activeIndex >= 0) abs(idx - activeIndex) else 1
                        val isPast = lyrics.isSynced && activeIndex >= 0 && idx < activeIndex
                        // Exact BetterLyrics (`0.30`) & SimpMusic/AMLL (`0.35f`) focus hierarchy:
                        // Neighbors NEVER outshine the actively sung glowing line!
                        val targetAlpha = when {
                            !lyrics.isSynced -> 0.90f
                            isDragged -> if (isActive) 1.0f else 0.78f
                            isActive -> 1.0f
                            isPast && dist == 1 -> 0.30f
                            dist == 1 -> 0.38f
                            dist == 2 -> 0.25f
                            else -> 0.15f
                        }
                        val targetScale = if (isActive && lyrics.isSynced) 1.045f else 0.97f
                        val targetLift = if (isActive && lyrics.isSynced) -2.dp else 0.dp
                        val animAlpha by animateFloatAsState(targetAlpha, tween(220), label = "la")
                        val animScale by animateFloatAsState(targetScale, spring(dampingRatio = 0.76f, stiffness = 320f), label = "ls")
                        val animLift by animateDpAsState(targetLift, tween(260), label = "ll")
                        // Active line is ALWAYS 0.dp razor-sharp! Blur clears instantly when dragging!
                        val targetBlur = if (canBlur && blurInactive && lyrics.isSynced && !isActive && !isDragged) {
                            when (dist) {
                                1 -> 0.9.dp
                                2 -> 1.8.dp
                                else -> 2.8.dp
                            }
                        } else 0.dp
                        val animBlur by animateDpAsState(targetBlur, tween(240), label = "lb")

                        KaraokeLyricLine(
                            line = line,
                            posMs = if (isActive && lyrics.isSynced) posMs else 0L,
                            isActive = isActive && lyrics.isSynced,
                            fontSizeSp = fontSizeSp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = animScale
                                    scaleY = animScale
                                    translationY = animLift.toPx()
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    alpha = animAlpha
                                }
                                .let { if (animBlur > 0.dp) it.blur(animBlur) else it }
                                .let { base ->
                                    if (lyrics.isSynced && line.startMs >= 0L) {
                                        base.clickable {
                                            userScrolledAtMs = 0L
                                            onSeek((line.startMs - lyrics.offsetMs).coerceAtLeast(0L))
                                        }
                                    } else base
                                }
                                .padding(vertical = 4.dp, horizontal = 2.dp)
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    lyrics.provider.uppercase(),
                    style = MonoNumericStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp),
                    color = Color.White.copy(0.64f)
                )
                Surface(
                    onClick = onOpenPicker,
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(0.16f),
                    border = BorderStroke(0.8.dp, Color.White.copy(0.24f)),
                    modifier = Modifier.height(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            "Switch / Sync",
                            style = MonoNumericStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

/**
 * True piece-wise per-word progress with BetterLyrics crisp feather (`0.12` colorStops).
 * RTL-aware, zero font jumping, zero left-edge clipping, Indic/CJK bold safe.
 */
private fun computeLineCharProgress(line: LyricLine, posMs: Long): Float {
    val totalLen = line.text.length.coerceAtLeast(1)
    if (!line.hasWordTiming || line.words.isEmpty()) {
        val dur = (line.endMs - line.startMs).coerceAtLeast(1200L)
        return ((posMs - line.startMs).toFloat() / dur).coerceIn(0f, 1f)
    }
    var searchFrom = 0
    for (w in line.words) {
        val token = w.text.trim()
        val idx = if (token.isNotEmpty()) line.text.indexOf(token, searchFrom).takeIf { it >= 0 } ?: searchFrom else searchFrom
        val endIdx = (idx + w.text.length).coerceAtMost(totalLen)
        if (posMs < w.startMs) {
            return (idx.toFloat() / totalLen).coerceIn(0f, 1f)
        }
        if (posMs <= w.endMs) {
            val wDur = (w.endMs - w.startMs).coerceAtLeast(80L)
            val wf = ((posMs - w.startMs).toFloat() / wDur).coerceIn(0f, 1f)
            return ((idx + wf * (endIdx - idx)) / totalLen).coerceIn(0f, 1f)
        }
        searchFrom = endIdx
    }
    return 1f
}

@Composable
private fun KaraokeLyricLine(
    line: LyricLine,
    posMs: Long,
    isActive: Boolean,
    fontSizeSp: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val fontFamily = remember(line.text) {
        if (line.text.hasNonLatinScript()) FontFamily.Default else SpaceGrotesk
    }
    val style = remember(fontFamily, fontSizeSp) {
        TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.30f).sp,
            textAlign = TextAlign.Start
        )
    }

    if (!isActive) {
        Text(
            text = line.text,
            style = style,
            color = Color.White,
            modifier = modifier
        )
        return
    }

    var layout by remember(line.text, style) { mutableStateOf<TextLayoutResult?>(null) }
    val progress = computeLineCharProgress(line, posMs)
    // Exact AMLL / SimpMusic luminous glow ratios: 0.28em wide bloom + 0.10em crisp rim!
    val fontPx = with(density) { fontSizeSp.sp.toPx() }
    val outerGlow = remember(fontPx) {
        Shadow(Color.White.copy(alpha = 0.62f), Offset.Zero, (fontPx * 0.32f).coerceIn(10f, 34f))
    }
    val innerGlow = remember(fontPx) {
        Shadow(Color.White.copy(alpha = 0.92f), Offset.Zero, (fontPx * 0.11f).coerceIn(4f, 14f))
    }
    val featherPx = with(density) { 22.dp.toPx() }

    // Unsung words stay clearly readable (0.42f white) while sung words BURST with luminous white glow!
    Text(
        text = line.text,
        style = style,
        color = Color.White.copy(alpha = 0.42f),
        onTextLayout = { if (layout != it) layout = it },
        modifier = modifier.drawWithContent {
            drawContent()
            val measured = layout ?: return@drawWithContent
            val lineCount = measured.lineCount.coerceAtLeast(1)
            val totalChars = line.text.length.coerceAtLeast(1)
            val litChars = progress * totalChars
            for (l in 0 until lineCount) {
                val startC = measured.getLineStart(l)
                val endC = measured.getLineEnd(l)
                val lineLeft = measured.getLineLeft(l)
                val lineRight = measured.getLineRight(l)
                val lineW = (lineRight - lineLeft).coerceAtLeast(1f)
                val lineFrac = ((litChars - startC) / (endC - startC).coerceAtLeast(1)).coerceIn(0f, 1f)
                if (lineFrac <= 0f) continue

                val isRtl = measured.getParagraphDirection(l) == ResolvedTextDirection.Rtl
                val padV = fontPx * 0.38f
                val top = measured.getLineTop(l) - padV
                val bottom = measured.getLineBottom(l) + padV
                val fadeFrac = (featherPx / lineW).coerceIn(0.05f, 0.16f)

                if (!isRtl) {
                    val solidEnd = (lineFrac - fadeFrac * 0.30f).coerceIn(0f, 1f)
                    val fadeEnd = (lineFrac + fadeFrac).coerceIn(solidEnd + 0.001f, 1f)
                    val brush = Brush.horizontalGradient(
                        0f to Color.White,
                        solidEnd to Color.White,
                        fadeEnd to Color.Transparent,
                        1f to Color.Transparent,
                        startX = lineLeft,
                        endX = lineRight
                    )
                    clipRect(
                        left = lineLeft - 24f,
                        top = top,
                        right = (lineLeft + lineW * fadeEnd + 24f).coerceAtMost(size.width + 28f),
                        bottom = bottom
                    ) {
                        // Two-pass AMLL/BetterLyrics bloom makes sung words unmistakably glow!
                        drawText(textLayoutResult = measured, brush = brush, shadow = outerGlow)
                        drawText(textLayoutResult = measured, brush = brush, shadow = innerGlow)
                    }
                } else {
                    val solidStart = (1f - lineFrac + fadeFrac * 0.30f).coerceIn(0f, 1f)
                    val fadeStart = (1f - lineFrac - fadeFrac).coerceIn(0f, (solidStart - 0.001f).coerceAtLeast(0f))
                    val brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        fadeStart to Color.Transparent,
                        solidStart to Color.White,
                        1f to Color.White,
                        startX = lineLeft,
                        endX = lineRight
                    )
                    clipRect(
                        left = (lineLeft + lineW * fadeStart - 24f).coerceAtLeast(-28f),
                        top = top,
                        right = lineRight + 24f,
                        bottom = bottom
                    ) {
                        drawText(textLayoutResult = measured, brush = brush, shadow = outerGlow)
                        drawText(textLayoutResult = measured, brush = brush, shadow = innerGlow)
                    }
                }
            }
        }
    )
}
