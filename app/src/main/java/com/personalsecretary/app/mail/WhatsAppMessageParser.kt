package com.personalsecretary.app.mail

import com.personalsecretary.app.data.WhatsAppMessageItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipInputStream

data class RawMessagingLine(
    val sender: String,
    val text: String,
    val timestampMillis: Long
)

/**
 * Pure Kotlin WhatsApp live notification parser and WhatsApp Export Chat (.txt / .zip) parser.
 * Strips OTP/2FA codes, skips noisy summary/call banners, respects user ignore-lists,
 * and emits deterministic IDs so repeated notification bundles or re-imports never duplicate.
 */
object WhatsAppMessageParser {

    private val whatsAppPackages: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b"
    )

    private val ignoredSummaryRegex = Regex(
        """^\s*(\d+\s+new\s+messages?.*|\d+\s+messages?\s+from\s+\d+\s+chats?|checking\s+for\s+new\s+messages|incoming\s+(?:voice|video)\s+call|missed\s+(?:voice|video)\s+call|ongoing\s+call|ringing\.*|backup\s+in\s+progress|whatsapp\s+web\s+is\s+currently\s+active|deleting\s+messages|uploading\s+.*|sending\s+\d+\s+.*)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val systemExportNoiseRegex = Regex(
        """(messages\s+and\s+calls\s+are\s+end-to-end\s+encrypted|this\s+message\s+was\s+deleted|you\s+deleted\s+this\s+message|null|<media\s+omitted>|image\s+omitted|video\s+omitted|sticker\s+omitted|audio\s+omitted|gif\s+omitted|document\s+omitted|waiting\s+for\s+this\s+message)""",
        RegexOption.IGNORE_CASE
    )

    // Android: "12/22/26, 2:15 PM - Sender: text" or "22/12/2026, 14:15 - Sender: text"
    // iOS: "[22/12/26, 14:15:02] Sender: text"
    private val exportLineRegex = Regex(
        """^[\u200E\u200F\uFEFF]*\[?(\d{1,2})[./-](\d{1,2})[./-](\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:[\s\u202F]*(AM|PM|am|pm))?\]?(?:\s*-\s*|\s+)([^:]{1,80}):\s*(.*)$"""
    )

    fun isWhatsAppPackage(packageName: String?): Boolean =
        packageName != null && whatsAppPackages.contains(packageName)

    fun parseIgnoredChats(rawCsv: String): List<String> =
        rawCsv.split(',', '\n', ';')
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.length >= 2 }
            .distinct()

    fun isChatIgnored(chatTitle: String, sender: String, ignoredPatterns: List<String>): Boolean {
        if (ignoredPatterns.isEmpty()) return false
        val chatLower = chatTitle.lowercase(Locale.US)
        val senderLower = sender.lowercase(Locale.US)
        return ignoredPatterns.any { needle ->
            chatLower.contains(needle) || senderLower.contains(needle)
        }
    }

    /**
     * Parses incoming WhatsApp notification data (preferring MessagingStyle message lists,
     * with clean fallback to title/text/bigText).
     */
    fun parseNotificationMessages(
        conversationTitle: String,
        fallbackTitle: String,
        fallbackText: String,
        fallbackBigText: String,
        styleMessages: List<RawMessagingLine>,
        isGroupConversation: Boolean,
        postTimeMillis: Long,
        ignoredChatsRaw: String = ""
    ): List<WhatsAppMessageItem> {
        val ignored = parseIgnoredChats(ignoredChatsRaw)
        val out = mutableListOf<WhatsAppMessageItem>()

        if (styleMessages.isNotEmpty()) {
            val cleanConv = stripUnreadCountSuffix(conversationTitle.ifBlank { fallbackTitle })
            for (line in styleMessages) {
                val msgText = line.text.trim()
                if (msgText.isEmpty()) continue
                if (ignoredSummaryRegex.matches(msgText)) continue
                if (EmailNotificationClassifier.isSensitiveOtpText(msgText)) continue
                if (EmailNotificationClassifier.isHiddenPrivacyPlaceholder(msgText)) continue

                val senderClean = line.sender.trim().ifBlank { cleanConv.ifBlank { "WhatsApp" } }
                val chatClean = cleanConv.ifBlank { senderClean }
                if (EmailNotificationClassifier.isHiddenPrivacyPlaceholder(senderClean) ||
                    EmailNotificationClassifier.isHiddenPrivacyPlaceholder(chatClean)
                ) continue
                val isGroup = isGroupConversation ||
                    (!chatClean.equals(senderClean, ignoreCase = true) && cleanConv.isNotBlank())
                if (isChatIgnored(chatClean, senderClean, ignored)) continue

                val ts = line.timestampMillis.takeIf { it > 0L } ?: postTimeMillis
                out += WhatsAppMessageItem(
                    id = stableWhatsAppId(chatClean, senderClean, msgText, ts),
                    chatTitle = chatClean.take(120),
                    sender = senderClean.take(120),
                    messageText = msgText.take(1500),
                    timestampMillis = ts,
                    isGroup = isGroup,
                    source = "NOTIFICATION",
                    isRead = false
                )
            }
            return out.distinctBy { it.id }
        }

        val rawTitle = stripUnreadCountSuffix(fallbackTitle.trim())
        val rawBody = fallbackBigText.trim().ifBlank { fallbackText.trim() }
        if (rawTitle.isEmpty() || rawBody.isEmpty()) return emptyList()
        if (ignoredSummaryRegex.matches(rawTitle) || ignoredSummaryRegex.matches(rawBody)) return emptyList()
        if (EmailNotificationClassifier.isSensitiveOtpText("$rawTitle $rawBody")) return emptyList()
        if (EmailNotificationClassifier.isHiddenPrivacyPlaceholder("$rawTitle $rawBody")) return emptyList()

        // Group fallback format: title="Office Team: Ram" or title="Office Team" & body="Ram: hello"
        val (chatTitle, sender, bodyText, inferredGroup) = when {
            rawTitle.contains(": ") -> {
                val idx = rawTitle.indexOf(": ")
                Quad(
                    rawTitle.substring(0, idx).trim(),
                    rawTitle.substring(idx + 2).trim(),
                    rawBody,
                    true
                )
            }
            isGroupConversation && rawBody.contains(": ") && rawBody.indexOf(": ") in 1..40 -> {
                val idx = rawBody.indexOf(": ")
                Quad(
                    rawTitle,
                    rawBody.substring(0, idx).trim(),
                    rawBody.substring(idx + 2).trim(),
                    true
                )
            }
            else -> Quad(rawTitle, rawTitle, rawBody, isGroupConversation)
        }

        if (bodyText.isBlank() || ignoredSummaryRegex.matches(bodyText)) return emptyList()
        if (isChatIgnored(chatTitle, sender, ignored)) return emptyList()

        return listOf(
            WhatsAppMessageItem(
                id = stableWhatsAppId(chatTitle, sender, bodyText, postTimeMillis),
                chatTitle = chatTitle.take(120),
                sender = sender.take(120),
                messageText = bodyText.take(1500),
                timestampMillis = postTimeMillis,
                isGroup = inferredGroup,
                source = "NOTIFICATION",
                isRead = false
            )
        )
    }

    /**
     * Parses a WhatsApp "Export Chat" `.txt` transcript into clean local [WhatsAppMessageItem] rows.
     */
    fun parseExportedChatText(
        rawText: String,
        defaultChatTitle: String = "Imported WhatsApp Chat",
        ignoredChatsRaw: String = "",
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxMessages: Int = 800
    ): List<WhatsAppMessageItem> {
        if (rawText.isBlank()) return emptyList()
        val ignored = parseIgnoredChats(ignoredChatsRaw)
        val cleanChatTitle = cleanExportFileNameToChatTitle(defaultChatTitle)
        val lines = rawText.replace("\r\n", "\n").replace("\r", "\n").split('\n')

        // Infer whether dates are day-first (DD/MM) or month-first (MM/DD) across the file
        var dayFirstVotes = 0
        var monthFirstVotes = 0
        for (line in lines.take(250)) {
            val m = exportLineRegex.matchEntire(line) ?: continue
            val a = m.groupValues[1].toIntOrNull() ?: continue
            val b = m.groupValues[2].toIntOrNull() ?: continue
            if (a > 12 && b in 1..12) dayFirstVotes++
            if (b > 12 && a in 1..12) monthFirstVotes++
        }
        val preferDayFirst = dayFirstVotes >= monthFirstVotes

        data class PendingEntry(
            val timestampMillis: Long,
            val sender: String,
            val body: StringBuilder
        )

        val entries = mutableListOf<PendingEntry>()
        for (line in lines) {
            val match = exportLineRegex.matchEntire(line)
            if (match != null) {
                val p1 = match.groupValues[1].toIntOrNull() ?: continue
                val p2 = match.groupValues[2].toIntOrNull() ?: continue
                val rawYear = match.groupValues[3].toIntOrNull() ?: continue
                val year = if (rawYear < 100) 2000 + rawYear else rawYear
                val rawHour = match.groupValues[4].toIntOrNull() ?: continue
                val minute = match.groupValues[5].toIntOrNull() ?: continue
                val second = match.groupValues[6].toIntOrNull() ?: 0
                val amPm = match.groupValues[7].trim().uppercase(Locale.US)
                val sender = match.groupValues[8].trim()
                val text = match.groupValues[9].trim()

                val (month, day) = when {
                    p1 > 12 -> p2 to p1
                    p2 > 12 -> p1 to p2
                    preferDayFirst -> p2 to p1
                    else -> p1 to p2
                }
                val hour24 = when (amPm) {
                    "AM" -> if (rawHour == 12) 0 else rawHour
                    "PM" -> if (rawHour == 12) 12 else rawHour + 12
                    else -> rawHour
                }.coerceIn(0, 23)

                val millis = runCatching {
                    LocalDateTime.of(
                        LocalDate.of(year, month.coerceIn(1, 12), day.coerceIn(1, 31)),
                        LocalTime.of(hour24, minute.coerceIn(0, 59), second.coerceIn(0, 59))
                    ).atZone(zoneId).toInstant().toEpochMilli()
                }.getOrElse { System.currentTimeMillis() }

                entries += PendingEntry(millis, sender, StringBuilder(text))
            } else if (entries.isNotEmpty() && line.isNotBlank()) {
                entries.last().body.append('\n').append(line.trimEnd())
            }
        }

        val distinctSenders = entries.map { it.sender.lowercase(Locale.US) }.distinct()
        val isGroup = distinctSenders.size > 2

        return entries.mapNotNull { e ->
            val msg = e.body.toString().trim()
            if (msg.isEmpty()) return@mapNotNull null
            if (systemExportNoiseRegex.containsMatchIn(msg) && msg.length < 90) return@mapNotNull null
            if (EmailNotificationClassifier.isSensitiveOtpText(msg)) return@mapNotNull null
            if (isChatIgnored(cleanChatTitle, e.sender, ignored)) return@mapNotNull null

            WhatsAppMessageItem(
                id = stableWhatsAppId(cleanChatTitle, e.sender, msg, e.timestampMillis),
                chatTitle = cleanChatTitle.take(120),
                sender = e.sender.take(120),
                messageText = msg.take(1500),
                timestampMillis = e.timestampMillis,
                isGroup = isGroup,
                source = "EXPORT_IMPORT",
                isRead = true
            )
        }.takeLast(maxMessages.coerceIn(1, 1500))
    }

    /**
     * Reads UTF-8 transcript text from either a plain `.txt` export or a WhatsApp `.zip` export.
     */
    fun readExportTextFromStream(input: InputStream, fileNameHint: String): Pair<String, String> {
        val lowerName = fileNameHint.lowercase(Locale.US)
        if (lowerName.endsWith(".zip")) {
            ZipInputStream(input).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                        val content = zis.bufferedReader(Charsets.UTF_8).readText()
                        return cleanExportFileNameToChatTitle(entry.name) to content
                    }
                }
            }
            throw IllegalArgumentException("No .txt chat transcript was found inside this .zip file.")
        }
        val text = input.bufferedReader(Charsets.UTF_8).readText()
        return cleanExportFileNameToChatTitle(fileNameHint) to text
    }

    internal fun cleanExportFileNameToChatTitle(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\')
            .removeSuffix(".txt")
            .removeSuffix(".zip")
            .replace(Regex("^WhatsApp\\s+Chat\\s+with\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^_chat$", RegexOption.IGNORE_CASE), "Imported WhatsApp Chat")
            .trim()
        return base.ifBlank { "Imported WhatsApp Chat" }
    }

    private fun stripUnreadCountSuffix(raw: String): String =
        raw.replace(Regex("\\s*\\(\\d+\\s+messages?\\)\\s*$", RegexOption.IGNORE_CASE), "").trim()

    internal fun stableWhatsAppId(
        chatTitle: String,
        sender: String,
        messageText: String,
        timestampMillis: Long
    ): String {
        val minuteBucket = timestampMillis / 60_000L
        val key = "${chatTitle.trim().lowercase(Locale.US)}|${sender.trim().lowercase(Locale.US)}|${messageText.trim()}|$minuteBucket"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "wa_$hex"
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: Boolean)
}

object WhatsAppNotificationEvents {
    private val _updates = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val updates: SharedFlow<Unit> = _updates.asSharedFlow()

    fun notifyUpdated() {
        _updates.tryEmit(Unit)
    }
}
