package com.github.mytv.android.ui.screen.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.dashboard.components.DashboardFavoriteList
import com.github.mytv.android.ui.screen.dashboard.components.DashboardHeader
import com.github.mytv.android.ui.screen.dashboard.components.DashboardHistoryList
import com.github.mytv.android.ui.screen.dashboard.components.DashboardModuleList
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.core.designsystem.Icon.Filled

@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    channelHistoryListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
    onFavoriteChannelSelected: (Channel) -> Unit = onChannelSelected,
    onHistoryChannelSelected: (Channel) -> Unit = onChannelSelected,
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    toLiveScreen: () -> Unit = {},
    toChannelsScreen: () -> Unit = {},
    toFavoritesScreen: () -> Unit = {},
    toSearchScreen: () -> Unit = {},
    toEPGScreen: () -> Unit = {},
    toMultiViewScreen: () -> Unit = {},
    toPushScreen: () -> Unit = {},
    toSettingsScreen: () -> Unit = {},
    toAboutScreen: () -> Unit = {},
    toSettingsIptvSourceScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    TrackScreen("dashboard")
    if (isPortraitLayout()) {
        DashboardPortraitScreen(
            currentIptvSourceProvider = currentIptvSourceProvider,
            channelFavoriteListProvider = channelFavoriteListProvider,
            channelHistoryListProvider = channelHistoryListProvider,
            onChannelSelected = onChannelSelected,
            onFavoriteChannelSelected = onFavoriteChannelSelected,
            onHistoryChannelSelected = onHistoryChannelSelected,
            epgListProvider = epgListProvider,
            toLiveScreen = toLiveScreen,
            toChannelsScreen = toChannelsScreen,
            toFavoritesScreen = toFavoritesScreen,
            toSearchScreen = toSearchScreen,
            toEPGScreen = toEPGScreen,
            toMultiViewScreen = toMultiViewScreen,
            toPushScreen = toPushScreen,
            toSettingsScreen = toSettingsScreen,
            toAboutScreen = toAboutScreen,
            toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
            onBackPressed = onBackPressed,
        )
        return
    }
    val childPadding = rememberChildPadding()

    val historyEnable = settingsVM.iptvChannelHistoryEnable

    AppScreen(
        modifier = modifier,
        onBackPressed = onBackPressed,
    ) {
        // 页面不铺整页底色，直接透出主题背景；容器自己带 72% card
        LazyColumn(
            contentPadding = PaddingValues(bottom = childPadding.bottom),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(key = "header") {
                DashboardHeader(
                    modifier = Modifier.padding(
                        start = childPadding.start,
                        top = 20.dp,
                        end = childPadding.end,
                    ),
                    currentIptvSourceProvider = currentIptvSourceProvider,
                    toSettingsIptvSourceScreen = toSettingsIptvSourceScreen,
                )
            }

            item(key = "feature") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = childPadding.start,
                            end = childPadding.end,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    DashboardFavoriteList(
                        modifier = Modifier.weight(1.35f),
                        channelFavoriteListProvider = channelFavoriteListProvider,
                        onChannelSelected = onFavoriteChannelSelected,
                        onChannelUnFavorite = onChannelFavoriteToggle,
                        epgListProvider = epgListProvider,
                        toLiveScreen = toLiveScreen,
                    )
                    DashboardModuleList(
                        modifier = Modifier
                            .weight(1f)
                            .focusOnLaunched(),
                        toLiveScreen = toLiveScreen,
                        toChannelsScreen = toChannelsScreen,
                        toFavoritesScreen = toFavoritesScreen,
                        toSearchScreen = toSearchScreen,
                        toEPGScreen = toEPGScreen,
                        toMultiViewScreen = toMultiViewScreen,
                        toPushScreen = toPushScreen,
                        toSettingsScreen = toSettingsScreen,
                        toAboutScreen = toAboutScreen,
                    )
                }
            }

            if (historyEnable) {
                item(key = "history") {
                    DashboardHistoryList(
                        channelHistoryListProvider = channelHistoryListProvider,
                        onChannelSelected = onHistoryChannelSelected,
                        epgListProvider = epgListProvider,
                    )
                }
            }

            item(key = "bottom-spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardScreeIptvSource(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    toSettingsIptvSourceScreen: () -> Unit = {},
    clearCurrentIptvSourceCache: () -> Unit = {},
) {
    val currentIptvSource = currentIptvSourceProvider()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    // 订阅源胶囊：静止 card 72%，聚焦反色（按钮不缩放）
    Surface(
        modifier = modifier
            .height(44.dp)
            .handleKeyEvents(
                onSelect = toSettingsIptvSourceScreen,
                onLongSelect = clearCurrentIptvSourceCache,
                clickableNoIndication = false,
            ),
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        isFocusable = true,
        shape = dynamicCinema.shapes.pill,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Filled.SyncAlt, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = currentIptvSource.name,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DashboardScreenScreen() {
    MyTvTheme {
        DashboardScreen(
            currentIptvSourceProvider = { IptvSource(name = "默认订阅源1") },
            channelFavoriteListProvider = { ChannelFavoriteList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelList.EXAMPLE) },
        )
    }
}
