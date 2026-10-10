package com.github.mytv.android.ui.screensold.videoplayer.player.asr

object HlsAheadSegmentSelector {
    fun findAtOrAfter(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
        timelineStartUs: Long,
    ): HlsMediaSegment? {
        val segments = playlist.segments
        if (segments.isEmpty()) return null
        val relativeUs = targetUs - timelineStartUs
        return segments.firstOrNull { segment ->
            relativeUs in segment.startOffsetUs until segment.endOffsetUs ||
                segment.startOffsetUs >= relativeUs
        } ?: segments.last()
    }

    fun selectContiguous(
        playlist: HlsMediaPlaylist,
        startSequence: Long,
        timelineStartUs: Long,
        stopAfterUs: Long?,
        processedSequences: Set<Long>,
        maxSegments: Int,
    ): List<HlsMediaSegment> {
        if (maxSegments <= 0) return emptyList()
        val startIndex = playlist.segments.indexOfFirst { it.sequence == startSequence }
        if (startIndex < 0) return emptyList()

        val selected = mutableListOf<HlsMediaSegment>()
        var expectedSequence = startSequence
        for (segment in playlist.segments.drop(startIndex)) {
            if (segment.sequence != expectedSequence || segment.sequence in processedSequences) break
            selected += segment
            if (selected.size >= maxSegments) break
            if (stopAfterUs != null && timelineStartUs + segment.endOffsetUs >= stopAfterUs) break
            expectedSequence++
        }
        return selected
    }
}
