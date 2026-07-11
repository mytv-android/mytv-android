package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

class HlsAheadDecodeCursor {
    data class Coverage(
        val startUs: Long,
        val endUs: Long,
    ) {
        fun contains(positionUs: Long): Boolean = positionUs in startUs until endUs
    }

    var coverage: Coverage? = null
        private set
    var priorityEndUs: Long? = null
        private set
    var nextSequence: Long? = null
        private set

    @Synchronized
    fun needsRelocation(playerPositionUs: Long): Boolean =
        coverage?.contains(playerPositionUs) != true

    @Synchronized
    fun beginRelocation(playerPositionUs: Long, leadTimeUs: Long) {
        coverage = null
        nextSequence = null
        priorityEndUs = playerPositionUs + leadTimeUs.coerceAtLeast(0L)
    }

    @Synchronized
    fun needsPriorityFill(): Boolean {
        val targetUs = priorityEndUs ?: return false
        return (coverage?.endUs ?: Long.MIN_VALUE) < targetUs
    }

    @Synchronized
    fun recordDecoded(sequence: Long, startUs: Long, endUs: Long) {
        require(endUs > startUs)
        val current = coverage
        if (current == null) {
            coverage = Coverage(startUs, endUs)
        } else {
            check(nextSequence == sequence)
            check(startUs <= current.endUs)
            coverage = Coverage(current.startUs, maxOf(current.endUs, endUs))
        }
        nextSequence = sequence + 1L
    }

    @Synchronized
    fun reset() {
        coverage = null
        priorityEndUs = null
        nextSequence = null
    }
}
