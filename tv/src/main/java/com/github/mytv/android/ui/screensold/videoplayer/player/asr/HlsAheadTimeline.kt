package com.github.mytv.android.ui.screensold.videoplayer.player.asr

object HlsAheadTimeline {
    data class SelectionAnchor(
        val selectorTargetUs: Long,
        val selectorTimelineStartUs: Long,
        val normalizedTargetRelativeUs: Long,
        val usesProgramDateTime: Boolean,
    )

    data class PtsMapping(
        val timelineStartUs: Long,
        val clampToDecodedUntilUs: Boolean,
    )

    fun computeSelectionAnchor(
        playlist: HlsMediaPlaylist,
        targetUs: Long,
    ): SelectionAnchor {
        val pdtAnchorSegment = playlist.segments.firstOrNull { it.programDateTimeUs != null }
        val pdtTimelineStartUs = pdtAnchorSegment?.let { segment ->
            segment.programDateTimeUs!! - segment.startOffsetUs
        }
        if (pdtTimelineStartUs != null && isEpochMediaTimeUs(targetUs) && isEpochMediaTimeUs(pdtTimelineStartUs)) {
            return SelectionAnchor(
                selectorTargetUs = targetUs,
                selectorTimelineStartUs = pdtTimelineStartUs,
                normalizedTargetRelativeUs = targetUs - pdtTimelineStartUs,
                usesProgramDateTime = true,
            )
        }

        val playlistEndUs = playlist.segments.lastOrNull()?.endOffsetUs ?: 0L
        val normalizedTargetRelativeUs = targetUs.coerceIn(0L, playlistEndUs)
        return SelectionAnchor(
            selectorTargetUs = normalizedTargetRelativeUs,
            selectorTimelineStartUs = 0L,
            normalizedTargetRelativeUs = normalizedTargetRelativeUs,
            usesProgramDateTime = false,
        )
    }

    fun computePtsMapping(
        playlist: HlsMediaPlaylist,
        selected: List<HlsMediaSegment>,
        targetUs: Long,
        selectionAnchor: SelectionAnchor,
    ): PtsMapping {
        if (selectionAnchor.usesProgramDateTime) {
            return PtsMapping(
                timelineStartUs = selectionAnchor.selectorTimelineStartUs,
                clampToDecodedUntilUs = true,
            )
        }

        val anchor = selected.firstOrNull() ?: return PtsMapping(
            timelineStartUs = targetUs,
            clampToDecodedUntilUs = playlist.hasEndList,
        )

        val playlistEndUs = playlist.segments.lastOrNull()?.endOffsetUs ?: 0L
        if (!playlist.hasEndList) {
            val timelineStartUs = if (targetUs <= playlistEndUs) 0L else targetUs - anchor.startOffsetUs
            return PtsMapping(
                timelineStartUs = timelineStartUs,
                clampToDecodedUntilUs = false,
            )
        }

        if (targetUs <= playlistEndUs) {
            return PtsMapping(
                timelineStartUs = 0L,
                clampToDecodedUntilUs = true,
            )
        }

        return PtsMapping(
            timelineStartUs = targetUs - anchor.startOffsetUs,
            clampToDecodedUntilUs = true,
        )
    }

    private fun isEpochMediaTimeUs(valueUs: Long): Boolean = valueUs >= EPOCH_TIMEBASE_THRESHOLD_US

    private const val EPOCH_TIMEBASE_THRESHOLD_US = 946_684_800_000_000L
}
