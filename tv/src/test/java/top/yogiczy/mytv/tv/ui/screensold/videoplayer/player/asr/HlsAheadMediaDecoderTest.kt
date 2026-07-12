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
                selectionPositionUs = 10_000_000L,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun relocationUsesPlaylistRelativePositionForSelectionTarget() {
        val selectionPositionUs = 2_386_000L

        assertEquals(
            selectionPositionUs,
            HlsAheadMediaDecoder.selectionTargetUs(
                selectionPositionUs = selectionPositionUs,
                leadTimeUs = 2_700_000L,
            ),
        )
    }

    @Test
    fun rolledNoPdtRelocationSelectsWindowSegmentAndAnchorsPeriodTimeline() {
        val playlist = HlsMediaPlaylist(
            mediaSequence = 100L,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = List(3) { index ->
                HlsMediaSegment(
                    url = "https://example.com/${100 + index}.ts",
                    sequence = 100L + index,
                    durationUs = 4_000_000L,
                    startOffsetUs = index * 4_000_000L,
                    programDateTimeUs = null,
                    byteRange = null,
                    initSegment = null,
                    encryption = null,
                )
            },
        )
        val playerPositionUs = 11_535_000L
        val selectionPositionUs = 2_386_000L
        val startSegment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist,
            targetUs = selectionPositionUs,
            timelineStartUs = 0L,
        )!!
        val mappingTargetUs = HlsAheadMediaDecoder.sequenceAnchorTargetUs(
            playerPositionUs = playerPositionUs,
            selectionPositionUs = selectionPositionUs,
            anchorStartOffsetUs = startSegment.startOffsetUs,
        )

        assertEquals(100L, startSegment.sequence)
        assertEquals(9_149_000L, mappingTargetUs)
        assertEquals(
            9_149_000L,
            HlsSequencePtsTracker().resolveTimelineStartUs(
                playlist = playlist,
                anchor = startSegment,
                targetUs = mappingTargetUs,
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

    @Test
    fun sequenceAnchorPreservesPlayerOffsetWithinSelectedSegment() {
        assertEquals(
            9_149_000L,
            HlsAheadMediaDecoder.sequenceAnchorTargetUs(
                playerPositionUs = 11_535_000L,
                selectionPositionUs = 2_386_000L,
                anchorStartOffsetUs = 0L,
            ),
        )
        assertEquals(
            9_149_000L,
            HlsAheadMediaDecoder.sequenceAnchorTargetUs(
                playerPositionUs = 11_535_000L,
                selectionPositionUs = 6_386_000L,
                anchorStartOffsetUs = 4_000_000L,
            ),
        )
    }

    @Test
    fun sequenceEpochResetReanchorsOldHighWaterAtRawPlayerPosition() {
        val oldDecodedUntilUs = 30_000_000L
        val playerPositionUs = 10_000_000L

        assertTrue(oldDecodedUntilUs > playerPositionUs)
        assertEquals(
            playerPositionUs,
            HlsAheadMediaDecoder.sequenceEpochResetHighWaterUs(
                previousDecodedUntilUs = oldDecodedUntilUs,
                playerPositionUs = playerPositionUs,
            ),
        )
    }
}
