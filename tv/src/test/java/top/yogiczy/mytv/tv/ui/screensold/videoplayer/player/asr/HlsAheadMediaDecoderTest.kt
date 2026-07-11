package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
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

    @Test
    fun relocationUsesRawPlayerPositionForSelectionTarget() {
        assertEquals(
            10_000_000L,
            HlsAheadMediaDecoder.selectionTargetUs(
                playerPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun relocationUsesLeadTimeOnlyForPriorityEnd() {
        assertEquals(
            12_700_000L,
            HlsAheadMediaDecoder.priorityEndUs(
                playerPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
            ),
        )
    }
}
