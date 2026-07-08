package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

object HlsAheadSegmentSelector {
    fun select(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
        timelineStartUs: Long,
        processedSequences: Set<Long>,
        maxSegments: Int,
    ): List<HlsMediaSegment> {
        if (maxSegments <= 0) return emptyList()
        val segments = playlist.segments
        if (segments.isEmpty()) return emptyList()

        val targetRelativeUs = targetUs - timelineStartUs
        val targetInFullPlaylistIndex = segments.indexOfFirst { segment ->
            targetRelativeUs in segment.startOffsetUs until segment.endOffsetUs || segment.startOffsetUs >= targetRelativeUs
        }

        if (targetInFullPlaylistIndex < 0) {
            return segments
                .takeLast(maxSegments)
                .filter { it.sequence !in processedSequences }
        }

        return segments
            .drop(targetInFullPlaylistIndex)
            .filter { it.sequence !in processedSequences }
            .take(maxSegments)
    }
}
