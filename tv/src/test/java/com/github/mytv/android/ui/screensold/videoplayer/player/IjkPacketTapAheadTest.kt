package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IjkPacketTapAheadTest {
    /** 原生旁路每 100 ms 一帧：16 kHz 单声道 s16 = 3200 字节 */
    private fun chunk() = ByteArray(3_200)

    private fun IjkPacketTapFrameBuffer.offerAt(ptsUs: Long) = offer(chunk(), ptsUs)

    @Test
    fun takeFeedsOnlyUpToPlaybackPositionPlusLead() {
        val buffer = IjkPacketTapFrameBuffer()
        for (i in 0 until 10) buffer.offerAt(i * 100_000L)

        val taken = generateSequence { buffer.take(positionUs = 0L, leadUs = 300_000L) }.map { it.ptsUs }.toList()
        assertEquals(listOf(0L, 100_000L, 200_000L, 300_000L), taken)

        // 播放位置推进，节流上限跟着放开（200 ms + 250 ms：放出 400 ms 那帧，500 ms 那帧继续等）
        assertEquals(400_000L, buffer.take(positionUs = 200_000L, leadUs = 250_000L)?.ptsUs)
        assertNull(buffer.take(positionUs = 200_000L, leadUs = 250_000L))
    }

    @Test
    fun takeDropsFramesMoreThanOneSecondBehindPlayback() {
        val buffer = IjkPacketTapFrameBuffer()
        for (i in 0 until 10) buffer.offerAt(i * 100_000L)

        // 位置 2 s：结束于 1 s 之前的帧（0.0 ~ 0.8 s 起始）来不及显示，丢掉；0.9 s 那帧正好结束于 1 s，保留
        assertEquals(900_000L, buffer.take(positionUs = 2_000_000L, leadUs = 0L)?.ptsUs)
        assertNull(buffer.take(positionUs = 2_000_000L, leadUs = 0L))
        assertEquals(0L, buffer.bufferedDurationUs)
    }

    @Test
    fun negativeLeadIsTreatedAsZero() {
        val buffer = IjkPacketTapFrameBuffer()
        buffer.offerAt(1_000_000L)

        assertNull(buffer.take(positionUs = 900_000L, leadUs = -500_000L))
        assertEquals(1_000_000L, buffer.take(positionUs = 1_000_000L, leadUs = -500_000L)?.ptsUs)
    }

    @Test
    fun bufferIsBoundedByDurationDroppingOldest() {
        val buffer = IjkPacketTapFrameBuffer(maxBufferedUs = 1_000_000L)
        for (i in 0 until 15) buffer.offerAt(i * 100_000L)

        assertEquals(1_000_000L, buffer.bufferedDurationUs)
        assertEquals(500_000L, buffer.take(positionUs = 500_000L, leadUs = 10_000_000L)?.ptsUs)
        assertEquals(120_000_000L, IJK_PACKET_TAP_MAX_BUFFER_US)
    }

    @Test
    fun backwardJumpOverOneSecondStartsNewTimeline() {
        val buffer = IjkPacketTapFrameBuffer()
        buffer.offerAt(2_000_000L)
        buffer.offerAt(2_100_000L)
        // 小幅倒退（< 1 s）照常入队
        buffer.offerAt(1_500_000L)
        assertEquals(300_000L, buffer.bufferedDurationUs)

        // 倒退超过 1 s：换了时间轴，旧帧作废
        buffer.offerAt(300_000L)
        assertEquals(100_000L, buffer.bufferedDurationUs)
        assertEquals(300_000L, buffer.take(positionUs = 300_000L, leadUs = 0L)?.ptsUs)
    }

    @Test
    fun seekDropsOldPositionResidueUntilNewTimelineArrives() {
        val buffer = IjkPacketTapFrameBuffer()
        buffer.offerAt(10_000_000L)

        buffer.clear(seekTargetUs = 60_000_000L)
        assertEquals(0L, buffer.bufferedDurationUs)
        // seek 前旧位置的残留（早于目标 15 s 以上）丢掉
        buffer.offerAt(30_000_000L)
        assertEquals(0L, buffer.bufferedDurationUs)
        // 关键帧落点可能早于目标几秒：15 s 以内照收
        buffer.offerAt(58_000_000L)
        buffer.offerAt(58_100_000L)
        assertEquals(58_000_000L, buffer.take(positionUs = 58_000_000L, leadUs = 0L)?.ptsUs)

        // 新时间轴的第一帧到了之后不再按 seek 目标过滤
        buffer.offerAt(20_000_000L)
        assertEquals(20_000_000L, buffer.take(positionUs = 20_000_000L, leadUs = 0L)?.ptsUs)
    }

    @Test
    fun invalidFramesAreIgnoredAndLivenessResetsOnlyOnRequest() {
        val buffer = IjkPacketTapFrameBuffer()
        buffer.offer(chunk(), Long.MIN_VALUE)
        buffer.offer(ByteArray(0), 0L)
        assertFalse(buffer.hasReceivedFrame)
        assertEquals(0L, buffer.bufferedDurationUs)

        buffer.offerAt(0L)
        assertTrue(buffer.hasReceivedFrame)

        // seek 只清帧：旁路仍在出声
        buffer.clear(seekTargetUs = 5_000_000L)
        assertTrue(buffer.hasReceivedFrame)

        // 换音轨：原生旁路换了解码器，重新等新音轨出声
        buffer.clear(resetLiveness = true)
        assertFalse(buffer.hasReceivedFrame)
    }

    @Test
    fun livenessCountsOnlyPlayingTimeAndStopsAtFirstFrame() {
        val liveness = IjkPacketTapLiveness(timeoutMs = 8_000L)

        assertEquals(IjkPacketTapLiveness.State.WAITING, liveness.advance(30_000L, isPlaying = false, frameReceived = false))
        assertEquals(IjkPacketTapLiveness.State.WAITING, liveness.advance(7_999L, isPlaying = true, frameReceived = false))
        assertEquals(IjkPacketTapLiveness.State.ALIVE, liveness.advance(5_000L, isPlaying = true, frameReceived = true))
        // 终态：出过声就不再判不出声
        assertEquals(IjkPacketTapLiveness.State.ALIVE, liveness.advance(60_000L, isPlaying = true, frameReceived = false))
    }

    @Test
    fun livenessTimesOutAfterEightSecondsOfPlaybackWithoutFrames() {
        val liveness = IjkPacketTapLiveness()

        assertEquals(IjkPacketTapLiveness.State.WAITING, liveness.advance(4_000L, isPlaying = true, frameReceived = false))
        assertEquals(IjkPacketTapLiveness.State.WAITING, liveness.advance(-1_000L, isPlaying = true, frameReceived = false))
        assertEquals(IjkPacketTapLiveness.State.SILENT, liveness.advance(4_000L, isPlaying = true, frameReceived = false))
        // 终态：判了不出声，迟到的帧不再翻案（已改用其他来源）
        assertEquals(IjkPacketTapLiveness.State.SILENT, liveness.advance(100L, isPlaying = true, frameReceived = true))
        assertEquals(8_000L, IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS)
    }

    @Test
    fun silentTapFallsBackToSidecarWhenEligibleElseDecodeStage() {
        assertEquals(IjkPacketTapFallback.MEDIA3_SIDECAR, ijkPacketTapSilentFallback(sidecarAvailable = true))
        assertEquals(IjkPacketTapFallback.DECODE_STAGE, ijkPacketTapSilentFallback(sidecarAvailable = false))
    }

    @Test
    fun packetTapIsPreferredOnlyInSourceTapModeWithAsrEnabled() {
        assertTrue(isIjkPacketTapPreferred(sourceTapPreferred = true, asrEnabled = true))
        assertFalse(isIjkPacketTapPreferred(sourceTapPreferred = true, asrEnabled = false))
        assertFalse(isIjkPacketTapPreferred(sourceTapPreferred = false, asrEnabled = true))
    }

    @Test
    fun realtimeLiveSourcesAreMulticastStreamingProtocolsAndManifestlessHttp() {
        assertTrue(isIjkRealtimeLiveSource("rtp://239.1.1.1:5000", media3SourceEvidence = false))
        assertTrue(isIjkRealtimeLiveSource("udp://@239.1.1.1:5000", media3SourceEvidence = false))
        assertTrue(isIjkRealtimeLiveSource("rtsp://10.0.0.1/live", media3SourceEvidence = false))
        assertTrue(isIjkRealtimeLiveSource("RTMP://example.com/live/1", media3SourceEvidence = false))
        assertTrue(isIjkRealtimeLiveSource("srt://example.com:9000", media3SourceEvidence = false))
        // udpxy / rtp2httpd 转出的 HTTP-TS
        assertTrue(isIjkRealtimeLiveSource("http://192.168.1.1:4022/rtp/239.1.1.1:5000", media3SourceEvidence = false))
        // HLS / DASH / 点播文件：读线程自己能读到前面去
        assertFalse(isIjkRealtimeLiveSource("https://example.com/live.m3u8", media3SourceEvidence = true))
        assertFalse(isIjkRealtimeLiveSource("http://example.com/movie.mp4", media3SourceEvidence = true))
        assertFalse(isIjkRealtimeLiveSource("file:///sdcard/a.ts", media3SourceEvidence = false))
        assertFalse(isIjkRealtimeLiveSource("not a url", media3SourceEvidence = false))
    }

    @Test
    fun bufferOptionsReadAheadLeadPlusMarginForAllProtocols() {
        val options = ijkPacketTapBufferOptions(leadMs = 3_000L, realtimeLive = false)

        // (3000 + 500 + 2000) ms × 60 包/秒
        assertEquals(330L, options.minFrames)
        assertNull(options.highWaterMarkMs)
    }

    @Test
    fun realtimeBufferOptionsHoldStartAndRebufferAtLeadPlusMargin() {
        val options = ijkPacketTapBufferOptions(leadMs = 3_000L, realtimeLive = true)

        assertEquals(3_500L, options.highWaterMarkMs)
        assertEquals(330L, options.minFrames)
        // 停读前的缓冲时长（较慢那路最多 50 包/秒）不能先于水位卡住加载
        assertTrue(options.minFrames * 1_000L / 50L >= checkNotNull(options.highWaterMarkMs))

        val maxLead = ijkPacketTapBufferOptions(leadMs = 10_000L, realtimeLive = true)
        assertEquals(10_500L, maxLead.highWaterMarkMs)
        assertEquals(750L, maxLead.minFrames)
    }

    @Test
    fun bufferOptionsClampToNativeOptionRanges() {
        val zeroLead = ijkPacketTapBufferOptions(leadMs = -1_000L, realtimeLive = true)
        assertEquals(AHEAD_START_MARGIN_MS, zeroLead.highWaterMarkMs)
        assertEquals(150L, zeroLead.minFrames)

        val huge = ijkPacketTapBufferOptions(leadMs = 10_000_000L, realtimeLive = true)
        assertEquals(IJK_MAX_HIGH_WATER_MARK_MS, huge.highWaterMarkMs)
        assertEquals(IJK_MAX_MIN_FRAMES, huge.minFrames)
    }
}
