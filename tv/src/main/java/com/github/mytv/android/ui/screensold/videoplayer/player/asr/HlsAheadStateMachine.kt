package com.github.mytv.android.ui.screensold.videoplayer.player.asr

/**
 * Synchronized state machine for the ahead ASR lifecycle.
 *
 * Generations are monotonically increasing; callbacks from stale generations
 * are rejected. Only legal forward transitions are permitted:
 *
 * - newGeneration(true):  * -> STARTING_AHEAD
 * - newGeneration(false): * -> DISABLED
 * - onAheadActive:        STARTING_AHEAD -> AHEAD_ACTIVE
 * - onPermanentFailure:   STARTING_AHEAD | AHEAD_ACTIVE ->
 *     FALLBACK_STARTING (if fallback available) | UNAVAILABLE (if not)
 * - onFallbackActive:     FALLBACK_STARTING -> FALLBACK_ACTIVE
 * - onFallbackUnavailable: FALLBACK_STARTING | FALLBACK_ACTIVE -> UNAVAILABLE
 * - disable:              * -> DISABLED
 */
class HlsAheadStateMachine {

    @Volatile
    private var generationValue: Long = 0L

    @Volatile
    private var state: AheadAsrState = AheadAsrState.DISABLED

    @Volatile
    private var fallbackStarted: Boolean = false

    val snapshot: AheadStateSnapshot
        @Synchronized get() = AheadStateSnapshot(
            generation = SourceGeneration(generationValue),
            state = state,
            fallbackStarted = fallbackStarted,
        )

    @Synchronized
    fun newGeneration(enabled: Boolean): AheadStateSnapshot {
        generationValue += 1L
        state = if (enabled) AheadAsrState.STARTING_AHEAD else AheadAsrState.DISABLED
        fallbackStarted = false
        return snapshot
    }

    @Synchronized
    fun onAheadActive(generation: SourceGeneration): Boolean {
        if (generation.value != generationValue) return false
        if (state != AheadAsrState.STARTING_AHEAD) return false
        state = AheadAsrState.AHEAD_ACTIVE
        return true
    }

    @Synchronized
    fun onPermanentFailure(
        generation: SourceGeneration,
        fallbackAvailable: Boolean,
    ): AheadStateSnapshot? {
        if (generation.value != generationValue) return null
        if (fallbackStarted) return null
        when (state) {
            AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE -> {
                if (fallbackAvailable) {
                    state = AheadAsrState.FALLBACK_STARTING
                    fallbackStarted = true
                } else {
                    state = AheadAsrState.UNAVAILABLE
                }
            }
            else -> return null
        }
        return snapshot
    }

    @Synchronized
    fun onFallbackActive(generation: SourceGeneration): Boolean {
        if (generation.value != generationValue) return false
        if (state != AheadAsrState.FALLBACK_STARTING) return false
        state = AheadAsrState.FALLBACK_ACTIVE
        return true
    }

    @Synchronized
    fun onFallbackUnavailable(generation: SourceGeneration): Boolean {
        if (generation.value != generationValue) return false
        if (state != AheadAsrState.FALLBACK_STARTING &&
            state != AheadAsrState.FALLBACK_ACTIVE
        ) return false
        state = AheadAsrState.UNAVAILABLE
        return true
    }

    @Synchronized
    fun disable(): AheadStateSnapshot {
        state = AheadAsrState.DISABLED
        fallbackStarted = false
        return snapshot
    }
}
