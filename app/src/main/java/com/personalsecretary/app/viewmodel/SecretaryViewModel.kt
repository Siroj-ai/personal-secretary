package com.personalsecretary.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personalsecretary.app.BuildConfig
import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.ai.AdvisorTurnHistoryItem
import com.personalsecretary.app.ai.GeminiCloudAdvisorClient
import com.personalsecretary.app.ai.GemmaAdvisorEngine
import com.personalsecretary.app.ai.GemmaEngineState
import com.personalsecretary.app.ai.OpenAiCompatibleAdvisorClient
import com.personalsecretary.app.ai.ResolvedAdvisorBrain
import com.personalsecretary.app.ai.activeAdvisorStatusLabel
import com.personalsecretary.app.ai.resolveAdvisorBrain
import com.personalsecretary.app.voice.ClaraVoiceEngine
import com.personalsecretary.app.voice.VoiceEngineState
import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.AppUsageDailyRecord
import com.personalsecretary.app.data.CalendarEventItem
import com.personalsecretary.app.data.ChatMessage
import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.DailyStepRecord
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.DayBookSyncClient
import com.personalsecretary.app.data.DigitalActivityItem
import com.personalsecretary.app.data.EarningEntry
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.EmailAlertTag
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.HealthVitalsSummary
import com.personalsecretary.app.data.InsightSeverity
import com.personalsecretary.app.data.LedgerQueryEngine
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.MusicSyncMeta
import com.personalsecretary.app.data.NepalMarketSnapshot
import com.personalsecretary.app.data.ProactiveSuggestion
import com.personalsecretary.app.data.ProactiveSuggestionType
import com.personalsecretary.app.data.preserveUsableMarketSnapshot
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryTask
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.data.SsfLoanPayoffPlanner
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.StepSource
import com.personalsecretary.app.data.TaskCategory
import com.personalsecretary.app.data.TaskPriority
import com.personalsecretary.app.data.TaskRecurrence
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.TransactionSplitItem
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.data.WorkWorkspaceSyncClient
import com.personalsecretary.app.habits.DigitalHabitsManager
import com.personalsecretary.app.health.OnePlusStepTracker
import com.personalsecretary.app.health.StepPermissionStatus
import com.personalsecretary.app.mail.EmailNotificationAccessHelper
import com.personalsecretary.app.mail.EmailNotificationClassifier
import com.personalsecretary.app.mail.EmailNotificationEvents
import com.personalsecretary.app.mail.ImapEmailSyncClient
import com.personalsecretary.app.mail.WhatsAppMessageParser
import com.personalsecretary.app.mail.WhatsAppNotificationEvents
import com.personalsecretary.app.market.NepalMarketClient
import com.personalsecretary.app.media.CompanionWardrobe
import com.personalsecretary.app.media.CompanionWardrobeEngine
import com.personalsecretary.app.media.ResolvedCompanionVideo
import com.personalsecretary.app.media.SecretaryMediaStore
import com.personalsecretary.app.music.MusicListeningEvents
import com.personalsecretary.app.music.NowPlayingMusicState
import com.personalsecretary.app.music.OnePlusMusicBridge
import com.personalsecretary.app.schedule.DeviceCalendarReader
import com.personalsecretary.app.schedule.TaskDueDateInput
import com.personalsecretary.app.schedule.TaskReminderScheduler
import com.personalsecretary.app.schedule.parseTaskDueDateInput
import com.personalsecretary.app.update.OtaUpdateManager
import com.personalsecretary.app.update.OtaUpdateState
import com.personalsecretary.app.update.withAvailableRelease
import com.personalsecretary.app.update.withDownloadFinished
import com.personalsecretary.app.update.updateAndGetResult
import com.personalsecretary.app.work.DailyBriefingWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SecretaryUiState(
    val profile: SecretaryProfile = SecretaryProfile(),
    val snapshot: ExecutiveSnapshot = ExecutiveSnapshot(),
    val transactions: List<TransactionRecord> = emptyList(),
    val tasks: List<SecretaryTask> = emptyList(),
    val workProjects: List<WorkProject> = emptyList(),
    val workDocuments: List<WorkDocumentSummary> = emptyList(),
    val isSyncingWork: Boolean = false,
    val calendarPermissionGranted: Boolean = false,
    val emailAlerts: List<EmailAlertItem> = emptyList(),
    val whatsappMessages: List<WhatsAppMessageItem> = emptyList(),
    val isSyncingImap: Boolean = false,
    val isTestingImap: Boolean = false,
    val notificationAccessGranted: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val isImportingHabits: Boolean = false,
    val isSyncingMusic: Boolean = false,
    val chatMessages: List<ChatMessage> = emptyList(),
    val streamingReply: String = "",
    val isGeneratingChat: Boolean = false,
    val isThinkingChat: Boolean = false,
    val advisorThinkingStatus: String? = null,
    val isTestingGeminiKey: Boolean = false,
    val isTestingOpenAiKey: Boolean = false,
    val briefingText: String = "",
    val isGeneratingBriefing: Boolean = false,
    val isSyncingFinances: Boolean = false,
    val isScanningMarket: Boolean = false,
    val syncStatusMessage: String? = null,
    val stepPermissions: StepPermissionStatus = StepPermissionStatus(),
    val engineState: GemmaEngineState = GemmaEngineState(),
    val voiceState: VoiceEngineState = VoiceEngineState(),
    val videoSlots: Map<String, String> = emptyMap(),
    val transientVideoSlot: SecretaryVideoSlot? = null,
    val transientContextTag: String? = null,
    val transientScenarioKey: String? = null,
    val sessionPinnedScenarioKey: String? = null,
    val idleRotationTick: Int = 0,
    val detectedModels: List<File> = emptyList(),
    val modelImportProgress: String? = null,
    val otaState: OtaUpdateState = OtaUpdateState(),
    val statusToast: String? = null
) {
    val activeAlertReason: String?
        get() {
            val ssfDays = snapshot.ssfPayoffPlan?.daysToAshadEnd
            return when {
                snapshot.overdueTasksCount > 0 ->
                    "${snapshot.overdueTasksCount} Overdue Task${if (snapshot.overdueTasksCount == 1) "" else "s"}"
                snapshot.workPortfolio.overdueProjectsCount > 0 ->
                    "${snapshot.workPortfolio.overdueProjectsCount} Overdue Project${if (snapshot.workPortfolio.overdueProjectsCount == 1) "" else "s"}"
                snapshot.urgentEmailsCount > 0 ->
                    "${snapshot.urgentEmailsCount} Urgent Email${if (snapshot.urgentEmailsCount == 1) "" else "s"}"
                ssfDays != null && ssfDays <= 30 ->
                    "SSF Ashad End (${ssfDays}d)"
                snapshot.budgetUsedPercent >= 100.0 ->
                    "Budget Alert (${snapshot.budgetUsedPercent.toInt()}%)"
                snapshot.dailyBudgetAllowance > 0.0 && snapshot.todaySpend > snapshot.dailyBudgetAllowance * 1.25 ->
                    "Daily Spend Alert"
                snapshot.hygieneReport.balanceAnomalies.isNotEmpty() ->
                    "Balance Gap Alert"
                else -> null
            }
        }

    val activeVideoSlot: SecretaryVideoSlot
        get() = when {
            voiceState.isSpeaking -> SecretaryVideoSlot.SPEAKING
            isThinkingChat || isGeneratingBriefing -> SecretaryVideoSlot.THINKING
            isGeneratingChat && streamingReply.isNotEmpty() -> SecretaryVideoSlot.SPEAKING
            transientVideoSlot != null && hasVideoForSlot(transientVideoSlot, transientContextTag) -> transientVideoSlot
            activeAlertReason != null && hasVideoForSlot(SecretaryVideoSlot.ALERT, null) -> SecretaryVideoSlot.ALERT
            else -> SecretaryVideoSlot.IDLE
        }

    private fun hasVideoForSlot(slot: SecretaryVideoSlot, contextTag: String?): Boolean {
        if (videoSlots.containsKey(slot.slotKey)) return true
        return CompanionWardrobeEngine.SCENARIOS.any { spec ->
            (spec.baseSlot == slot || (contextTag != null && contextTag in spec.contextTags)) &&
                videoSlots.containsKey(spec.key)
        }
    }

    val resolvedCompanionVideo: ResolvedCompanionVideo
        get() {
            val now = LocalDateTime.now()
            val ctxTag = CompanionWardrobeEngine.inferLiveContextTag(
                snapshot = snapshot,
                now = now,
                transientContextTag = transientContextTag
            )
            val effectivePinnedKey = transientScenarioKey ?: sessionPinnedScenarioKey
            val pinnedPrefix = if (transientScenarioKey != null) "Preview" else "Now"
            return CompanionWardrobeEngine.selectBestVideoClip(
                videoSlots = videoSlots,
                activeSlot = activeVideoSlot,
                wardrobeMode = profile.companionWardrobeMode,
                contextTag = ctxTag,
                now = now,
                rotationTick = idleRotationTick,
                validateExists = true,
                pinnedScenarioKey = effectivePinnedKey,
                pinnedBadgePrefix = pinnedPrefix
            )
        }

    val activeAdvisorStatusLabel: String
        get() = activeAdvisorStatusLabel(profile, engineState)

    val isAdvisorAiReady: Boolean
        get() = resolveAdvisorBrain(profile, engineState.isReady) != ResolvedAdvisorBrain.DETERMINISTIC
}

class SecretaryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = SecretaryDatabase(application)
    private val syncClient = DayBookSyncClient()
    private val workWorkspaceClient = WorkWorkspaceSyncClient()
    private val imapClient = ImapEmailSyncClient()
    private val marketClient = NepalMarketClient()
    private val mediaStore = SecretaryMediaStore(application)
    private val calendarReader = DeviceCalendarReader(application)
    val stepTracker = OnePlusStepTracker(application, database, viewModelScope)
    val otaManager = OtaUpdateManager(application)
    private val gemmaEngine = GemmaAdvisorEngine(application)
    private val geminiCloudAdvisor = GeminiCloudAdvisorClient()
    private val openAiCloudAdvisor = OpenAiCompatibleAdvisorClient()
    private val voiceEngine = ClaraVoiceEngine(application, viewModelScope)

    private val _uiState = MutableStateFlow(SecretaryUiState())
    val uiState: StateFlow<SecretaryUiState> = _uiState.asStateFlow()

    private var ssfCache = SsfSummary()
    private var earningsCache = emptyList<EarningEntry>()
    private var hygieneCache = FinancialHygieneReport()
    private var stepsCache = emptyList<DailyStepRecord>()
    private var hourlyStepsCache = emptyMap<String, List<Long>>()
    private var healthVitalsCache = HealthVitalsSummary()
    private var calendarEventsCache = emptyList<CalendarEventItem>()
    private var tasksCache = emptyList<SecretaryTask>()
    private var workProjectsCache = emptyList<WorkProject>()
    private var workDocumentsCache = emptyList<WorkDocumentSummary>()
    private var lastWorkSyncLabelCache = "Not synced yet"
    private var emailAlertsCache = emptyList<EmailAlertItem>()
    private var whatsappMessagesCache = emptyList<WhatsAppMessageItem>()
    private var lastImapSyncLabelCache = "Not synced yet"
    private var appUsageRecordsCache = emptyList<AppUsageDailyRecord>()
    private var digitalActivityItemsCache = emptyList<DigitalActivityItem>()
    private var lastHabitsSyncLabelCache = "Not synced yet"
    private var musicPlayEventsCache = emptyList<MusicPlayEvent>()
    private var musicSyncMetaCache = MusicSyncMeta()
    private var isOnePlusMusicInstalledCache = false
    private var nowPlayingMusicCache = NowPlayingMusicState()
    private var dismissedSuggestionIdsCache = emptySet<String>()
    private var marketSnapshotCache = NepalMarketSnapshot()
    private var lastDayBookSyncMillis: Long = 0L

    private var generationJob: Job? = null
    private var companionReactionJob: Job? = null

    init {
        observeEngineAndSensors()
        loadInitialState()
    }

    private fun observeEngineAndSensors() {
        viewModelScope.launch {
            gemmaEngine.state.collect { st ->
                _uiState.update { it.copy(engineState = st) }
            }
        }
        viewModelScope.launch {
            voiceEngine.state.collect { vst ->
                _uiState.update { it.copy(voiceState = vst) }
            }
        }
        viewModelScope.launch {
            stepTracker.permissionStatus.collect { perms ->
                _uiState.update { it.copy(stepPermissions = perms) }
            }
        }
        viewModelScope.launch {
            stepTracker.liveHardwareStepsToday.collect { live ->
                if (live != null) {
                    stepsCache = database.loadStepRecords(60)
                    hourlyStepsCache = database.loadHourlySteps()
                    recomputeSnapshot()
                }
            }
        }
        viewModelScope.launch {
            EmailNotificationEvents.updates.collect {
                refreshEmailInbox()
            }
        }
        viewModelScope.launch {
            WhatsAppNotificationEvents.updates.collect {
                refreshWhatsAppInbox()
            }
        }
        viewModelScope.launch {
            MusicListeningEvents.updates.collect {
                musicPlayEventsCache = database.loadMusicPlayEvents(500)
                recomputeSnapshot()
            }
        }
        viewModelScope.launch {
            MusicListeningEvents.nowPlaying.collect { np ->
                nowPlayingMusicCache = np
                recomputeSnapshot()
            }
        }
        // Gentle 35s idle-variation rotation ticker so multi-clip idle wardrobes feel natural
        viewModelScope.launch {
            while (true) {
                delay(35_000L)
                _uiState.update { cur ->
                    if (cur.videoSlots.size > 5 && cur.activeVideoSlot == SecretaryVideoSlot.IDLE) {
                        cur.copy(idleRotationTick = cur.idleRotationTick + 1)
                    } else {
                        cur
                    }
                }
            }
        }
        // Auto-clear transient status banner after 4s so it doesn't stay stuck across tabs
        viewModelScope.launch {
            _uiState
                .map { it.statusToast }
                .distinctUntilChanged()
                .collectLatest { toast ->
                    if (!toast.isNullOrBlank()) {
                        delay(4000L)
                        _uiState.update { cur ->
                            if (cur.statusToast == toast) cur.copy(statusToast = null) else cur
                        }
                    }
                }
        }
    }

    private fun loadInitialState() {
        viewModelScope.launch {
            val profile = database.loadProfile()
            database.reclassifyUncategorizedTransactions()
            database.cleanupMaskedEmailPlaceholders()
            val txns = database.loadTransactions()
            ssfCache = database.loadSsfSummary()
            earningsCache = database.loadEarnings()
            hygieneCache = database.loadHygieneReport()
            stepsCache = database.loadStepRecords(60)
            hourlyStepsCache = database.loadHourlySteps()
            healthVitalsCache = database.loadHealthVitals()
            tasksCache = database.loadTasks()
            workProjectsCache = database.loadWorkProjects()
            workDocumentsCache = database.loadWorkDocuments(60)
            lastWorkSyncLabelCache = database.loadLastWorkSyncLabel()
            emailAlertsCache = database.loadEmailAlerts(100)
            whatsappMessagesCache = database.loadWhatsAppMessages(250)
            lastImapSyncLabelCache = database.loadLastImapSyncLabel()
            appUsageRecordsCache = database.loadRecentAppUsage(400)
            digitalActivityItemsCache = database.loadDigitalActivityItems(250)
            lastHabitsSyncLabelCache = database.loadLastHabitsSyncLabel()
            musicPlayEventsCache = database.loadMusicPlayEvents(500)
            musicSyncMetaCache = database.loadMusicSyncMeta()
            isOnePlusMusicInstalledCache = OnePlusMusicBridge.findInstalledOnePlusMusicPackage(getApplication()) != null
            nowPlayingMusicCache = MusicListeningEvents.nowPlaying.value
            dismissedSuggestionIdsCache = database.loadDismissedSuggestionIds()
            marketSnapshotCache = database.loadMarketSnapshot()
            lastDayBookSyncMillis = database.loadLastDayBookSyncMillis()
            val calGranted = calendarReader.isCalendarPermissionGranted()
            val notifAccess = EmailNotificationAccessHelper.isNotificationAccessGranted(getApplication())
            val usageAccess = DigitalHabitsManager.isUsageAccessGranted(getApplication())
            calendarEventsCache = if (calGranted) calendarReader.loadUpcomingEvents(7) else emptyList()
            TaskReminderScheduler.rescheduleAllPending(getApplication(), tasksCache)
            val chat = database.loadChatMessages(80)
            val videos = database.loadVideoSlots()
            val rawBriefing = database.loadLatestBriefing()
            val briefing = if (
                rawBriefing.isNotBlank() && (
                    ExecutiveAnalyticsEngine.isDegenerateLlmOutput(rawBriefing) ||
                        ExecutiveAnalyticsEngine.hasImpossibleStepCount(rawBriefing) ||
                        EmailNotificationClassifier.isHiddenPrivacyPlaceholder(rawBriefing)
                    )
            ) {
                database.saveLatestBriefing("")
                ""
            } else {
                rawBriefing
            }
            val detected = withContext(Dispatchers.IO) { mediaStore.scanKnownModelPaths() }

            // Auto-fill model path if not set yet and gemma-4-E4B-it.litertlm is already on device
            var resolvedProfile = if (profile.modelPath.isBlank() && detected.isNotEmpty()) {
                val preferred = detected.firstOrNull { it.name.contains("gemma-4", ignoreCase = true) } ?: detected.first()
                profile.copy(modelPath = preferred.absolutePath)
            } else {
                profile
            }

            // One-time cleanup if legacy pre-v1.0.3 default text (hardcoded 8,000+ / stress) is still saved verbatim
            val legacyHealthDefaults = setOf(
                "Consistently reach 8,000+ daily steps, protect sleep quality, and manage daily stress.",
                "Consistently reach 8,000+ daily steps and maintain strong daily activity."
            )
            if (resolvedProfile.healthGoals.trim() in legacyHealthDefaults) {
                resolvedProfile = resolvedProfile.copy(
                    healthGoals = "Hit my daily step goal consistently and maintain active hourly movement."
                )
            }
            if (resolvedProfile != profile) {
                database.saveProfile(resolvedProfile)
            }

            _uiState.update {
                it.copy(
                    profile = resolvedProfile,
                    transactions = txns,
                    tasks = tasksCache,
                    workProjects = workProjectsCache,
                    workDocuments = workDocumentsCache,
                    calendarPermissionGranted = calGranted,
                    emailAlerts = emailAlertsCache,
                    whatsappMessages = whatsappMessagesCache,
                    notificationAccessGranted = notifAccess,
                    usageAccessGranted = usageAccess,
                    chatMessages = chat,
                    videoSlots = videos,
                    briefingText = briefing,
                    detectedModels = detected
                )
            }
            recomputeSnapshot()
            if (videos.containsKey(SecretaryVideoSlot.GREETING.slotKey)) {
                triggerCompanionReaction(SecretaryVideoSlot.GREETING, durationMillis = 8_000L)
            }
            refreshPermissionsAndSteps()
            refreshDigitalHabits(silent = true)
            if (resolvedProfile.onePlusMusicSyncEnabled && isOnePlusMusicInstalledCache) {
                syncOnePlusMusic(silent = true)
            }
            voiceEngine.preloadKokoroIfInstalled(resolvedProfile)
            if (resolvedProfile.autoLoadModelOnStart && resolvedProfile.modelPath.isNotBlank() && File(resolvedProfile.modelPath).exists()) {
                loadGemmaModel()
            }
            if (resolvedProfile.autoCheckUpdates && resolvedProfile.githubRepo.contains("/")) {
                checkForOtaUpdate(silent = true)
            }
            val marketStale = System.currentTimeMillis() - marketSnapshotCache.syncedAtMillis > 4L * 60L * 60L * 1000L
            if (!marketSnapshotCache.hasMarketData || marketStale) {
                refreshNepalMarket(silent = true)
            }
            maybeAutoSyncDayBook(minIntervalMs = 5L * 60L * 1000L)
        }
    }

    private fun recomputeSnapshot() {
        val current = _uiState.value
        val snap = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = current.transactions,
            ssf = ssfCache,
            earnings = earningsCache,
            hygiene = hygieneCache,
            steps = stepsCache,
            hourlyStepsByDate = hourlyStepsCache,
            profile = current.profile,
            healthVitals = healthVitalsCache,
            calendarEvents = calendarEventsCache,
            tasks = tasksCache,
            emailAlerts = emailAlertsCache,
            marketSnapshot = marketSnapshotCache,
            workProjects = workProjectsCache,
            workDocuments = workDocumentsCache,
            lastWorkSyncLabel = lastWorkSyncLabelCache,
            whatsappMessages = whatsappMessagesCache,
            lastImapSyncLabel = lastImapSyncLabelCache,
            appUsageRecords = appUsageRecordsCache,
            digitalActivityItems = digitalActivityItemsCache,
            hasUsagePermission = current.usageAccessGranted,
            lastHabitsSyncLabel = lastHabitsSyncLabelCache,
            musicPlayEvents = musicPlayEventsCache,
            musicSyncMeta = musicSyncMetaCache,
            isOnePlusMusicInstalled = isOnePlusMusicInstalledCache,
            nowPlayingMusicTitle = nowPlayingMusicCache.title,
            nowPlayingMusicArtist = nowPlayingMusicCache.artist,
            nowPlayingMusicAlbum = nowPlayingMusicCache.album,
            isNowPlayingMusic = nowPlayingMusicCache.isPlaying,
            dismissedSuggestionIds = dismissedSuggestionIdsCache
        )
        _uiState.update { it.copy(snapshot = snap) }
    }

    fun dismissProactiveSuggestion(suggestionId: String) {
        viewModelScope.launch {
            database.dismissSuggestionId(suggestionId)
            dismissedSuggestionIdsCache = database.loadDismissedSuggestionIds()
            recomputeSnapshot()
        }
    }

    fun acceptProactiveSuggestion(suggestion: ProactiveSuggestion) {
        viewModelScope.launch {
            when (suggestion.type) {
                ProactiveSuggestionType.TRACK_WORK_PROJECT -> {
                    val project = WorkProject(
                        id = "wp_${UUID.randomUUID().toString().take(8)}",
                        name = suggestion.proposedProjectName.ifBlank { suggestion.title },
                        category = "Client Work",
                        status = WorkProjectStatus.ACTIVE,
                        completionPercent = 15,
                        startDateIso = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE),
                        linkedSheetOrDocUrl = suggestion.proposedProjectUrl,
                        notes = suggestion.proposedProjectNotes
                    )
                    database.dismissSuggestionId(suggestion.id)
                    dismissedSuggestionIdsCache = database.loadDismissedSuggestionIds()
                    upsertWorkProject(project, pushToWorkspace = true)
                }
                ProactiveSuggestionType.FOLLOW_UP_REMINDER -> {
                    val dueMs = System.currentTimeMillis() +
                        (suggestion.proposedTaskDueHoursFromNow.coerceIn(1, 72) * 60L * 60L * 1000L)
                    database.dismissSuggestionId(suggestion.id)
                    dismissedSuggestionIdsCache = database.loadDismissedSuggestionIds()
                    addSecretaryTask(
                        title = suggestion.proposedTaskTitle.ifBlank { suggestion.title },
                        notes = suggestion.proposedTaskNotes.ifBlank { suggestion.detail },
                        dueAtMillis = dueMs,
                        priority = TaskPriority.HIGH,
                        category = TaskCategory.WORK,
                        recurrence = TaskRecurrence.NONE,
                        reminderEnabled = true
                    )
                }
                else -> Unit
            }
        }
    }

    fun saveWeeklyProfileToMemory() {
        val wp = _uiState.value.snapshot.weeklyExecutiveProfile
        val line = wp.memorySummaryLine.trim()
        if (line.isEmpty()) return
        val currentProfile = _uiState.value.profile
        val existing = currentProfile.customDossierNotes.trim()
        if (existing.contains(line, ignoreCase = true)) {
            _uiState.update { it.copy(statusToast = "This week's executive summary is already in Clara's standing memory.") }
            return
        }
        val combined = if (existing.isEmpty()) line else "$existing\n$line"
        updateProfile(currentProfile.copy(customDossierNotes = combined.take(2400)))
        _uiState.update { it.copy(statusToast = "Saved this week's patterns to Clara's Standing Memory.") }
    }

    fun runAutopilotCheckNow() {
        DailyBriefingWorker.runNow(getApplication())
        syncAllSources()
        _uiState.update { it.copy(statusToast = "Running Chief-of-Staff Autopilot sync across Drive, IMAP, Day Book & Habits...") }
    }

    fun refreshDigitalHabits(silent: Boolean = false) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val granted = DigitalHabitsManager.isUsageAccessGranted(app)
            if (granted) {
                runCatching {
                    val records = DigitalHabitsManager.readUsageDailyRecords(app, days = 7)
                    if (records.isNotEmpty()) {
                        val retentionCutoff = LocalDate.now().minusDays(30).format(DateTimeFormatter.ISO_LOCAL_DATE)
                        database.upsertAppUsageDaily(records, retentionStartIso = retentionCutoff)
                    }
                    val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                    database.saveLastHabitsSyncLabel(ts)
                    lastHabitsSyncLabelCache = ts
                }.onFailure { err ->
                    if (!silent) {
                        _uiState.update {
                            it.copy(statusToast = "Usage refresh note: ${err.localizedMessage ?: "unavailable"}")
                        }
                    }
                }
            }
            appUsageRecordsCache = database.loadRecentAppUsage(400)
            digitalActivityItemsCache = database.loadDigitalActivityItems(250)
            _uiState.update {
                it.copy(
                    usageAccessGranted = granted,
                    statusToast = if (!silent && granted) "Refreshed 7-day app usage & digital habits." else it.statusToast
                )
            }
            recomputeSnapshot()
        }
    }

    fun importDigitalHistoryUri(uri: Uri) {
        if (_uiState.value.isImportingHabits) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingHabits = true, statusToast = "Importing Chrome / YouTube history...") }
            try {
                val app = getApplication<Application>()
                val displayName = withContext(Dispatchers.IO) {
                    app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                } ?: uri.lastPathSegment ?: "takeout.json"

                val parsed = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        DigitalHabitsManager.parseTakeoutStream(stream, displayName)
                    } ?: throw IllegalStateException("Could not open selected Takeout file.")
                }

                if (parsed.items.isEmpty()) {
                    throw IllegalStateException("No Chrome History.json or YouTube watch-history.json records found in '$displayName'.")
                }
                val inserted = database.upsertDigitalActivityItems(parsed.items)
                digitalActivityItemsCache = database.loadDigitalActivityItems(250)
                val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                database.saveLastHabitsSyncLabel(ts)
                lastHabitsSyncLabelCache = ts
                val skippedNote = if (parsed.skippedSensitiveCount > 0) " (${parsed.skippedSensitiveCount} sensitive URLs skipped)" else ""
                _uiState.update {
                    it.copy(
                        statusToast = "Imported ${parsed.chromeCount} Chrome + ${parsed.youtubeCount} YouTube items ($inserted new)$skippedNote."
                    )
                }
                recomputeSnapshot()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(statusToast = err.localizedMessage ?: "History import failed.")
                }
            } finally {
                _uiState.update { it.copy(isImportingHabits = false) }
            }
        }
    }

    fun saveSharedLink(sharedText: String, sharedSubject: String? = null) {
        viewModelScope.launch {
            val item = DigitalHabitsManager.parseSharedLinkText(sharedText, sharedSubject)
            if (item == null) {
                _uiState.update { it.copy(statusToast = "Skipped shared link (empty or sensitive login/bank URL).") }
                return@launch
            }
            database.upsertDigitalActivityItems(listOf(item))
            digitalActivityItemsCache = database.loadDigitalActivityItems(250)
            _uiState.update {
                it.copy(statusToast = "Saved '${item.title.take(48)}' (${item.domainOrChannel}) to Digital Habits.")
            }
            recomputeSnapshot()
        }
    }

    fun deleteDigitalActivityItem(id: String) {
        viewModelScope.launch {
            database.deleteDigitalActivityItem(id)
            digitalActivityItemsCache = database.loadDigitalActivityItems(250)
            recomputeSnapshot()
        }
    }

    fun clearDigitalActivityItems() {
        viewModelScope.launch {
            database.clearDigitalActivityItems()
            digitalActivityItemsCache = emptyList()
            _uiState.update { it.copy(statusToast = "Cleared imported browsing history and saved links.") }
            recomputeSnapshot()
        }
    }

    fun refreshWhatsAppInbox() {
        viewModelScope.launch {
            whatsappMessagesCache = database.loadWhatsAppMessages(250)
            _uiState.update { it.copy(whatsappMessages = whatsappMessagesCache) }
            recomputeSnapshot()
        }
    }

    fun markWhatsAppRead(id: String) {
        viewModelScope.launch {
            database.markWhatsAppRead(id)
            refreshWhatsAppInbox()
        }
    }

    fun markAllWhatsAppRead() {
        viewModelScope.launch {
            database.markAllWhatsAppRead()
            refreshWhatsAppInbox()
            _uiState.update { it.copy(statusToast = "All WhatsApp messages marked read.") }
        }
    }

    fun deleteWhatsAppMessage(id: String) {
        viewModelScope.launch {
            database.deleteWhatsAppMessage(id)
            refreshWhatsAppInbox()
        }
    }

    fun clearWhatsAppMessages() {
        viewModelScope.launch {
            database.clearWhatsAppMessages()
            refreshWhatsAppInbox()
            _uiState.update { it.copy(statusToast = "Cleared stored WhatsApp messages.") }
        }
    }

    fun convertWhatsAppToTask(msg: WhatsAppMessageItem) {
        val title = "WhatsApp: ${msg.chatTitle} — ${msg.messageText.take(64)}"
        val notes = "From: ${msg.sender}\n${msg.messageText.take(280)}"
        addSecretaryTask(
            title = title,
            notes = notes,
            dueAtMillis = System.currentTimeMillis() + 2L * 60L * 60L * 1000L,
            priority = TaskPriority.HIGH,
            category = TaskCategory.WORK,
            recurrence = TaskRecurrence.NONE,
            reminderEnabled = true
        )
        markWhatsAppRead(msg.id)
    }

    fun importWhatsAppExportUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val app = getApplication<Application>()
                val displayName = withContext(Dispatchers.IO) {
                    app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                } ?: uri.lastPathSegment ?: "WhatsApp Chat.txt"

                val (chatTitle, rawText) = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        WhatsAppMessageParser.readExportTextFromStream(stream, displayName)
                    } ?: throw IllegalStateException("Could not open selected WhatsApp export file.")
                }

                val parsed = WhatsAppMessageParser.parseExportedChatText(
                    rawText = rawText,
                    defaultChatTitle = chatTitle,
                    ignoredChatsRaw = _uiState.value.profile.whatsappIgnoredChats
                )
                if (parsed.isEmpty()) {
                    throw IllegalStateException("No readable WhatsApp messages found in '$displayName'. Export via WhatsApp → More → Export chat → Without media.")
                }
                val inserted = database.upsertWhatsAppMessages(parsed)
                whatsappMessagesCache = database.loadWhatsAppMessages(250)
                _uiState.update {
                    it.copy(
                        whatsappMessages = whatsappMessagesCache,
                        statusToast = "Imported ${parsed.size} WhatsApp messages from '$chatTitle' ($inserted new)."
                    )
                }
                recomputeSnapshot()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusToast = err.localizedMessage ?: "WhatsApp export import failed.")
                }
            }
        }
    }

    fun testImapConnection(host: String, port: Int, username: String, password: String, folder: String) {
        if (_uiState.value.isTestingImap) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingImap = true) }
            try {
                imapClient.testConnection(host, port, username, password, folder).onSuccess { receipt ->
                    _uiState.update {
                        it.copy(statusToast = "IMAP connected (${receipt.host} · ${receipt.folder}: ${receipt.totalMessages} emails).")
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(statusToast = err.localizedMessage ?: "IMAP connection failed.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isTestingImap = false) }
            }
        }
    }

    fun syncImapEmails(silent: Boolean = false) {
        if (_uiState.value.isSyncingImap) return
        val p = _uiState.value.profile
        if (p.imapHost.isBlank() || p.imapUsername.isBlank() || p.imapPassword.isBlank()) {
            if (!silent) {
                _uiState.update { it.copy(statusToast = "Configure IMAP Host, Username & Password in Setup first.") }
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingImap = true) }
            try {
                imapClient.fetchRecentEmails(
                    rawHost = p.imapHost,
                    port = p.imapPort,
                    username = p.imapUsername,
                    password = p.imapPassword,
                    folder = p.imapFolder.ifBlank { "INBOX" },
                    maxMessages = 35
                ).onSuccess { bundle ->
                    for (email in bundle.emails) {
                        database.upsertEmailAlert(email)
                    }
                    database.saveLastImapSyncLabel(bundle.syncedLabel)
                    lastImapSyncLabelCache = bundle.syncedLabel
                    emailAlertsCache = database.loadEmailAlerts(100)
                    _uiState.update {
                        it.copy(
                            emailAlerts = emailAlertsCache,
                            statusToast = if (silent) it.statusToast else "Synced ${bundle.emails.size} emails via TLS IMAP (${bundle.totalInMailbox} in mailbox)."
                        )
                    }
                    recomputeSnapshot()
                }.onFailure { err ->
                    if (!silent) {
                        _uiState.update {
                            it.copy(statusToast = err.localizedMessage ?: "IMAP sync failed.")
                        }
                    }
                }
            } finally {
                _uiState.update { it.copy(isSyncingImap = false) }
            }
        }
    }

    fun upsertWorkProject(project: WorkProject, pushToWorkspace: Boolean = true) {
        viewModelScope.launch {
            database.upsertWorkProject(project)
            workProjectsCache = database.loadWorkProjects()
            _uiState.update {
                it.copy(
                    workProjects = workProjectsCache,
                    statusToast = "Saved project '${project.name}' (${project.completionPercent}% · ${String.format(Locale.US, "%.1f%%", project.marginPercent)} margin)."
                )
            }
            recomputeSnapshot()

            val wsUrl = _uiState.value.profile.workWorkspaceUrl.trim()
            if (pushToWorkspace && wsUrl.startsWith("https://")) {
                workWorkspaceClient.pushProjectToAppsScript(wsUrl, project)
                    .onSuccess { msg ->
                        _uiState.update { it.copy(statusToast = msg) }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(statusToast = "Saved locally (Workspace sync note: ${err.localizedMessage ?: "offline"}). ")
                        }
                    }
            }
        }
    }

    fun deleteWorkProject(projectId: String) {
        viewModelScope.launch {
            database.deleteWorkProject(projectId)
            workProjectsCache = database.loadWorkProjects()
            _uiState.update {
                it.copy(
                    workProjects = workProjectsCache,
                    statusToast = "Project removed."
                )
            }
            recomputeSnapshot()
        }
    }

    fun syncWorkWorkspace(silent: Boolean = false) {
        if (_uiState.value.isSyncingWork) return
        val profile = _uiState.value.profile
        val targetUrl = profile.workWorkspaceUrl.trim()
        if (!targetUrl.startsWith("https://")) {
            if (!silent) {
                _uiState.update {
                    it.copy(statusToast = "Add your Work Workspace Apps Script URL in Settings -> Connections first.")
                }
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingWork = true) }
            try {
                val res = workWorkspaceClient.syncWorkspaceFromAppsScript(
                    rawUrl = targetUrl,
                    folderId = profile.workDriveFolderId
                )
                res.onSuccess { bundle ->
                    if (bundle.projects.isNotEmpty()) {
                        database.mergeRemoteWorkProjects(bundle.projects)
                    }
                    database.replaceWorkDocuments(bundle.documents, bundle.syncedLabel)
                    workProjectsCache = database.loadWorkProjects()
                    workDocumentsCache = database.loadWorkDocuments(60)
                    lastWorkSyncLabelCache = bundle.syncedLabel
                    _uiState.update {
                        it.copy(
                            workProjects = workProjectsCache,
                            workDocuments = workDocumentsCache,
                            statusToast = if (silent) it.statusToast else "Synced ${bundle.documents.size} Docs/Sheets & ${bundle.projects.size} projects."
                        )
                    }
                    recomputeSnapshot()
                }.onFailure { err ->
                    if (!silent) {
                        _uiState.update {
                            it.copy(statusToast = err.localizedMessage ?: "Work Workspace sync failed.")
                        }
                    }
                }
            } finally {
                _uiState.update { it.copy(isSyncingWork = false) }
            }
        }
    }

    fun onForegroundResume() {
        stepTracker.startHardwareSensorIfPermitted()
        refreshPermissionsAndSteps()
        refreshScheduleAndCalendar()
        refreshEmailInbox()
        refreshWhatsAppInbox()
        refreshDigitalHabits(silent = true)
        viewModelScope.launch {
            val dbSyncTs = database.loadLastDayBookSyncMillis()
            if (dbSyncTs > lastDayBookSyncMillis) {
                lastDayBookSyncMillis = dbSyncTs
                val txns = database.loadTransactions()
                ssfCache = database.loadSsfSummary()
                earningsCache = database.loadEarnings()
                hygieneCache = database.loadHygieneReport()
                _uiState.update { it.copy(transactions = txns) }
                recomputeSnapshot()
            }
            maybeAutoSyncDayBook(minIntervalMs = 10L * 60L * 1000L)
        }
    }

    fun onBackgroundPause() {
        stepTracker.stopHardwareSensor()
    }

    fun onMemoryPressure() {
        viewModelScope.launch {
            if (_uiState.value.engineState.isReady && !_uiState.value.isGeneratingChat) {
                gemmaEngine.unload()
            }
        }
    }

    fun refreshPermissionsAndSteps() {
        viewModelScope.launch {
            val status = stepTracker.refreshPermissionStatus()
            if (status.activityRecognitionGranted) {
                stepTracker.startHardwareSensorIfPermitted()
            }
            if (status.healthConnectStepsGranted) {
                stepTracker.syncStepsFromHealthConnect(days = 14)
            } else if (status.watchVitalsGranted) {
                stepTracker.syncWatchVitalsFromHealthConnect()
            }
            stepsCache = database.loadStepRecords(60)
            hourlyStepsCache = database.loadHourlySteps()
            healthVitalsCache = database.loadHealthVitals()
            recomputeSnapshot()
        }
    }

    fun refreshScheduleAndCalendar() {
        viewModelScope.launch {
            val granted = calendarReader.isCalendarPermissionGranted()
            calendarEventsCache = if (granted) calendarReader.loadUpcomingEvents(7) else emptyList()
            tasksCache = database.loadTasks()
            _uiState.update {
                it.copy(
                    calendarPermissionGranted = granted,
                    tasks = tasksCache
                )
            }
            recomputeSnapshot()
        }
    }

    fun addSecretaryTask(
        title: String,
        notes: String,
        dueAtMillis: Long?,
        priority: TaskPriority,
        category: TaskCategory,
        recurrence: TaskRecurrence,
        reminderEnabled: Boolean
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val task = SecretaryTask(
                id = "task_${UUID.randomUUID().toString().take(8)}",
                title = cleanTitle,
                notes = notes.trim(),
                dueAtMillis = dueAtMillis,
                priority = priority,
                category = category,
                recurrence = recurrence,
                isCompleted = false,
                reminderEnabled = reminderEnabled
            )
            database.upsertTask(task)
            TaskReminderScheduler.scheduleTaskReminder(getApplication(), task)
            tasksCache = database.loadTasks()
            _uiState.update {
                it.copy(
                    tasks = tasksCache,
                    statusToast = if (reminderEnabled && dueAtMillis != null) {
                        "Scheduled '${task.title}' with reminder alert."
                    } else {
                        "Added '${task.title}' to your desk."
                    }
                )
            }
            recomputeSnapshot()
        }
    }

    fun toggleTaskCompleted(taskId: String) {
        viewModelScope.launch {
            val current = tasksCache.firstOrNull { it.id == taskId } ?: return@launch
            val nowDone = !current.isCompleted
            val updated = current.copy(isCompleted = nowDone)
            database.upsertTask(updated)

            if (nowDone) {
                TaskReminderScheduler.cancelTaskReminder(getApplication(), current.id)
                // If recurring, automatically schedule the next occurrence!
                val due = current.dueAtMillis
                if (current.recurrence != TaskRecurrence.NONE && due != null) {
                    val nextDue = TaskReminderScheduler.computeNextOccurrenceMillis(due, current.recurrence)
                    if (nextDue != null) {
                        val nextTask = current.copy(
                            id = "task_${UUID.randomUUID().toString().take(8)}",
                            dueAtMillis = nextDue,
                            isCompleted = false,
                            createdAtMillis = System.currentTimeMillis()
                        )
                        database.upsertTask(nextTask)
                        TaskReminderScheduler.scheduleTaskReminder(getApplication(), nextTask)
                    }
                }
            } else {
                TaskReminderScheduler.scheduleTaskReminder(getApplication(), updated)
            }

            tasksCache = database.loadTasks()
            _uiState.update { it.copy(tasks = tasksCache) }
            recomputeSnapshot()
            if (nowDone) {
                triggerCompanionReaction(SecretaryVideoSlot.CELEBRATING, durationMillis = 7_500L)
            }
        }
    }

    fun deleteSecretaryTask(taskId: String) {
        viewModelScope.launch {
            TaskReminderScheduler.cancelTaskReminder(getApplication(), taskId)
            database.deleteTask(taskId)
            tasksCache = database.loadTasks()
            _uiState.update { it.copy(tasks = tasksCache, statusToast = "Removed task from schedule.") }
            recomputeSnapshot()
        }
    }

    fun refreshEmailInbox() {
        viewModelScope.launch {
            val access = EmailNotificationAccessHelper.isNotificationAccessGranted(getApplication())
            emailAlertsCache = database.loadEmailAlerts(100)
            _uiState.update {
                it.copy(
                    notificationAccessGranted = access,
                    emailAlerts = emailAlertsCache
                )
            }
            recomputeSnapshot()
        }
    }

    fun markEmailRead(alertId: String) {
        viewModelScope.launch {
            database.markEmailAlertRead(alertId, true)
            refreshEmailInbox()
        }
    }

    fun markAllEmailsRead() {
        viewModelScope.launch {
            database.markAllEmailsRead()
            refreshEmailInbox()
            _uiState.update { it.copy(statusToast = "Marked all inbox alerts as read.") }
        }
    }

    fun deleteEmailAlert(alertId: String) {
        viewModelScope.launch {
            database.deleteEmailAlert(alertId)
            refreshEmailInbox()
        }
    }

    fun clearEmailAlerts() {
        viewModelScope.launch {
            database.clearEmailAlerts()
            refreshEmailInbox()
            _uiState.update { it.copy(statusToast = "Cleared local email alerts.") }
        }
    }

    fun convertEmailToTask(alert: EmailAlertItem) {
        val cat = when (alert.tag) {
            EmailAlertTag.BILL_FINANCE -> TaskCategory.FINANCE
            EmailAlertTag.MEETING_SCHEDULE, EmailAlertTag.WORK_ACTION -> TaskCategory.WORK
            EmailAlertTag.GENERAL -> TaskCategory.PERSONAL
        }
        val prio = if (alert.isUrgent) TaskPriority.URGENT else TaskPriority.HIGH
        val dueIn2Hours = System.currentTimeMillis() + (2L * 60L * 60L * 1000L)
        addSecretaryTask(
            title = alert.subject.ifBlank { "Reply to ${alert.sender}" },
            notes = "From ${alert.sender} (${alert.appLabel}): ${alert.snippet}".trim(),
            dueAtMillis = dueIn2Hours,
            priority = prio,
            category = cat,
            recurrence = TaskRecurrence.NONE,
            reminderEnabled = true
        )
        markEmailRead(alert.id)
    }

    fun syncAllSources() {
        val p = _uiState.value.profile
        refreshPermissionsAndSteps()
        refreshScheduleAndCalendar()
        refreshEmailInbox()
        refreshWhatsAppInbox()
        refreshDigitalHabits(silent = true)
        refreshNepalMarket(silent = true)
        if (p.autoSyncWorkAndImap) {
            if (p.workWorkspaceUrl.trim().startsWith("https://")) {
                syncWorkWorkspace(silent = true)
            }
            if (p.imapHost.isNotBlank() && p.imapUsername.isNotBlank() && p.imapPassword.isNotBlank()) {
                syncImapEmails(silent = true)
            }
        }
        syncDayBook()
    }

    fun refreshNepalMarket(silent: Boolean = false) {
        if (_uiState.value.isScanningMarket) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningMarket = true,
                    statusToast = if (silent) it.statusToast else "Scanning Nepal IPOs & live NEPSE shares..."
                )
            }
            val result = marketClient.fetchMarketSnapshot()
            result.onSuccess { fetched ->
                val cached = marketSnapshotCache.takeIf { it.hasMarketData } ?: database.loadMarketSnapshot()
                val snap = preserveUsableMarketSnapshot(fetched, cached)
                marketSnapshotCache = snap
                if (fetched.hasMarketData) database.saveMarketSnapshot(fetched)
                _uiState.update {
                    it.copy(
                        isScanningMarket = false,
                        statusToast = if (silent) it.statusToast else if (fetched.hasMarketData) {
                            "Scanned ${fetched.openIpos.size} open IPO(s), ${fetched.upcomingIpos.size} upcoming & ${fetched.promisingStocks.size} NEPSE setups."
                        } else "No usable market rows returned; kept the last valid snapshot."
                    )
                }
                recomputeSnapshot()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isScanningMarket = false,
                        statusToast = if (silent) it.statusToast else "Market scan failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun updateTransactionDetails(
        txId: String,
        newDescription: String,
        newCategory: String,
        splits: List<TransactionSplitItem> = emptyList()
    ) {
        viewModelScope.launch {
            val existing = _uiState.value.transactions.firstOrNull { it.id == txId }
            val cleanDesc = DayBookParserAndHygiene.stripSplitTag(
                newDescription.trim().ifBlank { existing?.normalizedDescription.orEmpty() }
            )
            val validSplits = splits.filter { it.amount > 0.0 }
            val dominantSplitCat = validSplits
                .groupBy { it.category.ifBlank { "Other" } }
                .maxByOrNull { (_, list) -> list.sumOf { it.amount } }
                ?.key
            val isDebitSheet = existing?.accountType == AccountType.DEBIT
            val shouldExpandDebitRows = existing != null && isDebitSheet && validSplits.isNotEmpty() && existing.debit > 0.0
            val cleanCat = when {
                newCategory.trim().isNotBlank() &&
                    !newCategory.equals("Uncategorized", ignoreCase = true) &&
                    !newCategory.equals("Split", ignoreCase = true) -> newCategory.trim()
                dominantSplitCat != null -> dominantSplitCat
                else -> "Uncategorized"
            }

            val expandedCount: Int
            if (shouldExpandDebitRows) {
                val abbrev = database.loadAbbreviations().ifEmpty { DayBookParserAndHygiene.defaultAbbreviations() }
                val baseForExpansion = existing.copy(
                    description = cleanDesc,
                    normalizedDescription = cleanDesc
                )
                val expandedRows = DayBookParserAndHygiene.expandBulkDebitTransaction(
                    base = baseForExpansion,
                    splits = validSplits,
                    fallbackCategory = cleanCat,
                    abbreviations = abbrev,
                    idPrefix = txId
                )
                expandedCount = expandedRows.size
                database.replaceTransactionWithExpandedRows(
                    oldTxId = txId,
                    oldFingerprint = existing.fingerprintKey(),
                    expandedRows = expandedRows
                )
            } else {
                expandedCount = 0
                database.updateTransactionDetails(
                    txId = txId,
                    newDescription = cleanDesc,
                    newCategory = cleanCat,
                    splits = validSplits,
                    txFingerprint = existing?.fingerprintKey()
                )
            }
            val updated = database.loadTransactions()
            val scriptUrl = _uiState.value.profile.appsScriptUrl
            val shouldSyncRemote = existing != null && scriptUrl.startsWith("https://")
            val splitSuffix = if (expandedCount > 0) {
                " ($expandedCount itemized rows)"
            } else if (validSplits.isNotEmpty()) {
                " (${validSplits.size} split items)"
            } else ""
            _uiState.update {
                it.copy(
                    transactions = updated,
                    statusToast = if (shouldSyncRemote) {
                        if (expandedCount > 0) {
                            "Broken down into $expandedCount rows locally — syncing to Google Sheets..."
                        } else {
                            "Saved '$cleanCat'$splitSuffix locally — syncing to Google Sheets..."
                        }
                    } else {
                        if (expandedCount > 0) {
                            "Broken down into $expandedCount itemized rows."
                        } else {
                            "Updated entry as '$cleanCat'$splitSuffix."
                        }
                    }
                )
            }
            recomputeSnapshot()

            if (existing != null && scriptUrl.startsWith("https://")) {
                val sheetName = if (isDebitSheet) "Debit Card" else "Credit Card"
                val remoteDesc = if (isDebitSheet) {
                    cleanDesc
                } else {
                    DayBookParserAndHygiene.encodeSplitDescription(cleanDesc, validSplits)
                }
                val res = syncClient.postTransactionUpdateToAppsScript(
                    rawUrl = scriptUrl,
                    sheetName = sheetName,
                    dateIso = existing.dateIso,
                    debit = existing.debit,
                    credit = existing.credit,
                    balance = existing.balance,
                    newDescription = remoteDesc,
                    newCategory = cleanCat,
                    splits = if (isDebitSheet) validSplits else emptyList(),
                    syncSplits = isDebitSheet,
                    expandRows = shouldExpandDebitRows
                )
                res.onSuccess { receipt ->
                    val toast = when {
                        shouldExpandDebitRows && receipt.expandedRows > 0 ->
                            "${receipt.message}."
                        shouldExpandDebitRows ->
                            "Broken down locally into $expandedCount rows; redeploy your Apps Script Web App to expand rows directly on Debit Card."
                        else -> "${receipt.message} ('$cleanCat'$splitSuffix)."
                    }
                    _uiState.update { it.copy(statusToast = toast) }
                    if (shouldExpandDebitRows && receipt.expandedRows > 0) {
                        syncDayBook(silent = true)
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(statusToast = "Saved locally; Sheet sync note: ${err.localizedMessage}")
                    }
                }
            }
        }
    }

    fun triggerSmartAlertsNow() {
        DailyBriefingWorker.runNow(getApplication())
        _uiState.update {
            it.copy(statusToast = "Running spending, clarity & Nepal IPO notification check...")
        }
    }

    fun maybeAutoSyncDayBook(minIntervalMs: Long = 10L * 60L * 1000L) {
        val profile = _uiState.value.profile
        if (!profile.autoSyncDayBook) return
        val hasRemote = profile.appsScriptUrl.startsWith("https://") || profile.spreadsheetId.isNotBlank()
        if (!hasRemote) return
        if (_uiState.value.isSyncingFinances) return
        val elapsed = System.currentTimeMillis() - lastDayBookSyncMillis
        if (elapsed < minIntervalMs) return
        syncDayBook(silent = true)
    }

    fun syncDayBook(silent: Boolean = false) {
        if (_uiState.value.isSyncingFinances) return
        val profile = _uiState.value.profile
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSyncingFinances = true,
                    syncStatusMessage = if (silent) it.syncStatusMessage else "Syncing Day Book..."
                )
            }
            val result = when {
                profile.appsScriptUrl.startsWith("https://") ->
                    syncClient.syncFromAppsScript(profile.appsScriptUrl)
                profile.spreadsheetId.isNotBlank() ->
                    syncClient.syncFromPublicSheetCsv(profile.spreadsheetId)
                else -> Result.failure(IllegalStateException("Configure your Apps Script URL or import a CSV/TSV in Setup."))
            }

            result.onSuccess { bundle ->
                database.saveFinancialBundle(
                    transactions = bundle.transactions,
                    ssf = bundle.ssfSummary,
                    earnings = bundle.earnings,
                    abbreviations = bundle.abbreviations,
                    hygiene = bundle.hygieneReport,
                    hasSplitItemsTab = bundle.hasSplitItemsTab
                )
                val mergedTransactions = database.loadTransactions()
                lastDayBookSyncMillis = System.currentTimeMillis()
                ssfCache = bundle.ssfSummary
                earningsCache = bundle.earnings
                hygieneCache = bundle.hygieneReport
                val label = if (silent) "Auto-synced" else "Synced"
                _uiState.update {
                    it.copy(
                        transactions = mergedTransactions,
                        isSyncingFinances = false,
                        syncStatusMessage = "$label ${bundle.hygieneReport.uniqueDebitRows} unique rows (${bundle.hygieneReport.duplicatesRemoved} duplicates filtered).",
                        statusToast = if (silent) it.statusToast else "Day Book synced cleanly."
                    )
                }
                recomputeSnapshot()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncingFinances = false,
                        syncStatusMessage = if (silent) it.syncStatusMessage else (err.localizedMessage ?: "Day Book sync failed.")
                    )
                }
            }
        }
    }

    fun importCsvOrTsvFile(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingFinances = true, statusToast = "Importing spreadsheet file...") }
            try {
                loadOnIoThenApply(
                    load = {
                        val text = getApplication<Application>().contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() }
                            ?: throw IllegalStateException("Unable to read selected file.")
                        val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                        val cleanText = DayBookParserAndHygiene.stripBomAndWhitespace(text)
                        val bundle = if (DayBookParserAndHygiene.looksLikeJson(cleanText)) {
                            DayBookParserAndHygiene.parseAppsScriptBootstrapJson(cleanText, "Imported JSON ($ts)")
                        } else {
                            DayBookParserAndHygiene.parseCsvOrTsvDebitSheet(cleanText, "Imported CSV/TSV ($ts)")
                        }
                        database.saveFinancialBundle(
                            transactions = bundle.transactions,
                            ssf = bundle.ssfSummary,
                            earnings = bundle.earnings,
                            abbreviations = bundle.abbreviations,
                            hygiene = bundle.hygieneReport,
                            hasSplitItemsTab = bundle.hasSplitItemsTab
                        )
                        bundle to database.loadTransactions()
                    },
                    applyOnCaller = { (bundle, mergedTransactions) ->
                        // viewModelScope.launch uses Main; cache/state/snapshot updates stay serialized there.
                        ssfCache = bundle.ssfSummary
                        earningsCache = bundle.earnings
                        hygieneCache = bundle.hygieneReport
                        _uiState.update {
                            it.copy(
                                transactions = mergedTransactions,
                                isSyncingFinances = false,
                                syncStatusMessage = "Imported ${bundle.hygieneReport.uniqueDebitRows} unique rows (${bundle.hygieneReport.duplicatesRemoved} duplicates removed).",
                                statusToast = "Spreadsheet imported successfully."
                            )
                        }
                        recomputeSnapshot()
                    }
                )
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSyncingFinances = false) }
                throw cancelled
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isSyncingFinances = false,
                        statusToast = "Import failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun addManualTransaction(
        description: String,
        amount: Double,
        isDebit: Boolean,
        category: String,
        pushRemote: Boolean,
        splits: List<TransactionSplitItem> = emptyList()
    ) {
        viewModelScope.launch {
            val today = LocalDate.now()
            val iso = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val sheetDate = "${today.monthValue}/${today.dayOfMonth}/${today.year}"
            val scriptUrl = _uiState.value.profile.appsScriptUrl
            val shouldAttemptRemote = pushRemote && scriptUrl.startsWith("https://")
            val remoteRefresh = if (shouldAttemptRemote) syncClient.syncFromAppsScript(scriptUrl) else null
            val refreshedDebitBalance = remoteRefresh?.getOrNull()?.transactions
                ?.lastOrNull { it.accountType == AccountType.DEBIT }?.balance
                ?.takeIf { it.isFinite() }
                ?: if (remoteRefresh?.isSuccess == true) 0.0 else null
            val remotePreflight = DayBookSyncClient.manualWritePreflight(
                pushRemote = pushRemote,
                rawUrl = scriptUrl,
                refreshSucceeded = remoteRefresh?.isSuccess == true
            )
            val currentBal = DayBookSyncClient.resolveStartingBalance(
                refreshedDebitBalance,
                _uiState.value.snapshot.debitBalance
            )
            val nextBal = DayBookSyncClient.computeNextBalance(currentBal, amount, isDebit)
            val txId = "local_${UUID.randomUUID().toString().take(8)}"

            val cleanBaseDesc = DayBookParserAndHygiene.stripSplitTag(description)
            val validSplits = if (isDebit) splits.filter { it.amount > 0.0 } else emptyList()
            val abbrev = database.loadAbbreviations().ifEmpty { DayBookParserAndHygiene.defaultAbbreviations() }
            val normalized = DayBookParserAndHygiene.normalizeDescription(cleanBaseDesc, abbrev)
            val dominantSplitCat = validSplits
                .groupBy { it.category.ifBlank { "Other" } }
                .maxByOrNull { (_, list) -> list.sumOf { it.amount } }
                ?.key
            val resolvedCat = when {
                category.isNotBlank() &&
                    !category.equals("Uncategorized", ignoreCase = true) &&
                    !category.equals("Split", ignoreCase = true) -> category
                dominantSplitCat != null -> dominantSplitCat
                else -> DayBookParserAndHygiene.inferSheetCategory(normalized).ifBlank {
                    DayBookParserAndHygiene.inferCategory(
                        normalized,
                        if (isDebit) amount else 0.0,
                        if (!isDebit) amount else 0.0
                    )
                }
            }

            val record = TransactionRecord(
                id = txId,
                accountType = AccountType.DEBIT,
                dateIso = iso,
                rawDate = sheetDate,
                description = cleanBaseDesc,
                normalizedDescription = normalized,
                debit = if (isDebit) amount else 0.0,
                credit = if (!isDebit) amount else 0.0,
                balance = nextBal,
                category = resolvedCat,
                splits = validSplits
            )
            val expandedRows = if (isDebit && validSplits.isNotEmpty()) {
                DayBookParserAndHygiene.expandBulkDebitTransaction(
                    base = record,
                    splits = validSplits,
                    fallbackCategory = resolvedCat,
                    abbreviations = abbrev,
                    idPrefix = txId
                )
            } else {
                emptyList()
            }
            if (expandedRows.isNotEmpty()) {
                expandedRows.forEach { database.appendSingleTransaction(it) }
            } else {
                database.appendSingleTransaction(record)
            }
            val updated = database.loadTransactions()
            hygieneCache = hygieneCache.copy(uniqueDebitRows = updated.count { it.accountType == AccountType.DEBIT })
            val splitMsg = if (expandedRows.isNotEmpty()) " (${expandedRows.size} itemized rows)" else ""
            val initialToast = remotePreflight.localOnlyMessage ?: "Transaction$splitMsg saved locally."
            _uiState.update { it.copy(transactions = updated, statusToast = initialToast) }
            recomputeSnapshot()

            if (shouldAttemptRemote && remotePreflight.shouldPushRemote && remoteRefresh?.isSuccess == true) {
                val res = syncClient.postTransactionToAppsScript(
                    rawUrl = scriptUrl,
                    sheetName = "Debit Card",
                    dateDisplay = sheetDate,
                    description = cleanBaseDesc,
                    amount = amount,
                    isDebit = isDebit,
                    newBalance = nextBal,
                    category = resolvedCat,
                    requestId = txId,
                    splits = validSplits,
                    expandRows = expandedRows.isNotEmpty()
                )
                res.onSuccess { receipt ->
                    val actualBalance = receipt.balance ?: nextBal
                    if (expandedRows.isEmpty() && actualBalance.isFinite() && kotlin.math.abs(actualBalance - nextBal) >= 0.005) {
                        database.updateTransactionBalance(txId, actualBalance)
                        val refreshedTransactions = database.loadTransactions()
                        _uiState.update { it.copy(transactions = refreshedTransactions) }
                        recomputeSnapshot()
                    }
                    val toast = when {
                        expandedRows.isNotEmpty() && receipt.expandedRows > 0 ->
                            "Added ${receipt.expandedRows} itemized rows to Day Book."
                        expandedRows.isNotEmpty() ->
                            "Saved ${expandedRows.size} itemized rows locally; redeploy your Apps Script Web App to expand rows directly on Debit Card."
                        else -> "Saved locally and pushed to Day Book$splitMsg."
                    }
                    _uiState.update { it.copy(statusToast = toast) }
                    if (expandedRows.isNotEmpty() && receipt.expandedRows > 0) {
                        syncDayBook(silent = true)
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(statusToast = "Saved locally only; Day Book write failed: ${err.localizedMessage ?: "unknown error"}")
                    }
                }
            }
        }
    }

    fun logManualSteps(stepsToday: Long) {
        viewModelScope.launch {
            stepTracker.anchorManualStepsToday(stepsToday)
            stepsCache = database.loadStepRecords(60)
            hourlyStepsCache = database.loadHourlySteps()
            recomputeSnapshot()
            _uiState.update { it.copy(statusToast = "Updated today's steps to $stepsToday.") }
        }
    }

    fun updateProfile(updated: SecretaryProfile) {
        // Update state synchronously first so immediate follow-up actions (Save & Sync, Check for Updates)
        // always read the freshly edited values without a coroutine race.
        _uiState.update { it.copy(profile = updated, statusToast = "Executive profile saved.") }
        recomputeSnapshot()
        viewModelScope.launch {
            database.saveProfile(updated)
        }
    }

    fun updateSsfPlanPreferences(
        targetMonths: Int,
        lumpSum: Double,
        loanRatePct: Double,
        savingsRatePct: Double
    ) {
        val current = _uiState.value.profile
        val updated = current.copy(
            ssfTargetMonths = targetMonths.coerceIn(1, SsfLoanPayoffPlanner.MAX_TARGET_MONTHS),
            ssfPlannedLumpSum = lumpSum.coerceAtLeast(0.0),
            ssfLoanAnnualRatePct = loanRatePct.coerceIn(0.5, 25.0),
            ssfSavingsReturnRatePct = savingsRatePct.coerceIn(0.0, 20.0)
        )
        _uiState.update { it.copy(profile = updated) }
        recomputeSnapshot()
        viewModelScope.launch { database.saveProfile(updated) }
    }

    fun toggleVideoMute() {
        val current = _uiState.value.profile
        updateProfile(current.copy(videoMuted = !current.videoMuted))
    }

    fun toggleVoiceBriefing() {
        val current = _uiState.value.profile
        val next = !current.voiceBriefingEnabled
        if (!next) voiceEngine.stop()
        updateProfile(current.copy(voiceBriefingEnabled = next))
    }

    fun speakMessage(text: String, messageId: String? = null) {
        voiceEngine.speak(text, _uiState.value.profile, messageId)
    }

    fun stopSpeaking() {
        voiceEngine.stop()
    }

    fun testClaraVoice() {
        voiceEngine.speakSample(_uiState.value.profile)
    }

    fun downloadKokoroVoiceModel() {
        voiceEngine.downloadAndInstallKokoroModel { res ->
            res.onSuccess { msg ->
                _uiState.update { it.copy(statusToast = msg) }
            }.onFailure { err ->
                _uiState.update { it.copy(statusToast = "Kokoro download failed: ${err.localizedMessage}") }
            }
        }
    }

    fun scanForKokoroVoiceModel() {
        val found = voiceEngine.refreshKokoroModelPresence()
        if (found != null) {
            voiceEngine.preloadKokoroIfInstalled(_uiState.value.profile)
            _uiState.update { it.copy(statusToast = "Kokoro-82M voice model found in ${found.name}!") }
        } else {
            _uiState.update { it.copy(statusToast = "Kokoro-82M not found yet. Tap 'Download Kokoro-82M' below.") }
        }
    }

    fun scanDeviceForModels() {
        viewModelScope.launch(Dispatchers.IO) {
            val found = mediaStore.scanKnownModelPaths()
            _uiState.update {
                it.copy(
                    detectedModels = found,
                    statusToast = if (found.isEmpty()) {
                        "No .litertlm files auto-detected. Use 'Pick .litertlm' or place gemma-4-E4B-it.litertlm in ${mediaStore.getAppModelsDirectory().absolutePath}"
                    } else {
                        "Found ${found.size} .litertlm model file(s)."
                    }
                )
            }
        }
    }

    fun selectModelPath(path: String) {
        val updated = _uiState.value.profile.copy(modelPath = path)
        viewModelScope.launch {
            database.saveProfile(updated)
            _uiState.update { it.copy(profile = updated, statusToast = "Selected model: ${File(path).name}") }
        }
    }

    fun importLiteRtModelUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(modelImportProgress = "Importing .litertlm model to private app storage...") }
            val result = mediaStore.importLiteRtModel(uri) { copiedMb, totalMb ->
                val msg = if (totalMb != null && totalMb > 0) {
                    "Copying model: $copiedMb MB / $totalMb MB..."
                } else {
                    "Copying model: $copiedMb MB..."
                }
                _uiState.update { it.copy(modelImportProgress = msg) }
            }
            result.onSuccess { absPath ->
                val updated = _uiState.value.profile.copy(modelPath = absPath)
                database.saveProfile(updated)
                val found = withContext(Dispatchers.IO) { mediaStore.scanKnownModelPaths() }
                _uiState.update {
                    it.copy(
                        profile = updated,
                        detectedModels = found,
                        modelImportProgress = null,
                        statusToast = "Model ready at $absPath. Tap 'Load Gemma 4 E4B'."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        modelImportProgress = null,
                        statusToast = "Model import failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun loadGemmaModel() {
        val profile = _uiState.value.profile
        if (profile.modelPath.isBlank()) {
            _uiState.update { it.copy(statusToast = "Select gemma-4-E4B-it.litertlm first.") }
            return
        }
        viewModelScope.launch {
            val res = gemmaEngine.loadModel(profile.modelPath, profile.preferGpuBackend)
            res.onSuccess { label ->
                _uiState.update { it.copy(statusToast = "$label loaded and ready.") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusToast = "Load failed: ${err.localizedMessage}") }
            }
        }
    }

    fun unloadGemmaModel() {
        viewModelScope.launch {
            gemmaEngine.unload()
            _uiState.update { it.copy(statusToast = "Gemma 4 E4B unloaded from memory.") }
        }
    }

    fun importGoogleFlowVideo(slot: SecretaryVideoSlot, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusToast = "Importing Google Flow video for ${slot.title}...") }
            val previousPath = _uiState.value.videoSlots[slot.slotKey]
            val result = mediaStore.importGoogleFlowVideo(slot, uri)
            val path = result.getOrNull()
            if (path != null) {
                try {
                    database.saveVideoSlotPath(slot, path)
                    mediaStore.deleteSlotVideo(previousPath)
                    _uiState.update {
                        it.copy(
                            videoSlots = it.videoSlots + (slot.slotKey to path),
                            statusToast = "Google Flow video assigned to ${slot.title}."
                        )
                    }
                } catch (err: Throwable) {
                    handleVideoImportFailure(err) {
                        val persistedPath = runCatching { database.loadVideoSlots()[slot.slotKey] }
                        if (persistedPath.isSuccess && persistedPath.getOrNull() != path) {
                            mediaStore.deleteSlotVideo(path)
                        }
                    }
                    _uiState.update { it.copy(statusToast = "Video import failed: ${err.localizedMessage}") }
                }
            } else {
                val err = result.exceptionOrNull()
                _uiState.update { it.copy(statusToast = "Video import failed: ${err?.localizedMessage}") }
            }
        }
    }

    fun removeGoogleFlowVideo(slot: SecretaryVideoSlot) {
        viewModelScope.launch {
            val existing = _uiState.value.videoSlots[slot.slotKey]
            database.saveVideoSlotPath(slot, null)
            mediaStore.deleteSlotVideo(existing)
            _uiState.update {
                it.copy(
                    videoSlots = it.videoSlots - slot.slotKey,
                    transientVideoSlot = if (it.transientVideoSlot == slot) null else it.transientVideoSlot,
                    statusToast = "Removed video from ${slot.title}."
                )
            }
        }
    }

    fun triggerCompanionReaction(
        slot: SecretaryVideoSlot,
        durationMillis: Long = 7_500L,
        contextTag: String? = null
    ) {
        val currentSlots = _uiState.value.videoSlots
        if (currentSlots.isEmpty()) return
        companionReactionJob?.cancel()
        _uiState.update {
            it.copy(
                transientVideoSlot = slot,
                transientContextTag = contextTag,
                transientScenarioKey = null
            )
        }
        companionReactionJob = viewModelScope.launch {
            delay(durationMillis)
            _uiState.update { cur ->
                if (cur.transientVideoSlot == slot && cur.transientContextTag == contextTag && cur.transientScenarioKey == null) {
                    cur.copy(transientVideoSlot = null, transientContextTag = null)
                } else cur
            }
        }
    }

    fun clearCompanionReaction() {
        companionReactionJob?.cancel()
        companionReactionJob = null
        _uiState.update {
            it.copy(
                transientVideoSlot = null,
                transientContextTag = null,
                transientScenarioKey = null
            )
        }
    }

    fun bulkImportCompanionVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(statusToast = "Importing ${uris.size} companion video(s)...") }
            val currentSlots = _uiState.value.videoSlots.toMutableMap()
            val newEntries = LinkedHashMap<String, String>()
            var skipped = 0
            for (uri in uris) {
                val displayName = mediaStore.queryVideoDisplayName(uri) ?: ""
                val matchedKey = CompanionWardrobeEngine.matchFilenameToScenarioKey(displayName)
                if (matchedKey == null) {
                    skipped++
                    continue
                }
                val previous = currentSlots[matchedKey]
                val imported = mediaStore.importVideoByKey(matchedKey, uri).getOrNull()
                if (imported != null) {
                    newEntries[matchedKey] = imported.second
                    if (previous != null && previous != imported.second) {
                        mediaStore.deleteSlotVideo(previous)
                    }
                    // Also populate core celebrating slot if importing dc_evening_celebrate
                    if (matchedKey == "dc_evening_celebrate" && !currentSlots.containsKey(SecretaryVideoSlot.CELEBRATING.slotKey)) {
                        newEntries[SecretaryVideoSlot.CELEBRATING.slotKey] = imported.second
                    }
                } else {
                    skipped++
                }
            }
            if (newEntries.isNotEmpty()) {
                database.saveVideoSlotsMap(newEntries)
                val merged = database.loadVideoSlots()
                val totalLoaded = CompanionWardrobeEngine.countLoadedScenarios(merged)
                _uiState.update {
                    it.copy(
                        videoSlots = merged,
                        statusToast = "Auto-mapped ${newEntries.size} clip(s) ($totalLoaded/50 scenarios active)." +
                            if (skipped > 0) " $skipped unmatched." else ""
                    )
                }
            } else {
                _uiState.update {
                    it.copy(statusToast = "No filenames matched scenario names (e.g. dc_fest_xmas_greeting.mp4, dc_night_idle.mp4).")
                }
            }
        }
    }

    fun scanCompanionVideosFolder() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusToast = "Scanning DigitalCompanionVideos folder...") }
            val files = withContext(Dispatchers.IO) { mediaStore.scanCompanionVideoDirectories() }
            if (files.isEmpty()) {
                _uiState.update {
                    it.copy(statusToast = "No dc_*.mp4 files readable in /Download/DigitalCompanionVideos. Use Bulk Import (Multi) instead.")
                }
                return@launch
            }
            val currentSlots = _uiState.value.videoSlots.toMutableMap()
            val newEntries = LinkedHashMap<String, String>()
            for (file in files) {
                val matchedKey = CompanionWardrobeEngine.matchFilenameToScenarioKey(file.name) ?: continue
                val previous = currentSlots[matchedKey]
                val savedPath = mediaStore.importLocalVideoFileByKey(matchedKey, file).getOrNull() ?: continue
                newEntries[matchedKey] = savedPath
                if (previous != null && previous != savedPath) {
                    mediaStore.deleteSlotVideo(previous)
                }
                if (matchedKey == "dc_evening_celebrate" && !currentSlots.containsKey(SecretaryVideoSlot.CELEBRATING.slotKey)) {
                    newEntries[SecretaryVideoSlot.CELEBRATING.slotKey] = savedPath
                }
            }
            if (newEntries.isNotEmpty()) {
                database.saveVideoSlotsMap(newEntries)
                val merged = database.loadVideoSlots()
                val totalLoaded = CompanionWardrobeEngine.countLoadedScenarios(merged)
                _uiState.update {
                    it.copy(
                        videoSlots = merged,
                        statusToast = "Auto-imported ${newEntries.size} clip(s) from folder ($totalLoaded/50 scenarios active)!"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(statusToast = "Found ${files.size} MP4(s) but none matched dc_* or companion_* scenario names.")
                }
            }
        }
    }

    fun setCompanionWardrobeMode(mode: String) {
        val normalized = CompanionWardrobe.fromKey(mode)
        updateProfile(_uiState.value.profile.copy(companionWardrobeMode = normalized.key))
        _uiState.update {
            it.copy(
                transientScenarioKey = null,
                sessionPinnedScenarioKey = null,
                idleRotationTick = it.idleRotationTick + 1,
                statusToast = if (normalized == CompanionWardrobe.AUTO) {
                    "Wardrobe set to Auto (festivals, time of day, music & trends)."
                } else {
                    "Switched companion wardrobe to ${normalized.label}."
                }
            )
        }
    }

    fun setCompanionOverlaySide(anchorRight: Boolean) {
        val current = _uiState.value.profile
        if (current.companionOverlayAnchorRight == anchorRight) return
        updateProfile(current.copy(companionOverlayAnchorRight = anchorRight))
    }

    fun previewCompanionSlot(slot: SecretaryVideoSlot) {
        if (!_uiState.value.videoSlots.containsKey(slot.slotKey)) {
            _uiState.update { it.copy(statusToast = "Import an MP4 clip for ${slot.title} first.") }
            return
        }
        triggerCompanionReaction(slot, durationMillis = 8_000L)
        _uiState.update { it.copy(statusToast = "Previewing ${slot.title} in Digital Companion overlay.") }
    }

    fun previewCompanionScenario(scenarioKey: String) {
        val spec = CompanionWardrobeEngine.scenarioForKey(scenarioKey)
        val slots = _uiState.value.videoSlots
        val hasClip = slots.containsKey(scenarioKey) ||
            (spec?.legacyCoreSlot != null && slots.containsKey(spec.legacyCoreSlot.slotKey))
        if (!hasClip) {
            _uiState.update { it.copy(statusToast = "No video clip imported for ${spec?.title ?: scenarioKey}.") }
            return
        }
        companionReactionJob?.cancel()
        val label = spec?.title ?: scenarioKey
        _uiState.update {
            it.copy(
                transientScenarioKey = scenarioKey,
                transientVideoSlot = spec?.baseSlot ?: SecretaryVideoSlot.IDLE,
                transientContextTag = null,
                statusToast = "Previewing $label (${spec?.wardrobe?.shortBadge ?: "Clip"})."
            )
        }
        companionReactionJob = viewModelScope.launch {
            delay(12_000L)
            _uiState.update { cur ->
                if (cur.transientScenarioKey == scenarioKey) {
                    cur.copy(
                        transientScenarioKey = null,
                        transientVideoSlot = null,
                        transientContextTag = null
                    )
                } else cur
            }
        }
    }

    fun pinCompanionScenarioForSession(scenarioKey: String?) {
        if (scenarioKey.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    sessionPinnedScenarioKey = null,
                    statusToast = "Cleared temporary clip assignment."
                )
            }
            return
        }
        val spec = CompanionWardrobeEngine.scenarioForKey(scenarioKey)
        val slots = _uiState.value.videoSlots
        val hasClip = slots.containsKey(scenarioKey) ||
            (spec?.legacyCoreSlot != null && slots.containsKey(spec.legacyCoreSlot.slotKey))
        if (!hasClip) {
            _uiState.update { it.copy(statusToast = "No video clip imported for ${spec?.title ?: scenarioKey}.") }
            return
        }
        companionReactionJob?.cancel()
        companionReactionJob = null
        val label = spec?.title ?: scenarioKey
        _uiState.update {
            it.copy(
                transientVideoSlot = null,
                transientContextTag = null,
                transientScenarioKey = null,
                sessionPinnedScenarioKey = scenarioKey,
                statusToast = "Assigned $label for now (resets when you restart app)."
            )
        }
    }

    fun removeCompanionScenario(scenarioKey: String) {
        val spec = CompanionWardrobeEngine.scenarioForKey(scenarioKey)
        viewModelScope.launch {
            val currentSlots = _uiState.value.videoSlots
            val keysToRemove = buildList {
                if (currentSlots.containsKey(scenarioKey)) add(scenarioKey)
                val legacyKey = spec?.legacyCoreSlot?.slotKey
                if (legacyKey != null && currentSlots.containsKey(legacyKey) && !currentSlots.containsKey(scenarioKey)) {
                    add(legacyKey)
                }
            }
            if (keysToRemove.isEmpty()) return@launch
            val updates = keysToRemove.associateWith { "" }
            database.saveVideoSlotsMap(updates)
            val remaining = currentSlots - keysToRemove.toSet()
            for (k in keysToRemove) {
                val path = currentSlots[k]
                if (path != null && path !in remaining.values) {
                    mediaStore.deleteSlotVideo(path)
                }
            }
            _uiState.update {
                it.copy(
                    videoSlots = remaining,
                    transientScenarioKey = if (it.transientScenarioKey == scenarioKey) null else it.transientScenarioKey,
                    sessionPinnedScenarioKey = if (it.sessionPinnedScenarioKey == scenarioKey) null else it.sessionPinnedScenarioKey,
                    statusToast = "Removed ${spec?.title ?: scenarioKey}."
                )
            }
        }
    }

    fun syncOnePlusMusic(silent: Boolean = false) {
        if (_uiState.value.isSyncingMusic) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSyncingMusic = true,
                    statusToast = if (silent) it.statusToast else "Syncing OnePlus Music beta favorites & listening history..."
                )
            }
            try {
                isOnePlusMusicInstalledCache = OnePlusMusicBridge.findInstalledOnePlusMusicPackage(getApplication()) != null
                val res = OnePlusMusicBridge.syncFromOnePlusMusic(getApplication())
                res.onSuccess { bundle ->
                    if (bundle.events.isNotEmpty()) {
                        database.upsertMusicPlayEvents(bundle.events)
                    }
                    database.saveMusicSyncMeta(bundle.meta)
                    musicPlayEventsCache = database.loadMusicPlayEvents(500)
                    musicSyncMetaCache = bundle.meta
                    if (bundle.nowPlaying.title.isNotBlank()) {
                        nowPlayingMusicCache = bundle.nowPlaying
                    }
                    recomputeSnapshot()
                    if (!silent) {
                        _uiState.update {
                            it.copy(
                                statusToast = "Synced OnePlus Music (${bundle.meta.favoritesCount} favorites · ${bundle.meta.librarySize} songs analyzed)."
                            )
                        }
                    }
                }.onFailure { err ->
                    recomputeSnapshot()
                    if (!silent) {
                        _uiState.update {
                            it.copy(statusToast = "OnePlus Music sync: ${err.localizedMessage ?: "Open OnePlus Music beta once and retry."}")
                        }
                    }
                }
            } finally {
                _uiState.update { it.copy(isSyncingMusic = false) }
            }
        }
    }

    fun clearMusicHistory() {
        viewModelScope.launch {
            database.clearMusicHistory()
            musicPlayEventsCache = emptyList()
            recomputeSnapshot()
            _uiState.update { it.copy(statusToast = "Cleared stored OnePlus Music history.") }
        }
    }

    fun controlOnePlusMusicUi(action: String, query: String? = null, sleepMinutes: Int? = null) {
        viewModelScope.launch {
            val res = OnePlusMusicBridge.controlOnePlusMusic(
                context = getApplication(),
                action = action,
                query = query,
                sleepMinutes = sleepMinutes
            )
            res.onSuccess { msg ->
                _uiState.update { it.copy(statusToast = msg) }
                when (action.trim().lowercase(Locale.US)) {
                    "toggle_favorite", "favorite", "like" ->
                        triggerCompanionReaction(SecretaryVideoSlot.CELEBRATING, contextTag = "music_favorite")
                    "set_sleep_timer", "sleep_timer" ->
                        triggerCompanionReaction(SecretaryVideoSlot.GREETING, contextTag = "goodnight")
                }
                delay(650L)
                syncOnePlusMusic(silent = true)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusToast = err.localizedMessage ?: "Could not reach OnePlus Music beta.")
                }
            }
        }
    }

    fun testGeminiCloudConnection(apiKeyOverride: String? = null, modelOverride: String? = null) {
        if (_uiState.value.isTestingGeminiKey) return
        val st = _uiState.value
        val key = (apiKeyOverride ?: st.profile.geminiApiKey).trim()
        val model = (modelOverride ?: st.profile.geminiModelName).trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingGeminiKey = true, statusToast = "Testing Gemini API connection...") }
            try {
                val res = geminiCloudAdvisor.testConnection(key, model)
                res.onSuccess { msg ->
                    _uiState.update { it.copy(statusToast = msg) }
                }.onFailure { err ->
                    _uiState.update { it.copy(statusToast = err.localizedMessage ?: "Gemini connection failed") }
                }
            } finally {
                _uiState.update { it.copy(isTestingGeminiKey = false) }
            }
        }
    }

    fun testOpenAiCloudConnection(
        baseUrlOverride: String? = null,
        apiKeyOverride: String? = null,
        modelOverride: String? = null
    ) {
        if (_uiState.value.isTestingOpenAiKey) return
        val st = _uiState.value
        val baseUrl = (baseUrlOverride ?: st.profile.openAiBaseUrl).trim()
        val key = (apiKeyOverride ?: st.profile.openAiApiKey).trim()
        val model = (modelOverride ?: st.profile.openAiModelName).trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingOpenAiKey = true, statusToast = "Testing OpenAI-compatible API...") }
            try {
                val res = openAiCloudAdvisor.testConnection(baseUrl, key, model)
                res.onSuccess { msg ->
                    _uiState.update { it.copy(statusToast = msg) }
                }.onFailure { err ->
                    _uiState.update { it.copy(statusToast = err.localizedMessage ?: "API connection failed") }
                }
            } finally {
                _uiState.update { it.copy(isTestingOpenAiKey = false) }
            }
        }
    }

    private fun createAdvisorActionDelegate(): AdvisorActionDelegate = object : AdvisorActionDelegate {
        override fun runReadOnlySql(sql: String, maxRows: Int): Result<SecretaryDatabase.SqlQueryTable> =
            database.runReadOnlySelectQueryBlocking(sql, maxRows)

        override fun createTaskReminder(
            title: String,
            dueDateTime: String?,
            priority: String,
            category: String,
            notes: String,
            recurrence: String
        ): Result<String> = runCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotEmpty()) { "Task title cannot be empty." }
            val zone = ZoneId.systemDefault()
            val fmt = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            val dueMillis = if (!dueDateTime.isNullOrBlank()) {
                when (val parsed = parseTaskDueDateInput(dueDateTime, fmt, zone)) {
                    is TaskDueDateInput.Valid -> parsed.epochMillis
                    TaskDueDateInput.NoTime -> null
                    TaskDueDateInput.Invalid -> throw IllegalArgumentException("Invalid due_datetime '$dueDateTime'. Use YYYY-MM-DD HH:mm.")
                }
            } else null

            val resolvedPriority = TaskPriority.entries.firstOrNull {
                it.name.equals(priority.trim(), ignoreCase = true) || it.label.equals(priority.trim(), ignoreCase = true)
            } ?: TaskPriority.HIGH
            val resolvedCategory = TaskCategory.entries.firstOrNull {
                it.name.equals(category.trim(), ignoreCase = true) || it.label.equals(category.trim(), ignoreCase = true)
            } ?: TaskCategory.WORK
            val resolvedRecurrence = TaskRecurrence.entries.firstOrNull {
                it.name.equals(recurrence.trim(), ignoreCase = true) || it.label.equals(recurrence.trim(), ignoreCase = true)
            } ?: TaskRecurrence.NONE

            val task = SecretaryTask(
                id = "task_${UUID.randomUUID().toString().take(8)}",
                title = cleanTitle,
                notes = notes.trim(),
                dueAtMillis = dueMillis,
                priority = resolvedPriority,
                category = resolvedCategory,
                recurrence = resolvedRecurrence,
                isCompleted = false,
                reminderEnabled = dueMillis != null
            )
            runBlocking(Dispatchers.IO) {
                database.upsertTask(task)
                if (task.reminderEnabled && dueMillis != null) {
                    TaskReminderScheduler.scheduleTaskReminder(getApplication(), task)
                }
                val reloaded = database.loadTasks()
                withContext(Dispatchers.Main) {
                    tasksCache = reloaded
                    _uiState.update { it.copy(tasks = reloaded) }
                    recomputeSnapshot()
                }
            }
            if (dueDateTime.isNullOrBlank()) {
                "Added task '$cleanTitle' (${resolvedPriority.label} · ${resolvedCategory.label})."
            } else {
                "Scheduled reminder '$cleanTitle' for $dueDateTime (${resolvedPriority.label} · ${resolvedCategory.label})."
            }
        }

        override fun completeTask(titleOrId: String): Result<String> = runCatching {
            val needle = titleOrId.trim()
            require(needle.isNotEmpty()) { "Task title or ID is required." }
            runBlocking(Dispatchers.IO) {
                val allTasks = database.loadTasks()
                val match = allTasks.firstOrNull { !it.isCompleted && it.id.equals(needle, ignoreCase = true) }
                    ?: allTasks.firstOrNull { !it.isCompleted && it.title.contains(needle, ignoreCase = true) }
                    ?: throw IllegalArgumentException("No pending task matching '$needle' was found.")

                val updated = match.copy(isCompleted = true)
                database.upsertTask(updated)
                TaskReminderScheduler.cancelTaskReminder(getApplication(), match.id)
                val due = match.dueAtMillis
                if (match.recurrence != TaskRecurrence.NONE && due != null) {
                    val nextDue = TaskReminderScheduler.computeNextOccurrenceMillis(due, match.recurrence)
                    if (nextDue != null) {
                        val nextTask = match.copy(
                            id = "task_${UUID.randomUUID().toString().take(8)}",
                            dueAtMillis = nextDue,
                            isCompleted = false,
                            createdAtMillis = System.currentTimeMillis()
                        )
                        database.upsertTask(nextTask)
                        TaskReminderScheduler.scheduleTaskReminder(getApplication(), nextTask)
                    }
                }
                val reloaded = database.loadTasks()
                withContext(Dispatchers.Main) {
                    tasksCache = reloaded
                    _uiState.update { it.copy(tasks = reloaded) }
                    recomputeSnapshot()
                }
                "Marked '${match.title}' as completed and cancelled its alarm."
            }
        }

        override fun logTransaction(
            description: String,
            amount: Double,
            isDebit: Boolean,
            category: String,
            syncToGoogleSheet: Boolean
        ): Result<String> = runCatching {
            val cleanDesc = DayBookParserAndHygiene.stripSplitTag(description.trim())
            require(cleanDesc.isNotEmpty()) { "Description is required." }
            require(amount.isFinite() && amount > 0.0) { "Amount must be a finite positive number." }

            runBlocking(Dispatchers.IO) {
                val today = LocalDate.now()
                val iso = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
                val sheetDate = "${today.monthValue}/${today.dayOfMonth}/${today.year}"
                val st = _uiState.value
                val scriptUrl = st.profile.appsScriptUrl
                val shouldAttemptRemote = syncToGoogleSheet && scriptUrl.startsWith("https://")
                val remoteRefresh = if (shouldAttemptRemote) {
                    withTimeout(20_000L) { syncClient.syncFromAppsScript(scriptUrl) }
                } else null
                val refreshedBal = remoteRefresh?.getOrNull()?.transactions
                    ?.lastOrNull { it.accountType == AccountType.DEBIT }?.balance
                    ?.takeIf { it.isFinite() }
                    ?: if (remoteRefresh?.isSuccess == true) 0.0 else null
                val preflight = DayBookSyncClient.manualWritePreflight(
                    pushRemote = syncToGoogleSheet,
                    rawUrl = scriptUrl,
                    refreshSucceeded = remoteRefresh?.isSuccess == true
                )
                val startBal = DayBookSyncClient.resolveStartingBalance(refreshedBal, st.snapshot.debitBalance)
                val nextBal = DayBookSyncClient.computeNextBalance(startBal, amount, isDebit)
                val abbrev = database.loadAbbreviations().ifEmpty { DayBookParserAndHygiene.defaultAbbreviations() }
                val normalized = DayBookParserAndHygiene.normalizeDescription(cleanDesc, abbrev)
                val resolvedCat = category.trim().ifBlank {
                    DayBookParserAndHygiene.inferCategory(normalized, if (isDebit) amount else 0.0, if (!isDebit) amount else 0.0)
                }
                val record = TransactionRecord(
                    id = "local_${UUID.randomUUID().toString().take(8)}",
                    accountType = AccountType.DEBIT,
                    dateIso = iso,
                    rawDate = sheetDate,
                    description = cleanDesc,
                    normalizedDescription = normalized,
                    debit = if (isDebit) amount else 0.0,
                    credit = if (!isDebit) amount else 0.0,
                    balance = nextBal,
                    category = resolvedCat
                )
                database.appendSingleTransaction(record)

                var finalBal = nextBal
                val syncNote = if (preflight.shouldPushRemote && remoteRefresh?.isSuccess == true) {
                    val pushRes = withTimeout(20_000L) {
                        syncClient.postTransactionToAppsScript(
                            rawUrl = scriptUrl,
                            sheetName = "Debit Card",
                            dateDisplay = sheetDate,
                            description = cleanDesc,
                            amount = amount,
                            isDebit = isDebit,
                            newBalance = nextBal,
                            category = resolvedCat,
                            requestId = record.id,
                            splits = emptyList()
                        )
                    }
                    pushRes.fold(
                        onSuccess = { receipt ->
                            val remoteBal = receipt.balance
                            if (remoteBal != null && remoteBal.isFinite()) {
                                finalBal = remoteBal
                                database.updateTransactionBalance(record.id, remoteBal)
                            }
                            "Synced to Google Sheets."
                        },
                        onFailure = { err ->
                            "Saved locally (Google Sheets push failed: ${err.localizedMessage ?: "error"})."
                        }
                    )
                } else {
                    preflight.localOnlyMessage ?: "Saved locally."
                }

                val reloaded = database.loadTransactions()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(transactions = reloaded) }
                    recomputeSnapshot()
                }
                val c = st.profile.currencySymbol
                val kind = if (isDebit) "expense" else "income"
                "Logged $kind '${record.normalizedDescription}' for ${ExecutiveAnalyticsEngine.formatMoney(c, amount)} ($resolvedCat) on $iso. New liquid balance: ${ExecutiveAnalyticsEngine.formatMoney(c, finalBal)}. $syncNote"
            }
        }

        override fun logManualSteps(steps: Long): Result<String> = runCatching {
            runBlocking(Dispatchers.IO) {
                stepTracker.anchorManualStepsToday(steps)
                val recent = database.loadStepRecords(60)
                val hourly = database.loadHourlySteps()
                withContext(Dispatchers.Main) {
                    stepsCache = recent
                    hourlyStepsCache = hourly
                    recomputeSnapshot()
                }
            }
            "Updated today's step count to $steps steps."
        }

        override fun saveExecutiveNote(note: String, replaceAll: Boolean): Result<String> = runCatching {
            val clean = note.trim()
            require(clean.isNotEmpty()) { "Note cannot be empty." }
            runBlocking(Dispatchers.IO) {
                val current = _uiState.value.profile
                val updatedNotes = if (replaceAll || current.customDossierNotes.isBlank()) {
                    clean.take(2000)
                } else {
                    val lines = current.customDossierNotes.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val merged = if (lines.any { it.equals(clean, ignoreCase = true) }) {
                        lines
                    } else {
                        lines + "- $clean"
                    }
                    merged.joinToString("\n").takeLast(2000)
                }
                val updatedProfile = current.copy(customDossierNotes = updatedNotes)
                database.saveProfile(updatedProfile)
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(profile = updatedProfile) }
                    recomputeSnapshot()
                }
            }
            "Saved to your permanent Executive Memory: \"$clean\"."
        }

        override fun syncDayBookNow(): Result<String> = runCatching {
            runBlocking(Dispatchers.IO) {
                val profile = _uiState.value.profile
                val res = withTimeout(25_000L) {
                    when {
                        profile.appsScriptUrl.startsWith("https://") ->
                            syncClient.syncFromAppsScript(profile.appsScriptUrl)
                        profile.spreadsheetId.isNotBlank() ->
                            syncClient.syncFromPublicSheetCsv(profile.spreadsheetId)
                        else -> Result.failure(IllegalStateException("Google Sheets Apps Script URL is not configured."))
                    }
                }
                val bundle = res.getOrThrow()
                database.saveFinancialBundle(
                    transactions = bundle.transactions,
                    ssf = bundle.ssfSummary,
                    earnings = bundle.earnings,
                    abbreviations = bundle.abbreviations,
                    hygiene = bundle.hygieneReport,
                    hasSplitItemsTab = bundle.hasSplitItemsTab
                )
                val merged = database.loadTransactions()
                withContext(Dispatchers.Main) {
                    lastDayBookSyncMillis = System.currentTimeMillis()
                    ssfCache = bundle.ssfSummary
                    earningsCache = bundle.earnings
                    hygieneCache = bundle.hygieneReport
                    _uiState.update {
                        it.copy(
                            transactions = merged,
                            syncStatusMessage = "Synced ${bundle.hygieneReport.uniqueDebitRows} unique rows (${bundle.hygieneReport.duplicatesRemoved} duplicates filtered)."
                        )
                    }
                    recomputeSnapshot()
                }
                val latestBal = merged.lastOrNull { it.accountType == AccountType.DEBIT }?.balance ?: 0.0
                "Synced Day Book live from Google Sheets: ${merged.size} total transactions (${bundle.hygieneReport.uniqueDebitRows} unique Debit rows). Latest liquid debit balance: ${ExecutiveAnalyticsEngine.formatMoney(profile.currencySymbol, latestBal)}."
            }
        }

        override fun upsertWorkProject(
            name: String,
            clientOrOrg: String?,
            category: String?,
            status: WorkProjectStatus?,
            completionPercent: Int?,
            pendingItems: String?,
            estimatedRevenue: Double?,
            directCost: Double?,
            dueDateIso: String?,
            notes: String?
        ): Result<String> = runCatching {
            val cleanName = name.trim()
            require(cleanName.isNotEmpty()) { "Project name is required." }
            runBlocking(Dispatchers.IO) {
                val existingList = database.loadWorkProjects()
                val existing = existingList.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
                    ?: existingList.firstOrNull { it.name.contains(cleanName, ignoreCase = true) }

                val nextPct = (completionPercent ?: existing?.completionPercent ?: if (status == WorkProjectStatus.COMPLETED) 100 else 0).coerceIn(0, 100)
                val nextStatus = when {
                    status != null -> status
                    nextPct >= 100 -> WorkProjectStatus.COMPLETED
                    existing != null -> existing.status
                    else -> WorkProjectStatus.ACTIVE
                }
                val updated = WorkProject(
                    id = existing?.id ?: "wp_${UUID.randomUUID().toString().take(8)}",
                    name = existing?.name ?: cleanName,
                    clientOrOrg = clientOrOrg ?: existing?.clientOrOrg.orEmpty(),
                    category = category ?: existing?.category.orEmpty().ifBlank { "Client Work" },
                    status = nextStatus,
                    completionPercent = nextPct,
                    pendingItems = pendingItems ?: existing?.pendingItems.orEmpty(),
                    estimatedRevenue = estimatedRevenue ?: existing?.estimatedRevenue ?: 0.0,
                    directCost = directCost ?: existing?.directCost ?: 0.0,
                    startDateIso = existing?.startDateIso.orEmpty().ifBlank {
                        LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                    },
                    dueDateIso = dueDateIso ?: existing?.dueDateIso.orEmpty(),
                    linkedSheetOrDocUrl = existing?.linkedSheetOrDocUrl.orEmpty(),
                    notes = notes ?: existing?.notes.orEmpty(),
                    updatedAtMillis = System.currentTimeMillis()
                )
                database.upsertWorkProject(updated)
                val reloaded = database.loadWorkProjects()
                withContext(Dispatchers.Main) {
                    workProjectsCache = reloaded
                    _uiState.update { it.copy(workProjects = reloaded) }
                    recomputeSnapshot()
                }
                val wsUrl = _uiState.value.profile.workWorkspaceUrl.trim()
                val syncNote = if (wsUrl.startsWith("https://")) {
                    workWorkspaceClient.pushProjectToAppsScript(wsUrl, updated).fold(
                        onSuccess = { " Synced to Google Sheets." },
                        onFailure = { " Saved locally." }
                    )
                } else ""
                val cur = _uiState.value.profile.currencySymbol
                "${if (existing == null) "Created" else "Updated"} project '${updated.name}' (${updated.status.label}, ${updated.completionPercent}% done, profit ${ExecutiveAnalyticsEngine.formatSignedMoney(cur, updated.netProfit)} / ${String.format(Locale.US, "%.1f%%", updated.marginPercent)} margin).$syncNote"
            }
        }

        override fun controlOnePlusMusic(
            action: String,
            query: String?,
            sleepMinutes: Int?
        ): Result<String> = runBlocking(Dispatchers.IO) {
            OnePlusMusicBridge.controlOnePlusMusic(
                context = getApplication(),
                action = action,
                query = query,
                sleepMinutes = sleepMinutes
            )
        }
    }

    private fun buildCloudCompactHeader(st: SecretaryUiState): String {
        val wp = st.snapshot.workPortfolio
        val dh = st.snapshot.digitalHabits
        val emailHeaderCount = if (st.profile.allowCloudReadEmail) " | Unread Emails: ${st.snapshot.unreadEmailsCount}" else " | Email Cloud Access: Disabled"
        val waHeaderCount = if (st.profile.allowCloudReadWhatsApp) " | WhatsApp: ${st.snapshot.activeWhatsAppChatsCount} chats (${st.snapshot.unreadWhatsAppCount} unread)" else " | WhatsApp Cloud Access: Disabled"
        return buildString {
            appendLine("Client: ${st.profile.userName} | Currency: ${st.profile.currencySymbol} | Active Month: ${st.snapshot.currentMonthKey}")
            appendLine("Live Balances: Liquid Debit ${ExecutiveAnalyticsEngine.formatMoney(st.profile.currencySymbol, st.snapshot.debitBalance)} | Credit Card ${ExecutiveAnalyticsEngine.formatMoney(st.profile.currencySymbol, st.snapshot.creditCardBalance)} | Investable Surplus ${ExecutiveAnalyticsEngine.formatMoney(st.profile.currencySymbol, st.snapshot.investableSurplus)}")
            appendLine("Ledger Rows Synced: ${st.transactions.size} | Today Steps: ${st.snapshot.todaySteps}/${st.profile.dailyStepGoal} | Open Tasks: ${st.snapshot.pendingTasks.size}$emailHeaderCount$waHeaderCount")
            if (wp.totalProjects > 0 || workDocumentsCache.isNotEmpty()) {
                appendLine("Work Portfolio: ${wp.activeCount} active / ${wp.upcomingCount} upcoming projects | Pending Items: ${wp.totalPendingItems} | Net Profit: ${ExecutiveAnalyticsEngine.formatSignedMoney(st.profile.currencySymbol, wp.totalProfit)} (${String.format(Locale.US, "%.1f%%", wp.overallMarginPct)} margin) | Synced Docs/Sheets: ${workDocumentsCache.size}")
            }
            if (st.profile.allowCloudReadDigitalHabits && (dh.hasAnyUsageData || dh.totalStoredActivityItems > 0)) {
                appendLine("Digital Habits: Focus ${dh.focusScorePct}% | Today Social ${dh.todaySocialMinutes}m (cap ${st.profile.dailySocialLimitMinutes}m) vs Work ${dh.todayWorkMinutes}m | Late-night ${dh.todayLateNightMinutes}m | Browsing/Watch items: ${dh.totalStoredActivityItems}")
            } else if (!st.profile.allowCloudReadDigitalHabits) {
                appendLine("Digital Habits Cloud Access: Disabled")
            }
            if (st.profile.appsScriptUrl.startsWith("https://")) {
                appendLine("Google Sheets Live Sync: Configured (use sync_day_book_now if user asks to re-check or refresh Google Sheets)")
            }
        }
    }

    fun generateExecutiveBriefing() {
        if (_uiState.value.isGeneratingBriefing) return

        viewModelScope.launch {
            runWithBusyFlag(
                setBusy = { busy -> _uiState.update { it.copy(isGeneratingBriefing = busy) } }
            ) {
                try {
                    val st = _uiState.value
                    val activeBrain = resolveAdvisorBrain(st.profile, st.engineState.isReady)
                    val prompt = "Deliver my concise Executive Briefing covering: 1) Today's Schedule, Work Projects & Urgent Emails, 2) Financial Health & Cash Flow, 3) Physical Health & Digital Focus Habits, and 4) Top 2 concrete actions for today."
                    val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(
                        snapshot = st.snapshot,
                        profile = st.profile,
                        recentTransactions = st.transactions
                    )
                    val actionDelegate = createAdvisorActionDelegate()
                    val cloudHeader = buildCloudCompactHeader(st)
                    fun buildToolBox(isCloud: Boolean) = AdvisorToolBox(
                        snapshot = st.snapshot,
                        profile = st.profile,
                        transactions = st.transactions,
                        actionDelegate = actionDelegate,
                        workProjects = workProjectsCache,
                        workDocuments = workDocumentsCache,
                        whatsappMessages = whatsappMessagesCache,
                        appUsageRecords = appUsageRecordsCache,
                        digitalActivityItems = digitalActivityItemsCache,
                        isCloudRequest = isCloud
                    )

                    val maxBriefingEntries = (st.transactions.size * 2).coerceAtLeast(250)
                    fun auditBriefingCandidate(raw: String?, referenceCorpus: String, isLocalGemma: Boolean): String? {
                        val text = raw?.trim().orEmpty()
                        if (text.isEmpty()) return null
                        if (ExecutiveAnalyticsEngine.isDegenerateLlmOutput(text, referenceCorpus) ||
                            ExecutiveAnalyticsEngine.hasImpossibleStepCount(text, referenceCorpus) ||
                            EmailNotificationClassifier.isHiddenPrivacyPlaceholder(text)
                        ) {
                            return null
                        }
                        if (!isLocalGemma) return text
                        val audit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
                            raw = text,
                            referenceText = referenceCorpus,
                            strictReferenceGrounding = true,
                            isStreamingPartial = false,
                            currencySymbol = st.profile.currencySymbol,
                            hasVerifiedHeaderAbove = false,
                            maxPlausibleEntryCount = maxBriefingEntries
                        )
                        return if (audit.hasIntegrityFailure) null else audit.sanitizedText.trim().ifBlank { null }
                    }

                    val generatedText: String? = when (activeBrain) {
                        ResolvedAdvisorBrain.GEMINI_CLOUD -> {
                            val cloudBox = buildToolBox(isCloud = true)
                            val cloudRaw = geminiCloudAdvisor.generateConsultation(
                                profile = st.profile,
                                compactContextHeader = cloudHeader,
                                recentTurns = emptyList(),
                                userQuestion = prompt,
                                toolBox = cloudBox
                            ).getOrNull()?.text
                            auditBriefingCandidate(
                                raw = cloudRaw,
                                referenceCorpus = "$dossier\n${cloudBox.executedReferenceCorpus()}",
                                isLocalGemma = false
                            ) ?: if (st.engineState.isReady) {
                                val localFallbackBox = buildToolBox(isCloud = false)
                                val localRaw = gemmaEngine.generateConsultation(
                                    profile = st.profile,
                                    dossierContext = dossier,
                                    recentHistorySummary = "",
                                    userPrompt = prompt,
                                    toolBox = localFallbackBox,
                                    onTokenChunk = { partial ->
                                        val corpus = "$dossier\n${localFallbackBox.executedReferenceCorpus()}"
                                        val sanitized = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                            raw = partial,
                                            referenceText = corpus,
                                            strictReferenceGrounding = true,
                                            isStreamingPartial = true,
                                            currencySymbol = st.profile.currencySymbol
                                        )
                                        val safePartial = ExecutiveAnalyticsEngine.stripDegenerateTail(sanitized, corpus)
                                        _uiState.update { it.copy(briefingText = safePartial) }
                                    }
                                ).getOrNull()?.text
                                auditBriefingCandidate(
                                    raw = localRaw,
                                    referenceCorpus = "$dossier\n${localFallbackBox.executedReferenceCorpus()}",
                                    isLocalGemma = true
                                )
                            } else null
                        }
                        ResolvedAdvisorBrain.OPENAI_COMPATIBLE -> {
                            val cloudBox = buildToolBox(isCloud = true)
                            val cloudRaw = openAiCloudAdvisor.generateConsultation(
                                profile = st.profile,
                                compactContextHeader = cloudHeader,
                                recentTurns = emptyList(),
                                userQuestion = prompt,
                                toolBox = cloudBox
                            ).getOrNull()?.text
                            auditBriefingCandidate(
                                raw = cloudRaw,
                                referenceCorpus = "$dossier\n${cloudBox.executedReferenceCorpus()}",
                                isLocalGemma = false
                            )
                        }
                        ResolvedAdvisorBrain.LOCAL_LITERT -> {
                            val localBox = buildToolBox(isCloud = false)
                            val localRaw = gemmaEngine.generateConsultation(
                                profile = st.profile,
                                dossierContext = dossier,
                                recentHistorySummary = "",
                                userPrompt = prompt,
                                toolBox = localBox,
                                onTokenChunk = { partial ->
                                    val corpus = "$dossier\n${localBox.executedReferenceCorpus()}"
                                    val sanitized = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                        raw = partial,
                                        referenceText = corpus,
                                        strictReferenceGrounding = true,
                                        isStreamingPartial = true,
                                        currencySymbol = st.profile.currencySymbol
                                    )
                                    val safePartial = ExecutiveAnalyticsEngine.stripDegenerateTail(sanitized, corpus)
                                    _uiState.update { it.copy(briefingText = safePartial) }
                                }
                            ).getOrNull()?.text
                            auditBriefingCandidate(
                                raw = localRaw,
                                referenceCorpus = "$dossier\n${localBox.executedReferenceCorpus()}",
                                isLocalGemma = true
                            )
                        }
                        ResolvedAdvisorBrain.DETERMINISTIC -> null
                    }

                    val finalBrief = generatedText?.takeIf { it.isNotBlank() }
                        ?: ExecutiveAnalyticsEngine.buildDeterministicBriefing(st.snapshot, st.profile)
                    database.saveLatestBriefing(finalBrief)
                    _uiState.update { it.copy(briefingText = finalBrief) }
                    if (st.profile.voiceBriefingEnabled) speakText(finalBrief)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Throwable) {
                    _uiState.update { it.copy(statusToast = "Briefing failed: ${err.localizedMessage ?: "Unknown error"}") }
                }
            }
        }
    }

    fun sendConsultationMessage(userText: String) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty() || _uiState.value.isGeneratingChat) return

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            val userMsg = ChatMessage(
                id = "u_${UUID.randomUUID().toString().take(8)}",
                role = ChatRole.USER,
                content = trimmed
            )
            database.saveChatMessage(userMsg)
            val updatedHistory = _uiState.value.chatMessages + userMsg
            _uiState.update {
                it.copy(
                    chatMessages = updatedHistory,
                    isGeneratingChat = true,
                    isThinkingChat = true,
                    advisorThinkingStatus = "Analyzing your request...",
                    streamingReply = ""
                )
            }

            val st = _uiState.value
            val recentContextHint = updatedHistory.dropLast(1).takeLast(3).joinToString(" ") { m ->
                m.content.take(260)
            }
            val ledgerQueryMatch = LedgerQueryEngine.tryAnswerQuery(
                userQuery = trimmed,
                transactions = st.transactions,
                currency = st.profile.currencySymbol
            )
            val verifiedFacts = ExecutiveAnalyticsEngine.buildVerifiedFactsBlock(
                userQuery = trimmed,
                snapshot = st.snapshot,
                profile = st.profile,
                transactions = st.transactions,
                recentContextHint = recentContextHint
            )
            try {
                val activeBrain = resolveAdvisorBrain(st.profile, st.engineState.isReady)
                val isCloudBrain = activeBrain == ResolvedAdvisorBrain.GEMINI_CLOUD ||
                    activeBrain == ResolvedAdvisorBrain.OPENAI_COMPATIBLE

                // For Offline/Deterministic modes, answer explicit "exact amount only" and pure factual
                // ledger total lookups immediately from verified local ledger math (instant, zero FP16
                // digit glitches). For Cloud Assistants, let the frontier model run SQL/action tools directly!
                if (!isCloudBrain &&
                    ledgerQueryMatch != null &&
                    ledgerQueryMatch.entryCount > 0 &&
                    (ledgerQueryMatch.exactOnlyMode || LedgerQueryEngine.isPureFactualLookupRequest(trimmed))
                ) {
                    val exactMsg = ChatMessage(
                        id = "a_${UUID.randomUUID().toString().take(8)}",
                        role = ChatRole.ASSISTANT,
                        content = ledgerQueryMatch.conciseAnswer,
                        engineTag = "Verified Exact Ledger"
                    )
                    database.saveChatMessage(exactMsg)
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + exactMsg,
                            isGeneratingChat = false,
                            isThinkingChat = false,
                            advisorThinkingStatus = null,
                            streamingReply = ""
                        )
                    }
                    if (_uiState.value.profile.voiceBriefingEnabled) speakText(exactMsg.content, exactMsg.id)
                    return@launch
                }

                val historyTurns = updatedHistory.dropLast(1).takeLast(6).map { m ->
                    val cleanedText = m.content
                        .replace(Regex("\\*\\*Verified Figures\\*\\*\\s*"), "")
                        .replace(Regex("\\*\\*[A-Za-z]+'s Advice\\*\\*\\s*"), "")
                        .trim()
                    AdvisorTurnHistoryItem(role = m.role, text = cleanedText)
                }
                val actionDelegate = createAdvisorActionDelegate()
                val toolBox = AdvisorToolBox(
                    snapshot = st.snapshot,
                    profile = st.profile,
                    transactions = st.transactions,
                    actionDelegate = actionDelegate,
                    workProjects = workProjectsCache,
                    workDocuments = workDocumentsCache,
                    whatsappMessages = whatsappMessagesCache,
                    appUsageRecords = appUsageRecordsCache,
                    digitalActivityItems = digitalActivityItemsCache,
                    isCloudRequest = isCloudBrain,
                    onToolExecuting = { status ->
                        _uiState.update { it.copy(advisorThinkingStatus = status) }
                    }
                )

                var cloudFallbackNote: String? = null
                if (isCloudBrain) {
                    val compactHeader = buildCloudCompactHeader(st)
                    val cloudResult = when (activeBrain) {
                        ResolvedAdvisorBrain.GEMINI_CLOUD -> geminiCloudAdvisor.generateConsultation(
                            profile = st.profile,
                            compactContextHeader = compactHeader,
                            recentTurns = historyTurns,
                            userQuestion = trimmed,
                            toolBox = toolBox,
                            onStatusUpdate = { status ->
                                _uiState.update { it.copy(advisorThinkingStatus = status) }
                            }
                        )
                        ResolvedAdvisorBrain.OPENAI_COMPATIBLE -> openAiCloudAdvisor.generateConsultation(
                            profile = st.profile,
                            compactContextHeader = compactHeader,
                            recentTurns = historyTurns,
                            userQuestion = trimmed,
                            toolBox = toolBox,
                            onStatusUpdate = { status ->
                                _uiState.update { it.copy(advisorThinkingStatus = status) }
                            }
                        )
                        ResolvedAdvisorBrain.LOCAL_LITERT, ResolvedAdvisorBrain.DETERMINISTIC ->
                            Result.failure(IllegalStateException("No cloud brain active"))
                    }
                    if (cloudResult.isSuccess) {
                        val out = cloudResult.getOrThrow()
                        val cloudCorpus = "$verifiedFacts\n${toolBox.executedReferenceCorpus()}"
                        if (ExecutiveAnalyticsEngine.isDegenerateLlmOutput(out.text, cloudCorpus) ||
                            ExecutiveAnalyticsEngine.hasImpossibleStepCount(out.text, cloudCorpus)
                        ) {
                            cloudFallbackNote = "Cloud reply failed integrity check"
                        } else {
                            val assistantMsg = ChatMessage(
                                id = "a_${UUID.randomUUID().toString().take(8)}",
                                role = ChatRole.ASSISTANT,
                                content = out.text,
                                engineTag = out.engineTag,
                                tokensPerSec = out.tokensPerSec
                            )
                            database.saveChatMessage(assistantMsg)
                            _uiState.update {
                                it.copy(
                                    chatMessages = it.chatMessages + assistantMsg,
                                    isGeneratingChat = false,
                                    isThinkingChat = false,
                                    advisorThinkingStatus = null,
                                    streamingReply = ""
                                )
                            }
                            if (_uiState.value.profile.voiceBriefingEnabled) speakText(assistantMsg.content, assistantMsg.id)
                            return@launch
                        }
                    } else {
                        cloudFallbackNote = cloudResult.exceptionOrNull()?.localizedMessage ?: "Cloud Assistant unavailable"
                    }
                }

                if (st.engineState.isReady && (activeBrain == ResolvedAdvisorBrain.LOCAL_LITERT || cloudFallbackNote != null)) {
                    val hasDirectVerifiedMatch = (ledgerQueryMatch != null && ledgerQueryMatch.entryCount > 0) ||
                        (ExecutiveAnalyticsEngine.isSsfLoanQuery(trimmed, recentContextHint, st.snapshot) &&
                            SsfLoanPayoffPlanner.parseCustomQuery(trimmed) != null)
                    val verifiedHeader = if (hasDirectVerifiedMatch) {
                        "**Verified Figures**\n$verifiedFacts\n\n**${st.profile.secretaryName}'s Advice**\n"
                    } else {
                        ""
                    }
                    if (verifiedHeader.isNotEmpty()) {
                        _uiState.update { it.copy(streamingReply = verifiedHeader) }
                    }

                    val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(
                        snapshot = st.snapshot,
                        profile = st.profile,
                        recentTransactions = st.transactions,
                        userQuery = trimmed,
                        recentContextHint = recentContextHint
                    )
                    val adviceMarker = "**${st.profile.secretaryName}'s Advice**"
                    val recentTurnsSummary = updatedHistory.dropLast(1).takeLast(4).joinToString("\n") { m ->
                        val speaker = if (m.role == ChatRole.USER) "Client" else st.profile.secretaryName
                        val snippet = if (m.role == ChatRole.ASSISTANT && m.content.contains(adviceMarker)) {
                            m.content.substringAfter(adviceMarker).trim()
                        } else {
                            m.content.trim()
                        }.replace(Regex("\\s+"), " ").take(200)
                        "$speaker: $snippet"
                    }

                    val groundedPrompt = buildString {
                        appendLine("Client question: $trimmed")
                        if (hasDirectVerifiedMatch) {
                            appendLine()
                            appendLine("NOTE: Exact verified figures for this specific query are already displayed right above your reply. Add ONLY 1–2 concise, directly relevant insights or next actions — do NOT repeat unrelated sections (such as emails or steps) or invent extra figures.")
                        } else {
                            appendLine()
                            appendLine("Use the available local tools (`query_ledger_totals`, `search_transactions`, `run_sql_query`, `get_balance_sheet`, `get_ssf_payoff_plan`, `get_health_and_schedule`, `get_nepal_market_radar`, or action tools like `create_task_reminder`, `complete_task`, `log_expense_or_income`, `remember_preference_or_note`, `sync_day_book_now`) whenever needed. Answer the client's exact request directly.")
                        }
                    }

                    val localToolBox = AdvisorToolBox(
                        snapshot = st.snapshot,
                        profile = st.profile,
                        transactions = st.transactions,
                        actionDelegate = actionDelegate,
                        workProjects = workProjectsCache,
                        workDocuments = workDocumentsCache,
                        whatsappMessages = whatsappMessagesCache,
                        appUsageRecords = appUsageRecordsCache,
                        digitalActivityItems = digitalActivityItemsCache,
                        isCloudRequest = false,
                        onToolExecuting = { status ->
                            _uiState.update { it.copy(advisorThinkingStatus = status) }
                        }
                    )
                    val result = gemmaEngine.generateConsultation(
                        profile = st.profile,
                        dossierContext = dossier,
                        recentHistorySummary = recentTurnsSummary,
                        userPrompt = groundedPrompt,
                        recentTurns = historyTurns,
                        toolBox = localToolBox,
                        onTokenChunk = { partial ->
                            val referenceCorpus = "$verifiedFacts\n$dossier\n${localToolBox.executedReferenceCorpus()}"
                            val cleaned = ExecutiveAnalyticsEngine.stripDegenerateTail(
                                ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                    raw = partial,
                                    referenceText = referenceCorpus,
                                    strictReferenceGrounding = true,
                                    isStreamingPartial = true,
                                    currencySymbol = st.profile.currencySymbol,
                                    hasVerifiedHeaderAbove = hasDirectVerifiedMatch
                                ),
                                referenceText = referenceCorpus
                            )
                            _uiState.update {
                                it.copy(
                                    isThinkingChat = cleaned.isBlank(),
                                    streamingReply = verifiedHeader + cleaned
                                )
                            }
                        }
                    )

                    val assistantMsg = result.fold(
                        onSuccess = { out ->
                            val referenceCorpus = "$verifiedFacts\n$dossier\n${localToolBox.executedReferenceCorpus()}"
                            val audit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
                                raw = out.text,
                                referenceText = referenceCorpus,
                                strictReferenceGrounding = true,
                                isStreamingPartial = false,
                                currencySymbol = st.profile.currencySymbol,
                                hasVerifiedHeaderAbove = hasDirectVerifiedMatch,
                                maxPlausibleEntryCount = (st.transactions.size * 2).coerceAtLeast(250)
                            )
                            val fallbackPrefix = cloudFallbackNote?.let { "(Cloud fallback: $it)\n\n" }.orEmpty()
                            val guardedMessage = when {
                                audit.hasIntegrityFailure && localToolBox.executedCalls().isNotEmpty() -> {
                                    val exactToolsSummary = localToolBox.formatExecutedCallsForUser()
                                    ChatMessage(
                                        id = "a_${UUID.randomUUID().toString().take(8)}",
                                        role = ChatRole.ASSISTANT,
                                        content = "$fallbackPrefix$exactToolsSummary",
                                        engineTag = "Verified Local Tool Output",
                                        tokensPerSec = out.tokensPerSec
                                    )
                                }
                                audit.hasIntegrityFailure && hasDirectVerifiedMatch -> {
                                    ChatMessage(
                                        id = "a_${UUID.randomUUID().toString().take(8)}",
                                        role = ChatRole.ASSISTANT,
                                        content = "$fallbackPrefix**Verified Figures**\n$verifiedFacts",
                                        engineTag = "Verified Exact Ledger",
                                        tokensPerSec = out.tokensPerSec
                                    )
                                }
                                audit.hasIntegrityFailure -> {
                                    val detReply = ExecutiveAnalyticsEngine.buildDeterministicReply(
                                        userQuery = trimmed,
                                        snapshot = st.snapshot,
                                        profile = st.profile,
                                        transactions = st.transactions,
                                        recentContextHint = recentContextHint
                                    )
                                    ChatMessage(
                                        id = "a_${UUID.randomUUID().toString().take(8)}",
                                        role = ChatRole.ASSISTANT,
                                        content = "$fallbackPrefix$detReply",
                                        engineTag = "Verified Deterministic"
                                    )
                                }
                                else -> {
                                    val cleanedAdvice = audit.sanitizedText.trim()
                                    val toolBadge = when {
                                        out.toolsUsed.isNotEmpty() ->
                                            " · ${out.toolsUsed.size} Tool${if (out.toolsUsed.size == 1) "" else "s"}"
                                        hasDirectVerifiedMatch -> " · Grounded"
                                        else -> ""
                                    }
                                    ChatMessage(
                                        id = "a_${UUID.randomUUID().toString().take(8)}",
                                        role = ChatRole.ASSISTANT,
                                        content = "$fallbackPrefix$verifiedHeader$cleanedAdvice",
                                        engineTag = "${out.engineTag}$toolBadge",
                                        tokensPerSec = out.tokensPerSec
                                    )
                                }
                            }
                            guardedMessage
                        },
                        onFailure = { err ->
                            val safeFallback = if (localToolBox.executedCalls().isNotEmpty()) {
                                localToolBox.formatExecutedCallsForUser()
                            } else {
                                verifiedFacts
                            }
                            ChatMessage(
                                id = "a_${UUID.randomUUID().toString().take(8)}",
                                role = ChatRole.ASSISTANT,
                                content = "$safeFallback\n\n(Local model note: ${err.localizedMessage})",
                                engineTag = "Verified Deterministic"
                            )
                        }
                    )

                    database.saveChatMessage(assistantMsg)
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + assistantMsg,
                            isGeneratingChat = false,
                            isThinkingChat = false,
                            advisorThinkingStatus = null,
                            streamingReply = ""
                        )
                    }
                    if (_uiState.value.profile.voiceBriefingEnabled) speakText(assistantMsg.content, assistantMsg.id)
                } else {
                    val replyText = ExecutiveAnalyticsEngine.buildDeterministicReply(
                        userQuery = trimmed,
                        snapshot = st.snapshot,
                        profile = st.profile,
                        transactions = st.transactions,
                        recentContextHint = recentContextHint
                    )
                    val finalContent = if (cloudFallbackNote != null) {
                        "$replyText\n\n(Cloud note: $cloudFallbackNote)"
                    } else replyText
                    val assistantMsg = ChatMessage(
                        id = "a_${UUID.randomUUID().toString().take(8)}",
                        role = ChatRole.ASSISTANT,
                        content = finalContent,
                        engineTag = "Deterministic Consultant"
                    )
                    database.saveChatMessage(assistantMsg)
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + assistantMsg,
                            isGeneratingChat = false,
                            isThinkingChat = false,
                            advisorThinkingStatus = null,
                            streamingReply = ""
                        )
                    }
                    if (_uiState.value.profile.voiceBriefingEnabled) speakText(assistantMsg.content, assistantMsg.id)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val fallbackMsg = ChatMessage(
                    id = "a_${UUID.randomUUID().toString().take(8)}",
                    role = ChatRole.ASSISTANT,
                    content = "$verifiedFacts\n\n(Recovered via Verified Deterministic Engine: ${t.localizedMessage ?: "temporary runtime error"})",
                    engineTag = "Verified Deterministic"
                )
                runCatching { database.saveChatMessage(fallbackMsg) }
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + fallbackMsg,
                        isGeneratingChat = false,
                        isThinkingChat = false,
                        advisorThinkingStatus = null,
                        streamingReply = ""
                    )
                }
            } finally {
                _uiState.update {
                    if (it.isGeneratingChat || it.isThinkingChat || it.streamingReply.isNotEmpty() || it.advisorThinkingStatus != null) {
                        it.copy(isGeneratingChat = false, isThinkingChat = false, advisorThinkingStatus = null, streamingReply = "")
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        voiceEngine.stop()
        val partial = _uiState.value.streamingReply.trim()
        if (partial.isNotEmpty()) {
            viewModelScope.launch {
                val partialMsg = ChatMessage(
                    id = "a_${UUID.randomUUID().toString().take(8)}",
                    role = ChatRole.ASSISTANT,
                    content = "$partial [stopped]",
                    engineTag = _uiState.value.engineState.activeBackendLabel
                )
                database.saveChatMessage(partialMsg)
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + partialMsg,
                        isGeneratingChat = false,
                        isThinkingChat = false,
                        streamingReply = ""
                    )
                }
            }
        } else {
            _uiState.update { it.copy(isGeneratingChat = false, isThinkingChat = false, streamingReply = "") }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            database.clearChatHistory()
            _uiState.update { it.copy(chatMessages = emptyList(), streamingReply = "") }
        }
    }

    fun checkForOtaUpdate(silent: Boolean = false) {
        val profile = _uiState.value.profile
        if (_uiState.value.otaState.isChecking) return
        viewModelScope.launch {
            try {
                _uiState.update {
                    it.copy(
                        otaState = it.otaState.copy(
                            isChecking = true,
                            statusMessage = if (silent) it.otaState.statusMessage else "Checking GitHub Releases..."
                        )
                    )
                }
                val result = otaManager.checkForUpdate(
                    repoSlug = profile.githubRepo,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    githubToken = profile.githubToken
                )
                result.onSuccess { release ->
                    val needsInstallPermission = !otaManager.canRequestPackageInstalls()
                    val staleCachedPath = _uiState.updateAndGetResult { current ->
                        val oldOtaState = current.otaState
                        val updatedOtaState = oldOtaState.withAvailableRelease(release).copy(
                            isChecking = false,
                            needsInstallPermission = needsInstallPermission,
                            statusMessage = when {
                                release != null -> {
                                    val sizeLabel = if (release.apkSizeBytes > 0L) {
                                        " (${release.apkSizeBytes / (1024L * 1024L)} MB)"
                                    } else {
                                        " (SHA-256 verified)"
                                    }
                                    "Update v${release.versionName} is ready$sizeLabel."
                                }
                                !silent -> "You are on the latest version (v${BuildConfig.VERSION_NAME})."
                                else -> null
                            }
                        )
                        val stalePath = oldOtaState.downloadedApkPath
                            .takeIf { it != updatedOtaState.downloadedApkPath }
                        current.copy(otaState = updatedOtaState) to stalePath
                    }
                    otaManager.deleteCachedApk(staleCachedPath)
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            otaState = it.otaState.copy(
                                isChecking = false,
                                statusMessage = if (silent) null else (err.localizedMessage ?: "Update check failed.")
                            )
                        )
                    }
                }
            } finally {
                _uiState.update { current ->
                    if (!current.otaState.isChecking) current else {
                        current.copy(otaState = current.otaState.copy(isChecking = false))
                    }
                }
            }
        }
    }

    fun downloadAndInstallOtaUpdate(
        onLaunchInstaller: (File) -> Unit,
        onNeedInstallPermission: () -> Unit
    ) {
        val st = _uiState.value
        val release = st.otaState.availableRelease ?: return
        if (st.otaState.isDownloading) return
        val requestedReleaseIdentity = OtaUpdateManager.releaseIdentity(release)

        viewModelScope.launch {
            if (_uiState.value.otaState.availableRelease?.let { OtaUpdateManager.releaseIdentity(it) } != requestedReleaseIdentity) {
                return@launch
            }

            try {
                val currentOtaState = _uiState.value.otaState
                val existingPath = currentOtaState.downloadedApkPath
                _uiState.update {
                    it.copy(
                        otaState = it.otaState.copy(
                            isDownloading = true,
                            statusMessage = if (existingPath != null) "Verifying downloaded APK..." else "Downloading v${release.versionName}..."
                        )
                    )
                }

                val cachedReleaseMatches = currentOtaState.downloadedApkReleaseIdentity == requestedReleaseIdentity
                if (existingPath != null && cachedReleaseMatches &&
                    otaManager.verifyCachedApk(File(existingPath), release)
                ) {
                    if (_uiState.value.otaState.availableRelease?.let { OtaUpdateManager.releaseIdentity(it) } != requestedReleaseIdentity) {
                        return@launch
                    }
                    val canInstall = otaManager.canRequestPackageInstalls()
                    _uiState.update {
                        it.copy(
                            otaState = it.otaState.copy(
                                needsInstallPermission = !canInstall,
                                statusMessage = if (canInstall) {
                                    "Verified APK ready. Opening Android installer..."
                                } else {
                                    "Verified APK downloaded. Allow 'Install unknown apps' for Digital Companion, then tap Install."
                                }
                            )
                        )
                    }
                    if (canInstall) onLaunchInstaller(File(existingPath)) else onNeedInstallPermission()
                    return@launch
                }

                if (existingPath != null) {
                    otaManager.deleteCachedApk(existingPath)
                    _uiState.update {
                        it.copy(
                            otaState = it.otaState.copy(
                                downloadedApkPath = null,
                                downloadedApkReleaseIdentity = null
                            )
                        )
                    }
                }

                if (_uiState.value.otaState.availableRelease?.let { OtaUpdateManager.releaseIdentity(it) } != requestedReleaseIdentity) {
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        otaState = it.otaState.copy(
                            downloadProgress = 0f,
                            statusMessage = "Downloading v${release.versionName}..."
                        )
                    )
                }

                val res = otaManager.downloadReleaseApk(
                    release = release,
                    githubToken = st.profile.githubToken,
                    onProgress = { pct ->
                        _uiState.update { cur ->
                            cur.copy(otaState = cur.otaState.copy(downloadProgress = pct))
                        }
                    }
                )
                res.onSuccess { apkFile ->
                    val currentReleaseIdentity = _uiState.value.otaState.availableRelease
                        ?.let { OtaUpdateManager.releaseIdentity(it) }
                    if (currentReleaseIdentity != requestedReleaseIdentity) {
                        otaManager.deleteCachedApk(apkFile.absolutePath)
                        _uiState.update {
                            it.copy(
                                otaState = it.otaState.copy(
                                    downloadProgress = 0f,
                                    downloadedApkPath = null,
                                    downloadedApkReleaseIdentity = null,
                                    statusMessage = "Release changed during download. Check for updates again."
                                )
                            )
                        }
                        return@onSuccess
                    }
                    val canInstall = otaManager.canRequestPackageInstalls()
                    _uiState.update {
                        it.copy(
                            otaState = it.otaState.copy(
                                downloadProgress = 1f,
                                downloadedApkPath = apkFile.absolutePath,
                                downloadedApkReleaseIdentity = requestedReleaseIdentity,
                                needsInstallPermission = !canInstall,
                                statusMessage = if (canInstall) {
                                    "Verified APK ready. Opening Android installer..."
                                } else {
                                    "Verified APK downloaded. Allow 'Install unknown apps' for Digital Companion, then tap Install."
                                }
                            )
                        )
                    }
                    if (canInstall) onLaunchInstaller(apkFile) else onNeedInstallPermission()
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            otaState = it.otaState.copy(
                                statusMessage = "Download failed: ${err.localizedMessage ?: "Unknown error."}"
                            )
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                _uiState.update {
                    it.copy(
                        otaState = it.otaState.copy(
                            statusMessage = "Download failed: ${err.localizedMessage ?: "Unknown error."}"
                        )
                    )
                }
            } finally {
                _uiState.update { current ->
                    val completedOtaState = current.otaState.withDownloadFinished()
                    if (completedOtaState == current.otaState) current else current.copy(otaState = completedOtaState)
                }
            }
        }
    }

    private fun speakText(text: String, messageId: String? = null) {
        voiceEngine.speak(text, _uiState.value.profile, messageId)
    }

    override fun onCleared() {
        super.onCleared()
        stepTracker.stopHardwareSensor()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            shutdownViewModelResources(
                stopAndDrainSteps = { stepTracker.stopAndDrainPersistence() },
                releaseVoice = { voiceEngine.release() },
                unloadGemma = { gemmaEngine.unload() },
                closeDatabase = { database.close() }
            )
        }
    }
}
