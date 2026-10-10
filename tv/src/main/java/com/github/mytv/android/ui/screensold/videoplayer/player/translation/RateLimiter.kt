package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class RateLimiter {
    private val mutex = Mutex()
    private var lastCallTime = 0L

    suspend fun wait() {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastCallTime
            if (elapsed < 1000L) {
                delay(1000L - elapsed)
            }
            lastCallTime = System.currentTimeMillis()
        }
    }
}
