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
    const val MAX_TARGET_MONTHS = 180

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val monthYearFmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    data class CustomQueryRequest(
        val requestedMonths: Int? = null,
        val requestedMonthlyPayment: Double? = null,
        val requestedLumpSum: Double? = null,
        val originalPhrase: String = ""
    )

    data class CustomScenarioResult(
        val title: String,
        val durationLabel: String,
        val months: Int,
        val monthlyPayment: Double,
        val appliedLumpSum: Double,
        val remainingPrincipal: Double,
        val dailyInterestAfter: Double,
        val totalFutureInterest: Double,
        val totalCashOutlay: Double,
        val interestDeltaVs36m: Double, // negative = saves vs 36m, positive = extra interest vs 36m
        val payoffDateLabel: String,
        val affordabilityLabel: String,
        val coversMonthlyInterest: Boolean,
        val annualPaymentCoversAshadInterest: Boolean,
        val note: String,
        val ashadPaymentMonths: Int = 0,
        val projectedAshadInterest: Double = 0.0
    )

    private data class AshadCoverage(
        val paymentMonths: Int,
        val projectedInterest: Double,
        val covered: Boolean
    )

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
        val nextAshad = if (!today.isAfter(ashadThisYear)) {
            ashadThisYear
        } else {
            LocalDate.of(today.year + 1, 7, 15)
        }
        val daysToAshad = ChronoUnit.DAYS.between(today, nextAshad).toInt().coerceAtLeast(0)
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

        val targetMonths = profile.ssfTargetMonths.coerceIn(1, MAX_TARGET_MONTHS)
        val selectedScenario = scenarios.firstOrNull { it.months == targetMonths }
            ?: computeScenario(
                label = formatDurationShort(targetMonths),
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
                    principal = remainingPrincipal,
                    annualRatePct = loanRatePct,
                    monthlyPayment = selectedScenario.monthlyPayment + boost,
                    accruedInterest = accruedRemaining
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

        val monthlyPay = requiredMonthlyPayment(
            principal = remainingPrincipal,
            accruedInterest = accruedRemaining,
            annualRatePct = annualRatePct,
            months = safeMonths
        )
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
        monthlyPayment: Double,
        accruedInterest: Double = 0.0
    ): Int {
        if (principal <= 0.0 && accruedInterest <= 0.0) return 0
        for (months in 1..MAX_TARGET_MONTHS) {
            if (requiredMonthlyPayment(principal, accruedInterest, annualRatePct, months) <= monthlyPayment) {
                return months
            }
        }
        return MAX_TARGET_MONTHS + 1
    }

    internal fun requiredMonthlyPayment(
        principal: Double,
        accruedInterest: Double,
        annualRatePct: Double,
        months: Int
    ): Double {
        val safeMonths = months.coerceAtLeast(1)
        val monthlyRate = (annualRatePct / 100.0) / 12.0
        val principalEmi = when {
            principal <= 0.0 -> 0.0
            monthlyRate <= 0.0 -> principal / safeMonths
            else -> {
                val factor = (1.0 + monthlyRate).pow(safeMonths.toDouble())
                principal * (monthlyRate * factor) / (factor - 1.0)
            }
        }
        return DayBookParserAndHygiene.round2(principalEmi + accruedInterest.coerceAtLeast(0.0) / safeMonths)
    }

    fun formatDurationHuman(months: Int): String {
        val m = months.coerceAtLeast(1)
        val yrs = m / 12
        val rem = m % 12
        return when {
            yrs == 0 -> "$m Month${if (m == 1) "" else "s"}"
            rem == 0 -> "$m Months ($yrs yr${if (yrs == 1) "" else "s"})"
            else -> "$m Months (${yrs}y ${rem}m)"
        }
    }

    fun formatDurationShort(months: Int): String {
        val m = months.coerceAtLeast(1)
        return "$m Month${if (m == 1) "" else "s"}"
    }

    /**
     * Parses custom payoff horizons (numeric or English words: "65 months", "sixty-five months",
     * "5 years", "5.5 yrs"), monthly payment budgets ("pay 8,000 per month", "10k/mo"), and
     * optional lump-sum amounts ("with 50k lump sum", "putting 1 lakh now") from a natural query.
     */
    fun parseCustomQuery(userQuery: String): CustomQueryRequest? {
        if (userQuery.isBlank()) return null
        val normalized = normalizeEnglishNumberWords(userQuery.lowercase(Locale.US))

        // 1. Parse requested duration in months (e.g. "65 months", "65-month", "65 mo", "65m")
        var requestedMonths: Int? = null
        var originalPhrase = ""
        val monthMatch = Regex("\\b(\\d{1,3})\\s*(?:-|\\s)*(?:months?|mos?\\.?|m\\b)").find(normalized)
        if (monthMatch != null) {
            val m = monthMatch.groupValues[1].toIntOrNull()
            if (m != null && m in 1..MAX_TARGET_MONTHS) {
                requestedMonths = m
                originalPhrase = monthMatch.value.trim()
            }
        }

        // 2. Parse requested duration in years (e.g. "5 years", "5.5 yrs", "2 and a half years")
        if (requestedMonths == null) {
            val yearMatch = Regex("\\b(\\d{1,2}(?:\\.\\d+)?)\\s*(?:-|\\s)*(?:years?|yrs?\\.?)\\b").find(normalized)
            if (yearMatch != null) {
                val yrs = yearMatch.groupValues[1].toDoubleOrNull()
                if (yrs != null && yrs > 0.0 && yrs <= 15.0) {
                    requestedMonths = kotlin.math.round(yrs * 12.0).toInt().coerceIn(1, MAX_TARGET_MONTHS)
                    originalPhrase = yearMatch.value.trim()
                }
            }
        }

        // 3. Parse requested monthly payment amount (e.g. "pay 10,000 per month", "Rs. 8k/mo", "15000 monthly")
        var requestedMonthlyPay: Double? = null
        val payRegex = Regex(
            "(?:rs\\.?|npr)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|thousand|lakh|lac)?\\s*(?:per\\s*month|a\\s*month|monthly|/\\s*mo(?:nth)?)"
        )
        val payMatch = payRegex.find(normalized)
        if (payMatch != null) {
            val amt = parseAmountWithUnit(payMatch.groupValues[1], payMatch.groupValues[2])
            if (amt != null && amt >= 100.0) {
                requestedMonthlyPay = amt
                if (originalPhrase.isBlank()) originalPhrase = payMatch.value.trim()
            }
        }

        // 4. Parse optional lump sum upfront (e.g. "with 50k lump sum", "50,000 upfront", "lump sum of 1 lakh")
        var requestedLump: Double? = null
        val lumpRegex1 = Regex(
            "(?:rs\\.?|npr)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|thousand|lakh|lac)?\\s*(?:lump\\s*-?\\s*sum|upfront|down\\s*payment|right\\s*now|today)"
        )
        val lumpRegex2 = Regex(
            "(?:lump\\s*-?\\s*sum|upfront|down\\s*payment)\\s*(?:of\\s*)?(?:rs\\.?|npr)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|thousand|lakh|lac)?"
        )
        val lumpMatch = lumpRegex1.find(normalized) ?: lumpRegex2.find(normalized)
        if (lumpMatch != null) {
            val amt = parseAmountWithUnit(lumpMatch.groupValues[1], lumpMatch.groupValues[2])
            if (amt != null && amt >= 500.0) {
                requestedLump = amt
            }
        }

        if (requestedMonths == null && requestedMonthlyPay == null && requestedLump == null) {
            return null
        }
        return CustomQueryRequest(
            requestedMonths = requestedMonths,
            requestedMonthlyPayment = requestedMonthlyPay,
            requestedLumpSum = requestedLump,
            originalPhrase = originalPhrase
        )
    }

    /**
     * Evaluates any custom duration (1..180 months), monthly payment target, or lump-sum query
     * against the live SSF Special Loan balance with 100% deterministic reducing-balance math.
     */
    fun evaluateCustomRequest(
        plan: SsfLoanPayoffPlan,
        request: CustomQueryRequest,
        currency: String,
        monthlyCapacity: Double,
        today: LocalDate = LocalDate.now()
    ): CustomScenarioResult {
        val lump = (request.requestedLumpSum ?: plan.appliedLumpSum).coerceIn(0.0, plan.totalDueNow)
        val accruedRem = (plan.currentAccruedInterest - lump).coerceAtLeast(0.0)
        val lumpForPrincipal = (lump - plan.currentAccruedInterest).coerceAtLeast(0.0)
        val remPrincipal = DayBookParserAndHygiene.round2((plan.duePrincipal - lumpForPrincipal).coerceAtLeast(0.0))
        val dailyAfter = DayBookParserAndHygiene.round2(remPrincipal * (plan.annualLoanRatePct / 100.0) / 365.0)
        val monthlyInterestAfter = DayBookParserAndHygiene.round2(remPrincipal * (plan.annualLoanRatePct / 100.0) / 12.0)

        val baseline36 = computeScenario(
            label = "36 Months",
            months = 36,
            remainingPrincipal = remPrincipal,
            accruedRemaining = accruedRem,
            annualRatePct = plan.annualLoanRatePct,
            baseline36Interest = 0.0,
            monthlyCapacity = monthlyCapacity,
            today = today
        ).totalFutureInterest

        // Case A: User specified a target number of months (e.g. "65 months" or "5 years")
        if (request.requestedMonths != null) {
            val targetMonths = request.requestedMonths.coerceIn(1, MAX_TARGET_MONTHS)
            val sc = computeScenario(
                label = formatDurationHuman(targetMonths),
                months = targetMonths,
                remainingPrincipal = remPrincipal,
                accruedRemaining = accruedRem,
                annualRatePct = plan.annualLoanRatePct,
                baseline36Interest = baseline36,
                monthlyCapacity = monthlyCapacity,
                today = today
            )
            val deltaVs36 = DayBookParserAndHygiene.round2(sc.totalFutureInterest - baseline36)
            val coversMonthly = sc.monthlyPayment > monthlyInterestAfter
            val ashAdCoverage = ashAdCoverage(sc.monthlyPayment, targetMonths, plan, remPrincipal, accruedRem)
            val comparisonNote = when {
                deltaVs36 < -50.0 -> "Saves ${ExecutiveAnalyticsEngine.formatMoney(currency, -deltaVs36)} in interest compared to a 36-month plan."
                deltaVs36 > 50.0 -> "Costs ${ExecutiveAnalyticsEngine.formatMoney(currency, deltaVs36)} more in total interest than a 36-month plan in exchange for lower monthly payments."
                else -> "Matches the 36-month interest profile."
            }
            return CustomScenarioResult(
                title = "Requested Plan — ${formatDurationHuman(targetMonths)}",
                durationLabel = formatDurationHuman(targetMonths),
                months = targetMonths,
                monthlyPayment = sc.monthlyPayment,
                appliedLumpSum = lump,
                remainingPrincipal = remPrincipal,
                dailyInterestAfter = dailyAfter,
                totalFutureInterest = sc.totalFutureInterest,
                totalCashOutlay = DayBookParserAndHygiene.round2(lump + sc.totalCashOutlay),
                interestDeltaVs36m = deltaVs36,
                payoffDateLabel = sc.payoffDateLabel,
                affordabilityLabel = sc.affordabilityLabel,
                coversMonthlyInterest = coversMonthly,
                annualPaymentCoversAshadInterest = ashAdCoverage.covered,
                ashadPaymentMonths = ashAdCoverage.paymentMonths,
                projectedAshadInterest = ashAdCoverage.projectedInterest,
                note = comparisonNote
            )
        }

        // Case B: User specified a monthly payment amount (e.g. "Rs. 6,000/month")
        if (request.requestedMonthlyPayment != null) {
            val monthlyPay = DayBookParserAndHygiene.round2(request.requestedMonthlyPayment)
            val r = (plan.annualLoanRatePct / 100.0) / 12.0
            val totalToClear = remPrincipal + accruedRem
            if (monthlyPay <= monthlyInterestAfter + 1.0 && remPrincipal > 0.0) {
                return CustomScenarioResult(
                    title = "Requested Payment — ${ExecutiveAnalyticsEngine.formatMoney(currency, monthlyPay)}/mo",
                    durationLabel = "Does Not Clear Principal",
                    months = MAX_TARGET_MONTHS + 1,
                    monthlyPayment = monthlyPay,
                    appliedLumpSum = lump,
                    remainingPrincipal = remPrincipal,
                    dailyInterestAfter = dailyAfter,
                    totalFutureInterest = 0.0,
                    totalCashOutlay = 0.0,
                    interestDeltaVs36m = 0.0,
                    payoffDateLabel = "Never at this rate",
                    affordabilityLabel = "Below Interest",
                    coversMonthlyInterest = false,
                    annualPaymentCoversAshadInterest = false,
                    note = "${ExecutiveAnalyticsEngine.formatMoney(currency, monthlyPay)}/mo is at or below monthly interest accrual (${ExecutiveAnalyticsEngine.formatMoney(currency, monthlyInterestAfter)}/mo). Pay above ${ExecutiveAnalyticsEngine.formatMoney(currency, plan.monthlyInterestOnlyForAshad)}/mo to cover Ashad-end FY interest and cut principal."
                )
            }
            // Exact month-by-month reducing-balance simulation (clears accrued interest first)
            var remAcc = accruedRem
            var bal = remPrincipal
            var months = 0
            var totalOutlay = 0.0
            while ((bal > 0.01 || remAcc > 0.01) && months < MAX_TARGET_MONTHS) {
                val monthInterest = bal * r
                val totalDueThisMonth = bal + remAcc + monthInterest
                val payment = minOf(monthlyPay, totalDueThisMonth)
                totalOutlay += payment
                var left = payment
                // Cover current month's interest + prior accrued interest first, remainder cuts principal
                val intNeeded = remAcc + monthInterest
                if (left >= intNeeded) {
                    left -= intNeeded
                    remAcc = 0.0
                    bal = (bal - left).coerceAtLeast(0.0)
                } else {
                    remAcc = (intNeeded - left).coerceAtLeast(0.0)
                }
                months++
            }
            val safeMonths = months.coerceAtLeast(1)
            val futureInt = DayBookParserAndHygiene.round2((totalOutlay - totalToClear).coerceAtLeast(0.0))
            val deltaVs36 = DayBookParserAndHygiene.round2(futureInt - baseline36)
            val payoffDate = today.plusMonths(safeMonths.toLong()).format(monthYearFmt)
            val affordability = when {
                monthlyCapacity <= 0.0 -> if (safeMonths >= 24) "Balanced" else "Focused"
                monthlyPay <= monthlyCapacity * 0.45 -> "Comfortable"
                monthlyPay <= monthlyCapacity * 0.75 -> "Balanced"
                else -> "Stretch"
            }
            val note = if (bal > 1.0) {
                "Exceeds $MAX_TARGET_MONTHS months (15 years); increase your monthly payment to clear sooner."
            } else {
                "Paying ${ExecutiveAnalyticsEngine.formatMoney(currency, monthlyPay)}/mo clears your SSF loan in ${formatDurationHuman(safeMonths)} (by $payoffDate)."
            }
            val ashAdCoverage = ashAdCoverage(monthlyPay, safeMonths, plan, remPrincipal, accruedRem)
            return CustomScenarioResult(
                title = "Requested Payment — ${ExecutiveAnalyticsEngine.formatMoney(currency, monthlyPay)}/mo",
                durationLabel = formatDurationHuman(safeMonths),
                months = safeMonths,
                monthlyPayment = monthlyPay,
                appliedLumpSum = lump,
                remainingPrincipal = remPrincipal,
                dailyInterestAfter = dailyAfter,
                totalFutureInterest = futureInt,
                totalCashOutlay = DayBookParserAndHygiene.round2(lump + totalOutlay),
                interestDeltaVs36m = deltaVs36,
                payoffDateLabel = payoffDate,
                affordabilityLabel = affordability,
                coversMonthlyInterest = true,
                annualPaymentCoversAshadInterest = ashAdCoverage.covered,
                ashadPaymentMonths = ashAdCoverage.paymentMonths,
                projectedAshadInterest = ashAdCoverage.projectedInterest,
                note = note
            )
        }

        // Case C: Lump sum only — recompute selected horizon with requested lump sum
        val sc = computeScenario(
            label = formatDurationHuman(plan.selectedTargetMonths),
            months = plan.selectedTargetMonths,
            remainingPrincipal = remPrincipal,
            accruedRemaining = accruedRem,
            annualRatePct = plan.annualLoanRatePct,
            baseline36Interest = baseline36,
            monthlyCapacity = monthlyCapacity,
            today = today
        )
        val dailySaved = DayBookParserAndHygiene.round2((plan.dailyInterestNow - dailyAfter).coerceAtLeast(0.0))
        val ashAdCoverage = ashAdCoverage(sc.monthlyPayment, plan.selectedTargetMonths, plan, remPrincipal, accruedRem)
        return CustomScenarioResult(
            title = "With ${ExecutiveAnalyticsEngine.formatMoney(currency, lump)} Lump Sum — ${formatDurationHuman(plan.selectedTargetMonths)}",
            durationLabel = formatDurationHuman(plan.selectedTargetMonths),
            months = plan.selectedTargetMonths,
            monthlyPayment = sc.monthlyPayment,
            appliedLumpSum = lump,
            remainingPrincipal = remPrincipal,
            dailyInterestAfter = dailyAfter,
            totalFutureInterest = sc.totalFutureInterest,
            totalCashOutlay = DayBookParserAndHygiene.round2(lump + sc.totalCashOutlay),
            interestDeltaVs36m = DayBookParserAndHygiene.round2(sc.totalFutureInterest - baseline36),
            payoffDateLabel = sc.payoffDateLabel,
            affordabilityLabel = sc.affordabilityLabel,
            coversMonthlyInterest = true,
            annualPaymentCoversAshadInterest = ashAdCoverage.covered,
            ashadPaymentMonths = ashAdCoverage.paymentMonths,
            projectedAshadInterest = ashAdCoverage.projectedInterest,
            note = "A ${ExecutiveAnalyticsEngine.formatMoney(currency, lump)} upfront payment cuts daily interest by ${ExecutiveAnalyticsEngine.formatMoney(currency, dailySaved)}/day (down to ${ExecutiveAnalyticsEngine.formatMoney(currency, dailyAfter)}/day)."
        )
    }

    private fun ashAdCoverage(
        monthlyPayment: Double,
        payoffMonths: Int,
        plan: SsfLoanPayoffPlan,
        remainingPrincipal: Double,
        accruedInterest: Double
    ): AshadCoverage {
        val paymentsBeforeAshad = minOf(payoffMonths, plan.monthsToAshadEnd).coerceAtLeast(0)
        val projectedInterest = DayBookParserAndHygiene.round2(
            accruedInterest.coerceAtLeast(0.0) +
                remainingPrincipal.coerceAtLeast(0.0) * (plan.annualLoanRatePct / 100.0) / 365.0 *
                plan.daysToAshadEnd.coerceAtLeast(0)
        )
        return AshadCoverage(
            paymentMonths = paymentsBeforeAshad,
            projectedInterest = projectedInterest,
            covered = monthlyPayment * paymentsBeforeAshad >= projectedInterest
        )
    }

    private fun parseAmountWithUnit(numStr: String, unit: String): Double? {
        val base = numStr.replace(",", "").toDoubleOrNull() ?: return null
        return when (unit.lowercase(Locale.US)) {
            "k", "thousand" -> base * 1_000.0
            "lakh", "lac" -> base * 100_000.0
            else -> base
        }
    }

    /**
     * Converts English number words (e.g. "sixty-five", "sixty five", "one hundred twenty",
     * "five and a half", "eighteen") into digits so natural voice/text queries parse reliably.
     */
    internal fun normalizeEnglishNumberWords(input: String): String {
        var s = input
            .replace(Regex("\\band\\s+a\\s+half\\b"), ".5")
            .replace(Regex("(\\b(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety))\\s*-\\s*(one|two|three|four|five|six|seven|eight|nine)\\b"), "$1 $2")

        val units = mapOf(
            "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
            "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
            "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
            "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
        )
        val tens = mapOf(
            "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
            "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
        )

        val tokenRegex = Regex(
            "\\b(?:(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred)(?:\\s+(?:and\\s+)?(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred))*)\\b"
        )

        s = tokenRegex.replace(s) { match ->
            val words = match.value.split(Regex("\\s+")).filter { it != "and" }
            var total = 0
            var current = 0
            var valid = false
            for (w in words) {
                when {
                    units.containsKey(w) -> {
                        current += units.getValue(w)
                        valid = true
                    }
                    tens.containsKey(w) -> {
                        current += tens.getValue(w)
                        valid = true
                    }
                    w == "hundred" -> {
                        current = (if (current == 0) 1 else current) * 100
                        valid = true
                    }
                }
            }
            total += current
            if (valid) total.toString() else match.value
        }
        // Join "5 .5" -> "5.5" from "five and a half"
        s = s.replace(Regex("(\\d+)\\s*\\.5\\b"), "$1.5")
        return s
    }
}
