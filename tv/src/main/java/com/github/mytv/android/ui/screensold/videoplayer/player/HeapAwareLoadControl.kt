package com.github.mytv.android.ui.screensold.videoplayer.player

import android.annotation.SuppressLint
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.rtsp.RtspMediaSource.RtspBufferLimitException
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.PlayerIdAwareAllocator

/**
 * 按实时堆余量决定能否继续加载的 LoadControl。
 *
 * Media3 的缓冲分配在 Java 堆上。缓冲上限不能在创建播放器时按当时的空闲堆一次算死：
 * 那一刻堆几乎是空的，算出来接近整条堆；之后堆被其他部分占用，或解码停摆、缓冲只进不出时，
 * 加载线程仍按那个数一路灌到 OOM。这里每次加载决策都重新读取堆余量，低于 [reserveBytes]
 * 就停止加载；同时允许用已有缓冲起播，避免"不加载也不起播"。
 * RTSP 和正在加载的 HLS 分片不一定及时响应加载决策，因此分配每个采样块前还要检查硬上限。
 *
 * @param allocator 必须是 [delegate] 正在使用的分配器：它回收的空闲块留在池里、已占着堆，
 *     但可以直接复用，余量要把它算进去，否则会误判堆已满。
 */
@UnstableApi
internal class HeapAwareLoadControl(
    private val delegate: LoadControl,
    private val allocator: DefaultAllocator,
    private val maxBufferBytes: Int = maximumBufferBytes(Runtime.getRuntime().maxMemory()),
    private val reserveBytes: Long = (Runtime.getRuntime().maxMemory() / 8).coerceAtLeast(8L * MIB),
    private val freeHeapBytes: () -> Long = {
        val runtime = Runtime.getRuntime()
        runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory()
    },
) : LoadControl {

    // 多个音视频加载线程、多个 MediaPeriod 必须共同检查同一份预算。
    // 不持有 DefaultAllocator 的锁调用 playerAllocator，避免与 release 的锁顺序相反。
    private val allocationLock = Any()

    private fun hasHeapHeadroom(): Boolean =
        freeHeapBytes() + allocator.unusedBytesAllocated >= reserveBytes + allocator.individualAllocationLength

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters) && hasHeapHeadroom()

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters) ||
            (parameters.bufferedDurationUs > 0 && !hasHeapHeadroom())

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
                if (allocator.totalBytesAllocated.toLong() + blockBytes > maxBufferBytes) {
                    throw PlaybackBufferLimitException("Media3 sample buffer limit: $maxBufferBytes bytes")
                }
                // 池内已有块可以复用；只有创建新 byte[] 才需要额外堆余量。
                if (allocator.unusedBytesAllocated < blockBytes &&
                    freeHeapBytes() < reserveBytes + blockBytes
                ) {
                    throw PlaybackBufferLimitException("Media3 heap reserve reached: $reserveBytes bytes")
                }
                // 保留 DefaultLoadControl 的按 PlayerId 记账，不能直接调用底层 allocator。
                playerAllocator.allocate()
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

        // 高码率直播需要足够的网络抖动余量；预算随堆上限增长，仍由实时余量保护提前限流。
        internal fun targetBufferBytes(maxHeapBytes: Long): Int =
            (maxHeapBytes / 4).coerceIn(4L * MIB, 128L * MIB).toInt()

        internal fun maximumBufferBytes(maxHeapBytes: Long): Int {
            val targetBytes = targetBufferBytes(maxHeapBytes)
            // 已开始的分片可超出加载目标，但额外预算最多 32 MiB，不再直接翻倍。
            return targetBytes + (targetBytes / 2).coerceAtMost(32 * MIB)
        }

        fun create(requestedStartBufferMs: Long): HeapAwareLoadControl {
            val startBufferMs = requestedStartBufferMs.coerceIn(0L, 30_000L).toInt()
            val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
            val maxHeapBytes = Runtime.getRuntime().maxMemory()
            val targetBytes = targetBufferBytes(maxHeapBytes)
            val delegate = DefaultLoadControl.Builder()
                .setAllocator(allocator)
                .setBufferDurationsMs(
                    startBufferMs,
                    (startBufferMs * 5).coerceAtMost(30_000),
                    startBufferMs,
                    startBufferMs,
                )
                .setTargetBufferBytes(targetBytes)
                .setPlayerTargetBufferBytes(PlayerId.PRELOAD.name, targetBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
            return HeapAwareLoadControl(delegate, allocator, maxBufferBytes = maximumBufferBytes(maxHeapBytes))
        }

        fun isBufferLimitError(error: Throwable): Boolean {
            var cause: Throwable? = error
            while (cause != null) {
                if (cause is PlaybackBufferLimitException || cause is RtspBufferLimitException) return true
                cause = cause.cause
            }
            return false
        }
    }
}

/** Loader 将此异常转成播放错误，在堆耗尽之前结束本轮加载。 */
internal class PlaybackBufferLimitException(message: String) : IllegalStateException(message)
