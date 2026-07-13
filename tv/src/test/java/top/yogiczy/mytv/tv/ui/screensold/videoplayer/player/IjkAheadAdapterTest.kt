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
    fun selectedIdentityReducerAdvancesOnlyForActualTrackTransitions() {
        val first = IjkAudioTrackIdentity("2", "fr", "French", "aac", 2, 128_000)
        val other = first.copy(nativeTrackId = "3", language = "en")

        val initial = reduceIjkSelectedAudioObservation(null, first, 0L)
        assertTrue(initial.changed)
        assertEquals(1L, initial.generation)

        val repeated = reduceIjkSelectedAudioObservation(initial.identity, first, initial.generation)
        assertFalse(repeated.changed)
        assertEquals(1L, repeated.generation)

        val changed = reduceIjkSelectedAudioObservation(repeated.identity, other, repeated.generation)
        assertTrue(changed.changed)
        assertEquals(2L, changed.generation)
    }

    @Test
    fun eligibleHlsDefersNativePipelineUntilCoordinatorRequestsFallback() {
        assertTrue(shouldDeferIjkNativePipeline(hlsAheadEligible = true))
        assertFalse(shouldDeferIjkNativePipeline(hlsAheadEligible = false))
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
        tap.start()
        tap.onFrame(byteArrayOf(3), 4L)

        assertEquals(listOf(2L, 4L), confirmedPts)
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
    fun ijkCurrentPositionMillisecondsConvertsToMicroseconds() {
        assertEquals(1_234_000L, ijkPlaybackPositionUs(1_234L))
        assertEquals(0L, ijkPlaybackPositionUs(-1L))
    }
}
