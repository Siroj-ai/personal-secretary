package com.personalsecretary.app

import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.DayBookParserAndHygiene
import com.personalsecretary.app.data.DayBookSyncClient
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.TransactionSplitItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkSplitExpansionTest {

    @Test
    fun inferSheetCategorySeparatesAlcoholCigaretteAndFood() {
        assertEquals("Alcohol", DayBookParserAndHygiene.inferSheetCategory("Khukuri Rum"))
        assertEquals("Alcohol", DayBookParserAndHygiene.inferSheetCategory("Mustang"))
        assertEquals("Cigarette", DayBookParserAndHygiene.inferSheetCategory("cigarette"))
        assertEquals("Cigarette", DayBookParserAndHygiene.inferSheetCategory("Surya 1 pack"))
        assertEquals("Food & Dining", DayBookParserAndHygiene.inferSheetCategory("Chicken Soup"))
        assertEquals("Groceries", DayBookParserAndHygiene.inferSheetCategory("Eggs 1 crate"))
        assertEquals("Transportation", DayBookParserAndHygiene.inferSheetCategory("Pathao ride"))
    }

    @Test
    fun expandBulkDebitTransactionProducesStepByStepRunningBalances() {
        val base = TransactionRecord(
            id = "tx_bulk_1",
            accountType = AccountType.DEBIT,
            dateIso = "2026-12-24",
            rawDate = "12/24/2026",
            description = "1710017504682",
            normalizedDescription = "1710017504682",
            debit = 1675.0,
            credit = 0.0,
            balance = 3956.84,
            category = "Other"
        )
        val splits = listOf(
            TransactionSplitItem("Khukuri Rum", "Alcohol", 1145.0),
            TransactionSplitItem("Chicken Soup", "Food & Dining", 100.0),
            TransactionSplitItem("Cigarette", "Cigarette", 140.0),
            TransactionSplitItem("Mustang", "Alcohol", 290.0)
        )

        val rows = DayBookParserAndHygiene.expandBulkDebitTransaction(
            base = base,
            splits = splits,
            fallbackCategory = "Other"
        )

        assertEquals(4, rows.size)
        assertEquals("Khukuri Rum", rows[0].description)
        assertEquals(4486.84, rows[0].balance, 0.001)
        assertEquals("Alcohol", rows[0].category)

        assertEquals("Chicken Soup", rows[1].description)
        assertEquals(4386.84, rows[1].balance, 0.001)
        assertEquals("Food & Dining", rows[1].category)

        assertEquals("Cigarette", rows[2].description)
        assertEquals(4246.84, rows[2].balance, 0.001)
        assertEquals("Cigarette", rows[2].category)

        assertEquals("Mustang", rows[3].description)
        assertEquals(3956.84, rows[3].balance, 0.001)
        assertEquals("Alcohol", rows[3].category)
        assertTrue(rows.all { it.splits.isEmpty() })
    }

    @Test
    fun expandBulkDebitTransactionAppendsRemainderWhenPartiallySplit() {
        val base = TransactionRecord(
            id = "tx_partial",
            accountType = AccountType.DEBIT,
            dateIso = "2026-12-25",
            rawDate = "12/25/2026",
            description = "Mart Run",
            normalizedDescription = "Mart Run",
            debit = 500.0,
            credit = 0.0,
            balance = 3300.0,
            category = "Groceries"
        )
        val rows = DayBookParserAndHygiene.expandBulkDebitTransaction(
            base = base,
            splits = listOf(
                TransactionSplitItem("Eggs", "Groceries", 300.0),
                TransactionSplitItem("Tea", "Food & Dining", 120.0)
            ),
            fallbackCategory = "Groceries"
        )

        assertEquals(3, rows.size)
        assertEquals(3500.0, rows[0].balance, 0.001)
        assertEquals(3380.0, rows[1].balance, 0.001)
        assertEquals("Mart Run (remainder)", rows[2].description)
        assertEquals(80.0, rows[2].debit, 0.001)
        assertEquals(3300.0, rows[2].balance, 0.001)
        assertEquals("Groceries", rows[2].category)
    }

    @Test
    fun parseWriteResponseReadsExpandedRowsCount() {
        val receipt = DayBookSyncClient.parseWriteResponse(
            """{"ok":true,"message":"Broken down into 4 itemized row(s)","expandedRows":4,"balance":3956.84}"""
        )
        assertEquals(4, receipt.expandedRows)
        assertEquals(3956.84, receipt.balance ?: 0.0, 0.001)
        assertEquals("Broken down into 4 itemized row(s)", receipt.message)
    }
}
