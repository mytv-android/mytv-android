package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow

sealed interface AheadDecoderEvent {
    data object Active : AheadDecoderEvent
    data class Failure(val failure: HlsAheadFailure) : AheadDecoderEvent
}

/**
 * Keeps the player-neutral coordinator independent of the Media3-backed decoder constructor.
 * Player integrations supply an implementation that draws HTTP credentials from the
 * generation-owned [HlsAheadSource], so the decoder shares redirect/credential policy with
 * the coordinator instead of wiring a separate DataSource stack.
 */
fun interface HlsAheadDecoderFactory {
    fun create(
        source: HlsAheadSource,
        playlistUri: String,
        playbackPositionsUsProvider: () -> Pair<Long, Long>,
    ): MediaAheadDecoder
}

interface MediaAheadDecoder : AutoCloseable {
    val frames: SharedFlow<AudioFrame>
    val events: SharedFlow<AheadDecoderEvent>
    val decodedUntilUs: Long
    val unsupportedReason: String?
    val lastIterationSummary: String

    fun start(frameSink: (suspend (AudioFrame) -> Unit)? = null)
    fun seekTo(positionUs: Long)
    override fun close()
}
