package com.auralis.player.data.online

import com.auralis.player.data.model.HomeShelf
import com.auralis.player.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Combined YouTube Music + Spotify-Style Smart Recommendation Engine.
 *
 * Understands what the user actually listens to from:
 *  - Local library play counts, favorites & recency
 *  - Connected YouTube Music Liked Songs & taste shelves
 *  - Seeded YouTube Music `RDAMVM<videoId>` Up-Next radio (works signed-in AND signed-out!)
 *  - Real `FEmusic_charts` & `FEmusic_explore` feeds
 *
 * Produces clean, diversified, duplicate-cover-free shelves:
 *  - "Because you listened to <Track>"
 *  - "Daily Mix 1 · <Top Artist>"
 *  - "Daily Mix 2 · <Second Artist>"
 *  - "Discover Weekly" (taste-adjacent artists you haven't overplayed)
 *  - "Trending Charts"
 */
object RecommendationEngine {

    private val GENERIC_ARTIST_NAMES = setOf(
        "unknown", "unknown artist", "music", "download", "youtube music", "various artists", "audio", "local file"
    )

    private fun isQualitySeed(t: TrackItem): Boolean {
        val artistLow = t.artist.trim().lowercase(Locale.ROOT)
        if (t.title.isBlank() || YtMusicAuthEngine.isLikelyNonMusic(t.title, t.artist)) return false
        if (artistLow.isBlank() || artistLow in GENERIC_ARTIST_NAMES) return false
        return true
    }

    /** Picks up to 3 distinct-artist seed tracks ranked by favorite + play count + recency. */
    private fun pickTasteSeeds(
        libraryTracks: List<TrackItem>,
        likedOnline: List<TrackItem>
    ): List<TrackItem> {
        val rankedLocal = libraryTracks
            .filter(::isQualitySeed)
            .sortedByDescending { tr ->
                val favBoost = if (tr.isFavorite) 12 else 0
                val playBoost = (tr.playCount * 4).coerceAtMost(24)
                val onlineBonus = if (!tr.onlineVideoId.isNullOrBlank()) 3 else 0
                favBoost + playBoost + onlineBonus
            }

        val combined = (rankedLocal.take(8) + likedOnline.filter(::isQualitySeed).take(8))
        val out = mutableListOf<TrackItem>()
        val seenArtists = HashSet<String>()
        for (t in combined) {
            val aKey = t.artist.lowercase(Locale.ROOT).substringBefore(",").substringBefore("&").trim()
            if (seenArtists.add(aKey)) {
                out.add(t)
                if (out.size >= 3) break
            }
        }
        return out
    }

    suspend fun buildSmartShelves(
        onlineRepo: OnlineMusicRepository,
        libraryTracks: List<TrackItem>,
        ytLikes: List<TrackItem>,
        ytCookie: String?,
        existingKeys: Set<String>
    ): List<HomeShelf> = withContext(Dispatchers.IO) {
        val seen = HashSet<String>(existingKeys)
        val shelves = mutableListOf<HomeShelf>()
        val cookieOrNull = ytCookie?.takeIf { it.isNotBlank() }

        val seeds = pickTasteSeeds(libraryTracks, ytLikes)
        // Resolve videoIds for top taste seeds in parallel (even local tracks!)
        val seedWithVideoId: List<Pair<TrackItem, String>> = coroutineScope {
            seeds.map { seed ->
                async {
                    val vid = seed.onlineVideoId?.takeIf { it.length == 11 }
                        ?: runCatching {
                            val cleanT = YtMusicAuthEngine.cleanDisplayTitle(seed.title, seed.artist)
                            onlineRepo.searchMusic("$cleanT ${seed.artist}")
                                .firstOrNull { !it.onlineVideoId.isNullOrBlank() && it.onlineVideoId!!.length == 11 }
                                ?.onlineVideoId
                        }.getOrNull()
                    if (vid != null) seed to vid else null
                }
            }.awaitAll().filterNotNull()
        }

        // 1. Fetch real YouTube Music RDAMVM radio for each seed + real Explore/Charts in parallel
        val radioResults = coroutineScope {
            val radioJobs = seedWithVideoId.map { (seed, vid) ->
                async {
                    seed to runCatching { YtMusicAuthEngine.fetchRadioNext(vid, cookieOrNull) }
                        .getOrDefault(emptyList())
                }
            }
            val chartsJob = async {
                runCatching { YtMusicAuthEngine.fetchChartsAndExplore(cookieOrNull) }
                    .getOrDefault(emptyList())
            }
            radioJobs.awaitAll() to chartsJob.await()
        }

        val (radios, chartShelves) = radioResults

        // 2. "Because you listened to <Track>" — pure RDAMVM taste match
        radios.firstOrNull { it.second.size >= 4 }?.let { (seed, tracks) ->
            val fresh = YtMusicAuthEngine.diversifyArtwork(
                YtMusicAuthEngine.diversify(
                    tracks.filter { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) !in seen },
                    maxPerArtist = 2
                )
            ).take(16)
            if (fresh.size >= 4) {
                fresh.forEach { seen.add(YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)) }
                val cleanTitle = YtMusicAuthEngine.cleanDisplayTitle(seed.title, seed.artist)
                shelves.add(
                    HomeShelf(
                        title = "Because you listened to $cleanTitle",
                        subtitle = "Radio inspired by ${seed.artist}",
                        tracks = fresh
                    )
                )
            }
        }

        // 3. Spotify-style Daily Mix 1 & Daily Mix 2 blending radio clusters with artist context
        radios.forEachIndexed { idx, (seed, tracks) ->
            if (idx >= 2 || tracks.size < 4) return@forEachIndexed
            val fresh = YtMusicAuthEngine.diversifyArtwork(
                YtMusicAuthEngine.diversify(
                    tracks.filter { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) !in seen },
                    maxPerArtist = 2
                )
            ).take(16)
            if (fresh.size >= 4) {
                fresh.forEach { seen.add(YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)) }
                val leadArtist = seed.artist.substringBefore(",").substringBefore("&").trim()
                val mixTitle = if (idx == 0) "Daily Mix 1 · $leadArtist" else "Daily Mix 2 · $leadArtist"
                val extraNames = fresh.map { it.artist.substringBefore(",").trim() }
                    .filter { it.isNotBlank() && !it.equals(leadArtist, true) }
                    .distinct()
                    .take(2)
                val sub = if (extraNames.isNotEmpty()) "$leadArtist, ${extraNames.joinToString(", ")} and more"
                else "Made for your listening taste"
                shelves.add(HomeShelf(title = mixTitle, subtitle = sub, tracks = fresh))
            }
        }

        // 4. "Discover Weekly" — blend tails of all radios (adjacent artists you haven't overplayed!)
        if (radios.isNotEmpty()) {
            val userKeys = libraryTracks.mapTo(HashSet()) { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) }
            val tailPool = radios.flatMap { it.second.drop(2) }
                .filter {
                    val k = YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)
                    k !in seen && k !in userKeys
                }
            val discover = YtMusicAuthEngine.diversifyArtwork(
                YtMusicAuthEngine.diversify(tailPool, maxPerArtist = 1)
            ).take(16)
            if (discover.size >= 5) {
                discover.forEach { seen.add(YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)) }
                shelves.add(
                    HomeShelf(
                        title = "Discover Weekly",
                        subtitle = "Fresh tracks matched to your taste",
                        tracks = discover
                    )
                )
            }
        }

        // 5. Real YouTube Music Charts & Explore shelves
        for (sh in chartShelves) {
            if (shelves.size >= 6) break
            val fresh = YtMusicAuthEngine.diversifyArtwork(
                sh.tracks.filter { YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id) !in seen }
            ).take(16)
            if (fresh.size >= 4) {
                fresh.forEach { seen.add(YtMusicAuthEngine.normalizeSongKey(it.title, it.artist, it.id)) }
                shelves.add(sh.copy(tracks = fresh))
            }
        }

        shelves
    }
}
