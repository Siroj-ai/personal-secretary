package com.personalsecretary.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Deterministic, split-aware financial ledger query engine.
 *
 * Answers arbitrary natural-language questions about spending or income across ANY date range
 * (specific month, last year, this year, explicit year, last N months/days, all time), ANY
 * category (including compound queries like "cigarettes and alcohol"), and ANY item/merchant
 * keyword (e.g. "khaja", "surya", "coffee") — inspecting both single transactions AND itemized
 * bulk split breakdowns.
 */
object LedgerQueryEngine {

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val monthYearFmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    enum class QueryDirection { EXPENSE, INCOME, BOTH }

    data class DateRangeSpec(
        val label: String,
        val startIso: String,
        val endIso: String,
        val isAllTime: Boolean = false,
        val isExplicitPeriod: Boolean = false
    )

    data class MatchedEntry(
        val dateIso: String,
        val label: String,
        val category: String,
        val amount: Double,
        val isCreditCard: Boolean,
        val fromSplit: Boolean
    )

    data class LedgerQueryResult(
        val subjectLabel: String,
        val periodLabel: String,
        val direction: QueryDirection,
        val totalAmount: Double,
        val entryCount: Int,
        val matchedEntries: List<MatchedEntry>,
        val earliestLedgerDate: String?,
        val coverageNote: String?,
        val comparisonNote: String?,
        val exactOnlyMode: Boolean,
        val conciseAnswer: String,
        val verifiedDetailsBlock: String,
        val totalDebitAmount: Double = if (direction == QueryDirection.EXPENSE) totalAmount else 0.0,
        val totalCreditAmount: Double = if (direction == QueryDirection.INCOME) totalAmount else 0.0,
        val debitEntryCount: Int = if (direction == QueryDirection.EXPENSE) entryCount else 0,
        val creditEntryCount: Int = if (direction == QueryDirection.INCOME) entryCount else 0,
        val excludedTerms: List<String> = emptyList(),
        val excludedRowCount: Int = 0
    )

    private val exactOnlyPatterns = listOf(
        "exact amount only",
        "only exact",
        "only tell me exact",
        "tell me exact amount only",
        "just the amount",
        "amount only",
        "just the exact",
        "just the total",
        "just the number",
        "not other details",
        "no other details",
        "without other details",
        "no extra details",
        "without details",
        "only the amount",
        "only amount",
        "no details",
        "short answer only"
    )

    private val monthNameMap = mapOf(
        "january" to 1, "jan" to 1,
        "february" to 2, "feb" to 2,
        "march" to 3, "mar" to 3,
        "april" to 4, "apr" to 4,
        "may" to 5,
        "june" to 6, "jun" to 6,
        "july" to 7, "jul" to 7,
        "august" to 8, "aug" to 8,
        "september" to 9, "sept" to 9, "sep" to 9,
        "october" to 10, "oct" to 10,
        "november" to 11, "nov" to 11,
        "december" to 12, "dec" to 12
    )

    private val cigaretteKeywords = listOf(
        "cigarette", "cigarettes", "cigar", "tobacco", "surya", "smoke", "smoking",
        "shikhar", "sikhar", "marlboro", "pilot", "khukuri filter", "benson", "churot"
    )

    private val alcoholKeywords = listOf(
        "alcohol", "beer", "wine", "rum", "khukuri", "mustang", "soju", "blue diamond",
        "whisky", "whiskey", "vodka", "liquor", "raksi", "tuborg", "carlsberg",
        "gorkha", "barahsinghe", "gin", "tequila", "brandy", "old durbar", "ruslan",
        "signature", "8848", "drinks", "pub", "bar"
    )

    private val categorySynonyms: Map<String, List<String>> = mapOf(
        "Food & Dining" to listOf("food & dining", "food and dining", "food", "dining", "restaurant", "restaurants", "meals"),
        "Groceries" to listOf("groceries", "grocery", "supermarket", "kirana", "vegetables"),
        "Alcohol" to listOf("alcohol"),
        "Cigarette" to listOf("cigarette", "cigarettes"),
        "Transportation" to listOf("transportation", "transport", "fuel", "petrol", "diesel", "taxi", "pathao", "indrive"),
        "Healthcare" to listOf("healthcare", "medical", "medicine", "pharmacy", "hospital", "doctor", "clinic"),
        "Utilities & Subscriptions" to listOf("utilities", "utility", "subscriptions", "subscription", "electricity", "internet", "wifi", "recharge"),
        "Personal & Lifestyle" to listOf("personal & lifestyle", "personal and lifestyle", "lifestyle", "shopping", "clothes", "clothing", "salon", "haircut"),
        "Home & Garden" to listOf("home & garden", "home and garden", "rent", "furniture", "hardware"),
        "Financial & Investments" to listOf("financial & investments", "investments", "bank charges", "fees"),
        "Transfers" to listOf("transfers", "transfer"),
        "Salary & Income" to listOf("salary & income", "salary", "income", "bonus", "earnings")
    )

    private val stopWords = setOf(
        "what", "was", "were", "is", "are", "how", "much", "many", "did", "do", "does", "have", "has",
        "my", "me", "i", "the", "a", "an", "of", "on", "for", "in", "at", "to", "from", "by", "with", "about",
        "spend", "spent", "spending", "expense", "expenses", "expenditure", "cost", "paid", "pay", "money",
        "bought", "buy", "purchase", "purchased", "total", "sum", "amount", "exact", "only", "just",
        "tell", "give", "show", "check", "find", "calculate", "list", "please", "not", "no", "other",
        "details", "detail", "extra", "info", "information", "item", "items", "named", "called", "name",
        "category", "categories", "transaction", "transactions", "entry", "entries", "record", "records",
        "month", "months", "year", "years", "week", "weeks", "day", "days", "date", "time", "times", "all", "whole",
        "last", "this", "past", "previous", "current", "currently", "active", "overall", "ever", "since",
        "till", "until", "now", "so", "far", "upto", "up", "present", "beginning", "start", "starting",
        "combined", "entire", "full", "grand", "gross", "net", "yet", "already", "still", "very", "really", "actually",
        "can", "could", "would", "will", "want", "need", "know", "see", "figure", "figures", "number", "numbers",
        "value", "values", "summary", "report", "history", "data", "kindly", "also", "there", "here", "any", "some",
        "every", "everything", "anything", "much", "many",
        "today", "yesterday", "ytd", "during", "over", "between", "and", "or", "as", "per", "again", "rs", "npr", "rupees",
        "income", "earned", "earn", "received", "receive", "credited", "credit", "credits", "crediting", "deposited",
        "debit", "debits", "debited", "debiting", "withdrawn", "deducted",
        "recorded", "statement", "statements", "book", "books", "sheet", "sheets",
        "inflow", "inflows", "outflow", "outflows", "excluding", "exclude", "except", "without", "minus",
        "clara", "brief", "short", "answer"
    )

    private val exclusionClauseRegex = Regex(
        "\\b(?:excluding|exclude|except|without|minus|not\\s+including)\\s+([^,.;?!]+)",
        RegexOption.IGNORE_CASE
    )
    private val dataSourcePhraseRegex = Regex(
        "\\b(?:as\\s+per\\s+|from\\s+|in\\s+|on\\s+|check\\s+)?(?:my\\s+|the\\s+)?(?:google\\s+sheets?|day\\s*book|database|ledger|records?|books?|sheets?|statements?)(?:\\s+again)?\\b",
        RegexOption.IGNORE_CASE
    )

    internal fun extractExclusionTerms(rawQuery: String): List<String> {
        val ignored = setOf(
            "the", "my", "all", "any", "only", "please", "amount", "amounts", "total", "totals",
            "entry", "entries", "transaction", "transactions", "item", "items", "details", "detail",
            "other", "extra", "sheet", "sheets", "google", "database", "ledger", "time", "times"
        )
        return exclusionClauseRegex.findAll(rawQuery)
            .flatMap { m ->
                m.groupValues[1]
                    .replace(Regex("[()\\[\\]]"), " ")
                    .split(Regex("\\s*(?:,|/|&|\\band\\b|\\bor\\b)\\s*", RegexOption.IGNORE_CASE))
                    .asSequence()
            }
            .map { phrase ->
                phrase.trim()
                    .split(Regex("\\s+"))
                    .filter { tok -> tok.length >= 2 && tok.lowercase(Locale.US) !in ignored }
                    .joinToString(" ")
                    .lowercase(Locale.US)
            }
            .filter { it.length >= 2 }
            .distinct()
            .toList()
    }

    internal fun stripExclusionClauses(rawQuery: String): String =
        exclusionClauseRegex.replace(rawQuery, " ").replace(Regex("\\s{2,}"), " ").trim()

    fun isExactOnlyRequest(userQuery: String): Boolean {
        val q = userQuery
            .replace(Regex("[()\\[\\]]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .lowercase(Locale.US)
        if (exactOnlyPatterns.any { q.contains(it) }) return true
        // Also match "only ... amount", "total ... only", or "amount (...) only"
        val asksForSingleFigure = q.contains("exact") || q.contains("amount") || q.contains("total") || q.contains("debit") || q.contains("credit")
        return q.contains("only") && asksForSingleFigure && (
            q.contains("not other") ||
                q.contains("no other") ||
                q.contains("just") ||
                q.contains("only tell") ||
                q.contains("only show") ||
                q.contains("amount only") ||
                Regex("\\bonly\\s*[.?!]*$").containsMatchIn(q)
            )
    }

    fun isPureFactualLookupRequest(userQuery: String): Boolean {
        val q = userQuery
            .replace(Regex("[()\\[\\]]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .lowercase(Locale.US)
        val analyticalOrActionCues = listOf(
            "advice", "advise", "analy", "suggest", "recommend", "plan", "strategy",
            "why", "how can", "how do i", "how to", "reduce", "cut", "save more",
            "compare", "versus", " vs ", "trend", "breakdown", "category wise", "by category",
            "top ", "highest", "biggest", "most expensive", "average", "avg", "forecast",
            "remind", "schedule", "task", "log ", "add ", "sync", "refresh", "remember"
        )
        return analyticalOrActionCues.none { q.contains(it) }
    }

    fun tryAnswerQuery(
        userQuery: String,
        transactions: List<TransactionRecord>,
        currency: String,
        today: LocalDate = LocalDate.now()
    ): LedgerQueryResult? {
        if (transactions.isEmpty()) return null
        val rawTrimmed = userQuery.trim()
        if (rawTrimmed.isEmpty()) return null

        val excludeTerms = extractExclusionTerms(rawTrimmed)
        val withoutExclusions = stripExclusionClauses(rawTrimmed)
        val q = withoutExclusions
            .replace(Regex("[()\\[\\]]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .lowercase(Locale.US)
        if (q.isEmpty()) return null

        // Never hijack SSF/loan, IPO/NEPSE, email, calendar/schedule, steps/watch, or daily coach presets
        val excludedDomains = listOf(
            "ssf", "loan", "payoff", "ashad", "sapati", "emi",
            "ipo", "nepse", "share", "stock",
            "email", "inbox", "mail", "gmail", "outlook",
            "schedule", "calendar", "meeting", "task", "remind",
            "step", "walk", "calor", "sleep", "heart", "watch",
            "daily expense", "daily spend", "day by day", "daily plan",
            "leak", "leaking", "full financial", "audit", "briefing"
        )
        if (excludedDomains.any { q.contains(it) }) return null

        val qWithoutCreditCard = q.replace(Regex("\\bcredit\\s+card\\b"), "cc_account")
        val isBalanceQuestion = Regex("\\b(?:balance|net\\s+worth|net\\s+position|equity|remaining\\s+balance|current\\s+balance)\\b")
            .containsMatchIn(qWithoutCreditCard)
        val mentionsDebitTotal = !isBalanceQuestion &&
            Regex("\\b(?:debit|debits|debited|debiting|outflow|outflows|withdrawn|deducted)\\b").containsMatchIn(qWithoutCreditCard)
        val mentionsCreditTotal = !isBalanceQuestion &&
            Regex("\\b(?:credit|credits|credited|crediting|inflow|inflows|deposited)\\b").containsMatchIn(qWithoutCreditCard)

        val isIncomeQuery = mentionsCreditTotal ||
            listOf("salary", "income", "earned", "earning", "received", "credited").any { q.contains(it) }
        val isSpendingQuery = mentionsDebitTotal || listOf(
            "spend", "spent", "spending", "expense", "expenses", "expenditure",
            "money", "cost", "paid", "bought", "purchase", "how much", "debited"
        ).any { q.contains(it) }
        val hasNamedItemPhrase = q.contains("item named") || q.contains("named ") || q.contains("called ")

        if (!isIncomeQuery && !isSpendingQuery && !hasNamedItemPhrase) return null

        val direction = when {
            mentionsDebitTotal && mentionsCreditTotal -> QueryDirection.BOTH
            mentionsCreditTotal && !listOf("spend", "spent", "spending", "expense").any { q.contains(it) } -> QueryDirection.INCOME
            isIncomeQuery && !mentionsDebitTotal && !listOf("spend", "spent", "spending", "expense").any { q.contains(it) } -> QueryDirection.INCOME
            else -> QueryDirection.EXPENSE
        }

        val validDates = transactions.mapNotNull { it.dateIso.takeIf { d -> d.length == 10 && d != "0000-00-00" } }
        val earliestLedgerDate = validDates.minOrNull()
        val latestLedgerDate = validDates.maxOrNull() ?: today.format(isoFmt)

        val dateRange = parseDateRange(q, today, earliestLedgerDate, latestLedgerDate)

        // Identify target filter: (A) Tobacco & Alcohol (compound or sub-item), (B) Canonical Category, (C) Exact Item Keyword(s)
        val mentionsCig = cigaretteKeywords.any { containsWordOrStem(q, it) }
        val mentionsAlc = alcoholKeywords.any { containsWordOrStem(q, it) }
        val queryForExtraction = dataSourcePhraseRegex.replace(withoutExclusions, " ")
        val hasExplicitItemFraming = hasNamedItemPhrase ||
            Regex("[\"'][^\"']{2,40}[\"']").containsMatchIn(withoutExclusions) ||
            Regex(
                "\\b(?:on|for)\\s+(?!(?:all|this|last|past|the|my|me|today|yesterday|now|date|total|amount|debit|credit|everything|anything)\\b)[a-z0-9]{2,}",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(queryForExtraction)
        val asksAggregateLedgerTotals = mentionsDebitTotal || mentionsCreditTotal ||
            Regex("\\b(?:whole\\s+total|grand\\s+total|total\\s+amount|total\\s+spend|total\\s+spending|total\\s+expense|total\\s+income|total\\s+debit(?:ed)?|total\\s+credit(?:ed)?)\\b")
                .containsMatchIn(q)

        val defaultAllInPeriodTarget = TargetFilter.AllInPeriod(
            label = when (direction) {
                QueryDirection.BOTH -> "Total Debit & Credit"
                QueryDirection.INCOME -> if (mentionsCreditTotal) "Total Credit" else "Total Income"
                QueryDirection.EXPENSE -> if (mentionsDebitTotal) "Total Debit" else "Total Spending"
            }
        )

        var targetMode: TargetFilter = when {
            mentionsCig && mentionsAlc -> TargetFilter.CategoryOrKeywords(
                label = "Cigarettes & Alcohol (Tobacco & Alcohol)",
                categoryNames = listOf("Tobacco & Alcohol", "Alcohol", "Cigarette"),
                keywords = cigaretteKeywords + alcoholKeywords
            )
            mentionsCig -> TargetFilter.KeywordSubfilter(
                label = "Cigarettes / Tobacco",
                keywords = cigaretteKeywords,
                exactCategories = listOf("Cigarette")
            )
            mentionsAlc -> TargetFilter.KeywordSubfilter(
                label = "Alcohol",
                keywords = alcoholKeywords,
                exactCategories = listOf("Alcohol")
            )
            else -> {
                val matchedCat = matchExplicitCategory(q)
                val extractedKeywords = extractItemKeywords(queryForExtraction)
                when {
                    // Explicit item keywords take priority when the user names an item (e.g. "item named khaja", "for khaja")
                    matchedCat != null && extractedKeywords.isNotEmpty() -> {
                        val itemKeywords = extractItemKeywords(stripCategoryTerms(queryForExtraction, matchedCat))
                        if (itemKeywords.isEmpty()) {
                            TargetFilter.CategoryOnly(label = matchedCat, categoryName = matchedCat)
                        } else {
                            TargetFilter.CategoryAndItem(matchedCat, matchedCat, itemKeywords)
                        }
                    }
                    extractedKeywords.isNotEmpty() -> TargetFilter.ItemKeywords(
                        label = extractedKeywords.joinToString(" "),
                        keywords = extractedKeywords
                    )
                    matchedCat != null -> TargetFilter.CategoryOnly(
                        label = matchedCat,
                        categoryName = matchedCat
                    )
                    (dateRange.isExplicitPeriod || asksAggregateLedgerTotals) && !isSimpleTodayOrYesterday(q) -> defaultAllInPeriodTarget
                    else -> return null
                }
            }
        }

        // Guard against stray unquoted filler words (e.g. "till now", "so far", "in total") being mistaken for a
        // non-existent merchant name and falsely reporting Rs. 0.00 when the user asked for aggregate totals!
        if (targetMode is TargetFilter.ItemKeywords && !hasExplicitItemFraming) {
            val probeDir = if (direction == QueryDirection.BOTH) QueryDirection.EXPENSE else direction
            val probeHits = collectMatches(transactions, probeDir, dateRange, targetMode, excludeTerms)
            val probeCreditHits = if (direction == QueryDirection.BOTH) {
                collectMatches(transactions, QueryDirection.INCOME, dateRange, targetMode, excludeTerms)
            } else emptyList()
            if (probeHits.isEmpty() && probeCreditHits.isEmpty()) {
                if ((dateRange.isExplicitPeriod || asksAggregateLedgerTotals) && !isSimpleTodayOrYesterday(q)) {
                    targetMode = defaultAllInPeriodTarget
                } else {
                    return null
                }
            }
        }

        // If query is ONLY "what was my spending yesterday?" or "today's spend" with no specific item/category, let standard handler show full day breakdown
        if (targetMode is TargetFilter.AllInPeriod && isSimpleTodayOrYesterday(q)) return null

        val coverageNote = if (
            earliestLedgerDate != null &&
            !dateRange.isAllTime &&
            dateRange.startIso < earliestLedgerDate &&
            dateRange.endIso >= earliestLedgerDate
        ) {
            "Your synced Day Book starts on $earliestLedgerDate, so ${dateRange.label} covers $earliestLedgerDate to ${minOf(dateRange.endIso, latestLedgerDate)}."
        } else if (
            earliestLedgerDate != null &&
            !dateRange.isAllTime &&
            dateRange.endIso < earliestLedgerDate
        ) {
            "Your synced Day Book starts on $earliestLedgerDate, so there are no synced rows before that date."
        } else {
            null
        }

        val exactOnly = isExactOnlyRequest(userQuery)
        val exclusionNote = if (excludeTerms.isNotEmpty()) {
            "Excluding: ${excludeTerms.joinToString(", ")}"
        } else null

        if (direction == QueryDirection.BOTH) {
            val debitRes = collectMatchesWithStats(transactions, QueryDirection.EXPENSE, dateRange, targetMode, excludeTerms)
            val creditRes = collectMatchesWithStats(transactions, QueryDirection.INCOME, dateRange, targetMode, excludeTerms)
            val debitTotal = DayBookParserAndHygiene.round2(debitRes.matches.sumOf { it.amount })
            val creditTotal = DayBookParserAndHygiene.round2(creditRes.matches.sumOf { it.amount })
            val netFlow = DayBookParserAndHygiene.round2(creditTotal - debitTotal)
            val debitCount = debitRes.matches.size
            val creditCount = creditRes.matches.size
            val excludedRows = debitRes.excludedCount + creditRes.excludedCount

            val debitCardDebit = DayBookParserAndHygiene.round2(debitRes.matches.filter { !it.isCreditCard }.sumOf { it.amount })
            val creditCardDebit = DayBookParserAndHygiene.round2(debitRes.matches.filter { it.isCreditCard }.sumOf { it.amount })
            val debitCardCredit = DayBookParserAndHygiene.round2(creditRes.matches.filter { !it.isCreditCard }.sumOf { it.amount })
            val creditCardCredit = DayBookParserAndHygiene.round2(creditRes.matches.filter { it.isCreditCard }.sumOf { it.amount })

            val debitStr = ExecutiveAnalyticsEngine.formatMoney(currency, debitTotal)
            val creditStr = ExecutiveAnalyticsEngine.formatMoney(currency, creditTotal)
            val netStr = ExecutiveAnalyticsEngine.formatSignedMoney(currency, netFlow)
            val exclSuffix = if (excludeTerms.isNotEmpty()) " (excluding ${excludeTerms.joinToString(", ")})" else ""

            val conciseAnswer = buildString {
                appendLine("**Total Debit:** $debitStr ($debitCount entries)")
                append("**Total Credit:** $creditStr ($creditCount entries)")
                append("\nNet (Credit − Debit): $netStr · ${dateRange.label}$exclSuffix")
                if (coverageNote != null) append("\n$coverageNote")
            }

            val details = buildString {
                appendLine("Ledger Totals — ${targetMode.label} (${dateRange.label})$exclSuffix:")
                appendLine("• Total Debit (Outflows): $debitStr across $debitCount ${if (debitCount == 1) "entry" else "entries"}")
                appendLine("• Total Credit (Inflows): $creditStr across $creditCount ${if (creditCount == 1) "entry" else "entries"}")
                appendLine("• Net Cash Flow (Credit − Debit): $netStr")
                if (creditCardDebit > 0.0 || creditCardCredit > 0.0) {
                    appendLine("• By Account: Debit Card (${ExecutiveAnalyticsEngine.formatMoney(currency, debitCardDebit)} debit / ${ExecutiveAnalyticsEngine.formatMoney(currency, debitCardCredit)} credit) | Credit Card (${ExecutiveAnalyticsEngine.formatMoney(currency, creditCardDebit)} debit / ${ExecutiveAnalyticsEngine.formatMoney(currency, creditCardCredit)} credit)")
                }
                if (exclusionNote != null) {
                    val omitted = if (excludedRows > 0) " ($excludedRows matching ledger ${if (excludedRows == 1) "row" else "rows"} omitted)" else ""
                    val ssfNote = if (excludeTerms.any { it.contains("ssf") }) "; SSF savings/loan sheet excluded" else ""
                    appendLine("• Filter Applied: $exclusionNote$omitted$ssfNote")
                }
                if (coverageNote != null) {
                    appendLine("• Data Coverage: $coverageNote")
                }
            }.trim()

            return LedgerQueryResult(
                subjectLabel = "${targetMode.label}$exclSuffix",
                periodLabel = dateRange.label,
                direction = QueryDirection.BOTH,
                totalAmount = debitTotal,
                entryCount = debitCount + creditCount,
                matchedEntries = (debitRes.matches + creditRes.matches).sortedBy { it.dateIso },
                earliestLedgerDate = earliestLedgerDate,
                coverageNote = coverageNote,
                comparisonNote = null,
                exactOnlyMode = exactOnly,
                conciseAnswer = conciseAnswer,
                verifiedDetailsBlock = details,
                totalDebitAmount = debitTotal,
                totalCreditAmount = creditTotal,
                debitEntryCount = debitCount,
                creditEntryCount = creditCount,
                excludedTerms = excludeTerms,
                excludedRowCount = excludedRows
            )
        }

        val matchRes = collectMatchesWithStats(transactions, direction, dateRange, targetMode, excludeTerms)
        val matches = matchRes.matches
        val total = DayBookParserAndHygiene.round2(matches.sumOf { it.amount })
        val count = matches.size

        // Compute all-time / current-year comparison when querying a bounded period
        val comparisonNote = if (!dateRange.isAllTime && targetMode !is TargetFilter.AllInPeriod) {
            val allTimeRange = DateRangeSpec("All-Time", earliestLedgerDate ?: "0000-00-00", latestLedgerDate, isAllTime = true)
            val allMatches = collectMatches(transactions, direction, allTimeRange, targetMode, excludeTerms)
            val allTotal = DayBookParserAndHygiene.round2(allMatches.sumOf { it.amount })
            val thisYearStart = "${today.year}-01-01"
            val thisYearEnd = today.format(isoFmt)
            val isQueryingThisYear = dateRange.startIso == thisYearStart && dateRange.endIso == thisYearEnd
            if (!isQueryingThisYear && allMatches.size > count) {
                val ytdRange = DateRangeSpec("${today.year} YTD", thisYearStart, thisYearEnd)
                val ytdMatches = collectMatches(transactions, direction, ytdRange, targetMode, excludeTerms)
                val ytdTotal = DayBookParserAndHygiene.round2(ytdMatches.sumOf { it.amount })
                "${today.year} YTD: ${ExecutiveAnalyticsEngine.formatMoney(currency, ytdTotal)} (${ytdMatches.size} entries) | All-Time (since ${earliestLedgerDate ?: "start"}): ${ExecutiveAnalyticsEngine.formatMoney(currency, allTotal)} (${allMatches.size} entries)"
            } else if (allMatches.size > count) {
                "All-Time (since ${earliestLedgerDate ?: "start"}): ${ExecutiveAnalyticsEngine.formatMoney(currency, allTotal)} (${allMatches.size} entries)"
            } else {
                null
            }
        } else {
            null
        }

        val moneyStr = ExecutiveAnalyticsEngine.formatMoney(currency, total)
        val entryWord = if (count == 1) "entry" else "entries"
        val verb = when {
            direction == QueryDirection.INCOME && mentionsCreditTotal -> "credited for"
            direction == QueryDirection.INCOME -> "received for"
            mentionsDebitTotal -> "debited for"
            else -> "spent on"
        }
        val exclSuffix = if (excludeTerms.isNotEmpty()) " (excluding ${excludeTerms.joinToString(", ")})" else ""

        val conciseAnswer = buildString {
            append("**$moneyStr**")
            append(" — $verb ${targetMode.label} in ${dateRange.label}$exclSuffix ($count $entryWord).")
            if (coverageNote != null) {
                append("\n$coverageNote")
            }
        }

        val details = buildString {
            appendLine("Ledger Query — ${targetMode.label} (${dateRange.label})$exclSuffix:")
            appendLine("• Exact Total: $moneyStr across $count $entryWord")
            if (targetMode is TargetFilter.AllInPeriod) {
                val dcTotal = DayBookParserAndHygiene.round2(matches.filter { !it.isCreditCard }.sumOf { it.amount })
                val ccTotal = DayBookParserAndHygiene.round2(matches.filter { it.isCreditCard }.sumOf { it.amount })
                if (ccTotal > 0.0) {
                    appendLine("• By Account: Debit Card ${ExecutiveAnalyticsEngine.formatMoney(currency, dcTotal)} | Credit Card ${ExecutiveAnalyticsEngine.formatMoney(currency, ccTotal)}")
                }
            }
            if (exclusionNote != null) {
                val omitted = if (matchRes.excludedCount > 0) " (${matchRes.excludedCount} matching ledger ${if (matchRes.excludedCount == 1) "row" else "rows"} omitted)" else ""
                val ssfNote = if (excludeTerms.any { it.contains("ssf") }) "; SSF savings/loan sheet excluded" else ""
                appendLine("• Filter Applied: $exclusionNote$omitted$ssfNote")
            }
            if (coverageNote != null) {
                appendLine("• Data Coverage: $coverageNote")
            }
            if (comparisonNote != null) {
                appendLine("• Context: $comparisonNote")
            }
            if (matches.isNotEmpty()) {
                appendLine()
                appendLine("Matching Entries (${if (matches.size > 8) "latest 8 of ${matches.size}" else "all ${matches.size}"}):")
                matches.takeLast(8).reversed().forEach { e ->
                    val acct = if (e.isCreditCard) "[CC] " else ""
                    val splitTag = if (e.fromSplit) " [Split item]" else ""
                    appendLine("• ${e.dateIso}: $acct${e.label.ifBlank { "(No description)" }} — ${ExecutiveAnalyticsEngine.formatMoney(currency, e.amount)} (${e.category})$splitTag")
                }
            }
        }.trim()

        return LedgerQueryResult(
            subjectLabel = "${targetMode.label}$exclSuffix",
            periodLabel = dateRange.label,
            direction = direction,
            totalAmount = total,
            entryCount = count,
            matchedEntries = matches,
            earliestLedgerDate = earliestLedgerDate,
            coverageNote = coverageNote,
            comparisonNote = comparisonNote,
            exactOnlyMode = exactOnly,
            conciseAnswer = conciseAnswer,
            verifiedDetailsBlock = details,
            excludedTerms = excludeTerms,
            excludedRowCount = matchRes.excludedCount
        )
    }

    private data class MatchCollectionResult(
        val matches: List<MatchedEntry>,
        val excludedCount: Int
    )

    private sealed class TargetFilter(val label: String) {
        class CategoryOrKeywords(label: String, val categoryNames: List<String>, val keywords: List<String>) : TargetFilter(label)
        class KeywordSubfilter(label: String, val keywords: List<String>, val exactCategories: List<String>) : TargetFilter(label)
        class CategoryOnly(label: String, val categoryName: String) : TargetFilter(label)
        class CategoryAndItem(label: String, val categoryName: String, val keywords: List<String>) : TargetFilter(label)
        class ItemKeywords(label: String, val keywords: List<String>) : TargetFilter(label)
        class AllInPeriod(label: String) : TargetFilter(label)
    }

    private fun collectMatches(
        transactions: List<TransactionRecord>,
        direction: QueryDirection,
        range: DateRangeSpec,
        filter: TargetFilter,
        excludeTerms: List<String> = emptyList()
    ): List<MatchedEntry> = collectMatchesWithStats(transactions, direction, range, filter, excludeTerms).matches

    private fun matchesExclusion(
        primaryText: String,
        fallbackText: String,
        category: String,
        excludeTerms: List<String>
    ): Boolean {
        if (excludeTerms.isEmpty()) return false
        val combined = "$primaryText $fallbackText $category".lowercase(Locale.US)
        return excludeTerms.any { term -> containsWordOrStem(combined, term) || combined.contains(term, ignoreCase = true) }
    }

    private fun collectMatchesWithStats(
        transactions: List<TransactionRecord>,
        direction: QueryDirection,
        range: DateRangeSpec,
        filter: TargetFilter,
        excludeTerms: List<String> = emptyList()
    ): MatchCollectionResult {
        val out = mutableListOf<MatchedEntry>()
        var excludedCount = 0
        for (tx in transactions) {
            if (tx.dateIso.length != 10 || tx.dateIso == "0000-00-00") continue
            if (tx.dateIso < range.startIso || tx.dateIso > range.endIso) continue
            val isCc = tx.accountType == AccountType.CREDIT

            if (direction == QueryDirection.INCOME) {
                if (tx.credit <= 0.0) continue
                if (matchesFilter(tx.normalizedDescription, tx.description, tx.category, filter)) {
                    if (matchesExclusion(tx.normalizedDescription, tx.description, tx.category, excludeTerms)) {
                        excludedCount++
                        continue
                    }
                    out += MatchedEntry(
                        dateIso = tx.dateIso,
                        label = tx.normalizedDescription.ifBlank { tx.description },
                        category = tx.category,
                        amount = tx.credit,
                        isCreditCard = isCc,
                        fromSplit = false
                    )
                }
            } else {
                if (tx.debit <= 0.0) continue
                if (tx.hasSplits) {
                    // Inspect each itemized split entry on its OWN label & category so sibling items
                    // inside the same bulk receipt (e.g. Rum + Cigarette) never bleed into each other.
                    for (part in tx.effectiveDebitParts()) {
                        val itemText = part.label.ifBlank { tx.normalizedDescription }
                        if (matchesFilter(itemText, itemText, part.category, filter)) {
                            if (matchesExclusion(itemText, tx.description, part.category, excludeTerms)) {
                                excludedCount++
                                continue
                            }
                            out += MatchedEntry(
                                dateIso = tx.dateIso,
                                label = itemText,
                                category = part.category,
                                amount = part.amount,
                                isCreditCard = isCc,
                                fromSplit = true
                            )
                        }
                    }
                } else {
                    if (matchesFilter(tx.normalizedDescription, tx.description, tx.category, filter)) {
                        if (matchesExclusion(tx.normalizedDescription, tx.description, tx.category, excludeTerms)) {
                            excludedCount++
                            continue
                        }
                        out += MatchedEntry(
                            dateIso = tx.dateIso,
                            label = tx.normalizedDescription.ifBlank { tx.description },
                            category = tx.category,
                            amount = tx.debit,
                            isCreditCard = isCc,
                            fromSplit = false
                        )
                    }
                }
            }
        }
        return MatchCollectionResult(out, excludedCount)
    }

    private fun matchesFilter(
        primaryText: String,
        fallbackText: String,
        category: String,
        filter: TargetFilter
    ): Boolean {
        val text = "$primaryText $fallbackText".lowercase(Locale.US)
        return when (filter) {
            is TargetFilter.AllInPeriod -> true
            is TargetFilter.CategoryOnly -> category.equals(filter.categoryName, ignoreCase = true)
            is TargetFilter.CategoryAndItem ->
                category.equals(filter.categoryName, ignoreCase = true) &&
                    filter.keywords.all { text.contains(it, ignoreCase = true) }
            is TargetFilter.CategoryOrKeywords -> {
                filter.categoryNames.any { category.equals(it, ignoreCase = true) } ||
                    filter.keywords.any { containsWordOrStem(text, it) }
            }
            is TargetFilter.KeywordSubfilter -> {
                filter.exactCategories.any { category.equals(it, ignoreCase = true) } ||
                    filter.keywords.any { containsWordOrStem(text, it) }
            }
            is TargetFilter.ItemKeywords -> {
                // Match ALL extracted item keywords (or phrase) in description/split label
                filter.keywords.all { kw -> text.contains(kw, ignoreCase = true) }
            }
        }
    }

    private fun containsWordOrStem(text: String, keyword: String): Boolean {
        val term = keyword.trim().lowercase(Locale.US)
        if (term.isEmpty()) return false
        if (term.contains(" ")) return text.contains(term, ignoreCase = true)
        val singular = if (term.endsWith("s")) term.dropLast(1) else term
        val plural = if (term.endsWith("s")) term else "${term}s"
        if (term.length <= 4) {
            return Regex("\\b(?:${Regex.escape(singular)}|${Regex.escape(plural)})\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        }
        val stem = if (term.endsWith("s")) term.dropLast(1) else term
        return Regex("\\b${Regex.escape(stem)}[a-z]*", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    private fun stripCategoryTerms(rawQuery: String, category: String): String {
        val synonyms = categorySynonyms[category].orEmpty().sortedByDescending { it.length }
        return synonyms.fold(rawQuery) { query, synonym ->
            query.replace(
                Regex("\\b${Regex.escape(synonym)}\\b", RegexOption.IGNORE_CASE),
                " "
            )
        }
    }

    private fun matchExplicitCategory(q: String): String? {
        for ((cat, syns) in categorySynonyms) {
            if (syns.any { syn ->
                    if (syn.contains(" ")) q.contains(syn)
                    else Regex("\\b${Regex.escape(syn)}\\b").containsMatchIn(q)
                }
            ) {
                return cat
            }
        }
        return null
    }

    internal fun extractItemKeywords(rawQuery: String): List<String> {
        // 1. Quoted phrase (e.g. "khaja" or 'khaja')
        val quoted = Regex("[\"']([^\"']{2,40})[\"']").find(rawQuery)?.groupValues?.get(1)?.trim()
        if (!quoted.isNullOrBlank()) {
            return quoted.lowercase(Locale.US).split(Regex("\\s+")).filter { it.length >= 2 }
        }

        val lower = rawQuery.lowercase(Locale.US)

        // 2. Explicit "item named X" / "named X" / "called X"
        val namedMatch = Regex("\\b(?:item\\s+named|named|called)\\s+([a-z0-9][a-z0-9\\s\\-]{1,30})").find(lower)
        if (namedMatch != null) {
            val cleaned = namedMatch.groupValues[1]
                .split(Regex("\\s+"))
                .map { it.trim(',', '.', '?', '!', ':', ';') }
                .filter { it.length >= 2 && it !in stopWords && !monthNameMap.containsKey(it) && !it.matches(Regex("20\\d{2}")) }
            if (cleaned.isNotEmpty()) return cleaned.take(3)
        }

        // 3. Fallback: strip month names, 4-digit years, pure numbers, and stop words
        val tokens = Regex("[a-z0-9\\-]{2,}")
            .findAll(lower)
            .map { it.value.trim('-') }
            .filter { tok ->
                tok.length >= 2 &&
                    tok !in stopWords &&
                    !monthNameMap.containsKey(tok) &&
                    !tok.matches(Regex("\\d+"))
            }
            .distinct()
            .toList()
        return tokens.take(3)
    }

    private fun isSimpleTodayOrYesterday(q: String): Boolean {
        return q.contains("yesterday") || q.contains("today's spend") || q.contains("spent today") || q.contains("spend today")
    }

    internal fun parseDateRange(
        q: String,
        today: LocalDate,
        earliestLedgerDate: String?,
        latestLedgerDate: String
    ): DateRangeSpec {
        // 1. Explicit "last year"
        if (q.contains("last year") || q.contains("previous year")) {
            val yr = today.year - 1
            return DateRangeSpec("$yr (Last Year)", "$yr-01-01", "$yr-12-31", isExplicitPeriod = true)
        }

        // 2. Explicit "this year" / "ytd"
        if (q.contains("this year") || q.contains("current year") || Regex("\\bytd\\b").containsMatchIn(q)) {
            val yr = today.year
            return DateRangeSpec("$yr (This Year)", "$yr-01-01", today.format(isoFmt), isExplicitPeriod = true)
        }

        // 3. Explicit month name (optionally followed/preceded by a 4-digit year, e.g. "november 2025", "november")
        val monthRegex = Regex("\\b(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)\\b")
        val mMatch = monthRegex.find(q)
        if (mMatch != null) {
            val monthNum = monthNameMap.getValue(mMatch.groupValues[1])
            val explicitYear = Regex("\\b(20\\d{2})\\b").find(q)?.groupValues?.get(1)?.toIntOrNull()
            val year = explicitYear ?: if (monthNum <= today.monthValue) today.year else today.year - 1
            val ym = YearMonth.of(year, monthNum)
            val start = ym.atDay(1).format(isoFmt)
            val end = ym.atEndOfMonth().format(isoFmt)
            return DateRangeSpec(ym.atDay(1).format(monthYearFmt), start, end, isExplicitPeriod = true)
        }

        // 4. Explicit 4-digit year (e.g. "in 2025", "2026")
        val yearMatch = Regex("\\b(20\\d{2})\\b").find(q)
        if (yearMatch != null) {
            val yr = yearMatch.groupValues[1].toInt()
            val end = if (yr == today.year) today.format(isoFmt) else "$yr-12-31"
            return DateRangeSpec("$yr", "$yr-01-01", end, isExplicitPeriod = true)
        }

        // 5. "last month" / "previous month"
        if (q.contains("last month") || q.contains("previous month")) {
            val ym = YearMonth.from(today).minusMonths(1)
            return DateRangeSpec(ym.atDay(1).format(monthYearFmt), ym.atDay(1).format(isoFmt), ym.atEndOfMonth().format(isoFmt), isExplicitPeriod = true)
        }

        // 6. "this month" / "current month"
        if (q.contains("this month") || q.contains("current month")) {
            val ym = YearMonth.from(today)
            return DateRangeSpec(ym.atDay(1).format(monthYearFmt), ym.atDay(1).format(isoFmt), today.format(isoFmt), isExplicitPeriod = true)
        }

        // 7. "last N months" / "past N months"
        val lastNMonths = Regex("\\b(?:last|past)\\s+(\\d{1,2})\\s+months?\\b").find(q)
        if (lastNMonths != null) {
            val n = lastNMonths.groupValues[1].toInt().coerceIn(1, 36)
            val start = today.minusMonths(n.toLong()).format(isoFmt)
            return DateRangeSpec("Last $n Month${if (n == 1) "" else "s"}", start, today.format(isoFmt), isExplicitPeriod = true)
        }

        // 8. "last N days" / "past N days"
        val lastNDays = Regex("\\b(?:last|past)\\s+(\\d{1,3})\\s+days?\\b").find(q)
        if (lastNDays != null) {
            val n = lastNDays.groupValues[1].toInt().coerceIn(1, 365)
            val start = today.minusDays((n - 1).toLong()).format(isoFmt)
            return DateRangeSpec("Last $n Days", start, today.format(isoFmt), isExplicitPeriod = true)
        }

        // 9. "this week" / "last week" / "yesterday" / "today"
        if (q.contains("this week")) {
            return DateRangeSpec("Last 7 Days", today.minusDays(6).format(isoFmt), today.format(isoFmt), isExplicitPeriod = true)
        }
        if (q.contains("last week")) {
            return DateRangeSpec("Previous Week", today.minusDays(13).format(isoFmt), today.minusDays(7).format(isoFmt), isExplicitPeriod = true)
        }
        if (q.contains("yesterday")) {
            val y = today.minusDays(1).format(isoFmt)
            return DateRangeSpec("Yesterday ($y)", y, y, isExplicitPeriod = true)
        }
        if (q.contains("today")) {
            val t = today.format(isoFmt)
            return DateRangeSpec("Today ($t)", t, t, isExplicitPeriod = true)
        }

        // 10. Default / "all time" -> full synced ledger range!
        val start = earliestLedgerDate ?: "0000-00-00"
        return DateRangeSpec(
            label = if (earliestLedgerDate != null) "All Time (since $earliestLedgerDate)" else "All Time",
            startIso = start,
            endIso = latestLedgerDate,
            isAllTime = true,
            isExplicitPeriod = q.contains("all time") || q.contains("all times") || q.contains("overall") ||
                q.contains("ever") || q.contains("whole total") ||
                q.contains("till now") || q.contains("until now") || q.contains("so far") ||
                q.contains("to date") || q.contains("up to now") || q.contains("upto now")
        )
    }
}
