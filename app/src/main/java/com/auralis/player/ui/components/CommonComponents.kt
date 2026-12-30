package com.auralis.player.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.auralis.player.R
import com.auralis.player.data.model.DownloadState
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.formatTimeMs
import com.auralis.player.ui.theme.AuralisCyan
import com.auralis.player.ui.theme.AuralisViolet
import com.auralis.player.ui.theme.DarkInk
import com.auralis.player.ui.theme.LocalAuralisTokens
import com.auralis.player.ui.theme.MonoNumericStyle
import com.auralis.player.ui.theme.SpaceGrotesk
import com.auralis.player.ui.theme.bestContentColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Immutable
data class AuraColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color = AuralisCyan,
    val deep: Color = Color(0xFF0A0D18)
)

fun autoContrastOn(bg: Color): Color = bestContentColor(bg)

private val auraCache = LruCache<String, AuraColors>(48)

/**
 * Extracts rich album-art palette colors using the shared Application Coil ImageLoader
 * (zero leaked ImageLoader instances!) with an in-memory LRU cache and smooth crossfade.
 */
@Composable
fun rememberArtworkAura(artworkUri: String?, fallback: Color): AuraColors {
    val context = LocalContext.current
    var raw by remember {
        mutableStateOf(AuraColors(fallback, AuralisViolet, fallback, Color(0xFF090C16)))
    }

    LaunchedEffect(artworkUri, fallback) {
        if (artworkUri.isNullOrBlank()) {
            raw = AuraColors(fallback, AuralisViolet, fallback, Color(0xFF090C16))
            return@LaunchedEffect
        }
        auraCache.get(artworkUri)?.let { cached ->
            raw = cached
            return@LaunchedEffect
        }
        val extracted = try {
            val req = ImageRequest.Builder(context)
                .data(artworkUri)
                .allowHardware(false)
                .size(128)
                .build()
            val res = withContext(Dispatchers.IO) {
                (context.imageLoader.execute(req) as? SuccessResult)?.drawable
            }
            val bmp: Bitmap? = (res as? BitmapDrawable)?.bitmap
            if (bmp != null && !bmp.isRecycled) {
                withContext(Dispatchers.Default) {
                    val p = Palette.from(bmp).maximumColorCount(16).generate()
                    val c1 = Color(p.getVibrantColor(p.getDominantColor(0xFF3A4E7A.toInt())))
                    val c2 = Color(p.getMutedColor(p.getDarkVibrantColor(0xFF1F1638.toInt())))
                    val c3 = Color(p.getLightVibrantColor(p.getDominantColor(0xFF4BE4C8.toInt())))
                    val c4 = Color(p.getDarkMutedColor(p.getDarkVibrantColor(0xFF0B0E18.toInt())))
                    AuraColors(c1, c2, c3, c4)
                }
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (extracted != null) {
            auraCache.put(artworkUri, extracted)
            raw = extracted
        }
    }

    val p by animateColorAsState(raw.primary, tween(700), label = "auraP")
    val s by animateColorAsState(raw.secondary, tween(700), label = "auraS")
    val t by animateColorAsState(raw.tertiary, tween(700), label = "auraT")
    val d by animateColorAsState(raw.deep, tween(700), label = "auraD")
    return AuraColors(p, s, t, d)
}

private val sharedGrainBitmap: Bitmap by lazy {
    val sz = 128
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val rng = Random(1337)
    val px = IntArray(sz * sz)
    for (i in px.indices) {
        val v = rng.nextInt(256)
        px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    bmp.setPixels(px, 0, sz, 0, 0, sz, sz)
    bmp
}

@Composable
fun FilmGrainOverlay(alpha: Float = 0.015f, modifier: Modifier = Modifier) {
    val grainPaint = remember(alpha) {
        android.graphics.Paint().apply {
            shader = android.graphics.BitmapShader(
                sharedGrainBitmap,
                android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT
            )
            this.alpha = (alpha.coerceIn(0f, 0.08f) * 255f).toInt()
            isFilterBitmap = false
            isDither = true
        }
    }
    Canvas(modifier = modifier.fillMaxSize()) {
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, grainPaint)
    }
}

@Composable
fun LivingAuraBackground(
    aura: AuraColors,
    intensity: Float = 0.50f,
    animate: Boolean = true,
    showGrain: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val phaseState = if (animate) {
        val inf = rememberInfiniteTransition(label = "bgAura")
        inf.animateFloat(
            0f,
            (Math.PI * 2.0).toFloat(),
            infiniteRepeatable(tween(22000, easing = LinearEasing), RepeatMode.Restart),
            label = "bgPhase"
        )
    } else {
        remember { mutableFloatStateOf(0.45f) }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(tokens.bg)
            val phase = phaseState.value
            val w = size.width
            val h = size.height
            val r = maxOf(w, h) * 0.80f
            val baseA = if (tokens.isDark) intensity.coerceIn(0f, 0.85f) else (intensity * 0.24f).coerceIn(0f, 0.24f)
            val c1 = Offset(w * (0.20f + 0.14f * cos(phase)), h * (0.16f + 0.10f * sin(phase)))
            val c2 = Offset(w * (0.82f + 0.12f * sin(phase * 0.85f)), h * (0.74f + 0.08f * cos(phase)))
            val c3 = Offset(w * (0.50f + 0.16f * cos(phase * 1.1f + 1.8f)), h * (0.46f + 0.12f * sin(phase * 0.75f)))
            drawCircle(
                Brush.radialGradient(listOf(aura.primary.copy(baseA), aura.primary.copy(baseA * 0.25f), Color.Transparent), c1, r),
                radius = r, center = c1
            )
            drawCircle(
                Brush.radialGradient(listOf(aura.secondary.copy(baseA * 0.80f), aura.secondary.copy(baseA * 0.20f), Color.Transparent), c2, r * 0.95f),
                radius = r * 0.95f, center = c2
            )
            drawCircle(
                Brush.radialGradient(listOf(aura.tertiary.copy(baseA * 0.30f), Color.Transparent), c3, r * 0.85f),
                radius = r * 0.85f, center = c3
            )
        }
        if (showGrain && tokens.isDark) {
            FilmGrainOverlay(alpha = 0.014f)
        }
    }
}

@Composable
fun ArtworkImage(
    uri: String?,
    contentDescription: String?,
    size: Dp? = null,
    cornerRadius: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(cornerRadius)
    val sized = if (size != null) modifier.size(size) else modifier
    val px = remember(size, density) { size?.let { with(density) { it.roundToPx().coerceAtLeast(32) } } }
    val req = remember(uri, px) {
        val clean = uri?.takeIf { it.isNotBlank() }
        ImageRequest.Builder(context)
            .data(clean ?: R.drawable.default_album_cover)
            .placeholder(R.drawable.default_album_cover)
            .fallback(R.drawable.default_album_cover)
            .error(R.drawable.default_album_cover)
            .apply { if (px != null) size(px, px) }
            .crossfade(clean != null)
            .build()
    }
    AsyncImage(
        model = req,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = sized.clip(shape)
    )
}

@Composable
fun AuralisWordmark(modifier: Modifier = Modifier) {
    val tokens = LocalAuralisTokens.current
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "Auralis" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Brush.linearGradient(listOf(tokens.accent, AuralisViolet))),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "A",
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = DarkInk
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(
            "Auralis",
            fontFamily = SpaceGrotesk,
            fontWeight = FontWeight.Bold,
            fontSize = 21.sp,
            letterSpacing = (-0.6).sp,
            color = tokens.textPrimary
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = tokens.accent,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
fun TrackRow(
    track: TrackItem,
    isCurrent: Boolean,
    downloadState: DownloadState? = null,
    onClick: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null
) {
    val tokens = LocalAuralisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) tokens.accent.copy(alpha = 0.13f) else Color.Transparent)
            .semantics { selected = isCurrent }
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(uri = track.artworkUri, contentDescription = null, size = 50.dp, cornerRadius = 11.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) tokens.accent else tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.durationMs > 0) {
                    Text(
                        "  ·  ${formatTimeMs(track.durationMs)}",
                        style = MonoNumericStyle.copy(color = tokens.textMuted)
                    )
                }
            }
        }
        if (downloadState != null) {
            CircularProgressIndicator(
                progress = { downloadState.progress.coerceIn(0f, 1f) },
                modifier = Modifier.padding(horizontal = 8.dp).size(20.dp),
                strokeWidth = 2.dp,
                color = tokens.accent
            )
        } else if (track.isDownloaded) {
            Icon(
                Icons.Rounded.CloudDone,
                contentDescription = "Saved offline",
                tint = tokens.accent,
                modifier = Modifier.padding(horizontal = 8.dp).size(18.dp)
            )
        } else if (track.isOnlineOnly && onDownload != null) {
            IconButton(onClick = onDownload, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.CloudDownload, "Download offline", tint = tokens.textSecondary, modifier = Modifier.size(19.dp))
            }
        }
        if (onToggleFavorite != null) {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(44.dp)) {
                Icon(
                    if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (track.isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (track.isFavorite) tokens.favorite else tokens.textMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        if (onMore != null) {
            IconButton(onClick = onMore, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.MoreVert, "More options for ${track.title}", tint = tokens.textMuted, modifier = Modifier.size(19.dp))
            }
        }
    }
}

/**
 * Thick Apple-Music-style interactive scrubber with zero layout jump, TalkBack seek support,
 * paused-aware polling, and density-scaled visuals.
 */
@Composable
fun AuralisScrubber(
    positionProvider: () -> Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    accentColor: Color = LocalAuralisTokens.current.accent,
    isPlaying: Boolean = true,
    hapticsEnabled: Boolean = true,
    centerBadgeText: String? = null,
    onClickBadge: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val safeDur = durationMs.coerceAtLeast(1L)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentHaptics by rememberUpdatedState(hapticsEnabled)
    val currentProvider by rememberUpdatedState(positionProvider)

    var livePos by remember(safeDur) { mutableLongStateOf(currentProvider()) }
    var isDragging by remember(safeDur) { mutableStateOf(false) }
    var dragFraction by remember(safeDur) { mutableFloatStateOf(0f) }

    LaunchedEffect(safeDur, isPlaying) {
        livePos = currentProvider()
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            if (!isDragging) livePos = currentProvider()
            delay(120L)
        }
    }

    val frac = if (isDragging) dragFraction else (livePos.toFloat() / safeDur).coerceIn(0f, 1f)
    val displayPos = if (isDragging) (dragFraction * safeDur).toLong() else livePos
    val rem = (safeDur - displayPos).coerceAtLeast(0L)
    val barHeight by animateFloatAsState(
        targetValue = if (isDragging) 11f else 5f,
        animationSpec = tween(160),
        label = "seekH"
    )
    val badgeAlpha by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = tween(120),
        label = "dragBadgeAlpha"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f)
                    setProgress { target ->
                        val t = (target.coerceIn(0f, 1f) * safeDur).toLong()
                        currentOnSeek(t)
                        livePos = t
                        true
                    }
                }
                .pointerInput(safeDur) {
                    detectTapGestures { offset ->
                        val f = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val t = (f * safeDur).toLong()
                        if (currentHaptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSeek(t)
                        livePos = t
                    }
                }
                .pointerInput(safeDur) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            if (currentHaptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val target = (dragFraction * safeDur).toLong()
                            currentOnSeek(target)
                            livePos = target
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            // Non-jumping floating preview pill
            if (badgeAlpha > 0.02f) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accentColor,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer { alpha = badgeAlpha; translationY = -14.dp.toPx() }
                ) {
                    Text(
                        formatTimeMs(displayPos),
                        style = MonoNumericStyle.copy(
                            fontWeight = FontWeight.Bold,
                            color = autoContrastOn(accentColor)
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(barHeight.dp)) {
                val trackH = size.height
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.24f),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
                val fillW = (size.width * frac).coerceIn(0f, size.width)
                drawRoundRect(
                    color = accentColor,
                    size = Size(fillW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
                if (isDragging) {
                    val thumbR = (trackH * 0.9f).coerceAtMost(size.width * 0.5f)
                    val cx = fillW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR))
                    drawCircle(color = accentColor, radius = thumbR, center = Offset(cx, trackH / 2f))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                formatTimeMs(displayPos),
                style = MonoNumericStyle.copy(color = accentColor.copy(alpha = 0.78f))
            )
            if (!centerBadgeText.isNullOrBlank()) {
                Text(
                    centerBadgeText,
                    style = MonoNumericStyle.copy(
                        fontSize = 10.sp,
                        letterSpacing = 0.6.sp,
                        color = accentColor.copy(alpha = 0.72f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = onClickBadge != null) { onClickBadge?.invoke() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Text(
                "-${formatTimeMs(rem)}",
                style = MonoNumericStyle.copy(color = accentColor.copy(alpha = 0.78f))
            )
        }
    }
}

/**
 * Floating album-tinted Liquid Glass Mini-Player capsule (Metrolist + BoomingMusic inspired):
 * - Reuses hoisted AuraColors (zero duplicate Palette extraction!)
 * - Circular progress ring around Play/Pause button
 * - Live horizontal swipe translation with density-scaled 68dp threshold & haptics
 */
@Composable
fun MiniPlayerBar(
    track: TrackItem,
    aura: AuraColors,
    isPlaying: Boolean,
    isLoading: Boolean,
    positionProvider: () -> Long,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAuralisTokens.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 68.dp.toPx() }
    val currentDur by rememberUpdatedState(track.durationMs)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrev by rememberUpdatedState(onPrev)
    val currentProvider by rememberUpdatedState(positionProvider)

    var progress by remember(track.id) { mutableFloatStateOf(0f) }
    var dragOffset by remember(track.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(track.id, isPlaying) {
        fun update() {
            val dur = currentDur
            progress = if (dur > 0L) (currentProvider().toFloat() / dur).coerceIn(0f, 1f) else 0f
        }
        update()
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            update()
            delay(220L)
        }
    }

    val glassFill = if (tokens.isDark) {
        Color(
            red = (aura.primary.red * 0.22f + 0.055f).coerceIn(0f, 1f),
            green = (aura.primary.green * 0.22f + 0.055f).coerceIn(0f, 1f),
            blue = (aura.primary.blue * 0.22f + 0.085f).coerceIn(0f, 1f),
            alpha = 0.90f
        )
    } else tokens.glassBg

    val ringColor = if (tokens.isDark) aura.tertiary.copy(0.95f) else tokens.accent
    val ringTrack = if (tokens.isDark) Color.White.copy(0.18f) else tokens.hairline

    Surface(
        onClick = onOpenPlayer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .graphicsLayer { translationX = (dragOffset * 0.28f).coerceIn(-28f, 28f) }
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragStart = { dragOffset = 0f },
                    onHorizontalDrag = { _, d -> dragOffset += d },
                    onDragEnd = {
                        when {
                            dragOffset < -swipeThresholdPx -> {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnNext()
                            }
                            dragOffset > swipeThresholdPx -> {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnPrev()
                            }
                        }
                        dragOffset = 0f
                    },
                    onDragCancel = { dragOffset = 0f }
                )
            },
        shape = RoundedCornerShape(24.dp),
        color = glassFill,
        border = BorderStroke(
            0.9.dp,
            Brush.verticalGradient(
                if (tokens.isDark) listOf(Color.White.copy(0.24f), Color.White.copy(0.06f))
                else listOf(Color(0x280C1222), Color(0x140C1222))
            )
        ),
        tonalElevation = 0.dp,
        shadowElevation = 14.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(uri = track.artworkUri, contentDescription = null, size = 44.dp, cornerRadius = 13.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (tokens.isDark) Color.White else tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tokens.isDark) Color.White.copy(0.72f) else tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isLoading) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = ringColor
                    )
                }
            } else {
                val btnBg = if (tokens.isDark) Color.White else tokens.accent
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = if (isPlaying) "Pause" else "Play"
                        }
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    // BoomingMusic-inspired circular progress ring around Play/Pause
                    Canvas(Modifier.size(42.dp)) {
                        val sw = 2.5.dp.toPx()
                        val inset = sw / 2f
                        val sz = Size(size.width - sw, size.height - sw)
                        drawArc(
                            color = ringTrack,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = sz,
                            style = Stroke(sw)
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = progress * 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = sz,
                            style = Stroke(sw, cap = StrokeCap.Round)
                        )
                    }
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(btnBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = autoContrastOn(btnBg),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Skip to next track",
                    tint = if (tokens.isDark) Color.White else tokens.textPrimary
                )
            }
        }
    }
}
