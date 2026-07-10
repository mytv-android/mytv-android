package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAheadMediaDecoderTest {
    @Test
    fun keepsEstablishedSequenceTimelineWhenLivePlaylistEnds() {
        assertTrue(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = true,
                usesProgramDateTime = false,
                hasEstablishedSequenceTimeline = true,
            ),
        )
    }

    @Test
    fun initiallyEndedPlaylistKeepsPlaylistRelativeMapping() {
        assertFalse(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = true,
                usesProgramDateTime = false,
                hasEstablishedSequenceTimeline = false,
            ),
        )
    }

    @Test
    fun programDateTimePlaylistDoesNotUseSequenceTimeline() {
        assertFalse(
            HlsAheadMediaDecoder.shouldUseSequencePts(
                hasEndList = false,
                usesProgramDateTime = true,
                hasEstablishedSequenceTimeline = true,
            ),
        )
    }
}
