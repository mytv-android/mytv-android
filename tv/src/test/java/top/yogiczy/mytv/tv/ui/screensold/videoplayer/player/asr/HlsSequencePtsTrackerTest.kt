package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsSequencePtsTrackerTest {
    @Test
    fun anchorsFirstWindowOnlyOnceAndKeepsOverlapStable() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        val firstBaseUs = tracker.resolveTimelineStartUs(
            playlist = first,
            anchor = first.segments[1],
            targetUs = 20_000_000L,
        )
        assertEquals(16_000_000L, firstBaseUs)

        val second = playlist(101L, "101.ts", "102.ts")
        val secondBaseUs = tracker.resolveTimelineStartUs(
            playlist = second,
            anchor = second.segments[1],
            targetUs = 40_000_000L,
        )

        assertEquals(20_000_000L, secondBaseUs)
        assertEquals(24_000_000L, secondBaseUs + second.segments[1].startOffsetUs)
    }

    @Test
    fun advancesAcrossPlaylistGapUsingTargetDuration() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)

        val later = playlist(104L, "104.ts", "105.ts")
        val laterBaseUs = tracker.resolveTimelineStartUs(
            playlist = later,
            anchor = later.segments.first(),
            targetUs = 99_000_000L,
        )

        assertEquals(26_000_000L, laterBaseUs)
    }

    @Test
    fun detectsSameSequenceWithDifferentUrl() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)

        assertFalse(tracker.hasSequenceUrlConflict(playlist(101L, "101.ts", "102.ts")))
        assertTrue(tracker.hasSequenceUrlConflict(playlist(100L, "replacement.ts", "101.ts")))
    }

    @Test
    fun resetAllowsFreshAnchor() {
        val tracker = HlsSequencePtsTracker()
        val first = playlist(100L, "100.ts", "101.ts")
        tracker.resolveTimelineStartUs(first, first.segments.first(), 10_000_000L)
        tracker.reset()

        assertEquals(
            50_000_000L,
            tracker.resolveTimelineStartUs(first, first.segments.first(), 50_000_000L),
        )
    }

    private fun playlist(firstSequence: Long, vararg names: String): HlsMediaPlaylist =
        HlsMediaPlaylist(
            mediaSequence = firstSequence,
            targetDurationUs = 4_000_000L,
            hasEndList = false,
            segments = names.mapIndexed { index, name ->
                HlsMediaSegment(
                    url = "https://example.com/$name",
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
