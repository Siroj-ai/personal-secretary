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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkPortfolioSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AccentGoldSoft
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class WorkHubSubTab {
    PROJECTS,
    SCHEDULE,
    INBOX
}

@Composable
fun WorkProjectsContent(
    portfolio: WorkPortfolioSummary,
    projects: List<WorkProject>,
    workDocuments: List<WorkDocumentSummary>,
    currencySymbol: String,
    isSyncingWork: Boolean,
    workWorkspaceConfigured: Boolean,
    statusToast: String?,
    onSyncWorkspace: () -> Unit,
    onOpenWorkspaceSetup: () -> Unit,
    onUpsertProject: (WorkProject) -> Unit,
    onDeleteProject: (String) -> Unit,
    onAskClaraAboutWork: (String) -> Unit
) {
    var statusFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, ACTIVE, UPCOMING, ON_HOLD, COMPLETED
    var sortBy by rememberSaveable { mutableStateOf("DUE") } // DUE, PROFIT, MARGIN, COMPLETION
    var editingProject by remember { mutableStateOf<WorkProject?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val todayIso = remember { LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE) }

    val filteredProjects = remember(projects, statusFilter, sortBy) {
        val subset = when (statusFilter) {
            "ACTIVE" -> projects.filter { it.status == WorkProjectStatus.ACTIVE }
            "UPCOMING" -> projects.filter { it.status == WorkProjectStatus.UPCOMING }
            "ON_HOLD" -> projects.filter { it.status == WorkProjectStatus.ON_HOLD }
            "COMPLETED" -> projects.filter { it.status == WorkProjectStatus.COMPLETED }
            else -> projects
        }
        when (sortBy) {
            "PROFIT" -> subset.sortedByDescending { it.netProfit }
            "MARGIN" -> subset.sortedByDescending { it.marginPercent }
            "COMPLETION" -> subset.sortedByDescending { it.completionPercent }
            else -> subset.sortedWith(
                compareBy<WorkProject> {
                    when (it.status) {
                        WorkProjectStatus.ACTIVE -> 0
                        WorkProjectStatus.UPCOMING -> 1
                        WorkProjectStatus.ON_HOLD -> 2
                        WorkProjectStatus.COMPLETED -> 3
                    }
                }.thenBy { if (it.dueDateIso.isBlank()) "9999-12-31" else it.dueDateIso }
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    Text(
                        text = "Projects",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = portfolio.lastWorkspaceSyncLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (workWorkspaceConfigured) onSyncWorkspace() else onOpenWorkspaceSetup()
                        },
                        enabled = !isSyncingWork,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (isSyncingWork) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = AccentGold
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (workWorkspaceConfigured) "Sync" else "Connect", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = { showCreateDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentGold,
                            contentColor = ObsidianBg
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Project", maxLines = 1, softWrap = false)
                    }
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

        // Executive Portfolio KPI Card (Profits, Margins, Completion, Pending)
        item {
            ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.35f)) {
                Text(
                    text = "Portfolio Profitability & Delivery",
                    style = MaterialTheme.typography.titleSmall,
                    color = AccentGold,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PortfolioMetricTile(
                        label = "Net Profit",
                        value = ExecutiveAnalyticsEngine.formatSignedMoney(currencySymbol, portfolio.totalProfit),
                        sub = if (portfolio.totalRevenue > 0.0) {
                            String.format(Locale.US, "%.1f%% gross margin", portfolio.overallMarginPct)
                        } else "Add revenue & cost",
                        valueColor = if (portfolio.totalProfit >= 0.0) EmeraldAccent else CoralAccent,
                        modifier = Modifier.weight(1f)
                    )
                    PortfolioMetricTile(
                        label = "Total Revenue",
                        value = ExecutiveAnalyticsEngine.formatMoney(currencySymbol, portfolio.totalRevenue),
                        sub = "Cost: ${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, portfolio.totalCost)}",
                        valueColor = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PortfolioMetricTile(
                        label = "Active & Upcoming",
                        value = "${portfolio.activeCount} active · ${portfolio.upcomingCount} next",
                        sub = if (portfolio.activeCount > 0) {
                            "Avg completion: ${portfolio.avgActiveCompletionPct}%"
                        } else "${portfolio.completedCount} completed",
                        valueColor = SkyAccent,
                        modifier = Modifier.weight(1f)
                    )
                    PortfolioMetricTile(
                        label = "Pending Items",
                        value = "${portfolio.totalPendingItems} open",
                        sub = if (portfolio.overdueProjectsCount > 0) {
                            "${portfolio.overdueProjectsCount} overdue deadline${if (portfolio.overdueProjectsCount == 1) "" else "s"}"
                        } else "${portfolio.recentWorkDocsCount} Docs/Sheets synced",
                        valueColor = if (portfolio.overdueProjectsCount > 0) CoralAccent else AccentGold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        onAskClaraAboutWork(
                            "Review my active and upcoming work projects, compare profits and margins, flag overdue or pending deliverables, and suggest what I should focus on next."
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ask Advisor: Projects & Margins", color = AccentGold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Filter & Sort Rows
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All (${projects.size})",
                    "ACTIVE" to "Active (${portfolio.activeCount})",
                    "UPCOMING" to "Upcoming (${portfolio.upcomingCount})",
                    "ON_HOLD" to "On Hold (${portfolio.onHoldCount})",
                    "COMPLETED" to "Done (${portfolio.completedCount})"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = statusFilter == key,
                        onClick = { statusFilter = key },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sort:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                listOf(
                    "DUE" to "Priority / Due",
                    "PROFIT" to "Highest Profit",
                    "MARGIN" to "Highest Margin %",
                    "COMPLETION" to "Completion %"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = sortBy == key,
                        onClick = { sortBy = key },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        // Project Cards
        if (filteredProjects.isEmpty()) {
            item {
                ExecutiveCard {
                    Text(
                        text = if (projects.isEmpty()) "No Work Projects Yet" else "No Projects in This Filter",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (projects.isEmpty()) {
                            "Tap '+ Project' above to track completion %, pending items, revenue, cost, net profit, and margin %, or connect your Google Sheets Work Projects bridge in Setup."
                        } else {
                            "Switch filter chips above to view other project stages."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(filteredProjects, key = { it.id }) { project ->
                WorkProjectCard(
                    project = project,
                    currencySymbol = currencySymbol,
                    todayIso = todayIso,
                    onEdit = { editingProject = project },
                    onQuickProgress = { delta ->
                        val nextPct = (project.completionPercent + delta).coerceIn(0, 100)
                        val nextStatus = when {
                            nextPct >= 100 -> WorkProjectStatus.COMPLETED
                            project.status == WorkProjectStatus.COMPLETED && nextPct < 100 -> WorkProjectStatus.ACTIVE
                            project.status == WorkProjectStatus.UPCOMING && nextPct > 0 -> WorkProjectStatus.ACTIVE
                            else -> project.status
                        }
                        onUpsertProject(
                            project.copy(
                                completionPercent = nextPct,
                                status = nextStatus,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    },
                    onMarkComplete = {
                        onUpsertProject(
                            project.copy(
                                status = WorkProjectStatus.COMPLETED,
                                completionPercent = 100,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    },
                    onDelete = { onDeleteProject(project.id) }
                )
            }
        }

        // Recent Google Docs & Sheets Work Context Section
        item {
            Spacer(Modifier.height(4.dp))
            SectionHeader(
                title = "Google Docs & Sheets Context",
                subtitle = if (workDocuments.isNotEmpty()) {
                    "${workDocuments.size} recently edited work files indexed locally for Advisor"
                } else {
                    "Connect your Work Drive folder so Clara understands what you work on"
                }
            )
        }

        if (workDocuments.isEmpty()) {
            item {
                ExecutiveCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sync Your Work Google Docs & Sheets",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Add your private Work Apps Script URL + Google Drive Folder ID in Setup to read recent Docs & Sheets summaries locally.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenWorkspaceSetup,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Work Workspace Setup", color = AccentGold)
                    }
                }
            }
        } else {
            items(workDocuments.take(15), key = { it.id }) { doc ->
                WorkDocumentCard(
                    doc = doc,
                    onAskAboutDoc = {
                        onAskClaraAboutWork(
                            "Review my synced work file '${doc.title}' and summarize what is active, pending, or needs follow-up."
                        )
                    }
                )
            }
        }
    }

    if (showCreateDialog) {
        WorkProjectEditorDialog(
            initial = null,
            currencySymbol = currencySymbol,
            onDismiss = { showCreateDialog = false },
            onSave = { created ->
                showCreateDialog = false
                onUpsertProject(created)
            }
        )
    }

    editingProject?.let { target ->
        WorkProjectEditorDialog(
            initial = target,
            currencySymbol = currencySymbol,
            onDismiss = { editingProject = null },
            onSave = { updated ->
                editingProject = null
                onUpsertProject(updated)
            }
        )
    }
}

@Composable
private fun PortfolioMetricTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, CardBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WorkProjectCard(
    project: WorkProject,
    currencySymbol: String,
    todayIso: String,
    onEdit: () -> Unit,
    onQuickProgress: (Int) -> Unit,
    onMarkComplete: () -> Unit,
    onDelete: () -> Unit
) {
    val isOverdue = project.status != WorkProjectStatus.COMPLETED &&
        project.dueDateIso.length == 10 &&
        project.dueDateIso < todayIso

    val statusColor = when (project.status) {
        WorkProjectStatus.ACTIVE -> EmeraldAccent
        WorkProjectStatus.UPCOMING -> SkyAccent
        WorkProjectStatus.ON_HOLD -> AccentGold
        WorkProjectStatus.COMPLETED -> TextMuted
    }
    val marginColor = when {
        project.estimatedRevenue <= 0.0 -> TextMuted
        project.netProfit < 0.0 || project.marginPercent < 15.0 -> CoralAccent
        project.marginPercent >= 30.0 -> EmeraldAccent
        else -> AccentGold
    }

    ExecutiveCard(
        borderColor = if (isOverdue) CoralAccent.copy(alpha = 0.55f) else CardBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = project.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (project.category.isNotBlank()) {
                        Text(
                            text = project.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                val metaParts = buildList {
                    if (project.clientOrOrg.isNotBlank()) add(project.clientOrOrg)
                    if (project.dueDateIso.isNotBlank()) {
                        add(if (isOverdue) "Overdue (${project.dueDateIso})" else "Due ${project.dueDateIso}")
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOverdue) CoralAccent else TextSecondary
                    )
                }
            }
            Row {
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit project", tint = AccentGold, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete project", tint = TextMuted, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Completion Progress Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Completion",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            Text(
                text = "${project.completionPercent}%",
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { (project.completionPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp),
            color = statusColor,
            trackColor = CardBorder
        )

        // Financial Strip: 2-row layout so large Rs. amounts never collide horizontally
        if (project.estimatedRevenue > 0.0 || project.directCost > 0.0) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Revenue", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = ExecutiveAnalyticsEngine.formatMoney(currencySymbol, project.estimatedRevenue),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text("Cost", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = ExecutiveAnalyticsEngine.formatMoney(currencySymbol, project.directCost),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Net Profit", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = ExecutiveAnalyticsEngine.formatSignedMoney(currencySymbol, project.netProfit),
                                style = MaterialTheme.typography.labelMedium,
                                color = marginColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text("Gross Margin", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = String.format(Locale.US, "%.1f%%", project.marginPercent),
                                style = MaterialTheme.typography.labelMedium,
                                color = marginColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Pending Items List
        val pending = project.pendingItemsList
        if (pending.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Pending (${pending.size}):",
                style = MaterialTheme.typography.labelSmall,
                color = AccentGold,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            pending.take(4).forEach { item ->
                Text(
                    text = "• $item",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (pending.size > 4) {
                Text(
                    text = "+ ${pending.size - 4} more pending items",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }

        if (project.notes.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = project.notes,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Quick progress controls
        if (project.status != WorkProjectStatus.COMPLETED) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = CardBorder)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onQuickProgress(-10) },
                    enabled = project.completionPercent > 0,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("-10%", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onQuickProgress(10) },
                    enabled = project.completionPercent < 100,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("+10%", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onMarkComplete) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mark Done", style = MaterialTheme.typography.labelSmall, color = EmeraldAccent)
                }
            }
        }
    }
}

@Composable
private fun WorkDocumentCard(
    doc: WorkDocumentSummary,
    onAskAboutDoc: () -> Unit
) {
    val isSheet = doc.mimeType == "google_sheet"
    val icon = if (isSheet) Icons.Default.TableChart else Icons.Default.Description
    val tint = if (isSheet) EmeraldAccent else SkyAccent
    val typeLabel = when (doc.mimeType) {
        "google_sheet" -> "Google Sheet"
        "google_doc" -> "Google Doc"
        "pdf" -> "PDF"
        else -> "Work File"
    }

    ExecutiveCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tint.copy(alpha = 0.14f),
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.padding(8.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    add(typeLabel)
                    if (doc.folderName.isNotBlank()) add(doc.folderName)
                    if (doc.lastModifiedIso.isNotBlank()) add("Edited ${doc.lastModifiedIso}")
                }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                if (doc.linkedProjectName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = AccentGoldSoft
                    ) {
                        Text(
                            text = "Linked: ${doc.linkedProjectName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentGold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (doc.snippet.isNotBlank()) {
                    Text(
                        text = doc.snippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onAskAboutDoc,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ask Advisor about this file", style = MaterialTheme.typography.labelSmall, color = AccentGold)
                }
            }
        }
    }
}

@Composable
private fun WorkProjectEditorDialog(
    initial: WorkProject?,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onSave: (WorkProject) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var clientOrOrg by remember { mutableStateOf(initial?.clientOrOrg.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category.orEmpty().ifBlank { "Client Work" }) }
    var status by remember { mutableStateOf(initial?.status ?: WorkProjectStatus.ACTIVE) }
    var completionSlider by remember { mutableFloatStateOf((initial?.completionPercent ?: 0).toFloat()) }
    var pendingItems by remember { mutableStateOf(initial?.pendingItems.orEmpty()) }
    var revenueText by remember {
        mutableStateOf(if ((initial?.estimatedRevenue ?: 0.0) > 0.0) initial!!.estimatedRevenue.toString() else "")
    }
    var costText by remember {
        mutableStateOf(if ((initial?.directCost ?: 0.0) > 0.0) initial!!.directCost.toString() else "")
    }
    var dueDateIso by remember { mutableStateOf(initial?.dueDateIso.orEmpty()) }
    var linkedUrl by remember { mutableStateOf(initial?.linkedSheetOrDocUrl.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    val parsedRev = revenueText.replace(",", "").trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val parsedCost = costText.replace(",", "").trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val previewProfit = parsedRev - parsedCost
    val previewMargin = if (parsedRev > 0.0) (previewProfit / parsedRev) * 100.0 else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = {
            Text(
                text = if (initial == null) "New Work Project" else "Edit Work Project",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientOrOrg,
                    onValueChange = { clientOrOrg = it },
                    label = { Text("Client / Organization") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Status", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WorkProjectStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = {
                                status = st
                                if (st == WorkProjectStatus.COMPLETED) completionSlider = 100f
                            },
                            label = { Text(st.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Category", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Client Work", "Consulting", "Product", "Operations", "Internal").forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Completion", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text("${completionSlider.roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = AccentGold)
                    }
                    Slider(
                        value = completionSlider,
                        onValueChange = { completionSlider = it },
                        valueRange = 0f..100f,
                        steps = 19
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = revenueText,
                        onValueChange = { revenueText = it },
                        label = { Text("Revenue ($currencySymbol)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text("Cost ($currencySymbol)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (parsedRev > 0.0 || parsedCost > 0.0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Net Profit: ${ExecutiveAnalyticsEngine.formatSignedMoney(currencySymbol, previewProfit)}  ·  Margin: ${String.format(Locale.US, "%.1f%%", previewMargin)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (previewProfit >= 0.0) EmeraldAccent else CoralAccent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = pendingItems,
                    onValueChange = { pendingItems = it },
                    label = { Text("Pending Deliverables (one per line)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dueDateIso,
                    onValueChange = { dueDateIso = it },
                    label = { Text("Target / Due Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = linkedUrl,
                    onValueChange = { linkedUrl = it },
                    label = { Text("Linked Google Sheet / Doc URL (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Scope") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isNotEmpty()) {
                        val pct = completionSlider.roundToInt().coerceIn(0, 100)
                        val resolvedStatus = if (pct >= 100) WorkProjectStatus.COMPLETED else status
                        onSave(
                            WorkProject(
                                id = initial?.id ?: "wp_${UUID.randomUUID().toString().take(8)}",
                                name = cleanName,
                                clientOrOrg = clientOrOrg.trim(),
                                category = category.trim().ifBlank { "Client Work" },
                                status = resolvedStatus,
                                completionPercent = pct,
                                pendingItems = pendingItems.trim(),
                                estimatedRevenue = parsedRev,
                                directCost = parsedCost,
                                startDateIso = initial?.startDateIso.orEmpty().ifBlank {
                                    LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                                },
                                dueDateIso = dueDateIso.trim(),
                                linkedSheetOrDocUrl = linkedUrl.trim(),
                                notes = notes.trim(),
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    }
                },
                enabled = name.isNotBlank()
            ) {
                Text(if (initial == null) "Add Project" else "Save")
            }
        }
    )
}
