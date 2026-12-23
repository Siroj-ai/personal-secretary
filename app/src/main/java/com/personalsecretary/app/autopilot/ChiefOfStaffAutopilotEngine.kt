package com.personalsecretary.app.autopilot

import com.personalsecretary.app.data.AppHabitCategory
import com.personalsecretary.app.data.DigitalHabitsSummary
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.HealthVitalsSummary
import com.personalsecretary.app.data.ProactiveSuggestion
import com.personalsecretary.app.data.ProactiveSuggestionType
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryTask
import com.personalsecretary.app.data.WeeklyExecutiveProfile
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkPortfolioSummary
import com.personalsecretary.app.data.WorkProject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure-Kotlin Proactive Chief-of-Staff Autopilot Engine (Phase 4).
 *
 * Cross-correlates Google Drive Docs/Sheets, company IMAP + notification emails, WhatsApp chats,
 * Day Book finances, Watch health vitals, and Digital Habits locally on-device to:
 *  1. Surface concrete 1-tap proactive suggestions (untracked Drive projects, open email/WhatsApp
 *     follow-ups, cross-domain personal resets, and money levers).
 *  2. Synthesize a Living Weekly Executive Profile capturing recurring work, financial, and
 *     personal habit patterns that can be saved into Clara's standing memory.
 *  3. Compose concise Morning Executive Digest and Evening Wind-Down notifications.
 */
object ChiefOfStaffAutopilotEngine {

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE

    private val ignoredPersonalFileKeywords = listOf(
        "day book", "daybook", "work projects", "personal budget", "password", "resume", "cv ",
        "untitled document", "untitled spreadsheet", "untitled presentation", "untitled form", "untitled"
    )

    private val preservedShortAcronyms = setOf(
        "AI", "HR", "IT", "US", "UK", "EU", "UN", "NP", "Q1", "Q2", "Q3", "Q4", "II", "IV", "BOQ", "KPI", "ROI", "API"
    )

    private val docVersionSuffixRegex = Regex(
        """\b(?:revised|final|draft|copy|updated|new|old|backup|overland|itinerary|costing|proposal|quote|quotation|sheet|doc|notes|plan|budget|v\d+|rev\d+)\b""",
        RegexOption.IGNORE_CASE
    )

    private val workDocSignalKeywords = listOf(
        "itinerary", "costing", "proposal", "quote", "quotation", "invoice", "client",
        "project", "tour", "party", "pax", "boq", "contract", "budget", "daily entry", "sales"
    )

    private val followUpSignalKeywords = listOf(
        "working on it", "will send", "send you soon", "get back to you", "please confirm",
        "please review", "please send", "please share", "please advise", "waiting for",
        "let me know", "follow up", "follow-up", "deadline", "urgent", "asap",
        "quotation", "quote", "invoice", "payment due", "approval", "by tomorrow", "need clarification"
    )

    private val automatedNoiseSenderKeywords = listOf(
        "noreply", "no-reply", "donotreply", "newsletter", "notifications@github.com",
        "mailer-daemon", "postmaster", "robot", "digest", "marketing", "promo"
    )

    fun normalizeDriveThemeName(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(Regex("""^\s*copy\s+of\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\|.*$"""), "") // drop trailing "| Section Subtitle..." suffix
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(docVersionSuffixRegex, " ")
            .replace(Regex("""[_/\-]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        if (cleaned.length < 3) return ""
        return cleaned.split(" ").joinToString(" ") { word ->
            val upper = word.uppercase(Locale.US)
            if (word.all { it.isDigit() } || upper in preservedShortAcronyms) {
                upper
            } else {
                word.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
            }
        }.take(48)
    }

    fun detectProactiveSuggestions(
        workDocuments: List<WorkDocumentSummary>,
        workProjects: List<WorkProject>,
        emailAlerts: List<EmailAlertItem>,
        whatsappMessages: List<WhatsAppMessageItem>,
        pendingTasks: List<SecretaryTask>,
        digitalHabits: DigitalHabitsSummary,
        healthVitals: HealthVitalsSummary,
        workPortfolio: WorkPortfolioSummary,
        budgetUsedPercent: Double,
        todaySpend: Double,
        dailyBudgetAllowance: Double,
        uncategorizedRecentCount: Int,
        investableSurplus: Double,
        openIpoLabel: String,
        profile: SecretaryProfile,
        dismissedIds: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<ProactiveSuggestion> {
        val out = mutableListOf<ProactiveSuggestion>()
        val existingProjectNames = workProjects.map { it.name.trim().lowercase(Locale.US) }
        val existingTaskCorpus = pendingTasks.joinToString(" ") { "${it.title} ${it.notes}" }.lowercase(Locale.US)

        // 1. Project Discovery from Google Drive Docs & Sheets
        val driveSuggestions = detectUntrackedDriveProjects(
            workDocuments = workDocuments,
            existingProjectNames = existingProjectNames,
            dismissedIds = dismissedIds
        )
        out += driveSuggestions.take(2)

        // 2. Follow-Up Radar from Company Email + WhatsApp (last 7 days)
        val sevenDaysAgo = nowMillis - 7L * 24L * 60L * 60L * 1000L
        val emailFollowUps = detectEmailFollowUps(
            emailAlerts = emailAlerts,
            existingTaskCorpus = existingTaskCorpus,
            dismissedIds = dismissedIds,
            sinceMillis = sevenDaysAgo
        )
        out += emailFollowUps.take(2)

        val waFollowUps = detectWhatsAppFollowUps(
            whatsappMessages = whatsappMessages,
            existingTaskCorpus = existingTaskCorpus,
            dismissedIds = dismissedIds,
            sinceMillis = sevenDaysAgo
        )
        out += waFollowUps.take(1)

        // 3. Cross-Domain Personal & Work Habit Reset
        val limit = profile.dailySocialLimitMinutes.coerceAtLeast(15)
        if (digitalHabits.hasAnyUsageData &&
            (digitalHabits.todaySocialMinutes > limit || digitalHabits.todayLateNightMinutes >= 25)
        ) {
            val id = "sug_habit_reset_${if (digitalHabits.todayLateNightMinutes >= 25) "latenight" else "social"}"
            if (id !in dismissedIds) {
                val topSocial = (digitalHabits.topAppsToday.ifEmpty { digitalHabits.topApps7d })
                    .filter { it.category == AppHabitCategory.SOCIAL_VIDEO }
                    .take(2)
                    .joinToString(" & ") { "${it.appLabel} (${ExecutiveAnalyticsEngine.formatDurationHoursMins(it.totalMinutes)})" }
                    .ifBlank { "social feeds" }
                val crossDetails = buildList {
                    if (digitalHabits.todaySocialMinutes > limit) {
                        add("Social/video hit ${ExecutiveAnalyticsEngine.formatDurationHoursMins(digitalHabits.todaySocialMinutes)} vs ${limit}m cap ($topSocial)")
                    }
                    if (digitalHabits.todayLateNightMinutes >= 25) {
                        add("${ExecutiveAnalyticsEngine.formatDurationHoursMins(digitalHabits.todayLateNightMinutes)} late-night scrolling (10 PM–4 AM)")
                    }
                    if (healthVitals.lastNightSleepMinutes in 1..389) {
                        add("sleep was only ${ExecutiveAnalyticsEngine.formatDurationHoursMins(healthVitals.lastNightSleepMinutes)}")
                    }
                    if (workPortfolio.totalPendingItems > 0) {
                        add("${workPortfolio.totalPendingItems} pending work deliverables waiting")
                    }
                }
                out += ProactiveSuggestion(
                    id = id,
                    type = ProactiveSuggestionType.HABIT_RESET,
                    title = if (digitalHabits.todayLateNightMinutes >= 25) {
                        "Protect Sleep & Morning Focus"
                    } else {
                        "Reclaim Focus Time From Social Scroll"
                    },
                    detail = crossDetails.joinToString(" · ") + ".",
                    sourceLabel = "Habits + Health/Work",
                    sourceDomain = "HABITS",
                    primaryActionLabel = "Coach Plan",
                    advisorPrompt = "Analyze my digital habits ($topSocial, late-night scrolling ${digitalHabits.todayLateNightMinutes}m), my watch sleep/steps, and my current work deliverables — give me a sharp reset plan for today and tonight.",
                    priorityScore = if (digitalHabits.todayLateNightMinutes >= 30) 86 else 74
                )
            }
        }

        // 4. Financial Action Lever (Budget Overrun / Uncategorized Cleanup / Open IPO)
        val cur = profile.currencySymbol
        val finId = when {
            budgetUsedPercent >= 100.0 -> "sug_fin_budget_over"
            uncategorizedRecentCount >= 3 -> "sug_fin_uncat"
            investableSurplus >= 2000.0 && openIpoLabel.isNotBlank() -> "sug_fin_ipo_${shortId(openIpoLabel)}"
            else -> null
        }
        if (finId != null && finId !in dismissedIds) {
            when {
                budgetUsedPercent >= 100.0 -> {
                    out += ProactiveSuggestion(
                        id = finId,
                        type = ProactiveSuggestionType.FINANCIAL_ACTION,
                        title = "Monthly Budget Exceeded (${budgetUsedPercent.toInt()}%)",
                        detail = "Today's spend is ${ExecutiveAnalyticsEngine.formatMoney(cur, todaySpend)} (daily cap ${ExecutiveAnalyticsEngine.formatMoney(cur, dailyBudgetAllowance)}). Switch to essentials-only days until month reset.",
                        sourceLabel = "Finances · Day Book",
                        sourceDomain = "FINANCE",
                        primaryActionLabel = "Recovery Plan",
                        advisorPrompt = "My monthly budget is at ${budgetUsedPercent.toInt()}%. Analyze my last 7 days of spending and build a strict essentials-only recovery plan for the rest of this month.",
                        priorityScore = 82
                    )
                }
                uncategorizedRecentCount >= 3 -> {
                    out += ProactiveSuggestion(
                        id = finId,
                        type = ProactiveSuggestionType.FINANCIAL_ACTION,
                        title = "Clarify $uncategorizedRecentCount Uncategorized Entries",
                        detail = "Labeling your recent uncategorized Day Book entries keeps your budget coaching and category analytics exact.",
                        sourceLabel = "Finances · Hygiene",
                        sourceDomain = "FINANCE",
                        primaryActionLabel = "Review Leaks",
                        advisorPrompt = "List my recent uncategorized transactions and highlight my top 3 spending leaks this month.",
                        priorityScore = 62
                    )
                }
                else -> {
                    out += ProactiveSuggestion(
                        id = finId,
                        type = ProactiveSuggestionType.FINANCIAL_ACTION,
                        title = "Investable Surplus Ready for $openIpoLabel",
                        detail = "You have ${ExecutiveAnalyticsEngine.formatMoney(cur, investableSurplus)} surplus after Credit Card and monthly buffer.",
                        sourceLabel = "Finances · NEPSE Radar",
                        sourceDomain = "FINANCE",
                        primaryActionLabel = "Allocation Advice",
                        advisorPrompt = "I have ${ExecutiveAnalyticsEngine.formatMoney(cur, investableSurplus)} investable surplus and $openIpoLabel is open. Suggest a disciplined allocation plan.",
                        priorityScore = 68
                    )
                }
            }
        }

        return out
            .distinctBy { it.id }
            .sortedByDescending { it.priorityScore }
            .take(5)
    }

    private fun detectUntrackedDriveProjects(
        workDocuments: List<WorkDocumentSummary>,
        existingProjectNames: List<String>,
        dismissedIds: Set<String>
    ): List<ProactiveSuggestion> {
        if (workDocuments.isEmpty()) return emptyList()

        data class ThemeCluster(
            val displayName: String,
            val normKey: String,
            val docs: MutableList<WorkDocumentSummary> = mutableListOf()
        )

        val clusters = LinkedHashMap<String, ThemeCluster>()
        for (doc in workDocuments) {
            val lowerTitle = doc.title.lowercase(Locale.US)
            if (ignoredPersonalFileKeywords.any { lowerTitle.contains(it) }) continue
            val theme = normalizeDriveThemeName(doc.title)
            if (theme.length < 4) continue
            // Merge clusters that share the first 2 meaningful words (e.g. "Alpine Trek 2027" + "Alpine Trek")
            val words = theme.lowercase(Locale.US).split(" ").filter { it.length >= 2 }
            if (words.isEmpty()) continue
            val clusterKey = words.take(2).joinToString(" ")
            val existingCluster = clusters[clusterKey]
            if (existingCluster != null) {
                existingCluster.docs += doc
            } else {
                clusters[clusterKey] = ThemeCluster(
                    displayName = theme,
                    normKey = clusterKey,
                    docs = mutableListOf(doc)
                )
            }
        }

        val suggestions = mutableListOf<ProactiveSuggestion>()
        for (cluster in clusters.values) {
            val alreadyTracked = existingProjectNames.any { existing ->
                existing.contains(cluster.normKey, ignoreCase = true) ||
                    cluster.displayName.lowercase(Locale.US).contains(existing)
            }
            if (alreadyTracked) continue

            val hasWorkSignal = cluster.docs.any { d ->
                val txt = "${d.title} ${d.snippet}".lowercase(Locale.US)
                workDocSignalKeywords.any { txt.contains(it) }
            }
            // Promote multi-file clusters OR single high-signal work costing/itinerary/proposal files
            if (cluster.docs.size < 2 && !hasWorkSignal) continue

            val bestName = cluster.docs
                .map { normalizeDriveThemeName(it.title) }
                .maxByOrNull { it.length }
                .orEmpty()
                .ifBlank { cluster.displayName }

            val id = "sug_proj_${shortId(cluster.normKey)}"
            if (id in dismissedIds) continue

            val latestDoc = cluster.docs.maxByOrNull { it.lastModifiedIso } ?: cluster.docs.first()
            val fileList = cluster.docs.take(3).joinToString(", ") { it.title }
            val countLabel = "${cluster.docs.size} Drive file${if (cluster.docs.size == 1) "" else "s"}"
            suggestions += ProactiveSuggestion(
                id = id,
                type = ProactiveSuggestionType.TRACK_WORK_PROJECT,
                title = "Track '$bestName' in Work Projects",
                detail = "Detected $countLabel edited recently (latest ${latestDoc.lastModifiedIso.ifBlank { "recently" }}): $fileList. Track revenue, direct cost, margin & pending deliverables.",
                sourceLabel = "Google Drive · $countLabel",
                sourceDomain = "DRIVE",
                primaryActionLabel = "Track Project",
                proposedProjectName = bestName,
                proposedProjectUrl = latestDoc.url,
                proposedProjectNotes = "Auto-discovered from Google Drive: $fileList",
                advisorPrompt = "Review my Google Drive files for '$bestName' and summarize key deliverables, costing numbers, and open items.",
                priorityScore = (70 + (cluster.docs.size * 6)).coerceAtMost(95)
            )
        }
        return suggestions.sortedByDescending { it.priorityScore }
    }

    private fun detectEmailFollowUps(
        emailAlerts: List<EmailAlertItem>,
        existingTaskCorpus: String,
        dismissedIds: Set<String>,
        sinceMillis: Long
    ): List<ProactiveSuggestion> {
        val out = mutableListOf<ProactiveSuggestion>()
        val seenSubjects = HashSet<String>()

        for (mail in emailAlerts.sortedByDescending { it.receivedAtMillis }) {
            if (mail.receivedAtMillis < sinceMillis) continue
            val senderLower = mail.sender.lowercase(Locale.US)
            if (automatedNoiseSenderKeywords.any { senderLower.contains(it) }) continue

            val cleanSubj = mail.subject
                .replace(Regex("""^(?:re|fwd|fw)\s*:\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (cleanSubj.length < 4) continue
            val subjKey = cleanSubj.lowercase(Locale.US).take(40)
            if (subjKey in seenSubjects) continue

            val combinedLower = "${mail.subject} ${mail.snippet}".lowercase(Locale.US)
            val matchedSignal = followUpSignalKeywords.firstOrNull { combinedLower.contains(it) }
            if (matchedSignal == null && !mail.isUrgent) continue
            if (existingTaskCorpus.contains(subjKey.take(22))) continue

            val id = "sug_email_${shortId(subjKey)}"
            if (id in dismissedIds) continue
            seenSubjects += subjKey

            val senderShort = mail.sender.substringBefore('<').trim().ifBlank { mail.sender }.take(34)
            val reason = if (mail.isUrgent) "Flagged urgent" else "Detected '$matchedSignal'"
            out += ProactiveSuggestion(
                id = id,
                type = ProactiveSuggestionType.FOLLOW_UP_REMINDER,
                title = "Follow Up: ${cleanSubj.take(52)}",
                detail = "$reason in email from $senderShort (${mail.appLabel}): \"${mail.snippet.take(120)}\"",
                sourceLabel = mail.appLabel,
                sourceDomain = "EMAIL",
                primaryActionLabel = "Set Follow-Up",
                proposedTaskTitle = "Follow up with $senderShort: ${cleanSubj.take(48)}",
                proposedTaskNotes = "From ${mail.sender}\n${mail.snippet.take(260)}",
                proposedTaskDueHoursFromNow = if (mail.isUrgent) 4 else 20,
                advisorPrompt = "Review the email thread '${cleanSubj}' from ${senderShort} and draft a concise, professional follow-up reply.",
                priorityScore = if (mail.isUrgent) 92 else 78
            )
        }
        return out
    }

    private fun detectWhatsAppFollowUps(
        whatsappMessages: List<WhatsAppMessageItem>,
        existingTaskCorpus: String,
        dismissedIds: Set<String>,
        sinceMillis: Long
    ): List<ProactiveSuggestion> {
        val out = mutableListOf<ProactiveSuggestion>()
        val seenChats = HashSet<String>()

        for (msg in whatsappMessages.sortedByDescending { it.timestampMillis }) {
            if (msg.timestampMillis < sinceMillis) continue
            val chatKey = msg.chatTitle.trim().lowercase(Locale.US)
            if (chatKey.isEmpty() || chatKey in seenChats) continue
            val lower = msg.messageText.lowercase(Locale.US)
            val matchedSignal = followUpSignalKeywords.firstOrNull { lower.contains(it) } ?: continue
            if (existingTaskCorpus.contains(chatKey.take(20))) continue

            val id = "sug_wa_${shortId("$chatKey|${msg.messageText.take(32)}")}"
            if (id in dismissedIds) continue
            seenChats += chatKey

            out += ProactiveSuggestion(
                id = id,
                type = ProactiveSuggestionType.FOLLOW_UP_REMINDER,
                title = "WhatsApp Follow-Up: ${msg.chatTitle.take(36)}",
                detail = "${msg.sender}: \"${msg.messageText.take(120)}\" (detected '$matchedSignal').",
                sourceLabel = "WhatsApp",
                sourceDomain = "WHATSAPP",
                primaryActionLabel = "Set Follow-Up",
                proposedTaskTitle = "Reply on WhatsApp (${msg.chatTitle.take(28)}): ${msg.messageText.take(36)}",
                proposedTaskNotes = "WhatsApp from ${msg.sender}: ${msg.messageText.take(260)}",
                proposedTaskDueHoursFromNow = 6,
                advisorPrompt = "Check my recent WhatsApp messages with '${msg.chatTitle}' and suggest what I should reply or do next.",
                priorityScore = 76
            )
        }
        return out
    }

    fun synthesizeWeeklyProfile(
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile,
        today: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis()
    ): WeeklyExecutiveProfile {
        val cur = profile.currencySymbol
        val weekStart = today.minusDays(6).format(isoFmt)
        val weekEnd = today.format(isoFmt)
        val weekLabel = "Week of $weekStart – $weekEnd"

        val workThemes = snapshot.recentWorkDocs
            .mapNotNull { d ->
                val low = d.title.lowercase(Locale.US)
                if (ignoredPersonalFileKeywords.any { low.contains(it) }) null
                else normalizeDriveThemeName(d.title).takeIf { it.length >= 4 }
            }
            .groupingBy { it.lowercase(Locale.US).split(" ").take(2).joinToString(" ") }
            .fold(Pair("", 0)) { acc, name ->
                val best = if (name.length > acc.first.length) name else acc.first
                best to (acc.second + 1)
            }
            .values
            .sortedByDescending { it.second }
            .take(4)
            .map { (name, cnt) -> if (cnt > 1) "$name ($cnt files)" else name }

        val workPatterns = buildList {
            val wp = snapshot.workPortfolio
            if (wp.totalProjects > 0) {
                add("Portfolio: ${wp.activeCount} active & ${wp.upcomingCount} upcoming projects (${ExecutiveAnalyticsEngine.formatSignedMoney(cur, wp.totalProfit)} net profit, ${String.format(Locale.US, "%.1f%%", wp.overallMarginPct)} margin, ${wp.totalPendingItems} pending deliverables).")
            } else if (workThemes.isNotEmpty()) {
                add("Active Google Drive work revolves around ${workThemes.take(3).joinToString(", ")} — add these to Work Projects to track margins & deadlines.")
            }
            if (snapshot.unreadEmailsCount > 0 || snapshot.activeWhatsAppChatsCount > 0) {
                add("Comms load: ${snapshot.unreadEmailsCount} unread emails (${snapshot.urgentEmailsCount} urgent) and ${snapshot.activeWhatsAppChatsCount} active WhatsApp threads.")
            }
            if (snapshot.overdueTasksCount > 0) {
                add("${snapshot.overdueTasksCount} overdue desk task${if (snapshot.overdueTasksCount == 1) "" else "s"} need clearing or rescheduling.")
            }
        }

        val financialPatterns = buildList {
            if (snapshot.hygieneReport.uniqueDebitRows > 0) {
                add("7-day spending averages ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.avgDailySpend7d)}/day vs ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.dailyBudgetAllowance)}/day cap (${snapshot.budgetUsedPercent.toInt()}% of monthly budget used).")
                snapshot.topCategories30d.firstOrNull()?.let { top ->
                    add("Top 30-day spend driver: ${top.category} at ${ExecutiveAnalyticsEngine.formatMoney(cur, top.amount)} (${top.sharePercent}%).")
                }
                if (snapshot.tobaccoAlcohol30d > 0.0) {
                    add("Discretionary habit lever: Tobacco & Alcohol totaled ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.tobaccoAlcohol30d)} in 30 days.")
                }
            }
        }

        val personalPatterns = buildList {
            if (snapshot.avgSteps7d > 0L || snapshot.todaySteps > 0L) {
                add("Movement: 7-day average ${snapshot.avgSteps7d} steps/day vs ${profile.dailyStepGoal} goal (today ${snapshot.todaySteps}, streak ${snapshot.stepStreakDays}d).")
            }
            if (snapshot.healthVitals.avgSleepMinutes7d > 0) {
                add("Sleep recovery: 7-day average ${ExecutiveAnalyticsEngine.formatDurationHoursMins(snapshot.healthVitals.avgSleepMinutes7d)}.")
            }
            val dh = snapshot.digitalHabits
            if (dh.hasAnyUsageData) {
                val topApp = dh.topApps7d.firstOrNull()?.let { " (top app: ${it.appLabel} ${ExecutiveAnalyticsEngine.formatDurationHoursMins(it.totalMinutes)}/7d)" }.orEmpty()
                add("Digital focus: ${dh.focusScorePct}% score · 7d social avg ${ExecutiveAnalyticsEngine.formatDurationHoursMins(dh.avgDailySocialMinutes7d)}/day vs ${profile.dailySocialLimitMinutes}m cap$topApp.")
                if (dh.totalLateNightMinutes7d >= 30) {
                    add("Late-night screen time (10 PM–4 AM): ${ExecutiveAnalyticsEngine.formatDurationHoursMins(dh.totalLateNightMinutes7d)} over the last 7 days.")
                }
            }
            if (dh.topTopics.isNotEmpty()) {
                add("Top browsing & watch interests: ${dh.topTopics.take(4).joinToString(", ") { it.label }}.")
            }
        }

        val rules = buildList {
            if (snapshot.budgetUsedPercent >= 85.0) {
                add("Hold daily discretionary spend under ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.remainingSafeDailyCap.coerceAtLeast(0.0))}/day until month reset.")
            }
            if (snapshot.digitalHabits.avgDailySocialMinutes7d > profile.dailySocialLimitMinutes) {
                add("Cap social/video feeds under ${profile.dailySocialLimitMinutes}m/day and stop scrolling by 10:15 PM.")
            }
            if (snapshot.avgSteps7d in 1L until (profile.dailyStepGoal * 80L / 100L)) {
                add("Schedule one 25-minute brisk walk daily to close your ${profile.dailyStepGoal}-step gap.")
            }
            if (workThemes.isNotEmpty() && snapshot.workPortfolio.totalProjects == 0) {
                add("Track top active Drive engagements (${workThemes.first()}) in Work Projects with revenue & direct cost.")
            } else if (snapshot.urgentEmailsCount > 0 || snapshot.overdueTasksCount > 0) {
                add("Clear urgent emails and overdue tasks in the first 45 minutes of the workday before opening feeds.")
            }
            if (isEmpty()) {
                add("Keep daily budget under ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.dailyBudgetAllowance)}/day, hit ${profile.dailyStepGoal} steps, and review Work Projects each morning.")
            }
        }.take(4)

        val headline = when {
            snapshot.budgetUsedPercent >= 100.0 && snapshot.urgentEmailsCount > 0 ->
                "High-priority week: budget is at ${snapshot.budgetUsedPercent.toInt()}% alongside ${snapshot.urgentEmailsCount} urgent email${if (snapshot.urgentEmailsCount == 1) "" else "s"} — tighten spending and clear client follow-ups first."
            workThemes.isNotEmpty() && snapshot.digitalHabits.hasAnyUsageData ->
                "Active work centers on ${workThemes.first()} with a ${snapshot.digitalHabits.focusScorePct}% focus score and ${snapshot.budgetUsedPercent.toInt()}% monthly budget used."
            workThemes.isNotEmpty() ->
                "Active Google Drive work centers on ${workThemes.take(2).joinToString(" & ")} (${snapshot.unreadEmailsCount} unread emails · ${snapshot.budgetUsedPercent.toInt()}% monthly budget used)."
            snapshot.digitalHabits.hasAnyUsageData ->
                "Focus score stands at ${snapshot.digitalHabits.focusScorePct}% with ${snapshot.avgSteps7d} avg daily steps and ${snapshot.budgetUsedPercent.toInt()}% monthly budget used."
            else ->
                "Executive baseline active: ${snapshot.unreadEmailsCount} unread emails, ${snapshot.todaySteps}/${profile.dailyStepGoal} steps, and ${snapshot.budgetUsedPercent.toInt()}% monthly budget used."
        }

        val memorySummaryLine = buildString {
            append("Weekly Review ($weekEnd): ")
            if (workThemes.isNotEmpty()) append("Active work=${workThemes.take(2).joinToString(", ")}; ")
            if (snapshot.budgetUsedPercent > 0.0) append("Budget=${snapshot.budgetUsedPercent.toInt()}%; ")
            if (snapshot.digitalHabits.hasAnyUsageData) append("Focus=${snapshot.digitalHabits.focusScorePct}% (Social 7d avg ${snapshot.digitalHabits.avgDailySocialMinutes7d}m); ")
            append("Top rule: ${rules.first()}")
        }.take(320)

        return WeeklyExecutiveProfile(
            weekLabel = weekLabel,
            generatedAtMillis = nowMillis,
            headline = headline,
            workPatterns = workPatterns,
            financialPatterns = financialPatterns,
            personalHabitPatterns = personalPatterns,
            recommendedFocusRules = rules,
            topActiveWorkThemes = workThemes,
            memorySummaryLine = memorySummaryLine
        )
    }

    fun buildMorningDigestNotification(
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile
    ): Pair<String, String> {
        val cur = profile.currencySymbol
        val topSuggestion = snapshot.proactiveSuggestions.firstOrNull()
        val body = buildString {
            append("Safe daily cap ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.dailyBudgetAllowance)} · ")
            append("${snapshot.todayEvents.size} events, ${snapshot.pendingTasks.size} open tasks")
            if (snapshot.unreadEmailsCount > 0) {
                append(", ${snapshot.unreadEmailsCount} unread email${if (snapshot.unreadEmailsCount == 1) "" else "s"}")
            }
            if (snapshot.workPortfolio.activeCount > 0) {
                append(" · ${snapshot.workPortfolio.activeCount} active project${if (snapshot.workPortfolio.activeCount == 1) "" else "s"}")
            }
            if (topSuggestion != null) {
                append(". Top action: ${topSuggestion.title}.")
            } else {
                append(". Goal: ${profile.dailyStepGoal} steps & social under ${profile.dailySocialLimitMinutes}m.")
            }
        }
        return "${profile.secretaryName} · Morning Executive Digest" to body
    }

    fun buildEveningWindDownNotification(
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile
    ): Pair<String, String> {
        val cur = profile.currencySymbol
        val dh = snapshot.digitalHabits
        val body = buildString {
            append("Today: spent ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.todaySpend)}")
            append(" · ${snapshot.todaySteps}/${profile.dailyStepGoal} steps")
            if (dh.hasAnyUsageData) {
                append(" · Social ${ExecutiveAnalyticsEngine.formatDurationHoursMins(dh.todaySocialMinutes)}/${profile.dailySocialLimitMinutes}m (Focus ${dh.focusScorePct}%)")
            }
            val nextFollowUp = snapshot.proactiveSuggestions.firstOrNull {
                it.type == ProactiveSuggestionType.FOLLOW_UP_REMINDER || it.type == ProactiveSuggestionType.TRACK_WORK_PROJECT
            }
            if (nextFollowUp != null) {
                append(". Tomorrow's #1: ${nextFollowUp.title}.")
            } else {
                append(". Wind down screens by 10:15 PM for sharp recovery.")
            }
        }
        return "${profile.secretaryName} · Evening Wind-Down Check" to body
    }

    private fun shortId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
