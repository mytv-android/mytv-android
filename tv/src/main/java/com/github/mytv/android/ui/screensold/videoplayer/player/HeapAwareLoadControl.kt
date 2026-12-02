package com.github.mytv.android.ui.screensold.videoplayer.player

import android.annotation.SuppressLint
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.PlayerIdAwareAllocator
import java.util.function.LongSupplier

/**
 * 按实时堆余量决定能否继续加载的 LoadControl。
 *
 * Media3 的缓冲分配在 Java 堆上。缓冲上限不能在创建播放器时按当时的空闲堆一次算死：
 * 那一刻堆几乎是空的，算出来接近整条堆；之后堆被其他部分占用，或解码停摆、缓冲只进不出时，
 * 加载线程仍按那个数一路灌到 OOM。这里每次加载决策都重新读取堆余量，低于 [reserveBytes]
 * 就触发一次回收再判定，仍不足才停止加载；同时允许用已有缓冲起播，避免"不加载也不起播"。
 * RTSP 和正在加载的 HLS 分片不一定及时响应加载决策，因此分配每个采样块前还要检查硬上限。
 *
 * @param allocator 必须是 [delegate] 正在使用的分配器。池内空闲块仍占着堆，不能算作堆余量；
 *     堆紧张时丢弃这些缓存的引用，让 GC 可以回收。
 */
@UnstableApi
internal class HeapAwareLoadControl(
    private val delegate: LoadControl,
    private val allocator: DefaultAllocator,
    private val maxBufferBytes: Int = maximumBufferBytes(Runtime.getRuntime().maxMemory()),
    private val reserveBytes: Long = (Runtime.getRuntime().maxMemory() / 8).coerceAtLeast(8L * MIB),
    // release(AllocationNode) 禁止分配对象；使用 primitive long，避免每次检查时装箱。
    private val freeHeapBytes: LongSupplier = LongSupplier {
        val runtime = Runtime.getRuntime()
        runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory()
    },
    // 显式回收入口；单测替换掉，避免真的触发全量 GC。
    private val forceGc: () -> Unit = { System.gc() },
    // 渐进式直播领先字幕的起播门槛；未打开时不影响起播判断。
    private val startGate: AheadStartBufferGate? = null,
) : LoadControl {

    /**
     * 当前源单独要求的起播缓冲（毫秒），0 表示只看 delegate 的门槛。
     * 分组级参数 EXOBM 只对当前频道生效，做成运行期可改的，换台时不必重建播放器。
     */
    @Volatile
    var sourceStartBufferMs: Int = 0
        set(value) {
            // 与建播放器时的钳制保持一致，门槛不能超过预载上限，否则永远等不到起播。
            field = value.coerceIn(0, MAX_PREFETCH_MS)
        }

    // 多个音视频加载线程、多个 MediaPeriod 必须共同检查同一份预算。
    // 不持有 DefaultAllocator 的锁调用 playerAllocator，避免与 release 的锁顺序相反。
    private val allocationLock = Any()
    private val headroomBytes: Long get() = reserveBytes + allocator.individualAllocationLength

    // 归还采样块的线程也会走到检查里，限频状态按 volatile 读写即可（多跑一次 GC 无副作用）。
    @Volatile
    private var lastForceGcMs = 0L

    @Volatile
    private var hasForcedGc = false

    // 最近一次加载决策；加载已停时起播门槛不再等（再等也攒不到门槛）。
    @Volatile
    private var lastContinueLoading = true

    private fun hasHeapHeadroom(): Boolean {
        if (freeHeapBytes.asLong >= headroomBytes) return true
        // 这里只调整空闲池的保留量，不改变 delegate 的加载目标或丢弃正在使用的采样块。
        allocator.setTargetBufferSize(0)
        // 目标已是 0 时，setTargetBufferSize 不会再 trim；期间归还的块也必须清理。
        allocator.trim()
        // trim 只丢引用。加载停住后进程不再分配，GC 不会自己跑，可回收的垃圾会一直被算成
        // 已占用，余量永远回不来（缓冲放空后一直停在 BUFFERING）。所以先回收再判定。
        forceGcIfDue()
        return freeHeapBytes.asLong >= headroomBytes
    }

    private fun forceGcIfDue() {
        val nowMs = System.nanoTime() / NANOS_PER_MILLI
        // 解码线程逐个归还采样块，真内存紧张时限频，避免反复全量 GC 卡顿。
        if (hasForcedGc && nowMs - lastForceGcMs < FORCE_GC_INTERVAL_MS) return
        lastForceGcMs = nowMs
        hasForcedGc = true
        forceGc()
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val shouldContinue = delegate.shouldContinueLoading(parameters)
        // 缓冲已满时也要检查并清理空闲池，不能被 delegate 的 false 短路。
        return (hasHeapHeadroom() && shouldContinue).also { lastContinueLoading = it }
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val hasHeadroom = hasHeapHeadroom()
        val sourceStartBufferUs = sourceStartBufferMs * 1000L
        // 起播门槛取 delegate 与当前源要求两者的较大值：换台只改源门槛，播放器不用重建。
        // 加载已停（字节预算或堆余量先满）时必须放行，否则高码率源会一直等这个门槛，
        // 直到卡缓冲看门狗超时——与 aheadStartGate 的逃生口同理。
        val reachSourceGate = !lastContinueLoading || sourceStartBufferUs <= 0L ||
            parameters.bufferedDurationUs >= sourceStartBufferUs
        val delegateAllows = delegate.shouldStartPlayback(parameters) &&
            reachSourceGate &&
            aheadStartGateAllows(
                startGate?.thresholdUs(parameters),
                parameters.bufferedDurationUs,
                lastContinueLoading,
            )
        return delegateAllows || (parameters.bufferedDurationUs > 0 && !hasHeadroom)
    }

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    // 本地 Media3 的预加载转移会检查这个内部接口，包装后仍需透传 PlayerId。
    @SuppressLint("RestrictedApi")
    override fun getAllocator(playerId: PlayerId): Allocator {
        val playerAllocator = delegate.getAllocator(playerId)
        return object : Allocator by playerAllocator, PlayerIdAwareAllocator {
            override fun setPlayerId(playerId: PlayerId) {
                (playerAllocator as? PlayerIdAwareAllocator)?.setPlayerId(playerId)
            }

            override fun getTotalBytesAllocated(): Int = playerAllocator.totalBytesAllocated

            override fun allocate(): Allocation = synchronized(allocationLock) {
                val blockBytes = allocator.individualAllocationLength
                // 复用 byte[] 仍会创建采样队列节点和记账条目，不能跳过真实堆余量检查。
                if (!hasHeapHeadroom()) {
                    throw PlaybackBufferLimitException("Media3 heap reserve reached: $reserveBytes bytes")
                }
                if (allocator.totalBytesAllocated.toLong() + blockBytes > maxBufferBytes) {
                    throw PlaybackBufferLimitException("Media3 sample buffer limit: $maxBufferBytes bytes")
                }
                // 保留 DefaultLoadControl 的按 PlayerId 记账，不能直接调用底层 allocator。
                playerAllocator.allocate()
            }

            override fun release(allocation: Allocation) {
                playerAllocator.release(allocation)
                hasHeapHeadroom()
            }

            override fun release(allocationNode: Allocator.AllocationNode) {
                playerAllocator.release(allocationNode)
                hasHeapHeadroom()
            }
        }
    }

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = hasHeapHeadroom() &&
        allocator.totalBytesAllocated < targetBufferBytes(Runtime.getRuntime().maxMemory()) &&
        delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    companion object {
        private const val MIB = 1024 * 1024
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val FORCE_GC_INTERVAL_MS = 1_000L

        // 预载上限与起播门槛解耦并封顶 30 秒：设为 0 时上限不能退化成 0，也不做更多预载。
        internal const val MAX_PREFETCH_MS = 30_000

        // 高码率直播需要足够的网络抖动余量；预算随堆上限增长，仍由实时余量保护提前限流。
        internal fun targetBufferBytes(maxHeapBytes: Long): Int =
            (maxHeapBytes / 4).coerceIn(4L * MIB, 128L * MIB).toInt()

        internal fun maximumBufferBytes(maxHeapBytes: Long): Int {
            val targetBytes = targetBufferBytes(maxHeapBytes)
            // 已开始的分片可超出加载目标，但额外预算最多 32 MiB，不再直接翻倍。
            return targetBytes + (targetBytes / 2).coerceAtMost(32 * MIB)
        }

        /**
         * 暂停时最多能缓冲多久（毫秒）：加载停在预载上限 [MAX_PREFETCH_MS] 或字节预算 [targetBufferBytes]
         * 先到的那个，字节按码率折成时长。码率不知道时只看预载上限。融合频道判断「偏移过大」用。
         */
        internal fun holdCapacityMs(bitrateBps: Long?, maxHeapBytes: Long): Long {
            val byBytesMs = bitrateBps?.takeIf { it > 0 }
                ?.let { targetBufferBytes(maxHeapBytes).toLong() * 8_000L / it }
                ?: Long.MAX_VALUE
            return minOf(MAX_PREFETCH_MS.toLong(), byBytesMs)
        }

        fun create(
            requestedStartBufferMs: Long,
            startGate: AheadStartBufferGate? = null,
        ): HeapAwareLoadControl {
            val startBufferMs = requestedStartBufferMs.coerceIn(0L, 30_000L).toInt()
            val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
            val maxHeapBytes = Runtime.getRuntime().maxMemory()
            val targetBytes = targetBufferBytes(maxHeapBytes)
            val delegate = DefaultLoadControl.Builder()
                .setAllocator(allocator)
                .setBufferDurationsMs(
                    startBufferMs,
                    MAX_PREFETCH_MS,
                    startBufferMs,
                    startBufferMs,
                )
                .setTargetBufferBytes(targetBytes)
                .setPlayerTargetBufferBytes(PlayerId.PRELOAD.name, targetBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
            return HeapAwareLoadControl(
                delegate,
                allocator,
                maxBufferBytes = maximumBufferBytes(maxHeapBytes),
                startGate = startGate,
            )
        }

        fun isBufferLimitError(error: Throwable): Boolean {
            var cause: Throwable? = error
            while (cause != null) {
                if (cause is PlaybackBufferLimitException) return true
                cause = cause.cause
            }
            return false
        }
    }
}

/** Loader 将此异常转成播放错误，在堆耗尽之前结束本轮加载。 */
internal class PlaybackBufferLimitException(message: String) : IllegalStateException(message)
