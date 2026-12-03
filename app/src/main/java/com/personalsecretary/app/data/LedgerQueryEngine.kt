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

    enum class QueryDirection { EXPENSE, INCOME }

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
        val verifiedDetailsBlock: String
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
        "month", "months", "year", "years", "week", "weeks", "day", "days", "date", "time", "all",
        "last", "this", "past", "previous", "current", "active", "overall", "ever", "since",
        "today", "yesterday", "ytd", "during", "over", "between", "and", "or", "rs", "npr", "rupees",
        "income", "earned", "earn", "received", "receive", "credited", "credit", "debit", "clara", "brief", "short", "answer"
    )

    fun isExactOnlyRequest(userQuery: String): Boolean {
        val q = userQuery.lowercase(Locale.US)
        if (exactOnlyPatterns.any { q.contains(it) }) return true
        // Also match "only ... amount" or "exact ... only"
        return (q.contains("only") && (q.contains("exact") || q.contains("amount") || q.contains("total"))) &&
            (q.contains("not other") || q.contains("no other") || q.contains("just") || q.contains("only tell") || q.contains("amount only"))
    }

    fun tryAnswerQuery(
        userQuery: String,
        transactions: List<TransactionRecord>,
        currency: String,
        today: LocalDate = LocalDate.now()
    ): LedgerQueryResult? {
        if (transactions.isEmpty()) return null
        val q = userQuery.trim().lowercase(Locale.US)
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

        val isIncomeQuery = listOf("salary", "income", "earned", "earning", "received", "credited").any { q.contains(it) }
        val isSpendingQuery = listOf(
            "spend", "spent", "spending", "expense", "expenses", "expenditure",
            "money", "cost", "paid", "bought", "purchase", "how much"
        ).any { q.contains(it) }
        val hasNamedItemPhrase = q.contains("item named") || q.contains("named ") || q.contains("called ")

        if (!isIncomeQuery && !isSpendingQuery && !hasNamedItemPhrase) return null

        val direction = if (isIncomeQuery && !listOf("spend", "spent", "spending", "expense").any { q.contains(it) }) {
            QueryDirection.INCOME
        } else {
            QueryDirection.EXPENSE
        }

        val validDates = transactions.mapNotNull { it.dateIso.takeIf { d -> d.length == 10 && d != "0000-00-00" } }
        val earliestLedgerDate = validDates.minOrNull()
        val latestLedgerDate = validDates.maxOrNull() ?: today.format(isoFmt)

        val dateRange = parseDateRange(q, today, earliestLedgerDate, latestLedgerDate)

        // Identify target filter: (A) Tobacco & Alcohol (compound or sub-item), (B) Canonical Category, (C) Exact Item Keyword(s)
        val mentionsCig = cigaretteKeywords.any { containsWordOrStem(q, it) }
        val mentionsAlc = alcoholKeywords.any { containsWordOrStem(q, it) }

        val targetMode: TargetFilter = when {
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
                val extractedKeywords = extractItemKeywords(userQuery)
                when {
                    // Explicit item keywords take priority when the user names an item (e.g. "item named khaja", "for khaja")
                    matchedCat != null && extractedKeywords.isNotEmpty() -> {
                        val itemKeywords = extractItemKeywords(stripCategoryTerms(userQuery, matchedCat))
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
                    dateRange.isExplicitPeriod && !isSimpleTodayOrYesterday(q) -> TargetFilter.AllInPeriod(
                        label = if (direction == QueryDirection.INCOME) "Total Income" else "Total Spending"
                    )
                    else -> return null
                }
            }
        }

        // If query is ONLY "what was my spending yesterday?" or "today's spend" with no specific item/category, let standard handler show full day breakdown
        if (targetMode is TargetFilter.AllInPeriod && isSimpleTodayOrYesterday(q)) return null

        val matches = collectMatches(transactions, direction, dateRange, targetMode)
        val total = DayBookParserAndHygiene.round2(matches.sumOf { it.amount })
        val count = matches.size

        // Check whether requested period starts earlier than earliest available ledger data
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

        // Compute all-time / current-year comparison when querying a bounded period
        val comparisonNote = if (!dateRange.isAllTime && targetMode !is TargetFilter.AllInPeriod) {
            val allTimeRange = DateRangeSpec("All-Time", earliestLedgerDate ?: "0000-00-00", latestLedgerDate, isAllTime = true)
            val allMatches = collectMatches(transactions, direction, allTimeRange, targetMode)
            val allTotal = DayBookParserAndHygiene.round2(allMatches.sumOf { it.amount })
            val thisYearStart = "${today.year}-01-01"
            val thisYearEnd = today.format(isoFmt)
            val isQueryingThisYear = dateRange.startIso == thisYearStart && dateRange.endIso == thisYearEnd
            if (!isQueryingThisYear && allMatches.size > count) {
                val ytdRange = DateRangeSpec("${today.year} YTD", thisYearStart, thisYearEnd)
                val ytdMatches = collectMatches(transactions, direction, ytdRange, targetMode)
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

        val exactOnly = isExactOnlyRequest(userQuery)
        val moneyStr = ExecutiveAnalyticsEngine.formatMoney(currency, total)
        val entryWord = if (count == 1) "entry" else "entries"
        val verb = if (direction == QueryDirection.INCOME) "received for" else "spent on"

        val conciseAnswer = buildString {
            append("**$moneyStr**")
            append(" — $verb ${targetMode.label} in ${dateRange.label} ($count $entryWord).")
            if (coverageNote != null) {
                append("\n$coverageNote")
            }
        }

        val details = buildString {
            appendLine("Ledger Query — ${targetMode.label} (${dateRange.label}):")
            appendLine("• Exact Total: $moneyStr across $count $entryWord")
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
            subjectLabel = targetMode.label,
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
            verifiedDetailsBlock = details
        )
    }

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
        filter: TargetFilter
    ): List<MatchedEntry> {
        val out = mutableListOf<MatchedEntry>()
        for (tx in transactions) {
            if (tx.dateIso.length != 10 || tx.dateIso == "0000-00-00") continue
            if (tx.dateIso < range.startIso || tx.dateIso > range.endIso) continue
            val isCc = tx.accountType == AccountType.CREDIT

            if (direction == QueryDirection.INCOME) {
                if (tx.credit <= 0.0) continue
                if (matchesFilter(tx.normalizedDescription, tx.description, tx.category, filter)) {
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
        return out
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
            isExplicitPeriod = q.contains("all time") || q.contains("overall") || q.contains("ever")
        )
    }
}
