package com.personalsecretary.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personalsecretary.app.BuildConfig
import com.personalsecretary.app.ai.GemmaAdvisorEngine
import com.personalsecretary.app.ai.GemmaEngineState
import com.personalsecretary.app.voice.ClaraVoiceEngine
import com.personalsecretary.app.voice.VoiceEngineState
import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.CalendarEventItem
import com.personalsecretary.app.data.ChatMessage
import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.DailyStepRecord
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.DayBookSyncClient
import com.personalsecretary.app.data.EarningEntry
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.EmailAlertTag
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.HealthVitalsSummary
import com.personalsecretary.app.data.InsightSeverity
import com.personalsecretary.app.data.LedgerQueryEngine
import com.personalsecretary.app.data.NepalMarketSnapshot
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
import com.personalsecretary.app.health.OnePlusStepTracker
import com.personalsecretary.app.health.StepPermissionStatus
import com.personalsecretary.app.mail.EmailNotificationAccessHelper
import com.personalsecretary.app.mail.EmailNotificationEvents
import com.personalsecretary.app.market.NepalMarketClient
import com.personalsecretary.app.media.SecretaryMediaStore
import com.personalsecretary.app.schedule.DeviceCalendarReader
import com.personalsecretary.app.schedule.TaskReminderScheduler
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
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SecretaryUiState(
    val profile: SecretaryProfile = SecretaryProfile(),
    val snapshot: ExecutiveSnapshot = ExecutiveSnapshot(),
    val transactions: List<TransactionRecord> = emptyList(),
    val tasks: List<SecretaryTask> = emptyList(),
    val calendarPermissionGranted: Boolean = false,
    val emailAlerts: List<EmailAlertItem> = emptyList(),
    val notificationAccessGranted: Boolean = false,
    val chatMessages: List<ChatMessage> = emptyList(),
    val streamingReply: String = "",
    val isGeneratingChat: Boolean = false,
    val isThinkingChat: Boolean = false,
    val briefingText: String = "",
    val isGeneratingBriefing: Boolean = false,
    val isSyncingFinances: Boolean = false,
    val isScanningMarket: Boolean = false,
    val syncStatusMessage: String? = null,
    val stepPermissions: StepPermissionStatus = StepPermissionStatus(),
    val engineState: GemmaEngineState = GemmaEngineState(),
    val voiceState: VoiceEngineState = VoiceEngineState(),
    val videoSlots: Map<String, String> = emptyMap(),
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
            activeAlertReason != null &&
                videoSlots.containsKey(SecretaryVideoSlot.ALERT.slotKey) -> SecretaryVideoSlot.ALERT
            else -> SecretaryVideoSlot.IDLE
        }
}

class SecretaryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = SecretaryDatabase(application)
    private val syncClient = DayBookSyncClient()
    private val marketClient = NepalMarketClient()
    private val mediaStore = SecretaryMediaStore(application)
    private val calendarReader = DeviceCalendarReader(application)
    val stepTracker = OnePlusStepTracker(application, database, viewModelScope)
    val otaManager = OtaUpdateManager(application)
    private val gemmaEngine = GemmaAdvisorEngine(application)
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
    private var emailAlertsCache = emptyList<EmailAlertItem>()
    private var marketSnapshotCache = NepalMarketSnapshot()
    private var lastDayBookSyncMillis: Long = 0L

    private var generationJob: Job? = null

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
            val txns = database.loadTransactions()
            ssfCache = database.loadSsfSummary()
            earningsCache = database.loadEarnings()
            hygieneCache = database.loadHygieneReport()
            stepsCache = database.loadStepRecords(60)
            hourlyStepsCache = database.loadHourlySteps()
            healthVitalsCache = database.loadHealthVitals()
            tasksCache = database.loadTasks()
            emailAlertsCache = database.loadEmailAlerts(100)
            marketSnapshotCache = database.loadMarketSnapshot()
            lastDayBookSyncMillis = database.loadLastDayBookSyncMillis()
            val calGranted = calendarReader.isCalendarPermissionGranted()
            val notifAccess = EmailNotificationAccessHelper.isNotificationAccessGranted(getApplication())
            calendarEventsCache = if (calGranted) calendarReader.loadUpcomingEvents(7) else emptyList()
            TaskReminderScheduler.rescheduleAllPending(getApplication(), tasksCache)
            val chat = database.loadChatMessages(80)
            val videos = database.loadVideoSlots()
            val briefing = database.loadLatestBriefing()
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
                    calendarPermissionGranted = calGranted,
                    emailAlerts = emailAlertsCache,
                    notificationAccessGranted = notifAccess,
                    chatMessages = chat,
                    videoSlots = videos,
                    briefingText = briefing,
                    detectedModels = detected
                )
            }
            recomputeSnapshot()
            refreshPermissionsAndSteps()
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
            marketSnapshot = marketSnapshotCache
        )
        _uiState.update { it.copy(snapshot = snap) }
    }

    fun onForegroundResume() {
        stepTracker.startHardwareSensorIfPermitted()
        refreshPermissionsAndSteps()
        refreshScheduleAndCalendar()
        refreshEmailInbox()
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
        refreshPermissionsAndSteps()
        refreshScheduleAndCalendar()
        refreshEmailInbox()
        refreshNepalMarket(silent = true)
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
            val cleanCat = when {
                validSplits.isNotEmpty() && existing?.accountType == AccountType.DEBIT -> "Split"
                newCategory.trim().isNotBlank() &&
                    !newCategory.equals("Uncategorized", ignoreCase = true) -> newCategory.trim()
                dominantSplitCat != null -> dominantSplitCat
                else -> "Uncategorized"
            }

            database.updateTransactionDetails(
                txId = txId,
                newDescription = cleanDesc,
                newCategory = cleanCat,
                splits = validSplits,
                txFingerprint = existing?.fingerprintKey()
            )
            val updated = database.loadTransactions()
            val scriptUrl = _uiState.value.profile.appsScriptUrl
            val shouldSyncRemote = existing != null && scriptUrl.startsWith("https://")
            val splitSuffix = if (validSplits.isNotEmpty()) " (${validSplits.size} split items)" else ""
            _uiState.update {
                it.copy(
                    transactions = updated,
                    statusToast = if (shouldSyncRemote) {
                        "Saved '$cleanCat'$splitSuffix locally — syncing to Google Sheets..."
                    } else {
                        "Updated entry as '$cleanCat'$splitSuffix."
                    }
                )
            }
            recomputeSnapshot()

            if (existing != null && scriptUrl.startsWith("https://")) {
                val isDebitSheet = existing.accountType == AccountType.DEBIT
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
                    newCategory = if (isDebitSheet && validSplits.isNotEmpty()) "" else cleanCat,
                    splits = if (isDebitSheet) validSplits else emptyList(),
                    syncSplits = isDebitSheet
                )
                res.onSuccess { msg ->
                    _uiState.update { it.copy(statusToast = "$msg ('$cleanCat'$splitSuffix).") }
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
                validSplits.isNotEmpty() -> "Split"
                category.isNotBlank() -> category
                else -> dominantSplitCat ?: DayBookParserAndHygiene.inferCategory(
                    normalized,
                    if (isDebit) amount else 0.0,
                    if (!isDebit) amount else 0.0
                )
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
            database.appendSingleTransaction(record)
            val updated = database.loadTransactions()
            hygieneCache = hygieneCache.copy(uniqueDebitRows = updated.count { it.accountType == AccountType.DEBIT })
            val splitMsg = if (validSplits.isNotEmpty()) " (${validSplits.size} split items)" else ""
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
                    category = if (validSplits.isNotEmpty()) "" else resolvedCat,
                    requestId = txId,
                    splits = validSplits
                )
                res.onSuccess { receipt ->
                    val actualBalance = receipt.balance ?: nextBal
                    if (actualBalance.isFinite() && kotlin.math.abs(actualBalance - nextBal) >= 0.005) {
                        database.updateTransactionBalance(txId, actualBalance)
                        val refreshedTransactions = database.loadTransactions()
                        _uiState.update { it.copy(transactions = refreshedTransactions) }
                        recomputeSnapshot()
                    }
                    _uiState.update { it.copy(statusToast = "Saved locally and pushed to Day Book$splitMsg.") }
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
                it.copy(videoSlots = it.videoSlots - slot.slotKey, statusToast = "Removed video from ${slot.title}.")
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
                    if (st.engineState.isReady) {
                        val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(
                            snapshot = st.snapshot,
                            profile = st.profile,
                            recentTransactions = st.transactions
                        )
                        val prompt = "Deliver my concise Executive Briefing covering: 1) Today's Schedule, Work & Urgent Emails, 2) Financial Health & Cash Flow, 3) Physical Health (Steps & Watch Vitals if synced), and 4) Top 2 concrete actions for today."
                        val res = gemmaEngine.generateConsultation(
                            profile = st.profile,
                            dossierContext = dossier,
                            recentHistorySummary = "",
                            userPrompt = prompt,
                            onTokenChunk = { partial ->
                                _uiState.update {
                                    it.copy(
                                        briefingText = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                            raw = partial,
                                            referenceText = dossier,
                                            strictReferenceGrounding = true,
                                            isStreamingPartial = true,
                                            currencySymbol = st.profile.currencySymbol
                                        )
                                    )
                                }
                            }
                        )
                        val finalBrief = res.getOrNull()?.text
                            ?.let {
                                ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                    raw = it,
                                    referenceText = dossier,
                                    strictReferenceGrounding = true,
                                    currencySymbol = st.profile.currencySymbol
                                )
                            }
                            ?: ExecutiveAnalyticsEngine.buildDeterministicBriefing(st.snapshot, st.profile)
                        database.saveLatestBriefing(finalBrief)
                        _uiState.update { it.copy(briefingText = finalBrief) }
                        if (st.profile.voiceBriefingEnabled) speakText(finalBrief)
                    } else {
                        val deterministic = ExecutiveAnalyticsEngine.buildDeterministicBriefing(st.snapshot, st.profile)
                        database.saveLatestBriefing(deterministic)
                        _uiState.update { it.copy(briefingText = deterministic) }
                        if (st.profile.voiceBriefingEnabled) speakText(deterministic)
                    }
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
                // Honor explicit "exact amount only / no other details" requests directly from verified ledger math!
                if (ledgerQueryMatch != null && ledgerQueryMatch.exactOnlyMode) {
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
                            streamingReply = ""
                        )
                    }
                    if (_uiState.value.profile.voiceBriefingEnabled) speakText(exactMsg.content, exactMsg.id)
                    return@launch
                }

                if (st.engineState.isReady) {
                    val verifiedHeader = "**Verified Figures**\n$verifiedFacts\n\n**${st.profile.secretaryName}'s Advice**\n"
                    _uiState.update { it.copy(streamingReply = verifiedHeader) }

                    val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(
                        snapshot = st.snapshot,
                        profile = st.profile,
                        recentTransactions = st.transactions,
                        userQuery = trimmed,
                        recentContextHint = recentContextHint
                    )
                    val adviceMarker = "**${st.profile.secretaryName}'s Advice**"
                    val recentTurns = updatedHistory.dropLast(1).takeLast(3).joinToString("\n") { m ->
                        val speaker = if (m.role == ChatRole.USER) "Client" else st.profile.secretaryName
                        val snippet = if (m.role == ChatRole.ASSISTANT) {
                            val adviceOnly = if (m.content.contains(adviceMarker)) {
                                m.content.substringAfter(adviceMarker).trim()
                            } else {
                                m.content.trim()
                            }
                            adviceOnly
                                .replace(Regex("\\s+"), " ")
                                .take(160)
                                .let { s -> if (s.length == 160) s.substringBeforeLast(" ", s) else s }
                        } else {
                            m.content.trim().take(160)
                        }
                        "$speaker: $snippet"
                    }
                    val referenceCorpus = "$verifiedFacts\n$dossier"
                    val isCustomSsfPlan = ExecutiveAnalyticsEngine.isSsfLoanQuery(trimmed, recentContextHint, st.snapshot) &&
                        SsfLoanPayoffPlanner.parseCustomQuery(trimmed) != null
                    val groundedPrompt = buildString {
                        appendLine("Client question: $trimmed")
                        appendLine()
                        when {
                            ledgerQueryMatch != null -> {
                                appendLine("IMPORTANT: The exact verified ledger breakdown for '${ledgerQueryMatch.subjectLabel}' in '${ledgerQueryMatch.periodLabel}' (exact total, entry count, data coverage, and matching rows) is ALREADY shown right above your reply.")
                                appendLine("STRICT RULE: NEVER say data is missing, and write ZERO digits, ZERO Rs. amounts, and ZERO calendar years in your reply — refer to 'the verified total above', 'last year', 'this year', or 'recent entries', and give ONLY 2–3 brief qualitative executive takeaways strictly about '${ledgerQueryMatch.subjectLabel}' plus 1–2 concrete next actions.")
                            }
                            isCustomSsfPlan -> {
                                appendLine("IMPORTANT: The client's EXACT custom SSF payoff plan (monthly payment, payoff date, interest, and Ashad-end check) is ALREADY calculated and displayed at the top of VERIFIED FIGURES below. NEVER say the plan is missing or ask to confirm before calculating. Do NOT write Rs. amounts, percentages, ISO dates, or numeric month/year counts in your reply — give 2–3 crisp qualitative executive takeaways on cash-flow ease vs. extra cumulative interest and concrete next actions:")
                                appendLine(verifiedFacts.take(1250))
                            }
                            else -> {
                                appendLine("IMPORTANT: The exact VERIFIED FIGURES block below is ALREADY shown to the client right above your reply. Do NOT write Rs. amounts, percentages, ISO dates, or numeric month/year counts in your reply — refer to them naturally and provide ONLY 2–4 crisp qualitative executive insights and concrete next actions:")
                                appendLine(verifiedFacts.take(1250))
                            }
                        }
                    }
                    val result = gemmaEngine.generateConsultation(
                        profile = st.profile,
                        dossierContext = dossier,
                        recentHistorySummary = recentTurns,
                        userPrompt = groundedPrompt,
                        onTokenChunk = { partial ->
                            val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                raw = partial,
                                referenceText = referenceCorpus,
                                strictReferenceGrounding = true,
                                isStreamingPartial = true,
                                currencySymbol = st.profile.currencySymbol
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
                            val cleanedAdvice = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
                                raw = out.text,
                                referenceText = referenceCorpus,
                                strictReferenceGrounding = true,
                                isStreamingPartial = false,
                                currencySymbol = st.profile.currencySymbol
                            ).trim()
                            ChatMessage(
                                id = "a_${UUID.randomUUID().toString().take(8)}",
                                role = ChatRole.ASSISTANT,
                                content = "$verifiedHeader$cleanedAdvice",
                                engineTag = "${out.engineTag} · Verified",
                                tokensPerSec = out.tokensPerSec
                            )
                        },
                        onFailure = { err ->
                            ChatMessage(
                                id = "a_${UUID.randomUUID().toString().take(8)}",
                                role = ChatRole.ASSISTANT,
                                content = "$verifiedFacts\n\n(Gemma runtime note: ${err.localizedMessage})",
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
                    val assistantMsg = ChatMessage(
                        id = "a_${UUID.randomUUID().toString().take(8)}",
                        role = ChatRole.ASSISTANT,
                        content = replyText,
                        engineTag = "Deterministic Consultant"
                    )
                    database.saveChatMessage(assistantMsg)
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + assistantMsg,
                            isGeneratingChat = false,
                            isThinkingChat = false,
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
                        streamingReply = ""
                    )
                }
            } finally {
                _uiState.update {
                    if (it.isGeneratingChat || it.isThinkingChat || it.streamingReply.isNotEmpty()) {
                        it.copy(isGeneratingChat = false, isThinkingChat = false, streamingReply = "")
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
                                release != null -> "Update v${release.versionName} is ready (${release.apkSizeBytes / (1024L * 1024L)} MB)."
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
                                    "Verified APK downloaded. Allow 'Install unknown apps' for Personal Secretary, then tap Install."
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
                                    "Verified APK downloaded. Allow 'Install unknown apps' for Personal Secretary, then tap Install."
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
