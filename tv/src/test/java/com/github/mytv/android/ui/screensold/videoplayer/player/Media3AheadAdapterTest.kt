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
    fun sourceTapPreferredHlsUsesAheadPipeline() {
        assertTrue(
            shouldUseMedia3AheadPipeline(
                sourceTapPreferred = true,
                isHttp = true,
                hlsEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            shouldUseMedia3AheadPipeline(
                sourceTapPreferred = true,
                isHttp = true,
                hlsEvidence = true,
                hasLicenseOrDrm = true,
            ),
        )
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
