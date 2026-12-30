package com.auralis.player.data.online

import android.util.Log
import com.auralis.player.data.model.HomeShelf
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.YtMoodChip
import com.auralis.player.data.model.YtPlaylistItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

data class YtHomeBundle(
    val shelves: List<HomeShelf> = emptyList(),
    val chips: List<YtMoodChip> = emptyList(),
    val likedSongs: List<TrackItem> = emptyList(),
    val playlists: List<YtPlaylistItem> = emptyList()
)

data class YtSessionMeta(
    val authUser: String = "0",
    val pageId: String = "",
    val visitorData: String = "",
    val clientVersion: String = "",
    val loggedIn: Boolean = false,
    val domName: String = "",
    val domPhoto: String = ""
)

data class YtVerifyResult(
    val name: String = "",
    val handle: String = "",
    val photoUrl: String = "",
    val authUser: String = "0",
    val pageId: String = "",
    val visitorData: String = "",
    val clientVersion: String = "",
    val error: String? = null
) {
    val isSuccess: Boolean get() = error == null && name.isNotBlank()
}

private data class HttpJsonResult(
    val json: JSONObject? = null,
    val code: Int = 0,
    val error: String? = null
)

/**
 * YouTube Music InnerTube Engine (WEB_REMIX) — enhanced with exact OuterTune/Metrolist endpoints:
 * - Spec-compliant independent SAPISIDHASH / SAPISID1PHASH / SAPISID3PHASH auth headers
 * - Brand Account (`X-Goog-PageId`), multi-account (`X-Goog-AuthUser`), visitorData & live clientVersion
 * - User playlists sync (`FEmusic_liked_playlists` + `VLLM`) and tracklist loading (`VL<id>`)
 * - Smart Radio / Up-Next (`next` with `RDAMVM<videoId>`, works signed-in AND signed-out!)
 * - Real Explore & Charts (`FEmusic_charts`, `FEmusic_explore`)
 * - Clean display title helper & Unicode-safe deduplication
 */
object YtMusicAuthEngine {
    private const val TAG = "YtMusicAuthEngine"
    private const val ORIGIN = "https://music.youtube.com"
    private const val DEFAULT_CLIENT_VER = "1.20260707.12.00"
    private const val UA = OkHttpNewPipeDownloader.USER_AGENT
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private const val MAX_JSON_BYTES = 8 * 1024 * 1024
    private const val MAX_DEPTH = 30

    @Volatile private var sessionAuthUser: String = "0"
    @Volatile private var sessionPageId: String = ""
    @Volatile private var sessionVisitorData: String = ""
    @Volatile private var sessionClientVer: String = ""

    fun configureSession(
        authUser: String = "0",
        pageId: String = "",
        visitorData: String = "",
        clientVersion: String = ""
    ) {
        sessionAuthUser = authUser.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: "0"
        sessionPageId = sanitizeHeaderValue(pageId)
        sessionVisitorData = sanitizeHeaderValue(visitorData)
        sessionClientVer = sanitizeHeaderValue(clientVersion)
    }

    fun clearSession() {
        sessionAuthUser = "0"
        sessionPageId = ""
        sessionVisitorData = ""
        sessionClientVer = ""
    }

    private fun activeClientVer(overrideVer: String = ""): String =
        overrideVer.trim().ifBlank { sessionClientVer.ifBlank { DEFAULT_CLIENT_VER } }

    private val PARENS_REGEX = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val UNICODE_SEP_REGEX = Regex("[^\\p{L}\\p{N}]+")
    private val FEAT_REGEX = Regex("\\s+(?:feat\\.?|ft\\.?)\\b.*", RegexOption.IGNORE_CASE)
    private val THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+")
    private val DISPLAY_NOISE_REGEX = Regex(
        "\\s*[\\(\\[]\\s*(?:official\\s*(?:music\\s*)?(?:video|audio|lyric(?:s)?\\s*video|visualizer)|" +
            "from\\s+[^)\\]]+|explicit|nsfw|clean|hd|4k|320\\s*kbps|lyric(?:s)?|audio|mv|m/v)\\s*[\\)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE = Regex("\\s{2,}")

    private val NON_MUSIC_PATTERNS = listOf(
        "ringtone", "fc mobile", "fifa mobile", "bgmi", "pubg", "free fire",
        "valorant", "whatsapp status", "#shorts", "sound effect",
        "notification tone", "alarm tone", "gameplay", "walkthrough", "mod apk",
        "headphone test", "speaker test", "left right test", "put on headphones"
    )
    private val SFX_WORD_REGEX = Regex("\\bsfx\\b", RegexOption.IGNORE_CASE)

    fun isLikelyNonMusic(title: String, artist: String): Boolean {
        val hay = "$title $artist".lowercase(Locale.ROOT)
        if (NON_MUSIC_PATTERNS.any { hay.contains(it) }) return true
        if (SFX_WORD_REGEX.containsMatchIn(hay)) return true
        if (title.trim().startsWith("#chart", ignoreCase = true)) return true
        return false
    }

    /** Cleans noisy titles like `The Weeknd - Often (NSFW)` -> `Often` for flagship cards. */
    fun cleanDisplayTitle(title: String, artist: String = ""): String {
        var t = title.replace(DISPLAY_NOISE_REGEX, "").trim()
        // Strip leading "Artist - " when the artist name already sits beneath it
        val primaryArtist = primaryArtistKey(artist)
        val dashIdx = t.indexOf(" - ")
        if (dashIdx in 2..40 && primaryArtist.isNotBlank()) {
            val prefix = t.substring(0, dashIdx).lowercase(Locale.ROOT).replace(UNICODE_SEP_REGEX, " ").trim()
            if (prefix == primaryArtist || primaryArtist.contains(prefix) || prefix.contains(primaryArtist)) {
                t = t.substring(dashIdx + 3).trim()
            }
        }
        return t.replace(MULTI_SPACE, " ").trim().ifBlank { title.trim() }
    }

    private fun primaryArtistKey(artist: String): String = artist
        .lowercase(Locale.ROOT)
        .substringBefore(",")
        .substringBefore("&")
        .substringBefore(" x ")
        .replace(FEAT_REGEX, "")
        .trim()

    fun normalizeSongKey(title: String, artist: String, fallbackId: String = ""): String {
        val t = title.lowercase(Locale.ROOT)
            .replace(PARENS_REGEX, " ")
            .replace(UNICODE_SEP_REGEX, " ")
            .trim()
        val a = primaryArtistKey(artist)
            .replace(UNICODE_SEP_REGEX, " ")
            .trim()
        return if (t.isBlank() && a.isBlank() && fallbackId.isNotBlank()) {
            "id:$fallbackId"
        } else {
            "$t|$a"
        }
    }

    fun diversify(items: List<TrackItem>, maxPerArtist: Int = 2): List<TrackItem> {
        val counts = mutableMapOf<String, Int>()
        val out = ArrayList<TrackItem>(items.size)
        val deferred = ArrayList<TrackItem>()
        for (item in items) {
            val artistKey = primaryArtistKey(item.artist)
            val cnt = counts[artistKey] ?: 0
            if (cnt < maxPerArtist) {
                counts[artistKey] = cnt + 1
                out.add(item)
            } else {
                deferred.add(item)
            }
        }
        for (item in deferred) {
            val artistKey = primaryArtistKey(item.artist)
            val cnt = counts[artistKey] ?: 0
            if (cnt < maxPerArtist + 1) {
                counts[artistKey] = cnt + 1
                out.add(item)
            }
        }
        return out
    }

    /** Deduplicates tracks that share identical album cover URLs (prevents triple-GTA-VI grids!). */
    fun diversifyArtwork(items: List<TrackItem>, maxPerCover: Int = 1): List<TrackItem> {
        val coverCounts = HashMap<String, Int>()
        val picked = ArrayList<TrackItem>(items.size)
        val overflow = ArrayList<TrackItem>()
        for (item in items) {
            val coverKey = item.artworkUri?.trim()?.takeIf { it.isNotBlank() }?.substringBefore("?") ?: item.id
            val cnt = coverCounts[coverKey] ?: 0
            if (cnt < maxPerCover) {
                coverCounts[coverKey] = cnt + 1
                picked.add(item)
            } else {
                overflow.add(item)
            }
        }
        return picked + overflow
    }

    fun parseCookies(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in raw.split(";")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = part.substring(0, idx).trim()
            val v = part.substring(idx + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
        }
        return out
    }

    private fun sapisidSha1(value: String, nowSec: Long): String {
        val payload = "$nowSec $value $ORIGIN"
        val digest = MessageDigest.getInstance("SHA-1").digest(payload.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "${nowSec}_$hex"
    }

    fun buildSapisidAuthHeader(cookieHeader: String, nowSec: Long = System.currentTimeMillis() / 1000L): String? {
        val map = parseCookies(cookieHeader)
        val sapisid = map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: map["__Secure-1PAPISID"] ?: map["APISID"] ?: return null
        return "SAPISIDHASH ${sapisidSha1(sapisid, nowSec)}"
    }

    /**
     * Spec-compliant Google Authorization header: each scheme hashes its OWN matching cookie!
     * (Reusing SAPISID's hash for SAPISID1PHASH / SAPISID3PHASH causes HTTP 401 when rotated.)
     */
    fun buildFullAuthHeader(cookieHeader: String, nowSec: Long = System.currentTimeMillis() / 1000L): String? {
        val map = parseCookies(cookieHeader)
        val parts = ArrayList<String>(3)
        map["SAPISID"]?.let { parts.add("SAPISIDHASH ${sapisidSha1(it, nowSec)}") }
        map["__Secure-1PAPISID"]?.let { parts.add("SAPISID1PHASH ${sapisidSha1(it, nowSec)}") }
        map["__Secure-3PAPISID"]?.let { parts.add("SAPISID3PHASH ${sapisidSha1(it, nowSec)}") }
        if (parts.isEmpty()) {
            val fallback = map["APISID"] ?: return null
            return "SAPISIDHASH ${sapisidSha1(fallback, nowSec)}"
        }
        return parts.joinToString(" ")
    }

    fun extractJsonText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    private fun parseAccountMenu(body: JSONObject): Triple<String, String, String>? {
        val headers = mutableListOf<JSONObject>()
        collectObjectsByKey(body, "activeAccountHeaderRenderer", headers, 0)
        val hdr = headers.firstOrNull() ?: return null
        val name = extractJsonText(hdr.optJSONObject("accountName")).takeIf { it.isNotBlank() } ?: return null
        val handle = extractJsonText(hdr.optJSONObject("channelHandle"))
        val photo = hdr.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.takeIf { it.startsWith("https://") }
            .orEmpty()
        return Triple(name, handle, photo)
    }

    suspend fun fetchAccountInfo(cookieHeader: String): Triple<String, String, String>? {
        val res = verifySession(cookieHeader, YtSessionMeta(authUser = sessionAuthUser, pageId = sessionPageId, visitorData = sessionVisitorData, clientVersion = sessionClientVer))
        return if (res.isSuccess) Triple(res.name, res.handle, res.photoUrl) else null
    }

    /**
     * Multi-stage session verification handling Brand Accounts (X-Goog-PageId),
     * multi-account sessions (X-Goog-AuthUser 0/1/2), rotated SAPISID1P/3P cookies,
     * and FEmusic_home fallback verification when account_menu omits header metadata.
     */
    suspend fun verifySession(cookieHeader: String, meta: YtSessionMeta = YtSessionMeta()): YtVerifyResult =
        withContext(Dispatchers.IO) {
            val safeCookie = sanitizeHeaderValue(cookieHeader)
            val parsedCookies = parseCookies(safeCookie)
            val hasCookieAuth = parsedCookies.containsKey("SAPISID") ||
                parsedCookies.containsKey("__Secure-1PAPISID") ||
                parsedCookies.containsKey("__Secure-3PAPISID")
            if (!hasCookieAuth) {
                return@withContext YtVerifyResult(error = "Missing Google session cookie — tap Refresh and wait for music.youtube.com to load.")
            }

            val clientVer = activeClientVer(meta.clientVersion)
            val initialAuthUser = meta.authUser.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: "0"
            val authCandidates = buildList {
                add(initialAuthUser)
                if ("0" !in this) add("0")
                if ("1" !in this) add("1")
                if ("2" !in this) add("2")
            }

            var lastStatus = 0
            var lastError: String? = null
            val menuPayload = JSONObject().put("context", webRemixContext(clientVer, meta.visitorData))

            // 1. Primary: account/account_menu (tries live authUser/pageId, full auth + legacy SAPISIDHASH)
            for (authUser in authCandidates) {
                val pageIds = if (authUser == initialAuthUser && meta.pageId.isNotBlank()) {
                    listOf(meta.pageId, "")
                } else listOf("")

                for (pageId in pageIds) {
                    for (useLegacyAuth in listOf(false, true)) {
                        val res = postJsonDetailed(
                            endpoint = "account/account_menu",
                            cookieHeader = safeCookie,
                            payload = menuPayload,
                            clientVersion = clientVer,
                            visitorData = meta.visitorData,
                            authUser = authUser,
                            pageId = pageId,
                            legacyAuthOnly = useLegacyAuth
                        )
                        if (res.code > 0) lastStatus = res.code
                        if (res.error != null) lastError = res.error
                        val parsed = res.json?.let(::parseAccountMenu)
                        if (parsed != null) {
                            configureSession(authUser, pageId, meta.visitorData, clientVer)
                            return@withContext YtVerifyResult(
                                name = parsed.first,
                                handle = parsed.second,
                                photoUrl = parsed.third,
                                authUser = authUser,
                                pageId = pageId,
                                visitorData = meta.visitorData,
                                clientVersion = clientVer
                            )
                        }
                        // Don't waste retries on network errors
                        if (res.code == 0 && res.error != null) break
                    }
                    // If HTTP 200 returned without header, try next pageId/authUser
                    if (lastStatus == 0) break
                }
                if (lastStatus == 0) break
            }

            // 2. Fallback: verify via authenticated FEmusic_home (handles Brand/mobile sessions where account_menu omits header)
            val homePayload = JSONObject()
                .put("context", webRemixContext(clientVer, meta.visitorData))
                .put("browseId", "FEmusic_home")
            val homeRes = postJsonDetailed(
                endpoint = "browse",
                cookieHeader = safeCookie,
                payload = homePayload,
                clientVersion = clientVer,
                visitorData = meta.visitorData,
                authUser = initialAuthUser,
                pageId = meta.pageId,
                legacyAuthOnly = false
            )
            if (homeRes.code > 0) lastStatus = homeRes.code
            if (homeRes.error != null) lastError = homeRes.error

            val homeOk = homeRes.json != null && homeRes.code in 200..299
            val shelvesFound = mutableListOf<JSONObject>()
            if (homeRes.json != null) {
                collectObjectsByKey(homeRes.json, "musicCarouselShelfRenderer", shelvesFound, 0)
            }
            if ((homeOk && shelvesFound.isNotEmpty()) || (meta.loggedIn && hasCookieAuth && homeOk)) {
                configureSession(initialAuthUser, meta.pageId, meta.visitorData, clientVer)
                val fallbackName = meta.domName.trim().ifBlank { "YouTube Music" }
                return@withContext YtVerifyResult(
                    name = fallbackName,
                    handle = "",
                    photoUrl = meta.domPhoto.takeIf { it.startsWith("https://") }.orEmpty(),
                    authUser = initialAuthUser,
                    pageId = meta.pageId,
                    visitorData = meta.visitorData,
                    clientVersion = clientVer
                )
            }

            val diag = when {
                lastStatus == 401 -> "Session rejected (HTTP 401). Sign out/reload music.youtube.com and retry Finish."
                lastStatus == 403 -> "Access blocked (HTTP 403). Reload music.youtube.com and retry Finish."
                lastStatus in 400..599 -> "YouTube Music returned HTTP $lastStatus. Wait a moment and retry Finish."
                !lastError.isNullOrBlank() -> "Network error ($lastError). Check connection and retry Finish."
                else -> "Could not verify session. Reload music.youtube.com and retry Finish."
            }
            YtVerifyResult(error = diag)
        }

    suspend fun fetchFullPersonalizedHome(cookieHeader: String): YtHomeBundle = withContext(Dispatchers.IO) {
        val allShelves = mutableListOf<HomeShelf>()
        val seenShelfTitles = HashSet<String>()
        val seenTrackKeys = HashSet<String>()
        val seenTokens = HashSet<String>()

        val page1 = postJson(
            endpoint = "browse",
            cookieHeader = cookieHeader,
            payload = JSONObject().put("context", webRemixContext()).put("browseId", "FEmusic_home")
        )
        val chips = if (page1 != null) parseHomeChips(page1) else emptyList()

        if (page1 != null) {
            appendUniqueShelves(page1, allShelves, seenShelfTitles, seenTrackKeys, maxTotal = 14)
            var nextToken = parseTopLevelContinuationToken(page1)
            repeat(2) {
                if (nextToken.isNullOrBlank() || !seenTokens.add(nextToken!!)) return@repeat
                val enc = URLEncoder.encode(nextToken, "UTF-8")
                val nextRoot = postJson(
                    endpoint = "browse?continuation=$enc",
                    cookieHeader = cookieHeader,
                    payload = JSONObject().put("context", webRemixContext()).put("continuation", nextToken)
                ) ?: return@repeat
                appendUniqueShelves(nextRoot, allShelves, seenShelfTitles, seenTrackKeys, maxTotal = 14)
                nextToken = parseTopLevelContinuationToken(nextRoot)
            }
        }

        val liked = fetchLikedSongs(cookieHeader)
            .distinctBy { normalizeSongKey(it.title, it.artist, it.onlineVideoId.orEmpty()) }
        val playlists = fetchUserPlaylists(cookieHeader)

        YtHomeBundle(shelves = allShelves, chips = chips, likedSongs = liked, playlists = playlists)
    }

    suspend fun fetchHomeChip(cookieHeader: String, chip: YtMoodChip): List<HomeShelf> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("context", webRemixContext()).put("browseId", chip.browseId)
        if (chip.params.isNotBlank()) payload.put("params", chip.params)
        val root = postJson(endpoint = "browse", cookieHeader = cookieHeader, payload = payload)
            ?: return@withContext emptyList()
        val out = mutableListOf<HomeShelf>()
        val seenTitles = HashSet<String>()
        val seenKeys = HashSet<String>()
        appendUniqueShelves(root, out, seenTitles, seenKeys, maxTotal = 8)
        out
    }

    suspend fun fetchLikedSongs(cookieHeader: String): List<TrackItem> = withContext(Dispatchers.IO) {
        val root = postJson(
            endpoint = "browse",
            cookieHeader = cookieHeader,
            payload = JSONObject().put("context", webRemixContext()).put("browseId", "VLLM")
        ) ?: return@withContext emptyList()
        val out = mutableListOf<TrackItem>()
        extractTracksRecursive(root, out, 0)
        out.filterNot { isLikelyNonMusic(it.title, it.artist) }
            .distinctBy { it.onlineVideoId }
            .take(60)
    }

    /** Exact Metrolist/OuterTune `FEmusic_liked_playlists` endpoint to import ALL user playlists! */
    suspend fun fetchUserPlaylists(cookieHeader: String): List<YtPlaylistItem> = withContext(Dispatchers.IO) {
        val root = postJson(
            endpoint = "browse",
            cookieHeader = cookieHeader,
            payload = JSONObject().put("context", webRemixContext()).put("browseId", "FEmusic_liked_playlists")
        ) ?: return@withContext emptyList()
        val out = mutableListOf<YtPlaylistItem>()
        val seenIds = HashSet<String>()
        val cards = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicTwoRowItemRenderer", cards, 0)
        for (card in cards) {
            val rawBrowseId = card.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId")
                .orEmpty()
            if (rawBrowseId.isBlank()) continue
            if (!rawBrowseId.startsWith("VL") && !rawBrowseId.startsWith("PL") && rawBrowseId != "LM" && rawBrowseId != "SE") continue
            val normalizedBrowseId = when {
                rawBrowseId == "LM" -> "VLLM"
                rawBrowseId == "SE" -> "VLSE"
                rawBrowseId.startsWith("VL") -> rawBrowseId
                else -> "VL$rawBrowseId"
            }
            if (normalizedBrowseId == "VLLM") continue // Liked Music shown separately as a flagship card
            val title = card.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
            if (title.isBlank() || title.equals("New playlist", true)) continue
            if (!seenIds.add(normalizedBrowseId)) continue

            val subRuns = card.optJSONObject("subtitle")?.optJSONArray("runs")
            val subText = buildString {
                if (subRuns != null) {
                    for (i in 0 until subRuns.length()) {
                        append(subRuns.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
            }.trim()
            val countLabel = Regex("(\\d+\\s+(?:songs?|tracks?|videos?))", RegexOption.IGNORE_CASE)
                .find(subText)?.value.orEmpty()
            val thumb = card.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
                ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
                ?.replace(THUMB_SIZE_REGEX, "=w544-h544")
                ?.takeIf { it.startsWith("https://") }
            out.add(
                YtPlaylistItem(
                    id = "ytpl_$normalizedBrowseId",
                    playlistId = normalizedBrowseId,
                    title = title,
                    subtitle = subText.ifBlank { "YouTube Music playlist" },
                    artworkUri = thumb,
                    trackCountLabel = countLabel
                )
            )
        }
        out.take(40)
    }

    /** Exact OuterTune `VL<playlistId>` loader with continuation pagination (up to 150 tracks). */
    suspend fun fetchPlaylistTracks(cookieHeader: String?, playlistId: String): List<TrackItem> = withContext(Dispatchers.IO) {
        val browseId = when {
            playlistId == "LM" -> "VLLM"
            playlistId == "SE" -> "VLSE"
            playlistId.startsWith("VL") -> playlistId
            else -> "VL$playlistId"
        }
        val tracks = mutableListOf<TrackItem>()
        val page1 = postJson(
            endpoint = "browse",
            cookieHeader = cookieHeader,
            payload = JSONObject().put("context", webRemixContext()).put("browseId", browseId)
        ) ?: return@withContext emptyList()
        extractTracksRecursive(page1, tracks, 0)

        var cont = findPlaylistContinuation(page1)
        val seenCont = HashSet<String>()
        repeat(2) {
            if (cont.isNullOrBlank() || !seenCont.add(cont!!)) return@repeat
            val enc = URLEncoder.encode(cont, "UTF-8")
            val nextPage = postJson(
                endpoint = "browse?continuation=$enc",
                cookieHeader = cookieHeader,
                payload = JSONObject().put("context", webRemixContext()).put("continuation", cont)
            ) ?: return@repeat
            extractTracksRecursive(nextPage, tracks, 0)
            cont = findPlaylistContinuation(nextPage)
        }
        tracks.filterNot { isLikelyNonMusic(it.title, it.artist) }
            .distinctBy { it.onlineVideoId }
            .take(150)
    }

    /**
     * Exact Metrolist Radio / Up-Next endpoint (`next` with `playlistId = "RDAMVM<videoId>"`).
     * Works BOTH signed-in AND signed-out — delivers genuine YouTube Music radio suggestions!
     */
    suspend fun fetchRadioNext(videoId: String, cookieHeader: String? = null): List<TrackItem> = withContext(Dispatchers.IO) {
        if (videoId.length != 11) return@withContext emptyList()
        val payload = JSONObject()
            .put("context", webRemixContext())
            .put("videoId", videoId)
            .put("playlistId", "RDAMVM$videoId")
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        val root = postJson(endpoint = "next", cookieHeader = cookieHeader, payload = payload)
            ?: return@withContext emptyList()
        val out = mutableListOf<TrackItem>()
        val panels = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "playlistPanelVideoRenderer", panels, 0)
        for (p in panels) {
            parsePlaylistPanelVideo(p)?.let { tr ->
                if (tr.onlineVideoId != videoId && !isLikelyNonMusic(tr.title, tr.artist)) {
                    out.add(tr)
                }
            }
        }
        out.distinctBy { normalizeSongKey(it.title, it.artist, it.onlineVideoId.orEmpty()) }.take(25)
    }

    /** Exact Metrolist/OuterTune `FEmusic_charts` + `FEmusic_explore` feed (works signed-in AND signed-out!). */
    suspend fun fetchChartsAndExplore(cookieHeader: String? = null): List<HomeShelf> = withContext(Dispatchers.IO) {
        val out = mutableListOf<HomeShelf>()
        val seenTitles = HashSet<String>()
        val seenKeys = HashSet<String>()

        for (browseId in listOf("FEmusic_charts", "FEmusic_explore")) {
            val root = postJson(
                endpoint = "browse",
                cookieHeader = cookieHeader,
                payload = JSONObject().put("context", webRemixContext()).put("browseId", browseId)
            ) ?: continue
            appendUniqueShelves(root, out, seenTitles, seenKeys, maxTotal = 8)
        }
        out
    }

    private fun findPlaylistContinuation(root: JSONObject): String? {
        val shelf = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicPlaylistShelfRenderer", shelf, 0)
        collectObjectsByKey(root, "musicPlaylistShelfContinuation", shelf, 0)
        for (s in shelf) {
            val conts = s.optJSONArray("continuations") ?: continue
            for (i in 0 until conts.length()) {
                val o = conts.optJSONObject(i) ?: continue
                o.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }?.let { return it }
                o.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        val items = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "continuationItemRenderer", items, 0)
        for (item in items) {
            item.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")
                ?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun appendUniqueShelves(
        root: JSONObject,
        out: MutableList<HomeShelf>,
        seenTitles: MutableSet<String>,
        seenTrackKeys: MutableSet<String>,
        maxTotal: Int
    ) {
        val carousels = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "musicCarouselShelfRenderer", carousels, 0)
        for (shelf in carousels) {
            if (out.size >= maxTotal) break
            val title = shelf.optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
                ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                .orEmpty().trim()
            if (title.isBlank()) continue
            if (title.contains("podcast", true) || title.contains("episode", true)) continue
            if (!seenTitles.add(title.lowercase(Locale.ROOT))) continue

            val extracted = mutableListOf<TrackItem>()
            extractTracksRecursive(shelf, extracted, 0)
            val raw = extracted
                .filterNot { isLikelyNonMusic(it.title, it.artist) }
                .distinctBy { normalizeSongKey(it.title, it.artist, it.onlineVideoId.orEmpty()) }
            val filtered = raw.filter { normalizeSongKey(it.title, it.artist, it.onlineVideoId.orEmpty()) !in seenTrackKeys }
            val chosen = diversifyArtwork(diversify(if (filtered.size >= 4) filtered else raw, maxPerArtist = 2)).take(18)
            if (chosen.size >= 3) {
                chosen.forEach { seenTrackKeys.add(normalizeSongKey(it.title, it.artist, it.onlineVideoId.orEmpty())) }
                val sub = when {
                    title.contains("quick", true) -> "Picked from your taste"
                    title.contains("listen again", true) -> "Your recent replays"
                    title.contains("mixed", true) || title.contains("mix", true) -> "Personalized mixes"
                    title.contains("forgotten", true) -> "Rediscover favorites"
                    title.contains("chart", true) || title.contains("top", true) -> "Trending on YouTube Music"
                    else -> "From YouTube Music"
                }
                out.add(HomeShelf(title, sub, tracks = chosen))
            }
        }
    }

    private fun parseHomeChips(root: JSONObject): List<YtMoodChip> {
        val chips = mutableListOf<YtMoodChip>()
        val renderers = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "chipCloudChipRenderer", renderers, 0)
        for (r in renderers) {
            val title = r.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty().trim()
            val ep = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            val browseId = ep?.optString("browseId").orEmpty().ifBlank { "FEmusic_home" }
            val params = ep?.optString("params").orEmpty()
            if (title.isBlank() || title.equals("Podcasts", true) || title.equals("All", true)) continue
            val hasTarget = params.isNotBlank() || browseId != "FEmusic_home"
            if (hasTarget && chips.none { it.title.equals(title, ignoreCase = true) }) {
                chips.add(YtMoodChip(title = title, params = params, browseId = browseId))
            }
        }
        return chips.take(10)
    }

    private fun parseTopLevelContinuationToken(root: JSONObject): String? {
        val sectionList = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?: root.optJSONObject("continuationContents")?.optJSONObject("sectionListContinuation")
            ?: return null
        val conts = sectionList.optJSONArray("continuations") ?: return null
        for (i in 0 until conts.length()) {
            val o = conts.optJSONObject(i) ?: continue
            o.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }?.let { return it }
            o.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun sanitizeHeaderValue(raw: String): String =
        raw.replace("\r", "").replace("\n", "").filter { it.code in 32..126 }.trim()

    private fun postJson(endpoint: String, cookieHeader: String?, payload: JSONObject): JSONObject? =
        postJsonDetailed(
            endpoint = endpoint,
            cookieHeader = cookieHeader,
            payload = payload,
            clientVersion = activeClientVer(),
            visitorData = sessionVisitorData,
            authUser = sessionAuthUser,
            pageId = sessionPageId,
            legacyAuthOnly = false
        ).json

    private fun postJsonDetailed(
        endpoint: String,
        cookieHeader: String?,
        payload: JSONObject,
        clientVersion: String = activeClientVer(),
        visitorData: String = sessionVisitorData,
        authUser: String = sessionAuthUser,
        pageId: String = sessionPageId,
        legacyAuthOnly: Boolean = false
    ): HttpJsonResult = try {
        val url = "$ORIGIN/youtubei/v1/$endpoint${if (endpoint.contains("?")) "&" else "?"}prettyPrint=false"
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Origin", ORIGIN)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", clientVersion)
            .post(payload.toString().toRequestBody(JSON_MEDIA))

        if (!legacyAuthOnly) {
            builder.header("X-Goog-Api-Format-Version", "1")
        }
        val safeVisitor = sanitizeHeaderValue(visitorData)
        if (safeVisitor.isNotBlank()) {
            builder.header("X-Goog-Visitor-Id", safeVisitor)
        }

        if (!cookieHeader.isNullOrBlank()) {
            val safeCookie = sanitizeHeaderValue(cookieHeader)
            val auth = if (legacyAuthOnly) buildSapisidAuthHeader(safeCookie) else buildFullAuthHeader(safeCookie)
            if (auth != null) {
                val safeAuthUser = authUser.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: "0"
                builder.header("Cookie", safeCookie)
                builder.header("Authorization", auth)
                builder.header("X-Goog-AuthUser", safeAuthUser)
                builder.header("X-YouTube-Bootstrap-Logged-In", "true")
                val safePageId = sanitizeHeaderValue(pageId)
                if (safePageId.isNotBlank()) {
                    builder.header("X-Goog-PageId", safePageId)
                }
            }
        }
        NewPipeBootstrap.sharedHttpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "YTM $endpoint returned HTTP ${resp.code}")
                return@use HttpJsonResult(code = resp.code, error = "HTTP ${resp.code}")
            }
            val body = resp.body ?: return@use HttpJsonResult(code = resp.code, error = "Empty response")
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            body.byteStream().use { inp ->
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_JSON_BYTES) break
                    out.write(buf, 0, n)
                }
            }
            HttpJsonResult(json = JSONObject(out.toString(Charsets.UTF_8.name())), code = resp.code)
        }
    } catch (e: Exception) {
        Log.w(TAG, "YTM $endpoint failed", e)
        HttpJsonResult(error = e.javaClass.simpleName)
    }

    private fun webRemixContext(
        clientVersion: String = activeClientVer(),
        visitorData: String = sessionVisitorData
    ): JSONObject {
        val country = Locale.getDefault().country.takeIf { it.length == 2 } ?: "IN"
        val client = JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", clientVersion)
            .put("hl", "en")
            .put("gl", country)
        if (visitorData.isNotBlank()) {
            client.put("visitorData", visitorData)
        }
        return JSONObject().put("client", client)
    }

    private fun extractTracksRecursive(node: Any?, out: MutableList<TrackItem>, depth: Int) {
        if (node == null || depth > MAX_DEPTH) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicTwoRowItemRenderer")?.let { parseTwoRow(it)?.let(out::add) }
                node.optJSONObject("musicResponsiveListItemRenderer")?.let { parseResponsiveRow(it)?.let(out::add) }
                val keys = node.keys()
                while (keys.hasNext()) extractTracksRecursive(node.opt(keys.next()), out, depth + 1)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractTracksRecursive(node.opt(i), out, depth + 1)
            }
        }
    }

    private fun parsePlaylistPanelVideo(r: JSONObject): TrackItem? {
        val vid = r.optString("videoId").takeIf { it.length == 11 } ?: return null
        val title = r.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?.takeIf { it.isNotBlank() } ?: return null
        val artist = r.optJSONObject("longBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?.takeIf { it.isNotBlank() }
            ?: r.optJSONObject("shortBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?.takeIf { it.isNotBlank() }
            ?: "YouTube Music"
        val thumb = r.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.replace(THUMB_SIZE_REGEX, "=w544-h544")
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
        return TrackItem(
            id = "yt_$vid",
            title = cleanDisplayTitle(title, artist),
            artist = artist,
            durationMs = 0L,
            contentUri = "auralis://yt/$vid",
            artworkUri = thumb,
            source = TrackSource.ONLINE,
            onlineVideoId = vid
        )
    }

    private fun parseTwoRow(r: JSONObject): TrackItem? {
        val vid = r.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")
            ?.takeIf { it.length == 11 } ?: return null
        val title = r.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?.takeIf { it.isNotBlank() } ?: return null
        val subRuns = r.optJSONObject("subtitle")?.optJSONArray("runs")
        val artist = buildString {
            if (subRuns != null) {
                for (i in 0 until subRuns.length()) {
                    val t = subRuns.optJSONObject(i)?.optString("text").orEmpty()
                    if (t == " • " || t.contains(" views", true)) break
                    if (t.isNotBlank() && t != "Song" && t != "Video") append(t)
                }
            }
        }.trim().ifBlank { "YouTube Music" }
        val thumb = r.optJSONObject("thumbnailRenderer")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.replace(THUMB_SIZE_REGEX, "=w544-h544")
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
        return TrackItem(
            id = "yt_$vid",
            title = cleanDisplayTitle(title, artist),
            artist = artist,
            durationMs = 0L,
            contentUri = "auralis://yt/$vid",
            artworkUri = thumb,
            source = TrackSource.ONLINE,
            onlineVideoId = vid
        )
    }

    private fun parseResponsiveRow(r: JSONObject): TrackItem? {
        val vid = r.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.length == 11 } ?: return null
        val cols = r.optJSONArray("flexColumns") ?: return null
        val title = cols.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
            ?.takeIf { it.isNotBlank() } ?: return null
        val metaRuns = cols.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")
        val artist = if (metaRuns != null) {
            (0 until metaRuns.length())
                .mapNotNull { metaRuns.optJSONObject(it)?.optString("text")?.trim() }
                .firstOrNull {
                    it.isNotBlank() && it != "•" &&
                        !it.equals("Song", true) && !it.equals("Video", true) &&
                        !it.equals("Single", true) && !it.equals("EP", true)
                }
        } else null
        val finalArtist = artist ?: "YouTube Music"
        val thumb = r.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.replace(THUMB_SIZE_REGEX, "=w544-h544")
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
        return TrackItem(
            id = "yt_$vid",
            title = cleanDisplayTitle(title, finalArtist),
            artist = finalArtist,
            durationMs = 0L,
            contentUri = "auralis://yt/$vid",
            artworkUri = thumb,
            source = TrackSource.ONLINE,
            onlineVideoId = vid
        )
    }

    private fun collectObjectsByKey(node: Any?, targetKey: String, out: MutableList<JSONObject>, depth: Int) {
        if (node == null || depth > MAX_DEPTH) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject(targetKey)?.let(out::add)
                val keys = node.keys()
                while (keys.hasNext()) collectObjectsByKey(node.opt(keys.next()), targetKey, out, depth + 1)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectObjectsByKey(node.opt(i), targetKey, out, depth + 1)
            }
        }
    }
}
