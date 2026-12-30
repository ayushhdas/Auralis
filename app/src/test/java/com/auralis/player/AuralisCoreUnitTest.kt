package com.auralis.player

import com.auralis.player.audio.AntiAliasedResampler
import com.auralis.player.audio.BuiltInAudioSource
import com.auralis.player.audio.DspEngine
import com.auralis.player.audio.DynamicDelayLine
import com.auralis.player.audio.EqPresets
import com.auralis.player.audio.RealFft512
import com.auralis.player.audio.SpscFloatRingBuffer
import com.auralis.player.data.library.LocalMediaRepository
import com.auralis.player.data.model.AmbientEffectMode
import com.auralis.player.data.model.AudioEngineConfig
import com.auralis.player.data.model.LyricLine
import com.auralis.player.data.model.LyricsData
import com.auralis.player.data.model.NowPlayingStyle
import com.auralis.player.data.model.PlayerBgStyle
import com.auralis.player.data.model.PlayerControlLayout
import com.auralis.player.data.model.RoomSurroundMode
import com.auralis.player.data.model.SeekbarStyle
import com.auralis.player.data.model.formatSampleRateKhz
import com.auralis.player.data.model.formatTimeMs
import com.auralis.player.data.online.LyricsEngine
import com.auralis.player.data.online.OnlineMusicRepository
import com.auralis.player.data.online.YtMusicAuthEngine
import com.auralis.player.video.AmbientMath
import com.auralis.player.video.SubtitleCue
import com.auralis.player.video.SubtitleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AuralisCoreUnitTest {

    @Test
    fun ringBufferReadWriteWrapAndFlush() {
        val rb = SpscFloatRingBuffer(1024)
        val src = FloatArray(100) { it.toFloat() }
        assertEquals(100, rb.write(src, 0, 100))
        assertEquals(100, rb.availableToRead())
        val dst = FloatArray(60)
        assertEquals(60, rb.read(dst, 0, 60))
        assertEquals(0f, dst[0], 0.001f)
        assertEquals(59f, dst[59], 0.001f)
        rb.requestFlush()
        assertEquals(0, rb.availableToRead())
        assertTrue(rb.applyFlushIfRequested())

        // Wrap-around check
        val big = FloatArray(900) { (it * 2).toFloat() }
        assertEquals(900, rb.write(big, 0, 900))
        val out = FloatArray(900)
        assertEquals(900, rb.read(out, 0, 900))
        assertEquals(big[0], out[0], 0.001f)
        assertEquals(big[899], out[899], 0.001f)
    }

    @Test
    fun resamplerDownsamplesAndUpmixesMonoCleanly() {
        val res = AntiAliasedResampler(48000)
        val mono96k = FloatArray(960) { 0.5f }
        val outStereo = FloatArray(2048)
        val outFrames = res.resample(mono96k, 960, 96000, 1, outStereo, 1.0f)
        assertTrue("Expected ~480 frames, got $outFrames", outFrames in 470..490)
        assertEquals(outStereo[100], outStereo[101], 0.01f)
    }

    @Test
    fun realFft512DetectsMidbandEnergy() {
        val fft = RealFft512()
        val sr = 48000
        val stereo = FloatArray(1024)
        for (i in 0 until 512) {
            val s = sin(2.0 * PI * 1000.0 * i / sr).toFloat() * 0.8f
            stereo[i * 2] = s
            stereo[i * 2 + 1] = s
        }
        val bars = FloatArray(32)
        fft.computeBars32(stereo, 512, bars)
        val peakIdx = bars.indices.maxByOrNull { bars[it] } ?: -1
        assertTrue("Expected strong peak energy, got ${bars.maxOrNull()}", (bars.maxOrNull() ?: 0f) > 0.25f)
        assertTrue("Expected 1 kHz peak in mid-band bars, got idx=$peakIdx", peakIdx in 6..22)
    }

    @Test
    fun dynamicDelayLineHandlesZeroToPositiveTransition() {
        val dl = DynamicDelayLine(48000, 550)
        dl.setDelayMs(10)
        val input = FloatArray(1024) { 1f }
        val out = FloatArray(1024)
        dl.process(input, out, 512)
        assertTrue(out[1020] > 0.5f)
    }

    @Test
    fun dspEngineProcessesAllModesWithoutNaNOrClipping() {
        val dsp = DspEngine(48000)
        val src = FloatArray(1024) { i -> sin(i * 0.05).toFloat() * 0.9f }
        val spk = FloatArray(1024)
        val ext = FloatArray(1024)
        RoomSurroundMode.entries.forEach { mode ->
            val cfg = AudioEngineConfig(
                eqEnabled = true,
                eqBandsDb = listOf(6f, 4f, 0f, -2f, 0f, 2f, 4f, 3f, 2f, 1f),
                bassBoost = 0.8f,
                headphoneCrossfeed = 0.5f,
                reverbAmount = 0.4f,
                roomSurroundMode = mode,
                dualOutputEnabled = true,
                softLimiterEnabled = true,
                replayGainEnabled = true
            )
            dsp.process(src, spk, ext, 512, cfg, 1.0f)
            for (i in spk.indices) {
                assertTrue("Speaker NaN/Inf in $mode", spk[i].isFinite())
                assertTrue("Speaker hard clip in $mode: ${spk[i]}", abs(spk[i]) <= 1.001f)
                assertTrue("External NaN/Inf in $mode", ext[i].isFinite())
                assertTrue("External hard clip in $mode: ${ext[i]}", abs(ext[i]) <= 1.001f)
            }
        }
    }

    @Test
    fun builtInChirpNccRejectsSilenceAndFindsKnownDelay() {
        val sr = 48000
        val chirp = BuiltInAudioSource.generateSyncChirp(sr)
        val silence = FloatArray(sr * 2)
        assertNull(BuiltInAudioSource.estimateDelayMsFromRecording(silence, chirp, sr, nominalGapMs = 600))

        // Stamp exact sync chirp at t1 and t1 + 600ms nominal + 180ms simulated BT latency
        val buf = FloatArray(sr * 2)
        val t1 = sr / 4
        val t2 = t1 + (sr * 0.78).toInt()
        for (i in chirp.indices) {
            if (t1 + i < buf.size) buf[t1 + i] += chirp[i] * 0.75f
            if (t2 + i < buf.size) buf[t2 + i] += chirp[i] * 0.65f
        }
        val est = BuiltInAudioSource.estimateDelayMsFromRecording(buf, chirp, sr, nominalGapMs = 600)
        assertNotNull("Expected NCC to lock onto clean double-chirp", est)
        val (delayMs, confidence) = est!!
        assertTrue("Expected delay ~180ms, got $delayMs", delayMs in 174..186)
        assertTrue("Expected strong confidence, got $confidence", confidence > 0.6f)
    }

    @Test
    fun enhancedLrcParsesWordTimestampsAndPrefixText() {
        val raw = "[00:10.00]<00:10.00>Hello <00:10.50>world <00:11.20>Auralis\n[00:13.00]Second line"
        val lines = LyricsEngine.parseLrc(raw)
        assertEquals(2, lines.size)
        assertTrue(lines[0].hasWordTiming)
        assertEquals(3, lines[0].words.size)
        assertEquals("Auralis", lines[0].words[2].text)
        assertEquals(13000L, lines[1].startMs)
    }

    @Test
    fun ttmlParsesMillisecondTimestamps() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1500ms" end="3200ms"><span>First</span> <span>beat</span></p>
                <p begin="00:04.500" end="00:07.000">Second line</p>
              </div></body>
            </tt>
        """.trimIndent()
        val lines = LyricsEngine.parseTtml(ttml)
        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].startMs)
        assertEquals(3200L, lines[0].endMs)
        assertEquals(4500L, lines[1].startMs)
    }

    @Test
    fun subtitleEngineParsesSrtAssOverlappingCuesAndEntityOrder() {
        val srt = "1\n00:00:01,000 --> 00:00:03,500\n<i>Welcome &lt;Ayush&gt; &amp; Co</i>\n\n2\n00:00:02,000 --> 00:00:04,000\nOverlap line"
        val cues = SubtitleEngine.parseText(srt)
        assertEquals(2, cues.size)
        assertEquals("Welcome <Ayush> & Co", cues[0].text)
        val activeAt2500 = SubtitleEngine.activeCueText(cues, 2500L, 0L)
        assertNotNull(activeAt2500)
        assertTrue(activeAt2500!!.contains("Welcome <Ayush> & Co"))
        assertTrue(activeAt2500.contains("Overlap line"))

        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:05.00,0:00:08.50,Default,,0,0,0,,{\\i1}Cinema\\NSubtitle"
        val assCues = SubtitleEngine.parseText(ass)
        assertEquals(1, assCues.size)
        assertEquals("Cinema\nSubtitle", assCues[0].text)
    }

    @Test
    fun ambientMathIgnoresBlackLetterboxBarsAndBoxBlurWorks() {
        val w = 36
        val h = 20
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        val vividRed = 0xFFFF2020.toInt()
        for (y in 5 until 15) {
            for (x in 0 until w) px[y * w + x] = vividRed
        }
        val frame = AmbientMath.extract(px, w, h)
        val topR = (frame.topZones[0] ushr 16) and 0xFF
        assertTrue("Expected bright red glow ignoring black bars, got R=$topR", topR > 200)

        val dst = IntArray(w * h)
        val tmp = IntArray(w * h)
        AmbientMath.fastBoxBlur(px, dst, tmp, w, h, radius = 3)
        // Blurred transition at bar edge should no longer be pure black
        val edgeR = (dst[4 * w + w / 2] ushr 16) and 0xFF
        assertTrue("Expected blurred edge bleed, got R=$edgeR", edgeR > 20)
    }

    @Test
    fun videoIdExtractionHandlesAllYoutubeUrls() {
        assertEquals("dQw4w9WgXcQ", OnlineMusicRepository.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", OnlineMusicRepository.extractVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", OnlineMusicRepository.extractVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM"))
        assertNotNull(OnlineMusicRepository.extractVideoId("dQw4w9WgXcQ"))
    }

    @Test
    fun smartJunkFilterCatchesVoiceNotesSfxAndRandomIds() {
        assertTrue(LocalMediaRepository.isLikelyJunk("WhatsApp Audio 2026-12-01", "WhatsApp Audio", "/sdcard/Android/media/com.whatsapp/WhatsApp Audio/a.opus", 120_000L))
        assertTrue(LocalMediaRepository.isLikelyJunk("fx", "SFX", "/sdcard/SFX/fx.mp3", 90_000L))
        assertTrue(LocalMediaRepository.isLikelyJunk("WVV4QTxAA1yTknk5abcd", "Download", "/sdcard/Download/WVV4QTxAA1yTknk5abcd.mp3", 180_000L))
        assertTrue(LocalMediaRepository.isLikelyJunk("Short alert", "Music", "/sdcard/Music/alert.mp3", 15_000L))
        assertFalse(LocalMediaRepository.isLikelyJunk("Blinding Lights", "Music", "/sdcard/Music/Blinding Lights.flac", 200_000L))
    }

    @Test
    fun unicodeSongKeysAndFormattingHelpersWorkCleanly() {
        val k1 = YtMusicAuthEngine.normalizeSongKey("केसरिया", "अरिजीत सिंह", "id1")
        val k2 = YtMusicAuthEngine.normalizeSongKey("तुम ही हो", "अरिजीत सिंह", "id2")
        assertNotEquals("Unicode songs must NOT collapse to same key", k1, k2)

        assertEquals("44.1 kHz", formatSampleRateKhz(44100))
        assertEquals("96 kHz", formatSampleRateKhz(96000))
        assertEquals("", formatSampleRateKhz(0))
        assertEquals("1:05:09", formatTimeMs(3_909_000L))
        assertEquals("3:05", formatTimeMs(185_000L))

        val plain = LyricsData("k", "Test", listOf(LyricLine(0L, 0L, "Plain line")), false, "Plain line")
        val synced = LyricsData("k", "Test", listOf(LyricLine(1200L, 3000L, "Synced line")), false, "[00:01.20]Synced line")
        assertFalse(plain.isSynced)
        assertTrue(synced.isSynced)
    }

    @Test
    fun titleCleanerAndSearchNormalizerHandleRealWorldInputs() {
        assertEquals("Bollywood Groove", LocalMediaRepository.cleanTitle("Bollywood_Groove [320kbps] (1).mp3"))
        assertEquals("that's it \"live\"", OnlineMusicRepository.normalizeSearchQuery("  that\u2019s it \u201Clive\u201D  "))
    }

    @Test
    fun smartLyricsCleanerSplitsArtistAndStripsRecordLabels() {
        val (title, artist) = LyricsEngine.normalizeTitleAndArtist(
            "Fuerza Regida - Suzuki (From Grand Theft Auto VI: The Album)",
            "Atlantic Records"
        )
        assertEquals("Suzuki", title)
        assertEquals("Fuerza Regida", artist)

        val (t2, a2) = LyricsEngine.normalizeTitleAndArtist("Theeraa Theeraa (From \"Think Originals\")", "Think Originals")
        assertEquals("Theeraa Theeraa", t2)
        assertEquals("", a2)
    }

    @Test
    fun subtitleEngineParsesYouTubeXmlSrv3AndJson3() {
        val xml = "<transcript><text start=\"1.5\" dur=\"2.0\">Hello &amp; welcome</text></transcript>"
        val xmlCues = SubtitleEngine.parseText(xml)
        assertEquals(1, xmlCues.size)
        assertEquals("Hello & welcome", xmlCues[0].text)
        assertEquals(1500L, xmlCues[0].startMs)

        val srv3 = "<timedtext><body><p t=\"3000\" d=\"1800\">Line &quot;one&quot;</p></body></timedtext>"
        val srv3Cues = SubtitleEngine.parseText(srv3)
        assertEquals(1, srv3Cues.size)
        assertEquals("Line \"one\"", srv3Cues[0].text)

        val json3 = "{\"events\":[{\"tStartMs\":5000,\"dDurationMs\":2200,\"segs\":[{\"utf8\":\"Goal \"},{\"utf8\":\"Messi!\"}]}]}"
        val jCues = SubtitleEngine.parseText(json3)
        assertEquals(1, jCues.size)
        assertEquals("Goal Messi!", jCues[0].text)
    }

    @Test
    fun ytMusicSapisidAuthHeaderGeneratesValidHash() {
        val hdr = YtMusicAuthEngine.buildSapisidAuthHeader("SAPISID=abc123; OTHER=xyz", nowSec = 1700000000L)
        assertNotNull(hdr)
        assertTrue(hdr!!.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals(40, hdr.substringAfter("_").length)
    }

    @Test
    fun autoEqCatalogHasValid10BandPresets() {
        assertTrue(EqPresets.ALL.size >= 20)
        assertTrue(EqPresets.ALL.all { it.bandsDb.size == 10 })
    }

    @Test
    fun v7EnumsMigrateLegacyIdsAndFilterNonMusicJunk() {
        assertEquals(AmbientEffectMode.YOUTUBE_SOFT, AmbientEffectMode.fromId("aurora"))
        assertEquals(AmbientEffectMode.YOUTUBE_SOFT, AmbientEffectMode.fromId("bokeh"))
        assertEquals(AmbientEffectMode.YOUTUBE_SOFT, AmbientEffectMode.fromId("halo"))
        assertEquals(AmbientEffectMode.MIRROR_GLASS, AmbientEffectMode.fromId("spectrum"))
        assertEquals(AmbientEffectMode.AFTERGLOW_BEAMS, AmbientEffectMode.fromId("beam"))
        assertEquals(AmbientEffectMode.PHILIPS_360, AmbientEffectMode.fromId("ambilight"))
        assertEquals(AmbientEffectMode.NEON_RIM, AmbientEffectMode.fromId("neon_rim"))
        assertEquals(AmbientEffectMode.MIRROR_GLASS, AmbientEffectMode.fromId("bias"))
        assertEquals(PlayerControlLayout.FOCUS, PlayerControlLayout.fromId("apple"))
        assertEquals(PlayerControlLayout.ORBIT, PlayerControlLayout.fromId("spotify"))
        assertEquals(PlayerControlLayout.CLASSIC, PlayerControlLayout.fromId("lastwave"))
        assertEquals(SeekbarStyle.WAVY, SeekbarStyle.fromId("unknown"))
        assertEquals(PlayerBgStyle.FLUID_ARTWORK, PlayerBgStyle.fromId("mesh"))
        assertEquals(NowPlayingStyle.CANVAS, NowPlayingStyle.fromId("classic"))
        assertTrue(YtMusicAuthEngine.isLikelyNonMusic("Todd's Ringtone - Breaking Bad", "Todd"))
        assertTrue(YtMusicAuthEngine.isLikelyNonMusic("FC Mobile Soundtrack", "EA"))
        assertTrue(YtMusicAuthEngine.isLikelyNonMusic("Put On Headphones and Test", "Osiris"))
        assertFalse(YtMusicAuthEngine.isLikelyNonMusic("Tumi Jake Bhalobaso", "Iman Chakrabarti"))
    }

    @Test
    fun cleanDisplayTitleAndArtworkDiversifierWorkCleanly() {
        assertEquals("Often", YtMusicAuthEngine.cleanDisplayTitle("The Weeknd - Often (NSFW)", "The Weeknd"))
        assertEquals("Suzuki", YtMusicAuthEngine.cleanDisplayTitle("Fuerza Regida - Suzuki (From Grand Theft Auto VI: The Album)", "Fuerza Regida"))
        assertEquals("Christmas Came Early", YtMusicAuthEngine.cleanDisplayTitle("Christmas Came Early [Official Audio]", "LISA"))

        val t1 = com.auralis.player.data.model.TrackItem("1", "A", "Art1", artworkUri = "https://img/same.jpg")
        val t2 = com.auralis.player.data.model.TrackItem("2", "B", "Art2", artworkUri = "https://img/same.jpg")
        val t3 = com.auralis.player.data.model.TrackItem("3", "C", "Art3", artworkUri = "https://img/other.jpg")
        val div = YtMusicAuthEngine.diversifyArtwork(listOf(t1, t2, t3), maxPerCover = 1)
        assertEquals("1", div[0].id)
        assertEquals("3", div[1].id)
        assertEquals("2", div[2].id)
    }

    @Test
    fun ambient32ZoneExtractorFindsDualHotspots() {
        val w = 96
        val h = 54
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        for (y in 0 until h) {
            for (x in 0 until 20) px[y * w + x] = 0xFFFF1040.toInt() // crimson left
            for (x in (w - 20) until w) px[y * w + x] = 0xFF00C8FF.toInt() // cyan right
        }
        val f = AmbientMath.extract(px, w, h)
        assertEquals(8, f.topZones.size)
        assertEquals(8, f.leftZones.size)
        val leftR = (f.leftZones[4] ushr 16) and 0xFF
        val rightB = f.rightZones[4] and 0xFF
        assertTrue("Expected crimson left zone, got R=$leftR", leftR > 200)
        assertTrue("Expected cyan right zone, got B=$rightB", rightB > 200)
    }

    @Test
    fun renderGlowPixelsCoversAllModesCleanly() {
        val w = AmbientMath.SAMPLE_W
        val h = AmbientMath.SAMPLE_H
        val src = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFFF1844.toInt() else 0xFF00D4FF.toInt()
        }
        val frame = AmbientMath.extract(src, w, h)
        val dst = IntArray(w * h)
        val tmp = IntArray(w * h)

        for (mode in AmbientEffectMode.entries) {
            AmbientMath.renderGlowPixels(mode, frame, src, dst, tmp, w, h, spread = 0.85f)
            if (mode == AmbientEffectMode.OFF) {
                assertEquals(0xFF000000.toInt(), dst[0])
            } else {
                val hasColor = dst.any { (it and 0x00FFFFFF) != 0 }
                assertTrue("Expected non-black glow pixels for $mode", hasColor)
                val allOpaque = dst.all { ((it ushr 24) and 0xFF) == 0xFF }
                assertTrue("Expected opaque ARGB output for $mode", allOpaque)
            }
        }
    }

    @Test
    fun fullSapisidAuthHeaderHashesEachCookieIndependently() {
        val hdr = YtMusicAuthEngine.buildFullAuthHeader(
            "SAPISID=token_a; __Secure-1PAPISID=token_b; __Secure-3PAPISID=token_c",
            nowSec = 1700000000L
        )
        assertNotNull(hdr)
        val parts = hdr!!.split(" ")
        assertEquals(6, parts.size)
        assertEquals("SAPISIDHASH", parts[0])
        assertEquals("SAPISID1PHASH", parts[2])
        assertEquals("SAPISID3PHASH", parts[4])
        assertNotEquals(parts[1], parts[3])
        assertNotEquals(parts[1], parts[5])
        assertNotEquals(parts[3], parts[5])
    }

    @Test
    fun fullSapisidAuthHeaderHandlesPartialAndFallbackCookies() {
        val only1p = YtMusicAuthEngine.buildFullAuthHeader("__Secure-1PAPISID=tok1p", nowSec = 1700000000L)
        assertNotNull(only1p)
        assertTrue(only1p!!.startsWith("SAPISID1PHASH 1700000000_"))
        assertFalse(only1p.contains("SAPISID3PHASH"))

        val only3p = YtMusicAuthEngine.buildFullAuthHeader("__Secure-3PAPISID=tok3p", nowSec = 1700000000L)
        assertNotNull(only3p)
        assertTrue(only3p!!.startsWith("SAPISID3PHASH 1700000000_"))

        val empty = YtMusicAuthEngine.buildFullAuthHeader("OTHER=foo", nowSec = 1700000000L)
        assertNull(empty)

        val prefs1p = com.auralis.player.data.prefs.UserPreferences(ytCookie = "__Secure-1PAPISID=tok1p")
        assertTrue(prefs1p.isYtSignedIn)
        assertEquals("", YtMusicAuthEngine.extractJsonText(null))
    }
}
