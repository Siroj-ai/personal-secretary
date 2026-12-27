package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.BuildConfig
import com.personalsecretary.app.ai.AdvisorBrainModes
import com.personalsecretary.app.ai.GeminiCloudAdvisorClient
import com.personalsecretary.app.ai.OpenAiCompatibleAdvisorClient
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.media.ChromaKeyConfig
import com.personalsecretary.app.media.CompanionWardrobe
import com.personalsecretary.app.media.CompanionWardrobeEngine
import com.personalsecretary.app.ui.FileUiMetadata
import com.personalsecretary.app.ui.VoiceSpeedEdit
import com.personalsecretary.app.ui.components.AuroraPillSegmentBar
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.inspectFilesForUi
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary
import com.personalsecretary.app.update.OtaUpdateState
import com.personalsecretary.app.voice.ClaraVoiceEngine
import com.personalsecretary.app.voice.VoiceEngineState
import java.io.File
import java.util.Locale

enum class SettingsSubTab(val label: String) {
    AI_VOICE("AI & Voice"),
    CONNECTIONS("Connections"),
    PROFILE_APP("Profile & App")
}

@Composable
fun SettingsScreen(
    selectedTab: SettingsSubTab,
    onSelectTab: (SettingsSubTab) -> Unit,
    onBack: () -> Unit,
    profile: SecretaryProfile,
    videoSlots: Map<String, String>,
    detectedModelFiles: List<File>,
    engineStatusLabel: String,
    isModelLoading: Boolean,
    isGemmaLoaded: Boolean,
    isTestingGeminiKey: Boolean = false,
    isTestingOpenAiKey: Boolean = false,
    modelImportProgress: String?,
    voiceState: VoiceEngineState,
    otaState: OtaUpdateState,
    statusToast: String?,
    isSyncingWork: Boolean = false,
    lastWorkSyncLabel: String = "Not synced yet",
    isSyncingImap: Boolean = false,
    isTestingImap: Boolean = false,
    lastImapSyncLabel: String = "Not synced yet",
    isSyncingMusic: Boolean = false,
    lastMusicSyncLabel: String = "Not synced yet",
    onSaveProfile: (SecretaryProfile) -> Unit,
    onSyncDayBook: () -> Unit,
    onSyncWorkWorkspace: () -> Unit = {},
    onSyncOnePlusMusic: () -> Unit = {},
    onTestImapConnection: (String, Int, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onSyncImapNow: () -> Unit = {},
    onImportWhatsAppExport: () -> Unit = {},
    onImportCsvPicker: () -> Unit,
    onPickLiteRtModel: () -> Unit,
    onScanModels: () -> Unit,
    onSelectModelPath: (String) -> Unit,
    onLoadGemma: () -> Unit,
    onUnloadGemma: () -> Unit,
    onTestGeminiConnection: (String, String) -> Unit = { _, _ -> },
    onTestOpenAiConnection: (String, String, String) -> Unit = { _, _, _ -> },
    onPickFlowVideo: (SecretaryVideoSlot) -> Unit,
    onRemoveFlowVideo: (SecretaryVideoSlot) -> Unit,
    onPreviewFlowVideo: (SecretaryVideoSlot) -> Unit = {},
    sessionPinnedScenarioKey: String? = null,
    onPreviewScenarioVideo: (String) -> Unit = {},
    onPinScenarioForSession: (String?) -> Unit = {},
    onRemoveScenarioVideo: (String) -> Unit = {},
    onBulkImportCompanionVideos: () -> Unit = {},
    onScanCompanionVideosFolder: () -> Unit = {},
    onSelectWardrobeMode: (String) -> Unit = {},
    onDownloadKokoroVoice: () -> Unit,
    onScanKokoroVoice: () -> Unit,
    onTestClaraVoice: () -> Unit,
    onStopSpeaking: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit,
    onRunAutopilotNow: () -> Unit = {}
) {
    var userName by remember(profile.userName) { mutableStateOf(profile.userName) }
    var secretaryName by remember(profile.secretaryName) { mutableStateOf(profile.secretaryName) }
    var appsScriptUrl by remember(profile.appsScriptUrl) { mutableStateOf(profile.appsScriptUrl) }
    var spreadsheetId by remember(profile.spreadsheetId) { mutableStateOf(profile.spreadsheetId) }
    var workWorkspaceUrl by remember(profile.workWorkspaceUrl) { mutableStateOf(profile.workWorkspaceUrl) }
    var workDriveFolderId by remember(profile.workDriveFolderId) { mutableStateOf(profile.workDriveFolderId) }
    var whatsappIgnoredChats by remember(profile.whatsappIgnoredChats) { mutableStateOf(profile.whatsappIgnoredChats) }
    var imapHost by remember(profile.imapHost) { mutableStateOf(profile.imapHost) }
    var imapPort by remember(profile.imapPort) { mutableStateOf(profile.imapPort.toString()) }
    var imapUsername by remember(profile.imapUsername) { mutableStateOf(profile.imapUsername) }
    var imapPassword by remember(profile.imapPassword) { mutableStateOf(profile.imapPassword) }
    var imapFolder by remember(profile.imapFolder) { mutableStateOf(profile.imapFolder.ifBlank { "INBOX" }) }
    var showImapPassword by remember { mutableStateOf(false) }
    var monthlyBudget by remember(profile.monthlySpendBudget) { mutableStateOf(profile.monthlySpendBudget.toInt().toString()) }
    var dailyStepGoal by remember(profile.dailyStepGoal) { mutableStateOf(profile.dailyStepGoal.toString()) }
    var dailySocialLimit by remember(profile.dailySocialLimitMinutes) { mutableStateOf(profile.dailySocialLimitMinutes.toString()) }
    var financialGoals by remember(profile.financialGoals) { mutableStateOf(profile.financialGoals) }
    var healthGoals by remember(profile.healthGoals) { mutableStateOf(profile.healthGoals) }
    var customNotes by remember(profile.customDossierNotes) { mutableStateOf(profile.customDossierNotes) }
    var githubRepo by remember(profile.githubRepo) { mutableStateOf(profile.githubRepo) }
    var githubToken by remember(profile.githubToken) { mutableStateOf(profile.githubToken) }
    var geminiApiKey by remember(profile.geminiApiKey) { mutableStateOf(profile.geminiApiKey) }
    var showGeminiKey by remember { mutableStateOf(false) }
    var openAiBaseUrl by remember(profile.openAiBaseUrl) { mutableStateOf(profile.openAiBaseUrl) }
    var openAiApiKey by remember(profile.openAiApiKey) { mutableStateOf(profile.openAiApiKey) }
    var openAiModelName by remember(profile.openAiModelName) { mutableStateOf(profile.openAiModelName) }
    var showOpenAiKey by remember { mutableStateOf(false) }
    var voiceSpeedEdit by remember(profile.voiceSpeed) { mutableStateOf(VoiceSpeedEdit(profile.voiceSpeed)) }

    val metadataPaths = remember(detectedModelFiles, videoSlots) {
        (detectedModelFiles.map { it.absolutePath } + videoSlots.values).toSet()
    }
    val fileMetadata by produceState<Map<String, FileUiMetadata>>(
        initialValue = emptyMap(),
        metadataPaths
    ) {
        value = inspectFilesForUi(metadataPaths)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Dedicated Settings Top Header
        Surface(color = CardSurface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = AccentGold
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Digital Companion Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "AI Brain · Companion Overlay · Services · Profile",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        // Clean 3-Category Settings Pill Bar
        AuroraPillSegmentBar(
            items = SettingsSubTab.entries,
            selectedItem = selectedTab,
            labelOf = { it.label },
            badgeCountOf = { tab ->
                if (tab == SettingsSubTab.PROFILE_APP && otaState.availableRelease != null) 1 else 0
            },
            onSelect = onSelectTab,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (!statusToast.isNullOrBlank()) {
            Surface(
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = statusToast,
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentGold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (selectedTab) {
                SettingsSubTab.AI_VOICE -> {
                    // 1. Advisor Intelligence
                    item {
                        ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.55f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Memory, contentDescription = null, tint = AccentGold)
                                SectionHeader(
                                    title = "Advisor Intelligence (Tools Enabled)",
                                    subtitle = engineStatusLabel
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Advisor Brain Mode", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AdvisorBrainModes.ALL.forEach { (mode, label) ->
                                    FilterChip(
                                        selected = profile.advisorBrainMode.equals(mode, ignoreCase = true),
                                        onClick = { onSaveProfile(profile.copy(advisorBrainMode = mode)) },
                                        label = { Text(label, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                                            selectedLabelColor = AccentGold
                                        )
                                    )
                                }
                            }

                            val showGeminiPanel = profile.advisorBrainMode.equals(AdvisorBrainModes.AUTO, ignoreCase = true) ||
                                profile.advisorBrainMode.equals(AdvisorBrainModes.GEMINI_CLOUD, ignoreCase = true)
                            val showOpenAiPanel = profile.advisorBrainMode.equals(AdvisorBrainModes.OPENAI_COMPATIBLE, ignoreCase = true) ||
                                (profile.advisorBrainMode.equals(AdvisorBrainModes.AUTO, ignoreCase = true) && profile.openAiApiKey.isNotBlank())

                            if (showGeminiPanel) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Gemini Cloud Assistant (BYOK) — frontier reasoning + local SQLite SQL & real actions (tasks, Day Book logging, live sync, memory). Free keys at aistudio.google.com.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = geminiApiKey,
                                    onValueChange = { geminiApiKey = it },
                                    label = { Text("Gemini API Key (stored locally only)") },
                                    singleLine = true,
                                    visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                            Icon(
                                                imageVector = if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (showGeminiKey) "Hide API key" else "Show API key",
                                                tint = TextMuted
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("Gemini Cloud Model", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GeminiCloudAdvisorClient.PRESET_MODELS.forEach { (modelId, label) ->
                                        FilterChip(
                                            selected = profile.geminiModelName == modelId,
                                            onClick = { onSaveProfile(profile.copy(geminiModelName = modelId)) },
                                            label = { Text(label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = EmeraldAccent.copy(alpha = 0.22f),
                                                selectedLabelColor = EmeraldAccent
                                            )
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { onSaveProfile(profile.copy(geminiApiKey = geminiApiKey.trim())) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (geminiApiKey.isBlank() && profile.geminiApiKey.isNotBlank()) "Clear Key" else "Save Key", maxLines = 1)
                                    }
                                    Button(
                                        onClick = {
                                            val cleanKey = geminiApiKey.trim()
                                            onSaveProfile(profile.copy(geminiApiKey = cleanKey))
                                            onTestGeminiConnection(cleanKey, profile.geminiModelName)
                                        },
                                        enabled = !isTestingGeminiKey && geminiApiKey.trim().isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = ObsidianBg),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isTestingGeminiKey) {
                                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = ObsidianBg)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Testing...")
                                        } else {
                                            Text("Test Gemini API", maxLines = 1)
                                        }
                                    }
                                }
                            }

                            if (showOpenAiPanel) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "OpenAI-Compatible Assistant (OpenRouter / OpenAI / Groq / Local LAN Ollama) — uses the same local SQLite SQL & executive action tools.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OpenAiCompatibleAdvisorClient.PROVIDER_PRESETS.forEach { (label, presetUrl, presetModel) ->
                                        FilterChip(
                                            selected = openAiBaseUrl.trim().equals(presetUrl, ignoreCase = true),
                                            onClick = {
                                                openAiBaseUrl = presetUrl
                                                openAiModelName = presetModel
                                                onSaveProfile(profile.copy(openAiBaseUrl = presetUrl, openAiModelName = presetModel))
                                            },
                                            label = { Text(label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = EmeraldAccent.copy(alpha = 0.22f),
                                                selectedLabelColor = EmeraldAccent
                                            )
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = openAiBaseUrl,
                                    onValueChange = { openAiBaseUrl = it },
                                    label = { Text("Base URL (HTTPS or local LAN http://192.168.x.x:11434/v1)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = openAiModelName,
                                    onValueChange = { openAiModelName = it },
                                    label = { Text("Model ID (e.g. google/gemini-2.5-flash, anthropic/claude-sonnet-4, gpt-4.1-mini)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = openAiApiKey,
                                    onValueChange = { openAiApiKey = it },
                                    label = { Text("API Key (optional for local LAN Ollama)") },
                                    singleLine = true,
                                    visualTransformation = if (showOpenAiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showOpenAiKey = !showOpenAiKey }) {
                                            Icon(
                                                imageVector = if (showOpenAiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (showOpenAiKey) "Hide API key" else "Show API key",
                                                tint = TextMuted
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            onSaveProfile(
                                                profile.copy(
                                                    openAiBaseUrl = openAiBaseUrl.trim(),
                                                    openAiApiKey = openAiApiKey.trim(),
                                                    openAiModelName = openAiModelName.trim()
                                                )
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Save Config", maxLines = 1) }
                                    Button(
                                        onClick = {
                                            val u = openAiBaseUrl.trim()
                                            val k = openAiApiKey.trim()
                                            val m = openAiModelName.trim()
                                            onSaveProfile(profile.copy(openAiBaseUrl = u, openAiApiKey = k, openAiModelName = m))
                                            onTestOpenAiConnection(u, k, m)
                                        },
                                        enabled = !isTestingOpenAiKey && openAiBaseUrl.trim().isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = ObsidianBg),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isTestingOpenAiKey) {
                                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = ObsidianBg)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Testing...")
                                        } else {
                                            Text("Test API", maxLines = 1)
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            Text("Offline LiteRT-LM Model (Gemma 4 / Qwen .litertlm)", style = MaterialTheme.typography.labelMedium, color = AccentGold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (profile.modelPath.isNotBlank()) "Model: ${profile.modelPath}" else "No .litertlm model selected yet. Pick gemma-4-E4B-it.litertlm (or another .litertlm checkpoint) from your OnePlus 13.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (!modelImportProgress.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(modelImportProgress, style = MaterialTheme.typography.labelMedium, color = AccentGold)
                            }

                            if (detectedModelFiles.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("Detected .litertlm files:", style = MaterialTheme.typography.labelSmall, color = EmeraldAccent)
                                Spacer(Modifier.height(4.dp))
                                detectedModelFiles.forEach { file ->
                                    val sizeMb = fileMetadata[file.absolutePath]?.lengthBytes?.div(1024L * 1024L)
                                    OutlinedButton(
                                        onClick = { onSelectModelPath(file.absolutePath) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    ) {
                                        Text(
                                            if (sizeMb != null) "${file.name} ($sizeMb MB)" else "${file.name} (checking size…)",
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Use GPU Acceleration (Adreno 830)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Fastest inference; toggle off for CPU if you prefer stricter free-form numeric accuracy", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.preferGpuBackend,
                                    onCheckedChange = { onSaveProfile(profile.copy(preferGpuBackend = it)) }
                                )
                            }

                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-load Gemma 4 on startup", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Keeps your advisor warm across app switches", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.autoLoadModelOnStart,
                                    onCheckedChange = { onSaveProfile(profile.copy(autoLoadModelOnStart = it)) }
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onPickLiteRtModel,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pick Model", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onScanModels,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Scan Storage", maxLines = 1)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onLoadGemma,
                                    enabled = !isModelLoading && profile.modelPath.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isModelLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = ObsidianBg)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Loading...")
                                    } else {
                                        Text(if (isGemmaLoaded) "Reload Engine" else "Load Gemma 4 E4B")
                                    }
                                }
                                if (isGemmaLoaded) {
                                    OutlinedButton(
                                        onClick = onUnloadGemma,
                                        shape = RoundedCornerShape(10.dp)
                                    ) { Text("Unload") }
                                }
                            }
                        }
                    }

                    // 2. Clara Voice Studio
                    item {
                        ExecutiveCard(
                            borderColor = if (voiceState.isKokoroInstalled) EmeraldAccent.copy(alpha = 0.55f) else AccentGold.copy(alpha = 0.45f)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = AccentGold)
                                SectionHeader(
                                    title = "${profile.secretaryName} Voice Studio (Kokoro-82M)",
                                    subtitle = voiceState.activeVoiceLabel
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Speak Advisor replies automatically", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Natural dates, rupees & live speaking video sync", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.voiceBriefingEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(voiceBriefingEnabled = it)) }
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            Text("Voice Engine", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    ClaraVoiceEngine.MODE_AUTO to "Auto",
                                    ClaraVoiceEngine.MODE_KOKORO to "Kokoro-82M",
                                    ClaraVoiceEngine.MODE_GOOGLE_HD to "Google HD"
                                ).forEach { (mode, label) ->
                                    FilterChip(
                                        selected = profile.voiceEngineMode == mode,
                                        onClick = { onSaveProfile(profile.copy(voiceEngineMode = mode)) },
                                        label = { Text(label, maxLines = 1, softWrap = false) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                                            selectedLabelColor = AccentGold
                                        )
                                    )
                                }
                            }

                            if (!voiceState.isKokoroInstalled) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Install the offline Kokoro-82M neural voice pack (~126 MB, 100% private on-device) for natural studio-quality speech instead of robotic TTS.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                if (voiceState.isDownloadingModel) {
                                    Spacer(Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { voiceState.downloadProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(7.dp),
                                        color = AccentGold,
                                        trackColor = CardBorder
                                    )
                                    if (!voiceState.downloadStatus.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(voiceState.downloadStatus, style = MaterialTheme.typography.labelSmall, color = AccentGold)
                                    }
                                }
                                if (!voiceState.lastError.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(voiceState.lastError, style = MaterialTheme.typography.labelSmall, color = CoralAccent)
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onDownloadKokoroVoice,
                                        enabled = !voiceState.isDownloadingModel,
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (voiceState.isDownloadingModel) "Installing..." else "Download Kokoro-82M", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = onScanKokoroVoice,
                                        enabled = !voiceState.isDownloadingModel,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Scan")
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(10.dp))
                                val selectedPreset = ClaraVoiceEngine.presetForSpeakerId(profile.kokoroVoiceId)
                                Text(
                                    text = "Kokoro-82M Voice: ${selectedPreset.label} — ${selectedPreset.description}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldAccent
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ClaraVoiceEngine.KOKORO_VOICES.forEach { preset ->
                                        FilterChip(
                                            selected = profile.kokoroVoiceId == preset.speakerId,
                                            onClick = {
                                                onSaveProfile(profile.copy(kokoroVoiceId = preset.speakerId))
                                            },
                                            label = { Text(preset.label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = EmeraldAccent.copy(alpha = 0.22f),
                                                selectedLabelColor = EmeraldAccent
                                            )
                                        )
                                    }
                                }
                            }

                            if ((profile.voiceEngineMode == ClaraVoiceEngine.MODE_GOOGLE_HD || !voiceState.isKokoroInstalled) &&
                                voiceState.availableGoogleVoices.isNotEmpty()
                            ) {
                                Spacer(Modifier.height(10.dp))
                                Text("Google HD Neural Voices", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    voiceState.availableGoogleVoices.forEach { gv ->
                                        FilterChip(
                                            selected = profile.googleVoiceName == gv.name ||
                                                (profile.googleVoiceName.isBlank() && gv == voiceState.availableGoogleVoices.first()),
                                            onClick = { onSaveProfile(profile.copy(googleVoiceName = gv.name)) },
                                            label = { Text(gv.label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                                                selectedLabelColor = AccentGold
                                            )
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Speaking Pace", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", voiceSpeedEdit.value)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentGold
                                )
                            }
                            Slider(
                                value = voiceSpeedEdit.value.coerceIn(0.80f, 1.25f),
                                onValueChange = { next -> voiceSpeedEdit = voiceSpeedEdit.preview(next) },
                                onValueChangeFinished = {
                                    val (finished, committedValue) = voiceSpeedEdit.finish()
                                    voiceSpeedEdit = finished
                                    committedValue?.let { onSaveProfile(profile.copy(voiceSpeed = it)) }
                                },
                                valueRange = 0.80f..1.25f,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = CardBorder
                                )
                            )

                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { if (voiceState.isSpeaking) onStopSpeaking() else onTestClaraVoice() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (voiceState.isSpeaking) CoralAccent else AccentGold,
                                    contentColor = ObsidianBg
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (voiceState.isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (voiceState.isSpeaking) "Stop Voice" else "Test ${profile.secretaryName}'s Voice")
                            }
                        }
                    }

                    // 3. Digital Companion Overlay Studio (Green-Screen GPU Chroma Key + 6 Flow Slots)
                    item {
                        ExecutiveCard(
                            borderColor = if (profile.companionOverlayEnabled && profile.companionGreenScreenEnabled) {
                                AccentGold.copy(alpha = 0.55f)
                            } else {
                                CardBorder
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Videocam, contentDescription = null, tint = AccentGold)
                                SectionHeader(
                                    title = "Digital Companion Overlay Studio",
                                    subtitle = "Real-time GPU green-screen transparent cutout inside the app UI"
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Enable companion video presence", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Shows ${profile.secretaryName} reacting live to voice, alerts & wins", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.showVideoPresence,
                                    onCheckedChange = { onSaveProfile(profile.copy(showVideoPresence = it)) }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Floating in-UI overlay across tabs", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Stands cleanly above bottom bar; drag left/right or tap to minimize", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.companionOverlayEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(companionOverlayEnabled = it)) }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Green-screen transparent cutout (GPU)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Removes Google Flow chroma-green backdrop with edge despill", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.companionGreenScreenEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(companionGreenScreenEnabled = it)) }
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Companion Overlay Size", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", profile.companionOverlayScale)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentGold
                                )
                            }
                            Slider(
                                value = profile.companionOverlayScale.coerceIn(0.75f, 1.35f),
                                onValueChange = { onSaveProfile(profile.copy(companionOverlayScale = it.coerceIn(0.75f, 1.35f))) },
                                valueRange = 0.75f..1.35f,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = CardBorder
                                )
                            )

                            if (profile.companionGreenScreenEnabled) {
                                Spacer(Modifier.height(6.dp))
                                Text("Green-Screen Key Preset", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ChromaKeyConfig.PRESETS.forEach { preset ->
                                        FilterChip(
                                            selected = profile.chromaKeyHex.equals(preset.hex, ignoreCase = true),
                                            onClick = { onSaveProfile(profile.copy(chromaKeyHex = preset.hex)) },
                                            label = { Text("${preset.label} (${preset.hex})") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = EmeraldAccent.copy(alpha = 0.22f),
                                                selectedLabelColor = EmeraldAccent
                                            )
                                        )
                                    }
                                }

                                Spacer(Modifier.height(6.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Chroma Sensitivity", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    Text("${(profile.chromaKeySensitivity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                                }
                                Slider(
                                    value = profile.chromaKeySensitivity.coerceIn(0.12f, 0.50f),
                                    onValueChange = { onSaveProfile(profile.copy(chromaKeySensitivity = it.coerceIn(0.12f, 0.50f))) },
                                    valueRange = 0.12f..0.50f,
                                    colors = SliderDefaults.colors(thumbColor = AccentGold, activeTrackColor = AccentGold, inactiveTrackColor = CardBorder)
                                )

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Edge Feathering", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    Text("${(profile.chromaKeySmoothness * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                                }
                                Slider(
                                    value = profile.chromaKeySmoothness.coerceIn(0.03f, 0.28f),
                                    onValueChange = { onSaveProfile(profile.copy(chromaKeySmoothness = it.coerceIn(0.03f, 0.28f))) },
                                    valueRange = 0.03f..0.28f,
                                    colors = SliderDefaults.colors(thumbColor = AccentGold, activeTrackColor = AccentGold, inactiveTrackColor = CardBorder)
                                )

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Green Spill Removal (Despill)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    Text("${(profile.chromaKeyDespill * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                                }
                                Slider(
                                    value = profile.chromaKeyDespill.coerceIn(0f, 1f),
                                    onValueChange = { onSaveProfile(profile.copy(chromaKeyDespill = it.coerceIn(0f, 1f))) },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(thumbColor = AccentGold, activeTrackColor = AccentGold, inactiveTrackColor = CardBorder)
                                )
                            }

                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = CardBorder.copy(alpha = 0.65f))
                            Spacer(Modifier.height(10.dp))

                            // Living Wardrobe & 50-Scenario Auto-Import Studio
                            val loadedScenarioCount = remember(videoSlots) {
                                CompanionWardrobeEngine.countLoadedScenarios(videoSlots)
                            }
                            val wardrobeCounts = remember(videoSlots) {
                                CompanionWardrobeEngine.wardrobeClipCounts(videoSlots)
                            }
                            val activeWardrobePref = remember(profile.companionWardrobeMode) {
                                CompanionWardrobe.fromKey(profile.companionWardrobeMode)
                            }
                            val todayFestival = remember {
                                CompanionWardrobeEngine.detectFestival(java.time.LocalDate.now())
                            }
                            Text(
                                text = "Living Wardrobe & 50-Scenario Studio ($loadedScenarioCount/50 loaded)",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentGold
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = buildString {
                                    append("Auto switches outfits by time of day (Morning/Work/Evening/Night), OnePlus Music mood, Saturday Trends & Nepal festivals")
                                    if (todayFestival != null) append(" · Today: ${todayFestival.label}!")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CompanionWardrobe.entries.forEach { w ->
                                    val count = wardrobeCounts[w] ?: 0
                                    val isSelected = activeWardrobePref == w
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { onSelectWardrobeMode(w.key) },
                                        label = {
                                            Text(
                                                text = if (w == CompanionWardrobe.AUTO) {
                                                    "Auto ($count)"
                                                } else if (count > 0) {
                                                    "${w.shortBadge} ($count)"
                                                } else {
                                                    w.shortBadge
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AccentGold.copy(alpha = 0.24f),
                                            selectedLabelColor = AccentGold
                                        )
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onBulkImportCompanionVideos,
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Bulk Import (Multi)", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = onScanCompanionVideosFolder,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Scan Folder", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            // Per-Clip Wardrobe Browser with 1-tap exact preview
                            val loadedWardrobeSpecs = remember(activeWardrobePref, videoSlots) {
                                CompanionWardrobeEngine.scenariosForWardrobe(activeWardrobePref).mapNotNull { spec ->
                                    val path = videoSlots[spec.key] ?: spec.legacyCoreSlot?.let { videoSlots[it.slotKey] }
                                    if (path != null) spec to path else null
                                }
                            }
                            var showAllWardrobeClips by remember(activeWardrobePref) {
                                mutableStateOf(activeWardrobePref != CompanionWardrobe.AUTO)
                            }
                            if (sessionPinnedScenarioKey != null) {
                                val pinnedSpec = remember(sessionPinnedScenarioKey) {
                                    CompanionWardrobeEngine.scenarioForKey(sessionPinnedScenarioKey)
                                }
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = EmeraldAccent.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Assigned for now: ${pinnedSpec?.title ?: sessionPinnedScenarioKey}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = EmeraldAccent
                                            )
                                            Text(
                                                text = "Active this session · resets automatically on app restart",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextMuted
                                            )
                                        }
                                        TextButton(
                                            onClick = { onPinScenarioForSession(null) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("Reset", color = AccentGold)
                                        }
                                    }
                                }
                            }

                            if (loadedWardrobeSpecs.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    onClick = { showAllWardrobeClips = !showAllWardrobeClips },
                                    shape = RoundedCornerShape(10.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (activeWardrobePref == CompanionWardrobe.AUTO) {
                                                    "Preview / Assign Any Imported Clip (${loadedWardrobeSpecs.size})"
                                                } else {
                                                    "${activeWardrobePref.label} Clips (${loadedWardrobeSpecs.size})"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = AccentGold
                                            )
                                            Text(
                                                text = "Tap Now to assign for this session (resets on restart) or ▶ for 12s preview",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextMuted
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showAllWardrobeClips) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = if (showAllWardrobeClips) "Collapse" else "Expand",
                                            tint = AccentGold
                                        )
                                    }
                                }
                                if (showAllWardrobeClips) {
                                    Spacer(Modifier.height(6.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        loadedWardrobeSpecs.forEach { (spec, path) ->
                                            val meta = fileMetadata[path]
                                            val sizeLabel = meta?.takeIf { it.exists }?.let { "${it.lengthBytes / 1024} KB" } ?: "Saved"
                                            val isPinned = sessionPinnedScenarioKey == spec.key
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isPinned) EmeraldAccent.copy(alpha = 0.12f) else ObsidianBg.copy(alpha = 0.55f),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isPinned) EmeraldAccent.copy(alpha = 0.6f) else CardBorder.copy(alpha = 0.7f)
                                                ),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = spec.title,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = TextPrimary
                                                        )
                                                        Text(
                                                            text = "${spec.wardrobe.shortBadge} · ${spec.key} · $sizeLabel",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = TextMuted
                                                        )
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        if (isPinned) {
                                                            Button(
                                                                onClick = { onPinScenarioForSession(null) },
                                                                colors = ButtonDefaults.buttonColors(
                                                                    containerColor = EmeraldAccent,
                                                                    contentColor = ObsidianBg
                                                                ),
                                                                shape = RoundedCornerShape(8.dp),
                                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                                            ) {
                                                                Text("Active", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                                                            }
                                                        } else {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    onPinScenarioForSession(spec.key)
                                                                    onBack()
                                                                },
                                                                shape = RoundedCornerShape(8.dp),
                                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                                            ) {
                                                                Text("Now", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = AccentGold)
                                                            }
                                                        }
                                                        IconButton(
                                                            onClick = {
                                                                onPreviewScenarioVideo(spec.key)
                                                                onBack()
                                                            }
                                                        ) {
                                                            Icon(
                                                                Icons.Default.PlayArrow,
                                                                contentDescription = "Preview ${spec.title}",
                                                                tint = AccentGold,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                        IconButton(onClick = { onRemoveScenarioVideo(spec.key) }) {
                                                            Icon(
                                                                Icons.Default.Delete,
                                                                contentDescription = "Remove ${spec.title}",
                                                                tint = TextMuted,
                                                                modifier = Modifier.size(17.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            Text("Core Google Flow Video Slots (9:16 Green-Screen MP4)", style = MaterialTheme.typography.labelMedium, color = AccentGold)
                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SecretaryVideoSlot.entries.forEach { slot ->
                                    val assigned = videoSlots[slot.slotKey]
                                    val assignedMetadata = assigned?.let(fileMetadata::get)
                                    val exists = assignedMetadata?.exists == true
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = CardSurfaceElevated,
                                        border = BorderStroke(1.dp, if (exists) EmeraldAccent.copy(alpha = 0.45f) else CardBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(slot.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                                Text(
                                                    text = when {
                                                        assigned == null -> slot.subtitle
                                                        assignedMetadata == null -> "Checking saved video…"
                                                        exists -> "Assigned (${assignedMetadata.lengthBytes / 1024} KB)"
                                                        else -> slot.subtitle
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (exists) EmeraldAccent else TextMuted
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (exists) {
                                                    IconButton(onClick = {
                                                        onPreviewFlowVideo(slot)
                                                        onBack()
                                                    }) {
                                                        Icon(Icons.Default.PlayArrow, contentDescription = "Preview", tint = AccentGold, modifier = Modifier.size(19.dp))
                                                    }
                                                }
                                                OutlinedButton(
                                                    onClick = { onPickFlowVideo(slot) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) {
                                                    Text(if (exists) "Replace" else "Import")
                                                }
                                                if (exists) {
                                                    IconButton(onClick = { onRemoveFlowVideo(slot) }) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = TextMuted, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubTab.CONNECTIONS -> {
                    // 1. Day Book Google Sheets Connection
                    item {
                        ExecutiveCard {
                            SectionHeader(
                                title = "Day Book Google Sheets Sync",
                                subtitle = "Compatible with your DayBookTracker Apps Script URL or direct CSV/TSV/JSON import"
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = appsScriptUrl,
                                onValueChange = { appsScriptUrl = it },
                                label = { Text("Apps Script Web App URL (https://script.google.com/macros/s/.../exec)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = spreadsheetId,
                                onValueChange = { spreadsheetId = it },
                                label = { Text("Day Book Spreadsheet ID / URL (optional CSV fallback)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-sync Google Sheets", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Pulls new rows automatically on app open & hourly in background", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.autoSyncDayBook,
                                    onCheckedChange = { onSaveProfile(profile.copy(autoSyncDayBook = it)) }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        onSaveProfile(
                                            profile.copy(
                                                appsScriptUrl = appsScriptUrl.trim(),
                                                spreadsheetId = spreadsheetId.trim()
                                            )
                                        )
                                        onSyncDayBook()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Save & Sync")
                                }
                                OutlinedButton(
                                    onClick = onImportCsvPicker,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Import File")
                                }
                            }
                        }
                    }

                    // 2. Work Workspace (Google Docs, Sheets & Projects Sync)
                    item {
                        ExecutiveCard {
                            SectionHeader(
                                title = "Work Workspace (Google Docs & Sheets)",
                                subtitle = "Sync recent Google Docs/Sheets & your Work Projects sheet (docs/WORK_WORKSPACE_BRIDGE.md)"
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Status: $lastWorkSyncLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentGold
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = workWorkspaceUrl,
                                onValueChange = { workWorkspaceUrl = it },
                                label = { Text("Work Apps Script Web App URL (https://script.google.com/macros/s/.../exec)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = workDriveFolderId,
                                onValueChange = { workDriveFolderId = it },
                                label = { Text("Google Drive Work Folder ID or URL (leave blank for all Drive)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        onSaveProfile(
                                            profile.copy(
                                                workWorkspaceUrl = workWorkspaceUrl.trim(),
                                                workDriveFolderId = workDriveFolderId.trim()
                                            )
                                        )
                                        onSyncWorkWorkspace()
                                    },
                                    enabled = !isSyncingWork,
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isSyncingWork) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ObsidianBg)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Syncing...")
                                    } else {
                                        Text("Save & Sync Work")
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        onSaveProfile(
                                            profile.copy(
                                                workWorkspaceUrl = workWorkspaceUrl.trim(),
                                                workDriveFolderId = workDriveFolderId.trim()
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Save Only")
                                }
                            }
                        }
                    }

                    // 3. Company Email (IMAP), WhatsApp & Cloud Privacy Controls
                    item {
                        ExecutiveCard {
                            SectionHeader(
                                title = "Company Email (IMAP), WhatsApp & Privacy",
                                subtitle = "Read-only TLS IMAPS (port 993) + live WhatsApp capture & Export Chat importer"
                            )
                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Live WhatsApp Notification Capture", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Stores incoming WhatsApp chats locally in SQLite (OTPs filtered)", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.whatsappCaptureEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(whatsappCaptureEnabled = it)) }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = whatsappIgnoredChats,
                                onValueChange = { whatsappIgnoredChats = it },
                                label = { Text("Ignored WhatsApp Chats/Groups (comma-separated)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onSaveProfile(profile.copy(whatsappIgnoredChats = whatsappIgnoredChats.trim())) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Save Ignore List")
                                }
                                OutlinedButton(
                                    onClick = onImportWhatsAppExport,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Import Export")
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = CardBorder)
                            Spacer(Modifier.height(10.dp))

                            Text(
                                text = "Company / Custom Domain IMAP (Read-Only TLS)",
                                style = MaterialTheme.typography.titleSmall,
                                color = AccentGold
                            )
                            Text(
                                text = "Last sync: $lastImapSyncLabel · Uses EXAMINE + BODY.PEEK (never marks mail read on server)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = imapHost,
                                    onValueChange = { imapHost = it },
                                    label = { Text("IMAP Host (e.g. mail.domain.com)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(2f)
                                )
                                OutlinedTextField(
                                    value = imapPort,
                                    onValueChange = { imapPort = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = imapUsername,
                                onValueChange = { imapUsername = it },
                                label = { Text("Email / Username") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = imapPassword,
                                onValueChange = { imapPassword = it },
                                label = { Text("Password or App Password") },
                                visualTransformation = if (showImapPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    TextButton(onClick = { showImapPassword = !showImapPassword }) {
                                        Text(if (showImapPassword) "Hide" else "Show", style = MaterialTheme.typography.labelSmall)
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = imapFolder,
                                onValueChange = { imapFolder = it },
                                label = { Text("Folder (default INBOX)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val p = imapPort.toIntOrNull() ?: 993
                                        val f = imapFolder.trim().ifBlank { "INBOX" }
                                        onSaveProfile(
                                            profile.copy(
                                                imapHost = imapHost.trim(),
                                                imapPort = p,
                                                imapUsername = imapUsername.trim(),
                                                imapPassword = imapPassword,
                                                imapFolder = f
                                            )
                                        )
                                        onTestImapConnection(imapHost.trim(), p, imapUsername.trim(), imapPassword, f)
                                    },
                                    enabled = !isTestingImap && !isSyncingImap,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (isTestingImap) "Testing..." else "Test IMAP")
                                }
                                Button(
                                    onClick = {
                                        val p = imapPort.toIntOrNull() ?: 993
                                        val f = imapFolder.trim().ifBlank { "INBOX" }
                                        onSaveProfile(
                                            profile.copy(
                                                imapHost = imapHost.trim(),
                                                imapPort = p,
                                                imapUsername = imapUsername.trim(),
                                                imapPassword = imapPassword,
                                                imapFolder = f
                                            )
                                        )
                                        onSyncImapNow()
                                    },
                                    enabled = !isSyncingImap && !isTestingImap,
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (isSyncingImap) "Syncing..." else "Save & Sync")
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = CardBorder)
                            Spacer(Modifier.height(10.dp))

                            Text(
                                text = "Cloud AI Data Privacy Controls",
                                style = MaterialTheme.typography.titleSmall,
                                color = EmeraldAccent
                            )
                            Text(
                                text = "Control whether optional Cloud Gemini/OpenAI brains can read local Email, WhatsApp, or Digital Habits tools (offline local Gemma always stays on-device).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Allow Cloud AI to read Email", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = profile.allowCloudReadEmail,
                                    onCheckedChange = { onSaveProfile(profile.copy(allowCloudReadEmail = it)) }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Allow Cloud AI to read WhatsApp", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = profile.allowCloudReadWhatsApp,
                                    onCheckedChange = { onSaveProfile(profile.copy(allowCloudReadWhatsApp = it)) }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Allow Cloud AI to read Digital Habits", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = profile.allowCloudReadDigitalHabits,
                                    onCheckedChange = { onSaveProfile(profile.copy(allowCloudReadDigitalHabits = it)) }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Allow Cloud AI to read OnePlus Music taste", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = profile.allowCloudReadMusic,
                                    onCheckedChange = { onSaveProfile(profile.copy(allowCloudReadMusic = it)) }
                                )
                            }
                        }
                    }

                    // 5. OnePlus Music Beta Bridge
                    item {
                        ExecutiveCard {
                            SectionHeader(
                                title = "OnePlus Music Beta Bridge",
                                subtitle = "Reads favorites, recent plays & live listening sessions via Media3 · Last sync: $lastMusicSyncLabel"
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-track OnePlus Music beta", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Learns favorite artists, genres, skips & listening moods locally", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.onePlusMusicSyncEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(onePlusMusicSyncEnabled = it)) }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = onSyncOnePlusMusic,
                                enabled = !isSyncingMusic,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (isSyncingMusic) "Syncing OnePlus Music Beta..." else "Sync OnePlus Music Beta Now")
                            }
                        }
                    }
                }

                SettingsSubTab.PROFILE_APP -> {
                    // 1. Client Dossier & Targets
                    item {
                        ExecutiveCard {
                            SectionHeader(
                                title = "Client Dossier & Executive Targets",
                                subtitle = "Feed your financial, activity, and focus goals directly to your secretary"
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = userName,
                                    onValueChange = { userName = it },
                                    label = { Text("Your Name") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = secretaryName,
                                    onValueChange = { secretaryName = it },
                                    label = { Text("Secretary Name") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = monthlyBudget,
                                    onValueChange = { monthlyBudget = it.filter { c -> c.isDigit() } },
                                    label = { Text("Monthly Budget (Rs.)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = dailyStepGoal,
                                    onValueChange = { dailyStepGoal = it.filter { c -> c.isDigit() } },
                                    label = { Text("Daily Step Goal") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = dailySocialLimit,
                                onValueChange = { dailySocialLimit = it.filter { c -> c.isDigit() } },
                                label = { Text("Daily Social/Video Cap (minutes, e.g. 90)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = financialGoals,
                                onValueChange = { financialGoals = it },
                                label = { Text("Financial Priorities") },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = healthGoals,
                                onValueChange = { healthGoals = it },
                                label = { Text("Physical Activity Priorities") },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = customNotes,
                                onValueChange = { customNotes = it },
                                label = { Text("Additional Personal Context (income sources, habits, schedule)") },
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    onSaveProfile(
                                        profile.copy(
                                            userName = userName.trim().ifBlank { "Owner" },
                                            secretaryName = secretaryName.trim().ifBlank { "Clara" },
                                            monthlySpendBudget = monthlyBudget.toDoubleOrNull()?.coerceAtLeast(1000.0) ?: profile.monthlySpendBudget,
                                            dailyStepGoal = dailyStepGoal.toIntOrNull()?.coerceIn(1000, 50000) ?: profile.dailyStepGoal,
                                            dailySocialLimitMinutes = dailySocialLimit.toIntOrNull()?.coerceIn(15, 480) ?: profile.dailySocialLimitMinutes,
                                            financialGoals = financialGoals.trim(),
                                            healthGoals = healthGoals.trim(),
                                            customDossierNotes = customNotes.trim()
                                        )
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save Executive Profile")
                            }
                        }
                    }

                    // 2. Chief-of-Staff Autopilot Controls
                    item {
                        ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.45f)) {
                            SectionHeader(
                                title = "Chief-of-Staff Autopilot",
                                subtitle = "Proactive background sync, project discovery, follow-ups & daily digests"
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-sync Drive, IMAP & Habits", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("Silently refreshes Docs/Sheets, company IMAP & screen time in background", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.autoSyncWorkAndImap,
                                    onCheckedChange = { onSaveProfile(profile.copy(autoSyncWorkAndImap = it)) }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Morning Executive Digest", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("7:30 – 11:30 AM summary of top follow-ups, daily cap & priorities", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.morningDigestEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(morningDigestEnabled = it)) }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Evening Wind-Down Check", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text("8:00 – 9:55 PM check on spend, steps, social scroll & tomorrow's #1", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Switch(
                                    checked = profile.eveningWindDownEnabled,
                                    onCheckedChange = { onSaveProfile(profile.copy(eveningWindDownEnabled = it)) }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onRunAutopilotNow,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Run Autopilot Sync & Check Now")
                            }
                        }
                    }

                    // 3. GitHub OTA Self-Updates
                    item {
                        ExecutiveCard(
                            borderColor = if (otaState.availableRelease != null) AccentGold else CardBorder
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = AccentGold)
                                SectionHeader(
                                    title = "App Updates (GitHub OTA)",
                                    subtitle = "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = githubRepo,
                                onValueChange = { githubRepo = it },
                                label = { Text("GitHub Repository (owner/repo)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = githubToken,
                                onValueChange = { githubToken = it },
                                label = { Text("Read-only GitHub PAT (leave blank if repo is public)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Auto-check on app launch", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = profile.autoCheckUpdates,
                                    onCheckedChange = { onSaveProfile(profile.copy(autoCheckUpdates = it)) }
                                )
                            }

                            if (!otaState.statusMessage.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = otaState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (otaState.availableRelease != null) EmeraldAccent else TextSecondary
                                )
                            }

                            val release = otaState.availableRelease
                            if (release != null) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "${release.title} (v${release.versionName})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = AccentGold
                                        )
                                        Text(
                                            text = release.releaseNotes.take(400),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                        if (release.expectedSha256 != null) {
                                            Text(
                                                text = "SHA-256 verified release",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = EmeraldAccent
                                            )
                                        }
                                    }
                                }
                            }

                            if (otaState.isDownloading) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { otaState.downloadProgress },
                                    modifier = Modifier.fillMaxWidth().height(7.dp),
                                    color = AccentGold,
                                    trackColor = CardBorder
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Downloading ${(otaState.downloadProgress * 100).toInt()}%...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentGold
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onSaveProfile(
                                            profile.copy(
                                                githubRepo = githubRepo.trim(),
                                                githubToken = githubToken.trim()
                                            )
                                        )
                                        onCheckForUpdate()
                                    },
                                    enabled = !otaState.isChecking && !otaState.isDownloading,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (otaState.isChecking) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentGold)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Checking...")
                                    } else {
                                        Text("Check for Updates")
                                    }
                                }
                                if (release != null) {
                                    Button(
                                        onClick = onDownloadAndInstallUpdate,
                                        enabled = !otaState.isDownloading,
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (otaState.downloadedApkPath != null) "Install Update" else "Download & Install")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
