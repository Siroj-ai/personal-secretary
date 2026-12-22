package com.personalsecretary.app.habits

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.personalsecretary.app.data.AppHabitCategory
import com.personalsecretary.app.data.AppUsageDailyRecord
import com.personalsecretary.app.data.DigitalActivityItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

data class RawUsageEvent(
    val packageName: String,
    val eventType: Int,
    val timestampMillis: Long
)

data class TrackedAppDescriptor(
    val packageName: String,
    val label: String,
    val category: AppHabitCategory
)

data class TakeoutImportResult(
    val items: List<DigitalActivityItem>,
    val chromeCount: Int,
    val youtubeCount: Int,
    val skippedSensitiveCount: Int
)

/**
 * Privacy-first Digital Habits telemetry reader & Google Takeout / Share-Sheet parser.
 *
 * Uses official Android [UsageStatsManager] (`PACKAGE_USAGE_STATS`) for foreground screen time,
 * launch counts, and late-night scrolling windows (22:00–03:59) — never Accessibility scraping.
 * Supports local import of Google Takeout Chrome `History.json` / `BrowserHistory.json`,
 * YouTube `watch-history.json`, `.zip` Takeout archives, and Android Share Sheet URLs.
 */
object DigitalHabitsManager {

    const val SOURCE_CHROME_HISTORY = "CHROME_HISTORY"
    const val SOURCE_YOUTUBE_HISTORY = "YOUTUBE_HISTORY"
    const val SOURCE_SHARED_LINK = "SHARED_LINK"

    // Standard UsageEvents.Event constants (duplicated for pure JVM unit testing)
    const val EVENT_ACTIVITY_RESUMED = 1
    const val EVENT_ACTIVITY_PAUSED = 2
    const val EVENT_SCREEN_NON_INTERACTIVE = 16
    const val EVENT_KEYGUARD_SHOWN = 17
    const val EVENT_ACTIVITY_STOPPED = 23

    private const val MAX_SINGLE_SESSION_MILLIS = 3L * 60L * 60L * 1000L // 3h cap guards missing OEM pause events
    private const val SAME_APP_LAUNCH_DEBOUNCE_MILLIS = 15_000L
    private const val MAX_JSON_ENTRY_BYTES = 18 * 1024 * 1024 // 18 MB safe cap per Takeout JSON
    private const val MAX_STREAM_READ_BYTES = 36 * 1024 * 1024 // 36 MB safe cap for Takeout ZIP

    private val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val urlRegex = Regex("https?://[^\\s<>\"'\\])]+", RegexOption.IGNORE_CASE)

    private val trackedCatalog: Map<String, TrackedAppDescriptor> = listOf(
        // Social & Video (Scrolling / Entertainment)
        TrackedAppDescriptor("com.google.android.youtube", "YouTube", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.facebook.katana", "Facebook", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.facebook.lite", "Facebook Lite", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.twitter.android", "X (Twitter)", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.instagram.android", "Instagram", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.zhiliaoapp.musically", "TikTok", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.ss.android.ugc.trill", "TikTok", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.reddit.frontpage", "Reddit", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.snapchat.android", "Snapchat", AppHabitCategory.SOCIAL_VIDEO),
        TrackedAppDescriptor("com.netflix.mediaclient", "Netflix", AppHabitCategory.SOCIAL_VIDEO),

        // Browsers
        TrackedAppDescriptor("com.android.chrome", "Google Chrome", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.chrome.beta", "Chrome Beta", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.chrome.dev", "Chrome Dev", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("org.mozilla.firefox", "Firefox", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.brave.browser", "Brave", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.microsoft.emmx", "Microsoft Edge", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.opera.browser", "Opera", AppHabitCategory.BROWSING),
        TrackedAppDescriptor("com.heytap.browser", "ColorOS Browser", AppHabitCategory.BROWSING),

        // Work & Productivity
        TrackedAppDescriptor("com.google.android.apps.docs.editors.sheets", "Google Sheets", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.apps.docs.editors.docs", "Google Docs", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.apps.docs.editors.slides", "Google Slides", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.apps.docs", "Google Drive", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.gm", "Gmail", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.microsoft.office.outlook", "Outlook", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.easilydo.mail", "Edison Mail", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.coloros.mail", "Mail", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.oneplus.mail", "Mail", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.android.email", "Email", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.microsoft.teams", "Microsoft Teams", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.Slack", "Slack", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("us.zoom.videomeetings", "Zoom", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.calendar", "Google Calendar", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("notion.id", "Notion", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.microsoft.office.excel", "Excel", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.microsoft.office.word", "Word", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.linkedin.android", "LinkedIn", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.openai.chatgpt", "ChatGPT", AppHabitCategory.WORK_PRODUCTIVITY),
        TrackedAppDescriptor("com.google.android.apps.bard", "Gemini", AppHabitCategory.WORK_PRODUCTIVITY),

        // Communication / Messaging
        TrackedAppDescriptor("com.whatsapp", "WhatsApp", AppHabitCategory.COMMUNICATION),
        TrackedAppDescriptor("com.whatsapp.w4b", "WhatsApp Business", AppHabitCategory.COMMUNICATION),
        TrackedAppDescriptor("com.facebook.orca", "Messenger", AppHabitCategory.COMMUNICATION),
        TrackedAppDescriptor("org.telegram.messenger", "Telegram", AppHabitCategory.COMMUNICATION),
        TrackedAppDescriptor("com.viber.voip", "Viber", AppHabitCategory.COMMUNICATION),
        TrackedAppDescriptor("com.discord", "Discord", AppHabitCategory.COMMUNICATION)
    ).associateBy { it.packageName }

    private val ignoredPackagePrefixes = listOf(
        "com.personalsecretary.",
        "com.android.systemui",
        "com.android.launcher",
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.gms",
        "com.google.android.inputmethod",
        "com.oplus.",
        "com.coloros.launcher",
        "com.oneplus.launcher",
        "com.heytap.launcher",
        "android"
    )

    fun isIgnoredSystemPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty() || pkg == "android") return true
        if (trackedCatalog.containsKey(packageName)) return false
        return ignoredPackagePrefixes.any { prefix ->
            pkg == prefix || (prefix.endsWith(".") && pkg.startsWith(prefix)) || pkg.startsWith("$prefix.")
        }
    }

    fun classifyPackage(packageName: String, fallbackAppLabel: String? = null): TrackedAppDescriptor? {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return null
        trackedCatalog[cleanPkg]?.let { return it }
        if (isIgnoredSystemPackage(cleanPkg)) return null

        val lower = cleanPkg.lowercase(Locale.US)
        val inferredCategory = when {
            lower.contains("mail") || lower.contains("docs") || lower.contains("sheets") ||
                lower.contains("office") || lower.contains("calendar") || lower.contains("notes") ->
                AppHabitCategory.WORK_PRODUCTIVITY
            lower.contains("browser") || lower.contains("chrome") || lower.contains("firefox") ->
                AppHabitCategory.BROWSING
            lower.contains("youtube") || lower.contains("facebook") || lower.contains("twitter") ||
                lower.contains("tiktok") || lower.contains("instagram") || lower.contains("reddit") ->
                AppHabitCategory.SOCIAL_VIDEO
            lower.contains("whatsapp") || lower.contains("telegram") || lower.contains("viber") ||
                lower.contains("messenger") ->
                AppHabitCategory.COMMUNICATION
            else -> AppHabitCategory.OTHER
        }
        val prettyLabel = fallbackAppLabel?.trim()?.takeIf { it.isNotEmpty() && !it.contains('.') }
            ?: cleanPkg.substringAfterLast('.').replaceFirstChar { it.uppercase(Locale.US) }
        return TrackedAppDescriptor(cleanPkg, prettyLabel.take(40), inferredCategory)
    }

    fun isUsageAccessGranted(context: Context): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            if (mode == AppOpsManager.MODE_ALLOWED) return true
            if (mode == AppOpsManager.MODE_DEFAULT) {
                val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                    ?: return false
                val now = System.currentTimeMillis()
                val probe = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24L * 60L * 60L * 1000L, now)
                return !probe.isNullOrEmpty()
            }
            false
        }.getOrDefault(false)
    }

    fun createUsageAccessSettingsIntent(context: Context): Intent {
        val pkgIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (pkgIntent.resolveActivity(context.packageManager) != null) {
            pkgIntent
        } else {
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    suspend fun readUsageDailyRecords(
        context: Context,
        days: Int = 7,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<AppUsageDailyRecord> = withContext(Dispatchers.IO) {
        if (!isUsageAccessGranted(context)) return@withContext emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return@withContext emptyList()

        val clampedDays = days.coerceIn(1, 14)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val startMillis = today.minusDays((clampedDays - 1).toLong())
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()

        val rawEvents = mutableListOf<RawUsageEvent>()
        val usageEvents = usm.queryEvents(startMillis, nowMillis)
        val eventObj = UsageEvents.Event()
        while (usageEvents != null && usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(eventObj)
            val pkg = eventObj.packageName.orEmpty()
            val type = eventObj.eventType
            val ts = eventObj.timeStamp
            if (ts in startMillis..nowMillis && (
                    type == EVENT_ACTIVITY_RESUMED ||
                        type == EVENT_ACTIVITY_PAUSED ||
                        type == EVENT_ACTIVITY_STOPPED ||
                        type == EVENT_SCREEN_NON_INTERACTIVE ||
                        type == EVENT_KEYGUARD_SHOWN
                    )
            ) {
                rawEvents += RawUsageEvent(pkg, type, ts)
            }
        }

        val pm = context.packageManager
        val labelCache = HashMap<String, String?>()
        val labelResolver: (String) -> String? = { pkg ->
            labelCache.getOrPut(pkg) {
                runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai)?.toString()
                }.getOrNull()
            }
        }

        aggregateUsageEvents(
            events = rawEvents,
            windowStartMillis = startMillis,
            windowEndMillis = nowMillis,
            zone = zone,
            labelResolver = labelResolver,
            updatedAtMillis = nowMillis
        )
    }

    /**
     * Pure-Kotlin aggregator over Android [UsageEvents] computing exact per-day foreground minutes,
     * debounced launch counts, and late-night (22:00–03:59) minutes per app.
     */
    fun aggregateUsageEvents(
        events: List<RawUsageEvent>,
        windowStartMillis: Long,
        windowEndMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        labelResolver: (String) -> String? = { null },
        updatedAtMillis: Long = windowEndMillis
    ): List<AppUsageDailyRecord> {
        if (events.isEmpty() || windowEndMillis <= windowStartMillis) return emptyList()

        data class DayBucket(
            var foregroundMillis: Long = 0L,
            var lateNightMillis: Long = 0L,
            var launchCount: Int = 0
        )

        val buckets = LinkedHashMap<Pair<String, String>, DayBucket>() // (dateIso, pkg) -> stats
        val sorted = events.sortedBy { it.timestampMillis }

        var activePkg: String? = null
        var activeStartMs = 0L
        var lastClosedPkg: String? = null
        var lastClosedMs = 0L

        fun recordSlice(pkg: String, rawStart: Long, rawEnd: Long) {
            if (rawEnd <= rawStart) return
            val boundedEnd = minOf(rawEnd, rawStart + MAX_SINGLE_SESSION_MILLIS, windowEndMillis)
            val start = maxOf(rawStart, windowStartMillis)
            if (boundedEnd <= start) return

            // Split cleanly along local hour boundaries so dateIso and late-night (22:00–03:59) are exact
            var cursor = start
            while (cursor < boundedEnd) {
                val zdt = Instant.ofEpochMilli(cursor).atZone(zone)
                val nextHourMs = zdt.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                    .plusHours(1)
                    .toInstant()
                    .toEpochMilli()
                val segEnd = minOf(boundedEnd, nextHourMs)
                val segDur = (segEnd - cursor).coerceAtLeast(0L)
                if (segDur > 0L) {
                    val dateIso = zdt.toLocalDate().format(isoFmt)
                    val bucket = buckets.getOrPut(dateIso to pkg) { DayBucket() }
                    bucket.foregroundMillis += segDur
                    val hour = zdt.hour
                    if (hour >= 22 || hour < 4) {
                        bucket.lateNightMillis += segDur
                    }
                }
                cursor = segEnd
            }
        }

        for (ev in sorted) {
            when (ev.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    val pkg = ev.packageName
                    if (pkg.isBlank()) continue
                    if (activePkg != null && activePkg != pkg) {
                        recordSlice(activePkg!!, activeStartMs, ev.timestampMillis)
                        lastClosedPkg = activePkg
                        lastClosedMs = ev.timestampMillis
                        activePkg = null
                    }
                    if (activePkg == null) {
                        activePkg = pkg
                        activeStartMs = ev.timestampMillis
                        val isFreshLaunch = pkg != lastClosedPkg ||
                            (ev.timestampMillis - lastClosedMs) >= SAME_APP_LAUNCH_DEBOUNCE_MILLIS
                        if (isFreshLaunch) {
                            val dateIso = Instant.ofEpochMilli(ev.timestampMillis).atZone(zone).toLocalDate().format(isoFmt)
                            buckets.getOrPut(dateIso to pkg) { DayBucket() }.launchCount++
                        }
                    }
                }

                EVENT_ACTIVITY_PAUSED, EVENT_ACTIVITY_STOPPED -> {
                    if (activePkg != null && activePkg == ev.packageName) {
                        recordSlice(activePkg!!, activeStartMs, ev.timestampMillis)
                        lastClosedPkg = activePkg
                        lastClosedMs = ev.timestampMillis
                        activePkg = null
                    }
                }

                EVENT_SCREEN_NON_INTERACTIVE, EVENT_KEYGUARD_SHOWN -> {
                    if (activePkg != null) {
                        recordSlice(activePkg!!, activeStartMs, ev.timestampMillis)
                        lastClosedPkg = activePkg
                        lastClosedMs = ev.timestampMillis
                        activePkg = null
                    }
                }
            }
        }

        // Close any still-foreground session up to windowEndMillis (bounded cleanly)
        if (activePkg != null) {
            recordSlice(activePkg!!, activeStartMs, windowEndMillis)
        }

        val out = mutableListOf<AppUsageDailyRecord>()
        for ((key, bucket) in buckets) {
            val (dateIso, pkg) = key
            val descriptor = classifyPackage(pkg, labelResolver(pkg)) ?: continue
            val fgMins = (bucket.foregroundMillis / 60_000.0).roundToInt()
            val lateMins = (bucket.lateNightMillis / 60_000.0).roundToInt()
            // Keep all tracked catalog apps with >= 1 min (or launches), and OTHER apps only if >= 5 min
            val keep = if (trackedCatalog.containsKey(pkg)) {
                fgMins >= 1 || bucket.launchCount > 0
            } else {
                fgMins >= 5
            }
            if (!keep) continue
            out += AppUsageDailyRecord(
                id = "${dateIso}|${pkg}",
                dateIso = dateIso,
                packageName = pkg,
                appLabel = descriptor.label,
                category = descriptor.category,
                foregroundMinutes = fgMins,
                launchCount = bucket.launchCount,
                lateNightMinutes = lateMins.coerceAtMost(fgMins),
                updatedAtMillis = updatedAtMillis
            )
        }
        return out.sortedWith(compareByDescending<AppUsageDailyRecord> { it.dateIso }.thenByDescending { it.foregroundMinutes })
    }

    /**
     * Auto-detects Google Takeout `.zip` archives or standalone `.json` files
     * (`History.json`, `BrowserHistory.json`, `watch-history.json`).
     */
    fun parseTakeoutStream(
        inputStream: InputStream,
        fileNameHint: String = "",
        maxItemsPerSource: Int = 350
    ): TakeoutImportResult {
        val rawBytes = readBoundedBytes(inputStream, MAX_STREAM_READ_BYTES)
        if (rawBytes.isEmpty()) {
            return TakeoutImportResult(emptyList(), 0, 0, 0)
        }
        val isZip = fileNameHint.endsWith(".zip", ignoreCase = true) ||
            (rawBytes.size >= 4 && rawBytes[0] == 'P'.code.toByte() && rawBytes[1] == 'K'.code.toByte())

        val combined = mutableListOf<DigitalActivityItem>()
        var chromeCount = 0
        var youtubeCount = 0
        var skippedSensitive = 0

        if (isZip) {
            ZipInputStream(rawBytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase(Locale.US)
                    if (!entry.isDirectory && name.endsWith(".json")) {
                        val isChromeFile = name.endsWith("history.json") && !name.contains("watch-history") && !name.contains("search-history")
                        val isYouTubeFile = name.contains("watch-history.json")
                        if (isChromeFile || isYouTubeFile) {
                            val entryBytes = readBoundedBytes(zis, MAX_JSON_ENTRY_BYTES)
                            val text = entryBytes.toString(Charsets.UTF_8)
                            val parsed = if (isYouTubeFile) {
                                parseYouTubeWatchHistoryJson(text, maxItemsPerSource)
                            } else {
                                parseChromeHistoryJson(text, maxItemsPerSource)
                            }
                            combined += parsed.items
                            chromeCount += parsed.chromeCount
                            youtubeCount += parsed.youtubeCount
                            skippedSensitive += parsed.skippedSensitiveCount
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } else {
            val text = rawBytes.toString(Charsets.UTF_8).trimStart('\uFEFF').trim()
            val lowerName = fileNameHint.lowercase(Locale.US)
            val parsed = when {
                lowerName.contains("watch-history") || text.startsWith("[") && text.contains("\"titleUrl\"") && text.contains("youtube.com", ignoreCase = true) ->
                    parseYouTubeWatchHistoryJson(text, maxItemsPerSource)
                text.contains("\"Browser History\"") ->
                    parseChromeHistoryJson(text, maxItemsPerSource)
                text.startsWith("[") -> {
                    val ytTry = parseYouTubeWatchHistoryJson(text, maxItemsPerSource)
                    if (ytTry.items.isNotEmpty()) ytTry else parseChromeHistoryJson(text, maxItemsPerSource)
                }
                else -> parseChromeHistoryJson(text, maxItemsPerSource)
            }
            combined += parsed.items
            chromeCount += parsed.chromeCount
            youtubeCount += parsed.youtubeCount
            skippedSensitive += parsed.skippedSensitiveCount
        }

        val deduped = combined
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMillis }
        return TakeoutImportResult(
            items = deduped,
            chromeCount = chromeCount,
            youtubeCount = youtubeCount,
            skippedSensitiveCount = skippedSensitive
        )
    }

    fun parseChromeHistoryJson(rawJson: String, maxItems: Int = 350): TakeoutImportResult {
        val root = runCatching { json.parseToJsonElement(rawJson.trimStart('\uFEFF').trim()) }.getOrNull()
            ?: return TakeoutImportResult(emptyList(), 0, 0, 0)

        val entriesArray: JsonArray = when (root) {
            is JsonObject -> {
                (root["Browser History"] as? JsonArray)
                    ?: (root["history"] as? JsonArray)
                    ?: return TakeoutImportResult(emptyList(), 0, 0, 0)
            }
            is JsonArray -> root
            else -> return TakeoutImportResult(emptyList(), 0, 0, 0)
        }

        val items = mutableListOf<DigitalActivityItem>()
        var skippedSensitive = 0

        for (el in entriesArray) {
            val obj = el as? JsonObject ?: continue
            val rawUrl = obj.stringOrEmpty("url")
            val rawTitle = obj.stringOrEmpty("title").trim()
            if (rawUrl.isBlank()) continue
            if (isSensitiveUrlOrTitle(rawUrl, rawTitle)) {
                skippedSensitive++
                continue
            }
            val cleanUrl = sanitizeUrl(rawUrl)
            val domain = extractCleanHost(cleanUrl)
            if (domain.isBlank()) continue

            val timeUsec = obj["time_usec"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
            val lastVisitMs = obj["lastVisitTime"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
            val tsMillis = when {
                timeUsec != null && timeUsec > 1_000_000_000_000_000L -> timeUsec / 1000L
                timeUsec != null && timeUsec > 1_000_000_000_000L -> timeUsec
                lastVisitMs != null && lastVisitMs > 1_000_000_000_000L -> lastVisitMs
                else -> System.currentTimeMillis()
            }
            val title = rawTitle.ifBlank { domain }.take(200)
            val topic = inferTopicTag(domain, title)
            items += DigitalActivityItem(
                id = "chr_${shortHash("$cleanUrl|$tsMillis")}",
                source = SOURCE_CHROME_HISTORY,
                title = title,
                url = cleanUrl,
                domainOrChannel = domain,
                topicTag = topic,
                timestampMillis = tsMillis,
                notes = "Chrome history"
            )
        }

        val finalItems = items
            .sortedByDescending { it.timestampMillis }
            .distinctBy { it.id }
            .take(maxItems.coerceIn(1, 800))

        return TakeoutImportResult(
            items = finalItems,
            chromeCount = finalItems.size,
            youtubeCount = 0,
            skippedSensitiveCount = skippedSensitive
        )
    }

    fun parseYouTubeWatchHistoryJson(rawJson: String, maxItems: Int = 350): TakeoutImportResult {
        val root = runCatching { json.parseToJsonElement(rawJson.trimStart('\uFEFF').trim()) }.getOrNull()
            ?: return TakeoutImportResult(emptyList(), 0, 0, 0)
        val arr = root as? JsonArray ?: return TakeoutImportResult(emptyList(), 0, 0, 0)

        val items = mutableListOf<DigitalActivityItem>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val rawTitle = obj.stringOrEmpty("title").trim()
            val rawUrl = obj.stringOrEmpty("titleUrl").trim()
            if (rawTitle.isBlank()) continue
            if (rawTitle.contains("video that has been removed", ignoreCase = true) ||
                rawTitle.equals("Watched a video", ignoreCase = true)
            ) continue

            val cleanTitle = rawTitle
                .removePrefix("Watched ")
                .removePrefix("watched ")
                .trim()
                .ifBlank { rawTitle }
                .take(200)
            val channel = (obj["subtitles"] as? JsonArray)
                ?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.stringOrEmpty("name")
                ?.trim()
                .orEmpty()
                .ifBlank { "YouTube" }
            val timeStr = obj.stringOrEmpty("time")
            val tsMillis = runCatching { Instant.parse(timeStr).toEpochMilli() }.getOrElse { System.currentTimeMillis() }
            val cleanUrl = if (rawUrl.isNotBlank()) sanitizeUrl(rawUrl) else ""
            val topic = inferTopicTag("youtube.com", "$cleanTitle $channel")

            items += DigitalActivityItem(
                id = "yt_${shortHash("$cleanTitle|$channel|$tsMillis")}",
                source = SOURCE_YOUTUBE_HISTORY,
                title = cleanTitle,
                url = cleanUrl,
                domainOrChannel = channel.take(100),
                topicTag = topic,
                timestampMillis = tsMillis,
                notes = "YouTube watch history"
            )
        }

        val finalItems = items
            .sortedByDescending { it.timestampMillis }
            .distinctBy { it.id }
            .take(maxItems.coerceIn(1, 800))

        return TakeoutImportResult(
            items = finalItems,
            chromeCount = 0,
            youtubeCount = finalItems.size,
            skippedSensitiveCount = 0
        )
    }

    /**
     * Parses shared plain-text / URLs from Android's Share Sheet (Chrome, YouTube, X, Facebook, etc.).
     */
    fun parseSharedLinkText(
        sharedText: String,
        sharedSubject: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): DigitalActivityItem? {
        val text = sharedText.trim()
        if (text.isEmpty()) return null
        val urlMatch = urlRegex.find(text)
        val rawUrl = urlMatch?.value?.trimEnd('.', ',', ';', ')', ']') ?: ""
        if (rawUrl.isNotBlank() && isSensitiveUrlOrTitle(rawUrl, sharedSubject.orEmpty())) {
            return null
        }
        val cleanUrl = if (rawUrl.isNotBlank()) sanitizeUrl(rawUrl) else ""
        val host = extractCleanHost(cleanUrl)
        val platformLabel = when {
            host.contains("youtube.com") || host.contains("youtu.be") -> "YouTube"
            host == "x.com" || host.contains("twitter.com") -> "X (Twitter)"
            host.contains("facebook.com") || host.contains("fb.watch") || host.contains("fb.com") -> "Facebook"
            host.isNotBlank() -> host
            else -> "Saved Note"
        }

        val textWithoutUrl = if (urlMatch != null) {
            text.replace(urlMatch.value, "").replace(Regex("\\s+"), " ").trim(' ', '-', '|', ':')
        } else text

        val resolvedTitle = sharedSubject?.trim()?.takeIf { it.isNotEmpty() }
            ?: textWithoutUrl.takeIf { it.isNotEmpty() }
            ?: cleanUrl.ifBlank { text.take(120) }

        val topic = inferTopicTag(host, "$resolvedTitle $platformLabel")
        return DigitalActivityItem(
            id = "shr_${shortHash("${cleanUrl.ifBlank { resolvedTitle }}|${nowMillis / 60_000L}")}",
            source = SOURCE_SHARED_LINK,
            title = resolvedTitle.take(200),
            url = cleanUrl,
            domainOrChannel = platformLabel,
            topicTag = topic,
            timestampMillis = nowMillis,
            notes = "Shared to Clara"
        )
    }

    fun isSensitiveUrlOrTitle(url: String, title: String): Boolean {
        val combined = "${url.lowercase(Locale.US)} ${title.lowercase(Locale.US)}"
        val sensitiveSignals = listOf(
            "/login", "/signin", "/sign-in", "/oauth", "/auth/", "reset-password",
            "forgot-password", "access_token=", "id_token=", "session_id=", "otp=",
            "meroshare.cdsc.com.np", "esewa.com.np/login", "khalti.com/login",
            "connectips.com", "ebanking", "ibanking", "onlinebanking", "netbanking",
            "accounts.google.com/signin", "accounts.google.com/v3/signin", "2fa", "two-factor"
        )
        return sensitiveSignals.any { combined.contains(it) }
    }

    fun sanitizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed.substringBefore('?').substringBefore('#').take(400)
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return trimmed.take(400)
        if (scheme != "http" && scheme != "https") return ""
        val host = parsed.host?.lowercase(Locale.US) ?: return ""
        val path = parsed.rawPath.orEmpty()
        // Keep only the YouTube video ID query param; strip all other tracking/auth query params
        val safeQuery = if ((host.contains("youtube.com") && path.startsWith("/watch")) && !parsed.rawQuery.isNullOrBlank()) {
            parsed.rawQuery.split('&').firstOrNull { it.startsWith("v=") }?.take(32)
        } else null
        return buildString {
            append(scheme).append("://").append(host).append(path)
            if (!safeQuery.isNullOrBlank()) append('?').append(safeQuery)
        }.take(400)
    }

    fun extractCleanHost(url: String): String {
        if (url.isBlank()) return ""
        val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return host.removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
    }

    fun inferTopicTag(host: String, title: String): String {
        val h = host.lowercase(Locale.US)
        val t = title.lowercase(Locale.US)
        return when {
            h.contains("docs.google") || h.contains("drive.google") || h.contains("github.com") ||
                h.contains("stackoverflow.com") || h.contains("notion.so") || h.contains("figma.com") ||
                h.contains("jira") || h.contains("slack.com") || h.contains("linkedin.com") ||
                h.contains("mail.google") || t.contains("spreadsheet") || t.contains("proposal") ||
                t.contains("invoice") || t.contains("project plan") -> "Work & Productivity"

            h.contains("nepalipaisa") || h.contains("sharesansar") || h.contains("merolagani") ||
                h.contains("nepalstock") || h.contains("ssf.gov.np") || h.contains("nrb.org.np") ||
                h.contains("bloomberg") || h.contains("investing.com") || t.contains("nepse") ||
                t.contains("ipo ") || t.contains("stock") || t.contains("finance") -> "Finance & Markets"

            h.contains("openai.com") || h.contains("chatgpt.com") || h.contains("claude.ai") ||
                h.contains("gemini.google") || h.contains("coursera") || h.contains("udemy") ||
                h.contains("arxiv.org") || h.contains("wikipedia.org") || t.contains("tutorial") ||
                t.contains("course") || t.contains("how to") || t.contains("coding") ||
                t.contains("python") || t.contains("kotlin") -> "Learning & Tech"

            h.contains("ekantipur") || h.contains("onlinekhabar") || h.contains("kathmandupost") ||
                h.contains("setopati") || h.contains("ratopati") || h.contains("bbc.") ||
                h.contains("reuters") || h.contains("cnn.") || h.contains("nytimes") ||
                t.contains("news") || t.contains("breaking") -> "News & Current Affairs"

            h.contains("daraz") || h.contains("amazon.") || h.contains("hamrobazar") -> "Shopping"

            h.contains("youtube.com") || h.contains("youtu.be") || h.contains("facebook.com") ||
                h == "x.com" || h.contains("twitter.com") || h.contains("instagram.com") ||
                h.contains("tiktok.com") || h.contains("reddit.com") -> "Social & Video"

            else -> "General"
        }
    }

    private fun JsonObject.stringOrEmpty(key: String): String =
        this[key]?.let { el: JsonElement -> runCatching { el.jsonPrimitive.content }.getOrNull() }.orEmpty()

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun shortHash(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
