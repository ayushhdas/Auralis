package com.auralis.player.data.library

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Smart MediaStore scanner that separates real music from voice notes, SFX clips,
 * ringtones, and short alerts without false-positives on legitimate album/record folders.
 */
class LocalMediaRepository(private val context: Context) {

    companion object {
        private val JUNK_FOLDER_SEGMENTS = setOf(
            "whatsapp audio", "whatsapp voice notes", "whatsapp", "telegram audio", "telegram",
            "voice recorder", "voicerecorder", "recordings", "call recordings", "callrecord",
            "ringtones", "alarms", "notifications", "sfx", "sound effects", "capcut",
            "kinemaster", "inshot", "cache", "tmp", "temp"
        )
        private val JUNK_TITLE_REGEX = Regex(
            "(^whatsapp audio|^ptt-|^aud-\\d{8}|^record_|^call_|^fx$|^mus\\s|^sfx\\b|^voice\\s)",
            RegexOption.IGNORE_CASE
        )
        private val RANDOM_ID_REGEX = Regex("^[A-Za-z0-9_-]{16,}$")
        private val EXT_REGEX = Regex("\\.(mp3|m4a|flac|wav|opus|ogg|aac|mp4|mkv|webm)$", RegexOption.IGNORE_CASE)
        private val TAG_BRACKET_REGEX = Regex(
            "\\s*\\[[^\\]]*?(youtube|tubripper|y2mate|spotdown|320kbps|[a-zA-Z0-9_-]{11})[^\\]]*]",
            RegexOption.IGNORE_CASE
        )
        private val DUP_SUFFIX_REGEX = Regex("\\s*\\([1-9]\\)$")
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        fun isLikelyJunk(title: String, folderPath: String, fullPath: String, durationMs: Long): Boolean {
            if (durationMs < 20_000L) return true
            val lowFolder = folderPath.trim().lowercase(Locale.ROOT)
            val segments = fullPath.lowercase(Locale.ROOT).split('/', '\\').filter { it.isNotBlank() }
            if (lowFolder in JUNK_FOLDER_SEGMENTS || segments.any { it in JUNK_FOLDER_SEGMENTS }) return true
            val cleaned = cleanTitle(title)
            if (JUNK_TITLE_REGEX.containsMatchIn(cleaned)) return true
            // Catch random YouTube-ID-only filenames like "WVV4QTxAA1yTknk5abcd.mp3"
            if (!cleaned.contains(' ') && RANDOM_ID_REGEX.matches(cleaned)) return true
            return false
        }

        fun cleanTitle(raw: String): String = raw
            .replace('_', ' ')
            .replace(EXT_REGEX, "")
            .replace(TAG_BRACKET_REGEX, "")
            .replace(DUP_SUFFIX_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    suspend fun scanAudioTracks(includeJunk: Boolean = false): Result<List<TrackItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = mutableListOf<TrackItem>()
            val seenDedup = HashSet<String>()
            val collection = if (Build.VERSION.SDK_INT >= 29) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

            val projection = buildList {
                add(MediaStore.Audio.Media._ID)
                add(MediaStore.Audio.Media.TITLE)
                add(MediaStore.Audio.Media.ARTIST)
                add(MediaStore.Audio.Media.ALBUM)
                add(MediaStore.Audio.Media.ALBUM_ID)
                add(MediaStore.Audio.Media.DURATION)
                add(MediaStore.Audio.Media.MIME_TYPE)
                add(MediaStore.Audio.Media.SIZE)
                add(MediaStore.Audio.Media.DATE_ADDED)
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
                if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Audio.Media.RELATIVE_PATH)
            }.toTypedArray()

            val selection = buildString {
                append("${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000")
                if (Build.VERSION.SDK_INT >= 29) {
                    append(" AND ${MediaStore.Audio.Media.IS_PENDING} = 0")
                }
            }

            val artBase = Uri.parse("content://media/external/audio/albumart")
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idC = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val tC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val aC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val alC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val aidC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val dC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val adC = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                @Suppress("DEPRECATION")
                val pC = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relC = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1

                while (c.moveToNext()) {
                    val id = c.getLong(idC)
                    val path = if (pC >= 0) c.getString(pC).orEmpty() else ""
                    val rel = if (relC >= 0) c.getString(relC).orEmpty() else ""
                    val folder = rel.trimEnd('/').substringAfterLast('/').ifBlank {
                        File(path).parentFile?.name ?: "Music"
                    }
                    val fullForFilter = rel.ifBlank { path }
                    val durMs = c.getLong(dC)
                    val rawTitle = c.getString(tC).orEmpty().ifBlank { File(path).nameWithoutExtension }
                    val title = cleanTitle(rawTitle)
                    if (title.isBlank()) continue
                    if (!includeJunk && isLikelyJunk(rawTitle, folder, fullForFilter, durMs)) continue

                    val artist = c.getString(aC).orEmpty().let {
                        if (it.isBlank() || it.equals("<unknown>", true)) "Unknown Artist" else it.trim()
                    }
                    val album = c.getString(alC).orEmpty().let {
                        if (it.isBlank() || it.equals("<unknown>", true)) folder else it.trim()
                    }
                    // Include artist in dedup key so distinct tracks with same title aren't collapsed
                    val dedupKey = "${title.lowercase(Locale.ROOT)}|${artist.lowercase(Locale.ROOT)}|${durMs / 2000L}"
                    if (!includeJunk && !seenDedup.add(dedupKey)) continue

                    val size = c.getLong(sC)
                    val mime = c.getString(mC).orEmpty()
                    val bitrateKbps = if (durMs > 0L) ((size * 8L) / durMs).coerceIn(32L, 9999L).toInt() else 0
                    result.add(
                        TrackItem(
                            id = "local_$id",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durMs,
                            contentUri = ContentUris.withAppendedId(collection, id).toString(),
                            artworkUri = ContentUris.withAppendedId(artBase, c.getLong(aidC)).toString(),
                            folderPath = folder,
                            mimeType = mime,
                            bitrateKbps = bitrateKbps,
                            sampleRateHz = 0, // Populated accurately when played/inspected rather than fabricating 96kHz
                            sizeBytes = size,
                            dateAddedSec = c.getLong(adC),
                            source = TrackSource.LOCAL
                        )
                    )
                }
            }
            result.sortedWith(
                compareByDescending<TrackItem> { it.artist != "Unknown Artist" }
                    .thenByDescending { it.dateAddedSec }
            )
        }
    }

    suspend fun probeSampleRateHz(uri: String): Int = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 31) return@withContext 0
        runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, Uri.parse(uri))
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
            } finally {
                mmr.release()
            }
        }.getOrDefault(0)
    }

    suspend fun scanVideos(): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = mutableListOf<VideoItem>()
            val collection = if (Build.VERSION.SDK_INT >= 29) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val projection = buildList {
                add(MediaStore.Video.Media._ID)
                add(MediaStore.Video.Media.DISPLAY_NAME)
                add(MediaStore.Video.Media.TITLE)
                add(MediaStore.Video.Media.DURATION)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
                add(MediaStore.Video.Media.SIZE)
                add(MediaStore.Video.Media.DATE_ADDED)
                @Suppress("DEPRECATION")
                add(MediaStore.Video.Media.DATA)
                if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Video.Media.RELATIVE_PATH)
            }.toTypedArray()

            val selection = if (Build.VERSION.SDK_INT >= 29) "${MediaStore.Video.Media.IS_PENDING} = 0" else null

            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idC = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nC = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val tC = c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val dC = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val wC = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hC = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val sC = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val adC = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                @Suppress("DEPRECATION")
                val pC = c.getColumnIndex(MediaStore.Video.Media.DATA)
                val relC = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1

                while (c.moveToNext()) {
                    val id = c.getLong(idC)
                    val path = if (pC >= 0) c.getString(pC).orEmpty() else ""
                    val rel = if (relC >= 0) c.getString(relC).orEmpty() else ""
                    val folder = rel.trimEnd('/').substringAfterLast('/').ifBlank {
                        File(path).parentFile?.name ?: "Videos"
                    }
                    val display = c.getString(nC).orEmpty()
                    val title = cleanTitle(c.getString(tC).orEmpty().ifBlank { display.substringBeforeLast('.') })
                    val contentUri = ContentUris.withAppendedId(collection, id).toString()
                    result.add(
                        VideoItem(
                            id = "vid_$id",
                            title = title,
                            subtitle = folder,
                            contentUri = contentUri,
                            thumbnailUri = contentUri,
                            folderPath = folder,
                            durationMs = c.getLong(dC),
                            width = c.getInt(wC),
                            height = c.getInt(hC),
                            sizeBytes = c.getLong(sC),
                            dateAddedSec = c.getLong(adC),
                            isOnline = false,
                            sidecarSubtitlePath = findSidecarSubtitle(path)
                        )
                    )
                }
            }
            result
        }
    }

    private fun findSidecarSubtitle(videoPath: String): String? {
        if (videoPath.isBlank()) return null
        val f = File(videoPath)
        val dir = f.parentFile ?: return null
        val base = f.nameWithoutExtension
        for (ext in listOf("ass", "ssa", "srt", "vtt")) {
            val exact = File(dir, "$base.$ext")
            if (exact.exists() && exact.canRead()) return exact.absolutePath
            val en = File(dir, "$base.en.$ext")
            if (en.exists() && en.canRead()) return en.absolutePath
        }
        return null
    }
}
