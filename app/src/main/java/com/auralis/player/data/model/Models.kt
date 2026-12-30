package com.auralis.player.data.model

import androidx.compose.runtime.Immutable

enum class TrackSource {
    LOCAL,
    ONLINE,
    BUILT_IN
}

@Immutable
data class TrackItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val contentUri: String = "",
    val artworkUri: String? = null,
    val folderPath: String = "",
    val mimeType: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val sizeBytes: Long = 0L,
    val dateAddedSec: Long = 0L,
    val source: TrackSource = TrackSource.LOCAL,
    val onlineVideoId: String? = null,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val localCachePath: String? = null,
    val playCount: Int = 0
) {
    val isOnlineOnly: Boolean get() = source == TrackSource.ONLINE && localCachePath.isNullOrBlank()
    val effectiveUri: String get() = localCachePath?.takeIf { it.isNotBlank() } ?: contentUri

    val formatBadge: String
        get() {
            val ext = when {
                source == TrackSource.BUILT_IN -> "PCM"
                mimeType.contains("flac", true) || contentUri.endsWith(".flac", true) -> "FLAC"
                mimeType.contains("opus", true) || contentUri.endsWith(".opus", true) -> "OPUS"
                mimeType.contains("wav", true) || contentUri.endsWith(".wav", true) -> "WAV"
                mimeType.contains("alac", true) -> "ALAC"
                mimeType.contains("audio/mp4", true) || mimeType.contains("aac", true) || contentUri.endsWith(".m4a", true) -> "AAC"
                mimeType.contains("ogg", true) -> "OGG"
                mimeType.contains("mpeg", true) || contentUri.endsWith(".mp3", true) -> "MP3"
                source == TrackSource.ONLINE -> "STREAM"
                else -> "AUDIO"
            }
            return buildString {
                append(ext)
                if (sampleRateHz >= 88200) {
                    append(" · ${formatSampleRateKhz(sampleRateHz)}")
                } else if (bitrateKbps > 0) {
                    append(" · ${bitrateKbps}k")
                }
            }
        }
}

@Immutable
data class AlbumSummary(
    val name: String,
    val artist: String,
    val artworkUri: String?,
    val trackCount: Int,
    val totalDurationMs: Long,
    val tracks: List<TrackItem>
)

@Immutable
data class ArtistSummary(
    val name: String,
    val artworkUri: String?,
    val trackCount: Int,
    val tracks: List<TrackItem>
)

@Immutable
data class VideoItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val contentUri: String,
    val thumbnailUri: String? = null,
    val folderPath: String = "",
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val dateAddedSec: Long = 0L,
    val isOnline: Boolean = false,
    val onlineVideoId: String? = null,
    val lastPositionMs: Long = 0L,
    val sidecarSubtitlePath: String? = null
) {
    val resolutionBadge: String
        get() = when {
            height >= 2000 || width >= 3800 -> "4K"
            height >= 1350 || width >= 2400 -> "1440p"
            height >= 1000 || width >= 1850 -> "1080p"
            height >= 700 || width >= 1200 -> "720p"
            height > 0 -> "${height}p"
            isOnline -> "HD"
            else -> "SD"
        }
}

@Immutable
data class HomeShelf(
    val title: String,
    val subtitle: String = "",
    val tracks: List<TrackItem> = emptyList(),
    val videos: List<VideoItem> = emptyList()
)

@Immutable
data class YtPlaylistItem(
    val id: String,
    val playlistId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUri: String? = null,
    val trackCountLabel: String = ""
)

@Immutable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

@Immutable
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val isBackground: Boolean = false
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()
}

@Immutable
data class LyricsData(
    val trackKey: String,
    val provider: String,
    val lines: List<LyricLine>,
    val isWordSynced: Boolean,
    val rawText: String,
    val offsetMs: Long = 0L
) {
    val isSynced: Boolean get() = lines.any { it.startMs > 0L }
}

@Immutable
data class LyricsCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val provider: String,
    val durationSec: Int,
    val isWordSynced: Boolean,
    val isLineSynced: Boolean,
    val preview: String,
    val rawTtmlOrLrc: String
)

enum class RepeatMode { OFF, ALL, ONE }

enum class RoomSurroundMode(val id: String, val label: String, val description: String) {
    STEREO("stereo", "Pure Stereo", "Balanced full-range playback on every output"),
    VOCAL_FRONT("vocal_front", "Vocal Front", "Lead vocals on tablet, wide ambience on soundbar"),
    CROSSOVER_22("crossover", "2.2 Crossover", "Crisp mids/highs on tablet, deep bass on soundbar"),
    CINEMA_HALL("cinema", "Cinema Hall", "Spacious concert hall reverb & Haas widening"),
    LATE_NIGHT("night", "Late Night", "Gentle dynamic leveling for quiet listening");

    companion object {
        fun fromId(id: String): RoomSurroundMode = entries.firstOrNull { it.id == id } ?: STEREO
    }
}

enum class AmbientEffectMode(val id: String, val label: String, val subtitle: String) {
    NEON_RIM("neon_rim", "Neon Rim", "Vivid edge-matched split glow & subtle bottom strip"),
    AFTERGLOW_BEAMS("beams", "Afterglow", "Directional highlight blooms on deep OLED black"),
    PHILIPS_360("ambilight", "Ambilight 360°", "Smooth 32-zone continuous glow on all 4 edges"),
    YOUTUBE_SOFT("halo", "YouTube Soft", "Dreamy wide-radius ambient bleed around the video"),
    MIRROR_GLASS("mirror", "Midnight Glass", "Frosted blurred live reflection with dark vignette"),
    OFF("off", "Off (OLED)", "Pure pitch-black cinema background");

    companion object {
        fun fromId(id: String): AmbientEffectMode = when (id) {
            "neon_rim", "rim" -> NEON_RIM
            "beams", "beam", "afterglow" -> AFTERGLOW_BEAMS
            "ambilight" -> PHILIPS_360
            "aurora", "bokeh", "halo" -> YOUTUBE_SOFT
            "bias", "mirror", "spectrum", "prism", "pulse" -> MIRROR_GLASS
            "off" -> OFF
            else -> NEON_RIM
        }
    }
}

enum class VideoColorPreset(
    val id: String,
    val label: String,
    val contrast: Float,
    val brightness: Float,
    val saturation: Float
) {
    STANDARD("std", "Standard", 1.0f, 1.0f, 1.0f),
    CINEMA("cinema", "Cinema", 1.12f, 0.96f, 0.94f),
    VIVID("vivid", "Vivid HDR", 1.18f, 1.03f, 1.28f),
    NIGHT("night", "OLED Night", 1.08f, 0.82f, 0.88f);

    companion object {
        fun fromId(id: String): VideoColorPreset = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

enum class PlayerControlLayout(val id: String, val label: String, val tagline: String) {
    CLASSIC("classic", "Classic", "Wide pill play with round skip buttons"),
    ORBIT("orbit", "Orbit", "Circular playback buttons with bold center"),
    MOSAIC("mosaic", "Mosaic", "Asymmetric soft squircle controls"),
    FOCUS("focus", "Focus", "Open floating Apple Music–style icons"),
    GALLERY("gallery", "Gallery", "Soft square tonal playback buttons");

    companion object {
        fun fromId(id: String): PlayerControlLayout = when (id) {
            "apple" -> FOCUS
            "spotify" -> ORBIT
            "lastwave", "auralis", "classic" -> CLASSIC
            "vinyl" -> GALLERY
            else -> entries.firstOrNull { it.id == id } ?: CLASSIC
        }
    }
}

enum class SeekbarStyle(val id: String, val label: String) {
    WAVY("wavy", "Rolling Wave"),
    CLASSIC("classic", "Clean Bar"),
    WAVEFORM("waveform", "Waveform");

    companion object {
        fun fromId(id: String): SeekbarStyle = entries.firstOrNull { it.id == id } ?: WAVY
    }
}

enum class PlayerBgStyle(val id: String, val label: String) {
    FLUID_ARTWORK("fluid", "Fluid Artwork"),
    BLURRED_COVER("blur", "Blurred Art"),
    OLED_BLACK("oled", "OLED Black");

    companion object {
        fun fromId(id: String): PlayerBgStyle = when (id) {
            "mesh", "fluid" -> FLUID_ARTWORK
            else -> entries.firstOrNull { it.id == id } ?: FLUID_ARTWORK
        }
    }
}

enum class ArtworkCornerStyle(val id: String, val label: String, val radiusDp: Int) {
    ROUNDED("rounded", "Soft 24dp", 24),
    CRISP("crisp", "Crisp 14dp", 14),
    SQUARE("square", "Sharp 6dp", 6),
    CIRCLE("circle", "Circle", 260);

    companion object {
        fun fromId(id: String): ArtworkCornerStyle = entries.firstOrNull { it.id == id } ?: ROUNDED
    }
}

enum class NowPlayingStyle(val id: String, val label: String) {
    CANVAS("canvas", "Artwork"),
    VINYL("vinyl", "Vinyl"),
    SPECTRUM("spectrum", "Wave"),
    SPLIT_LYRICS("split", "Lyrics");

    companion object {
        fun fromId(id: String): NowPlayingStyle = when (id) {
            "classic" -> CANVAS
            else -> entries.firstOrNull { it.id == id } ?: CANVAS
        }
    }
}

@Immutable
data class YtMoodChip(
    val title: String,
    val params: String = "",
    val browseId: String = "FEmusic_home"
)

enum class AmbientPerfProfile(val id: String, val label: String, val delayMs: Long) {
    ECO("eco", "Eco 4 fps", 250L),
    BALANCED("balanced", "Balanced", 90L),
    CINEMA("cinema", "Cinema 16 fps", 60L);

    companion object {
        fun fromId(id: String): AmbientPerfProfile = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

@Immutable
data class DuplicateGroup(
    val key: String,
    val label: String,
    val tracks: List<TrackItem>
)

@Immutable
data class AudioEngineConfig(
    val dualOutputEnabled: Boolean = false,
    val speakerVolume: Float = 1.0f,
    val externalVolume: Float = 1.0f,
    val speakerMuted: Boolean = false,
    val externalMuted: Boolean = false,
    val volumesLinked: Boolean = false,
    val delayMs: Int = 220, // 0..500 ms BT compensation
    val selectedExternalDeviceId: Int? = null,
    val eqEnabled: Boolean = false,
    val eqBandsDb: List<Float> = List(10) { 0f },
    val eqPresetName: String = "Flat",
    val bassBoost: Float = 0f, // 0..1
    val stereoWidth: Float = 1.0f, // 0.5..1.8
    val headphoneCrossfeed: Float = 0f, // 0..1 BS2B
    val reverbAmount: Float = 0f, // 0..1
    val orbit8dEnabled: Boolean = false,
    val roomSurroundMode: RoomSurroundMode = RoomSurroundMode.STEREO,
    val crossoverHz: Float = 180f,
    val gaplessEnabled: Boolean = true,
    val crossfadeSeconds: Int = 0, // 0..12s true overlapping crossfade
    val replayGainEnabled: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val pitchSemitones: Float = 0f,
    val softLimiterEnabled: Boolean = true
)

@Immutable
data class ConnectedAudioDevice(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isBluetooth: Boolean,
    val isWiredOrUsb: Boolean,
    val isBuiltInSpeaker: Boolean
)

@Immutable
data class AudioDiagnostics(
    val sourceSampleRateHz: Int = 48000,
    val outputSampleRateHz: Int = 48000,
    val sourceChannels: Int = 2,
    val speakerRoutedName: String = "Tablet Speaker",
    val externalRoutedName: String = "None",
    val externalConnected: Boolean = false,
    val halWarning: String? = null,
    val activeCodec: String = "—",
    val activeBitDepth: String = "—",
    val activeSourceLabel: String = "—",
    val activeEqLabel: String = "Off",
    val replayGainActive: Boolean = false,
    val crossfadeActive: Boolean = false,
    val estimatedLatencyMs: Int = 0,
    val underrunCount: Long = 0L,
    val connectedOutputs: List<ConnectedAudioDevice> = emptyList()
)

@Immutable
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val trackIds: List<String>,
    val artworkUri: String? = null,
    val createdAtMs: Long = 0L
)

@Immutable
data class ListeningStats(
    val totalMinutes: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val topTracks: List<Pair<String, Int>> = emptyList(),
    val topArtists: List<Pair<String, Int>> = emptyList()
)

@Immutable
data class DownloadState(
    val trackId: String,
    val progress: Float, // 0..1
    val status: String
)

fun formatSampleRateKhz(sampleRateHz: Int): String {
    if (sampleRateHz <= 0) return ""
    return if (sampleRateHz % 1000 == 0) {
        "${sampleRateHz / 1000} kHz"
    } else {
        String.format(java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000.0)
    }
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", m, s)
    }
}
