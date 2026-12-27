package com.personalsecretary.app.media

import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryVideoSlot
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

enum class CompanionWardrobe(
    val key: String,
    val label: String,
    val shortBadge: String,
    val subtitle: String,
    val isFestival: Boolean = false
) {
    AUTO("auto", "Auto Routine", "Auto", "Switches by festivals, time of day, music & trends"),
    MORNING("morning", "Morning Cozy", "Morning", "05:00–09:30 · Blush knit & coffee"),
    WORK("work", "Workday Blazer", "Work", "Sun–Fri 09:30–17:30 · Executive look"),
    EVENING("evening", "Evening Gold", "Evening", "17:30–21:30 · Champagne-gold dress"),
    NIGHT("night", "Night Sleepwear", "Night", "21:30–05:00 · Cozy satin PJs"),
    SPORT("sport", "Athleisure", "Active", "Steps, Watch goals & upbeat pop"),
    TREND("trend", "Online Trend", "Trend", "Saturdays & rotating street/chic OOTD"),
    FEST_DASHAIN("fest_dashain", "Dashain", "Dashain", "Crimson silk Saree, red Tika & Jamara", true),
    FEST_TIHAR("fest_tihar", "Tihar", "Tihar", "Maroon & gold festive Lehenga", true),
    FEST_HOLI("fest_holi", "Holi", "Holi", "White Kurta & vibrant gulal", true),
    FEST_CHRISTMAS("fest_xmas", "Christmas", "Christmas", "Dec 20–26 · Crimson winter festive", true),
    FEST_NEW_YEAR("fest_newyear", "New Year", "Party", "Dec 31–Jan 2 · Sapphire sparkle", true),
    FEST_NEPALI_NEW_YEAR("fest_nepali_ny", "Nepali NY", "Baisakh 1", "Mid-April · Saffron-gold festive Kurta", true);

    companion object {
        fun fromKey(key: String?): CompanionWardrobe =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class CompanionScenarioSpec(
    val key: String,
    val wardrobe: CompanionWardrobe,
    val baseSlot: SecretaryVideoSlot,
    val title: String,
    val contextTags: Set<String> = emptySet(),
    val legacyCoreSlot: SecretaryVideoSlot? = null
)

data class ResolvedCompanionVideo(
    val filePath: String?,
    val scenarioKey: String?,
    val wardrobe: CompanionWardrobe,
    val wardrobeBadge: String,
    val isContextualMood: Boolean = false
)

/**
 * Living Wardrobe, Cultural Festival Calendar & 50-Scenario Video Resolver for Digital Companion.
 *
 * Pure Kotlin (JVM-testable) so wardrobe transitions, Nepal festival windows, OnePlus Music moods,
 * idle rotation, and 1-tap filename auto-mapping stay deterministic and rock-solid.
 */
object CompanionWardrobeEngine {

    val SCENARIOS: List<CompanionScenarioSpec> = listOf(
        // 1. Evening Champagne-Gold (includes legacy 5 core slots)
        CompanionScenarioSpec("dc_evening_idle", CompanionWardrobe.EVENING, SecretaryVideoSlot.IDLE, "Evening Calm Idle", legacyCoreSlot = SecretaryVideoSlot.IDLE),
        CompanionScenarioSpec("dc_evening_speaking", CompanionWardrobe.EVENING, SecretaryVideoSlot.SPEAKING, "Evening Speaking", legacyCoreSlot = SecretaryVideoSlot.SPEAKING),
        CompanionScenarioSpec("dc_evening_thinking", CompanionWardrobe.EVENING, SecretaryVideoSlot.THINKING, "Evening Thinking", legacyCoreSlot = SecretaryVideoSlot.THINKING),
        CompanionScenarioSpec("dc_evening_alert", CompanionWardrobe.EVENING, SecretaryVideoSlot.ALERT, "Evening Alert", legacyCoreSlot = SecretaryVideoSlot.ALERT),
        CompanionScenarioSpec("dc_evening_greeting", CompanionWardrobe.EVENING, SecretaryVideoSlot.GREETING, "Evening Greeting", legacyCoreSlot = SecretaryVideoSlot.GREETING),
        CompanionScenarioSpec("dc_evening_celebrate", CompanionWardrobe.EVENING, SecretaryVideoSlot.CELEBRATING, "Big Celebration Applause", setOf("celebrate", "payday", "task_win"), legacyCoreSlot = SecretaryVideoSlot.CELEBRATING),
        CompanionScenarioSpec("dc_evening_music_romantic", CompanionWardrobe.EVENING, SecretaryVideoSlot.IDLE, "Romantic Music Sway", setOf("music_romantic", "music_chill", "music_playing")),

        // 2. Workday Executive Blazer
        CompanionScenarioSpec("dc_work_idle", CompanionWardrobe.WORK, SecretaryVideoSlot.IDLE, "Workday Calm Idle"),
        CompanionScenarioSpec("dc_work_idle_tablet", CompanionWardrobe.WORK, SecretaryVideoSlot.IDLE, "Checking Tablet / Notes"),
        CompanionScenarioSpec("dc_work_speaking", CompanionWardrobe.WORK, SecretaryVideoSlot.SPEAKING, "Executive Speaking / Analyst"),
        CompanionScenarioSpec("dc_work_thinking", CompanionWardrobe.WORK, SecretaryVideoSlot.THINKING, "Researching / Tool Calls"),
        CompanionScenarioSpec("dc_work_greeting", CompanionWardrobe.WORK, SecretaryVideoSlot.GREETING, "Midday Greeting"),
        CompanionScenarioSpec("dc_work_new_msg", CompanionWardrobe.WORK, SecretaryVideoSlot.ALERT, "New Email / WhatsApp", setOf("new_msg")),
        CompanionScenarioSpec("dc_work_meeting_soon", CompanionWardrobe.WORK, SecretaryVideoSlot.ALERT, "Meeting Starting Soon", setOf("meeting_soon")),
        CompanionScenarioSpec("dc_work_money_alert", CompanionWardrobe.WORK, SecretaryVideoSlot.ALERT, "Over-Budget / Balance Gap", setOf("over_budget", "balance_gap")),
        CompanionScenarioSpec("dc_work_win", CompanionWardrobe.WORK, SecretaryVideoSlot.CELEBRATING, "Project / Task Win", setOf("task_win", "celebrate")),

        // 3. Morning Cozy Casual
        CompanionScenarioSpec("dc_morning_greeting", CompanionWardrobe.MORNING, SecretaryVideoSlot.GREETING, "Fresh Morning Greeting"),
        CompanionScenarioSpec("dc_morning_idle_tea", CompanionWardrobe.MORNING, SecretaryVideoSlot.IDLE, "Sipping Morning Tea"),
        CompanionScenarioSpec("dc_morning_speaking", CompanionWardrobe.MORNING, SecretaryVideoSlot.SPEAKING, "Morning Briefing Speaking"),
        CompanionScenarioSpec("dc_morning_breather", CompanionWardrobe.MORNING, SecretaryVideoSlot.IDLE, "Morning Deep Breath", setOf("breather")),

        // 4. Night Silk Sleepwear
        CompanionScenarioSpec("dc_night_greeting", CompanionWardrobe.NIGHT, SecretaryVideoSlot.GREETING, "Late-Night Soft Greeting"),
        CompanionScenarioSpec("dc_night_idle", CompanionWardrobe.NIGHT, SecretaryVideoSlot.IDLE, "Cozy Night Idle"),
        CompanionScenarioSpec("dc_night_speaking", CompanionWardrobe.NIGHT, SecretaryVideoSlot.SPEAKING, "Wind-Down Speaking"),
        CompanionScenarioSpec("dc_night_music_lofi", CompanionWardrobe.NIGHT, SecretaryVideoSlot.IDLE, "Late-Night Lo-Fi Music", setOf("music_lofi", "music_chill", "music_playing")),
        CompanionScenarioSpec("dc_night_scroll_stop", CompanionWardrobe.NIGHT, SecretaryVideoSlot.ALERT, "Doomscroll / Sleep Nudge", setOf("scroll_stop")),
        CompanionScenarioSpec("dc_night_goodnight", CompanionWardrobe.NIGHT, SecretaryVideoSlot.GREETING, "Sweet Goodnight Wave", setOf("goodnight")),

        // 5. Athleisure / Fitness
        CompanionScenarioSpec("dc_sport_goal_hit", CompanionWardrobe.SPORT, SecretaryVideoSlot.CELEBRATING, "Step Goal Crushed!", setOf("step_goal", "celebrate")),
        CompanionScenarioSpec("dc_sport_walk_nudge", CompanionWardrobe.SPORT, SecretaryVideoSlot.IDLE, "Time to Move / Walk", setOf("walk_nudge")),
        CompanionScenarioSpec("dc_sport_music_upbeat", CompanionWardrobe.SPORT, SecretaryVideoSlot.IDLE, "Upbeat Pop Groove", setOf("music_upbeat", "music_playing")),

        // 6. Nepal & Global Festivals
        CompanionScenarioSpec("dc_fest_dashain_greeting", CompanionWardrobe.FEST_DASHAIN, SecretaryVideoSlot.GREETING, "Dashain Namaste Greeting"),
        CompanionScenarioSpec("dc_fest_dashain_idle", CompanionWardrobe.FEST_DASHAIN, SecretaryVideoSlot.IDLE, "Dashain Saree Idle"),
        CompanionScenarioSpec("dc_fest_tihar_greeting", CompanionWardrobe.FEST_TIHAR, SecretaryVideoSlot.GREETING, "Tihar Greeting"),
        CompanionScenarioSpec("dc_fest_tihar_idle", CompanionWardrobe.FEST_TIHAR, SecretaryVideoSlot.IDLE, "Tihar Lehenga Idle"),
        CompanionScenarioSpec("dc_fest_holi_greeting", CompanionWardrobe.FEST_HOLI, SecretaryVideoSlot.GREETING, "Holi Greeting"),
        CompanionScenarioSpec("dc_fest_holi_idle", CompanionWardrobe.FEST_HOLI, SecretaryVideoSlot.IDLE, "Holi Playful Idle"),
        CompanionScenarioSpec("dc_fest_xmas_greeting", CompanionWardrobe.FEST_CHRISTMAS, SecretaryVideoSlot.GREETING, "Christmas Greeting"),
        CompanionScenarioSpec("dc_fest_xmas_idle", CompanionWardrobe.FEST_CHRISTMAS, SecretaryVideoSlot.IDLE, "Christmas Cozy Idle"),
        CompanionScenarioSpec("dc_fest_newyear_celebrate", CompanionWardrobe.FEST_NEW_YEAR, SecretaryVideoSlot.CELEBRATING, "New Year / Birthday Toast", setOf("celebrate")),
        CompanionScenarioSpec("dc_fest_nepali_newyear", CompanionWardrobe.FEST_NEPALI_NEW_YEAR, SecretaryVideoSlot.GREETING, "Nepali New Year Greeting"),

        // 7. Online Trending OOTD Drops
        CompanionScenarioSpec("dc_trend_quietlux_idle", CompanionWardrobe.TREND, SecretaryVideoSlot.IDLE, "Quiet Luxury Trench Idle"),
        CompanionScenarioSpec("dc_trend_quietlux_speaking", CompanionWardrobe.TREND, SecretaryVideoSlot.SPEAKING, "Quiet Luxury Speaking"),
        CompanionScenarioSpec("dc_trend_kstyle_listen", CompanionWardrobe.TREND, SecretaryVideoSlot.IDLE, "Korean Minimalist Listening", setOf("listening")),
        CompanionScenarioSpec("dc_trend_kstyle_aha", CompanionWardrobe.TREND, SecretaryVideoSlot.CELEBRATING, "Aha! Insight Spark", setOf("aha_insight")),
        CompanionScenarioSpec("dc_trend_denim_music_chill", CompanionWardrobe.TREND, SecretaryVideoSlot.IDLE, "Denim Chill Music Sway", setOf("music_chill", "music_playing")),
        CompanionScenarioSpec("dc_trend_denim_laugh", CompanionWardrobe.TREND, SecretaryVideoSlot.CELEBRATING, "Genuine Laugh", setOf("laugh")),
        CompanionScenarioSpec("dc_trend_denim_wink", CompanionWardrobe.TREND, SecretaryVideoSlot.CELEBRATING, "Playful Wink / Handled!", setOf("wink", "action_done")),
        CompanionScenarioSpec("dc_trend_boho_heart", CompanionWardrobe.TREND, SecretaryVideoSlot.CELEBRATING, "Favorite Track Heart", setOf("music_favorite")),
        CompanionScenarioSpec("dc_trend_boho_comfort", CompanionWardrobe.TREND, SecretaryVideoSlot.IDLE, "Comfort & Low-Sleep Empathy", setOf("low_sleep", "comfort")),
        CompanionScenarioSpec("dc_trend_street_nudge", CompanionWardrobe.TREND, SecretaryVideoSlot.ALERT, "Habit / Spend Gentle Nudge", setOf("habit_nudge", "over_budget")),
        CompanionScenarioSpec("dc_trend_street_win", CompanionWardrobe.TREND, SecretaryVideoSlot.CELEBRATING, "Budget / Ledger Clean Win", setOf("ledger_clean", "task_win"))
    )

    private val scenarioByKey: Map<String, CompanionScenarioSpec> = SCENARIOS.associateBy { it.key }

    /**
     * Detects active Nepal + global festival dates (2026–2030 lunar & solar windows).
     */
    fun detectFestival(date: LocalDate): CompanionWardrobe? {
        val m = date.monthValue
        val d = date.dayOfMonth
        val y = date.year

        // Solar / Gregorian recurring windows
        if (m == 12 && d in 20..26) return CompanionWardrobe.FEST_CHRISTMAS
        if ((m == 12 && d == 31) || (m == 1 && d in 1..2)) return CompanionWardrobe.FEST_NEW_YEAR
        if (m == 4 && d in 13..15) return CompanionWardrobe.FEST_NEPALI_NEW_YEAR

        // Nepal lunar festival windows (Holi, Dashain, Tihar for 2026–2030)
        val holiRanges = mapOf(
            2026 to (LocalDate.of(2026, 3, 2)..LocalDate.of(2026, 3, 4)),
            2027 to (LocalDate.of(2027, 3, 21)..LocalDate.of(2027, 3, 23)),
            2028 to (LocalDate.of(2028, 3, 10)..LocalDate.of(2028, 3, 12)),
            2029 to (LocalDate.of(2029, 2, 28)..LocalDate.of(2029, 3, 2)),
            2030 to (LocalDate.of(2030, 3, 18)..LocalDate.of(2030, 3, 20))
        )
        if (holiRanges[y]?.contains(date) == true) return CompanionWardrobe.FEST_HOLI

        val dashainRanges = mapOf(
            2026 to (LocalDate.of(2026, 10, 17)..LocalDate.of(2026, 10, 26)),
            2027 to (LocalDate.of(2027, 10, 6)..LocalDate.of(2027, 10, 15)),
            2028 to (LocalDate.of(2028, 9, 25)..LocalDate.of(2028, 10, 4)),
            2029 to (LocalDate.of(2029, 10, 13)..LocalDate.of(2029, 10, 22)),
            2030 to (LocalDate.of(2030, 10, 2)..LocalDate.of(2030, 10, 11))
        )
        if (dashainRanges[y]?.contains(date) == true) return CompanionWardrobe.FEST_DASHAIN

        val tiharRanges = mapOf(
            2026 to (LocalDate.of(2026, 11, 6)..LocalDate.of(2026, 11, 11)),
            2027 to (LocalDate.of(2027, 10, 27)..LocalDate.of(2027, 11, 1)),
            2028 to (LocalDate.of(2028, 10, 15)..LocalDate.of(2028, 10, 20)),
            2029 to (LocalDate.of(2029, 11, 3)..LocalDate.of(2029, 11, 8)),
            2030 to (LocalDate.of(2030, 10, 23)..LocalDate.of(2030, 10, 28))
        )
        if (tiharRanges[y]?.contains(date) == true) return CompanionWardrobe.FEST_TIHAR

        return null
    }

    /**
     * Resolves real-life routine wardrobe from Nepal local date/time (Saturday = weekend trend day).
     */
    fun resolveRoutineWardrobe(now: LocalDateTime): CompanionWardrobe {
        val minuteOfDay = now.hour * 60 + now.minute
        return when {
            minuteOfDay in 300 until 570 -> CompanionWardrobe.MORNING // 05:00–09:29
            minuteOfDay in 570 until 1050 -> { // 09:30–17:29
                if (now.dayOfWeek == DayOfWeek.SATURDAY) CompanionWardrobe.TREND else CompanionWardrobe.WORK
            }
            minuteOfDay in 1050 until 1290 -> CompanionWardrobe.EVENING // 17:30–21:29
            else -> CompanionWardrobe.NIGHT // 21:30–04:59
        }
    }

    /**
     * Infers live contextual mood tag from OnePlus Music playback, Watch vitals, habits, and finances.
     */
    fun inferLiveContextTag(
        snapshot: ExecutiveSnapshot,
        now: LocalDateTime,
        transientContextTag: String? = null
    ): String? {
        if (!transientContextTag.isNullOrBlank()) return transientContextTag
        val music = snapshot.musicTaste
        if (music.isNowPlaying && music.nowPlayingTitle.isNotBlank()) {
            if (now.hour >= 22 || now.hour < 5) return "music_lofi"
            val blob = "${music.nowPlayingTitle} ${music.nowPlayingArtist} ${music.nowPlayingAlbum}".lowercase(Locale.US)
            return when {
                blob.contains("arijit") || blob.contains("atif") || blob.contains("romantic") ||
                    blob.contains("acoustic") || blob.contains("slow") || blob.contains("love") -> "music_romantic"
                blob.contains("remix") || blob.contains("dance") || blob.contains("pop") ||
                    blob.contains("timberlake") || blob.contains("party") || blob.contains("workout") -> "music_upbeat"
                else -> "music_chill"
            }
        }
        val habits = snapshot.digitalHabits
        if (habits.todayLateNightMinutes >= 20 && (now.hour >= 22 || now.hour < 5)) return "scroll_stop"
        if (snapshot.healthVitals.lastNightSleepMinutes in 1..359) return "low_sleep"
        if (snapshot.budgetUsedPercent >= 100.0) return "over_budget"
        if (snapshot.hygieneReport.balanceAnomalies.isNotEmpty()) return "balance_gap"
        if (snapshot.unreadEmailsCount > 0 || snapshot.unreadWhatsAppCount > 0) return "new_msg"
        return null
    }

    /**
     * Selects the best available local MP4 path across all imported 50 scenarios and 6 core slots.
     */
    fun selectBestVideoClip(
        videoSlots: Map<String, String>,
        activeSlot: SecretaryVideoSlot,
        wardrobeMode: String = CompanionWardrobe.AUTO.key,
        contextTag: String? = null,
        now: LocalDateTime = LocalDateTime.now(),
        rotationTick: Int = 0,
        validateExists: Boolean = false,
        pinnedScenarioKey: String? = null,
        pinnedBadgePrefix: String = "Preview"
    ): ResolvedCompanionVideo {
        fun usable(key: String): String? {
            val path = videoSlots[key] ?: return null
            if (!validateExists) return path
            val f = File(path)
            return if (f.exists() && f.length() > 1024L) path else null
        }

        // 0. Exact 1-tap user preview or session-only "Use Now" override (resets on restart)
        if (!pinnedScenarioKey.isNullOrBlank()) {
            val pinnedSpec = scenarioByKey[pinnedScenarioKey]
            val pinnedPath = usable(pinnedScenarioKey)
                ?: pinnedSpec?.legacyCoreSlot?.let { usable(it.slotKey) }
            if (pinnedPath != null) {
                val w = pinnedSpec?.wardrobe ?: CompanionWardrobe.EVENING
                val prefix = pinnedBadgePrefix.trim().ifBlank { "Preview" }
                return ResolvedCompanionVideo(
                    filePath = pinnedPath,
                    scenarioKey = pinnedScenarioKey,
                    wardrobe = w,
                    wardrobeBadge = "$prefix · ${w.shortBadge}",
                    isContextualMood = true
                )
            }
        }

        // Gather all available scenario clips currently mapped
        val availableScenarios = SCENARIOS.mapNotNull { spec ->
            val path = usable(spec.key) ?: spec.legacyCoreSlot?.let { usable(it.slotKey) }
            if (path != null) spec to path else null
        }

        val manualWardrobe = CompanionWardrobe.fromKey(wardrobeMode)
        val activeFestival = if (manualWardrobe == CompanionWardrobe.AUTO) detectFestival(now.toLocalDate()) else null
        val hasFestivalClips = activeFestival != null && availableScenarios.any { it.first.wardrobe == activeFestival }

        val targetWardrobe = when {
            manualWardrobe != CompanionWardrobe.AUTO -> manualWardrobe
            activeFestival != null && hasFestivalClips -> activeFestival
            else -> resolveRoutineWardrobe(now)
        }

        // 1. Contextual mood clip (Music Vibe, Step Goal, Doomscroll, Goodnight, etc.)
        // Only apply contextual clip if we are not forced into SPEAKING/THINKING (voice/thinking always win!)
        val allowContextual = activeSlot != SecretaryVideoSlot.SPEAKING && activeSlot != SecretaryVideoSlot.THINKING
        if (allowContextual && !contextTag.isNullOrBlank()) {
            val tagCandidates = availableScenarios.filter { (spec, _) ->
                contextTag in spec.contextTags
            }
            val exactWardrobeTag = tagCandidates.filter { it.first.wardrobe == targetWardrobe }
            val chosen = if (exactWardrobeTag.isNotEmpty()) {
                exactWardrobeTag[Math.floorMod(rotationTick, exactWardrobeTag.size)]
            } else if (manualWardrobe == CompanionWardrobe.AUTO && tagCandidates.isNotEmpty() &&
                (contextTag.startsWith("music_") || contextTag in setOf("goodnight", "step_goal", "scroll_stop", "music_favorite", "wink", "laugh", "aha_insight", "habit_nudge"))
            ) {
                tagCandidates[Math.floorMod(rotationTick, tagCandidates.size)]
            } else null

            if (chosen != null) {
                val badge = if (contextTag.startsWith("music_")) "Vibing" else chosen.first.wardrobe.shortBadge
                return ResolvedCompanionVideo(
                    filePath = chosen.second,
                    scenarioKey = chosen.first.key,
                    wardrobe = chosen.first.wardrobe,
                    wardrobeBadge = badge,
                    isContextualMood = true
                )
            }
        }

        // 2. Exact target wardrobe + exact activeSlot
        val wardrobeAndSlot = availableScenarios.filter { (spec, _) ->
            spec.wardrobe == targetWardrobe && spec.baseSlot == activeSlot
        }
        if (wardrobeAndSlot.isNotEmpty()) {
            val picked = wardrobeAndSlot[Math.floorMod(rotationTick, wardrobeAndSlot.size)]
            return ResolvedCompanionVideo(
                filePath = picked.second,
                scenarioKey = picked.first.key,
                wardrobe = targetWardrobe,
                wardrobeBadge = targetWardrobe.shortBadge
            )
        }

        // 3. Keep real-life outfit continuity! If the active festival, time-of-day wardrobe (Night/Morning/Work/Trend),
        // or manual selection has clips loaded, stay in THAT outfit for IDLE, GREETING, and ALERT (e.g. overdue tasks /
        // budget alerts) instead of teleporting back to Evening Gold just because an alert badge is active.
        val wardrobeAny = availableScenarios.filter { it.first.wardrobe == targetWardrobe }
        if (wardrobeAny.isNotEmpty()) {
            val shouldStayInWardrobe = manualWardrobe != CompanionWardrobe.AUTO ||
                activeSlot == SecretaryVideoSlot.IDLE ||
                activeSlot == SecretaryVideoSlot.GREETING ||
                activeSlot == SecretaryVideoSlot.ALERT
            if (shouldStayInWardrobe) {
                val preferredFallback = when (activeSlot) {
                    SecretaryVideoSlot.ALERT ->
                        wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.ALERT }
                            ?: wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.IDLE }
                            ?: wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.GREETING }
                            ?: wardrobeAny.first()
                    SecretaryVideoSlot.GREETING ->
                        wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.GREETING }
                            ?: wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.IDLE }
                            ?: wardrobeAny.first()
                    else ->
                        wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.IDLE }
                            ?: wardrobeAny.firstOrNull { it.first.baseSlot == SecretaryVideoSlot.GREETING }
                            ?: wardrobeAny.first()
                }
                return ResolvedCompanionVideo(
                    filePath = preferredFallback.second,
                    scenarioKey = preferredFallback.first.key,
                    wardrobe = targetWardrobe,
                    wardrobeBadge = targetWardrobe.shortBadge
                )
            }
        }

        // 4. For IDLE in Auto mode, rotate across available Evening + Trend idle clips if target wardrobe has no idle yet
        if (activeSlot == SecretaryVideoSlot.IDLE && manualWardrobe == CompanionWardrobe.AUTO) {
            val pool = availableScenarios.filter { (spec, _) ->
                spec.baseSlot == SecretaryVideoSlot.IDLE && !spec.wardrobe.isFestival &&
                    spec.contextTags.none { it.startsWith("music_") }
            }
            if (pool.isNotEmpty()) {
                val picked = pool[Math.floorMod(rotationTick, pool.size)]
                return ResolvedCompanionVideo(
                    filePath = picked.second,
                    scenarioKey = picked.first.key,
                    wardrobe = picked.first.wardrobe,
                    wardrobeBadge = picked.first.wardrobe.shortBadge
                )
            }
        }

        // 5. Bulletproof core slot fallback (existing 5–6 slots always work!)
        val directCore = usable(activeSlot.slotKey)
        if (directCore != null) {
            return ResolvedCompanionVideo(
                filePath = directCore,
                scenarioKey = activeSlot.slotKey,
                wardrobe = CompanionWardrobe.EVENING,
                wardrobeBadge = CompanionWardrobe.EVENING.shortBadge
            )
        }
        val idleCore = usable(SecretaryVideoSlot.IDLE.slotKey)
        return ResolvedCompanionVideo(
            filePath = idleCore,
            scenarioKey = if (idleCore != null) SecretaryVideoSlot.IDLE.slotKey else null,
            wardrobe = CompanionWardrobe.EVENING,
            wardrobeBadge = CompanionWardrobe.EVENING.shortBadge
        )
    }

    /**
     * Maps any standardized `dc_*.mp4`, legacy `companion_*.mp4`, or human-readable filename
     * into a scenario key (or core slot key) for 1-tap bulk auto-import.
     */
    fun matchFilenameToScenarioKey(rawFileName: String): String? {
        val stem = rawFileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .trim()
            .lowercase(Locale.US)
            .replace(Regex("[\\s-]+"), "_")
            .replace(Regex("[^a-z0-9_]"), "")
        if (stem.isBlank()) return null

        // 1. Exact standardized scenario key match
        if (scenarioByKey.containsKey(stem)) return stem
        val withDc = if (stem.startsWith("dc_")) stem else "dc_$stem"
        if (scenarioByKey.containsKey(withDc)) return withDc

        // 2. Legacy 6 core filenames
        when (stem) {
            "companion_idle", "idle" -> return SecretaryVideoSlot.IDLE.slotKey
            "companion_speaking", "speaking" -> return SecretaryVideoSlot.SPEAKING.slotKey
            "companion_thinking", "thinking" -> return SecretaryVideoSlot.THINKING.slotKey
            "companion_alert", "alert" -> return SecretaryVideoSlot.ALERT.slotKey
            "companion_greeting", "greeting" -> return SecretaryVideoSlot.GREETING.slotKey
            "companion_celebrating", "companion_celebrate", "celebrating", "celebrate" -> return "dc_evening_celebrate"
        }

        // 3. Fuzzy keyword matching for human-named Google Flow exports
        return when {
            (stem.contains("xmas") || stem.contains("christmas")) && stem.contains("greet") -> "dc_fest_xmas_greeting"
            stem.contains("xmas") || stem.contains("christmas") -> "dc_fest_xmas_idle"
            stem.contains("dashain") && stem.contains("greet") -> "dc_fest_dashain_greeting"
            stem.contains("dashain") -> "dc_fest_dashain_idle"
            stem.contains("tihar") && stem.contains("greet") -> "dc_fest_tihar_greeting"
            stem.contains("tihar") -> "dc_fest_tihar_idle"
            stem.contains("holi") && stem.contains("greet") -> "dc_fest_holi_greeting"
            stem.contains("holi") -> "dc_fest_holi_idle"
            stem.contains("nepali") && (stem.contains("newyear") || stem.contains("new_year") || stem.contains("baisakh")) -> "dc_fest_nepali_newyear"
            stem.contains("newyear") || stem.contains("new_year") || stem.contains("birthday") -> "dc_fest_newyear_celebrate"

            (stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj")) && stem.contains("lofi") -> "dc_night_music_lofi"
            (stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj")) && (stem.contains("goodnight") || stem.contains("wave")) -> "dc_night_goodnight"
            (stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj")) && (stem.contains("scroll") || stem.contains("stop")) -> "dc_night_scroll_stop"
            (stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj")) && stem.contains("speak") -> "dc_night_speaking"
            (stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj")) && stem.contains("greet") -> "dc_night_greeting"
            stem.contains("night") || stem.contains("sleep") || stem.contains("pajama") || stem.contains("pj") -> "dc_night_idle"

            stem.contains("morning") && stem.contains("greet") -> "dc_morning_greeting"
            stem.contains("morning") && (stem.contains("tea") || stem.contains("coffee")) -> "dc_morning_idle_tea"
            stem.contains("morning") && stem.contains("speak") -> "dc_morning_speaking"
            stem.contains("morning") && stem.contains("breath") -> "dc_morning_breather"

            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("tablet") -> "dc_work_idle_tablet"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("speak") -> "dc_work_speaking"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("think") -> "dc_work_thinking"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("greet") -> "dc_work_greeting"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("meet") -> "dc_work_meeting_soon"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && (stem.contains("msg") || stem.contains("mail")) -> "dc_work_new_msg"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && (stem.contains("money") || stem.contains("budget") || stem.contains("alert")) -> "dc_work_money_alert"
            (stem.contains("work") || stem.contains("blazer") || stem.contains("office")) && stem.contains("win") -> "dc_work_win"
            stem.contains("work") || stem.contains("blazer") || stem.contains("office") -> "dc_work_idle"

            (stem.contains("sport") || stem.contains("fitness") || stem.contains("step")) && stem.contains("goal") -> "dc_sport_goal_hit"
            (stem.contains("sport") || stem.contains("fitness") || stem.contains("walk")) && stem.contains("nudge") -> "dc_sport_walk_nudge"
            (stem.contains("music") || stem.contains("pop")) && stem.contains("upbeat") -> "dc_sport_music_upbeat"
            stem.contains("music") && stem.contains("romantic") -> "dc_evening_music_romantic"
            stem.contains("music") && stem.contains("chill") -> "dc_trend_denim_music_chill"
            stem.contains("heart") || stem.contains("favorite") -> "dc_trend_boho_heart"
            stem.contains("laugh") -> "dc_trend_denim_laugh"
            stem.contains("wink") -> "dc_trend_denim_wink"
            stem.contains("comfort") -> "dc_trend_boho_comfort"
            stem.contains("nudge") -> "dc_trend_street_nudge"
            stem.contains("celebrat") || stem.contains("applau") -> "dc_evening_celebrate"
            else -> null
        }
    }

    fun countLoadedScenarios(videoSlots: Map<String, String>): Int {
        val loadedKeys = videoSlots.keys
        return SCENARIOS.count { spec ->
            spec.key in loadedKeys || (spec.legacyCoreSlot != null && spec.legacyCoreSlot.slotKey in loadedKeys)
        }
    }

    fun wardrobeClipCounts(videoSlots: Map<String, String>): Map<CompanionWardrobe, Int> {
        val loadedKeys = videoSlots.keys
        val counts = LinkedHashMap<CompanionWardrobe, Int>()
        CompanionWardrobe.entries.forEach { w ->
            if (w == CompanionWardrobe.AUTO) {
                counts[w] = countLoadedScenarios(videoSlots)
            } else {
                counts[w] = SCENARIOS.count { spec ->
                    spec.wardrobe == w && (spec.key in loadedKeys || (spec.legacyCoreSlot != null && spec.legacyCoreSlot.slotKey in loadedKeys))
                }
            }
        }
        return counts
    }

    fun scenarioForKey(key: String): CompanionScenarioSpec? = scenarioByKey[key]

    fun scenariosForWardrobe(wardrobe: CompanionWardrobe): List<CompanionScenarioSpec> =
        if (wardrobe == CompanionWardrobe.AUTO) SCENARIOS else SCENARIOS.filter { it.wardrobe == wardrobe }
}
