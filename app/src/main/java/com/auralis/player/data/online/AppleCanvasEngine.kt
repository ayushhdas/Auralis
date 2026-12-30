package com.auralis.player.data.online

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Locale

/**
 * Animated Motion Artwork (Canvas) fetcher with bounded TTL cache, artist+title matching,
 * JWT expiry parsing, singleflight token refresh, and HTTP 401 retry.
 */
object AppleCanvasEngine {
    private const val TAG = "AppleCanvasEngine"
    private const val ENTRY_URL = "https://music.apple.com/us/new"
    private const val CATALOG_BASE = "https://amp-api.music.apple.com/v1/catalog"
    private const val UA = OkHttpNewPipeDownloader.USER_AGENT
    private const val MAX_CACHE_ENTRIES = 160
    private const val HIT_TTL_MS = 12 * 60 * 60 * 1000L
    private const val MISS_TTL_MS = 15 * 60 * 1000L
    private const val TOKEN_FAIL_COOLDOWN_MS = 5 * 60 * 1000L
    private const val MAX_BUNDLE_BYTES = 8 * 1024 * 1024

    private val bundleRegex = Regex("""/assets/(?:index|app)(?:-legacy)?[~-][A-Za-z0-9_-]+\.js""")
    private val jwtRegex = Regex("""ey[A-Za-z0-9_-]+\.ey[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")
    private val qualRegex = Regex(
        "\\s*[\\[(][^)\\]]*(official|from\\s|lyric|audio|video|remaster|slowed|reverb|4k|hd)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val featRegex = Regex("\\s+(?:feat\\.?|ft\\.?)\\b.*", RegexOption.IGNORE_CASE)
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}]+")

    private data class TokenState(val jwt: String, val expiresAtMs: Long)
    private data class CacheEntry(val url: String?, val expiresAtMs: Long)

    private val tokenMutex = Mutex()
    @Volatile private var tokenState: TokenState? = null
    @Volatile private var lastTokenFailAtMs: Long = 0L

    private val canvasCache = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private fun normalize(s: String): String =
        s.lowercase(Locale.ROOT).replace(nonWordRegex, " ").trim()

    private fun cleanTitle(raw: String, artist: String): String {
        var t = raw.replace(qualRegex, "").trim()
        val aLow = artist.lowercase(Locale.ROOT).trim()
        if (t.contains(" - ") && aLow.isNotBlank() && t.substringBefore(" - ").lowercase(Locale.ROOT).contains(aLow.take(4))) {
            t = t.substringAfter(" - ").trim()
        }
        return t
    }

    private fun cleanArtist(raw: String): String = raw
        .substringBefore(",")
        .substringBefore("&")
        .replace(featRegex, "")
        .trim()

    suspend fun fetchCanvasVideoUrl(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val cleanA = cleanArtist(artist)
        val cleanT = cleanTitle(title, cleanA)
        if (cleanT.isBlank()) return@withContext null

        val normT = normalize(cleanT)
        val normA = normalize(cleanA)
        if (normT.length < 2) return@withContext null

        val key = "$normT|$normA"
        val now = System.currentTimeMillis()
        synchronized(canvasCache) {
            canvasCache[key]?.let { entry ->
                if (now < entry.expiresAtMs) return@withContext entry.url
                canvasCache.remove(key)
            }
        }

        val jwt = resolveToken(forceRefresh = false) ?: return@withContext null
        val (status, found) = queryCanvas(cleanT, cleanA, normT, normA, jwt)
        val finalResult = if (status == 401 || status == 403) {
            val refreshed = resolveToken(forceRefresh = true) ?: return@withContext null
            queryCanvas(cleanT, cleanA, normT, normA, refreshed).second
        } else found

        // Only cache definitive results (never cache transient HTTP errors/offline!)
        if (status in 200..299 || finalResult != null) {
            val ttl = if (finalResult != null) HIT_TTL_MS else MISS_TTL_MS
            synchronized(canvasCache) {
                canvasCache[key] = CacheEntry(finalResult, System.currentTimeMillis() + ttl)
            }
        }
        finalResult
    }

    private fun queryCanvas(
        cleanT: String,
        cleanA: String,
        normT: String,
        normA: String,
        jwt: String
    ): Pair<Int, String?> {
        return try {
            val region = Locale.getDefault().country.takeIf { it.length == 2 }?.lowercase(Locale.ROOT) ?: "us"
            val term = URLEncoder.encode("$cleanT $cleanA".trim(), "UTF-8")
            val url = "$CATALOG_BASE/$region/search?term=$term&types=songs&limit=6&include=albums"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $jwt")
                .header("Origin", "https://music.apple.com")
                .header("Referer", "https://music.apple.com/")
                .header("User-Agent", UA)
                .build()
            NewPipeBootstrap.fastApiClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return resp.code to null
                val root = JSONObject(resp.body?.string() ?: return resp.code to null)
                val songs = root.optJSONObject("results")?.optJSONObject("songs")?.optJSONArray("data")
                    ?: return resp.code to null
                for (i in 0 until songs.length()) {
                    val song = songs.optJSONObject(i) ?: continue
                    val attrs = song.optJSONObject("attributes") ?: continue
                    val candTitle = normalize(attrs.optString("name"))
                    val candArtist = normalize(attrs.optString("artistName"))
                    val titleMatch = candTitle == normT ||
                        (normT.length >= 4 && (candTitle.startsWith(normT) || normT.startsWith(candTitle)))
                    val artistMatch = normA.isBlank() || candArtist.contains(normA) || normA.contains(candArtist)
                    if (!titleMatch || !artistMatch) continue

                    val relAlbum = song.optJSONObject("relationships")?.optJSONObject("albums")?.optJSONArray("data")?.optJSONObject(0)
                    val edVideo = relAlbum?.optJSONObject("attributes")?.optJSONObject("editorialVideo")
                        ?: attrs.optJSONObject("editorialVideo")
                        ?: continue
                    val tall = edVideo.optJSONObject("motionDetailTall")?.optString("video")?.takeIf { it.startsWith("https://") }
                    val sq = edVideo.optJSONObject("motionDetailSquare")?.optString("video")?.takeIf { it.startsWith("https://") }
                    val wide = edVideo.optJSONObject("motionSquareVideo1x1")?.optString("video")?.takeIf { it.startsWith("https://") }
                    val found = tall ?: sq ?: wide
                    if (found != null) return resp.code to found
                }
                resp.code to null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Canvas query failed", e)
            0 to null
        }
    }

    private suspend fun resolveToken(forceRefresh: Boolean): String? = tokenMutex.withLock {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            tokenState?.let { if (now < it.expiresAtMs) return@withLock it.jwt }
            if (now - lastTokenFailAtMs < TOKEN_FAIL_COOLDOWN_MS) return@withLock null
        }
        val state = try {
            val client = NewPipeBootstrap.sharedHttpClient
            val html = readBoundedUrl(client, ENTRY_URL, 2 * 1024 * 1024)
            val jsPath = bundleRegex.find(html)?.value ?: return@withLock null
            val jsUrl = "https://music.apple.com$jsPath"
            val js = readBoundedUrl(client, jsUrl, MAX_BUNDLE_BYTES)
            val jwt = jwtRegex.findAll(js).map { it.value }.firstOrNull { isPlausibleJwt(it) }
                ?: return@withLock null
            val expMs = parseJwtExpiryMs(jwt) ?: (now + 6 * 60 * 60 * 1000L)
            TokenState(jwt, expMs - 60_000L)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed resolving Apple Canvas token", e)
            null
        }
        if (state != null) {
            tokenState = state
            state.jwt
        } else {
            lastTokenFailAtMs = now
            null
        }
    }

    private fun readBoundedUrl(client: okhttp3.OkHttpClient, url: String, maxBytes: Int): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return ""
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
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun isPlausibleJwt(token: String): Boolean {
        if (token.length < 100) return false
        val exp = parseJwtExpiryMs(token) ?: return false
        return exp > System.currentTimeMillis() + 60_000L
    }

    private fun parseJwtExpiryMs(token: String): Long? {
        return runCatching {
            val payloadPart = token.split(".").getOrNull(1) ?: return null
            val decoded = String(
                Base64.decode(payloadPart, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP),
                Charsets.UTF_8
            )
            val expSec = JSONObject(decoded).optLong("exp", 0L)
            if (expSec > 0L) expSec * 1000L else null
        }.getOrNull()
    }
}
