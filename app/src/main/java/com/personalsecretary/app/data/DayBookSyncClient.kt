package com.personalsecretary.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
private data class AddTxRequestBody(
    val action: String = "add_transaction",
    val sheetName: String,
    val date: String,
    val description: String,
    val debit: Double? = null,
    val credit: Double? = null,
    val balance: Double,
    val category: String = "",
    val clientRequestId: String = "",
    val splits: List<TransactionSplitItem> = emptyList(),
    val expandRows: Boolean = true
)

@Serializable
private data class UpdateTxRequestBody(
    val action: String = "update_transaction",
    val sheetName: String,
    val dateIso: String,
    val debit: Double,
    val credit: Double,
    val balance: Double,
    val newDescription: String,
    val newCategory: String,
    val splits: List<TransactionSplitItem> = emptyList(),
    val syncSplits: Boolean = false,
    val expandRows: Boolean = true
)

data class AppsScriptWriteReceipt(
    val message: String,
    val balance: Double? = null,
    val expandedRows: Int = 0
)

internal data class ManualWritePreflight(
    val shouldPushRemote: Boolean,
    val localOnlyMessage: String? = null
)

class DayBookSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun syncFromAppsScript(rawUrl: String): Result<ParsedDayBookBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://")) {
                "Apps Script URL must start with https://"
            }
            val urlWithQuery = if (trimmed.contains("?")) {
                if (trimmed.contains("action=")) trimmed else "$trimmed&action=bootstrap"
            } else {
                "$trimmed?action=bootstrap"
            }

            val req = Request.Builder().url(urlWithQuery).get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Sync failed (HTTP ${resp.code})")
                }
                if (body.trimStart().startsWith("<")) {
                    throw IllegalStateException(
                        "Apps Script returned HTML instead of JSON. Ensure Web App access is set to 'Anyone' or redeploy."
                    )
                }
                val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                DayBookParserAndHygiene.parseAppsScriptBootstrapJson(body, "Apps Script ($ts)")
            }
        }
    }

    suspend fun syncFromPublicSheetCsv(spreadsheetId: String, gid: String = "0"): Result<ParsedDayBookBundle> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = extractSpreadsheetId(spreadsheetId)
                require(id.isNotBlank()) { "Please enter a valid Google Spreadsheet ID or URL." }
                val exportUrl = "https://docs.google.com/spreadsheets/d/$id/export?format=csv&gid=$gid"
                val req = Request.Builder().url(exportUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful || body.trimStart().startsWith("<")) {
                        throw IllegalStateException(
                            "Sheet is private (requires your Apps Script Web App URL or a CSV/TSV file import)."
                        )
                    }
                    val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                    DayBookParserAndHygiene.parseCsvOrTsvDebitSheet(body, "Sheet CSV ($ts)")
                }
            }
        }

    suspend fun postTransactionToAppsScript(
        rawUrl: String,
        sheetName: String,
        dateDisplay: String,
        description: String,
        amount: Double,
        isDebit: Boolean,
        newBalance: Double,
        category: String,
        requestId: String,
        splits: List<TransactionSplitItem> = emptyList(),
        expandRows: Boolean = true
    ): Result<AppsScriptWriteReceipt> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://")) { "Configure an Apps Script Web App URL first." }
            val payload = AddTxRequestBody(
                sheetName = sheetName,
                date = dateDisplay,
                description = description,
                debit = if (isDebit) amount else null,
                credit = if (!isDebit) amount else null,
                balance = newBalance,
                category = category,
                clientRequestId = requestId,
                splits = splits.filter { it.amount > 0.0 },
                expandRows = expandRows
            )
            val body = json.encodeToString(payload)
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(trimmed).post(body).build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.trimStart().startsWith("<")) {
                    throw IllegalStateException("Remote write failed (HTTP ${resp.code}). Saved locally instead.")
                }
                parseWriteResponse(text)
            }
        }
    }

    suspend fun postTransactionUpdateToAppsScript(
        rawUrl: String,
        sheetName: String,
        dateIso: String,
        debit: Double,
        credit: Double,
        balance: Double,
        newDescription: String,
        newCategory: String,
        splits: List<TransactionSplitItem> = emptyList(),
        syncSplits: Boolean = false,
        expandRows: Boolean = true
    ): Result<AppsScriptWriteReceipt> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://")) { "Configure an Apps Script Web App URL first." }
            val payload = UpdateTxRequestBody(
                sheetName = sheetName,
                dateIso = dateIso,
                debit = debit,
                credit = credit,
                balance = balance,
                newDescription = newDescription,
                newCategory = newCategory,
                splits = splits.filter { it.amount > 0.0 },
                syncSplits = syncSplits,
                expandRows = expandRows
            )
            val body = json.encodeToString(payload)
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(trimmed).post(body).build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.trimStart().startsWith("<")) {
                    throw IllegalStateException("Sheet sync failed (HTTP ${resp.code}).")
                }
                parseWriteResponse(text)
            }
        }
    }

    companion object {
        internal fun resolveStartingBalance(refreshedBalance: Double?, cachedBalance: Double): Double =
            refreshedBalance?.takeIf { it.isFinite() } ?: cachedBalance

        internal fun manualWritePreflight(
            pushRemote: Boolean,
            rawUrl: String,
            refreshSucceeded: Boolean
        ): ManualWritePreflight = when {
            !pushRemote -> ManualWritePreflight(shouldPushRemote = false)
            !rawUrl.trim().startsWith("https://") -> ManualWritePreflight(
                shouldPushRemote = false,
                localOnlyMessage = "Saved locally only; Day Book was not pushed because the Apps Script URL is missing or invalid."
            )
            !refreshSucceeded -> ManualWritePreflight(
                shouldPushRemote = false,
                localOnlyMessage = "Saved locally only; Day Book was not pushed because a fresh balance could not be loaded."
            )
            else -> ManualWritePreflight(shouldPushRemote = true)
        }

        internal fun computeNextBalance(startingBalance: Double, amount: Double, isDebit: Boolean): Double =
            DayBookParserAndHygiene.round2(if (isDebit) startingBalance - amount else startingBalance + amount)

        internal fun parseWriteResponse(text: String): AppsScriptWriteReceipt {
            val parsed = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw IllegalStateException("Apps Script returned invalid JSON for the write.")
            val okPrimitive = parsed["ok"] as? JsonPrimitive
            val ok = okPrimitive?.takeIf { !it.isString }?.booleanOrNull
            if (ok != true) {
                val error = (parsed["error"] as? JsonPrimitive)?.contentOrNull
                throw IllegalStateException(error ?: "Apps Script write response must include boolean ok: true.")
            }
            val balance = (parsed["balance"] as? JsonPrimitive)?.doubleOrNull
                ?.takeIf { it.isFinite() }
            val expandedRows = (parsed["expandedRows"] as? JsonPrimitive)?.intOrNull ?: 0
            val message = (parsed["message"] as? JsonPrimitive)?.contentOrNull
                ?: "Synced to Google Sheets"
            return AppsScriptWriteReceipt(message, balance, expandedRows)
        }

        fun extractSpreadsheetId(input: String): String {
            val trimmed = input.trim()
            val marker = "/spreadsheets/d/"
            val idx = trimmed.indexOf(marker)
            return if (idx >= 0) {
                trimmed.substring(idx + marker.length).substringBefore("/").substringBefore("?")
            } else {
                trimmed
            }
        }
    }
}
