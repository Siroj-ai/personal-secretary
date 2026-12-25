package com.personalsecretary.app

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.habits.DigitalHabitsManager
import com.personalsecretary.app.mail.EmailNotificationAccessHelper
import com.personalsecretary.app.media.DigitalCompanionOverlay
import com.personalsecretary.app.ui.components.BalanceGapDetailsDialog
import com.personalsecretary.app.ui.screens.AdvisorScreen
import com.personalsecretary.app.ui.screens.BriefingScreen
import com.personalsecretary.app.ui.screens.FinancesScreen
import com.personalsecretary.app.ui.screens.HealthHubScreen
import com.personalsecretary.app.ui.screens.HubSubTab
import com.personalsecretary.app.ui.screens.ScheduleScreen
import com.personalsecretary.app.ui.screens.SettingsScreen
import com.personalsecretary.app.ui.screens.SettingsSubTab
import com.personalsecretary.app.ui.screens.WorkHubSubTab
import com.personalsecretary.app.ui.enumStateSaver
import com.personalsecretary.app.ui.enumValueOrNull
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AccentGoldSoft
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.PersonalSecretaryTheme
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.viewmodel.SecretaryViewModel

private enum class TopDestination(val label: String, val icon: ImageVector) {
    BRIEFING("Briefing", Icons.Default.Dashboard),
    ADVISOR("Advisor", Icons.Default.SupportAgent),
    WORK("Work", Icons.Default.WorkOutline),
    FINANCES("Finances", Icons.Default.AccountBalanceWallet),
    HEALTH("Health", Icons.AutoMirrored.Filled.DirectionsWalk)
}

class MainActivity : ComponentActivity() {

    private val viewModel: SecretaryViewModel by viewModels()
    private val _requestedTab = MutableStateFlow<String?>(null)
    private val requestedTab: StateFlow<String?> = _requestedTab.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationNavigationIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0B0F17"))
        )

        setContent {
            PersonalSecretaryTheme {
                PersonalSecretaryAppRoot(
                    viewModel = viewModel,
                    requestedTabFlow = requestedTab,
                    onConsumeRequestedTab = { _requestedTab.value = null },
                    onOpenBatterySettings = {
                        runCatching { startActivity(viewModel.stepTracker.createAppSettingsIntent()) }
                    },
                    onOpenHealthConnectSettings = {
                        runCatching { startActivity(viewModel.stepTracker.createHealthConnectSettingsIntent()) }
                    },
                    onOpenNotificationAccessSettings = {
                        runCatching { startActivity(EmailNotificationAccessHelper.createNotificationAccessIntent()) }
                    },
                    onOpenUsageAccessSettings = {
                        runCatching { startActivity(DigitalHabitsManager.createUsageAccessSettingsIntent(this)) }
                    },
                    onLaunchApkInstaller = { apkFile ->
                        runCatching { startActivity(viewModel.otaManager.createInstallApkIntent(apkFile)) }
                    },
                    onOpenUnknownSourcesSettings = {
                        runCatching { startActivity(viewModel.otaManager.createUnknownSourcesSettingsIntent()) }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationNavigationIntent(intent)
    }

    private fun handleNotificationNavigationIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND) {
            val sharedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (sharedUri != null) {
                viewModel.importWhatsAppExportUri(sharedUri)
                _requestedTab.value = TAB_INBOX
                return
            }
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!sharedText.isNullOrEmpty()) {
                val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
                viewModel.saveSharedLink(sharedText, sharedSubject)
                _requestedTab.value = TAB_HABITS
                return
            }
        }
        val target = intent.getStringExtra(EXTRA_OPEN_TAB)?.trim()
        if (!target.isNullOrEmpty()) {
            _requestedTab.value = target
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_BRIEFING = "briefing"
        const val TAB_SCHEDULE = "schedule"
        const val TAB_INBOX = "inbox"
        const val TAB_FINANCES = "finances"
        const val TAB_HEALTH = "health"
        const val TAB_HABITS = "habits"
    }

    override fun onResume() {
        super.onResume()
        viewModel.onForegroundResume()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onBackgroundPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            viewModel.onMemoryPressure()
        }
    }
}

@Composable
private fun PersonalSecretaryAppRoot(
    viewModel: SecretaryViewModel,
    requestedTabFlow: StateFlow<String?>,
    onConsumeRequestedTab: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onLaunchApkInstaller: (java.io.File) -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val pendingTab by requestedTabFlow.collectAsState()
    var currentTab by rememberSaveable(
        stateSaver = enumStateSaver(TopDestination.entries.toTypedArray(), TopDestination.BRIEFING)
    ) { mutableStateOf(TopDestination.BRIEFING) }
    var healthSubTab by rememberSaveable(
        stateSaver = enumStateSaver(HubSubTab.entries.toTypedArray(), HubSubTab.STEPS)
    ) { mutableStateOf(HubSubTab.STEPS) }
    var workSubTab by rememberSaveable(
        stateSaver = enumStateSaver(WorkHubSubTab.entries.toTypedArray(), WorkHubSubTab.PROJECTS)
    ) { mutableStateOf(WorkHubSubTab.PROJECTS) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSubTab by rememberSaveable(
        stateSaver = enumStateSaver(SettingsSubTab.entries.toTypedArray(), SettingsSubTab.AI_VOICE)
    ) { mutableStateOf(SettingsSubTab.AI_VOICE) }
    var pendingVideoSlotName by rememberSaveable { mutableStateOf("") }
    var showBalanceGapsDialog by rememberSaveable { mutableStateOf(false) }

    fun openSettings(tab: SettingsSubTab) {
        settingsSubTab = tab
        showSettings = true
    }

    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    val handleActiveAlertClick: (() -> Unit)? = uiState.activeAlertReason?.let { reason ->
        {
            when {
                reason == "Balance Gap Alert" && uiState.snapshot.hygieneReport.balanceAnomalies.isNotEmpty() ->
                    showBalanceGapsDialog = true
                reason.contains("Project", ignoreCase = true) -> {
                    workSubTab = WorkHubSubTab.PROJECTS
                    currentTab = TopDestination.WORK
                }
                reason.contains("Email", ignoreCase = true) -> {
                    workSubTab = WorkHubSubTab.INBOX
                    currentTab = TopDestination.WORK
                }
                reason.contains("Task", ignoreCase = true) -> {
                    workSubTab = WorkHubSubTab.SCHEDULE
                    currentTab = TopDestination.WORK
                }
                else -> currentTab = TopDestination.FINANCES
            }
        }
    }

    LaunchedEffect(pendingTab) {
        when (pendingTab) {
            MainActivity.TAB_BRIEFING -> {
                showSettings = false
                currentTab = TopDestination.BRIEFING
            }
            MainActivity.TAB_SCHEDULE -> {
                showSettings = false
                workSubTab = WorkHubSubTab.SCHEDULE
                currentTab = TopDestination.WORK
            }
            MainActivity.TAB_INBOX -> {
                showSettings = false
                workSubTab = WorkHubSubTab.INBOX
                currentTab = TopDestination.WORK
            }
            MainActivity.TAB_FINANCES -> {
                showSettings = false
                currentTab = TopDestination.FINANCES
            }
            MainActivity.TAB_HEALTH -> {
                showSettings = false
                healthSubTab = HubSubTab.STEPS
                currentTab = TopDestination.HEALTH
            }
            MainActivity.TAB_HABITS -> {
                showSettings = false
                healthSubTab = HubSubTab.HABITS
                currentTab = TopDestination.HEALTH
            }
            else -> return@LaunchedEffect
        }
        onConsumeRequestedTab()
    }

    val healthConnectLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) {
        viewModel.refreshPermissionsAndSteps()
    }

    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissionsAndSteps()
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshScheduleAndCalendar()
    }

    val csvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importCsvOrTsvFile(uri)
    }

    val whatsappExportPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importWhatsAppExportUri(uri)
    }

    val takeoutHistoryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importDigitalHistoryUri(uri)
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLiteRtModelUri(uri)
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val slot = enumValueOrNull(SecretaryVideoSlot.entries.toTypedArray(), pendingVideoSlotName)
        pendingVideoSlotName = ""
        if (uri != null && slot != null) {
            viewModel.importGoogleFlowVideo(slot, uri)
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        bottomBar = {
            NavigationBar(containerColor = CardSurface) {
                TopDestination.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = !showSettings && currentTab == dest,
                        onClick = {
                            showSettings = false
                            currentTab = dest
                        },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentGold,
                            selectedTextColor = AccentGold,
                            indicatorColor = AccentGoldSoft,
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            if (showSettings) {
                SettingsScreen(
                    selectedTab = settingsSubTab,
                    onSelectTab = { settingsSubTab = it },
                    onBack = { showSettings = false },
                    profile = uiState.profile,
                    videoSlots = uiState.videoSlots,
                    detectedModelFiles = uiState.detectedModels,
                    engineStatusLabel = uiState.activeAdvisorStatusLabel,
                    isModelLoading = uiState.engineState.isLoading,
                    isGemmaLoaded = uiState.engineState.isReady,
                    isTestingGeminiKey = uiState.isTestingGeminiKey,
                    isTestingOpenAiKey = uiState.isTestingOpenAiKey,
                    modelImportProgress = uiState.modelImportProgress,
                    voiceState = uiState.voiceState,
                    otaState = uiState.otaState,
                    statusToast = uiState.statusToast,
                    isSyncingWork = uiState.isSyncingWork,
                    lastWorkSyncLabel = uiState.snapshot.workPortfolio.lastWorkspaceSyncLabel,
                    isSyncingImap = uiState.isSyncingImap,
                    isTestingImap = uiState.isTestingImap,
                    lastImapSyncLabel = uiState.snapshot.lastImapSyncLabel,
                    isSyncingMusic = uiState.isSyncingMusic,
                    lastMusicSyncLabel = uiState.snapshot.musicTaste.lastMusicSyncLabel,
                    onSaveProfile = { viewModel.updateProfile(it) },
                    onSyncDayBook = { viewModel.syncDayBook() },
                    onSyncWorkWorkspace = { viewModel.syncWorkWorkspace(silent = false) },
                    onSyncOnePlusMusic = { viewModel.syncOnePlusMusic(silent = false) },
                    onTestImapConnection = { host, port, user, pass, folder ->
                        viewModel.testImapConnection(host, port, user, pass, folder)
                    },
                    onSyncImapNow = { viewModel.syncImapEmails(silent = false) },
                    onImportWhatsAppExport = {
                        whatsappExportPickerLauncher.launch(arrayOf("text/plain", "application/zip", "*/*"))
                    },
                    onImportCsvPicker = {
                        csvPickerLauncher.launch(arrayOf("text/*", "application/json", "*/*"))
                    },
                    onPickLiteRtModel = {
                        modelPickerLauncher.launch(arrayOf("*/*"))
                    },
                    onScanModels = { viewModel.scanDeviceForModels() },
                    onSelectModelPath = { viewModel.selectModelPath(it) },
                    onLoadGemma = { viewModel.loadGemmaModel() },
                    onUnloadGemma = { viewModel.unloadGemmaModel() },
                    onTestGeminiConnection = { key, model -> viewModel.testGeminiCloudConnection(key, model) },
                    onTestOpenAiConnection = { url, key, model -> viewModel.testOpenAiCloudConnection(url, key, model) },
                    onPickFlowVideo = { slot ->
                        pendingVideoSlotName = slot.name
                        videoPickerLauncher.launch(arrayOf("video/mp4", "video/*"))
                    },
                    onRemoveFlowVideo = { viewModel.removeGoogleFlowVideo(it) },
                    onPreviewFlowVideo = { viewModel.previewCompanionSlot(it) },
                    onDownloadKokoroVoice = { viewModel.downloadKokoroVoiceModel() },
                    onScanKokoroVoice = { viewModel.scanForKokoroVoiceModel() },
                    onTestClaraVoice = { viewModel.testClaraVoice() },
                    onStopSpeaking = { viewModel.stopSpeaking() },
                    onCheckForUpdate = { viewModel.checkForOtaUpdate(silent = false) },
                    onDownloadAndInstallUpdate = {
                        viewModel.downloadAndInstallOtaUpdate(
                            onLaunchInstaller = onLaunchApkInstaller,
                            onNeedInstallPermission = onOpenUnknownSourcesSettings
                        )
                    },
                    onRunAutopilotNow = { viewModel.runAutopilotCheckNow() }
                )
            } else when (currentTab) {
                TopDestination.BRIEFING -> BriefingScreen(
                    snapshot = uiState.snapshot,
                    profile = uiState.profile,
                    activeVideoSlot = uiState.activeVideoSlot,
                    activeAlertReason = uiState.activeAlertReason,
                    videoSlots = uiState.videoSlots,
                    engineStatusLabel = uiState.activeAdvisorStatusLabel,
                    briefingText = uiState.briefingText,
                    isGeneratingBriefing = uiState.isGeneratingBriefing,
                    isSpeakingVoice = uiState.voiceState.isSpeaking,
                    isSyncingAll = uiState.isSyncingFinances,
                    availableOtaVersion = uiState.otaState.availableRelease?.versionName,
                    onOpenOtaSetup = { openSettings(SettingsSubTab.PROFILE_APP) },
                    onOpenSettings = {
                        openSettings(
                            if (uiState.otaState.availableRelease != null) SettingsSubTab.PROFILE_APP else SettingsSubTab.CONNECTIONS
                        )
                    },
                    onGenerateBriefing = { viewModel.generateExecutiveBriefing() },
                    onSpeakBriefing = { viewModel.speakMessage(it) },
                    onStopSpeaking = { viewModel.stopSpeaking() },
                    onRefreshAll = { viewModel.syncAllSources() },
                    onToggleMute = { viewModel.toggleVideoMute() },
                    onOpenAdvisor = { preset ->
                        currentTab = TopDestination.ADVISOR
                        if (!preset.isNullOrBlank()) viewModel.sendConsultationMessage(preset)
                    },
                    onOpenSchedule = {
                        workSubTab = if (uiState.workProjects.isNotEmpty()) WorkHubSubTab.PROJECTS else WorkHubSubTab.SCHEDULE
                        currentTab = TopDestination.WORK
                    },
                    onOpenFinances = { currentTab = TopDestination.FINANCES },
                    onOpenPhysical = {
                        healthSubTab = HubSubTab.STEPS
                        currentTab = TopDestination.HEALTH
                    },
                    onAcceptSuggestion = { viewModel.acceptProactiveSuggestion(it) },
                    onDismissSuggestion = { viewModel.dismissProactiveSuggestion(it) },
                    onSaveWeeklyProfileToMemory = { viewModel.saveWeeklyProfileToMemory() },
                    onAlertBadgeClick = handleActiveAlertClick,
                    onOpenBalanceGaps = { showBalanceGapsDialog = true },
                    useFloatingOverlay = uiState.profile.companionOverlayEnabled
                )

                TopDestination.WORK -> ScheduleScreen(
                    snapshot = uiState.snapshot,
                    tasks = uiState.tasks,
                    emailAlerts = uiState.emailAlerts,
                    workProjects = uiState.workProjects,
                    workDocuments = uiState.workDocuments,
                    whatsappMessages = uiState.whatsappMessages,
                    whatsappCaptureEnabled = uiState.profile.whatsappCaptureEnabled,
                    imapConfigured = uiState.profile.imapHost.isNotBlank() &&
                        uiState.profile.imapUsername.isNotBlank() &&
                        uiState.profile.imapPassword.isNotBlank(),
                    isSyncingImap = uiState.isSyncingImap,
                    currencySymbol = uiState.profile.currencySymbol,
                    isSyncingWork = uiState.isSyncingWork,
                    workWorkspaceConfigured = uiState.profile.workWorkspaceUrl.trim().startsWith("https://"),
                    activeSubTab = workSubTab,
                    onSelectSubTab = { workSubTab = it },
                    calendarPermissionGranted = uiState.calendarPermissionGranted,
                    notificationAccessGranted = uiState.notificationAccessGranted,
                    statusToast = uiState.statusToast,
                    onRequestCalendarPermission = {
                        val perms = buildList {
                            add(Manifest.permission.READ_CALENDAR)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.toTypedArray()
                        calendarPermissionLauncher.launch(perms)
                    },
                    onOpenNotificationAccessSettings = onOpenNotificationAccessSettings,
                    onOpenAppInfoSettings = onOpenBatterySettings,
                    onRefreshSchedule = {
                        viewModel.refreshScheduleAndCalendar()
                        viewModel.refreshEmailInbox()
                        viewModel.refreshWhatsAppInbox()
                    },
                    onSyncImapNow = { viewModel.syncImapEmails(silent = false) },
                    onSyncWorkWorkspace = { viewModel.syncWorkWorkspace(silent = false) },
                    onOpenWorkWorkspaceSetup = { openSettings(SettingsSubTab.CONNECTIONS) },
                    onImportWhatsAppExport = {
                        whatsappExportPickerLauncher.launch(arrayOf("text/plain", "application/zip", "*/*"))
                    },
                    onMarkWhatsAppRead = { viewModel.markWhatsAppRead(it) },
                    onMarkAllWhatsAppRead = { viewModel.markAllWhatsAppRead() },
                    onConvertWhatsAppToTask = { viewModel.convertWhatsAppToTask(it) },
                    onDeleteWhatsAppMessage = { viewModel.deleteWhatsAppMessage(it) },
                    onClearWhatsAppMessages = { viewModel.clearWhatsAppMessages() },
                    onUpsertWorkProject = { viewModel.upsertWorkProject(it) },
                    onDeleteWorkProject = { viewModel.deleteWorkProject(it) },
                    onAskClaraAboutWork = { prompt ->
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage(prompt)
                    },
                    onAddTask = { title, notes, dueMillis, priority, category, recurrence, reminder ->
                        viewModel.addSecretaryTask(
                            title = title,
                            notes = notes,
                            dueAtMillis = dueMillis,
                            priority = priority,
                            category = category,
                            recurrence = recurrence,
                            reminderEnabled = reminder
                        )
                    },
                    onToggleTask = { viewModel.toggleTaskCompleted(it) },
                    onDeleteTask = { viewModel.deleteSecretaryTask(it) },
                    onMarkEmailRead = { viewModel.markEmailRead(it) },
                    onMarkAllEmailsRead = { viewModel.markAllEmailsRead() },
                    onConvertEmailToTask = { viewModel.convertEmailToTask(it) },
                    onDeleteEmailAlert = { viewModel.deleteEmailAlert(it) },
                    onClearEmailAlerts = { viewModel.clearEmailAlerts() },
                    onAskClaraAboutSchedule = {
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage("Prioritize my schedule, meetings, open work tasks, and urgent emails for today alongside my budget and energy.")
                    },
                    onAskClaraAboutInbox = {
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage("Summarize my recent captured emails, highlight any urgent bills or work deadlines, and list what needs action first.")
                    }
                )

                TopDestination.ADVISOR -> AdvisorScreen(
                    profile = uiState.profile,
                    messages = uiState.chatMessages,
                    streamingReply = uiState.streamingReply,
                    isGenerating = uiState.isGeneratingChat,
                    thinkingStatus = uiState.advisorThinkingStatus,
                    engineStatusLabel = uiState.activeAdvisorStatusLabel,
                    isGemmaReady = uiState.isAdvisorAiReady,
                    isSpeakingVoice = uiState.voiceState.isSpeaking,
                    activeMessageId = uiState.voiceState.activeMessageId,
                    activeVideoSlot = uiState.activeVideoSlot,
                    activeAlertReason = uiState.activeAlertReason,
                    videoSlots = uiState.videoSlots,
                    onSendMessage = { viewModel.sendConsultationMessage(it) },
                    onStopGeneration = { viewModel.stopGeneration() },
                    onClearChat = { viewModel.clearChatHistory() },
                    onToggleVoiceBriefing = { viewModel.toggleVoiceBriefing() },
                    onSpeakMessage = { text, messageId -> viewModel.speakMessage(text, messageId) },
                    onStopSpeaking = { viewModel.stopSpeaking() },
                    onToggleVideoMute = { viewModel.toggleVideoMute() },
                    onOpenBrainSetup = { openSettings(SettingsSubTab.AI_VOICE) },
                    onAlertBadgeClick = handleActiveAlertClick,
                    useFloatingOverlay = uiState.profile.companionOverlayEnabled
                )

                TopDestination.FINANCES -> FinancesScreen(
                    snapshot = uiState.snapshot,
                    profile = uiState.profile,
                    transactions = uiState.transactions,
                    isSyncing = uiState.isSyncingFinances,
                    isScanningMarket = uiState.isScanningMarket,
                    syncMessage = uiState.syncStatusMessage,
                    statusToast = uiState.statusToast,
                    onSyncNow = { viewModel.syncDayBook() },
                    onRefreshMarket = { viewModel.refreshNepalMarket(silent = false) },
                    onRunSmartAlertsNow = { viewModel.triggerSmartAlertsNow() },
                    onAddTransaction = { desc, amt, isDebit, cat, pushRemote, splits ->
                        viewModel.addManualTransaction(desc, amt, isDebit, cat, pushRemote, splits)
                    },
                    onUpdateTransaction = { txId, desc, cat, splits ->
                        viewModel.updateTransactionDetails(txId, desc, cat, splits)
                    },
                    onUpdateSsfPlan = { targetMonths, lumpSum, loanRatePct, savingsRatePct ->
                        viewModel.updateSsfPlanPreferences(
                            targetMonths = targetMonths,
                            lumpSum = lumpSum,
                            loanRatePct = loanRatePct,
                            savingsRatePct = savingsRatePct
                        )
                    },
                    onAskClaraAboutDailyExpenses = {
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage(
                            "Analyze my daily expenses over the last 7 days against my daily budget cap and give me specific suggestions to optimize today's spending."
                        )
                    },
                    onAskClaraAboutInvesting = {
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage(
                            "Based on my investable cash surplus, open/upcoming Nepal IPOs, and liquid NEPSE secondary share candidates in my dossier, suggest a disciplined investment allocation and also flag any spending leaks or uncategorized items I should fix first."
                        )
                    },
                    onAskClaraAboutSsfLoan = {
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage(
                            "Build a realistic SSF Special Loan payoff plan for me using my current SSF loan balance, FY 2083/84 interest rate, Ashad-end interest deadline, and available cash surplus. Tell me how much to pay monthly and whether I should put a lump sum now."
                        )
                    },
                    onNavigateToSetup = { openSettings(SettingsSubTab.CONNECTIONS) }
                )

                TopDestination.HEALTH -> HealthHubScreen(
                    selectedSubTab = healthSubTab,
                    onSelectSubTab = { healthSubTab = it },
                    snapshot = uiState.snapshot,
                    profile = uiState.profile,
                    stepPermissions = uiState.stepPermissions,
                    statusToast = uiState.statusToast,
                    isImportingHabits = uiState.isImportingHabits,
                    isSyncingMusic = uiState.isSyncingMusic,
                    onOpenSettings = { openSettings(SettingsSubTab.PROFILE_APP) },
                    onRequestHealthConnectPermissions = {
                        if (uiState.stepPermissions.healthConnectAvailable) {
                            runCatching {
                                healthConnectLauncher.launch(viewModel.stepTracker.healthConnectReadPermissions)
                            }.onFailure {
                                runCatching {
                                    healthConnectLauncher.launch(viewModel.stepTracker.coreHealthConnectPermissions)
                                }
                            }
                        } else {
                            onOpenHealthConnectSettings()
                        }
                    },
                    onRequestActivityRecognition = {
                        val perms = buildList {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                add(Manifest.permission.ACTIVITY_RECOGNITION)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.toTypedArray()
                        if (perms.isNotEmpty()) activityRecognitionLauncher.launch(perms)
                    },
                    onOpenColorOsBatterySettings = onOpenBatterySettings,
                    onOpenHealthConnectSettings = onOpenHealthConnectSettings,
                    onOpenUsageAccessSettings = onOpenUsageAccessSettings,
                    onRefreshDigitalHabits = { viewModel.refreshDigitalHabits(silent = false) },
                    onSyncOnePlusMusic = { viewModel.syncOnePlusMusic(silent = false) },
                    onImportTakeoutHistory = {
                        takeoutHistoryPickerLauncher.launch(arrayOf("application/json", "application/zip", "*/*"))
                    },
                    onDeleteDigitalActivityItem = { viewModel.deleteDigitalActivityItem(it) },
                    onClearDigitalActivityItems = { viewModel.clearDigitalActivityItems() },
                    onAskClaraAboutHabits = { prompt ->
                        currentTab = TopDestination.ADVISOR
                        viewModel.sendConsultationMessage(prompt)
                    },
                    onSyncSteps = { viewModel.refreshPermissionsAndSteps() },
                    onLogManualSteps = { viewModel.logManualSteps(it) }
                )
            }

            // Persistent global floating green-screen Digital Companion overlay across all 5 tabs
            val resolvedOverlayVideoPath = uiState.videoSlots[uiState.activeVideoSlot.slotKey]
                ?: uiState.videoSlots[SecretaryVideoSlot.IDLE.slotKey]
            if (!showSettings &&
                uiState.profile.showVideoPresence &&
                uiState.profile.companionOverlayEnabled &&
                resolvedOverlayVideoPath != null
            ) {
                DigitalCompanionOverlay(
                    profile = uiState.profile,
                    activeSlot = uiState.activeVideoSlot,
                    videoPath = resolvedOverlayVideoPath,
                    statusBadge = when {
                        uiState.voiceState.isSpeaking -> "Speaking Live"
                        uiState.activeVideoSlot == SecretaryVideoSlot.THINKING -> "Thinking..."
                        uiState.activeVideoSlot == SecretaryVideoSlot.GREETING -> "Welcome!"
                        uiState.activeVideoSlot == SecretaryVideoSlot.CELEBRATING -> "Nice Win!"
                        uiState.activeVideoSlot == SecretaryVideoSlot.ALERT -> uiState.activeAlertReason ?: "Alert"
                        else -> uiState.profile.secretaryName
                    },
                    isSpeakingVoice = uiState.voiceState.isSpeaking,
                    onAskCompanion = { currentTab = TopDestination.ADVISOR },
                    onSpeakOrStopBriefing = {
                        if (uiState.voiceState.isSpeaking) {
                            viewModel.stopSpeaking()
                        } else {
                            val textToRead = uiState.briefingText.ifBlank {
                                uiState.snapshot.weeklyExecutiveProfile.headline
                            }
                            if (textToRead.isNotBlank()) {
                                viewModel.speakMessage(textToRead)
                            } else {
                                viewModel.generateExecutiveBriefing()
                            }
                        }
                    },
                    onToggleMute = { viewModel.toggleVideoMute() },
                    onAnchorSideChanged = { right -> viewModel.setCompanionOverlaySide(right) },
                    onAlertBadgeClick = handleActiveAlertClick,
                    onOneShotFinished = { viewModel.clearCompanionReaction() }
                )
            }
        }
    }

    if (showBalanceGapsDialog && uiState.snapshot.hygieneReport.balanceAnomalies.isNotEmpty()) {
        BalanceGapDetailsDialog(
            anomalies = uiState.snapshot.hygieneReport.balanceAnomalies,
            currencySymbol = uiState.profile.currencySymbol,
            onDismiss = { showBalanceGapsDialog = false },
            onOpenFinances = { currentTab = TopDestination.FINANCES },
            onAskAdvisor = {
                currentTab = TopDestination.ADVISOR
                viewModel.sendConsultationMessage(
                    "List all my running-balance gaps with dates, expected vs recorded balances, and tell me which transactions to verify on my bank statement."
                )
            }
        )
    }
}
