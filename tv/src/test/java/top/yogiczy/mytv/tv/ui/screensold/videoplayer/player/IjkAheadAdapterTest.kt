package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.IjkNativePcmTap

class IjkAheadAdapterTest {
    @Test
    fun audioObservationPreservesNativeTrackMetadataAndLeavesHlsFieldsUnavailable() {
        val observation = IjkAudioTrackIdentity(
            nativeTrackId = "7",
            language = "fr",
            label = "French commentary",
            codec = "aac",
            channelCount = 2,
            bitrate = 128_000,
        ).toObservation(generation = 11L)

        assertNull(observation.playlistUri)
        assertNull(observation.audioGroupId)
        assertNull(observation.renditionName)
        assertEquals("7", observation.nativeTrackId)
        assertEquals("fr", observation.language)
        assertEquals("French commentary", observation.label)
        assertEquals("aac", observation.codec)
        assertEquals(2, observation.channelCount)
        assertEquals(128_000, observation.bitrate)
        assertEquals(11L, observation.generation)
    }

    @Test
    fun selectedTrackMetadataMapsToIdentityAndReducerReportsRealChanges() {
        val tracks = listOf(
            IjkAudioTrackMetadata(2, "fr", "French commentary", "aac", 2, 128_000),
            IjkAudioTrackMetadata(3, "en", "English", "ac3", 6, 384_000),
        )

        val selected = selectedIjkAudioTrackIdentity(tracks, selectedIndex = 2)
        val initial = reduceIjkSelectedAudioObservation(null, selected)
        val repeated = reduceIjkSelectedAudioObservation(initial.identity, selected)

        assertEquals("2", selected?.nativeTrackId)
        assertEquals("French commentary", selected?.label)
        assertTrue(initial.changed)
        assertFalse(repeated.changed)
    }

    @Test
    fun selectedIdentityReducerAdvancesOnlyForActualTrackTransitions() {
        val first = IjkAudioTrackIdentity("2", "fr", "French", "aac", 2, 128_000)
        val other = first.copy(nativeTrackId = "3", language = "en")

        val initial = reduceIjkSelectedAudioObservation(null, first)
        assertTrue(initial.changed)

        val repeated = reduceIjkSelectedAudioObservation(initial.identity, first)
        assertFalse(repeated.changed)

        val changed = reduceIjkSelectedAudioObservation(repeated.identity, other)
        assertTrue(changed.changed)
    }

    @Test
    fun eligibleHlsDefersNativePipelineUntilCoordinatorRequestsFallback() {
        assertTrue(
            isIjkHlsAheadEligible(
                sourceTapPreferred = true,
                isHttp = true,
                hasHlsEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isIjkHlsAheadEligible(
                sourceTapPreferred = true,
                isHttp = true,
                hasHlsEvidence = true,
                hasLicenseOrDrm = true,
            ),
        )
    }

    @Test
    fun nativeTapConfirmsOnlyTheFirstNonEmptyFrameOfEachStart() {
        val tap = IjkNativePcmTap()
        val confirmedPts = mutableListOf<Long>()
        tap.onFirstFrame = confirmedPts::add

        tap.start()
        tap.onFrame(byteArrayOf(), 1L)
        tap.onFrame(byteArrayOf(1), 2L)
        tap.onFrame(byteArrayOf(2), 3L)
        tap.close()
        tap.onFrame(byteArrayOf(3), 4L)
        tap.onFirstFrame = confirmedPts::add
        tap.start()
        tap.onFrame(byteArrayOf(4), 5L)

        assertEquals(listOf(2L, 5L), confirmedPts)
    }

    @Test
    fun fallbackLivenessCountsOnlyActualPlayingTime() {
        val liveness = IjkFallbackLiveness(timeoutMs = 5_000L)

        assertFalse(liveness.advance(3_000L, isPlaying = true))
        assertFalse(liveness.advance(10_000L, isPlaying = false))
        assertFalse(liveness.advance(1_999L, isPlaying = true))
        assertTrue(liveness.advance(1L, isPlaying = true))
    }

    @Test
    fun staleFallbackFramesAreRejected() {
        assertTrue(acceptsIjkFallbackFrame(activeGeneration = 8L, frameGeneration = 8L))
        assertFalse(acceptsIjkFallbackFrame(activeGeneration = 8L, frameGeneration = 7L))
    }

    @Test
    fun livenessTerminalDecisionHasExactlyOneWinnerPerGeneration() {
        val arbiter = IjkFallbackLivenessArbiter()
        arbiter.begin(generation = 4L)

        assertTrue(arbiter.confirm(generation = 4L))
        assertFalse(arbiter.timeout(generation = 4L))
        assertFalse(arbiter.confirm(generation = 3L))

        arbiter.begin(generation = 5L)
        assertTrue(arbiter.timeout(generation = 5L))
        assertFalse(arbiter.confirm(generation = 5L))
    }

    @Test
    fun standaloneLifecycleRestartsOnlyWhenSourceIsReadyAndPlaying() {
        assertFalse(shouldRunIjkStandaloneFallback(sourceReady = false, playing = true, paused = false))
        assertFalse(shouldRunIjkStandaloneFallback(sourceReady = true, playing = false, paused = false))
        assertFalse(shouldRunIjkStandaloneFallback(sourceReady = true, playing = true, paused = true))
        assertTrue(shouldRunIjkStandaloneFallback(sourceReady = true, playing = true, paused = false))
    }

    @Test
    fun autoSelectedStreamingFailureRetriesConfiguredModelOnlyOnce() {
        assertEquals("configured", ijkFallbackModelAfterInitFailure("auto-stream", "configured"))
        assertNull(ijkFallbackModelAfterInitFailure("configured", "configured"))
    }

    @Test
    fun ijkCurrentPositionMillisecondsConvertsToMicroseconds() {
        assertEquals(1_234_000L, ijkPlaybackPositionUs(1_234L))
        assertEquals(0L, ijkPlaybackPositionUs(-1L))
    }
}
