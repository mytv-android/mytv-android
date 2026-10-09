@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package top.yogiczy.mytv.tv.ui.screen.player.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.core.designsystem.Icon.Outlined
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemLogo
import top.yogiczy.mytv.tv.ui.screen.components.portrait.Corners
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitConnectedButtonGroup
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitIconButton
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitPressable
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitSegment
import top.yogiczy.mytv.tv.ui.screen.components.portrait.emphasized
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsSubCategories
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.main.components.MainContentState
import top.yogiczy.mytv.tv.ui.utils.Configs

enum class PortraitPlayerTab { CHANNELS, EPG, MORE }

/** 竖屏播放页视频下方的面板：「正在播放」英雄卡 + 连接式按钮组 Tab + 当前 Tab 内容。 */
@Composable
fun PortraitPlayerPanel(
    modifier: Modifier = Modifier,
    mainContentState: MainContentState,
    isLoadingProvider: () -> Boolean,
    filteredChannelGroupListProvider: () -> ChannelGroupList,
    favoriteChannelListProvider: () -> ChannelList,
    historyChannelListProvider: () -> ChannelList,
    epgListProvider: () -> EpgList,
    onChannelFavoriteToggle: (Channel) -> Unit,
    onRequestFullscreen: () -> Unit,
    toSettingsScreen: (SettingsSubCategories?) -> Unit,
    toDashboardScreen: () -> Unit,
    toEpgGuideScreen: (channelHash: Int?, playbackStartAt: Long?) -> Unit,
    onClearCache: () -> Unit,
    onForceSoftDecodeModified: () -> Unit,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    var tab by rememberSaveable { mutableStateOf(PortraitPlayerTab.CHANNELS) }
    val segments = listOf(
        PortraitSegment(stringResource(R.string.ui_portrait_tab_channels), Filled.FormatListBulleted),
        PortraitSegment(stringResource(R.string.ui_channel_view_epg), Filled.TvGuide),
        PortraitSegment(stringResource(R.string.ui_portrait_tab_more), Filled.GridView),
    )

    // 不画整页底色：下面是 ProvideAdaptiveLayout 铺满整窗的主题背景
    Column(modifier = modifier) {
        NowPlayingCard(
            mainContentState = mainContentState,
            isFavoriteProvider = {
                settingsViewModel.iptvChannelFavoriteList.any {
                    it.channel.name == mainContentState.currentChannel.name
                }
            },
            onToggleFavorite = { onChannelFavoriteToggle(mainContentState.currentChannel) },
            onNextLine = {
                val channel = mainContentState.currentChannel
                val size = channel.lineList.size
                if (size > 1) {
                    mainContentState.changeCurrentChannel(channel, (mainContentState.currentChannelLineIdx + 1) % size)
                }
            },
            onShowLines = { mainContentState.isChannelLineScreenVisible = true },
        )

        PortraitConnectedButtonGroup(
            modifier = Modifier.padding(horizontal = 16.dp),
            segments = segments,
            selectedIndex = tab.ordinal,
            onSelect = { tab = PortraitPlayerTab.entries[it] },
        )

        val tabModifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(top = 12.dp)
        when (tab) {
            PortraitPlayerTab.CHANNELS -> PortraitChannelTab(
                modifier = tabModifier,
                mainContentState = mainContentState,
                isLoadingProvider = isLoadingProvider,
                filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                epgListProvider = epgListProvider,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
            )

            PortraitPlayerTab.EPG -> PortraitEpgTab(
                modifier = tabModifier,
                mainContentState = mainContentState,
                epgListProvider = epgListProvider,
            )

            PortraitPlayerTab.MORE -> PortraitMoreTab(
                modifier = tabModifier,
                mainContentState = mainContentState,
                onRequestFullscreen = onRequestFullscreen,
                toSettingsScreen = toSettingsScreen,
                toDashboardScreen = toDashboardScreen,
                toEpgGuideScreen = toEpgGuideScreen,
                onClearCache = onClearCache,
                onForceSoftDecodeModified = onForceSoftDecodeModified,
            )
        }
    }
}

/**
 * 英雄区：primaryContainer、28dp 圆角、曲奇形台标、强调字体的节目名、波浪进度、收藏切换、线路分体按钮。
 * 回看时标题前缀「回放」，不画波浪进度（回放进度在「播放控制」里看）；没有节目信息时台名升为标题。
 * 卡内的按钮、进度只用 primaryContainer / onPrimaryContainer 这一对颜色：有的配色方案（例如跟随背景取色）里
 * primary 与 primaryContainer 几乎同色，用 primary 画会看不见。
 */
@Composable
private fun NowPlayingCard(
    mainContentState: MainContentState,
    isFavoriteProvider: () -> Boolean,
    onToggleFavorite: () -> Unit,
    onNextLine: () -> Unit,
    onShowLines: () -> Unit,
) {
    val channel = mainContentState.currentChannel
    val playback = mainContentState.currentPlaybackEpgProgramme?.takeIf { !it.isVirtual }
    val programme = playback ?: mainContentState.currentEpgProgramme
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(colors.primaryContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onPrimaryContainer) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        // 台标图片按「放在页面底色上」设计（白色台标很常见），曲奇底跟页面同色系，不跟卡片色
                        .background(colors.surface)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ChannelsChannelItemLogo(
                        modifier = Modifier.fillMaxSize(),
                        channelProvider = { channel },
                    ) {
                        Text(channel.no, style = MaterialTheme.typography.labelLarge.emphasized(), color = colors.onSurface)
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (programme == null) stringResource(R.string.ui_portrait_no_programme) else channel.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            programme == null -> channel.name
                            playback != null -> "${stringResource(R.string.ui_channel_info_replay)} · ${programme.title}"
                            else -> programme.title
                        },
                        style = MaterialTheme.typography.headlineSmall.emphasized(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (Configs.iptvChannelFavoriteEnable) {
                    val isFavorite = isFavoriteProvider()
                    // M3E 切换按钮：未选圆形描边，选中方圆实心
                    PortraitIconButton(
                        imageVector = if (isFavorite) Filled.Favorite else Outlined.Favorite,
                        contentDescription = null,
                        onClick = onToggleFavorite,
                        size = 48.dp,
                        color = if (isFavorite) colors.tertiary else colors.primaryContainer,
                        contentColor = if (isFavorite) colors.onTertiary else colors.onPrimaryContainer,
                        border = if (isFavorite) null else BorderStroke(1.dp, colors.onPrimaryContainer.copy(alpha = 0.5f)),
                        corners = Corners.all(if (isFavorite) 14.dp else 24.dp),
                        pressedCorners = Corners.all(10.dp),
                    )
                }
            }

            if (programme != null && playback == null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearWavyProgressIndicator(
                        progress = { programme.progress(now).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.onPrimaryContainer,
                        trackColor = colors.onPrimaryContainer.copy(alpha = 0.24f),
                    )
                    Row {
                        Text(timeFormat.format(programme.startAt), style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = stringResource(R.string.ui_portrait_remaining_minutes, programme.remainingMinutes(now)),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Text(timeFormat.format(programme.endAt), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (channel.lineList.size > 1) {
                LineSplitButton(
                    label = stringResource(
                        R.string.ui_portrait_line_format,
                        mainContentState.currentChannelLineIdx + 1,
                        channel.lineList.size,
                    ),
                    onNextLine = onNextLine,
                    onShowLines = onShowLines,
                )
            }
        }
    }
}

/**
 * 分体按钮：左半切到下一条线路，右半打开线路弹层。内角 4dp，外角全圆（40dp 高 → 20dp）。
 * 色调用 onPrimaryContainer 12% 叠在英雄卡上：任何配色方案下都比卡片深/亮一级，文字对比有保证。
 */
@Composable
private fun LineSplitButton(label: String, onNextLine: () -> Unit, onShowLines: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container = colors.onPrimaryContainer.copy(alpha = 0.12f)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PortraitPressable(
            modifier = Modifier.height(40.dp),
            corners = Corners.horizontal(start = 20.dp, end = 4.dp),
            pressedCorners = Corners.horizontal(start = 12.dp, end = 4.dp),
            color = container,
            contentColor = colors.onPrimaryContainer,
            onClick = onNextLine,
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
        PortraitPressable(
            modifier = Modifier.size(width = 40.dp, height = 40.dp),
            corners = Corners.horizontal(start = 4.dp, end = 20.dp),
            pressedCorners = Corners.all(20.dp),
            color = container,
            contentColor = colors.onPrimaryContainer,
            onClick = onShowLines,
            contentAlignment = Alignment.Center,
        ) {
            Icon(Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}
