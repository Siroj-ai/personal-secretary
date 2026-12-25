package com.personalsecretary.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryTask
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.ui.theme.AccentGold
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
import java.util.Locale

enum class OmniSearchTarget {
    WORK_PROJECTS,
    WORK_TASKS,
    WORK_INBOX,
    MONEY,
    LIFE_STEPS,
    LIFE_HABITS,
    LIFE_MUSIC,
    SETTINGS_AI_VOICE,
    SETTINGS_CONNECTIONS,
    SETTINGS_PROFILE,
    ASK_CLARA,
    PLAY_MUSIC_MATCH
}

data class OmniSearchResult(
    val id: String,
    val domainLabel: String,
    val title: String,
    val subtitle: String,
    val target: OmniSearchTarget,
    val payload: String = ""
)

/**
 * Pure-Kotlin instant search engine spanning all 8 Digital Companion domains + Settings shortcuts.
 */
object OmniSearchEngine {

    private data class SettingsShortcut(
        val id: String,
        val title: String,
        val subtitle: String,
        val keywords: String,
        val target: OmniSearchTarget
    )

    private val settingsShortcuts = listOf(
        SettingsShortcut(
            id = "set_overlay",
            title = "Digital Companion Overlay Studio",
            subtitle = "Green-screen GPU chroma key, size sliders & 6 Google Flow slots",
            keywords = "green screen chroma key video overlay flow studio avatar cutout companion",
            target = OmniSearchTarget.SETTINGS_AI_VOICE
        ),
        SettingsShortcut(
            id = "set_brain",
            title = "AI Brain & Voice Studio",
            subtitle = "Gemini Cloud API, OpenAI, offline Gemma 4 & Kokoro TTS",
            keywords = "ai brain gemini gemma voice kokoro tts speed model litert",
            target = OmniSearchTarget.SETTINGS_AI_VOICE
        ),
        SettingsShortcut(
            id = "set_connections",
            title = "Connected Services & Bridges",
            subtitle = "Day Book, Google Drive Work Workspace, IMAP Email, WhatsApp & OnePlus Music",
            keywords = "google drive sheet day book imap email whatsapp oneplus music sync bridge",
            target = OmniSearchTarget.SETTINGS_CONNECTIONS
        ),
        SettingsShortcut(
            id = "set_profile",
            title = "Profile, Budgets, Autopilot & OTA Updates",
            subtitle = "Monthly budget, step goal, social cap, morning/evening digests & app updates",
            keywords = "profile budget step goal social cap autopilot morning evening digest ota update github",
            target = OmniSearchTarget.SETTINGS_PROFILE
        )
    )

    fun search(
        query: String,
        snapshot: ExecutiveSnapshot,
        transactions: List<TransactionRecord>,
        tasks: List<SecretaryTask>,
        projects: List<WorkProject>,
        documents: List<WorkDocumentSummary>,
        emails: List<EmailAlertItem>,
        whatsapp: List<WhatsAppMessageItem>,
        currencySymbol: String = "Rs.",
        maxResults: Int = 24
    ): List<OmniSearchResult> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            return listOf(
                OmniSearchResult("quick_ask", "Companion", "Ask Clara Anything", "Open live AI chat & voice hub", OmniSearchTarget.ASK_CLARA),
                OmniSearchResult("quick_music", "OnePlus Music", "Music Taste & Live Controls", snapshot.musicTaste.tasteHeadline.ifBlank { "Sync OnePlus Music beta" }, OmniSearchTarget.LIFE_MUSIC),
                OmniSearchResult("quick_proj", "Work", "Work Projects & Drive Docs", "${projects.size} projects · ${documents.size} Drive files", OmniSearchTarget.WORK_PROJECTS),
                OmniSearchResult("quick_money", "Money", "Day Book, SSF & NEPSE", "Liquid ${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, snapshot.debitBalance)}", OmniSearchTarget.MONEY),
                OmniSearchResult("quick_overlay", "Settings", "Green-Screen Overlay Studio", "Adjust chroma key, size & Google Flow clips", OmniSearchTarget.SETTINGS_AI_VOICE)
            )
        }

        val out = mutableListOf<OmniSearchResult>()

        // 1. Settings shortcuts
        settingsShortcuts.filter {
            it.title.lowercase(Locale.US).contains(q) ||
                it.subtitle.lowercase(Locale.US).contains(q) ||
                it.keywords.contains(q)
        }.forEach { s ->
            out += OmniSearchResult(s.id, "Settings", s.title, s.subtitle, s.target)
        }

        // 2. Work Projects
        projects.filter {
            it.name.lowercase(Locale.US).contains(q) ||
                it.clientOrOrg.lowercase(Locale.US).contains(q) ||
                it.notes.lowercase(Locale.US).contains(q)
        }.take(4).forEach { p ->
            out += OmniSearchResult(
                id = "proj_${p.id}",
                domainLabel = "Project",
                title = p.name,
                subtitle = "${p.status.label} · ${p.completionPercent}% · Profit ${ExecutiveAnalyticsEngine.formatSignedMoney(currencySymbol, p.netProfit)}",
                target = OmniSearchTarget.WORK_PROJECTS
            )
        }

        // 3. Google Drive Docs & Sheets
        documents.filter {
            it.title.lowercase(Locale.US).contains(q) ||
                it.snippet.lowercase(Locale.US).contains(q)
        }.take(4).forEach { d ->
            out += OmniSearchResult(
                id = "doc_${d.id}",
                domainLabel = "Drive",
                title = d.title,
                subtitle = "${d.mimeType.replace("_", " ")} · Updated ${d.lastModifiedIso.ifBlank { "recently" }}",
                target = OmniSearchTarget.ASK_CLARA,
                payload = "Summarize my Google Drive file '${d.title}' and highlight key numbers or pending actions."
            )
        }

        // 4. Tasks
        tasks.filter {
            it.title.lowercase(Locale.US).contains(q) || it.notes.lowercase(Locale.US).contains(q)
        }.take(4).forEach { t ->
            out += OmniSearchResult(
                id = "task_${t.id}",
                domainLabel = if (t.isCompleted) "Done Task" else "Task",
                title = t.title,
                subtitle = "${t.priority.label} · ${t.category.label}",
                target = OmniSearchTarget.WORK_TASKS
            )
        }

        // 5. Emails & WhatsApp
        emails.filter {
            it.subject.lowercase(Locale.US).contains(q) ||
                it.sender.lowercase(Locale.US).contains(q) ||
                it.snippet.lowercase(Locale.US).contains(q)
        }.take(4).forEach { e ->
            out += OmniSearchResult(
                id = "mail_${e.id}",
                domainLabel = "Email",
                title = e.subject,
                subtitle = "${e.sender} · ${e.snippet.take(65)}",
                target = OmniSearchTarget.WORK_INBOX
            )
        }

        whatsapp.filter {
            it.chatTitle.lowercase(Locale.US).contains(q) ||
                it.sender.lowercase(Locale.US).contains(q) ||
                it.messageText.lowercase(Locale.US).contains(q)
        }.take(3).forEach { w ->
            out += OmniSearchResult(
                id = "wa_${w.id}",
                domainLabel = "WhatsApp",
                title = w.chatTitle,
                subtitle = "${w.sender}: ${w.messageText.take(70)}",
                target = OmniSearchTarget.WORK_INBOX
            )
        }

        // 6. OnePlus Music Beta (Songs, Artists & Genres)
        val music = snapshot.musicTaste
        val musicMatches = (music.favoriteSongs + music.recentPlays)
            .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
            .filter {
                it.title.lowercase(Locale.US).contains(q) ||
                    it.artist.lowercase(Locale.US).contains(q) ||
                    it.genre.lowercase(Locale.US).contains(q)
            }
            .take(4)
        musicMatches.forEach { m ->
            out += OmniSearchResult(
                id = "music_${m.id}",
                domainLabel = "OnePlus Music",
                title = m.title,
                subtitle = "${m.artist}${if (m.genre.isNotBlank()) " · ${m.genre}" else ""} · Tap to play",
                target = OmniSearchTarget.PLAY_MUSIC_MATCH,
                payload = m.title
            )
        }

        // 7. Day Book Transactions
        transactions.asReversed().filter {
            it.normalizedDescription.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q) ||
                it.category.lowercase(Locale.US).contains(q) ||
                it.dateIso.contains(q)
        }.take(5).forEach { tx ->
            val amt = if (tx.debit > 0.0) {
                "-${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, tx.debit)}"
            } else {
                "+${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, tx.credit)}"
            }
            out += OmniSearchResult(
                id = "tx_${tx.id}",
                domainLabel = "Money",
                title = tx.normalizedDescription.ifBlank { tx.description },
                subtitle = "${tx.dateIso} · $amt · ${tx.category}",
                target = OmniSearchTarget.MONEY
            )
        }

        // 8. Digital Habits (Chrome / YouTube / Saved Links)
        snapshot.digitalHabits.recentActivityItems.filter {
            it.title.lowercase(Locale.US).contains(q) ||
                it.domainOrChannel.lowercase(Locale.US).contains(q) ||
                it.topicTag.lowercase(Locale.US).contains(q)
        }.take(3).forEach { act ->
            out += OmniSearchResult(
                id = "act_${act.id}",
                domainLabel = "History",
                title = act.title,
                subtitle = "${act.domainOrChannel} · ${act.topicTag}",
                target = OmniSearchTarget.LIFE_HABITS
            )
        }

        // Always append a direct "Ask Clara about <query>" option
        out += OmniSearchResult(
            id = "ask_custom",
            domainLabel = "Ask Clara",
            title = "Ask Clara about \"$query\"",
            subtitle = "Run live AI analysis across all connected data",
            target = OmniSearchTarget.ASK_CLARA,
            payload = query.trim()
        )

        return out.take(maxResults)
    }
}

@Composable
fun OmniSearchDialog(
    snapshot: ExecutiveSnapshot,
    transactions: List<TransactionRecord>,
    tasks: List<SecretaryTask>,
    projects: List<WorkProject>,
    documents: List<WorkDocumentSummary>,
    emails: List<EmailAlertItem>,
    whatsapp: List<WhatsAppMessageItem>,
    currencySymbol: String,
    onSelectResult: (OmniSearchResult) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val results = remember(query, snapshot, transactions, tasks, projects, documents, emails, whatsapp) {
        OmniSearchEngine.search(
            query = query,
            snapshot = snapshot,
            transactions = transactions,
            tasks = tasks,
            projects = projects,
            documents = documents,
            emails = emails,
            whatsapp = whatsapp,
            currencySymbol = currencySymbol
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            color = ObsidianBg.copy(alpha = 0.97f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search money, Drive, emails, songs, settings...", color = TextMuted) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentGold) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentGold,
                            unfocusedBorderColor = CardBorder,
                            focusedContainerColor = CardSurface,
                            unfocusedContainerColor = CardSurface
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close search", tint = TextSecondary)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (query.isBlank()) "Quick Jumps" else "${results.size} matches across Digital Companion",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(results, key = { it.id }) { res ->
                        val (icon, tint) = searchIconAndTint(res.domainLabel)
                        Surface(
                            onClick = {
                                onDismiss()
                                onSelectResult(res)
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = CardSurface,
                            border = BorderStroke(0.75.dp, CardBorder.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(tint.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = res.domainLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tint,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = res.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = res.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun searchIconAndTint(domain: String): Pair<ImageVector, Color> = when (domain) {
    "Money" -> Icons.Default.AccountBalanceWallet to EmeraldAccent
    "Project", "Work" -> Icons.Default.WorkOutline to SkyAccent
    "Drive" -> Icons.Default.Description to SkyAccent
    "Task", "Done Task" -> Icons.Default.TaskAlt to AccentGold
    "Email", "WhatsApp" -> Icons.Default.Email to CoralAccent
    "OnePlus Music" -> Icons.Default.MusicNote to VioletAccent
    "Settings" -> Icons.Default.Settings to TextSecondary
    else -> Icons.Default.AutoAwesome to AccentGold
}
