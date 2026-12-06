package com.github.mytv.android.ui.screen.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelListItem
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.rememberLiveProgramme
import com.github.mytv.android.ui.screen.components.portrait.segmentedCorners
import com.github.mytv.android.ui.screen.dashboard.components.DashboardModuleSpec
import com.github.mytv.android.ui.screen.dashboard.components.dashboardModules
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.AdaptivePanes
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FixedPane
import com.github.mytv.android.ui.utils.LocalWindowLayout
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.isPortraitLayout

/**
 * 竖屏首页：小应用栏（当前订阅源 + 搜索、设置）、「继续观看」英雄卡、功能入口、收藏、最近观看。
 * 参数与 DashboardScreen 相同（少一个用不到的 onChannelFavoriteToggle）。
 */
@Composable
fun DashboardPortraitScreen(
    currentIptvSourceProvider: () -> IptvSource,
    channelFavoriteListProvider: () -> ChannelFavoriteList,
    channelHistoryListProvider: () -> ChannelList,
    onChannelSelected: (Channel) -> Unit,
    onFavoriteChannelSelected: (Channel) -> Unit,
    onHistoryChannelSelected: (Channel) -> Unit,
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
    // 搜索、设置已在顶栏右侧，功能入口里不再重复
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
    ).filterNot {
        it.title == R.string.ui_dashboard_module_search || it.title == R.string.ui_dashboard_module_settings
    }
    // 上下分（桌上姿态）沿用单列
    val isSideBySide = isPortraitLayout() && LocalWindowLayout.current.split == PaneSplit.SIDE_BY_SIDE

    AppScreen(onBackPressed = onBackPressed) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶栏（小应用栏规格，64dp）：标题位就是当前订阅源，点开切换；右侧搜索、设置。不放应用名
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    PortraitPressable(
                        corners = Corners.all(12.dp),
                        pressedCorners = Corners.all(8.dp),
                        color = Color.Transparent,
                        contentColor = colors.onSurface,
                        onClick = toSettingsIptvSourceScreen,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = currentIptvSourceProvider().name,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(24.dp))
                        }
                    }
                }
                PortraitIconButton(Filled.Search, stringResource(R.string.ui_dashboard_module_search), toSearchScreen)
                PortraitIconButton(Filled.Settings, stringResource(R.string.ui_dashboard_module_settings), toSettingsScreen)
            }

            val contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
            if (isSideBySide) {
                // 大屏左右两栏：同一串条目分到两列（左列继续观看、功能入口、最近观看；右列收藏），有折痕时以折痕为界
                AdaptivePanes(
                    modifier = Modifier.weight(1f),
                    fixed = FixedPane.NONE,
                    first = {
                        LazyColumn(
                            contentPadding = contentPadding,
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            continueWatchingAndModuleItems(lastPlay, epgListProvider, toLiveScreen, modules)
                            historyItems(settingsViewModel.iptvChannelHistoryEnable, history, onHistoryChannelSelected)
                        }
                    },
                    second = {
                        LazyColumn(
                            contentPadding = contentPadding,
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            favoriteItems(favorites, epgListProvider, toFavoritesScreen, onFavoriteChannelSelected)
                        }
                    },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    continueWatchingAndModuleItems(lastPlay, epgListProvider, toLiveScreen, modules)
                    favoriteItems(favorites, epgListProvider, toFavoritesScreen, onFavoriteChannelSelected)
                    historyItems(settingsViewModel.iptvChannelHistoryEnable, history, onHistoryChannelSelected)
                }
            }
        }
    }
}

/** 「继续观看」英雄卡（有最近播放时）+ 功能入口 */
private fun LazyListScope.continueWatchingAndModuleItems(
    lastPlay: Channel,
    epgListProvider: () -> EpgList,
    toLiveScreen: () -> Unit,
    modules: List<DashboardModuleSpec>,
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
}

/** 收藏：标题 + 列表（空时是提示），收藏功能关闭时不出现 */
private fun LazyListScope.favoriteItems(
    favorites: List<ChannelFavorite>,
    epgListProvider: () -> EpgList,
    toFavoritesScreen: () -> Unit,
    onChannelSelected: (Channel) -> Unit,
) {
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
}

/** 最近观看：标题 + 横向卡片，观看历史关闭或为空时不出现 */
private fun LazyListScope.historyItems(
    historyEnable: Boolean,
    history: ChannelList,
    onChannelSelected: (Channel) -> Unit,
) {
    if (historyEnable && history.isNotEmpty()) {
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

/**
 * 英雄区：与播放页「正在播放」卡同一套语言——中性容器、20dp 圆角（shapes.hero）+ 80dp 宽的 16:9 台标位（真实台标优先），
 * 主题色只做点缀（进度条、「继续播放」主按钮，全页唯一的实心主按钮）。
 * - 首行：台标 + 小字（「继续观看」，有节目时接台名）+ 单行标题（节目名，没有节目信息时是台名）。
 * - 进度行：起止时间夹着平直进度条，有节目时出现。
 * - 底行：左边「继续播放」主按钮（关键操作保留文字标签），右边剩余时间，与上方的结束时间对齐。
 */
@Composable
private fun ContinueWatchingCard(
    channel: Channel,
    epgListProvider: () -> EpgList,
    onPlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val now = rememberLiveProgramme(channel, epgListProvider)
    // 进度与剩余时间每 30 秒刷新一次
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val continueWatching = stringResource(R.string.ui_portrait_continue_watching)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(LocalDynamicCinemaTokens.current.shapes.hero)
            .background(portraitContainerColor())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ChannelLogo(
                    channelProvider = { channel },
                    modifier = Modifier.width(80.dp),
                    cornerRadius = 12.dp,
                    numberStyle = MaterialTheme.typography.titleMedium,
                )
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
                    ProgressBar(
                        progress = now.progress(nowMs),
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp),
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
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (now != null) {
                    Text(
                        text = stringResource(R.string.ui_portrait_remaining_minutes, now.remainingMinutes(nowMs)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 4 列功能入口（搜索、设置在顶栏，不在这里）。一律同形同色：56dp、12dp 圆角方块，容器色比主题背景亮一级。
 * 「直播」唯一的强调是图标染 primary。按下收成 8dp 圆角。
 */
@Composable
private fun ModuleGrid(modules: List<DashboardModuleSpec>) {
    val colors = MaterialTheme.colorScheme
    val columns = 4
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
                            color = portraitContainerColor(),
                            contentColor = if (isLive) colors.primary else colors.onSurface,
                            corners = Corners.all(12.dp),
                            pressedCorners = Corners.all(8.dp),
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
        corners = Corners.all(12.dp),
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
            ChannelLogo(channelProvider = { channel }, modifier = Modifier.fillMaxWidth())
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
