package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.material.items
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItem
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.R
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_recently_watched),
            style = MaterialTheme.typography.titleMedium,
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
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end),
            ) { runtime ->
                items(channelHistoryList, runtime, key = { channel -> channel.hash }) { itemModifier, channel ->
                    val recentEpgProgrammeProvider by rememberUpdatedState(
                        newValue = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) }
                    )
                    ChannelsChannelItem(
                        modifier = itemModifier,
                        channelProvider = { channel },
                        onChannelSelected = { onChannelSelected(channel) },
                        onChannelFavoriteToggle = {  },
                        recentEpgProgrammeProvider = recentEpgProgrammeProvider,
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
