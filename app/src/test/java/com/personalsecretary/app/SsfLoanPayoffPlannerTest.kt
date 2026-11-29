package com.personalsecretary.app

import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfLoanPayoffPlanner
import com.personalsecretary.app.data.SsfSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SsfLoanPayoffPlannerTest {

    @Test
    fun computesExactSsfNepalPayoffScheduleAndAshadDeadline() {
        // Synthetic SSF loan matching Nepal FY 2083/84 rules (4.70% loan, 3.20% savings return)
        val ssf = SsfSummary(
            refundableAmount = 500_000.0,
            contributedMonths = 60,
            pensionAmount = 150_000.0,
            retirementAmount = 300_000.0,
            interestAmount = 50_000.0,
            accruedInterest = 5_000.0,
            loanAppliedPeriod = 4,
            duePrincipal = 250_000.0,
            accountInterest = 3_800.0,
            totalDueAmount = 253_800.0,
            netEquity = 246_200.0,
            netEquityWithAccrued = 251_200.0,
            interestSpread = 1_200.0
        )
        val profile = SecretaryProfile(
            userName = "Client",
            ssfLoanAnnualRatePct = 4.70,
            ssfSavingsReturnRatePct = 3.20,
            ssfTargetMonths = 24,
            ssfPlannedLumpSum = 0.0
        )
        val today = LocalDate.of(2026, 11, 29)

        val plan = SsfLoanPayoffPlanner.buildPlan(
            ssf = ssf,
            profile = profile,
            investableSurplus = 80_000.0,
            monthlyNetSurplusEstimate = 25_000.0,
            tobaccoAlcohol30d = 3_000.0,
            today = today
        )

        assertNotNull(plan)
        plan!!
        assertEquals(4.70, plan.annualLoanRatePct, 0.001)
        assertEquals(1.50, plan.netBorrowingSpreadPct, 0.001)
        assertEquals("2027-07-15", plan.nextAshadEndIso)
        // Daily interest = 250,000 * 0.047 / 365 = 32.19
        assertEquals(32.19, plan.dailyInterestNow, 0.02)
        assertEquals(24, plan.selectedScenario.months)
        // 24m monthly payment should be around Rs. 11,090 (10,934 EMI + 158 accrued/mo)
        assertTrue("24m monthly payment in expected range: ${plan.selectedScenario.monthlyPayment}", plan.selectedScenario.monthlyPayment in 10_800.0..11_400.0)
        // 12m plan saves meaningful interest vs 36m
        val s12 = plan.scenarios.first { it.months == 12 }
        val s36 = plan.scenarios.first { it.months == 36 }
        assertTrue(s12.monthlyPayment > plan.selectedScenario.monthlyPayment)
        assertTrue(s12.totalFutureInterest < s36.totalFutureInterest)
        assertTrue(s12.interestSavedVs36m > 5_000.0)
        assertTrue(plan.claraTips.any { it.contains("Ashad-end") })

        // Verify lump sum reduces remaining principal, daily interest, and monthly payment
        val lumpPlan = SsfLoanPayoffPlanner.buildPlan(
            ssf = ssf,
            profile = profile.copy(ssfPlannedLumpSum = 50_000.0),
            investableSurplus = 80_000.0,
            monthlyNetSurplusEstimate = 25_000.0,
            tobaccoAlcohol30d = 3_000.0,
            today = today
        )!!
        assertTrue(lumpPlan.remainingPrincipalAfterLumpSum < plan.remainingPrincipalAfterLumpSum)
        assertTrue(lumpPlan.dailyInterestAfterLumpSum < plan.dailyInterestNow)
        assertTrue(lumpPlan.selectedScenario.monthlyPayment < plan.selectedScenario.monthlyPayment)

        // Verify ExecutiveAnalyticsEngine exposes SSF payoff figures in verified reply & dossier
        val snap = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = ssf,
            earnings = emptyList(),
            hygiene = com.personalsecretary.app.data.FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = profile,
            today = today
        )
        assertNotNull(snap.ssfPayoffPlan)
        val reply = ExecutiveAnalyticsEngine.buildDeterministicReply(
            userQuery = "How much should I pay for SSF loan to clear it on time?",
            snapshot = snap,
            profile = profile,
            today = today
        )
        assertTrue(reply.contains("4.70%"))
        assertTrue(reply.contains("2027-07-15"))
        assertTrue(reply.contains("Payoff Plan"))
    }

    @Test
    fun parsesAndComputesCustomHorizonsIncluding65MonthsAndWordNumbers() {
        val ssf = SsfSummary(
            refundableAmount = 500_000.0,
            contributedMonths = 60,
            pensionAmount = 150_000.0,
            retirementAmount = 300_000.0,
            interestAmount = 50_000.0,
            accruedInterest = 5_000.0,
            loanAppliedPeriod = 4,
            duePrincipal = 250_000.0,
            accountInterest = 3_800.0,
            totalDueAmount = 253_800.0,
            netEquity = 246_200.0,
            netEquityWithAccrued = 251_200.0,
            interestSpread = 1_200.0
        )
        val profile = SecretaryProfile(
            userName = "Client",
            ssfLoanAnnualRatePct = 4.70,
            ssfSavingsReturnRatePct = 3.20,
            ssfTargetMonths = 65,
            ssfPlannedLumpSum = 0.0
        )
        val today = LocalDate.of(2026, 11, 29)
        val snap = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = ssf,
            earnings = emptyList(),
            hygiene = com.personalsecretary.app.data.FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = profile,
            today = today
        )

        // 65-month target is NOT clamped to 60
        assertEquals(65, snap.ssfPayoffPlan?.selectedTargetMonths)
        assertEquals(65, snap.ssfPayoffPlan?.selectedScenario?.months)

        // Numeric query: "65 months payoff plan"
        val reqNum = SsfLoanPayoffPlanner.parseCustomQuery("65 months payoff plan")
        assertNotNull(reqNum)
        assertEquals(65, reqNum?.requestedMonths)

        // Word-number query: "no sixty-five months payoff plan"
        val reqWords = SsfLoanPayoffPlanner.parseCustomQuery("no sixty-five months payoff plan")
        assertNotNull(reqWords)
        assertEquals(65, reqWords?.requestedMonths)

        val reply65 = ExecutiveAnalyticsEngine.buildVerifiedFactsBlock(
            userQuery = "no sixty-five months payoff plan",
            snapshot = snap,
            profile = profile,
            transactions = emptyList(),
            today = today
        )
        assertTrue("Expected Requested Plan — 65 Months header:\n$reply65", reply65.contains("Requested Plan — 65 Months (5y 5m)"))
        assertTrue("Expected Apr 2032 payoff date:\n$reply65", reply65.contains("Apr 2032"))
        assertTrue("Expected Required Monthly Payment:\n$reply65", reply65.contains("Required Monthly Payment"))

        // Follow-up query without repeating "SSF": "what about 65 months?" with prior SSF context
        val followUpReply = ExecutiveAnalyticsEngine.buildVerifiedFactsBlock(
            userQuery = "what about 65 months?",
            snapshot = snap,
            profile = profile,
            transactions = emptyList(),
            recentContextHint = "SSF Special Loan Payoff Plan",
            today = today
        )
        assertTrue(followUpReply.contains("Requested Plan — 65 Months (5y 5m)"))

        // Years + lump sum query: "5 years payoff plan with 50k lump sum"
        val reqYearsLump = SsfLoanPayoffPlanner.parseCustomQuery("5 years payoff plan with 50k lump sum")
        assertNotNull(reqYearsLump)
        assertEquals(60, reqYearsLump?.requestedMonths)
        assertEquals(50_000.0, reqYearsLump?.requestedLumpSum ?: 0.0, 0.01)

        // Monthly payment budget query: "if I pay 10,000 per month"
        val reqPay = SsfLoanPayoffPlanner.parseCustomQuery("if I pay 10,000 per month")
        assertNotNull(reqPay)
        assertEquals(10_000.0, reqPay?.requestedMonthlyPayment ?: 0.0, 0.01)
        val payResult = SsfLoanPayoffPlanner.evaluateCustomRequest(
            plan = snap.ssfPayoffPlan!!,
            request = reqPay!!,
            currency = "Rs.",
            monthlyCapacity = 25_000.0,
            today = today
        )
        assertTrue(payResult.coversMonthlyInterest)
        assertTrue("10k/mo should clear ~27 months, got ${payResult.months}", payResult.months in 24..30)

        // Below-interest payment warning: "Rs. 500 per month"
        val lowPay = SsfLoanPayoffPlanner.evaluateCustomRequest(
            plan = snap.ssfPayoffPlan,
            request = SsfLoanPayoffPlanner.parseCustomQuery("Rs. 500 per month")!!,
            currency = "Rs.",
            monthlyCapacity = 25_000.0,
            today = today
        )
        assertTrue(!lowPay.coversMonthlyInterest)
    }

    @Test
    fun sanitizesGemmaGpuFp16DurationStutters() {
        val reference = "Requested Plan — 65 Months (5y 5m) | 12 Months | 24 Months | 36 Months"
        val garbled = "The 605-month payoff option is lower than the 124-year plan, or review the 24-year commitment and 6month option."
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(garbled, reference)
        assertTrue("Expected 65-month in: $cleaned", cleaned.contains("65-month"))
        assertTrue("Expected 24-month in: $cleaned", cleaned.contains("24-month"))
        assertTrue("Expected 6-month in: $cleaned", cleaned.contains("6-month"))
        assertTrue("Should not keep 605-month: $cleaned", !cleaned.contains("605-month"))
        assertTrue("Should not keep 124-year: $cleaned", !cleaned.contains("124-year"))
    }
}
