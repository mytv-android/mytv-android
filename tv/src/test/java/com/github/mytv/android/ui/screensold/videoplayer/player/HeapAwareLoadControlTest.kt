package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.PlayerIdAwareAllocator
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.function.LongSupplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HeapAwareLoadControlTest {
    private val pool = DefaultAllocator(true, 64)
    private var freeBytes = 1024L

    private fun control(
        limit: Int = 128,
        delegateAllocator: Allocator = pool,
        shouldLoad: Boolean = true,
        forceGc: () -> Unit = {},
    ): HeapAwareLoadControl =
        HeapAwareLoadControl(
            delegate = object : LoadControl {
                override fun getAllocator(playerId: PlayerId): Allocator = delegateAllocator
                override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean = shouldLoad
                override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean = false
                override fun shouldContinuePreloading(
                    playerId: PlayerId,
                    timeline: Timeline,
                    mediaPeriodId: MediaPeriodId,
                    bufferedDurationUs: Long,
                ): Boolean = true
            },
            allocator = pool,
            maxBufferBytes = limit,
            reserveBytes = 128L,
            freeHeapBytes = LongSupplier { freeBytes },
            forceGc = forceGc,
        )

    private fun parameters(bufferedDurationUs: Long = 1_000_000L) = LoadControl.Parameters(
        PlayerId.UNSET,
        Timeline.EMPTY,
        MediaPeriodId(Any()),
        0L,
        bufferedDurationUs,
        1f,
        true,
        false,
        C.TIME_UNSET,
        C.TIME_UNSET,
    )

    @Test
    fun inFlightLoadCannotAllocatePastHardLimitWithoutAnotherLoadControlDecision() {
        val allocator = control().getAllocator(PlayerId.UNSET)
        allocator.allocate()
        allocator.allocate()
        assertThrows(PlaybackBufferLimitException::class.java) { allocator.allocate() }
        assertEquals(128, pool.totalBytesAllocated)
    }

    @Test
    fun heapReserveIsCheckedBeforeAllocatingANewBlock() {
        freeBytes = 191L // Reserve + one block requires 192 bytes.
        val allocator = control().getAllocator(PlayerId.UNSET)
        assertThrows(PlaybackBufferLimitException::class.java) { allocator.allocate() }
        assertEquals(0, pool.totalBytesAllocated)
        freeBytes = 192L
        allocator.allocate()
        assertEquals(64, pool.totalBytesAllocated)
    }

    @Test
    fun releasedBlocksRemainReusableWithEnoughHeapHeadroom() {
        val allocator = control().getAllocator(PlayerId.UNSET)
        val block = allocator.allocate()
        allocator.release(block)
        assertSame(block, allocator.allocate())
    }

    @Test
    fun cachedBlocksCannotSubstituteForRealHeapHeadroom() {
        val allocator = control(limit = 256).getAllocator(PlayerId.UNSET)
        val blocks = List(3) { allocator.allocate() }
        blocks.forEach { allocator.release(it) }
        assertEquals(192, pool.unusedBytesAllocated)
        freeBytes = 0L

        assertThrows(PlaybackBufferLimitException::class.java) { allocator.allocate() }
        assertEquals(0, pool.unusedBytesAllocated)
        assertEquals(0, pool.totalBytesAllocated)
        // Dropping pool references alone does not grant heap headroom before GC.
        assertThrows(PlaybackBufferLimitException::class.java) { allocator.allocate() }
        freeBytes = 192L
        allocator.allocate()
        assertEquals(64, pool.totalBytesAllocated)
    }

    @Test
    fun headroomIsRecheckedAfterForcedGcBeforeBlockingLoading() {
        var gcCalls = 0
        val control = control(forceGc = { gcCalls++; freeBytes = 1024L })
        freeBytes = 0L

        // 余量不足先回收再判定：回收后余量恢复，加载继续，不必等到缓冲放空
        assertTrue(control.shouldContinueLoading(parameters()))
        assertEquals(1, gcCalls)

        // 回收后仍不足才停止加载；限频窗口内不重复 GC
        freeBytes = 0L
        assertFalse(control.shouldContinueLoading(parameters()))
        assertEquals(1, gcCalls)
    }

    @Test
    fun loadingDecisionTrimsCacheEvenWhenDelegateHasStoppedLoading() {
        for (shouldLoad in listOf(true, false)) {
            freeBytes = 1024L
            pool.setTargetBufferSize(256)
            val control = control(shouldLoad = shouldLoad)
            val allocator = control.getAllocator(PlayerId.UNSET)
            allocator.release(allocator.allocate())
            assertEquals(64, pool.unusedBytesAllocated)
            freeBytes = 128L

            assertFalse(control.shouldContinueLoading(parameters()))
            assertEquals(0, pool.unusedBytesAllocated)
            freeBytes = 192L
            assertEquals(shouldLoad, control.shouldContinueLoading(parameters()))
        }
    }

    @Test
    fun pressureAllowsBufferedPlaybackButBlocksPreloading() {
        val control = control()
        val allocator = control.getAllocator(PlayerId.UNSET)
        val blocks = List(2) { allocator.allocate() }
        blocks.forEach { allocator.release(it) }
        freeBytes = 128L

        assertTrue(control.shouldStartPlayback(parameters()))
        assertFalse(control.shouldStartPlayback(parameters(bufferedDurationUs = 0L)))
        assertFalse(control.shouldContinuePreloading(PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(Any()), 0L))
        assertEquals(0, pool.unusedBytesAllocated)
    }

    @Test
    fun releasingBlocksUnderPressureDoesNotRefillTheCache() {
        pool.setTargetBufferSize(256)
        val allocator = control().getAllocator(PlayerId.UNSET)
        val first = allocator.allocate()
        val second = allocator.allocate()
        freeBytes = 0L

        allocator.release(first)
        assertEquals(0, pool.unusedBytesAllocated)
        assertEquals(64, pool.totalBytesAllocated)
        // The pool target is already zero; the next release must still trim.
        allocator.release(second)
        assertEquals(0, pool.unusedBytesAllocated)
        assertEquals(0, pool.totalBytesAllocated)
    }

    @Test
    fun releasingAllocationChainUnderPressureDoesNotRefillTheCache() {
        val allocator = control().getAllocator(PlayerId.UNSET)
        val first = allocator.allocate()
        val second = allocator.allocate()
        val tail = object : Allocator.AllocationNode {
            override fun getAllocation(): Allocation = second
            override fun next(): Allocator.AllocationNode? = null
        }
        val head = object : Allocator.AllocationNode {
            override fun getAllocation(): Allocation = first
            override fun next(): Allocator.AllocationNode = tail
        }
        freeBytes = 0L

        allocator.release(head)
        assertEquals(0, pool.unusedBytesAllocated)
        assertEquals(0, pool.totalBytesAllocated)
    }

    @Test
    fun concurrentMediaPeriodsShareOneHardLimit() {
        val control = control()
        val allocators = List(8) { control.getAllocator(PlayerId.UNSET) }
        val executor = Executors.newFixedThreadPool(8)
        try {
            val results = executor.invokeAll(allocators.map { allocator ->
                Callable {
                    try {
                        allocator.allocate()
                        true
                    } catch (_: PlaybackBufferLimitException) {
                        false
                    }
                }
            })
            assertEquals(2, results.count { it.get() })
            assertEquals(128, pool.totalBytesAllocated)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun wrapperPreservesPlayerAccountingAndReleases() {
        var allocations = 0
        var releases = 0
        var updatedPlayer: PlayerId? = null
        val delegate = object : Allocator by pool, PlayerIdAwareAllocator {
            override fun allocate(): Allocation {
                allocations++
                return pool.allocate()
            }
            override fun release(allocation: Allocation) {
                releases++
                pool.release(allocation)
            }
            override fun setPlayerId(playerId: PlayerId) {
                updatedPlayer = playerId
            }
            override fun getTotalBytesAllocated(): Int = pool.totalBytesAllocated
        }
        val allocator = control(delegateAllocator = delegate).getAllocator(PlayerId.UNSET)
        (allocator as PlayerIdAwareAllocator).setPlayerId(PlayerId.PRELOAD)
        allocator.release(allocator.allocate())
        assertEquals(1, allocations)
        assertEquals(1, releases)
        assertSame(PlayerId.PRELOAD, updatedPlayer)
        assertEquals(0, allocator.totalBytesAllocated)
    }

    @Test
    fun budgetsScaleWithHeapAndLeaveBoundedRoomForInFlightChunks() {
        val mib = 1024 * 1024
        val cases = listOf(
            Triple(16, 4, 6),
            Triple(32, 8, 12),
            Triple(64, 16, 24),
            Triple(128, 32, 48),
            Triple(256, 64, 96),
            Triple(512, 128, 160),
            Triple(1024, 128, 160),
        )
        for ((heapMiB, targetMiB, maximumMiB) in cases) {
            assertEquals(targetMiB * mib, HeapAwareLoadControl.targetBufferBytes(heapMiB.toLong() * mib))
            assertEquals(maximumMiB * mib, HeapAwareLoadControl.maximumBufferBytes(heapMiB.toLong() * mib))
        }
        assertEquals(128 * mib, HeapAwareLoadControl.targetBufferBytes(Long.MAX_VALUE))
        assertEquals(160 * mib, HeapAwareLoadControl.maximumBufferBytes(Long.MAX_VALUE))
    }

    @Test
    fun bufferLimitRemainsRecognizableThroughLoaderExceptionWrappers() {
        assertTrue(HeapAwareLoadControl.isBufferLimitError(
            java.io.IOException(IllegalStateException(PlaybackBufferLimitException("limit"))),
        ))
        assertFalse(HeapAwareLoadControl.isBufferLimitError(java.io.IOException("network")))
    }

    @Test
    fun prefetchCeilingIsFixedAndIndependentOfStartBuffer() {
        assertEquals(30_000, HeapAwareLoadControl.MAX_PREFETCH_MS)
    }

    @Test
    fun holdCapacityIsPrefetchCeilingOrByteBudgetAtStreamBitrate() {
        // 64 MiB 堆：加载字节预算 16 MiB
        val heap = 64L * 1024 * 1024
        assertEquals(30_000L, HeapAwareLoadControl.holdCapacityMs(null, heap))
        assertEquals(30_000L, HeapAwareLoadControl.holdCapacityMs(0L, heap))
        // 2 Mbps 时 16 MiB 能装 67 秒，先到 30 秒预载上限
        assertEquals(30_000L, HeapAwareLoadControl.holdCapacityMs(2_000_000L, heap))
        // 8 Mbps 时字节先满：16 MiB × 8 ÷ 8 Mbps ≈ 16.8 秒
        assertEquals(16_777L, HeapAwareLoadControl.holdCapacityMs(8_000_000L, heap))
    }

    @Test
    fun extremeBufferSettingsDoNotOverflowOrMakeMaxLessThanMin() {
        HeapAwareLoadControl.create(Long.MAX_VALUE)
        HeapAwareLoadControl.create(-1L)
        HeapAwareLoadControl.create(30_001L)
    }
}
