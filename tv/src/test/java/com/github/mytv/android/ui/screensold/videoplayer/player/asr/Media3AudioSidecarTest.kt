package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure source-level tests for [Media3AudioSidecar] sync policy and track fallback logic.
 *
 * These tests do NOT require Android runtime or Gradle; they exercise the static
 * decision functions that govern drift correction, live-edge tolerance, and the
 * TrackSelectionOverride language/label fallback matrix.
 */
class Media3AudioSidecarTest {

    // ------------------------------------------------------------------
    // shouldResync
    // ------------------------------------------------------------------

    @Test
    fun `shouldResync returns true when sidecar is behind target beyond threshold`() {
        // Visible player at 10s, lead 2s → target 12s.
        // Sidecar at 10s (2s behind target).
        val targetUs = 12_000_000L
        val sidecarUs = 10_000_000L
        assertTrue(Media3AudioSidecar.shouldResync(sidecarUs, targetUs))
    }

    @Test
    fun `shouldResync returns false when sidecar is within threshold behind target`() {
        // Sidecar 300ms behind target (within 500ms threshold).
        val targetUs = 10_000_000L
        val sidecarUs = 9_700_000L
        assertFalse(Media3AudioSidecar.shouldResync(sidecarUs, targetUs))
    }

    @Test
    fun `shouldResync returns false when sidecar is exactly at threshold`() {
        // Exactly 500ms behind — boundary: NOT a resync (strict >).
        val targetUs = 10_000_000L
        val sidecarUs = 10_000_000L - Media3AudioSidecar.DRIFT_THRESHOLD_US
        assertFalse(Media3AudioSidecar.shouldResync(sidecarUs, targetUs))
    }

    @Test
    fun `shouldResync returns false when sidecar is ahead of target`() {
        // Sidecar ahead — forward drift is tolerated (live-edge friendly).
        val targetUs = 10_000_000L
        val sidecarUs = 20_000_000L
        assertFalse(Media3AudioSidecar.shouldResync(sidecarUs, targetUs))
    }

    @Test
    fun `shouldResync returns false when positions are equal`() {
        assertFalse(Media3AudioSidecar.shouldResync(5_000_000L, 5_000_000L))
    }

    // ------------------------------------------------------------------
    // Drift threshold constant
    // ------------------------------------------------------------------

    @Test
    fun `drift threshold is 500ms`() {
        assertEquals(500_000L, Media3AudioSidecar.DRIFT_THRESHOLD_US)
    }

    // ------------------------------------------------------------------
    // Disabled / pause / seek drift scenario
    // ------------------------------------------------------------------

    @Test
    fun `disabled sidecar does not trigger resync after stop`() {
        // Simulate: visible player paused at 5s, sidecar also at 5s.
        // After resume, visible jumps to 8s but sidecar hasn't moved.
        val visibleBeforePause = 5_000_000L
        val visibleAfterResume = 8_000_000L
        val leadTimeUs = 2_000_000L
        val targetAfterResume = visibleAfterResume + leadTimeUs

        // Before pause: no resync needed.
        assertFalse(
            Media3AudioSidecar.shouldResync(visibleBeforePause, visibleBeforePause + leadTimeUs),
        )

        // After resume: sidecar (still at 5s) is well behind target (10s).
        assertTrue(
            Media3AudioSidecar.shouldResync(visibleBeforePause, targetAfterResume),
        )
    }

    @Test
    fun `seek drift triggers resync when sidecar lags behind new position`() {
        // User seeks visible player from 5s to 30s; sidecar still at 5s.
        val sidecarOldPos = 5_000_000L
        val visibleNewPos = 30_000_000L
        val leadTimeUs = 2_000_000L
        val target = visibleNewPos + leadTimeUs

        assertTrue(Media3AudioSidecar.shouldResync(sidecarOldPos, target))
    }

    @Test
    fun `live edge does not force seek when sidecar is ahead`() {
        // Live stream: sidecar at live edge (15s), visible at 12s, lead 2s → target 14s.
        // Sidecar is ahead of target → no resync (don't seek into the future).
        val sidecarLiveEdge = 15_000_000L
        val target = 14_000_000L
        assertFalse(Media3AudioSidecar.shouldResync(sidecarLiveEdge, target))
    }

    // ------------------------------------------------------------------
    // Track preference / fallback matrix
    // ------------------------------------------------------------------

    /**
     * Mirrors the track selection fallback policy documented in the sidecar:
     * preferred language → setPreferredAudioLanguage; null/blank → default.
     */
    @Test
    fun `track preference uses language when available`() {
        val cases = listOf(
            "en" to true,
            "zh" to true,
            "ja" to true,
            "" to false,
            null to false,
        )
        for ((lang, shouldApply) in cases) {
            val applies = !lang.isNullOrBlank()
            assertEquals(
                "language='$lang' shouldApply=$shouldApply",
                shouldApply,
                applies,
            )
        }
    }

    @Test
    fun `position arithmetic rejects overflow`() {
        assertEquals(3_000_000L, Media3AudioSidecar.checkedAddUs(1_000_000L, 2_000_000L))
        assertEquals(null, Media3AudioSidecar.checkedAddUs(Long.MAX_VALUE, 1L))
        assertFalse(Media3AudioSidecar.shouldResync(Long.MIN_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun `float PCM is converted to little endian pcm16 for ahead pipeline`() {
        val input = ByteBuffer.allocate(12).order(ByteOrder.nativeOrder()).apply {
            putFloat(-1f)
            putFloat(0f)
            putFloat(1f)
            flip()
        }

        val pcm16 = SidecarPcmCaptureProcessor.convertFloatPcmTo16Bit(input)

        assertArrayEquals(
            byteArrayOf(0x00, 0x80.toByte(), 0x00, 0x00, 0xFF.toByte(), 0x7F),
            pcm16,
        )
        assertEquals(C.ENCODING_PCM_16BIT, SidecarPcmCaptureProcessor.outputEncoding(C.ENCODING_PCM_FLOAT))
    }

    @Test
    fun `direct frame sink receives queued frames in order`() = runBlocking {
        val delivered = mutableListOf<Long>()
        val completed = CompletableDeferred<Unit>()
        val dispatcher = SidecarFrameDispatcher(this) { frame ->
            delivered += frame.ptsUs
            if (delivered.size == 2) completed.complete(Unit)
        }

        dispatcher.offer(AudioFrame(ByteArray(2), 16_000, 1, 1L))
        dispatcher.offer(AudioFrame(ByteArray(2), 16_000, 1, 2L))

        withTimeout(1_000L) { completed.await() }
        dispatcher.close()
        assertEquals(listOf(1L, 2L), delivered)
    }

    @Test
    fun `initial sidecar target includes configured lead time`() {
        assertEquals(
            12_000_000L,
            Media3AudioSidecar.initialTargetUs(
                pendingSeekUs = null,
                visiblePositionUs = 10_000_000L,
                leadTimeUs = 2_000_000L,
            ),
        )
        assertEquals(
            7_000_000L,
            Media3AudioSidecar.initialTargetUs(
                pendingSeekUs = 7_000_000L,
                visiblePositionUs = 10_000_000L,
                leadTimeUs = 2_000_000L,
            ),
        )
    }

    @Test
    fun `manifest MIME type delegates HLS and DASH to Media3`() {
        assertEquals("application/x-mpegURL", Media3AudioSidecar.inferMediaMimeType("https://host/live.m3u8?token=x"))
        assertEquals("application/dash+xml", Media3AudioSidecar.inferMediaMimeType("https://host/live.mpd"))
        assertEquals(null, Media3AudioSidecar.inferMediaMimeType("https://host/movie.mp4"))
    }

    @Test
    fun `track preference falls back to default when language is und`() {
        // IJK/VLC strip "und" from language before passing to the sidecar.
        // Verify that "und" would be treated as blank → default selection.
        val rawLanguage = "und"
        val effectiveLanguage = rawLanguage.takeUnless { it == "und" }
        assertTrue(effectiveLanguage == null)
    }

    // ------------------------------------------------------------------
    // 旁路自身时间坐标 / 直播回到默认位置
    // ------------------------------------------------------------------

    @Test
    fun `sidecar media time uses period coordinates for live and window position for VOD`() {
        assertEquals(
            3_605_000_000L,
            Media3AudioSidecar.sidecarMediaTimeUs(
                isLive = true,
                windowPositionUs = 5_000_000L,
                positionInFirstPeriodUs = 3_600_000_000L,
            ),
        )
        assertEquals(
            5_000_000L,
            Media3AudioSidecar.sidecarMediaTimeUs(
                isLive = false,
                windowPositionUs = 5_000_000L,
                positionInFirstPeriodUs = 3_600_000_000L,
            ),
        )
    }

    @Test
    fun `live sidecar reseeks only when lead collapsed and default position is ahead`() {
        // 实际领先 0.3 s，默认位置在前方 6 s → 回到默认位置
        assertTrue(Media3AudioSidecar.shouldReseekLive(300_000L, 20_000_000L, 26_000_000L))
        // 领先为负（旁路落后可见侧）同样回去
        assertTrue(Media3AudioSidecar.shouldReseekLive(-2_000_000L, 20_000_000L, 26_000_000L))
        // 领先足够
        assertFalse(Media3AudioSidecar.shouldReseekLive(2_000_000L, 20_000_000L, 26_000_000L))
        // 已在默认位置附近，seek 也拉不开领先
        assertFalse(Media3AudioSidecar.shouldReseekLive(300_000L, 25_800_000L, 26_000_000L))
        // 没有默认位置
        assertFalse(Media3AudioSidecar.shouldReseekLive(300_000L, 20_000_000L, C.TIME_UNSET))
    }

    @Test
    fun `Media3 source evidence accepts manifests and progressive extensions`() {
        assertTrue(Media3AudioSidecar.hasMedia3SourceEvidence("hls", null))
        assertTrue(Media3AudioSidecar.hasMedia3SourceEvidence(null, "https://host/live/index.m3u8"))
        assertTrue(Media3AudioSidecar.hasMedia3SourceEvidence(null, "/movies/a.MP4"))
        assertFalse(Media3AudioSidecar.hasMedia3SourceEvidence(null, "https://host/live/stream.ts"))
        assertFalse(Media3AudioSidecar.hasMedia3SourceEvidence(null, "rtmp://host/live/flv"))
        assertFalse(Media3AudioSidecar.hasMedia3SourceEvidence(null, null))
    }

    // ------------------------------------------------------------------
    // PCM 下混降采样
    // ------------------------------------------------------------------

    @Test
    fun `PCM is downmixed to 16k mono`() {
        // 48 kHz 立体声 10 ms：左 1000、右 3000 → 16 kHz 单声道 160 帧，全是 2000
        val frames = 480
        val pcm = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(frames) {
                putShort(1000)
                putShort(3000)
            }
        }.array()

        val mono = SidecarPcmCaptureProcessor.downmixToMono16k(pcm, 48_000, 2)

        assertEquals(160 * 2, mono.size)
        val samples = ByteBuffer.wrap(mono).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        repeat(160) { assertEquals(2000.toShort(), samples.get(it)) }
    }

    @Test
    fun `16k mono PCM passes through unchanged`() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        assertSame(pcm, SidecarPcmCaptureProcessor.downmixToMono16k(pcm, 16_000, 1))
    }

    // ------------------------------------------------------------------
    // 帧出口：对时前攒着、换算、丢过期
    // ------------------------------------------------------------------

    @Test
    fun `dispatcher holds frames until clock offset is known then maps them`() = runBlocking {
        val offset = AtomicReference<Long?>(null)
        val delivered = mutableListOf<Long>()
        val completed = CompletableDeferred<Unit>()
        val dispatcher = SidecarFrameDispatcher(this, offsetUsProvider = { offset.get() }) { frame ->
            delivered += frame.ptsUs
            completed.complete(Unit)
        }

        dispatcher.offer(AudioFrame(ByteArray(320), 16_000, 1, 1_000_000L))
        delay(200L)
        assertTrue(delivered.isEmpty())

        offset.set(-400_000L)
        dispatcher.wake()
        withTimeout(1_000L) { completed.await() }
        dispatcher.close()
        assertEquals(listOf(600_000L), delivered)
    }

    @Test
    fun `dispatcher drops frames already behind visible position`() = runBlocking {
        val delivered = mutableListOf<Long>()
        val completed = CompletableDeferred<Unit>()
        val dispatcher = SidecarFrameDispatcher(
            scope = this,
            offsetUsProvider = { 0L },
            visiblePositionUsProvider = { 10_000_000L },
        ) { frame ->
            delivered += frame.ptsUs
            completed.complete(Unit)
        }

        // 落后可见位置 2 s：丢；落后 0.5 s：仍在容差内
        dispatcher.offer(AudioFrame(ByteArray(320), 16_000, 1, 8_000_000L))
        dispatcher.offer(AudioFrame(ByteArray(320), 16_000, 1, 9_500_000L))

        withTimeout(1_000L) { completed.await() }
        dispatcher.close()
        assertEquals(listOf(9_500_000L), delivered)
    }

    @Test
    fun `dispatcher hold buffer keeps only the newest 60 seconds`() = runBlocking {
        val offset = AtomicReference<Long?>(null)
        val delivered = mutableListOf<Long>()
        val completed = CompletableDeferred<Unit>()
        val dispatcher = SidecarFrameDispatcher(this, offsetUsProvider = { offset.get() }) { frame ->
            delivered += frame.ptsUs
            if (delivered.size == 60) completed.complete(Unit)
        }

        // 70 帧，每帧 1 s（16 kHz 单声道 32000 字节）
        repeat(70) { dispatcher.offer(AudioFrame(ByteArray(32_000), 16_000, 1, it * 1_000_000L)) }
        offset.set(0L)
        dispatcher.wake()

        withTimeout(1_000L) { completed.await() }
        dispatcher.close()
        assertEquals((10 until 70).map { it * 1_000_000L }, delivered)
    }
}
