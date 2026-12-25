package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.ProactiveSuggestion
import com.personalsecretary.app.data.ProactiveSuggestionType
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.media.ChromaKeyConfig
import com.personalsecretary.app.media.ChromaKeyExoVideoPlayer
import com.personalsecretary.app.media.SecretaryPresenceBanner
import com.personalsecretary.app.ui.components.AuroraHubTopBar
import com.personalsecretary.app.ui.components.BentoMetricTile
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.InsightCard
import com.personalsecretary.app.ui.components.ProgressRing
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.components.formatExecutiveMarkdown
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AuroraSapphire
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary
import com.personalsecretary.app.ui.theme.VioletAccent
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun BriefingScreen(
    snapshot: ExecutiveSnapshot,
    profile: SecretaryProfile,
    activeVideoSlot: SecretaryVideoSlot,
    activeAlertReason: String?,
    videoSlots: Map<String, String>,
    engineStatusLabel: String,
    briefingText: String,
    isGeneratingBriefing: Boolean,
    isSpeakingVoice: Boolean,
    isSyncingAll: Boolean,
    availableOtaVersion: String?,
    onOpenOtaSetup: () -> Unit,
    onOpenSettings: () -> Unit = onOpenOtaSetup,
    onOpenSearch: () -> Unit = {},
    onGenerateBriefing: () -> Unit,
    onSpeakBriefing: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onRefreshAll: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenAdvisor: (String?) -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenFinances: () -> Unit,
    onOpenPhysical: () -> Unit,
    onOpenMusic: () -> Unit = onOpenPhysical,
    onAcceptSuggestion: (ProactiveSuggestion) -> Unit = {},
    onDismissSuggestion: (String) -> Unit = {},
    onSaveWeeklyProfileToMemory: () -> Unit = {},
    onAlertBadgeClick: (() -> Unit)? = null,
    onOpenBalanceGaps: (() -> Unit)? = null,
    onOneShotFinished: () -> Unit = {},
    resolvedVideoPathOverride: String? = null,
    activeWardrobeBadge: String = "",
    useFloatingOverlay: Boolean = false
) {
    val cur = profile.currencySymbol
    var expandWeeklyProfile by rememberSaveable { mutableStateOf(false) }
    val hour = LocalTime.now().hour
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    val dateLabel = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    }

    val resolvedVideoPath = resolvedVideoPathOverride
        ?: videoSlots[activeVideoSlot.slotKey]
        ?: videoSlots[SecretaryVideoSlot.IDLE.slotKey]
    val stepProgress = if (profile.dailyStepGoal > 0) {
        (snapshot.todaySteps.toFloat() / profile.dailyStepGoal.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val budgetProgress = (snapshot.budgetUsedPercent / 100.0).toFloat().coerceIn(0f, 1f)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Obsidian Aurora Top Bar (Untruncated Greeting + Sync + Search + Settings)
        item {
            AuroraHubTopBar(
                title = "Hi, ${profile.userName.ifBlank { "there" }}",
                subtitle = "$greeting · $dateLabel",
                hasUpdateBadge = !availableOtaVersion.isNullOrBlank(),
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                extraAction = {
                    Surface(
                        onClick = { if (!isSyncingAll) onRefreshAll() },
                        shape = CircleShape,
                        color = CardSurface,
                        border = BorderStroke(0.75.dp, CardBorder.copy(alpha = 0.7f)),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isSyncingAll) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentGold)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Sync all", tint = AccentGold, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                }
            )
        }

        // 2. OTA Update Available Banner
        if (!availableOtaVersion.isNullOrBlank()) {
            item {
                Surface(
                    onClick = onOpenOtaSetup,
                    shape = RoundedCornerShape(16.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(0.85.dp, AccentGold.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = AccentGold)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update v$availableOtaVersion Available",
                                style = MaterialTheme.typography.titleSmall,
                                color = AccentGold
                            )
                            Text(
                                text = "Tap to review release notes and install OTA via GitHub",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // 3. Dedicated Unobstructed Hero Digital Companion Stage (Zero Card Overlap!)
        if (profile.showVideoPresence) {
            item {
                val videoFile = remember(resolvedVideoPath) {
                    resolvedVideoPath?.let(::File)?.takeIf { it.exists() && it.length() > 1024L }
                }
                val chromaConfig = remember(
                    profile.companionGreenScreenEnabled,
                    profile.chromaKeyHex,
                    profile.chromaKeySensitivity,
                    profile.chromaKeySmoothness,
                    profile.chromaKeyDespill
                ) { ChromaKeyConfig.fromProfile(profile) }

                val moodColor = when (activeVideoSlot) {
                    SecretaryVideoSlot.SPEAKING, SecretaryVideoSlot.CELEBRATING -> EmeraldAccent
                    SecretaryVideoSlot.ALERT -> CoralAccent
                    SecretaryVideoSlot.GREETING -> SkyAccent
                    else -> AccentGold
                }
                val isOneShot = activeVideoSlot == SecretaryVideoSlot.GREETING || activeVideoSlot == SecretaryVideoSlot.CELEBRATING
                val statusText = when {
                    isSpeakingVoice -> "Speaking Live"
                    activeVideoSlot == SecretaryVideoSlot.THINKING -> "Analyzing..."
                    activeVideoSlot == SecretaryVideoSlot.GREETING -> "Welcome Back!"
                    activeVideoSlot == SecretaryVideoSlot.CELEBRATING -> "Great Win!"
                    activeVideoSlot == SecretaryVideoSlot.ALERT -> activeAlertReason ?: "Attention Needed"
                    else -> "All Systems Ready"
                }

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = CardSurface,
                    border = BorderStroke(
                        width = 0.85.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                AccentGold.copy(alpha = 0.45f),
                                AuroraSapphire.copy(alpha = 0.35f),
                                CardBorder.copy(alpha = 0.6f)
                            )
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(238.dp)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        moodColor.copy(alpha = 0.16f),
                                        AuroraSapphire.copy(alpha = 0.10f),
                                        Color.Transparent
                                    )
                                )
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            // Left Column: Companion Identity, Live Status Pill, Now Playing, Quick Actions
                            Column(
                                modifier = Modifier
                                    .weight(1.18f)
                                    .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 6.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = profile.secretaryName,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(
                                                engineStatusLabel
                                                    .replace(" (Cloud · Assistant)", " · Cloud AI")
                                                    .replace(" (GPU · Tools)", " · On-Device")
                                            )
                                            if (activeWardrobeBadge.isNotBlank() && !activeWardrobeBadge.equals("Evening", ignoreCase = true)) {
                                                append(" · $activeWardrobeBadge")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    // Live clickable status / alert pill
                                    Surface(
                                        onClick = {
                                            if (activeVideoSlot == SecretaryVideoSlot.ALERT && onAlertBadgeClick != null) {
                                                onAlertBadgeClick()
                                            } else {
                                                onOpenAdvisor(null)
                                            }
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = ObsidianBg.copy(alpha = 0.72f),
                                        border = BorderStroke(0.75.dp, moodColor.copy(alpha = 0.65f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(moodColor)
                                            )
                                            Text(
                                                text = statusText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    // Compact live OnePlus Music pill if playing
                                    if (snapshot.musicTaste.nowPlayingTitle.isNotBlank()) {
                                        Surface(
                                            onClick = onOpenMusic,
                                            shape = RoundedCornerShape(50),
                                            color = VioletAccent.copy(alpha = 0.14f),
                                            border = BorderStroke(0.75.dp, VioletAccent.copy(alpha = 0.4f))
                                        ) {
                                            Text(
                                                text = "♪ ${snapshot.musicTaste.nowPlayingTitle}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = VioletAccent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onOpenAdvisor(null) },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ask", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (isSpeakingVoice) {
                                                onStopSpeaking()
                                            } else {
                                                val txt = briefingText.ifBlank { snapshot.weeklyExecutiveProfile.headline }
                                                if (txt.isNotBlank()) onSpeakBriefing(txt) else onGenerateBriefing()
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isSpeakingVoice) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = null,
                                            tint = if (isSpeakingVoice) CoralAccent else AccentGold,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isSpeakingVoice) "Stop" else "Brief", maxLines = 1)
                                    }
                                }
                            }

                            // Right Column: Unobstructed Real-Time GPU Green-Screen Cutout standing cleanly on the stage floor
                            Box(
                                modifier = Modifier
                                    .weight(0.92f)
                                    .fillMaxSize(),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                if (videoFile != null) {
                                    ChromaKeyExoVideoPlayer(
                                        file = videoFile,
                                        chromaConfig = chromaConfig,
                                        isMuted = profile.videoMuted,
                                        repeatLoop = !isOneShot,
                                        onPlaybackEnded = { if (isOneShot) onOneShotFinished() },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    IconButton(
                                        onClick = onToggleMute,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianBg.copy(alpha = 0.6f))
                                    ) {
                                        Icon(
                                            imageVector = if (profile.videoMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = "Toggle companion audio",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .padding(bottom = 28.dp)
                                            .size(84.dp)
                                            .clip(CircleShape)
                                            .background(AccentGold.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AccentGold, modifier = Modifier.size(36.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Compact 2x2 Bento Executive Pulse Grid
        item {
            val wp = snapshot.workPortfolio
            val workAlertsCount = snapshot.overdueTasksCount + snapshot.urgentEmailsCount + wp.overdueProjectsCount
            val music = snapshot.musicTaste

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoMetricTile(
                        icon = Icons.Default.Wallet,
                        accent = if (snapshot.budgetUsedPercent >= 85.0) CoralAccent else EmeraldAccent,
                        label = "Money · Liquid",
                        value = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.debitBalance),
                        subtext = "Budget ${snapshot.budgetUsedPercent.toInt()}% used",
                        progress = budgetProgress,
                        badgeText = "${snapshot.budgetUsedPercent.toInt()}%",
                        onClick = onOpenFinances,
                        modifier = Modifier.weight(1f)
                    )
                    BentoMetricTile(
                        icon = Icons.AutoMirrored.Filled.EventNote,
                        accent = if (workAlertsCount > 0) CoralAccent else SkyAccent,
                        label = "Work · Projects",
                        value = if (wp.totalProjects > 0) "${wp.activeCount} active" else "${snapshot.pendingTasks.size} open tasks",
                        subtext = when {
                            workAlertsCount > 0 -> "$workAlertsCount alert${if (workAlertsCount == 1) "" else "s"} waiting"
                            snapshot.unreadEmailsCount > 0 -> "${snapshot.unreadEmailsCount} unread email${if (snapshot.unreadEmailsCount == 1) "" else "s"}"
                            else -> "Schedule & inbox clear"
                        },
                        badgeText = if (workAlertsCount > 0) "$workAlertsCount!" else null,
                        onClick = onOpenSchedule,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoMetricTile(
                        icon = Icons.AutoMirrored.Filled.DirectionsWalk,
                        accent = if (stepProgress >= 1f) EmeraldAccent else SkyAccent,
                        label = "Steps & Focus",
                        value = "${String.format(Locale.US, "%,d", snapshot.todaySteps)} steps",
                        subtext = if (snapshot.digitalHabits.hasAnyUsageData) {
                            "Focus ${snapshot.digitalHabits.focusScorePct}% · Goal ${profile.dailyStepGoal / 1000}k"
                        } else {
                            "Goal ${String.format(Locale.US, "%,d", profile.dailyStepGoal)}"
                        },
                        progress = if (snapshot.todaySteps > 0L) stepProgress.coerceAtLeast(0.03f) else 0f,
                        badgeText = if (snapshot.digitalHabits.hasAnyUsageData) "${snapshot.digitalHabits.focusScorePct}%" else null,
                        onClick = onOpenPhysical,
                        modifier = Modifier.weight(1f)
                    )
                    BentoMetricTile(
                        icon = Icons.Default.MusicNote,
                        accent = VioletAccent,
                        label = "OnePlus Music",
                        value = when {
                            music.nowPlayingTitle.isNotBlank() -> music.nowPlayingTitle
                            music.topArtists.isNotEmpty() -> music.topArtists.first().label
                            else -> "Tap to Sync"
                        },
                        subtext = when {
                            music.nowPlayingArtist.isNotBlank() -> music.nowPlayingArtist
                            music.topGenres.isNotEmpty() -> "${music.topGenres.first().label} · ${music.favoritesCount} favs"
                            else -> "Taste & live controls"
                        },
                        badgeText = if (music.favoritesCount > 0) "${music.favoritesCount} ♥" else null,
                        onClick = onOpenMusic,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5. Horizontal Swipeable Chief-of-Staff Autopilot Carousel
        if (snapshot.proactiveSuggestions.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Autopilot Actions",
                    subtitle = if (snapshot.proactiveSuggestions.size > 1) {
                        "Swipe cards → 1-tap detections across Drive, Email & Money"
                    } else {
                        "Proactive detection across your connected data"
                    }
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(snapshot.proactiveSuggestions.take(5), key = { it.id }) { suggestion ->
                        Box(modifier = Modifier.width(310.dp)) {
                            ProactiveSuggestionCard(
                                suggestion = suggestion,
                                onPrimaryAction = {
                                    when (suggestion.type) {
                                        ProactiveSuggestionType.TRACK_WORK_PROJECT,
                                        ProactiveSuggestionType.FOLLOW_UP_REMINDER -> onAcceptSuggestion(suggestion)
                                        ProactiveSuggestionType.HABIT_RESET,
                                        ProactiveSuggestionType.FINANCIAL_ACTION -> {
                                            onOpenAdvisor(suggestion.advisorPrompt.ifBlank { suggestion.title })
                                        }
                                    }
                                },
                                onAskAdvisor = {
                                    onOpenAdvisor(suggestion.advisorPrompt.ifBlank { "Help me with: ${suggestion.title}" })
                                },
                                onDismiss = { onDismissSuggestion(suggestion.id) }
                            )
                        }
                    }
                }
            }
        }

        // Living Personal & Work Executive Profile (Weekly Coach)
        if (snapshot.weeklyExecutiveProfile.hasContent) {
            item {
                val wp = snapshot.weeklyExecutiveProfile
                ExecutiveCard(borderColor = VioletAccent.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Psychology, contentDescription = null, tint = AccentGold, modifier = Modifier.size(19.dp))
                            Column {
                                Text(
                                    text = "Personal & Work Profile",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = wp.weekLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                        TextButton(onClick = { expandWeeklyProfile = !expandWeeklyProfile }) {
                            Text(if (expandWeeklyProfile) "Hide" else "Patterns", color = AccentGold)
                        }
                    }
                    if (wp.headline.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = wp.headline,
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentGold,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (expandWeeklyProfile) {
                        val allBullets = buildList {
                            wp.workPatterns.forEach { add("Work: $it") }
                            wp.financialPatterns.forEach { add("Money: $it") }
                            wp.personalHabitPatterns.forEach { add("Habits: $it") }
                        }
                        if (allBullets.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            allBullets.take(6).forEach { line ->
                                Text(
                                    text = "• $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                        if (wp.recommendedFocusRules.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("Focus Rules This Week:", style = MaterialTheme.typography.labelSmall, color = EmeraldAccent)
                            wp.recommendedFocusRules.take(3).forEach { rule ->
                                Text(
                                    text = "→ $rule",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onSaveWeeklyProfileToMemory,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save to Memory", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = {
                                onOpenAdvisor(
                                    "Run my Weekly Personal & Work Executive Review using get_chief_of_staff_brief, my Google Drive docs, company emails, WhatsApp, finances, and digital habits — tell me my top 3 blind spots and exact focus rules for next week."
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Weekly Review", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Daily Expense Coach Snapshot
        if (snapshot.dailyExpenses14d.isNotEmpty()) {
            item {
                val dailyOver = snapshot.dailyBudgetAllowance > 0.0 &&
                    (snapshot.todaySpend > snapshot.dailyBudgetAllowance || snapshot.avgDailySpend7d > snapshot.dailyBudgetAllowance * 1.15)
                ExecutiveCard(
                    borderColor = if (dailyOver) CoralAccent.copy(alpha = 0.45f) else EmeraldAccent.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Daily Expenses & Coach",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Cap ${cur} ${String.format(Locale.US, "%,.0f", snapshot.dailyBudgetAllowance)}/d · 7d avg ${cur} ${String.format(Locale.US, "%,.0f", snapshot.avgDailySpend7d)}/d",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenFinances,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Details", maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CardSurfaceElevated,
                            border = BorderStroke(1.dp, CardBorder),
                            modifier = Modifier.weight(1f).clickable(onClick = onOpenFinances)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Today", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.todaySpend),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (snapshot.dailyBudgetAllowance > 0.0 && snapshot.todaySpend > snapshot.dailyBudgetAllowance) CoralAccent else EmeraldAccent,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CardSurfaceElevated,
                            border = BorderStroke(1.dp, CardBorder),
                            modifier = Modifier.weight(1f).clickable(onClick = onOpenFinances)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Yesterday", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.yesterdaySpend),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (snapshot.dailyBudgetAllowance > 0.0 && snapshot.yesterdaySpend > snapshot.dailyBudgetAllowance) CoralAccent else TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (snapshot.dailyCoachingHeadline.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = snapshot.dailyCoachingHeadline,
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentGold,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    snapshot.dailyCoachingSuggestions.firstOrNull()?.let { topTip ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "• $topTip",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onOpenAdvisor("Analyze my daily expenses over the last 7 days against my daily cap and suggest concrete ways to improve today's spending.")
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp), tint = AccentGold)
                        Spacer(Modifier.width(6.dp))
                        Text("Ask ${profile.secretaryName} for Daily Advice", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Executive Briefing Card
        item {
            ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
                        Text(
                            text = "${profile.secretaryName}'s Briefing",
                            style = MaterialTheme.typography.titleMedium,
                            color = AccentGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val resolvedBriefing = briefingText.ifBlank {
                        ExecutiveAnalyticsEngine.buildDeterministicBriefing(snapshot, profile)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                if (isSpeakingVoice) onStopSpeaking() else onSpeakBriefing(resolvedBriefing)
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isSpeakingVoice) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isSpeakingVoice) "Stop speaking" else "Read briefing aloud",
                                tint = if (isSpeakingVoice) CoralAccent else AccentGold,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Button(
                            onClick = onGenerateBriefing,
                            enabled = !isGeneratingBriefing,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            if (isGeneratingBriefing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ObsidianBg)
                                Spacer(Modifier.width(6.dp))
                                Text("Briefing...", maxLines = 1, softWrap = false)
                            } else {
                                Text("Generate", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val resolvedBriefingText = briefingText.ifBlank {
                    ExecutiveAnalyticsEngine.buildDeterministicBriefing(snapshot, profile)
                }
                val formattedBriefing = remember(resolvedBriefingText) {
                    formatExecutiveMarkdown(
                        raw = resolvedBriefingText,
                        boldColor = TextPrimary,
                        headingColor = AccentGold
                    )
                }
                Text(
                    text = formattedBriefing,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onOpenAdvisor("Give me a concise action plan across my schedule, work tasks, finances, and health for the next 48 hours.") },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("48h Plan", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onOpenAdvisor("Brief my schedule today, pending work, spending status, and steps.") },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Consult ${profile.secretaryName}", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Priority Alerts & Insights
        if (snapshot.insights.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Priority Alerts & Insights",
                    subtitle = "Computed locally across finances, schedule, inbox & health"
                )
            }
            items(snapshot.insights, key = { it.id }) { insight ->
                if (insight.id == "balance_gap" && onOpenBalanceGaps != null && snapshot.hygieneReport.balanceAnomalies.isNotEmpty()) {
                    val gapCount = snapshot.hygieneReport.balanceAnomalies.size
                    InsightCard(
                        insight = insight,
                        actionHint = "Tap to view all $gapCount flagged balance gap${if (gapCount == 1) "" else "s"} ›",
                        onClick = onOpenBalanceGaps
                    )
                } else {
                    InsightCard(insight = insight)
                }
            }
        }
    }
}

@Composable
private fun PillarPulseRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    headline: String,
    subtitle: String,
    ringProgress: Float,
    ringColor: Color,
    ringLabel: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = iconTint.copy(alpha = 0.14f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.padding(9.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.labelMedium, color = TextMuted)
                    Text(headline, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
                }
            }
            Spacer(Modifier.width(10.dp))
            ProgressRing(
                progress = ringProgress,
                ringColor = ringColor,
                centerText = ringLabel
            )
        }
    }
}

@Composable
private fun ProactiveSuggestionCard(
    suggestion: ProactiveSuggestion,
    onPrimaryAction: () -> Unit,
    onAskAdvisor: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = when (suggestion.type) {
        ProactiveSuggestionType.TRACK_WORK_PROJECT -> AccentGold
        ProactiveSuggestionType.FOLLOW_UP_REMINDER -> CoralAccent
        ProactiveSuggestionType.HABIT_RESET -> SkyAccent
        ProactiveSuggestionType.FINANCIAL_ACTION -> EmeraldAccent
    }
    val hasSecondaryAdvisor = suggestion.type == ProactiveSuggestionType.TRACK_WORK_PROJECT ||
        suggestion.type == ProactiveSuggestionType.FOLLOW_UP_REMINDER

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = accent.copy(alpha = 0.16f)) {
                        Text(
                            text = suggestion.type.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                    Text(
                        text = suggestion.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss suggestion",
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = suggestion.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = suggestion.detail,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPrimaryAction,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = if (hasSecondaryAdvisor) Modifier.weight(1f) else Modifier.fillMaxWidth()
                ) {
                    Text(suggestion.primaryActionLabel, maxLines = 1, softWrap = false)
                }
                if (hasSecondaryAdvisor) {
                    OutlinedButton(
                        onClick = onAskAdvisor,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Ask Clara", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
