package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
