package com.personalsecretary.app.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class AccountType {
    DEBIT,
    CREDIT
}

@Serializable
data class TransactionSplitItem(
    val label: String = "",
    val category: String = "Other",
    val amount: Double = 0.0
)

@Serializable
data class TransactionRecord(
    val id: String,
    val accountType: AccountType,
    val dateIso: String,
    val rawDate: String,
    val description: String,
    val normalizedDescription: String,
    val debit: Double,
    val credit: Double,
    val balance: Double,
    val category: String,
    val autoCategorized: Boolean = false,
    val isBalanceAnomaly: Boolean = false,
    val balanceDiff: Double = 0.0,
    val splits: List<TransactionSplitItem> = emptyList()
) {
    val hasSplits: Boolean
        get() = splits.isNotEmpty()

    fun fingerprintKey(): String =
        "${accountType.name}|$dateIso|${Math.round(debit * 100.0)}|${Math.round(credit * 100.0)}|${Math.round(balance * 100.0)}"

    fun matchesCategory(targetCategory: String): Boolean =
        category.equals(targetCategory, ignoreCase = true) ||
            splits.any { it.category.equals(targetCategory, ignoreCase = true) }

    fun effectiveDebitParts(): List<TransactionSplitItem> {
        if (debit <= 0.0) return emptyList()
        val cleanSplits = splits.filter { it.amount > 0.0 }
        if (cleanSplits.isEmpty()) {
            return listOf(
                TransactionSplitItem(
                    label = normalizedDescription.ifBlank { description },
                    category = category.ifBlank { "Uncategorized" },
                    amount = debit
                )
            )
        }
        val allocated = cleanSplits.sumOf { it.amount }
        val remainder = DayBookParserAndHygiene.round2(debit - allocated)
        return if (remainder >= 0.01) {
            val remainderCategory = if (category.isBlank() || category.equals("Split", ignoreCase = true)) {
                cleanSplits
                    .groupBy { it.category.ifBlank { "Other" } }
                    .maxByOrNull { (_, items) -> items.sumOf { it.amount } }
                    ?.key ?: "Other"
            } else {
                category
            }
            cleanSplits + TransactionSplitItem(
                label = "${normalizedDescription.ifBlank { description }.ifBlank { "Bulk purchase" }} (remainder)",
                category = remainderCategory,
                amount = remainder
            )
        } else {
            cleanSplits
        }
    }
}

@Serializable
data class SsfSummary(
    val refundableAmount: Double = 0.0,
    val contributedMonths: Int = 0,
    val pensionAmount: Double = 0.0,
    val retirementAmount: Double = 0.0,
    val interestAmount: Double = 0.0,
    val accruedInterest: Double = 0.0,
    val loanAppliedPeriod: Int = 0,
    val duePrincipal: Double = 0.0,
    val accountInterest: Double = 0.0,
    val totalDueAmount: Double = 0.0,
    val netEquity: Double = 0.0,
    val netEquityWithAccrued: Double = 0.0,
    val interestSpread: Double = 0.0,
    val refErrorDetected: Boolean = false
)

@Serializable
data class EarningEntry(
    val monthLabel: String,
    val source: String,
    val amount: Double
)

@Serializable
data class AbbreviationRule(
    val abbreviation: String,
    val fullWord: String
)

@Serializable
data class BalanceAnomaly(
    val dateIso: String,
    val description: String,
    val expectedBalance: Double,
    val actualBalance: Double,
    val difference: Double
)

@Serializable
data class FinancialHygieneReport(
    val rawDebitRows: Int = 0,
    val uniqueDebitRows: Int = 0,
    val duplicatesRemoved: Int = 0,
    val autoCategorizedCount: Int = 0,
    val balanceAnomalies: List<BalanceAnomaly> = emptyList(),
    val ssfRefErrorFixedLocally: Boolean = false,
    val lastSyncedLabel: String = "Not synced yet"
)

@Serializable
enum class StepSource {
    HEALTH_CONNECT,
    HARDWARE_SENSOR,
    MANUAL
}

@Serializable
data class DailyStepRecord(
    val dateIso: String,
    val steps: Long,
    val source: StepSource,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class StepDerivedMetrics(
    val steps: Long,
    val distanceKm: Double,
    val caloriesKcal: Int,
    val activeMinutes: Int
) {
    companion object {
        fun fromSteps(steps: Long): StepDerivedMetrics {
            val safe = steps.coerceAtLeast(0L)
            val km = ((safe * 0.000762) * 100.0).roundToInt() / 100.0
            val kcal = (safe * 0.04).roundToInt()
            val mins = if (safe == 0L) 0 else maxOf(1, (safe / 95.0).roundToInt())
            return StepDerivedMetrics(
                steps = safe,
                distanceKm = km,
                caloriesKcal = kcal,
                activeMinutes = mins
            )
        }
    }
}

@Serializable
data class HealthVitalsSummary(
    val lastNightSleepMinutes: Int = 0,
    val avgSleepMinutes7d: Int = 0,
    val latestHeartRateBpm: Int? = null,
    val restingHeartRateBpm: Int? = null,
    val latestSpo2Percent: Double? = null,
    val workoutsThisWeek: Int = 0,
    val workoutMinutesThisWeek: Int = 0,
    val lastWorkoutTitle: String = "",
    val syncedAtMillis: Long = 0L
) {
    val hasAnyWatchData: Boolean
        get() = lastNightSleepMinutes > 0 ||
            avgSleepMinutes7d > 0 ||
            latestHeartRateBpm != null ||
            restingHeartRateBpm != null ||
            latestSpo2Percent != null ||
            workoutsThisWeek > 0
}

@Serializable
data class CalendarEventItem(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean = false,
    val location: String = "",
    val calendarName: String = ""
)

@Serializable
enum class TaskPriority(val label: String) {
    URGENT("Urgent"),
    HIGH("High"),
    NORMAL("Normal")
}

@Serializable
enum class TaskCategory(val label: String) {
    WORK("Work"),
    FINANCE("Finance"),
    HEALTH("Health"),
    PERSONAL("Personal")
}

@Serializable
enum class TaskRecurrence(val label: String) {
    NONE("One-time"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

@Serializable
data class SecretaryTask(
    val id: String,
    val title: String,
    val notes: String = "",
    val dueAtMillis: Long? = null,
    val priority: TaskPriority = TaskPriority.HIGH,
    val category: TaskCategory = TaskCategory.WORK,
    val recurrence: TaskRecurrence = TaskRecurrence.NONE,
    val isCompleted: Boolean = false,
    val reminderEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Serializable
enum class EmailAlertTag(val label: String) {
    BILL_FINANCE("Bill / Finance"),
    WORK_ACTION("Work Action"),
    MEETING_SCHEDULE("Meeting"),
    GENERAL("Inbox")
}

@Serializable
data class EmailAlertItem(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val sender: String,
    val subject: String,
    val snippet: String,
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val tag: EmailAlertTag = EmailAlertTag.GENERAL,
    val isUrgent: Boolean = false,
    val isRead: Boolean = false
)

@Serializable
data class NepalIpoItem(
    val id: String,
    val companyName: String,
    val stockSymbol: String,
    val sectorName: String,
    val shareType: String,
    val isGeneralPublic: Boolean,
    val pricePerUnit: Double,
    val minUnits: Int,
    val minInvestmentNpr: Double,
    val rating: String = "",
    val openingDateAd: String = "",
    val closingDateAd: String = "",
    val status: String = ""
)

@Serializable
data class NepseStockPick(
    val symbol: String,
    val companyName: String,
    val ltp: Double,
    val percentChange: Double,
    val turnoverNpr: Double,
    val transactions: Int,
    val volume: Int,
    val signalTag: String,
    val score: Double = 0.0
)

@Serializable
data class NepalMarketSnapshot(
    val openIpos: List<NepalIpoItem> = emptyList(),
    val upcomingIpos: List<NepalIpoItem> = emptyList(),
    val promisingStocks: List<NepseStockPick> = emptyList(),
    val marketAsOfLabel: String = "",
    val sourceLabel: String = "NepaliPaisa (NEPSE)",
    val syncedAtMillis: Long = 0L
) {
    val hasMarketData: Boolean
        get() = openIpos.isNotEmpty() || upcomingIpos.isNotEmpty() || promisingStocks.isNotEmpty()
}

@Serializable
enum class SecretaryVideoSlot(
    val slotKey: String,
    val title: String,
    val subtitle: String
) {
    IDLE("idle", "Idle / Ambient Loop", "Default calm presence inside the Digital Companion UI"),
    THINKING("thinking", "Thinking / Analyzing", "Plays while analyzing your data or running companion tools"),
    SPEAKING("speaking", "Speaking Live", "Plays in sync with spoken answers and executive briefings"),
    ALERT("alert", "Urgent Alert", "Plays when urgent emails, overdue tasks, or budget alerts are active"),
    GREETING("greeting", "Welcome Greeting", "One-shot wave & smile when you first open Digital Companion"),
    CELEBRATING("celebrating", "Celebrating Win", "One-shot celebration when tasks complete or goals are achieved")
}

@Serializable
enum class ChatRole {
    USER,
    ASSISTANT
}

@Serializable
data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val engineTag: String = "Deterministic Consultant",
    val tokensPerSec: Float? = null
)

@Serializable
data class SecretaryProfile(
    val userName: String = "Owner",
    val secretaryName: String = "Clara",
    val currencySymbol: String = "Rs.",
    val monthlySpendBudget: Double = 60000.0,
    val dailyStepGoal: Int = 8000,
    val financialGoals: String = "Control discretionary spending, maintain healthy cash runway, and track long-term savings vs. loans.",
    val healthGoals: String = "Hit my daily step goal consistently and maintain active hourly movement.",
    val customDossierNotes: String = "",
    val spreadsheetId: String = "",
    val appsScriptUrl: String = "",
    val autoSyncDayBook: Boolean = true,
    val ssfLoanAnnualRatePct: Double = 4.70,
    val ssfSavingsReturnRatePct: Double = 3.20,
    val ssfTargetMonths: Int = 24,
    val ssfPlannedLumpSum: Double = 0.0,
    val modelPath: String = "",
    val preferGpuBackend: Boolean = true,
    val autoLoadModelOnStart: Boolean = true,
    val advisorBrainMode: String = "AUTO",
    val geminiApiKey: String = "",
    val geminiModelName: String = "gemini-2.5-flash",
    val openAiBaseUrl: String = "https://openrouter.ai/api/v1",
    val openAiApiKey: String = "",
    val openAiModelName: String = "google/gemini-2.5-flash",
    val voiceBriefingEnabled: Boolean = false,
    val voiceEngineMode: String = "AUTO",
    val kokoroVoiceId: Int = 3,
    val googleVoiceName: String = "",
    val voiceSpeed: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val showVideoPresence: Boolean = true,
    val videoMuted: Boolean = true,
    val companionOverlayEnabled: Boolean = true,
    val companionGreenScreenEnabled: Boolean = true,
    val companionOverlayAnchorRight: Boolean = true,
    val companionOverlayScale: Float = 1.0f,
    val chromaKeyHex: String = "#00B140",
    val chromaKeySensitivity: Float = 0.28f,
    val chromaKeySmoothness: Float = 0.14f,
    val chromaKeyDespill: Float = 0.85f,
    val companionWardrobeMode: String = "auto",
    val githubRepo: String = "Siroj-ai/personal-secretary",
    val githubToken: String = "",
    val autoCheckUpdates: Boolean = true,
    val workWorkspaceUrl: String = "",
    val workDriveFolderId: String = "",
    val whatsappCaptureEnabled: Boolean = true,
    val whatsappIgnoredChats: String = "",
    val imapHost: String = "",
    val imapPort: Int = 993,
    val imapUsername: String = "",
    val imapPassword: String = "",
    val imapFolder: String = "INBOX",
    val allowCloudReadEmail: Boolean = true,
    val allowCloudReadWhatsApp: Boolean = true,
    val dailySocialLimitMinutes: Int = 90,
    val allowCloudReadDigitalHabits: Boolean = true,
    val autoSyncWorkAndImap: Boolean = true,
    val morningDigestEnabled: Boolean = true,
    val eveningWindDownEnabled: Boolean = true,
    val onePlusMusicSyncEnabled: Boolean = true,
    val allowCloudReadMusic: Boolean = true
)

@Serializable
enum class ProactiveSuggestionType(val label: String) {
    TRACK_WORK_PROJECT("Project Discovery"),
    FOLLOW_UP_REMINDER("Follow-Up Radar"),
    HABIT_RESET("Personal Reset"),
    FINANCIAL_ACTION("Money Lever")
}

@Serializable
data class ProactiveSuggestion(
    val id: String,
    val type: ProactiveSuggestionType,
    val title: String,
    val detail: String,
    val sourceLabel: String,
    val sourceDomain: String = "WORK", // "DRIVE", "EMAIL", "WHATSAPP", "HABITS", "FINANCE"
    val primaryActionLabel: String,
    val proposedProjectName: String = "",
    val proposedProjectUrl: String = "",
    val proposedProjectNotes: String = "",
    val proposedTaskTitle: String = "",
    val proposedTaskNotes: String = "",
    val proposedTaskDueHoursFromNow: Int = 18,
    val advisorPrompt: String = "",
    val priorityScore: Int = 50
)

@Serializable
data class WeeklyExecutiveProfile(
    val weekLabel: String = "",
    val generatedAtMillis: Long = 0L,
    val headline: String = "",
    val workPatterns: List<String> = emptyList(),
    val financialPatterns: List<String> = emptyList(),
    val personalHabitPatterns: List<String> = emptyList(),
    val recommendedFocusRules: List<String> = emptyList(),
    val topActiveWorkThemes: List<String> = emptyList(),
    val memorySummaryLine: String = ""
) {
    val hasContent: Boolean
        get() = headline.isNotBlank() || workPatterns.isNotEmpty() || personalHabitPatterns.isNotEmpty()
}

@Serializable
enum class AppHabitCategory(val label: String) {
    SOCIAL_VIDEO("Social & Video"),
    BROWSING("Browsing"),
    COMMUNICATION("Messaging"),
    WORK_PRODUCTIVITY("Work & Docs"),
    OTHER("Other")
}

@Serializable
data class AppUsageDailyRecord(
    val id: String,
    val dateIso: String,
    val packageName: String,
    val appLabel: String,
    val category: AppHabitCategory,
    val foregroundMinutes: Int = 0,
    val launchCount: Int = 0,
    val lateNightMinutes: Int = 0,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class DigitalActivityItem(
    val id: String,
    val source: String, // "CHROME_HISTORY", "YOUTUBE_HISTORY", "SHARED_LINK"
    val title: String,
    val url: String = "",
    val domainOrChannel: String = "",
    val topicTag: String = "General",
    val timestampMillis: Long = System.currentTimeMillis(),
    val notes: String = ""
)

data class AppUsageAggregate(
    val packageName: String,
    val appLabel: String,
    val category: AppHabitCategory,
    val totalMinutes: Int,
    val launchCount: Int,
    val lateNightMinutes: Int
)

data class DomainTopicCount(
    val label: String,
    val count: Int,
    val source: String = ""
)

data class DigitalHabitsSummary(
    val hasUsagePermission: Boolean = false,
    val todayTotalMinutes: Int = 0,
    val todaySocialMinutes: Int = 0,
    val todayWorkMinutes: Int = 0,
    val todayBrowsingMinutes: Int = 0,
    val todayCommunicationMinutes: Int = 0,
    val todayLateNightMinutes: Int = 0,
    val avgDailySocialMinutes7d: Int = 0,
    val avgDailyWorkMinutes7d: Int = 0,
    val totalLateNightMinutes7d: Int = 0,
    val focusScorePct: Int = 0,
    val topAppsToday: List<AppUsageAggregate> = emptyList(),
    val topApps7d: List<AppUsageAggregate> = emptyList(),
    val topDomainsOrChannels: List<DomainTopicCount> = emptyList(),
    val topTopics: List<DomainTopicCount> = emptyList(),
    val recentActivityItems: List<DigitalActivityItem> = emptyList(),
    val totalStoredActivityItems: Int = 0,
    val lastHabitsSyncLabel: String = "Not synced yet"
) {
    val hasAnyUsageData: Boolean
        get() = todayTotalMinutes > 0 || topApps7d.isNotEmpty()
}

@Serializable
data class WhatsAppMessageItem(
    val id: String,
    val chatTitle: String,
    val sender: String,
    val messageText: String,
    val timestampMillis: Long,
    val isGroup: Boolean = false,
    val source: String = "NOTIFICATION", // "NOTIFICATION" or "EXPORT_IMPORT"
    val isRead: Boolean = false
)

@Serializable
enum class WorkProjectStatus(val label: String) {
    UPCOMING("Upcoming"),
    ACTIVE("In Progress"),
    ON_HOLD("On Hold"),
    COMPLETED("Completed")
}

@Serializable
data class WorkProject(
    val id: String,
    val name: String,
    val clientOrOrg: String = "",
    val category: String = "Client Work",
    val status: WorkProjectStatus = WorkProjectStatus.ACTIVE,
    val completionPercent: Int = 0,
    val pendingItems: String = "",
    val estimatedRevenue: Double = 0.0,
    val directCost: Double = 0.0,
    val startDateIso: String = "",
    val dueDateIso: String = "",
    val linkedSheetOrDocUrl: String = "",
    val notes: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val netProfit: Double
        get() = DayBookParserAndHygiene.round2(estimatedRevenue - directCost)

    val marginPercent: Double
        get() = if (estimatedRevenue > 0.0) {
            DayBookParserAndHygiene.round2(((estimatedRevenue - directCost) / estimatedRevenue) * 100.0)
        } else {
            0.0
        }

    val pendingItemsList: List<String>
        get() = pendingItems
            .split('\n', ';')
            .map { it.trim().removePrefix("-").removePrefix("•").trim() }
            .filter { it.isNotEmpty() }

    val pendingCount: Int
        get() = pendingItemsList.size
}

@Serializable
data class WorkDocumentSummary(
    val id: String,
    val title: String,
    val mimeType: String = "google_doc", // "google_doc", "google_sheet", "pdf", "other"
    val url: String = "",
    val folderName: String = "",
    val lastModifiedIso: String = "",
    val snippet: String = "",
    val linkedProjectName: String = "",
    val syncedAtMillis: Long = System.currentTimeMillis()
)

data class WorkPortfolioSummary(
    val totalProjects: Int = 0,
    val activeCount: Int = 0,
    val upcomingCount: Int = 0,
    val completedCount: Int = 0,
    val onHoldCount: Int = 0,
    val totalPendingItems: Int = 0,
    val avgActiveCompletionPct: Int = 0,
    val totalRevenue: Double = 0.0,
    val totalCost: Double = 0.0,
    val totalProfit: Double = 0.0,
    val overallMarginPct: Double = 0.0,
    val activePipelineRevenue: Double = 0.0,
    val activePipelineProfit: Double = 0.0,
    val overdueProjectsCount: Int = 0,
    val highestMarginProjectName: String = "",
    val highestMarginPct: Double = 0.0,
    val recentWorkDocsCount: Int = 0,
    val lastWorkspaceSyncLabel: String = "Not synced yet"
)

data class MonthlyCashFlow(
    val monthKey: String,
    val income: Double,
    val expense: Double
) {
    val net: Double get() = income - expense
}

data class CategorySpend(
    val category: String,
    val amount: Double,
    val count: Int,
    val sharePercent: Double
)

enum class DailySpendStatus(val label: String) {
    NO_SPEND("Zero Spend"),
    UNDER_BUDGET("On Track"),
    WATCH("Watch Pace"),
    OVER_BUDGET("Over Cap")
}

data class DailyExpenseSummary(
    val dateIso: String,
    val dayShortLabel: String,
    val totalSpend: Double,
    val totalIncome: Double,
    val txCount: Int,
    val topCategory: String = "",
    val tobaccoAlcoholSpend: Double = 0.0,
    val uncategorizedCount: Int = 0,
    val status: DailySpendStatus = DailySpendStatus.NO_SPEND,
    val advice: String = "",
    val transactions: List<TransactionRecord> = emptyList()
)

enum class InsightSeverity {
    POSITIVE,
    INFO,
    CAUTION
}

enum class InsightDomain {
    FINANCIAL,
    PHYSICAL,
    SCHEDULE,
    WORK,
    EMAIL,
    HABITS,
    CROSS_DOMAIN
}

data class ExecutiveInsight(
    val id: String,
    val domain: InsightDomain,
    val severity: InsightSeverity,
    val title: String,
    val detail: String,
    val recommendation: String
)

data class SsfPayoffScenario(
    val label: String,
    val months: Int,
    val monthlyPayment: Double,
    val totalFutureInterest: Double,
    val totalCashOutlay: Double,
    val interestSavedVs36m: Double,
    val payoffDateLabel: String,
    val affordabilityLabel: String
)

data class SsfLoanPayoffPlan(
    val annualLoanRatePct: Double,
    val annualSavingsReturnPct: Double,
    val netBorrowingSpreadPct: Double,
    val penalRatePct: Double,
    val duePrincipal: Double,
    val currentAccruedInterest: Double,
    val totalDueNow: Double,
    val appliedLumpSum: Double,
    val remainingPrincipalAfterLumpSum: Double,
    val dailyInterestNow: Double,
    val dailyInterestAfterLumpSum: Double,
    val monthlyInterestNow: Double,
    val nextAshadEndIso: String,
    val daysToAshadEnd: Int,
    val monthsToAshadEnd: Int,
    val projectedInterestByAshadEnd: Double,
    val monthlyInterestOnlyForAshad: Double,
    val selectedTargetMonths: Int,
    val selectedScenario: SsfPayoffScenario,
    val scenarios: List<SsfPayoffScenario>,
    val recommendedLumpSum: Double,
    val recommendedMonthlyPayment: Double,
    val recommendedMonths: Int,
    val claraHeadline: String,
    val claraTips: List<String>
)

@Serializable
data class MusicPlayEvent(
    val id: String,
    val sourcePackage: String = "com.oneplusmusic.app.v2.beta",
    val mediaId: String = "",
    val title: String,
    val artist: String = "Unknown Artist",
    val album: String = "",
    val genre: String = "",
    val releaseYear: Int = 0,
    val durationMs: Long = 0L,
    val listenedMs: Long = 0L,
    val playedAtMillis: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val outcome: String = "PLAYED", // "COMPLETED", "SKIPPED", "PLAYED", "FAVORITE_SYNC", "RECENT_SYNC", "LIBRARY_SYNC"
    val timeBucket: String = "Evening" // "Morning", "Afternoon", "Evening", "Late Night"
)

@Serializable
data class MusicSyncMeta(
    val connectedPackage: String = "",
    val librarySize: Int = 0,
    val favoritesCount: Int = 0,
    val lastSyncLabel: String = "Not synced yet",
    val lastSyncMillis: Long = 0L
)

data class MusicRankItem(
    val label: String,
    val count: Int,
    val minutes: Int = 0,
    val detail: String = ""
)

data class MusicTasteProfile(
    val isOnePlusMusicInstalled: Boolean = false,
    val connectedPackage: String = "",
    val nowPlayingTitle: String = "",
    val nowPlayingArtist: String = "",
    val nowPlayingAlbum: String = "",
    val isNowPlaying: Boolean = false,
    val totalTrackedPlays: Int = 0,
    val totalListenMinutes: Int = 0,
    val favoritesCount: Int = 0,
    val librarySize: Int = 0,
    val topArtists: List<MusicRankItem> = emptyList(),
    val topGenres: List<MusicRankItem> = emptyList(),
    val topSongs: List<MusicRankItem> = emptyList(),
    val favoriteSongs: List<MusicPlayEvent> = emptyList(),
    val recentPlays: List<MusicPlayEvent> = emptyList(),
    val peakListeningWindow: String = "",
    val skipRatePct: Int = 0,
    val preferredEra: String = "",
    val moodTraits: List<String> = emptyList(),
    val tasteHeadline: String = "",
    val lastMusicSyncLabel: String = "Not synced yet"
) {
    val hasMusicData: Boolean
        get() = totalTrackedPlays > 0 || favoritesCount > 0 || librarySize > 0 || nowPlayingTitle.isNotBlank()
}

data class ExecutiveSnapshot(
    val debitBalance: Double = 0.0,
    val creditCardBalance: Double = 0.0,
    val ssfSummary: SsfSummary = SsfSummary(),
    val ssfPayoffPlan: SsfLoanPayoffPlan? = null,
    val earningsTotal: Double = 0.0,
    val earningsMonthLabel: String = "",
    val netWorthEstimate: Double = 0.0,
    val currentMonthKey: String = "",
    val currentMonthIncome: Double = 0.0,
    val currentMonthExpense: Double = 0.0,
    val last30DaysIncome: Double = 0.0,
    val last30DaysExpense: Double = 0.0,
    val dailyBurnRate30d: Double = 0.0,
    val dailyBudgetAllowance: Double = 0.0,
    val remainingSafeDailyCap: Double = 0.0,
    val avgDailySpend7d: Double = 0.0,
    val todaySpend: Double = 0.0,
    val yesterdaySpend: Double = 0.0,
    val dailyExpenses14d: List<DailyExpenseSummary> = emptyList(),
    val dailyCoachingHeadline: String = "",
    val dailyCoachingSuggestions: List<String> = emptyList(),
    val budgetUsedPercent: Double = 0.0,
    val tobaccoAlcohol7d: Double = 0.0,
    val tobaccoAlcohol30d: Double = 0.0,
    val uncategorizedRecentCount: Int = 0,
    val uncategorizedRecentAmount: Double = 0.0,
    val investableSurplus: Double = 0.0,
    val marketSnapshot: NepalMarketSnapshot = NepalMarketSnapshot(),
    val topCategories30d: List<CategorySpend> = emptyList(),
    val allTimeCategories: List<CategorySpend> = emptyList(),
    val monthlyCashFlows: List<MonthlyCashFlow> = emptyList(),
    val hygieneReport: FinancialHygieneReport = FinancialHygieneReport(),
    val todaySteps: Long = 0L,
    val todayStepSource: StepSource = StepSource.HARDWARE_SENSOR,
    val todayMetrics: StepDerivedMetrics = StepDerivedMetrics.fromSteps(0L),
    val stepsVsYesterdayPercent: Int? = null,
    val avgSteps7d: Long = 0L,
    val weeklyStepsTotal: Long = 0L,
    val stepStreakDays: Int = 0,
    val recentSteps7d: List<DailyStepRecord> = emptyList(),
    val hourlyStepsByDate: Map<String, List<Long>> = emptyMap(),
    val peakHourToday: Int? = null,
    val healthVitals: HealthVitalsSummary = HealthVitalsSummary(),
    val todayEvents: List<CalendarEventItem> = emptyList(),
    val upcomingEvents7d: List<CalendarEventItem> = emptyList(),
    val pendingTasks: List<SecretaryTask> = emptyList(),
    val overdueTasksCount: Int = 0,
    val dueTodayTasksCount: Int = 0,
    val recentEmails: List<EmailAlertItem> = emptyList(),
    val unreadEmailsCount: Int = 0,
    val urgentEmailsCount: Int = 0,
    val recentWhatsAppMessages: List<WhatsAppMessageItem> = emptyList(),
    val unreadWhatsAppCount: Int = 0,
    val activeWhatsAppChatsCount: Int = 0,
    val lastImapSyncLabel: String = "Not synced yet",
    val workPortfolio: WorkPortfolioSummary = WorkPortfolioSummary(),
    val activeProjects: List<WorkProject> = emptyList(),
    val recentWorkDocs: List<WorkDocumentSummary> = emptyList(),
    val digitalHabits: DigitalHabitsSummary = DigitalHabitsSummary(),
    val musicTaste: MusicTasteProfile = MusicTasteProfile(),
    val proactiveSuggestions: List<ProactiveSuggestion> = emptyList(),
    val weeklyExecutiveProfile: WeeklyExecutiveProfile = WeeklyExecutiveProfile(),
    val insights: List<ExecutiveInsight> = emptyList()
)
