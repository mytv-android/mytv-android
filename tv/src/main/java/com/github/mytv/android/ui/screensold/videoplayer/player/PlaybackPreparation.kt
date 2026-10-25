package com.github.mytv.android.ui.screensold.videoplayer.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main-thread-owned playback preparation; unrelated to ASR source generations. */
internal class PlaybackPreparation(private val scope: CoroutineScope) {
    private var job: Job? = null
    private var generation = 0L

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    fun launch(block: suspend CoroutineScope.(isCurrent: () -> Boolean) -> Unit) {
        cancel()
        val targetGeneration = generation
        // Save ownership before running: synchronous completion/retry must not overwrite a newer job.
        val next = scope.launch(start = CoroutineStart.LAZY) {
            block { generation == targetGeneration }
        }
        job = next
        next.start()
    }
}
