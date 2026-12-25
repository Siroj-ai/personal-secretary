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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AccentGoldSoft
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary

@Composable
fun WhatsAppInboxSection(
    messages: List<WhatsAppMessageItem>,
    unreadCount: Int,
    activeChatsCount: Int,
    notificationAccessGranted: Boolean,
    whatsappCaptureEnabled: Boolean,
    statusToast: String?,
    onOpenNotificationAccessSettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onImportWhatsAppExport: () -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onConvertToTask: (WhatsAppMessageItem) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onAskClaraAboutWhatsApp: (String) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf("ALL") } // ALL, UNREAD, GROUPS, DIRECT
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val filtered = remember(messages, filter, searchQuery) {
        val q = searchQuery.trim()
        messages.filter { m ->
            val okFilter = when (filter) {
                "UNREAD" -> !m.isRead
                "GROUPS" -> m.isGroup
                "DIRECT" -> !m.isGroup
                else -> true
            }
            val okQuery = q.isEmpty() ||
                m.chatTitle.contains(q, ignoreCase = true) ||
                m.sender.contains(q, ignoreCase = true) ||
                m.messageText.contains(q, ignoreCase = true)
            okFilter && okQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "WhatsApp",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "$activeChatsCount chats · $unreadCount unread · OTPs filtered",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onImportWhatsAppExport,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import", maxLines = 1, softWrap = false)
                }
            }
        }

        if (!statusToast.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusToast,
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentGold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Capture status & quick actions card
        item {
            val activeLive = notificationAccessGranted && whatsappCaptureEnabled
            ExecutiveCard(
                borderColor = if (activeLive) EmeraldAccent.copy(alpha = 0.45f) else AccentGold.copy(alpha = 0.5f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (activeLive) Icons.Default.Shield else Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        tint = if (activeLive) EmeraldAccent else AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    SectionHeader(
                        title = when {
                            activeLive -> "Live WhatsApp Capture Active"
                            !notificationAccessGranted -> "Enable Notification Access"
                            else -> "WhatsApp Capture Paused in Setup"
                        },
                        subtitle = "Captures incoming WhatsApp notifications & imported Export Chat (.txt/.zip) locally"
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tip: For past chat history, open any WhatsApp chat → ⋮ → More → Export chat → Without media, then share it directly to Personal Secretary or tap Import above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!notificationAccessGranted) {
                        Button(
                            onClick = onOpenNotificationAccessSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Enable Access", maxLines = 1, softWrap = false)
                        }
                    } else if (!whatsappCaptureEnabled) {
                        Button(
                            onClick = onOpenSetup,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Enable in Setup", maxLines = 1, softWrap = false)
                        }
                    } else {
                        Button(
                            onClick = {
                                onAskClaraAboutWhatsApp(
                                    "Summarize my recent WhatsApp chats, highlight pending work commitments or client requests, and list who needs a reply."
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Summarize Chats", maxLines = 1, softWrap = false)
                        }
                    }
                    if (unreadCount > 0) {
                        OutlinedButton(
                            onClick = onMarkAllRead,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Read All", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Search + Filter Chips
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search contact, group, or message...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All (${messages.size})",
                    "UNREAD" to "Unread ($unreadCount)",
                    "GROUPS" to "Groups",
                    "DIRECT" to "Direct"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                ExecutiveCard {
                    Text(
                        text = if (messages.isEmpty()) "No WhatsApp Messages Captured Yet" else "No Matching Messages",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (messages.isEmpty()) {
                            "New incoming WhatsApp notifications will appear here automatically once Notification Access is granted, or tap 'Import' above to load an exported WhatsApp .txt/.zip chat."
                        } else {
                            "Try clearing the search query or switching filter chips."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(filtered.take(120), key = { it.id }) { msg ->
                WhatsAppMessageCard(
                    msg = msg,
                    onConvertToTask = { onConvertToTask(msg) },
                    onMarkRead = { onMarkRead(msg.id) },
                    onAskAboutChat = {
                        onAskClaraAboutWhatsApp(
                            "Review my WhatsApp conversation with '${msg.chatTitle}' and tell me any commitments, pending follow-ups, or action items."
                        )
                    },
                    onDelete = { onDelete(msg.id) }
                )
            }

            item {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Clear Stored WhatsApp History", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun WhatsAppMessageCard(
    msg: WhatsAppMessageItem,
    onConvertToTask: () -> Unit,
    onMarkRead: () -> Unit,
    onAskAboutChat: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = if (msg.isGroup) SkyAccent else EmeraldAccent
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, if (!msg.isRead) accent.copy(alpha = 0.5f) else CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg.chatTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (msg.isRead) TextSecondary else TextPrimary,
                        fontWeight = if (msg.isRead) FontWeight.Medium else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (msg.source == "EXPORT_IMPORT") {
                        Surface(shape = RoundedCornerShape(5.dp), color = AccentGoldSoft) {
                            Text(
                                text = "Export",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentGold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = ExecutiveAnalyticsEngine.formatMillisDateTime(msg.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            if (msg.isGroup && !msg.sender.equals(msg.chatTitle, ignoreCase = true)) {
                Text(
                    text = msg.sender,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = msg.messageText,
                style = MaterialTheme.typography.bodySmall,
                color = if (msg.isRead) TextMuted else TextSecondary,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onConvertToTask,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.AddTask, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Task", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = onAskAboutChat,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Analyze", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                }
                if (!msg.isRead) {
                    TextButton(
                        onClick = onMarkRead,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("Read", style = MaterialTheme.typography.labelSmall, color = EmeraldAccent)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete message", tint = TextMuted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
