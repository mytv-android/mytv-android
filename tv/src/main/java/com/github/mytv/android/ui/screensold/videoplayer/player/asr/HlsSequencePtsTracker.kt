package com.github.mytv.android.ui.screensold.videoplayer.player.asr

class HlsSequencePtsTracker {
    private data class Entry(
        val url: String,
        val startPtsUs: Long,
        val durationUs: Long,
    )

    private val entries = mutableMapOf<Long, Entry>()

    @Synchronized
    fun hasSequenceUrlConflict(playlist: HlsMediaPlaylist): Boolean =
        playlist.segments.any { segment ->
            entries[segment.sequence]?.url?.let { it != segment.url } == true
        }

    @Synchronized
    fun hasSequenceRollback(playlist: HlsMediaPlaylist): Boolean {
        val first = playlist.segments.firstOrNull() ?: return false
        val latest = entries.keys.maxOrNull() ?: return false
        return playlist.segments.none { segment ->
            entries[segment.sequence]?.url == segment.url
        } && playlist.segments.maxOf { it.sequence } < latest && first.sequence < latest
    }

    @Synchronized
    fun resolveTimelineStartUs(
        playlist: HlsMediaPlaylist,
        anchor: HlsMediaSegment,
        targetUs: Long,
    ): Long {
        val overlap = playlist.segments.firstNotNullOfOrNull { segment ->
            entries[segment.sequence]
                ?.takeIf { it.url == segment.url }
                ?.let { entry -> entry.startPtsUs - segment.startOffsetUs }
        }
        val timelineStartUs = overlap ?: timelineStartAfterPrevious(playlist) ?:
            (targetUs - anchor.startOffsetUs)

        playlist.segments.forEach { segment ->
            entries[segment.sequence] = Entry(
                url = segment.url,
                startPtsUs = timelineStartUs + segment.startOffsetUs,
                durationUs = segment.durationUs,
            )
        }
        retainCurrentWindowAndPredecessor(playlist)
        return timelineStartUs
    }

    @Synchronized
    fun reset() {
        entries.clear()
    }

    private fun retainCurrentWindowAndPredecessor(playlist: HlsMediaPlaylist) {
        val first = playlist.segments.firstOrNull() ?: return
        val predecessor = entries.keys.filter { it < first.sequence }.maxOrNull()
        val retainedSequences = playlist.segments.mapTo(mutableSetOf()) { it.sequence }
        predecessor?.let(retainedSequences::add)
        entries.keys.retainAll(retainedSequences)
    }

    private fun timelineStartAfterPrevious(playlist: HlsMediaPlaylist): Long? {
        val first = playlist.segments.firstOrNull() ?: return null
        val previous = entries
            .filterKeys { it < first.sequence }
            .maxByOrNull { it.key }
            ?: return null
        val targetDurationUs = playlist.targetDurationUs ?: previous.value.durationUs
        val missingCount = (first.sequence - previous.key - 1L).coerceAtLeast(0L)
        return previous.value.startPtsUs + previous.value.durationUs +
            missingCount * targetDurationUs - first.startOffsetUs
    }
}
