package com.auralis.player.video

import android.content.Context
import android.net.Uri
import android.util.Log
import com.auralis.player.data.online.NewPipeBootstrap
import com.auralis.player.data.online.OnlineCaptionTrack
import com.auralis.player.data.online.OkHttpNewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Hardened zero-API-key subtitle engine:
 * - Overlapping-cue-safe lookup (joins simultaneous dialogue cleanly!)
 * - Path-traversal-proof caching with size limits & ZIP archive extraction for SubDL
 * - Correct tag-strip-before-entity-decode order (never eats "a < b")
 * - ASS Format: column mapping + skips vector drawing tags ({\p1})
 */
object SubtitleEngine {
    private const val TAG = "SubtitleEngine"
    private const val MAX_SUB_BYTES = 5 * 1024 * 1024

    private val TAG_REGEX = Regex("<[^>]+>")
    private val BRACE_TAG_REGEX = Regex("\\{[^}]+}")
    private val ASS_DRAW_REGEX = Regex("\\{\\\\p[1-9][^}]*}", RegexOption.IGNORE_CASE)
    private val NUMERIC_DEC_ENTITY = Regex("&#(\\d+);")
    private val NUMERIC_HEX_ENTITY = Regex("&#[xX]([0-9a-fA-F]+);")
    private val EVENTS_HEADER_REGEX = Regex("(?im)^\\[Events]\\s*$")
    private val MULTI_SPACE = Regex("\\s+")
    private val SAFE_NAME_REGEX = Regex("[^a-zA-Z0-9_-]")
    private val SAFE_EXT_SET = setOf("srt", "vtt", "ass", "ssa", "xml", "srv3", "json3")

    fun parseText(raw: String): List<SubtitleCue> {
        val normalized = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n").trim()
        return when {
            normalized.startsWith("{") && normalized.contains("\"events\"") -> parseYouTubeJson3(normalized)
            EVENTS_HEADER_REGEX.containsMatchIn(normalized) -> parseAss(normalized)
            normalized.contains("<transcript", ignoreCase = true) || normalized.contains("<text ", ignoreCase = true) -> parseYouTubeXml(normalized)
            normalized.contains("<p ", ignoreCase = true) && normalized.contains("</p>", ignoreCase = true) -> parseSrv3Xml(normalized)
            normalized.contains("-->") -> parseSrtOrVtt(normalized)
            else -> emptyList()
        }.sortedBy { it.startMs }
    }

    /** Returns all cues active at positionMs - delayMs, properly handling overlapping dialogue. */
    fun activeCueText(cues: List<SubtitleCue>, positionMs: Long, delayMs: Long): String? {
        if (cues.isEmpty()) return null
        val target = positionMs - delayMs
        // Binary search to first index where startMs > target, then scan backward safely
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= target) lo = mid + 1 else hi = mid
        }
        var active: MutableList<String>? = null
        var i = lo - 1
        var seenFarGap = 0
        while (i >= 0) {
            val c = cues[i]
            if (target in c.startMs..c.endMs) {
                if (active == null) active = ArrayList(2)
                active.add(c.text)
                seenFarGap = 0
            } else if (target - c.startMs > 60_000L) {
                seenFarGap++
                if (seenFarGap > 16) break
            }
            i--
        }
        if (active == null) return null
        return if (active.size == 1) active[0] else active.asReversed().joinToString("\n")
    }

    suspend fun copyUriToCache(context: Context, uri: Uri, hintName: String = "sub.srt"): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
                val rawExt = hintName.substringAfterLast('.', "srt").lowercase(Locale.ROOT)
                val ext = if (rawExt in SAFE_EXT_SET) rawExt else "srt"
                val stem = shortHash(uri.toString() + "_" + hintName)
                val tmp = File(dir, "local_$stem.$ext.part")
                val dest = File(dir, "local_$stem.$ext")
                val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
                var total = 0L
                input.use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_SUB_BYTES) error("Subtitle exceeds 5 MB limit")
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (tmp.renameTo(dest)) dest else {
                    tmp.delete(); null
                }
            }.onFailure { Log.w(TAG, "copyUriToCache failed", it) }.getOrNull()
        }

    suspend fun downloadCaption(context: Context, track: OnlineCaptionTrack): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
                val safeLang = track.languageCode.replace(SAFE_NAME_REGEX, "_").take(12).ifBlank { "sub" }
                val baseUri = runCatching { Uri.parse(track.url) }.getOrNull() ?: return@runCatching null
                val hasFmt = !baseUri.getQueryParameter("fmt").isNullOrBlank()
                val preferredUrl = if (track.url.contains("timedtext") && !hasFmt) {
                    baseUri.buildUpon().appendQueryParameter("fmt", "vtt").build().toString()
                } else track.url
                val urlsToTry = if (preferredUrl != track.url) listOf(preferredUrl, track.url) else listOf(track.url)

                for (u in urlsToTry) {
                    if (!u.startsWith("https://")) continue
                    val req = Request.Builder().url(u)
                        .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                        .build()
                    val bytes = runCatching {
                        NewPipeBootstrap.fastApiClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val body = resp.body ?: return@use null
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            var total = 0
                            body.byteStream().use { inp ->
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n < 0) break
                                    total += n
                                    if (total > MAX_SUB_BYTES) return@use null
                                    out.write(buf, 0, n)
                                }
                            }
                            out.toByteArray()
                        }
                    }.getOrNull() ?: continue

                    // Handle SubDL ZIP archives automatically!
                    val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
                    val text = if (isZip) {
                        extractSubtitleFromZip(bytes)
                    } else {
                        String(bytes, Charsets.UTF_8)
                    } ?: continue

                    val parsed = parseText(text)
                    if (parsed.isNotEmpty()) {
                        val isVtt = u.contains("fmt=vtt") || text.trimStart().startsWith("WEBVTT")
                        val rawExt = if (isVtt) "vtt" else track.format.lowercase(Locale.ROOT)
                        val ext = if (rawExt in SAFE_EXT_SET) rawExt else "srt"
                        val dest = File(dir, "yt_${safeLang}_${shortHash(u)}.$ext")
                        dest.writeText(text, Charsets.UTF_8)
                        return@runCatching dest
                    }
                }
                null
            }.onFailure { Log.w(TAG, "downloadCaption failed", it) }.getOrNull()
        }

    private fun extractSubtitleFromZip(zipBytes: ByteArray): String? {
        return runCatching {
            ZipInputStream(zipBytes.inputStream()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.lowercase(Locale.ROOT)
                    if (!entry.isDirectory && (name.endsWith(".srt") || name.endsWith(".vtt") || name.endsWith(".ass") || name.endsWith(".ssa"))) {
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_SUB_BYTES) break
                            out.write(buf, 0, n)
                        }
                        return out.toString(Charsets.UTF_8.name())
                    }
                }
                null
            }
        }.getOrNull()
    }

    suspend fun searchSubdl(query: String, apiKey: String, language: String = "EN"): List<OnlineCaptionTrack> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || query.isBlank()) return@withContext emptyList()
            runCatching {
                val q = URLEncoder.encode(query.trim(), "UTF-8")
                val k = URLEncoder.encode(apiKey.trim(), "UTF-8")
                val lang = URLEncoder.encode(language.trim().uppercase(Locale.ROOT).ifBlank { "EN" }, "UTF-8")
                val url = "https://api.subdl.com/api/v1/subtitles?api_key=$k&film_name=$q&languages=$lang"
                val req = Request.Builder().url(url).header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT).build()
                NewPipeBootstrap.fastApiClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONObject(resp.body?.string() ?: return@use emptyList())
                        .optJSONArray("subtitles") ?: return@use emptyList()
                    val out = mutableListOf<OnlineCaptionTrack>()
                    for (i in 0 until minOf(arr.length(), 8)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val path = o.optString("url").takeIf { it.isNotBlank() && it != "null" } ?: continue
                        val dlUrl = when {
                            path.startsWith("https://") -> path
                            path.startsWith("http://") -> "https://" + path.removePrefix("http://")
                            path.startsWith("/") -> "https://dl.subdl.com$path"
                            else -> "https://dl.subdl.com/$path"
                        }
                        val release = o.optString("release_name").takeIf { it.isNotBlank() && it != "null" }
                            ?: "SubDL $lang ${i + 1}"
                        out.add(
                            OnlineCaptionTrack(
                                label = release.take(28),
                                languageCode = o.optString("lang", lang.lowercase(Locale.ROOT)).takeIf { it != "null" } ?: "en",
                                url = dlUrl,
                                format = "srt"
                            )
                        )
                    }
                    out
                }
            }.onFailure { Log.w(TAG, "SubDL search failed", it) }.getOrDefault(emptyList())
        }

    private fun parseYouTubeXml(raw: String): List<SubtitleCue> {
        val tagRegex = Regex("<text\\b([^>]*)>([\\s\\S]*?)</text>", RegexOption.IGNORE_CASE)
        val startAttr = Regex("\\bstart=[\"']([0-9.]+)[\"']", RegexOption.IGNORE_CASE)
        val durAttr = Regex("\\bdur=[\"']([0-9.]+)[\"']", RegexOption.IGNORE_CASE)
        return tagRegex.findAll(raw).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val start = ((startAttr.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null) * 1000.0).toLong()
            val dur = ((durAttr.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 2.5) * 1000.0).toLong().coerceAtLeast(400L)
            // Strip tags BEFORE decoding entities so literal "a &lt; b &gt; c" survives intact!
            val txt = decodeEntities(m.groupValues[2].replace(TAG_REGEX, "")).trim()
            if (txt.isEmpty()) null else SubtitleCue(start, start + dur, txt)
        }.toList()
    }

    private fun parseSrv3Xml(raw: String): List<SubtitleCue> {
        val pRegex = Regex("<p\\b([^>]*)>([\\s\\S]*?)</p>", RegexOption.IGNORE_CASE)
        val tAttr = Regex("\\bt=[\"'](\\d+)[\"']", RegexOption.IGNORE_CASE)
        val dAttr = Regex("\\bd=[\"'](\\d+)[\"']", RegexOption.IGNORE_CASE)
        return pRegex.findAll(raw).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val start = tAttr.find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val dur = (dAttr.find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 2500L).coerceAtLeast(400L)
            val txt = decodeEntities(m.groupValues[2].replace(TAG_REGEX, "")).replace(MULTI_SPACE, " ").trim()
            if (txt.isEmpty()) null else SubtitleCue(start, start + dur, txt)
        }.toList()
    }

    private fun parseYouTubeJson3(raw: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        runCatching {
            val events = JSONObject(raw).optJSONArray("events")
            if (events != null) {
                for (i in 0 until events.length()) {
                    val ev = events.optJSONObject(i) ?: continue
                    val start = ev.optLong("tStartMs", -1L)
                    if (start < 0L) continue
                    val dur = ev.optLong("dDurationMs", 2500L).coerceAtLeast(400L)
                    val segs = ev.optJSONArray("segs") ?: continue
                    val sb = StringBuilder()
                    for (j in 0 until segs.length()) {
                        sb.append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
                    }
                    val txt = sb.toString().replace(MULTI_SPACE, " ").trim()
                    if (txt.isNotEmpty()) out.add(SubtitleCue(start, start + dur, txt))
                }
            }
        }
        if (out.isNotEmpty()) return out
        // Fallback handling quoted strings that may contain ']' like "[Music]"
        val evRegex = Regex("\"tStartMs\"\\s*:\\s*(\\d+)[\\s\\S]{0,200}?\"segs\"\\s*:\\s*\\[((?:[^\"\\]]|\"(?:\\\\.|[^\"])*\")*)]")
        val durRegex = Regex("\"dDurationMs\"\\s*:\\s*(\\d+)")
        val utf8Regex = Regex("\"utf8\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"")
        evRegex.findAll(raw).forEach { m ->
            val start = m.groupValues[1].toLongOrNull() ?: return@forEach
            val dur = (durRegex.find(m.value)?.groupValues?.get(1)?.toLongOrNull() ?: 2500L).coerceAtLeast(400L)
            val text = utf8Regex.findAll(m.groupValues[2])
                .joinToString("") { unescapeJson(it.groupValues[1]) }
                .replace(MULTI_SPACE, " ")
                .trim()
            if (text.isNotEmpty()) out.add(SubtitleCue(start, start + dur, text))
        }
        return out
    }

    private fun unescapeJson(s: String): String = s
        .replace("\\n", " ")
        .replace("\\r", " ")
        .replace("\\t", " ")
        .replace("\\\"", "\"")
        .replace("\\/", "/")
        .replace("\\\\", "\\")

    private fun decodeEntities(s: String): String {
        var out = s
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        out = NUMERIC_DEC_ENTITY.replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.toChar()?.toString() ?: m.value
        }
        out = NUMERIC_HEX_ENTITY.replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.toChar()?.toString() ?: m.value
        }
        // Replace &amp; LAST to avoid double-unescaping (&amp;lt; -> &lt;)
        return out.replace("&amp;", "&")
    }

    private fun parseSrtOrVtt(raw: String): List<SubtitleCue> {
        val timePattern = Regex("(\\d{1,2}:)?(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}:)?(\\d{2}):(\\d{2})[,.](\\d{1,3})")
        val cues = mutableListOf<SubtitleCue>()
        val blocks = raw.split(Regex("\n[ \\t]*\n+"))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val first = lines.first().uppercase(Locale.ROOT)
            if (first.startsWith("NOTE") || first.startsWith("STYLE") || first.startsWith("REGION")) continue
            val timeLineIdx = lines.indexOfFirst { timePattern.containsMatchIn(it) }
            if (timeLineIdx < 0) continue
            val m = timePattern.find(lines[timeLineIdx]) ?: continue
            val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            val text = decodeEntities(
                lines.drop(timeLineIdx + 1)
                    .joinToString("\n")
                    .replace(TAG_REGEX, "")
            ).trim()
            if (text.isNotEmpty() && end > start) {
                cues.add(SubtitleCue(start, end, text))
            }
        }
        return cues
    }

    private fun parseAss(raw: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val assTime = Regex("(\\d+):(\\d{2}):(\\d{2})[.:](\\d{2})")
        var startCol = 1
        var endCol = 2
        var textCol = 9
        var colCount = 10

        for (rawLine in raw.lines()) {
            val line = rawLine.trimStart()
            if (line.startsWith("Format:", ignoreCase = true)) {
                val cols = line.substringAfter(":").split(",").map { it.trim().lowercase(Locale.ROOT) }
                if (cols.contains("start") && cols.contains("end") && cols.contains("text")) {
                    startCol = cols.indexOf("start")
                    endCol = cols.indexOf("end")
                    textCol = cols.indexOf("text")
                    colCount = cols.size
                }
                continue
            }
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val parts = line.substringAfter(":").split(",", limit = colCount)
            if (parts.size <= maxOf(startCol, endCol, textCol)) continue
            val rawText = parts[textCol]
            if (ASS_DRAW_REGEX.containsMatchIn(rawText)) continue
            val sm = assTime.find(parts[startCol].trim()) ?: continue
            val em = assTime.find(parts[endCol].trim()) ?: continue
            val start = toMs(sm.groupValues[1] + ":", sm.groupValues[2], sm.groupValues[3], sm.groupValues[4] + "0")
            val end = toMs(em.groupValues[1] + ":", em.groupValues[2], em.groupValues[3], em.groupValues[4] + "0")
            val text = rawText
                .replace(BRACE_TAG_REGEX, "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
                .trim()
            if (text.isNotEmpty() && end > start) {
                cues.add(SubtitleCue(start, end, text))
            }
        }
        return cues
    }

    private fun shortHash(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return buildString(12) {
            for (i in 0 until 6) append("%02x".format(digest[i]))
        }
    }

    private fun toMs(hRaw: String, mRaw: String, sRaw: String, msRaw: String): Long {
        val h = hRaw.trimEnd(':').toLongOrNull() ?: 0L
        val m = mRaw.toLongOrNull() ?: 0L
        val s = sRaw.toLongOrNull() ?: 0L
        val ms = when (msRaw.length) {
            1 -> (msRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (msRaw.toLongOrNull() ?: 0L) * 10L
            else -> msRaw.take(3).toLongOrNull() ?: 0L
        }
        return ((h * 3600L + m * 60L + s) * 1000L) + ms
    }
}
