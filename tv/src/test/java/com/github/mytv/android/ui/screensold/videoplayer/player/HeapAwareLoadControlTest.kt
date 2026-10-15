package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.rtsp.RtspMediaSource.RtspBufferLimitException
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.PlayerIdAwareAllocator
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HeapAwareLoadControlTest {
    private val pool = DefaultAllocator(true, 64)
    private var freeBytes = 1024L

    private fun control(limit: Int = 128, delegateAllocator: Allocator = pool): HeapAwareLoadControl =
        HeapAwareLoadControl(
            delegate = object : LoadControl {
                override fun getAllocator(playerId: PlayerId): Allocator = delegateAllocator
            },
            allocator = pool,
            maxBufferBytes = limit,
            reserveBytes = 128L,
            freeHeapBytes = { freeBytes },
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
    fun releasedBlocksRemainReusableUnderHeapPressure() {
        val allocator = control().getAllocator(PlayerId.UNSET)
        val block = allocator.allocate()
        allocator.release(block)
        freeBytes = 0L
        assertSame(block, allocator.allocate())
        assertThrows(PlaybackBufferLimitException::class.java) { allocator.allocate() }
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
        assertTrue(HeapAwareLoadControl.isBufferLimitError(
            java.io.IOException(RtspBufferLimitException("limit")),
        ))
    }

    @Test
    fun extremeBufferSettingsDoNotOverflowOrMakeMaxLessThanMin() {
        HeapAwareLoadControl.create(Long.MAX_VALUE)
        HeapAwareLoadControl.create(-1L)
        HeapAwareLoadControl.create(30_001L)
    }
}
