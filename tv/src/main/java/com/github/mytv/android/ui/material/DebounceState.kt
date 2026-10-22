package com.github.mytv.android.ui.material

import androidx.annotation.IntRange
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.debounce

@Stable
class DebounceState internal constructor(
    @param:IntRange(from = 0) private val wait: Long,
    private val func: () -> Unit = {},
) {
    fun send() {
        channel.trySend(wait)
    }

    private val channel = Channel<Long>(Channel.CONFLATED)

    @OptIn(FlowPreview::class)
    suspend fun observe() {
        channel.receiveAsFlow()
            .debounce { it }
            .collect { func() }
    }
}

@Composable
fun rememberDebounceState(
    @IntRange(from = 0) wait: Long,
    func: () -> Unit = {},
): DebounceState {
    val currentFunc by rememberUpdatedState(func)
    val state = remember(wait) { DebounceState(wait) { currentFunc() } }
    LaunchedEffect(state) {
        // 保留首次自动发送；普通重组不重启计时，也不消费并关闭事件通道。
        state.send()
        state.observe()
    }
    return state
}