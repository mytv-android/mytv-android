package com.github.mytv.android.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screensold.channel.components.ChannelNumber
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.screensold.main.components.rememberMainContentState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import dev.chrisbanes.haze.HazeState

@Composable
fun ChannelNumberSelectScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelNumberProvider: () -> String = { "" },
) {
    if (channelNumberProvider().isEmpty()) return

    val childPadding = rememberChildPadding()

    // 号码直接用大号等宽数字放在右上角渐变上，不再是彩色色块；渐变比内容多出 SideExtent（横）/ VerticalExtent（竖）
    Box(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            VideoOverlayScrim(
                edge = VideoOverlayEdge.TopEnd,
                hazeState = hazeStateProvider(),
                modifier = Modifier.matchParentSize(),
            )

            ChannelNumber(
                modifier = Modifier.padding(
                    start = VideoOverlayScrimDefaults.SideExtent,
                    top = childPadding.top,
                    end = childPadding.end,
                    bottom = VideoOverlayScrimDefaults.VerticalExtent,
                ),
                channelNumberProvider = channelNumberProvider,
                style = MaterialTheme.typography.displayMedium,
                color = LocalDynamicCinemaTokens.current.videoOverlay.content,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelNumberSelectScreenPreview() {
    MyTvTheme {
        ChannelNumberSelectScreen(
            channelNumberProvider = { "01" },
        )
    }
}

@Stable
class ChannelNumberSelectState(
    private val mainContentState: MainContentState,
    private val initialChannelNumber: String = "",
    private val channelGroupList: ChannelGroupList = ChannelGroupList(),
) {
    private var _channelNumber by mutableStateOf(initialChannelNumber)
    val channelNumber get() = _channelNumber

    @Volatile
    private var _cancelled = false

    fun input(no: Int) {
        _channelNumber += no.toString()
        channel.trySend(_channelNumber)
    }

    fun cancel() {
        _channelNumber = ""
        _cancelled = true
    }

    fun confirm() {
        val number = _channelNumber
        if (number.isEmpty()) return
        switchToChannel(number)
        _channelNumber = ""
        _cancelled = true
    }

    private fun switchToChannel(number: String) {
        val num = number.toIntOrNull() ?: return
        // 优先按tvg-chno频道号匹配
        channelGroupList.channelList.firstOrNull { it.channelNumber == num }?.let { channel ->
            mainContentState.changeCurrentChannel(channel)
            return
        }
        // 回退到顺序索引
        val idx = num - 1
        channelGroupList.channelList.getOrNull(idx)?.let { channel ->
            mainContentState.changeCurrentChannel(channel)
        }
    }

    private val channel = Channel<String>(Channel.CONFLATED)

    @OptIn(FlowPreview::class)
    suspend fun observe() {
        channel.consumeAsFlow().debounce { (4 - it.length) * 1000L }.collect {
            if (_cancelled) {
                _cancelled = false
                return@collect
            }
            switchToChannel(it)
            _channelNumber = ""
        }
    }
}

@Composable
fun rememberChannelNumberSelectState(
    initialChannelNumber: String = "",
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    mainContentState: MainContentState = rememberMainContentState()
): ChannelNumberSelectState {
    val channelGroupListSnapshot = channelGroupListProvider()
    return remember(channelGroupListSnapshot, mainContentState) {
        ChannelNumberSelectState(mainContentState, initialChannelNumber, channelGroupListSnapshot)
    }.also { LaunchedEffect(it) { it.observe() } }
}