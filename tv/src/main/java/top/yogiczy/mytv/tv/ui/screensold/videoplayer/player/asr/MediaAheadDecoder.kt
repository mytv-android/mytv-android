package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow

interface MediaAheadDecoder : AutoCloseable {
    val frames: SharedFlow<AudioFrame>
    val decodedUntilUs: Long
    val unsupportedReason: String?
    val lastIterationSummary: String

    fun start(frameSink: (suspend (AudioFrame) -> Unit)? = null)
    fun seekTo(positionUs: Long)
    override fun close()
}
