package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsAheadSegmentSelectorTest {
    @Test
    fun relocationStartsAtSegmentContainingRawPlayerPosition() {
        val segment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist(),
            targetUs = 5_500_000L,
            timelineStartUs = 0L,
        )

        assertEquals(1L, segment?.sequence)
    }

    @Test
    fun targetBeyondWindowUsesNearestAvailableTail() {
        val segment = HlsAheadSegmentSelector.findAtOrAfter(
            playlist = playlist(),
            targetUs = 99_000_000L,
            timelineStartUs = 0L,
        )

        assertEquals(3L, segment?.sequence)
    }

    @Test
    fun initialPrioritySelectionIsContiguousThroughLeadEnd() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 1L,
            timelineStartUs = 0L,
            stopAfterUs = 11_500_000L,
            processedSequences = emptySet(),
            maxSegments = 5,
        )

        assertEquals(listOf(1L, 2L), selected.map { it.sequence })
    }

    @Test
    fun normalSelectionTakesOnlyExactNextSequence() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 2L,
            timelineStartUs = 0L,
            stopAfterUs = null,
            processedSequences = setOf(0L, 1L),
            maxSegments = 1,
        )

        assertEquals(listOf(2L), selected.map { it.sequence })
    }

    @Test
    fun missingExpectedSequenceDoesNotSkipToLaterSegment() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(firstSequence = 3L),
            startSequence = 2L,
            timelineStartUs = 12_000_000L,
            stopAfterUs = null,
            processedSequences = emptySet(),
            maxSegments = 1,
        )

        assertEquals(emptyList<Long>(), selected.map { it.sequence })
    }

    @Test
    fun coverageBoundaryWaitsForMissingNextSequenceInsteadOfSelectingLaterSegment() {
        val cursor = HlsAheadDecodeCursor()
        cursor.beginRelocation(playerPositionUs = 10_000_000L, leadTimeUs = 0L)
        cursor.recordDecoded(sequence = 100L, startUs = 8_000_000L, endUs = 12_000_000L)

        assertEquals(HlsAheadDecodeCursor.Plan.DECODE_NEXT, cursor.plan(12_000_000L))
        assertEquals(101L, cursor.nextSequence)
        assertEquals(
            emptyList<Long>(),
            HlsAheadSegmentSelector.selectContiguous(
                playlist = playlist(firstSequence = 102L),
                startSequence = cursor.nextSequence!!,
                timelineStartUs = 0L,
                stopAfterUs = null,
                processedSequences = emptySet(),
                maxSegments = 1,
            ).map { it.sequence },
        )
    }

    @Test
    fun processedStartSequenceDoesNotCreateGap() {
        val selected = HlsAheadSegmentSelector.selectContiguous(
            playlist = playlist(),
            startSequence = 1L,
            timelineStartUs = 0L,
            stopAfterUs = 15_000_000L,
            processedSequences = setOf(1L),
            maxSegments = 5,
        )

        assertEquals(emptyList<Long>(), selected.map { it.sequence })
    }

    @Test
    fun emptyPlaylistHasNoRelocationAnchor() {
        val empty = playlist(count = 0)

        assertNull(HlsAheadSegmentSelector.findAtOrAfter(empty, 0L, 0L))
    }

    private fun playlist(firstSequence: Long = 0L, count: Int = 4): HlsMediaPlaylist =
        HlsMediaPlaylist(
            mediaSequence = firstSequence,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = (0 until count).map { index ->
                HlsMediaSegment(
                    url = "https://example.com/${firstSequence + index}.ts",
                    sequence = firstSequence + index,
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
