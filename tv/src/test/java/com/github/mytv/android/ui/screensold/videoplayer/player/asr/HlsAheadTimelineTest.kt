package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAheadTimelineTest {
    @Test
    fun livePlaylistWithoutProgramDateTimeKeepsPlaylistTimelineButDoesNotClampToOldDecodedWindow() {
        val playlist = playlist(hasEndList = false)
        val selected = listOf(playlist.segments.first())
        val selectionAnchor = HlsAheadTimeline.computeSelectionAnchor(playlist, targetUs = 3_000_000L)

        val mapping = HlsAheadTimeline.computePtsMapping(
            playlist = playlist,
            selected = selected,
            targetUs = 3_000_000L,
            selectionAnchor = selectionAnchor,
        )

        assertEquals(0L, mapping.timelineStartUs)
        assertFalse(mapping.clampToDecodedUntilUs)
        assertEquals(0L, mapping.timelineStartUs + selected.first().startOffsetUs)
    }

    @Test
    fun endedPlaylistWithoutProgramDateTimeKeepsPlaylistRelativeTimeline() {
        val playlist = playlist(hasEndList = true)
        val selected = listOf(playlist.segments.last())
        val selectionAnchor = HlsAheadTimeline.computeSelectionAnchor(playlist, targetUs = 3_000_000L)

        val mapping = HlsAheadTimeline.computePtsMapping(
            playlist = playlist,
            selected = selected,
            targetUs = 3_000_000L,
            selectionAnchor = selectionAnchor,
        )

        assertEquals(0L, mapping.timelineStartUs)
        assertTrue(mapping.clampToDecodedUntilUs)
    }

    private fun playlist(hasEndList: Boolean): HlsMediaPlaylist = HlsMediaPlaylist(
        mediaSequence = 100L,
        targetDurationUs = 5_000_000L,
        hasEndList = hasEndList,
        segments = (0 until 5).map { index ->
            HlsMediaSegment(
                url = "https://example.com/$index.ts",
                sequence = 100L + index,
                durationUs = 5_000_000L,
                startOffsetUs = index * 5_000_000L,
                programDateTimeUs = null,
                byteRange = null,
                initSegment = null,
                encryption = null,
            )
        },
    )
}
