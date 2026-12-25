package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.DailyExpenseSummary
import com.personalsecretary.app.data.DailySpendStatus
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.isHighlightedSpendCategory
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.NepalIpoItem
import com.personalsecretary.app.data.NepseStockPick
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfLoanPayoffPlan
import com.personalsecretary.app.data.SsfLoanPayoffPlanner
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.TransactionSplitItem
import com.personalsecretary.app.ui.components.AuroraHubTopBar
import com.personalsecretary.app.ui.components.BalanceGapListSection
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.MonthlyCashFlowChart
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
import java.util.Locale
import kotlin.math.sqrt

@Composable
fun FinancesScreen(
    snapshot: ExecutiveSnapshot,
    profile: SecretaryProfile,
    transactions: List<TransactionRecord>,
    isSyncing: Boolean,
    isScanningMarket: Boolean,
    syncMessage: String?,
    statusToast: String?,
    onSyncNow: () -> Unit,
    onRefreshMarket: () -> Unit,
    onRunSmartAlertsNow: () -> Unit,
    onAddTransaction: (description: String, amount: Double, isDebit: Boolean, category: String, pushRemote: Boolean, splits: List<TransactionSplitItem>) -> Unit,
    onUpdateTransaction: (txId: String, description: String, category: String, splits: List<TransactionSplitItem>) -> Unit,
    onUpdateSsfPlan: (targetMonths: Int, lumpSum: Double, loanRatePct: Double, savingsRatePct: Double) -> Unit,
    onAskClaraAboutDailyExpenses: () -> Unit,
    onAskClaraAboutInvesting: () -> Unit,
    onAskClaraAboutSsfLoan: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onNavigateToSetup: () -> Unit
) {
    val cur = profile.currencySymbol
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, UNCAT, DEBIT, CREDIT, ANOMALY
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var showAllTimeCategories by remember { mutableStateOf(false) }
    var showBalanceGapsExpanded by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTx by remember { mutableStateOf<TransactionRecord?>(null) }

    // Live Google Sheets categories sorted by usage frequency, merged with the 12 canonical sheet categories
    val categoryCounts = remember(transactions) {
        transactions
            .filter { it.category.isNotBlank() }
            .groupingBy { it.category }
            .eachCount()
    }
    val sheetCategories = remember(categoryCounts) {
        val fromSheet = categoryCounts.entries
            .sortedByDescending { it.value }
            .map { it.key }
        val merged = LinkedHashSet<String>()
        merged.addAll(fromSheet)
        merged.addAll(DayBookParserAndHygiene.SHEET_CATEGORIES)
        merged.filterNot {
            it.equals("Uncategorized", ignoreCase = true) ||
                it.equals("Split", ignoreCase = true)
        }
    }

    val filteredTxns = remember(transactions, searchQuery, filterMode, selectedCategory) {
        transactions
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<TransactionRecord>> { it.value.dateIso }
                    .thenByDescending { it.index }
            )
            .map { it.value }
            .filter { tx ->
                val matchesMode = when (filterMode) {
                    "UNCAT" -> tx.category.equals("Uncategorized", ignoreCase = true) ||
                        tx.category.equals("Other", ignoreCase = true)
                    "DEBIT" -> tx.debit > 0.0
                    "CREDIT" -> tx.credit > 0.0
                    "ANOMALY" -> tx.isBalanceAnomaly
                    else -> true
                }
                val matchesCat = selectedCategory == null || tx.matchesCategory(selectedCategory!!)
                val q = searchQuery.trim()
                val matchesSearch = q.isEmpty() ||
                    tx.normalizedDescription.contains(q, ignoreCase = true) ||
                    tx.description.contains(q, ignoreCase = true) ||
                    tx.category.contains(q, ignoreCase = true) ||
                    tx.dateIso.contains(q, ignoreCase = true) ||
                    tx.splits.any { s ->
                        s.label.contains(q, ignoreCase = true) || s.category.contains(q, ignoreCase = true)
                    }
                matchesMode && matchesCat && matchesSearch
            }
            .take(150)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AuroraHubTopBar(
                    title = "Money & Wealth",
                    subtitle = snapshot.hygieneReport.lastSyncedLabel,
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onNavigateToSetup
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Log Expense", maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onSyncNow,
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text(if (isSyncing) "Syncing..." else "Sync Day Book", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (!syncMessage.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = syncMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (profile.appsScriptUrl.isBlank()) {
                            TextButton(onClick = onNavigateToSetup) { Text("Setup") }
                        }
                    }
                }
            }
        }

        // Balance Sheet Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BalanceStatCard(
                    title = "Debit Liquid",
                    value = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.debitBalance),
                    sub = "${snapshot.hygieneReport.uniqueDebitRows} clean rows",
                    accent = EmeraldAccent,
                    modifier = Modifier.weight(1f)
                )
                BalanceStatCard(
                    title = "Credit Card",
                    value = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.creditCardBalance),
                    sub = "Outstanding balance",
                    accent = CoralAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BalanceStatCard(
                    title = "SSF Net Equity",
                    value = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.ssfSummary.netEquity),
                    sub = "Saved ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.ssfSummary.refundableAmount)} · Loan ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.ssfSummary.totalDueAmount)}",
                    accent = AccentGold,
                    modifier = Modifier.weight(1f)
                )
                BalanceStatCard(
                    title = "Side Earnings",
                    value = ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.earningsTotal),
                    sub = snapshot.earningsMonthLabel.ifBlank { "Earnings vs Salary" },
                    accent = EmeraldAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Data Hygiene Banner
        if (snapshot.hygieneReport.duplicatesRemoved > 0 || snapshot.hygieneReport.balanceAnomalies.isNotEmpty() || snapshot.hygieneReport.ssfRefErrorFixedLocally) {
            item {
                ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.45f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
                        Text("Day Book Hygiene Shield", style = MaterialTheme.typography.titleSmall, color = AccentGold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            if (snapshot.hygieneReport.duplicatesRemoved > 0) {
                                append("• Filtered ${snapshot.hygieneReport.duplicatesRemoved} duplicate rows (${snapshot.hygieneReport.rawDebitRows} → ${snapshot.hygieneReport.uniqueDebitRows}).\n")
                            }
                            if (snapshot.hygieneReport.autoCategorizedCount > 0) {
                                append("• Auto-categorized ${snapshot.hygieneReport.autoCategorizedCount} blank rows locally.\n")
                            }
                            if (snapshot.hygieneReport.balanceAnomalies.isNotEmpty()) {
                                append("• Flagged ${snapshot.hygieneReport.balanceAnomalies.size} running-balance gaps.\n")
                            }
                            if (snapshot.hygieneReport.ssfRefErrorFixedLocally) {
                                append("• Fixed SSF K3 #REF! locally using Refundable − Total Due.")
                            }
                        }.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (snapshot.hygieneReport.balanceAnomalies.isNotEmpty()) {
                        val gapCount = snapshot.hygieneReport.balanceAnomalies.size
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { showBalanceGapsExpanded = !showBalanceGapsExpanded },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (showBalanceGapsExpanded) {
                                        "Hide Balance Gaps"
                                    } else {
                                        "View $gapCount Balance Gap${if (gapCount == 1) "" else "s"}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentGold
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (showBalanceGapsExpanded) {
                                        Icons.Default.KeyboardArrowUp
                                    } else {
                                        Icons.Default.KeyboardArrowDown
                                    },
                                    contentDescription = null,
                                    tint = AccentGold,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            FilterChip(
                                selected = filterMode == "ANOMALY",
                                onClick = {
                                    filterMode = if (filterMode == "ANOMALY") "ALL" else "ANOMALY"
                                },
                                label = {
                                    Text(
                                        text = if (filterMode == "ANOMALY") "Showing Gaps" else "Filter Ledger",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                        if (showBalanceGapsExpanded) {
                            Spacer(Modifier.height(10.dp))
                            BalanceGapListSection(
                                anomalies = snapshot.hygieneReport.balanceAnomalies,
                                currencySymbol = cur
                            )
                        }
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

        // Daily Expenses & Smart Coach Card
        if (snapshot.dailyExpenses14d.isNotEmpty()) {
            item {
                DailyExpensesCoachCard(
                    snapshot = snapshot,
                    currency = cur,
                    onTapTransaction = { editingTx = it },
                    onLogExpense = { showAddDialog = true },
                    onAskClaraAboutDailyExpenses = onAskClaraAboutDailyExpenses
                )
            }
        }

        // Social Security Fund (SSF) Full Breakdown & Special Loan Payoff Planner Card
        if (snapshot.ssfSummary.refundableAmount > 0.0 || snapshot.ssfSummary.totalDueAmount > 0.0) {
            item {
                SsfDetailsCard(
                    ssf = snapshot.ssfSummary,
                    plan = snapshot.ssfPayoffPlan,
                    currency = cur,
                    secretaryName = profile.secretaryName,
                    onUpdateSsfPlan = onUpdateSsfPlan,
                    onAskClaraAboutSsfLoan = onAskClaraAboutSsfLoan
                )
            }
        }

        // Nepal IPO & NEPSE Secondary Investment Radar
        item {
            NepalMarketInvestmentCard(
                snapshot = snapshot,
                currency = cur,
                isScanning = isScanningMarket,
                onRefreshMarket = onRefreshMarket,
                onRunSmartAlertsNow = onRunSmartAlertsNow,
                onAskClaraAboutInvesting = onAskClaraAboutInvesting
            )
        }

        // Monthly Cash Flow
        item {
            ExecutiveCard {
                SectionHeader(
                    title = "Monthly Cash Flow",
                    subtitle = "Deduplicated Debit Card income vs. expenses"
                )
                Spacer(Modifier.height(12.dp))
                MonthlyCashFlowChart(flows = snapshot.monthlyCashFlows)
            }
        }

        // Spend by Google Sheets Category (30-Day / All-Time toggle + tap to filter ledger)
        val activeCategories = if (showAllTimeCategories) snapshot.allTimeCategories else snapshot.topCategories30d
        if (activeCategories.isNotEmpty() || snapshot.allTimeCategories.isNotEmpty()) {
            item {
                ExecutiveCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Spend by Category",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (showAllTimeCategories) {
                                    "All-time Google Sheets categories · Tap to filter"
                                } else {
                                    "30-day burn ${ExecutiveAnalyticsEngine.formatMoney(cur, snapshot.dailyBurnRate30d)}/day · Tap to filter"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !showAllTimeCategories,
                                onClick = { showAllTimeCategories = false },
                                label = { Text("30d", maxLines = 1, softWrap = false) }
                            )
                            FilterChip(
                                selected = showAllTimeCategories,
                                onClick = { showAllTimeCategories = true },
                                label = { Text("All", maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeCategories.forEach { cat ->
                            val isSelected = selectedCategory.equals(cat.category, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) AccentGold.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent,
                                border = if (isSelected) BorderStroke(1.dp, AccentGold.copy(alpha = 0.5f)) else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedCategory = if (isSelected) null else cat.category
                                    }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = if (isSelected) 8.dp else 2.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${cat.category} (${cat.count})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isSelected) AccentGold else TextPrimary,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Text(
                                            "${ExecutiveAnalyticsEngine.formatMoney(cur, cat.amount)} (${cat.sharePercent}%)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isHighlightedSpendCategory(cat.category)) CoralAccent else AccentGold,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (cat.sharePercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                        color = if (isHighlightedSpendCategory(cat.category)) CoralAccent else AccentGold,
                                        trackColor = CardBorder
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Ledger Search & Filter
        item {
            SectionHeader(
                title = "Deduplicated Ledger",
                subtitle = buildString {
                    append("Showing ${filteredTxns.size} of ${transactions.size} entries")
                    if (!selectedCategory.isNullOrBlank()) append(" · Category: $selectedCategory")
                }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search description, category, or YYYY-MM-DD") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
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
                    "ALL" to "All",
                    "UNCAT" to "Other / Uncat.",
                    "DEBIT" to "Debits",
                    "CREDIT" to "Credits",
                    "ANOMALY" to "Gaps"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filterMode == key,
                        onClick = { filterMode = key },
                        label = { Text(label, maxLines = 1, softWrap = false) }
                    )
                }
            }
            if (sheetCategories.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All Categories", maxLines = 1, softWrap = false) }
                    )
                    sheetCategories.forEach { cat ->
                        val cnt = categoryCounts[cat] ?: 0
                        FilterChip(
                            selected = selectedCategory.equals(cat, ignoreCase = true),
                            onClick = {
                                selectedCategory = if (selectedCategory.equals(cat, ignoreCase = true)) null else cat
                            },
                            label = {
                                Text(
                                    text = if (cnt > 0) "$cat ($cnt)" else cat,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }
        }

        if (filteredTxns.isEmpty()) {
            item {
                ExecutiveCard {
                    Text(
                        text = if (transactions.isEmpty()) {
                            "No transactions loaded yet. Configure your Day Book Apps Script URL or import a JSON/CSV file in Health -> Secretary Setup."
                        } else {
                            "No transactions match your current filter."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            }
        } else {
            items(filteredTxns, key = { it.id }) { tx ->
                TransactionRowCard(
                    tx = tx,
                    currency = cur,
                    onClick = { editingTx = tx }
                )
            }
        }
    }

    if (showAddDialog) {
        AddTransactionDialog(
            currency = cur,
            hasAppsScript = profile.appsScriptUrl.startsWith("https://"),
            availableCategories = sheetCategories,
            onDismiss = { showAddDialog = false },
            onSubmit = { desc, amt, isDebit, cat, pushRemote, splits ->
                showAddDialog = false
                onAddTransaction(desc, amt, isDebit, cat, pushRemote, splits)
            }
        )
    }

    editingTx?.let { target ->
        ClarifyTransactionDialog(
            tx = target,
            currency = cur,
            hasAppsScript = profile.appsScriptUrl.startsWith("https://"),
            availableCategories = sheetCategories,
            onDismiss = { editingTx = null },
            onSave = { newDesc, newCat, splits ->
                editingTx = null
                onUpdateTransaction(target.id, newDesc, newCat, splits)
            }
        )
    }
}

@Composable
private fun BalanceStatCard(
    title: String,
    value: String,
    sub: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    ExecutiveCard(modifier = modifier) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = accent, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
    }
}

@Composable
private fun SsfDetailsCard(
    ssf: SsfSummary,
    plan: SsfLoanPayoffPlan?,
    currency: String,
    secretaryName: String,
    onUpdateSsfPlan: (targetMonths: Int, lumpSum: Double, loanRatePct: Double, savingsRatePct: Double) -> Unit,
    onAskClaraAboutSsfLoan: () -> Unit
) {
    var showRateEditor by remember { mutableStateOf(false) }
    var showCustomMonthsDialog by remember { mutableStateOf(false) }

    ExecutiveCard(borderColor = AccentGold.copy(alpha = 0.45f)) {
        val loanSubtitle = if (ssf.loanAppliedPeriod > 0) {
            "${ssf.contributedMonths} months contributed · Loan applied ${ssf.loanAppliedPeriod}x"
        } else {
            "${ssf.contributedMonths} months contributed"
        }
        SectionHeader(
            title = "Social Security Fund (SSF)",
            subtitle = loanSubtitle
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "SAVINGS BREAKDOWN",
            style = MaterialTheme.typography.labelSmall,
            color = EmeraldAccent,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        SsfMetricRow("Refundable Savings", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.refundableAmount), EmeraldAccent, bold = true)
        SsfMetricRow("Pension Amount", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.pensionAmount), TextPrimary)
        SsfMetricRow("Retirement Amount", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.retirementAmount), TextPrimary)
        SsfMetricRow("Posted Return / Interest", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.interestAmount), TextPrimary)
        SsfMetricRow("FY Accrued Interest", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.accruedInterest), AccentGold)

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = CardBorder)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "SPECIAL LOAN & NET POSITION",
            style = MaterialTheme.typography.labelSmall,
            color = CoralAccent,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        SsfMetricRow("Loan Applied Period", if (ssf.loanAppliedPeriod > 0) "${ssf.loanAppliedPeriod}" else "—", TextPrimary)
        SsfMetricRow("Due Principal", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.duePrincipal), TextPrimary)
        SsfMetricRow("Account Interest Due", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.accountInterest), TextPrimary)
        SsfMetricRow("Total Loan Due", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.totalDueAmount), CoralAccent, bold = true)

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = CardBorder)
        Spacer(Modifier.height(8.dp))

        SsfMetricRow("Net Equity (Savings − Loan)", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.netEquity), EmeraldAccent, bold = true)
        SsfMetricRow("Net Equity (incl. Accrued)", ExecutiveAnalyticsEngine.formatMoney(currency, ssf.netEquityWithAccrued), AccentGold, bold = true)
        SsfMetricRow(
            "Interest Spread (Savings − Loan)",
            ExecutiveAnalyticsEngine.formatSignedMoney(currency, ssf.interestSpread),
            if (ssf.interestSpread >= 0.0) EmeraldAccent else CoralAccent,
            bold = true
        )

        if (plan != null) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = AccentGold.copy(alpha = 0.35f))
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "SSF SPECIAL LOAN PAYOFF PLANNER",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentGold,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = String.format(
                            Locale.US,
                            "FY 2083/84 · Loan %.2f%% · Savings %.2f%% · Spread %.2f%%",
                            plan.annualLoanRatePct,
                            plan.annualSavingsReturnPct,
                            plan.netBorrowingSpreadPct
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                TextButton(
                    onClick = { showRateEditor = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Edit Rates", style = MaterialTheme.typography.labelMedium, color = SkyAccent)
                }
            }

            Spacer(Modifier.height(8.dp))

            // Highlight summary box for selected payoff scenario
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "SUGGESTED MONTHLY PAYMENT",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = "${ExecutiveAnalyticsEngine.formatMoney(currency, plan.selectedScenario.monthlyPayment)}/mo",
                                style = MaterialTheme.typography.titleLarge,
                                color = AccentGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Clears ${plan.selectedScenario.payoffDateLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = plan.selectedScenario.affordabilityLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Daily Interest Burn", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = if (plan.appliedLumpSum > 0.0) {
                                    "${ExecutiveAnalyticsEngine.formatMoney(currency, plan.dailyInterestAfterLumpSum)}/day"
                                } else {
                                    "${ExecutiveAnalyticsEngine.formatMoney(currency, plan.dailyInterestNow)}/day"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (plan.appliedLumpSum > 0.0) {
                                    "Down from ${ExecutiveAnalyticsEngine.formatMoney(currency, plan.dailyInterestNow)}/d"
                                } else {
                                    "~${ExecutiveAnalyticsEngine.formatMoney(currency, plan.monthlyInterestNow)}/mo interest"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("Est. Future Interest", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = ExecutiveAnalyticsEngine.formatMoney(currency, plan.selectedScenario.totalFutureInterest),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (plan.selectedScenario.interestSavedVs36m >= 100.0) {
                                    "Saves ${ExecutiveAnalyticsEngine.formatMoney(currency, plan.selectedScenario.interestSavedVs36m)} vs 36m"
                                } else {
                                    "${plan.selectedScenario.months}-month schedule"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (plan.selectedScenario.interestSavedVs36m >= 100.0) EmeraldAccent else TextMuted
                            )
                        }
                    }

                    // Mandatory Ashad-end annual interest deadline callout
                    val ashadUrgent = plan.daysToAshadEnd <= 60
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (ashadUrgent) CoralAccent.copy(alpha = 0.14f) else AccentGold.copy(alpha = 0.10f),
                        border = BorderStroke(
                            1.dp,
                            if (ashadUrgent) CoralAccent.copy(alpha = 0.45f) else AccentGold.copy(alpha = 0.30f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (ashadUrgent) CoralAccent else AccentGold,
                                modifier = Modifier.size(16.dp).padding(top = 1.dp)
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Ashad End (%s · %dd left): Clear ~%s FY interest (~%s/mo min) to avoid +%.0f%% penal rate (%.2f%%).",
                                    plan.nextAshadEndIso,
                                    plan.daysToAshadEnd,
                                    ExecutiveAnalyticsEngine.formatMoney(currency, plan.projectedInterestByAshadEnd),
                                    ExecutiveAnalyticsEngine.formatMoney(currency, plan.monthlyInterestOnlyForAshad),
                                    plan.penalRatePct,
                                    plan.annualLoanRatePct + plan.penalRatePct
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "TARGET PAYOFF HORIZON",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                plan.scenarios.forEach { sc ->
                    FilterChip(
                        selected = sc.months == plan.selectedTargetMonths,
                        onClick = {
                            onUpdateSsfPlan(
                                sc.months,
                                plan.appliedLumpSum,
                                plan.annualLoanRatePct,
                                plan.annualSavingsReturnPct
                            )
                        },
                        label = { Text(sc.label, maxLines = 1, softWrap = false) }
                    )
                }
                val isCustomHorizon = plan.scenarios.none { it.months == plan.selectedTargetMonths }
                FilterChip(
                    selected = isCustomHorizon,
                    onClick = { showCustomMonthsDialog = true },
                    label = {
                        Text(
                            text = if (isCustomHorizon) "${plan.selectedTargetMonths}m Custom" else "Custom...",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "OPTIONAL LUMP-SUM NOW (0% PREPAYMENT FEE)",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            val lumpPresets = remember(plan.totalDueNow, plan.appliedLumpSum) {
                val base = mutableListOf(0.0, 25_000.0, 50_000.0, 100_000.0)
                    .filter { it == 0.0 || it <= plan.totalDueNow }
                    .toMutableList()
                if (plan.appliedLumpSum > 0.0 && base.none { kotlin.math.abs(it - plan.appliedLumpSum) < 1.0 }) {
                    base.add(plan.appliedLumpSum)
                }
                base.sorted()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                lumpPresets.forEach { amt ->
                    val label = if (amt <= 0.0) {
                        "None"
                    } else {
                        "$currency ${compactAmountLabel(amt)}"
                    }
                    FilterChip(
                        selected = kotlin.math.abs(plan.appliedLumpSum - amt) < 1.0,
                        onClick = {
                            onUpdateSsfPlan(
                                plan.selectedTargetMonths,
                                amt,
                                plan.annualLoanRatePct,
                                plan.annualSavingsReturnPct
                            )
                        },
                        label = { Text(label, maxLines = 1, softWrap = false) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "MONTHLY PAYMENT OPTIONS",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                plan.scenarios.forEach { sc ->
                    val isSelected = sc.months == plan.selectedTargetMonths
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) AccentGold.copy(alpha = 0.12f) else CardSurfaceElevated.copy(alpha = 0.45f))
                            .clickable {
                                onUpdateSsfPlan(
                                    sc.months,
                                    plan.appliedLumpSum,
                                    plan.annualLoanRatePct,
                                    plan.annualSavingsReturnPct
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "${sc.label} · Clears ${sc.payoffDateLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) AccentGold else TextPrimary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (sc.interestSavedVs36m >= 100.0) {
                                    "Interest ${ExecutiveAnalyticsEngine.formatMoney(currency, sc.totalFutureInterest)} · Saves ${ExecutiveAnalyticsEngine.formatMoney(currency, sc.interestSavedVs36m)}"
                                } else {
                                    "Interest ${ExecutiveAnalyticsEngine.formatMoney(currency, sc.totalFutureInterest)} · ${sc.affordabilityLabel}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sc.interestSavedVs36m >= 100.0) EmeraldAccent else TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${ExecutiveAnalyticsEngine.formatMoney(currency, sc.monthlyPayment)}/mo",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) AccentGold else TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (plan.claraHeadline.isNotBlank() || plan.claraTips.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "${secretaryName.uppercase(Locale.US)}'S PAYOFF COACHING",
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentGold,
                    fontWeight = FontWeight.SemiBold
                )
                if (plan.claraHeadline.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = plan.claraHeadline,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    plan.claraTips.take(3).forEach { tip ->
                        Text(
                            text = "• $tip",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onAskClaraAboutSsfLoan,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Ask $secretaryName for SSF Payoff Plan",
                    maxLines = 1,
                    softWrap = false,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showRateEditor && plan != null) {
        EditSsfRatesDialog(
            currentLoanRatePct = plan.annualLoanRatePct,
            currentSavingsRatePct = plan.annualSavingsReturnPct,
            onDismiss = { showRateEditor = false },
            onSave = { newLoanRate, newSavingsRate ->
                showRateEditor = false
                onUpdateSsfPlan(
                    plan.selectedTargetMonths,
                    plan.appliedLumpSum,
                    newLoanRate,
                    newSavingsRate
                )
            }
        )
    }

    if (showCustomMonthsDialog && plan != null) {
        CustomSsfMonthsDialog(
            currentMonths = plan.selectedTargetMonths,
            onDismiss = { showCustomMonthsDialog = false },
            onSave = { customMonths ->
                showCustomMonthsDialog = false
                onUpdateSsfPlan(
                    customMonths,
                    plan.appliedLumpSum,
                    plan.annualLoanRatePct,
                    plan.annualSavingsReturnPct
                )
            }
        )
    }
}

@Composable
private fun CustomSsfMonthsDialog(
    currentMonths: Int,
    onDismiss: () -> Unit,
    onSave: (months: Int) -> Unit
) {
    var monthsText by remember(currentMonths) { mutableStateOf(currentMonths.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurfaceElevated,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Custom Payoff Horizon", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter any payoff duration between 1 and ${SsfLoanPayoffPlanner.MAX_TARGET_MONTHS} months (e.g. 48, 60, or 65 months).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = monthsText,
                    onValueChange = { txt -> monthsText = txt.filter { it.isDigit() }.take(3) },
                    label = { Text("Target Months (1–${SsfLoanPayoffPlanner.MAX_TARGET_MONTHS})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = monthsText.trim().toIntOrNull()?.coerceIn(1, SsfLoanPayoffPlanner.MAX_TARGET_MONTHS)
                        ?: currentMonths
                    onSave(m)
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg)
            ) {
                Text("Apply", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun EditSsfRatesDialog(
    currentLoanRatePct: Double,
    currentSavingsRatePct: Double,
    onDismiss: () -> Unit,
    onSave: (loanRatePct: Double, savingsRatePct: Double) -> Unit
) {
    var loanRateText by remember(currentLoanRatePct) {
        mutableStateOf(String.format(Locale.US, "%.2f", currentLoanRatePct))
    }
    var savingsRateText by remember(currentSavingsRatePct) {
        mutableStateOf(String.format(Locale.US, "%.2f", currentSavingsRatePct))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurfaceElevated,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("SSF Nepal Interest Rates", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Official FY 2083/84 SSF Nepal rates: Special Loan 4.70% p.a., Old-Age Retirement Savings 3.20% p.a. Update here if SSF revises rates next fiscal year.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = loanRateText,
                    onValueChange = { loanRateText = it },
                    label = { Text("Special Loan Rate (% p.a.)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = savingsRateText,
                    onValueChange = { savingsRateText = it },
                    label = { Text("SSF Savings Return (% p.a.)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        loanRateText = String.format(Locale.US, "%.2f", SsfLoanPayoffPlanner.DEFAULT_LOAN_RATE_PCT)
                        savingsRateText = String.format(Locale.US, "%.2f", SsfLoanPayoffPlanner.DEFAULT_SAVINGS_RETURN_PCT)
                    },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Reset to FY 2083/84 Official (4.70% / 3.20%)", color = AccentGold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val loanR = loanRateText.trim().toDoubleOrNull()?.coerceIn(0.5, 25.0)
                        ?: SsfLoanPayoffPlanner.DEFAULT_LOAN_RATE_PCT
                    val savR = savingsRateText.trim().toDoubleOrNull()?.coerceIn(0.0, 20.0)
                        ?: SsfLoanPayoffPlanner.DEFAULT_SAVINGS_RETURN_PCT
                    onSave(loanR, savR)
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg)
            ) {
                Text("Save Rates", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun SsfMetricRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = valueColor,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun NepalMarketInvestmentCard(
    snapshot: ExecutiveSnapshot,
    currency: String,
    isScanning: Boolean,
    onRefreshMarket: () -> Unit,
    onRunSmartAlertsNow: () -> Unit,
    onAskClaraAboutInvesting: () -> Unit
) {
    val mkt = snapshot.marketSnapshot
    val surplus = snapshot.investableSurplus
    val hasSurplus = surplus >= 2000.0

    ExecutiveCard(borderColor = if (hasSurplus && mkt.hasMarketData) EmeraldAccent.copy(alpha = 0.45f) else CardBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                    contentDescription = null,
                    tint = EmeraldAccent,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Nepal IPO & NEPSE",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = mkt.marketAsOfLabel
                            .removePrefix("As of ")
                            .substringBefore("|")
                            .trim()
                            .ifBlank { "Live NepaliPaisa / NEPSE" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = onRefreshMarket,
                enabled = !isScanning,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentGold)
                    Spacer(Modifier.width(5.dp))
                    Text("Scan...", maxLines = 1, softWrap = false)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Scan Web", maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CardSurfaceElevated,
            border = BorderStroke(1.dp, if (hasSurplus) EmeraldAccent.copy(alpha = 0.4f) else CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Investable Surplus", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = if (hasSurplus) {
                            "Ready for IPOs (Rs. 1,000+) & liquid NEPSE shares"
                        } else {
                            "Build cash buffer & clear CC before investing"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Text(
                    text = ExecutiveAnalyticsEngine.formatMoney(currency, surplus),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (hasSurplus) EmeraldAccent else TextMuted,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        val combinedIpos = (mkt.openIpos + mkt.upcomingIpos).take(4)
        if (combinedIpos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "OPEN & UPCOMING NEPAL IPOS",
                style = MaterialTheme.typography.labelSmall,
                color = AccentGold,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                combinedIpos.forEach { ipo -> IpoCompactRow(ipo = ipo, currency = currency) }
            }
        }

        if (mkt.promisingStocks.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "PROMISING LIQUID NEPSE SHARES",
                style = MaterialTheme.typography.labelSmall,
                color = SkyAccent,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                mkt.promisingStocks.take(5).forEach { st -> NepsePickRow(pick = st, currency = currency) }
            }
        } else if (!isScanning) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Tap 'Scan Web' to fetch live open Nepal IPOs and high-liquidity NEPSE stocks.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onAskClaraAboutInvesting,
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Ask Clara to Pick", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onRunSmartAlertsNow,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Alert Check", maxLines = 1, softWrap = false)
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = "Live NepaliPaisa/NEPSE screening for research only — verify fundamentals before investing.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

@Composable
private fun IpoCompactRow(ipo: NepalIpoItem, currency: String) {
    val isOpen = ipo.status.equals("Open", ignoreCase = true)
    val badgeColor = if (isOpen && ipo.isGeneralPublic) EmeraldAccent else if (isOpen) AccentGold else SkyAccent
    val audience = if (ipo.isGeneralPublic) "General Public" else ipo.shareType

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, if (isOpen && ipo.isGeneralPublic) EmeraldAccent.copy(alpha = 0.4f) else CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ipo.companyName} (${ipo.stockSymbol})",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                )
                Text(
                    text = if (isOpen) "OPEN" else ipo.status.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    fontWeight = FontWeight.Bold
                )
            }
            val rat = if (ipo.rating.isNotBlank()) " · ${ipo.rating}" else ""
            Text(
                text = "$audience · Min ${ExecutiveAnalyticsEngine.formatMoney(currency, ipo.minInvestmentNpr)} · Closes ${ipo.closingDateAd}$rat",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NepsePickRow(pick: NepseStockPick, currency: String) {
    val pctColor = if (pick.percentChange >= 0.0) EmeraldAccent else CoralAccent
    val cr = String.format(Locale.US, "%.1f", pick.turnoverNpr / 10_000_000.0)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "${pick.symbol} · ${pick.signalTag}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${pick.companyName} · Rs. ${cr} Cr (${pick.transactions} trades)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = ExecutiveAnalyticsEngine.formatMoney(currency, pick.ltp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = String.format(Locale.US, "%+.2f%%", pick.percentChange),
                    style = MaterialTheme.typography.labelSmall,
                    color = pctColor,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun TransactionRowCard(
    tx: TransactionRecord,
    currency: String,
    onClick: () -> Unit
) {
    val isDebit = tx.debit > 0.0
    val isUncat = tx.category.equals("Uncategorized", ignoreCase = true)
    val amountText = if (isDebit) {
        "-${ExecutiveAnalyticsEngine.formatMoney(currency, tx.debit)}"
    } else {
        "+${ExecutiveAnalyticsEngine.formatMoney(currency, tx.credit)}"
    }
    val amountColor = if (isDebit) CoralAccent else EmeraldAccent

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(
            1.dp,
            when {
                tx.isBalanceAnomaly -> CoralAccent.copy(alpha = 0.5f)
                isUncat -> AccentGold.copy(alpha = 0.45f)
                else -> CardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tx.normalizedDescription.ifBlank { "(No description)" },
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${tx.dateIso} · ${if (tx.hasSplits) "Split (${tx.splits.size} items)" else tx.category}${if (isUncat && !tx.hasSplits) " · Tap to label" else if (tx.autoCategorized && !tx.hasSplits) " (auto)" else ""}${if (tx.accountType == AccountType.CREDIT) " · CC" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tx.hasSplits || isUncat) AccentGold else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tx.hasSplits) {
                    val breakdownSummary = tx.splits.joinToString(" · ") { part ->
                        val name = part.label.ifBlank { part.category }
                        "$name ${ExecutiveAnalyticsEngine.formatMoney(currency, part.amount)}"
                    }
                    Text(
                        text = breakdownSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyAccent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (tx.isBalanceAnomaly) {
                    Text(
                        text = "Balance gap: ${ExecutiveAnalyticsEngine.formatSignedMoney(currency, tx.balanceDiff)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = CoralAccent
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(amountText, style = MaterialTheme.typography.titleSmall, color = amountColor, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Bal ${ExecutiveAnalyticsEngine.formatMoney(currency, tx.balance)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun ClarifyTransactionDialog(
    tx: TransactionRecord,
    currency: String,
    hasAppsScript: Boolean,
    availableCategories: List<String>,
    onDismiss: () -> Unit,
    onSave: (description: String, category: String, splits: List<TransactionSplitItem>) -> Unit
) {
    var desc by remember(tx.id) { mutableStateOf(tx.normalizedDescription.ifBlank { tx.description }) }
    var category by remember(tx.id) { mutableStateOf(tx.category) }
    var splitMode by remember(tx.id) { mutableStateOf(tx.hasSplits) }
    var splits by remember(tx.id) { mutableStateOf(tx.splits) }
    var pendingSplitItem by remember(tx.id) { mutableStateOf<TransactionSplitItem?>(null) }
    val categories = remember(availableCategories) {
        availableCategories.ifEmpty { DayBookParserAndHygiene.SHEET_CATEGORIES }
    }
    val isDebit = tx.debit > 0.0
    val totalAmount = if (isDebit) tx.debit else tx.credit
    val amtLabel = if (isDebit) {
        "-${ExecutiveAnalyticsEngine.formatMoney(currency, tx.debit)}"
    } else {
        "+${ExecutiveAnalyticsEngine.formatMoney(currency, tx.credit)}"
    }
    val combinedSplits = remember(splits, pendingSplitItem) {
        if (pendingSplitItem != null) splits + pendingSplitItem!! else splits
    }
    val allocated = combinedSplits.sumOf { it.amount }
    val overAllocated = splitMode && isDebit && allocated > totalAmount + 0.01

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clarify Transaction") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${tx.dateIso} · $amtLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentGold
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("What was this for?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isDebit) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !splitMode,
                            onClick = { splitMode = false },
                            label = { Text("Single", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = splitMode,
                            onClick = { splitMode = true },
                            label = {
                                Text(
                                    text = if (splits.isNotEmpty()) "Bulk Split (${splits.size})" else "Bulk Split",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }

                if (!splitMode || !isDebit) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Google Sheets Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = category.equals(cat, ignoreCase = true),
                                onClick = { category = cat },
                                label = { Text(cat, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                } else {
                    BulkSplitBreakdownEditor(
                        totalAmount = totalAmount,
                        currency = currency,
                        fallbackCategory = category.ifBlank { "Other" },
                        categories = categories,
                        splits = splits,
                        onSplitsChange = { updated ->
                            splits = updated
                            val dominant = updated
                                .groupBy { it.category }
                                .maxByOrNull { (_, items) -> items.sumOf { it.amount } }
                                ?.key
                            if (dominant != null && (category.isBlank() || category.equals("Uncategorized", ignoreCase = true) || category.equals("Other", ignoreCase = true))) {
                                category = dominant
                            }
                        },
                        onPendingItemChange = { pendingSplitItem = it }
                    )
                }

                if (hasAppsScript) {
                    Text(
                        text = if (splitMode && combinedSplits.isNotEmpty()) {
                            "Breaks into ${combinedSplits.size} separate itemized row(s) directly on Google Sheets 'Debit Card' with step-by-step running balances."
                        } else {
                            "Syncs description & Category directly to Google Sheets."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldAccent
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !overAllocated,
                onClick = {
                    val effectiveSplits = if (splitMode && isDebit) combinedSplits.filter { it.amount > 0.0 } else emptyList()
                    val dominantCat = effectiveSplits
                        .groupBy { it.category }
                        .maxByOrNull { (_, items) -> items.sumOf { it.amount } }
                        ?.key
                    val finalCat = when {
                        effectiveSplits.isNotEmpty() &&
                            (category.isBlank() || category.equals("Uncategorized", ignoreCase = true)) -> dominantCat ?: "Other"
                        else -> category.trim().ifBlank { dominantCat ?: "Other" }
                    }
                    onSave(
                        desc.trim().ifBlank { tx.normalizedDescription },
                        finalCat,
                        effectiveSplits
                    )
                }
            ) { Text(if (hasAppsScript) "Save & Sync" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun BulkSplitBreakdownEditor(
    totalAmount: Double,
    currency: String,
    fallbackCategory: String,
    categories: List<String>,
    splits: List<TransactionSplitItem>,
    onSplitsChange: (List<TransactionSplitItem>) -> Unit,
    onPendingItemChange: (TransactionSplitItem?) -> Unit = {}
) {
    val defaultItemCat = remember(categories) {
        categories.firstOrNull { !it.equals("Other", ignoreCase = true) && !it.equals("Transfers", ignoreCase = true) }
            ?: "Food & Dining"
    }
    var itemLabel by remember { mutableStateOf("") }
    var itemAmountText by remember { mutableStateOf("") }
    var itemCategory by remember(defaultItemCat) { mutableStateOf(defaultItemCat) }
    var manualCategorySelected by remember { mutableStateOf(false) }

    fun publishPending(label: String, amtText: String, cat: String) {
        val parsed = amtText.trim().replace(",", "").toDoubleOrNull()
        if (parsed != null && parsed > 0.0) {
            onPendingItemChange(
                TransactionSplitItem(
                    label = label.trim().ifBlank { cat },
                    category = cat,
                    amount = DayBookParserAndHygiene.round2(parsed)
                )
            )
        } else {
            onPendingItemChange(null)
        }
    }

    val allocated = DayBookParserAndHygiene.round2(splits.sumOf { it.amount })
    val remaining = DayBookParserAndHygiene.round2(totalAmount - allocated)
    val isOver = totalAmount > 0.0 && allocated > totalAmount + 0.01
    val progress = if (totalAmount > 0.0) (allocated / totalAmount).toFloat().coerceIn(0f, 1f) else 0f

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Allocation summary banner
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CardSurfaceElevated,
            border = BorderStroke(
                1.dp,
                when {
                    isOver -> CoralAccent.copy(alpha = 0.65f)
                    totalAmount > 0.0 && remaining <= 0.01 -> EmeraldAccent.copy(alpha = 0.55f)
                    else -> AccentGold.copy(alpha = 0.40f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Allocated: ${ExecutiveAnalyticsEngine.formatMoney(currency, allocated)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            totalAmount <= 0.0 -> "Enter total above"
                            isOver -> "Over by ${ExecutiveAnalyticsEngine.formatMoney(currency, -remaining)}"
                            remaining <= 0.01 -> "100% Broken Down"
                            else -> "Left: ${ExecutiveAnalyticsEngine.formatMoney(currency, remaining)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isOver -> CoralAccent
                            totalAmount > 0.0 && remaining <= 0.01 -> EmeraldAccent
                            else -> AccentGold
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (totalAmount > 0.0) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = if (isOver) CoralAccent else if (remaining <= 0.01) EmeraldAccent else AccentGold,
                        trackColor = CardBorder,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                    )
                }
                if (totalAmount > 0.0 && remaining >= 0.01 && splits.isNotEmpty()) {
                    Text(
                        text = "Any unallocated remainder stays under '$fallbackCategory'.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        // Existing split items
        if (splits.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                splits.forEachIndexed { idx, part ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = part.label.ifBlank { part.category },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = part.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentGold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = ExecutiveAnalyticsEngine.formatMoney(currency, part.amount),
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldAccent,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    onSplitsChange(splits.filterIndexed { i, _ -> i != idx })
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove item",
                                    tint = CoralAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact composer to add a breakdown item
        Text(
            text = "ADD BULK ITEM",
            style = MaterialTheme.typography.labelSmall,
            color = AccentGold,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = itemLabel,
            onValueChange = { updatedLabel ->
                itemLabel = updatedLabel
                if (!manualCategorySelected) {
                    val inferred = DayBookParserAndHygiene.inferSheetCategory(updatedLabel)
                    if (inferred.isNotBlank()) {
                        val matched = categories.firstOrNull { it.equals(inferred, ignoreCase = true) } ?: inferred
                        itemCategory = matched
                    }
                }
                publishPending(updatedLabel, itemAmountText, itemCategory)
            },
            label = { Text("Item / Note (e.g. Rice, Khaja, Cigarettes)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = itemAmountText,
                onValueChange = { updatedAmt ->
                    itemAmountText = updatedAmt
                    publishPending(itemLabel, updatedAmt, itemCategory)
                },
                label = { Text("Amount ($currency)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            if (remaining >= 0.01) {
                OutlinedButton(
                    onClick = {
                        val filled = if (kotlin.math.abs(remaining - remaining.toLong().toDouble()) < 0.005) {
                            remaining.toLong().toString()
                        } else {
                            String.format(Locale.US, "%.2f", remaining)
                        }
                        itemAmountText = filled
                        publishPending(itemLabel, filled, itemCategory)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("Fill Left", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { cat ->
                FilterChip(
                    selected = itemCategory.equals(cat, ignoreCase = true),
                    onClick = {
                        itemCategory = cat
                        manualCategorySelected = true
                        publishPending(itemLabel, itemAmountText, cat)
                    },
                    label = { Text(cat, maxLines = 1, softWrap = false) }
                )
            }
        }
        OutlinedButton(
            onClick = {
                val amt = itemAmountText.trim().replace(",", "").toDoubleOrNull() ?: return@OutlinedButton
                if (amt > 0.0) {
                    val resolvedCat = if (!manualCategorySelected) {
                        val inferred = DayBookParserAndHygiene.inferSheetCategory(itemLabel)
                        if (inferred.isNotBlank()) {
                            categories.firstOrNull { it.equals(inferred, ignoreCase = true) } ?: inferred
                        } else itemCategory
                    } else itemCategory
                    val newItem = TransactionSplitItem(
                        label = itemLabel.trim().ifBlank { resolvedCat },
                        category = resolvedCat,
                        amount = DayBookParserAndHygiene.round2(amt)
                    )
                    onSplitsChange(splits + newItem)
                    itemLabel = ""
                    itemAmountText = ""
                    itemCategory = defaultItemCat
                    manualCategorySelected = false
                    onPendingItemChange(null)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add Item to Breakdown", maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun AddTransactionDialog(
    currency: String,
    hasAppsScript: Boolean,
    availableCategories: List<String>,
    onDismiss: () -> Unit,
    onSubmit: (description: String, amount: Double, isDebit: Boolean, category: String, pushRemote: Boolean, splits: List<TransactionSplitItem>) -> Unit
) {
    var desc by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var isDebit by remember { mutableStateOf(true) }
    var category by remember { mutableStateOf("Food & Dining") }
    var splitMode by remember { mutableStateOf(false) }
    var splits by remember { mutableStateOf<List<TransactionSplitItem>>(emptyList()) }
    var pendingSplitItem by remember { mutableStateOf<TransactionSplitItem?>(null) }
    var pushRemote by remember { mutableStateOf(hasAppsScript) }

    val quickCategories = remember(availableCategories) {
        availableCategories.ifEmpty { DayBookParserAndHygiene.SHEET_CATEGORIES }
    }
    val parsedTotal = amountText.trim().replace(",", "").toDoubleOrNull() ?: 0.0
    val combinedSplits = remember(splits, pendingSplitItem) {
        if (pendingSplitItem != null) splits + pendingSplitItem!! else splits
    }
    val allocated = combinedSplits.sumOf { it.amount }
    val overAllocated = isDebit && splitMode && parsedTotal > 0.0 && allocated > parsedTotal + 0.01

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Transaction") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isDebit,
                        onClick = { isDebit = true; if (category == "Salary & Income") category = "Food & Dining" },
                        label = { Text("Expense (Debit)", maxLines = 1, softWrap = false) }
                    )
                    FilterChip(
                        selected = !isDebit,
                        onClick = { isDebit = false; splitMode = false; category = "Salary & Income" },
                        label = { Text("Income (Credit)", maxLines = 1, softWrap = false) }
                    )
                }
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description (e.g. Mart Bulk Purchase)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Total Amount ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isDebit) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !splitMode,
                            onClick = { splitMode = false },
                            label = { Text("Single", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = splitMode,
                            onClick = { splitMode = true },
                            label = {
                                Text(
                                    text = if (splits.isNotEmpty()) "Bulk Split (${splits.size})" else "Bulk Split",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
                if (!splitMode || !isDebit) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Google Sheets Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickCategories.forEach { cat ->
                            FilterChip(
                                selected = category.equals(cat, ignoreCase = true),
                                onClick = { category = cat },
                                label = { Text(cat, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                } else {
                    BulkSplitBreakdownEditor(
                        totalAmount = parsedTotal,
                        currency = currency,
                        fallbackCategory = category.ifBlank { "Groceries" },
                        categories = quickCategories,
                        splits = splits,
                        onSplitsChange = { updated ->
                            splits = updated
                            val dominant = updated
                                .groupBy { it.category }
                                .maxByOrNull { (_, items) -> items.sumOf { it.amount } }
                                ?.key
                            if (dominant != null) category = dominant
                        },
                        onPendingItemChange = { pendingSplitItem = it }
                    )
                }
                if (hasAppsScript) {
                    FilterChip(
                        selected = pushRemote,
                        onClick = { pushRemote = !pushRemote },
                        label = { Text(if (pushRemote) "Sync to Day Book Sheet: ON" else "Save locally only") }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !overAllocated,
                onClick = {
                    val amt = parsedTotal
                    if (amt > 0.0 && desc.isNotBlank()) {
                        val effectiveSplits = if (isDebit && splitMode) combinedSplits.filter { it.amount > 0.0 } else emptyList()
                        val dominantCat = effectiveSplits
                            .groupBy { it.category }
                            .maxByOrNull { (_, items) -> items.sumOf { it.amount } }
                            ?.key
                        onSubmit(
                            desc.trim(),
                            amt,
                            isDebit,
                            category.trim().ifBlank { dominantCat ?: "Other" },
                            pushRemote,
                            effectiveSplits
                        )
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DailyExpensesCoachCard(
    snapshot: ExecutiveSnapshot,
    currency: String,
    onTapTransaction: (TransactionRecord) -> Unit,
    onLogExpense: () -> Unit,
    onAskClaraAboutDailyExpenses: () -> Unit
) {
    val all14 = snapshot.dailyExpenses14d
    if (all14.isEmpty()) return

    val defaultDateIso = remember(all14) {
        val todayRec = all14.lastOrNull()
        if (todayRec != null && todayRec.totalSpend > 0.0) {
            todayRec.dateIso
        } else {
            all14.lastOrNull { it.totalSpend > 0.0 }?.dateIso ?: todayRec?.dateIso.orEmpty()
        }
    }
    var selectedDateIso by remember(defaultDateIso) { mutableStateOf(defaultDateIso) }
    val selectedDay = all14.firstOrNull { it.dateIso == selectedDateIso } ?: all14.last()
    val last7 = all14.takeLast(7)
    val dailyCap = snapshot.dailyBudgetAllowance

    val statusColor = when (selectedDay.status) {
        DailySpendStatus.NO_SPEND, DailySpendStatus.UNDER_BUDGET -> EmeraldAccent
        DailySpendStatus.WATCH -> AccentGold
        DailySpendStatus.OVER_BUDGET -> CoralAccent
    }

    ExecutiveCard(
        borderColor = if (dailyCap > 0.0 && snapshot.avgDailySpend7d > dailyCap * 1.15) {
            CoralAccent.copy(alpha = 0.45f)
        } else {
            EmeraldAccent.copy(alpha = 0.4f)
        }
    ) {
        // Header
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
                    text = "Cap ${currency} ${String.format(Locale.US, "%,.0f", dailyCap)}/d · 7d avg ${currency} ${String.format(Locale.US, "%,.0f", snapshot.avgDailySpend7d)}/d",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onLogExpense,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Log", maxLines = 1, softWrap = false)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Interactive 7-day bar chart with dashed Daily Cap guide line (sqrt-scaled so spike days don't flatten normal days)
        val chartMaxSqrt = remember(last7, dailyCap) {
            val peak = last7.maxOfOrNull { it.totalSpend } ?: 0.0
            sqrt(maxOf(peak, dailyCap * 1.25, 100.0))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
        ) {
            if (dailyCap > 0.0) {
                val capRatio = (sqrt(dailyCap) / chartMaxSqrt).toFloat().coerceIn(0.10f, 0.90f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 26.dp)
                        .fillMaxHeight()
                ) {
                    val y = size.height * (1f - capRatio)
                    drawLine(
                        color = AccentGold.copy(alpha = 0.65f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                last7.forEach { day ->
                    val isSelected = day.dateIso == selectedDay.dateIso
                    val barColor = when (day.status) {
                        DailySpendStatus.NO_SPEND -> CardBorder
                        DailySpendStatus.UNDER_BUDGET -> EmeraldAccent
                        DailySpendStatus.WATCH -> AccentGold
                        DailySpendStatus.OVER_BUDGET -> CoralAccent
                    }
                    val fraction = if (day.totalSpend <= 0.0) {
                        0.06f
                    } else {
                        (sqrt(day.totalSpend) / chartMaxSqrt).toFloat().coerceIn(0.10f, 1f)
                    }
                    Surface(
                        onClick = { selectedDateIso = day.dateIso },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) AccentGold.copy(alpha = 0.14f) else ObsidianBg.copy(alpha = 0.0f),
                        border = if (isSelected) BorderStroke(1.dp, AccentGold.copy(alpha = 0.7f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = compactAmountLabel(day.totalSpend),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) AccentGold else TextMuted,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.56f)
                                        .fillMaxHeight(fraction)
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(barColor)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = day.dayShortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) TextPrimary else TextMuted,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Scrollable 14-day selector strip (newest first)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            all14.reversed().forEach { day ->
                val isSelected = day.dateIso == selectedDay.dateIso
                val chipLabel = when (day.dayShortLabel) {
                    "Today" -> "Today"
                    "Yest" -> "Yest"
                    else -> day.dateIso.takeLast(5)
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { selectedDateIso = day.dateIso },
                    label = {
                        Text(
                            text = if (day.totalSpend > 0.0) "$chipLabel · ${compactAmountLabel(day.totalSpend)}" else chipLabel,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Selected Day Breakdown Panel
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CardSurfaceElevated,
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "${selectedDay.dateIso} (${selectedDay.dayShortLabel})",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${selectedDay.status.label} · ${selectedDay.txCount} expense${if (selectedDay.txCount == 1) "" else "s"}" +
                                if (selectedDay.totalIncome > 0.0) " · +${ExecutiveAnalyticsEngine.formatMoney(currency, selectedDay.totalIncome)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = ExecutiveAnalyticsEngine.formatMoney(currency, selectedDay.totalSpend),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selectedDay.totalSpend > 0.0) CoralAccent else EmeraldAccent,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (selectedDay.advice.isNotBlank()) {
                    Text(
                        text = selectedDay.advice,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                if (selectedDay.transactions.isNotEmpty()) {
                    HorizontalDivider(color = CardBorder)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        selectedDay.transactions.take(6).forEach { tx ->
                            val isUncat = tx.category.equals("Uncategorized", ignoreCase = true)
                            val isDebit = tx.debit > 0.0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onTapTransaction(tx) }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = tx.normalizedDescription.ifBlank { "(No description)" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isUncat) "${tx.category} · Tap to label" else tx.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isUncat) AccentGold else TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (isDebit) {
                                        "-${ExecutiveAnalyticsEngine.formatMoney(currency, tx.debit)}"
                                    } else {
                                        "+${ExecutiveAnalyticsEngine.formatMoney(currency, tx.credit)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDebit) CoralAccent else EmeraldAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (selectedDay.transactions.size > 6) {
                            Text(
                                text = "+${selectedDay.transactions.size - 6} more in Deduplicated Ledger below",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }

        // Personalized Daily Suggestions Panel
        if (snapshot.dailyCoachingHeadline.isNotBlank() || snapshot.dailyCoachingSuggestions.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "DAILY EXPENSE SUGGESTIONS",
                style = MaterialTheme.typography.labelSmall,
                color = AccentGold,
                fontWeight = FontWeight.SemiBold
            )
            if (snapshot.dailyCoachingHeadline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = snapshot.dailyCoachingHeadline,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                snapshot.dailyCoachingSuggestions.take(3).forEach { tip ->
                    Text(
                        text = "• $tip",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onAskClaraAboutDailyExpenses,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Ask Clara for Daily Plan", maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun compactAmountLabel(amount: Double): String {
    return when {
        amount <= 0.0 -> "0"
        amount >= 100_000.0 -> String.format(Locale.US, "%.0fk", amount / 1000.0)
        amount >= 10_000.0 -> String.format(Locale.US, "%.0fk", amount / 1000.0)
        amount >= 1_000.0 -> String.format(Locale.US, "%.1fk", amount / 1000.0)
        else -> amount.toInt().toString()
    }
}
