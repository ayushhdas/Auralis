package com.auralis.player.data.online

import android.net.Uri
import android.util.Base64
import android.util.Log
import android.util.Xml
import com.auralis.player.data.db.LyricsCacheEntity
import com.auralis.player.data.db.LyricsDao
import com.auralis.player.data.model.LyricLine
import com.auralis.player.data.model.LyricWord
import com.auralis.player.data.model.LyricsCandidate
import com.auralis.player.data.model.LyricsData
import com.auralis.player.data.model.TrackItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

/**
 * Multi-source word-by-word & line-synced lyrics engine (ZERO API keys required).
 * Races LyricsPlus (Apple Music word-sync), BetterLyrics (TTML), LRCLIB, and KuGou with tight timeouts.
 */
class LyricsEngine(private val lyricsDao: LyricsDao) {
    private val client = NewPipeBootstrap.fastApiClient

    fun trackKeyFor(track: TrackItem): String =
        "${track.title.lowercase(Locale.ROOT).trim()}|${track.artist.lowercase(Locale.ROOT).trim()}|${track.durationMs / 1000L}"

    suspend fun getLyrics(track: TrackItem, forceRefresh: Boolean = false): LyricsData? =
        withContext(Dispatchers.IO) {
            val key = trackKeyFor(track)
            if (!forceRefresh) {
                lyricsDao.get(key)?.let { cached ->
                    val parsed = parseAny(key, cached.provider, cached.rawContent, cached.offsetMs)
                    if (parsed.lines.isNotEmpty()) return@withContext parsed
                }
            }

            // 1. Local sidecar .ttml / .lrc next to audio file
            readLocalSidecar(track)?.let { (provider, raw) ->
                val parsed = parseAny(key, provider, raw, 0L)
                if (parsed.lines.isNotEmpty()) {
                    lyricsDao.put(LyricsCacheEntity(key, provider, raw, parsed.isWordSynced, 0L, System.currentTimeMillis()))
                    return@withContext parsed
                }
            }

            val (cleanTitle, cleanArtist) = normalizeTitleAndArtist(track.title, track.artist)
            val durSec = (track.durationMs / 1000L).toInt()

            // 2. Race all providers concurrently with bounded timeouts so one slow host never stalls lyrics
            val candidates = coroutineScope {
                val lp = async { withTimeoutOrNull(5500L) { safeCall("LyricsPlus") { fetchLyricsPlus(cleanTitle, cleanArtist, durSec) } } }
                val bl = async { withTimeoutOrNull(5500L) { safeCall("BetterLyrics") { fetchBetterLyrics(cleanTitle, cleanArtist) } } }
                val lr = async { withTimeoutOrNull(5500L) { safeCall("LRCLIB") { fetchLrclibBest(cleanTitle, cleanArtist, durSec) } } }
                val kg = async { withTimeoutOrNull(6500L) { safeCall("KuGou") { fetchKugouBest(cleanTitle, cleanArtist, durSec) } } }
                listOfNotNull(lp.await(), bl.await(), lr.await(), kg.await())
            }

            val saneCandidates = candidates.filter { c ->
                durSec <= 0 || c.durationSec <= 0 || abs(c.durationSec - durSec) <= 20
            }.ifEmpty { candidates }

            val best = saneCandidates.sortedWith(
                compareByDescending<LyricsCandidate> { it.isWordSynced }
                    .thenByDescending { it.isLineSynced }
                    .thenBy { if (durSec > 0 && it.durationSec > 0) abs(it.durationSec - durSec) else 999 }
            ).firstOrNull() ?: return@withContext null

            val parsed = parseAny(key, best.provider, best.rawTtmlOrLrc, 0L)
            if (parsed.lines.isNotEmpty()) {
                lyricsDao.put(
                    LyricsCacheEntity(key, best.provider, best.rawTtmlOrLrc, parsed.isWordSynced, 0L, System.currentTimeMillis())
                )
            }
            parsed.takeIf { it.lines.isNotEmpty() }
        }

    suspend fun searchCandidates(query: String, artist: String = ""): List<LyricsCandidate> =
        withContext(Dispatchers.IO) {
            val (cleanTitle, cleanArtist) = normalizeTitleAndArtist(query, artist)
            if (cleanTitle.isBlank()) return@withContext emptyList()
            val results = mutableListOf<LyricsCandidate>()
            coroutineScope {
                val lp = async {
                    if (cleanArtist.isNotBlank()) withTimeoutOrNull(5500L) { safeCall("LyricsPlus") { fetchLyricsPlus(cleanTitle, cleanArtist, 0) } } else null
                }
                val bl = async {
                    if (cleanArtist.isNotBlank()) withTimeoutOrNull(5500L) { safeCall("BetterLyrics") { fetchBetterLyrics(cleanTitle, cleanArtist) } } else null
                }
                val lr = async {
                    withTimeoutOrNull(5500L) {
                        val primary = safeCall("LRCLIB") { searchLrclib(cleanTitle, cleanArtist) }.orEmpty()
                        if (primary.isNotEmpty() || cleanArtist.isBlank()) primary
                        else safeCall("LRCLIB") { searchLrclib(cleanTitle, "") }.orEmpty()
                    }.orEmpty()
                }
                val kg = async { withTimeoutOrNull(6500L) { safeCall("KuGou") { fetchKugouBest(cleanTitle, cleanArtist, 0) } } }
                lp.await()?.let(results::add)
                bl.await()?.let(results::add)
                results.addAll(lr.await())
                kg.await()?.let(results::add)
            }
            results.distinctBy { it.id }
        }

    suspend fun saveManualChoice(track: TrackItem, candidate: LyricsCandidate): LyricsData =
        withContext(Dispatchers.IO) {
            val key = trackKeyFor(track)
            val parsed = parseAny(key, candidate.provider, candidate.rawTtmlOrLrc, 0L)
            if (parsed.lines.isNotEmpty()) {
                lyricsDao.put(
                    LyricsCacheEntity(key, candidate.provider, candidate.rawTtmlOrLrc, parsed.isWordSynced, 0L, System.currentTimeMillis())
                )
            }
            parsed
        }

    suspend fun updateOffset(trackKey: String, offsetMs: Long) {
        lyricsDao.updateOffset(trackKey, offsetMs)
    }

    private inline fun <T> safeCall(tag: String, block: () -> T): T? {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LyricsEngine", "$tag lookup failed: ${e.message}")
            null
        }
    }

    private fun readLocalSidecar(track: TrackItem): Pair<String, String>? {
        val uri = track.effectiveUri
        if (!uri.startsWith("/") && !uri.startsWith("file://")) return null
        val path = if (uri.startsWith("file://")) {
            runCatching { Uri.parse(uri).path }.getOrNull() ?: uri.removePrefix("file://")
        } else uri
        val f = File(path)
        val base = f.nameWithoutExtension
        val dir = f.parentFile ?: return null
        val maxBytes = 2L * 1024 * 1024
        val ttml = File(dir, "$base.ttml")
        if (ttml.exists() && ttml.canRead() && ttml.length() in 1L..maxBytes) {
            val text = ttml.readText(Charsets.UTF_8).removePrefix("\uFEFF")
            if (parseTtml(text).isNotEmpty()) return "Local TTML" to text
        }
        val lrc = File(dir, "$base.lrc")
        if (lrc.exists() && lrc.canRead() && lrc.length() in 1L..maxBytes) {
            val text = lrc.readText(Charsets.UTF_8).removePrefix("\uFEFF")
            if (text.isNotBlank()) return "Local LRC" to text
        }
        return null
    }

    private fun fetchLyricsPlus(title: String, artist: String, durSec: Int): LyricsCandidate? {
        if (title.isBlank() || artist.isBlank()) return null
        val params = buildString {
            append("title=").append(enc(title))
            append("&artist=").append(enc(artist))
            if (durSec > 0) append("&duration=").append(durSec)
        }
        val url = "https://lyricsplus.binimum.org/v2/lyrics/get?$params"
        val req = Request.Builder().url(url).header("User-Agent", "Auralis/6.0 (Android)").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val root = JSONObject(body)
            val linesArr = root.optJSONArray("lyrics") ?: return null
            if (linesArr.length() == 0) return null
            val typeStr = root.optString("type")
            val isWord = typeStr.equals("Word", true) || typeStr.equals("Syllable", true)
            val sb = StringBuilder()
            var hasWords = false
            val previewList = mutableListOf<String>()

            for (i in 0 until linesArr.length()) {
                val obj = linesArr.optJSONObject(i) ?: continue
                val lineTime = obj.optLong("time", -1L)
                if (lineTime < 0L) continue
                val syls = obj.optJSONArray("syllabus")
                val lineBuf = StringBuilder()
                val plainBuf = StringBuilder()
                if (isWord && syls != null && syls.length() > 0) {
                    val wordBuf = StringBuilder()
                    var wordStart = -1L
                    fun flushWord() {
                        if (wordBuf.isNotEmpty() && wordStart >= 0L) {
                            val safeWord = wordBuf.toString().replace("<", "‹").replace(">", "›")
                            lineBuf.append("<").append(fmtLrcTime(wordStart)).append(">").append(safeWord).append(" ")
                            plainBuf.append(wordBuf).append(" ")
                            hasWords = true
                            wordBuf.setLength(0)
                            wordStart = -1L
                        }
                    }
                    for (j in 0 until syls.length()) {
                        val s = syls.optJSONObject(j) ?: continue
                        val rawTxt = s.optString("text").takeIf { it != "null" }.orEmpty()
                        if (rawTxt.startsWith(" ")) flushWord()
                        val trimmed = rawTxt.trim()
                        if (trimmed.isEmpty()) {
                            flushWord()
                            continue
                        }
                        if (wordStart < 0L) wordStart = s.optLong("time", lineTime)
                        wordBuf.append(trimmed)
                        if (rawTxt.endsWith(" ")) flushWord()
                    }
                    flushWord()
                }
                val fallbackTxt = obj.optString("text").takeIf { it != "null" }.orEmpty().trim()
                val content = if (lineBuf.isNotEmpty()) lineBuf.toString().trim() else fallbackTxt
                val plain = if (plainBuf.isNotEmpty()) plainBuf.toString().trim() else fallbackTxt
                if (content.isNotEmpty()) {
                    sb.append("[").append(fmtLrcTime(lineTime)).append("]").append(content).append("\n")
                    if (previewList.size < 2 && plain.isNotEmpty()) previewList.add(plain)
                }
            }
            val rawLrc = sb.toString().trim()
            if (rawLrc.isEmpty()) return null
            return LyricsCandidate(
                id = "lplus_${title}_${artist}_$durSec",
                title = title,
                artist = artist,
                provider = if (hasWords) "LyricsPlus · Apple" else "LyricsPlus",
                durationSec = 0, // Unknown response duration so ranking doesn't fake delta 0
                isWordSynced = hasWords,
                isLineSynced = true,
                preview = previewList.joinToString(" · "),
                rawTtmlOrLrc = rawLrc
            )
        }
    }

    private fun fmtLrcTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val min = clamped / 60_000L
        val sec = (clamped % 60_000L) / 1000L
        val cs = (clamped % 1000L) / 10L
        return String.format(Locale.US, "%02d:%02d.%02d", min, sec, cs)
    }

    private fun fetchBetterLyrics(title: String, artist: String): LyricsCandidate? {
        if (title.isBlank() || artist.isBlank()) return null
        val url = "https://lyrics-api.boidu.dev/getLyrics?s=${enc(title)}&a=${enc(artist)}"
        val req = Request.Builder().url(url).header("User-Agent", "Auralis/6.0").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val ttml = JSONObject(body).optString("ttml").takeIf { it != "null" }.orEmpty()
            if (!ttml.contains("<p", ignoreCase = true)) return null
            val parsed = parseTtml(ttml)
            if (parsed.isEmpty()) return null
            val wordSynced = parsed.any { it.hasWordTiming }
            return LyricsCandidate(
                id = "bl_${title}_${artist}_${ttml.hashCode()}",
                title = title,
                artist = artist,
                provider = "BetterLyrics",
                durationSec = 0,
                isWordSynced = wordSynced,
                isLineSynced = true,
                preview = parsed.take(2).joinToString(" · ") { it.text },
                rawTtmlOrLrc = ttml
            )
        }
    }

    private fun fetchLrclibBest(title: String, artist: String, durSec: Int): LyricsCandidate? {
        val comparator = compareByDescending<LyricsCandidate> { it.isWordSynced }
            .thenByDescending { it.isLineSynced }
            .thenBy { if (durSec > 0 && it.durationSec > 0) abs(it.durationSec - durSec) else 999 }
        val list = searchLrclib(title, artist)
        if (list.isNotEmpty()) return list.sortedWith(comparator).first()
        return searchLrclib("$title $artist".trim(), "").sortedWith(comparator).firstOrNull()
    }

    private fun searchLrclib(title: String, artist: String): List<LyricsCandidate> {
        val q = "$title $artist".trim()
        if (q.isBlank()) return emptyList()
        val url = "https://lrclib.net/api/search?q=${enc(q)}"
        val req = Request.Builder().url(url).header("User-Agent", "Auralis/6.0 (Android)").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string()?.trim() ?: return emptyList()
            if (!body.startsWith("[")) return emptyList()
            val arr = JSONArray(body)
            val out = mutableListOf<LyricsCandidate>()
            for (i in 0 until minOf(arr.length(), 10)) {
                val o = arr.optJSONObject(i) ?: continue
                val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                val raw = synced ?: plain ?: continue
                val isEnh = ENH_WORD_TAG_REGEX.containsMatchIn(raw)
                out.add(
                    LyricsCandidate(
                        id = "lrc_${o.optInt("id")}",
                        title = o.optString("trackName", title),
                        artist = o.optString("artistName", artist),
                        provider = "LRCLIB",
                        durationSec = o.optDouble("duration", 0.0).toInt(),
                        isWordSynced = isEnh,
                        isLineSynced = synced != null,
                        preview = raw.lines().filter { it.isNotBlank() }.take(2).joinToString(" · ")
                            .replace(BRACKET_TAG_REGEX, "")
                            .replace(ANGLE_TAG_REGEX, "")
                            .trim(),
                        rawTtmlOrLrc = raw
                    )
                )
            }
            return out
        }
    }

    private fun fetchKugouBest(title: String, artist: String, durSec: Int): LyricsCandidate? {
        val kw = "$artist - $title".trim(' ', '-')
        if (kw.isBlank()) return null
        val url = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${enc(kw)}&duration=${durSec * 1000L}"
        val req = Request.Builder().url(url).header("User-Agent", "Auralis/6.0").build()
        val chosen: Triple<String, String, Triple<String, String, Int>> = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            val cands = root.optJSONArray("candidates") ?: return null
            if (cands.length() == 0) return null
            var bestObj: JSONObject? = null
            var bestScore = Int.MAX_VALUE
            for (i in 0 until minOf(cands.length(), 6)) {
                val c = cands.optJSONObject(i) ?: continue
                val cDur = c.optInt("duration", 0) / 1000
                val score = if (durSec > 0 && cDur > 0) abs(cDur - durSec) else i * 5
                if (score < bestScore) {
                    bestScore = score; bestObj = c
                }
            }
            val best = bestObj ?: return null
            val id = best.optString("id")
            val key = best.optString("accesskey")
            if (id.isBlank() || key.isBlank()) return null
            Triple(id, key, Triple(best.optString("song", title), best.optString("singer", artist), best.optInt("duration", 0) / 1000))
        }

        val (id, key, meta) = chosen
        val dlUrl = "https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(id)}&accesskey=${enc(key)}&fmt=lrc&charset=utf8"
        val dlReq = Request.Builder().url(dlUrl).header("User-Agent", "Auralis/6.0").build()
        client.newCall(dlReq).execute().use { dlResp ->
            if (!dlResp.isSuccessful) return null
            val contentB64 = JSONObject(dlResp.body?.string() ?: return null).optString("content")
            if (contentB64.isBlank()) return null
            val decoded = runCatching {
                String(Base64.decode(contentB64, Base64.DEFAULT), Charsets.UTF_8).removePrefix("\uFEFF").trim()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val isLine = LRC_TIME_TEST_REGEX.containsMatchIn(decoded)
            return LyricsCandidate(
                id = "kg_$id",
                title = meta.first,
                artist = meta.second,
                provider = "KuGou",
                durationSec = meta.third,
                isWordSynced = false,
                isLineSynced = isLine,
                preview = decoded.lines().map { it.replace(BRACKET_TAG_REGEX, "").trim() }
                    .filter { it.isNotBlank() }.take(2).joinToString(" · "),
                rawTtmlOrLrc = decoded
            )
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    companion object {
        private val LABEL_NOISE_REGEX = Regex(
            "(atlantic records|interscope|republic records|columbia records|rca records|def jam|sony music|warner music|universal music|t-series|think music|think originals|saregama|zee music|yrf|tips official|vevo|- topic|official|music video|unknown artist|youtube music)",
            RegexOption.IGNORE_CASE
        )
        private val FEAT_STRIP_REGEX = Regex("\\s+(?:feat\\.?|ft\\.?)\\b.*", RegexOption.IGNORE_CASE)
        private val CLEAN_BRACKET_REGEX = Regex(
            "\\s*[\\[(][^)\\]]*\\b(official|audio|video|lyrics?|hd|4k|visualizer|remaster|from|ost|soundtrack|motion picture|ft\\.?|feat\\.?|slowed|reverb|sped|version|edit|explicit|clean)\\b[^)\\]]*[)\\]]",
            RegexOption.IGNORE_CASE
        )
        private val TTML_DETECT_REGEX = Regex("^\\s*(?:<\\?xml[^>]*>\\s*)?<([a-z0-9_]+:)?tt\\b", RegexOption.IGNORE_CASE)
        private val ENH_WORD_TAG_REGEX = Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>")
        private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*]")
        private val ANGLE_TAG_REGEX = Regex("<[^>]*>")
        private val LRC_TAG_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        private val LRC_META_REGEX = Regex("^\\[(?:ti|ar|al|by|offset|length|re|ve):.*]$", RegexOption.IGNORE_CASE)
        private val LRC_WORD_TAG_REGEX = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>([^<]*)")
        private val LRC_TIME_TEST_REGEX = Regex("\\[\\d{1,3}:\\d{2}")
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        fun cleanQuery(raw: String): String = raw
            .replace(CLEAN_BRACKET_REGEX, "")
            .replace(Regex("\\s*\\|.*$"), "")
            .replace(Regex("\\s+-\\s+(?:from|official|lyric)\\b.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\.(mp3|flac|m4a|opus|wav|ogg)$", RegexOption.IGNORE_CASE), "")
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        fun normalizeTitleAndArtist(rawTitle: String, rawArtist: String): Pair<String, String> {
            val cleanedTitleFull = cleanQuery(rawTitle)
            val cleanedArtistRaw = cleanQuery(
                rawArtist.substringBefore(",").substringBefore("&").replace(FEAT_STRIP_REGEX, "")
            )
            val artistIsLabel = cleanedArtistRaw.isBlank() || LABEL_NOISE_REGEX.containsMatchIn(cleanedArtistRaw)
            val dashParts = cleanedTitleFull.split(" - ", limit = 2).map { it.trim() }
            return if (dashParts.size == 2 && dashParts[0].isNotBlank() && dashParts[1].isNotBlank() && artistIsLabel) {
                dashParts[1] to dashParts[0]
            } else {
                val finalTitle = if (dashParts.size == 2 && dashParts[0].equals(cleanedArtistRaw, ignoreCase = true)) {
                    dashParts[1]
                } else cleanedTitleFull
                val finalArtist = if (artistIsLabel) "" else cleanedArtistRaw
                finalTitle to finalArtist
            }
        }

        fun parseAny(trackKey: String, provider: String, raw: String, offsetMs: Long): LyricsData {
            val trimmed = raw.removePrefix("\uFEFF").trim()
            val lines = if (TTML_DETECT_REGEX.containsMatchIn(trimmed)) {
                parseTtml(trimmed)
            } else {
                parseLrc(trimmed)
            }
            val wordSynced = lines.any { it.hasWordTiming }
            return LyricsData(
                trackKey = trackKey,
                provider = provider,
                lines = lines,
                isWordSynced = wordSynced,
                rawText = raw,
                offsetMs = offsetMs
            )
        }

        fun parseTtml(xml: String): List<LyricLine> {
            val lines = mutableListOf<LyricLine>()
            runCatching {
                val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                    isExpandEntityReferences = false
                }
                val doc = dbf.newDocumentBuilder().parse(
                    org.xml.sax.InputSource(StringReader(xml.removePrefix("\uFEFF")))
                )

                fun attr(el: org.w3c.dom.Element, name: String): String? {
                    val attrs = el.attributes
                    for (i in 0 until attrs.length) {
                        val node = attrs.item(i)
                        val aName = node.localName ?: node.nodeName
                        if (aName == name || node.nodeName.endsWith(":$name")) return node.nodeValue
                    }
                    return null
                }

                fun walkPChild(
                    node: org.w3c.dom.Node,
                    skip: Boolean,
                    lineText: StringBuilder,
                    words: MutableList<LyricWord>
                ) {
                    when (node.nodeType) {
                        org.w3c.dom.Node.TEXT_NODE, org.w3c.dom.Node.CDATA_SECTION_NODE -> {
                            if (!skip) lineText.append(node.nodeValue.orEmpty())
                        }
                        org.w3c.dom.Node.ELEMENT_NODE -> {
                            val el = node as org.w3c.dom.Element
                            val local = (el.localName ?: el.tagName).lowercase(Locale.ROOT).substringAfter(':')
                            when (local) {
                                "br" -> if (!skip && lineText.isNotEmpty() && !lineText.last().isWhitespace()) {
                                    lineText.append(' ')
                                }
                                "span" -> {
                                    val role = attr(el, "role").orEmpty().lowercase(Locale.ROOT)
                                    val nextSkip = skip || role == "x-translation" || role == "x-roman"
                                    val bRaw = attr(el, "begin")
                                    val sb = if (bRaw != null) parseTimestampMs(bRaw) else -1L
                                    val eRaw = attr(el, "end")
                                    val dRaw = attr(el, "dur")
                                    val se = when {
                                        eRaw != null -> parseTimestampMs(eRaw)
                                        dRaw != null && sb >= 0L -> sb + parseTimestampMs(dRaw)
                                        else -> -1L
                                    }
                                    val beforeLen = lineText.length
                                    val kids = el.childNodes
                                    for (i in 0 until kids.length) {
                                        walkPChild(kids.item(i), nextSkip, lineText, words)
                                    }
                                    if (!nextSkip && sb >= 0L) {
                                        val wt = lineText.substring(beforeLen).trim()
                                        if (wt.isNotEmpty()) {
                                            words.add(LyricWord(wt, sb, if (se > sb) se else sb + 250L))
                                        }
                                    }
                                }
                                else -> {
                                    val kids = el.childNodes
                                    for (i in 0 until kids.length) {
                                        walkPChild(kids.item(i), skip, lineText, words)
                                    }
                                }
                            }
                        }
                    }
                }

                val pNodes = doc.getElementsByTagNameNS("*", "p")
                val targetNodes = if (pNodes.length > 0) pNodes else doc.getElementsByTagName("p")
                for (idx in 0 until targetNodes.length) {
                    val el = targetNodes.item(idx) as? org.w3c.dom.Element ?: continue
                    val pBegin = attr(el, "begin")?.let(::parseTimestampMs) ?: -1L
                    val endRaw = attr(el, "end")
                    val durRaw = attr(el, "dur")
                    val pEnd = when {
                        endRaw != null -> parseTimestampMs(endRaw)
                        durRaw != null && pBegin >= 0L -> pBegin + parseTimestampMs(durRaw)
                        else -> -1L
                    }
                    val words = mutableListOf<LyricWord>()
                    val lineText = StringBuilder()
                    val kids = el.childNodes
                    for (i in 0 until kids.length) {
                        walkPChild(kids.item(i), skip = false, lineText = lineText, words = words)
                    }
                    val full = lineText.toString().replace(MULTI_SPACE_REGEX, " ").trim()
                    if (full.isNotEmpty()) {
                        val start = when {
                            pBegin >= 0L -> pBegin
                            words.isNotEmpty() -> words.first().startMs
                            else -> 0L
                        }
                        val end = when {
                            pEnd > start -> pEnd
                            words.isNotEmpty() -> maxOf(words.last().endMs, start + 600L)
                            else -> start + 3500L
                        }
                        lines.add(LyricLine(start, end, full, words.sortedBy { it.startMs }))
                    }
                }
            }.onFailure { runCatching { Log.w("LyricsEngine", "TTML parse error: ${it.message}") } }
            return lines.sortedBy { it.startMs }
        }

        fun parseLrc(raw: String): List<LyricLine> {
            val cleanedRaw = raw.removePrefix("\uFEFF")
            val entries = mutableListOf<Triple<Long, String, List<LyricWord>>>()

            for (line in cleanedRaw.lines()) {
                val matches = LRC_TAG_REGEX.findAll(line).toList()
                if (matches.isEmpty()) continue
                val contentAfterTags = line.substring(matches.last().range.last + 1).trim()
                if (contentAfterTags.isEmpty()) continue

                val wordMatches = LRC_WORD_TAG_REGEX.findAll(contentAfterTags).toList()
                val baseWords = mutableListOf<LyricWord>()
                val cleanText = if (wordMatches.isNotEmpty()) {
                    val baseStart = lrcTimeToMs(matches.first().groupValues[1], matches.first().groupValues[2], matches.first().groupValues[3])
                    // Preserve any prefix text before the first <timestamp>
                    val prefix = contentAfterTags.substring(0, wordMatches.first().range.first).trim()
                    val textBuf = StringBuilder()
                    if (prefix.isNotEmpty()) {
                        val firstWs = lrcTimeToMs(wordMatches.first().groupValues[1], wordMatches.first().groupValues[2], wordMatches.first().groupValues[3])
                        baseWords.add(LyricWord(prefix, baseStart, maxOf(firstWs, baseStart + 80L)))
                        textBuf.append(prefix)
                    }
                    for (i in wordMatches.indices) {
                        val m = wordMatches[i]
                        val ws = lrcTimeToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                        val nextWs = if (i + 1 < wordMatches.size) {
                            val nm = wordMatches[i + 1]
                            lrcTimeToMs(nm.groupValues[1], nm.groupValues[2], nm.groupValues[3])
                        } else ws + 450L
                        val rawPiece = m.groupValues[4]
                        val txt = rawPiece.trim()
                        if (txt.isNotEmpty()) {
                            baseWords.add(LyricWord(txt, ws, maxOf(nextWs, ws + 80L)))
                            val startsWithPunct = txt.first() in ".,!?;:)]}"
                            if (textBuf.isNotEmpty() && !startsWithPunct) textBuf.append(' ')
                            textBuf.append(txt)
                        }
                    }
                    textBuf.toString().trim()
                } else contentAfterTags

                if (cleanText.isEmpty()) continue
                val anchorMs = lrcTimeToMs(matches.first().groupValues[1], matches.first().groupValues[2], matches.first().groupValues[3])
                for (m in matches) {
                    val ms = lrcTimeToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    // Time-shift word timestamps cleanly for repeated chorus tags [00:10][00:45]
                    val delta = ms - anchorMs
                    val shiftedWords = if (delta == 0L || baseWords.isEmpty()) baseWords else {
                        baseWords.map { w -> w.copy(startMs = (w.startMs + delta).coerceAtLeast(0L), endMs = (w.endMs + delta).coerceAtLeast(0L)) }
                    }
                    entries.add(Triple(ms, cleanText, shiftedWords))
                }
            }

            if (entries.isEmpty()) {
                return cleanedRaw.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !LRC_META_REGEX.matches(it) }
                    .map { t -> LyricLine(0L, 0L, t, emptyList()) }
            }

            entries.sortBy { it.first }
            return entries.mapIndexed { i, (start, text, words) ->
                val end = if (i + 1 < entries.size) {
                    entries[i + 1].first.coerceAtLeast(start + 120L)
                } else {
                    start + 4500L
                }
                LyricLine(start, end, text, words)
            }
        }

        private fun lrcTimeToMs(minS: String, secS: String, fracS: String): Long {
            val min = minS.toLongOrNull() ?: 0L
            val sec = (secS.toLongOrNull() ?: 0L).coerceIn(0L, 59L)
            val frac = when (fracS.length) {
                0 -> 0L
                1 -> (fracS.toLongOrNull() ?: 0L) * 100L
                2 -> (fracS.toLongOrNull() ?: 0L) * 10L
                else -> fracS.take(3).toLongOrNull() ?: 0L
            }
            return (min * 60L + sec) * 1000L + frac
        }

        private fun parseTimestampMs(raw: String?): Long {
            if (raw.isNullOrBlank()) return 0L
            val s = raw.trim().lowercase(Locale.ROOT)
            return when {
                s.endsWith("ms") -> (s.dropLast(2).toDoubleOrNull() ?: 0.0).toLong()
                s.endsWith("s") -> ((s.dropLast(1).toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                s.endsWith("m") -> ((s.dropLast(1).toDoubleOrNull() ?: 0.0) * 60_000.0).toLong()
                s.endsWith("h") -> ((s.dropLast(1).toDoubleOrNull() ?: 0.0) * 3_600_000.0).toLong()
                else -> {
                    val parts = s.split(":")
                    when (parts.size) {
                        3 -> ((parts[0].toLongOrNull() ?: 0L) * 3600L + (parts[1].toLongOrNull() ?: 0L) * 60L) * 1000L +
                            ((parts[2].toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                        2 -> (parts[0].toLongOrNull() ?: 0L) * 60_000L +
                            ((parts[1].toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                        else -> ((s.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                    }
                }
            }
        }
    }
}
