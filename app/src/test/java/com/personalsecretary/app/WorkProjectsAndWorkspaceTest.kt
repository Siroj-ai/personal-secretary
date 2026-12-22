package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.ai.ReadOnlySqlGuard
import com.personalsecretary.app.ai.SqlValidationResult
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.InsightDomain
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.data.WorkWorkspaceSyncClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WorkProjectsAndWorkspaceTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val today = LocalDate.of(2026, 12, 22)

    @Test
    fun workProjectComputesExactProfitMarginAndPendingItemsList() {
        val profitable = WorkProject(
            id = "wp1",
            name = "ERP Implementation",
            clientOrOrg = "Himalaya Traders",
            status = WorkProjectStatus.ACTIVE,
            completionPercent = 65,
            pendingItems = "- Finalize GST sheet\n• Client UAT signoff; Deploy billing script",
            estimatedRevenue = 250_000.0,
            directCost = 140_000.0,
            dueDateIso = "2026-12-30"
        )
        assertEquals(110_000.0, profitable.netProfit, 0.01)
        assertEquals(44.0, profitable.marginPercent, 0.01)
        assertEquals(3, profitable.pendingCount)
        assertEquals(
            listOf("Finalize GST sheet", "Client UAT signoff", "Deploy billing script"),
            profitable.pendingItemsList
        )

        val zeroRevenue = WorkProject(
            id = "wp2",
            name = "Internal SOP",
            estimatedRevenue = 0.0,
            directCost = 5_000.0
        )
        assertEquals(-5_000.0, zeroRevenue.netProfit, 0.01)
        assertEquals(0.0, zeroRevenue.marginPercent, 0.01)
    }

    @Test
    fun computeSnapshotAggregatesWorkPortfolioProfitMarginOverdueAndInsights() {
        val projects = listOf(
            WorkProject(
                id = "p1",
                name = "Website Revamp",
                clientOrOrg = "Everest Retail",
                status = WorkProjectStatus.ACTIVE,
                completionPercent = 80,
                pendingItems = "Payment gateway QA\nLaunch checklist",
                estimatedRevenue = 200_000.0,
                directCost = 100_000.0,
                dueDateIso = "2026-12-15" // overdue relative to 2026-12-22
            ),
            WorkProject(
                id = "p2",
                name = "Low Margin Maintenance",
                clientOrOrg = "Valley Logistics",
                status = WorkProjectStatus.ACTIVE,
                completionPercent = 40,
                pendingItems = "Fix invoice macro",
                estimatedRevenue = 100_000.0,
                directCost = 92_000.0,
                dueDateIso = "2027-01-10"
            ),
            WorkProject(
                id = "p3",
                name = "Q1 Analytics Retainer",
                clientOrOrg = "Pokhara Resorts",
                status = WorkProjectStatus.UPCOMING,
                completionPercent = 0,
                pendingItems = "Send proposal",
                estimatedRevenue = 150_000.0,
                directCost = 60_000.0,
                dueDateIso = "2027-02-01"
            )
        )
        val docs = listOf(
            WorkDocumentSummary(
                id = "d1",
                title = "Website Revamp Scope",
                mimeType = "google_doc",
                folderName = "Clients",
                lastModifiedIso = "2026-12-21",
                snippet = "Pending payment gateway QA and final launch signoff.",
                linkedProjectName = "Website Revamp"
            )
        )

        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = SecretaryProfile(currencySymbol = "Rs."),
            today = today,
            workProjects = projects,
            workDocuments = docs,
            lastWorkSyncLabel = "Workspace (Dec 22)"
        )

        val wp = snapshot.workPortfolio
        assertEquals(3, wp.totalProjects)
        assertEquals(2, wp.activeCount)
        assertEquals(1, wp.upcomingCount)
        assertEquals(0, wp.completedCount)
        assertEquals(60, wp.avgActiveCompletionPct)
        assertEquals(4, wp.totalPendingItems)
        assertEquals(1, wp.overdueProjectsCount)
        assertEquals(450_000.0, wp.totalRevenue, 0.01)
        assertEquals(252_000.0, wp.totalCost, 0.01)
        assertEquals(198_000.0, wp.totalProfit, 0.01)
        assertEquals(44.0, wp.overallMarginPct, 0.01)
        assertEquals("Q1 Analytics Retainer", wp.highestMarginProjectName)
        assertEquals(60.0, wp.highestMarginPct, 0.01)
        assertEquals(1, wp.recentWorkDocsCount)

        val workInsights = snapshot.insights.filter { it.domain == InsightDomain.WORK }
        assertTrue(workInsights.any { it.id == "work_overdue_projects" })
        assertTrue(workInsights.any { it.id == "work_thin_margin" })
        assertTrue(workInsights.any { it.id == "work_top_margin" })
    }

    @Test
    fun workspaceSyncClientParsesBootstrapJsonTableRowsAndLinksDocs() {
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUv",
            WorkWorkspaceSyncClient.extractDriveFolderId(
                "https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUv?usp=sharing"
            )
        )

        val rawJson = """
            {
              "ok": true,
              "projects": [
                {
                  "id": "wp_alpha",
                  "name": "Kathmandu Retail POS",
                  "client": "Bhatbhateni Partner",
                  "category": "Consulting",
                  "status": "In Progress",
                  "completionPercent": "70%",
                  "pendingItems": "Barcode sync; Staff training",
                  "revenue": "300,000",
                  "cost": "180,000",
                  "dueDate": "2027-01-15"
                }
              ],
              "documents": [
                {
                  "id": "doc_1",
                  "title": "Kathmandu Retail POS - Pricing Sheet",
                  "mimeType": "application/vnd.google-apps.spreadsheet",
                  "folderName": "Work",
                  "lastModified": "2026-12-21",
                  "snippet": "[Summary] Revenue 300000 | Cost 180000 | Margin 40%"
                },
                {
                  "id": "doc_2",
                  "title": "Weekly Standup Notes",
                  "mimeType": "application/vnd.google-apps.document",
                  "folderName": "Work",
                  "lastModified": "2026-12-20",
                  "snippet": "Need to finish barcode sync before Friday."
                }
              ]
            }
        """.trimIndent()

        val bundle = WorkWorkspaceSyncClient.parseWorkspaceBootstrapJson(rawJson, "Workspace (Dec 22)")
        assertEquals(1, bundle.projects.size)
        assertEquals(70, bundle.projects[0].completionPercent)
        assertEquals(120_000.0, bundle.projects[0].netProfit, 0.01)
        assertEquals(40.0, bundle.projects[0].marginPercent, 0.01)

        assertEquals(2, bundle.documents.size)
        assertEquals("google_sheet", bundle.documents[0].mimeType)
        assertEquals("Kathmandu Retail POS", bundle.documents[0].linkedProjectName)
        assertEquals("google_doc", bundle.documents[1].mimeType)
    }

    @Test
    fun advisorToolsAndSqlGuardSupportWorkProjectsAndDocuments() {
        assertTrue(
            ReadOnlySqlGuard.validate("SELECT name, net_profit, margin_pct FROM work_projects ORDER BY margin_pct DESC")
                is SqlValidationResult.Allowed
        )
        assertTrue(
            ReadOnlySqlGuard.validate("SELECT title, mime_type FROM work_documents LIMIT 10")
                is SqlValidationResult.Allowed
        )

        val projects = listOf(
            WorkProject(
                id = "p1",
                name = "Audit Automation",
                clientOrOrg = "Nabil Vendor",
                status = WorkProjectStatus.ACTIVE,
                completionPercent = 50,
                pendingItems = "Reconcile sheet formulas",
                estimatedRevenue = 120_000.0,
                directCost = 48_000.0,
                dueDateIso = "2026-12-28"
            )
        )
        val docs = listOf(
            WorkDocumentSummary(
                id = "doc1",
                title = "Audit Automation Spec",
                mimeType = "google_doc",
                folderName = "Work",
                lastModifiedIso = "2026-12-22",
                snippet = "Automated ledger reconciliation rules.",
                linkedProjectName = "Audit Automation"
            )
        )
        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = SecretaryProfile(currencySymbol = "Rs."),
            today = today,
            workProjects = projects,
            workDocuments = docs,
            lastWorkSyncLabel = "Workspace (Dec 22)"
        )

        var upsertedName = ""
        var upsertedPct: Int? = null
        val delegate = object : AdvisorActionDelegate {
            override fun runReadOnlySql(sql: String, maxRows: Int) =
                Result.success(SecretaryDatabase.SqlQueryTable(emptyList(), emptyList(), false))
            override fun createTaskReminder(title: String, dueDateTime: String?, priority: String, category: String, notes: String, recurrence: String) =
                Result.success("ok")
            override fun completeTask(titleOrId: String) = Result.success("ok")
            override fun logTransaction(description: String, amount: Double, isDebit: Boolean, category: String, syncToGoogleSheet: Boolean) =
                Result.success("ok")
            override fun logManualSteps(steps: Long) = Result.success("ok")
            override fun saveExecutiveNote(note: String, replaceAll: Boolean) = Result.success("ok")
            override fun syncDayBookNow() = Result.success("ok")
            override fun upsertWorkProject(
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
            ): Result<String> {
                upsertedName = name
                upsertedPct = completionPercent
                return Result.success("Updated project '$name' to $completionPercent%.")
            }
        }

        val toolBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = SecretaryProfile(currencySymbol = "Rs."),
            transactions = emptyList(),
            today = today,
            actionDelegate = delegate,
            workProjects = projects,
            workDocuments = docs
        )

        val projRes = json.parseToJsonElement(
            toolBox.executeTool(AdvisorToolBox.TOOL_GET_WORK_PROJECTS, """{"status":"active","sort_by":"margin"}""")
        ).jsonObject
        assertEquals(1, projRes["matched_count"]?.jsonPrimitive?.int)
        assertEquals(60.0, projRes["overall_margin_pct"]?.jsonPrimitive?.double ?: 0.0, 0.01)
        assertEquals("Audit Automation", projRes["projects"]?.jsonArray?.get(0)?.jsonObject?.get("name")?.jsonPrimitive?.content)

        val docRes = json.parseToJsonElement(
            toolBox.executeTool(AdvisorToolBox.TOOL_SEARCH_WORK_DOCUMENTS, """{"query":"reconciliation","type":"google_doc"}""")
        ).jsonObject
        assertEquals(1, docRes["matched_count"]?.jsonPrimitive?.int)

        val upsertRes = json.parseToJsonElement(
            toolBox.executeTool(
                AdvisorToolBox.TOOL_UPSERT_WORK_PROJECT,
                """{"name":"Audit Automation","completion_pct":85,"revenue":150000,"direct_cost":50000}"""
            )
        ).jsonObject
        assertEquals("Audit Automation", upsertedName)
        assertEquals(85, upsertedPct)
        assertTrue(upsertRes["message"]?.jsonPrimitive?.content.orEmpty().contains("85%"))

        val detReply = ExecutiveAnalyticsEngine.buildDeterministicReply(
            userQuery = "Review my work projects and profit margins",
            snapshot = snapshot,
            profile = SecretaryProfile(currencySymbol = "Rs."),
            transactions = emptyList(),
            today = today
        )
        assertTrue(detReply.contains("Audit Automation"))
        assertTrue(detReply.contains("60.0%"))
    }
}
