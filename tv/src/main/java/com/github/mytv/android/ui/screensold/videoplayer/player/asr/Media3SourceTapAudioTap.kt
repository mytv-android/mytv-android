package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Logger

@UnstableApi
class Media3SourceTapAudioTap(
    private val baseFactory: DataSource.Factory,
    private val scope: CoroutineScope,
    private val playerPositionUsProvider: () -> Long = { 0L },
) : DataSource.Factory, AudioTap {

    private val logger = Logger.create("Media3SourceTapAudioTap")
    private val _frames = MutableSharedFlow<AudioFrame>(
        replay = 0, extraBufferCapacity = 64,
    )
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    private val segmentChannel = Channel<ByteArray>(Channel.UNLIMITED)
    private var decodeJob: Job? = null

    // PTS rebasing: MediaExtractor returns raw PES PTS (per-segment baseline),
    // which doesn't match the player's currentPosition timebase. Learn an offset
    // on first frame so the rebased PTS lives in the same space as the values
    // passed to triggerCurrentPosition (player position in microseconds).
    @Volatile
    private var ptsOffsetUs: Long = Long.MIN_VALUE

    @Volatile
    private var lastRawPtsUs: Long = Long.MIN_VALUE

    @Volatile
    private var lastRebasedPtsUs: Long = Long.MIN_VALUE

    private fun rebasePts(rawPts: Long): Long {
        if (ptsOffsetUs == Long.MIN_VALUE) {
            ptsOffsetUs = rawPts - playerPositionUsProvider()
        }
        if (lastRawPtsUs != Long.MIN_VALUE && rawPts < lastRawPtsUs) {
            // 每个 HLS 分片单独交给 MediaExtractor 时，部分流的 presentationTimeUs
            // 会在分片内重新从小值开始。继续沿用首分片 offset 会把后续分片映射回
            // 旧时间段，导致 ptsStore 反复命中前几条字幕；回绕时重新锚定 offset。
            val nextPtsUs = lastRebasedPtsUs + ESTIMATED_FRAME_STEP_US
            ptsOffsetUs = rawPts - nextPtsUs
        }
        val result = rawPts - ptsOffsetUs
        lastRawPtsUs = rawPts
        lastRebasedPtsUs = result
        return result
    }

    override fun createDataSource(): DataSource =
        TeeDataSource(baseFactory.createDataSource()) { segmentBytes ->
            segmentChannel.trySend(segmentBytes)
        }

    override fun start() {
        decodeJob = scope.launch(Dispatchers.IO) {
            for (segmentBytes in segmentChannel) {
                if (!isActive) break
                try {
                    decodeSegment(segmentBytes)
                } catch (e: Exception) {
                    logger.e("Segment decode failed: ${e.message}")
                }
            }
        }
    }

    override fun close() {
        decodeJob?.cancel()
        decodeJob = null
        segmentChannel.close()
    }

    private suspend fun decodeSegment(segmentBytes: ByteArray) {
        MediaSegmentAudioDecoder.decodeSegment(
            segmentBytes = segmentBytes,
            initSegmentBytes = null,
            ptsMapper = ::rebasePts,
        ) { frame ->
            _frames.tryEmit(frame)
        }
    }

    companion object {
        private const val ESTIMATED_FRAME_STEP_US = 20_000L
    }
}
