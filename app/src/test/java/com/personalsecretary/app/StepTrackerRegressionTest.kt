package com.personalsecretary.app

import com.personalsecretary.app.data.DailyStepRecord
import com.personalsecretary.app.data.StepSource
import com.personalsecretary.app.health.StepCounterMath
import com.personalsecretary.app.health.StepTrackerPersistence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class StepTrackerRegressionTest {

    @Test
    fun signedBaselinePreservesStepsAcrossTwoSameDayReboots() {
        var storedSteps = 5_000L
        var baseline = 0L

        fun recordCounter(cumulativeSinceBoot: Long): Long {
            baseline = StepCounterMath.resolveBaseline(
                cumulativeSinceBoot = cumulativeSinceBoot,
                savedBaseline = baseline,
                storedStepsToday = storedSteps
            )
            val total = StepCounterMath.liveSteps(cumulativeSinceBoot, baseline, storedSteps)
            storedSteps = maxOf(storedSteps, total)
            return total
        }

        assertEquals(5_000L, recordCounter(10L))
        assertEquals(5_100L, recordCounter(110L))
        assertEquals(5_100L, recordCounter(5L))
        assertEquals(5_110L, recordCounter(15L))
    }

    @Test
    fun manualOverrideUsesSignedBaselineAndHardwareAddsOnTop() {
        val baseline = StepCounterMath.manualBaseline(
            cumulativeSinceBoot = 10L,
            manuallyEnteredSteps = 5_000L
        )

        assertEquals(-4_990L, baseline)
        assertEquals(5_005L, StepCounterMath.liveSteps(15L, baseline, 5_000L))
    }

    @Test
    fun emptyHealthConnectHistoryDoesNotEraseHardwareSteps() {
        val existing = DailyStepRecord(
            dateIso = "2026-11-24",
            steps = 7_200L,
            source = StepSource.HARDWARE_SENSOR
        )

        val withoutHealthConnect = StepCounterMath.mergeHistoricalSteps(
            dateIso = existing.dateIso,
            healthConnectSteps = 0L,
            existing = existing,
            nowMillis = 1L
        )
        val withHigherHealthConnect = StepCounterMath.mergeHistoricalSteps(
            dateIso = existing.dateIso,
            healthConnectSteps = 8_500L,
            existing = existing,
            nowMillis = 2L
        )

        assertEquals(7_200L, withoutHealthConnect.steps)
        assertEquals(StepSource.HARDWARE_SENSOR, withoutHealthConnect.source)
        assertEquals(8_500L, withHigherHealthConnect.steps)
        assertEquals(StepSource.HEALTH_CONNECT, withHigherHealthConnect.source)
    }

    @Test
    fun historicalManualEntryRemainsAuthoritativeOverLowerHealthConnectCount() {
        val manual = DailyStepRecord("2026-11-24", 5_000L, StepSource.MANUAL)

        val merged = StepCounterMath.mergeHistoricalSteps(
            dateIso = manual.dateIso,
            healthConnectSteps = 4_200L,
            existing = manual,
            nowMillis = 3L
        )

        assertEquals(5_000L, merged.steps)
        assertEquals(StepSource.MANUAL, merged.source)
    }

    @Test
    fun sharedPersistenceLockPreventsOverlappingReadModifyWrites() = runBlocking {
        val value = AtomicInteger(0)
        val activeWriters = AtomicInteger(0)

        coroutineScope {
            repeat(40) {
                async(Dispatchers.Default) {
                    StepTrackerPersistence.withLock {
                        assertEquals(1, activeWriters.incrementAndGet())
                        try {
                            val previous = value.get()
                            yield()
                            value.set(previous + 1)
                        } finally {
                            activeWriters.decrementAndGet()
                        }
                    }
                }
            }
        }

        assertEquals(40, value.get())
        assertTrue(activeWriters.get() == 0)
    }
}
