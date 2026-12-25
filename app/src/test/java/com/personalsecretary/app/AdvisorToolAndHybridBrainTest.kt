package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorBrainModes
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.ai.AdvisorTurnHistoryItem
import com.personalsecretary.app.ai.GeminiCloudAdvisorClient
import com.personalsecretary.app.ai.GeminiHttpResult
import com.personalsecretary.app.ai.GemmaEngineState
import com.personalsecretary.app.ai.OpenAiCompatibleAdvisorClient
import com.personalsecretary.app.ai.OpenAiHttpResult
import com.personalsecretary.app.ai.ReadOnlySqlGuard
import com.personalsecretary.app.ai.ResolvedAdvisorBrain
import com.personalsecretary.app.ai.SqlValidationResult
import com.personalsecretary.app.ai.activeAdvisorStatusLabel
import com.personalsecretary.app.ai.formatLiteRtModelDisplayName
import com.personalsecretary.app.ai.normalizeOpenAiChatCompletionsUrl
import com.personalsecretary.app.ai.resolveAdvisorBrain
import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.BalanceAnomaly
import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.LedgerQueryEngine
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.TransactionSplitItem
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AdvisorToolAndHybridBrainTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val today = LocalDate.of(2026, 12, 4)

    private fun sampleTransactions(): List<TransactionRecord> = listOf(
        TransactionRecord(
            id = "t1",
            accountType = AccountType.DEBIT,
            dateIso = "2026-07-15",
            rawDate = "2026-07-15",
            description = "Salary - Ashad 2083",
            normalizedDescription = "Salary - Ashad 2083",
            debit = 0.0,
            credit = 30_000.0,
            balance = 30_000.0,
            category = "Salary & Income"
        ),
        TransactionRecord(
            id = "t2",
            accountType = AccountType.DEBIT,
            dateIso = "2026-07-29",
            rawDate = "2026-07-29",
            description = "SSF:Gap Loan Payment",
            normalizedDescription = "SSF:Gap Loan Payment",
            debit = 0.0,
            credit = 50_000.0,
            balance = 80_000.0,
            category = "Financial & Investments"
        ),
        TransactionRecord(
            id = "t3",
            accountType = AccountType.DEBIT,
            dateIso = "2026-08-05",
            rawDate = "2026-08-05",
            description = "SSF Special Loan Repayment",
            normalizedDescription = "SSF Special Loan Repayment",
            debit = 10_000.0,
            credit = 0.0,
            balance = 70_000.0,
            category = "Financial & Investments"
        ),
        TransactionRecord(
            id = "t4",
            accountType = AccountType.DEBIT,
            dateIso = "2026-11-25",
            rawDate = "2026-11-25",
            description = "Khukuri Rum + Pilot Cigarette",
            normalizedDescription = "Khukuri Rum + Pilot Cigarette",
            debit = 720.0,
            credit = 0.0,
            balance = 69_280.0,
            category = "Split",
            splits = listOf(
                TransactionSplitItem(label = "Khukuri Rum", amount = 540.0, category = "Alcohol"),
                TransactionSplitItem(label = "Pilot Cigarette", amount = 180.0, category = "Cigarette")
            )
        ),
        TransactionRecord(
            id = "t5",
            accountType = AccountType.CREDIT,
            dateIso = "2026-12-01",
            rawDate = "2026-12-01",
            description = "Khaja & Coffee",
            normalizedDescription = "Khaja & Coffee",
            debit = 1_200.0,
            credit = 0.0,
            balance = -1_200.0,
            category = "Food & Dining"
        )
    )

    @Test
    fun ledgerQueryAnswersAllTimeTotalDebitAndCreditAcrossGoogleSheets() {
        val txns = sampleTransactions()
        val result = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "what are my total debit and credit amount of all times as per Google sheets?",
            transactions = txns,
            currency = "Rs.",
            today = today
        )

        assertNotNull(result)
        assertEquals(LedgerQueryEngine.QueryDirection.BOTH, result!!.direction)
        assertEquals(11_920.0, result.totalDebitAmount, 0.01)
        assertEquals(80_000.0, result.totalCreditAmount, 0.01)
        assertTrue(result.verifiedDetailsBlock.contains("Rs. 11,920.00"))
        assertTrue(result.verifiedDetailsBlock.contains("Rs. 80,000.00"))
    }

    @Test
    fun excludingSsfNeverHijacksToSsfLoanPayoffAndExcludesSsfRows() {
        val txns = sampleTransactions()
        val query = "no just check whole total debit and credit amount excluding ssf"
        val snapshot = ExecutiveSnapshot(
            ssfSummary = SsfSummary(refundableAmount = 540_000.0, duePrincipal = 270_000.0, totalDueAmount = 275_000.0)
        )

        assertFalse(
            "Query saying 'excluding ssf' must not trigger SSF loan payoff mode",
            ExecutiveAnalyticsEngine.isSsfLoanQuery(query, snapshot = snapshot)
        )

        val result = LedgerQueryEngine.tryAnswerQuery(
            userQuery = query,
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(result)
        assertEquals(LedgerQueryEngine.QueryDirection.BOTH, result!!.direction)
        assertEquals(listOf("ssf"), result.excludedTerms)
        // Debit excludes Rs. 10,000 SSF repayment -> 720 + 1,200 = 1,920
        assertEquals(1_920.0, result.totalDebitAmount, 0.01)
        // Credit excludes Rs. 50,000 SSF:Gap Loan Payment -> 30,000
        assertEquals(30_000.0, result.totalCreditAmount, 0.01)
        assertEquals(2, result.excludedRowCount)
    }

    @Test
    fun allTimeTotalDebitOnlyHonorsExactOnlyConciseAnswer() {
        val txns = sampleTransactions()
        val result = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "check Google sheets again and show me total debit amount(all time) only",
            transactions = txns,
            currency = "Rs.",
            today = today
        )

        assertNotNull(result)
        assertTrue(result!!.exactOnlyMode)
        assertEquals(LedgerQueryEngine.QueryDirection.EXPENSE, result.direction)
        assertEquals(11_920.0, result.totalAmount, 0.01)
        assertTrue(result.conciseAnswer.contains("Rs. 11,920.00"))
    }

    @Test
    fun temporalFillerPhrasesLikeTillNowAndSoFarComputeRealTotalInsteadOfZeroMerchantMatch() {
        val txns = sampleTransactions()
        val tillNow = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "my total debit amount till now",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(tillNow)
        assertEquals(LedgerQueryEngine.QueryDirection.EXPENSE, tillNow!!.direction)
        assertEquals(11_920.0, tillNow.totalAmount, 0.01)
        assertEquals(4, tillNow.entryCount) // 10000 + 540 + 180 (split) + 1200

        val unknownFiller = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "my total debit amount hitherto",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(unknownFiller)
        assertEquals(11_920.0, unknownFiller!!.totalAmount, 0.01)
    }

    @Test
    fun ssfGapLoanCreditIsNotClassifiedAsSalaryAndIncome() {
        assertEquals(
            "Financial & Investments",
            DayBookParserAndHygiene.inferCategory("SSF:Gap Loan Payment 20830001849392#1-1", debit = 0.0, credit = 51_300.69)
        )
        assertEquals(
            "Salary & Income",
            DayBookParserAndHygiene.inferCategory("Salary - Kartik 2083 261119-51871336.4", debit = 0.0, credit = 34_109.47)
        )
    }

    @Test
    fun advisorToolBoxComputesExactTotalsExclusionsAndGroupingsAndValidSchemas() {
        val txns = sampleTransactions()
        val profile = SecretaryProfile(currencySymbol = "Rs.")
        val snapshot = ExecutiveSnapshot(debitBalance = 69_280.0, creditCardBalance = -1_200.0)
        val statuses = mutableListOf<String>()
        val toolBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = profile,
            transactions = txns,
            today = today,
            onToolExecuting = { statuses += it }
        )

        // Verify LiteRT-LM OpenAPI JSON schemas and Gemini functionDeclaration schemas both build cleanly
        val openApiSchemas = toolBox.toOpenApiToolSchemas()
        assertEquals(12, openApiSchemas.size)
        openApiSchemas.forEach { rawSchema ->
            val obj = json.parseToJsonElement(rawSchema).jsonObject
            assertTrue(obj["name"]!!.jsonPrimitive.content.isNotBlank())
            assertEquals("object", obj["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        }
        assertEquals(12, toolBox.toGeminiFunctionDeclarations().size)

        val totalsRaw = toolBox.executeTool(
            AdvisorToolBox.TOOL_QUERY_LEDGER_TOTALS,
            """{"direction":"both","exclude_keywords":"ssf","group_by":"account","limit_entries":3}"""
        )
        val parsed = json.parseToJsonElement(totalsRaw).jsonObject
        assertEquals(1_920.0, parsed["total_debit"]!!.jsonPrimitive.double, 0.01)
        assertEquals(30_000.0, parsed["total_credit"]!!.jsonPrimitive.double, 0.01)
        assertEquals(2, parsed["excluded_matching_entries"]!!.jsonPrimitive.int)
        assertTrue(parsed["grouped_totals"]!!.jsonArray.isNotEmpty())
        assertTrue(statuses.contains("Querying Day Book ledger totals..."))

        val searchRaw = toolBox.executeTool(
            AdvisorToolBox.TOOL_SEARCH_TRANSACTIONS,
            """{"direction":"debit","exclude_keywords":"ssf","sort_by":"amount_desc","limit":2}"""
        )
        val searchObj = json.parseToJsonElement(searchRaw).jsonObject
        assertEquals(2, searchObj["total_matches"]!!.jsonPrimitive.int)
        val topEntry = searchObj["entries"]!!.jsonArray.first().jsonObject
        assertEquals("Khaja & Coffee", topEntry["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun geminiCloudAdvisorExecutesLocalToolCallingLoopAndPreservesThoughtSignature() = runTest {
        val txns = sampleTransactions()
        val profile = SecretaryProfile(
            userName = "Siroj",
            secretaryName = "Clara",
            currencySymbol = "Rs.",
            advisorBrainMode = AdvisorBrainModes.GEMINI_CLOUD,
            geminiApiKey = "AIza-fake-test-key-1234",
            geminiModelName = "gemini-2.5-flash"
        )
        val toolBox = AdvisorToolBox(
            snapshot = ExecutiveSnapshot(debitBalance = 69_280.0),
            profile = profile,
            transactions = txns,
            today = today
        )

        val capturedRequests = mutableListOf<Triple<String, String, String>>()
        val client = GeminiCloudAdvisorClient { url, apiKey, bodyJson ->
            capturedRequests += Triple(url, apiKey, bodyJson)
            if (capturedRequests.size == 1) {
                GeminiHttpResult(
                    statusCode = 200,
                    body = """
                        {
                          "candidates": [{
                            "content": {
                              "role": "model",
                              "parts": [{
                                "functionCall": {
                                  "name": "query_ledger_totals",
                                  "args": { "direction": "both", "exclude_keywords": "ssf" }
                                },
                                "thoughtSignature": "sig_abc_123"
                              }]
                            }
                          }]
                        }
                    """.trimIndent()
                )
            } else {
                GeminiHttpResult(
                    statusCode = 200,
                    body = """
                        {
                          "candidates": [{
                            "content": {
                              "role": "model",
                              "parts": [
                                { "text": "internal thought", "thought": true },
                                { "text": "Excluding SSF, your all-time total debit is Rs. 1,920.00 and total credit is Rs. 30,000.00." }
                              ]
                            }
                          }]
                        }
                    """.trimIndent()
                )
            }
        }

        val outcome = client.generateConsultation(
            profile = profile,
            compactContextHeader = "Synced rows: 5",
            recentTurns = listOf(AdvisorTurnHistoryItem(ChatRole.USER, "Previous question")),
            userQuestion = "no just check whole total debit and credit amount excluding ssf",
            toolBox = toolBox,
            today = today
        ).getOrThrow()

        assertEquals(2, capturedRequests.size)
        // API key must NOT be in the URL query string
        assertFalse(capturedRequests[0].first.contains("AIza-fake-test-key-1234"))
        assertEquals("AIza-fake-test-key-1234", capturedRequests[0].second)
        // Second request must carry thoughtSignature and local functionResponse with exact computed totals
        assertTrue(capturedRequests[1].third.contains("sig_abc_123"))
        assertTrue(capturedRequests[1].third.contains("\"functionResponse\""))
        assertTrue(capturedRequests[1].third.contains("Rs. 1,920.00"))
        assertTrue(capturedRequests[1].third.contains("Rs. 30,000.00"))
        // Thought part must not leak into visible text
        assertFalse(outcome.text.contains("internal thought"))
        assertTrue(outcome.text.contains("Rs. 1,920.00"))
        assertEquals(listOf("query_ledger_totals"), outcome.toolsUsed)
    }

    @Test
    fun hybridBrainPolicyRespectsOfflineOnlyAndCloudPreferencesAndModelLabels() {
        val offlineProfile = SecretaryProfile(
            advisorBrainMode = AdvisorBrainModes.LOCAL_LITERT,
            geminiApiKey = "AIza-configured"
        )
        assertEquals(ResolvedAdvisorBrain.LOCAL_LITERT, resolveAdvisorBrain(offlineProfile, localEngineReady = true))
        assertEquals(ResolvedAdvisorBrain.DETERMINISTIC, resolveAdvisorBrain(offlineProfile, localEngineReady = false))

        val autoWithKey = SecretaryProfile(
            advisorBrainMode = AdvisorBrainModes.AUTO,
            geminiApiKey = "AIza-configured",
            geminiModelName = "gemini-2.5-pro"
        )
        assertEquals(ResolvedAdvisorBrain.GEMINI_CLOUD, resolveAdvisorBrain(autoWithKey, localEngineReady = true))
        assertEquals(
            "Gemini 2.5 Pro (Cloud · Assistant)",
            activeAdvisorStatusLabel(autoWithKey, GemmaEngineState(isReady = true, activeBackendLabel = "Gemma 4 E4B (GPU · Tools)"))
        )

        val openAiLan = SecretaryProfile(
            advisorBrainMode = AdvisorBrainModes.OPENAI_COMPATIBLE,
            openAiBaseUrl = "http://192.168.1.50:11434/v1",
            openAiApiKey = "",
            openAiModelName = "qwen3:14b"
        )
        assertEquals(ResolvedAdvisorBrain.OPENAI_COMPATIBLE, resolveAdvisorBrain(openAiLan, localEngineReady = false))

        val autoWithoutKey = SecretaryProfile(advisorBrainMode = AdvisorBrainModes.AUTO, geminiApiKey = "")
        assertEquals(ResolvedAdvisorBrain.LOCAL_LITERT, resolveAdvisorBrain(autoWithoutKey, localEngineReady = true))

        assertEquals("Gemma 4 E4B", formatLiteRtModelDisplayName("gemma-4-E4B-it.litertlm"))
        assertEquals("Qwen 3", formatLiteRtModelDisplayName("Qwen3-4B-Instruct.litertlm"))
    }

    @Test
    fun readOnlySqlGuardAllowsAnalyticsSelectsAndBlocksMutationsAndSecretTables() {
        assertTrue(
            ReadOnlySqlGuard.validate("SELECT SUM(debit) AS total_debit FROM transactions WHERE date_iso != '0000-00-00'")
                is SqlValidationResult.Allowed
        )
        assertTrue(
            ReadOnlySqlGuard.validate("WITH monthly AS (SELECT substr(date_iso,1,7) m, SUM(debit) s FROM transactions GROUP BY m) SELECT * FROM monthly")
                is SqlValidationResult.Allowed
        )
        assertTrue(ReadOnlySqlGuard.validate("SELECT * FROM app_kv") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("SELECT * FROM chat_messages") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("SELECT * FROM sqlite_master") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("DELETE FROM transactions") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("SELECT 1; DROP TABLE transactions") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("PRAGMA table_info(transactions)") is SqlValidationResult.Rejected)
        assertTrue(ReadOnlySqlGuard.validate("SELECT * FROM transactions -- comment") is SqlValidationResult.Rejected)
    }

    @Test
    fun actionToolsAndOpenAiCompatibleClientExecuteRealAssistantActions() = runTest {
        val actionsRecorded = mutableListOf<String>()
        val fakeDelegate = object : AdvisorActionDelegate {
            override fun runReadOnlySql(sql: String, maxRows: Int): Result<SecretaryDatabase.SqlQueryTable> {
                actionsRecorded += "sql:$sql"
                return Result.success(
                    SecretaryDatabase.SqlQueryTable(
                        columns = listOf("total_debit"),
                        rows = listOf(listOf("1920.0")),
                        truncated = false
                    )
                )
            }

            override fun createTaskReminder(
                title: String,
                dueDateTime: String?,
                priority: String,
                category: String,
                notes: String,
                recurrence: String
            ): Result<String> {
                actionsRecorded += "task:$title@$dueDateTime"
                return Result.success("Scheduled reminder '$title' for $dueDateTime.")
            }

            override fun completeTask(titleOrId: String): Result<String> =
                Result.success("Completed '$titleOrId'.")

            override fun logTransaction(
                description: String,
                amount: Double,
                isDebit: Boolean,
                category: String,
                syncToGoogleSheet: Boolean
            ): Result<String> {
                actionsRecorded += "tx:$description:$amount:$isDebit:$syncToGoogleSheet"
                return Result.success("Logged $description for Rs. $amount.")
            }

            override fun logManualSteps(steps: Long): Result<String> = Result.success("Steps=$steps")
            override fun saveExecutiveNote(note: String, replaceAll: Boolean): Result<String> {
                actionsRecorded += "memo:$note"
                return Result.success("Saved note.")
            }
            override fun syncDayBookNow(): Result<String> = Result.success("Synced live.")
        }

        val profile = SecretaryProfile(
            advisorBrainMode = AdvisorBrainModes.OPENAI_COMPATIBLE,
            openAiBaseUrl = "https://openrouter.ai/api/v1",
            openAiApiKey = "sk-or-test-secret",
            openAiModelName = "anthropic/claude-sonnet-4"
        )
        val toolBox = AdvisorToolBox(
            snapshot = ExecutiveSnapshot(),
            profile = profile,
            transactions = sampleTransactions(),
            today = today,
            actionDelegate = fakeDelegate
        )

        assertEquals(21, toolBox.toOpenApiToolSchemas().size)
        assertEquals(21, toolBox.toOpenAiTools().size)
        // Negative transaction amount is cleanly rejected before delegate call
        val badTx = json.parseToJsonElement(
            toolBox.executeTool(AdvisorToolBox.TOOL_LOG_TRANSACTION, """{"description":"Test","amount":-50}""")
        ).jsonObject
        assertTrue(badTx["error"]!!.jsonPrimitive.content.contains("greater than zero"))

        // URL validator allows HTTPS and local LAN HTTP, rejects external HTTP
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            normalizeOpenAiChatCompletionsUrl("https://openrouter.ai/api/v1")
        )
        assertEquals(
            "http://192.168.1.5:11434/v1/chat/completions",
            normalizeOpenAiChatCompletionsUrl("http://192.168.1.5:11434/v1")
        )
        var rejectedPlainHttp = false
        try {
            normalizeOpenAiChatCompletionsUrl("http://api.openai.com/v1")
        } catch (_: IllegalArgumentException) {
            rejectedPlainHttp = true
        }
        assertTrue(rejectedPlainHttp)

        var callCount = 0
        val client = OpenAiCompatibleAdvisorClient { _, apiKey, bodyJson ->
            callCount++
            assertEquals("sk-or-test-secret", apiKey)
            if (callCount == 1) {
                OpenAiHttpResult(
                    statusCode = 200,
                    body = """
                        {
                          "choices": [{
                            "message": {
                              "role": "assistant",
                              "content": null,
                              "tool_calls": [{
                                "id": "call_1",
                                "type": "function",
                                "function": {
                                  "name": "create_task_reminder",
                                  "arguments": "{\"title\":\"Pay Credit Card\",\"due_datetime\":\"2026-12-05 09:00\",\"priority\":\"HIGH\"}"
                                }
                              }]
                            }
                          }]
                        }
                    """.trimIndent()
                )
            } else {
                assertTrue(bodyJson.contains("\"role\":\"tool\""))
                assertTrue(bodyJson.contains("Scheduled reminder 'Pay Credit Card'"))
                OpenAiHttpResult(
                    statusCode = 200,
                    body = """
                        {
                          "choices": [{
                            "message": {
                              "role": "assistant",
                              "content": "Done — I scheduled a high-priority reminder 'Pay Credit Card' for 2026-12-05 09:00."
                            }
                          }]
                        }
                    """.trimIndent()
                )
            }
        }

        val clientToolBox = AdvisorToolBox(
            snapshot = ExecutiveSnapshot(),
            profile = profile,
            transactions = sampleTransactions(),
            today = today,
            actionDelegate = fakeDelegate
        )
        val outcome = client.generateConsultation(
            profile = profile,
            compactContextHeader = "Synced rows: 5",
            recentTurns = emptyList(),
            userQuestion = "Remind me tomorrow at 9 AM to pay my credit card",
            toolBox = clientToolBox,
            today = today
        ).getOrThrow()

        assertEquals(2, callCount)
        assertTrue(actionsRecorded.contains("task:Pay Credit Card@2026-12-05 09:00"))
        assertTrue(outcome.text.contains("Pay Credit Card"))
        assertEquals(listOf("create_task_reminder"), outcome.toolsUsed)
    }

    @Test
    fun getBalanceSheetExposesDetailedBalanceAnomaliesNewestFirst() {
        val olderGap = BalanceAnomaly(
            dateIso = "2026-11-18",
            description = "ATM Withdrawal",
            expectedBalance = 25_000.0,
            actualBalance = 23_500.0,
            difference = -1_500.0
        )
        val newerGap = BalanceAnomaly(
            dateIso = "2026-12-02",
            description = "Fonepay Transfer",
            expectedBalance = 21_000.0,
            actualBalance = 24_200.0,
            difference = 3_200.0
        )
        val snapshot = ExecutiveSnapshot(
            hygieneReport = FinancialHygieneReport(
                balanceAnomalies = listOf(olderGap, newerGap)
            )
        )
        val toolBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = SecretaryProfile(currencySymbol = "Rs."),
            transactions = sampleTransactions(),
            today = today
        )

        val result = Json.parseToJsonElement(
            toolBox.executeTool(AdvisorToolBox.TOOL_GET_BALANCE_SHEET, "{}")
        ).jsonObject

        assertEquals(2, result["balance_anomalies_count"]?.jsonPrimitive?.int)
        val gaps = result["balance_anomalies"]?.jsonArray!!
        assertEquals(2, gaps.size)

        val first = gaps[0].jsonObject
        assertEquals("2026-12-02", first["date"]?.jsonPrimitive?.content)
        assertEquals("Fonepay Transfer", first["description"]?.jsonPrimitive?.content)
        assertEquals("+Rs. 3,200.00", first["difference_formatted"]?.jsonPrimitive?.content)
        assertEquals("credit", first["likely_missing"]?.jsonPrimitive?.content)

        val second = gaps[1].jsonObject
        assertEquals("2026-11-18", second["date"]?.jsonPrimitive?.content)
        assertEquals("-Rs. 1,500.00", second["difference_formatted"]?.jsonPrimitive?.content)
        assertEquals("debit", second["likely_missing"]?.jsonPrimitive?.content)
    }

    @Test
    fun debitedAsPerRecordQueryMatchesExactLedgerAndIntegrityAuditCatchesFp16Corruption() {
        val txns = sampleTransactions()
        val match = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "total debited amount of all time as per record",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull("Expected debited all-time record query to match", match)
        assertEquals(11_920.0, match!!.totalAmount, 0.01)
        assertEquals(4, match.entryCount)
        assertTrue(LedgerQueryEngine.isPureFactualLookupRequest("total debited amount of all time as per record"))
        assertFalse(LedgerQueryEngine.isPureFactualLookupRequest("total debited amount of all time and analyze how to reduce spend"))

        // Reproduce the exact screenshot failure mode: space-split GPU FP16 currency stutter + bogus entry count
        val corrupted = "The total debit amount across all time, as per the record, is Rs. 11,92 02.5.0 across 90667 entries."
        val reference = "Liquid Debit Balance: Rs. 50,000.00"
        val audit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
            raw = corrupted,
            referenceText = reference,
            strictReferenceGrounding = true,
            currencySymbol = "Rs.",
            hasVerifiedHeaderAbove = false,
            maxPlausibleEntryCount = 250
        )
        assertTrue("Must flag integrity failure on corrupted GPU digits", audit.hasIntegrityFailure)
        assertTrue("Must flag unverified currency", audit.unverifiedCurrencyCount > 0)
        assertTrue("Must flag impossible entry count 90667", audit.hasImpossibleEntryCount)
        assertFalse("Must never emit 'the verified figure above' when no header exists", audit.sanitizedText.contains("the verified figure above"))
        assertFalse("Must not leave dangling '02.5.0' numeric tail", audit.sanitizedText.contains("02.5.0"))

        // Verify local tool fallback renders exact clean figures when Gemma glitches
        val toolBox = AdvisorToolBox(
            snapshot = ExecutiveSnapshot(),
            profile = SecretaryProfile(currencySymbol = "Rs."),
            transactions = txns,
            today = today
        )
        toolBox.executeTool(AdvisorToolBox.TOOL_QUERY_LEDGER_TOTALS, """{"direction":"debit"}""")
        val fallbackSummary = toolBox.formatExecutedCallsForUser()
        assertTrue(fallbackSummary.contains("Rs. 11,920.00"))
        assertTrue(fallbackSummary.contains("across 4 entries"))
    }
}
