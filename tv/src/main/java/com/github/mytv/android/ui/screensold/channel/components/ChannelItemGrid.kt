package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.github.mytv.android.ui.utils.ProvideListScrolling
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.CenteredBringIntoViewSpec
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.ProvideTvBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import kotlin.math.max

/**
 * 只有一个分组时货架换成网格：标题带「全部 N个频道」+ 同款 160×64 卡片按固定宽度排满一行，卡距 / 行距 12。
 * 顶行按 ↑ / 末行按 ↓ 不出网格（同货架）；从左列回来时 focusRestorer 恢复上次的焦点卡。
 *
 * @param requestInitialFocus 打开面板时焦点是否落在网格（正在播放的那张卡，不在列表里落第一张）
 */
@Composable
fun ChannelItemGrid(
    modifier: Modifier = Modifier,
    title: String,
    channelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    requestInitialFocus: Boolean = true,
    onUserAction: () -> Unit = {},
) {
    val currentChannel = currentChannelProvider()

    val childPadding = rememberChildPadding()

    val channelList = channelListProvider()
    val currentChannelIndex = channelList.indexOfFirst { it.name == currentChannel.name }
    val listState = rememberLazyGridState(max(0, currentChannelIndex))
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv

    // 初始焦点只给一次，滚回来重新组合的卡片不再抢焦点
    var initialFocusPending by remember { mutableStateOf(requestInitialFocus) }
    val initialFocusIndex = max(0, currentChannelIndex)
    var hasFocus by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    Column(modifier = modifier.onFocusChanged { hasFocus = it.hasFocus }) {
        ChannelGroupTitle(
            title = title,
            count = channelList.size,
            isFocusedProvider = { hasFocus },
        )

        Spacer(Modifier.height(8.dp - ChannelItemFocusBleed))

        ProvideListScrolling({ listState.isScrollInProgress }) {
        // 聚焦行居中：电视默认规则按顶边定位，左右移焦点时卡片放大会带着整列上下抖
        ProvideTvBringIntoViewSpec(CenteredBringIntoViewSpec) {
        ProvideScrollFadingEdgesBringIntoViewSpec {
            LazyVerticalGrid(
                modifier = Modifier
                    .weight(1f)
                    .cancelVerticalFocusExit()
                    .focusRestorer()
                    .scrollFadingEdges(listState),
                state = listState,
                columns = GridCells.FixedSize(ChannelItemWidth),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                // 四边外扩 ChannelItemFocusBleed 给放大的焦点卡留位（渐隐离屏层按网格尺寸裁切）
                contentPadding = PaddingValues(
                    top = ChannelItemFocusBleed,
                    start = ChannelItemFocusBleed,
                    end = childPadding.end,
                    bottom = 24.dp,
                ),
            ) {
                itemsIndexed(
                    items = channelList,
                    key = { _, channel -> channel.hash },
                    contentType = { _, _ -> "channel" },
                ) { index, channel ->
                    val recentEpgProgrammeProvider by rememberUpdatedState(
                        newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
                    )
                    ChannelItem(
                        channelProvider = { channel },
                        onChannelSelected = { onChannelSelected(channel) },
                        onChannelFavoriteToggle = { onChannelFavoriteToggle(channel) },
                        recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                        showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                        initialFocusedProvider = { initialFocusPending && index == initialFocusIndex },
                        onInitialFocused = { initialFocusPending = false },
                        isCurrentPlayingProvider = { index == currentChannelIndex },
                        onUserAction = onUserAction,
                    )
                }
            }
        }
        }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelItemGridPreview() {
    MyTvTheme {
        ChannelItemGrid(
            modifier = Modifier.padding(20.dp),
            title = "全部",
            channelListProvider = { ChannelList.EXAMPLE },
            currentChannelProvider = { ChannelList.EXAMPLE.first() },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            showEpgProgrammeProgressProvider = { true },
        )
    }
}
