package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.LazyRow
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.ProgressBarDefaults
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.material.items
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.channels.components.rememberEpgProgrammeRecent
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
@Composable
fun DashboardHistoryList(
    modifier: Modifier = Modifier,
    channelHistoryListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
) {
    val channelHistoryList = channelHistoryListProvider()

    val childPadding = rememberChildPadding()
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_recently_watched),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = childPadding.start),
        )

        if (channelHistoryList.isEmpty()) {
            // Calm empty state: no error styling, clear next action
            Text(
                text = "还没有观看记录，开始观看频道后将自动记录",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = childPadding.start),
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end),
            ) { runtime ->
                items(channelHistoryList, runtime, key = { channel -> channel.hash }) { itemModifier, channel ->
                    val recentEpgProgrammeProvider by rememberUpdatedState(
                        newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
                    )
                    DashboardHistoryItem(
                        modifier = itemModifier,
                        channel = channel,
                        recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                        onSelected = { onChannelSelected(channel) },
                    )
                }
            }
        }
    }
}

/** 最近观看横卡：台标底板 + 台名 + 当前节目 + 平直进度；聚焦反色 + 1.04 缩放 */
@Composable
private fun DashboardHistoryItem(
    modifier: Modifier = Modifier,
    channel: Channel,
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent?,
    onSelected: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val nowProgramme = rememberEpgProgrammeRecent(recentEpgProgrammeProvider)?.now

    Surface(
        modifier = modifier
            .width(268.dp)
            .height(80.dp)
            // 长按与原来的卡片一致：吃掉，不触发任何操作
            .handleKeyEvents(onSelect = onSelected, onLongSelect = {}),
        isFocusable = true,
        shape = dynamicCinema.shapes.item,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedScale = dynamicCinema.focus.scale,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelLogo(
                channelProvider = { channel },
                modifier = Modifier.width(112.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = nowProgramme?.title ?: stringResource(R.string.ui_dashboard_featured_no_program),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isFocused) dynamicCinema.focus.content.copy(alpha = 0.74f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (nowProgramme != null && Configs.uiShowEpgProgrammeProgress) {
                    ProgressBar(
                        progress = nowProgramme.progress(),
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .fillMaxWidth()
                            .height(3.dp),
                        colors = if (isFocused) {
                            ProgressBarColors(
                                barColor = dynamicCinema.focus.content.copy(alpha = 0.22f),
                                progressColor = dynamicCinema.focus.accent,
                            )
                        } else {
                            ProgressBarDefaults.colors()
                        },
                    )
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardFavoriteListPreview() {
    MyTvTheme {
        AppScreen {
            DashboardFavoriteList(
                modifier = Modifier.padding(vertical = 20.dp),
                channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
            )
        }
        PreviewWithLayoutGrids { }
    }
}
