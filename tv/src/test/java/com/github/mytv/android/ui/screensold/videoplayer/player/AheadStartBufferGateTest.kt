package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import java.util.function.LongSupplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 渐进式直播领先模式的起播缓冲门槛：门槛算术、放行条件、按片源开关，以及接进 HeapAwareLoadControl 后的起播判断 */
class AheadStartBufferGateTest {

    private fun parameters(bufferedDurationUs: Long, rebuffering: Boolean = false) = LoadControl.Parameters(
        PlayerId.UNSET,
        Timeline.EMPTY,
        MediaPeriodId(Any()),
        0L,
        bufferedDurationUs,
        1f,
        true,
        rebuffering,
        C.TIME_UNSET,
        C.TIME_UNSET,
    )

    @Test
    fun thresholdIsLeadPlus500MsCappedBelowMaxBuffer() {
        assertEquals(3_500_000L, aheadStartThresholdUs(3_000L))
        assertEquals(500_000L, aheadStartThresholdUs(0L))
        assertEquals(500_000L, aheadStartThresholdUs(-200L))
        assertEquals(10_500_000L, aheadStartThresholdUs(10_000L))
        // 最大缓冲 30 s，门槛至少比它小 3 s
        assertEquals(27_000_000L, aheadStartThresholdUs(40_000L))
    }

    @Test
    fun gateAllowsWithoutThresholdWhenBufferedEnoughOrWhenLoadingStopped() {
        assertTrue(aheadStartGateAllows(null, 0L, loadingContinues = true))
        assertFalse(aheadStartGateAllows(3_500_000L, 3_499_999L, loadingContinues = true))
        assertTrue(aheadStartGateAllows(3_500_000L, 3_500_000L, loadingContinues = true))
        // 加载已停（字节上限、堆余量）：再等也攒不到门槛，放行
        assertTrue(aheadStartGateAllows(3_500_000L, 0L, loadingContinues = false))
    }

    @Test
    fun thresholdOnlyWhileActiveAndForProgressiveLive() {
        var progressiveLive = true
        val gate = AheadStartBufferGate(isProgressiveLive = { _, _ -> progressiveLive })
        assertNull(gate.thresholdUs(parameters(0L)))

        gate.activate(3_000L)
        assertEquals(3_500_000L, gate.thresholdUs(parameters(0L)))
        progressiveLive = false
        assertNull(gate.thresholdUs(parameters(0L)))

        progressiveLive = true
        gate.deactivate()
        assertNull(gate.thresholdUs(parameters(0L)))
    }

    @Test
    fun appliedCallbackFiresOncePerActivation() {
        val applied = mutableListOf<Pair<Long, Long>>()
        val gate = AheadStartBufferGate(
            isProgressiveLive = { _, _ -> true },
            onApplied = { leadMs, thresholdUs -> applied += leadMs to thresholdUs },
        )
        gate.activate(2_000L)
        gate.thresholdUs(parameters(0L))
        gate.thresholdUs(parameters(1_000_000L))
        assertEquals(listOf(2_000L to 2_500_000L), applied)

        gate.activate(4_000L)
        gate.thresholdUs(parameters(0L))
        assertEquals(listOf(2_000L to 2_500_000L, 4_000L to 4_500_000L), applied)
    }

    @Test
    fun defaultPredicateIgnoresPeriodsOutsideTheTimeline() {
        val gate = AheadStartBufferGate()
        gate.activate(3_000L)
        assertNull(gate.thresholdUs(parameters(0L)))
    }

    @Test
    fun loadControlWaitsForThresholdOnStartAndAfterRebuffer() {
        val gate = AheadStartBufferGate(isProgressiveLive = { _, _ -> true })
        val control = control(gate)
        gate.activate(3_000L)

        // delegate 自己 0 缓冲就放行；门槛要求 3.5 s
        assertFalse(control.shouldStartPlayback(parameters(1_000_000L)))
        assertFalse(control.shouldStartPlayback(parameters(3_499_999L, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(parameters(3_500_000L)))
        assertTrue(control.shouldStartPlayback(parameters(3_500_000L, rebuffering = true)))

        gate.deactivate()
        assertTrue(control.shouldStartPlayback(parameters(1_000_000L)))
    }

    @Test
    fun loadControlStartsBelowThresholdOnceLoadingHasStopped() {
        val gate = AheadStartBufferGate(isProgressiveLive = { _, _ -> true })
        var shouldLoad = true
        val control = control(gate) { shouldLoad }
        gate.activate(3_000L)

        assertTrue(control.shouldContinueLoading(parameters(1_000_000L)))
        assertFalse(control.shouldStartPlayback(parameters(1_000_000L)))

        shouldLoad = false
        assertFalse(control.shouldContinueLoading(parameters(1_000_000L)))
        assertTrue(control.shouldStartPlayback(parameters(1_000_000L)))

        shouldLoad = true
        assertTrue(control.shouldContinueLoading(parameters(1_000_000L)))
        assertFalse(control.shouldStartPlayback(parameters(1_000_000L)))
    }

    @Test
    fun loadControlWithoutGateKeepsDelegateDecision() {
        val control = control(startGate = null)
        assertTrue(control.shouldStartPlayback(parameters(0L)))
    }

    private fun control(
        startGate: AheadStartBufferGate?,
        shouldLoad: () -> Boolean = { true },
    ): HeapAwareLoadControl {
        val pool = DefaultAllocator(true, 64)
        return HeapAwareLoadControl(
            delegate = object : LoadControl {
                override fun getAllocator(playerId: PlayerId): Allocator = pool
                override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean = shouldLoad()
                override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean = true
                override fun shouldContinuePreloading(
                    playerId: PlayerId,
                    timeline: Timeline,
                    mediaPeriodId: MediaPeriodId,
                    bufferedDurationUs: Long,
                ): Boolean = true
            },
            allocator = pool,
            maxBufferBytes = 1_024,
            reserveBytes = 128L,
            // 堆余量充足：只看门槛
            freeHeapBytes = LongSupplier { Long.MAX_VALUE / 2 },
            forceGc = {},
            startGate = startGate,
        )
    }
}
