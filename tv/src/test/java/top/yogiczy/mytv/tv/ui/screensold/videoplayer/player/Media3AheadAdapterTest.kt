package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsTrackMetadataEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
