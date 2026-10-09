@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package top.yogiczy.mytv.tv.ui.screen.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemLogo
import top.yogiczy.mytv.tv.ui.screen.channels.components.rememberEpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.components.portrait.Corners
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitChannelListItem
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitIconButton
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitPressable
import top.yogiczy.mytv.tv.ui.screen.components.portrait.SegmentedGap
import top.yogiczy.mytv.tv.ui.screen.components.portrait.emphasized
import top.yogiczy.mytv.tv.ui.screen.components.portrait.portraitContainerColor
import top.yogiczy.mytv.tv.ui.screen.components.portrait.segmentedCorners
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.DashboardModuleSpec
import top.yogiczy.mytv.tv.ui.screen.dashboard.components.dashboardModules
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 竖屏首页：大号弹性应用栏（标题 + 订阅源副标题）、「继续观看」英雄卡、功能入口、收藏、最近观看。
 * 参数与 DashboardScreen 相同（少一个用不到的 onChannelFavoriteToggle）。
 */
@Composable
fun DashboardPortraitScreen(
    currentIptvSourceProvider: () -> IptvSource,
    channelFavoriteListProvider: () -> ChannelFavoriteList,
    channelHistoryListProvider: () -> ChannelList,
    onChannelSelected: (Channel) -> Unit,
    epgListProvider: () -> EpgList,
    toLiveScreen: () -> Unit,
    toChannelsScreen: () -> Unit,
    toFavoritesScreen: () -> Unit,
    toSearchScreen: () -> Unit,
    toEPGScreen: () -> Unit,
    toMultiViewScreen: () -> Unit,
    toPushScreen: () -> Unit,
    toSettingsScreen: () -> Unit,
    toAboutScreen: () -> Unit,
    toSettingsIptvSourceScreen: () -> Unit,
    onBackPressed: () -> Unit,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    val colors = MaterialTheme.colorScheme
    val lastPlay = settingsViewModel.iptvChannelLastPlay
    val favorites = channelFavoriteListProvider().take(6)
    val history = channelHistoryListProvider()
    val modules = dashboardModules(
        favoriteEnable = Configs.iptvChannelFavoriteEnable,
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
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    AppScreen(onBackPressed = onBackPressed) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                subtitle = {
                    // 副标题就是订阅源切换入口
                    PortraitPressable(
                        corners = Corners.all(8.dp),
                        pressedCorners = Corners.all(4.dp),
                        color = colors.surface.copy(alpha = 0f),
                        contentColor = colors.onSurfaceVariant,
                        onClick = toSettingsIptvSourceScreen,
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = currentIptvSourceProvider().name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                actions = {
                    PortraitIconButton(Filled.Search, stringResource(R.string.ui_dashboard_module_search), toSearchScreen)
                    PortraitIconButton(Filled.Settings, stringResource(R.string.ui_dashboard_module_settings), toSettingsScreen)
                },
                // ProvideAdaptiveLayout 已经让出了状态栏，这里不能再加一次
                windowInsets = WindowInsets(0),
                // 透明：底下是整窗主题背景。列表排在应用栏下方而不是滚到它底下，滚动后也不需要换实色
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
                scrollBehavior = scrollBehavior,
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            ) {
                if (lastPlay.name.isNotBlank()) {
                    item {
                        ContinueWatchingCard(
                            channel = lastPlay,
                            epgListProvider = epgListProvider,
                            onPlay = toLiveScreen,
                        )
                    }
                }

                item {
                    ModuleGrid(modules = modules)
                }

                if (Configs.iptvChannelFavoriteEnable) {
                    item {
                        SectionTitle(
                            title = stringResource(R.string.ui_dashboard_module_favorites),
                            actionLabel = stringResource(R.string.ui_portrait_view_all),
                            onAction = toFavoritesScreen,
                        )
                    }
                    if (favorites.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.ui_portrait_favorites_empty_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    } else {
                        // 不传 key：同名频道可能出现两次
                        itemsIndexed(favorites) { index, favorite ->
                            PortraitChannelListItem(
                                channelProvider = { favorite.channel },
                                corners = segmentedCorners(index, favorites.size),
                                recentEpgProgrammeProvider = {
                                    epgListProvider().recentProgramme(favorite.channel, Configs.epgSourceFollowIptv)
                                },
                                onClick = { onChannelSelected(favorite.channel) },
                            )
                        }
                    }
                }

                if (settingsViewModel.iptvChannelHistoryEnable && history.isNotEmpty()) {
                    item { SectionTitle(title = stringResource(R.string.ui_portrait_recent)) }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(history.take(20)) { channel ->
                                RecentChannelCard(channel = channel, onClick = { onChannelSelected(channel) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 英雄区：与播放页「正在播放」卡同一套语言——中性容器，主题色只做点缀（曲奇形台标、波浪进度、「继续播放」主按钮）。
 * - 首行：台标 + 小字（「继续观看」，有节目时接台名）+ 单行标题（节目名，没有节目信息时是台名）。
 * - 进度行：起止时间夹着波浪进度，有节目时出现。
 * - 底行：左边「继续播放」主按钮（关键操作保留文字标签），右边剩余时间，与上方的结束时间对齐。
 */
@Composable
private fun ContinueWatchingCard(
    channel: Channel,
    epgListProvider: () -> EpgList,
    onPlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val recent = rememberEpgProgrammeRecent({
        epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
    })
    val now = recent?.now
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val continueWatching = stringResource(R.string.ui_portrait_continue_watching)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(portraitContainerColor())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(colors.primaryContainer)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ChannelsChannelItemLogo(modifier = Modifier.fillMaxSize(), channelProvider = { channel }) {
                        Text(
                            text = channel.no,
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            color = colors.onPrimaryContainer,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (now != null) "$continueWatching · ${channel.name}" else continueWatching,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = now?.title ?: channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (now != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(timeFormat.format(now.startAt), style = timeStyle, color = colors.onSurfaceVariant)
                    LinearWavyProgressIndicator(
                        progress = { now.progress().coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f),
                        color = colors.primary,
                        trackColor = colors.outlineVariant,
                    )
                    Text(timeFormat.format(now.endAt), style = timeStyle, color = colors.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PortraitPressable(
                    modifier = Modifier.height(40.dp),
                    corners = Corners.all(20.dp),
                    pressedCorners = Corners.all(12.dp),
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    onClick = onPlay,
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.ui_portrait_continue_play),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (now != null) {
                    Text(
                        text = stringResource(R.string.ui_portrait_remaining_minutes, now.remainingMinutes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 5 列功能入口：「直播」实心 primary + 圆形（唯一不同形状，强调主入口），主要浏览入口 secondaryContainer，工具类最安静。 */
@Composable
private fun ModuleGrid(modules: List<DashboardModuleSpec>) {
    val colors = MaterialTheme.colorScheme
    val columns = 5
    Column(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        modules.chunked(columns).forEachIndexed { rowIndex, row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEachIndexed { columnIndex, module ->
                    val isLive = rowIndex == 0 && columnIndex == 0
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PortraitIconButton(
                            imageVector = module.imageVector,
                            contentDescription = null,
                            onClick = module.onSelected,
                            size = 56.dp,
                            color = when {
                                isLive -> colors.primary
                                module.isPrimary -> colors.secondaryContainer
                                else -> portraitContainerColor()
                            },
                            contentColor = when {
                                isLive -> colors.onPrimary
                                module.isPrimary -> colors.onSecondaryContainer
                                else -> colors.onSurface
                            },
                            corners = Corners.all(if (isLive) 28.dp else 20.dp),
                            pressedCorners = Corners.all(if (isLive) 20.dp else 12.dp),
                        )
                        Text(
                            text = stringResource(module.title),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RecentChannelCard(channel: Channel, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PortraitPressable(
        modifier = Modifier.width(96.dp),
        corners = Corners.all(16.dp),
        pressedCorners = Corners.all(24.dp),
        color = portraitContainerColor(),
        contentColor = colors.onSurface,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChannelsChannelItemLogo(modifier = Modifier.size(width = 48.dp, height = 32.dp), channelProvider = { channel }) {
                Text(channel.no, style = MaterialTheme.typography.labelLarge)
            }
            Text(channel.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionTitle(title: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (actionLabel != null) {
            PortraitPressable(
                corners = Corners.all(16.dp),
                pressedCorners = Corners.all(8.dp),
                color = colors.surface.copy(alpha = 0f),
                contentColor = colors.primary,
                onClick = onAction,
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}
