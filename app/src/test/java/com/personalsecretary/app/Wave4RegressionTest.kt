package com.personalsecretary.app

import com.personalsecretary.app.ai.DossierContextBudget
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.isHighlightedSpendCategory
import com.personalsecretary.app.data.legacyMentalCheckinCleanupStatements
import com.personalsecretary.app.market.NepalMarketClient
import com.personalsecretary.app.market.isPromoterShareSymbol
import com.personalsecretary.app.market.marketUserAgent
import com.personalsecretary.app.media.isSupportedModelFileName
import com.personalsecretary.app.schedule.TaskDueDateInput
import com.personalsecretary.app.schedule.parseTaskDueDateInput
import com.personalsecretary.app.schedule.taskReminderNotificationTitle
import com.personalsecretary.app.ui.FileUiMetadata
import com.personalsecretary.app.ui.VoiceSpeedEdit
import com.personalsecretary.app.ui.inspectFilesForUi
import com.personalsecretary.app.ui.isMessageCurrentlySpeaking
import com.personalsecretary.app.voice.VoiceEngineState
import com.personalsecretary.app.voice.beginPlayback
import com.personalsecretary.app.voice.finishPlaybackIfCurrent
import com.personalsecretary.app.voice.googleTtsPauseUtteranceId
import com.personalsecretary.app.voice.googleTtsUtteranceId
import com.personalsecretary.app.voice.invalidatePlayback
import com.personalsecretary.app.voice.markSpeakingIfCurrent
import com.personalsecretary.app.voice.parseGoogleTtsUtteranceTag
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class Wave4RegressionTest {

    @Test
    fun voiceSpeedDraftOnlyEmitsOneCommitAfterDragFinishes() {
        val draft = VoiceSpeedEdit(1.0f)
            .preview(1.13f)
            .preview(1.22f)

        assertEquals(1.2f, draft.value, 0.001f)
        assertTrue(draft.hasUncommittedChange)

        val (finished, committed) = draft.finish()
        assertEquals(1.2f, committed!!, 0.001f)
        assertFalse(finished.hasUncommittedChange)
        assertNull(finished.finish().second)
    }

    @Test
    fun dueDateParserSeparatesValidNoTimeAndInvalidInputs() {
        val formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
        val zone = ZoneId.of("Asia/Kathmandu")
        val valid = parseTaskDueDateInput("2026-12-05 09:30", formatter, zone)

        assertTrue(valid is TaskDueDateInput.Valid)
        assertEquals(
            LocalDateTime.of(2026, 12, 5, 9, 30).atZone(zone).toInstant().toEpochMilli(),
            (valid as TaskDueDateInput.Valid).epochMillis
        )
        assertEquals(TaskDueDateInput.NoTime, parseTaskDueDateInput("  ", formatter, zone))
        assertEquals(TaskDueDateInput.Invalid, parseTaskDueDateInput("2026-02-30 09:30", formatter, zone))
        assertEquals(TaskDueDateInput.Invalid, parseTaskDueDateInput("tomorrow morning", formatter, zone))
    }

    @Test
    fun reminderTitleUsesConfiguredSecretaryName() {
        assertEquals("Asha · Pay rent", taskReminderNotificationTitle(" Asha ", "Pay rent"))
        assertEquals("Your Secretary · Pay rent", taskReminderNotificationTitle("  ", "Pay rent"))
    }

    @Test
    fun spendHighlightCoversTobaccoAlcoholAndCigarettes() {
        assertTrue(isHighlightedSpendCategory("Tobacco & Alcohol"))
        assertTrue(isHighlightedSpendCategory("Alcohol"))
        assertTrue(isHighlightedSpendCategory("Cigarette"))
        assertFalse(isHighlightedSpendCategory("Food & Dining"))
    }

    @Test
    fun sanitizerRepairsAndGroundsConfiguredCurrencyTokens() {
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
            raw = "Spend was $ 1,7300.00.",
            referenceText = "Verified amount: $ 1,730.00",
            strictReferenceGrounding = true,
            currencySymbol = "$"
        )
        assertTrue(cleaned.contains("$ 1,730.00"))
        assertFalse(cleaned.contains("1,7300.00"))

        val fabricated = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
            raw = "Spend was $ 99,999.00.",
            referenceText = "Verified amount: $ 1,730.00",
            strictReferenceGrounding = true,
            currencySymbol = "$"
        )
        assertFalse(fabricated.contains("$ 99,999.00"))
    }

    @Test
    fun promoterShareFilterAlsoExcludesFallbackSymbolsAndUserAgentTracksBuildVersion() {
        assertTrue(isPromoterShareSymbol("NABILP"))
        assertFalse(isPromoterShareSymbol("NABIL"))
        assertFalse(isPromoterShareSymbol("ABCP"))
        assertEquals("PersonalSecretary-Android/${BuildConfig.VERSION_NAME}", marketUserAgent(BuildConfig.VERSION_NAME))

        val raw = """{"result":{"stocks":[
            {"stockSymbol":"NABIL","companyName":"Nabil Bank","closingPrice":500,"percentChange":0.2,"amount":20000000,"noOfTransactions":100,"volume":100000},
            {"stockSymbol":"NABILP","companyName":"Nabil Promoter","closingPrice":600,"percentChange":1.0,"amount":30000000,"noOfTransactions":120,"volume":120000}
        ]}}"""
        val (_, picks) = NepalMarketClient.parseNepseStocksJson(raw)
        assertTrue(picks.any { it.symbol == "NABIL" })
        assertFalse(picks.any { it.symbol == "NABILP" })
    }

    @Test
    fun modelImporterAndScannerShareLitertlmOnlyExtensionPolicy() {
        assertTrue(isSupportedModelFileName("gemma-4-E4B-it.litertlm"))
        assertTrue(isSupportedModelFileName("MODEL.LITERTLM"))
        assertFalse(isSupportedModelFileName("model.task"))
        assertFalse(isSupportedModelFileName("model.bin"))
    }

    @Test
    fun fileMetadataInspectionReportsPresentAndMissingFiles() = runTest {
        val dir = kotlin.io.path.createTempDirectory("wave4-file-metadata").toFile()
        try {
            val present = File(dir, "model.litertlm").apply { writeBytes(ByteArray(37)) }
            val missing = File(dir, "missing.mp4")
            val metadata = inspectFilesForUi(setOf(present.absolutePath, missing.absolutePath))

            assertEquals(FileUiMetadata(exists = true, lengthBytes = 37L), metadata[present.absolutePath])
            assertEquals(FileUiMetadata(exists = false, lengthBytes = 0L), metadata[missing.absolutePath])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun speakingIndicatorBelongsOnlyToTheActiveMessage() {
        assertTrue(isMessageCurrentlySpeaking("message-2", "message-2"))
        assertFalse(isMessageCurrentlySpeaking("message-1", "message-2"))
        assertFalse(isMessageCurrentlySpeaking("message-1", null))
    }

    @Test
    fun voicePlaybackOwnershipSurvivesSwitchAndIgnoresStaleGoogleCallbacks() {
        val first = VoiceEngineState()
            .beginPlayback("message-1")
            .markSpeakingIfCurrent(1L)
        val firstGeneration = first.playbackGeneration
        assertEquals("message-1", first.activeMessageId)
        assertTrue(first.isSpeaking)

        val second = first.beginPlayback("message-2").markSpeakingIfCurrent(first.playbackGeneration + 1)
        assertEquals("message-2", second.activeMessageId)
        assertTrue(second.finishPlaybackIfCurrent(firstGeneration).isSpeaking)
        assertEquals("message-2", second.finishPlaybackIfCurrent(firstGeneration).activeMessageId)
        assertTrue(second.isSpeaking)
        assertTrue(isMessageCurrentlySpeaking("message-2", second.activeMessageId))
        assertFalse(isMessageCurrentlySpeaking("message-1", second.activeMessageId))

        val completed = second.finishPlaybackIfCurrent(second.playbackGeneration)
        assertFalse(completed.isSpeaking)
        assertNull(completed.activeMessageId)
        assertTrue(completed.playbackGeneration > second.playbackGeneration)
        assertEquals(completed, completed.finishPlaybackIfCurrent(second.playbackGeneration))

        val stopped = second.invalidatePlayback()
        assertFalse(stopped.isSpeaking)
        assertNull(stopped.activeMessageId)
        assertEquals(stopped, stopped.finishPlaybackIfCurrent(second.playbackGeneration))
    }

    @Test
    fun googleTtsUtteranceTagsCarryGenerationForChunksPausesAndFinalCallbacks() {
        val chunk = parseGoogleTtsUtteranceTag(googleTtsUtteranceId(42L, 0, isFinal = false))
        val pause = parseGoogleTtsUtteranceTag(googleTtsPauseUtteranceId(42L, 0))
        val last = parseGoogleTtsUtteranceTag(googleTtsUtteranceId(42L, 1, isFinal = true))

        assertEquals(42L, chunk?.generation)
        assertFalse(chunk?.isFinal ?: true)
        assertEquals(42L, pause?.generation)
        assertFalse(pause?.isFinal ?: true)
        assertEquals(42L, last?.generation)
        assertTrue(last?.isFinal ?: false)
        assertNull(parseGoogleTtsUtteranceTag("sec_chunk_0"))
    }

    @Test
    fun briefingAndVoiceSamplePlaybackCanHaveNoActiveAdvisorMessage() {
        val briefing = VoiceEngineState().beginPlayback(messageId = null)
        val voiceSample = VoiceEngineState().beginPlayback(messageId = null)

        assertNull(briefing.activeMessageId)
        assertNull(voiceSample.activeMessageId)
    }

    @Test
    fun dossierBudgetPreservesLaterSectionHeadingsAndContent() {
        val oversized = buildString {
            appendLine("=== EXECUTIVE CLIENT DOSSIER ===")
            appendLine("[1. FINANCIAL SUMMARY]")
            appendLine("FINANCIAL_SENTINEL ${"verbose ".repeat(1600)}")
            appendLine("[2. PHYSICAL HEALTH]")
            appendLine("HEALTH_SENTINEL")
            appendLine("[3. SCHEDULE]")
            appendLine("SCHEDULE_SENTINEL")
            appendLine("[4. RECENT EMAIL ALERTS]")
            appendLine("EMAIL_SENTINEL")
            appendLine("[5. KEY ALERTS]")
            appendLine("ALERT_SENTINEL")
            appendLine("[6. NEPAL IPO & NEPSE INVESTMENT RADAR]")
            appendLine("NEPSE_SENTINEL")
        }

        val fitted = DossierContextBudget.fit(oversized, maxChars = 5200)
        assertTrue(fitted.length <= 5200)
        assertTrue(fitted.contains("=== EXECUTIVE CLIENT DOSSIER ==="))
        listOf("[4. RECENT EMAIL ALERTS]", "[5. KEY ALERTS]", "[6. NEPAL IPO & NEPSE INVESTMENT RADAR]").forEach {
            assertTrue("Missing preserved section $it", fitted.contains(it))
        }
        assertTrue(fitted.contains("EMAIL_SENTINEL"))
        assertTrue(fitted.contains("ALERT_SENTINEL"))
        assertTrue(fitted.contains("NEPSE_SENTINEL"))
    }

    @Test
    fun dossierWaterFillingReusesShortSectionSpaceForFinancialSection() {
        val oversized = buildString {
            appendLine("=== EXECUTIVE CLIENT DOSSIER ===")
            appendLine("[1. FINANCIAL HEALTH]")
            appendLine("FINANCIAL_START ${"financial ".repeat(1800)} FINANCIAL_END")
            appendLine("[2. PHYSICAL HEALTH]")
            appendLine("HEALTH_COMPLETE")
            appendLine("[3. SCHEDULE]")
            appendLine("SCHEDULE_COMPLETE")
            appendLine("[4. EMAIL]")
            appendLine("EMAIL_COMPLETE")
            appendLine("[5. ALERTS]")
            appendLine("ALERTS_COMPLETE")
            appendLine("[6. MARKET]")
            appendLine("MARKET_COMPLETE")
        }

        val maxChars = 5200
        val fitted = DossierContextBudget.fit(oversized, maxChars)
        val financialSection = fitted.substringAfter("[1. FINANCIAL HEALTH]").substringBefore("[2. PHYSICAL HEALTH]")

        assertEquals(maxChars, fitted.length)
        assertTrue(financialSection.contains("FINANCIAL_START"))
        assertTrue(financialSection.length > 4700)
        listOf("HEALTH_COMPLETE", "SCHEDULE_COMPLETE", "EMAIL_COMPLETE", "ALERTS_COMPLETE", "MARKET_COMPLETE").forEach {
            assertTrue("Short section should stay complete: $it", fitted.contains(it))
        }
    }

    @Test
    fun dossierWaterFillingSharesRemainingSpaceAcrossMultipleLongSections() {
        val oversized = """
            [1. FINANCIAL]
            ${"A".repeat(2400)}
            [2. HEALTH]
            ${"B".repeat(2400)}
            [3. SCHEDULE]
            SHORT_SECTION_COMPLETE
        """.trimIndent()
        val fitted = DossierContextBudget.fit(oversized, maxChars = 900)
        val firstExcerpt = fitted.substringAfter("[1. FINANCIAL]\n")
            .substringBefore("\n[… section shortened …]")
        val secondExcerpt = fitted.substringAfter("[2. HEALTH]\n")
            .substringBefore("\n[… section shortened …]")

        assertTrue(fitted.length <= 900)
        assertTrue(fitted.contains("SHORT_SECTION_COMPLETE"))
        assertTrue(kotlin.math.abs(firstExcerpt.length - secondExcerpt.length) <= 1)
    }

    @Test
    fun legacyMentalCheckinsAreDroppedOnlyDuringUpgradeToVersionFive() {
        assertEquals(
            listOf("DROP INDEX IF EXISTS idx_checkins_ts", "DROP TABLE IF EXISTS mental_checkins"),
            legacyMentalCheckinCleanupStatements(oldVersion = 4)
        )
        assertTrue(legacyMentalCheckinCleanupStatements(oldVersion = 5).isEmpty())
    }
}
