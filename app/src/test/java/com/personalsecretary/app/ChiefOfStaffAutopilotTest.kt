package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.autopilot.ChiefOfStaffAutopilotEngine
import com.personalsecretary.app.data.AppHabitCategory
import com.personalsecretary.app.data.AppUsageAggregate
import com.personalsecretary.app.data.CategorySpend
import com.personalsecretary.app.data.DigitalHabitsSummary
import com.personalsecretary.app.data.DomainTopicCount
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.EmailAlertTag
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.HealthVitalsSummary
import com.personalsecretary.app.data.ProactiveSuggestionType
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryTask
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkPortfolioSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.work.isEveningWindDownWindow
import com.personalsecretary.app.work.isMorningDigestWindow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ChiefOfStaffAutopilotTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val nowMs = 1_766_500_000_000L

    @Test
    fun normalizeDriveThemeNameAndClusterUntrackedProjectsRespectsTrackedAndDismissed() {
        assertEquals(
            "Alpine Trek 2027",
            ChiefOfStaffAutopilotEngine.normalizeDriveThemeName("Copy of Alpine Trek 2027 Revised Itinerary | North Ridge")
        )
        assertEquals(
            "Orion Cloud Migration",
            ChiefOfStaffAutopilotEngine.normalizeDriveThemeName("Orion Cloud Migration Costing v2 (Final)")
        )
        assertEquals(
            "Mr Alex Rivera Ms Maya Chen",
            ChiefOfStaffAutopilotEngine.normalizeDriveThemeName("MR ALEX RIVERA / MS MAYA CHEN[ENG]")
        )
        assertEquals(
            "Q1 AI Expansion",
            ChiefOfStaffAutopilotEngine.normalizeDriveThemeName("Q1 AI Expansion [FINAL]")
        )

        val docs = listOf(
            WorkDocumentSummary(
                id = "d0a",
                title = "Untitled document",
                mimeType = "google_doc",
                url = "https://docs.google.com/document/d/untitled1",
                lastModifiedIso = "2026-12-23",
                snippet = "Scratch notes"
            ),
            WorkDocumentSummary(
                id = "d0b",
                title = "Untitled document",
                mimeType = "google_doc",
                url = "https://docs.google.com/document/d/untitled2",
                lastModifiedIso = "2026-12-23",
                snippet = "Draft"
            ),
            WorkDocumentSummary(
                id = "d0c",
                title = "Untitled spreadsheet",
                mimeType = "google_sheet",
                url = "https://docs.google.com/spreadsheets/d/untitled3",
                lastModifiedIso = "2026-12-23",
                snippet = ""
            ),
            WorkDocumentSummary(
                id = "d1",
                title = "Alpine Trek 2027 Revised Itinerary",
                mimeType = "google_doc",
                url = "https://docs.google.com/document/d/demo1",
                lastModifiedIso = "2026-12-22",
                snippet = "10-day trekking itinerary and client transport schedule"
            ),
            WorkDocumentSummary(
                id = "d2",
                title = "Alpine Trek 2027 Costing Sheet",
                mimeType = "google_sheet",
                url = "https://docs.google.com/spreadsheets/d/demo2",
                lastModifiedIso = "2026-12-23",
                snippet = "Direct cost breakdown and margin calculation"
            ),
            WorkDocumentSummary(
                id = "d3",
                title = "Day Book",
                mimeType = "google_sheet",
                url = "https://docs.google.com/spreadsheets/d/daybook",
                lastModifiedIso = "2026-12-23",
                snippet = "Personal expenses ledger"
            ),
            WorkDocumentSummary(
                id = "d4",
                title = "Work Projects",
                mimeType = "google_sheet",
                url = "https://docs.google.com/spreadsheets/d/wp",
                lastModifiedIso = "2026-12-23",
                snippet = "Projects tracker"
            ),
            WorkDocumentSummary(
                id = "d5",
                title = "Solar Plant Proposal v3",
                mimeType = "google_doc",
                url = "https://docs.google.com/document/d/demo5",
                lastModifiedIso = "2026-12-21",
                snippet = "Client proposal and BOQ pricing"
            )
        )

        // Mark Solar Plant as already tracked so only Alpine Trek 2027 should be suggested
        val existingProjects = listOf(
            WorkProject(
                id = "p1",
                name = "Solar Plant Rollout",
                status = WorkProjectStatus.ACTIVE
            )
        )

        val suggestions = ChiefOfStaffAutopilotEngine.detectProactiveSuggestions(
            workDocuments = docs,
            workProjects = existingProjects,
            emailAlerts = emptyList(),
            whatsappMessages = emptyList(),
            pendingTasks = emptyList(),
            digitalHabits = DigitalHabitsSummary(),
            healthVitals = HealthVitalsSummary(),
            workPortfolio = WorkPortfolioSummary(totalProjects = 1, activeCount = 1),
            budgetUsedPercent = 40.0,
            todaySpend = 500.0,
            dailyBudgetAllowance = 2000.0,
            uncategorizedRecentCount = 0,
            investableSurplus = 0.0,
            openIpoLabel = "",
            profile = SecretaryProfile(),
            nowMillis = nowMs
        )

        val projSuggestions = suggestions.filter { it.type == ProactiveSuggestionType.TRACK_WORK_PROJECT }
        assertEquals(1, projSuggestions.size)
        val alpine = projSuggestions.first()
        assertEquals("DRIVE", alpine.sourceDomain)
        assertEquals("Alpine Trek 2027", alpine.proposedProjectName)
        assertEquals("https://docs.google.com/spreadsheets/d/demo2", alpine.proposedProjectUrl)
        assertTrue(alpine.sourceLabel.contains("2 Drive files"))

        // Dismissing the suggestion ID removes it completely
        val afterDismiss = ChiefOfStaffAutopilotEngine.detectProactiveSuggestions(
            workDocuments = docs,
            workProjects = existingProjects,
            emailAlerts = emptyList(),
            whatsappMessages = emptyList(),
            pendingTasks = emptyList(),
            digitalHabits = DigitalHabitsSummary(),
            healthVitals = HealthVitalsSummary(),
            workPortfolio = WorkPortfolioSummary(totalProjects = 1, activeCount = 1),
            budgetUsedPercent = 40.0,
            todaySpend = 500.0,
            dailyBudgetAllowance = 2000.0,
            uncategorizedRecentCount = 0,
            investableSurplus = 0.0,
            openIpoLabel = "",
            profile = SecretaryProfile(),
            dismissedIds = setOf(alpine.id),
            nowMillis = nowMs
        )
        assertTrue(afterDismiss.none { it.id == alpine.id })
    }

    @Test
    fun detectFollowUpRadarFiltersNoiseAndExistingTasksAndDetectsHabitsAndBudget() {
        val recentMs = nowMs - 2L * 3600L * 1000L
        val oldMs = nowMs - 14L * 24L * 3600L * 1000L

        val emails = listOf(
            EmailAlertItem(
                id = "e1",
                packageName = "imap",
                appLabel = "Company Email (IMAP)",
                sender = "Alex Rivera <alex@example.com>",
                subject = "Re: Revised Q1 Logistics Quote",
                snippet = "Hi, we are working on it and please confirm the final transport rate by tomorrow.",
                receivedAtMillis = recentMs,
                tag = EmailAlertTag.WORK_ACTION,
                isUrgent = true
            ),
            EmailAlertItem(
                id = "e2",
                packageName = "imap",
                appLabel = "Company Email (IMAP)",
                sender = "no-reply@newsletter.example.com",
                subject = "Weekly Digest: Please review our promo",
                snippet = "Urgent promo newsletter",
                receivedAtMillis = recentMs,
                isUrgent = false
            ),
            EmailAlertItem(
                id = "e3",
                packageName = "imap",
                appLabel = "Company Email (IMAP)",
                sender = "Sam Lee <sam@example.com>",
                subject = "Old August Contract",
                snippet = "Please confirm by tomorrow",
                receivedAtMillis = oldMs,
                isUrgent = true
            ),
            EmailAlertItem(
                id = "e4",
                packageName = "imap",
                appLabel = "Company Email (IMAP)",
                sender = "Maya Chen <maya@example.com>",
                subject = "Warehouse Permit Renewal",
                snippet = "Waiting for your approval on the permit filing",
                receivedAtMillis = recentMs,
                isUrgent = false
            )
        )

        val whatsapp = listOf(
            WhatsAppMessageItem(
                id = "w1",
                chatTitle = "Operations Group",
                sender = "Jordan",
                messageText = "Can you please send the updated dispatch sheet before noon?",
                timestampMillis = recentMs,
                isGroup = true
            )
        )

        // Warehouse Permit Renewal is already tracked as a pending task
        val tasks = listOf(
            SecretaryTask(
                id = "t1",
                title = "Follow up on Warehouse Permit Renewal",
                notes = "Send approval to Maya"
            )
        )

        val habits = DigitalHabitsSummary(
            hasUsagePermission = true,
            todayTotalMinutes = 195,
            todaySocialMinutes = 125,
            todayWorkMinutes = 40,
            todayLateNightMinutes = 42,
            avgDailySocialMinutes7d = 110,
            totalLateNightMinutes7d = 120,
            focusScorePct = 42,
            topAppsToday = listOf(
                AppUsageAggregate("com.google.android.youtube", "YouTube", AppHabitCategory.SOCIAL_VIDEO, 80, 12, 30),
                AppUsageAggregate("com.facebook.katana", "Facebook", AppHabitCategory.SOCIAL_VIDEO, 45, 9, 12)
            )
        )

        val vitals = HealthVitalsSummary(
            lastNightSleepMinutes = 330,
            avgSleepMinutes7d = 365
        )

        val suggestions = ChiefOfStaffAutopilotEngine.detectProactiveSuggestions(
            workDocuments = emptyList(),
            workProjects = emptyList(),
            emailAlerts = emails,
            whatsappMessages = whatsapp,
            pendingTasks = tasks,
            digitalHabits = habits,
            healthVitals = vitals,
            workPortfolio = WorkPortfolioSummary(totalPendingItems = 4),
            budgetUsedPercent = 108.0,
            todaySpend = 3200.0,
            dailyBudgetAllowance = 2000.0,
            uncategorizedRecentCount = 0,
            investableSurplus = 0.0,
            openIpoLabel = "",
            profile = SecretaryProfile(dailySocialLimitMinutes = 90),
            nowMillis = nowMs
        )

        // Should catch Alex Rivera's email, ignore no-reply, old email, and already-tasked Warehouse Permit
        val emailSugs = suggestions.filter { it.sourceDomain == "EMAIL" }
        assertEquals(1, emailSugs.size)
        assertTrue(emailSugs.first().title.contains("Revised Q1 Logistics Quote"))
        assertEquals(4, emailSugs.first().proposedTaskDueHoursFromNow)

        // Should catch WhatsApp Operations Group
        val waSugs = suggestions.filter { it.sourceDomain == "WHATSAPP" }
        assertEquals(1, waSugs.size)
        assertTrue(waSugs.first().title.contains("Operations Group"))

        // Should catch cross-domain Habit Reset (late-night + short sleep + pending deliverables)
        val habitSug = suggestions.firstOrNull { it.type == ProactiveSuggestionType.HABIT_RESET }
        assertNotNull(habitSug)
        assertTrue(habitSug!!.detail.contains("late-night scrolling"))
        assertTrue(habitSug.detail.contains("5h 30m"))
        assertTrue(habitSug.detail.contains("4 pending work deliverables"))

        // Should catch Budget Exceeded financial lever
        val finSug = suggestions.firstOrNull { it.type == ProactiveSuggestionType.FINANCIAL_ACTION }
        assertNotNull(finSug)
        assertTrue(finSug!!.title.contains("108%"))
    }

    @Test
    fun weeklyProfileDigestNotificationsAndScheduleWindowsWorkCorrectly() {
        val profile = SecretaryProfile(
            secretaryName = "Clara",
            currencySymbol = "Rs.",
            dailyStepGoal = 8000,
            dailySocialLimitMinutes = 60
        )
        val baseSnapshot = ExecutiveSnapshot(
            todaySpend = 1200.0,
            avgDailySpend7d = 2100.0,
            dailyBudgetAllowance = 2000.0,
            remainingSafeDailyCap = 1400.0,
            budgetUsedPercent = 92.0,
            tobaccoAlcohol30d = 3500.0,
            todaySteps = 4200L,
            avgSteps7d = 5100L,
            stepStreakDays = 2,
            unreadEmailsCount = 3,
            urgentEmailsCount = 1,
            activeWhatsAppChatsCount = 2,
            overdueTasksCount = 1,
            hygieneReport = FinancialHygieneReport(uniqueDebitRows = 120),
            topCategories30d = listOf(CategorySpend("Food & Dining", 18000.0, 22, 34.0)),
            healthVitals = HealthVitalsSummary(lastNightSleepMinutes = 400, avgSleepMinutes7d = 410),
            digitalHabits = DigitalHabitsSummary(
                hasUsagePermission = true,
                todayTotalMinutes = 140,
                todaySocialMinutes = 85,
                avgDailySocialMinutes7d = 78,
                totalLateNightMinutes7d = 65,
                focusScorePct = 61,
                topApps7d = listOf(
                    AppUsageAggregate("com.google.android.youtube", "YouTube", AppHabitCategory.SOCIAL_VIDEO, 310, 42, 45)
                ),
                topTopics = listOf(DomainTopicCount("Finance & Investing", 14))
            ),
            recentWorkDocs = listOf(
                WorkDocumentSummary("d1", "Orion Cloud Costing", "google_sheet"),
                WorkDocumentSummary("d2", "Orion Cloud Proposal", "google_doc")
            )
        )

        val weekly = ChiefOfStaffAutopilotEngine.synthesizeWeeklyProfile(
            snapshot = baseSnapshot,
            profile = profile,
            today = LocalDate.of(2026, 12, 23),
            nowMillis = nowMs
        )

        assertEquals("Week of 2026-12-17 – 2026-12-23", weekly.weekLabel)
        assertTrue(weekly.hasContent)
        assertTrue(weekly.topActiveWorkThemes.first().contains("Orion Cloud"))
        assertTrue(weekly.workPatterns.any { it.contains("Orion Cloud") })
        assertTrue(weekly.financialPatterns.any { it.contains("Food & Dining") })
        assertTrue(weekly.personalHabitPatterns.any { it.contains("61%") })
        assertTrue(weekly.recommendedFocusRules.any { it.contains("60m/day") })
        assertTrue(weekly.memorySummaryLine.startsWith("Weekly Review (2026-12-23):"))

        val (mTitle, mBody) = ChiefOfStaffAutopilotEngine.buildMorningDigestNotification(baseSnapshot, profile)
        assertTrue(mTitle.contains("Morning Executive Digest"))
        assertTrue(mBody.contains("3 unread emails"))

        val (eTitle, eBody) = ChiefOfStaffAutopilotEngine.buildEveningWindDownNotification(baseSnapshot, profile)
        assertTrue(eTitle.contains("Evening Wind-Down"))
        assertTrue(eBody.contains("4200/8000 steps"))
        assertTrue(eBody.contains("Focus 61%"))

        // Time window checks
        assertFalse(isMorningDigestWindow(LocalTime.of(7, 0)))
        assertTrue(isMorningDigestWindow(LocalTime.of(8, 15)))
        assertFalse(isMorningDigestWindow(LocalTime.of(12, 0)))

        assertFalse(isEveningWindDownWindow(LocalTime.of(19, 30)))
        assertTrue(isEveningWindDownWindow(LocalTime.of(20, 45)))
        assertFalse(isEveningWindDownWindow(LocalTime.of(22, 0)))
    }

    @Test
    fun advisorToolChiefOfStaffBriefEnforcesCloudPrivacyControls() {
        val recentMs = nowMs - 1_000_000L
        val suggestions = ChiefOfStaffAutopilotEngine.detectProactiveSuggestions(
            workDocuments = listOf(
                WorkDocumentSummary("d1", "Atlas Bridge Proposal", "google_doc", lastModifiedIso = "2026-12-23"),
                WorkDocumentSummary("d2", "Atlas Bridge Costing", "google_sheet", lastModifiedIso = "2026-12-23")
            ),
            workProjects = emptyList(),
            emailAlerts = listOf(
                EmailAlertItem(
                    id = "e1",
                    packageName = "imap",
                    appLabel = "Company Email (IMAP)",
                    sender = "Client A <client@example.com>",
                    subject = "Contract Approval",
                    snippet = "Please confirm the pricing schedule",
                    receivedAtMillis = recentMs,
                    isUrgent = true
                )
            ),
            whatsappMessages = listOf(
                WhatsAppMessageItem(
                    id = "w1",
                    chatTitle = "Partner Desk",
                    sender = "Taylor",
                    messageText = "Waiting for the revised schedule",
                    timestampMillis = recentMs
                )
            ),
            pendingTasks = emptyList(),
            digitalHabits = DigitalHabitsSummary(
                hasUsagePermission = true,
                todayTotalMinutes = 160,
                todaySocialMinutes = 110,
                todayLateNightMinutes = 35,
                focusScorePct = 48
            ),
            healthVitals = HealthVitalsSummary(),
            workPortfolio = WorkPortfolioSummary(),
            budgetUsedPercent = 50.0,
            todaySpend = 600.0,
            dailyBudgetAllowance = 2000.0,
            uncategorizedRecentCount = 0,
            investableSurplus = 0.0,
            openIpoLabel = "",
            profile = SecretaryProfile(dailySocialLimitMinutes = 60),
            nowMillis = nowMs
        )
        val snapshotWithAutopilot = ExecutiveSnapshot(
            proactiveSuggestions = suggestions,
            unreadEmailsCount = 1,
            activeWhatsAppChatsCount = 1,
            digitalHabits = DigitalHabitsSummary(
                hasUsagePermission = true,
                todayTotalMinutes = 160,
                todaySocialMinutes = 110,
                avgDailySocialMinutes7d = 95,
                focusScorePct = 48
            )
        ).let { base ->
            base.copy(
                weeklyExecutiveProfile = ChiefOfStaffAutopilotEngine.synthesizeWeeklyProfile(
                    snapshot = base,
                    profile = SecretaryProfile(dailySocialLimitMinutes = 60),
                    today = LocalDate.of(2026, 12, 23),
                    nowMillis = nowMs
                )
            )
        }

        // Local Gemma sees all 4 domains (DRIVE, EMAIL, WHATSAPP, HABITS) + personal habit patterns
        val localBox = AdvisorToolBox(
            snapshot = snapshotWithAutopilot,
            profile = SecretaryProfile(
                allowCloudReadEmail = false,
                allowCloudReadWhatsApp = false,
                allowCloudReadDigitalHabits = false
            ),
            transactions = emptyList(),
            isCloudRequest = false
        )
        val localResult = json.parseToJsonElement(
            localBox.executeTool(AdvisorToolBox.TOOL_GET_CHIEF_OF_STAFF_BRIEF, "{}")
        ).jsonObject
        val localTitles = localResult["proactive_suggestions"]!!.jsonArray.map {
            it.jsonObject["title"]!!.jsonPrimitive.content
        }
        assertTrue(localTitles.any { it.contains("Atlas Bridge") })
        assertTrue(localTitles.any { it.contains("Contract Approval") })
        assertTrue(localTitles.any { it.contains("Partner Desk") })
        assertTrue(localResult.containsKey("personal_habit_patterns"))

        // Cloud AI with privacy toggles OFF only sees DRIVE suggestions and omits email/WA/habits
        val cloudBox = AdvisorToolBox(
            snapshot = snapshotWithAutopilot,
            profile = SecretaryProfile(
                allowCloudReadEmail = false,
                allowCloudReadWhatsApp = false,
                allowCloudReadDigitalHabits = false
            ),
            transactions = emptyList(),
            isCloudRequest = true
        )
        val cloudResult = json.parseToJsonElement(
            cloudBox.executeTool(AdvisorToolBox.TOOL_GET_CHIEF_OF_STAFF_BRIEF, "{}")
        ).jsonObject
        val cloudTitles = cloudResult["proactive_suggestions"]!!.jsonArray.map {
            it.jsonObject["title"]!!.jsonPrimitive.content
        }
        assertTrue(cloudTitles.any { it.contains("Atlas Bridge") })
        assertFalse(cloudTitles.any { it.contains("Contract Approval") })
        assertFalse(cloudTitles.any { it.contains("Partner Desk") })
        assertFalse(cloudTitles.any { it.contains("Sleep") || it.contains("Social Scroll") })
        assertFalse(cloudResult.containsKey("personal_habit_patterns"))
        assertTrue(cloudResult["habits_privacy_blocked"]!!.jsonPrimitive.boolean)
    }
}
