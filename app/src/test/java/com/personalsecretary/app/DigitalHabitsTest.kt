package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.data.AppHabitCategory
import com.personalsecretary.app.data.AppUsageDailyRecord
import com.personalsecretary.app.data.DigitalActivityItem
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.HealthVitalsSummary
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.habits.DigitalHabitsManager
import com.personalsecretary.app.habits.RawUsageEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DigitalHabitsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun aggregateUsageEventsComputesForegroundLateNightMidnightSplitAndDebouncedLaunches() {
        val zone = ZoneOffset.UTC
        fun ms(y: Int, m: Int, d: Int, h: Int, min: Int, sec: Int = 0): Long =
            LocalDateTime.of(y, m, d, h, min, sec).toInstant(zone).toEpochMilli()

        val start = ms(2026, 12, 10, 0, 0)
        val end = ms(2026, 12, 11, 2, 0)

        val events = listOf(
            // Google Sheets: 10:00 -> 10:45 (45m work, 1 launch, plus quick 5s intra-app activity hop that must not double-count launch)
            RawUsageEvent("com.google.android.apps.docs.editors.sheets", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 10, 0)),
            RawUsageEvent("com.google.android.apps.docs.editors.sheets", DigitalHabitsManager.EVENT_ACTIVITY_PAUSED, ms(2026, 12, 10, 10, 20)),
            RawUsageEvent("com.google.android.apps.docs.editors.sheets", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 10, 20, 5)),
            RawUsageEvent("com.google.android.apps.docs.editors.sheets", DigitalHabitsManager.EVENT_ACTIVITY_PAUSED, ms(2026, 12, 10, 10, 45)),

            // YouTube: 21:40 -> 22:30 (50m total, 30m late-night >= 22:00)
            RawUsageEvent("com.google.android.youtube", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 21, 40)),
            RawUsageEvent("com.google.android.youtube", DigitalHabitsManager.EVENT_SCREEN_NON_INTERACTIVE, ms(2026, 12, 10, 22, 30)),

            // X (Twitter) across midnight: 23:45 (Dec 10) -> 00:25 (Dec 11) -> 15m late-night Dec 10 + 25m late-night Dec 11
            RawUsageEvent("com.twitter.android", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 23, 45)),
            RawUsageEvent("com.twitter.android", DigitalHabitsManager.EVENT_KEYGUARD_SHOWN, ms(2026, 12, 11, 0, 25)),

            // Ignored self/system packages must not appear
            RawUsageEvent("com.personalsecretary.app", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 11, 0)),
            RawUsageEvent("com.personalsecretary.app", DigitalHabitsManager.EVENT_ACTIVITY_PAUSED, ms(2026, 12, 10, 11, 30)),
            RawUsageEvent("com.android.systemui", DigitalHabitsManager.EVENT_ACTIVITY_RESUMED, ms(2026, 12, 10, 12, 0)),
            RawUsageEvent("com.android.systemui", DigitalHabitsManager.EVENT_ACTIVITY_PAUSED, ms(2026, 12, 10, 12, 15))
        )

        val records = DigitalHabitsManager.aggregateUsageEvents(
            events = events,
            windowStartMillis = start,
            windowEndMillis = end,
            zone = zone
        )

        assertFalse(records.any { it.packageName == "com.personalsecretary.app" })
        assertFalse(records.any { it.packageName == "com.android.systemui" })

        val sheets = records.first { it.packageName == "com.google.android.apps.docs.editors.sheets" }
        assertEquals("2026-12-10", sheets.dateIso)
        assertEquals("Google Sheets", sheets.appLabel)
        assertEquals(AppHabitCategory.WORK_PRODUCTIVITY, sheets.category)
        assertEquals(45, sheets.foregroundMinutes)
        assertEquals(0, sheets.lateNightMinutes)
        assertEquals(1, sheets.launchCount)

        val yt = records.first { it.packageName == "com.google.android.youtube" }
        assertEquals("2026-12-10", yt.dateIso)
        assertEquals(AppHabitCategory.SOCIAL_VIDEO, yt.category)
        assertEquals(50, yt.foregroundMinutes)
        assertEquals(30, yt.lateNightMinutes)
        assertEquals(1, yt.launchCount)

        val xDec10 = records.first { it.packageName == "com.twitter.android" && it.dateIso == "2026-12-10" }
        val xDec11 = records.first { it.packageName == "com.twitter.android" && it.dateIso == "2026-12-11" }
        assertEquals(15, xDec10.foregroundMinutes)
        assertEquals(15, xDec10.lateNightMinutes)
        assertEquals(25, xDec11.foregroundMinutes)
        assertEquals(25, xDec11.lateNightMinutes)
    }

    @Test
    fun parsesChromeAndYouTubeTakeoutZipAndFiltersSensitiveUrls() {
        val chromeJson = """
            {
              "Browser History": [
                {
                  "title": "Q4 Client Margin Sheet - Google Sheets",
                  "url": "https://docs.google.com/spreadsheets/d/abc123/edit?usp=sharing&token=secret",
                  "time_usec": 1765363200000000
                },
                {
                  "title": "NEPSE Live Market - NepaliPaisa",
                  "url": "https://www.nepalipaisa.com/live-market?ref=home",
                  "time_usec": 1765359600000000
                },
                {
                  "title": "MeroShare Login",
                  "url": "https://meroshare.cdsc.com.np/#/login",
                  "time_usec": 1765356000000000
                },
                {
                  "title": "Sign in - Google Accounts",
                  "url": "https://accounts.google.com/v3/signin?otp=999111",
                  "time_usec": 1765352400000000
                }
              ]
            }
        """.trimIndent()

        val ytJson = """
            [
              {
                "header": "YouTube",
                "title": "Watched Deep Work Systems for Executives",
                "titleUrl": "https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracking123",
                "subtitles": [{ "name": "Ali Abdaal" }],
                "time": "2026-12-10T16:30:00.000Z"
              },
              {
                "header": "YouTube",
                "title": "Watched a video that has been removed",
                "time": "2026-12-10T15:00:00.000Z"
              }
            ]
        """.trimIndent()

        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("Takeout/Chrome/History.json"))
                zos.write(chromeJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("Takeout/YouTube and YouTube Music/history/watch-history.json"))
                zos.write(ytJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val result = DigitalHabitsManager.parseTakeoutStream(zipBytes.inputStream(), "takeout-2026.zip")
        assertEquals(2, result.chromeCount)
        assertEquals(1, result.youtubeCount)
        assertEquals(2, result.skippedSensitiveCount)
        assertEquals(3, result.items.size)

        val sheetItem = result.items.first { it.domainOrChannel == "docs.google.com" }
        assertEquals("Work & Productivity", sheetItem.topicTag)
        // Tracking/auth query parameters must be stripped
        assertFalse(sheetItem.url.contains("token=secret"))
        assertFalse(sheetItem.url.contains("?"))

        val nepseItem = result.items.first { it.domainOrChannel == "nepalipaisa.com" }
        assertEquals("Finance & Markets", nepseItem.topicTag)

        val ytItem = result.items.first { it.source == DigitalHabitsManager.SOURCE_YOUTUBE_HISTORY }
        assertEquals("Deep Work Systems for Executives", ytItem.title)
        assertEquals("Ali Abdaal", ytItem.domainOrChannel)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ytItem.url)
    }

    @Test
    fun parsesSharedLinksFromYouTubeXChromeAndBlocksSensitiveUrls() {
        val yt = DigitalHabitsManager.parseSharedLinkText(
            sharedText = "Check out this tutorial https://youtu.be/xyz987?si=trackme",
            sharedSubject = "Kotlin Coroutines Deep Dive"
        )
        assertNotNull(yt)
        assertEquals("YouTube", yt!!.domainOrChannel)
        assertEquals("Kotlin Coroutines Deep Dive", yt.title)
        assertEquals("Learning & Tech", yt.topicTag)
        assertEquals("https://youtu.be/xyz987", yt.url)

        val xPost = DigitalHabitsManager.parseSharedLinkText(
            sharedText = "Great thread on Nepal IPO allocations https://x.com/analyst/status/12345?s=20"
        )
        assertNotNull(xPost)
        assertEquals("X (Twitter)", xPost!!.domainOrChannel)
        assertEquals("https://x.com/analyst/status/12345", xPost.url)

        val bankLogin = DigitalHabitsManager.parseSharedLinkText(
            sharedText = "https://esewa.com.np/login?otp=123456"
        )
        assertNull(bankLogin)
    }

    @Test
    fun analyticsCrossDomainInsightsAndAdvisorToolRespectCloudPrivacyGuard() {
        val today = LocalDate.of(2026, 12, 10)
        val usage = listOf(
            AppUsageDailyRecord("2026-12-10|com.google.android.youtube", "2026-12-10", "com.google.android.youtube", "YouTube", AppHabitCategory.SOCIAL_VIDEO, foregroundMinutes = 95, launchCount = 14, lateNightMinutes = 40),
            AppUsageDailyRecord("2026-12-10|com.facebook.katana", "2026-12-10", "com.facebook.katana", "Facebook", AppHabitCategory.SOCIAL_VIDEO, foregroundMinutes = 45, launchCount = 10, lateNightMinutes = 10),
            AppUsageDailyRecord("2026-12-10|com.google.android.apps.docs.editors.sheets", "2026-12-10", "com.google.android.apps.docs.editors.sheets", "Google Sheets", AppHabitCategory.WORK_PRODUCTIVITY, foregroundMinutes = 35, launchCount = 5, lateNightMinutes = 0)
        )
        val activities = listOf(
            DigitalActivityItem("chr_1", DigitalHabitsManager.SOURCE_CHROME_HISTORY, "NEPSE Sector Rotation", "https://nepalipaisa.com/news", "nepalipaisa.com", "Finance & Markets", 1765363200000L),
            DigitalActivityItem("yt_1", DigitalHabitsManager.SOURCE_YOUTUBE_HISTORY, "Android Architecture Guide", "https://www.youtube.com/watch?v=abc", "Philipp Lackner", "Learning & Tech", 1765360000000L)
        )
        val projects = listOf(
            WorkProject(
                id = "wp_1",
                name = "ERP Audit",
                status = WorkProjectStatus.ACTIVE,
                completionPercent = 60,
                pendingItems = "Finalize margin sheet\nSend invoice",
                estimatedRevenue = 250_000.0,
                directCost = 100_000.0
            )
        )
        val profile = SecretaryProfile(dailySocialLimitMinutes = 90, allowCloudReadDigitalHabits = false)

        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = profile,
            today = today,
            healthVitals = HealthVitalsSummary(lastNightSleepMinutes = 315, avgSleepMinutes7d = 350),
            workProjects = projects,
            appUsageRecords = usage,
            digitalActivityItems = activities,
            hasUsagePermission = true,
            lastHabitsSyncLabel = "Dec 10, 05:00 PM"
        )

        assertEquals(140, snapshot.digitalHabits.todaySocialMinutes)
        assertEquals(35, snapshot.digitalHabits.todayWorkMinutes)
        assertEquals(50, snapshot.digitalHabits.todayLateNightMinutes)
        assertTrue(snapshot.digitalHabits.focusScorePct in 5..55)

        val socialInsight = snapshot.insights.firstOrNull { it.id == "habits_social_over_cap" }
        assertNotNull(socialInsight)
        assertTrue(socialInsight!!.recommendation.contains("2 pending work deliverables"))

        val lateInsight = snapshot.insights.firstOrNull { it.id == "habits_late_night_scroll" }
        assertNotNull(lateInsight)
        assertTrue(lateInsight!!.detail.contains("5h 15m sleep"))

        val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(snapshot, profile, emptyList(), today = today)
        assertTrue(dossier.contains("[9. DIGITAL HABITS, SCROLLING & BROWSING]"))
        assertTrue(dossier.contains("YouTube"))

        val detReply = ExecutiveAnalyticsEngine.buildDeterministicReply("how is my youtube scrolling and chrome history", snapshot, profile, today = today)
        assertTrue(detReply.contains("Focus Score:"))
        assertTrue(detReply.contains("nepalipaisa.com"))

        // Cloud AI privacy guard: blocked when allowCloudReadDigitalHabits = false
        val fakeDelegate = object : AdvisorActionDelegate {
            override fun runReadOnlySql(sql: String, maxRows: Int) = Result.success(
                SecretaryDatabase.SqlQueryTable(listOf("cnt"), listOf(listOf("3")), false)
            )
            override fun createTaskReminder(title: String, dueDateTime: String?, priority: String, category: String, notes: String, recurrence: String) = Result.success("ok")
            override fun completeTask(titleOrId: String) = Result.success("ok")
            override fun logTransaction(description: String, amount: Double, isDebit: Boolean, category: String, syncToGoogleSheet: Boolean) = Result.success("ok")
            override fun logManualSteps(steps: Long) = Result.success("ok")
            override fun saveExecutiveNote(note: String, replaceAll: Boolean) = Result.success("ok")
            override fun syncDayBookNow() = Result.success("ok")
        }

        val cloudBoxBlocked = AdvisorToolBox(
            snapshot = snapshot,
            profile = profile,
            transactions = emptyList(),
            today = today,
            actionDelegate = fakeDelegate,
            appUsageRecords = usage,
            digitalActivityItems = activities,
            isCloudRequest = true
        )
        val blockedToolRes = json.parseToJsonElement(
            cloudBoxBlocked.executeTool(AdvisorToolBox.TOOL_GET_DIGITAL_HABITS, "{}")
        ).jsonObject
        assertTrue(blockedToolRes["privacy_blocked"]!!.jsonPrimitive.boolean)

        val blockedSqlRes = json.parseToJsonElement(
            cloudBoxBlocked.executeTool(
                AdvisorToolBox.TOOL_RUN_SQL_QUERY,
                """{"sql":"SELECT app_label, foreground_minutes FROM app_usage_daily"}"""
            )
        ).jsonObject
        assertTrue(blockedSqlRes["privacy_blocked"]!!.jsonPrimitive.boolean)

        // Local Gemma (isCloudRequest = false) must still have full access even when Cloud toggle is off
        val localBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = profile,
            transactions = emptyList(),
            today = today,
            actionDelegate = fakeDelegate,
            appUsageRecords = usage,
            digitalActivityItems = activities,
            isCloudRequest = false
        )
        val localRes = json.parseToJsonElement(
            localBox.executeTool(AdvisorToolBox.TOOL_GET_DIGITAL_HABITS, """{"source":"chrome"}""")
        ).jsonObject
        assertEquals(140, localRes["today_social_minutes"]!!.jsonPrimitive.int)
        assertEquals(1, localRes["matched_activity_items"]!!.jsonArray.size)
        assertTrue(localBox.formatExecutedCallsForUser().contains("Focus Score"))
    }
}
