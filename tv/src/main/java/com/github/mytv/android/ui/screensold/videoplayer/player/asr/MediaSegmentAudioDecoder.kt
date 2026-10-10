package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive

object MediaSegmentAudioDecoder {
    suspend fun decodeSegment(
        segmentBytes: ByteArray,
        initSegmentBytes: ByteArray?,
        ptsMapper: (rawPtsUs: Long) -> Long,
        emitFrame: suspend (AudioFrame) -> Unit,
    ): Int {
        val mediaBytes = if (initSegmentBytes != null) initSegmentBytes + segmentBytes else segmentBytes
        if (!looksLikeSupportedMedia(mediaBytes)) return 0

        val extractor = MediaExtractor()
        val dataSource = object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position < 0 || position > Int.MAX_VALUE) return -1
                val pos = position.toInt()
                if (pos >= mediaBytes.size) return -1
                val available = mediaBytes.size - pos
                val toRead = minOf(size, available)
                System.arraycopy(mediaBytes, pos, buffer, offset, toRead)
                return toRead
            }
            override fun getSize(): Long = mediaBytes.size.toLong()
            override fun close() {}
        }

        try {
            extractor.setDataSource(dataSource)
        } catch (_: Exception) {
            extractor.release()
            return 0
        }

        val audioIdx = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }

        if (audioIdx == null) {
            extractor.release()
            return 0
        }

        extractor.selectTrack(audioIdx)
        val format = extractor.getTrackFormat(audioIdx)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: run {
            extractor.release()
            return 0
        }

        val codec = try {
            MediaCodec.createDecoderByType(mime).also {
                it.configure(format, null, null, 0)
                it.start()
            }
        } catch (_: Exception) {
            extractor.release()
            return 0
        }

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var emitted = 0

        try {
            val sampleRate = try {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } catch (_: Exception) {
                return 0
            }
            val channelCount = try {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } catch (_: Exception) {
                return 0
            }

            while (coroutineContext.isActive) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: continue
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outIdx = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (outIdx >= 0) {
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
                            val frame = AudioFrame(
                                data = pcm,
                                sampleRate = sampleRate,
                                channelCount = channelCount,
                                ptsUs = ptsMapper(info.presentationTimeUs),
                            )
                            codec.releaseOutputBuffer(outIdx, false)
                            emitFrame(frame)
                            emitted++
                        } else {
                            codec.releaseOutputBuffer(outIdx, false)
                        }
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            extractor.release()
        }
        return emitted
    }

    private fun looksLikeSupportedMedia(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val firstByte = bytes[0].toInt() and 0xFF
        if (firstByte == 0x47) return true
        if (bytes.size < 8) return false
        val boxType = String(bytes, 4, 4, Charsets.US_ASCII)
        return boxType == "moof" || boxType == "ftyp" || boxType == "styp"
    }
}
