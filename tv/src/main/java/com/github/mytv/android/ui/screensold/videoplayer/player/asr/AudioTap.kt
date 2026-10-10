package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.SharedFlow

interface AudioTap : AutoCloseable {
    val frames: SharedFlow<AudioFrame>
    fun start()
    override fun close() {}
}
