package com.personalsecretary.app.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.pow

/**
 * Deterministic payoff calculator & advisory coach for Nepal Social Security Fund (SSF)
 * Special Loan (विशेष सापटी).
 *
 * Official FY 2083/84 SSF Nepal reference parameters (configurable in profile):
 * - Special Loan interest rate: 4.70% p.a. (reducing balance on principal)
 * - Old-Age / Retirement savings return: 3.20% p.a. (net spread 1.50% p.a.)
 * - Penal interest on overdue annual interest past Ashad end (~July 15): +1.00% p.a.
 * - Prepayment penalty: 0% (partial or full principal repayment allowed anytime via SSF portal)
 */
object SsfLoanPayoffPlanner {

    const val DEFAULT_LOAN_RATE_PCT = 4.70
    const val DEFAULT_SAVINGS_RETURN_PCT = 3.20
    const val PENAL_RATE_ADDON_PCT = 1.00

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val monthYearFmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    fun buildPlan(
        ssf: SsfSummary,
        profile: SecretaryProfile,
        investableSurplus: Double,
        monthlyNetSurplusEstimate: Double,
        tobaccoAlcohol30d: Double,
        today: LocalDate = LocalDate.now()
    ): SsfLoanPayoffPlan? {
        val principal = ssf.duePrincipal.coerceAtLeast(0.0)
        val accrued = ssf.accountInterest.coerceAtLeast(0.0)
        val totalDueNow = if (ssf.totalDueAmount > 0.0) ssf.totalDueAmount else DayBookParserAndHygiene.round2(principal + accrued)
        if (principal <= 0.0 && totalDueNow <= 0.0) return null

        val loanRatePct = profile.ssfLoanAnnualRatePct.coerceIn(0.5, 25.0)
        val savingsRatePct = profile.ssfSavingsReturnRatePct.coerceIn(0.0, 20.0)
        val netSpreadPct = DayBookParserAndHygiene.round2(loanRatePct - savingsRatePct)

        // Nepal FY closes at Ashad end (~July 15). Always find the upcoming July 15 deadline.
        val ashadThisYear = LocalDate.of(today.year, 7, 15)
        val nextAshad = if (!today.isAfter(ashadThisYear.minusDays(7))) {
            ashadThisYear
        } else {
            LocalDate.of(today.year + 1, 7, 15)
        }
        val daysToAshad = ChronoUnit.DAYS.between(today, nextAshad).toInt().coerceAtLeast(1)
        val monthsToAshad = ceil(daysToAshad / 30.4375).toInt().coerceIn(1, 12)

        val dailyInterestNow = DayBookParserAndHygiene.round2(principal * (loanRatePct / 100.0) / 365.0)
        val monthlyInterestNow = DayBookParserAndHygiene.round2(principal * (loanRatePct / 100.0) / 12.0)

        // User-selected optional lump sum: clears accrued interest first, then cuts principal
        val maxPayableNow = totalDueNow
        val lumpSum = profile.ssfPlannedLumpSum.coerceIn(0.0, maxPayableNow)
        val accruedRemaining = (accrued - lumpSum).coerceAtLeast(0.0)
        val lumpLeftForPrincipal = (lumpSum - accrued).coerceAtLeast(0.0)
        val remainingPrincipal = DayBookParserAndHygiene.round2((principal - lumpLeftForPrincipal).coerceAtLeast(0.0))
        val dailyInterestAfter = DayBookParserAndHygiene.round2(remainingPrincipal * (loanRatePct / 100.0) / 365.0)

        val projectedInterestByAshad = DayBookParserAndHygiene.round2(
            accruedRemaining + (dailyInterestAfter * daysToAshad)
        )
        val monthlyInterestOnlyForAshad = DayBookParserAndHygiene.round2(
            projectedInterestByAshad / monthsToAshad.coerceAtLeast(1)
        )

        // Baseline 36-month future interest (for "interest saved" comparison)
        val baseline36Interest = computeScenario(
            label = "36 Months",
            months = 36,
            remainingPrincipal = remainingPrincipal,
            accruedRemaining = accruedRemaining,
            annualRatePct = loanRatePct,
            baseline36Interest = 0.0,
            monthlyCapacity = monthlyNetSurplusEstimate,
            today = today
        ).totalFutureInterest

        val presetMonthPairs = buildList {
            if (monthsToAshad in 2..11) {
                add("By Ashad (${monthsToAshad}m)" to monthsToAshad)
            }
            listOf(12, 18, 24, 36).forEach { m ->
                if (none { it.second == m }) {
                    add("${m} Months" to m)
                }
            }
        }

        val scenarios = presetMonthPairs.map { (label, m) ->
            computeScenario(
                label = label,
                months = m,
                remainingPrincipal = remainingPrincipal,
                accruedRemaining = accruedRemaining,
                annualRatePct = loanRatePct,
                baseline36Interest = baseline36Interest,
                monthlyCapacity = monthlyNetSurplusEstimate,
                today = today
            )
        }

        val targetMonths = profile.ssfTargetMonths.coerceIn(1, 60)
        val selectedScenario = scenarios.firstOrNull { it.months == targetMonths }
            ?: computeScenario(
                label = "$targetMonths Months",
                months = targetMonths,
                remainingPrincipal = remainingPrincipal,
                accruedRemaining = accruedRemaining,
                annualRatePct = loanRatePct,
                baseline36Interest = baseline36Interest,
                monthlyCapacity = monthlyNetSurplusEstimate,
                today = today
            )

        // Clara's tailored recommendation using real liquid surplus + monthly cash capacity
        val recommendedLump = when {
            investableSurplus >= 120_000.0 && principal >= 100_000.0 -> 50_000.0
            investableSurplus >= 60_000.0 && principal >= 50_000.0 -> 25_000.0
            investableSurplus >= 25_000.0 && accrued > 0.0 -> DayBookParserAndHygiene.round2(accrued)
            else -> 0.0
        }.coerceAtMost(totalDueNow)

        val recommendedMonths = when {
            remainingPrincipal <= 0.0 -> 1
            monthlyNetSurplusEstimate >= 28_000.0 -> 12
            monthlyNetSurplusEstimate >= 16_000.0 -> 18
            monthlyNetSurplusEstimate >= 10_000.0 -> 24
            else -> 24
        }
        val recPrincipalAfter = (principal - (recommendedLump - accrued).coerceAtLeast(0.0)).coerceAtLeast(0.0)
        val recAccruedAfter = (accrued - recommendedLump).coerceAtLeast(0.0)
        val recScenario = computeScenario(
            label = "${recommendedMonths}m Recommended",
            months = recommendedMonths,
            remainingPrincipal = recPrincipalAfter,
            accruedRemaining = recAccruedAfter,
            annualRatePct = loanRatePct,
            baseline36Interest = baseline36Interest,
            monthlyCapacity = monthlyNetSurplusEstimate,
            today = today
        )

        val c = profile.currencySymbol
        val headline = if (remainingPrincipal <= 0.0) {
            "A ${ExecutiveAnalyticsEngine.formatMoney(c, lumpSum)} payment clears your entire SSF Special Loan immediately!"
        } else {
            "Pay ${ExecutiveAnalyticsEngine.formatMoney(c, selectedScenario.monthlyPayment)}/month to clear your SSF loan by ${selectedScenario.payoffDateLabel} (at ${String.format(Locale.US, "%.2f", loanRatePct)}% p.a.)."
        }

        val tips = buildList {
            add(
                "Annual Ashad-end rule ($nextAshad · $daysToAshad days left): clear at least ${ExecutiveAnalyticsEngine.formatMoney(c, projectedInterestByAshad)} in FY interest (~${ExecutiveAnalyticsEngine.formatMoney(c, monthlyInterestOnlyForAshad)}/mo) before mid-July to avoid SSF's +${String.format(Locale.US, "%.0f", PENAL_RATE_ADDON_PCT)}% overdue penalty."
            )
            add(
                "Rate spread: your SSF loan costs ${String.format(Locale.US, "%.2f", loanRatePct)}% p.a. (${ExecutiveAnalyticsEngine.formatMoney(c, dailyInterestNow)}/day) while SSF savings earn ${String.format(Locale.US, "%.2f", savingsRatePct)}% p.a. — every extra rupee paid toward principal earns a guaranteed ${String.format(Locale.US, "%.2f", loanRatePct)}% risk-free return."
            )
            if (recommendedLump >= 25_000.0 && lumpSum == 0.0) {
                val dailySaved = DayBookParserAndHygiene.round2(recommendedLump * (loanRatePct / 100.0) / 365.0)
                add(
                    "Fast-track option: using ${ExecutiveAnalyticsEngine.formatMoney(c, recommendedLump)} from your investable surplus cuts interest by ${ExecutiveAnalyticsEngine.formatMoney(c, dailySaved)}/day and drops a ${recommendedMonths}-month plan to ${ExecutiveAnalyticsEngine.formatMoney(c, recScenario.monthlyPayment)}/mo."
                )
            }
            if (tobaccoAlcohol30d >= 1000.0 && remainingPrincipal > 0.0) {
                val boost = DayBookParserAndHygiene.round2(tobaccoAlcohol30d * 0.40)
                val monthsWithBoost = estimateMonthsToPayoff(
                    principal = remainingPrincipal + accruedRemaining,
                    annualRatePct = loanRatePct,
                    monthlyPayment = selectedScenario.monthlyPayment + boost
                )
                val monthsSaved = (selectedScenario.months - monthsWithBoost).coerceAtLeast(0)
                if (monthsSaved >= 1) {
                    add(
                        "Habit boost: redirecting 40% of 30d Tobacco & Alcohol spend (+${ExecutiveAnalyticsEngine.formatMoney(c, boost)}/mo) finishes your SSF loan $monthsSaved month${if (monthsSaved == 1) "" else "s"} earlier."
                    )
                }
            }
            add(
                "Zero prepayment fee: SSF lets you make extra partial principal deposits anytime via the SSF portal/app, and you can re-apply the next day once cleared."
            )
        }

        return SsfLoanPayoffPlan(
            annualLoanRatePct = loanRatePct,
            annualSavingsReturnPct = savingsRatePct,
            netBorrowingSpreadPct = netSpreadPct,
            penalRatePct = PENAL_RATE_ADDON_PCT,
            duePrincipal = principal,
            currentAccruedInterest = accrued,
            totalDueNow = totalDueNow,
            appliedLumpSum = lumpSum,
            remainingPrincipalAfterLumpSum = remainingPrincipal,
            dailyInterestNow = dailyInterestNow,
            dailyInterestAfterLumpSum = dailyInterestAfter,
            monthlyInterestNow = monthlyInterestNow,
            nextAshadEndIso = nextAshad.format(isoFmt),
            daysToAshadEnd = daysToAshad,
            monthsToAshadEnd = monthsToAshad,
            projectedInterestByAshadEnd = projectedInterestByAshad,
            monthlyInterestOnlyForAshad = monthlyInterestOnlyForAshad,
            selectedTargetMonths = targetMonths,
            selectedScenario = selectedScenario,
            scenarios = scenarios,
            recommendedLumpSum = recommendedLump,
            recommendedMonthlyPayment = recScenario.monthlyPayment,
            recommendedMonths = recommendedMonths,
            claraHeadline = headline,
            claraTips = tips
        )
    }

    internal fun computeScenario(
        label: String,
        months: Int,
        remainingPrincipal: Double,
        accruedRemaining: Double,
        annualRatePct: Double,
        baseline36Interest: Double,
        monthlyCapacity: Double,
        today: LocalDate
    ): SsfPayoffScenario {
        val safeMonths = months.coerceAtLeast(1)
        if (remainingPrincipal <= 0.0 && accruedRemaining <= 0.0) {
            return SsfPayoffScenario(
                label = label,
                months = 0,
                monthlyPayment = 0.0,
                totalFutureInterest = 0.0,
                totalCashOutlay = 0.0,
                interestSavedVs36m = DayBookParserAndHygiene.round2(baseline36Interest),
                payoffDateLabel = today.format(monthYearFmt),
                affordabilityLabel = "Paid Off"
            )
        }

        val monthlyRate = (annualRatePct / 100.0) / 12.0
        val principalEmi = if (remainingPrincipal <= 0.0) {
            0.0
        } else if (monthlyRate <= 0.0) {
            remainingPrincipal / safeMonths
        } else {
            val factor = (1.0 + monthlyRate).pow(safeMonths.toDouble())
            remainingPrincipal * (monthlyRate * factor) / (factor - 1.0)
        }
        // Spread any remaining already-accrued interest evenly across the payoff horizon
        val monthlyPay = DayBookParserAndHygiene.round2(principalEmi + (accruedRemaining / safeMonths))
        val totalOutlay = DayBookParserAndHygiene.round2(monthlyPay * safeMonths)
        val futureInterest = DayBookParserAndHygiene.round2((totalOutlay - remainingPrincipal - accruedRemaining).coerceAtLeast(0.0))
        val savedVs36 = DayBookParserAndHygiene.round2((baseline36Interest - futureInterest).coerceAtLeast(0.0))
        val payoffDate = today.plusMonths(safeMonths.toLong()).format(monthYearFmt)

        val affordability = when {
            monthlyCapacity <= 0.0 -> when {
                safeMonths >= 24 -> "Balanced"
                safeMonths >= 12 -> "Focused"
                else -> "Aggressive"
            }
            monthlyPay <= monthlyCapacity * 0.45 -> "Comfortable"
            monthlyPay <= monthlyCapacity * 0.75 -> "Balanced"
            else -> "Stretch"
        }

        return SsfPayoffScenario(
            label = label,
            months = safeMonths,
            monthlyPayment = monthlyPay,
            totalFutureInterest = futureInterest,
            totalCashOutlay = totalOutlay,
            interestSavedVs36m = savedVs36,
            payoffDateLabel = payoffDate,
            affordabilityLabel = affordability
        )
    }

    internal fun estimateMonthsToPayoff(
        principal: Double,
        annualRatePct: Double,
        monthlyPayment: Double
    ): Int {
        if (principal <= 0.0) return 0
        val r = (annualRatePct / 100.0) / 12.0
        if (monthlyPayment <= principal * r + 1.0) return 120
        var bal = principal
        var months = 0
        while (bal > 0.5 && months < 120) {
            bal = bal * (1.0 + r) - monthlyPayment
            months++
        }
        return months.coerceAtLeast(1)
    }
}
