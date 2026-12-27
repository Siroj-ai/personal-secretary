package com.personalsecretary.app

import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.MusicTasteProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.media.CompanionWardrobe
import com.personalsecretary.app.media.CompanionWardrobeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CompanionWardrobeEngineTest {

    @Test
    fun detectsNepalAndGlobalFestivalWindowsAccurately() {
        assertEquals(CompanionWardrobe.FEST_CHRISTMAS, CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 12, 25)))
        assertEquals(CompanionWardrobe.FEST_NEW_YEAR, CompanionWardrobeEngine.detectFestival(LocalDate.of(2027, 1, 1)))
        assertEquals(CompanionWardrobe.FEST_NEPALI_NEW_YEAR, CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 4, 14)))
        assertEquals(CompanionWardrobe.FEST_HOLI, CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 3, 3)))
        assertEquals(CompanionWardrobe.FEST_DASHAIN, CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 10, 21)))
        assertEquals(CompanionWardrobe.FEST_TIHAR, CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 11, 8)))
        assertNull(CompanionWardrobeEngine.detectFestival(LocalDate.of(2026, 6, 15)))
    }

    @Test
    fun resolvesNepalTimeOfDayAndSaturdayTrendRoutine() {
        // Tuesday 7:30 AM -> Morning
        assertEquals(CompanionWardrobe.MORNING, CompanionWardrobeEngine.resolveRoutineWardrobe(LocalDateTime.of(2026, 6, 16, 7, 30)))
        // Tuesday 2:00 PM -> Workday Blazer
        assertEquals(CompanionWardrobe.WORK, CompanionWardrobeEngine.resolveRoutineWardrobe(LocalDateTime.of(2026, 6, 16, 14, 0)))
        // Saturday 2:00 PM -> Online Trend OOTD (Nepal weekend!)
        assertEquals(CompanionWardrobe.TREND, CompanionWardrobeEngine.resolveRoutineWardrobe(LocalDateTime.of(2026, 6, 20, 14, 0)))
        // Evening 7:00 PM -> Evening Gold
        assertEquals(CompanionWardrobe.EVENING, CompanionWardrobeEngine.resolveRoutineWardrobe(LocalDateTime.of(2026, 6, 16, 19, 0)))
        // Night 11:15 PM -> Night Sleepwear
        assertEquals(CompanionWardrobe.NIGHT, CompanionWardrobeEngine.resolveRoutineWardrobe(LocalDateTime.of(2026, 6, 16, 23, 15)))
    }

    @Test
    fun selectsChristmasOutfitWhenLoadedAndFallsBackGracefullyWhenMissing() {
        val coreOnly = mapOf(
            "idle" to "/data/idle.mp4",
            "speaking" to "/data/speaking.mp4"
        )
        val xmasAfternoon = LocalDateTime.of(2026, 12, 25, 15, 0)

        // Without Christmas clip loaded -> falls back cleanly to core idle
        val fallback = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = coreOnly,
            activeSlot = SecretaryVideoSlot.IDLE,
            now = xmasAfternoon
        )
        assertEquals("/data/idle.mp4", fallback.filePath)

        // With Christmas clip loaded -> automatically wears Christmas outfit on Dec 25!
        val withXmas = coreOnly + ("dc_fest_xmas_idle" to "/data/xmas_idle.mp4") + ("alert" to "/data/evening_alert.mp4")
        val festive = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = withXmas,
            activeSlot = SecretaryVideoSlot.IDLE,
            now = xmasAfternoon
        )
        assertEquals("/data/xmas_idle.mp4", festive.filePath)
        assertEquals(CompanionWardrobe.FEST_CHRISTMAS, festive.wardrobe)

        // Even when an ALERT (e.g. Overdue Tasks or Over-Budget) is active, Clara stays in her Christmas outfit
        // instead of teleporting back to Evening Gold!
        val festiveUnderAlert = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = withXmas,
            activeSlot = SecretaryVideoSlot.ALERT,
            contextTag = "over_budget",
            now = xmasAfternoon
        )
        assertEquals("/data/xmas_idle.mp4", festiveUnderAlert.filePath)
        assertEquals(CompanionWardrobe.FEST_CHRISTMAS, festiveUnderAlert.wardrobe)

        // Same at Night (10:30 PM): stays in Night Sleepwear even with overdue-task alert!
        val withNight = coreOnly +
            ("alert" to "/data/evening_alert.mp4") +
            ("dc_night_idle" to "/data/night_idle.mp4") +
            ("dc_night_scroll_stop" to "/data/night_scroll.mp4")
        val nightUnderAlert = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = withNight,
            activeSlot = SecretaryVideoSlot.ALERT,
            now = LocalDateTime.of(2026, 6, 16, 22, 30)
        )
        assertEquals("/data/night_scroll.mp4", nightUnderAlert.filePath)
        assertEquals(CompanionWardrobe.NIGHT, nightUnderAlert.wardrobe)
    }

    @Test
    fun selectsLiveOnePlusMusicMoodClipWhenPlaying() {
        val snapshot = ExecutiveSnapshot(
            musicTaste = MusicTasteProfile(
                isNowPlaying = true,
                nowPlayingTitle = "Tum Hi Ho",
                nowPlayingArtist = "Arijit Singh"
            )
        )
        val evening = LocalDateTime.of(2026, 6, 16, 19, 30)
        val tag = CompanionWardrobeEngine.inferLiveContextTag(snapshot, evening)
        assertEquals("music_romantic", tag)

        val resolved = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = mapOf(
                "idle" to "/data/idle.mp4",
                "dc_evening_music_romantic" to "/data/romantic.mp4"
            ),
            activeSlot = SecretaryVideoSlot.IDLE,
            contextTag = tag,
            now = evening
        )
        assertEquals("/data/romantic.mp4", resolved.filePath)
        assertEquals("Vibing", resolved.wardrobeBadge)
        assertTrue(resolved.isContextualMood)
    }

    @Test
    fun matchesStandardizedLegacyAndFuzzyFilenamesForBulkAutoImport() {
        assertEquals("dc_fest_xmas_greeting", CompanionWardrobeEngine.matchFilenameToScenarioKey("dc_fest_xmas_greeting.mp4"))
        assertEquals("dc_fest_dashain_idle", CompanionWardrobeEngine.matchFilenameToScenarioKey("Dashain_Saree_Idle.mp4"))
        assertEquals("dc_night_music_lofi", CompanionWardrobeEngine.matchFilenameToScenarioKey("night-pajama-lofi.mp4"))
        assertEquals("dc_evening_celebrate", CompanionWardrobeEngine.matchFilenameToScenarioKey("companion_celebrating.mp4"))
        assertEquals("idle", CompanionWardrobeEngine.matchFilenameToScenarioKey("companion_idle.mp4"))
        assertEquals("dc_work_idle_tablet", CompanionWardrobeEngine.matchFilenameToScenarioKey("work_blazer_tablet.mp4"))
        assertEquals("dc_night_idle", CompanionWardrobeEngine.matchFilenameToScenarioKey("companion_night_mode.mp4"))
        assertNull(CompanionWardrobeEngine.matchFilenameToScenarioKey("random_vacation_clip_99.mp4"))
    }

    @Test
    fun pinnedScenarioPreviewOverridesTimeOfDayAndAlertsImmediately() {
        val afternoon = LocalDateTime.of(2026, 12, 27, 14, 0)
        val resolved = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = mapOf(
                "idle" to "/data/evening_idle.mp4",
                "alert" to "/data/evening_alert.mp4",
                "dc_work_idle" to "/data/work_idle.mp4",
                "dc_night_idle" to "/data/companion_night_mode.mp4",
                "dc_night_scroll_stop" to "/data/night_scroll.mp4"
            ),
            activeSlot = SecretaryVideoSlot.ALERT,
            wardrobeMode = CompanionWardrobe.AUTO.key,
            now = afternoon,
            pinnedScenarioKey = "dc_night_idle"
        )
        assertEquals("/data/companion_night_mode.mp4", resolved.filePath)
        assertEquals("dc_night_idle", resolved.scenarioKey)
        assertEquals(CompanionWardrobe.NIGHT, resolved.wardrobe)
        assertEquals("Preview · Night", resolved.wardrobeBadge)

        val sessionPinned = CompanionWardrobeEngine.selectBestVideoClip(
            videoSlots = mapOf(
                "idle" to "/data/evening_idle.mp4",
                "dc_night_idle" to "/data/companion_night_mode.mp4"
            ),
            activeSlot = SecretaryVideoSlot.IDLE,
            wardrobeMode = CompanionWardrobe.AUTO.key,
            now = afternoon,
            pinnedScenarioKey = "dc_night_idle",
            pinnedBadgePrefix = "Now"
        )
        assertEquals("/data/companion_night_mode.mp4", sessionPinned.filePath)
        assertEquals("Now · Night", sessionPinned.wardrobeBadge)
    }
}
