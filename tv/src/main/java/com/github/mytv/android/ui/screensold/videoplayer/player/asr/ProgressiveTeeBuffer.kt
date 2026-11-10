package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

/**
 * 渐进式直播旁路的字节交接环（单写单读）：写方是可见播放器的加载线程，只做一次内存拷贝、从不等待；
 * 读方是旁路解复用线程，读不到数据时才等。
 *
 * 可见播放器每次打开主地址（首次、重连、重试、重新准备）写方都调 [beginGeneration] 开一代，之后只收这一代的写入
 * （旧加载线程迟到的写入算过期，丢掉）。读方用 [awaitNextGeneration] 进入下一代（当前代没读完的字节一并跳过），
 * 在当前代内 [read]，读到下一代的起点返回 [END_OF_GENERATION]。
 *
 * 写不下（读方落后超过 [capacityBytes]）时整个环作废：内存立即释放，之后的写入与读取都返回不可用，
 * 由上层停掉旁路、回退渲染器取音。环形内存在第一次写入时才分配。线程安全。
 */
internal class ProgressiveTeeBuffer<M : Any>(val capacityBytes: Int) {

    enum class WriteResult {
        /** 已写入 */
        ACCEPTED,

        /** 不是当前代的写入（旧连接迟到），已丢弃 */
        STALE,

        /** 写不下：本次写入使环作废 */
        OVERFLOW,

        /** 环已作废或已关闭 */
        UNAVAILABLE,
    }

    private class Boundary<M>(val startTotal: Long, val meta: M)

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var ring: ByteArray? = null

    /** 累计写入 / 读出的字节数（环内位置 = 累计数 % 容量） */
    private var writeTotal = 0L
    private var readTotal = 0L
    private var producerGeneration = NO_GENERATION
    private var lastGenerationId = 0L

    /** 读方尚未进入的代次起点，按写入顺序排列 */
    private val boundaries = ArrayDeque<Boundary<M>>()
    private var unavailable = false

    /** 写方：开一代并返回代次号；环已作废时返回 [NO_GENERATION] */
    fun beginGeneration(meta: M): Long = lock.withLock {
        if (unavailable) return NO_GENERATION
        lastGenerationId++
        producerGeneration = lastGenerationId
        boundaries.addLast(Boundary(writeTotal, meta))
        changed.signalAll()
        producerGeneration
    }

    /** 写方：只拷贝、不等待 */
    fun write(generation: Long, data: ByteArray, offset: Int, length: Int): WriteResult = lock.withLock {
        if (unavailable) return WriteResult.UNAVAILABLE
        if (generation != producerGeneration) return WriteResult.STALE
        if (length <= 0) return WriteResult.ACCEPTED
        if (writeTotal - readTotal + length > capacityBytes) {
            invalidateLocked()
            return WriteResult.OVERFLOW
        }
        val target = ring ?: try {
            ByteArray(capacityBytes).also { ring = it }
        } catch (_: OutOfMemoryError) {
            // 分不出环形内存：与写不下同样处理（作废、回退），不把内存错误抛进可见播放器的加载线程
            invalidateLocked()
            return WriteResult.OVERFLOW
        }
        val start = (writeTotal % capacityBytes).toInt()
        val first = min(length, capacityBytes - start)
        System.arraycopy(data, offset, target, start, first)
        if (first < length) System.arraycopy(data, offset + first, target, 0, length - first)
        writeTotal += length
        changed.signalAll()
        WriteResult.ACCEPTED
    }

    /** 读方：进入下一代（跳过当前代剩下的字节）；超时、作废或关闭返回 null */
    fun awaitNextGeneration(timeoutMs: Long): M? {
        var remainingNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.lock()
        try {
            while (true) {
                if (unavailable) return null
                val next = boundaries.removeFirstOrNull()
                if (next != null) {
                    readTotal = next.startTotal
                    return next.meta
                }
                if (remainingNanos <= 0L) return null
                remainingNanos = changed.awaitNanos(remainingNanos)
            }
        } finally {
            lock.unlock()
        }
    }

    /**
     * 读方：读当前代。返回读到的字节数（> 0）；当前代已读完且下一代已开始返回 [END_OF_GENERATION]；
     * 环作废或关闭返回 [UNAVAILABLE]；[timeoutMs] 内没有数据返回 [TIMED_OUT]。[length] 须大于 0。
     */
    fun read(target: ByteArray, offset: Int, length: Int, timeoutMs: Long): Int {
        var remainingNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.lock()
        try {
            while (true) {
                if (unavailable) return UNAVAILABLE
                val limit = boundaries.firstOrNull()?.startTotal ?: writeTotal
                val available = limit - readTotal
                if (available > 0L) {
                    val source = checkNotNull(ring)
                    val count = min(length.toLong(), available).toInt()
                    val start = (readTotal % capacityBytes).toInt()
                    val first = min(count, capacityBytes - start)
                    System.arraycopy(source, start, target, offset, first)
                    if (first < count) System.arraycopy(source, 0, target, offset + first, count - first)
                    readTotal += count
                    return count
                }
                if (boundaries.isNotEmpty()) return END_OF_GENERATION
                if (remainingNanos <= 0L) return TIMED_OUT
                remainingNanos = changed.awaitNanos(remainingNanos)
            }
        } finally {
            lock.unlock()
        }
    }

    /** 已写入、尚未读出的字节数 */
    val pendingBytes: Long get() = lock.withLock { writeTotal - readTotal }

    /** 关闭：唤醒读方，释放内存；之后一律不可用 */
    fun close() {
        lock.withLock { invalidateLocked() }
    }

    private fun invalidateLocked() {
        unavailable = true
        ring = null
        boundaries.clear()
        changed.signalAll()
    }

    companion object {
        const val NO_GENERATION = -1L
        const val TIMED_OUT = 0
        const val END_OF_GENERATION = -1
        const val UNAVAILABLE = -2

        private const val MIB = 1024 * 1024

        /** 容量：堆上限 / 32，限定在 4–8 MB（8 Mbps 的流约能落后 4–8 秒） */
        fun defaultCapacityBytes(heapMaxBytes: Long = Runtime.getRuntime().maxMemory()): Int =
            (heapMaxBytes / 32).coerceIn(4L * MIB, 8L * MIB).toInt()
    }
}
