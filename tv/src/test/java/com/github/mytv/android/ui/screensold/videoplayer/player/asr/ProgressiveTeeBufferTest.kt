package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 渐进式直播旁路交接环：顺序、代次切换、过期写入、溢出作废（写方不等待）、回绕 */
class ProgressiveTeeBufferTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun ProgressiveTeeBuffer<String>.readAvailable(max: Int = 64): ByteArray {
        val target = ByteArray(max)
        val read = read(target, 0, max, 0L)
        return if (read > 0) target.copyOf(read) else ByteArray(0)
    }

    @Test
    fun bytesComeOutInWriteOrderWithinAGeneration() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val generation = buffer.beginGeneration("first")
        assertEquals(ProgressiveTeeBuffer.WriteResult.ACCEPTED, buffer.write(generation, bytes(1, 2, 3), 0, 3))
        assertEquals(ProgressiveTeeBuffer.WriteResult.ACCEPTED, buffer.write(generation, bytes(9, 4, 5), 1, 2))

        assertEquals("first", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(1, 2, 3, 4, 5), buffer.readAvailable())
        // 没有新数据、也没有下一代：超时
        assertEquals(ProgressiveTeeBuffer.TIMED_OUT, buffer.read(ByteArray(4), 0, 4, 0L))
        assertEquals(0L, buffer.pendingBytes)
    }

    @Test
    fun nextGenerationEndsTheCurrentOneAfterItsRemainingBytes() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val first = buffer.beginGeneration("first")
        buffer.write(first, bytes(1, 2, 3, 4), 0, 4)
        assertEquals("first", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(1, 2), buffer.readAvailable(max = 2))

        val second = buffer.beginGeneration("second")
        buffer.write(second, bytes(7, 8), 0, 2)
        // 先读完本代剩下的字节，再报本代结束，不会读到下一代
        assertArrayEquals(bytes(3, 4), buffer.readAvailable())
        assertEquals(ProgressiveTeeBuffer.END_OF_GENERATION, buffer.read(ByteArray(4), 0, 4, 0L))
        assertEquals("second", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(7, 8), buffer.readAvailable())
    }

    @Test
    fun enteringTheNextGenerationSkipsUnreadBytes() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val first = buffer.beginGeneration("first")
        buffer.write(first, bytes(1, 2, 3, 4), 0, 4)
        assertEquals("first", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(1), buffer.readAvailable(max = 1))

        val second = buffer.beginGeneration("second")
        buffer.write(second, bytes(9), 0, 1)
        assertEquals("second", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(9), buffer.readAvailable())
        assertEquals(0L, buffer.pendingBytes)
    }

    @Test
    fun lateWritesFromAnOldGenerationAreStale() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val first = buffer.beginGeneration("first")
        val second = buffer.beginGeneration("second")
        assertEquals(ProgressiveTeeBuffer.WriteResult.STALE, buffer.write(first, bytes(1), 0, 1))
        assertEquals(ProgressiveTeeBuffer.WriteResult.ACCEPTED, buffer.write(second, bytes(2), 0, 1))

        assertEquals("first", buffer.awaitNextGeneration(0L))
        assertEquals(ProgressiveTeeBuffer.END_OF_GENERATION, buffer.read(ByteArray(4), 0, 4, 0L))
        assertEquals("second", buffer.awaitNextGeneration(0L))
        assertArrayEquals(bytes(2), buffer.readAvailable())
    }

    @Test(timeout = 5_000L)
    fun overflowInvalidatesTheBufferWithoutBlockingTheWriter() {
        val buffer = ProgressiveTeeBuffer<String>(8)
        val generation = buffer.beginGeneration("first")
        assertEquals(ProgressiveTeeBuffer.WriteResult.ACCEPTED, buffer.write(generation, ByteArray(6), 0, 6))
        // 读方一个字节都没读：6 + 3 > 8，写方立即得到溢出，不等读方
        assertEquals(ProgressiveTeeBuffer.WriteResult.OVERFLOW, buffer.write(generation, ByteArray(3), 0, 3))
        assertEquals(ProgressiveTeeBuffer.WriteResult.UNAVAILABLE, buffer.write(generation, ByteArray(1), 0, 1))
        assertEquals(ProgressiveTeeBuffer.NO_GENERATION, buffer.beginGeneration("second"))
        // 读方也立即得到不可用，不会等满超时
        assertNull(buffer.awaitNextGeneration(60_000L))
        assertEquals(ProgressiveTeeBuffer.UNAVAILABLE, buffer.read(ByteArray(4), 0, 4, 60_000L))
    }

    @Test
    fun writesExactlyFillingTheCapacityAreAccepted() {
        val buffer = ProgressiveTeeBuffer<String>(8)
        val generation = buffer.beginGeneration("first")
        assertEquals(ProgressiveTeeBuffer.WriteResult.ACCEPTED, buffer.write(generation, ByteArray(8), 0, 8))
        assertEquals(8L, buffer.pendingBytes)
    }

    @Test
    fun ringWrapsAroundWithoutReorderingBytes() {
        val buffer = ProgressiveTeeBuffer<String>(8)
        val generation = buffer.beginGeneration("first")
        assertEquals("first", buffer.awaitNextGeneration(0L))
        buffer.write(generation, bytes(0, 1, 2, 3, 4, 5), 0, 6)
        assertArrayEquals(bytes(0, 1, 2, 3, 4, 5), buffer.readAvailable())
        // 写入跨过环尾：前 2 字节落在尾部，后 4 字节回到头部
        assertEquals(
            ProgressiveTeeBuffer.WriteResult.ACCEPTED,
            buffer.write(generation, bytes(6, 7, 8, 9, 10, 11), 0, 6),
        )
        assertArrayEquals(bytes(6, 7, 8, 9, 10, 11), buffer.readAvailable())
    }

    @Test(timeout = 5_000L)
    fun waitingReaderWakesWhenBytesArrive() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val generation = buffer.beginGeneration("first")
        assertEquals("first", buffer.awaitNextGeneration(0L))
        val readCount = AtomicInteger(Int.MIN_VALUE)
        val reader = Thread { readCount.set(buffer.read(ByteArray(4), 0, 4, 4_000L)) }
        reader.start()
        Thread.sleep(50L)
        buffer.write(generation, bytes(1, 2), 0, 2)
        reader.join()
        assertEquals(2, readCount.get())
    }

    @Test
    fun closedBufferIsUnavailable() {
        val buffer = ProgressiveTeeBuffer<String>(16)
        val generation = buffer.beginGeneration("first")
        buffer.close()
        assertEquals(ProgressiveTeeBuffer.WriteResult.UNAVAILABLE, buffer.write(generation, bytes(1), 0, 1))
        assertNull(buffer.awaitNextGeneration(0L))
        assertEquals(ProgressiveTeeBuffer.UNAVAILABLE, buffer.read(ByteArray(4), 0, 4, 0L))
    }

    @Test
    fun defaultCapacityIsHeapOver32ClampedTo4To8MiB() {
        val mib = 1024L * 1024L
        assertEquals(4 * 1024 * 1024, ProgressiveTeeBuffer.defaultCapacityBytes(64L * mib))
        assertEquals(6 * 1024 * 1024, ProgressiveTeeBuffer.defaultCapacityBytes(192L * mib))
        assertEquals(8 * 1024 * 1024, ProgressiveTeeBuffer.defaultCapacityBytes(512L * mib))
    }
}
