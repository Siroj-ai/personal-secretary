package com.personalsecretary.app

import com.personalsecretary.app.ai.AdvisorActionDelegate
import com.personalsecretary.app.ai.AdvisorToolBox
import com.personalsecretary.app.ai.ReadOnlySqlGuard
import com.personalsecretary.app.ai.SqlValidationResult
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.EmailAlertTag
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.FinancialHygieneReport
import com.personalsecretary.app.data.SecretaryDatabase
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SsfSummary
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.mail.EmailNotificationClassifier
import com.personalsecretary.app.mail.ImapEmailSyncClient
import com.personalsecretary.app.mail.RawMessagingLine
import com.personalsecretary.app.mail.WhatsAppMessageParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WhatsAppAndImapTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val today = LocalDate.of(2026, 12, 22)

    @Test
    fun whatsAppNotificationParserExtractsGroupAndDirectAndFiltersOtpsAndIgnoredChats() {
        assertTrue(WhatsAppMessageParser.isWhatsAppPackage("com.whatsapp"))
        assertTrue(WhatsAppMessageParser.isWhatsAppPackage("com.whatsapp.w4b"))
        assertFalse(WhatsAppMessageParser.isWhatsAppPackage("com.google.android.gm"))

        val styleLines = listOf(
            RawMessagingLine("Ram Sharma", "Please finalize the client invoice by 4 PM", 1_766_390_000_000L),
            RawMessagingLine("Bank Bot", "Your OTP verification code is 482910", 1_766_390_060_000L),
            RawMessagingLine("Sita", "5 new messages", 1_766_390_120_000L),
            RawMessagingLine("Sita", "Approved the updated BOQ sheet", 1_766_390_180_000L)
        )
        val parsed = WhatsAppMessageParser.parseNotificationMessages(
            conversationTitle = "Office Operations (3 messages)",
            fallbackTitle = "Office Operations",
            fallbackText = "",
            fallbackBigText = "",
            styleMessages = styleLines,
            isGroupConversation = true,
            postTimeMillis = 1_766_390_180_000L,
            ignoredChatsRaw = "Family Memes, Promo"
        )
        assertEquals(2, parsed.size)
        assertEquals("Office Operations", parsed[0].chatTitle)
        assertEquals("Ram Sharma", parsed[0].sender)
        assertTrue(parsed[0].isGroup)
        assertEquals("Approved the updated BOQ sheet", parsed[1].messageText)

        // Ignored chat must produce empty list
        val ignoredRes = WhatsAppMessageParser.parseNotificationMessages(
            conversationTitle = "Family Memes",
            fallbackTitle = "Family Memes",
            fallbackText = "Good morning!",
            fallbackBigText = "",
            styleMessages = emptyList(),
            isGroupConversation = true,
            postTimeMillis = 1_766_390_200_000L,
            ignoredChatsRaw = "Family Memes"
        )
        assertTrue(ignoredRes.isEmpty())
    }

    @Test
    fun whatsAppExportParserSupportsAndroidIosMultiLineAndZipImports() {
        val sampleExport = """
            22/12/2026, 2:15${'\u202F'}pm - Messages and calls are end-to-end encrypted.
            22/12/2026, 2:16${'\u202F'}pm - Ram Sharma: Can we send the revised proposal today?
            It needs the 40% margin breakdown too.
            22/12/2026, 2:18${'\u202F'}pm - Siroj: Yes, updating the Google Sheet right now.
            22/12/2026, 2:19${'\u202F'}pm - Ram Sharma: <Media omitted>
            22/12/2026, 2:20${'\u202F'}pm - Ram Sharma: Your login code is 992811
            [22/12/26, 14:25:10] Priya: Client confirmed meeting for tomorrow 10 AM.
        """.trimIndent()

        // Pack into an in-memory .zip just like Android WhatsApp "Export chat"
        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("WhatsApp Chat with Office Delivery.txt"))
                zos.write(sampleExport.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val (chatTitle, extractedText) = WhatsAppMessageParser.readExportTextFromStream(
            ByteArrayInputStream(zipBytes),
            "WhatsApp Chat with Office Delivery.zip"
        )
        assertEquals("Office Delivery", chatTitle)

        val msgs = WhatsAppMessageParser.parseExportedChatText(
            rawText = extractedText,
            defaultChatTitle = chatTitle,
            zoneId = ZoneId.of("Asia/Kathmandu")
        )
        assertEquals(3, msgs.size)
        assertTrue(msgs[0].isGroup) // 3 distinct senders
        assertTrue(msgs[0].messageText.contains("40% margin breakdown"))
        assertEquals("Siroj", msgs[1].sender)
        assertEquals("Priya", msgs[2].sender)
        assertTrue(msgs.all { it.source == "EXPORT_IMPORT" })
        // OTP & <Media omitted> & encryption notice must all be excluded
        assertTrue(msgs.none { it.messageText.contains("992811") || it.messageText.contains("Media omitted") })
    }

    @Test
    fun imapClientEnforcesTlsPortDecodesRfc2047AndCleansHtmlAndFiltersOtps() {
        assertEquals("mail.company.com", ImapEmailSyncClient.validateHost("imaps://mail.company.com:993"))
        assertEquals(993, ImapEmailSyncClient.validatePort(993))

        var rejectedPlaintext = false
        try {
            ImapEmailSyncClient.validatePort(143)
        } catch (_: IllegalArgumentException) {
            rejectedPlaintext = true
        }
        assertTrue("Plaintext IMAP port 143 must be blocked", rejectedPlaintext)

        val rawHeaders = """
            From: =?UTF-8?B?UmFtIFNoYXJtYQ==?= <ram@company.com>
            Subject: =?UTF-8?Q?Urgent:_Invoice_Approval_Due?=
            Date: Tue, 22 Dec 2026 10:15:00 +0545
        """.trimIndent()
        val rawBody = """
            <html><body><style>.x{color:red}</style><p>Hello Siroj,</p><p>Please approve Invoice #408 before 5 PM today &amp; send confirmation.</p></body></html>
        """.trimIndent()

        val email = ImapEmailSyncClient.buildEmailAlertFromImapFetch(
            host = "mail.company.com",
            uid = "1042",
            internalDate = "22-Dec-2026 10:15:00 +0545",
            rawHeaders = rawHeaders,
            rawBodyPreview = rawBody
        )
        assertNotNull(email)
        assertEquals("Ram Sharma <ram@company.com>", email!!.sender)
        assertEquals("Urgent: Invoice Approval Due", email.subject)
        assertEquals(EmailAlertTag.BILL_FINANCE, email.tag)
        assertTrue(email.isUrgent)
        assertTrue(email.snippet.contains("approve Invoice #408"))
        assertTrue(email.snippet.contains("& send confirmation"))
        assertFalse(email.snippet.contains("<p>"))

        // OTP email must be dropped for privacy
        val otpEmail = ImapEmailSyncClient.buildEmailAlertFromImapFetch(
            host = "mail.company.com",
            uid = "1043",
            internalDate = "22-Dec-2026 10:20:00 +0545",
            rawHeaders = "From: security@bank.com\r\nSubject: Your OTP Verification Code\r\n",
            rawBodyPreview = "Your one-time password is 123456"
        )
        assertNull(otpEmail)
    }

    @Test
    fun imapClientDecodesBase64MimeAndTruncatedBase64AndClassifierSkipsMaskedPlaceholders() {
        // 1. Multipart MIME email with Content-Transfer-Encoding: base64
        val samplePlain = "Dear Alex,\r\n\r\nThank you for your email. We are reviewing the revised proposal and will reply shortly."
        val sampleB64 = java.util.Base64.getEncoder().encodeToString(samplePlain.toByteArray(Charsets.UTF_8))
        val b64Multipart = """
            --boundary123
            Content-Type: text/plain; charset="utf-8"
            Content-Transfer-Encoding: base64

            $sampleB64
            --boundary123--
        """.trimIndent()
        val parsedMulti = ImapEmailSyncClient.buildEmailAlertFromImapFetch(
            host = "mail.example.com",
            uid = "2001",
            internalDate = "23-Dec-2026 11:37:00 +0545",
            rawHeaders = "From: Partner Desk <partner@example.com>\r\nSubject: Re: Project Proposal Review\r\n",
            rawBodyPreview = b64Multipart
        )
        assertNotNull(parsedMulti)
        assertTrue(parsedMulti!!.snippet.contains("Dear Alex"))
        assertTrue(parsedMulti.snippet.contains("reviewing the revised proposal"))
        assertFalse(parsedMulti.snippet.contains(sampleB64.take(12)))

        // 2. Top-level Content-Transfer-Encoding: base64 truncated mid-block by BODY.PEEK<0.4096>
        val fullB64 = java.util.Base64.getEncoder().encodeToString(
            "Hello Alex, please find attached the revised Q4 project costing sheet for review.".toByteArray(Charsets.UTF_8)
        )
        val truncatedB64 = fullB64.dropLast(2) // Simulate mid-chunk byte truncation
        val parsedTop = ImapEmailSyncClient.buildEmailAlertFromImapFetch(
            host = "mail.example.com",
            uid = "2002",
            internalDate = "23-Dec-2026 12:05:00 +0545",
            rawHeaders = "From: Ops Team <ops@example.com>\r\nSubject: Costing Sheet\r\nContent-Transfer-Encoding: base64\r\nContent-Type: text/plain; charset=UTF-8\r\n",
            rawBodyPreview = truncatedB64
        )
        assertNotNull(parsedTop)
        assertTrue(parsedTop!!.snippet.contains("revised Q4 project costing sheet"))

        // 3. Raw wrapped base64 without explicit header must also decode cleanly
        val wrappedB64 = sampleB64.chunked(64).joinToString("\n")
        val heuristic = ImapEmailSyncClient.extractReadableBodySnippet(wrappedB64)
        assertTrue(heuristic.contains("Dear Alex"))
        assertTrue(heuristic.contains("Thank you for your email"))

        // 4. Android / ColorOS masked Outlook lockscreen placeholder must be dropped
        val masked = EmailNotificationClassifier.parseEmailNotification(
            packageName = "com.microsoft.office.outlook",
            title = "Outlook",
            text = "Sensitive notification content hidden",
            bigText = "",
            subText = "",
            postTimeMillis = 1_766_400_000_000L
        )
        assertNull(masked)
    }

    @Test
    fun advisorToolBoxEnforcesCloudPrivacyControlsAndAllowsLocalAccess() {
        assertTrue(
            ReadOnlySqlGuard.validate("SELECT chat_title, sender, message_text FROM whatsapp_messages ORDER BY timestamp_millis DESC LIMIT 10")
                is SqlValidationResult.Allowed
        )

        val waMessages = listOf(
            WhatsAppMessageItem(
                id = "wa1",
                chatTitle = "Client Alpha",
                sender = "Client Alpha",
                messageText = "Please share updated margin sheet by tomorrow",
                timestampMillis = 1_766_390_000_000L,
                isGroup = false,
                isRead = false
            )
        )
        val emails = listOf(
            EmailAlertItem(
                id = "e1",
                packageName = "imap:mail.company.com",
                appLabel = "IMAP Mail",
                sender = "finance@company.com",
                subject = "Q4 Invoice Due",
                snippet = "Please process payment.",
                receivedAtMillis = 1_766_390_000_000L,
                tag = EmailAlertTag.BILL_FINANCE,
                isUrgent = true,
                isRead = false
            )
        )

        val restrictedProfile = SecretaryProfile(
            allowCloudReadEmail = false,
            allowCloudReadWhatsApp = false
        )
        val snapshot = ExecutiveAnalyticsEngine.computeSnapshot(
            transactions = emptyList(),
            ssf = SsfSummary(),
            earnings = emptyList(),
            hygiene = FinancialHygieneReport(),
            steps = emptyList(),
            hourlyStepsByDate = emptyMap(),
            profile = restrictedProfile,
            today = today,
            emailAlerts = emails,
            whatsappMessages = waMessages
        )
        val dummyDelegate = object : AdvisorActionDelegate {
            override fun runReadOnlySql(sql: String, maxRows: Int) =
                Result.success(SecretaryDatabase.SqlQueryTable(listOf("ok"), listOf(listOf("1")), false))
            override fun createTaskReminder(title: String, dueDateTime: String?, priority: String, category: String, notes: String, recurrence: String) = Result.success("ok")
            override fun completeTask(titleOrId: String) = Result.success("ok")
            override fun logTransaction(description: String, amount: Double, isDebit: Boolean, category: String, syncToGoogleSheet: Boolean) = Result.success("ok")
            override fun logManualSteps(steps: Long) = Result.success("ok")
            override fun saveExecutiveNote(note: String, replaceAll: Boolean) = Result.success("ok")
            override fun syncDayBookNow() = Result.success("ok")
        }

        // Cloud request with privacy toggles OFF must block WhatsApp, Email, and SQL on those tables
        val cloudToolBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = restrictedProfile,
            transactions = emptyList(),
            today = today,
            actionDelegate = dummyDelegate,
            whatsappMessages = waMessages,
            isCloudRequest = true
        )
        val cloudWa = json.parseToJsonElement(
            cloudToolBox.executeTool(AdvisorToolBox.TOOL_SEARCH_WHATSAPP_CHATS, """{"query":"margin"}""")
        ).jsonObject
        assertTrue(cloudWa["privacy_blocked"]?.jsonPrimitive?.boolean == true)

        val cloudEmail = json.parseToJsonElement(
            cloudToolBox.executeTool(AdvisorToolBox.TOOL_GET_HEALTH_AND_SCHEDULE, """{"include_emails":true}""")
        ).jsonObject
        assertTrue(cloudEmail["emails_privacy_blocked"]?.jsonPrimitive?.boolean == true)

        val cloudSqlWa = json.parseToJsonElement(
            cloudToolBox.executeTool(AdvisorToolBox.TOOL_RUN_SQL_QUERY, """{"sql":"SELECT * FROM whatsapp_messages"}""")
        ).jsonObject
        assertTrue(cloudSqlWa["privacy_blocked"]?.jsonPrimitive?.boolean == true)

        // Local on-device request must still be allowed even when Cloud sharing is OFF
        val localToolBox = AdvisorToolBox(
            snapshot = snapshot,
            profile = restrictedProfile,
            transactions = emptyList(),
            today = today,
            actionDelegate = dummyDelegate,
            whatsappMessages = waMessages,
            isCloudRequest = false
        )
        val localWa = json.parseToJsonElement(
            localToolBox.executeTool(AdvisorToolBox.TOOL_SEARCH_WHATSAPP_CHATS, """{"query":"margin"}""")
        ).jsonObject
        assertEquals(1, localWa["matched_count"]?.jsonPrimitive?.int)
        assertEquals("Client Alpha", localWa["messages"]?.jsonArray?.get(0)?.jsonObject?.get("chat")?.jsonPrimitive?.content)
    }
}
