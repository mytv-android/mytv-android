package com.github.mytv.android.ui.utils

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest

/** Wait for a full quiet interval; renewed scrolling cancels the pending image admission. */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun awaitImageLoadGate(isScrolling: () -> Boolean = { false }) {
    snapshotFlow { isScrolling() }.mapLatest { scrolling ->
        if (scrolling) false else {
            withFrameNanos { }
            delay(IMAGE_LOAD_DEFER_MILLIS)
            !isScrolling()
        }
    }.first { it }
}

private const val IMAGE_LOAD_DEFER_MILLIS = 300L
