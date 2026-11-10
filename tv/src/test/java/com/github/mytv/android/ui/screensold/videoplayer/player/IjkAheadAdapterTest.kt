package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.IjkNativePcmTap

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
    fun eligibleMedia3SidecarRequiresAllPreconditions() {
        assertTrue(
            isIjkSidecarEligible(
                sourceTapPreferred = true,
                isHttp = true,
                media3SourceEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isIjkSidecarEligible(
                sourceTapPreferred = true,
                isHttp = true,
                media3SourceEvidence = true,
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

    @Test
    fun nativePcmPtsSubtractsStreamStartToMatchCurrentPositionClock() {
        // 旧组件（原生回调给码流原始 PTS）：TS 起始 PTS 约 3 小时，第 5 秒的音频应换算到播放位置 5 s
        val startUs = 10_800_000_000L
        assertEquals(
            5_000_000L,
            ijkNativePcmPtsToPositionUs(startUs + 5_000_000L, startUs, nativeReportsPositionClock = false),
        )
        // 起始时间未知或为 0：原样
        assertEquals(5_000_000L, ijkNativePcmPtsToPositionUs(5_000_000L, 0L, nativeReportsPositionClock = false))
        assertEquals(
            5_000_000L,
            ijkNativePcmPtsToPositionUs(5_000_000L, Long.MIN_VALUE, nativeReportsPositionClock = false),
        )
        // PTS 缺失：保持缺失标记
        assertEquals(
            Long.MIN_VALUE,
            ijkNativePcmPtsToPositionUs(Long.MIN_VALUE, startUs, nativeReportsPositionClock = false),
        )
        // 原生侧已换算到位置时钟：不再重复减
        assertEquals(
            5_000_000L,
            ijkNativePcmPtsToPositionUs(5_000_000L, startUs, nativeReportsPositionClock = true),
        )
    }

    @Test
    fun currentComponentReportsNativePcmPtsOnPositionClock() {
        // 0.9.4 组件原生侧已减 start_time：默认按位置时钟原样使用，起始时间再大也不重复减
        assertTrue(IJK_NATIVE_PCM_PTS_ON_POSITION_CLOCK)
        assertEquals(5_000_000L, ijkNativePcmPtsToPositionUs(5_000_000L, 10_800_000_000L))
        assertEquals(Long.MIN_VALUE, ijkNativePcmPtsToPositionUs(Long.MIN_VALUE, 10_800_000_000L))
    }
}
