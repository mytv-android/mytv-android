package com.github.mytv.android.ui.screensold.videoplayer.player

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IjkReplayCompletionPolicyTest {
    @Test
    fun finiteReplayEndsAtReportedDurationEvenWithoutNativeCompletion() {
        assertTrue(
            shouldReportIjkReplayEnded(
                isReplay = true,
                positionMs = 59_600L,
                durationMs = 60_000L,
                alreadyReported = false,
            ),
        )
    }

    @Test
    fun liveAndUnknownDurationNeverUseCompletionFallback() {
        assertFalse(shouldReportIjkReplayEnded(false, 60_000L, 60_000L, false))
        assertFalse(shouldReportIjkReplayEnded(true, 60_000L, 0L, false))
        assertFalse(shouldReportIjkReplayEnded(true, 60_000L, 60_000L, true))
    }

    @Test
    fun earlyEndedReplaySourceEndsOnceWindowOverrunExceedsGrace() {
        assertTrue(
            shouldReportIjkReplayWindowExhausted(
                isReplay = true,
                positionMs = 3_610_000L,
                windowMs = 3_600_000L,
                alreadyReported = false,
            ),
        )
    }

    @Test
    fun windowOverrunFallbackIgnoresGraceLiveAndReportedCases() {
        assertFalse(shouldReportIjkReplayWindowExhausted(true, 3_609_999L, 3_600_000L, false))
        assertFalse(shouldReportIjkReplayWindowExhausted(false, 3_610_000L, 3_600_000L, false))
        assertFalse(shouldReportIjkReplayWindowExhausted(true, 3_610_000L, 0L, false))
        assertFalse(shouldReportIjkReplayWindowExhausted(true, 3_610_000L, 3_600_000L, true))
    }

    @Test
    fun concurrentCompletionReportersAllowExactlyOneWinner() {
        val gate = AtomicBoolean(false)
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val results = Collections.synchronizedList(mutableListOf<Boolean>())
        val workers = List(2) {
            Thread {
                ready.countDown()
                start.await()
                results += markIjkReplayEnded(gate)
            }.also(Thread::start)
        }

        assertTrue(ready.await(1, TimeUnit.SECONDS))
        start.countDown()
        workers.forEach(Thread::join)

        assertEquals(1, results.count { it })
    }
}
