package com.personalsecretary.app.ai

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.AppUsageDailyRecord
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.DigitalActivityItem
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfLoanPayoffPlanner
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.data.WorkWorkspaceSyncClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AdvisorToolParamSpec(
    val name: String,
    val type: String, // "string", "integer", "number", "boolean"
    val description: String,
    val enumValues: List<String> = emptyList(),
    val required: Boolean = false
)

data class AdvisorToolSpec(
    val name: String,
    val description: String,
    val friendlyStatus: String,
    val params: List<AdvisorToolParamSpec>,
    val requiresActionDelegate: Boolean = false
) {
    fun toSchemaJsonObject(uppercaseTypes: Boolean): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        put("parameters", buildJsonObject {
            put("type", if (uppercaseTypes) "OBJECT" else "object")
            put("properties", buildJsonObject {
                params.forEach { p ->
                    put(p.name, buildJsonObject {
                        put("type", if (uppercaseTypes) p.type.uppercase(Locale.US) else p.type.lowercase(Locale.US))
                        put("description", p.description)
                        if (p.enumValues.isNotEmpty()) {
                            put("enum", buildJsonArray { p.enumValues.forEach { add(JsonPrimitive(it)) } })
                        }
                    })
                }
            })
            val req = params.filter { it.required }
            if (req.isNotEmpty()) {
                put("required", buildJsonArray { req.forEach { add(JsonPrimitive(it.name)) } })
            }
        })
    }
}

data class ExecutedAdvisorToolCall(
    val toolName: String,
    val argumentsJson: String,
    val resultJson: String
)

interface AdvisorActionDelegate {
    fun runReadOnlySql(sql: String, maxRows: Int): Result<SecretaryDatabase.SqlQueryTable>
    fun createTaskReminder(
        title: String,
        dueDateTime: String?,
        priority: String,
        category: String,
        notes: String,
        recurrence: String
    ): Result<String>
    fun completeTask(titleOrId: String): Result<String>
    fun logTransaction(
        description: String,
        amount: Double,
        isDebit: Boolean,
        category: String,
        syncToGoogleSheet: Boolean
    ): Result<String>
    fun logManualSteps(steps: Long): Result<String>
    fun saveExecutiveNote(note: String, replaceAll: Boolean): Result<String>
    fun syncDayBookNow(): Result<String>
    fun upsertWorkProject(
        name: String,
        clientOrOrg: String?,
        category: String?,
        status: WorkProjectStatus?,
        completionPercent: Int?,
        pendingItems: String?,
        estimatedRevenue: Double?,
        directCost: Double?,
        dueDateIso: String?,
        notes: String?
    ): Result<String> = Result.failure(UnsupportedOperationException("Work project updates are unavailable in this context."))

    fun controlOnePlusMusic(
        action: String,
        query: String? = null,
        sleepMinutes: Int? = null
    ): Result<String> = Result.failure(UnsupportedOperationException("OnePlus Music playback control is unavailable in this context."))
}

/**
 * Deterministic local data & executive-action tool layer shared by:
 * 1. On-device LiteRT-LM (`OpenApiTool` via `ConversationConfig.tools`)
 * 2. Cloud Gemini API (`functionDeclarations` / `functionResponse`)
 * 3. OpenAI-compatible APIs (OpenAI, OpenRouter, Groq, local LAN Ollama/LM Studio)
 *
 * All financial math, SQL analytics, and real assistant actions execute locally on-device.
 */
class AdvisorToolBox(
    private val snapshot: ExecutiveSnapshot,
    private val profile: SecretaryProfile,
    private val transactions: List<TransactionRecord>,
    private val today: LocalDate = LocalDate.now(),
    private val actionDelegate: AdvisorActionDelegate? = null,
    private val workProjects: List<WorkProject> = snapshot.activeProjects,
    private val workDocuments: List<WorkDocumentSummary> = snapshot.recentWorkDocs,
    private val whatsappMessages: List<WhatsAppMessageItem> = snapshot.recentWhatsAppMessages,
    private val appUsageRecords: List<AppUsageDailyRecord> = emptyList(),
    private val digitalActivityItems: List<DigitalActivityItem> = snapshot.digitalHabits.recentActivityItems,
    private val isCloudRequest: Boolean = false,
    private val onToolExecuting: (String) -> Unit = {}
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val executedLock = Any()
    private val executedHistory = mutableListOf<ExecutedAdvisorToolCall>()

    fun executedCalls(): List<ExecutedAdvisorToolCall> = synchronized(executedLock) {
        executedHistory.toList()
    }

    fun executedReferenceCorpus(): String = synchronized(executedLock) {
        executedHistory.joinToString("\n") { it.resultJson }
    }

    /**
     * Renders a clean, 100%-exact Markdown summary straight from locally executed tool outputs.
     * Used as an automatic safety fallback when an on-device quantized model corrupts digits while
     * narrating its own tool call.
     */
    fun formatExecutedCallsForUser(): String {
        val calls = executedCalls()
        if (calls.isEmpty()) return ""
        return buildString {
            appendLine("**Verified Local Tool Output**")
            for (call in calls) {
                val obj = runCatching { json.parseToJsonElement(call.resultJson).jsonObject }.getOrNull() ?: continue
                when (call.toolName) {
                    TOOL_QUERY_LEDGER_TOTALS -> {
                        val range = obj.str("date_range") ?: "synced ledger"
                        val scope = obj.str("account_scope") ?: "all accounts"
                        appendLine("• Scope: $scope ($range)")
                        obj.str("total_debit_formatted")?.let { amt ->
                            val cnt = obj.intVal("debit_entry_count") ?: 0
                            appendLine("• Total Debit: **$amt** across $cnt entries")
                        }
                        obj.str("total_credit_formatted")?.let { amt ->
                            val cnt = obj.intVal("credit_entry_count") ?: 0
                            appendLine("• Total Credit: **$amt** across $cnt entries")
                        }
                        obj.str("net_cash_flow_formatted")?.let { net ->
                            appendLine("• Net Cash Flow: **$net**")
                        }
                        val groups = obj["grouped_totals"] as? JsonArray
                        if (!groups.isNullOrEmpty()) {
                            groups.take(8).forEach { el ->
                                val g = el as? JsonObject ?: return@forEach
                                val name = g.str("group") ?: return@forEach
                                val tot = g.str("total_formatted") ?: return@forEach
                                val cnt = g.intVal("count") ?: 0
                                appendLine("  - $name: $tot ($cnt entries)")
                            }
                        }
                    }
                    TOOL_GET_BALANCE_SHEET -> {
                        obj.str("liquid_debit_balance_formatted")?.let { appendLine("• Liquid Debit Balance: **$it**") }
                        obj.str("credit_card_balance_formatted")?.let { appendLine("• Credit Card Balance: **$it**") }
                        obj.str("investable_surplus_formatted")?.let { appendLine("• Investable Surplus: **$it**") }
                        obj.str("active_month_expense_formatted")?.let { exp ->
                            val month = obj.str("active_month") ?: "active month"
                            appendLine("• $month Spend: **$exp**")
                        }
                        val gapCount = obj.intVal("balance_anomalies_count") ?: 0
                        if (gapCount > 0) {
                            appendLine("• Flagged Balance Gaps: $gapCount")
                        }
                    }
                    TOOL_RUN_SQL_QUERY -> {
                        val cols = (obj["columns"] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty()
                        val rows = obj["rows"] as? JsonArray
                        if (cols.isNotEmpty() && !rows.isNullOrEmpty()) {
                            rows.take(12).forEach { rowEl ->
                                val cells = (rowEl as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty()
                                val paired = cols.zip(cells).joinToString(" · ") { (k, v) -> "$k: $v" }
                                appendLine("• $paired")
                            }
                        } else {
                            obj.str("error")?.let { appendLine("• SQL note: $it") }
                                ?: appendLine("• SQL query returned 0 rows.")
                        }
                    }
                    TOOL_GET_WORK_PROJECTS -> {
                        obj.str("total_profit_formatted")?.let { prof ->
                            val margin = obj.doubleVal("overall_margin_pct") ?: 0.0
                            appendLine("• Portfolio Net Profit: **$prof** (${String.format(Locale.US, "%.1f%%", margin)} margin)")
                        }
                        obj.str("total_revenue_formatted")?.let { rev ->
                            val cost = obj.str("total_cost_formatted") ?: ""
                            appendLine("• Revenue: **$rev** | Cost: $cost")
                        }
                        val projectsArr = obj["projects"] as? JsonArray
                        projectsArr?.take(8)?.forEach { el ->
                            val p = el as? JsonObject ?: return@forEach
                            val nm = p.str("name") ?: return@forEach
                            val st = p.str("status") ?: ""
                            val pct = p.intVal("completion_pct") ?: 0
                            val pf = p.str("net_profit_formatted") ?: ""
                            val mg = p.doubleVal("margin_pct") ?: 0.0
                            appendLine("  - [$st $pct%] $nm: $pf (${String.format(Locale.US, "%.1f%%", mg)})")
                        }
                    }
                    TOOL_SEARCH_WORK_DOCUMENTS -> {
                        val docsArr = obj["documents"] as? JsonArray
                        if (docsArr.isNullOrEmpty()) {
                            appendLine("• No matching synced Google Docs or Sheets found.")
                        } else {
                            docsArr.take(6).forEach { el ->
                                val d = el as? JsonObject ?: return@forEach
                                val title = d.str("title") ?: return@forEach
                                val kind = d.str("type") ?: "file"
                                val mod = d.str("last_modified") ?: ""
                                appendLine("• [$kind $mod] $title")
                            }
                        }
                    }
                    TOOL_SEARCH_WHATSAPP_CHATS -> {
                        val blocked = obj.str("privacy_note")
                        if (blocked != null) {
                            appendLine("• $blocked")
                        } else {
                            val msgs = obj["messages"] as? JsonArray
                            if (msgs.isNullOrEmpty()) {
                                appendLine("• No matching WhatsApp messages found.")
                            } else {
                                msgs.take(8).forEach { el ->
                                    val m = el as? JsonObject ?: return@forEach
                                    val chat = m.str("chat") ?: ""
                                    val sender = m.str("sender") ?: ""
                                    val body = m.str("text") ?: ""
                                    val time = m.str("time") ?: ""
                                    val who = if (sender.isNotBlank() && !sender.equals(chat, ignoreCase = true)) "$chat ($sender)" else chat
                                    appendLine("• [$time] $who: $body")
                                }
                            }
                        }
                    }
                    TOOL_GET_DIGITAL_HABITS -> {
                        val blocked = obj.str("privacy_note")
                        if (blocked != null) {
                            appendLine("• $blocked")
                        } else {
                            val score = obj.intVal("focus_score_pct") ?: 0
                            val soc = obj.intVal("today_social_minutes") ?: 0
                            val wrk = obj.intVal("today_work_minutes") ?: 0
                            val late = obj.intVal("today_late_night_minutes") ?: 0
                            appendLine("• Focus Score: **$score%** · Social/Video: ${ExecutiveAnalyticsEngine.formatDurationHoursMins(soc)} · Work/Docs: ${ExecutiveAnalyticsEngine.formatDurationHoursMins(wrk)} · Late-night: ${ExecutiveAnalyticsEngine.formatDurationHoursMins(late)}")
                            val topApps = (obj["top_apps_today"] as? JsonArray)?.takeIf { it.isNotEmpty() }
                                ?: (obj["top_apps_7d"] as? JsonArray)
                            topApps?.take(6)?.forEach { el ->
                                val a = el as? JsonObject ?: return@forEach
                                val label = a.str("app") ?: return@forEach
                                val mins = a.intVal("minutes") ?: 0
                                val opens = a.intVal("launches") ?: 0
                                appendLine("  - $label: ${ExecutiveAnalyticsEngine.formatDurationHoursMins(mins)} ($opens opens)")
                            }
                        }
                    }
                    TOOL_GET_CHIEF_OF_STAFF_BRIEF -> {
                        obj.str("weekly_headline")?.let { appendLine("• $it") }
                        val sugs = obj["proactive_suggestions"] as? JsonArray
                        sugs?.take(5)?.forEach { el ->
                            val s = el as? JsonObject ?: return@forEach
                            val title = s.str("title") ?: return@forEach
                            val type = s.str("type") ?: ""
                            appendLine("  - [$type] $title")
                        }
                    }
                    TOOL_GET_MUSIC_PREFERENCES -> {
                        val blocked = obj.str("privacy_note")
                        if (blocked != null) {
                            appendLine("• $blocked")
                        } else {
                            obj.str("taste_headline")?.let { appendLine("• $it") }
                            obj.str("now_playing")?.takeIf { it.isNotBlank() }?.let { appendLine("• Now Playing: **$it**") }
                            val artists = (obj["top_artists"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("artist") }.orEmpty()
                            if (artists.isNotEmpty()) appendLine("• Top Artists: ${artists.take(5).joinToString(", ")}")
                            val genres = (obj["top_genres"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("genre") }.orEmpty()
                            if (genres.isNotEmpty()) appendLine("• Top Genres: ${genres.take(5).joinToString(", ")}")
                        }
                    }
                    else -> {
                        val msg = obj.str("message") ?: obj.str("status") ?: obj.str("error")
                        if (msg != null) {
                            appendLine("• $msg")
                        } else {
                            val pairs = obj.entries
                                .filter { (_, v) -> v is JsonPrimitive }
                                .take(6)
                                .joinToString(" · ") { (k, v) -> "$k: ${(v as JsonPrimitive).content}" }
                            if (pairs.isNotEmpty()) appendLine("• $pairs")
                        }
                    }
                }
            }
        }.trim()
    }

    private fun activeToolSpecs(): List<AdvisorToolSpec> =
        if (actionDelegate != null) TOOL_SPECS else TOOL_SPECS.filter { !it.requiresActionDelegate }

    fun toOpenApiToolSchemas(): List<String> = activeToolSpecs().map { spec ->
        spec.toSchemaJsonObject(uppercaseTypes = false).toString()
    }

    fun toLiteRtTools(): List<ToolProvider> = activeToolSpecs().map { spec ->
        val schemaJson = spec.toSchemaJsonObject(uppercaseTypes = false).toString()
        val openApiTool = object : OpenApiTool {
            override fun getToolDescriptionJsonString(): String = schemaJson

            override fun execute(paramsJsonString: String): String =
                executeTool(spec.name, paramsJsonString)
        }
        tool(openApiTool)
    }

    fun toGeminiFunctionDeclarations(): JsonArray = buildJsonArray {
        activeToolSpecs().forEach { spec ->
            add(spec.toSchemaJsonObject(uppercaseTypes = true))
        }
    }

    fun toOpenAiTools(): JsonArray = buildJsonArray {
        activeToolSpecs().forEach { spec ->
            add(buildJsonObject {
                put("type", "function")
                put("function", spec.toSchemaJsonObject(uppercaseTypes = false))
            })
        }
    }

    fun executeTool(name: String, rawArgsJson: String): String {
        val spec = TOOL_SPECS.firstOrNull { it.name == name }
        spec?.let { runCatching { onToolExecuting(it.friendlyStatus) } }

        val args = parseArgsObject(rawArgsJson)
        val resultObj = runCatching {
            when (name) {
                TOOL_QUERY_LEDGER_TOTALS -> runQueryLedgerTotals(args)
                TOOL_SEARCH_TRANSACTIONS -> runSearchTransactions(args)
                TOOL_RUN_SQL_QUERY -> runReadOnlySqlTool(args)
                TOOL_GET_BALANCE_SHEET -> runGetBalanceSheet(args)
                TOOL_GET_SSF_PAYOFF_PLAN -> runGetSsfPayoffPlan(args)
                TOOL_GET_HEALTH_AND_SCHEDULE -> runGetHealthAndSchedule(args)
                TOOL_GET_NEPAL_MARKET_RADAR -> runGetNepalMarketRadar()
                TOOL_GET_WORK_PROJECTS -> runGetWorkProjects(args)
                TOOL_SEARCH_WORK_DOCUMENTS -> runSearchWorkDocuments(args)
                TOOL_SEARCH_WHATSAPP_CHATS -> runSearchWhatsAppChats(args)
                TOOL_GET_DIGITAL_HABITS -> runGetDigitalHabits(args)
                TOOL_GET_CHIEF_OF_STAFF_BRIEF -> runGetChiefOfStaffBrief()
                TOOL_GET_MUSIC_PREFERENCES -> runGetMusicPreferences(args)
                TOOL_CONTROL_ONEPLUS_MUSIC -> runControlOnePlusMusic(args)
                TOOL_UPSERT_WORK_PROJECT -> runUpsertWorkProject(args)
                TOOL_CREATE_TASK_REMINDER -> runCreateTaskReminder(args)
                TOOL_COMPLETE_TASK -> runCompleteTask(args)
                TOOL_LOG_TRANSACTION -> runLogTransaction(args)
                TOOL_LOG_MANUAL_STEPS -> runLogManualSteps(args)
                TOOL_REMEMBER_PREFERENCE -> runRememberPreference(args)
                TOOL_SYNC_DAY_BOOK -> runSyncDayBookNow()
                else -> buildJsonObject { put("error", "Unknown tool: $name") }
            }
        }.getOrElse { err ->
            buildJsonObject { put("error", err.localizedMessage ?: "Tool execution failed") }
        }

        val resultStr = resultObj.toString()
        synchronized(executedLock) {
            executedHistory += ExecutedAdvisorToolCall(
                toolName = name,
                argumentsJson = rawArgsJson,
                resultJson = resultStr
            )
        }
        return resultStr
    }

    private fun parseArgsObject(raw: String): JsonObject {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "{}") return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrDefault(JsonObject(emptyMap()))
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.let { el ->
            runCatching { el.jsonPrimitive.content.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } }.getOrNull()
        }

    private fun JsonObject.intVal(key: String): Int? =
        this[key]?.let { el -> runCatching { el.jsonPrimitive.intOrNull ?: el.jsonPrimitive.doubleOrNull?.toInt() }.getOrNull() }

    private fun JsonObject.doubleVal(key: String): Double? =
        this[key]?.let { el -> runCatching { el.jsonPrimitive.doubleOrNull }.getOrNull() }

    private fun JsonObject.boolVal(key: String, default: Boolean): Boolean =
        this[key]?.let { el ->
            runCatching {
                el.jsonPrimitive.booleanOrNull
                    ?: el.jsonPrimitive.content.trim().lowercase(Locale.US).let {
                        when (it) {
                            "true", "1", "yes" -> true
                            "false", "0", "no" -> false
                            else -> null
                        }
                    }
            }.getOrNull()
        } ?: default

    private fun splitKeywords(raw: String?): List<String> =
        raw.orEmpty()
            .split(Regex("[,;|]+"))
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }

    private fun matchesTextTerms(text: String, terms: List<String>, requireAll: Boolean): Boolean {
        if (terms.isEmpty()) return true
        val lower = text.lowercase(Locale.US)
        return if (requireAll) {
            terms.all { lower.contains(it) }
        } else {
            terms.any { lower.contains(it) }
        }
    }

    private fun runQueryLedgerTotals(args: JsonObject): JsonObject {
        val c = profile.currencySymbol
        val direction = (args.str("direction") ?: "debit").lowercase(Locale.US)
        val account = (args.str("account") ?: "all").lowercase(Locale.US)
        val startDate = args.str("start_date")
        val endDate = args.str("end_date")
        val categoryFilter = args.str("category")
        val includeTerms = splitKeywords(args.str("include_keywords"))
        val excludeTerms = splitKeywords(args.str("exclude_keywords"))
        val groupBy = (args.str("group_by") ?: "none").lowercase(Locale.US)
        val limitEntries = (args.intVal("limit_entries") ?: 5).coerceIn(0, 15)

        val validDates = transactions.mapNotNull { it.dateIso.takeIf { d -> d.length == 10 && d != "0000-00-00" } }
        val earliestLedger = validDates.minOrNull()
        val latestLedger = validDates.maxOrNull()

        data class MatchedItem(
            val dateIso: String,
            val accountType: AccountType,
            val description: String,
            val category: String,
            val amount: Double,
            val isCredit: Boolean,
            val fromSplit: Boolean
        )

        val debitMatches = mutableListOf<MatchedItem>()
        val creditMatches = mutableListOf<MatchedItem>()
        var excludedRowCount = 0

        for (tx in transactions) {
            if (tx.dateIso.length != 10 || tx.dateIso == "0000-00-00") continue
            if (startDate != null && tx.dateIso < startDate) continue
            if (endDate != null && tx.dateIso > endDate) continue
            if (account == "debit_card" && tx.accountType != AccountType.DEBIT) continue
            if (account == "credit_card" && tx.accountType != AccountType.CREDIT) continue

            if ((direction == "debit" || direction == "both") && tx.debit > 0.0) {
                if (tx.hasSplits) {
                    for (part in tx.effectiveDebitParts()) {
                        val label = part.label.ifBlank { tx.normalizedDescription.ifBlank { tx.description } }
                        val searchable = "$label ${tx.normalizedDescription} ${tx.description} ${part.category}"
                        if (categoryFilter != null && !part.category.contains(categoryFilter, ignoreCase = true)) continue
                        if (!matchesTextTerms(searchable, includeTerms, requireAll = true)) continue
                        if (excludeTerms.isNotEmpty() && matchesTextTerms(searchable, excludeTerms, requireAll = false)) {
                            excludedRowCount++
                            continue
                        }
                        debitMatches += MatchedItem(tx.dateIso, tx.accountType, label, part.category, part.amount, isCredit = false, fromSplit = true)
                    }
                } else {
                    val label = tx.normalizedDescription.ifBlank { tx.description }
                    val searchable = "$label ${tx.description} ${tx.category}"
                    if (categoryFilter == null || tx.category.contains(categoryFilter, ignoreCase = true)) {
                        if (matchesTextTerms(searchable, includeTerms, requireAll = true)) {
                            if (excludeTerms.isNotEmpty() && matchesTextTerms(searchable, excludeTerms, requireAll = false)) {
                                excludedRowCount++
                            } else {
                                debitMatches += MatchedItem(tx.dateIso, tx.accountType, label, tx.category, tx.debit, isCredit = false, fromSplit = false)
                            }
                        }
                    }
                }
            }

            if ((direction == "credit" || direction == "both") && tx.credit > 0.0) {
                val label = tx.normalizedDescription.ifBlank { tx.description }
                val searchable = "$label ${tx.description} ${tx.category}"
                if (categoryFilter == null || tx.category.contains(categoryFilter, ignoreCase = true)) {
                    if (matchesTextTerms(searchable, includeTerms, requireAll = true)) {
                        if (excludeTerms.isNotEmpty() && matchesTextTerms(searchable, excludeTerms, requireAll = false)) {
                            excludedRowCount++
                        } else {
                            creditMatches += MatchedItem(tx.dateIso, tx.accountType, label, tx.category, tx.credit, isCredit = true, fromSplit = false)
                        }
                    }
                }
            }
        }

        val totalDebit = DayBookParserAndHygiene.round2(debitMatches.sumOf { it.amount })
        val totalCredit = DayBookParserAndHygiene.round2(creditMatches.sumOf { it.amount })
        val netFlow = DayBookParserAndHygiene.round2(totalCredit - totalDebit)

        val debitCardDebit = DayBookParserAndHygiene.round2(debitMatches.filter { it.accountType == AccountType.DEBIT }.sumOf { it.amount })
        val creditCardDebit = DayBookParserAndHygiene.round2(debitMatches.filter { it.accountType == AccountType.CREDIT }.sumOf { it.amount })
        val debitCardCredit = DayBookParserAndHygiene.round2(creditMatches.filter { it.accountType == AccountType.DEBIT }.sumOf { it.amount })
        val creditCardCredit = DayBookParserAndHygiene.round2(creditMatches.filter { it.accountType == AccountType.CREDIT }.sumOf { it.amount })

        val primaryPool = when (direction) {
            "credit" -> creditMatches
            "both" -> debitMatches + creditMatches
            else -> debitMatches
        }

        return buildJsonObject {
            put("currency", c)
            put("direction", direction)
            put("account_scope", account)
            put("ledger_earliest_date", earliestLedger ?: "")
            put("ledger_latest_date", latestLedger ?: "")
            if (startDate != null) put("start_date", startDate)
            if (endDate != null) put("end_date", endDate)
            if (categoryFilter != null) put("category_filter", categoryFilter)
            if (includeTerms.isNotEmpty()) put("include_keywords", includeTerms.joinToString(", "))
            if (excludeTerms.isNotEmpty()) {
                put("exclude_keywords", excludeTerms.joinToString(", "))
                put("excluded_matching_entries", excludedRowCount)
                if (excludeTerms.any { it.contains("ssf") }) {
                    put("ssf_sheet_excluded", true)
                }
            }
            if (direction == "debit" || direction == "both") {
                put("total_debit", totalDebit)
                put("total_debit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, totalDebit))
                put("debit_entry_count", debitMatches.size)
                put("debit_card_debit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, debitCardDebit))
                put("credit_card_debit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, creditCardDebit))
            }
            if (direction == "credit" || direction == "both") {
                put("total_credit", totalCredit)
                put("total_credit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, totalCredit))
                put("credit_entry_count", creditMatches.size)
                put("debit_card_credit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, debitCardCredit))
                put("credit_card_credit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, creditCardCredit))
            }
            if (direction == "both") {
                put("net_cash_flow", netFlow)
                put("net_cash_flow_formatted", ExecutiveAnalyticsEngine.formatSignedMoney(c, netFlow))
            }

            if (groupBy != "none") {
                val grouped = when (groupBy) {
                    "category" -> primaryPool.groupBy { it.category }
                    "month" -> primaryPool.groupBy { it.dateIso.take(7) }
                    "account" -> primaryPool.groupBy { if (it.accountType == AccountType.CREDIT) "Credit Card" else "Debit Card" }
                    else -> emptyMap()
                }
                put("grouped_totals", buildJsonArray {
                    grouped.entries
                        .map { (k, items) -> Triple(k, DayBookParserAndHygiene.round2(items.sumOf { it.amount }), items.size) }
                        .sortedByDescending { if (groupBy == "month") 0.0 else it.second }
                        .let { list -> if (groupBy == "month") list.sortedByDescending { it.first } else list }
                        .take(18)
                        .forEach { (key, sum, cnt) ->
                            add(buildJsonObject {
                                put("group", key)
                                put("total", sum)
                                put("total_formatted", ExecutiveAnalyticsEngine.formatMoney(c, sum))
                                put("count", cnt)
                            })
                        }
                })
            }

            if (limitEntries > 0) {
                put("sample_entries", buildJsonArray {
                    primaryPool.sortedByDescending { it.dateIso }.take(limitEntries).forEach { e ->
                        add(buildJsonObject {
                            put("date", e.dateIso)
                            put("account", if (e.accountType == AccountType.CREDIT) "Credit Card" else "Debit Card")
                            put("type", if (e.isCredit) "credit" else "debit")
                            put("description", e.description)
                            put("category", e.category)
                            put("amount", e.amount)
                            put("amount_formatted", ExecutiveAnalyticsEngine.formatMoney(c, e.amount))
                            if (e.fromSplit) put("from_split", true)
                        })
                    }
                })
            }
        }
    }

    private fun runSearchTransactions(args: JsonObject): JsonObject {
        val c = profile.currencySymbol
        val query = args.str("query")?.lowercase(Locale.US)
        val categoryFilter = args.str("category")
        val direction = (args.str("direction") ?: "both").lowercase(Locale.US)
        val account = (args.str("account") ?: "all").lowercase(Locale.US)
        val startDate = args.str("start_date")
        val endDate = args.str("end_date")
        val minAmount = args.doubleVal("min_amount")
        val maxAmount = args.doubleVal("max_amount")
        val excludeTerms = splitKeywords(args.str("exclude_keywords"))
        val sortBy = (args.str("sort_by") ?: "date_desc").lowercase(Locale.US)
        val limit = (args.intVal("limit") ?: 10).coerceIn(1, 20)

        data class RowHit(
            val dateIso: String,
            val account: String,
            val description: String,
            val category: String,
            val debit: Double,
            val credit: Double,
            val primaryAmount: Double
        )

        val hits = mutableListOf<RowHit>()
        for (tx in transactions) {
            if (tx.dateIso.length != 10 || tx.dateIso == "0000-00-00") continue
            if (startDate != null && tx.dateIso < startDate) continue
            if (endDate != null && tx.dateIso > endDate) continue
            if (account == "debit_card" && tx.accountType != AccountType.DEBIT) continue
            if (account == "credit_card" && tx.accountType != AccountType.CREDIT) continue
            if (direction == "debit" && tx.debit <= 0.0) continue
            if (direction == "credit" && tx.credit <= 0.0) continue

            val label = tx.normalizedDescription.ifBlank { tx.description }
            val splitDesc = if (tx.hasSplits) tx.splits.joinToString(" ") { "${it.label} ${it.category}" } else ""
            val searchable = "$label ${tx.description} ${tx.category} $splitDesc".lowercase(Locale.US)

            if (query != null && !searchable.contains(query)) continue
            if (categoryFilter != null && !tx.category.contains(categoryFilter, ignoreCase = true) && !splitDesc.contains(categoryFilter, ignoreCase = true)) continue
            if (excludeTerms.isNotEmpty() && matchesTextTerms(searchable, excludeTerms, requireAll = false)) continue

            val primaryAmt = when (direction) {
                "debit" -> tx.debit
                "credit" -> tx.credit
                else -> maxOf(tx.debit, tx.credit)
            }
            if (minAmount != null && primaryAmt < minAmount) continue
            if (maxAmount != null && primaryAmt > maxAmount) continue

            hits += RowHit(
                dateIso = tx.dateIso,
                account = if (tx.accountType == AccountType.CREDIT) "Credit Card" else "Debit Card",
                description = label,
                category = tx.category,
                debit = tx.debit,
                credit = tx.credit,
                primaryAmount = primaryAmt
            )
        }

        val sorted = when (sortBy) {
            "date_asc" -> hits.sortedBy { it.dateIso }
            "amount_desc" -> hits.sortedByDescending { it.primaryAmount }
            else -> hits.sortedByDescending { it.dateIso }
        }
        val totalMatchedAmount = DayBookParserAndHygiene.round2(hits.sumOf { it.primaryAmount })

        return buildJsonObject {
            put("currency", c)
            put("total_matches", hits.size)
            put("total_matched_amount", totalMatchedAmount)
            put("total_matched_amount_formatted", ExecutiveAnalyticsEngine.formatMoney(c, totalMatchedAmount))
            put("entries", buildJsonArray {
                sorted.take(limit).forEach { h ->
                    add(buildJsonObject {
                        put("date", h.dateIso)
                        put("account", h.account)
                        put("description", h.description)
                        put("category", h.category)
                        if (h.debit > 0.0) put("debit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, h.debit))
                        if (h.credit > 0.0) put("credit_formatted", ExecutiveAnalyticsEngine.formatMoney(c, h.credit))
                    })
                }
            })
        }
    }

    private fun runGetBalanceSheet(args: JsonObject): JsonObject {
        val c = profile.currencySymbol
        val includeSsf = args.boolVal("include_ssf", default = true)
        return buildJsonObject {
            put("currency", c)
            put("as_of_date", today.format(DateTimeFormatter.ISO_LOCAL_DATE))
            put("liquid_debit_balance", snapshot.debitBalance)
            put("liquid_debit_balance_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.debitBalance))
            put("credit_card_balance", snapshot.creditCardBalance)
            put("credit_card_balance_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.creditCardBalance))
            put("investable_surplus", snapshot.investableSurplus)
            put("investable_surplus_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.investableSurplus))
            put("active_month", snapshot.currentMonthKey)
            put("active_month_income_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.currentMonthIncome))
            put("active_month_expense_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.currentMonthExpense))
            put("monthly_budget_formatted", ExecutiveAnalyticsEngine.formatMoney(c, profile.monthlySpendBudget))
            put("budget_used_percent", snapshot.budgetUsedPercent)
            put("today_spend_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.todaySpend))
            put("yesterday_spend_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.yesterdaySpend))
            put("daily_cap_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.dailyBudgetAllowance))
            put("avg_daily_spend_7d_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.avgDailySpend7d))
            put("daily_burn_rate_30d_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.dailyBurnRate30d))
            put("tobacco_alcohol_7d_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.tobaccoAlcohol7d))
            put("tobacco_alcohol_30d_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.tobaccoAlcohol30d))
            put("balance_anomalies_count", snapshot.hygieneReport.balanceAnomalies.size)
            put("balance_anomalies", buildJsonArray {
                snapshot.hygieneReport.balanceAnomalies.asReversed().forEach { anomaly ->
                    add(buildJsonObject {
                        put("date", anomaly.dateIso)
                        put("description", anomaly.description)
                        put("expected_balance", anomaly.expectedBalance)
                        put("expected_balance_formatted", ExecutiveAnalyticsEngine.formatMoney(c, anomaly.expectedBalance))
                        put("actual_balance", anomaly.actualBalance)
                        put("actual_balance_formatted", ExecutiveAnalyticsEngine.formatMoney(c, anomaly.actualBalance))
                        put("difference", anomaly.difference)
                        put("difference_formatted", ExecutiveAnalyticsEngine.formatSignedMoney(c, anomaly.difference))
                        put("likely_missing", if (anomaly.difference < 0.0) "debit" else "credit")
                    })
                }
            })
            put("uncategorized_recent_count", snapshot.uncategorizedRecentCount)
            if (includeSsf && snapshot.ssfSummary.refundableAmount > 0.0) {
                val ssf = snapshot.ssfSummary
                put("ssf_refundable_savings_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.refundableAmount))
                put("ssf_loan_total_due_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.totalDueAmount))
                put("ssf_net_equity_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.netEquity))
                put("combined_net_worth_estimate_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.netWorthEstimate))
            }
        }
    }

    private fun runGetSsfPayoffPlan(args: JsonObject): JsonObject {
        val c = profile.currencySymbol
        val ssf = snapshot.ssfSummary
        val plan = snapshot.ssfPayoffPlan
        if (plan == null || ssf.totalDueAmount <= 0.0) {
            return buildJsonObject {
                put("status", "No active SSF Special Loan balance found in synced Day Book.")
                put("ssf_refundable_savings_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.refundableAmount))
            }
        }

        val targetMonths = args.intVal("target_months")
        val monthlyPayment = args.doubleVal("monthly_payment")
        val lumpSum = args.doubleVal("lump_sum")

        val custom = if (targetMonths != null || monthlyPayment != null || lumpSum != null) {
            val capacity = (snapshot.last30DaysIncome - snapshot.last30DaysExpense).coerceAtLeast(0.0)
            val req = SsfLoanPayoffPlanner.CustomQueryRequest(
                requestedMonths = targetMonths?.coerceIn(1, SsfLoanPayoffPlanner.MAX_TARGET_MONTHS),
                requestedMonthlyPayment = monthlyPayment?.takeIf { it > 0.0 },
                requestedLumpSum = lumpSum?.takeIf { it > 0.0 }
            )
            SsfLoanPayoffPlanner.evaluateCustomRequest(plan, req, c, capacity, today)
        } else null

        return buildJsonObject {
            put("currency", c)
            put("due_principal_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.duePrincipal))
            put("accrued_interest_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.accountInterest))
            put("total_due_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.totalDueAmount))
            put("ssf_net_equity_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ssf.netEquity))
            put("annual_loan_rate_pct", plan.annualLoanRatePct)
            put("annual_savings_return_pct", plan.annualSavingsReturnPct)
            put("daily_interest_formatted", ExecutiveAnalyticsEngine.formatMoney(c, plan.dailyInterestNow))
            put("next_ashad_end_iso", plan.nextAshadEndIso)
            put("days_to_ashad_end", plan.daysToAshadEnd)
            put("projected_interest_by_ashad_formatted", ExecutiveAnalyticsEngine.formatMoney(c, plan.projectedInterestByAshadEnd))
            put("benchmarks", buildJsonArray {
                plan.scenarios.forEach { sc ->
                    add(buildJsonObject {
                        put("label", sc.label)
                        put("months", sc.months)
                        put("monthly_payment_formatted", ExecutiveAnalyticsEngine.formatMoney(c, sc.monthlyPayment))
                        put("payoff_date", sc.payoffDateLabel)
                        put("total_future_interest_formatted", ExecutiveAnalyticsEngine.formatMoney(c, sc.totalFutureInterest))
                        put("affordability", sc.affordabilityLabel)
                    })
                }
            })
            if (custom != null) {
                put("custom_plan", buildJsonObject {
                    put("title", custom.title)
                    put("duration", custom.durationLabel)
                    put("monthly_payment_formatted", ExecutiveAnalyticsEngine.formatMoney(c, custom.monthlyPayment))
                    put("payoff_date", custom.payoffDateLabel)
                    put("total_future_interest_formatted", ExecutiveAnalyticsEngine.formatMoney(c, custom.totalFutureInterest))
                    put("total_cash_outlay_formatted", ExecutiveAnalyticsEngine.formatMoney(c, custom.totalCashOutlay))
                    put("covers_monthly_interest", custom.coversMonthlyInterest)
                    put("ashad_payment_months", custom.ashadPaymentMonths)
                    put("projected_ashad_interest_formatted", ExecutiveAnalyticsEngine.formatMoney(c, custom.projectedAshadInterest))
                    put("covers_ashad_interest", custom.annualPaymentCoversAshadInterest)
                    put("affordability", custom.affordabilityLabel)
                    put("note", custom.note)
                })
            }
        }
    }

    private fun runGetHealthAndSchedule(args: JsonObject): JsonObject {
        val includeEmails = args.boolVal("include_emails", default = true)
        val unreadOnly = args.boolVal("unread_only", default = false)
        val dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        val zone = ZoneId.systemDefault()

        return buildJsonObject {
            put("today_steps", snapshot.todaySteps)
            put("daily_step_goal", profile.dailyStepGoal)
            put("distance_km", snapshot.todayMetrics.distanceKm)
            put("calories_kcal", snapshot.todayMetrics.caloriesKcal)
            put("avg_steps_7d", snapshot.avgSteps7d)
            put("step_streak_days", snapshot.stepStreakDays)
            val v = snapshot.healthVitals
            if (v.hasAnyWatchData) {
                put("sleep_last_night", ExecutiveAnalyticsEngine.formatDurationHoursMins(v.lastNightSleepMinutes))
                v.restingHeartRateBpm?.let { put("resting_hr_bpm", it) }
                v.latestHeartRateBpm?.let { put("latest_hr_bpm", it) }
                v.latestSpo2Percent?.let { put("spo2_percent", it) }
                put("workouts_this_week", v.workoutsThisWeek)
                put("workout_minutes_this_week", v.workoutMinutesThisWeek)
            }
            put("today_events", buildJsonArray {
                snapshot.todayEvents.take(8).forEach { ev ->
                    add(buildJsonObject {
                        put("title", ev.title)
                        put("start", Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(dtFmt))
                        if (ev.location.isNotBlank()) put("location", ev.location)
                    })
                }
            })
            put("pending_tasks", buildJsonArray {
                snapshot.pendingTasks.take(10).forEach { t ->
                    add(buildJsonObject {
                        put("title", t.title)
                        put("priority", t.priority.label)
                        put("category", t.category.label)
                        t.dueAtMillis?.let { put("due", Instant.ofEpochMilli(it).atZone(zone).format(dtFmt)) }
                    })
                }
            })
            if (includeEmails) {
                if (isCloudRequest && !profile.allowCloudReadEmail) {
                    put("emails_privacy_blocked", true)
                    put("emails_privacy_note", "Email reading for Cloud AI is disabled in Secretary Setup.")
                } else {
                    put("unread_emails_count", snapshot.unreadEmailsCount)
                    put("urgent_emails_count", snapshot.urgentEmailsCount)
                    val emailPool = if (unreadOnly) snapshot.recentEmails.filter { !it.isRead } else snapshot.recentEmails
                    put("recent_emails", buildJsonArray {
                        emailPool.take(10).forEach { m ->
                            add(buildJsonObject {
                                put("sender", m.sender)
                                put("subject", m.subject)
                                put("tag", m.tag.label)
                                put("unread", !m.isRead)
                                put("urgent", m.isUrgent)
                                put("source", m.appLabel)
                                put("received", Instant.ofEpochMilli(m.receivedAtMillis).atZone(zone).format(dtFmt))
                                if (m.snippet.isNotBlank()) put("snippet", m.snippet.take(220))
                            })
                        }
                    })
                }
            }
        }
    }

    private fun runGetNepalMarketRadar(): JsonObject {
        val c = profile.currencySymbol
        val mkt = snapshot.marketSnapshot
        return buildJsonObject {
            put("currency", c)
            put("investable_surplus_formatted", ExecutiveAnalyticsEngine.formatMoney(c, snapshot.investableSurplus))
            put("market_as_of", mkt.marketAsOfLabel)
            put("open_ipos", buildJsonArray {
                mkt.openIpos.take(5).forEach { ipo ->
                    add(buildJsonObject {
                        put("company", ipo.companyName)
                        put("symbol", ipo.stockSymbol)
                        put("share_type", ipo.shareType)
                        put("general_public", ipo.isGeneralPublic)
                        put("min_investment_formatted", ExecutiveAnalyticsEngine.formatMoney(c, ipo.minInvestmentNpr))
                        put("closing_date", ipo.closingDateAd)
                        if (ipo.rating.isNotBlank()) put("rating", ipo.rating)
                    })
                }
            })
            put("upcoming_ipos", buildJsonArray {
                mkt.upcomingIpos.take(5).forEach { ipo ->
                    add(buildJsonObject {
                        put("company", ipo.companyName)
                        put("symbol", ipo.stockSymbol)
                        put("opening_date", ipo.openingDateAd)
                        put("closing_date", ipo.closingDateAd)
                    })
                }
            })
            put("promising_nepse_stocks", buildJsonArray {
                mkt.promisingStocks.take(6).forEach { st ->
                    add(buildJsonObject {
                        put("symbol", st.symbol)
                        put("company", st.companyName)
                        put("ltp_formatted", ExecutiveAnalyticsEngine.formatMoney(c, st.ltp))
                        put("percent_change", st.percentChange)
                        put("signal_tag", st.signalTag)
                    })
                }
            })
        }
    }

    private fun runReadOnlySqlTool(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Direct SQL execution is not available in this context.") }
        val sql = args.str("sql")
            ?: return buildJsonObject { put("error", "Parameter 'sql' is required.") }
        if (isCloudRequest && !profile.allowCloudReadEmail && sql.contains("email_alerts", ignoreCase = true)) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("error", "Email queries by Cloud AI are disabled in Secretary Setup.")
            }
        }
        if (isCloudRequest && !profile.allowCloudReadWhatsApp && sql.contains("whatsapp_messages", ignoreCase = true)) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("error", "WhatsApp queries by Cloud AI are disabled in Secretary Setup.")
            }
        }
        if (isCloudRequest && !profile.allowCloudReadDigitalHabits &&
            (sql.contains("app_usage_daily", ignoreCase = true) || sql.contains("digital_activity_items", ignoreCase = true))
        ) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("error", "Digital habits & browsing queries by Cloud AI are disabled in Secretary Setup.")
            }
        }
        if (isCloudRequest && !profile.allowCloudReadMusic && sql.contains("music_listening_history", ignoreCase = true)) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("error", "OnePlus Music history queries by Cloud AI are disabled in Settings.")
            }
        }
        val maxRows = (args.intVal("max_rows") ?: 30).coerceIn(1, 50)
        return delegate.runReadOnlySql(sql, maxRows).fold(
            onSuccess = { table ->
                buildJsonObject {
                    put("ok", true)
                    put("row_count", table.rows.size)
                    put("truncated", table.truncated)
                    put("columns", buildJsonArray { table.columns.forEach { add(JsonPrimitive(it)) } })
                    put("rows", buildJsonArray {
                        table.rows.forEach { row ->
                            add(buildJsonObject {
                                table.columns.forEachIndexed { idx, col ->
                                    put(col, row.getOrElse(idx) { "" })
                                }
                            })
                        }
                    })
                }
            },
            onFailure = { err ->
                buildJsonObject {
                    put("ok", false)
                    put("error", err.localizedMessage ?: "SQL query rejected or failed.")
                }
            }
        )
    }

    private fun runCreateTaskReminder(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Task creation is unavailable in this context.") }
        val title = args.str("title")
            ?: return buildJsonObject { put("error", "Parameter 'title' is required.") }
        val dueDateTime = args.str("due_datetime")
        val priority = args.str("priority") ?: "HIGH"
        val category = args.str("category") ?: "WORK"
        val notes = args.str("notes").orEmpty()
        val recurrence = args.str("recurrence") ?: "NONE"
        return delegate.createTaskReminder(title, dueDateTime, priority, category, notes, recurrence).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Could not create task.") } }
        )
    }

    private fun runCompleteTask(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Task completion is unavailable in this context.") }
        val target = args.str("task_title_or_id")
            ?: return buildJsonObject { put("error", "Parameter 'task_title_or_id' is required.") }
        return delegate.completeTask(target).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Could not complete task.") } }
        )
    }

    private fun runLogTransaction(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Logging transactions is unavailable in this context.") }
        val description = args.str("description")
            ?: return buildJsonObject { put("error", "Parameter 'description' is required.") }
        val amount = args.doubleVal("amount")
            ?: return buildJsonObject { put("error", "Parameter 'amount' must be a positive number.") }
        if (!amount.isFinite() || amount <= 0.0) {
            return buildJsonObject { put("error", "Parameter 'amount' must be greater than zero.") }
        }
        val type = (args.str("type") ?: "debit").lowercase(Locale.US)
        val isDebit = type != "credit"
        val category = args.str("category")
            ?: DayBookParserAndHygiene.inferCategory(description, if (isDebit) amount else 0.0, if (isDebit) 0.0 else amount)
        val syncRemote = args.boolVal("sync_to_google_sheet", default = profile.appsScriptUrl.isNotBlank())
        return delegate.logTransaction(description, amount, isDebit, category, syncRemote).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Could not log transaction.") } }
        )
    }

    private fun runLogManualSteps(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Step logging is unavailable in this context.") }
        val steps = args.intVal("steps")?.toLong()
            ?: return buildJsonObject { put("error", "Parameter 'steps' must be a non-negative integer.") }
        if (steps < 0L || steps > 200_000L) {
            return buildJsonObject { put("error", "Steps must be between 0 and 200,000.") }
        }
        return delegate.logManualSteps(steps).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Could not log steps.") } }
        )
    }

    private fun runRememberPreference(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Executive memory is unavailable in this context.") }
        val note = args.str("note")
            ?: return buildJsonObject { put("error", "Parameter 'note' is required.") }
        val replaceAll = args.boolVal("replace_all", default = false)
        return delegate.saveExecutiveNote(note, replaceAll).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Could not save note.") } }
        )
    }

    private fun runSyncDayBookNow(): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Live Day Book sync is unavailable in this context.") }
        return delegate.syncDayBookNow().fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Day Book sync failed.") } }
        )
    }

    private fun runGetWorkProjects(args: JsonObject): JsonObject {
        val c = profile.currencySymbol
        val statusFilter = (args.str("status") ?: "all").lowercase(Locale.US)
        val query = args.str("query")?.lowercase(Locale.US)
        val sortBy = (args.str("sort_by") ?: "due_date").lowercase(Locale.US)
        val wp = snapshot.workPortfolio

        val filtered = workProjects.filter { p ->
            val okStatus = when (statusFilter) {
                "active", "in_progress" -> p.status == WorkProjectStatus.ACTIVE
                "upcoming", "planned" -> p.status == WorkProjectStatus.UPCOMING
                "on_hold", "hold" -> p.status == WorkProjectStatus.ON_HOLD
                "completed", "done" -> p.status == WorkProjectStatus.COMPLETED
                else -> true
            }
            val okQuery = query == null ||
                p.name.contains(query, ignoreCase = true) ||
                p.clientOrOrg.contains(query, ignoreCase = true) ||
                p.category.contains(query, ignoreCase = true) ||
                p.pendingItems.contains(query, ignoreCase = true) ||
                p.notes.contains(query, ignoreCase = true)
            okStatus && okQuery
        }.let { list ->
            when (sortBy) {
                "profit" -> list.sortedByDescending { it.netProfit }
                "margin" -> list.sortedByDescending { it.marginPercent }
                "completion" -> list.sortedByDescending { it.completionPercent }
                else -> list.sortedBy { if (it.dueDateIso.isBlank()) "9999-12-31" else it.dueDateIso }
            }
        }

        return buildJsonObject {
            put("currency", c)
            put("total_projects", wp.totalProjects)
            put("active_count", wp.activeCount)
            put("upcoming_count", wp.upcomingCount)
            put("completed_count", wp.completedCount)
            put("on_hold_count", wp.onHoldCount)
            put("total_pending_items", wp.totalPendingItems)
            put("overdue_projects_count", wp.overdueProjectsCount)
            put("avg_active_completion_pct", wp.avgActiveCompletionPct)
            put("total_revenue", wp.totalRevenue)
            put("total_revenue_formatted", ExecutiveAnalyticsEngine.formatMoney(c, wp.totalRevenue))
            put("total_cost", wp.totalCost)
            put("total_cost_formatted", ExecutiveAnalyticsEngine.formatMoney(c, wp.totalCost))
            put("total_profit", wp.totalProfit)
            put("total_profit_formatted", ExecutiveAnalyticsEngine.formatSignedMoney(c, wp.totalProfit))
            put("overall_margin_pct", wp.overallMarginPct)
            put("matched_count", filtered.size)
            put("projects", buildJsonArray {
                filtered.take(25).forEach { p ->
                    add(buildJsonObject {
                        put("id", p.id)
                        put("name", p.name)
                        put("client", p.clientOrOrg)
                        put("category", p.category)
                        put("status", p.status.label)
                        put("completion_pct", p.completionPercent)
                        put("pending_count", p.pendingCount)
                        put("pending_items", buildJsonArray { p.pendingItemsList.forEach { add(JsonPrimitive(it)) } })
                        put("revenue", p.estimatedRevenue)
                        put("revenue_formatted", ExecutiveAnalyticsEngine.formatMoney(c, p.estimatedRevenue))
                        put("direct_cost", p.directCost)
                        put("direct_cost_formatted", ExecutiveAnalyticsEngine.formatMoney(c, p.directCost))
                        put("net_profit", p.netProfit)
                        put("net_profit_formatted", ExecutiveAnalyticsEngine.formatSignedMoney(c, p.netProfit))
                        put("margin_pct", p.marginPercent)
                        put("due_date", p.dueDateIso)
                        if (p.notes.isNotBlank()) put("notes", p.notes.take(240))
                    })
                }
            })
        }
    }

    private fun runSearchWorkDocuments(args: JsonObject): JsonObject {
        val query = args.str("query")?.lowercase(Locale.US)
        val docType = (args.str("type") ?: "all").lowercase(Locale.US)
        val limit = (args.intVal("limit") ?: 10).coerceIn(1, 25)

        val matched = workDocuments.filter { d ->
            val okType = when (docType) {
                "google_doc", "doc", "docs" -> d.mimeType == "google_doc"
                "google_sheet", "sheet", "sheets" -> d.mimeType == "google_sheet"
                else -> true
            }
            val okQuery = query == null ||
                d.title.contains(query, ignoreCase = true) ||
                d.snippet.contains(query, ignoreCase = true) ||
                d.folderName.contains(query, ignoreCase = true) ||
                d.linkedProjectName.contains(query, ignoreCase = true)
            okType && okQuery
        }.take(limit)

        return buildJsonObject {
            put("total_synced_documents", workDocuments.size)
            put("matched_count", matched.size)
            put("last_sync", snapshot.workPortfolio.lastWorkspaceSyncLabel)
            put("documents", buildJsonArray {
                matched.forEach { d ->
                    add(buildJsonObject {
                        put("title", d.title)
                        put("type", d.mimeType)
                        put("folder", d.folderName)
                        put("last_modified", d.lastModifiedIso)
                        if (d.linkedProjectName.isNotBlank()) put("linked_project", d.linkedProjectName)
                        put("snippet", d.snippet.take(600))
                    })
                }
            })
        }
    }

    private fun runSearchWhatsAppChats(args: JsonObject): JsonObject {
        if (isCloudRequest && !profile.allowCloudReadWhatsApp) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("privacy_note", "WhatsApp chat access for Cloud AI is disabled in Secretary Setup. Enable 'Allow Cloud AI to read WhatsApp' or use local Gemma.")
            }
        }
        val query = args.str("query")?.lowercase(Locale.US)
        val chatFilter = args.str("chat_name")?.lowercase(Locale.US)
        val unreadOnly = args.boolVal("unread_only", default = false)
        val limit = (args.intVal("limit") ?: 15).coerceIn(1, 30)

        val dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        val zone = ZoneId.systemDefault()

        val matched = whatsappMessages
            .sortedByDescending { it.timestampMillis }
            .filter { m ->
                val okUnread = !unreadOnly || !m.isRead
                val okChat = chatFilter == null ||
                    m.chatTitle.contains(chatFilter, ignoreCase = true) ||
                    m.sender.contains(chatFilter, ignoreCase = true)
                val okQuery = query == null ||
                    m.messageText.contains(query, ignoreCase = true) ||
                    m.chatTitle.contains(query, ignoreCase = true) ||
                    m.sender.contains(query, ignoreCase = true)
                okUnread && okChat && okQuery
            }
            .take(limit)

        return buildJsonObject {
            put("total_stored_messages", whatsappMessages.size)
            put("active_chats_count", snapshot.activeWhatsAppChatsCount)
            put("unread_count", snapshot.unreadWhatsAppCount)
            put("matched_count", matched.size)
            put("messages", buildJsonArray {
                matched.forEach { m ->
                    add(buildJsonObject {
                        put("chat", m.chatTitle)
                        put("sender", m.sender)
                        put("is_group", m.isGroup)
                        put("source", m.source)
                        put("unread", !m.isRead)
                        put("time", Instant.ofEpochMilli(m.timestampMillis).atZone(zone).format(dtFmt))
                        put("text", m.messageText.take(360))
                    })
                }
            })
        }
    }

    private fun runGetDigitalHabits(args: JsonObject): JsonObject {
        if (isCloudRequest && !profile.allowCloudReadDigitalHabits) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("privacy_note", "Digital habits & browsing access for Cloud AI is disabled in Secretary Setup. Enable 'Allow Cloud AI to read Digital Habits' or use local Gemma.")
            }
        }
        val query = args.str("query")?.lowercase(Locale.US)
        val sourceFilter = (args.str("source") ?: "all").lowercase(Locale.US)
        val limit = (args.intVal("limit") ?: 12).coerceIn(1, 25)
        val dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        val zone = ZoneId.systemDefault()

        val dh = snapshot.digitalHabits
        val pool = if (digitalActivityItems.isNotEmpty()) digitalActivityItems else dh.recentActivityItems
        val matchedItems = pool
            .sortedByDescending { it.timestampMillis }
            .filter { item ->
                val okSource = when (sourceFilter) {
                    "chrome", "browser" -> item.source == "CHROME_HISTORY"
                    "youtube", "yt" -> item.source == "YOUTUBE_HISTORY"
                    "shared", "saved" -> item.source == "SHARED_LINK"
                    else -> true
                }
                val okQuery = query == null ||
                    item.title.contains(query, ignoreCase = true) ||
                    item.domainOrChannel.contains(query, ignoreCase = true) ||
                    item.topicTag.contains(query, ignoreCase = true) ||
                    item.url.contains(query, ignoreCase = true)
                okSource && okQuery
            }
            .take(limit)

        return buildJsonObject {
            put("has_usage_permission", dh.hasUsagePermission)
            put("last_sync", dh.lastHabitsSyncLabel)
            put("focus_score_pct", dh.focusScorePct)
            put("daily_social_limit_minutes", profile.dailySocialLimitMinutes)
            put("today_total_minutes", dh.todayTotalMinutes)
            put("today_social_minutes", dh.todaySocialMinutes)
            put("today_work_minutes", dh.todayWorkMinutes)
            put("today_browsing_minutes", dh.todayBrowsingMinutes)
            put("today_communication_minutes", dh.todayCommunicationMinutes)
            put("today_late_night_minutes", dh.todayLateNightMinutes)
            put("avg_daily_social_minutes_7d", dh.avgDailySocialMinutes7d)
            put("avg_daily_work_minutes_7d", dh.avgDailyWorkMinutes7d)
            put("total_late_night_minutes_7d", dh.totalLateNightMinutes7d)
            put("tracked_usage_records_count", appUsageRecords.size)
            put("top_apps_today", buildJsonArray {
                dh.topAppsToday.take(8).forEach { app ->
                    add(buildJsonObject {
                        put("app", app.appLabel)
                        put("category", app.category.label)
                        put("minutes", app.totalMinutes)
                        put("launches", app.launchCount)
                        put("late_night_minutes", app.lateNightMinutes)
                    })
                }
            })
            put("top_apps_7d", buildJsonArray {
                dh.topApps7d.take(10).forEach { app ->
                    add(buildJsonObject {
                        put("app", app.appLabel)
                        put("category", app.category.label)
                        put("minutes", app.totalMinutes)
                        put("launches", app.launchCount)
                        put("late_night_minutes", app.lateNightMinutes)
                    })
                }
            })
            put("top_domains_and_channels", buildJsonArray {
                dh.topDomainsOrChannels.take(8).forEach { d ->
                    add(buildJsonObject {
                        put("label", d.label)
                        put("count", d.count)
                        if (d.source.isNotBlank()) put("source", d.source)
                    })
                }
            })
            put("top_topics", buildJsonArray {
                dh.topTopics.take(6).forEach { t ->
                    add(buildJsonObject {
                        put("topic", t.label)
                        put("count", t.count)
                    })
                }
            })
            put("total_stored_activity_items", pool.size)
            put("matched_activity_items", buildJsonArray {
                matchedItems.forEach { item ->
                    add(buildJsonObject {
                        put("source", item.source)
                        put("title", item.title)
                        put("domain_or_channel", item.domainOrChannel)
                        put("topic", item.topicTag)
                        put("time", Instant.ofEpochMilli(item.timestampMillis).atZone(zone).format(dtFmt))
                        if (item.url.isNotBlank()) put("url", item.url)
                    })
                }
            })
        }
    }

    private fun runGetChiefOfStaffBrief(): JsonObject {
        val allowEmailInCloud = !isCloudRequest || profile.allowCloudReadEmail
        val allowWhatsAppInCloud = !isCloudRequest || profile.allowCloudReadWhatsApp
        val allowHabitsInCloud = !isCloudRequest || profile.allowCloudReadDigitalHabits

        val visibleSuggestions = snapshot.proactiveSuggestions.filter { s ->
            when (s.sourceDomain) {
                "EMAIL" -> allowEmailInCloud
                "WHATSAPP" -> allowWhatsAppInCloud
                "HABITS" -> allowHabitsInCloud
                else -> true
            }
        }
        val wp = snapshot.weeklyExecutiveProfile
        val filteredWorkPatterns = wp.workPatterns.filterNot { line ->
            !allowEmailInCloud && !allowWhatsAppInCloud && line.startsWith("Comms load:", ignoreCase = true)
        }
        val filteredRules = wp.recommendedFocusRules.filterNot { line ->
            !allowHabitsInCloud && (line.contains("social", ignoreCase = true) || line.contains("scroll", ignoreCase = true))
        }
        val safeHeadline = if (!allowHabitsInCloud && wp.headline.contains("focus score", ignoreCase = true)) {
            "Weekly executive profile active (digital habits hidden by Cloud AI privacy setting)."
        } else {
            wp.headline
        }
        return buildJsonObject {
            put("week_label", wp.weekLabel)
            put("weekly_headline", safeHeadline)
            put("top_active_work_themes", buildJsonArray { wp.topActiveWorkThemes.forEach { add(JsonPrimitive(it)) } })
            put("work_patterns", buildJsonArray { filteredWorkPatterns.forEach { add(JsonPrimitive(it)) } })
            put("financial_patterns", buildJsonArray { wp.financialPatterns.forEach { add(JsonPrimitive(it)) } })
            if (allowHabitsInCloud) {
                put("personal_habit_patterns", buildJsonArray { wp.personalHabitPatterns.forEach { add(JsonPrimitive(it)) } })
            } else {
                put("habits_privacy_blocked", true)
            }
            put("recommended_focus_rules", buildJsonArray { filteredRules.forEach { add(JsonPrimitive(it)) } })
            put("proactive_suggestions", buildJsonArray {
                visibleSuggestions.forEach { s ->
                    add(buildJsonObject {
                        put("id", s.id)
                        put("type", s.type.label)
                        put("source", s.sourceLabel)
                        put("title", s.title)
                        put("detail", s.detail)
                        put("recommended_action", s.primaryActionLabel)
                        if (s.proposedProjectName.isNotBlank()) put("proposed_project_name", s.proposedProjectName)
                        if (s.proposedTaskTitle.isNotBlank()) put("proposed_task_title", s.proposedTaskTitle)
                    })
                }
            })
        }
    }

    private fun runGetMusicPreferences(args: JsonObject): JsonObject {
        if (isCloudRequest && !profile.allowCloudReadMusic) {
            return buildJsonObject {
                put("privacy_blocked", true)
                put("privacy_note", "OnePlus Music preference access for Cloud AI is disabled in Settings. Enable 'Allow Cloud AI to read Music' or use local Gemma.")
            }
        }
        val limit = (args.intVal("limit") ?: 10).coerceIn(1, 20)
        val mt = snapshot.musicTaste
        val dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        val zone = ZoneId.systemDefault()

        return buildJsonObject {
            put("oneplus_music_installed", mt.isOnePlusMusicInstalled)
            put("connected_package", mt.connectedPackage)
            put("last_sync", mt.lastMusicSyncLabel)
            put("taste_headline", mt.tasteHeadline)
            if (mt.nowPlayingTitle.isNotBlank()) {
                put("now_playing", "${mt.nowPlayingTitle} — ${mt.nowPlayingArtist}")
                put("is_currently_playing", mt.isNowPlaying)
            }
            put("total_tracked_plays", mt.totalTrackedPlays)
            put("total_listen_minutes", mt.totalListenMinutes)
            put("favorites_count", mt.favoritesCount)
            put("library_size", mt.librarySize)
            if (mt.peakListeningWindow.isNotBlank()) put("peak_listening_window", mt.peakListeningWindow)
            if (mt.preferredEra.isNotBlank()) put("preferred_era", mt.preferredEra)
            put("skip_rate_pct", mt.skipRatePct)
            put("mood_traits", buildJsonArray { mt.moodTraits.forEach { add(JsonPrimitive(it)) } })
            put("top_artists", buildJsonArray {
                mt.topArtists.take(limit).forEach { a ->
                    add(buildJsonObject {
                        put("artist", a.label)
                        put("plays_or_likes", a.count)
                        if (a.minutes > 0) put("minutes", a.minutes)
                    })
                }
            })
            put("top_genres", buildJsonArray {
                mt.topGenres.take(limit).forEach { g ->
                    add(buildJsonObject {
                        put("genre", g.label)
                        put("count", g.count)
                    })
                }
            })
            put("top_songs", buildJsonArray {
                mt.topSongs.take(limit).forEach { s ->
                    add(buildJsonObject {
                        put("title", s.label)
                        put("artist", s.detail)
                        put("count", s.count)
                    })
                }
            })
            put("favorite_songs", buildJsonArray {
                mt.favoriteSongs.take(limit).forEach { f ->
                    add(buildJsonObject {
                        put("title", f.title)
                        put("artist", f.artist)
                        if (f.genre.isNotBlank()) put("genre", f.genre)
                    })
                }
            })
            put("recent_plays", buildJsonArray {
                mt.recentPlays.take(limit).forEach { r ->
                    add(buildJsonObject {
                        put("title", r.title)
                        put("artist", r.artist)
                        if (r.genre.isNotBlank()) put("genre", r.genre)
                        put("outcome", r.outcome)
                        put("time_window", r.timeBucket)
                        put("played_at", Instant.ofEpochMilli(r.playedAtMillis).atZone(zone).format(dtFmt))
                    })
                }
            })
        }
    }

    private fun runControlOnePlusMusic(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "OnePlus Music playback control is unavailable in this context.") }
        val action = args.str("action")
            ?: return buildJsonObject { put("error", "Parameter 'action' is required (play, pause, next, previous, toggle_favorite, set_sleep_timer, play_match).") }
        val query = args.str("query")
        val sleepMinutes = args.intVal("sleep_minutes")
        return delegate.controlOnePlusMusic(action, query, sleepMinutes).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Failed to control OnePlus Music.") } }
        )
    }

    private fun runUpsertWorkProject(args: JsonObject): JsonObject {
        val delegate = actionDelegate
            ?: return buildJsonObject { put("error", "Work project updates are unavailable in this context.") }
        val name = args.str("name")
            ?: return buildJsonObject { put("error", "Parameter 'name' is required.") }
        val status = args.str("status")?.let { WorkWorkspaceSyncClient.parseProjectStatus(it) }
        val pct = args.intVal("completion_pct")?.coerceIn(0, 100)
        return delegate.upsertWorkProject(
            name = name,
            clientOrOrg = args.str("client"),
            category = args.str("category"),
            status = status,
            completionPercent = pct,
            pendingItems = args.str("pending_items"),
            estimatedRevenue = args.doubleVal("revenue")?.coerceAtLeast(0.0),
            directCost = args.doubleVal("direct_cost")?.coerceAtLeast(0.0),
            dueDateIso = args.str("due_date"),
            notes = args.str("notes")
        ).fold(
            onSuccess = { msg -> buildJsonObject { put("ok", true); put("message", msg) } },
            onFailure = { err -> buildJsonObject { put("ok", false); put("error", err.localizedMessage ?: "Failed to update project.") } }
        )
    }

    companion object {
        const val TOOL_QUERY_LEDGER_TOTALS = "query_ledger_totals"
        const val TOOL_SEARCH_TRANSACTIONS = "search_transactions"
        const val TOOL_RUN_SQL_QUERY = "run_sql_query"
        const val TOOL_GET_BALANCE_SHEET = "get_balance_sheet"
        const val TOOL_GET_SSF_PAYOFF_PLAN = "get_ssf_payoff_plan"
        const val TOOL_GET_HEALTH_AND_SCHEDULE = "get_health_and_schedule"
        const val TOOL_GET_NEPAL_MARKET_RADAR = "get_nepal_market_radar"
        const val TOOL_GET_WORK_PROJECTS = "get_work_projects"
        const val TOOL_SEARCH_WORK_DOCUMENTS = "search_work_documents"
        const val TOOL_SEARCH_WHATSAPP_CHATS = "search_whatsapp_chats"
        const val TOOL_GET_DIGITAL_HABITS = "get_digital_habits"
        const val TOOL_GET_CHIEF_OF_STAFF_BRIEF = "get_chief_of_staff_brief"
        const val TOOL_GET_MUSIC_PREFERENCES = "get_music_preferences"
        const val TOOL_CONTROL_ONEPLUS_MUSIC = "control_oneplus_music"
        const val TOOL_UPSERT_WORK_PROJECT = "upsert_work_project"
        const val TOOL_CREATE_TASK_REMINDER = "create_task_reminder"
        const val TOOL_COMPLETE_TASK = "complete_task"
        const val TOOL_LOG_TRANSACTION = "log_expense_or_income"
        const val TOOL_LOG_MANUAL_STEPS = "log_manual_steps"
        const val TOOL_REMEMBER_PREFERENCE = "remember_preference_or_note"
        const val TOOL_SYNC_DAY_BOOK = "sync_day_book_now"

        val TOOL_SPECS: List<AdvisorToolSpec> = listOf(
            AdvisorToolSpec(
                name = TOOL_QUERY_LEDGER_TOTALS,
                description = "Compute exact debit, credit, or combined totals, counts, and optional grouped subtotals from the full synced Day Book ledger (including split receipts). Supports date ranges, account scope, category filters, and include/exclude keywords (e.g., exclude_keywords='ssf' or 'loan').",
                friendlyStatus = "Querying Day Book ledger totals...",
                params = listOf(
                    AdvisorToolParamSpec("direction", "string", "Which cash-flow side to sum: 'debit' (outflows/spending), 'credit' (inflows/receipts), or 'both'. Default 'debit'.", listOf("debit", "credit", "both")),
                    AdvisorToolParamSpec("account", "string", "Account scope: 'all', 'debit_card', or 'credit_card'. Default 'all'.", listOf("all", "debit_card", "credit_card")),
                    AdvisorToolParamSpec("start_date", "string", "Optional inclusive start date in YYYY-MM-DD format. Omit for all-time start."),
                    AdvisorToolParamSpec("end_date", "string", "Optional inclusive end date in YYYY-MM-DD format. Omit for latest synced date."),
                    AdvisorToolParamSpec("category", "string", "Optional category substring filter (e.g. 'Salary & Income', 'Food & Dining', 'Alcohol', 'Cigarette', 'Transfers')."),
                    AdvisorToolParamSpec("include_keywords", "string", "Optional comma-separated keywords that MUST appear in transaction description, split item, or category."),
                    AdvisorToolParamSpec("exclude_keywords", "string", "Optional comma-separated keywords to EXCLUDE from description, split item, or category (e.g. 'ssf', 'loan,transfer')."),
                    AdvisorToolParamSpec("group_by", "string", "Optional grouping for subtotals: 'none', 'category', 'month', or 'account'. Default 'none'.", listOf("none", "category", "month", "account")),
                    AdvisorToolParamSpec("limit_entries", "integer", "Number of sample matching rows to include (0 to 15). Default 5.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_SEARCH_TRANSACTIONS,
                description = "Search and list individual transactions from the synced Day Book ledger with keyword, category, date, amount, and exclusion filters.",
                friendlyStatus = "Searching Day Book transactions...",
                params = listOf(
                    AdvisorToolParamSpec("query", "string", "Optional substring to match in description, split items, or category."),
                    AdvisorToolParamSpec("category", "string", "Optional category substring filter."),
                    AdvisorToolParamSpec("direction", "string", "Filter by 'debit', 'credit', or 'both'. Default 'both'.", listOf("debit", "credit", "both")),
                    AdvisorToolParamSpec("account", "string", "Filter by 'all', 'debit_card', or 'credit_card'. Default 'all'.", listOf("all", "debit_card", "credit_card")),
                    AdvisorToolParamSpec("start_date", "string", "Optional inclusive start date YYYY-MM-DD."),
                    AdvisorToolParamSpec("end_date", "string", "Optional inclusive end date YYYY-MM-DD."),
                    AdvisorToolParamSpec("min_amount", "number", "Optional minimum transaction amount."),
                    AdvisorToolParamSpec("max_amount", "number", "Optional maximum transaction amount."),
                    AdvisorToolParamSpec("exclude_keywords", "string", "Optional comma-separated keywords to exclude."),
                    AdvisorToolParamSpec("sort_by", "string", "Sort order: 'date_desc', 'date_asc', or 'amount_desc'. Default 'date_desc'.", listOf("date_desc", "date_asc", "amount_desc")),
                    AdvisorToolParamSpec("limit", "integer", "Max rows to return (1 to 20). Default 10.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_BALANCE_SHEET,
                description = "Get current liquid debit balance, credit card balance, investable surplus, monthly budget usage, 7d/30d burn rates, full list of running-balance gaps/anomalies (dates, expected vs recorded balances, differences), and optional SSF net equity.",
                friendlyStatus = "Checking live balances & budget...",
                params = listOf(
                    AdvisorToolParamSpec("include_ssf", "boolean", "Whether to include SSF savings, loan, and combined net worth. Set false when user excludes SSF.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_SSF_PAYOFF_PLAN,
                description = "Compute SSF Special Loan payoff benchmarks, Ashad-end interest clearance status, or a custom payoff scenario (by months, monthly payment, or lump sum).",
                friendlyStatus = "Calculating SSF payoff plan...",
                params = listOf(
                    AdvisorToolParamSpec("target_months", "integer", "Optional custom payoff horizon in months (1 to 180)."),
                    AdvisorToolParamSpec("monthly_payment", "number", "Optional custom monthly payment amount."),
                    AdvisorToolParamSpec("lump_sum", "number", "Optional upfront lump-sum payment amount.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_HEALTH_AND_SCHEDULE,
                description = "Get today's step count, 7d average, watch vitals (sleep, heart rate, SpO2, workouts), calendar events, pending tasks, and recent email alerts.",
                friendlyStatus = "Reading health, schedule & inbox...",
                params = listOf(
                    AdvisorToolParamSpec("include_emails", "boolean", "Include recent captured email notifications. Default true."),
                    AdvisorToolParamSpec("unread_only", "boolean", "When true, return only unread emails. Default false.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_NEPAL_MARKET_RADAR,
                description = "Get open and upcoming Nepal IPOs/FPOs and screened NEPSE secondary-market stock picks alongside investable surplus.",
                friendlyStatus = "Checking Nepal IPO & NEPSE radar...",
                params = emptyList()
            ),
            AdvisorToolSpec(
                name = TOOL_RUN_SQL_QUERY,
                description = "Execute a safe read-only SQLite SELECT query for arbitrary ad-hoc analytics (aggregations, weekday/weekend splits, top merchants, monthly trends, custom exclusions, project margins, comms, app habits, music listening). Allowed tables & columns: transactions(account_type ['DEBIT'|'CREDIT'], date_iso ['YYYY-MM-DD'], description, normalized_description, debit, credit, balance, category, is_balance_anomaly), daily_steps(date_iso, steps, source), secretary_tasks(title, notes, due_at_millis, priority, category, recurrence, is_completed), email_alerts(sender, subject, snippet, received_at_millis, tag, is_urgent, is_read), whatsapp_messages(chat_title, sender, message_text, timestamp_millis, is_group, source, is_read), work_projects(id, name, client_or_org, category, status, completion_pct, pending_items, estimated_revenue, direct_cost, net_profit, margin_pct, start_date_iso, due_date_iso, notes), work_documents(id, title, mime_type, folder_name, last_modified_iso, snippet, linked_project_name), app_usage_daily(date_iso, package_name, app_label, category, foreground_minutes, launch_count, late_night_minutes), digital_activity_items(source, title, url, domain_or_channel, topic_tag, timestamp_millis, notes), music_listening_history(title, artist, album, genre, release_year, duration_ms, listened_ms, played_at_millis, is_favorite, outcome, time_bucket). Filter out date_iso='0000-00-00' in financial queries.",
                friendlyStatus = "Running SQLite analytics query...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("sql", "string", "Single read-only SQLite SELECT (or WITH ... SELECT) statement.", required = true),
                    AdvisorToolParamSpec("max_rows", "integer", "Optional row cap (1 to 50). Default 30.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_DIGITAL_HABITS,
                description = "Get the user's Android screen time, Focus Score, social/video scrolling habits (YouTube, Facebook, X, Instagram, TikTok), work/docs app time (Google Sheets, Docs, Email), late-night scrolling (22:00-03:59), and imported Chrome browsing history, YouTube watch history, or shared research links for personal and work life coaching.",
                friendlyStatus = "Analyzing digital habits & browsing...",
                params = listOf(
                    AdvisorToolParamSpec("query", "string", "Optional keyword to filter Chrome history, YouTube watch history, or saved links by title, domain, channel, or topic."),
                    AdvisorToolParamSpec("source", "string", "Optional filter for activity items: 'all', 'chrome', 'youtube', or 'shared'. Default 'all'.", listOf("all", "chrome", "youtube", "shared")),
                    AdvisorToolParamSpec("limit", "integer", "Max browsing/watch/saved items to return (1 to 25). Default 12.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_CHIEF_OF_STAFF_BRIEF,
                description = "Get Clara's proactive Chief-of-Staff Autopilot suggestions (untracked active Google Drive projects, open Email/WhatsApp follow-up promises, personal habit resets, money levers) and the synthesized Living Weekly Executive Profile (work, financial, and personal patterns + focus rules).",
                friendlyStatus = "Loading Chief-of-Staff Autopilot brief...",
                params = emptyList()
            ),
            AdvisorToolSpec(
                name = TOOL_GET_MUSIC_PREFERENCES,
                description = "Analyze what songs the user listens to in OnePlus Music beta: live Now Playing track, top artists, top genres/vibes, most repeated songs, favorited tracks, recent plays (completed vs skipped), peak listening hours, preferred decade/era, and music mood traits.",
                friendlyStatus = "Analyzing OnePlus Music beta taste...",
                params = listOf(
                    AdvisorToolParamSpec("limit", "integer", "Max items per list (1 to 20). Default 10.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_CONTROL_ONEPLUS_MUSIC,
                description = "Directly control OnePlus Music beta playback via Media3: play/resume, pause, skip to next/previous track, toggle favorite on current song, set sleep timer, or search and play matching songs by title, artist, album, or genre.",
                friendlyStatus = "Communicating with OnePlus Music beta...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("action", "string", "Command: 'play', 'pause', 'next', 'previous', 'toggle_favorite', 'set_sleep_timer', or 'play_match'.", listOf("play", "pause", "next", "previous", "toggle_favorite", "set_sleep_timer", "play_match"), required = true),
                    AdvisorToolParamSpec("query", "string", "For 'play_match': song title, artist name, album, or genre to find and play in OnePlus Music beta."),
                    AdvisorToolParamSpec("sleep_minutes", "integer", "For 'set_sleep_timer': minutes until fade-out pause (1 to 180).")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_SEARCH_WHATSAPP_CHATS,
                description = "Search captured live WhatsApp messages and imported WhatsApp Export Chat histories by keyword, contact/group name, or unread status to summarize discussions, promises, client follow-ups, or personal context.",
                friendlyStatus = "Reading WhatsApp chat context...",
                params = listOf(
                    AdvisorToolParamSpec("query", "string", "Optional keyword or topic to search inside WhatsApp messages."),
                    AdvisorToolParamSpec("chat_name", "string", "Optional contact or group name filter."),
                    AdvisorToolParamSpec("unread_only", "boolean", "When true, return only unread WhatsApp messages. Default false."),
                    AdvisorToolParamSpec("limit", "integer", "Max messages to return (1 to 30). Default 15.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_GET_WORK_PROJECTS,
                description = "Get active, upcoming, on-hold, and completed work projects with exact completion %, pending deliverables, revenue, direct cost, net profit, gross margin %, and overdue deadlines.",
                friendlyStatus = "Reviewing work projects & margins...",
                params = listOf(
                    AdvisorToolParamSpec("status", "string", "Filter by status: 'all', 'active', 'upcoming', 'on_hold', or 'completed'. Default 'all'.", listOf("all", "active", "upcoming", "on_hold", "completed")),
                    AdvisorToolParamSpec("query", "string", "Optional keyword to match project name, client, category, pending items, or notes."),
                    AdvisorToolParamSpec("sort_by", "string", "Sort order: 'due_date', 'profit', 'margin', or 'completion'. Default 'due_date'.", listOf("due_date", "profit", "margin", "completion"))
                )
            ),
            AdvisorToolSpec(
                name = TOOL_SEARCH_WORK_DOCUMENTS,
                description = "Search synced Google Docs and Google Sheets from the user's Work Drive folder (titles, folders, last-modified dates, and extracted text/table snippets) to understand what the user is actively working on.",
                friendlyStatus = "Reading synced Google Docs & Sheets...",
                params = listOf(
                    AdvisorToolParamSpec("query", "string", "Optional keyword to search titles, snippets, folders, or linked project names."),
                    AdvisorToolParamSpec("type", "string", "Filter by file type: 'all', 'google_doc', or 'google_sheet'. Default 'all'.", listOf("all", "google_doc", "google_sheet")),
                    AdvisorToolParamSpec("limit", "integer", "Max files to return (1 to 25). Default 10.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_UPSERT_WORK_PROJECT,
                description = "Create a new work project or update an existing project's status, completion %, pending deliverables, revenue, direct cost, due date, or notes in the Work tab (and sync to Google Sheets if configured).",
                friendlyStatus = "Updating work project...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("name", "string", "Project name (matches existing project by name or creates a new one).", required = true),
                    AdvisorToolParamSpec("client", "string", "Optional client or organization name."),
                    AdvisorToolParamSpec("category", "string", "Optional category (e.g. 'Client Work', 'Consulting', 'Product', 'Operations', 'Internal')."),
                    AdvisorToolParamSpec("status", "string", "Optional status: 'Upcoming', 'In Progress', 'On Hold', or 'Completed'."),
                    AdvisorToolParamSpec("completion_pct", "integer", "Optional completion percentage (0 to 100)."),
                    AdvisorToolParamSpec("pending_items", "string", "Optional pending deliverables (newline or semicolon separated)."),
                    AdvisorToolParamSpec("revenue", "number", "Optional estimated/contract revenue amount."),
                    AdvisorToolParamSpec("direct_cost", "number", "Optional direct project cost amount."),
                    AdvisorToolParamSpec("due_date", "string", "Optional target/due date in 'YYYY-MM-DD' format."),
                    AdvisorToolParamSpec("notes", "string", "Optional short project notes.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_CREATE_TASK_REMINDER,
                description = "Create a real scheduled task & push-notification reminder in the user's Schedule tab and Android AlarmManager.",
                friendlyStatus = "Scheduling task reminder...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("title", "string", "Concise task or reminder title.", required = true),
                    AdvisorToolParamSpec("due_datetime", "string", "Optional exact local date & time in 'YYYY-MM-DD HH:mm' 24-hour format (e.g. '2026-12-05 09:00'). Omit if no deadline."),
                    AdvisorToolParamSpec("priority", "string", "Priority level: 'HIGH', 'MEDIUM', or 'LOW'. Default 'HIGH'.", listOf("HIGH", "MEDIUM", "LOW")),
                    AdvisorToolParamSpec("category", "string", "Category: 'WORK', 'MEETING', 'FINANCE', 'PERSONAL', or 'HEALTH'. Default 'WORK'.", listOf("WORK", "MEETING", "FINANCE", "PERSONAL", "HEALTH")),
                    AdvisorToolParamSpec("notes", "string", "Optional short notes for the reminder."),
                    AdvisorToolParamSpec("recurrence", "string", "Recurrence: 'NONE', 'DAILY', 'WEEKLY', or 'MONTHLY'. Default 'NONE'.", listOf("NONE", "DAILY", "WEEKLY", "MONTHLY"))
                )
            ),
            AdvisorToolSpec(
                name = TOOL_COMPLETE_TASK,
                description = "Mark an existing pending task/reminder as completed and cancel its alarm.",
                friendlyStatus = "Updating task status...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("task_title_or_id", "string", "Task ID or distinctive substring of the pending task title.", required = true)
                )
            ),
            AdvisorToolSpec(
                name = TOOL_LOG_TRANSACTION,
                description = "Log a new expense (debit) or income/receipt (credit) into the local Day Book ledger and optionally push it to Google Sheets.",
                friendlyStatus = "Logging transaction to Day Book...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("description", "string", "Merchant or item description (e.g. 'Khaja & Coffee', 'Petrol').", required = true),
                    AdvisorToolParamSpec("amount", "number", "Positive transaction amount in the user's currency.", required = true),
                    AdvisorToolParamSpec("type", "string", "'debit' for expense/outflow, or 'credit' for income/inflow. Default 'debit'.", listOf("debit", "credit")),
                    AdvisorToolParamSpec("category", "string", "Optional category (e.g. 'Food & Dining', 'Groceries', 'Transportation', 'Alcohol', 'Cigarette', 'Utilities & Subscriptions', 'Healthcare', 'Transfers', 'Salary & Income', 'Financial & Investments', 'Other')."),
                    AdvisorToolParamSpec("sync_to_google_sheet", "boolean", "Whether to also append this entry to Google Sheets via Apps Script. Default true if configured.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_LOG_MANUAL_STEPS,
                description = "Record or override today's step count in the Physical Health tracker.",
                friendlyStatus = "Updating today's step count...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("steps", "integer", "Total steps for today (0 to 200000).", required = true)
                )
            ),
            AdvisorToolSpec(
                name = TOOL_REMEMBER_PREFERENCE,
                description = "Save a persistent preference, rule, goal, or fact into the user's Executive Memory so you remember it across all future conversations.",
                friendlyStatus = "Saving to Executive Memory...",
                requiresActionDelegate = true,
                params = listOf(
                    AdvisorToolParamSpec("note", "string", "Concise rule, preference, or standing instruction to remember permanently.", required = true),
                    AdvisorToolParamSpec("replace_all", "boolean", "If true, replaces existing notes; if false (default), appends cleanly.")
                )
            ),
            AdvisorToolSpec(
                name = TOOL_SYNC_DAY_BOOK,
                description = "Immediately pull the latest Google Sheets Day Book data via Apps Script and refresh local SQLite balances and transactions.",
                friendlyStatus = "Syncing live Google Sheets Day Book...",
                requiresActionDelegate = true,
                params = emptyList()
            )
        )
    }
}
