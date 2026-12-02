package com.personalsecretary.app

import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.LedgerQueryEngine
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.TransactionSplitItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LedgerQueryAndBulkSplitTest {

    private val today = LocalDate.of(2026, 11, 30)

    private fun sampleTransactions(): List<TransactionRecord> = listOf(
        // Last year (2025) transactions
        TransactionRecord(
            id = "tx_1",
            accountType = AccountType.DEBIT,
            dateIso = "2025-11-25",
            rawDate = "11/25/2025",
            description = "Cigarette pack",
            normalizedDescription = "Cigarette pack",
            debit = 300.0,
            credit = 0.0,
            balance = 50_000.0,
            category = "Tobacco & Alcohol"
        ),
        TransactionRecord(
            id = "tx_2",
            accountType = AccountType.DEBIT,
            dateIso = "2025-12-10",
            rawDate = "12/10/2025",
            description = "Rum bottle",
            normalizedDescription = "Rum bottle",
            debit = 1_200.0,
            credit = 0.0,
            balance = 48_800.0,
            category = "Tobacco & Alcohol"
        ),
        // Nov 2026 snacks + other food
        TransactionRecord(
            id = "tx_3",
            accountType = AccountType.DEBIT,
            dateIso = "2026-11-12",
            rawDate = "11/12/2026",
            description = "khaja",
            normalizedDescription = "khaja",
            debit = 120.0,
            credit = 0.0,
            balance = 48_680.0,
            category = "Food & Dining"
        ),
        TransactionRecord(
            id = "tx_4",
            accountType = AccountType.DEBIT,
            dateIso = "2026-11-18",
            rawDate = "11/18/2026",
            description = "Restaurant dinner",
            normalizedDescription = "Restaurant dinner",
            debit = 950.0,
            credit = 0.0,
            balance = 47_730.0,
            category = "Food & Dining"
        ),
        // Bulk mart purchase with itemized split breakdown (Groceries + Tobacco & Alcohol + khaja)
        TransactionRecord(
            id = "tx_5",
            accountType = AccountType.DEBIT,
            dateIso = "2026-11-24",
            rawDate = "11/24/2026",
            description = "Supermarket Bulk Run",
            normalizedDescription = "Supermarket Bulk Run",
            debit = 2_500.0,
            credit = 0.0,
            balance = 45_230.0,
            category = "Groceries",
            splits = listOf(
                TransactionSplitItem(label = "Rice & oil", category = "Groceries", amount = 1_400.0),
                TransactionSplitItem(label = "Beer & cigarettes", category = "Tobacco & Alcohol", amount = 650.0),
                TransactionSplitItem(label = "khaja snacks", category = "Food & Dining", amount = 250.0)
            )
        )
    )

    @Test
    fun answersItemAndMonthQueriesWithExactOnlyModeAndSplitPrecision() {
        val txns = sampleTransactions()

        // 1. Named item in November: matches tx_3 (120) + split item "khaja snacks" in tx_5 (250) = 370 (excludes dinner 950!)
        val res = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "My spending For November month on the item named khaja",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(res)
        res!!
        assertEquals(370.0, res.totalAmount, 0.01)
        assertEquals(2, res.entryCount)
        assertFalse(res.exactOnlyMode)
        assertTrue(res.verifiedDetailsBlock.contains("Rs. 370.00"))
        assertTrue(res.verifiedDetailsBlock.contains("[Split item]"))

        // 2. Exact-amount-only phrasing skips long commentary and produces concise exact answer
        val exactRes = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "only tell me exact amount only not other details for the money spent in November for khaja",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(exactRes)
        exactRes!!
        assertTrue(exactRes.exactOnlyMode)
        assertEquals(370.0, exactRes.totalAmount, 0.01)
        assertTrue(exactRes.conciseAnswer.contains("Rs. 370.00"))
    }

    @Test
    fun answersLastYearCompoundCigarettesAndAlcoholQueryWithCoverageNote() {
        val txns = sampleTransactions()

        // Last year (2025): 300 + 1200 = 1500, with explicit note that Day Book starts on 2025-11-25
        val res = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "what was my spending on cigarettes and alcohol last year?",
            transactions = txns,
            currency = "Rs.",
            today = today
        )
        assertNotNull(res)
        res!!
        assertEquals(1_500.0, res.totalAmount, 0.01)
        assertEquals(2, res.entryCount)
        assertNotNull(res.coverageNote)
        assertTrue(res.coverageNote!!.contains("2025-11-25"))
        assertTrue(res.verifiedDetailsBlock.contains("Rs. 1,500.00"))
        // Comparison note includes 2026 YTD (which picks up the Rs. 650 split item!)
        assertNotNull(res.comparisonNote)
        assertTrue(res.comparisonNote!!.contains("Rs. 650.00"))
    }

    @Test
    fun encodesDecodesSplitTagsAndCreditsCategoriesInAnalytics() {
        val splits = listOf(
            TransactionSplitItem("Rice & oil", "Groceries", 1400.0),
            TransactionSplitItem("Beer & cigarettes", "Tobacco & Alcohol", 650.0),
            TransactionSplitItem("khaja snacks", "Food & Dining", 250.0)
        )
        val encoded = DayBookParserAndHygiene.encodeSplitDescription("Supermarket Bulk Run", splits)
        assertTrue(encoded.startsWith("Supermarket Bulk Run [Split:"))

        val (decodedBase, decodedSplits) = DayBookParserAndHygiene.extractSplitsFromDescription(encoded)
        assertEquals("Supermarket Bulk Run", decodedBase)
        assertEquals(3, decodedSplits.size)
        assertEquals("Tobacco & Alcohol", decodedSplits[1].category)
        assertEquals(650.0, decodedSplits[1].amount, 0.01)

        // Verify ExecutiveAnalyticsEngine allocates split amounts + unallocated remainder (200) to exact categories
        val txns = sampleTransactions()
        val snap = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = txns,
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = SecretaryProfile(),
            today = today
        )
        // Tobacco & Alcohol 30d should reflect ONLY the Rs. 650 split item from Nov 24 (not the whole 2,500 bulk bill!)
        assertEquals(650.0, snap.tobaccoAlcohol30d, 0.01)
        // Groceries 30d should be 1,400 split + 200 unallocated remainder = 1,600!
        val groceries = snap.topCategories30d.first { it.category == "Groceries" }
        assertEquals(1_600.0, groceries.amount, 0.01)
        // Food & Dining 30d should be 120 + 950 + 250 = 1,320!
        val food = snap.topCategories30d.first { it.category == "Food & Dining" }
        assertEquals(1_320.0, food.amount, 0.01)
    }

    @Test
    fun cleansStrayGpuFp16ProseDecimalsAnd300DayStutters() {
        val raw = "Review 12026 YTD contributing to expenditure.000.0 total and that.17% of spend, over your 300-day average against daily cap.67 target.6.7. The current 3-day spending is high."
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(raw, "30-day spending breakdown")
        assertFalse("Should fix 12026: $cleaned", cleaned.contains("12026"))
        assertTrue("Expected 2026 in: $cleaned", cleaned.contains("2026"))
        assertFalse("Should strip .000.0: $cleaned", cleaned.contains(".000.0"))
        assertFalse("Should strip .17%: $cleaned", cleaned.contains("that.17%"))
        assertFalse("Should strip cap.67: $cleaned", cleaned.contains("cap.67"))
        assertFalse("Should fix 300-day: $cleaned", cleaned.contains("300-day"))
        assertTrue("Expected 30-day in: $cleaned", cleaned.contains("30-day"))
    }

    @Test
    fun strictReferenceGroundingBlocksHallucinatedOrMergedAmountsWhileKeepingVerifiedFigures() {
        val reference = "Exact Total: Rs. 1,500.00 across 2 entries | 2026 YTD: Rs. 650.00 | Daily Cap: Rs. 1,166.67"
        val hallucinated = "Your spending last year was Rs. 123,3900.00 across 111 entries, and your YTD is Rs. 650.00 (unverified Rs. 99,888.00) while daily cap is Rs. 1,1666.7."
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
            raw = hallucinated,
            referenceText = reference,
            strictReferenceGrounding = true,
            isStreamingPartial = false
        )
        assertFalse("Should block Rs. 123,3900.00: $cleaned", cleaned.contains("123,3900"))
        assertFalse("Should block hallucinated 111 entries clause: $cleaned", cleaned.contains("111 entries"))
        assertFalse("Should block fabricated Rs. 99,888.00: $cleaned", cleaned.contains("99,888"))
        assertTrue("Should keep verified Rs. 650.00: $cleaned", cleaned.contains("Rs. 650.00"))
        assertTrue("Should snap FP16 stutter 1,1666.7 -> Rs. 1,166.67: $cleaned", cleaned.contains("Rs. 1,166.67"))
        assertTrue("Should phrase cleanly with verified figure reference: $cleaned", cleaned.contains("the verified figure above"))
    }

    @Test
    fun repairsGluedAndDroppedDigitIsoDatesAndStripsEchoedVerifiedHeader() {
        val reference = "Ledger Query — Salary & Income (All Time (since 2023-07-18)): Exact Total: Rs. 500,000.00"
        val garbled = """
            Verified Figures
            • Ledger Query — Salary & Income (All Time (since203-7-18)):
            • Data: Your synced Day Boo

            Executive Summary
            • Your income tracked since203-7-18 shows steady inflows.
        """.trimIndent()
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
            raw = garbled,
            referenceText = reference,
            strictReferenceGrounding = true,
            isStreamingPartial = false
        )
        assertFalse("Should strip echoed Verified Figures block: $cleaned", cleaned.contains("Your synced Day Boo"))
        assertFalse("Should fix since203-7-18: $cleaned", cleaned.contains("since203-7-18"))
        assertTrue("Should snap to 'since 2023-07-18': $cleaned", cleaned.contains("since 2023-07-18"))
        assertTrue("Should keep Executive Summary: $cleaned", cleaned.contains("Executive Summary"))
    }

    @Test
    fun parsesSplitItemsTabByUniqueIdWithZeroCrossItemBleedAndCigaretteCategoryMatching() {
        val sampleBootstrapJson = """
            {
              "ok": true,
              "data": {
                "Debit Card": [
                  ["2026-11-20", "Sample Mart Rum + Cigarette Pack", 700, "", 50000, "Split", "TXN-0001", ""],
                  ["2026-11-22", "ACCOUNTFT:Bank Ref 9999", 450, "", 49550, "Cigarette", "TXN-0002", "Cigarette"],
                  ["2026-11-25", "Eggs & Beverage Combo", 800, "", 48750, "Split", "TXN-0003", ""]
                ],
                "Credit Card": [],
                "Social Security Fund": [],
                "Earnings vs Salary": [],
                "Abbreviations": [],
                "Split Items": [
                  ["TXN-0001", "2026-11-20", "Sample Mart Rum + Cigarette Pack", 700, "Rum Bottle", 550, "Alcohol", 700, "Balanced"],
                  ["TXN-0001", "2026-11-20", "Sample Mart Rum + Cigarette Pack", 700, "Cigarette Pack", 150, "Cigarette", 700, "Balanced"],
                  ["TXN-0003", "2026-11-25", "Eggs & Beverage Combo", 800, "Eggs Crate", 500, "Groceries", 800, "Balanced"],
                  ["TXN-0003", "2026-11-25", "Eggs & Beverage Combo", 800, "Mustang Drink", 300, "Alcohol", 800, "Balanced"]
                ]
              }
            }
        """.trimIndent()

        val bundle = DayBookParserAndHygiene.parseAppsScriptBootstrapJson(sampleBootstrapJson, "Split Tab Test")
        assertTrue("Expected hasSplitItemsTab=true", bundle.hasSplitItemsTab)
        assertEquals(3, bundle.transactions.size)
        assertEquals(2, bundle.transactions[0].splits.size)
        assertEquals(0, bundle.transactions[1].splits.size)
        assertEquals(2, bundle.transactions[2].splits.size)

        // 1. Cigarettes-only query: must include TXN-0001 cigarette split (150) + TXN-0002 manual Cigarette override (450) = 600,
        //    and must NOT falsely pull in Rum Bottle (550) from TXN-0001's parent description!
        val cigRes = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "how much did I spend on cigarettes in November?",
            transactions = bundle.transactions,
            currency = "Rs.",
            today = today
        )
        assertNotNull(cigRes)
        assertEquals(600.0, cigRes!!.totalAmount, 0.01)
        assertEquals(2, cigRes.entryCount)

        // 2. Alcohol-only query: must include Rum Bottle (550) + Mustang Drink (300) = 850, NOT Cigarette Pack (150)!
        val alcRes = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "how much did I spend on alcohol in November?",
            transactions = bundle.transactions,
            currency = "Rs.",
            today = today
        )
        assertNotNull(alcRes)
        assertEquals(850.0, alcRes!!.totalAmount, 0.01)
        assertEquals(2, alcRes.entryCount)

        // 3. Combined cigarettes and alcohol query: 550 + 150 + 450 + 300 = 1450 across 4 entries
        val bothRes = LedgerQueryEngine.tryAnswerQuery(
            userQuery = "how much did I spend on cigarettes and alcohol in November?",
            transactions = bundle.transactions,
            currency = "Rs.",
            today = today
        )
        assertNotNull(bothRes)
        assertEquals(1_450.0, bothRes!!.totalAmount, 0.01)
        assertEquals(4, bothRes.entryCount)

        // 4. Analytics snapshot allocates split categories cleanly with zero "Split" bucket and full Tobacco/Alcohol/Cigarette tracking
        val snap = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = bundle.transactions,
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = bundle.hygieneReport,
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = SecretaryProfile(),
            today = today
        )
        assertEquals(1_450.0, snap.tobaccoAlcohol30d, 0.01)
        assertFalse("Split label should not appear as a spending category bucket", snap.topCategories30d.any { it.category == "Split" })
        assertEquals(850.0, snap.topCategories30d.first { it.category == "Alcohol" }.amount, 0.01)
        assertEquals(600.0, snap.topCategories30d.first { it.category == "Cigarette" }.amount, 0.01)
        assertEquals(500.0, snap.topCategories30d.first { it.category == "Groceries" }.amount, 0.01)
    }
}
