package com.personalsecretary.app.mail

import com.personalsecretary.app.data.EmailAlertItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.nio.charset.Charset
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class ImapTestReceipt(
    val host: String,
    val folder: String,
    val totalMessages: Int
)

data class ImapSyncBundle(
    val emails: List<EmailAlertItem>,
    val totalInMailbox: Int,
    val syncedLabel: String
)

/**
 * Pure-Kotlin read-only IMAPS (TLS-only, port 993 default) email reader for company / cPanel / Zoho /
 * Outlook / Gmail accounts. Uses strictly read-only `EXAMINE` and `BODY.PEEK` so server unread flags
 * are never altered, enforces TLS hostname verification, and strips OTP/2FA codes automatically.
 */
class ImapEmailSyncClient {

    suspend fun testConnection(
        rawHost: String,
        port: Int,
        username: String,
        password: String,
        folder: String = "INBOX"
    ): Result<ImapTestReceipt> = withContext(Dispatchers.IO) {
        runCatching {
            val host = validateHost(rawHost)
            val cleanPort = validatePort(port)
            val cleanUser = username.trim().also { require(it.isNotEmpty()) { "IMAP email/username is required." } }
            require(password.isNotEmpty()) { "IMAP password or app password is required." }
            val cleanFolder = folder.trim().ifBlank { "INBOX" }

            openTlsSession(host, cleanPort).use { session ->
                session.login(cleanUser, password)
                val exists = session.examine(cleanFolder)
                session.logout()
                ImapTestReceipt(host = host, folder = cleanFolder, totalMessages = exists)
            }
        }
    }

    suspend fun fetchRecentEmails(
        rawHost: String,
        port: Int,
        username: String,
        password: String,
        folder: String = "INBOX",
        maxMessages: Int = 35
    ): Result<ImapSyncBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val host = validateHost(rawHost)
            val cleanPort = validatePort(port)
            val cleanUser = username.trim().also { require(it.isNotEmpty()) { "IMAP email/username is required." } }
            require(password.isNotEmpty()) { "IMAP password or app password is required." }
            val cleanFolder = folder.trim().ifBlank { "INBOX" }
            val cap = maxMessages.coerceIn(1, 60)

            openTlsSession(host, cleanPort).use { session ->
                session.login(cleanUser, password)
                val total = session.examine(cleanFolder)
                if (total <= 0) {
                    session.logout()
                    val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                    return@runCatching ImapSyncBundle(emptyList(), 0, "IMAP ($ts)")
                }

                val startSeq = (total - cap + 1).coerceAtLeast(1)
                val rawItems = session.fetchRange(startSeq, total)
                session.logout()

                val parsed = rawItems.mapNotNull { item ->
                    buildEmailAlertFromImapFetch(
                        host = host,
                        uid = item.uid,
                        internalDate = item.internalDate,
                        rawHeaders = item.headers,
                        rawBodyPreview = item.bodyPreview
                    )
                }.sortedByDescending { it.receivedAtMillis }

                val ts = SimpleDateFormat("MMM d, hh:mm a", Locale.getDefault()).format(Date())
                ImapSyncBundle(
                    emails = parsed,
                    totalInMailbox = total,
                    syncedLabel = "IMAP ($ts)"
                )
            }
        }
    }

    private fun openTlsSession(host: String, port: Int): ImapTlsSession {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = factory.createSocket() as SSLSocket
        socket.connect(InetSocketAddress(host, port), 15_000)
        socket.soTimeout = 25_000
        val params = SSLParameters().apply {
            endpointIdentificationAlgorithm = "HTTPS"
            if (!host.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                serverNames = listOf(SNIHostName(host))
            }
        }
        socket.sslParameters = params
        socket.startHandshake()
        return ImapTlsSession(socket)
    }

    private data class RawImapFetchRecord(
        val uid: String,
        val internalDate: String,
        val headers: String,
        val bodyPreview: String
    )

    private class ImapTlsSession(private val socket: SSLSocket) : AutoCloseable {
        private val input = BufferedInputStream(socket.inputStream, 16 * 1024)
        private val output: OutputStream = socket.outputStream
        private var tagCounter = 0

        init {
            val greeting = readLineUtf8()
            if (!greeting.startsWith("* OK", ignoreCase = true) && !greeting.startsWith("* PREAUTH", ignoreCase = true)) {
                throw IllegalStateException("Unexpected IMAP greeting: ${greeting.take(100)}")
            }
        }

        private fun nextTag(): String = String.format(Locale.US, "A%03d", ++tagCounter)

        fun login(user: String, pass: String) {
            val tag = nextTag()
            val uBytes = user.toByteArray(Charsets.UTF_8)
            val pBytes = pass.toByteArray(Charsets.UTF_8)
            // Use IMAP literals so special characters (quotes, spaces, backslashes) in passwords never break parsing
            writeAscii("$tag LOGIN {${uBytes.size}}\r\n")
            val cont1 = readLineUtf8()
            if (!cont1.startsWith("+")) {
                // Fallback to quoted LOGIN if a minimalist server rejects literal login
                val qTag = nextTag()
                writeAscii("$qTag LOGIN ${imapQuoted(user)} ${imapQuoted(pass)}\r\n")
                val resp = readUntilTag(qTag)
                requireOk(resp.statusLine, "IMAP authentication failed. Check email/username and password (or App Password).")
                return
            }
            output.write(uBytes)
            writeAscii(" {${pBytes.size}}\r\n")
            val cont2 = readLineUtf8()
            if (!cont2.startsWith("+")) {
                throw IllegalStateException("IMAP server rejected password literal.")
            }
            output.write(pBytes)
            writeAscii("\r\n")
            val resp = readUntilTag(tag)
            requireOk(resp.statusLine, "IMAP authentication failed. Check email/username and password (or App Password).")
        }

        fun examine(folder: String): Int {
            val tag = nextTag()
            writeAscii("$tag EXAMINE ${imapQuoted(folder)}\r\n")
            val resp = readUntilTag(tag)
            requireOk(resp.statusLine, "Could not open IMAP folder '$folder' read-only.")
            var exists = 0
            val existsRegex = Regex("^\\*\\s+(\\d+)\\s+EXISTS\\b", RegexOption.IGNORE_CASE)
            for (line in resp.untaggedLines) {
                existsRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { exists = it }
            }
            return exists
        }

        fun fetchRange(startSeq: Int, endSeq: Int): List<RawImapFetchRecord> {
            val tag = nextTag()
            writeAscii(
                "$tag FETCH $startSeq:$endSeq (UID INTERNALDATE BODY.PEEK[HEADER.FIELDS (FROM SUBJECT DATE CONTENT-TYPE CONTENT-TRANSFER-ENCODING)] BODY.PEEK[TEXT]<0.4096>)\r\n"
            )
            val records = mutableListOf<RawImapFetchRecord>()
            val uidRegex = Regex("\\bUID\\s+(\\d+)", RegexOption.IGNORE_CASE)
            val internalDateRegex = Regex("\\bINTERNALDATE\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            val literalSizeRegex = Regex("\\{(\\d+)\\}$")

            while (true) {
                val line = readLineUtf8()
                if (line.startsWith("$tag ")) {
                    requireOk(line, "IMAP FETCH failed.")
                    break
                }
                if (!line.startsWith("* ")) continue
                if (!line.contains("FETCH", ignoreCase = true)) continue

                var uid = ""
                var internalDate = ""
                var headers = ""
                var bodyPreview = ""

                var currentLine = line
                while (true) {
                    uidRegex.find(currentLine)?.groupValues?.getOrNull(1)?.let { uid = it }
                    internalDateRegex.find(currentLine)?.groupValues?.getOrNull(1)?.let { internalDate = it }

                    val litMatch = literalSizeRegex.find(currentLine.trimEnd())
                    if (litMatch != null) {
                        val litSize = (litMatch.groupValues[1].toIntOrNull() ?: 0).coerceIn(0, 65_536)
                        val litBytes = readExactBytes(litSize)
                        val litText = String(litBytes, Charsets.UTF_8)
                        when {
                            currentLine.contains("HEADER.FIELDS", ignoreCase = true) -> headers = litText
                            currentLine.contains("BODY[TEXT]", ignoreCase = true) -> bodyPreview = litText
                        }
                        currentLine = readLineUtf8()
                    } else {
                        break
                    }
                }
                if (headers.isNotBlank() || bodyPreview.isNotBlank()) {
                    records += RawImapFetchRecord(
                        uid = uid.ifBlank { "${records.size}" },
                        internalDate = internalDate,
                        headers = headers,
                        bodyPreview = bodyPreview
                    )
                }
            }
            return records
        }

        fun logout() {
            runCatching {
                val tag = nextTag()
                writeAscii("$tag LOGOUT\r\n")
                readUntilTag(tag)
            }
        }

        private data class TaggedResult(val untaggedLines: List<String>, val statusLine: String)

        private fun readUntilTag(tag: String): TaggedResult {
            val lines = mutableListOf<String>()
            while (true) {
                val line = readLineUtf8()
                if (line.startsWith("$tag ")) {
                    return TaggedResult(lines, line)
                }
                lines += line
            }
        }

        private fun requireOk(statusLine: String, failureMessage: String) {
            val parts = statusLine.split(" ", limit = 3)
            val verdict = parts.getOrNull(1).orEmpty()
            if (!verdict.equals("OK", ignoreCase = true)) {
                throw IllegalStateException(failureMessage)
            }
        }

        private fun writeAscii(cmd: String) {
            output.write(cmd.toByteArray(Charsets.UTF_8))
            output.flush()
        }

        private fun readLineUtf8(): String {
            val buf = ByteArrayOutputStream(128)
            var prev = -1
            while (true) {
                val b = input.read()
                if (b == -1) {
                    if (buf.size() == 0) throw IllegalStateException("IMAP server closed connection unexpectedly.")
                    break
                }
                if (b == '\n'.code) {
                    break
                }
                if (prev == '\r'.code) {
                    buf.write(prev)
                }
                if (b != '\r'.code) {
                    buf.write(b)
                }
                prev = b
            }
            return buf.toString(Charsets.UTF_8.name())
        }

        private fun readExactBytes(count: Int): ByteArray {
            val out = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(out, offset, count - offset)
                if (read <= 0) throw IllegalStateException("Unexpected EOF while reading IMAP literal.")
                offset += read
            }
            return out
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }

    companion object {
        private val hostRegex = Regex("^[A-Za-z0-9.-]{3,253}$")
        private val rfc2047Regex = Regex("""=\?([^?]+)\?([bBqQ])\?([^?]*)\?=""")
        private val htmlTagRegex = Regex("""<[^>]+>""")
        private val styleOrScriptRegex = Regex("""<(?:style|script)[^>]*>[\s\S]*?</(?:style|script)>""", RegexOption.IGNORE_CASE)

        fun validateHost(rawHost: String): String {
            val clean = rawHost.trim()
                .removePrefix("imaps://")
                .removePrefix("imap://")
                .substringBefore('/')
                .substringBefore(':')
            require(hostRegex.matches(clean) && clean.contains('.')) {
                "Enter a valid IMAP server hostname (e.g. mail.company.com or imap.zoho.com)."
            }
            return clean
        }

        fun validatePort(port: Int): Int {
            require(port in 1..65535 && port != 143) {
                "Use a TLS IMAPS port (default 993). Plaintext port 143 is blocked for security."
            }
            return port
        }

        private fun imapQuoted(raw: String): String {
            val escaped = raw.replace("\\", "\\\\").replace("\"", "\\\"")
            return "\"$escaped\""
        }

        internal fun decodeRfc2047Header(raw: String): String {
            if (raw.isBlank()) return ""
            // Unfold RFC 5322 folded header lines first
            val unfolded = raw.replace(Regex("\\r?\\n[ \\t]+"), " ").trim()
            // Collapse whitespace strictly between consecutive encoded words per RFC 2047
            val joined = unfolded.replace(Regex("\\?=\\s+=\\?"), "?==?")
            return rfc2047Regex.replace(joined) { m ->
                val charsetName = m.groupValues[1].trim()
                val encoding = m.groupValues[2].uppercase(Locale.US)
                val payload = m.groupValues[3]
                val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
                runCatching {
                    when (encoding) {
                        "B" -> String(Base64.getDecoder().decode(payload), charset)
                        "Q" -> decodeQuotedPrintable(payload.replace('_', ' '), charset)
                        else -> m.value
                    }
                }.getOrDefault(m.value)
            }.trim()
        }

        internal fun decodeQuotedPrintable(raw: String, charset: Charset = Charsets.UTF_8): String {
            val cleaned = raw.replace("=\r\n", "").replace("=\n", "")
            val out = ByteArrayOutputStream(cleaned.length)
            var i = 0
            while (i < cleaned.length) {
                val ch = cleaned[i]
                if (ch == '=' && i + 2 < cleaned.length) {
                    val hex = cleaned.substring(i + 1, i + 3)
                    val byteVal = hex.toIntOrNull(16)
                    if (byteVal != null) {
                        out.write(byteVal)
                        i += 3
                        continue
                    }
                }
                out.write(ch.code and 0xFF)
                i++
            }
            return String(out.toByteArray(), charset)
        }

        private val charsetParamRegex = Regex("""charset\s*=\s*"?([A-Za-z0-9._-]+)"?""", RegexOption.IGNORE_CASE)
        private val partEncodingRegex = Regex("""Content-Transfer-Encoding\s*:\s*([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

        internal fun extractReadableBodySnippet(
            rawBody: String,
            topLevelTransferEncoding: String = "",
            topLevelContentType: String = "",
            maxChars: Int = 520
        ): String {
            if (rawBody.isBlank()) return ""
            var text = rawBody
            var effectiveEncoding = topLevelTransferEncoding.trim().lowercase(Locale.US)
            var effectiveCharset = extractCharset(topLevelContentType)

            // If multipart MIME preview, isolate first text/plain section (or fallback to text/html)
            val partStartIdx = text.indexOf("Content-Type: text/plain", ignoreCase = true)
                .takeIf { it >= 0 }
                ?: text.indexOf("Content-Type: text/html", ignoreCase = true)

            if (partStartIdx >= 0) {
                val sepIdx = text.indexOf("\r\n\r\n", partStartIdx).takeIf { it >= 0 }
                    ?: text.indexOf("\n\n", partStartIdx).takeIf { it >= 0 }
                if (sepIdx != null) {
                    val partHeaderBlock = text.substring(partStartIdx, sepIdx)
                    partEncodingRegex.find(partHeaderBlock)?.groupValues?.getOrNull(1)?.let {
                        effectiveEncoding = it.trim().lowercase(Locale.US)
                    }
                    extractCharsetOrNull(partHeaderBlock)?.let { effectiveCharset = it }

                    val bodyStart = if (text.startsWith("\r\n\r\n", sepIdx)) sepIdx + 4 else sepIdx + 2
                    text = text.substring(bodyStart).trimStart()
                    val nextBoundary = text.indexOf("\n--")
                    if (nextBoundary > 12) text = text.substring(0, nextBoundary)
                }
            }

            if (effectiveEncoding == "base64" || looksLikeRawBase64Body(text)) {
                decodeMimeBase64Prefix(text, effectiveCharset)?.let { decoded ->
                    text = decoded
                }
            } else if (effectiveEncoding == "quoted-printable" ||
                text.contains("=3D", ignoreCase = true) ||
                text.contains("=\r\n") ||
                text.contains("=\n")
            ) {
                text = decodeQuotedPrintable(text, effectiveCharset)
            }

            if (text.contains("<html", ignoreCase = true) ||
                text.contains("<div", ignoreCase = true) ||
                text.contains("<p", ignoreCase = true) ||
                text.contains("<br", ignoreCase = true) ||
                text.contains("<table", ignoreCase = true)
            ) {
                text = styleOrScriptRegex.replace(text, " ")
                text = htmlTagRegex.replace(text, " ")
            }
            return text
                .replace("&nbsp;", " ", ignoreCase = true)
                .replace("&amp;", "&", ignoreCase = true)
                .replace("&lt;", "<", ignoreCase = true)
                .replace("&gt;", ">", ignoreCase = true)
                .replace("&quot;", "\"", ignoreCase = true)
                .replace("&#39;", "'", ignoreCase = true)
                .replace("&apos;", "'", ignoreCase = true)
                .replace(Regex("--[A-Za-z0-9_=.-]{8,}"), " ")
                .replace(Regex("Content-(?:Type|Transfer-Encoding|Disposition):[^\\r\\n]+", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(maxChars)
        }

        private fun extractCharset(headerValue: String): Charset =
            extractCharsetOrNull(headerValue) ?: Charsets.UTF_8

        private fun extractCharsetOrNull(headerBlock: String): Charset? {
            val name = charsetParamRegex.find(headerBlock)?.groupValues?.getOrNull(1)?.trim() ?: return null
            return runCatching { Charset.forName(name) }.getOrNull()
        }

        private fun looksLikeRawBase64Body(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.length < 48) return false
            // Normal English sentences have short space-separated words; wrapped Base64 lines have 60-76 char tokens
            val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(8)
            if (lines.isEmpty()) return false
            val base64LineRegex = Regex("^[A-Za-z0-9+/=]{16,}$")
            val matchingLines = lines.count { base64LineRegex.matches(it) }
            if (matchingLines >= 2 && matchingLines >= lines.size - 1) return true
            // Single long token with no spaces or space-wrapped Base64 chunks
            val compact = trimmed.replace(Regex("\\s+"), "")
            return compact.length >= 48 &&
                !trimmed.contains(". ") &&
                compact.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }
        }

        internal fun decodeMimeBase64Prefix(raw: String, charset: Charset = Charsets.UTF_8): String? {
            // Strip whitespace and stop at any MIME boundary marker if present
            val beforeBoundary = raw.substringBefore("\n--").substringBefore("\r\n--")
            val compact = beforeBoundary.filter {
                it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '='
            }
            if (compact.length < 8) return null
            // Truncated <0.4096> previews may stop mid-4-byte block; trim safely to a multiple of 4
            val alignedLen = (compact.length / 4) * 4
            if (alignedLen < 8) return null
            val slice = compact.substring(0, alignedLen)
            val decodedBytes = runCatching { Base64.getDecoder().decode(slice) }.getOrNull() ?: return null
            if (decodedBytes.isEmpty()) return null
            val decoded = String(decodedBytes, charset)
            // Guard against decoding binary attachments into garbled text
            val printableCount = decoded.count { ch ->
                ch == '\n' || ch == '\r' || ch == '\t' || (ch.code in 32..126) || ch.code >= 160
            }
            val ratio = printableCount.toDouble() / decoded.length.toDouble()
            return if (ratio >= 0.82) decoded else null
        }

        internal fun parseEmailHeaders(rawHeaders: String): Map<String, String> {
            val unfolded = rawHeaders.replace(Regex("\\r?\\n[ \\t]+"), " ")
            val map = linkedMapOf<String, String>()
            for (line in unfolded.split(Regex("\\r?\\n"))) {
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val key = line.substring(0, colon).trim().lowercase(Locale.US)
                val value = decodeRfc2047Header(line.substring(colon + 1).trim())
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    map[key] = value
                }
            }
            return map
        }

        internal fun parseEmailTimestampMillis(internalDate: String, headerDate: String?): Long {
            val candidates = listOfNotNull(
                headerDate?.trim()?.takeIf { it.isNotEmpty() },
                internalDate.trim().takeIf { it.isNotEmpty() }
            )
            for (raw in candidates) {
                runCatching {
                    return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }
                val cleaned = raw.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
                val patterns = listOf(
                    "d-MMM-yyyy HH:mm:ss Z",
                    "dd-MMM-yyyy HH:mm:ss Z",
                    "EEE, d MMM yyyy HH:mm:ss Z",
                    "d MMM yyyy HH:mm:ss Z"
                )
                for (pat in patterns) {
                    runCatching {
                        val fmt = DateTimeFormatter.ofPattern(pat, Locale.US)
                        return ZonedDateTime.parse(cleaned, fmt).toInstant().toEpochMilli()
                    }
                }
            }
            return System.currentTimeMillis()
        }

        internal fun buildEmailAlertFromImapFetch(
            host: String,
            uid: String,
            internalDate: String,
            rawHeaders: String,
            rawBodyPreview: String
        ): EmailAlertItem? {
            val headers = parseEmailHeaders(rawHeaders)
            val from = headers["from"].orEmpty().ifBlank { host }
            val subject = headers["subject"].orEmpty().ifBlank { "(No Subject)" }
            val snippet = extractReadableBodySnippet(
                rawBody = rawBodyPreview,
                topLevelTransferEncoding = headers["content-transfer-encoding"].orEmpty(),
                topLevelContentType = headers["content-type"].orEmpty()
            )
            val combined = "$from $subject $snippet"
            // Enforce identical OTP/2FA privacy filter on IMAP messages
            if (EmailNotificationClassifier.isSensitiveOtpText(combined)) return null

            val lower = combined.lowercase(Locale.US)
            val tag = EmailNotificationClassifier.classifyEmailTag(lower)
            val isUrgent = EmailNotificationClassifier.detectEmailUrgency(lower, tag)
            val ts = parseEmailTimestampMillis(internalDate, headers["date"])

            val digest = MessageDigest.getInstance("SHA-256")
                .digest("imap|$host|$uid|$subject".toByteArray(Charsets.UTF_8))
                .take(10)
                .joinToString("") { "%02x".format(it) }

            return EmailAlertItem(
                id = "imap_$digest",
                packageName = "imap:$host",
                appLabel = "IMAP Mail",
                sender = from.take(120),
                subject = subject.take(200),
                snippet = snippet.take(480),
                receivedAtMillis = ts,
                tag = tag,
                isUrgent = isUrgent,
                isRead = false
            )
        }
    }
}
