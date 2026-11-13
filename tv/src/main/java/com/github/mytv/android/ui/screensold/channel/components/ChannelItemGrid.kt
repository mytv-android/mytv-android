package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.material.CenteredBringIntoViewSpec
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.ProvideTvBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import kotlin.math.max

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
    onClose: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val gridSize = 6
    val currentChannel = currentChannelProvider()

    val childPadding = rememberChildPadding()

    val channelList = channelListProvider()
    val currentChannelIndex = channelList.indexOfFirst { it.name == currentChannel.name }
    val listState = rememberLazyGridState(max(0, currentChannelIndex))
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv

    var hasItemFocused by remember { mutableStateOf(false) }

    LaunchedEffect(channelList) {
        if (channelList.isEmpty()) onClose()
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.distinctUntilChanged()
            .collect { _ -> onUserAction() }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.padding(start = childPadding.start),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.ui_channel_count_short, channelList.size),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = LocalContentColor.current.copy(alpha = 0.74f),
            )
        }

        ProvideListScrolling({ listState.isScrollInProgress }) {
        // 聚焦行居中：电视默认规则按顶边定位，左右移焦点时卡片放大会带着整列上下抖
        ProvideTvBringIntoViewSpec(CenteredBringIntoViewSpec) {
        ProvideScrollFadingEdgesBringIntoViewSpec {
            LazyVerticalGrid(
                modifier = Modifier.scrollFadingEdges(listState),
                state = listState,
                columns = GridCells.Fixed(gridSize),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    start = childPadding.start,
                    end = childPadding.end,
                    bottom = childPadding.bottom,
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
                        modifier = Modifier.ifElse(
                            index < gridSize,
                            Modifier.handleKeyEvents(onUp = onClose),
                        ),
                        channelProvider = { channel },
                        onChannelSelected = { onChannelSelected(channel) },
                        onChannelFavoriteToggle = { onChannelFavoriteToggle(channel) },
                        recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                        showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                        initialFocusedProvider = {
                            if (currentChannelIndex >= 0) index == currentChannelIndex && !hasItemFocused
                            else index == 0
                        },
                        onInitialFocused = { hasItemFocused = true },
                        isCurrentPlayingProvider = { index == currentChannelIndex },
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
