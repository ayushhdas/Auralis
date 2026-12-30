package com.auralis.player.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.auralis.player.data.model.AmbientEffectMode
import com.auralis.player.data.model.AmbientPerfProfile
import com.auralis.player.data.model.ArtworkCornerStyle
import com.auralis.player.data.model.NowPlayingStyle
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.PlayerControlLayout
import com.auralis.player.data.model.RoomSurroundMode
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.data.model.VideoColorPreset
import com.auralis.player.ui.theme.AccentPreset
import com.auralis.player.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale

private val Context.auralisDataStore by preferencesDataStore(name = "auralis_prefs")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.OBSIDIAN,
    val accentPreset: AccentPreset = AccentPreset.AURORA,
    val nowPlayingStyle: NowPlayingStyle = NowPlayingStyle.CANVAS,
    val controlLayout: PlayerControlLayout = PlayerControlLayout.CLASSIC,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.WAVY,
    val playerBgStyle: PlayerBgStyle = PlayerBgStyle.FLUID_ARTWORK,
    val artCornerStyle: ArtworkCornerStyle = ArtworkCornerStyle.ROUNDED,
    val hapticsEnabled: Boolean = true,
    val lyricsFontSizeSp: Float = 26f,
    val lyricsBlurInactive: Boolean = true,
    val tabletFloatingPanel: Boolean = true,
    val ambientEffectMode: AmbientEffectMode = AmbientEffectMode.NEON_RIM,
    val ambientIntensity: Float = 0.88f,
    val ambientSpread: Float = 0.86f,
    val ambientSmoothing: Float = 0.22f,
    val ambientFloatingFrame: Boolean = true,
    val ambientPerfProfile: AmbientPerfProfile = AmbientPerfProfile.BALANCED,
    val ambientAutoDimBattery: Boolean = true,
    val videoColorPreset: VideoColorPreset = VideoColorPreset.STANDARD,
    val subtitleSizeSp: Float = 19f,
    val subtitleBoxed: Boolean = false,
    val subdlApiKey: String = "",
    val gaplessEnabled: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val replayGainEnabled: Boolean = false,
    val btDelayMs: Int = 220,
    val eqEnabled: Boolean = false,
    val eqPresetName: String = "Flat",
    val eqBandsCsv: String = "0,0,0,0,0,0,0,0,0,0",
    val roomSurroundMode: RoomSurroundMode = RoomSurroundMode.STEREO,
    val bassBoost: Float = 0f,
    val stereoWidth: Float = 1.0f,
    val crossfeed: Float = 0f,
    val reverbAmount: Float = 0f,
    val orbit8dEnabled: Boolean = false,
    val dualOutputEnabled: Boolean = false,
    val selectedExternalDeviceId: Int? = null,
    val speakerVolume: Float = 1.0f,
    val externalVolume: Float = 1.0f,
    val volumesLinked: Boolean = true,
    val lastTrackId: String = "",
    val ytCookie: String = "",
    val ytAccountName: String = "",
    val ytChannelHandle: String = "",
    val ytPhotoUrl: String = "",
    val ytAuthUser: String = "0",
    val ytPageId: String = "",
    val ytVisitorData: String = "",
    val ytClientVersion: String = ""
) {
    val isYtSignedIn: Boolean
        get() {
            if (ytCookie.isBlank()) return false
            val pairs = ytCookie.split(";")
            return pairs.any { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@any false
                val k = part.substring(0, idx).trim()
                val v = part.substring(idx + 1).trim()
                (k == "SAPISID" || k == "__Secure-1PAPISID" || k == "__Secure-3PAPISID") && v.isNotEmpty()
            }
        }

    override fun toString(): String =
        "UserPreferences(theme=$themeMode, accent=$accentPreset, ytSignedIn=$isYtSignedIn, subdlConfigured=${subdlApiKey.isNotBlank()})"
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val ACCENT = stringPreferencesKey("accent_preset")
        val NP_STYLE = stringPreferencesKey("np_style")
        val CONTROL_LAYOUT = stringPreferencesKey("player_control_layout")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val PLAYER_BG = stringPreferencesKey("player_bg_style")
        val ART_CORNER = stringPreferencesKey("art_corner_style")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val LYRICS_FONT = floatPreferencesKey("lyrics_font_size_sp")
        val LYRICS_BLUR = booleanPreferencesKey("lyrics_blur_inactive")
        val TABLET_PANEL = booleanPreferencesKey("tablet_floating_panel")
        val AMBIENT_MODE = stringPreferencesKey("ambient_mode")
        val AMBIENT_INTENSITY = floatPreferencesKey("ambient_intensity")
        val AMBIENT_SPREAD = floatPreferencesKey("ambient_spread")
        val AMBIENT_SMOOTHING = floatPreferencesKey("ambient_smoothing")
        val AMBIENT_FRAME = booleanPreferencesKey("ambient_floating_frame")
        val AMBIENT_PERF = stringPreferencesKey("ambient_perf_profile")
        val AMBIENT_AUTODIM = booleanPreferencesKey("ambient_auto_dim")
        val VIDEO_COLOR = stringPreferencesKey("video_color")
        val SUB_SIZE = floatPreferencesKey("subtitle_size_sp")
        val SUB_BOXED = booleanPreferencesKey("subtitle_boxed")
        val SUBDL_KEY = stringPreferencesKey("subdl_api_key")
        val GAPLESS = booleanPreferencesKey("gapless")
        val CROSSFADE = intPreferencesKey("crossfade_sec")
        val REPLAYGAIN = booleanPreferencesKey("replay_gain")
        val BT_DELAY = intPreferencesKey("bt_delay_ms")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BANDS = stringPreferencesKey("eq_bands")
        val SURROUND = stringPreferencesKey("room_surround")
        val BASS = floatPreferencesKey("bass_boost")
        val WIDTH = floatPreferencesKey("stereo_width")
        val CROSSFEED = floatPreferencesKey("crossfeed")
        val REVERB = floatPreferencesKey("reverb_amount")
        val ORBIT_8D = booleanPreferencesKey("orbit_8d_enabled")
        val DUAL_OUT = booleanPreferencesKey("dual_output_enabled")
        val EXT_DEV_ID = intPreferencesKey("selected_external_device_id")
        val SPK_VOL = floatPreferencesKey("speaker_volume")
        val EXT_VOL = floatPreferencesKey("external_volume")
        val VOL_LINKED = booleanPreferencesKey("volumes_linked")
        val LAST_TRACK = stringPreferencesKey("last_track_id")
        val YT_COOKIE = stringPreferencesKey("yt_cookie")
        val YT_NAME = stringPreferencesKey("yt_account_name")
        val YT_HANDLE = stringPreferencesKey("yt_channel_handle")
        val YT_PHOTO = stringPreferencesKey("yt_photo_url")
        val YT_AUTH_USER = stringPreferencesKey("yt_auth_user")
        val YT_PAGE_ID = stringPreferencesKey("yt_page_id")
        val YT_VISITOR_DATA = stringPreferencesKey("yt_visitor_data")
        val YT_CLIENT_VER = stringPreferencesKey("yt_client_version")
    }

    private fun safeFloat(v: Float, min: Float, max: Float, default: Float): Float =
        if (v.isFinite()) v.coerceIn(min, max) else default

    private fun normalizeEqCsv(csv: String): String {
        val parsed = csv.split(",").mapNotNull { it.trim().toFloatOrNull()?.takeIf { f -> f.isFinite() } }
        val ten = if (parsed.size == 10) parsed.map { it.coerceIn(-12f, 12f) } else List(10) { 0f }
        return ten.joinToString(",") { String.format(Locale.US, "%.1f", it) }
    }

    val prefs: Flow<UserPreferences> = context.auralisDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { p ->
            UserPreferences(
                themeMode = ThemeMode.fromId(p[Keys.THEME] ?: "obsidian"),
                accentPreset = AccentPreset.fromId(p[Keys.ACCENT] ?: "aurora"),
                nowPlayingStyle = NowPlayingStyle.fromId(p[Keys.NP_STYLE] ?: "canvas"),
                controlLayout = PlayerControlLayout.fromId(p[Keys.CONTROL_LAYOUT] ?: "classic"),
                seekbarStyle = SeekbarStyle.fromId(p[Keys.SEEKBAR_STYLE] ?: "wavy"),
                playerBgStyle = PlayerBgStyle.fromId(p[Keys.PLAYER_BG] ?: "fluid"),
                artCornerStyle = ArtworkCornerStyle.fromId(p[Keys.ART_CORNER] ?: "rounded"),
                hapticsEnabled = p[Keys.HAPTICS] ?: true,
                lyricsFontSizeSp = safeFloat(p[Keys.LYRICS_FONT] ?: 26f, 18f, 34f, 26f),
                lyricsBlurInactive = p[Keys.LYRICS_BLUR] ?: true,
                tabletFloatingPanel = p[Keys.TABLET_PANEL] ?: true,
                ambientEffectMode = AmbientEffectMode.fromId(p[Keys.AMBIENT_MODE] ?: "mirror"),
                ambientIntensity = safeFloat(p[Keys.AMBIENT_INTENSITY] ?: 0.85f, 0f, 1f, 0.85f),
                ambientSpread = safeFloat(p[Keys.AMBIENT_SPREAD] ?: 0.82f, 0.2f, 1f, 0.82f),
                ambientSmoothing = safeFloat(p[Keys.AMBIENT_SMOOTHING] ?: 0.20f, 0.05f, 0.6f, 0.20f),
                ambientFloatingFrame = p[Keys.AMBIENT_FRAME] ?: false,
                ambientPerfProfile = AmbientPerfProfile.fromId(p[Keys.AMBIENT_PERF] ?: "balanced"),
                ambientAutoDimBattery = p[Keys.AMBIENT_AUTODIM] ?: true,
                videoColorPreset = VideoColorPreset.fromId(p[Keys.VIDEO_COLOR] ?: "std"),
                subtitleSizeSp = safeFloat(p[Keys.SUB_SIZE] ?: 19f, 13f, 34f, 19f),
                subtitleBoxed = p[Keys.SUB_BOXED] ?: false,
                subdlApiKey = p[Keys.SUBDL_KEY] ?: "",
                gaplessEnabled = p[Keys.GAPLESS] ?: true,
                crossfadeSeconds = (p[Keys.CROSSFADE] ?: 0).coerceIn(0, 12),
                replayGainEnabled = p[Keys.REPLAYGAIN] ?: false,
                btDelayMs = (p[Keys.BT_DELAY] ?: 220).coerceIn(0, 500),
                eqEnabled = p[Keys.EQ_ENABLED] ?: false,
                eqPresetName = p[Keys.EQ_PRESET] ?: "Flat",
                eqBandsCsv = normalizeEqCsv(p[Keys.EQ_BANDS] ?: "0,0,0,0,0,0,0,0,0,0"),
                roomSurroundMode = RoomSurroundMode.fromId(p[Keys.SURROUND] ?: "stereo"),
                bassBoost = safeFloat(p[Keys.BASS] ?: 0f, 0f, 1f, 0f),
                stereoWidth = safeFloat(p[Keys.WIDTH] ?: 1.0f, 0.5f, 1.8f, 1.0f),
                crossfeed = safeFloat(p[Keys.CROSSFEED] ?: 0f, 0f, 1f, 0f),
                reverbAmount = safeFloat(p[Keys.REVERB] ?: 0f, 0f, 1f, 0f),
                orbit8dEnabled = p[Keys.ORBIT_8D] ?: false,
                dualOutputEnabled = p[Keys.DUAL_OUT] ?: false,
                selectedExternalDeviceId = p[Keys.EXT_DEV_ID]?.takeIf { it > 0 },
                speakerVolume = safeFloat(p[Keys.SPK_VOL] ?: 1.0f, 0f, 1.5f, 1.0f),
                externalVolume = safeFloat(p[Keys.EXT_VOL] ?: 1.0f, 0f, 1.5f, 1.0f),
                volumesLinked = p[Keys.VOL_LINKED] ?: true,
                lastTrackId = p[Keys.LAST_TRACK] ?: "",
                ytCookie = p[Keys.YT_COOKIE] ?: "",
                ytAccountName = p[Keys.YT_NAME] ?: "",
                ytChannelHandle = p[Keys.YT_HANDLE] ?: "",
                ytPhotoUrl = p[Keys.YT_PHOTO] ?: "",
                ytAuthUser = p[Keys.YT_AUTH_USER] ?: "0",
                ytPageId = p[Keys.YT_PAGE_ID] ?: "",
                ytVisitorData = p[Keys.YT_VISITOR_DATA] ?: "",
                ytClientVersion = p[Keys.YT_CLIENT_VER] ?: ""
            )
        }

    suspend fun setTheme(mode: ThemeMode) = context.auralisDataStore.edit { it[Keys.THEME] = mode.id }
    suspend fun setAccent(preset: AccentPreset) = context.auralisDataStore.edit { it[Keys.ACCENT] = preset.id }
    suspend fun setNowPlayingStyle(style: NowPlayingStyle) = context.auralisDataStore.edit { it[Keys.NP_STYLE] = style.id }
    suspend fun setControlLayout(layout: PlayerControlLayout) = context.auralisDataStore.edit { it[Keys.CONTROL_LAYOUT] = layout.id }
    suspend fun setSeekbarStyle(style: SeekbarStyle) = context.auralisDataStore.edit { it[Keys.SEEKBAR_STYLE] = style.id }

    suspend fun setPlayerCustomization(
        bgStyle: PlayerBgStyle,
        cornerStyle: ArtworkCornerStyle,
        haptics: Boolean,
        lyricsFontSp: Float,
        lyricsBlur: Boolean,
        tabletPanel: Boolean
    ) = context.auralisDataStore.edit {
        it[Keys.PLAYER_BG] = bgStyle.id
        it[Keys.ART_CORNER] = cornerStyle.id
        it[Keys.HAPTICS] = haptics
        it[Keys.LYRICS_FONT] = safeFloat(lyricsFontSp, 18f, 34f, 26f)
        it[Keys.LYRICS_BLUR] = lyricsBlur
        it[Keys.TABLET_PANEL] = tabletPanel
    }

    suspend fun setAmbient(mode: AmbientEffectMode, intensity: Float, spread: Float, smoothing: Float) =
        context.auralisDataStore.edit {
            it[Keys.AMBIENT_MODE] = mode.id
            it[Keys.AMBIENT_INTENSITY] = safeFloat(intensity, 0f, 1f, 0.85f)
            it[Keys.AMBIENT_SPREAD] = safeFloat(spread, 0.2f, 1f, 0.82f)
            it[Keys.AMBIENT_SMOOTHING] = safeFloat(smoothing, 0.05f, 0.6f, 0.20f)
        }

    suspend fun setAmbientOptions(floatingFrame: Boolean, perf: AmbientPerfProfile, autoDim: Boolean) =
        context.auralisDataStore.edit {
            it[Keys.AMBIENT_FRAME] = floatingFrame
            it[Keys.AMBIENT_PERF] = perf.id
            it[Keys.AMBIENT_AUTODIM] = autoDim
        }

    suspend fun setVideoColor(preset: VideoColorPreset) = context.auralisDataStore.edit { it[Keys.VIDEO_COLOR] = preset.id }
    suspend fun setSubtitleStyle(sizeSp: Float, boxed: Boolean) = context.auralisDataStore.edit {
        it[Keys.SUB_SIZE] = safeFloat(sizeSp, 13f, 34f, 19f)
        it[Keys.SUB_BOXED] = boxed
    }

    suspend fun setSubdlApiKey(key: String) = context.auralisDataStore.edit { it[Keys.SUBDL_KEY] = key.trim() }

    suspend fun saveYtSession(
        cookie: String,
        name: String,
        handle: String = "",
        photoUrl: String = "",
        authUser: String = "0",
        pageId: String = "",
        visitorData: String = "",
        clientVersion: String = ""
    ) =
        context.auralisDataStore.edit {
            it[Keys.YT_COOKIE] = cookie
            it[Keys.YT_NAME] = name
            it[Keys.YT_HANDLE] = handle
            it[Keys.YT_PHOTO] = photoUrl
            it[Keys.YT_AUTH_USER] = authUser.ifBlank { "0" }
            it[Keys.YT_PAGE_ID] = pageId
            it[Keys.YT_VISITOR_DATA] = visitorData
            it[Keys.YT_CLIENT_VER] = clientVersion
        }

    suspend fun clearYtSession() = context.auralisDataStore.edit {
        it.remove(Keys.YT_COOKIE)
        it.remove(Keys.YT_NAME)
        it.remove(Keys.YT_HANDLE)
        it.remove(Keys.YT_PHOTO)
        it.remove(Keys.YT_AUTH_USER)
        it.remove(Keys.YT_PAGE_ID)
        it.remove(Keys.YT_VISITOR_DATA)
        it.remove(Keys.YT_CLIENT_VER)
    }

    suspend fun saveAudioSettings(
        gapless: Boolean,
        crossfadeSec: Int,
        replayGain: Boolean = false,
        btDelayMs: Int,
        eqEnabled: Boolean,
        eqPreset: String,
        eqBands: List<Float>,
        surround: RoomSurroundMode,
        bass: Float,
        width: Float,
        crossfeed: Float,
        reverbAmount: Float = 0f,
        orbit8dEnabled: Boolean = false,
        dualOutputEnabled: Boolean = false,
        selectedExternalDeviceId: Int? = null,
        speakerVolume: Float = 1.0f,
        externalVolume: Float = 1.0f,
        volumesLinked: Boolean = true
    ) = context.auralisDataStore.edit {
        it[Keys.GAPLESS] = gapless
        it[Keys.CROSSFADE] = crossfadeSec.coerceIn(0, 12)
        it[Keys.REPLAYGAIN] = replayGain
        it[Keys.BT_DELAY] = btDelayMs.coerceIn(0, 500)
        it[Keys.EQ_ENABLED] = eqEnabled
        it[Keys.EQ_PRESET] = eqPreset
        val normalized = List(10) { idx ->
            eqBands.getOrElse(idx) { 0f }.let { f -> if (f.isFinite()) f.coerceIn(-12f, 12f) else 0f }
        }
        it[Keys.EQ_BANDS] = normalized.joinToString(",") { v -> String.format(Locale.US, "%.1f", v) }
        it[Keys.SURROUND] = surround.id
        it[Keys.BASS] = safeFloat(bass, 0f, 1f, 0f)
        it[Keys.WIDTH] = safeFloat(width, 0.5f, 1.8f, 1.0f)
        it[Keys.CROSSFEED] = safeFloat(crossfeed, 0f, 1f, 0f)
        it[Keys.REVERB] = safeFloat(reverbAmount, 0f, 1f, 0f)
        it[Keys.ORBIT_8D] = orbit8dEnabled
        it[Keys.DUAL_OUT] = dualOutputEnabled
        if (selectedExternalDeviceId != null && selectedExternalDeviceId > 0) {
            it[Keys.EXT_DEV_ID] = selectedExternalDeviceId
        } else {
            it.remove(Keys.EXT_DEV_ID)
        }
        it[Keys.SPK_VOL] = safeFloat(speakerVolume, 0f, 1.5f, 1.0f)
        it[Keys.EXT_VOL] = safeFloat(externalVolume, 0f, 1.5f, 1.0f)
        it[Keys.VOL_LINKED] = volumesLinked
    }

    suspend fun saveLastTrackId(id: String) = context.auralisDataStore.edit { it[Keys.LAST_TRACK] = id }

    suspend fun restoreFromBackup(
        theme: ThemeMode,
        accent: AccentPreset,
        npStyle: NowPlayingStyle,
        ambient: AmbientEffectMode,
        intensity: Float,
        spread: Float,
        smoothing: Float,
        floatingFrame: Boolean,
        perf: AmbientPerfProfile,
        autoDim: Boolean,
        videoColorPreset: VideoColorPreset = VideoColorPreset.STANDARD,
        subtitleSizeSp: Float = 19f,
        subtitleBoxed: Boolean = false,
        gapless: Boolean,
        crossfadeSec: Int,
        replayGain: Boolean,
        btDelayMs: Int,
        eqEnabled: Boolean,
        eqPreset: String,
        eqBandsCsv: String,
        surround: RoomSurroundMode,
        bass: Float,
        width: Float,
        crossfeed: Float,
        reverbAmount: Float = 0f,
        orbit8dEnabled: Boolean = false,
        dualOutputEnabled: Boolean = false,
        speakerVolume: Float = 1.0f,
        externalVolume: Float = 1.0f,
        volumesLinked: Boolean = true,
        controlLayout: PlayerControlLayout = PlayerControlLayout.CLASSIC,
        seekbarStyle: SeekbarStyle = SeekbarStyle.WAVY,
        playerBgStyle: PlayerBgStyle = PlayerBgStyle.FLUID_ARTWORK,
        artCornerStyle: ArtworkCornerStyle = ArtworkCornerStyle.ROUNDED,
        hapticsEnabled: Boolean = true,
        lyricsFontSizeSp: Float = 26f,
        lyricsBlurInactive: Boolean = true,
        tabletFloatingPanel: Boolean = true
    ) = context.auralisDataStore.edit {
        it[Keys.THEME] = theme.id
        it[Keys.ACCENT] = accent.id
        it[Keys.NP_STYLE] = npStyle.id
        it[Keys.CONTROL_LAYOUT] = controlLayout.id
        it[Keys.SEEKBAR_STYLE] = seekbarStyle.id
        it[Keys.PLAYER_BG] = playerBgStyle.id
        it[Keys.ART_CORNER] = artCornerStyle.id
        it[Keys.HAPTICS] = hapticsEnabled
        it[Keys.LYRICS_FONT] = safeFloat(lyricsFontSizeSp, 18f, 34f, 26f)
        it[Keys.LYRICS_BLUR] = lyricsBlurInactive
        it[Keys.TABLET_PANEL] = tabletFloatingPanel
        it[Keys.AMBIENT_MODE] = ambient.id
        it[Keys.AMBIENT_INTENSITY] = safeFloat(intensity, 0f, 1f, 0.85f)
        it[Keys.AMBIENT_SPREAD] = safeFloat(spread, 0.2f, 1f, 0.82f)
        it[Keys.AMBIENT_SMOOTHING] = safeFloat(smoothing, 0.05f, 0.6f, 0.20f)
        it[Keys.AMBIENT_FRAME] = floatingFrame
        it[Keys.AMBIENT_PERF] = perf.id
        it[Keys.AMBIENT_AUTODIM] = autoDim
        it[Keys.VIDEO_COLOR] = videoColorPreset.id
        it[Keys.SUB_SIZE] = safeFloat(subtitleSizeSp, 13f, 34f, 19f)
        it[Keys.SUB_BOXED] = subtitleBoxed
        it[Keys.GAPLESS] = gapless
        it[Keys.CROSSFADE] = crossfadeSec.coerceIn(0, 12)
        it[Keys.REPLAYGAIN] = replayGain
        it[Keys.BT_DELAY] = btDelayMs.coerceIn(0, 500)
        it[Keys.EQ_ENABLED] = eqEnabled
        it[Keys.EQ_PRESET] = eqPreset
        it[Keys.EQ_BANDS] = normalizeEqCsv(eqBandsCsv)
        it[Keys.SURROUND] = surround.id
        it[Keys.BASS] = safeFloat(bass, 0f, 1f, 0f)
        it[Keys.WIDTH] = safeFloat(width, 0.5f, 1.8f, 1.0f)
        it[Keys.CROSSFEED] = safeFloat(crossfeed, 0f, 1f, 0f)
        it[Keys.REVERB] = safeFloat(reverbAmount, 0f, 1f, 0f)
        it[Keys.ORBIT_8D] = orbit8dEnabled
        it[Keys.DUAL_OUT] = dualOutputEnabled
        it[Keys.SPK_VOL] = safeFloat(speakerVolume, 0f, 1.5f, 1.0f)
        it[Keys.EXT_VOL] = safeFloat(externalVolume, 0f, 1.5f, 1.0f)
        it[Keys.VOL_LINKED] = volumesLinked
    }
}
