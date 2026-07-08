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
        val candidates = playlist.segments.filter { it.sequence !in processedSequences }
        if (candidates.isEmpty()) return emptyList()

        val targetRelativeUs = targetUs - timelineStartUs
        val targetIndex = candidates.indexOfFirst { segment ->
            targetRelativeUs in segment.startOffsetUs until segment.endOffsetUs || segment.startOffsetUs >= targetRelativeUs
        }

        val startIndex = if (targetIndex >= 0) {
            targetIndex
        } else {
            (candidates.size - maxSegments).coerceAtLeast(0)
        }

        return candidates.drop(startIndex).take(maxSegments)
    }
}
