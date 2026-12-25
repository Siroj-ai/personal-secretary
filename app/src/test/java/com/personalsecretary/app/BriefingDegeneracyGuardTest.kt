package com.personalsecretary.app

import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.mail.EmailNotificationClassifier
import com.personalsecretary.app.mail.RawMessagingLine
import com.personalsecretary.app.mail.WhatsAppMessageParser
import com.personalsecretary.app.voice.SpeechTextFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BriefingDegeneracyGuardTest {

    @Test
    fun detectsRunawayZeroAndPhraseRepetitionLoopsWhileSparingLegitText() {
        val runawayZeros = "• Review the 300000000000000000000000000000000000000000000000000"
        assertTrue(ExecutiveAnalyticsEngine.isDegenerateLlmOutput(runawayZeros))

        val midStreamZeros = "• Review the 300000000"
        assertTrue(ExecutiveAnalyticsEngine.isDegenerateLlmOutput(midStreamZeros))

        val repeatedWords = "Review the review the review the review the review the report."
        assertTrue(ExecutiveAnalyticsEngine.isDegenerateLlmOutput(repeatedWords))

        val repeatedChunk = "Status 01010101010101"
        assertTrue(ExecutiveAnalyticsEngine.isDegenerateLlmOutput(repeatedChunk))

        val healthyWithRefIdAndDivider = """
            Executive Summary
            ----------------
            Liquid balance is Rs. 1,250,000.00. Verified transfer reference 9876543210123 posted cleanly.
        """.trimIndent()
        assertFalse(
            ExecutiveAnalyticsEngine.isDegenerateLlmOutput(
                text = healthyWithRefIdAndDivider,
                referenceText = "TXN ref 9876543210123 amount Rs. 1,250,000.00"
            )
        )
    }

    @Test
    fun stripsDegenerateTailDuringStreaming() {
        val streaming = "4. Top Actions\n• Review the 3000000000000000000000000"
        assertEquals(
            "4. Top Actions\n• Review the",
            ExecutiveAnalyticsEngine.stripDegenerateTail(streaming)
        )
    }

    @Test
    fun auditFlagsDegenerateLoopAndImpossibleDailyStepAverageAsIntegrityFailure() {
        val refDossier = """
            • Today: 6420 / 8000 steps
            • 7-Day Average: 9916 steps/day | Weekly Total: 69412 | Streak: 1d
        """.trimIndent()

        val hallucinatedStepsBriefing = "• Trend: 7-Day Average is 999916 steps/day; Goal Streak is 1 day."
        val stepAudit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
            raw = hallucinatedStepsBriefing,
            referenceText = refDossier,
            strictReferenceGrounding = true,
            hasVerifiedHeaderAbove = false
        )
        assertTrue(stepAudit.hasImpossibleStepCount)
        assertTrue(stepAudit.hasIntegrityFailure)

        val loopBriefing = "4. Top 2 Concrete Actions\n• Review the 300000000000000000000000000000"
        val loopAudit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
            raw = loopBriefing,
            referenceText = refDossier,
            strictReferenceGrounding = true,
            hasVerifiedHeaderAbove = false
        )
        assertTrue(loopAudit.hasDegenerateRepetition)
        assertTrue(loopAudit.hasIntegrityFailure)
        assertFalse(loopAudit.sanitizedText.contains("00000000"))

        val validBriefing = """
            • Trend: 7-Day Average is 9,916 steps/day; Goal Streak is 1 day.
            • Weekly Total: 112,000 steps across 7 active days.
        """.trimIndent()
        val okAudit = ExecutiveAnalyticsEngine.auditAndSanitizeGemmaOutput(
            raw = validBriefing,
            referenceText = refDossier,
            strictReferenceGrounding = true,
            hasVerifiedHeaderAbove = false
        )
        assertFalse(okAudit.hasImpossibleStepCount)
        assertFalse(okAudit.hasDegenerateRepetition)
        assertFalse(okAudit.hasIntegrityFailure)
    }

    @Test
    fun blocksLockScreenPrivacyPlaceholdersAcrossEmailAndWhatsApp() {
        assertNull(
            EmailNotificationClassifier.parseEmailNotification(
                packageName = "com.microsoft.office.outlook",
                title = "Outlook",
                text = "Unread alert",
                bigText = "Outlook\nSensitive notification content hidden",
                subText = "",
                postTimeMillis = 1_770_000_000_000L
            )
        )
        assertNull(
            EmailNotificationClassifier.parseEmailNotification(
                packageName = "com.microsoft.office.outlook",
                title = "Work Inbox",
                text = "Review: Sensitive notification content hidden",
                bigText = "",
                subText = "",
                postTimeMillis = 1_770_000_000_000L
            )
        )
        assertNull(
            EmailNotificationClassifier.parseEmailNotification(
                packageName = "com.google.android.gm",
                title = "Sender",
                text = "Subject line",
                bigText = "",
                subText = "Contents hidden",
                postTimeMillis = 1_770_000_000_000L
            )
        )

        val waMaskedStyle = WhatsAppMessageParser.parseNotificationMessages(
            conversationTitle = "Office Team",
            fallbackTitle = "Office Team",
            fallbackText = "",
            fallbackBigText = "",
            styleMessages = listOf(
                RawMessagingLine(
                    sender = "Teammate",
                    text = "Sensitive notification content hidden",
                    timestampMillis = 1_770_000_000_000L
                )
            ),
            isGroupConversation = true,
            postTimeMillis = 1_770_000_000_000L
        )
        assertTrue(waMaskedStyle.isEmpty())

        val waMaskedFallback = WhatsAppMessageParser.parseNotificationMessages(
            conversationTitle = "",
            fallbackTitle = "WhatsApp",
            fallbackText = "Contents hidden",
            fallbackBigText = "",
            styleMessages = emptyList(),
            isGroupConversation = false,
            postTimeMillis = 1_770_000_000_000L
        )
        assertTrue(waMaskedFallback.isEmpty())
    }

    @Test
    fun speechFormatterStripsRunawayDigitLoopsSafely() {
        val raw = "Top actions. Review the 300000000000000000000000000000000000000000000 and check your tasks."
        val spoken = SpeechTextFormatter.formatForSpeech(raw, today = LocalDate.of(2026, 12, 25))
        assertFalse(spoken.contains("30000000"))
        assertFalse(spoken.contains("quintillion"))
        assertTrue(spoken.contains("check your tasks"))
    }
}
