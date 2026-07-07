package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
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
import top.yogiczy.mytv.core.data.utils.Logger
import kotlin.coroutines.coroutineContext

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
        // Quick check: TS segments start with 0x47 sync byte
        // Skip non-media data (playlists, encryption headers, etc.)
        if (segmentBytes.size < 4) return
        val firstByte = segmentBytes[0].toInt() and 0xFF
        if (firstByte != 0x47) {
            // Not a TS segment; could be m4s (fMP4) - check for ftyp/moof
            // fMP4 boxes start with a 4-byte size, then type like "ftyp" or "moof"
            if (segmentBytes.size >= 8) {
                val boxType = String(segmentBytes, 4, 4, Charsets.US_ASCII)
                if (boxType != "moof" && boxType != "ftyp") return
            } else {
                return
            }
        }

        val extractor = MediaExtractor()
        val dataSource = object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                val pos = position.toInt()
                if (pos >= segmentBytes.size) return -1
                val available = segmentBytes.size - pos
                val toRead = minOf(size, available)
                System.arraycopy(segmentBytes, pos, buffer, offset, toRead)
                return toRead
            }
            override fun getSize(): Long = segmentBytes.size.toLong()
            override fun close() {}
        }

        try {
            extractor.setDataSource(dataSource)
        } catch (_: Exception) {
            extractor.release()
            return
        }

        val audioIdx = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        }

        if (audioIdx == null) {
            extractor.release()
            return
        }

        extractor.selectTrack(audioIdx)
        val format = extractor.getTrackFormat(audioIdx)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: run {
            extractor.release()
            return
        }

        val codec = try {
            MediaCodec.createDecoderByType(mime).also {
                it.configure(format, null, null, 0)
                it.start()
            }
        } catch (_: Exception) {
            extractor.release()
            return
        }

        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val info = MediaCodec.BufferInfo()
        var inputDone = false

        try {
            while (coroutineContext.isActive) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: continue
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            codec.releaseOutputBuffer(outIdx, false)
                            break
                        }
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(outIdx) ?: run {
                                codec.releaseOutputBuffer(outIdx, false)
                                continue
                            }
                            val pcm = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(pcm)
                            _frames.tryEmit(AudioFrame(
                                data = pcm,
                                sampleRate = sampleRate,
                                channelCount = channelCount,
                                ptsUs = rebasePts(info.presentationTimeUs),
                            ))
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // Format change handled by output format
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            extractor.release()
        }
    }

    companion object {
        private const val ESTIMATED_FRAME_STEP_US = 20_000L
    }
}
