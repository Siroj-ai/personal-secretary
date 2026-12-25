package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ChatMessage
import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.media.ChromaKeyConfig
import com.personalsecretary.app.media.SecretaryPresenceBanner
import com.personalsecretary.app.ui.components.formatExecutiveMarkdown
import com.personalsecretary.app.ui.isMessageCurrentlySpeaking
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AccentGoldSoft
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AdvisorScreen(
    profile: SecretaryProfile,
    messages: List<ChatMessage>,
    streamingReply: String,
    isGenerating: Boolean,
    thinkingStatus: String? = null,
    engineStatusLabel: String,
    isGemmaReady: Boolean,
    isSpeakingVoice: Boolean,
    activeMessageId: String?,
    activeVideoSlot: SecretaryVideoSlot,
    activeAlertReason: String?,
    videoSlots: Map<String, String>,
    onSendMessage: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onClearChat: () -> Unit,
    onToggleVoiceBriefing: () -> Unit,
    onSpeakMessage: (String, String) -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleVideoMute: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenBrainSetup: () -> Unit,
    onAlertBadgeClick: (() -> Unit)? = null,
    resolvedVideoPathOverride: String? = null,
    useFloatingOverlay: Boolean = false
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val quickPrompts = remember {
        listOf(
            "Coach my personal & work habits",
            "Review my work projects & margins",
            "Sync Google Sheet & check my balance",
            "Total debit and credit all time excluding SSF",
            "Top 5 merchants I spent on this year",
            "Analyze my daily expenses",
            "What was my spending yesterday?",
            "Suggest Nepal IPOs & NEPSE shares",
            "Summarize my recent emails",
            "Brief my schedule & work today",
            "Plan my SSF loan payoff",
            "Review my steps & watch health"
        )
    }

    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(messages.size, isGenerating, isKeyboardOpen) {
        val lastIdx = listState.layoutInfo.totalItemsCount - 1
        if (lastIdx >= 0) {
            listState.animateScrollToItem(lastIdx)
        }
    }

    LaunchedEffect(streamingReply.length) {
        if (streamingReply.isNotEmpty()) {
            val lastIdx = listState.layoutInfo.totalItemsCount - 1
            if (lastIdx >= 0) {
                listState.scrollToItem(lastIdx)
            }
        }
    }

    val resolvedVideoPath = resolvedVideoPathOverride
        ?: videoSlots[activeVideoSlot.slotKey]
        ?: videoSlots[SecretaryVideoSlot.IDLE.slotKey]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = if (isKeyboardOpen) 8.dp else 92.dp)
    ) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${profile.secretaryName} · Digital Companion",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Text(
                    text = engineStatusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isGemmaReady) EmeraldAccent else AccentGold
                )
            }
            Row {
                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Omni-Search",
                        tint = AccentGold
                    )
                }
                IconButton(onClick = onToggleVoiceBriefing) {
                    Icon(
                        imageVector = if (profile.voiceBriefingEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = "Toggle spoken responses",
                        tint = if (profile.voiceBriefingEnabled) AccentGold else TextMuted
                    )
                }
                IconButton(onClick = onOpenBrainSetup) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "AI & Voice Settings",
                        tint = TextSecondary
                    )
                }
                IconButton(onClick = onClearChat) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Clear conversation",
                        tint = TextMuted
                    )
                }
            }
        }

        if (profile.showVideoPresence && resolvedVideoPath != null && !isKeyboardOpen) {
            Spacer(Modifier.height(8.dp))
            SecretaryPresenceBanner(
                secretaryName = profile.secretaryName,
                activeSlot = activeVideoSlot,
                videoPath = resolvedVideoPath,
                statusBadge = when {
                    isSpeakingVoice -> "Speaking Live"
                    activeVideoSlot == SecretaryVideoSlot.THINKING -> "Thinking..."
                    activeVideoSlot == SecretaryVideoSlot.GREETING -> "Welcome!"
                    activeVideoSlot == SecretaryVideoSlot.CELEBRATING -> "Nice Win!"
                    isGenerating -> "Briefing Live"
                    activeVideoSlot == SecretaryVideoSlot.ALERT -> activeAlertReason ?: "Companion Alert"
                    else -> engineStatusLabel
                },
                isMuted = profile.videoMuted,
                onToggleMute = onToggleVideoMute,
                onStatusBadgeClick = if (activeVideoSlot == SecretaryVideoSlot.ALERT) onAlertBadgeClick else null,
                chromaKeyConfig = ChromaKeyConfig.fromProfile(profile),
                height = 148.dp
            )
        }

        if (!isGemmaReady) {
            Spacer(Modifier.height(8.dp))
            Surface(
                onClick = onOpenBrainSetup,
                shape = RoundedCornerShape(12.dp),
                color = AccentGoldSoft,
                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Deterministic Consultant active. Tap here to load a local .litertlm model or configure optional Gemini Cloud API.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentGold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick executive prompts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickPrompts.forEach { prompt ->
                AssistChip(
                    onClick = { if (!isGenerating) onSendMessage(prompt) },
                    label = { Text(prompt, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Chat Transcript
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (messages.isEmpty() && streamingReply.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardSurface,
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Ready for your consultation, ${profile.userName}.",
                                style = MaterialTheme.typography.titleMedium,
                                color = AccentGold
                            )
                            Text(
                                text = "Ask about your calendar meetings, work priorities, Day Book cash flow, Credit Card & SSF position, or your OnePlus 13 steps and watch health vitals. Everything runs privately on-device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubble(
                    message = msg,
                    isSpeakingVoice = isSpeakingVoice && isMessageCurrentlySpeaking(msg.id, activeMessageId),
                    onSpeakMessage = { text -> onSpeakMessage(text, msg.id) },
                    onStopSpeaking = onStopSpeaking
                )
            }

            if (isGenerating) {
                item(key = "streaming_live") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentGold
                                )
                                Text(
                                    text = when {
                                        streamingReply.isNotEmpty() -> "${profile.secretaryName} is responding"
                                        !thinkingStatus.isNullOrBlank() -> thinkingStatus
                                        else -> "Reviewing your financial & health dossier..."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentGold
                                )
                            }
                            if (streamingReply.isNotEmpty()) {
                                Text(
                                    text = formatExecutiveMarkdown(
                                        raw = streamingReply,
                                        boldColor = TextPrimary,
                                        headingColor = AccentGold
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            item(key = "bottom_anchor") {
                Spacer(Modifier.height(2.dp))
            }
        }

        Spacer(Modifier.height(8.dp))

        // Composer
        val submitDraft = {
            val text = draft.trim()
            if (text.isNotEmpty() && !isGenerating) {
                draft = ""
                onSendMessage(text)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Ask your secretary...", color = TextMuted) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                shape = RoundedCornerShape(16.dp),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AccentGold,
                    focusedBorderColor = AccentGold,
                    unfocusedBorderColor = CardBorder,
                    focusedContainerColor = CardSurfaceElevated,
                    unfocusedContainerColor = CardSurface
                ),
                modifier = Modifier.weight(1f)
            )
            if (isGenerating) {
                Surface(
                    onClick = onStopGeneration,
                    shape = RoundedCornerShape(14.dp),
                    color = CoralAccent,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop",
                        tint = ObsidianBg,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Surface(
                    onClick = submitDraft,
                    shape = RoundedCornerShape(14.dp),
                    color = AccentGold,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = ObsidianBg,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    isSpeakingVoice: Boolean,
    onSpeakMessage: (String) -> Unit,
    onStopSpeaking: () -> Unit
) {
    val isUser = message.role == ChatRole.USER
    val bg = if (isUser) AccentGoldSoft else CardSurfaceElevated
    val border = if (isUser) AccentGold.copy(alpha = 0.55f) else CardBorder

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = bg,
            border = BorderStroke(1.dp, border),
            modifier = Modifier.fillMaxWidth(if (isUser) 0.86f else 0.96f)
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (isUser) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                } else {
                    val formatted = remember(message.content) {
                        formatExecutiveMarkdown(
                            raw = message.content,
                            boldColor = TextPrimary,
                            headingColor = AccentGold
                        )
                    }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
                if (!isUser) {
                    val speed = message.tokensPerSec?.let {
                        " · ${String.format(Locale.US, "%.1f", it)} tok/s"
                    }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${message.engineTag}$speed",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (isSpeakingVoice) onStopSpeaking() else onSpeakMessage(message.content)
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = if (isSpeakingVoice) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isSpeakingVoice) "Stop speaking" else "Speak reply",
                                tint = if (isSpeakingVoice) CoralAccent else AccentGold,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
