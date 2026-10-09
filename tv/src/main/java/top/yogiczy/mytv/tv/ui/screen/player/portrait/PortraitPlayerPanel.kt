@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package top.yogiczy.mytv.tv.ui.screen.player.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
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
import top.yogiczy.mytv.tv.ui.screen.components.portrait.portraitContainerColor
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
 * 「正在播放」卡：与列表同系的中性容器，主题色只做点缀（曲奇形台标 primaryContainer、波浪进度 primary、
 * 收藏 tertiaryContainer、线路 secondaryContainer）。整块铺 primaryContainer 在「跟随背景取色」等方案下
 * 是一大片高饱和亮色，压过视频，也和主题背景不协调。
 * - 首行：台标 + 小字（直播红点 + 台名；回看为 tertiary 点 +「回放 · 台名」；无节目信息时写明）+ 单行标题 + 收藏切换。
 * - 进度行：起止时间夹着波浪进度，只在直播且有节目时出现。
 * - 底行：左边线路分体按钮（多线路时），右边剩余时间，与上方的结束时间对齐；两者都没有就不出现，卡片只剩首行。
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
    // 直播且有节目信息时才有进度与剩余时间；回看进度在「播放控制」里看
    val liveProgramme = programme?.takeIf { playback == null }
    val hasLines = channel.lineList.size > 1
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val colors = MaterialTheme.colorScheme
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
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
                    ChannelsChannelItemLogo(
                        modifier = Modifier.fillMaxSize(),
                        channelProvider = { channel },
                    ) {
                        Text(
                            text = channel.no,
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                            color = colors.onPrimaryContainer,
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                // 直播红点是广播行业惯例的固定色（同视频角标）；回看用 tertiary
                                .background(if (playback != null) colors.tertiary else LiveDotRed),
                        )
                        Text(
                            text = when {
                                programme == null -> stringResource(R.string.ui_portrait_no_programme)
                                playback != null -> "${stringResource(R.string.ui_channel_info_replay)} · ${channel.name}"
                                else -> channel.name
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = programme?.title ?: channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (Configs.iptvChannelFavoriteEnable) {
                    val isFavorite = isFavoriteProvider()
                    // M3E 切换按钮：未选圆形描边，选中收成方圆并填 tertiaryContainer
                    PortraitIconButton(
                        imageVector = if (isFavorite) Filled.Favorite else Outlined.Favorite,
                        contentDescription = null,
                        onClick = onToggleFavorite,
                        size = 40.dp,
                        iconSize = 20.dp,
                        color = if (isFavorite) colors.tertiaryContainer else Color.Transparent,
                        contentColor = if (isFavorite) colors.onTertiaryContainer else colors.onSurfaceVariant,
                        border = if (isFavorite) null else BorderStroke(1.dp, colors.outlineVariant),
                        corners = Corners.all(if (isFavorite) 12.dp else 20.dp),
                        pressedCorners = Corners.all(8.dp),
                    )
                }
            }

            if (liveProgramme != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(timeFormat.format(liveProgramme.startAt), style = timeStyle, color = colors.onSurfaceVariant)
                    LinearWavyProgressIndicator(
                        progress = { liveProgramme.progress(now).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f),
                        color = colors.primary,
                        trackColor = colors.outlineVariant,
                    )
                    Text(timeFormat.format(liveProgramme.endAt), style = timeStyle, color = colors.onSurfaceVariant)
                }
            }

            if (hasLines || liveProgramme != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasLines) {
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
                    Spacer(modifier = Modifier.weight(1f))
                    if (liveProgramme != null) {
                        Text(
                            text = stringResource(R.string.ui_portrait_remaining_minutes, liveProgramme.remainingMinutes(now)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 分体按钮（小号 32dp）：左半切到下一条线路，右半打开线路弹层。外角全圆 16dp、内角 4dp，secondaryContainer 色调。 */
@Composable
private fun LineSplitButton(label: String, onNextLine: () -> Unit, onShowLines: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PortraitPressable(
            modifier = Modifier.height(32.dp),
            corners = Corners.horizontal(start = 16.dp, end = 4.dp),
            pressedCorners = Corners.horizontal(start = 10.dp, end = 4.dp),
            color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            onClick = onNextLine,
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
        PortraitPressable(
            modifier = Modifier.size(width = 36.dp, height = 32.dp),
            corners = Corners.horizontal(start = 4.dp, end = 16.dp),
            pressedCorners = Corners.all(16.dp),
            color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            onClick = onShowLines,
            contentAlignment = Alignment.Center,
        ) {
            Icon(Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

private val LiveDotRed = Color(0xFFFF5449)
