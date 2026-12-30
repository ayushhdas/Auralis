package com.auralis.player.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.auralis.player.data.db.AuralisDatabase
import com.auralis.player.data.db.PlaylistEntity
import com.auralis.player.data.db.PlaylistTrackCrossRef
import com.auralis.player.data.model.AmbientEffectMode
import com.auralis.player.data.model.AmbientPerfProfile
import com.auralis.player.data.model.ArtworkCornerStyle
import com.auralis.player.data.model.NowPlayingStyle
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.PlayerControlLayout
import com.auralis.player.data.model.RoomSurroundMode
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.data.model.VideoColorPreset
import com.auralis.player.data.prefs.PreferencesRepository
import com.auralis.player.ui.theme.AccentPreset
import com.auralis.player.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * Exports and restores playlists, favorites, metadata overrides, EQ/AutoEQ profiles,
 * Ambilight settings, video/subtitle prefs, and playback preferences.
 * Intentionally omits login cookies and API keys for safety.
 */
object BackupManager {

    private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MB safety cap
    private val overrideLock = Any()

    private fun overridesFile(context: Context): File = File(context.filesDir, "metadata_overrides.json")

    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun saveMetadataOverride(context: Context, trackId: String, title: String, artist: String, album: String) {
        if (trackId.isBlank() || title.isBlank()) return
        synchronized(overrideLock) {
            val f = overridesFile(context)
            val root = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject()) else JSONObject()
            root.put(trackId, JSONObject().put("title", title.trim()).put("artist", artist.trim()).put("album", album.trim()))
            runCatching { writeAtomically(f, root.toString()) }
        }
    }

    fun loadMetadataOverrides(context: Context): Map<String, Triple<String, String, String>> {
        synchronized(overrideLock) {
            val f = overridesFile(context)
            if (!f.exists()) return emptyMap()
            val out = mutableMapOf<String, Triple<String, String, String>>()
            runCatching {
                val root = JSONObject(f.readText())
                val keys = root.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val o = root.optJSONObject(id) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isBlank()) continue
                    out[id] = Triple(title, o.optString("artist").trim(), o.optString("album").trim())
                }
            }
            return out
        }
    }

    private fun readBoundedUtf8(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: error("Could not read backup file")
        input.use { stream ->
            val buf = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BACKUP_BYTES) error("Backup file exceeds 10 MB limit")
                out.write(buf, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        db: AuralisDatabase,
        prefsRepo: PreferencesRepository
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = prefsRepo.prefs.first()
            val tracks = db.trackDao().getAllOnce()
            val playlists = db.playlistDao().observePlaylists().first()
            val refs = db.playlistDao().observeAllCrossRefs().first()

            val root = JSONObject().apply {
                put("app", "Auralis")
                put("version", 6)
                put("exportedAtMs", System.currentTimeMillis())
                put("prefs", JSONObject().apply {
                    put("theme", prefs.themeMode.id)
                    put("accent", prefs.accentPreset.id)
                    put("npStyle", prefs.nowPlayingStyle.id)
                    put("controlLayout", prefs.controlLayout.id)
                    put("seekbarStyle", prefs.seekbarStyle.id)
                    put("playerBg", prefs.playerBgStyle.id)
                    put("artCorner", prefs.artCornerStyle.id)
                    put("haptics", prefs.hapticsEnabled)
                    put("lyricsFontSp", prefs.lyricsFontSizeSp.toDouble())
                    put("lyricsBlur", prefs.lyricsBlurInactive)
                    put("tabletPanel", prefs.tabletFloatingPanel)
                    put("ambientMode", prefs.ambientEffectMode.id)
                    put("ambientIntensity", prefs.ambientIntensity.toDouble())
                    put("ambientSpread", prefs.ambientSpread.toDouble())
                    put("ambientSmoothing", prefs.ambientSmoothing.toDouble())
                    put("ambientFloatingFrame", prefs.ambientFloatingFrame)
                    put("ambientPerf", prefs.ambientPerfProfile.id)
                    put("ambientAutoDim", prefs.ambientAutoDimBattery)
                    put("videoColor", prefs.videoColorPreset.id)
                    put("subtitleSizeSp", prefs.subtitleSizeSp.toDouble())
                    put("subtitleBoxed", prefs.subtitleBoxed)
                    put("gapless", prefs.gaplessEnabled)
                    put("crossfadeSec", prefs.crossfadeSeconds)
                    put("replayGain", prefs.replayGainEnabled)
                    put("btDelayMs", prefs.btDelayMs)
                    put("eqEnabled", prefs.eqEnabled)
                    put("eqPreset", prefs.eqPresetName)
                    put("eqBandsCsv", prefs.eqBandsCsv)
                    put("surround", prefs.roomSurroundMode.id)
                    put("bass", prefs.bassBoost.toDouble())
                    put("width", prefs.stereoWidth.toDouble())
                    put("crossfeed", prefs.crossfeed.toDouble())
                    put("reverb", prefs.reverbAmount.toDouble())
                    put("orbit8d", prefs.orbit8dEnabled)
                    put("dualOutput", prefs.dualOutputEnabled)
                    put("speakerVolume", prefs.speakerVolume.toDouble())
                    put("externalVolume", prefs.externalVolume.toDouble())
                    put("volumesLinked", prefs.volumesLinked)
                })
                put("favorites", JSONArray(tracks.filter { it.isFavorite }.map { it.id }))
                put("playlists", JSONArray().apply {
                    for (pl in playlists) {
                        val ids = refs.filter { it.playlistId == pl.id }.sortedBy { it.position }.map { it.trackId }
                        put(JSONObject().apply {
                            put("name", pl.name)
                            put("createdAtMs", pl.createdAtMs)
                            put("trackIds", JSONArray(ids))
                        })
                    }
                })
                synchronized(overrideLock) {
                    val ov = overridesFile(context)
                    if (ov.exists()) {
                        put("metadataOverrides", runCatching { JSONObject(ov.readText()) }.getOrDefault(JSONObject()))
                    }
                }
            }

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("Could not open backup destination")
            "Exported ${playlists.size} playlists & settings"
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        db: AuralisDatabase,
        prefsRepo: PreferencesRepository
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = readBoundedUtf8(context, uri)
            val root = JSONObject(raw)
            if (root.optString("app") != "Auralis") error("Not a valid Auralis backup file")
            val version = root.optInt("version", 1)
            if (version < 1 || version > 10) error("Unsupported backup version: $version")

            fun finiteOr(o: JSONObject, key: String, default: Float, min: Float, max: Float): Float {
                val d = o.optDouble(key, default.toDouble())
                return if (d.isFinite()) d.toFloat().coerceIn(min, max) else default
            }

            root.optJSONObject("prefs")?.let { p ->
                prefsRepo.restoreFromBackup(
                    theme = ThemeMode.fromId(p.optString("theme", "obsidian")),
                    accent = AccentPreset.fromId(p.optString("accent", "aurora")),
                    npStyle = NowPlayingStyle.fromId(p.optString("npStyle", "canvas")),
                    ambient = AmbientEffectMode.fromId(p.optString("ambientMode", "mirror")),
                    intensity = finiteOr(p, "ambientIntensity", 0.85f, 0f, 1f),
                    spread = finiteOr(p, "ambientSpread", 0.82f, 0.2f, 1f),
                    smoothing = finiteOr(p, "ambientSmoothing", 0.20f, 0.05f, 0.6f),
                    floatingFrame = p.optBoolean("ambientFloatingFrame", false),
                    perf = AmbientPerfProfile.fromId(p.optString("ambientPerf", "balanced")),
                    autoDim = p.optBoolean("ambientAutoDim", true),
                    videoColorPreset = VideoColorPreset.fromId(p.optString("videoColor", "std")),
                    subtitleSizeSp = finiteOr(p, "subtitleSizeSp", 19f, 13f, 34f),
                    subtitleBoxed = p.optBoolean("subtitleBoxed", false),
                    gapless = p.optBoolean("gapless", true),
                    crossfadeSec = p.optInt("crossfadeSec", 0).coerceIn(0, 12),
                    replayGain = p.optBoolean("replayGain", false),
                    btDelayMs = p.optInt("btDelayMs", 220).coerceIn(0, 500),
                    eqEnabled = p.optBoolean("eqEnabled", false),
                    eqPreset = p.optString("eqPreset", "Flat"),
                    eqBandsCsv = p.optString("eqBandsCsv", "0,0,0,0,0,0,0,0,0,0"),
                    surround = RoomSurroundMode.fromId(p.optString("surround", "stereo")),
                    bass = finiteOr(p, "bass", 0f, 0f, 1f),
                    width = finiteOr(p, "width", 1.0f, 0.5f, 1.8f),
                    crossfeed = finiteOr(p, "crossfeed", 0f, 0f, 1f),
                    reverbAmount = finiteOr(p, "reverb", 0f, 0f, 1f),
                    orbit8dEnabled = p.optBoolean("orbit8d", false),
                    dualOutputEnabled = p.optBoolean("dualOutput", false),
                    speakerVolume = finiteOr(p, "speakerVolume", 1.0f, 0f, 1.5f),
                    externalVolume = finiteOr(p, "externalVolume", 1.0f, 0f, 1.5f),
                    volumesLinked = p.optBoolean("volumesLinked", true),
                    controlLayout = PlayerControlLayout.fromId(p.optString("controlLayout", p.optString("playerSkin", "classic"))),
                    seekbarStyle = SeekbarStyle.fromId(p.optString("seekbarStyle", "wavy")),
                    playerBgStyle = PlayerBgStyle.fromId(p.optString("playerBg", "fluid")),
                    artCornerStyle = ArtworkCornerStyle.fromId(p.optString("artCorner", "rounded")),
                    hapticsEnabled = p.optBoolean("haptics", true),
                    lyricsFontSizeSp = finiteOr(p, "lyricsFontSp", 26f, 18f, 34f),
                    lyricsBlurInactive = p.optBoolean("lyricsBlur", true),
                    tabletFloatingPanel = p.optBoolean("tabletPanel", true)
                )
            }

            var restoredPlaylists = 0
            var skippedPlaylists = 0

            db.withTransaction {
                root.optJSONArray("favorites")?.let { favs ->
                    for (i in 0 until favs.length()) {
                        val id = favs.optString(i).trim()
                        if (id.isNotBlank()) db.trackDao().setFavorite(id, true)
                    }
                }

                root.optJSONArray("playlists")?.let { pls ->
                    val existingNames = db.playlistDao().observePlaylists().first()
                        .mapTo(HashSet()) { it.name.trim().lowercase(Locale.ROOT) }
                    for (i in 0 until pls.length()) {
                        val o = pls.optJSONObject(i) ?: continue
                        val name = o.optString("name").trim()
                        val key = name.lowercase(Locale.ROOT)
                        if (name.isBlank() || key in existingNames) {
                            skippedPlaylists++
                            continue
                        }
                        val newId = db.playlistDao().insertPlaylist(
                            PlaylistEntity(name = name, createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()))
                        )
                        existingNames.add(key)
                        val trackIds = o.optJSONArray("trackIds") ?: JSONArray()
                        var pos = 0
                        for (j in 0 until trackIds.length()) {
                            val tid = trackIds.optString(j).trim()
                            if (tid.isNotBlank()) {
                                db.playlistDao().addTrack(PlaylistTrackCrossRef(newId, tid, pos++))
                            }
                        }
                        restoredPlaylists++
                    }
                }

                val pendingUpdates = mutableListOf<List<String>>()
                root.optJSONObject("metadataOverrides")?.let { ov ->
                    synchronized(overrideLock) {
                        val f = overridesFile(context)
                        val merged = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject()) else JSONObject()
                        val keys = ov.keys()
                        while (keys.hasNext()) {
                            val id = keys.next().trim()
                            if (id.isBlank()) continue
                            val m = ov.optJSONObject(id) ?: continue
                            val title = m.optString("title").trim()
                            if (title.isBlank()) continue
                            val artist = m.optString("artist").trim()
                            val album = m.optString("album").trim()
                            merged.put(id, JSONObject().put("title", title).put("artist", artist).put("album", album))
                            pendingUpdates.add(listOf(id, title, artist, album))
                        }
                        writeAtomically(f, merged.toString())
                    }
                }
                for (u in pendingUpdates) {
                    db.trackDao().updateMetadata(u[0], u[1], u[2], u[3])
                }
            }

            if (skippedPlaylists > 0) {
                "Restored settings & $restoredPlaylists playlists ($skippedPlaylists skipped)"
            } else {
                "Restored settings & $restoredPlaylists playlists"
            }
        }
    }
}
