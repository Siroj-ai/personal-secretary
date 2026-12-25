package com.personalsecretary.app.data

import com.personalsecretary.app.autopilot.ChiefOfStaffAutopilotEngine
import com.personalsecretary.app.music.MusicTasteAnalyzer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object ExecutiveAnalyticsEngine {

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val shortDateOnlyFmt = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val shortDateTimeFmt = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

    fun computeSnapshot(
        transactions: List<TransactionRecord>,
        ssf: SsfSummary,
        earnings: List<EarningEntry>,
        hygiene: FinancialHygieneReport,
        steps: List<DailyStepRecord>,
        hourlyStepsByDate: Map<String, List<Long>>,
        profile: SecretaryProfile,
        today: LocalDate = LocalDate.now(),
        healthVitals: HealthVitalsSummary = HealthVitalsSummary(),
        calendarEvents: List<CalendarEventItem> = emptyList(),
        tasks: List<SecretaryTask> = emptyList(),
        emailAlerts: List<EmailAlertItem> = emptyList(),
        marketSnapshot: NepalMarketSnapshot = NepalMarketSnapshot(),
        workProjects: List<WorkProject> = emptyList(),
        workDocuments: List<WorkDocumentSummary> = emptyList(),
        lastWorkSyncLabel: String = "Not synced yet",
        whatsappMessages: List<WhatsAppMessageItem> = emptyList(),
        lastImapSyncLabel: String = "Not synced yet",
        appUsageRecords: List<AppUsageDailyRecord> = emptyList(),
        digitalActivityItems: List<DigitalActivityItem> = emptyList(),
        hasUsagePermission: Boolean = false,
        lastHabitsSyncLabel: String = "Not synced yet",
        musicPlayEvents: List<MusicPlayEvent> = emptyList(),
        musicSyncMeta: MusicSyncMeta = MusicSyncMeta(),
        isOnePlusMusicInstalled: Boolean = false,
        nowPlayingMusicTitle: String = "",
        nowPlayingMusicArtist: String = "",
        nowPlayingMusicAlbum: String = "",
        isNowPlayingMusic: Boolean = false,
        dismissedSuggestionIds: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis()
    ): ExecutiveSnapshot {
        val todayIso = today.format(isoFmt)
        val yesterdayIso = today.minusDays(1).format(isoFmt)
        val currentMonthKey = todayIso.substring(0, 7)

        val debitTxns = transactions.filter { it.accountType == AccountType.DEBIT }
        val creditTxns = transactions.filter { it.accountType == AccountType.CREDIT }

        val debitBalance = debitTxns.lastOrNull()?.balance ?: 0.0
        val creditBalance = creditTxns.lastOrNull()?.balance ?: 0.0
        val earningsTotal = earnings.sumOf { it.amount }
        val earningsMonthLabel = earnings.firstOrNull()?.monthLabel.orEmpty()

        val netWorth = DayBookParserAndHygiene.round2(debitBalance + creditBalance + ssf.netEquity)

        val activeMonthKey = currentMonthKey
        val active30Start = today.minusDays(29).format(isoFmt)

        val monthTxns = debitTxns.filter { it.dateIso.startsWith(activeMonthKey) }
        val currentMonthIncome = DayBookParserAndHygiene.round2(monthTxns.sumOf { it.credit })
        val currentMonthExpense = DayBookParserAndHygiene.round2(monthTxns.sumOf { it.debit })

        val txns30d = debitTxns.filter { it.dateIso >= active30Start && it.dateIso != "0000-00-00" }
        val last30Income = DayBookParserAndHygiene.round2(txns30d.sumOf { it.credit })
        val last30Expense = DayBookParserAndHygiene.round2(txns30d.sumOf { it.debit })
        val dailyBurn30d = DayBookParserAndHygiene.round2(last30Expense / 30.0)
        val budgetUsedPct = if (profile.monthlySpendBudget > 0.0) {
            DayBookParserAndHygiene.round2((currentMonthExpense / profile.monthlySpendBudget) * 100.0)
        } else 0.0

        val catMap = mutableMapOf<String, Pair<Double, Int>>()
        var tobaccoAlcohol30d = 0.0
        for (tx in txns30d) {
            if (tx.debit <= 0.0) continue
            for (part in tx.effectiveDebitParts()) {
                val cat = part.category.ifBlank { "Uncategorized" }
                val prev = catMap[cat] ?: (0.0 to 0)
                catMap[cat] = (prev.first + part.amount) to (prev.second + 1)
                if (isTobaccoOrAlcoholCategory(cat)) {
                    tobaccoAlcohol30d += part.amount
                }
            }
        }
        val todaySpend = DayBookParserAndHygiene.round2(
            transactions.filter { it.dateIso == todayIso && it.debit > 0.0 }.sumOf { it.debit }
        )
        val yesterdaySpend = DayBookParserAndHygiene.round2(
            transactions.filter { it.dateIso == yesterdayIso && it.debit > 0.0 }.sumOf { it.debit }
        )
        val last7Start = today.minusDays(6).format(isoFmt)
        val tobaccoAlcohol7d = DayBookParserAndHygiene.round2(
            debitTxns
                .filter { it.dateIso >= last7Start && it.dateIso != "0000-00-00" && it.debit > 0.0 }
                .flatMap { it.effectiveDebitParts() }
                .filter { isTobaccoOrAlcoholCategory(it.category) }
                .sumOf { it.amount }
        )
        val recent14Start = today.minusDays(13).format(isoFmt)
        val uncategorizedRecent = debitTxns.filter {
            it.dateIso >= recent14Start && it.dateIso != "0000-00-00" &&
                it.category.equals("Uncategorized", ignoreCase = true) &&
                (it.debit > 0.0 || it.credit > 0.0)
        }
        val uncategorizedRecentCount = uncategorizedRecent.size
        val uncategorizedRecentAmount = DayBookParserAndHygiene.round2(
            uncategorizedRecent.sumOf { if (it.debit > 0.0) it.debit else it.credit }
        )
        val emergencyBuffer = maxOf(profile.monthlySpendBudget, 35000.0)
        val investableSurplus = DayBookParserAndHygiene.round2(
            (debitBalance - abs(creditBalance) - emergencyBuffer).coerceAtLeast(0.0)
        )

        // Daily Expense Analytics & Personalized Daily Coaching (14-day window)
        val daysInMonth = today.lengthOfMonth().coerceAtLeast(28)
        val dailyBudgetAllowance = DayBookParserAndHygiene.round2(
            (profile.monthlySpendBudget / daysInMonth.toDouble()).coerceAtLeast(0.0)
        )
        val remainingDaysInMonth = (daysInMonth - today.dayOfMonth + 1).coerceAtLeast(1)
        val remainingSafeDailyCap = DayBookParserAndHygiene.round2(
            ((profile.monthlySpendBudget - currentMonthExpense) / remainingDaysInMonth.toDouble()).coerceAtLeast(0.0)
        )
        val dailyExpenses14d = buildDailyExpenses14d(
            transactions = transactions,
            dailyCap = dailyBudgetAllowance,
            currency = profile.currencySymbol,
            today = today
        )
        val last7DaysExpenses = dailyExpenses14d.takeLast(7)
        val activeSpendDays7d = last7DaysExpenses.filter { it.totalSpend > 0.0 }
        val avgDailySpend7d = if (last7DaysExpenses.isNotEmpty()) {
            DayBookParserAndHygiene.round2(last7DaysExpenses.sumOf { it.totalSpend } / last7DaysExpenses.size.toDouble())
        } else 0.0
        val (dailyHeadline, dailySuggestions) = buildDailyCoaching(
            dailyExpenses7d = last7DaysExpenses,
            activeSpendDays7d = activeSpendDays7d,
            todaySpend = todaySpend,
            yesterdaySpend = yesterdaySpend,
            dailyCap = dailyBudgetAllowance,
            remainingSafeCap = remainingSafeDailyCap,
            avgDailySpend7d = avgDailySpend7d,
            tobaccoAlcohol7d = tobaccoAlcohol7d,
            uncategorizedRecentCount = uncategorizedRecentCount,
            investableSurplus = investableSurplus,
            currency = profile.currencySymbol
        )
        val topCategories = catMap.entries
            .sortedByDescending { it.value.first }
            .map { (cat, pair) ->
                val share = if (last30Expense > 0.0) (pair.first / last30Expense) * 100.0 else 0.0
                CategorySpend(
                    category = cat,
                    amount = DayBookParserAndHygiene.round2(pair.first),
                    count = pair.second,
                    sharePercent = DayBookParserAndHygiene.round2(share)
                )
            }

        // All-time debit category breakdown matching Google Sheets Category distribution & bulk splits
        val allCatMap = LinkedHashMap<String, Pair<Double, Int>>()
        var allTimeDebitTotal = 0.0
        for (tx in debitTxns) {
            if (tx.debit > 0.0) {
                for (part in tx.effectiveDebitParts()) {
                    allTimeDebitTotal += part.amount
                    val cat = part.category.ifBlank { "Uncategorized" }
                    val prev = allCatMap[cat] ?: (0.0 to 0)
                    allCatMap[cat] = (prev.first + part.amount) to (prev.second + 1)
                }
            }
        }
        val allTimeCategories = allCatMap.entries
            .sortedByDescending { it.value.first }
            .map { (cat, pair) ->
                val share = if (allTimeDebitTotal > 0.0) (pair.first / allTimeDebitTotal) * 100.0 else 0.0
                CategorySpend(
                    category = cat,
                    amount = DayBookParserAndHygiene.round2(pair.first),
                    count = pair.second,
                    sharePercent = DayBookParserAndHygiene.round2(share)
                )
            }

        val monthlyFlows = debitTxns
            .filter { it.dateIso.length >= 7 && it.dateIso != "0000-00-00" }
            .groupBy { it.dateIso.substring(0, 7) }
            .entries
            .sortedBy { it.key }
            .takeLast(6)
            .map { (m, list) ->
                MonthlyCashFlow(
                    monthKey = m,
                    income = DayBookParserAndHygiene.round2(list.sumOf { it.credit }),
                    expense = DayBookParserAndHygiene.round2(list.sumOf { it.debit })
                )
            }

        val recentPositiveNets = monthlyFlows.takeLast(3).map { (it.income - it.expense).coerceAtLeast(0.0) }
        val avgMonthlyNetEstimate = if (recentPositiveNets.isNotEmpty()) {
            recentPositiveNets.average()
        } else {
            (last30Income - last30Expense).coerceAtLeast(0.0)
        }
        val ssfPayoffPlan = SsfLoanPayoffPlanner.buildPlan(
            ssf = ssf,
            profile = profile,
            investableSurplus = investableSurplus,
            monthlyNetSurplusEstimate = avgMonthlyNetEstimate,
            tobaccoAlcohol30d = DayBookParserAndHygiene.round2(tobaccoAlcohol30d),
            today = today
        )

        // Physical steps summary
        val stepsByDate = steps.associateBy { it.dateIso }
        val recent7d = (6 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong()).format(isoFmt)
            stepsByDate[d] ?: DailyStepRecord(d, 0L, StepSource.HEALTH_CONNECT, 0L)
        }
        val todayStepRec = stepsByDate[todayIso] ?: recent7d.last()
        val yesterdaySteps = stepsByDate[yesterdayIso]?.steps ?: 0L
        val vsYesterdayPct = if (yesterdaySteps > 0L) {
            (((todayStepRec.steps - yesterdaySteps).toDouble() / yesterdaySteps.toDouble()) * 100.0).roundToInt()
        } else null

        val weeklyTotal = recent7d.sumOf { it.steps }
        val nonZeroDays = recent7d.filter { it.steps > 0L }
        val avgSteps7d = if (nonZeroDays.isNotEmpty()) nonZeroDays.map { it.steps }.average().toLong() else 0L

        var streak = 0
        for (offset in 0..30) {
            val d = today.minusDays(offset.toLong()).format(isoFmt)
            val s = stepsByDate[d]?.steps ?: 0L
            if (s >= profile.dailyStepGoal) {
                streak++
            } else if (offset > 0) {
                break
            }
        }

        val todayHourly = hourlyStepsByDate[todayIso].orEmpty()
        val peakHour = todayHourly
            .withIndex()
            .maxByOrNull { it.value }
            ?.takeIf { it.value > 0L }
            ?.index

        val todayMetrics = StepDerivedMetrics.fromSteps(todayStepRec.steps)

        // Schedule & Work Tasks summary
        val zone = ZoneId.systemDefault()
        val todayStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrowStartMillis = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val todayEvents = calendarEvents.filter { ev ->
            ev.startMillis < tomorrowStartMillis && ev.endMillis > todayStartMillis
        }.sortedBy { it.startMillis }

        val upcomingEvents7d = calendarEvents.filter { ev ->
            ev.endMillis >= nowMillis
        }.sortedBy { it.startMillis }

        val pendingTasks = tasks.filter { !it.isCompleted }.sortedWith(
            compareBy<SecretaryTask> { it.dueAtMillis == null }
                .thenBy { it.dueAtMillis ?: Long.MAX_VALUE }
                .thenBy { it.priority.ordinal }
        )
        val overdueTasksCount = pendingTasks.count { t ->
            val due = t.dueAtMillis
            due != null && due < nowMillis
        }
        val dueTodayTasksCount = pendingTasks.count { t ->
            val due = t.dueAtMillis
            due != null && due >= todayStartMillis && due < tomorrowStartMillis
        }

        val recentEmails = emailAlerts.sortedByDescending { it.receivedAtMillis }.take(40)
        val unreadEmailsCount = recentEmails.count { !it.isRead }
        val urgentEmailsCount = recentEmails.count { !it.isRead && it.isUrgent }
        val recentWhatsApp = whatsappMessages.sortedByDescending { it.timestampMillis }.take(80)
        val unreadWhatsAppCount = recentWhatsApp.count { !it.isRead }
        val activeWhatsAppChatsCount = whatsappMessages.map { it.chatTitle.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.distinct().size

        val workPortfolio = computeWorkPortfolio(
            projects = workProjects,
            documents = workDocuments,
            lastSyncLabel = lastWorkSyncLabel,
            todayIso = todayIso
        )

        val workInsights = buildWorkInsights(
            projects = workProjects,
            portfolio = workPortfolio,
            currency = profile.currencySymbol,
            todayIso = todayIso
        )

        val digitalHabits = computeDigitalHabitsSummary(
            usageRecords = appUsageRecords,
            activityItems = digitalActivityItems,
            hasUsagePermission = hasUsagePermission,
            lastHabitsSyncLabel = lastHabitsSyncLabel,
            profile = profile,
            today = today
        )

        val habitsInsights = buildDigitalHabitsInsights(
            habits = digitalHabits,
            workPortfolio = workPortfolio,
            healthVitals = healthVitals,
            profile = profile
        )

        val insights = buildInsights(
            debitBalance = debitBalance,
            creditBalance = creditBalance,
            ssf = ssf,
            currentMonthExpense = currentMonthExpense,
            last30Expense = last30Expense,
            tobaccoAlcohol7d = tobaccoAlcohol7d,
            tobaccoAlcohol30d = DayBookParserAndHygiene.round2(tobaccoAlcohol30d),
            uncategorizedRecentCount = uncategorizedRecentCount,
            uncategorizedRecentAmount = uncategorizedRecentAmount,
            latestUncategorizedSample = uncategorizedRecent.lastOrNull()?.normalizedDescription.orEmpty(),
            investableSurplus = investableSurplus,
            marketSnapshot = marketSnapshot,
            hygiene = hygiene,
            todaySteps = todayStepRec.steps,
            avgSteps7d = avgSteps7d,
            todayMetrics = todayMetrics,
            healthVitals = healthVitals,
            todayEvents = todayEvents,
            pendingTasks = pendingTasks,
            overdueTasksCount = overdueTasksCount,
            dueTodayTasksCount = dueTodayTasksCount,
            recentEmails = recentEmails,
            unreadEmailsCount = unreadEmailsCount,
            urgentEmailsCount = urgentEmailsCount,
            profile = profile
        ) + workInsights + habitsInsights

        val openIpoLabel = marketSnapshot.openIpos.firstOrNull { it.isGeneralPublic }
            ?.let { "${it.companyName} (${it.stockSymbol}) IPO" }
            .orEmpty()

        val proactiveSuggestions = ChiefOfStaffAutopilotEngine.detectProactiveSuggestions(
            workDocuments = workDocuments,
            workProjects = workProjects,
            emailAlerts = recentEmails,
            whatsappMessages = recentWhatsApp,
            pendingTasks = pendingTasks,
            digitalHabits = digitalHabits,
            healthVitals = healthVitals,
            workPortfolio = workPortfolio,
            budgetUsedPercent = budgetUsedPct,
            todaySpend = todaySpend,
            dailyBudgetAllowance = dailyBudgetAllowance,
            uncategorizedRecentCount = uncategorizedRecentCount,
            investableSurplus = investableSurplus,
            openIpoLabel = openIpoLabel,
            profile = profile,
            dismissedIds = dismissedSuggestionIds,
            nowMillis = nowMillis
        )

        val musicTaste = MusicTasteAnalyzer.buildTasteProfile(
            events = musicPlayEvents,
            syncMeta = musicSyncMeta,
            isInstalled = isOnePlusMusicInstalled || musicSyncMeta.connectedPackage.isNotBlank(),
            nowPlayingTitle = nowPlayingMusicTitle,
            nowPlayingArtist = nowPlayingMusicArtist,
            nowPlayingAlbum = nowPlayingMusicAlbum,
            isNowPlaying = isNowPlayingMusic
        )

        val baseSnapshot = ExecutiveSnapshot(
            debitBalance = debitBalance,
            creditCardBalance = creditBalance,
            ssfSummary = ssf,
            ssfPayoffPlan = ssfPayoffPlan,
            earningsTotal = DayBookParserAndHygiene.round2(earningsTotal),
            earningsMonthLabel = earningsMonthLabel,
            netWorthEstimate = netWorth,
            currentMonthKey = activeMonthKey.ifBlank { currentMonthKey },
            currentMonthIncome = currentMonthIncome,
            currentMonthExpense = currentMonthExpense,
            last30DaysIncome = last30Income,
            last30DaysExpense = last30Expense,
            dailyBurnRate30d = dailyBurn30d,
            dailyBudgetAllowance = dailyBudgetAllowance,
            remainingSafeDailyCap = remainingSafeDailyCap,
            avgDailySpend7d = avgDailySpend7d,
            todaySpend = todaySpend,
            yesterdaySpend = yesterdaySpend,
            dailyExpenses14d = dailyExpenses14d,
            dailyCoachingHeadline = dailyHeadline,
            dailyCoachingSuggestions = dailySuggestions,
            budgetUsedPercent = budgetUsedPct,
            tobaccoAlcohol7d = tobaccoAlcohol7d,
            tobaccoAlcohol30d = DayBookParserAndHygiene.round2(tobaccoAlcohol30d),
            uncategorizedRecentCount = uncategorizedRecentCount,
            uncategorizedRecentAmount = uncategorizedRecentAmount,
            investableSurplus = investableSurplus,
            marketSnapshot = marketSnapshot,
            topCategories30d = topCategories,
            allTimeCategories = allTimeCategories,
            monthlyCashFlows = monthlyFlows,
            hygieneReport = hygiene,
            todaySteps = todayStepRec.steps,
            todayStepSource = todayStepRec.source,
            todayMetrics = todayMetrics,
            stepsVsYesterdayPercent = vsYesterdayPct,
            avgSteps7d = avgSteps7d,
            weeklyStepsTotal = weeklyTotal,
            stepStreakDays = streak,
            recentSteps7d = recent7d,
            hourlyStepsByDate = hourlyStepsByDate,
            peakHourToday = peakHour,
            healthVitals = healthVitals,
            todayEvents = todayEvents,
            upcomingEvents7d = upcomingEvents7d,
            pendingTasks = pendingTasks,
            overdueTasksCount = overdueTasksCount,
            dueTodayTasksCount = dueTodayTasksCount,
            recentEmails = recentEmails,
            unreadEmailsCount = unreadEmailsCount,
            urgentEmailsCount = urgentEmailsCount,
            recentWhatsAppMessages = recentWhatsApp,
            unreadWhatsAppCount = unreadWhatsAppCount,
            activeWhatsAppChatsCount = activeWhatsAppChatsCount,
            lastImapSyncLabel = lastImapSyncLabel,
            workPortfolio = workPortfolio,
            activeProjects = workProjects,
            recentWorkDocs = workDocuments.take(25),
            digitalHabits = digitalHabits,
            musicTaste = musicTaste,
            proactiveSuggestions = proactiveSuggestions,
            insights = insights
        )
        val weeklyProfile = ChiefOfStaffAutopilotEngine.synthesizeWeeklyProfile(
            snapshot = baseSnapshot,
            profile = profile,
            today = today,
            nowMillis = nowMillis
        )
        return baseSnapshot.copy(weeklyExecutiveProfile = weeklyProfile)
    }

    fun computeDigitalHabitsSummary(
        usageRecords: List<AppUsageDailyRecord>,
        activityItems: List<DigitalActivityItem>,
        hasUsagePermission: Boolean,
        lastHabitsSyncLabel: String,
        profile: SecretaryProfile,
        today: LocalDate = LocalDate.now()
    ): DigitalHabitsSummary {
        val todayIso = today.format(isoFmt)
        val last7StartIso = today.minusDays(6).format(isoFmt)

        val todayRows = usageRecords.filter { it.dateIso == todayIso }
        val last7Rows = usageRecords.filter { it.dateIso >= last7StartIso && it.dateIso <= todayIso }

        val todayTotal = todayRows.sumOf { it.foregroundMinutes }
        val todaySocial = todayRows.filter { it.category == AppHabitCategory.SOCIAL_VIDEO }.sumOf { it.foregroundMinutes }
        val todayWork = todayRows.filter { it.category == AppHabitCategory.WORK_PRODUCTIVITY }.sumOf { it.foregroundMinutes }
        val todayBrowsing = todayRows.filter { it.category == AppHabitCategory.BROWSING }.sumOf { it.foregroundMinutes }
        val todayComm = todayRows.filter { it.category == AppHabitCategory.COMMUNICATION }.sumOf { it.foregroundMinutes }
        val todayLateNight = todayRows.sumOf { it.lateNightMinutes }

        val activeDays7d = last7Rows.map { it.dateIso }.distinct().size.coerceAtLeast(1)
        val totalSocial7d = last7Rows.filter { it.category == AppHabitCategory.SOCIAL_VIDEO }.sumOf { it.foregroundMinutes }
        val totalWork7d = last7Rows.filter { it.category == AppHabitCategory.WORK_PRODUCTIVITY }.sumOf { it.foregroundMinutes }
        val totalLateNight7d = last7Rows.sumOf { it.lateNightMinutes }
        val avgSocial7d = if (last7Rows.isEmpty()) 0 else (totalSocial7d.toDouble() / activeDays7d).roundToInt()
        val avgWork7d = if (last7Rows.isEmpty()) 0 else (totalWork7d.toDouble() / activeDays7d).roundToInt()

        val topAppsToday = todayRows
            .sortedByDescending { it.foregroundMinutes }
            .take(8)
            .map {
                AppUsageAggregate(
                    packageName = it.packageName,
                    appLabel = it.appLabel,
                    category = it.category,
                    totalMinutes = it.foregroundMinutes,
                    launchCount = it.launchCount,
                    lateNightMinutes = it.lateNightMinutes
                )
            }

        val topApps7d = last7Rows
            .groupBy { it.packageName }
            .values
            .map { group ->
                val sample = group.first()
                AppUsageAggregate(
                    packageName = sample.packageName,
                    appLabel = sample.appLabel,
                    category = sample.category,
                    totalMinutes = group.sumOf { it.foregroundMinutes },
                    launchCount = group.sumOf { it.launchCount },
                    lateNightMinutes = group.sumOf { it.lateNightMinutes }
                )
            }
            .sortedByDescending { it.totalMinutes }
            .take(10)

        val focusScorePct = if (todayTotal == 0 && topApps7d.isEmpty()) {
            0
        } else {
            val refSocial = if (todayTotal > 0) todaySocial else avgSocial7d
            val refWork = if (todayTotal > 0) todayWork else avgWork7d
            val refBrowse = if (todayTotal > 0) todayBrowsing else {
                (last7Rows.filter { it.category == AppHabitCategory.BROWSING }.sumOf { it.foregroundMinutes }.toDouble() / activeDays7d).roundToInt()
            }
            val refLate = if (todayTotal > 0) todayLateNight else (totalLateNight7d.toDouble() / activeDays7d).roundToInt()
            val limit = profile.dailySocialLimitMinutes.coerceAtLeast(15)

            val constructive = refWork + (refBrowse * 0.4)
            val baseRatio = if (constructive + refSocial > 0.0) {
                (constructive / (constructive + refSocial)) * 75.0 + 25.0
            } else 85.0
            val overCapPenalty = if (refSocial > limit) {
                ((refSocial - limit).toDouble() / limit.toDouble() * 35.0).coerceAtMost(45.0)
            } else 0.0
            val latePenalty = (refLate * 0.4).coerceAtMost(20.0)
            (baseRatio - overCapPenalty - latePenalty).roundToInt().coerceIn(5, 100)
        }

        val sortedActivities = activityItems.sortedByDescending { it.timestampMillis }
        val topDomainsOrChannels = sortedActivities
            .filter { it.domainOrChannel.isNotBlank() }
            .groupBy { it.domainOrChannel }
            .entries
            .map { (label, list) ->
                DomainTopicCount(label = label, count = list.size, source = list.first().source)
            }
            .sortedByDescending { it.count }
            .take(8)

        val topTopics = sortedActivities
            .filter { it.topicTag.isNotBlank() }
            .groupBy { it.topicTag }
            .entries
            .map { (tag, list) -> DomainTopicCount(label = tag, count = list.size) }
            .sortedByDescending { it.count }
            .let { all ->
                val nonGeneral = all.filterNot { it.label.equals("General", ignoreCase = true) }
                if (nonGeneral.isNotEmpty()) nonGeneral.take(6) else all.take(6)
            }

        return DigitalHabitsSummary(
            hasUsagePermission = hasUsagePermission,
            todayTotalMinutes = todayTotal,
            todaySocialMinutes = todaySocial,
            todayWorkMinutes = todayWork,
            todayBrowsingMinutes = todayBrowsing,
            todayCommunicationMinutes = todayComm,
            todayLateNightMinutes = todayLateNight,
            avgDailySocialMinutes7d = avgSocial7d,
            avgDailyWorkMinutes7d = avgWork7d,
            totalLateNightMinutes7d = totalLateNight7d,
            focusScorePct = focusScorePct,
            topAppsToday = topAppsToday,
            topApps7d = topApps7d,
            topDomainsOrChannels = topDomainsOrChannels,
            topTopics = topTopics,
            recentActivityItems = sortedActivities.take(60),
            totalStoredActivityItems = sortedActivities.size,
            lastHabitsSyncLabel = lastHabitsSyncLabel
        )
    }

    private fun buildDigitalHabitsInsights(
        habits: DigitalHabitsSummary,
        workPortfolio: WorkPortfolioSummary,
        healthVitals: HealthVitalsSummary,
        profile: SecretaryProfile
    ): List<ExecutiveInsight> {
        if (!habits.hasAnyUsageData) return emptyList()
        val list = mutableListOf<ExecutiveInsight>()
        val limit = profile.dailySocialLimitMinutes.coerceAtLeast(15)

        if (habits.todaySocialMinutes > limit || habits.avgDailySocialMinutes7d > limit + 15) {
            val socialDrivers = (habits.topAppsToday.ifEmpty { habits.topApps7d })
                .filter { it.category == AppHabitCategory.SOCIAL_VIDEO }
                .take(3)
                .joinToString(", ") { "${it.appLabel} (${formatDurationHoursMins(it.totalMinutes)})" }
                .ifBlank { "social/video apps" }
            val workNudge = if (workPortfolio.totalPendingItems > 0) {
                " You also have ${workPortfolio.totalPendingItems} pending work deliverable${if (workPortfolio.totalPendingItems == 1) "" else "s"} — trade 30m of feed scrolling for a focused work block."
            } else {
                " Set a 30-minute timer or move one evening session to deep work or reading."
            }
            list += ExecutiveInsight(
                id = "habits_social_over_cap",
                domain = if (workPortfolio.totalPendingItems > 0) InsightDomain.CROSS_DOMAIN else InsightDomain.HABITS,
                severity = InsightSeverity.CAUTION,
                title = "Social Scrolling Above ${limit}m Cap (${formatDurationHoursMins(maxOf(habits.todaySocialMinutes, habits.avgDailySocialMinutes7d))})",
                detail = "Today: ${formatDurationHoursMins(habits.todaySocialMinutes)} social vs ${formatDurationHoursMins(habits.todayWorkMinutes)} work apps (7d avg ${formatDurationHoursMins(habits.avgDailySocialMinutes7d)}/day). Led by $socialDrivers.",
                recommendation = "Trim feed sessions below ${limit}m/day.$workNudge"
            )
        } else if (habits.focusScorePct >= 70 && habits.todayWorkMinutes >= 20) {
            list += ExecutiveInsight(
                id = "habits_focus_strong",
                domain = InsightDomain.HABITS,
                severity = InsightSeverity.POSITIVE,
                title = "Strong Focus Score (${habits.focusScorePct}%)",
                detail = "Work & productivity apps (${formatDurationHoursMins(habits.todayWorkMinutes)}) are pacing well against social/video (${formatDurationHoursMins(habits.todaySocialMinutes)} / ${limit}m cap).",
                recommendation = "Protect your peak focus hours and keep social feeds parked until key work deliverables are done."
            )
        }

        if (habits.todayLateNightMinutes >= 25 || habits.totalLateNightMinutes7d >= 90) {
            val sleepCrossRef = if (healthVitals.lastNightSleepMinutes in 1..419) {
                " Paired with ${formatDurationHoursMins(healthVitals.lastNightSleepMinutes)} sleep logged on your watch, late-night screen time is cutting into recovery."
            } else {
                ""
            }
            list += ExecutiveInsight(
                id = "habits_late_night_scroll",
                domain = InsightDomain.CROSS_DOMAIN,
                severity = InsightSeverity.CAUTION,
                title = "Late-Night Screen Time (${formatDurationHoursMins(habits.todayLateNightMinutes)} today · ${formatDurationHoursMins(habits.totalLateNightMinutes7d)} / 7d)",
                detail = "Tracked active screen sessions between 10 PM and 4 AM.$sleepCrossRef",
                recommendation = "Set a 10:15 PM phone wind-down cutoff so tomorrow's work focus and physical energy stay sharp."
            )
        }
        return list
    }

    fun computeWorkPortfolio(
        projects: List<WorkProject>,
        documents: List<WorkDocumentSummary>,
        lastSyncLabel: String,
        todayIso: String = LocalDate.now().format(isoFmt)
    ): WorkPortfolioSummary {
        if (projects.isEmpty() && documents.isEmpty()) {
            return WorkPortfolioSummary(lastWorkspaceSyncLabel = lastSyncLabel)
        }
        val active = projects.filter { it.status == WorkProjectStatus.ACTIVE }
        val upcoming = projects.filter { it.status == WorkProjectStatus.UPCOMING }
        val completed = projects.filter { it.status == WorkProjectStatus.COMPLETED }
        val onHold = projects.filter { it.status == WorkProjectStatus.ON_HOLD }
        val openPipeline = active + upcoming

        val totalRevenue = DayBookParserAndHygiene.round2(projects.sumOf { it.estimatedRevenue })
        val totalCost = DayBookParserAndHygiene.round2(projects.sumOf { it.directCost })
        val totalProfit = DayBookParserAndHygiene.round2(totalRevenue - totalCost)
        val overallMarginPct = if (totalRevenue > 0.0) {
            DayBookParserAndHygiene.round2((totalProfit / totalRevenue) * 100.0)
        } else 0.0

        val activePipelineRevenue = DayBookParserAndHygiene.round2(openPipeline.sumOf { it.estimatedRevenue })
        val activePipelineProfit = DayBookParserAndHygiene.round2(openPipeline.sumOf { it.netProfit })
        val avgActiveCompletionPct = if (active.isNotEmpty()) {
            active.map { it.completionPercent }.average().roundToInt()
        } else 0
        val totalPendingItems = projects
            .filter { it.status != WorkProjectStatus.COMPLETED }
            .sumOf { it.pendingCount }
        val overdueCount = projects.count { p ->
            p.status != WorkProjectStatus.COMPLETED && p.dueDateIso.length == 10 && p.dueDateIso < todayIso
        }
        val topMarginProj = projects
            .filter { it.estimatedRevenue > 0.0 }
            .maxByOrNull { it.marginPercent }

        return WorkPortfolioSummary(
            totalProjects = projects.size,
            activeCount = active.size,
            upcomingCount = upcoming.size,
            completedCount = completed.size,
            onHoldCount = onHold.size,
            totalPendingItems = totalPendingItems,
            avgActiveCompletionPct = avgActiveCompletionPct,
            totalRevenue = totalRevenue,
            totalCost = totalCost,
            totalProfit = totalProfit,
            overallMarginPct = overallMarginPct,
            activePipelineRevenue = activePipelineRevenue,
            activePipelineProfit = activePipelineProfit,
            overdueProjectsCount = overdueCount,
            highestMarginProjectName = topMarginProj?.name.orEmpty(),
            highestMarginPct = topMarginProj?.marginPercent ?: 0.0,
            recentWorkDocsCount = documents.size,
            lastWorkspaceSyncLabel = lastSyncLabel
        )
    }

    private fun buildWorkInsights(
        projects: List<WorkProject>,
        portfolio: WorkPortfolioSummary,
        currency: String,
        todayIso: String
    ): List<ExecutiveInsight> {
        if (projects.isEmpty()) return emptyList()
        val list = mutableListOf<ExecutiveInsight>()
        val overdue = projects.filter {
            it.status != WorkProjectStatus.COMPLETED && it.dueDateIso.length == 10 && it.dueDateIso < todayIso
        }
        if (overdue.isNotEmpty()) {
            val first = overdue.first()
            list += ExecutiveInsight(
                id = "work_overdue_projects",
                domain = InsightDomain.WORK,
                severity = InsightSeverity.CAUTION,
                title = "${overdue.size} Overdue Work Project${if (overdue.size == 1) "" else "s"}",
                detail = "'${first.name}' (${first.completionPercent}% done) passed its ${first.dueDateIso} deadline with ${first.pendingCount} pending item${if (first.pendingCount == 1) "" else "s"}.",
                recommendation = "Unblock the next deliverable or renegotiate the target date in the Work tab."
            )
        }
        val lowMargin = projects.filter {
            it.status != WorkProjectStatus.COMPLETED && it.estimatedRevenue > 0.0 && it.marginPercent < 15.0
        }.minByOrNull { it.marginPercent }
        if (lowMargin != null) {
            list += ExecutiveInsight(
                id = "work_thin_margin",
                domain = InsightDomain.WORK,
                severity = InsightSeverity.CAUTION,
                title = "Thin Margin on '${lowMargin.name}' (${String.format(Locale.US, "%.1f%%", lowMargin.marginPercent)})",
                detail = "Revenue ${formatMoney(currency, lowMargin.estimatedRevenue)} vs cost ${formatMoney(currency, lowMargin.directCost)} leaves ${formatSignedMoney(currency, lowMargin.netProfit)} net profit.",
                recommendation = "Control direct costs or review scope/pricing before taking similar low-margin work."
            )
        }
        if (portfolio.highestMarginProjectName.isNotBlank() && portfolio.highestMarginPct >= 25.0) {
            list += ExecutiveInsight(
                id = "work_top_margin",
                domain = InsightDomain.WORK,
                severity = InsightSeverity.POSITIVE,
                title = "Strongest Margin: ${portfolio.highestMarginProjectName} (${String.format(Locale.US, "%.1f%%", portfolio.highestMarginPct)})",
                detail = "Portfolio net profit is ${formatSignedMoney(currency, portfolio.totalProfit)} (${String.format(Locale.US, "%.1f%%", portfolio.overallMarginPct)} margin) across ${portfolio.totalProjects} project${if (portfolio.totalProjects == 1) "" else "s"}.",
                recommendation = "Prioritize capacity toward high-margin projects and replicate this scope model."
            )
        }
        return list
    }

    private fun buildDailyExpenses14d(
        transactions: List<TransactionRecord>,
        dailyCap: Double,
        currency: String,
        today: LocalDate
    ): List<DailyExpenseSummary> {
        val byDate = transactions
            .filter { it.dateIso.length == 10 && it.dateIso != "0000-00-00" }
            .groupBy { it.dateIso }

        return (13L downTo 0L).map { offset ->
            val date = today.minusDays(offset)
            val dateIso = date.format(isoFmt)
            val dayLabel = when (offset) {
                0L -> "Today"
                1L -> "Yest"
                else -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
            }
            val dayRows = byDate[dateIso].orEmpty()
            val debitRows = dayRows.filter { it.debit > 0.0 }
            val totalSpend = DayBookParserAndHygiene.round2(debitRows.sumOf { it.debit })
            val totalIncome = DayBookParserAndHygiene.round2(dayRows.sumOf { it.credit })
            val dayParts = debitRows.flatMap { it.effectiveDebitParts() }
            val topCategory = dayParts
                .groupBy { it.category.ifBlank { "Uncategorized" } }
                .maxByOrNull { (_, list) -> list.sumOf { it.amount } }
                ?.key
                .orEmpty()
            val tobaccoSpend = DayBookParserAndHygiene.round2(
                dayParts.filter { isTobaccoOrAlcoholCategory(it.category) }.sumOf { it.amount }
            )
            val uncatCount = dayRows.count {
                it.category.equals("Uncategorized", ignoreCase = true) && (it.debit > 0.0 || it.credit > 0.0)
            }

            val status = when {
                totalSpend <= 0.0 -> DailySpendStatus.NO_SPEND
                dailyCap <= 0.0 -> DailySpendStatus.UNDER_BUDGET
                totalSpend > dailyCap * 1.25 -> DailySpendStatus.OVER_BUDGET
                totalSpend > dailyCap * 0.85 -> DailySpendStatus.WATCH
                else -> DailySpendStatus.UNDER_BUDGET
            }

            val advice = when {
                totalSpend <= 0.0 && offset == 0L ->
                    if (dailyCap > 0.0) {
                        "No expenses logged today yet — aim to stay under ${formatMoney(currency, dailyCap)} or tap + Log for cash/QR spends."
                    } else {
                        "No expenses logged today yet. Tap + Log if you paid via cash or QR."
                    }
                totalSpend <= 0.0 ->
                    "Zero-spend day — strong cash preservation toward your savings & IPO buffer."
                tobaccoSpend > 0.0 -> {
                    val monthlyProj = DayBookParserAndHygiene.round2(tobaccoSpend * 15.0)
                    "Included ${formatMoney(currency, tobaccoSpend)} on Tobacco & Alcohol. Skipping habit days frees ~${formatMoney(currency, monthlyProj)}/mo for investments."
                }
                status == DailySpendStatus.OVER_BUDGET -> {
                    val overBy = DayBookParserAndHygiene.round2((totalSpend - dailyCap).coerceAtLeast(0.0))
                    val driver = if (topCategory.isNotBlank()) " (top driver: $topCategory)" else ""
                    "Exceeded daily cap by ${formatMoney(currency, overBy)}$driver — balance with a low-spend reset day."
                }
                uncatCount > 0 ->
                    "$uncatCount uncategorized entr${if (uncatCount == 1) "y" else "ies"} on this day — tap below to label what it was for."
                status == DailySpendStatus.WATCH ->
                    "Close to your ${formatMoney(currency, dailyCap)} daily cap — pause impulse or discretionary add-ons."
                else -> {
                    val saved = DayBookParserAndHygiene.round2((dailyCap - totalSpend).coerceAtLeast(0.0))
                    if (saved > 0.0) {
                        "Under daily cap by ${formatMoney(currency, saved)} — disciplined pace."
                    } else {
                        "Steady daily spending pace."
                    }
                }
            }

            DailyExpenseSummary(
                dateIso = dateIso,
                dayShortLabel = dayLabel,
                totalSpend = totalSpend,
                totalIncome = totalIncome,
                txCount = debitRows.size,
                topCategory = topCategory,
                tobaccoAlcoholSpend = tobaccoSpend,
                uncategorizedCount = uncatCount,
                status = status,
                advice = advice,
                transactions = dayRows.reversed()
            )
        }
    }

    private fun buildDailyCoaching(
        dailyExpenses7d: List<DailyExpenseSummary>,
        activeSpendDays7d: List<DailyExpenseSummary>,
        todaySpend: Double,
        yesterdaySpend: Double,
        dailyCap: Double,
        remainingSafeCap: Double,
        avgDailySpend7d: Double,
        tobaccoAlcohol7d: Double,
        uncategorizedRecentCount: Int,
        investableSurplus: Double,
        currency: String
    ): Pair<String, List<String>> {
        val suggestions = mutableListOf<String>()
        val overCapDays = dailyExpenses7d.count { it.status == DailySpendStatus.OVER_BUDGET }
        val zeroDays = dailyExpenses7d.count { it.status == DailySpendStatus.NO_SPEND }
        val peakDay = activeSpendDays7d.maxByOrNull { it.totalSpend }

        val headline = when {
            activeSpendDays7d.isEmpty() ->
                "No expenses recorded in the last 7 days — sync your Day Book or tap + Log to track daily outflows."
            dailyCap > 0.0 && todaySpend > dailyCap * 1.2 ->
                "Today's spend (${formatMoney(currency, todaySpend)}) is above your ${formatMoney(currency, dailyCap)}/day cap — freeze discretionary outlays."
            dailyCap > 0.0 && avgDailySpend7d > dailyCap * 1.15 ->
                "7-day pace is ${formatMoney(currency, avgDailySpend7d)}/day vs. your ${formatMoney(currency, dailyCap)}/day target ($overCapDays spike day${if (overCapDays == 1) "" else "s"})."
            yesterdaySpend > 0.0 && dailyCap > 0.0 && yesterdaySpend <= dailyCap ->
                "Yesterday (${formatMoney(currency, yesterdaySpend)}) stayed under your ${formatMoney(currency, dailyCap)}/day target — keep the streak going today."
            else ->
                "7-day daily average is ${formatMoney(currency, avgDailySpend7d)}/day across ${activeSpendDays7d.size} active spending day${if (activeSpendDays7d.size == 1) "" else "s"}."
        }

        if (dailyCap > 0.0) {
            if (remainingSafeCap <= 0.0) {
                suggestions += "Monthly budget is exhausted — switch to strict essentials-only days until next month's cycle resets."
            } else if (avgDailySpend7d > dailyCap) {
                val trimPerDay = DayBookParserAndHygiene.round2(avgDailySpend7d - dailyCap)
                suggestions += "Trim ~${formatMoney(currency, trimPerDay)}/day (staying under ${formatMoney(currency, remainingSafeCap)}/day for remaining days) to bring your month back on target."
            } else {
                val headroomToday = DayBookParserAndHygiene.round2((dailyCap - todaySpend).coerceAtLeast(0.0))
                suggestions += "Safe spending headroom left for today: ${formatMoney(currency, headroomToday)} (7-day avg ${formatMoney(currency, avgDailySpend7d)}/day)."
            }
        }

        if (tobaccoAlcohol7d > 0.0) {
            val habitDays = dailyExpenses7d.count { it.tobaccoAlcoholSpend > 0.0 }
            val monthlySavings = DayBookParserAndHygiene.round2((tobaccoAlcohol7d / 7.0) * 30.0 * 0.5)
            suggestions += "Tobacco & Alcohol showed up on $habitDays of the last 7 days (${formatMoney(currency, tobaccoAlcohol7d)}). Cutting in half saves ~${formatMoney(currency, monthlySavings)}/month."
        }

        if (peakDay != null && dailyCap > 0.0 && peakDay.totalSpend > dailyCap * 1.25) {
            val topCat = peakDay.topCategory.ifBlank { "Uncategorized" }
            suggestions += "Biggest spike this week was ${peakDay.dateIso} (${formatMoney(currency, peakDay.totalSpend)}, led by $topCat) — review if it was one-off or recurring."
        }

        if (uncategorizedRecentCount > 0) {
            suggestions += "$uncategorizedRecentCount recent entries are still Uncategorized — tap any gold row to label it so daily suggestions get sharper."
        } else if (zeroDays >= 2 && investableSurplus >= 2000.0) {
            suggestions += "$zeroDays zero-spend days in the past week! Channel surplus cash (${formatMoney(currency, investableSurplus)}) into open Nepal IPOs or liquid NEPSE picks."
        }

        return headline to suggestions.take(4)
    }

    private fun buildInsights(
        debitBalance: Double,
        creditBalance: Double,
        ssf: SsfSummary,
        currentMonthExpense: Double,
        last30Expense: Double,
        tobaccoAlcohol7d: Double,
        tobaccoAlcohol30d: Double,
        uncategorizedRecentCount: Int,
        uncategorizedRecentAmount: Double,
        latestUncategorizedSample: String,
        investableSurplus: Double,
        marketSnapshot: NepalMarketSnapshot,
        hygiene: FinancialHygieneReport,
        todaySteps: Long,
        avgSteps7d: Long,
        todayMetrics: StepDerivedMetrics,
        healthVitals: HealthVitalsSummary,
        todayEvents: List<CalendarEventItem>,
        pendingTasks: List<SecretaryTask>,
        overdueTasksCount: Int,
        dueTodayTasksCount: Int,
        recentEmails: List<EmailAlertItem>,
        unreadEmailsCount: Int,
        urgentEmailsCount: Int,
        profile: SecretaryProfile
    ): List<ExecutiveInsight> {
        val cur = profile.currencySymbol
        val list = mutableListOf<ExecutiveInsight>()

        if (urgentEmailsCount > 0) {
            val topMail = recentEmails.firstOrNull { !it.isRead && it.isUrgent }
            list += ExecutiveInsight(
                id = "emails_urgent",
                domain = InsightDomain.EMAIL,
                severity = InsightSeverity.CAUTION,
                title = "$urgentEmailsCount Urgent Email Alert${if (urgentEmailsCount > 1) "s" else ""}",
                detail = topMail?.let { "${it.sender}: '${it.subject}' (${it.tag.label})." }
                    ?: "Urgent incoming email alerts are waiting in your Inbox.",
                recommendation = "Review in Schedule -> Email Inbox and tap 'Add Task' on anything requiring follow-up."
            )
        } else if (unreadEmailsCount > 0) {
            val topMail = recentEmails.firstOrNull { !it.isRead }
            list += ExecutiveInsight(
                id = "emails_unread",
                domain = InsightDomain.EMAIL,
                severity = InsightSeverity.INFO,
                title = "$unreadEmailsCount Unread Inbox Alert${if (unreadEmailsCount > 1) "s" else ""}",
                detail = topMail?.let { "Latest from ${it.sender}: '${it.subject}'." }
                    ?: "New incoming email alerts captured on-device.",
                recommendation = "Ask Clara to summarize your inbox or convert key bills/requests into scheduled tasks."
            )
        }

        if (overdueTasksCount > 0) {
            val first = pendingTasks.firstOrNull { it.dueAtMillis != null }
            list += ExecutiveInsight(
                id = "tasks_overdue",
                domain = InsightDomain.SCHEDULE,
                severity = InsightSeverity.CAUTION,
                title = "$overdueTasksCount Overdue Work / Schedule Item${if (overdueTasksCount > 1) "s" else ""}",
                detail = if (first != null) "Top overdue item: '${first.title}' (${first.category.label} · ${first.priority.label})." else "You have overdue tasks awaiting attention.",
                recommendation = "Clear or reschedule overdue items in the Schedule tab before starting new tasks."
            )
        } else if (todayEvents.isNotEmpty() || dueTodayTasksCount > 0) {
            list += ExecutiveInsight(
                id = "schedule_today",
                domain = InsightDomain.SCHEDULE,
                severity = InsightSeverity.INFO,
                title = "Today's Desk: ${todayEvents.size} Event${if (todayEvents.size == 1) "" else "s"} · $dueTodayTasksCount Due Task${if (dueTodayTasksCount == 1) "" else "s"}",
                detail = todayEvents.firstOrNull()?.let { "Next on calendar: ${it.title} (${formatEventTimeRange(it)})." }
                    ?: "Open the Schedule tab to review today's priorities and reminders.",
                recommendation = "Time-block your top priority work item between calendar commitments."
            )
        }

        if (healthVitals.lastNightSleepMinutes in 1..359) {
            list += ExecutiveInsight(
                id = "sleep_short",
                domain = InsightDomain.PHYSICAL,
                severity = InsightSeverity.CAUTION,
                title = "Short Sleep Logged (${formatDurationHoursMins(healthVitals.lastNightSleepMinutes)})",
                detail = "Last night's tracked sleep was under 6 hours (7-day avg: ${formatDurationHoursMins(healthVitals.avgSleepMinutes7d)}).",
                recommendation = "Keep today's schedule focused on essential work and aim for an earlier wind-down tonight."
            )
        } else if (healthVitals.lastNightSleepMinutes >= 420) {
            list += ExecutiveInsight(
                id = "sleep_strong",
                domain = InsightDomain.PHYSICAL,
                severity = InsightSeverity.POSITIVE,
                title = "Solid Recovery Sleep (${formatDurationHoursMins(healthVitals.lastNightSleepMinutes)})",
                detail = buildString {
                    append("Well-rested at ${formatDurationHoursMins(healthVitals.lastNightSleepMinutes)}.")
                    healthVitals.restingHeartRateBpm?.let { append(" Resting HR: $it bpm.") }
                },
                recommendation = "Great recovery baseline for deep work and hitting your daily step goal."
            )
        }

        if (hygiene.duplicatesRemoved > 0) {
            list += ExecutiveInsight(
                id = "hygiene_dups",
                domain = InsightDomain.FINANCIAL,
                severity = InsightSeverity.INFO,
                title = "${hygiene.duplicatesRemoved} Duplicate Sheet Rows Filtered",
                detail = "Your Day Book contained ${hygiene.rawDebitRows} raw rows; your secretary isolated ${hygiene.uniqueDebitRows} unique transactions for accurate reporting.",
                recommendation = "Deduplicate the source Google Sheet so formulas and charts stay accurate."
            )
        }

        if (hygiene.balanceAnomalies.isNotEmpty()) {
            val latest = hygiene.balanceAnomalies.last()
            list += ExecutiveInsight(
                id = "balance_gap",
                domain = InsightDomain.FINANCIAL,
                severity = InsightSeverity.CAUTION,
                title = "Missing Entry Detected (${latest.dateIso})",
                detail = "Running balance shifted by ${formatSignedMoney(cur, latest.difference)} near '${latest.description}' (expected ${formatMoney(cur, latest.expectedBalance)}, recorded ${formatMoney(cur, latest.actualBalance)}).",
                recommendation = "Check your bank statement for ${latest.dateIso} to log the missing credit/debit."
            )
        }

        if (profile.monthlySpendBudget > 0 && currentMonthExpense > 0) {
            val pct = (currentMonthExpense / profile.monthlySpendBudget * 100.0).roundToInt()
            if (pct >= 85) {
                list += ExecutiveInsight(
                    id = "budget_pace",
                    domain = InsightDomain.FINANCIAL,
                    severity = InsightSeverity.CAUTION,
                    title = "Monthly Budget at $pct%",
                    detail = "Spending for the active month is ${formatMoney(cur, currentMonthExpense)} against your ${formatMoney(cur, profile.monthlySpendBudget)} cap.",
                    recommendation = "Freeze non-essential discretionary expenses for the next 5 days."
                )
            } else {
                list += ExecutiveInsight(
                    id = "budget_healthy",
                    domain = InsightDomain.FINANCIAL,
                    severity = InsightSeverity.POSITIVE,
                    title = "Budget Discipline On Track ($pct%)",
                    detail = "Active month spend is ${formatMoney(cur, currentMonthExpense)} vs. ${formatMoney(cur, profile.monthlySpendBudget)} target with ${formatMoney(cur, debitBalance)} liquid cash.",
                    recommendation = "Keep daily discretionary outflow under ${formatMoney(cur, (profile.monthlySpendBudget - currentMonthExpense).coerceAtLeast(0.0) / 10.0)}."
                )
            }
        }

        if (tobaccoAlcohol7d >= 200.0 || tobaccoAlcohol30d >= 1200.0) {
            val pctStr = if (last30Expense > 0) {
                " (${String.format(Locale.US, "%.1f", (tobaccoAlcohol30d / last30Expense) * 100.0)}% of 30d outflow)"
            } else ""
            val annualSavings = DayBookParserAndHygiene.round2(maxOf(tobaccoAlcohol30d, tobaccoAlcohol7d * 4.0) * 0.4 * 12.0)
            list += ExecutiveInsight(
                id = "habit_spend",
                domain = InsightDomain.CROSS_DOMAIN,
                severity = InsightSeverity.CAUTION,
                title = "Tobacco & Alcohol Alert: ${formatMoney(cur, tobaccoAlcohol30d)} (30d)",
                detail = "Spent ${formatMoney(cur, tobaccoAlcohol7d)} in the last 7 days and ${formatMoney(cur, tobaccoAlcohol30d)} over 30 days$pctStr.",
                recommendation = "Trimming this by 40% redirects ~${formatMoney(cur, annualSavings)}/year into IPOs or NEPSE shares while improving stamina."
            )
        }

        if (uncategorizedRecentCount > 0) {
            val sampleHint = latestUncategorizedSample.takeIf { it.isNotBlank() }?.let { " (e.g. '$it')" }.orEmpty()
            list += ExecutiveInsight(
                id = "uncategorized_clarify",
                domain = InsightDomain.FINANCIAL,
                severity = InsightSeverity.INFO,
                title = "$uncategorizedRecentCount Uncategorized Recent Entr${if (uncategorizedRecentCount == 1) "y" else "ies"} (${formatMoney(cur, uncategorizedRecentAmount)})",
                detail = "Some recent entries$sampleHint lack clear descriptions or categories, which limits exact spending advice.",
                recommendation = "Open Finances -> Uncategorized and tap any entry to label what it was for."
            )
        }

        if (investableSurplus >= 2000.0 && marketSnapshot.hasMarketData) {
            val generalOpen = marketSnapshot.openIpos.firstOrNull { it.isGeneralPublic }
            val generalUpcoming = marketSnapshot.upcomingIpos.firstOrNull { it.isGeneralPublic }
            val topStock = marketSnapshot.promisingStocks.firstOrNull()
            val (title, detail, rec) = when {
                generalOpen != null -> Triple(
                    "Open Nepal IPO: ${generalOpen.companyName} (${generalOpen.stockSymbol})",
                    "Investable surplus is ${formatMoney(cur, investableSurplus)} after Credit Card & monthly buffer. ${generalOpen.companyName} (${generalOpen.sectorName}) is Open until ${generalOpen.closingDateAd} (min ${formatMoney(cur, generalOpen.minInvestmentNpr)}).",
                    "Review rating/prospectus in Finances -> IPO & NEPSE Radar and apply via MeroShare if it fits your risk profile."
                )
                generalUpcoming != null -> Triple(
                    "Upcoming Nepal IPO: ${generalUpcoming.companyName} (${generalUpcoming.stockSymbol})",
                    "You have ${formatMoney(cur, investableSurplus)} investable surplus. ${generalUpcoming.companyName} opens ${generalUpcoming.openingDateAd} (min ${formatMoney(cur, generalUpcoming.minInvestmentNpr)}${if (generalUpcoming.rating.isNotBlank()) " · ${generalUpcoming.rating}" else ""}).",
                    "Keep ${formatMoney(cur, generalUpcoming.minInvestmentNpr)} parked in MeroShare/ASBA and review secondary picks in Finances."
                )
                topStock != null -> Triple(
                    "Investable Surplus Ready: ${formatMoney(cur, investableSurplus)}",
                    "Live NEPSE screen highlights ${topStock.symbol} (LTP ${formatMoney(cur, topStock.ltp)}, ${String.format(Locale.US, "%+.2f%%", topStock.percentChange)}, ${topStock.signalTag}).",
                    "Open Finances -> IPO & NEPSE Radar or ask Clara for a disciplined SIP/secondary allocation plan."
                )
                else -> Triple("", "", "")
            }
            if (title.isNotBlank()) {
                list += ExecutiveInsight(
                    id = "nepal_ipo_opportunity",
                    domain = InsightDomain.FINANCIAL,
                    severity = InsightSeverity.POSITIVE,
                    title = title,
                    detail = detail,
                    recommendation = rec
                )
            }
        }

        if (ssf.refundableAmount > 0 && ssf.totalDueAmount > 0) {
            list += ExecutiveInsight(
                id = "ssf_position",
                domain = InsightDomain.FINANCIAL,
                severity = InsightSeverity.POSITIVE,
                title = "SSF Net Equity: ${formatMoney(cur, ssf.netEquity)}",
                detail = "Savings (${formatMoney(cur, ssf.refundableAmount)}) exceed Special Loan due (${formatMoney(cur, ssf.totalDueAmount)}), and accrued interest beats loan interest by ${formatMoney(cur, ssf.interestSpread)}.",
                recommendation = if (ssf.refErrorDetected) "Note: Sheet cell K3 has #REF!; calculated accurately here." else "Maintain regular SSF contributions while servicing Credit Card balance (${formatMoney(cur, abs(creditBalance))})."
            )
        }

        val stepPct = if (profile.dailyStepGoal > 0) (todaySteps * 100 / profile.dailyStepGoal).toInt() else 0
        if (todaySteps == 0L && avgSteps7d == 0L) {
            list += ExecutiveInsight(
                id = "steps_setup",
                domain = InsightDomain.PHYSICAL,
                severity = InsightSeverity.INFO,
                title = "Connect OnePlus 13 Steps",
                detail = "Grant Health Connect or Physical Activity permission so your secretary can monitor daily movement automatically.",
                recommendation = "Open Health -> Health & Watch to authorize Health Connect and enable ColorOS 17 background activity."
            )
        } else if (stepPct >= 100) {
            list += ExecutiveInsight(
                id = "steps_hit",
                domain = InsightDomain.PHYSICAL,
                severity = InsightSeverity.POSITIVE,
                title = "Daily Step Goal Achieved ($todaySteps steps)",
                detail = "Covered ${String.format(Locale.US, "%.2f", todayMetrics.distanceKm)} km (~${todayMetrics.caloriesKcal} kcal, ${todayMetrics.activeMinutes} active mins). 7-day avg: $avgSteps7d steps.",
                recommendation = "Great physical discipline today — stay hydrated and keep the streak alive tomorrow."
            )
        } else {
            val remaining = (profile.dailyStepGoal - todaySteps).coerceAtLeast(0L)
            list += ExecutiveInsight(
                id = "steps_pace",
                domain = InsightDomain.PHYSICAL,
                severity = InsightSeverity.INFO,
                title = "$remaining Steps Remaining Today",
                detail = "Currently at $todaySteps / ${profile.dailyStepGoal} steps (${String.format(Locale.US, "%.2f", todayMetrics.distanceKm)} km, ${todayMetrics.caloriesKcal} kcal). A brisk 20-minute walk adds ~2,000 steps.",
                recommendation = "Schedule a short walk after your next work block to stay on pace for ${profile.dailyStepGoal} steps."
            )
        }

        return list.take(6)
    }

    fun buildGemmaDossier(
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile,
        recentTransactions: List<TransactionRecord>,
        userQuery: String = "",
        recentContextHint: String = "",
        today: LocalDate = LocalDate.now()
    ): String {
        val c = profile.currencySymbol
        val todayIso = today.format(isoFmt)
        val yesterdayDate = today.minusDays(1)
        val yesterdayIso = yesterdayDate.format(isoFmt)
        val sb = StringBuilder()
        sb.appendLine("=== EXECUTIVE CLIENT DOSSIER (LIVE VERIFIED METRICS) ===")
        sb.appendLine("Client: ${profile.userName} | Currency: $c | Today: $todayIso (${today.dayOfWeek}) | Yesterday: $yesterdayIso (${yesterdayDate.dayOfWeek}) | Active Month: ${snapshot.currentMonthKey}")
        sb.appendLine("Authoritative Targets: Monthly Spend Budget = ${formatMoney(c, profile.monthlySpendBudget)} | Daily Step Goal = ${profile.dailyStepGoal} steps")
        sb.appendLine("Financial Priorities: ${profile.financialGoals}")
        sb.appendLine("Physical Activity Priorities: ${profile.healthGoals}")
        if (profile.customDossierNotes.isNotBlank()) {
            sb.appendLine("Client Notes: ${profile.customDossierNotes}")
        }
        sb.appendLine()
        sb.appendLine("[1. FINANCIAL HEALTH - DAY BOOK (DEDUPLICATED)]")
        if (userQuery.isNotBlank()) {
            LedgerQueryEngine.tryAnswerQuery(userQuery, recentTransactions, c, today)?.let { lq ->
                sb.appendLine(
                    "- EXACT LEDGER QUERY MATCH (${lq.subjectLabel} · ${lq.periodLabel}): Total ${formatMoney(c, lq.totalAmount)} across ${lq.entryCount} entries" +
                        (lq.coverageNote?.let { " | $it" }.orEmpty())
                )
            }
        }
        sb.appendLine("- Liquid Debit Balance: ${formatMoney(c, snapshot.debitBalance)} | Credit Card: ${formatMoney(c, snapshot.creditCardBalance)} | Investable Surplus (after CC & monthly buffer): ${formatMoney(c, snapshot.investableSurplus)}")
        if (snapshot.ssfSummary.refundableAmount > 0) {
            val ssf = snapshot.ssfSummary
            sb.appendLine(
                "- SSF Savings (${ssf.contributedMonths} months): Refundable ${formatMoney(c, ssf.refundableAmount)} " +
                    "(Pension ${formatMoney(c, ssf.pensionAmount)} + Retirement ${formatMoney(c, ssf.retirementAmount)} + Return ${formatMoney(c, ssf.interestAmount)}) | " +
                    "FY Accrued Interest ${formatMoney(c, ssf.accruedInterest)}"
            )
            sb.appendLine(
                "- SSF Special Loan (Applied Period: ${ssf.loanAppliedPeriod}): Due Principal ${formatMoney(c, ssf.duePrincipal)} + " +
                    "Account Interest ${formatMoney(c, ssf.accountInterest)} = Total Due ${formatMoney(c, ssf.totalDueAmount)} | " +
                    "Net Equity ${formatMoney(c, ssf.netEquity)} (w/ Accrued: ${formatMoney(c, ssf.netEquityWithAccrued)}) | " +
                    "Interest Spread: ${formatSignedMoney(c, ssf.interestSpread)}"
            )
            snapshot.ssfPayoffPlan?.let { plan ->
                val scSummary = plan.scenarios.joinToString(" | ") {
                    "${it.label}: ${formatMoney(c, it.monthlyPayment)}/mo"
                }
                sb.appendLine(
                    "- SSF Loan Payoff Plan (${String.format(Locale.US, "%.2f", plan.annualLoanRatePct)}% loan vs ${String.format(Locale.US, "%.2f", plan.annualSavingsReturnPct)}% savings · Daily interest ${formatMoney(c, plan.dailyInterestNow)}/d · Ashad End ${plan.nextAshadEndIso} [${plan.daysToAshadEnd}d], FY interest due ${formatMoney(c, plan.projectedInterestByAshadEnd)}): " +
                        "Target ${plan.selectedScenario.months}m = ${formatMoney(c, plan.selectedScenario.monthlyPayment)}/mo (clears ${plan.selectedScenario.payoffDateLabel}) | Options: $scSummary"
                )
                if (isSsfLoanQuery(userQuery, recentContextHint, snapshot)) {
                    SsfLoanPayoffPlanner.parseCustomQuery(userQuery)?.let { req ->
                        val capacity = (snapshot.last30DaysIncome - snapshot.last30DaysExpense).coerceAtLeast(0.0)
                        val custom = SsfLoanPayoffPlanner.evaluateCustomRequest(
                            plan = plan,
                            request = req,
                            currency = c,
                            monthlyCapacity = capacity,
                            today = today
                        )
                        sb.appendLine(
                            "- CLIENT REQUESTED CUSTOM SSF PLAN (${custom.durationLabel}): Monthly ${formatMoney(c, custom.monthlyPayment)}/mo | Clears ${custom.payoffDateLabel} | Future Interest ${formatMoney(c, custom.totalFutureInterest)} | Total Outlay ${formatMoney(c, custom.totalCashOutlay)} | Affordability: ${custom.affordabilityLabel} | ${custom.note}"
                        )
                    }
                }
            }
        }
        if (snapshot.earningsTotal > 0) {
            sb.appendLine("- Extra Earnings (${snapshot.earningsMonthLabel}): ${formatMoney(c, snapshot.earningsTotal)}")
        }
        sb.appendLine("- Active Month (${snapshot.currentMonthKey}): Income ${formatMoney(c, snapshot.currentMonthIncome)}, Expense ${formatMoney(c, snapshot.currentMonthExpense)} (${snapshot.budgetUsedPercent}% of ${formatMoney(c, profile.monthlySpendBudget)} budget)")
        sb.appendLine("- Rolling 30-Day: Income ${formatMoney(c, snapshot.last30DaysIncome)}, Expense ${formatMoney(c, snapshot.last30DaysExpense)}, Daily Burn ${formatMoney(c, snapshot.dailyBurnRate30d)}/day")
        sb.appendLine("- Daily Cap: ${formatMoney(c, snapshot.dailyBudgetAllowance)}/day | 7d Avg: ${formatMoney(c, snapshot.avgDailySpend7d)}/day | Coach: ${snapshot.dailyCoachingHeadline}")
        if (snapshot.tobaccoAlcohol7d > 0 || snapshot.tobaccoAlcohol30d > 0) {
            sb.appendLine("- Tobacco & Alcohol: 7d ${formatMoney(c, snapshot.tobaccoAlcohol7d)} | 30d ${formatMoney(c, snapshot.tobaccoAlcohol30d)}")
        }
        if (snapshot.topCategories30d.isNotEmpty()) {
            val cats = snapshot.topCategories30d.joinToString("; ") {
                "${it.category}: ${formatMoney(c, it.amount)} (${it.sharePercent}%)"
            }
            sb.appendLine("- Top Spend Categories (30d): $cats")
        }
        if (snapshot.hygieneReport.duplicatesRemoved > 0 || snapshot.hygieneReport.balanceAnomalies.isNotEmpty() || snapshot.uncategorizedRecentCount > 0) {
            sb.appendLine("- Data Hygiene: ${snapshot.hygieneReport.duplicatesRemoved} duplicate rows filtered; ${snapshot.hygieneReport.balanceAnomalies.size} balance gaps flagged; ${snapshot.uncategorizedRecentCount} recent uncategorized entries (${formatMoney(c, snapshot.uncategorizedRecentAmount)}).")
        }

        // Chronological daily spending breakdown (fixes old Credit Card tail bug!)
        val chronologicalDesc = recentTransactions
            .withIndex()
            .filter { it.value.dateIso != "0000-00-00" }
            .sortedWith(compareByDescending<IndexedValue<TransactionRecord>> { it.value.dateIso }.thenByDescending { it.index })
            .map { it.value }

        val todayTxns = chronologicalDesc.filter { it.dateIso == todayIso && it.debit > 0.0 }
        val yesterdayTxns = chronologicalDesc.filter { it.dateIso == yesterdayIso && it.debit > 0.0 }
        sb.appendLine("- Today ($todayIso) Spending: ${formatMoney(c, snapshot.todaySpend)} (${todayTxns.size} txns)${if (todayTxns.isEmpty()) " — none synced yet" else ""}")
        todayTxns.forEach { tx -> sb.appendLine(formatDossierTxnLine(tx, c)) }
        sb.appendLine("- Yesterday ($yesterdayIso) Spending: ${formatMoney(c, snapshot.yesterdaySpend)} (${yesterdayTxns.size} txns)")
        yesterdayTxns.forEach { tx -> sb.appendLine(formatDossierTxnLine(tx, c)) }

        val last7DaysSummary = (0L..6L).mapNotNull { offset ->
            val dIso = today.minusDays(offset).format(isoFmt)
            val dayTxns = chronologicalDesc.filter { it.dateIso == dIso && it.accountType == AccountType.DEBIT }
            if (dayTxns.isEmpty()) null else {
                val spend = DayBookParserAndHygiene.round2(dayTxns.sumOf { it.debit })
                val inc = DayBookParserAndHygiene.round2(dayTxns.sumOf { it.credit })
                val incStr = if (inc > 0) "/+${inc.toInt()}" else ""
                "${dIso.takeLast(5)}:${spend.toInt()}$incStr"
            }
        }
        if (last7DaysSummary.isNotEmpty()) {
            sb.appendLine("- Last 7d Daily Debit/Credit ($c): ${last7DaysSummary.joinToString(" | ")}")
        }

        val printedIds = (todayTxns + yesterdayTxns).map { it.id }.toMutableSet()
        val recentEarlier = chronologicalDesc.filter { it.id !in printedIds }.take(10)
        if (recentEarlier.isNotEmpty()) {
            sb.appendLine("- Prior Recent Transactions (Newest First):")
            recentEarlier.forEach { tx ->
                printedIds += tx.id
                sb.appendLine(formatDossierTxnLine(tx, c))
            }
        }

        // Uncategorized entries needing user clarification (exclude already printed)
        val recent14Start = today.minusDays(13).format(isoFmt)
        val uncatRecent = chronologicalDesc
            .filter { it.id !in printedIds && it.dateIso >= recent14Start && it.category.equals("Uncategorized", ignoreCase = true) }
            .take(3)
        if (uncatRecent.isNotEmpty()) {
            sb.appendLine("- Uncategorized Entries to Clarify:")
            uncatRecent.forEach { tx ->
                printedIds += tx.id
                sb.appendLine(formatDossierTxnLine(tx, c))
            }
        }

        // Query-aware lookup across the full ledger so specific date/merchant/category questions always get exact rows
        val matched = findQueryMatchedTransactions(chronologicalDesc, userQuery, alreadyIncluded = printedIds).take(6)
        if (matched.isNotEmpty()) {
            sb.appendLine("- Query-Matched Historical Entries:")
            matched.forEach { tx -> sb.appendLine(formatDossierTxnLine(tx, c)) }
        }
        sb.appendLine()
        sb.appendLine("[2. PHYSICAL HEALTH & WATCH VITALS]")
        val peakStr = snapshot.peakHourToday?.let { " | Peak ${formatHourLabel(it)}" }.orEmpty()
        sb.appendLine("- Today Steps: ${snapshot.todaySteps} / ${profile.dailyStepGoal} (${String.format(Locale.US, "%.2f", snapshot.todayMetrics.distanceKm)} km, ${snapshot.todayMetrics.caloriesKcal} kcal)$peakStr | 7d Avg: ${snapshot.avgSteps7d} | Streak: ${snapshot.stepStreakDays}d")
        val vitals = snapshot.healthVitals
        if (vitals.hasAnyWatchData) {
            val parts = buildList {
                if (vitals.lastNightSleepMinutes > 0) add("Sleep ${formatDurationHoursMins(vitals.lastNightSleepMinutes)}")
                vitals.restingHeartRateBpm?.let { add("Resting HR $it bpm") }
                vitals.latestHeartRateBpm?.let { add("Latest HR $it bpm") }
                vitals.latestSpo2Percent?.let { add("SpO2 ${String.format(Locale.US, "%.1f", it)}%") }
                if (vitals.workoutsThisWeek > 0) add("Workouts 7d: ${vitals.workoutsThisWeek}")
            }
            sb.appendLine("- Watch Vitals: ${parts.joinToString(" | ")}")
        }

        sb.appendLine()
        sb.appendLine("[3. SCHEDULE & TASKS]")
        sb.appendLine("- Calendar Today: ${snapshot.todayEvents.size} | 7d: ${snapshot.upcomingEvents7d.size} | Pending Tasks: ${snapshot.pendingTasks.size} (Overdue: ${snapshot.overdueTasksCount})")
        snapshot.todayEvents.take(4).forEach { ev ->
            sb.appendLine("  * Today ${formatEventTimeRange(ev)} | ${ev.title.take(48)}")
        }
        snapshot.pendingTasks.take(5).forEach { task ->
            val dueLbl = task.dueAtMillis?.let { formatMillisDateTime(it) } ?: "No deadline"
            sb.appendLine("  * [${task.priority.label}] ${task.title.take(48)} ($dueLbl)")
        }

        if (snapshot.recentEmails.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[4. RECENT EMAIL ALERTS (${snapshot.unreadEmailsCount} unread, ${snapshot.urgentEmailsCount} urgent)]")
            snapshot.recentEmails.take(5).forEach { mail ->
                val stateLbl = if (mail.isRead) "READ" else if (mail.isUrgent) "URGENT" else "UNREAD"
                val snip = if (mail.snippet.isNotBlank()) " — ${mail.snippet.take(55)}" else ""
                sb.appendLine("  * [$stateLbl/${mail.tag.label}] ${mail.sender.take(28)}: ${mail.subject.take(50)}$snip")
            }
        }

        if (snapshot.insights.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[5. KEY ALERTS]")
            snapshot.insights.take(4).forEach { sb.appendLine("- ${it.title}: ${it.detail.take(120)}") }
        }

        val mkt = snapshot.marketSnapshot
        if (mkt.hasMarketData || snapshot.investableSurplus > 0.0) {
            sb.appendLine()
            sb.appendLine("[6. NEPAL IPO & NEPSE INVESTMENT RADAR]")
            sb.appendLine("- Investable Surplus: ${formatMoney(c, snapshot.investableSurplus)}${if (mkt.marketAsOfLabel.isNotBlank()) " | ${mkt.marketAsOfLabel}" else ""}")
            if (mkt.openIpos.isNotEmpty()) {
                mkt.openIpos.take(3).forEach { ipo ->
                    val aud = if (ipo.isGeneralPublic) "General" else ipo.shareType
                    val rat = if (ipo.rating.isNotBlank()) " | ${ipo.rating}" else ""
                    sb.appendLine("  * IPO OPEN ($aud): ${ipo.companyName} (${ipo.stockSymbol}) Min ${formatMoney(c, ipo.minInvestmentNpr)} Closes ${ipo.closingDateAd}$rat")
                }
            }
            if (mkt.upcomingIpos.isNotEmpty()) {
                mkt.upcomingIpos.take(2).forEach { ipo ->
                    val aud = if (ipo.isGeneralPublic) "General" else ipo.shareType
                    sb.appendLine("  * IPO UPCOMING ($aud): ${ipo.companyName} (${ipo.stockSymbol}) ${ipo.openingDateAd}..${ipo.closingDateAd}")
                }
            }
            if (mkt.promisingStocks.isNotEmpty()) {
                mkt.promisingStocks.take(4).forEach { st ->
                    val cr = String.format(Locale.US, "%.1f", st.turnoverNpr / 10_000_000.0)
                    sb.appendLine("  * NEPSE ${st.symbol}: ${formatMoney(c, st.ltp)} (${String.format(Locale.US, "%+.2f%%", st.percentChange)}) ${cr}Cr | ${st.signalTag}")
                }
            }
        }

        val wp = snapshot.workPortfolio
        if (wp.totalProjects > 0 || snapshot.recentWorkDocs.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[7. WORK PROJECTS, PROFITS & GOOGLE DOCS/SHEETS]")
            if (wp.totalProjects > 0) {
                sb.appendLine("- Portfolio: ${wp.activeCount} active, ${wp.upcomingCount} upcoming, ${wp.completedCount} done | Pending items: ${wp.totalPendingItems} | Overdue: ${wp.overdueProjectsCount}")
                sb.appendLine("- Financials: Revenue ${formatMoney(c, wp.totalRevenue)} | Cost ${formatMoney(c, wp.totalCost)} | Net Profit ${formatSignedMoney(c, wp.totalProfit)} (${String.format(Locale.US, "%.1f%%", wp.overallMarginPct)} margin)")
                snapshot.activeProjects.take(6).forEach { proj ->
                    val due = if (proj.dueDateIso.isNotBlank()) " | Due ${proj.dueDateIso}" else ""
                    val pend = if (proj.pendingCount > 0) " | Pending(${proj.pendingCount}): ${proj.pendingItemsList.take(2).joinToString("; ").take(70)}" else ""
                    sb.appendLine("  * [${proj.status.label} ${proj.completionPercent}%] ${proj.name}: Profit ${formatSignedMoney(c, proj.netProfit)} (${String.format(Locale.US, "%.1f%%", proj.marginPercent)})$due$pend")
                }
            }
            if (snapshot.recentWorkDocs.isNotEmpty()) {
                sb.appendLine("- Recent Synced Work Docs & Sheets (${snapshot.recentWorkDocs.size}):")
                snapshot.recentWorkDocs.take(5).forEach { doc ->
                    val kind = if (doc.mimeType == "google_sheet") "Sheet" else "Doc"
                    val snip = if (doc.snippet.isNotBlank()) " — ${doc.snippet.take(90)}" else ""
                    sb.appendLine("  * [$kind ${doc.lastModifiedIso}] ${doc.title}$snip")
                }
            }
        }

        if (snapshot.recentWhatsAppMessages.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[8. RECENT WHATSAPP CHATS (${snapshot.activeWhatsAppChatsCount} chats, ${snapshot.unreadWhatsAppCount} unread)]")
            snapshot.recentWhatsAppMessages.take(8).forEach { wa ->
                val who = if (wa.isGroup && !wa.sender.equals(wa.chatTitle, ignoreCase = true)) {
                    "${wa.chatTitle}/${wa.sender}"
                } else wa.chatTitle
                sb.appendLine("  * [${formatMillisDateTime(wa.timestampMillis)}] ${who.take(36)}: ${wa.messageText.take(90)}")
            }
        }

        val dh = snapshot.digitalHabits
        if (dh.hasAnyUsageData || dh.totalStoredActivityItems > 0) {
            sb.appendLine()
            sb.appendLine("[9. DIGITAL HABITS, SCROLLING & BROWSING]")
            if (dh.hasAnyUsageData) {
                sb.appendLine(
                    "- Focus Score: ${dh.focusScorePct}% | Today: ${formatDurationHoursMins(dh.todayTotalMinutes)} total " +
                        "(Social/Video ${formatDurationHoursMins(dh.todaySocialMinutes)} vs ${profile.dailySocialLimitMinutes}m cap, " +
                        "Work/Docs ${formatDurationHoursMins(dh.todayWorkMinutes)}, Browsing ${formatDurationHoursMins(dh.todayBrowsingMinutes)}, " +
                        "Late-night 22:00-04:00 ${formatDurationHoursMins(dh.todayLateNightMinutes)})"
                )
                sb.appendLine("- 7d Avg: Social ${formatDurationHoursMins(dh.avgDailySocialMinutes7d)}/d | Work ${formatDurationHoursMins(dh.avgDailyWorkMinutes7d)}/d | Late-night total ${formatDurationHoursMins(dh.totalLateNightMinutes7d)}")
                val topToday = dh.topAppsToday.ifEmpty { dh.topApps7d }.take(6).joinToString("; ") {
                    "${it.appLabel} ${formatDurationHoursMins(it.totalMinutes)} (${it.launchCount}x)"
                }
                if (topToday.isNotBlank()) sb.appendLine("- Top Apps: $topToday")
            }
            if (dh.topDomainsOrChannels.isNotEmpty()) {
                val doms = dh.topDomainsOrChannels.take(6).joinToString(", ") { "${it.label}(${it.count})" }
                sb.appendLine("- Top Chrome Domains & YouTube Channels: $doms")
            }
            if (dh.topTopics.isNotEmpty()) {
                val topics = dh.topTopics.take(5).joinToString(", ") { "${it.label}(${it.count})" }
                sb.appendLine("- Top Browsing/Watch Topics: $topics")
            }
        }

        if (snapshot.proactiveSuggestions.isNotEmpty() || snapshot.weeklyExecutiveProfile.hasContent) {
            sb.appendLine()
            sb.appendLine("[10. PROACTIVE CHIEF-OF-STAFF SUGGESTIONS & WEEKLY PATTERNS]")
            if (snapshot.weeklyExecutiveProfile.headline.isNotBlank()) {
                sb.appendLine("- Weekly Pattern Headline: ${snapshot.weeklyExecutiveProfile.headline}")
            }
            snapshot.proactiveSuggestions.take(4).forEach { s ->
                sb.appendLine("  * [${s.type.label} · ${s.sourceLabel}] ${s.title}: ${s.detail.take(120)}")
            }
        }

        val mt = snapshot.musicTaste
        if (mt.hasMusicData) {
            sb.appendLine()
            sb.appendLine("[11. MUSIC TASTE & ONEPLUS MUSIC BETA]")
            if (mt.nowPlayingTitle.isNotBlank()) {
                val playWord = if (mt.isNowPlaying) "Now Playing" else "Paused"
                sb.appendLine("- $playWord: ${mt.nowPlayingTitle} — ${mt.nowPlayingArtist}")
            }
            sb.appendLine("- Taste Summary: ${mt.tasteHeadline} (Tracked plays: ${mt.totalTrackedPlays} · Favorites: ${mt.favoritesCount} · Library: ${mt.librarySize})")
            if (mt.topArtists.isNotEmpty()) {
                sb.appendLine("- Top Artists: ${mt.topArtists.take(6).joinToString(", ") { "${it.label}(${it.count})" }}")
            }
            if (mt.topGenres.isNotEmpty()) {
                sb.appendLine("- Top Genres/Vibes: ${mt.topGenres.take(5).joinToString(", ") { it.label }}")
            }
            if (mt.moodTraits.isNotEmpty()) {
                sb.appendLine("- Listening Traits: ${mt.moodTraits.joinToString(" · ")}")
            }
        }
        return sb.toString()
    }

    private fun formatDossierTxnLine(tx: TransactionRecord, currency: String): String {
        val kind = if (tx.debit > 0) "-${formatMoney(currency, tx.debit)}" else "+${formatMoney(currency, tx.credit)}"
        val acct = if (tx.accountType == AccountType.CREDIT) "[CC] " else ""
        return "  * ${tx.dateIso} | $acct${tx.normalizedDescription.ifBlank { "(blank)" }.take(34)} | $kind | ${tx.category}"
    }

    private fun findQueryMatchedTransactions(
        chronologicalDesc: List<TransactionRecord>,
        userQuery: String,
        alreadyIncluded: Set<String>
    ): List<TransactionRecord> {
        val q = userQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) return emptyList()
        val stopWords = setOf(
            "what", "when", "where", "how", "much", "did", "spend", "spent", "spending", "expense",
            "expenses", "today", "yesterday", "week", "month", "last", "about", "check", "show",
            "tell", "give", "please", "with", "from", "have", "that", "this", "your", "mine"
        )
        val tokens = Regex("[a-z0-9\\-]{3,}").findAll(q).map { it.value }.filterNot { it in stopWords }.toList()
        if (tokens.isEmpty()) return emptyList()
        return chronologicalDesc
            .filter { tx ->
                tx.id !in alreadyIncluded && tokens.any { tok ->
                    tx.dateIso.contains(tok, ignoreCase = true) ||
                        tx.normalizedDescription.contains(tok, ignoreCase = true) ||
                        tx.description.contains(tok, ignoreCase = true) ||
                        tx.category.contains(tok, ignoreCase = true)
                }
            }
            .take(12)
    }

    fun buildDeterministicBriefing(snapshot: ExecutiveSnapshot, profile: SecretaryProfile): String {
        val c = profile.currencySymbol
        val sb = StringBuilder()
        sb.appendLine("Executive Briefing for ${profile.userName}")
        sb.appendLine()
        sb.appendLine("1. Schedule & Work Priorities")
        if (snapshot.todayEvents.isEmpty() && snapshot.pendingTasks.isEmpty()) {
            sb.appendLine("• Calendar and task desk are currently clear. Connect your phone calendar or add work reminders in the Schedule tab.")
        } else {
            sb.appendLine("• Today's Calendar: ${snapshot.todayEvents.size} meeting${if (snapshot.todayEvents.size == 1) "" else "s"} (${snapshot.upcomingEvents7d.size} over the next 7 days).")
            snapshot.todayEvents.take(3).forEach { ev ->
                sb.appendLine("  – ${formatEventTimeRange(ev)}: ${ev.title}")
            }
            sb.appendLine("• Work Tasks: ${snapshot.pendingTasks.size} open (${snapshot.overdueTasksCount} overdue · ${snapshot.dueTodayTasksCount} due today).")
            snapshot.pendingTasks.take(3).forEach { t ->
                val due = t.dueAtMillis?.let { " · ${formatMillisDateTime(it)}" }.orEmpty()
                sb.appendLine("  – [${t.priority.label}] ${t.title}$due")
            }
        }
        if (snapshot.recentEmails.isNotEmpty()) {
            sb.appendLine("• Email Inbox: ${snapshot.unreadEmailsCount} unread (${snapshot.urgentEmailsCount} urgent) across Gmail/Outlook/Edison Mail alerts.")
            snapshot.recentEmails.filter { !it.isRead }.take(2).forEach { m ->
                sb.appendLine("  – [${m.tag.label}] ${m.sender}: ${m.subject}")
            }
        }
        sb.appendLine()
        sb.appendLine("2. Financial Position")
        if (snapshot.hygieneReport.uniqueDebitRows > 0) {
            sb.appendLine("• Liquid balance stands at ${formatMoney(c, snapshot.debitBalance)}, with Credit Card at ${formatMoney(c, snapshot.creditCardBalance)} and SSF net equity at ${formatMoney(c, snapshot.ssfSummary.netEquity)}.")
            sb.appendLine("• Active month (${snapshot.currentMonthKey}): ${formatMoney(c, snapshot.currentMonthExpense)} spent vs. ${formatMoney(c, snapshot.currentMonthIncome)} received (${snapshot.budgetUsedPercent}% of your ${formatMoney(c, profile.monthlySpendBudget)} budget; 30d burn ${formatMoney(c, snapshot.dailyBurnRate30d)}/day).")
            snapshot.topCategories30d.firstOrNull()?.let { top ->
                sb.appendLine("• Top 30-day category: ${top.category} at ${formatMoney(c, top.amount)} (${top.sharePercent}%).")
            }
        } else {
            sb.appendLine("• Day Book is not synced yet. Connect your Apps Script URL or import DayBook_Bootstrap.json in Setup to activate live financial auditing.")
        }
        sb.appendLine()
        sb.appendLine("3. Physical Health & Watch Vitals")
        val rem = (profile.dailyStepGoal - snapshot.todaySteps).coerceAtLeast(0L)
        val m = snapshot.todayMetrics
        sb.appendLine("• Today: ${snapshot.todaySteps} / ${profile.dailyStepGoal} steps (${String.format(Locale.US, "%.2f", m.distanceKm)} km · ${m.caloriesKcal} kcal · ${m.activeMinutes} min). ${if (rem == 0L) "Target achieved." else "$rem steps remaining."}")
        sb.appendLine("• 7-day average: ${snapshot.avgSteps7d} steps/day · Weekly total: ${snapshot.weeklyStepsTotal} · Streak: ${snapshot.stepStreakDays}d.")
        if (snapshot.healthVitals.hasAnyWatchData) {
            val v = snapshot.healthVitals
            val extras = buildList {
                if (v.lastNightSleepMinutes > 0) add("Sleep ${formatDurationHoursMins(v.lastNightSleepMinutes)}")
                v.restingHeartRateBpm?.let { add("Resting HR $it bpm") }
                v.latestSpo2Percent?.let { add("SpO2 ${String.format(Locale.US, "%.1f", it)}%") }
                if (v.workoutsThisWeek > 0) add("${v.workoutsThisWeek} workouts (${v.workoutMinutesThisWeek}m)")
            }
            sb.appendLine("• Watch Vitals: ${extras.joinToString(" · ")}")
        }
        if (snapshot.digitalHabits.hasAnyUsageData) {
            val dh = snapshot.digitalHabits
            sb.appendLine("• Digital Habits: Focus Score ${dh.focusScorePct}% · Social/Video ${formatDurationHoursMins(dh.todaySocialMinutes)} (cap ${profile.dailySocialLimitMinutes}m) · Work Apps ${formatDurationHoursMins(dh.todayWorkMinutes)} · Late-night ${formatDurationHoursMins(dh.todayLateNightMinutes)}.")
        }
        sb.appendLine()
        sb.appendLine("4. Priority Actions")
        snapshot.insights.take(3).forEachIndexed { idx, ins ->
            sb.appendLine("${idx + 1}) ${ins.title} — ${ins.recommendation}")
        }
        return sb.toString().trim()
    }

    fun isSsfLoanQuery(
        userQuery: String,
        recentContextHint: String = "",
        snapshot: ExecutiveSnapshot = ExecutiveSnapshot()
    ): Boolean {
        val q = LedgerQueryEngine.stripExclusionClauses(userQuery).lowercase(Locale.US)
        val directKeywords = listOf(
            "ssf", "loan", "payoff", "pay off", "ashad", "sapati",
            "emi", "installment", "repay", "repayment", "amortiz", "lump sum", "lump-sum"
        )
        if (directKeywords.any { q.contains(it) }) return true

        val hasCustomHorizon = SsfLoanPayoffPlanner.parseCustomQuery(userQuery) != null
        if (hasCustomHorizon && snapshot.ssfPayoffPlan != null) {
            val nonSsfOverride = listOf("spend", "spent", "expense", "step", "walk", "ipo", "nepse", "email", "inbox", "calendar", "meeting").any { q.contains(it) }
            if (!nonSsfOverride) {
                val ctx = recentContextHint.lowercase(Locale.US)
                val contextIsSsf = listOf("ssf", "loan", "payoff", "ashad", "sapati").any { ctx.contains(it) }
                val querySoundsLikePayoff = listOf("plan", "clear", "monthly", "per month", "/mo").any { q.contains(it) }
                if (contextIsSsf || querySoundsLikePayoff) return true
            }
        }
        return false
    }

    /**
     * Produces a 100% deterministic, exact-figures summary directly from SQLite/live data
     * to display above Gemma 4's qualitative advice so financial amounts & dates are never garbled.
     */
    fun buildVerifiedFactsBlock(
        userQuery: String,
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile,
        transactions: List<TransactionRecord>,
        recentContextHint: String = "",
        today: LocalDate = LocalDate.now()
    ): String {
        val q = userQuery.lowercase(Locale.US)
        val c = profile.currencySymbol
        val ledgerQuery = LedgerQueryEngine.tryAnswerQuery(userQuery, transactions, c, today)
        if (ledgerQuery != null) {
            return if (ledgerQuery.exactOnlyMode) ledgerQuery.conciseAnswer else ledgerQuery.verifiedDetailsBlock
        }

        val matchesSpecificDomain = isSsfLoanQuery(userQuery, recentContextHint, snapshot) || listOf(
            "daily expense", "daily spend", "day by day", "daily plan",
            "yesterday", "today's spend", "spent today", "spend today",
            "ipo", "nepse", "invest", "share", "stock",
            "leak", "category", "spend", "budget", "alcohol", "cigar", "tobacco",
            "ssf", "credit", "loan", "payoff", "ashad", "sapati", "net worth", "balance",
            "email", "inbox", "mail", "gmail", "outlook",
            "whatsapp", "wa chat", "project", "margin", "profit", "deliverable", "google doc", "work file",
            "youtube", "facebook", "twitter", "chrome", "browsing", "history", "scroll", "screen time", "digital habit", "focus score", "distract",
            "schedule", "calendar", "meeting", "task", "work", "remind",
            "step", "walk", "physical", "exercise", "calor", "sleep", "heart", "watch"
        ).any { q.contains(it) }

        if (matchesSpecificDomain) {
            return buildDeterministicReply(
                userQuery = userQuery,
                snapshot = snapshot,
                profile = profile,
                transactions = transactions,
                recentContextHint = recentContextHint,
                today = today
            )
        }

        // General executive question: show compact exact key figures
        return buildString {
            appendLine("• Liquid Debit: ${formatMoney(c, snapshot.debitBalance)} | Credit Card: ${formatMoney(c, snapshot.creditCardBalance)} | Investable Surplus: ${formatMoney(c, snapshot.investableSurplus)}")
            appendLine("• Today (${today.format(isoFmt)}): ${formatMoney(c, snapshot.todaySpend)} | Yesterday: ${formatMoney(c, snapshot.yesterdaySpend)} | Daily Cap: ${formatMoney(c, snapshot.dailyBudgetAllowance)}/d")
            appendLine("• Active Month (${snapshot.currentMonthKey}): ${formatMoney(c, snapshot.currentMonthExpense)} spent (${snapshot.budgetUsedPercent.toInt()}% of ${formatMoney(c, profile.monthlySpendBudget)})")
            if (snapshot.ssfSummary.refundableAmount > 0.0) {
                appendLine("• SSF Net Equity: ${formatMoney(c, snapshot.ssfSummary.netEquity)} (Saved ${formatMoney(c, snapshot.ssfSummary.refundableAmount)} − Loan ${formatMoney(c, snapshot.ssfSummary.totalDueAmount)})")
            }
            append("• Steps: ${snapshot.todaySteps}/${profile.dailyStepGoal} | Unread Emails: ${snapshot.unreadEmailsCount} | Open Tasks: ${snapshot.pendingTasks.size}")
        }.trim()
    }

    private fun isTobaccoOrAlcoholCategory(category: String): Boolean =
        category.contains("Tobacco", ignoreCase = true) ||
            category.contains("Alcohol", ignoreCase = true) ||
            category.contains("Cigarette", ignoreCase = true)

    data class GemmaGroundingAudit(
        val sanitizedText: String,
        val unverifiedCurrencyCount: Int,
        val hasCorruptedNumericToken: Boolean,
        val hasImpossibleEntryCount: Boolean,
        val hasDegenerateRepetition: Boolean = false,
        val hasImpossibleStepCount: Boolean = false
    ) {
        val hasIntegrityFailure: Boolean
            get() = unverifiedCurrencyCount > 0 ||
                hasCorruptedNumericToken ||
                hasImpossibleEntryCount ||
                hasDegenerateRepetition ||
                hasImpossibleStepCount
    }

    private val repeatedDigitRunRegex = Regex("(\\d)\\1{7,}")
    private val longNumberTokenRegex = Regex("\\b\\d{8,}\\b")
    private val repeatedNonDividerCharRegex = Regex("([^\\s\\-=_*~])\\1{11,}")
    private val repeatedChunkLoopRegex = Regex("([^\\s\\-=_*~.]{2,20})\\1{5,}")

    /**
     * Detects runaway LLM token/digit repetition loops (e.g. "3000000000000000000...",
     * "9999999999", repeated chunk/word loops) while sparing verbatim long reference IDs
     * already present in [referenceText] and normal Markdown dividers.
     */
    fun isDegenerateLlmOutput(text: String, referenceText: String = ""): Boolean {
        if (text.isBlank()) return false
        for (match in longNumberTokenRegex.findAll(text)) {
            val digits = match.value
            if (referenceText.isNotBlank() && referenceText.contains(digits)) continue
            if (repeatedDigitRunRegex.containsMatchIn(digits) || digits.length >= 12) {
                return true
            }
        }
        if (repeatedNonDividerCharRegex.containsMatchIn(text)) {
            return true
        }
        if (repeatedChunkLoopRegex.containsMatchIn(text)) {
            return true
        }
        val words = text.lowercase(Locale.US).split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (span in 1..4) {
            if (words.size < span * 5) continue
            var i = 0
            while (i <= words.size - span * 5) {
                var reps = 1
                while (i + (reps + 1) * span <= words.size) {
                    var allMatch = true
                    for (k in 0 until span) {
                        if (words[i + k] != words[i + reps * span + k]) {
                            allMatch = false
                            break
                        }
                    }
                    if (allMatch) reps++ else break
                }
                if (reps >= 5) return true
                i++
            }
        }
        return false
    }

    /**
     * Trims any runaway repeated-digit or 12+ digit loop tail from streaming output so
     * corrupted tokens never flash across the UI before the fallback completes.
     */
    fun stripDegenerateTail(text: String, referenceText: String = ""): String {
        if (text.isBlank()) return text
        val badNumber = longNumberTokenRegex.findAll(text).firstOrNull { m ->
            val digits = m.value
            !(referenceText.isNotBlank() && referenceText.contains(digits)) &&
                (repeatedDigitRunRegex.containsMatchIn(digits) || digits.length >= 12)
        }
        if (badNumber != null) {
            return text.substring(0, badNumber.range.first).trimEnd()
        }
        val badCharRun = repeatedNonDividerCharRegex.find(text)
        if (badCharRun != null) {
            return text.substring(0, badCharRun.range.first).trimEnd()
        }
        return text
    }

    /**
     * Catches quantized FP16 digit stutters in daily step metrics (e.g. "999916 steps/day")
     * while leaving legitimate weekly totals and any value verbatim present in [referenceText] intact.
     */
    fun hasImpossibleStepCount(text: String, referenceText: String = ""): Boolean {
        if (text.isBlank()) return false
        val dailyStepsRegex = Regex(
            "\\b([\\d,]{6,})\\s*steps\\s*(?:/\\s*day|per\\s+day)\\b",
            RegexOption.IGNORE_CASE
        )
        for (m in dailyStepsRegex.findAll(text)) {
            val rawToken = m.groupValues[1]
            val rawDigits = rawToken.replace(",", "")
            val count = rawDigits.toLongOrNull() ?: continue
            if (count > 100_000L && (referenceText.isBlank() || (!referenceText.contains(rawToken) && !referenceText.contains(rawDigits)))) {
                return true
            }
        }
        val contextualStepsRegex = Regex(
            "(?:today|daily|average|avg|goal|walked)\\D{0,24}\\b([\\d,]{6,})\\s*steps\\b",
            RegexOption.IGNORE_CASE
        )
        for (m in contextualStepsRegex.findAll(text)) {
            val rawToken = m.groupValues[1]
            val rawDigits = rawToken.replace(",", "")
            val count = rawDigits.toLongOrNull() ?: continue
            if (count > 100_000L && (referenceText.isBlank() || (!referenceText.contains(rawToken) && !referenceText.contains(rawDigits)))) {
                return true
            }
        }
        return false
    }

    /**
     * Repairs quantized GPU FP16 digit-token stutters (e.g. "Rs. 1,7300.00" -> "Rs. 1,730.00",
     * "Rs.1,1666.7" -> "Rs. 1,166.67", "2026-1111-25" -> "2026-11-25", "Rs. 0.000.00" -> "Rs. 0.00")
     * using reference-grounded amount snapping, structural grammar fixes, and optional strict
     * grounding that blocks any fabricated or merged configured-currency figure absent from the dossier.
     */
    fun sanitizeGemmaNumericGlitches(
        raw: String,
        referenceText: String = "",
        strictReferenceGrounding: Boolean = false,
        isStreamingPartial: Boolean = false,
        currencySymbol: String = "Rs.",
        hasVerifiedHeaderAbove: Boolean = true
    ): String = auditAndSanitizeGemmaOutput(
        raw = raw,
        referenceText = referenceText,
        strictReferenceGrounding = strictReferenceGrounding,
        isStreamingPartial = isStreamingPartial,
        currencySymbol = currencySymbol,
        hasVerifiedHeaderAbove = hasVerifiedHeaderAbove
    ).sanitizedText

    fun auditAndSanitizeGemmaOutput(
        raw: String,
        referenceText: String = "",
        strictReferenceGrounding: Boolean = false,
        isStreamingPartial: Boolean = false,
        currencySymbol: String = "Rs.",
        hasVerifiedHeaderAbove: Boolean = true,
        maxPlausibleEntryCount: Int = 0
    ): GemmaGroundingAudit {
        if (raw.isBlank()) {
            return GemmaGroundingAudit(
                sanitizedText = raw,
                unverifiedCurrencyCount = 0,
                hasCorruptedNumericToken = false,
                hasImpossibleEntryCount = false
            )
        }
        var out = raw
        var unverifiedCount = 0

        // 0. Strip redundant echoed "Verified Figures" header/preamble if Gemma mimics prior turn format
        if (strictReferenceGrounding) {
            val echoedHeader = Regex(
                "^\\s*(?:\\*\\*)?Verified\\s+Figures(?:\\*\\*)?\\s*\\n[\\s\\S]*?(?=\\n\\s*(?:\\*\\*)?(?:Executive\\s+Summary|Bottom\\s+Line|Clara's\\s+Advice|Key\\s+Takeaways|Next\\s+Actions|Summary|Takeaways)(?:\\*\\*)?\\b)",
                RegexOption.IGNORE_CASE
            )
            out = out.replace(echoedHeader, "").trimStart()
        }

        // 1. Fix stuttered/dropped-digit ISO dates & years (e.g. "since203-7-18" -> "since 2023-07-18",
        //    "2026-1111-25" -> "2026-11-25", "202026" -> "2026", "12026" -> "2026")
        out = out.replace(Regex("\\b202026\\b"), "2026")
        out = out.replace(Regex("\\b\\d(202[0-9])\\b"), "$1")
        out = out.replace(Regex("\\b(20\\d{2})-111+-(0?\\d|[12]\\d|3[01])\\b"), "$1-11-$2")
        out = out.replace(Regex("\\b(20\\d{2})-122+-(0?\\d|[12]\\d|3[01])\\b"), "$1-12-$2")
        out = out.replace(Regex("\\b(20\\d{2})-00+(\\d)-(0?\\d|[12]\\d|3[01])\\b"), "$1-0$2-$3")

        val isoDateRegex = Regex("\\b(20\\d{2})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])\\b")
        val knownIsoDates = if (referenceText.isNotBlank()) {
            isoDateRegex.findAll(referenceText).map { it.value }.distinct().toList()
        } else {
            emptyList()
        }
        // Repair glued/dropped-digit/unpadded dates like "since203-7-18", "203-07-18", "2023-7-18"
        val looseDateRegex = Regex("([A-Za-z]+)?(\\d{2,6})-(\\d{1,4})-(\\d{1,3})\\b")
        out = looseDateRegex.replace(out) { m ->
            val wordPrefix = m.groupValues[1]
            val yRaw = m.groupValues[2]
            val mRaw = m.groupValues[3]
            val dRaw = m.groupValues[4]
            val sepPrefix = if (wordPrefix.isNotEmpty()) "$wordPrefix " else ""

            val exactCandidate = "$yRaw-$mRaw-$dRaw"
            if (exactCandidate in knownIsoDates) {
                return@replace "$sepPrefix$exactCandidate"
            }

            // Normalize month & day (collapse stuttered digits like 111 -> 11, 007 -> 07, pad 7 -> 07)
            val mNormInt = collapseDatePartToInt(mRaw, 1, 12)
            val dNormInt = collapseDatePartToInt(dRaw, 1, 31)
            if (mNormInt != null && dNormInt != null) {
                val mPad = String.format(Locale.US, "%02d", mNormInt)
                val dPad = String.format(Locale.US, "%02d", dNormInt)
                // First try exact (MM, dd) + year subsequence match against knownIsoDates in referenceText
                val snapped = knownIsoDates.firstOrNull { known ->
                    val ky = known.substring(0, 4)
                    val km = known.substring(5, 7)
                    val kd = known.substring(8, 10)
                    km == mPad && kd == dPad && (
                        ky == yRaw ||
                            isSubsequence(yRaw, ky) ||
                            isSubsequence(ky, yRaw) ||
                            levenshteinSmall(yRaw, ky) <= 1
                        )
                }
                if (snapped != null) {
                    return@replace "$sepPrefix$snapped"
                }
                // Structural repair when year is already valid 20xx or unambiguous 3-digit "20X" (e.g. 203 -> 2023)
                val fixedYear = when {
                    yRaw.length == 4 && yRaw.startsWith("20") -> yRaw
                    yRaw.length == 3 && yRaw.startsWith("20") -> "202${yRaw[2]}"
                    else -> null
                }
                if (fixedYear != null) {
                    return@replace "$sepPrefix$fixedYear-$mPad-$dPad"
                }
            }
            m.value
        }

        // 2. Context-aware, strict reference-grounded & structural fix for the active profile currency
        val currency = currencySymbol.trim().ifBlank { "Rs." }
        // Re-join GPU FP16 space-split currency stutters like "Rs. 12,34 02.5.0" or "Rs. 12,340 .50"
        // before matching amounts so no broken tail like "02.5.0" is left dangling after replacement.
        out = out.replace(
            Regex("(${Regex.escape(currency)}\\s*[\\d,]+)\\s+(\\d+(?:\\.\\d+)+\\b|\\.[\\d.]+\\b)"),
            "$1$2"
        )
        val amountRegex = Regex("${Regex.escape(currency)}\\s*([\\d,]+(?:\\.\\d+)*)")
        val knownAmounts = if (referenceText.isNotBlank()) {
            amountRegex.findAll(referenceText).map { it.groupValues[1] }.distinct().toList()
        } else {
            emptyList()
        }
        val knownNumericValues = knownAmounts.mapNotNull { amtStr ->
            amtStr.replace(",", "").toDoubleOrNull()?.let { DayBookParserAndHygiene.round2(it) to amtStr }
        }.toMap()
        val knownBySig = knownAmounts.groupBy { digitSignature(it) }
        val knownByIntSig = knownAmounts.groupBy { digitSignature(it.substringBefore(".")) }
        val unverifiedPlaceholder = "__UNVERIFIED_CURRENCY__"

        out = amountRegex.replace(out) { m ->
            val rawNum = m.groupValues[1]
            // Avoid touching an incomplete trailing Rs. token mid-stream
            if (isStreamingPartial && m.range.last >= out.length - 1) {
                return@replace m.value
            }

            // (a) Already an exact verified amount from reference text (string or exact numeric value)
            if (rawNum in knownAmounts) {
                return@replace "$currency $rawNum"
            }
            val parsedVal = if (rawNum.count { it == '.' } <= 1) {
                rawNum.replace(",", "").toDoubleOrNull()?.let { DayBookParserAndHygiene.round2(it) }
            } else null
            if (parsedVal != null && knownNumericValues.containsKey(parsedVal)) {
                return@replace "$currency ${knownNumericValues.getValue(parsedVal)}"
            }

            // Detect malformed FP16 GPU digit stutters:
            // - 4+ digits after any comma (e.g. 1,7300.00 or 1,1666.7 or 555,4400.00)
            // - 4+ digits before a comma (e.g. 1000,1839.898)
            // - double decimal point (e.g. 930.0.000 or 0.000.00 or 145,108.4.47)
            // - 1 or 3+ digits after decimal point (e.g. 1,166.7 or 930.000)
            val isMalformed = rawNum.contains(Regex(",\\d{4,}")) ||
                rawNum.contains(Regex("\\d{4,},")) ||
                rawNum.count { it == '.' } > 1 ||
                rawNum.contains(Regex("\\.\\d{3,}$")) ||
                rawNum.contains(Regex("\\.\\d$"))

            if (isMalformed) {
                // Try unambiguous collapsed-digit signature match against verified reference amounts
                val sig = digitSignature(rawNum)
                val sigMatches = knownBySig[sig].orEmpty()
                if (sigMatches.size == 1) {
                    return@replace "$currency ${sigMatches.first()}"
                }
                val intPart = rawNum.substringBefore(".")
                val intMatches = knownByIntSig[digitSignature(intPart)].orEmpty()
                if (intMatches.size == 1) {
                    return@replace "$currency ${intMatches.first()}"
                }
                val bestKnown = findClosestReferenceAmount(rawNum, knownAmounts)
                if (bestKnown != null) {
                    return@replace "$currency $bestKnown"
                }
                if (strictReferenceGrounding && knownAmounts.isNotEmpty()) {
                    unverifiedCount++
                    return@replace unverifiedPlaceholder
                }
                return@replace "$currency ${repairMalformedAmountStructurally(rawNum)}"
            }

            // (b) Well-formatted but fabricated/merged configured-currency figure absent from the dossier
            if (strictReferenceGrounding && knownAmounts.isNotEmpty()) {
                unverifiedCount++
                return@replace unverifiedPlaceholder
            }
            m.value
        }

        // Cleanly phrase blocked currency figures only when a Verified Figures header is shown above.
        // When no header exists above, callers inspect unverifiedCurrencyCount and fall back to verified
        // tool/deterministic output instead of emitting nonsensical "the verified figure above" prose.
        if (out.contains(unverifiedPlaceholder)) {
            if (hasVerifiedHeaderAbove) {
                // Strip parenthetical unverified amounts like "(Rs. 99,888.00)"
                out = out.replace(Regex("\\s*\\(\\s*$unverifiedPlaceholder\\s*\\)"), "")
                // Collapse "of __UNVERIFIED_CURRENCY__" or "was __UNVERIFIED_CURRENCY__ across 111 entries" cleanly
                out = out.replace(Regex("$unverifiedPlaceholder\\s+across\\s+\\d+\\s+entries", RegexOption.IGNORE_CASE), "the verified figure above")
                out = out.replace(Regex("\\bof\\s+$unverifiedPlaceholder\\b", RegexOption.IGNORE_CASE), "shown in the verified figures above")
                out = out.replace(unverifiedPlaceholder, "the verified figure above")
                // Prevent doubled phrasing like "was the verified figure above" followed by extra spaces
                out = out.replace(Regex(" {2,}"), " ")
            } else {
                out = out.replace(unverifiedPlaceholder, "[unverified figure]")
            }
        }

        // 3. Generic double-decimal & 3-zero decimal cleanup outside configured-currency tokens
        out = out.replace(Regex("(\\d[\\d,]*)\\.0+\\.0+\\b"), "$1.00")
        out = out.replace(Regex("(\\d[\\d,]*)\\.(\\d)\\.\\2(\\d)\\b"), "$1.$2$3")
        out = out.replace(Regex("(\\d[\\d,]*)\\.000+\\b"), "$1.00")
        // Fix stuttered 4+ repeated leading digits before % (e.g. 44445.2% -> 445.2%)
        out = out.replace(Regex("\\b(\\d)\\1{3,}(\\d(?:\\.\\d+)?%)"), "$1$1$2")

        // 4. Fix GPU FP16 duration/horizon token glitches (e.g. "6month" -> "6-month",
        //    "605-month" -> "65-month", "124-year" -> "24-month", "24-year" -> "24-month")
        out = out.replace(Regex("\\b(\\d{1,3})(month|months|year|years)\\b", RegexOption.IGNORE_CASE), "$1-$2")
        if (referenceText.isNotBlank()) {
            val knownMonthCounts = Regex("\\b(\\d{1,3})(?:\\s*-?\\s*months?|m\\b)", RegexOption.IGNORE_CASE)
                .findAll(referenceText)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .filter { it in 1..180 }
                .distinct()
                .toList()
            val knownYearCounts = Regex("\\b(\\d{1,2})\\s*(?:years?|yrs?\\b)", RegexOption.IGNORE_CASE)
                .findAll(referenceText)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .distinct()
                .toSet()

            if (knownMonthCounts.isNotEmpty()) {
                // Repair absurd stuttered month counts like "605-month" -> "65-month"
                out = Regex("\\b(\\d{3,4})(\\s*-?\\s*months?\\b)", RegexOption.IGNORE_CASE).replace(out) { m ->
                    val rawDigits = m.groupValues[1]
                    val suffix = m.groupValues[2]
                    val rawInt = rawDigits.toIntOrNull() ?: return@replace m.value
                    if (rawInt in knownMonthCounts) return@replace m.value
                    val matched = knownMonthCounts.firstOrNull { known ->
                        val ks = known.toString()
                        ks.length >= 2 && isSubsequence(ks, rawDigits) && rawDigits.first() == ks.first() && rawDigits.last() == ks.last()
                    }
                    if (matched != null) "$matched$suffix" else m.value
                }

                // Repair absurd stuttered year counts like "124-year" or "24-year" when 24 Months is in referenceText
                out = Regex("\\b(\\d{2,4})(\\s*-?\\s*)(years?\\b)", RegexOption.IGNORE_CASE).replace(out) { m ->
                    val rawDigits = m.groupValues[1]
                    val sep = m.groupValues[2]
                    val rawInt = rawDigits.toIntOrNull() ?: return@replace m.value
                    if (rawInt in knownYearCounts) return@replace m.value
                    val directMonth = knownMonthCounts.firstOrNull { it == rawInt && rawInt >= 12 }
                    if (directMonth != null) {
                        val unit = if (m.groupValues[3].endsWith("s", ignoreCase = true)) "months" else "month"
                        return@replace "$directMonth$sep$unit"
                    }
                    val suffixMonth = knownMonthCounts.firstOrNull { known ->
                        val ks = known.toString()
                        known >= 12 && rawDigits.endsWith(ks) && rawDigits.length == ks.length + 1
                    }
                    if (suffixMonth != null) {
                        val unit = if (m.groupValues[3].endsWith("s", ignoreCase = true)) "months" else "month"
                        "$suffixMonth$sep$unit"
                    } else {
                        m.value
                    }
                }
            }
        }
        // 5. Strip GPU FP16 stray decimal/number garbage attached directly to English words
        //    (e.g. "expenditure.000.0 total" -> "expenditure total", "cap.67 target.6.7" -> "cap target",
        //    "that.17% of" -> "that of", "300-day average" -> "30-day average")
        out = out.replace(Regex("([A-Za-z]{2,})\\.\\d+(?:\\.\\d+)*(%)?"), "$1")
        out = out.replace(Regex("\\b300(\\s*-?\\s*days?\\b)", RegexOption.IGNORE_CASE), "30$1")
        if (referenceText.contains("30-day", ignoreCase = true) || referenceText.contains("30 days", ignoreCase = true)) {
            if (!referenceText.contains("3-day", ignoreCase = true)) {
                out = out.replace(Regex("\\b3(-day\\s+spending\\b)", RegexOption.IGNORE_CASE), "30$1")
            }
        }

        // 6. Integrity audit for residual GPU FP16 numeric corruption (e.g. "02.5.0" or "across 90667 entries")
        // Ignore legitimate semantic version strings like "v1.8.10" by checking negative lookbehind for "v"/"V".
        val hasCorruptedNumericToken = Regex("(?<![vV])\\b\\d[\\d,]*\\.\\d+\\.\\d+\\b")
            .findAll(out)
            .any { m -> referenceText.isBlank() || !referenceText.contains(m.value) }

        val hasImpossibleEntryCount = maxPlausibleEntryCount > 0 &&
            Regex("\\b(?:across|over|from|in|total\\s+of)\\s+(\\d{3,})\\s+(?:entries|transactions|rows|records)\\b", RegexOption.IGNORE_CASE)
                .findAll(out)
                .any { m ->
                    val claimed = m.groupValues[1].toIntOrNull() ?: 0
                    claimed > maxPlausibleEntryCount && !referenceText.contains(m.groupValues[1])
                }

        val hasDegenerateRepetition = isDegenerateLlmOutput(raw, referenceText) ||
            isDegenerateLlmOutput(out, referenceText)
        if (hasDegenerateRepetition) {
            out = stripDegenerateTail(out, referenceText)
        }

        val hasImpossibleSteps = hasImpossibleStepCount(out, referenceText)

        return GemmaGroundingAudit(
            sanitizedText = out,
            unverifiedCurrencyCount = unverifiedCount,
            hasCorruptedNumericToken = hasCorruptedNumericToken,
            hasImpossibleEntryCount = hasImpossibleEntryCount,
            hasDegenerateRepetition = hasDegenerateRepetition,
            hasImpossibleStepCount = hasImpossibleSteps
        )
    }

    private fun collapseDatePartToInt(rawDigits: String, minVal: Int, maxVal: Int): Int? {
        val direct = rawDigits.toIntOrNull()
        if (direct != null && direct in minVal..maxVal) return direct
        val collapsed = digitSignature(rawDigits).toIntOrNull()
        if (collapsed != null && collapsed in minVal..maxVal) return collapsed
        val tail2 = rawDigits.takeLast(2).toIntOrNull()
        if (tail2 != null && tail2 in minVal..maxVal) return tail2
        return null
    }

    private fun digitSignature(numStr: String): String {
        val digits = numStr.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        val sb = StringBuilder()
        var prev = '\u0000'
        for (ch in digits) {
            if (ch != prev) {
                sb.append(ch)
                prev = ch
            }
        }
        return sb.toString()
    }

    private fun findClosestReferenceAmount(malformed: String, knownAmounts: List<String>): String? {
        if (knownAmounts.isEmpty()) return null
        val badDigits = malformed.filter { it.isDigit() }
        val badSig = digitSignature(malformed)
        if (badDigits.isEmpty()) return null
        val badLeadLen = malformed.substringBefore(",").substringBefore(".").length
        var best: String? = null
        var bestScore = Int.MAX_VALUE
        for (cand in knownAmounts) {
            val candSig = digitSignature(cand)
            val candDigits = cand.filter { it.isDigit() }
            if (candDigits.isEmpty() || candDigits.first() != badDigits.first()) continue
            val sigLev = levenshteinSmall(badSig, candSig)
            val lenDiff = abs(badDigits.length - candDigits.length)
            val eligible = candSig == badSig ||
                (candDigits.length >= 4 && isSubsequence(candSig, badSig) && (badSig.length - candSig.length) <= 2 && lenDiff <= 4) ||
                (badDigits.length >= 4 && isSubsequence(badSig, candSig) && (candSig.length - badSig.length) <= 1 && lenDiff <= 2) ||
                (sigLev <= 1 && lenDiff <= 2)
            if (eligible) {
                val candLeadLen = cand.substringBefore(",").substringBefore(".").length
                val leadPenalty = if (malformed.contains(",") && cand.contains(",") && badLeadLen <= 3 && badLeadLen != candLeadLen) 2 else 0
                val score = sigLev * 2 + lenDiff + leadPenalty
                if (score < bestScore) {
                    bestScore = score
                    best = cand
                }
            }
        }
        return if (bestScore <= 8) best else null
    }

    private fun isSubsequence(short: String, long: String): Boolean {
        var i = 0
        for (ch in long) {
            if (i < short.length && short[i] == ch) i++
        }
        return i == short.length
    }

    private fun levenshteinSmall(a: String, b: String): Int {
        if (a == b) return 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun repairMalformedAmountStructurally(rawNum: String): String {
        var s = rawNum
        // Collapse double decimals like 930.0.000 -> 930.00 or 145,108.4.47 -> 145,108.47
        s = s.replace(Regex("\\.0+\\.0+$"), ".00")
        s = s.replace(Regex("\\.(\\d)\\.\\1(\\d)$"), ".$1$2")
        // Collapse 3+ trailing zero decimals
        s = s.replace(Regex("\\.000+$"), ".00")
        // Fix 4-digit group after comma (e.g. 1,7300.00 -> 1,730.00, 1,1666.7 -> 1,166.67, 1,0000.00 -> 1,000.00)
        s = Regex("(\\d+),(\\d{4})(\\.\\d+)?").replace(s) { m ->
            val lead = m.groupValues[1]
            val four = m.groupValues[2]
            val dec = m.groupValues[3]
            val fixedThree = Regex("(\\d)\\1").replaceFirst(four, "$1").take(3)
            val fixedDec = when {
                dec.isEmpty() -> ""
                dec.length == 2 -> "${dec}0" // .7 -> .70 fallback
                dec.length > 3 -> dec.take(3)
                else -> dec
            }
            "$lead,$fixedThree$fixedDec"
        }
        // Fix 4-digit group before comma (e.g. 1000,183.98 -> 100,183.98)
        s = Regex("\\b(\\d{4}),(\\d{3})").replace(s) { m ->
            val fixedLead = Regex("(\\d)\\1").replaceFirst(m.groupValues[1], "$1")
            "$fixedLead,${m.groupValues[2]}"
        }
        return s
    }

    fun buildDeterministicReply(
        userQuery: String,
        snapshot: ExecutiveSnapshot,
        profile: SecretaryProfile,
        transactions: List<TransactionRecord> = emptyList(),
        recentContextHint: String = "",
        today: LocalDate = LocalDate.now()
    ): String {
        val q = userQuery.lowercase(Locale.US)
        val c = profile.currencySymbol
        val ledgerMatch = LedgerQueryEngine.tryAnswerQuery(userQuery, transactions, c, today)
        if (ledgerMatch != null) {
            return if (ledgerMatch.exactOnlyMode) ledgerMatch.conciseAnswer else ledgerMatch.verifiedDetailsBlock
        }
        val ssfMatch = isSsfLoanQuery(userQuery, recentContextHint, snapshot)
        return when {
            ssfMatch -> {
                val ssf = snapshot.ssfSummary
                val plan = snapshot.ssfPayoffPlan
                val customReq = SsfLoanPayoffPlanner.parseCustomQuery(userQuery)
                val monthlyCapacity = (snapshot.last30DaysIncome - snapshot.last30DaysExpense).coerceAtLeast(0.0)
                val customResult = if (plan != null && customReq != null) {
                    SsfLoanPayoffPlanner.evaluateCustomRequest(
                        plan = plan,
                        request = customReq,
                        currency = c,
                        monthlyCapacity = monthlyCapacity,
                        today = today
                    )
                } else null

                buildString {
                    if (customResult != null) {
                        appendLine("${customResult.title}:")
                        if (!customResult.coversMonthlyInterest) {
                            appendLine("• Monthly Payment: ${formatMoney(c, customResult.monthlyPayment)}/mo [Below Monthly Interest]")
                            appendLine("• Guidance: ${customResult.note}")
                        } else {
                            appendLine("• Required Monthly Payment: ${formatMoney(c, customResult.monthlyPayment)}/mo [${customResult.affordabilityLabel}]")
                            appendLine("• Payoff Target: ${customResult.durationLabel} · Clears by ${customResult.payoffDateLabel}")
                            appendLine("• Est. Future Interest: ${formatMoney(c, customResult.totalFutureInterest)} · Total Outlay: ${formatMoney(c, customResult.totalCashOutlay)}")
                            if (customResult.appliedLumpSum > 0.0) {
                                appendLine("• Lump Sum Applied: ${formatMoney(c, customResult.appliedLumpSum)} -> Remaining Principal ${formatMoney(c, customResult.remainingPrincipal)} (${formatMoney(c, customResult.dailyInterestAfter)}/day)")
                            }
                            appendLine("• Comparison: ${customResult.note}")
                            val paymentsBeforeAshad = customResult.monthlyPayment * customResult.ashadPaymentMonths
                            val paymentWindow = "${customResult.ashadPaymentMonths} month${if (customResult.ashadPaymentMonths == 1) "" else "s"}"
                            val ashadNote = if (customResult.annualPaymentCoversAshadInterest) {
                                "Your planned payments through Ashad ($paymentWindow; ${formatMoney(c, paymentsBeforeAshad)} total) cover the projected FY interest after the selected lump sum (${formatMoney(c, customResult.projectedAshadInterest)})."
                            } else {
                                "Your planned payments through Ashad ($paymentWindow) total ${formatMoney(c, paymentsBeforeAshad)}; ensure at least ${formatMoney(c, customResult.projectedAshadInterest)} projected FY interest after the selected lump sum is cleared by Ashad end (${plan?.nextAshadEndIso ?: "July 15"}) to avoid +1% penal interest."
                            }
                            appendLine("• Ashad-End Check: $ashadNote")
                        }
                        appendLine()
                    }
                    appendLine("Balance Sheet & SSF Special Loan Payoff Plan:")
                    appendLine("• Debit Account: ${formatMoney(c, snapshot.debitBalance)} | Credit Card: ${formatMoney(c, snapshot.creditCardBalance)} | Combined Net Estimate: ${formatMoney(c, snapshot.netWorthEstimate)}")
                    appendLine("• SSF Refundable Savings: ${formatMoney(c, ssf.refundableAmount)} (${ssf.contributedMonths} months · Posted Return ${formatMoney(c, ssf.interestAmount)} · FY Accrued ${formatMoney(c, ssf.accruedInterest)})")
                    appendLine("• SSF Special Loan (Applied ${ssf.loanAppliedPeriod}x): Total Due ${formatMoney(c, ssf.totalDueAmount)} (Principal ${formatMoney(c, ssf.duePrincipal)} + Accrued Interest ${formatMoney(c, ssf.accountInterest)}) | Net Equity: ${formatMoney(c, ssf.netEquity)}")
                    if (plan != null) {
                        appendLine()
                        appendLine("Official SSF Nepal Rates & Deadline (FY 2083/84):")
                        appendLine("• Special Loan Rate: ${String.format(Locale.US, "%.2f", plan.annualLoanRatePct)}% p.a. (${formatMoney(c, plan.dailyInterestNow)}/day · ${formatMoney(c, plan.monthlyInterestNow)}/mo) vs. Savings Return ${String.format(Locale.US, "%.2f", plan.annualSavingsReturnPct)}% p.a. (Net Spread ${String.format(Locale.US, "%.2f", plan.netBorrowingSpreadPct)}%)")
                        appendLine("• Mandatory Ashad-End Interest Clearance (${plan.nextAshadEndIso} · ${plan.daysToAshadEnd} days left): Projected FY interest ${formatMoney(c, plan.projectedInterestByAshadEnd)} (~${formatMoney(c, plan.monthlyInterestOnlyForAshad)}/mo minimum to avoid +${String.format(Locale.US, "%.0f", plan.penalRatePct)}% penal interest)")
                        if (plan.appliedLumpSum > 0.0 && customResult == null) {
                            appendLine("• Planned Lump Sum: ${formatMoney(c, plan.appliedLumpSum)} -> Remaining Principal ${formatMoney(c, plan.remainingPrincipalAfterLumpSum)} (${formatMoney(c, plan.dailyInterestAfterLumpSum)}/day)")
                        }
                        appendLine()
                        appendLine("Standard Payoff Benchmarks:")
                        plan.scenarios.forEach { sc ->
                            val savedNote = if (sc.interestSavedVs36m > 50.0) " · saves ${formatMoney(c, sc.interestSavedVs36m)} vs 36m" else ""
                            appendLine("• ${sc.label} (by ${sc.payoffDateLabel}): ${formatMoney(c, sc.monthlyPayment)}/mo · Est. Interest ${formatMoney(c, sc.totalFutureInterest)} [${sc.affordabilityLabel}]$savedNote")
                        }
                        if (plan.claraTips.isNotEmpty() && customResult == null) {
                            appendLine()
                            appendLine("Clara's Payoff Recommendations:")
                            plan.claraTips.take(3).forEach { tip -> appendLine("• $tip") }
                        }
                    }
                }.trim()
            }
            q.contains("daily expense") || q.contains("daily spend") || q.contains("day by day") || q.contains("daily plan") -> {
                val recent7 = snapshot.dailyExpenses14d.takeLast(7).reversed()
                val dayLines = recent7.joinToString("\n") { d ->
                    val catHint = if (d.topCategory.isNotBlank()) " · ${d.topCategory}" else ""
                    "• ${d.dateIso} (${d.dayShortLabel}): ${formatMoney(c, d.totalSpend)} [${d.status.label}]$catHint"
                }
                val adviceLines = snapshot.dailyCoachingSuggestions.joinToString("\n") { "• $it" }
                buildString {
                    appendLine("Daily Expense Coach (Target ${formatMoney(c, snapshot.dailyBudgetAllowance)}/day · 7d Avg ${formatMoney(c, snapshot.avgDailySpend7d)}/day):")
                    if (snapshot.dailyCoachingHeadline.isNotBlank()) {
                        appendLine(snapshot.dailyCoachingHeadline)
                    }
                    appendLine()
                    appendLine("Last 7 Days:")
                    appendLine(dayLines)
                    if (adviceLines.isNotBlank()) {
                        appendLine()
                        appendLine("Suggestions:")
                        append(adviceLines)
                    }
                }.trim()
            }
            q.contains("yesterday") || q.contains("today's spend") || q.contains("spent today") || q.contains("spend today") -> {
                val targetDate = if (q.contains("yesterday")) today.minusDays(1) else today
                val targetIso = targetDate.format(isoFmt)
                val label = if (q.contains("yesterday")) "Yesterday ($targetIso)" else "Today ($targetIso)"
                val rows = transactions.filter { it.dateIso == targetIso && it.debit > 0.0 }
                if (rows.isEmpty()) {
                    "No transactions are recorded for $label in your current Day Book snapshot. Tap Sync or Log in Finances if you have new entries to add."
                } else {
                    val totalDebit = DayBookParserAndHygiene.round2(rows.sumOf { it.debit })
                    val totalCredit = DayBookParserAndHygiene.round2(rows.sumOf { it.credit })
                    val lines = rows.joinToString("\n") { tx ->
                        val amt = if (tx.debit > 0) "-${formatMoney(c, tx.debit)}" else "+${formatMoney(c, tx.credit)}"
                        "• ${tx.normalizedDescription.ifBlank { "(No description)" }}: $amt (${tx.category})"
                    }
                    val uncatCount = rows.count { it.category.equals("Uncategorized", ignoreCase = true) }
                    val clarifyNote = if (uncatCount > 0) {
                        "\n\nClarification needed: $uncatCount entr${if (uncatCount == 1) "y is" else "ies are"} uncategorized — tap them in Finances to label what they were for."
                    } else ""
                    buildString {
                        appendLine("$label Spending Breakdown (${formatMoney(c, totalDebit)} spent${if (totalCredit > 0) " · ${formatMoney(c, totalCredit)} received" else ""}):")
                        append(lines)
                        if (clarifyNote.isNotEmpty()) append(clarifyNote)
                    }.trim()
                }
            }
            q.contains("youtube") || q.contains("facebook") || q.contains("twitter") || q.contains("chrome") ||
                q.contains("browsing") || q.contains("history") || q.contains("scroll") || q.contains("screen time") ||
                q.contains("digital habit") || q.contains("focus score") || q.contains("distract") -> {
                val dh = snapshot.digitalHabits
                if (!dh.hasAnyUsageData && dh.totalStoredActivityItems == 0) {
                    "No digital habits or browsing history data is synced yet. Open Health → Habits to grant Android Usage Access (for YouTube, Facebook, X, Chrome, WhatsApp, Docs/Sheets screen time) or import Chrome/YouTube Google Takeout JSON."
                } else {
                    buildString {
                        appendLine("Digital Habits & Focus Coach:")
                        if (dh.hasAnyUsageData) {
                            appendLine("• Focus Score: ${dh.focusScorePct}% | Daily Social Cap: ${profile.dailySocialLimitMinutes}m")
                            appendLine("• Today: ${formatDurationHoursMins(dh.todayTotalMinutes)} total · Social/Video ${formatDurationHoursMins(dh.todaySocialMinutes)} · Work/Docs ${formatDurationHoursMins(dh.todayWorkMinutes)} · Browsing ${formatDurationHoursMins(dh.todayBrowsingMinutes)} · Late-night ${formatDurationHoursMins(dh.todayLateNightMinutes)}")
                            appendLine("• 7-Day Avg: Social ${formatDurationHoursMins(dh.avgDailySocialMinutes7d)}/day · Work ${formatDurationHoursMins(dh.avgDailyWorkMinutes7d)}/day · Late-night total ${formatDurationHoursMins(dh.totalLateNightMinutes7d)}")
                            val top = dh.topAppsToday.ifEmpty { dh.topApps7d }.take(6)
                            if (top.isNotEmpty()) {
                                appendLine()
                                appendLine(if (dh.topAppsToday.isNotEmpty()) "Top Apps Today:" else "Top Apps (7 Days):")
                                top.forEach { app ->
                                    val lateTag = if (app.lateNightMinutes > 0) " · ${formatDurationHoursMins(app.lateNightMinutes)} late-night" else ""
                                    appendLine("• ${app.appLabel} (${app.category.label}): ${formatDurationHoursMins(app.totalMinutes)} · ${app.launchCount} opens$lateTag")
                                }
                            }
                        }
                        if (dh.topDomainsOrChannels.isNotEmpty()) {
                            appendLine()
                            appendLine("Top Chrome Domains & YouTube Channels (${dh.totalStoredActivityItems} stored items):")
                            dh.topDomainsOrChannels.take(6).forEach { d ->
                                appendLine("• ${d.label}: ${d.count} items")
                            }
                        }
                    }.trim()
                }
            }
            q.contains("whatsapp") || q.contains("wa chat") || q.contains("whats app") -> {
                if (snapshot.recentWhatsAppMessages.isEmpty()) {
                    "No WhatsApp messages are captured yet. Enable Notification Access (and Live WhatsApp Capture in Setup) or import an exported WhatsApp .txt/.zip chat in Work → Inbox → WhatsApp."
                } else {
                    buildString {
                        appendLine("WhatsApp Summary (${snapshot.activeWhatsAppChatsCount} chats · ${snapshot.unreadWhatsAppCount} unread):")
                        snapshot.recentWhatsAppMessages.take(10).forEach { wa ->
                            val who = if (wa.isGroup && !wa.sender.equals(wa.chatTitle, ignoreCase = true)) {
                                "${wa.chatTitle} (${wa.sender})"
                            } else wa.chatTitle
                            appendLine("• [${formatMillisDateTime(wa.timestampMillis)}] $who: ${wa.messageText.take(140)}")
                        }
                    }.trim()
                }
            }
            q.contains("project") || q.contains("margin") || q.contains("profit") || q.contains("deliverable") || q.contains("google doc") || q.contains("work file") -> {
                val wp = snapshot.workPortfolio
                if (wp.totalProjects == 0 && snapshot.recentWorkDocs.isEmpty()) {
                    "No work projects or Google Docs/Sheets are tracked yet. Open the Work tab → Projects to add your active/upcoming projects or connect your Work Workspace Apps Script in Setup."
                } else {
                    buildString {
                        appendLine("Work Portfolio & Profitability Summary:")
                        if (wp.totalProjects > 0) {
                            appendLine("• Projects: ${wp.activeCount} active, ${wp.upcomingCount} upcoming, ${wp.onHoldCount} on hold, ${wp.completedCount} completed (avg active completion: ${wp.avgActiveCompletionPct}%)")
                            appendLine("• Financials: Revenue ${formatMoney(c, wp.totalRevenue)} · Cost ${formatMoney(c, wp.totalCost)} · Net Profit ${formatSignedMoney(c, wp.totalProfit)} (${String.format(Locale.US, "%.1f%%", wp.overallMarginPct)} gross margin)")
                            appendLine("• Pending Deliverables: ${wp.totalPendingItems} open (${wp.overdueProjectsCount} overdue project${if (wp.overdueProjectsCount == 1) "" else "s"})")
                            appendLine()
                            appendLine("Tracked Projects:")
                            snapshot.activeProjects.take(8).forEach { p ->
                                val dueStr = if (p.dueDateIso.isNotBlank()) " · Due ${p.dueDateIso}" else ""
                                appendLine("• [${p.status.label} ${p.completionPercent}%] ${p.name}: Profit ${formatSignedMoney(c, p.netProfit)} (${String.format(Locale.US, "%.1f%%", p.marginPercent)})$dueStr")
                            }
                        }
                        if (snapshot.recentWorkDocs.isNotEmpty()) {
                            appendLine()
                            appendLine("Recent Work Google Docs & Sheets (${snapshot.recentWorkDocs.size}):")
                            snapshot.recentWorkDocs.take(5).forEach { d ->
                                val tag = if (d.mimeType == "google_sheet") "Sheet" else "Doc"
                                appendLine("• [$tag · ${d.lastModifiedIso}] ${d.title}")
                            }
                        }
                    }.trim()
                }
            }
            q.contains("ipo") || q.contains("nepse") || q.contains("invest") || q.contains("share") || q.contains("stock") -> {
                val mkt = snapshot.marketSnapshot
                val ipoLines = (mkt.openIpos + mkt.upcomingIpos).take(5).joinToString("\n") { ipo ->
                    val aud = if (ipo.isGeneralPublic) "General Public" else ipo.shareType
                    val rat = if (ipo.rating.isNotBlank()) " · ${ipo.rating}" else ""
                    "• [${ipo.status.uppercase(Locale.US)} · $aud] ${ipo.companyName} (${ipo.stockSymbol}) — Min ${formatMoney(c, ipo.minInvestmentNpr)}, closes ${ipo.closingDateAd}$rat"
                }.ifBlank { "• Tap 'Scan Web' in Finances -> Nepal IPO & NEPSE to load live Nepal IPO issues." }
                val stockLines = mkt.promisingStocks.take(5).joinToString("\n") { st ->
                    val cr = String.format(Locale.US, "%.2f", st.turnoverNpr / 10_000_000.0)
                    "• ${st.symbol} (${st.companyName}): ${formatMoney(c, st.ltp)} (${String.format(Locale.US, "%+.2f%%", st.percentChange)}) · Rs. ${cr} Cr · ${st.signalTag}"
                }.ifBlank { "• No secondary screen loaded yet — tap 'Scan Web' in Finances." }
                buildString {
                    appendLine("Nepal IPO & NEPSE Investment Radar (${mkt.marketAsOfLabel.ifBlank { "Live Screen" }}):")
                    appendLine("• Investable Surplus: ${formatMoney(c, snapshot.investableSurplus)} (Liquid ${formatMoney(c, snapshot.debitBalance)} − CC ${formatMoney(c, abs(snapshot.creditCardBalance))} − Monthly Buffer)")
                    appendLine()
                    appendLine("Open & Upcoming IPOs:")
                    appendLine(ipoLines)
                    appendLine()
                    appendLine("Liquid NEPSE Secondary Candidates:")
                    appendLine(stockLines)
                    appendLine()
                    append("Note: Automated NepaliPaisa/NEPSE screening for research only — verify prospectus, EPS/PE, and risk before investing.")
                }.trim()
            }
            q.contains("leak") || q.contains("category") || q.contains("spend") || q.contains("budget") || q.contains("alcohol") || q.contains("cigar") || q.contains("tobacco") -> {
                val cats = if (snapshot.topCategories30d.isEmpty()) {
                    "No categorized spending synced yet."
                } else {
                    snapshot.topCategories30d.joinToString("\n") {
                        "• ${it.category}: ${formatMoney(c, it.amount)} (${it.sharePercent}%, ${it.count} entries)"
                    }
                }
                """
                30-Day Spending Breakdown (${formatMoney(c, snapshot.last30DaysExpense)} total | ${formatMoney(c, snapshot.dailyBurnRate30d)}/day):
                $cats

                Active month (${snapshot.currentMonthKey}) budget status: ${snapshot.budgetUsedPercent}% of ${formatMoney(c, profile.monthlySpendBudget)}.
                ${if (snapshot.tobaccoAlcohol30d > 0) "Notable discretionary lever: Tobacco & Alcohol is ${formatMoney(c, snapshot.tobaccoAlcohol30d)} over 30 days." else ""}
                """.trimIndent()
            }
            q.contains("credit") || q.contains("net worth") -> {
                val ssf = snapshot.ssfSummary
                buildString {
                    appendLine("Balance Sheet & Net Position:")
                    appendLine("• Debit Account: ${formatMoney(c, snapshot.debitBalance)} | Credit Card: ${formatMoney(c, snapshot.creditCardBalance)} | Combined Net Estimate: ${formatMoney(c, snapshot.netWorthEstimate)}")
                    if (ssf.refundableAmount > 0.0) {
                        appendLine("• SSF Net Equity: ${formatMoney(c, ssf.netEquity)} (Saved ${formatMoney(c, ssf.refundableAmount)} − Loan ${formatMoney(c, ssf.totalDueAmount)})")
                    }
                }.trim()
            }
            q.contains("email") || q.contains("inbox") || q.contains("mail") || q.contains("gmail") || q.contains("outlook") -> {
                if (snapshot.recentEmails.isEmpty()) {
                    "No incoming email notifications captured yet. Enable Notification Access in Schedule -> Email Inbox so Clara can summarize incoming Gmail, Outlook, or Edison Mail alerts locally."
                } else {
                    val items = snapshot.recentEmails.take(8).joinToString("\n") { m ->
                        val status = if (m.isUrgent && !m.isRead) "URGENT" else if (!m.isRead) "UNREAD" else "Read"
                        "• [$status · ${m.tag.label}] ${m.sender}: ${m.subject} (${formatMillisDateTime(m.receivedAtMillis)})"
                    }
                    """
                    On-Device Email Inbox (${snapshot.unreadEmailsCount} unread · ${snapshot.urgentEmailsCount} urgent):
                    $items

                    Tip: Open Schedule -> Email Inbox to convert any bill or work email into a scheduled reminder in one tap.
                    """.trimIndent()
                }
            }
            q.contains("schedule") || q.contains("calendar") || q.contains("meeting") || q.contains("task") || q.contains("work") || q.contains("remind") -> {
                val evLines = if (snapshot.todayEvents.isEmpty()) {
                    "• No calendar meetings scheduled for today."
                } else {
                    snapshot.todayEvents.take(6).joinToString("\n") { ev ->
                        val loc = if (ev.location.isNotBlank()) " (${ev.location})" else ""
                        "• ${formatEventTimeRange(ev)} — ${ev.title}$loc"
                    }
                }
                val taskLines = if (snapshot.pendingTasks.isEmpty()) {
                    "• No pending tasks on your desk."
                } else {
                    snapshot.pendingTasks.take(6).joinToString("\n") { t ->
                        val due = t.dueAtMillis?.let { formatMillisDateTime(it) } ?: "No due time"
                        "• [${t.priority.label}/${t.category.label}] ${t.title} — $due"
                    }
                }
                """
                Schedule & Work Desk (${snapshot.todayEvents.size} events today · ${snapshot.pendingTasks.size} open tasks, ${snapshot.overdueTasksCount} overdue):

                Today's Calendar:
                $evLines

                Priority Work & Personal Tasks:
                $taskLines
                """.trimIndent()
            }
            q.contains("step") || q.contains("walk") || q.contains("physical") || q.contains("exercise") || q.contains("calor") || q.contains("sleep") || q.contains("heart") || q.contains("watch") -> {
                val rem = (profile.dailyStepGoal - snapshot.todaySteps).coerceAtLeast(0L)
                val m = snapshot.todayMetrics
                val series = snapshot.recentSteps7d.joinToString(" | ") { "${it.dateIso.takeLast(5)}: ${it.steps}" }
                val vitalsLine = if (snapshot.healthVitals.hasAnyWatchData) {
                    val v = snapshot.healthVitals
                    val parts = buildList {
                        if (v.lastNightSleepMinutes > 0) add("Sleep ${formatDurationHoursMins(v.lastNightSleepMinutes)}")
                        v.restingHeartRateBpm?.let { add("Resting HR $it bpm") }
                        v.latestHeartRateBpm?.let { add("Latest HR $it bpm") }
                        v.latestSpo2Percent?.let { add("SpO2 ${String.format(Locale.US, "%.1f", it)}%") }
                        if (v.workoutsThisWeek > 0) add("${v.workoutsThisWeek} workouts (${v.workoutMinutesThisWeek} min)")
                    }
                    "\n• Watch Vitals: ${parts.joinToString(" · ")}"
                } else {
                    "\n• Watch Vitals: Ready for Health Connect watch sync (OnePlus Watch, Fitbit, Amazfit, Xiaomi, Garmin)."
                }
                """
                Physical & Watch Health Audit:
                • Today: ${snapshot.todaySteps} / ${profile.dailyStepGoal} steps (${String.format(Locale.US, "%.2f", m.distanceKm)} km · ${m.caloriesKcal} kcal · ${m.activeMinutes} active min)
                • 7-Day Average: ${snapshot.avgSteps7d} steps/day | Weekly Total: ${snapshot.weeklyStepsTotal} | Streak: ${snapshot.stepStreakDays}d
                • Last 7 Days: $series$vitalsLine

                Recommendation: ${if (rem > 0) "Split the remaining $rem steps into a 20-minute brisk walk (~2,000 steps) to boost daily burn and hit your target." else "Goal reached today — solid consistency."}
                """.trimIndent()
            }
            else -> buildDeterministicBriefing(snapshot, profile)
        }
    }

    fun formatDurationHoursMins(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val hrs = safe / 60
        val mins = safe % 60
        return when {
            hrs > 0 && mins > 0 -> "${hrs}h ${mins}m"
            hrs > 0 -> "${hrs}h"
            else -> "${mins}m"
        }
    }

    fun formatEventTimeRange(ev: CalendarEventItem, zone: ZoneId = ZoneId.systemDefault()): String {
        if (ev.allDay) return "All day"
        val start = Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(timeFmt)
        val end = Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(timeFmt)
        return "$start – $end"
    }

    fun formatMillisDateOnly(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(millis).atZone(zone).format(shortDateOnlyFmt)
    }

    fun formatMillisDateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(millis).atZone(zone).format(shortDateTimeFmt)
    }

    fun formatMoney(currency: String, amount: Double): String {
        val sign = if (amount < 0) "-" else ""
        return "$sign$currency ${String.format(Locale.US, "%,.2f", abs(amount))}"
    }

    fun formatSignedMoney(currency: String, amount: Double): String {
        val sign = if (amount >= 0) "+" else "-"
        return "$sign$currency ${String.format(Locale.US, "%,.2f", abs(amount))}"
    }

    fun formatHourLabel(hour24: Int): String {
        val h = hour24.coerceIn(0, 23)
        return when {
            h == 0 -> "12 AM"
            h < 12 -> "$h AM"
            h == 12 -> "12 PM"
            else -> "${h - 12} PM"
        }
    }
}
