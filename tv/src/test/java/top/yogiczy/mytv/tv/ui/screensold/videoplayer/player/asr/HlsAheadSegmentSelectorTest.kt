package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class HlsAheadSegmentSelectorTest {
    @Test
    fun startsAtSegmentCoveringTarget() {
        val selected = HlsAheadSegmentSelector.select(playlist(), 5_500_000L, 0L, emptySet(), 5)
        assertEquals(listOf(1L, 2L, 3L), selected.map { it.sequence })
    }

    @Test
    fun usesFarthestFutureWhenTargetBeyondHorizon() {
        val selected = HlsAheadSegmentSelector.select(playlist(count = 8), 99_000_000L, 0L, emptySet(), 5)
        assertEquals(listOf(3L, 4L, 5L, 6L, 7L), selected.map { it.sequence })
    }

    @Test
    fun skipsProcessedAndLimitsCount() {
        val selected = HlsAheadSegmentSelector.select(
            playlist(count = 8),
            0L,
            0L,
            processedSequences = setOf(0L, 1L, 2L),
            maxSegments = 2,
        )
        assertEquals(listOf(3L, 4L), selected.map { it.sequence })
    }

    @Test
    fun targetBeyondHorizonDoesNotSelectOlderPreTailWhenTailAlreadyProcessed() {
        val selected = HlsAheadSegmentSelector.select(
            playlist(count = 8),
            99_000_000L,
            0L,
            processedSequences = setOf(3L, 4L, 5L, 6L, 7L),
            maxSegments = 5,
        )
        assertEquals(emptyList<Long>(), selected.map { it.sequence })
    }

    private fun playlist(count: Int = 4): HlsMediaPlaylist = HlsMediaPlaylist(
        mediaSequence = 0L,
        targetDurationUs = 4_000_000L,
        hasEndList = false,
        segments = (0 until count).map { index ->
            HlsMediaSegment(
                url = "https://example.com/$index.ts",
                sequence = index.toLong(),
                durationUs = 4_000_000L,
                startOffsetUs = index * 4_000_000L,
                programDateTimeUs = null,
                byteRange = null,
                initSegment = null,
                encryption = null,
            )
        },
    )
}
