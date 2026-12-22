package com.personalsecretary.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WorkWorkspaceSyncBundle(
    val projects: List<WorkProject>,
    val documents: List<WorkDocumentSummary>,
    val syncedLabel: String
)

@Serializable
private data class UpsertWorkProjectBody(
    val action: String = "upsert_work_project",
    val id: String,
    val name: String,
    val clientOrOrg: String,
    val category: String,
    val status: String,
    val completionPercent: Int,
    val pendingItems: String,
    val estimatedRevenue: Double,
    val directCost: Double,
    val netProfit: Double,
    val marginPercent: Double,
    val startDateIso: String,
    val dueDateIso: String,
    val linkedUrl: String,
    val notes: String
)

/**
 * Syncs work context from a user-owned Google Apps Script Web App:
 * - Recent Google Docs & Google Sheets summaries inside a designated Work Drive folder
 * - Optional structured `Work Projects` sheet (completion %, pending items, revenue, costs, margins)
 * - Optional 2-way `upsert_work_project` writeback
 */
class WorkWorkspaceSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun syncWorkspaceFromAppsScript(
        rawUrl: String,
        folderId: String = ""
    ): Result<WorkWorkspaceSyncBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://")) {
                "Work Apps Script URL must start with https://"
            }
            val cleanFolder = extractDriveFolderId(folderId)
            val baseWithAction = when {
                trimmed.contains("action=") -> trimmed
                trimmed.contains("?") -> "$trimmed&action=work_bootstrap"
                else -> "$trimmed?action=work_bootstrap"
            }
            val fullUrl = if (cleanFolder.isNotBlank() && !baseWithAction.contains("folderId=")) {
                "$baseWithAction&folderId=${URLEncoder.encode(cleanFolder, "UTF-8")}"
            } else {
                baseWithAction
            }

            val req = Request.Builder()
                .url(fullUrl)
                .header("User-Agent", "PersonalSecretary-Android")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Work workspace sync failed (HTTP ${resp.code}).")
                }
                if (body.trimStart().startsWith("<")) {
                    throw IllegalStateException(
                        "Work Apps Script returned HTML instead of JSON. Deploy the Web App with 'Anyone' access."
                    )
                }
                val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                parseWorkspaceBootstrapJson(body, "Workspace ($ts)")
            }
        }
    }

    suspend fun pushProjectToAppsScript(
        rawUrl: String,
        project: WorkProject
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://")) {
                "Configure a Work Apps Script URL first."
            }
            val payload = UpsertWorkProjectBody(
                id = project.id,
                name = project.name,
                clientOrOrg = project.clientOrOrg,
                category = project.category,
                status = project.status.label,
                completionPercent = project.completionPercent.coerceIn(0, 100),
                pendingItems = project.pendingItems,
                estimatedRevenue = project.estimatedRevenue,
                directCost = project.directCost,
                netProfit = project.netProfit,
                marginPercent = project.marginPercent,
                startDateIso = project.startDateIso,
                dueDateIso = project.dueDateIso,
                linkedUrl = project.linkedSheetOrDocUrl,
                notes = project.notes
            )
            val reqBody = json.encodeToString(payload)
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(trimmed)
                .header("User-Agent", "PersonalSecretary-Android")
                .post(reqBody)
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Project sync HTTP ${resp.code}")
                }
                if (raw.trimStart().startsWith("<")) {
                    throw IllegalStateException("Apps Script returned HTML instead of JSON.")
                }
                val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                val ok = (obj?.get("ok") as? JsonPrimitive)?.booleanOrNull
                if (ok == false) {
                    val err = (obj["error"] as? JsonPrimitive)?.contentOrNull ?: "Apps Script rejected project write"
                    throw IllegalStateException(err)
                }
                (obj?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Synced project to Google Sheets"
            }
        }
    }

    companion object {
        private val parserJson = Json { ignoreUnknownKeys = true; isLenient = true }
        private val driveFolderUrlRegex = Regex("/folders/([A-Za-z0-9_-]{10,})")
        private val plainIdRegex = Regex("^[A-Za-z0-9_-]{10,80}$")

        fun extractDriveFolderId(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            driveFolderUrlRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            return if (plainIdRegex.matches(trimmed)) trimmed else ""
        }

        fun parseProjectStatus(raw: String?): WorkProjectStatus {
            val s = raw.orEmpty().trim().lowercase(Locale.US)
            return when {
                s.contains("complete") || s == "done" || s == "finished" || s == "closed" -> WorkProjectStatus.COMPLETED
                s.contains("upcoming") || s.contains("plan") || s.contains("pipeline") || s.contains("backlog") || s.contains("next") -> WorkProjectStatus.UPCOMING
                s.contains("hold") || s.contains("pause") || s.contains("wait") || s.contains("block") -> WorkProjectStatus.ON_HOLD
                else -> WorkProjectStatus.ACTIVE
            }
        }

        fun parseMimeKind(raw: String?): String {
            val m = raw.orEmpty().trim().lowercase(Locale.US)
            return when {
                m.contains("spreadsheet") || m.contains("sheet") || m.contains("excel") || m.contains("csv") -> "google_sheet"
                m.contains("document") || m.contains("doc") || m.contains("word") -> "google_doc"
                m.contains("pdf") -> "pdf"
                else -> "other"
            }
        }

        fun parseWorkspaceBootstrapJson(rawJson: String, syncedLabel: String): WorkWorkspaceSyncBundle {
            val root = parserJson.parseToJsonElement(rawJson).jsonObject
            val ok = (root["ok"] as? JsonPrimitive)?.booleanOrNull
            if (ok == false) {
                val err = (root["error"] as? JsonPrimitive)?.contentOrNull ?: "Work Apps Script returned ok=false."
                throw IllegalStateException(err)
            }

            val dataObj = (root["data"] as? JsonObject) ?: root
            val parsedProjects = mutableListOf<WorkProject>()

            // 1. Structured JSON array `projects`
            val projectsArray = (root["projects"] as? JsonArray) ?: (dataObj["projects"] as? JsonArray)
            if (projectsArray != null) {
                projectsArray.forEachIndexed { idx, el ->
                    val obj = el as? JsonObject ?: return@forEachIndexed
                    val name = obj.str("name") ?: obj.str("project") ?: obj.str("title") ?: return@forEachIndexed
                    val id = obj.str("id") ?: "wp_sheet_${stableSlug(name)}_$idx"
                    val status = parseProjectStatus(obj.str("status"))
                    val pct = (obj.intVal("completionPercent")
                        ?: obj.intVal("completion_pct")
                        ?: obj.intVal("completion")
                        ?: if (status == WorkProjectStatus.COMPLETED) 100 else 0).coerceIn(0, 100)
                    parsedProjects += WorkProject(
                        id = id,
                        name = name,
                        clientOrOrg = obj.str("clientOrOrg") ?: obj.str("client") ?: "",
                        category = obj.str("category") ?: "Client Work",
                        status = status,
                        completionPercent = pct,
                        pendingItems = obj.str("pendingItems") ?: obj.str("pending_items") ?: obj.str("pending") ?: "",
                        estimatedRevenue = (obj.doubleVal("estimatedRevenue") ?: obj.doubleVal("revenue") ?: 0.0).coerceAtLeast(0.0),
                        directCost = (obj.doubleVal("directCost") ?: obj.doubleVal("cost") ?: 0.0).coerceAtLeast(0.0),
                        startDateIso = normalizeOptionalIsoDate(obj.str("startDateIso") ?: obj.str("startDate") ?: ""),
                        dueDateIso = normalizeOptionalIsoDate(obj.str("dueDateIso") ?: obj.str("dueDate") ?: ""),
                        linkedSheetOrDocUrl = obj.str("linkedUrl") ?: obj.str("url") ?: "",
                        notes = obj.str("notes") ?: ""
                    )
                }
            }

            // 2. Fallback 2D rows array `data["Work Projects"]` or `data["Projects"]`
            if (parsedProjects.isEmpty()) {
                val sheetRows = (dataObj["Work Projects"] as? JsonArray) ?: (dataObj["Projects"] as? JsonArray)
                if (sheetRows != null) {
                    val matrix = sheetRows.mapNotNull { rowEl ->
                        (rowEl as? JsonArray)?.map { cell -> (cell as? JsonPrimitive)?.contentOrNull.orEmpty() }
                    }
                    parsedProjects += parseProjectsTableRows(matrix)
                }
            }

            // 3. Google Docs & Sheets summaries (`documents`)
            val docsArray = (root["documents"] as? JsonArray) ?: (dataObj["documents"] as? JsonArray)
            val rawDocs = mutableListOf<WorkDocumentSummary>()
            if (docsArray != null) {
                docsArray.forEachIndexed { idx, el ->
                    val obj = el as? JsonObject ?: return@forEachIndexed
                    val title = obj.str("title") ?: obj.str("name") ?: return@forEachIndexed
                    val id = obj.str("id") ?: "wdoc_${stableSlug(title)}_$idx"
                    val rawSnippet = (obj.str("snippet") ?: obj.str("summary") ?: obj.str("preview") ?: "")
                        .replace(Regex("\\s{2,}"), " ")
                        .trim()
                        .take(1500)
                    val explicitProject = obj.str("linkedProjectName") ?: obj.str("project") ?: ""
                    val inferredProject = explicitProject.ifBlank {
                        parsedProjects.firstOrNull { proj ->
                            val needle = proj.name.trim()
                            needle.length >= 3 &&
                                (title.contains(needle, ignoreCase = true) || rawSnippet.contains(needle, ignoreCase = true))
                        }?.name.orEmpty()
                    }
                    rawDocs += WorkDocumentSummary(
                        id = id,
                        title = title,
                        mimeType = parseMimeKind(obj.str("mimeType") ?: obj.str("type")),
                        url = obj.str("url") ?: "",
                        folderName = obj.str("folderName") ?: obj.str("folder") ?: "",
                        lastModifiedIso = normalizeOptionalIsoDate(obj.str("lastModifiedIso") ?: obj.str("lastModified") ?: ""),
                        snippet = rawSnippet,
                        linkedProjectName = inferredProject
                    )
                }
            }

            return WorkWorkspaceSyncBundle(
                projects = parsedProjects,
                documents = rawDocs,
                syncedLabel = syncedLabel
            )
        }

        /**
         * Parses a 2D table of projects (from a Google Sheet tab or CSV/TSV):
         * Expected header columns (flexible order via header match, or positional fallback):
         * [ID, Project Name, Client, Category, Status, Completion %, Pending Items, Revenue, Direct Cost, Start Date, Due Date, Linked URL, Notes]
         */
        fun parseProjectsTableRows(rows: List<List<String>>): List<WorkProject> {
            if (rows.isEmpty()) return emptyList()
            val header = rows.first().map { it.trim().lowercase(Locale.US) }
            val hasHeader = header.any { it.contains("project") || it.contains("name") || it.contains("revenue") || it.contains("status") }
            val startIdx = if (hasHeader) 1 else 0

            fun colIndex(vararg names: String, fallback: Int): Int {
                if (!hasHeader) return fallback
                val found = header.indexOfFirst { h -> names.any { h.contains(it) } }
                return if (found >= 0) found else fallback
            }

            val idCol = colIndex("id", fallback = 0)
            val nameCol = colIndex("project", "name", "title", fallback = 1)
            val clientCol = colIndex("client", "org", "company", fallback = 2)
            val catCol = colIndex("category", "type", fallback = 3)
            val statusCol = colIndex("status", "stage", fallback = 4)
            val pctCol = colIndex("completion", "progress", "%", fallback = 5)
            val pendingCol = colIndex("pending", "blocker", "deliverable", fallback = 6)
            val revCol = colIndex("revenue", "contract", "budget", "value", fallback = 7)
            val costCol = colIndex("cost", "expense", fallback = 8)
            val startCol = colIndex("start", fallback = 9)
            val dueCol = colIndex("due", "deadline", "target", fallback = 10)
            val urlCol = colIndex("url", "link", "doc", "sheet", fallback = 11)
            val notesCol = colIndex("note", "summary", "remark", fallback = 12)

            val out = mutableListOf<WorkProject>()
            for (i in startIdx until rows.size) {
                val r = rows[i]
                val name = r.getOrNull(nameCol)?.trim().orEmpty()
                if (name.isEmpty()) continue
                val id = r.getOrNull(idCol)?.trim().orEmpty().ifBlank { "wp_row_${stableSlug(name)}_$i" }
                val status = parseProjectStatus(r.getOrNull(statusCol))
                val pctRaw = r.getOrNull(pctCol)?.replace("%", "")?.trim()?.toDoubleOrNull()
                val pct = (pctRaw?.toInt() ?: if (status == WorkProjectStatus.COMPLETED) 100 else 0).coerceIn(0, 100)
                val rev = DayBookParserAndHygiene.parseMoney(r.getOrNull(revCol)).coerceAtLeast(0.0)
                val cost = DayBookParserAndHygiene.parseMoney(r.getOrNull(costCol)).coerceAtLeast(0.0)
                out += WorkProject(
                    id = id,
                    name = name,
                    clientOrOrg = r.getOrNull(clientCol)?.trim().orEmpty(),
                    category = r.getOrNull(catCol)?.trim().orEmpty().ifBlank { "Client Work" },
                    status = status,
                    completionPercent = pct,
                    pendingItems = r.getOrNull(pendingCol)?.trim().orEmpty(),
                    estimatedRevenue = rev,
                    directCost = cost,
                    startDateIso = normalizeOptionalIsoDate(r.getOrNull(startCol).orEmpty()),
                    dueDateIso = normalizeOptionalIsoDate(r.getOrNull(dueCol).orEmpty()),
                    linkedSheetOrDocUrl = r.getOrNull(urlCol)?.trim().orEmpty(),
                    notes = r.getOrNull(notesCol)?.trim().orEmpty()
                )
            }
            return out
        }

        private fun normalizeOptionalIsoDate(raw: String): String {
            val t = raw.trim()
            if (t.isEmpty()) return ""
            if (Regex("^\\d{4}-\\d{2}-\\d{2}").containsMatchIn(t)) return t.take(10)
            val parsed = DayBookParserAndHygiene.parseToIsoDate(t, preferDayFirst = false)
            return if (parsed == "0000-00-00") "" else parsed
        }

        private fun stableSlug(raw: String): String =
            raw.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "item" }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        private fun JsonObject.intVal(key: String): Int? =
            (this[key] as? JsonPrimitive)?.let { p ->
                p.intOrNull ?: p.doubleOrNull?.toInt() ?: p.contentOrNull?.replace("%", "")?.trim()?.toDoubleOrNull()?.toInt()
            }

        private fun JsonObject.doubleVal(key: String): Double? =
            (this[key] as? JsonPrimitive)?.let { p ->
                p.doubleOrNull ?: DayBookParserAndHygiene.parseMoney(p.contentOrNull)
            }
    }
}
