package com.personalsecretary.app

import androidx.work.NetworkType
import com.personalsecretary.app.data.NepalIpoItem
import com.personalsecretary.app.data.NepalMarketSnapshot
import com.personalsecretary.app.data.preserveUsableMarketSnapshot
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.ui.screens.HubSubTab
import com.personalsecretary.app.ui.screens.SettingsSubTab
import com.personalsecretary.app.ui.enumStateName
import com.personalsecretary.app.ui.enumStateSaver
import com.personalsecretary.app.ui.enumValueOrNull
import com.personalsecretary.app.viewmodel.loadOnIoThenApply
import com.personalsecretary.app.viewmodel.handleVideoImportFailure
import com.personalsecretary.app.viewmodel.runWithBusyFlag
import com.personalsecretary.app.viewmodel.shutdownViewModelResources
import com.personalsecretary.app.work.acceptsReminderRescheduleAction
import com.personalsecretary.app.work.dailyBriefingAlertFingerprint
import com.personalsecretary.app.work.dailyBriefingNetworkConstraints
import com.personalsecretary.app.work.isDailyBriefingQuietHours
import com.personalsecretary.app.work.shouldPostDailyBriefingAlert
import com.personalsecretary.app.work.withResourceCleanup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.LocalDate
import kotlin.coroutines.ContinuationInterceptor

class Wave3RegressionTest {

    @Test
    fun viewModelCleanupDrainsStepsBeforeReleasingEnginesAndClosingDatabase() = runTest {
        val viewModelJob = Job()
        CoroutineScope(viewModelJob).cancel()
        val cleanupDispatcher = UnconfinedTestDispatcher(testScheduler)
        val cleanupScope = CoroutineScope(SupervisorJob() + cleanupDispatcher)
        val events = mutableListOf<String>()

        val cleanup = cleanupScope.launch {
            shutdownViewModelResources(
                stopAndDrainSteps = { events += "steps-drained" },
                releaseVoice = { events += "voice-released" },
                unloadGemma = { events += "gemma-unloaded" },
                closeDatabase = { events += "database-closed" }
            )
        }
        cleanup.join()

        assertEquals(listOf("steps-drained", "voice-released", "gemma-unloaded", "database-closed"), events)
    }

    @Test
    fun viewModelCleanupClosesDatabaseEvenWhenEarlierShutdownFails() = runTest {
        val events = mutableListOf<String>()
        runCatching {
            shutdownViewModelResources(
                stopAndDrainSteps = { error("step drain failed") },
                releaseVoice = { events += "voice-released" },
                unloadGemma = { events += "gemma-unloaded" },
                closeDatabase = { events += "database-closed" }
            )
        }

        assertEquals(listOf("voice-released", "gemma-unloaded", "database-closed"), events)
    }

    @Test
    fun importLoadReturnsToCallerDispatcherBeforeApplyingCaches() = runTest {
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        var appliedValue = 0
        var applyDispatcher: ContinuationInterceptor? = null

        val job = launch(mainDispatcher) {
            loadOnIoThenApply(
                ioDispatcher = ioDispatcher,
                load = { 42 },
                applyOnCaller = { value ->
                    appliedValue = value
                    applyDispatcher = currentCoroutineContext()[ContinuationInterceptor]
                }
            )
        }
        runCurrent()
        job.join()

        assertEquals(42, appliedValue)
        assertSame(mainDispatcher, applyDispatcher)
    }

    @Test
    fun briefingBusyFlagResetsOnFailureAndCancellation() = runTest {
        var busy = false
        runCatching {
            runWithBusyFlag(setBusy = { busy = it }) { error("generation failed") }
        }
        assertFalse(busy)

        val job = launch {
            runWithBusyFlag(setBusy = { busy = it }) {
                kotlinx.coroutines.awaitCancellation()
            }
        }
        runCurrent()
        assertTrue(busy)
        job.cancel()
        job.join()
        assertFalse(busy)
    }

    @Test
    fun briefingStreamingGroundingRejectsUnsupportedFigures() {
        val cleaned = ExecutiveAnalyticsEngine.sanitizeGemmaNumericGlitches(
            raw = "Verified pay is Rs. 50,000. You also have Rs. 900,000 available.",
            referenceText = "Verified Figures\nSalary: Rs. 50,000",
            strictReferenceGrounding = true,
            isStreamingPartial = true
        )
        assertTrue(cleaned.contains("Rs. 50,000"))
        assertFalse(cleaned.contains("900,000"))
    }

    @Test
    fun enumSaveableStateRoundTripsTabsAndPendingVideoSlot() {
        val tabSaver = enumStateSaver(HubSubTab.entries.toTypedArray(), HubSubTab.STEPS)
        val tabToken = enumStateName(HubSubTab.HABITS)
        assertEquals(HubSubTab.HABITS, tabSaver.restore(tabToken))
        assertEquals(HubSubTab.STEPS, tabSaver.restore("SETUP"))
        assertEquals(HubSubTab.STEPS, tabSaver.restore("removed-tab"))

        val settingsSaver = enumStateSaver(SettingsSubTab.entries.toTypedArray(), SettingsSubTab.AI_VOICE)
        assertEquals(SettingsSubTab.CONNECTIONS, settingsSaver.restore(enumStateName(SettingsSubTab.CONNECTIONS)))
        assertEquals(SettingsSubTab.AI_VOICE, settingsSaver.restore("removed-tab"))

        val pendingSlotToken = SecretaryVideoSlot.ALERT.name
        assertEquals(SecretaryVideoSlot.ALERT, enumValueOrNull(SecretaryVideoSlot.entries.toTypedArray(), pendingSlotToken))
        assertNull(enumValueOrNull(SecretaryVideoSlot.entries.toTypedArray(), ""))
    }

    @Test
    fun emptyMarketResponseKeepsCachedDataButUsableResponseReplacesIt() {
        val cachedIpo = NepalIpoItem(
            id = "cached",
            companyName = "Cached Power",
            stockSymbol = "CPW",
            sectorName = "Hydro",
            shareType = "ordinary",
            isGeneralPublic = true,
            pricePerUnit = 100.0,
            minUnits = 10,
            minInvestmentNpr = 1000.0
        )
        val oldSnapshot = NepalMarketSnapshot(openIpos = listOf(cachedIpo), syncedAtMillis = 1L)
        val emptySnapshot = NepalMarketSnapshot(syncedAtMillis = 2L)
        val newSnapshot = NepalMarketSnapshot(upcomingIpos = listOf(cachedIpo.copy(id = "new")), syncedAtMillis = 3L)

        assertEquals(oldSnapshot, preserveUsableMarketSnapshot(emptySnapshot, oldSnapshot))
        assertEquals(newSnapshot, preserveUsableMarketSnapshot(newSnapshot, oldSnapshot))
    }

    @Test
    fun dailyBriefingQuietHoursNetworkConstraintAndAlertDedupAreEnforced() {
        assertTrue(isDailyBriefingQuietHours(LocalTime.of(22, 0)))
        assertTrue(isDailyBriefingQuietHours(LocalTime.of(6, 59)))
        assertFalse(isDailyBriefingQuietHours(LocalTime.of(21, 59)))
        assertFalse(isDailyBriefingQuietHours(LocalTime.of(7, 0)))
        assertEquals(NetworkType.CONNECTED, dailyBriefingNetworkConstraints().requiredNetworkType)

        val today = LocalDate.of(2026, 12, 3)
        val fingerprint = dailyBriefingAlertFingerprint("Clara · Check-In", "Balance Rs. 10,000", today)
        val sameDayFingerprint = dailyBriefingAlertFingerprint("Clara · Check-In", "Balance Rs. 10,000", today)
        val nextDayFingerprint = dailyBriefingAlertFingerprint("Clara · Check-In", "Balance Rs. 10,000", today.plusDays(1))
        assertEquals(fingerprint, sameDayFingerprint)
        assertFalse(fingerprint == nextDayFingerprint)
        assertFalse(shouldPostDailyBriefingAlert(LocalTime.of(22, 15), fingerprint, null))
        assertFalse(shouldPostDailyBriefingAlert(LocalTime.of(8, 0), fingerprint, fingerprint))
        assertTrue(shouldPostDailyBriefingAlert(LocalTime.of(8, 0), fingerprint, null))
        assertTrue(shouldPostDailyBriefingAlert(LocalTime.of(8, 0), "$fingerprint-next", fingerprint))
        assertTrue(shouldPostDailyBriefingAlert(LocalTime.of(8, 0), nextDayFingerprint, fingerprint))
    }

    @Test
    fun trackerCleanupDrainsBeforeWorkerDatabaseClosesEvenWhenSyncFails() = runTest {
        val events = mutableListOf<String>()
        runCatching {
            withResourceCleanup("database", { events += "database-closed" }) {
                withResourceCleanup("tracker", { events += "tracker-drained" }) {
                    events += "health-sync"
                    error("health sync failed")
                }
            }
        }
        assertEquals(listOf("health-sync", "tracker-drained", "database-closed"), events)
    }

    @Test
    fun workerTrackerDrainAndDatabaseCloseCompleteWhenWorkIsCancelled() = runTest {
        val events = mutableListOf<String>()
        val worker = launch {
            try {
                withResourceCleanup("database", { events += "database-closed" }) {
                    withResourceCleanup("tracker", { withContext(kotlinx.coroutines.NonCancellable) {
                        events += "tracker-drained"
                    } }) {
                        events += "health-sync-started"
                        awaitCancellation()
                    }
                }
            } catch (_: CancellationException) {
                events += "worker-cancelled"
            }
        }

        runCurrent()
        worker.cancelAndJoin()
        assertEquals(
            listOf("health-sync-started", "tracker-drained", "database-closed", "worker-cancelled"),
            events
        )
    }

    @Test
    fun videoImportCancellationPropagatesWithoutDeletingTheReplacement() = runTest {
        val cancellation = CancellationException("view model cleared")
        var replacementDeleted = false
        val thrown = runCatching {
            handleVideoImportFailure(cancellation) { replacementDeleted = true }
        }.exceptionOrNull()

        assertSame(cancellation, thrown)
        assertFalse(replacementDeleted)

        var ordinaryFailureCleanupRan = false
        handleVideoImportFailure(IllegalStateException("database update failed")) {
            ordinaryFailureCleanupRan = true
        }
        assertTrue(ordinaryFailureCleanupRan)
    }

    @Test
    fun reminderReschedulerAcceptsBootPackageReplacementAndExactAlarmChanges() {
        assertTrue(acceptsReminderRescheduleAction(android.content.Intent.ACTION_BOOT_COMPLETED))
        assertTrue(acceptsReminderRescheduleAction(android.content.Intent.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(acceptsReminderRescheduleAction(android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED))
        assertFalse(acceptsReminderRescheduleAction("unrelated.action"))
    }

    @Test
    fun workerDatabaseResourcesCloseOnSuccessAndFailure() = runTest {
        var closeCount = 0
        val success = withResourceCleanup("db", { closeCount++ }) { "ok" }
        assertEquals("ok", success)
        assertEquals(1, closeCount)

        runCatching {
            withResourceCleanup("db", { closeCount++ }) { error("worker failed") }
        }
        assertEquals(2, closeCount)
    }
}
