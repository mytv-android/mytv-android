package com.github.mytv.android.ui.screen.player.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.remainingMinutes
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.screen.components.PlayerQualityTagView
import com.github.mytv.android.ui.screen.components.playerQualityTags
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.screen.components.portrait.PortraitTabRow
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.rememberLiveProgramme
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs

enum class PortraitPlayerTab { CHANNELS, EPG, MORE }

/**
 * 竖屏播放页视频下方的面板：「正在播放」英雄卡 + M3 主 Tab + 当前 Tab 内容。
 * 当前 Tab 由调用方持有：全屏（横屏）时本面板不在界面上，状态放在这里会在退回竖屏后丢失。
 */
@Composable
fun PortraitPlayerPanel(
    modifier: Modifier = Modifier,
    tab: PortraitPlayerTab,
    onTabChange: (PortraitPlayerTab) -> Unit,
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
    val tabLabels = listOf(
        stringResource(R.string.ui_portrait_tab_channels),
        stringResource(R.string.ui_channel_view_epg),
        stringResource(R.string.ui_portrait_tab_more),
    )

    // 不画整页底色：下面是 ProvideAdaptiveLayout 铺满整窗的主题背景
    Column(modifier = modifier) {
        NowPlayingCard(
            mainContentState = mainContentState,
            epgListProvider = epgListProvider,
            isFavoriteProvider = {
                settingsViewModel.iptvChannelFavoriteList.any {
                    it.channel.name == mainContentState.currentChannel.name
                }
            },
            onToggleFavorite = { onChannelFavoriteToggle(mainContentState.currentChannel) },
            onShowLines = { mainContentState.isChannelLineScreenVisible = true },
        )

        PortraitTabRow(
            labels = tabLabels,
            selectedIndex = tab.ordinal,
            onSelect = { onTabChange(PortraitPlayerTab.entries[it]) },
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
 * 「正在播放」卡：与列表同系的中性容器、20dp 圆角（shapes.hero），主题色只做点缀（进度、收藏用 primary，
 * 线路按钮 secondaryContainer）。整块铺 primaryContainer 在「跟随背景取色」等方案下是一大片高饱和亮色，
 * 压过视频，也和主题背景不协调。台标用 80dp 宽的 16:9 台标位，真实台标优先（见 ChannelLogo）。
 * - 首行：台标 + 小字（直播 error 红点 + 台名；回看为 tertiary 点 +「回放 · 台名」；无节目信息时写明）+ 单行标题 + 收藏切换。
 * - Tag 行：画质与音轨 Tag（分辨率/HDR/声道等，判定见 playerQualityTags），中性底 6dp；横屏频道信息面板有同一批标记；无元数据时不占位。
 * - 进度行：起止时间夹着平直进度条（不用波浪，见 ProgressBar），只在直播且有节目时出现。
 * - 底行：左边线路按钮（多线路时），右边剩余时间，与上方的结束时间对齐；两者都没有就不出现，卡片只剩首行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingCard(
    mainContentState: MainContentState,
    epgListProvider: () -> EpgList,
    isFavoriteProvider: () -> Boolean,
    onToggleFavorite: () -> Unit,
    onShowLines: () -> Unit,
) {
    val channel = mainContentState.currentChannel
    val playback = mainContentState.currentPlaybackEpgProgramme?.takeIf { !it.isVirtual }
    // 不用 mainContentState.currentEpgProgramme：它不可观察，节目单晚到时会一直停在「暂无节目信息」
    val liveNow = rememberLiveProgramme(channel, epgListProvider)
    val programme = playback ?: liveNow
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                // 直播红点用 error（同视频角标）；回看用 tertiary
                                .background(if (playback != null) colors.tertiary else colors.error),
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
                    // 收藏开关：圆形描边按钮，形状不随状态变；开 = 实心心形 + primary，关 = 描边心形
                    PortraitIconButton(
                        imageVector = if (isFavorite) Filled.Favorite else Outlined.Favorite,
                        contentDescription = null,
                        onClick = onToggleFavorite,
                        size = 40.dp,
                        iconSize = 20.dp,
                        contentColor = if (isFavorite) colors.primary else colors.onSurfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    )
                }
            }

            // 横屏频道信息面板的画质/音轨 Tag 在竖屏的落点：元数据没到时（WebView 线路等）整行不占位
            val qualityTags = playerQualityTags(mainContentState.videoPlayerState.metadata)
            if (qualityTags.isNotEmpty()) {
                // 中性底：内容色（onSurface）10%，文字次要色；圆角 6 由 Tag 自带
                val qualityTagColors = TagDefaults.colors(contentColor = colors.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    qualityTags.forEach { qualityTag ->
                        PlayerQualityTagView(
                            tag = qualityTag,
                            size = TagSize.Default,
                            colors = qualityTagColors,
                        )
                    }
                }
            }

            if (liveProgramme != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(timeFormat.format(liveProgramme.startAt), style = timeStyle, color = colors.onSurfaceVariant)
                    ProgressBar(
                        progress = liveProgramme.progress(now),
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp),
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
                        LineButton(
                            label = stringResource(
                                R.string.ui_portrait_line_format,
                                mainContentState.currentChannelLineIdx + 1,
                                channel.lineList.size,
                            ),
                            onClick = onShowLines,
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

/** 线路按钮（小号 tonal，40dp 全圆，secondaryContainer）：图标 +「线路 n/m」+ 下拉箭头，点哪里都打开线路弹层。 */
@Composable
private fun LineButton(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PortraitPressable(
        modifier = Modifier.height(40.dp),
        corners = Corners.all(20.dp),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
            Icon(Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}
