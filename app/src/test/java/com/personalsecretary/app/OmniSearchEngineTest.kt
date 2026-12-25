package com.personalsecretary.app

import com.personalsecretary.app.data.AccountType
import com.personalsecretary.app.data.DigitalActivityItem
import com.personalsecretary.app.data.DigitalHabitsSummary
import com.personalsecretary.app.data.EmailAlertItem
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.MusicTasteProfile
import com.personalsecretary.app.data.SecretaryTask
import com.personalsecretary.app.data.TransactionRecord
import com.personalsecretary.app.data.WhatsAppMessageItem
import com.personalsecretary.app.data.WorkDocumentSummary
import com.personalsecretary.app.data.WorkProject
import com.personalsecretary.app.data.WorkProjectStatus
import com.personalsecretary.app.ui.components.DockTab
import com.personalsecretary.app.ui.components.OmniSearchEngine
import com.personalsecretary.app.ui.components.OmniSearchTarget
import com.personalsecretary.app.ui.screens.HubSubTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniSearchEngineTest {

    private fun sampleSnapshot(): ExecutiveSnapshot {
        val song = MusicPlayEvent(
            id = "m1",
            title = "Midnight Horizon",
            artist = "Aurora Ensemble",
            genre = "Ambient Synth",
            isFavorite = true
        )
        return ExecutiveSnapshot(
            debitBalance = 125000.0,
            musicTaste = MusicTasteProfile(
                isOnePlusMusicInstalled = true,
                tasteHeadline = "Ambient Synth & Acoustic",
                favoriteSongs = listOf(song),
                recentPlays = listOf(song.copy(id = "m2"))
            ),
            digitalHabits = DigitalHabitsSummary(
                recentActivityItems = listOf(
                    DigitalActivityItem(
                        id = "h1",
                        source = "YOUTUBE_HISTORY",
                        title = "Kotlin Compose Glassmorphism Guide",
                        domainOrChannel = "Android Devs",
                        topicTag = "Engineering"
                    )
                )
            )
        )
    }

    @Test
    fun emptyQueryReturnsFiveQuickJumps() {
        val results = OmniSearchEngine.search(
            query = "   ",
            snapshot = sampleSnapshot(),
            transactions = emptyList(),
            tasks = emptyList(),
            projects = emptyList(),
            documents = emptyList(),
            emails = emptyList(),
            whatsapp = emptyList()
        )

        assertEquals(5, results.size)
        assertEquals(OmniSearchTarget.ASK_CLARA, results[0].target)
        assertEquals(OmniSearchTarget.LIFE_MUSIC, results[1].target)
        assertEquals(OmniSearchTarget.WORK_PROJECTS, results[2].target)
        assertEquals(OmniSearchTarget.MONEY, results[3].target)
        assertEquals(OmniSearchTarget.SETTINGS_AI_VOICE, results[4].target)
    }

    @Test
    fun searchMatchesSettingsShortcutsAndCrossDomainRecords() {
        val snapshot = sampleSnapshot()
        val tx = TransactionRecord(
            id = "tx1",
            accountType = AccountType.DEBIT,
            dateIso = "2026-04-10",
            rawDate = "2026-04-10",
            description = "Solar Inverter Payment",
            normalizedDescription = "Solar Inverter Payment",
            debit = 42000.0,
            credit = 0.0,
            balance = 83000.0,
            category = "Equipment"
        )
        val project = WorkProject(
            id = "p1",
            name = "Solar Rooftop Upgrade",
            clientOrOrg = "Acme Works",
            status = WorkProjectStatus.ACTIVE,
            completionPercent = 65,
            estimatedRevenue = 250000.0,
            directCost = 150000.0
        )
        val doc = WorkDocumentSummary(
            id = "d1",
            title = "Solar Proposal Sheet",
            mimeType = "google_sheet",
            lastModifiedIso = "2026-04-09"
        )
        val task = SecretaryTask(
            id = "t1",
            title = "Send Solar Invoice"
        )
        val email = EmailAlertItem(
            id = "e1",
            packageName = "com.example.mail",
            appLabel = "Mail",
            sender = "ops@example.com",
            subject = "Solar Dispatch Confirmation",
            snippet = "Panels ready for pickup"
        )
        val wa = WhatsAppMessageItem(
            id = "w1",
            chatTitle = "Solar Site Team",
            sender = "Alex",
            messageText = "Solar brackets arrived",
            timestampMillis = 1700000000000L
        )

        val solarResults = OmniSearchEngine.search(
            query = "solar",
            snapshot = snapshot,
            transactions = listOf(tx),
            tasks = listOf(task),
            projects = listOf(project),
            documents = listOf(doc),
            emails = listOf(email),
            whatsapp = listOf(wa)
        )

        val targets = solarResults.map { it.target }.toSet()
        assertTrue(OmniSearchTarget.WORK_PROJECTS in targets)
        assertTrue(OmniSearchTarget.WORK_TASKS in targets)
        assertTrue(OmniSearchTarget.WORK_INBOX in targets)
        assertTrue(OmniSearchTarget.MONEY in targets)
        assertTrue(OmniSearchTarget.ASK_CLARA in targets)
        assertTrue(solarResults.any { it.domainLabel == "Drive" && it.payload.contains("Solar Proposal Sheet") })
        assertTrue(solarResults.any { it.domainLabel == "WhatsApp" })
        assertEquals("ask_custom", solarResults.last().id)

        val overlayResults = OmniSearchEngine.search(
            query = "chroma",
            snapshot = snapshot,
            transactions = emptyList(),
            tasks = emptyList(),
            projects = emptyList(),
            documents = emptyList(),
            emails = emptyList(),
            whatsapp = emptyList()
        )
        assertEquals("set_overlay", overlayResults.first().id)
        assertEquals(OmniSearchTarget.SETTINGS_AI_VOICE, overlayResults.first().target)
    }

    @Test
    fun musicSearchDeduplicatesAndRoutesToDirectPlayback() {
        val results = OmniSearchEngine.search(
            query = "aurora",
            snapshot = sampleSnapshot(),
            transactions = emptyList(),
            tasks = emptyList(),
            projects = emptyList(),
            documents = emptyList(),
            emails = emptyList(),
            whatsapp = emptyList()
        )

        val musicMatches = results.filter { it.target == OmniSearchTarget.PLAY_MUSIC_MATCH }
        assertEquals(1, musicMatches.size)
        assertEquals("Midnight Horizon", musicMatches.first().payload)
    }

    @Test
    fun historySearchAndNavigationStructureInvariantsHold() {
        val historyResults = OmniSearchEngine.search(
            query = "glassmorphism",
            snapshot = sampleSnapshot(),
            transactions = emptyList(),
            tasks = emptyList(),
            projects = emptyList(),
            documents = emptyList(),
            emails = emptyList(),
            whatsapp = emptyList()
        )
        assertTrue(historyResults.any { it.target == OmniSearchTarget.LIFE_HABITS && it.domainLabel == "History" })

        assertEquals(
            listOf(DockTab.HOME, DockTab.WORK, DockTab.COMPANION, DockTab.MONEY, DockTab.LIFE),
            DockTab.entries
        )
        assertEquals(
            listOf(HubSubTab.STEPS, HubSubTab.HABITS, HubSubTab.MUSIC),
            HubSubTab.entries
        )
    }
}
