package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.MusicSyncMeta
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.music.MusicTasteAnalyzer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnePlusMusicTasteTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun packageDetectionTimeBucketsOutcomeAndGenreNormalizationWorkCleanly() {
        assertTrue(MusicTasteAnalyzer.isOnePlusMusicPackage("com.oneplusmusic.app.v2.beta"))
        assertTrue(MusicTasteAnalyzer.isOnePlusMusicPackage("com.oneplusmusic.app.v2"))
        assertTrue(MusicTasteAnalyzer.isOnePlusMusicPackage("com.oneplusmusic.app.v2.debug"))
        assertFalse(MusicTasteAnalyzer.isOnePlusMusicPackage("com.spotify.music"))

        assertEquals("Morning", MusicTasteAnalyzer.classifyTimeBucket(8))
        assertEquals("Afternoon", MusicTasteAnalyzer.classifyTimeBucket(14))
        assertEquals("Evening", MusicTasteAnalyzer.classifyTimeBucket(19))
        assertEquals("Late Night", MusicTasteAnalyzer.classifyTimeBucket(23))

        assertEquals("SKIPPED", MusicTasteAnalyzer.classifyPlaybackOutcome(12_000L, 210_000L))
        assertEquals("COMPLETED", MusicTasteAnalyzer.classifyPlaybackOutcome(150_000L, 210_000L))
        assertEquals("PLAYED", MusicTasteAnalyzer.classifyPlaybackOutcome(60_000L, 210_000L))

        assertEquals("Indie Rock", MusicTasteAnalyzer.normalizeGenre("indie rock"))
        assertEquals("Lo-Fi & Chill", MusicTasteAnalyzer.normalizeGenre("", title = "Late Night Lo-Fi Rain"))
        assertEquals("Acoustic / Unplugged", MusicTasteAnalyzer.normalizeGenre("Unknown", title = "Sunset Acoustic Guitar"))
    }

    @Test
    fun tasteAnalyzerRanksFavoritesAndCompletedOverSkipsAndDetectsTraits() {
        val baseMs = 1_766_500_000_000L
        val events = listOf(
            MusicPlayEvent(
                id = "m1",
                title = "Midnight Skyline",
                artist = "Aurora Vale",
                genre = "Indie Folk",
                releaseYear = 2022,
                durationMs = 210_000L,
                listenedMs = 205_000L,
                playedAtMillis = baseMs,
                isFavorite = true,
                outcome = "COMPLETED",
                timeBucket = "Late Night"
            ),
            MusicPlayEvent(
                id = "m2",
                title = "Midnight Skyline",
                artist = "Aurora Vale",
                genre = "Indie Folk",
                releaseYear = 2022,
                durationMs = 210_000L,
                listenedMs = 200_000L,
                playedAtMillis = baseMs - 600_000L,
                isFavorite = true,
                outcome = "COMPLETED",
                timeBucket = "Late Night"
            ),
            MusicPlayEvent(
                id = "m3",
                title = "Quiet Harbor",
                artist = "Aurora Vale",
                genre = "Indie Folk",
                releaseYear = 2021,
                durationMs = 195_000L,
                listenedMs = 190_000L,
                playedAtMillis = baseMs - 1_200_000L,
                isFavorite = false,
                outcome = "COMPLETED",
                timeBucket = "Late Night"
            ),
            MusicPlayEvent(
                id = "m4",
                title = "Neon Club Drop",
                artist = "DJ Loud",
                genre = "Electronic",
                releaseYear = 2024,
                durationMs = 180_000L,
                listenedMs = 8_000L,
                playedAtMillis = baseMs - 1_800_000L,
                isFavorite = false,
                outcome = "SKIPPED",
                timeBucket = "Late Night"
            )
        )

        val profile = MusicTasteAnalyzer.buildTasteProfile(
            events = events,
            syncMeta = MusicSyncMeta(
                connectedPackage = "com.oneplusmusic.app.v2.beta",
                librarySize = 140,
                favoritesCount = 12,
                lastSyncLabel = "Dec 25, 11:45"
            ),
            isInstalled = true,
            nowPlayingTitle = "Midnight Skyline",
            nowPlayingArtist = "Aurora Vale",
            isNowPlaying = true
        )

        assertTrue(profile.hasMusicData)
        assertEquals("Aurora Vale", profile.topArtists.first().label)
        assertTrue("Skipped artist should not outrank or appear positive", profile.topArtists.none { it.label == "DJ Loud" })
        assertEquals("Indie Folk", profile.topGenres.first().label)
        assertEquals("Midnight Skyline", profile.topSongs.first().label)
        assertEquals("Late Night", profile.peakListeningWindow)
        assertEquals("2020s", profile.preferredEra)
        assertEquals(25, profile.skipRatePct)
        assertTrue(profile.tasteHeadline.contains("Aurora Vale"))
    }

    @Test
    fun advisorMusicToolsEnforceCloudPrivacyAndDispatchPlaybackControl() {
        val taste = MusicTasteAnalyzer.buildTasteProfile(
            events = listOf(
                MusicPlayEvent(
                    id = "f1",
                    title = "Mountain Breeze",
                    artist = "Sora Band",
                    genre = "Acoustic",
                    durationMs = 200_000L,
                    listenedMs = 195_000L,
                    isFavorite = true,
                    outcome = "COMPLETED",
                    timeBucket = "Evening"
                )
            ),
            syncMeta = MusicSyncMeta(connectedPackage = "com.oneplusmusic.app.v2.beta", librarySize = 50, favoritesCount = 5),
            isInstalled = true,
            nowPlayingTitle = "Mountain Breeze",
            nowPlayingArtist = "Sora Band",
            isNowPlaying = true
        )
        val snapshot = ExecutiveSnapshot(musicTaste = taste)

        var recordedCommand = ""
        val delegate = object : AdvisorActionDelegate {
            override fun runReadOnlySql(sql: String, maxRows: Int) =
                Result.success(SecretaryDatabase.SqlQueryTable(emptyList(), emptyList(), false))
            override fun createTaskReminder(title: String, dueDateTime: String?, priority: String, category: String, notes: String, recurrence: String) = Result.success("ok")
            override fun completeTask(titleOrId: String) = Result.success("ok")
            override fun logTransaction(description: String, amount: Double, isDebit: Boolean, category: String, syncToGoogleSheet: Boolean) = Result.success("ok")
            override fun logManualSteps(steps: Long) = Result.success("ok")
            override fun saveExecutiveNote(note: String, replaceAll: Boolean) = Result.success("ok")
            override fun syncDayBookNow() = Result.success("ok")
            override fun controlOnePlusMusic(action: String, query: String?, sleepMinutes: Int?): Result<String> {
                recordedCommand = "$action|${query.orEmpty()}|${sleepMinutes ?: 0}"
                return Result.success("Playing 'Mountain Breeze' by Sora Band in OnePlus Music.")
            }
        }

        // Local brain gets full music preferences + controls playback
        val localBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = SecretaryProfile(allowCloudReadMusic = false),
            transactions = emptyList(),
            actionDelegate = delegate,
            isCloudRequest = false
        )
        val localMusic = json.parseToJsonElement(
            localBox.executeTool(AdvisorToolBox.TOOL_GET_MUSIC_PREFERENCES, "{}")
        ).jsonObject
        assertEquals("Mountain Breeze — Sora Band", localMusic["now_playing"]!!.jsonPrimitive.content)
        assertEquals("Sora Band", localMusic["top_artists"]!!.jsonArray.first().jsonObject["artist"]!!.jsonPrimitive.content)

        val ctrlRes = json.parseToJsonElement(
            localBox.executeTool(
                AdvisorToolBox.TOOL_CONTROL_ONEPLUS_MUSIC,
                """{"action":"play_match","query":"Sora Band"}"""
            )
        ).jsonObject
        assertTrue(ctrlRes["ok"]!!.jsonPrimitive.boolean)
        assertEquals("play_match|Sora Band|0", recordedCommand)

        // Cloud AI with allowCloudReadMusic = false is blocked on both get_music_preferences and SQL
        val cloudBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = SecretaryProfile(allowCloudReadMusic = false),
            transactions = emptyList(),
            actionDelegate = delegate,
            isCloudRequest = true
        )
        val blockedTool = json.parseToJsonElement(
            cloudBox.executeTool(AdvisorToolBox.TOOL_GET_MUSIC_PREFERENCES, "{}")
        ).jsonObject
        assertTrue(blockedTool["privacy_blocked"]!!.jsonPrimitive.boolean)

        val blockedSql = json.parseToJsonElement(
            cloudBox.executeTool(
                AdvisorToolBox.TOOL_RUN_SQL_QUERY,
                """{"sql":"SELECT title, artist FROM music_listening_history LIMIT 5"}"""
            )
        ).jsonObject
        assertTrue(blockedSql["privacy_blocked"]!!.jsonPrimitive.boolean)
    }
}
