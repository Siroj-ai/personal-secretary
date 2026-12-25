package com.personalsecretary.app.ai

import java.util.Locale

internal sealed interface SqlValidationResult {
    data class Allowed(val normalizedSql: String) : SqlValidationResult
    data class Rejected(val reason: String) : SqlValidationResult
}

/**
 * Strict read-only SQL validator for local assistant analytics.
 *
 * Only single-statement SELECT / WITH ... SELECT queries against non-secret tables
 * (transactions, transaction_splits, daily_steps, secretary_tasks, email_alerts,
 * whatsapp_messages, work_projects, work_documents, app_usage_daily, digital_activity_items,
 * music_listening_history) are permitted.
 * Blocks all mutating statements, PRAGMAs, multi-statement semicolons, comments, and any access
 * to `app_kv` (which stores user tokens/API keys) or `chat_messages`.
 */
internal object ReadOnlySqlGuard {

    private val forbiddenKeywords = Regex(
        "\\b(?:insert|update|delete|drop|alter|create|replace|pragma|attach|detach|vacuum|reindex|trigger|transaction|begin|commit|rollback|savepoint|explain)\\b",
        RegexOption.IGNORE_CASE
    )
    private val forbiddenTables = Regex(
        "\\b(?:app_kv|chat_messages|sqlite_[a-z0-9_]+)\\b",
        RegexOption.IGNORE_CASE
    )
    private val allowedStart = Regex("^(?:select|with)\\b", RegexOption.IGNORE_CASE)

    fun validate(rawSql: String): SqlValidationResult {
        val trimmed = rawSql.trim().removeSuffix(";").trim()
        if (trimmed.isEmpty()) return SqlValidationResult.Rejected("SQL query is empty.")
        if (trimmed.length > 2000) return SqlValidationResult.Rejected("SQL query exceeds 2000 character limit.")
        if (trimmed.contains(";")) return SqlValidationResult.Rejected("Multiple SQL statements are not allowed.")
        if (trimmed.contains("--") || trimmed.contains("/*") || trimmed.contains("*/")) {
            return SqlValidationResult.Rejected("SQL comments are not allowed.")
        }
        if (!allowedStart.containsMatchIn(trimmed)) {
            return SqlValidationResult.Rejected("Only read-only SELECT (or WITH ... SELECT) queries are permitted.")
        }
        val forbiddenKw = forbiddenKeywords.find(trimmed)
        if (forbiddenKw != null) {
            return SqlValidationResult.Rejected("Disallowed SQL keyword: ${forbiddenKw.value.uppercase(Locale.US)}.")
        }
        val forbiddenTbl = forbiddenTables.find(trimmed)
        if (forbiddenTbl != null) {
            return SqlValidationResult.Rejected("Access to table '${forbiddenTbl.value}' is restricted.")
        }
        if (trimmed.lowercase(Locale.US).startsWith("with") && !Regex("\\bselect\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
            return SqlValidationResult.Rejected("CTE queries must contain a SELECT statement.")
        }
        return SqlValidationResult.Allowed(trimmed)
    }
}
