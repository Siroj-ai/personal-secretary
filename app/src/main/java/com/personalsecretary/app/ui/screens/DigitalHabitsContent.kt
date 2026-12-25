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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.AppHabitCategory
import com.personalsecretary.app.data.AppUsageAggregate
import com.personalsecretary.app.data.DigitalActivityItem
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.habits.DigitalHabitsManager
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.ProgressRing
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary
import com.personalsecretary.app.ui.theme.VioletAccent

@Composable
fun DigitalHabitsTabContent(
    snapshot: ExecutiveSnapshot,
    profile: SecretaryProfile,
    isImportingHabits: Boolean,
    isSyncingMusic: Boolean = false,
    onOpenUsageAccessSettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onRefreshDigitalHabits: () -> Unit,
    onSyncOnePlusMusic: () -> Unit = {},
    onImportTakeoutHistory: () -> Unit,
    onDeleteDigitalActivityItem: (String) -> Unit,
    onClearDigitalActivityItems: () -> Unit,
    onAskClaraAboutHabits: (String) -> Unit
) {
    val habits = snapshot.digitalHabits
    val music = snapshot.musicTaste
    var showSevenDayApps by remember { mutableStateOf(false) }
    var selectedSourceFilter by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }

    val focusColor = when {
        !habits.hasAnyUsageData -> TextMuted
        habits.focusScorePct >= 70 -> EmeraldAccent
        habits.focusScorePct >= 45 -> AccentGold
        else -> CoralAccent
    }

    val displayedApps = if (showSevenDayApps) habits.topApps7d else habits.topAppsToday.ifEmpty { habits.topApps7d }
    val showingFallback7d = !showSevenDayApps && habits.topAppsToday.isEmpty() && habits.topApps7d.isNotEmpty()

    val filteredActivities = remember(habits.recentActivityItems, selectedSourceFilter, searchQuery) {
        val needle = searchQuery.trim().lowercase()
        habits.recentActivityItems.filter { item ->
            val okSource = when (selectedSourceFilter) {
                "CHROME" -> item.source == DigitalHabitsManager.SOURCE_CHROME_HISTORY
                "YOUTUBE" -> item.source == DigitalHabitsManager.SOURCE_YOUTUBE_HISTORY
                "SHARED" -> item.source == DigitalHabitsManager.SOURCE_SHARED_LINK
                else -> true
            }
            val okSearch = needle.isEmpty() ||
                item.title.lowercase().contains(needle) ||
                item.domainOrChannel.lowercase().contains(needle) ||
                item.topicTag.lowercase().contains(needle)
            okSource && okSearch
        }.take(30)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Focus Score & Screen-Time Balance Card
        item {
            ExecutiveCard(borderColor = focusColor.copy(alpha = 0.5f)) {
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
                        Icon(Icons.Default.Insights, contentDescription = null, tint = AccentGold)
                        Column {
                            Text(
                                text = "Digital Habits & Focus",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Sync: ${habits.lastHabitsSyncLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onRefreshDigitalHabits) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh usage stats", tint = AccentGold)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ProgressRing(
                        progress = if (habits.hasAnyUsageData) habits.focusScorePct / 100f else 0f,
                        ringColor = focusColor,
                        size = 70.dp,
                        strokeWidth = 6.dp,
                        centerText = if (habits.hasAnyUsageData) "${habits.focusScorePct}%" else "--"
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HabitMetricChip(
                                label = "Social / Video",
                                value = ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.todaySocialMinutes),
                                sub = "cap ${profile.dailySocialLimitMinutes}m",
                                tint = if (habits.todaySocialMinutes > profile.dailySocialLimitMinutes) CoralAccent else AccentGold,
                                modifier = Modifier.weight(1f)
                            )
                            HabitMetricChip(
                                label = "Work & Docs",
                                value = ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.todayWorkMinutes),
                                sub = "7d avg ${ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.avgDailyWorkMinutes7d)}",
                                tint = EmeraldAccent,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HabitMetricChip(
                                label = "Browsing",
                                value = ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.todayBrowsingMinutes),
                                sub = "Chat ${ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.todayCommunicationMinutes)}",
                                tint = SkyAccent,
                                modifier = Modifier.weight(1f)
                            )
                            HabitMetricChip(
                                label = "Late Night",
                                value = ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.todayLateNightMinutes),
                                sub = "10 PM – 4 AM",
                                tint = if (habits.todayLateNightMinutes >= 25) CoralAccent else TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (habits.hasAnyUsageData) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "7d avg: Social ${ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.avgDailySocialMinutes7d)}/day · Work ${ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.avgDailyWorkMinutes7d)}/day · Late-night total ${ExecutiveAnalyticsEngine.formatDurationHoursMins(habits.totalLateNightMinutes7d)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        onAskClaraAboutHabits(
                            "Analyze my digital habits (YouTube, Facebook, X, Chrome, Work apps, and late-night scrolling), my browsing/watch interests, my active work projects and margins, and my watch sleep/steps — then give me a practical Personal & Work Life Coaching plan."
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Coach My Personal & Work Life", maxLines = 1, softWrap = false)
                }
            }
        }

        // 2. Android Usage Access Permission Banner (when not yet granted)
        if (!habits.hasUsagePermission) {
            item {
                ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.55f)) {
                    SectionHeader(
                        title = "Enable Android Usage Access",
                        subtitle = "Official read-only screen-time API (no Accessibility scraping)"
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Tracks daily minutes, app opens, and late-night scrolling across YouTube, Facebook, X, Chrome, WhatsApp, Google Docs, Google Sheets & Email locally on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "OnePlus / ColorOS 17.0 tip: If Usage Access says 'Restricted setting', tap Unlock App Info → top-right ⋮ → Allow restricted settings, then tap Grant Usage Access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentGold
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenAppInfoSettings,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Unlock App Info", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = onOpenUsageAccessSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Grant Access", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // 3. Tracked App Screen-Time Breakdown
        item {
            ExecutiveCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = "App Time & Scroll Breakdown",
                        subtitle = when {
                            showSevenDayApps -> "Cumulative foreground minutes (last 7 days)"
                            showingFallback7d -> "No usage today yet — showing last 7 days"
                            else -> "Today's foreground minutes & app opens"
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showSevenDayApps,
                        onClick = { showSevenDayApps = false },
                        label = { Text("Today") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                            selectedLabelColor = AccentGold
                        )
                    )
                    FilterChip(
                        selected = showSevenDayApps,
                        onClick = { showSevenDayApps = true },
                        label = { Text("7 Days") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                            selectedLabelColor = AccentGold
                        )
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (displayedApps.isEmpty()) {
                    Text(
                        text = if (habits.hasUsagePermission) {
                            "No foreground usage recorded yet for this window. Tap Refresh after using YouTube, Chrome, Docs, or WhatsApp."
                        } else {
                            "Grant Usage Access above to track YouTube, Facebook, X, Chrome, WhatsApp, Google Docs & Sheets."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                } else {
                    val maxMins = displayedApps.maxOf { it.totalMinutes }.coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        displayedApps.forEach { app ->
                            AppUsageRow(app = app, maxMinutes = maxMins)
                        }
                    }
                }
            }
        }

        // 4. Chrome History, YouTube Watch History & Share-to-Clara Research
        item {
            ExecutiveCard {
                SectionHeader(
                    title = "Chrome, YouTube & Saved Links",
                    subtitle = "${habits.totalStoredActivityItems} items stored locally (bank/login URLs auto-filtered)"
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Import Google Takeout History.json, watch-history.json, or a Takeout .zip — or use Android Share → Personal Secretary from Chrome, YouTube, X, or Facebook.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onImportTakeoutHistory,
                        enabled = !isImportingHabits,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isImportingHabits) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ObsidianBg)
                            Spacer(Modifier.width(6.dp))
                            Text("Importing...")
                        } else {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import JSON / ZIP", maxLines = 1, softWrap = false)
                        }
                    }
                    if (habits.totalStoredActivityItems > 0) {
                        OutlinedButton(
                            onClick = { showClearConfirm = true },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Clear", color = CoralAccent)
                        }
                    }
                }

                if (habits.topTopics.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Top Interest & Work Topics", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        habits.topTopics.forEach { t ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "${t.label} (${t.count})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentGold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (habits.topDomainsOrChannels.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Top Domains & YouTube Channels", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        habits.topDomainsOrChannels.forEach { d ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, CardBorder)
                            ) {
                                Text(
                                    text = "${d.label} (${d.count})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (habits.totalStoredActivityItems > 0) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Filter history or saved links") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("ALL" to "All", "CHROME" to "Chrome", "YOUTUBE" to "YouTube", "SHARED" to "Shared").forEach { (key, label) ->
                            FilterChip(
                                selected = selectedSourceFilter == key,
                                onClick = { selectedSourceFilter = key },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentGold.copy(alpha = 0.22f),
                                    selectedLabelColor = AccentGold
                                )
                            )
                        }
                    }
                }
            }
        }

        if (filteredActivities.isNotEmpty()) {
            items(filteredActivities, key = { it.id }) { item ->
                DigitalActivityRowCard(
                    item = item,
                    onDelete = { onDeleteDigitalActivityItem(item.id) }
                )
            }
        }

        // 5. OnePlus Music Beta · Listening & Music Preferences
        item {
            ExecutiveCard(
                borderColor = if (music.hasMusicData || music.isOnePlusMusicInstalled) {
                    VioletAccent.copy(alpha = 0.55f)
                } else {
                    CardBorder
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = VioletAccent)
                        Column {
                            Text(
                                text = "OnePlus Music Beta · Taste Profile",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    music.connectedPackage.isNotBlank() -> "Linked · Sync: ${music.lastMusicSyncLabel}"
                                    music.isOnePlusMusicInstalled -> "Detected on device · Tap Sync"
                                    else -> "Not detected yet"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (music.connectedPackage.isNotBlank()) EmeraldAccent else TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onSyncOnePlusMusic, enabled = !isSyncingMusic) {
                        if (isSyncingMusic) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = VioletAccent)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Sync OnePlus Music beta", tint = VioletAccent)
                        }
                    }
                }

                if (music.nowPlayingTitle.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = VioletAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, VioletAccent.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${if (music.isNowPlaying) "♪ Now Playing" else "⏸ Paused"}: ${music.nowPlayingTitle} — ${music.nowPlayingArtist}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = music.tasteHeadline.ifBlank { "Tap Sync to read favorites, recently played & library genres directly from OnePlus Music beta." },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (music.hasMusicData) {
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HabitMetricChip(
                            label = "Favorites",
                            value = "${music.favoritesCount}",
                            sub = "${music.librarySize} in library",
                            tint = VioletAccent,
                            modifier = Modifier.weight(1f)
                        )
                        HabitMetricChip(
                            label = "Tracked Plays",
                            value = "${music.totalTrackedPlays}",
                            sub = if (music.peakListeningWindow.isNotBlank()) "Peak: ${music.peakListeningWindow}" else "${music.totalListenMinutes}m",
                            tint = AccentGold,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (music.topArtists.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Top Artists", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            music.topArtists.take(6).forEach { a ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, VioletAccent.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = "${a.label} (${a.count})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (music.topGenres.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Top Genres & Vibes", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            music.topGenres.take(5).forEach { g ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = AccentGold.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = g.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentGold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (music.moodTraits.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        music.moodTraits.take(3).forEach { trait ->
                            Text(
                                text = "• $trait",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSyncOnePlusMusic,
                        enabled = !isSyncingMusic,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isSyncingMusic) "Syncing..." else "Sync Music", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            onAskClaraAboutHabits(
                                "Analyze my OnePlus Music beta listening history, favorite songs, top artists, genres, and time-of-day moods using get_music_preferences — summarize my music personality and suggest 5 fresh songs or artists I'd love."
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VioletAccent, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Analyze Taste", maxLines = 1)
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Imported History & Links?") },
            text = { Text("This deletes all locally imported Chrome/YouTube history and shared links from SQLite. Screen-time usage stats remain intact.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearDigitalActivityItems()
                }) {
                    Text("Clear All", color = CoralAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HabitMetricChip(
    label: String,
    value: String,
    sub: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleSmall, color = tint, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AppUsageRow(
    app: AppUsageAggregate,
    maxMinutes: Int
) {
    val catColor = when (app.category) {
        AppHabitCategory.SOCIAL_VIDEO -> CoralAccent
        AppHabitCategory.WORK_PRODUCTIVITY -> EmeraldAccent
        AppHabitCategory.BROWSING -> SkyAccent
        AppHabitCategory.COMMUNICATION -> AccentGold
        AppHabitCategory.OTHER -> VioletAccent
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = app.appLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = catColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = app.category.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = catColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
            }
            val lateStr = if (app.lateNightMinutes > 0) " · ${ExecutiveAnalyticsEngine.formatDurationHoursMins(app.lateNightMinutes)} late" else ""
            Text(
                text = "${ExecutiveAnalyticsEngine.formatDurationHoursMins(app.totalMinutes)} (${app.launchCount}x)$lateStr",
                style = MaterialTheme.typography.labelSmall,
                color = if (app.lateNightMinutes >= 20) CoralAccent else TextSecondary,
                maxLines = 1
            )
        }
        LinearProgressIndicator(
            progress = { (app.totalMinutes.toFloat() / maxMinutes.toFloat()).coerceIn(0.03f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = catColor,
            trackColor = CardBorder
        )
    }
}

@Composable
private fun DigitalActivityRowCard(
    item: DigitalActivityItem,
    onDelete: () -> Unit
) {
    val (sourceLabel, sourceColor) = when (item.source) {
        DigitalHabitsManager.SOURCE_YOUTUBE_HISTORY -> "YouTube" to CoralAccent
        DigitalHabitsManager.SOURCE_CHROME_HISTORY -> "Chrome" to SkyAccent
        else -> "Shared" to AccentGold
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = sourceColor.copy(alpha = 0.16f)) {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = sourceColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = CardBorder.copy(alpha = 0.5f)) {
                        Text(
                            text = item.topicTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.domainOrChannel} · ${ExecutiveAnalyticsEngine.formatMillisDateTime(item.timestampMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete item", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}
