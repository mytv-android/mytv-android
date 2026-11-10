package com.github.mytv.android.ui.screen.player.portrait

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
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
import com.github.mytv.android.ui.screen.components.portrait.PortraitConnectedButtonGroup
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.screen.components.portrait.PortraitSegment
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.rememberLiveProgramme
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.components.getErrorCodeDesc
import com.github.mytv.android.ui.screensold.videoplayer.components.rememberDisplayedVideoPlayerError
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.PaneBounds
import com.github.mytv.android.ui.utils.PaneLayoutState
import com.github.mytv.android.ui.utils.PaneSplit

enum class PortraitPlayerTab { CHANNELS, EPG, MORE }

/**
 * 竖屏播放页视频下方的面板：「正在播放」英雄卡 + 连接式按钮组 Tab + 当前 Tab 内容。
 * 当前 Tab 由调用方持有：全屏（横屏）时本面板不在界面上，状态放在这里会在退回竖屏后丢失。
 * 大屏分栏时两部分分开摆放，见 [PortraitPlayerPanes]。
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
    // 不画整页底色：下面是 ProvideAdaptiveLayout 铺满整窗的主题背景
    Column(modifier = modifier) {
        PortraitNowPlayingCard(
            mainContentState = mainContentState,
            epgListProvider = epgListProvider,
            onChannelFavoriteToggle = onChannelFavoriteToggle,
            settingsViewModel = settingsViewModel,
        )

        PortraitPlayerTabs(
            modifier = Modifier.weight(1f),
            tab = tab,
            onTabChange = onTabChange,
            mainContentState = mainContentState,
            isLoadingProvider = isLoadingProvider,
            filteredChannelGroupListProvider = filteredChannelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProvider,
            historyChannelListProvider = historyChannelListProvider,
            epgListProvider = epgListProvider,
            onChannelFavoriteToggle = onChannelFavoriteToggle,
            onRequestFullscreen = onRequestFullscreen,
            toSettingsScreen = toSettingsScreen,
            toDashboardScreen = toDashboardScreen,
            toEpgGuideScreen = toEpgGuideScreen,
            onClearCache = onClearCache,
            onForceSoftDecodeModified = onForceSoftDecodeModified,
        )
    }
}

/** 分栏时 Tab 面板与上方（折痕、栏顶或视频）的间距，与手机上「正在播放」卡的下边距一致 */
private val PaneTabsTopGap = 12.dp

/**
 * 大屏分栏时的竖屏播放面板：「正在播放」卡与 Tab 面板分开摆放，外观与 [PortraitPlayerPanel] 相同。
 * 视频由调用方（MainContent 的视频 Box，调用点不变）按 [portraitPaneVideoRect] 摆放，这里只摆面板。
 * - 左右分：卡片在第一栏视频下方；Tab 面板占满第二栏（顶部留 12dp）。
 * - 上下分：卡片在上半区放得下就紧贴视频，放不下挪到下半区顶部；Tab 面板占下半区余下部分。
 * - 算不出两栏时退回单栏：视频、卡片、Tab 面板自上而下排，同手机。
 * 本节点须铺满 [paneLayoutState] 所在的容器并从容器原点摆放；遮挡型铰链区域不放任何内容。
 */
@Composable
fun PortraitPlayerPanes(
    paneLayoutState: PaneLayoutState,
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
    // 两个子节点：PortraitNowPlayingCard、PortraitPlayerTabs 各自只有一个根布局
    Layout(
        modifier = modifier,
        content = {
            PortraitNowPlayingCard(
                mainContentState = mainContentState,
                epgListProvider = epgListProvider,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                settingsViewModel = settingsViewModel,
            )
            PortraitPlayerTabs(
                tab = tab,
                onTabChange = onTabChange,
                mainContentState = mainContentState,
                isLoadingProvider = isLoadingProvider,
                filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                epgListProvider = epgListProvider,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                onRequestFullscreen = onRequestFullscreen,
                toSettingsScreen = toSettingsScreen,
                toDashboardScreen = toDashboardScreen,
                toEpgGuideScreen = toEpgGuideScreen,
                onClearCache = onClearCache,
                onForceSoftDecodeModified = onForceSoftDecodeModified,
            )
        },
    ) { measurables, constraints ->
        val (cardMeasurable, tabsMeasurable) = measurables
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val split = paneLayoutState.split
        // 与 portraitPaneVideoRect 同一口径：分栏刚退出的那一帧按单栏摆
        val bounds = if (split == PaneSplit.NONE) null else paneLayoutState.bounds(width, height)
        val video = portraitPaneVideoRect(split, bounds, width)
        val gap = PaneTabsTopGap.roundToPx()

        when {
            bounds == null -> {
                val card = cardMeasurable.measure(Constraints.fixedWidth(width))
                val tabsTop = video.bottom + card.height
                val tabs = tabsMeasurable.measure(Constraints.fixed(width, (height - tabsTop).coerceAtLeast(0)))
                layout(width, height) {
                    card.place(0, video.bottom)
                    tabs.place(0, tabsTop)
                }
            }

            split == PaneSplit.TOP_BOTTOM -> {
                val top = bounds.first
                val bottom = bounds.second
                val card = cardMeasurable.measure(Constraints.fixedWidth(top.width))
                val cardInTop = video.bottom + card.height <= top.bottom
                val tabsTop = if (cardInTop) bottom.top + gap else bottom.top + card.height
                val tabs = tabsMeasurable.measure(
                    Constraints.fixed(bottom.width, (bottom.bottom - tabsTop).coerceAtLeast(0)),
                )
                layout(width, height) {
                    if (cardInTop) card.place(top.left, video.bottom) else card.place(bottom.left, bottom.top)
                    tabs.place(bottom.left, tabsTop)
                }
            }

            else -> {
                val first = bounds.first
                val second = bounds.second
                val card = cardMeasurable.measure(Constraints.fixedWidth(first.width))
                val tabs = tabsMeasurable.measure(
                    Constraints.fixed(second.width, (second.height - gap).coerceAtLeast(0)),
                )
                layout(width, height) {
                    card.place(first.left, video.bottom)
                    tabs.place(second.left, second.top + gap)
                }
            }
        }
    }
}

/**
 * 分栏时视频的矩形（容器坐标，px）：在第一栏（左右分为左栏，上下分为上半区）顶部水平居中，16:9，
 * 宽取栏宽与「栏高 × 16/9」的较小值（左右分时通常就是栏宽）。算不出两栏时（[bounds] 为 null）铺满容器宽，同手机。
 */
internal fun portraitPaneVideoRect(split: PaneSplit, bounds: PaneBounds?, containerWidthPx: Int): IntRect {
    val region = bounds?.first
    if (split == PaneSplit.NONE || region == null) {
        return IntRect(0, 0, containerWidthPx, containerWidthPx * 9 / 16)
    }
    val width = minOf(region.width, region.height * 16 / 9)
    val left = region.left + (region.width - width) / 2
    return IntRect(left, region.top, left + width, region.top + width * 9 / 16)
}

/**
 * 分栏时视频 Box 的 modifier：只换位置和尺寸（按 [portraitPaneVideoRect]），视频 Box 调用点不变，播放器不重建。
 * 视频 Box 须是 [state] 所在容器的直接子节点。本节点报告整个容器的尺寸、按绝对坐标摆放内容：
 * 父 Box 总把它摆在原点，从右到左语言下也与 [PortraitPlayerPanes] 一致，不镜像。
 */
fun Modifier.portraitPaneVideo(state: PaneLayoutState): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val rect = portraitPaneVideoRect(state.split, state.bounds(width, height), width)
    val placeable = measurable.measure(Constraints.fixed(rect.width, rect.height))
    layout(width, height) {
        placeable.place(rect.left, rect.top)
    }
}

/**
 * 「正在播放」卡（外观见 NowPlayingCard），竖屏面板与大屏分栏共用。
 * 播放失败时上方多一张报错卡（见 PlayerErrorCard）；两张卡包在同一个 Column 里，分栏布局仍只摆一个子节点。
 */
@Composable
fun PortraitNowPlayingCard(
    mainContentState: MainContentState,
    epgListProvider: () -> EpgList,
    onChannelFavoriteToggle: (Channel) -> Unit,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    Column {
        PlayerErrorCard(videoPlayerState = mainContentState.videoPlayerState)
        NowPlayingCard(
            mainContentState = mainContentState,
            epgListProvider = epgListProvider,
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
    }
}

/**
 * 报错卡：竖屏画面里只留图标 +「播放失败」（见 VideoPlayerError），完整内容放在这里，与横屏浮层同样五项：
 * 标题、错误码、播放器原始信息、错误说明、建议。与「正在播放」卡同一容器（中性底、hero 圆角），error 色只用在图标上。
 * 出现 / 消失时机与画面里的标记共用 [rememberDisplayedVideoPlayerError]（报错 3 秒后）；组件未就绪时画面另有提示，这里不出。
 * 最高 240dp，超出在卡内滚动，免得把下面的 Tab 面板挤没。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerErrorCard(videoPlayerState: VideoPlayerState) {
    if (videoPlayerState.componentNotReady != null) return
    val (error, detail) = rememberDisplayedVideoPlayerError(
        errorProvider = { videoPlayerState.error },
        errorDetailProvider = { videoPlayerState.errorDetail },
    ) ?: return
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .clip(LocalDynamicCinemaTokens.current.shapes.hero)
            .background(portraitContainerColor())
            .heightIn(max = 240.dp)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(Filled.ErrorRes),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = colors.error,
                )
                Text(text = "播放失败", style = MaterialTheme.typography.titleMediumEmphasized)
            }
            Text(
                text = error,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
            )
            detail?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
            getErrorCodeDesc(error)?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
            Text(
                text = "请尝试切换线路或返回",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** Tab 面板：连接式按钮组 Tab + 当前 Tab 内容（占满余下高度），竖屏面板与大屏分栏共用 */
@Composable
fun PortraitPlayerTabs(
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
) {
    val segments = listOf(
        PortraitSegment(stringResource(R.string.ui_portrait_tab_channels), Filled.FormatListBulleted),
        PortraitSegment(stringResource(R.string.ui_channel_view_epg), Filled.TvGuide),
        PortraitSegment(stringResource(R.string.ui_portrait_tab_more), Filled.GridView),
    )

    Column(modifier = modifier) {
        PortraitConnectedButtonGroup(
            modifier = Modifier.padding(horizontal = 16.dp),
            segments = segments,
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
 * 线路分体按钮 secondaryContainer）。整块铺 primaryContainer 在「跟随背景取色」等方案下是一大片高饱和亮色，
 * 压过视频，也和主题背景不协调。台标用 80dp 宽的 16:9 台标位，真实台标优先（见 ChannelLogo）。
 * - 首行：台标 + 小字（台名；回看为「回放 · 台名」；无节目信息时写明）+ 单行标题 + 收藏切换。
 * - Tag 行：画质与音轨 Tag（分辨率/HDR/声道等，判定见 playerQualityTags），中性底 6dp；横屏频道信息面板有同一批标记；无元数据时不占位。
 * - 进度行：起止时间夹着平直进度条（不用波浪，见 ProgressBar），只在直播且有节目时出现。
 * - 底行：左边线路分体按钮（多线路时），右边剩余时间，与上方的结束时间对齐；两者都没有就不出现，卡片只剩首行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingCard(
    mainContentState: MainContentState,
    epgListProvider: () -> EpgList,
    isFavoriteProvider: () -> Boolean,
    onToggleFavorite: () -> Unit,
    onNextLine: () -> Unit,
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
                    Text(
                        text = programme?.title ?: channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (Configs.iptvChannelFavoriteEnable) {
                    val isFavorite = isFavoriteProvider()
                    // M3E 切换按钮：未选圆形描边，选中收成方圆并填 primary；按下收到 8dp（圆角过渡由 PortraitPressable 处理）
                    PortraitIconButton(
                        imageVector = if (isFavorite) Filled.Favorite else Outlined.Favorite,
                        contentDescription = null,
                        onClick = onToggleFavorite,
                        size = 40.dp,
                        iconSize = 20.dp,
                        color = if (isFavorite) colors.primary else Color.Transparent,
                        contentColor = if (isFavorite) colors.onPrimary else colors.onSurfaceVariant,
                        border = if (isFavorite) null else BorderStroke(1.dp, colors.outlineVariant),
                        corners = Corners.all(if (isFavorite) 12.dp else 20.dp),
                        pressedCorners = Corners.all(8.dp),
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
