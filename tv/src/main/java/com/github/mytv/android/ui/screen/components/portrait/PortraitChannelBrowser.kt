package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.LocalListScrolling

/**
 * 竖屏「筛选条 + 频道分段列表」。播放页频道 Tab、全部频道、收藏三处共用。
 * 切换分组或频道数量变化时，滚动到 [scrollTargetName] 对应的频道（为空则回到顶部）。
 * 列表项不传 key：收藏/历史里同一频道可能出现两次，重复 key 会崩溃。
 */
@Composable
fun PortraitChannelBrowser(
    modifier: Modifier = Modifier,
    groupLabels: List<String>,
    selectedGroupIndex: Int,
    onGroupSelected: (Int) -> Unit,
    channels: List<Channel>,
    epgListProvider: () -> EpgList,
    scrollTargetName: String? = null,
    isSelected: (Channel) -> Boolean = { false },
    isFavorite: (Channel) -> Boolean = { false },
    onChannelClick: (Channel) -> Unit,
    onChannelLongClick: ((Channel) -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val isScrollingProvider = remember(listState) { { listState.isScrollInProgress } }

    LaunchedEffect(selectedGroupIndex, channels.size) {
        val index = if (scrollTargetName == null) -1 else channels.indexOfFirst { it.name == scrollTargetName }
        listState.scrollToItem((index - 2).coerceAtLeast(0))
    }

    Column(modifier) {
        PortraitChipRow(
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            labels = groupLabels,
            selectedIndex = selectedGroupIndex,
            onSelect = onGroupSelected,
        )
        // 滚动时台标暂缓加载，与横屏频道网格的做法一致
        CompositionLocalProvider(LocalListScrolling provides isScrollingProvider) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            ) {
                itemsIndexed(channels) { index, channel ->
                    PortraitChannelListItem(
                        channelProvider = { channel },
                        corners = segmentedCorners(index, channels.size),
                        recentEpgProgrammeProvider = {
                            epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
                        },
                        isSelectedProvider = { isSelected(channel) },
                        isFavoriteProvider = { isFavorite(channel) },
                        onClick = { onChannelClick(channel) },
                        onLongClick = onChannelLongClick?.let { callback -> { callback(channel) } },
                    )
                }
            }
        }
    }
}
