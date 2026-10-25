package com.github.mytv.android.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Updates at minute ticks and exact programme boundaries, never on every rendered frame. */
@Composable
fun rememberProgrammeClock(startAt: Long? = null, endAt: Long? = null): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(System.currentTimeMillis(), startAt, endAt, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = System.currentTimeMillis()
                value = now
                delay(nextProgrammeClockDelay(now, startAt, endAt))
            }
        }
    }
}

internal fun nextProgrammeClockDelay(now: Long, startAt: Long?, endAt: Long?): Long {
    var wait = 60_000L - ((now % 60_000L + 60_000L) % 60_000L)
    if (startAt != null && startAt > now) wait = minOf(wait, startAt - now)
    if (endAt != null && endAt > now) wait = minOf(wait, endAt - now)
    return wait.coerceAtLeast(1L)
}
