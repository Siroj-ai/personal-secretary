package com.personalsecretary.app

import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.DayBookSyncClient
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.LedgerQueryEngine
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfLoanPayoffPlanner
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.TransactionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Wave2RegressionTest {

    @Test
    fun categoryOverrideWinsAndDebitDedupeDoesNotDependOnFormulaUniqueId() {
        val json = """
            {
              "ok": true,
              "data": {
                "Debit Card": [
                  ["Transaction Date", "Description", "Debit", "Credit", "Balance", "Category", "Unique ID", "Category Override"],
                  ["11/20/2026", "Surya Red", "100", "", "900", "Food & Dining", "TXN-0001", " Other "],
                  ["11/21/2026", "Bar visit", "200", "", "700", "Food & Dining", "TXN-0002", " My Bar Label "],
                  ["11/22/2026", "Wine purchase", "75", "", "625", "Groceries", "TXN-0005", "Alcohol "],
                  ["11/22/2026", "Coffee old description", "50", "", "650", "", "TXN-0003", ""],
                  ["11/22/2026", "Coffee bank script copy", "50", "", "650", "", "TXN-0004", ""]
                ],
                "Credit Card": [
                  ["Transaction Date", "Description", "Debit", "Credit", "Balance", "Category", "Unique ID", "Other Column"],
                  ["11/23/2026", "Card groceries", "30", "", "620", "Groceries", "", "Alcohol"]
                ],
                "Social Security Fund": [],
                "Earnings vs Salary": []
              }
            }
        """.trimIndent()

        val bundle = DayBookParserAndHygiene.parseAppsScriptBootstrapJson(json, "Wave 2")
        assertEquals("Other", bundle.transactions.first { it.description == "Surya Red" }.category)
        assertFalse(bundle.transactions.first { it.description == "Surya Red" }.autoCategorized)
        assertEquals("My Bar Label", bundle.transactions.first { it.description == "Bar visit" }.category)
        assertEquals("Alcohol", bundle.transactions.first { it.description == "Wine purchase" }.category)
        assertEquals("Groceries", bundle.transactions.first { it.description == "Card groceries" }.category)
        assertEquals(4, bundle.hygieneReport.uniqueDebitRows)
        assertEquals(1, bundle.hygieneReport.duplicatesRemoved)
    }

    @Test
    fun coldStartCategoryRepairRespectsAutoCategorizedFlagAndLocalRowsAreNotDeduplicated() {
        assertEquals(
            null,
            DayBookParserAndHygiene.reclassifiedCategoryOrNull("Alcohol", "Tobacco & Alcohol", false)
        )
        assertEquals(
            null,
            DayBookParserAndHygiene.reclassifiedCategoryOrNull("Other", "Tobacco & Alcohol", false)
        )
        assertEquals(
            "Tobacco & Alcohol",
            DayBookParserAndHygiene.reclassifiedCategoryOrNull("Other", "Tobacco & Alcohol", true)
        )
        assertEquals(
            null,
            DayBookParserAndHygiene.reclassifiedCategoryOrNull("Cigarette", "Tobacco & Alcohol", true)
        )

        assertEquals(
            null,
            DayBookParserAndHygiene.coldStartDebitDedupKey("local_abc", "2026-11-20", 10.0, 0.0, 90.0)
        )
        assertEquals(
            null,
            DayBookParserAndHygiene.coldStartDebitDedupKey("debit_1", "0000-00-00", 10.0, 0.0, 90.0)
        )
        assertEquals(
            "DEBIT|2026-11-20|1000|0|9000",
            DayBookParserAndHygiene.coldStartDebitDedupKey("debit_1", "2026-11-20", 10.0, 0.0, 90.0)
        )
    }

    @Test
    fun dateParserInfersColumnOrderAndRejectsMalformedDates() {
        val dmy = DayBookParserAndHygiene.parseCsvOrTsvDebitSheet(
            """
                Transaction Date,Description,Debit,Credit,Balance,Category
                19/11/2026,Unambiguous DMY,10,,90,
                12/11/2026,Ambiguous DMY,20,,70,
            """.trimIndent(),
            "DMY"
        )
        assertEquals("2026-11-19", dmy.transactions.first { it.description == "Unambiguous DMY" }.dateIso)
        assertEquals("2026-11-12", dmy.transactions.first { it.description == "Ambiguous DMY" }.dateIso)

        val mdy = DayBookParserAndHygiene.parseCsvOrTsvDebitSheet(
            """
                Transaction Date,Description,Debit,Credit,Balance,Category
                11/19/2026,Unambiguous MDY,10,,90,
                12/11/2026,Ambiguous MDY,20,,70,
            """.trimIndent(),
            "MDY"
        )
        assertEquals("2026-12-11", mdy.transactions.first { it.description == "Ambiguous MDY" }.dateIso)
        assertEquals("2026-12-11", DayBookParserAndHygiene.parseToIsoDate("12/11/2026"))
        assertEquals("0000-00-00", DayBookParserAndHygiene.parseToIsoDate("N/A"))
        assertEquals("0000-00-00", DayBookParserAndHygiene.parseToIsoDate("2026-02-30"))
        assertEquals("0000-00-00", DayBookParserAndHygiene.parseToIsoDate("11/31/2026"))

        val invalidRow = DayBookParserAndHygiene.parseCsvOrTsvDebitSheet(
            """
                Transaction Date,Description,Debit,Credit,Balance,Category
                N/A,Malformed date,10,,90,
            """.trimIndent(),
            "Malformed"
        ).transactions.single()
        assertEquals("0000-00-00", invalidRow.dateIso)
    }

    @Test
    fun analyticsUseCalendarMonthThirtyDaysAndConsistentAllAccountDailySpendScope() {
        val today = LocalDate.of(2026, 12, 1)
        val txns = listOf(
            tx("outside", AccountType.DEBIT, "2026-11-01", "Outside window", 1000.0),
            tx("boundary", AccountType.DEBIT, "2026-11-02", "Boundary spend", 200.0),
            tx("yesterday-debit", AccountType.DEBIT, "2026-11-30", "Yesterday debit", 100.0),
            tx("yesterday-card", AccountType.CREDIT, "2026-11-30", "Yesterday card", 50.0),
            tx("yesterday-income", AccountType.DEBIT, "2026-11-30", "Yesterday income", 0.0, credit = 500.0),
            tx("today-debit", AccountType.DEBIT, "2026-12-01", "Today debit", 80.0),
            tx("today-card", AccountType.CREDIT, "2026-12-01", "Today card", 40.0),
            tx("today-income", AccountType.DEBIT, "2026-12-01", "Today income", 0.0, credit = 300.0)
        )
        val profile = SecretaryProfile(userName = "Client", monthlySpendBudget = 31_000.0)
        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = txns,
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = profile,
            today = today
        )

        assertEquals("2026-12", snapshot.currentMonthKey)
        assertEquals(80.0, snapshot.currentMonthExpense, 0.01)
        assertEquals(380.0, snapshot.last30DaysExpense, 0.01)
        assertEquals(120.0, snapshot.todaySpend, 0.01)
        assertEquals(150.0, snapshot.yesterdaySpend, 0.01)
        assertEquals(120.0, snapshot.dailyExpenses14d.last().totalSpend, 0.01)
        assertEquals(150.0, snapshot.dailyExpenses14d[snapshot.dailyExpenses14d.lastIndex - 1].totalSpend, 0.01)

        val dossier = ExecutiveAnalyticsEngine.buildGemmaDossier(snapshot, profile, txns, today = today)
        assertTrue(dossier.contains("Today (2026-12-01) Spending: Rs. 120.00 (2 txns)"))
        assertTrue(dossier.contains("Yesterday (2026-11-30) Spending: Rs. 150.00 (2 txns)"))
        val todayDossierRows = dossier.substringAfter("- Today (2026-12-01) Spending:")
            .substringBefore("- Yesterday (2026-11-30) Spending:")
        assertTrue(todayDossierRows.contains("Today card"))
        assertFalse(todayDossierRows.contains("Today income"))

        val verifiedFacts = ExecutiveAnalyticsEngine.buildVerifiedFactsBlock(
            "How much did I spend today?",
            snapshot,
            profile,
            txns,
            today = today
        )
        val deterministic = ExecutiveAnalyticsEngine.buildDeterministicReply(
            "How much did I spend today?",
            snapshot,
            profile,
            txns,
            today = today
        )
        for (reply in listOf(verifiedFacts, deterministic)) {
            assertTrue(reply.contains("Rs. 120.00 spent"))
            assertTrue(reply.contains("Today debit"))
            assertTrue(reply.contains("Today card"))
            assertFalse(reply.contains("Today income"))
        }

        val busyDayRows = (1..12).map { index ->
            tx(
                "busy-$index",
                if (index % 2 == 0) AccountType.CREDIT else AccountType.DEBIT,
                today.toString(),
                "Daily item $index",
                index * 10.0
            )
        }
        val busyDaySnapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            busyDayRows,
            SsfSummary(),
            emptyList(),
            FinancialHygieneReport(),
            emptyList(),
            emptyMap(),
            profile,
            today = today
        )
        val busyDayDossier = ExecutiveAnalyticsEngine.buildGemmaDossier(
            busyDaySnapshot,
            profile,
            busyDayRows,
            today = today
        )
        val busyDaySection = busyDayDossier.substringAfter("- Today (2026-12-01) Spending:")
            .substringBefore("- Yesterday (2026-11-30) Spending:")
        assertTrue(busyDaySection.startsWith(" Rs. 780.00 (12 txns)"))
        assertEquals(12, Regex("Daily item ").findAll(busyDaySection).count())
    }

    @Test
    fun alcoholKeywordsAvoidSubstringFalsePositivesAndCategoryItemQueriesIntersect() {
        val foodTransactions = listOf(
            tx("burger", AccountType.DEBIT, "2026-11-20", "Burger House", 700.0, category = "Food & Dining"),
            tx("other-food", AccountType.DEBIT, "2026-11-21", "Other restaurant", 300.0, category = "Food & Dining")
        )
        val foodResult = LedgerQueryEngine.tryAnswerQuery(
            "How much did I spend on food and dining at Burger House in November?",
            foodTransactions,
            "Rs.",
            LocalDate.of(2026, 11, 30)
        )
        assertNotNull(foodResult)
        assertEquals(700.0, foodResult!!.totalAmount, 0.01)

        val alcoholTransactions = listOf(
            tx("ginger", AccountType.DEBIT, "2026-11-20", "Ginger Tea", 10.0, category = "Groceries"),
            tx("barber", AccountType.DEBIT, "2026-11-20", "Barber Shop", 20.0, category = "Personal & Lifestyle"),
            tx("bargain", AccountType.DEBIT, "2026-11-20", "Bargain Books", 30.0, category = "Personal & Lifestyle"),
            tx("rummy", AccountType.DEBIT, "2026-11-20", "Rummy Game", 40.0, category = "Entertainment"),
            tx("public", AccountType.DEBIT, "2026-11-20", "Public Library", 45.0, category = "Education"),
            tx("gin", AccountType.DEBIT, "2026-11-20", "Gin", 50.0, category = "Other"),
            tx("bar", AccountType.DEBIT, "2026-11-20", "Bar", 60.0, category = "Other"),
            tx("rum", AccountType.DEBIT, "2026-11-20", "Rum", 70.0, category = "Other"),
            tx("beer", AccountType.DEBIT, "2026-11-20", "Beer", 80.0, category = "Other"),
            tx("wine", AccountType.DEBIT, "2026-11-20", "Wine", 90.0, category = "Other")
        )
        val alcoholResult = LedgerQueryEngine.tryAnswerQuery(
            "How much did I spend on alcohol in November?",
            alcoholTransactions,
            "Rs.",
            LocalDate.of(2026, 11, 30)
        )
        assertNotNull(alcoholResult)
        assertEquals(350.0, alcoholResult!!.totalAmount, 0.01)

        val legacySpellings = listOf(
            tx("cigare", AccountType.DEBIT, "2026-11-20", "cigare", 55.0, category = "Tobacco & Alcohol"),
            tx("cigarrette", AccountType.DEBIT, "2026-11-20", "cigarrette", 65.0, category = "Tobacco & Alcohol"),
            tx("alcoholic", AccountType.DEBIT, "2026-11-20", "alcoholic drink", 75.0, category = "Other")
        )
        val cigaretteResult = LedgerQueryEngine.tryAnswerQuery(
            "How much did I spend on cigarettes in November?",
            legacySpellings,
            "Rs.",
            LocalDate.of(2026, 11, 30)
        )
        assertNotNull(cigaretteResult)
        assertEquals(120.0, cigaretteResult!!.totalAmount, 0.01)
        val alcoholicResult = LedgerQueryEngine.tryAnswerQuery(
            "How much did I spend on alcohol in November?",
            legacySpellings,
            "Rs.",
            LocalDate.of(2026, 11, 30)
        )
        assertNotNull(alcoholicResult)
        assertEquals(75.0, alcoholicResult!!.totalAmount, 0.01)
    }

    @Test
    fun writeResponsesRequireExplicitOkAndUseFreshBalanceWhenPresent() {
        val duplicateResponse = DayBookSyncClient.parseWriteResponse(
            """{"ok":true,"message":"Duplicate skipped"}"""
        )
        assertEquals("Duplicate skipped", duplicateResponse.message)
        assertEquals(null, duplicateResponse.balance)

        val successResponse = DayBookSyncClient.parseWriteResponse(
            """{"ok":true,"message":"Added","balance":8123.45}"""
        )
        assertEquals(8123.45, successResponse.balance!!, 0.001)

        for (invalid in listOf(
            """{"ok":false,"error":"Sheet not found"}""",
            """{"message":"Added"}""",
            """{"ok":"true"}""",
            """not JSON"""
        )) {
            assertTrue(invalid, runCatching { DayBookSyncClient.parseWriteResponse(invalid) }.isFailure)
        }

        assertEquals(8000.0, DayBookSyncClient.resolveStartingBalance(8000.0, 7000.0), 0.001)
        assertEquals(7000.0, DayBookSyncClient.resolveStartingBalance(null, 7000.0), 0.001)
        assertEquals(7900.0, DayBookSyncClient.computeNextBalance(8000.0, 100.0, true), 0.001)
        assertEquals(8100.0, DayBookSyncClient.computeNextBalance(8000.0, 100.0, false), 0.001)
        val failedRefresh = DayBookSyncClient.manualWritePreflight(true, "https://script.example", false)
        assertFalse(failedRefresh.shouldPushRemote)
        assertTrue(failedRefresh.localOnlyMessage.orEmpty().contains("Saved locally only"))
        assertTrue(failedRefresh.localOnlyMessage.orEmpty().contains("was not pushed"))
        assertTrue(DayBookSyncClient.manualWritePreflight(true, "https://script.example", true).shouldPushRemote)
        assertFalse(DayBookSyncClient.manualWritePreflight(false, "", false).shouldPushRemote)
    }

    @Test
    fun ssfAshadBoundaryCoverageAndCustomOutlaysUseRemainingHorizonAndLumpSum() {
        val profile = SecretaryProfile(
            userName = "Client",
            ssfLoanAnnualRatePct = 4.70,
            ssfSavingsReturnRatePct = 3.20,
            ssfTargetMonths = 24
        )
        val ssf = SsfSummary(
            duePrincipal = 250_000.0,
            accountInterest = 20_000.0,
            totalDueAmount = 270_000.0
        )
        fun plan(today: LocalDate, selectedProfile: SecretaryProfile = profile) =
            SsfLoanPayoffPlanner.buildPlan(ssf, selectedProfile, 50_000.0, 25_000.0, 0.0, today)!!

        assertEquals("2026-07-15", plan(LocalDate.of(2026, 7, 8)).nextAshadEndIso)
        assertEquals("2026-07-15", plan(LocalDate.of(2026, 7, 9)).nextAshadEndIso)
        assertEquals("2026-07-15", plan(LocalDate.of(2026, 7, 15)).nextAshadEndIso)
        assertEquals(0, plan(LocalDate.of(2026, 7, 15)).daysToAshadEnd)
        assertEquals("2027-07-15", plan(LocalDate.of(2026, 7, 16)).nextAshadEndIso)
        assertTrue(plan(LocalDate.of(2026, 1, 1)).monthsToAshadEnd < 12)

        val nearDeadline = LocalDate.of(2026, 7, 14)
        val basePlan = plan(nearDeadline)
        val longPlan = SsfLoanPayoffPlanner.evaluateCustomRequest(
            basePlan,
            SsfLoanPayoffPlanner.CustomQueryRequest(requestedMonths = 180),
            "Rs.",
            25_000.0,
            nearDeadline
        )
        assertFalse("One remaining monthly payment cannot cover the accrued FY interest.", longPlan.annualPaymentCoversAshadInterest)

        val lumpPlan = SsfLoanPayoffPlanner.evaluateCustomRequest(
            basePlan,
            SsfLoanPayoffPlanner.CustomQueryRequest(requestedMonths = 180, requestedLumpSum = 20_000.0),
            "Rs.",
            25_000.0,
            nearDeadline
        )
        assertTrue("The custom lump clears accrued interest before Ashad.", lumpPlan.annualPaymentCoversAshadInterest)
        assertEquals(1, lumpPlan.ashadPaymentMonths)
        assertEquals(32.19, lumpPlan.projectedAshadInterest, 0.01)
        assertEquals(20_000.0 + lumpPlan.monthlyPayment * 180, lumpPlan.totalCashOutlay, 0.05)

        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = ssf,
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = profile,
            today = nearDeadline
        )
        val reply = ExecutiveAnalyticsEngine.buildDeterministicReply(
            userQuery = "How much to pay for my SSF loan in 180 months with Rs. 20,000 lump sum?",
            snapshot = snapshot,
            profile = profile,
            transactions = emptyList(),
            today = nearDeadline
        )
        val ashadCheck = reply.lineSequence().first { it.startsWith("• Ashad-End Check:") }
        assertTrue(ashadCheck.contains("1 month;"))
        assertTrue(ashadCheck.contains("Rs. 32.19"))
        assertFalse(ashadCheck.contains("/yr"))
        assertFalse(ashadCheck.contains("Rs. 20,032.19"))

        val caseA = SsfLoanPayoffPlanner.evaluateCustomRequest(
            basePlan,
            SsfLoanPayoffPlanner.CustomQueryRequest(requestedMonths = 12, requestedLumpSum = 50_000.0),
            "Rs.",
            25_000.0,
            nearDeadline
        )
        assertEquals(50_000.0 + caseA.monthlyPayment * 12, caseA.totalCashOutlay, 0.05)

        val caseB = SsfLoanPayoffPlanner.evaluateCustomRequest(
            basePlan,
            SsfLoanPayoffPlanner.CustomQueryRequest(requestedMonthlyPayment = 20_000.0, requestedLumpSum = 5_000.0),
            "Rs.",
            25_000.0,
            nearDeadline
        )
        val expectedCaseBPayments = simulateOutlay(
            principal = 250_000.0,
            accruedInterest = 15_000.0,
            annualRatePct = 4.70,
            monthlyPayment = 20_000.0
        )
        assertEquals(5_000.0 + expectedCaseBPayments, caseB.totalCashOutlay, 0.05)

        val caseC = SsfLoanPayoffPlanner.evaluateCustomRequest(
            basePlan,
            SsfLoanPayoffPlanner.CustomQueryRequest(requestedLumpSum = 50_000.0),
            "Rs.",
            25_000.0,
            nearDeadline
        )
        assertEquals(
            50_000.0 + caseC.monthlyPayment * basePlan.selectedTargetMonths,
            caseC.totalCashOutlay,
            0.05
        )

        val accrued = 2_000.0
        val required = SsfLoanPayoffPlanner.requiredMonthlyPayment(100_000.0, accrued, 4.70, 24)
        assertEquals(
            24,
            SsfLoanPayoffPlanner.estimateMonthsToPayoff(100_000.0, 4.70, required, accrued)
        )
    }

    private fun tx(
        id: String,
        account: AccountType,
        date: String,
        description: String,
        debit: Double,
        credit: Double = 0.0,
        category: String = "Food & Dining"
    ) = TransactionRecord(
        id = id,
        accountType = account,
        dateIso = date,
        rawDate = date,
        description = description,
        normalizedDescription = description,
        debit = debit,
        credit = credit,
        balance = 0.0,
        category = category
    )

    private fun simulateOutlay(
        principal: Double,
        accruedInterest: Double,
        annualRatePct: Double,
        monthlyPayment: Double
    ): Double {
        val monthlyRate = annualRatePct / 100.0 / 12.0
        var balance = principal
        var accrued = accruedInterest
        var months = 0
        var total = 0.0
        while ((balance > 0.01 || accrued > 0.01) && months < SsfLoanPayoffPlanner.MAX_TARGET_MONTHS) {
            val interest = balance * monthlyRate
            val due = balance + accrued + interest
            val payment = minOf(monthlyPayment, due)
            total += payment
            val interestNeeded = accrued + interest
            if (payment >= interestNeeded) {
                balance = (balance - (payment - interestNeeded)).coerceAtLeast(0.0)
                accrued = 0.0
            } else {
                accrued = (interestNeeded - payment).coerceAtLeast(0.0)
            }
            months++
        }
        return DayBookParserAndHygiene.round2(total)
    }
}
