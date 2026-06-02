package top.yogiczy.mytv.tv.ui.screen.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHero
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardFavoriteList
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHeader
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardHistoryList
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardModuleList
import top.yogiczy.mytv.tv.ui.screen.channels.components.rememberEpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.TrackScreen
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.core.designsystem.Icon.Filled

@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    channelFavoriteListProvider: () -> ChannelFavoriteList = { ChannelFavoriteList() },
    channelHistoryListProvider: () -> ChannelList = { ChannelList() },
    onChannelSelected: (Channel) -> Unit = {},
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
    val childPadding = rememberChildPadding()

    val favoriteEnable = Configs.iptvChannelFavoriteEnable
    val historyEnable = settingsVM.iptvChannelHistoryEnable

    // Derive hero channel in priority order: first favorite -> first history -> null
    val channelFavoriteList = channelFavoriteListProvider()
    val channelHistoryList = channelHistoryListProvider()
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val epgList = epgListProvider()
    val heroChannel = remember(channelFavoriteList, channelHistoryList, favoriteEnable, historyEnable) {
        when {
            favoriteEnable && channelFavoriteList.isNotEmpty() -> channelFavoriteList.first().channel
            historyEnable && channelHistoryList.isNotEmpty() -> channelHistoryList.first()
            else -> null
        }
    }
    val heroRecent = key(heroChannel) {
        rememberEpgProgrammeRecent(
            provider = { heroChannel?.let { epgList.recentProgramme(it, epgSourceFollowIptv) } },
            enabled = heroChannel != null,
        )
    }

    AppScreen(
        modifier = modifier,
        onBackPressed = onBackPressed,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.12f),
                        0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.05f),
                        1f to MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.08f),
                    )
                )
        ) {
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
                        onReload = onReload,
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
                        DashboardHero(
                            modifier = Modifier.weight(1.35f),
                            channel = heroChannel,
                            currentProgramme = heroRecent,
                            onPlay = onChannelSelected,
                            onFavoriteToggle = onChannelFavoriteToggle,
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

                item(key = "favorites") {
                    DashboardFavoriteList(
                        modifier = Modifier.padding(
                            start = childPadding.start,
                            end = childPadding.end,
                        ),
                        channelFavoriteListProvider = channelFavoriteListProvider,
                        onChannelSelected = onChannelSelected,
                        onChannelUnFavorite = onChannelFavoriteToggle,
                        epgListProvider = epgListProvider,
                    )
                }

                if (historyEnable) {
                    item(key = "history") {
                        DashboardHistoryList(
                            channelHistoryListProvider = channelHistoryListProvider,
                            onChannelSelected = onChannelSelected,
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

    var isFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onSelect = toSettingsIptvSourceScreen,
                onLongSelect = clearCurrentIptvSourceCache,
                clickableNoIndication = false,
            ),
        color = dynamicCinema.surfaces.content,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedShadowElevation = 8.dp,
        isFocusable = true,
        shape = dynamicCinema.shapes.utility,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = currentIptvSource.name,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                )
            )
            if (isFocused) Icon(Filled.SyncAlt, contentDescription = null)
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
