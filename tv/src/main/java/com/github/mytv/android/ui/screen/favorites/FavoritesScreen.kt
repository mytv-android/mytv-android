package com.github.mytv.android.ui.screen.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGrid
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelGroupList
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelBrowser
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.core.designsystem.Icon.Outlined

@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier,
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    onChannelFavoriteClear: () -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
) {
    TrackScreen("favorites")
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val channelFavoriteList = channelFavoriteListProvider()
    val groupAllName = stringResource(R.string.ui_channel_group_all)
    // 用 remember 缓存分组结果：之前每次外层重组（settingsVM 字段变化、Snackbar 弹出等）都会重新执行
    // groupBy + map + listOf 链并产生全新的 ChannelGroupList/ChannelGroup/ChannelList 实例，
    // 下游 ChannelsChannelGroupList、ChannelsChannelGrid 因引用变化整体重组。
    val channelFavoriteGroupList = remember(channelFavoriteList, groupAllName) {
        val groupAll = ChannelGroup(
            name = groupAllName,
            channelList = ChannelList(channelFavoriteList.map { it.channel.copy(index = -1) }),
        )
        ChannelGroupList(
            listOf(groupAll) + channelFavoriteList
                .groupBy { it.iptvSourceName }
                .map { (iptvSourceName, list) ->
                    ChannelGroup(
                        name = iptvSourceName,
                        channelList = ChannelList(list.map { it.channel.copy(index = -1) }),
                    )
                }
        )
    }

    var currentChannelGroupIdx by rememberSaveable { mutableIntStateOf(0) }
    val currentChannelGroup = remember(currentChannelGroupIdx, channelFavoriteGroupList) {
        channelFavoriteGroupList.getOrElse(currentChannelGroupIdx) { ChannelGroup() }
    }

    val hasFavorites = channelFavoriteList.isNotEmpty()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text(stringResource(R.string.ui_dashboard_module_favorites)) },
        headerExtra = {
            AppScaffoldHeaderBtn(
                title = stringResource(R.string.ui_favorites_clear),
                imageVector = Outlined.Delete,
                onSelect = onChannelFavoriteClear,
            )
        },
        canBack = true,
        enableTopBarHidden = true,
        onBackPressed = onBackPressed,
    ) { updateTopBarVisibility ->
        if (hasFavorites) {
            if (isPortraitLayout()) {
                PortraitChannelBrowser(
                    modifier = Modifier.fillMaxSize(),
                    groupLabels = channelFavoriteGroupList.map { it.name },
                    selectedGroupIndex = currentChannelGroupIdx,
                    onGroupSelected = { currentChannelGroupIdx = it },
                    channels = currentChannelGroup.channelList,
                    epgListProvider = epgListProvider,
                    onChannelClick = onChannelSelected,
                    // 收藏页里长按 = 取消收藏，与横屏 inFavoriteMode 行为一致
                    onChannelLongClick = onChannelFavoriteToggle,
                )
            } else {
                Column(
                    modifier = Modifier.padding(top = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ChannelsChannelGroupList(
                        channelGroupListProvider = { channelFavoriteGroupList },
                        currentChannelGroupProvider = { currentChannelGroup },
                        onChannelGroupSelected = {
                            currentChannelGroupIdx = channelFavoriteGroupList.indexOf(it)
                        },
                    )

                    ChannelsChannelGrid(
                        channelListProvider = { currentChannelGroup.channelList },
                        onChannelSelected = onChannelSelected,
                        onChannelFavoriteToggle = onChannelFavoriteToggle,
                        epgListProvider = epgListProvider,
                        inFavoriteMode = true,
                        updateTopBarVisibility = updateTopBarVisibility,
                    )
                }
            }
        } else {
            // 空状态（同首页空状态规格）：中性 12dp 方块里的图标 + 标题 + 说明，圆角 20；电视 card 72%，竖屏 card 不透明；不新增操作
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = if (isPortraitLayout()) dynamicCinema.state.card else dynamicCinema.pageCard,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = dynamicCinema.shapes.hero,
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f),
                                    dynamicCinema.shapes.item,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Outlined.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.ui_favorites_empty),
                            modifier = Modifier.padding(top = 18.dp),
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                        )
                        Text(
                            text = stringResource(R.string.ui_favorites_empty_hint),
                            modifier = Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun FavoritesScreenPreview() {
    MyTvTheme {
        FavoritesScreen(
            channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun FavoritesScreenEmptyPreview() {
    MyTvTheme {
        FavoritesScreen()
    }
}