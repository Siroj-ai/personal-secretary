package com.personalsecretary.app.music

import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.MusicRankItem
import com.personalsecretary.app.data.MusicSyncMeta
import com.personalsecretary.app.data.MusicTasteProfile
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Music Preference & Listening Pattern Analyzer for OnePlus Music beta.
 *
 * Combines real-time playback events (completed listens vs quick skips, time-of-day patterns)
 * with synced OnePlus Music /favorites, /recent, and /songs metadata to build a genuine
 * understanding of the user's artists, genres, eras, and listening moods.
 */
object MusicTasteAnalyzer {

    val ONEPLUS_MUSIC_PACKAGES = listOf(
        "com.oneplusmusic.app.v2.beta",
        "com.oneplusmusic.app.v2",
        "com.oneplusmusic.app.v2.debug"
    )

    const val ONEPLUS_PLAYBACK_SERVICE_CLASS = "com.oneplusmusic.app.v2.service.PlaybackService"

    fun isOnePlusMusicPackage(pkg: String?): Boolean =
        !pkg.isNullOrBlank() && ONEPLUS_MUSIC_PACKAGES.any { it.equals(pkg, ignoreCase = true) }

    fun classifyTimeBucket(hourOfDay: Int): String = when (hourOfDay) {
        in 5..11 -> "Morning"
        in 12..16 -> "Afternoon"
        in 17..21 -> "Evening"
        else -> "Late Night"
    }

    fun timeBucketForMillis(millis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val hour = Instant.ofEpochMilli(millis).atZone(zoneId).hour
        return classifyTimeBucket(hour)
    }

    fun classifyPlaybackOutcome(listenedMs: Long, durationMs: Long): String {
        if (listenedMs < 25_000L && (durationMs <= 0L || listenedMs < (durationMs * 0.40).toLong())) {
            return "SKIPPED"
        }
        if (durationMs > 0L && listenedMs >= (durationMs * 0.60).toLong()) {
            return "COMPLETED"
        }
        if (listenedMs >= 90_000L) {
            return "COMPLETED"
        }
        return "PLAYED"
    }

    fun normalizeGenre(rawGenre: String, title: String = "", artist: String = "", album: String = ""): String {
        val clean = rawGenre
            .trim()
            .replace(Regex("""^\(\d+\)\s*"""), "")
            .trim()
        val ignored = setOf("", "unknown", "unknown genre", "other", "music", "none", "n/a", "<unknown>")
        if (clean.lowercase(Locale.US) !in ignored) {
            return clean.split(" ").joinToString(" ") { w ->
                if (w.length <= 3 && w.equals(w.uppercase(Locale.US), ignoreCase = false) && w.any { it.isLetter() }) {
                    w
                } else {
                    w.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
                }
            }.take(36)
        }

        // Lightweight fallback vibe/genre inference from title/artist/album cues when ID3 tag is empty
        val corpus = "$title $artist $album".lowercase(Locale.US)
        return when {
            listOf("lofi", "lo-fi", "chillhop", "study beats", "ambient", "sleep", "rain").any { corpus.contains(it) } -> "Lo-Fi & Chill"
            listOf("acoustic", "unplugged", "guitar", "piano cover").any { corpus.contains(it) } -> "Acoustic / Unplugged"
            listOf("nepali", "sajjan raj", "swoopna", "bartika", "bipul", "nepathya", "1974 ad", "albatross", "tribal rain", "kuma sagar", "yabesh", "sushant kc", "sabindra").any { corpus.contains(it) } -> "Nepali Indie & Pop"
            listOf("arijit", "pritam", "rahman", "shreya", "atif", "bollywood", "kk ", "sonu nigam", "vishal-shekhar", "anuv jain", "prateek kuhad", "jubin").any { corpus.contains(it) } -> "Bollywood & Hindi Indie"
            listOf("remix", "edm", "house", "techno", "trance", "synthwave", "club mix").any { corpus.contains(it) } -> "Electronic / EDM"
            listOf("rap", "hip hop", "hip-hop", "trap", "freestyle", "eminem", "kendrick", "drake", "divine").any { corpus.contains(it) } -> "Hip-Hop & Rap"
            listOf("rock", "metal", "punk", "nirvana", "linkin park", "coldplay", "pink floyd", "queen").any { corpus.contains(it) } -> "Rock & Alternative"
            listOf("jazz", "blues", "classical", "orchestra", "symphony", "instrumental").any { corpus.contains(it) } -> "Instrumental & Jazz"
            else -> "General / Untagged"
        }
    }

    fun normalizeArtist(rawArtist: String): String {
        val trimmed = rawArtist.trim()
        if (trimmed.isEmpty() || trimmed.equals("<unknown>", ignoreCase = true) || trimmed.equals("unknown", ignoreCase = true)) {
            return "Unknown Artist"
        }
        return trimmed.take(80)
    }

    fun buildTasteProfile(
        events: List<MusicPlayEvent>,
        syncMeta: MusicSyncMeta = MusicSyncMeta(),
        isInstalled: Boolean = syncMeta.connectedPackage.isNotBlank(),
        nowPlayingTitle: String = "",
        nowPlayingArtist: String = "",
        nowPlayingAlbum: String = "",
        isNowPlaying: Boolean = false
    ): MusicTasteProfile {
        val activeListenOutcomes = setOf("COMPLETED", "PLAYED", "SKIPPED", "RECENT_SYNC")
        val playEvents = events.filter { it.outcome in activeListenOutcomes }
        val liveSessionEvents = events.filter { it.outcome in setOf("COMPLETED", "PLAYED", "SKIPPED") }
        val favoriteEvents = events
            .filter { it.isFavorite || it.outcome == "FAVORITE_SYNC" }
            .distinctBy { "${it.title.lowercase(Locale.US)}|${normalizeArtist(it.artist).lowercase(Locale.US)}" }

        val totalListenMinutes = (events.sumOf { ev ->
            when {
                ev.listenedMs > 0L -> ev.listenedMs
                ev.outcome == "COMPLETED" || ev.outcome == "RECENT_SYNC" -> ev.durationMs.coerceAtLeast(180_000L)
                ev.outcome == "PLAYED" -> (ev.durationMs / 2L).coerceAtLeast(90_000L)
                else -> 0L
            }
        } / 60_000L).toInt()

        // Weighted taste scoring per artist, genre, and song
        val artistScores = LinkedHashMap<String, Double>()
        val artistCounts = LinkedHashMap<String, Int>()
        val artistMinutes = LinkedHashMap<String, Long>()

        val genreScores = LinkedHashMap<String, Double>()
        val genreCounts = LinkedHashMap<String, Int>()

        val songScores = LinkedHashMap<String, Double>()
        val songCounts = LinkedHashMap<String, Int>()
        val songLabels = LinkedHashMap<String, Pair<String, String>>() // key -> (title, artist)

        val timeBucketCounts = LinkedHashMap<String, Int>()
        val decadeCounts = LinkedHashMap<String, Int>()

        for (ev in events) {
            val weight = when {
                ev.outcome == "SKIPPED" -> -0.5
                ev.isFavorite && ev.outcome == "COMPLETED" -> 3.5
                ev.outcome == "FAVORITE_SYNC" || ev.isFavorite -> 3.0
                ev.outcome == "COMPLETED" -> 2.2
                ev.outcome == "RECENT_SYNC" -> 1.6
                ev.outcome == "PLAYED" -> 1.2
                ev.outcome == "LIBRARY_SYNC" -> 0.35
                else -> 0.5
            }

            val artist = normalizeArtist(ev.artist)
            if (artist != "Unknown Artist") {
                artistScores[artist] = (artistScores[artist] ?: 0.0) + weight
                if (ev.outcome != "SKIPPED") {
                    artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
                    val ms = if (ev.listenedMs > 0L) ev.listenedMs else if (ev.outcome == "RECENT_SYNC") ev.durationMs else 0L
                    artistMinutes[artist] = (artistMinutes[artist] ?: 0L) + ms
                }
            }

            val genre = normalizeGenre(ev.genre, ev.title, artist, ev.album)
            if (genre != "General / Untagged") {
                genreScores[genre] = (genreScores[genre] ?: 0.0) + weight
                if (ev.outcome != "SKIPPED") {
                    genreCounts[genre] = (genreCounts[genre] ?: 0) + 1
                }
            }

            if (ev.title.isNotBlank() && ev.outcome != "LIBRARY_SYNC") {
                val key = "${ev.title.trim().lowercase(Locale.US)}|${artist.lowercase(Locale.US)}"
                songScores[key] = (songScores[key] ?: 0.0) + weight
                if (ev.outcome != "SKIPPED") {
                    songCounts[key] = (songCounts[key] ?: 0) + 1
                }
                songLabels.putIfAbsent(key, ev.title.trim() to artist)
            }

            if (ev.outcome in setOf("COMPLETED", "PLAYED", "SKIPPED") && ev.timeBucket.isNotBlank()) {
                timeBucketCounts[ev.timeBucket] = (timeBucketCounts[ev.timeBucket] ?: 0) + 1
            }

            if (ev.releaseYear in 1950..2035 && ev.outcome != "SKIPPED") {
                val decade = "${(ev.releaseYear / 10) * 10}s"
                decadeCounts[decade] = (decadeCounts[decade] ?: 0) + 1
            }
        }

        val topArtists = artistScores.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(8)
            .map { (artist, _) ->
                MusicRankItem(
                    label = artist,
                    count = artistCounts[artist] ?: 1,
                    minutes = ((artistMinutes[artist] ?: 0L) / 60_000L).toInt()
                )
            }

        val topGenres = genreScores.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(6)
            .map { (genre, _) ->
                MusicRankItem(
                    label = genre,
                    count = genreCounts[genre] ?: 1
                )
            }

        val topSongs = songScores.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(8)
            .mapNotNull { (key, _) ->
                val (title, artist) = songLabels[key] ?: return@mapNotNull null
                MusicRankItem(
                    label = title,
                    count = songCounts[key] ?: 1,
                    detail = artist
                )
            }

        val skippedCount = liveSessionEvents.count { it.outcome == "SKIPPED" }
        val skipRatePct = if (liveSessionEvents.isNotEmpty()) {
            ((skippedCount.toDouble() / liveSessionEvents.size.toDouble()) * 100.0).roundToInt()
        } else 0

        val peakWindow = timeBucketCounts.maxByOrNull { it.value }?.key.orEmpty()
        val preferredEra = decadeCounts.maxByOrNull { it.value }?.key.orEmpty()

        val moodTraits = buildList {
            if (peakWindow.isNotBlank()) {
                val mood = when (peakWindow) {
                    "Late Night" -> "Late-night listener (unwinds with music after 10 PM)"
                    "Morning" -> "Morning music starter (uses music to energize mornings)"
                    "Afternoon" -> "Workday soundtrack listener (afternoon focus)"
                    else -> "Evening listener (commute & post-work wind-down)"
                }
                add(mood)
            }
            if (topGenres.isNotEmpty()) {
                add("Core vibes: ${topGenres.take(3).joinToString(", ") { it.label }}")
            }
            if (liveSessionEvents.size >= 4) {
                when {
                    skipRatePct <= 15 -> add("Deep album/track listener (${skipRatePct}% skip rate)")
                    skipRatePct >= 45 -> add("Selective mood-switcher (${skipRatePct}% quick-skip rate)")
                }
            }
            if (preferredEra.isNotBlank()) {
                add("Most-listened era: $preferredEra")
            }
            if (favoriteEvents.isNotEmpty()) {
                add("${favoriteEvents.size} favorited track${if (favoriteEvents.size == 1) "" else "s"} in OnePlus Music")
            }
        }.take(4)

        val tasteHeadline = when {
            topArtists.isNotEmpty() && topGenres.isNotEmpty() -> {
                val leadArtists = topArtists.take(2).joinToString(" & ") { it.label }
                val leadGenre = topGenres.first().label
                val windowSuffix = if (peakWindow.isNotBlank()) " (peaks in $peakWindow)" else ""
                "Leans toward $leadGenre led by $leadArtists$windowSuffix."
            }
            topArtists.isNotEmpty() -> {
                "Top artists in OnePlus Music: ${topArtists.take(3).joinToString(", ") { it.label }}."
            }
            favoriteEvents.isNotEmpty() || playEvents.isNotEmpty() -> {
                "Synced ${favoriteEvents.size} favorites & ${playEvents.size} recent listens from OnePlus Music."
            }
            isInstalled -> "OnePlus Music beta detected — play a song or tap Sync to analyze your taste."
            else -> "Install or open OnePlus Music beta to sync your music taste & live listening."
        }

        val recentPlays = playEvents
            .sortedByDescending { it.playedAtMillis }
            .distinctBy { "${it.id}|${it.title.lowercase(Locale.US)}" }
            .take(15)

        return MusicTasteProfile(
            isOnePlusMusicInstalled = isInstalled,
            connectedPackage = syncMeta.connectedPackage,
            nowPlayingTitle = nowPlayingTitle,
            nowPlayingArtist = nowPlayingArtist,
            nowPlayingAlbum = nowPlayingAlbum,
            isNowPlaying = isNowPlaying,
            totalTrackedPlays = playEvents.size,
            totalListenMinutes = totalListenMinutes,
            favoritesCount = maxOf(favoriteEvents.size, syncMeta.favoritesCount),
            librarySize = syncMeta.librarySize,
            topArtists = topArtists,
            topGenres = topGenres,
            topSongs = topSongs,
            favoriteSongs = favoriteEvents.take(15),
            recentPlays = recentPlays,
            peakListeningWindow = peakWindow,
            skipRatePct = skipRatePct,
            preferredEra = preferredEra,
            moodTraits = moodTraits,
            tasteHeadline = tasteHeadline,
            lastMusicSyncLabel = syncMeta.lastSyncLabel
        )
    }
}
