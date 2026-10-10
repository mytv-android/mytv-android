package com.github.mytv.android.ui.screensold.videoplayer.player.asr

data class AudioFrame(
    val data: ByteArray,
    val sampleRate: Int,
    val channelCount: Int,
    val ptsUs: Long,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}
