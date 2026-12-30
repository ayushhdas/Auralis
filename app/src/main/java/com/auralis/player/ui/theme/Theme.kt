package com.auralis.player.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlin.math.max
import kotlin.math.min

enum class ThemeMode(val id: String, val label: String) {
    OBSIDIAN("obsidian", "Obsidian"),
    AMOLED("amoled", "True AMOLED"),
    LIGHT("light", "Studio Light");

    companion object {
        fun fromId(id: String): ThemeMode = entries.firstOrNull { it.id == id } ?: OBSIDIAN
    }
}

enum class AccentPreset(
    val id: String,
    val label: String,
    val darkColor: Color,
    val lightColor: Color
) {
    AURORA("aurora", "Aurora Cyan", AuralisCyan, AuralisCyanLight),
    GOLD("gold", "Imperial Gold", ChampagneGold, ChampagneGoldLightMode),
    VIOLET("violet", "Electric Violet", AuralisViolet, AuralisVioletLight),
    EMERALD("emerald", "Studio Emerald", AuralisEmerald, AuralisEmeraldLight),
    AMBER("amber", "Warm Amber", AuralisAmber, AuralisAmberLight),
    ROSE("rose", "Neon Rose", AuralisRose, AuralisRoseLight);

    val color: Color get() = darkColor

    companion object {
        fun fromId(id: String): AccentPreset = entries.firstOrNull { it.id == id } ?: AURORA
    }
}

@Immutable
data class AuralisTokens(
    val bg: Color = ObsidianBg,
    val surface: Color = ObsidianSurface,
    val card: Color = ObsidianCard,
    val cardHigh: Color = ObsidianCardHigh,
    val hairline: Color = ObsidianHairline,
    val textPrimary: Color = TextPrimary,
    val textSecondary: Color = TextSecondary,
    val textMuted: Color = TextMuted,
    val accent: Color = AuralisCyan,
    val onAccent: Color = DarkInk,
    val success: Color = AuralisEmerald,
    val warning: Color = AuralisAmber,
    val error: Color = StatusErrorDark,
    val favorite: Color = FavoritePink,
    val glassBg: Color = ObsidianGlass,
    val glassBorder: Color = Color(0x28FFFFFF),
    val navPillBg: Color = Color(0xDC0D1019),
    val isDark: Boolean = true
)

val LocalAuralisTokens = staticCompositionLocalOf { AuralisTokens() }

fun wcagContrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

fun bestContentColor(background: Color, darkInk: Color = DarkInk, lightInk: Color = Color.White): Color =
    if (wcagContrastRatio(darkInk, background) >= wcagContrastRatio(lightInk, background)) darkInk else lightInk

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun AuralisTheme(
    themeMode: ThemeMode = ThemeMode.OBSIDIAN,
    accentPreset: AccentPreset = AccentPreset.AURORA,
    content: @Composable () -> Unit
) {
    val tokens = remember(themeMode, accentPreset) {
        val isDark = themeMode != ThemeMode.LIGHT
        val activeAccent = if (isDark) accentPreset.darkColor else accentPreset.lightColor
        val onAccent = bestContentColor(activeAccent)
        when (themeMode) {
            ThemeMode.OBSIDIAN -> AuralisTokens(
                bg = ObsidianBg,
                surface = ObsidianSurface,
                card = ObsidianCard,
                cardHigh = ObsidianCardHigh,
                hairline = ObsidianHairline,
                textPrimary = TextPrimary,
                textSecondary = TextSecondary,
                textMuted = TextMuted,
                accent = activeAccent,
                onAccent = onAccent,
                success = AuralisEmerald,
                warning = AuralisAmber,
                error = StatusErrorDark,
                favorite = FavoritePink,
                glassBg = ObsidianGlass,
                glassBorder = Color(0x28FFFFFF),
                navPillBg = Color(0xDC0D1019),
                isDark = true
            )
            ThemeMode.AMOLED -> AuralisTokens(
                bg = AmoledBg,
                surface = AmoledSurface,
                card = AmoledCard,
                cardHigh = AmoledCardHigh,
                hairline = AmoledHairline,
                textPrimary = Color.White,
                textSecondary = TextSecondary,
                textMuted = TextMuted,
                accent = activeAccent,
                onAccent = onAccent,
                success = AuralisEmerald,
                warning = AuralisAmber,
                error = StatusErrorDark,
                favorite = FavoritePink,
                glassBg = AmoledGlass,
                glassBorder = Color(0x22FFFFFF),
                navPillBg = Color(0xE808090E),
                isDark = true
            )
            ThemeMode.LIGHT -> AuralisTokens(
                bg = LightBg,
                surface = LightSurface,
                card = LightCard,
                cardHigh = LightCardHigh,
                hairline = LightHairline,
                textPrimary = LightOnPrimary,
                textSecondary = LightOnSecondary,
                textMuted = LightOnMuted,
                accent = activeAccent,
                onAccent = onAccent,
                success = AuralisEmeraldLight,
                warning = AuralisAmberLight,
                error = StatusErrorLight,
                favorite = AuralisRoseLight,
                glassBg = LightGlass,
                glassBorder = Color(0x1E0C1222),
                navPillBg = Color(0xEEF8FAFD),
                isDark = false
            )
        }
    }

    val colorScheme = remember(tokens) {
        if (tokens.isDark) {
            darkColorScheme(
                primary = tokens.accent,
                onPrimary = tokens.onAccent,
                secondary = tokens.warning,
                onSecondary = bestContentColor(tokens.warning),
                tertiary = AuralisViolet,
                onTertiary = bestContentColor(AuralisViolet),
                error = tokens.error,
                onError = bestContentColor(tokens.error),
                background = tokens.bg,
                onBackground = tokens.textPrimary,
                surface = tokens.surface,
                onSurface = tokens.textPrimary,
                surfaceVariant = tokens.card,
                onSurfaceVariant = tokens.textSecondary,
                surfaceContainerLowest = tokens.bg,
                surfaceContainerLow = tokens.surface,
                surfaceContainer = tokens.card,
                surfaceContainerHigh = tokens.cardHigh,
                surfaceContainerHighest = Color(0xFF272C3D),
                outline = tokens.hairline,
                outlineVariant = tokens.hairline
            )
        } else {
            lightColorScheme(
                primary = tokens.accent,
                onPrimary = tokens.onAccent,
                secondary = AuralisAmberLight,
                onSecondary = Color.White,
                tertiary = AuralisVioletLight,
                onTertiary = Color.White,
                error = tokens.error,
                onError = Color.White,
                background = tokens.bg,
                onBackground = tokens.textPrimary,
                surface = tokens.surface,
                onSurface = tokens.textPrimary,
                surfaceVariant = tokens.card,
                onSurfaceVariant = tokens.textSecondary,
                surfaceContainerLowest = LightSurface,
                surfaceContainerLow = LightBg,
                surfaceContainer = LightCard,
                surfaceContainerHigh = LightCardHigh,
                surfaceContainerHighest = Color(0xFFD3DBE8),
                outline = tokens.hairline,
                outlineVariant = tokens.hairline
            )
        }
    }

    // Keep status & navigation bar icons readable in both Light and Dark themes!
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val ctrl = WindowCompat.getInsetsController(window, view)
            ctrl.isAppearanceLightStatusBars = !tokens.isDark
            ctrl.isAppearanceLightNavigationBars = !tokens.isDark
        }
    }

    CompositionLocalProvider(LocalAuralisTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AuralisTypography,
            content = content
        )
    }
}
