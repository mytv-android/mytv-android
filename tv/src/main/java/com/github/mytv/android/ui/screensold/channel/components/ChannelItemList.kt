package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.LazyRow
import com.github.mytv.android.ui.material.scrollFadingEdges
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.MyTvTheme
import kotlin.math.max

/**
 * 货架里一组一行：160×64 卡片横排，卡距 12，行内右侧留安全区边距。横向焦点滚动沿用 material LazyRow 自带的电视规则
 * （左右各留 25%、最多 200px，已离开 32dp 渐隐带）。
 * 行高 = 卡片 64 + 上下各 [ChannelItemFocusBleed]：横向渐隐的离屏层按行自身尺寸裁切，四边外扩后放大的焦点卡才不被切边。
 *
 * @param initialFocusIndexProvider 打开面板时要拿焦点的卡片下标，-1 表示本行不抢焦点
 */
@Composable
fun ChannelItemList(
    modifier: Modifier = Modifier,
    channelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    initialFocusIndexProvider: () -> Int = { -1 },
    onInitialFocused: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val channelList = channelListProvider()
    val currentChannel = currentChannelProvider()

    val childPadding = rememberChildPadding()
    val currentChannelIndex = channelList.indexOfFirst { it.name == currentChannel.name }
    val listState = rememberLazyListState(max(0, currentChannelIndex - 2))
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }
    val baseFlingBehavior = ScrollableDefaults.flingBehavior()
    val flingBehavior = remember {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return if (initialVelocity.isFinite()) {
                    baseFlingBehavior.run {
                        this@performFling.performFling(initialVelocity * 0.5f)
                    }
                } else {
                    0f
                }
            }
        }
    }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .height(ChannelItemHeight + ChannelItemFocusBleed * 2)
            .scrollFadingEdges(listState, Orientation.Horizontal),
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(
            start = ChannelItemFocusBleed,
            top = ChannelItemFocusBleed,
            end = childPadding.end,
            bottom = ChannelItemFocusBleed,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { _ ->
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
                initialFocusedProvider = { index == initialFocusIndexProvider() },
                onInitialFocused = onInitialFocused,
                isCurrentPlayingProvider = { index == currentChannelIndex },
                onUserAction = onUserAction,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelItemListPreview() {
    MyTvTheme {
        ChannelItemList(
            modifier = Modifier.padding(20.dp),
            channelListProvider = { ChannelList.EXAMPLE },
            currentChannelProvider = { ChannelList.EXAMPLE.first() },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            showEpgProgrammeProgressProvider = { true },
            initialFocusIndexProvider = { 0 },
        )
    }
}
