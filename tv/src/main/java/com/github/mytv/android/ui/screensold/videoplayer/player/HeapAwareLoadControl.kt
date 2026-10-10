package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * 按实时堆余量决定能否继续加载的 LoadControl。
 *
 * Media3 的缓冲分配在 Java 堆上。缓冲上限不能在创建播放器时按当时的空闲堆一次算死：
 * 那一刻堆几乎是空的，算出来接近整条堆；之后堆被其他部分占用，或解码停摆、缓冲只进不出时，
 * 加载线程仍按那个数一路灌到 OOM。这里每次加载决策都重新读取堆余量，低于 [reserveBytes]
 * 就停止加载；同时允许用已有缓冲起播，避免"不加载也不起播"。
 *
 * @param allocator 必须是 [delegate] 正在使用的分配器：它回收的空闲块留在池里、已占着堆，
 *     但可以直接复用，余量要把它算进去，否则会误判堆已满。
 */
@UnstableApi
internal class HeapAwareLoadControl(
    private val delegate: LoadControl,
    private val allocator: DefaultAllocator,
) : LoadControl {

    /** 留给解码器、UI、EPG 解析等其余部分的堆余量 */
    private val reserveBytes = Runtime.getRuntime().maxMemory() / 8

    private fun hasHeapHeadroom(): Boolean {
        val runtime = Runtime.getRuntime()
        val freeBytes = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory() +
            allocator.unusedBytesAllocated
        return freeBytes >= reserveBytes
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters) && hasHeapHeadroom()

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters) || !hasHeapHeadroom()

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)
}
