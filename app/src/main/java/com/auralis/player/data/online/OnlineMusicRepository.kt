package com.auralis.player.data.online

import android.content.Context
import android.text.Html
import android.util.Base64
import android.util.Log
import com.auralis.player.data.model.HomeShelf
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

data class ResolvedAudioStream(
    val url: String,
    val bitrateKbps: Int,
    val mimeType: String,
    val durationMs: Long,
    val providerLabel: String = "Stream",
    val headers: Map<String, String> = emptyMap()
)

data class ResolvedVideoStream(
    val videoUrl: String,
    val audioUrl: String?,
    val resolutionLabel: String,
    val durationMs: Long,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val captionUrls: List<OnlineCaptionTrack>
)

data class OnlineCaptionTrack(
    val label: String,
    val languageCode: String,
    val url: String,
    val format: String
)

/**
 * Auralis v6.0 Multi-Source Online Engine:
 * - Curated Discovery: JioSaavn Top Charts + Global/Regional essentials
 * - Instant Playback: JioSaavn 160/320k direct CDN (strict Unicode+artist matching!)
 * - Full Coverage: YouTube Music InnerTube (WEB_REMIX + VISIONOS_1_02) + NewPipeExtractor
 */
class OnlineMusicRepository(private val context: Context) {
    companion object {
        private const val TAG = "OnlineMusicRepo"
        private const val SAAVN_API = "https://www.jiosaavn.com/api.php"
        private const val SAAVN_DES_KEY = "38346591"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val DESKTOP_UA = OkHttpNewPipeDownloader.USER_AGENT
        private const val VISION_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
        private const val MAX_JSON_BYTES = 6 * 1024 * 1024
        private const val MAX_STREAM_CACHE = 200
        private const val MAX_SAAVN_MAP = 600

        private val YT_V_REGEX = Regex("[?&]v=([a-zA-Z0-9_-]{11})(?![a-zA-Z0-9_-])")
        private val YT_SHORT_REGEX = Regex("(?:youtu\\.be/|youtube\\.com/(?:shorts|embed|live)/)([a-zA-Z0-9_-]{11})(?![a-zA-Z0-9_-])")
        private val YT_ID_ONLY_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
        private val UNICODE_STRIP_REGEX = Regex("[^\\p{L}\\p{N}]")
        private val VERSION_QUAL_REGEX = Regex("\\b(slowed|reverb|sped up|nightcore|8d|live|remix|mashup|cover|instrumental|karaoke|acoustic|unplugged|lofi|lo-fi)\\b", RegexOption.IGNORE_CASE)
        private val FEAT_REGEX = Regex("\\s+(?:feat\\.?|ft\\.?)\\b.*", RegexOption.IGNORE_CASE)
        private val QUALITY_SUFFIX_REGEX = Regex("_(?:96|160)(?=\\.(?:mp4|m4a|aac)(?:$|[?]))")
        private val THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+")

        fun extractVideoId(url: String?): String? {
            if (url.isNullOrBlank()) return null
            YT_V_REGEX.find(url)?.let { return it.groupValues[1] }
            YT_SHORT_REGEX.find(url)?.let { return it.groupValues[1] }
            YT_ID_ONLY_REGEX.find(url.trim())?.let { return it.value }
            return null
        }

        fun decodeHtmlText(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            // Decode entities once without stripping literal <...> like "<3"
            return raw
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .trim()
        }

        fun decryptSaavnUrl(encryptedUrl: String, want320: Boolean = true): String {
            if (encryptedUrl.isBlank()) return ""
            val plain = if (encryptedUrl.startsWith("http")) {
                encryptedUrl
            } else {
                runCatching {
                    val key = SecretKeySpec(SAAVN_DES_KEY.toByteArray(Charsets.UTF_8), "DES")
                    val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, key)
                    String(cipher.doFinal(Base64.decode(encryptedUrl, Base64.DEFAULT)), Charsets.UTF_8).trim()
                }.getOrDefault("")
            }
            if (plain.isBlank()) return ""
            var https = if (plain.startsWith("http://")) "https://" + plain.removePrefix("http://") else plain
            if (!https.startsWith("https://")) return ""
            if (want320) {
                https = QUALITY_SUFFIX_REGEX.replace(https, "_320")
            }
            return https
        }

        fun normalizeSearchQuery(raw: String): String = raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .trim()
    }

    private val client = NewPipeBootstrap.sharedHttpClient
    private val cacheDir = File(context.filesDir, "offline_tracks").apply { mkdirs() }

    private val streamCache = object : LinkedHashMap<String, Pair<ResolvedAudioStream, Long>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<ResolvedAudioStream, Long>>?): Boolean =
            size > MAX_STREAM_CACHE
    }
    private val saavnDirectUrlMap = object : LinkedHashMap<String, Pair<String, Int>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Int>>?): Boolean =
            size > MAX_SAAVN_MAP
    }

    private val visitorLock = Any()
    @Volatile private var cachedVisitorData: String = ""
    @Volatile private var cachedClientVersion: String = "1.20261201.01.00"
    @Volatile private var visitorFetchedAt: Long = 0L
    @Volatile private var visitorFailedAt: Long = 0L

    fun invalidateStreamCache(trackId: String) {
        synchronized(streamCache) { streamCache.remove(trackId) }
    }

    private fun getCachedStream(trackId: String, now: Long): ResolvedAudioStream? = synchronized(streamCache) {
        val hit = streamCache[trackId] ?: return null
        if (now < hit.second) hit.first else {
            streamCache.remove(trackId); null
        }
    }

    private fun putCachedStream(trackId: String, stream: ResolvedAudioStream, expMs: Long) = synchronized(streamCache) {
        streamCache[trackId] = stream to expMs
    }

    private fun safeCacheFileStem(trackId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(trackId.toByteArray(Charsets.UTF_8))
        return buildString(20) {
            for (i in 0 until 10) append("%02x".format(digest[i]))
        }
    }

    suspend fun fetchDiscoverShelves(): List<HomeShelf> = withContext(Dispatchers.IO) {
        val shelves = mutableListOf<HomeShelf>()
        val launch = getJson(
            "$SAAVN_API?__call=webapi.getLaunchData&api_version=4&_format=json&_marker=0&ctx=web6dot0",
            cookie = "L=english%2Chindi"
        ) ?: return@withContext emptyList()

        val charts = launch.optJSONArray("charts") ?: JSONArray()
        val chartIds = mutableListOf<Pair<String, String>>()
        for (i in 0 until minOf(charts.length(), 4)) {
            val c = charts.optJSONObject(i) ?: continue
            val id = c.optString("id")
            val title = decodeHtmlText(c.optString("title"))
            if (id.isNotBlank() && title.isNotBlank()) chartIds.add(id to title)
        }

        coroutineScope {
            val chartJobs = chartIds.take(3).map { (cid, ctitle) ->
                async {
                    val tracks = fetchSaavnPlaylistTracks(cid, limit = 16)
                    if (tracks.isNotEmpty()) HomeShelf(ctitle, "Curated chart · High quality", tracks = tracks) else null
                }
            }
            val globalJob = async {
                val t = searchSaavn("The Weeknd Taylor Swift Dua Lipa Billie Eilish", limit = 14)
                if (t.isNotEmpty()) HomeShelf("Global Essentials", "Official studio releases", tracks = t) else null
            }
            val chillJob = async {
                val t = searchSaavn("Arijit Singh Pritam Late Night", limit = 14)
                if (t.isNotEmpty()) HomeShelf("Late-Night India", "Smooth evening soundtracks", tracks = t) else null
            }

            chartJobs.forEach { it.await()?.let(shelves::add) }
            globalJob.await()?.let(shelves::add)
            chillJob.await()?.let(shelves::add)
        }

        shelves
    }

    suspend fun searchMusic(rawQuery: String): List<TrackItem> = withContext(Dispatchers.IO) {
        val query = normalizeSearchQuery(rawQuery)
        if (query.isBlank()) return@withContext emptyList()

        val (saavnResults, ytmResults) = coroutineScope {
            val sj = async { runCatching { searchSaavn(query, limit = 15) }.getOrDefault(emptyList()) }
            val yj = async { runCatching { searchInnerTubeMusic(query) }.getOrDefault(emptyList()) }
            sj.await() to yj.await()
        }

        val combined = mutableListOf<TrackItem>()
        combined.addAll(saavnResults)
        fun dedupKey(t: TrackItem): String {
            val ti = t.title.lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
            val ar = t.artist.substringBefore(",").lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
            return "$ti|$ar"
        }
        val seenKeys = saavnResults.mapTo(HashSet(), ::dedupKey)
        for (yt in ytmResults) {
            if (dedupKey(yt) !in seenKeys) combined.add(yt)
        }
        combined
    }

    suspend fun searchVideos(query: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val q = normalizeSearchQuery(query)
        if (q.isBlank()) return@withContext emptyList()
        NewPipeBootstrap.ensureInitialized()
        try {
            val yt = ServiceList.YouTube
            val extractor = yt.getSearchExtractor(q)
            extractor.fetchPage()
            extractor.initialPage.items.filterIsInstance<StreamInfoItem>().take(24).mapNotNull { item ->
                val vid = extractVideoId(item.url) ?: return@mapNotNull null
                val thumb = item.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.startsWith("https://") }
                    ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                VideoItem(
                    id = "ytvid_$vid",
                    title = item.name.orEmpty().ifBlank { "Untitled Video" },
                    subtitle = item.uploaderName.orEmpty(),
                    contentUri = "https://www.youtube.com/watch?v=$vid",
                    thumbnailUri = thumb,
                    durationMs = item.duration.coerceAtLeast(0L) * 1000L,
                    isOnline = true,
                    onlineVideoId = vid
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Video search failed", e)
            emptyList()
        }
    }

    suspend fun resolveAudioStream(track: TrackItem): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        getCachedStream(track.id, now)?.let { return@withContext it }

        if (track.id.startsWith("saavn_")) {
            synchronized(saavnDirectUrlMap) { saavnDirectUrlMap[track.id] }?.let { (enc, kbps) ->
                val direct = decryptSaavnUrl(enc, want320 = kbps >= 320)
                if (direct.startsWith("https://")) {
                    val res = ResolvedAudioStream(direct, kbps, "audio/mp4", track.durationMs, "JioSaavn ${kbps}k")
                    putCachedStream(track.id, res, now + 3 * 60 * 60 * 1000L)
                    return@withContext res
                }
            }
            val sid = track.id.removePrefix("saavn_")
            val fetched = resolveSaavnBySongId(sid)
            if (fetched != null) {
                putCachedStream(track.id, fetched, now + 3 * 60 * 60 * 1000L)
                return@withContext fetched
            }
        }

        // Only match YouTube tracks to JioSaavn when version/title/artist strictly match
        val matchSaavn = runCatching { findExactSaavnStream(track.title, track.artist) }.getOrNull()
        if (matchSaavn != null) {
            putCachedStream(track.id, matchSaavn, now + 3 * 60 * 60 * 1000L)
            return@withContext matchSaavn
        }

        val vid = track.onlineVideoId ?: return@withContext null
        val vision = runCatching { resolveVisionOsAudio(vid) }.getOrNull()
        if (vision != null) {
            putCachedStream(track.id, vision, now + 2 * 60 * 60 * 1000L)
            return@withContext vision
        }

        val np = runCatching { resolveNewPipeAudio(vid) }.getOrNull()
        if (np != null) {
            putCachedStream(track.id, np, now + 2 * 60 * 60 * 1000L)
            return@withContext np
        }
        null
    }

    suspend fun resolveVideoStream(videoId: String): ResolvedVideoStream? = withContext(Dispatchers.IO) {
        NewPipeBootstrap.ensureInitialized()
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            val muxed = info.videoStreams.filter { it.content.startsWith("https://") && it.isUrl }.maxByOrNull { it.height }
            val adaptive = info.videoOnlyStreams.filter { it.content.startsWith("https://") && it.isUrl && it.height in 144..2160 }.maxByOrNull { it.height }
            val audio = info.audioStreams.filter { it.content.startsWith("https://") && it.isUrl }.maxByOrNull { it.averageBitrate }
            val captions = info.subtitles.mapNotNull { sub ->
                if (!sub.isUrl || !sub.content.startsWith("https://")) return@mapNotNull null
                OnlineCaptionTrack(
                    label = sub.displayLanguageName ?: sub.languageTag ?: "Subtitles",
                    languageCode = sub.languageTag ?: "en",
                    url = sub.content,
                    format = sub.format?.suffix ?: "vtt"
                )
            }
            val durMs = info.duration.coerceAtLeast(0L) * 1000L
            val thumb = info.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.startsWith("https://") }
            if (adaptive != null && audio != null && (muxed == null || adaptive.height > muxed.height)) {
                ResolvedVideoStream(adaptive.content, audio.content, "${adaptive.height}p", durMs, info.name.orEmpty(), info.uploaderName.orEmpty(), thumb, captions)
            } else if (muxed != null) {
                ResolvedVideoStream(muxed.content, null, "${muxed.height}p", durMs, info.name.orEmpty(), info.uploaderName.orEmpty(), thumb, captions)
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "resolveVideoStream failed for $videoId", e)
            null
        }
    }

    suspend fun fetchRelatedTracks(track: TrackItem): List<TrackItem> = withContext(Dispatchers.IO) {
        val vid = track.onlineVideoId
        if (vid != null && !track.id.startsWith("saavn_")) {
            NewPipeBootstrap.ensureInitialized()
            val yt = runCatching {
                val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$vid")
                info.relatedItems.filterIsInstance<StreamInfoItem>()
                    .filter { it.duration > 0L }
                    .take(12).mapNotNull { item ->
                        val rvid = extractVideoId(item.url) ?: return@mapNotNull null
                        val thumb = item.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.startsWith("https://") }
                            ?: "https://i.ytimg.com/vi/$rvid/hqdefault.jpg"
                        TrackItem(
                            id = "yt_$rvid",
                            title = item.name.orEmpty().ifBlank { "Track" },
                            artist = item.uploaderName.orEmpty().ifBlank { "Artist" },
                            durationMs = item.duration.coerceAtLeast(0L) * 1000L,
                            contentUri = "auralis://yt/$rvid",
                            artworkUri = thumb,
                            source = TrackSource.ONLINE,
                            onlineVideoId = rvid
                        )
                    }
            }.getOrDefault(emptyList())
            if (yt.isNotEmpty()) return@withContext yt
        }
        val query = track.artist.takeIf { it.isNotBlank() && !it.equals("Artist", true) } ?: track.title
        if (query.isBlank()) return@withContext emptyList()
        searchSaavn(query, limit = 12).filter { it.id != track.id }
    }

    suspend fun downloadTrackOffline(track: TrackItem, onProgress: (Float) -> Unit): String? = withContext(Dispatchers.IO) {
        val stem = safeCacheFileStem(track.id)
        // Return existing valid file regardless of extension
        for (ext in listOf("m4a", "webm", "opus", "mp3")) {
            val existing = File(cacheDir, "$stem.$ext")
            if (existing.exists() && existing.length() > 32_000L) {
                onProgress(1f)
                return@withContext existing.absolutePath
            }
        }
        val stream = resolveAudioStream(track) ?: return@withContext null
        if (!stream.url.startsWith("https://")) return@withContext null
        val ext = when {
            stream.mimeType.contains("webm", true) -> "webm"
            stream.mimeType.contains("opus", true) -> "opus"
            stream.mimeType.contains("mpeg", true) -> "mp3"
            else -> "m4a"
        }
        val target = File(cacheDir, "$stem.$ext")
        val tmp = File(cacheDir, "$stem.part")

        try {
            val reqBuilder = Request.Builder().url(stream.url).header("User-Agent", DESKTOP_UA)
            stream.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val total = body.contentLength()
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16384)
                    var done = 0L
                    val inp = body.byteStream()
                    while (currentCoroutineContext().isActive) {
                        val read = inp.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0L) {
                            onProgress((done.toFloat() / total).coerceIn(0f, 0.99f))
                        } else {
                            onProgress(0.5f)
                        }
                    }
                }
                if (!currentCoroutineContext().isActive) {
                    tmp.delete(); return@withContext null
                }
                if (total > 0L && tmp.length() < total) {
                    tmp.delete(); return@withContext null
                }
                if (tmp.length() < 32_000L) {
                    tmp.delete(); return@withContext null
                }
                if (tmp.renameTo(target)) {
                    onProgress(1f)
                    target.absolutePath
                } else {
                    tmp.delete(); null
                }
            }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Offline download failed for ${track.id}", e)
            tmp.delete()
            null
        }
    }

    private fun fetchSaavnPlaylistTracks(listId: String, limit: Int): List<TrackItem> {
        val encId = URLEncoder.encode(listId, "UTF-8")
        val root = getJson("$SAAVN_API?__call=playlist.getDetails&listid=$encId&api_version=4&_format=json&_marker=0&ctx=web6dot0") ?: return emptyList()
        val arr = root.optJSONArray("list") ?: return emptyList()
        val out = mutableListOf<TrackItem>()
        for (i in 0 until minOf(arr.length(), limit)) {
            parseSaavnSong(arr.optJSONObject(i))?.let(out::add)
        }
        return out
    }

    private fun searchSaavn(query: String, limit: Int): List<TrackItem> {
        val qEnc = URLEncoder.encode(query, "UTF-8")
        val root = getJson("$SAAVN_API?__call=search.getResults&api_version=4&_format=json&_marker=0&ctx=web6dot0&p=1&n=$limit&q=$qEnc") ?: return emptyList()
        val arr = root.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<TrackItem>()
        for (i in 0 until arr.length()) {
            parseSaavnSong(arr.optJSONObject(i))?.let(out::add)
        }
        return out
    }

    private fun parseSaavnSong(obj: JSONObject?): TrackItem? {
        if (obj == null) return null
        val sid = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = decodeHtmlText(obj.optString("title").ifBlank { obj.optString("song") }).takeIf { it.isNotBlank() } ?: return null
        val more = obj.optJSONObject("more_info") ?: JSONObject()
        val artistRaw = more.optJSONObject("artistMap")?.optJSONArray("primary_artists")?.let { arr ->
            (0 until minOf(arr.length(), 3)).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
                .joinToString(", ")
        }.orEmpty().ifBlank { more.optString("singers") }.ifBlank { obj.optString("subtitle") }
        val artist = decodeHtmlText(artistRaw).ifBlank { "Artist" }
        val album = decodeHtmlText(more.optString("album").ifBlank { obj.optString("album") })
        val durSec = more.optString("duration").toLongOrNull() ?: obj.optString("duration").toLongOrNull() ?: 0L
        val rawImg = obj.optString("image").replace("-150x150", "-500x500").replace("-50x50", "-500x500")
        val img = if (rawImg.startsWith("http://")) "https://" + rawImg.removePrefix("http://") else rawImg
        val enc = more.optString("encrypted_media_url").ifBlank { obj.optString("encrypted_media_url") }
        val has320 = more.optString("320kbps", obj.optString("320kbps")).equals("true", true)
        val kbps = if (has320) 320 else 160
        val id = "saavn_$sid"
        if (enc.isNotBlank()) synchronized(saavnDirectUrlMap) { saavnDirectUrlMap[id] = enc to kbps }

        return TrackItem(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durSec * 1000L,
            contentUri = "auralis://saavn/$sid",
            artworkUri = img.takeIf { it.startsWith("https://") },
            mimeType = "audio/mp4",
            bitrateKbps = kbps,
            source = TrackSource.ONLINE,
            onlineVideoId = sid
        )
    }

    private fun resolveSaavnBySongId(songId: String): ResolvedAudioStream? {
        val encId = URLEncoder.encode(songId, "UTF-8")
        val root = getJson("$SAAVN_API?__call=song.getDetails&pids=$encId&api_version=4&_format=json&_marker=0&ctx=web6dot0") ?: return null
        val song = root.optJSONArray("songs")?.optJSONObject(0)
            ?: root.optJSONObject("songs")?.optJSONObject(songId)
            ?: root.optJSONObject(songId)
            ?: return null
        val more = song.optJSONObject("more_info") ?: JSONObject()
        val enc = more.optString("encrypted_media_url").ifBlank { song.optString("encrypted_media_url") }
        val has320 = more.optString("320kbps", song.optString("320kbps")).equals("true", true)
        val kbps = if (has320) 320 else 160
        val url = decryptSaavnUrl(enc, want320 = has320)
        if (!url.startsWith("https://")) return null
        val dur = (more.optString("duration").toLongOrNull() ?: 0L) * 1000L
        return ResolvedAudioStream(url, kbps, "audio/mp4", dur, "JioSaavn ${kbps}k")
    }

    private fun findExactSaavnStream(title: String, artist: String): ResolvedAudioStream? {
        // Never replace alternate versions (live, slowed+reverb, remix, cover, acoustic) with studio originals
        if (VERSION_QUAL_REGEX.containsMatchIn(title)) return null
        val cleanTitle = title.replace(Regex("\\([^)]*\\)|\\[[^\\]]*]"), " ").replace(Regex("\\s+"), " ").trim()
        val cleanArtist = artist.substringBefore(",").replace(FEAT_REGEX, "").substringBefore("&").trim()
        val normWanted = cleanTitle.lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
        val normArtist = cleanArtist.lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
        if (normWanted.length < 2 || normArtist.length < 2) return null

        val candidates = searchSaavn("$cleanTitle $cleanArtist", limit = 5)
        val match = candidates.firstOrNull { c ->
            if (VERSION_QUAL_REGEX.containsMatchIn(c.title)) return@firstOrNull false
            val normCand = c.title.replace(Regex("\\([^)]*\\)|\\[[^\\]]*]"), "")
                .lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
            val normCandArtist = c.artist.lowercase(Locale.ROOT).replace(UNICODE_STRIP_REGEX, "")
            normCand.isNotEmpty() && normCand == normWanted &&
                (normCandArtist.contains(normArtist) || normArtist.contains(normCandArtist.take(6)))
        } ?: return null

        val (enc, kbps) = synchronized(saavnDirectUrlMap) { saavnDirectUrlMap[match.id] } ?: return null
        val url = decryptSaavnUrl(enc, want320 = kbps >= 320)
        return if (url.startsWith("https://")) {
            ResolvedAudioStream(url, kbps, "audio/mp4", match.durationMs, "JioSaavn ${kbps}k")
        } else null
    }

    private fun ensureVisitorData() {
        val now = System.currentTimeMillis()
        synchronized(visitorLock) {
            if (cachedVisitorData.isNotBlank() && now - visitorFetchedAt < 45 * 60 * 1000L) return
            if (now - visitorFailedAt < 3 * 60 * 1000L) return
            val ok = runCatching {
                val req = Request.Builder().url("https://music.youtube.com/").header("User-Agent", DESKTOP_UA).build()
                NewPipeBootstrap.fastApiClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching false
                    val html = readBoundedBody(resp, 3 * 1024 * 1024)
                    val vMatch = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                    val cMatch = Regex("\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                    if (!vMatch.isNullOrBlank()) {
                        cachedVisitorData = vMatch
                        if (!cMatch.isNullOrBlank()) cachedClientVersion = cMatch
                        visitorFetchedAt = now
                        true
                    } else false
                }
            }.getOrDefault(false)
            if (!ok) visitorFailedAt = now
        }
    }

    private fun searchInnerTubeMusic(query: String): List<TrackItem> {
        ensureVisitorData()
        val country = Locale.getDefault().country.takeIf { it.length == 2 } ?: "IN"
        val body = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", cachedClientVersion)
                    if (cachedVisitorData.isNotBlank()) put("visitorData", cachedVisitorData)
                    put("hl", "en")
                    put("gl", country)
                })
            })
            put("query", query)
        }.toString()
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("User-Agent", DESKTOP_UA)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = JSONObject(readBoundedBody(resp, MAX_JSON_BYTES))
            val out = mutableListOf<TrackItem>()
            collectMusicItems(root, out, depth = 0)
            return out.distinctBy { it.onlineVideoId }.take(15)
        }
    }

    private fun collectMusicItems(node: Any?, out: MutableList<TrackItem>, depth: Int) {
        if (out.size >= 20 || node == null || depth > 24) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    parseYtmItem(node.optJSONObject("musicResponsiveListItemRenderer"))?.let(out::add)
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) collectMusicItems(node.opt(keys.next()), out, depth + 1)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectMusicItems(node.opt(i), out, depth + 1)
            }
        }
    }

    private fun parseYtmItem(r: JSONObject?): TrackItem? {
        if (r == null) return null
        val vid = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.length == 11 } ?: return null
        val flex = r.optJSONArray("flexColumns") ?: return null
        val title = readRuns(flex.optJSONObject(0)).ifBlank { return null }
        val meta = readRuns(flex.optJSONObject(1))
        if (meta.startsWith("Episode", true)) return null
        val parts = meta.split("•").map { it.trim() }.filter { it.isNotBlank() }
        val artist = parts.firstOrNull {
            !it.equals("Song", true) && !it.equals("Video", true) &&
                !it.equals("Single", true) && !it.equals("EP", true) && !it.equals("Album", true)
        } ?: "Artist"
        val durMs = parts.lastOrNull()?.let(::parseDurationLabelMs) ?: 0L
        val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val art = thumbs?.let { arr ->
            if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
        }?.replace(THUMB_SIZE_REGEX, "=w500-h500")?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
        return TrackItem(
            id = "yt_$vid",
            title = title,
            artist = artist,
            durationMs = durMs,
            contentUri = "auralis://yt/$vid",
            artworkUri = art,
            bitrateKbps = 160,
            source = TrackSource.ONLINE,
            onlineVideoId = vid
        )
    }

    private fun parseDurationLabelMs(raw: String): Long {
        val parts = raw.trim().split(":")
        if (parts.size !in 2..3) return 0L
        val nums = parts.map { it.toLongOrNull() ?: return 0L }
        val sec = if (nums.size == 3) nums[0] * 3600 + nums[1] * 60 + nums[2] else nums[0] * 60 + nums[1]
        return (sec * 1000L).coerceAtLeast(0L)
    }

    private fun readRuns(col: JSONObject?): String {
        val runs = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun resolveVisionOsAudio(videoId: String): ResolvedAudioStream? {
        ensureVisitorData()
        val country = Locale.getDefault().country.takeIf { it.length == 2 } ?: "IN"
        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "VISIONOS")
                    put("clientVersion", "1.02")
                    put("deviceMake", "Apple")
                    put("deviceModel", "RealityDevice17,1")
                    put("osName", "visionOS")
                    put("osVersion", "26.5.23O471")
                    put("hl", "en")
                    put("gl", country)
                    if (cachedVisitorData.isNotBlank()) put("visitorData", cachedVisitorData)
                })
            })
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }.toString()
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/player?prettyPrint=false&key=AIzaSyB-63vPrdThhKuerbB2N_l7Kwwcxj6yUAc")
            .header("User-Agent", VISION_UA)
            .header("X-Youtube-Client-Name", "101")
            .header("X-Youtube-Client-Version", "1.02")
            .apply { if (cachedVisitorData.isNotBlank()) header("X-Goog-Visitor-Id", cachedVisitorData) }
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(readBoundedBody(resp, MAX_JSON_BYTES))
            val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
            if (status.isNotBlank() && !status.equals("OK", ignoreCase = true)) {
                Log.w(TAG, "VisionOS playabilityStatus=$status for $videoId")
                return null
            }
            val fmts = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
            var bestUrl = ""
            var bestBitrate = 0
            var bestIsDefault = false
            var bestMime = "audio/mp4"
            for (i in 0 until fmts.length()) {
                val f = fmts.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType")
                val u = f.optString("url")
                if (!mime.startsWith("audio/") || !u.startsWith("https://")) continue
                val trackInfo = f.optJSONObject("audioTrack")
                val isDefault = trackInfo == null || trackInfo.optBoolean("audioIsDefault", true)
                val avgBr = f.optInt("averageBitrate", 0)
                val rawBr = if (avgBr > 0) avgBr else f.optInt("bitrate", 128000)
                val br = (rawBr / 1000).coerceAtLeast(1)
                if ((isDefault && !bestIsDefault) || (isDefault == bestIsDefault && br > bestBitrate)) {
                    bestIsDefault = isDefault
                    bestBitrate = br; bestUrl = u; bestMime = mime.substringBefore(";")
                }
            }
            if (bestUrl.isBlank()) return null
            val dur = (root.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1000L
            return ResolvedAudioStream(bestUrl, bestBitrate, bestMime, dur, "YT Music", mapOf("User-Agent" to VISION_UA))
        }
    }

    private fun resolveNewPipeAudio(videoId: String): ResolvedAudioStream? {
        NewPipeBootstrap.ensureInitialized()
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val best = info.audioStreams.filter { it.content.startsWith("https://") && it.isUrl }.maxByOrNull { it.averageBitrate } ?: return null
        return ResolvedAudioStream(
            best.content,
            best.averageBitrate.takeIf { it > 0 } ?: 128,
            best.format?.mimeType ?: "audio/mp4",
            info.duration.coerceAtLeast(0L) * 1000L,
            "YouTube"
        )
    }

    private fun readBoundedBody(resp: okhttp3.Response, maxBytes: Int): String {
        val body = resp.body ?: return ""
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        body.byteStream().use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) break
                out.write(buf, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun getJson(url: String, cookie: String? = null): JSONObject? = try {
        val b = Request.Builder().url(url).header("User-Agent", DESKTOP_UA)
        if (!cookie.isNullOrBlank()) b.header("Cookie", cookie)
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "HTTP ${resp.code} for $url")
                return@use null
            }
            JSONObject(readBoundedBody(resp, MAX_JSON_BYTES))
        }
    } catch (e: Exception) {
        Log.w(TAG, "getJson failed", e)
        null
    }
}
