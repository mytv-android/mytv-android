package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsTrackMetadataEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class Media3AheadAdapterTest {
    @Test
    fun selectedAudioTrackObservationCopiesFormatAndHlsMetadata() {
        val format = Format.Builder()
            .setId("audio-fr")
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setCodecs("mp4a.40.2")
            .setBitrate(128_000)
            .setChannelCount(2)
            .setLanguage("fr")
            .setLabel("French")
            .setMetadata(Metadata(HlsTrackMetadataEntry("aud-fr", "French", emptyList())))
            .build()

        val observation = selectedAudioTrackObservation(
            tracks = audioTracks(format, selected = true),
            generation = 17L,
        )

        requireNotNull(observation)
        assertNull(observation.playlistUri)
        assertEquals("aud-fr", observation.audioGroupId)
        assertEquals("French", observation.renditionName)
        assertEquals("fr", observation.language)
        assertEquals("French", observation.label)
        assertEquals("mp4a.40.2", observation.codec)
        assertEquals(128_000, observation.bitrate)
        assertEquals(2, observation.channelCount)
        assertEquals("audio-fr", observation.nativeTrackId)
        assertEquals(17L, observation.generation)
    }

    @Test
    fun selectedAudioTrackObservationKeepsUnavailableUriAndGroupNull() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .build()

        val observation = selectedAudioTrackObservation(
            tracks = audioTracks(format, selected = true),
            generation = 3L,
        )

        requireNotNull(observation)
        assertNull(observation.playlistUri)
        assertNull(observation.audioGroupId)
        assertNull(observation.renditionName)
        assertEquals(MimeTypes.AUDIO_AAC, observation.codec)
        assertEquals(3L, observation.generation)
    }

    @Test
    fun selectedAudioTrackObservationIgnoresUnselectedAudioFormats() {
        val observation = selectedAudioTrackObservation(
            tracks = audioTracks(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(), selected = false),
            generation = 1L,
        )

        assertNull(observation)
    }

    @Test
    fun selectedIdentityReducerEmitsOnceForEachActualTransition() {
        val firstIdentity = Media3AudioTrackIdentity("audio-fr", "aud-fr", "French", "fr", "French", 2, "mp4a.40.2", 128_000)
        val otherIdentity = firstIdentity.copy(nativeTrackId = "audio-en", language = "en")

        val initial = reduceSelectedAudioObservation(null, firstIdentity, 0L)
        assertTrue(initial.changed)
        assertEquals(1L, initial.generation)

        val repeated = reduceSelectedAudioObservation(initial.identity, firstIdentity, initial.generation)
        assertFalse(repeated.changed)
        assertEquals(1L, repeated.generation)

        val changed = reduceSelectedAudioObservation(repeated.identity, otherIdentity, repeated.generation)
        assertTrue(changed.changed)
        assertEquals(2L, changed.generation)
    }

    @Test
    fun sourceTapPreferredHlsUsesSelfParserEvenWithMedia3Evidence() {
        assertEquals(Media3AheadDecoder.HLS_SELF_PARSER, selectDecoder(hlsEvidence = true))
        assertEquals(
            Media3AheadDecoder.HLS_SELF_PARSER,
            selectDecoder(hlsEvidence = true, media3SourceEvidence = true),
        )
    }

    @Test
    fun media3SourceEvidenceWithoutHlsUsesSidecar() {
        assertEquals(Media3AheadDecoder.SIDECAR, selectDecoder(media3SourceEvidence = true))
    }

    @Test
    fun progressiveLiveCandidateWithoutOtherEvidenceUsesProgressiveTee() {
        assertEquals(Media3AheadDecoder.PROGRESSIVE_TEE, selectDecoder(progressiveLiveCandidate = true))
    }

    @Test
    fun progressiveTeeLosesToHlsAndMedia3EvidenceAndNeedsPreferredHttpWithoutDrm() {
        assertEquals(
            Media3AheadDecoder.HLS_SELF_PARSER,
            selectDecoder(hlsEvidence = true, progressiveLiveCandidate = true),
        )
        assertEquals(
            Media3AheadDecoder.SIDECAR,
            selectDecoder(media3SourceEvidence = true, progressiveLiveCandidate = true),
        )
        assertEquals(
            Media3AheadDecoder.NONE,
            selectDecoder(progressiveLiveCandidate = true, sourceTapPreferred = false),
        )
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(progressiveLiveCandidate = true, isHttp = false))
        assertEquals(
            Media3AheadDecoder.NONE,
            selectDecoder(progressiveLiveCandidate = true, hasLicenseOrDrm = true),
        )
    }

    @Test
    fun progressiveTeeCandidateNeedsAsrAndProgressivePlayback() {
        assertTrue(isMedia3ProgressiveTeeCandidate(asrEnabled = true, forcedContentType = null, dynamicM3u8 = false))
        assertTrue(
            isMedia3ProgressiveTeeCandidate(
                asrEnabled = true,
                forcedContentType = C.CONTENT_TYPE_OTHER,
                dynamicM3u8 = false,
            ),
        )
        assertFalse(isMedia3ProgressiveTeeCandidate(asrEnabled = false, forcedContentType = null, dynamicM3u8 = false))
        assertFalse(isMedia3ProgressiveTeeCandidate(asrEnabled = true, forcedContentType = null, dynamicM3u8 = true))
        // 解析失败后按 HLS / DASH 重试时，可见播放器已不是渐进式播放
        assertFalse(
            isMedia3ProgressiveTeeCandidate(
                asrEnabled = true,
                forcedContentType = C.CONTENT_TYPE_HLS,
                dynamicM3u8 = false,
            ),
        )
        assertFalse(
            isMedia3ProgressiveTeeCandidate(
                asrEnabled = true,
                forcedContentType = C.CONTENT_TYPE_DASH,
                dynamicM3u8 = false,
            ),
        )
    }

    @Test
    fun aheadDecoderNoneWithoutEvidenceOrForDrmOrNonHttpOrNotPreferred() {
        assertEquals(Media3AheadDecoder.NONE, selectDecoder())
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(hlsEvidence = true, hasLicenseOrDrm = true))
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(media3SourceEvidence = true, hasLicenseOrDrm = true))
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(hlsEvidence = true, isHttp = false))
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(media3SourceEvidence = true, isHttp = false))
        assertEquals(Media3AheadDecoder.NONE, selectDecoder(hlsEvidence = true, sourceTapPreferred = false))
        assertEquals(
            Media3AheadDecoder.NONE,
            selectDecoder(media3SourceEvidence = true, sourceTapPreferred = false),
        )
    }

    @Test
    fun aheadMimeTypeFollowsHlsEvidenceThenManifestTypeThenInference() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            media3AheadMimeType(hlsEvidence = true, manifestType = "mpd", inferredContentType = C.CONTENT_TYPE_DASH),
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            media3AheadMimeType(hlsEvidence = false, manifestType = "mpd", inferredContentType = C.CONTENT_TYPE_OTHER),
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            media3AheadMimeType(hlsEvidence = false, manifestType = "dash", inferredContentType = C.CONTENT_TYPE_OTHER),
        )
        assertEquals(
            MimeTypes.APPLICATION_SS,
            media3AheadMimeType(hlsEvidence = false, manifestType = "ism", inferredContentType = C.CONTENT_TYPE_DASH),
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            media3AheadMimeType(hlsEvidence = false, manifestType = null, inferredContentType = C.CONTENT_TYPE_DASH),
        )
        assertEquals(
            MimeTypes.APPLICATION_SS,
            media3AheadMimeType(hlsEvidence = false, manifestType = null, inferredContentType = C.CONTENT_TYPE_SS),
        )
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            media3AheadMimeType(hlsEvidence = false, manifestType = null, inferredContentType = C.CONTENT_TYPE_HLS),
        )
        // 渐进式文件交给 Media3 按扩展名推断
        assertNull(media3AheadMimeType(hlsEvidence = false, manifestType = null, inferredContentType = C.CONTENT_TYPE_OTHER))
    }

    @Test
    fun fallbackModelRetryUsesConfiguredModelOnlyAfterAutoModelFailure() {
        assertEquals(
            "configured",
            fallbackModelAfterInitFailure(
                attemptedModelId = "auto-streaming",
                configuredModelId = "configured",
            ),
        )
        assertNull(
            fallbackModelAfterInitFailure(
                attemptedModelId = "configured",
                configuredModelId = "configured",
            ),
        )
    }

    @Test
    fun aheadLiveSeekBackOnlyWhenEdgeIsTooClose() {
        // 窗口 30s、当前 26s：离边缘 4s，不足 3s 提前量 + 6s 分片 + 0.5s 余量，回退 5.5s
        assertEquals(
            20_500L,
            media3AheadLiveSeekBackTargetMs(
                leadMs = 3_000L,
                targetDurationMs = 6_000L,
                windowDurationMs = 30_000L,
                currentPositionMs = 26_000L,
            ),
        )
        // 恰好够远：不动
        assertNull(
            media3AheadLiveSeekBackTargetMs(
                leadMs = 3_000L,
                targetDurationMs = 6_000L,
                windowDurationMs = 30_000L,
                currentPositionMs = 20_500L,
            ),
        )
        // 窗口太短：最多回到窗口起点
        assertEquals(
            0L,
            media3AheadLiveSeekBackTargetMs(
                leadMs = 3_000L,
                targetDurationMs = 6_000L,
                windowDurationMs = 8_000L,
                currentPositionMs = 4_000L,
            ),
        )
        // 已在窗口起点无从回退；窗口时长未知
        assertNull(
            media3AheadLiveSeekBackTargetMs(
                leadMs = 3_000L,
                targetDurationMs = 6_000L,
                windowDurationMs = 8_000L,
                currentPositionMs = 0L,
            ),
        )
        assertNull(
            media3AheadLiveSeekBackTargetMs(
                leadMs = 3_000L,
                targetDurationMs = 6_000L,
                windowDurationMs = C.TIME_UNSET,
                currentPositionMs = 4_000L,
            ),
        )
    }

    private fun selectDecoder(
        sourceTapPreferred: Boolean = true,
        isHttp: Boolean = true,
        hlsEvidence: Boolean = false,
        media3SourceEvidence: Boolean = false,
        hasLicenseOrDrm: Boolean = false,
        progressiveLiveCandidate: Boolean = false,
    ): Media3AheadDecoder = selectMedia3AheadDecoder(
        sourceTapPreferred = sourceTapPreferred,
        isHttp = isHttp,
        hlsEvidence = hlsEvidence,
        media3SourceEvidence = media3SourceEvidence,
        hasLicenseOrDrm = hasLicenseOrDrm,
        progressiveLiveCandidate = progressiveLiveCandidate,
    )

    private fun audioTracks(format: Format, selected: Boolean): Tracks = Tracks(
        listOf(
            Tracks.Group(
                TrackGroup(format),
                false,
                intArrayOf(C.FORMAT_HANDLED),
                booleanArrayOf(selected),
            ),
        ),
    )
}
