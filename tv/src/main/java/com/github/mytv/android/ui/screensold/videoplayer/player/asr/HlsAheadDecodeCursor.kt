package com.github.mytv.android.ui.screensold.videoplayer.player.asr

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

    private var lastPlayerPositionUs: Long? = null
    private var lastDecodedDurationUs: Long? = null
    private var waitingForNextSequence = false

    enum class Plan {
        RELOCATE,
        DECODE_NEXT,
    }

    @Synchronized
    fun plan(playerPositionUs: Long): Plan {
        val current = coverage
        val previousPlayerPositionUs = lastPlayerPositionUs
        lastPlayerPositionUs = playerPositionUs
        if (current == null || playerPositionUs < current.startUs) return Plan.RELOCATE
        if (current.contains(playerPositionUs)) return Plan.DECODE_NEXT
        val decodedDurationUs = lastDecodedDurationUs
        if (nextSequence == null || previousPlayerPositionUs == null || decodedDurationUs == null) return Plan.RELOCATE
        if (waitingForNextSequence) {
            return if (playerPositionUs - current.endUs <= decodedDurationUs) {
                Plan.DECODE_NEXT
            } else {
                waitingForNextSequence = false
                Plan.RELOCATE
            }
        }
        return if (playerPositionUs - previousPlayerPositionUs <= decodedDurationUs) {
            waitingForNextSequence = true
            Plan.DECODE_NEXT
        } else {
            Plan.RELOCATE
        }
    }

    @Synchronized
    fun beginRelocation(playerPositionUs: Long, leadTimeUs: Long) {
        coverage = null
        nextSequence = null
        lastPlayerPositionUs = playerPositionUs
        lastDecodedDurationUs = null
        waitingForNextSequence = false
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
            coverage = if (startUs <= current.endUs) {
                Coverage(current.startUs, maxOf(current.endUs, endUs))
            } else {
                Coverage(startUs, endUs)
            }
        }
        lastDecodedDurationUs = endUs - startUs
        waitingForNextSequence = false
        nextSequence = sequence + 1L
    }

    @Synchronized
    fun reset() {
        coverage = null
        priorityEndUs = null
        nextSequence = null
        lastPlayerPositionUs = null
        lastDecodedDurationUs = null
        waitingForNextSequence = false
    }
}
