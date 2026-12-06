package com.github.mytv.android.ui.screensold.channel

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.OutlineText
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screensold.channel.components.ChannelItemFocusBleed
import com.github.mytv.android.ui.screensold.channel.components.ChannelItemGrid
import com.github.mytv.android.ui.screensold.channel.components.ChannelItemGroupList
import com.github.mytv.android.ui.screensold.channel.components.ChannelSideList
import com.github.mytv.android.ui.screensold.channel.components.ChannelSideListWidth
import com.github.mytv.android.ui.screensold.channel.components.ChannelSideTab
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.datetime.components.DateTimeDetail
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/** 货架区高度：一组整行 + 下一组探出一截 */
private val ChannelShelfHeight = 188.dp

/** 正在播放区与货架的间距 */
private val ChannelShelfTopGap = 24.dp

/** 左列与货架的间距 */
private val ChannelSideListGap = 24.dp

/** 入场时正在播放区、货架各自上浮的距离 */
private val ChannelScreenEnterRise = 24.dp

/** 入场两拍的间隔 */
private const val ChannelScreenEnterStaggerMillis = 40L

/**
 * 新版频道面板（经典面板关闭时）：不再整屏模糊着色，只在底部托一层视频浮层渐变（高度 = 内容 + VerticalExtent）。
 * 上面是正在播放区（换台信息条同款，不带简介），下面左列收藏 / 最近、右侧频道货架（一组一行，延伸到屏幕右缘）。
 * 右上角只留日期时间。点任意空白处关闭。
 *
 * 换台循环跟着起播来源走：从收藏磁贴 → 上下键在收藏里循环；从最近磁贴 → 在最近里循环；从货架 → 全部频道。
 */
@Composable
fun ChannelScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onChannelSelected: (Channel, ChannelChangeSource) -> Unit = { _, _ -> },
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerRealtimeBitrateProvider: () -> Int? = { null },
    channelFavoriteEnabledProvider: () -> Boolean = { false },
    channelFavoriteListVisibleProvider: () -> Boolean = { false },
    onChannelFavoriteListVisibleChange: (Boolean) -> Unit = {},
    channelHistoryEnabledProvider: () -> Boolean = { false },
    channelHistoryListVisibleProvider: () -> Boolean = { false },
    onChannelHistoryListVisibleChange: (Boolean) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onClose() } }
    ) {
        CompositionLocalProvider(LocalContentColor provides dynamicCinema.videoOverlay.content) {
            // 正在播放区已有频道号，右上角只显示日期时间
            ChannelScreenTopRight()

            ChannelScreenBottom(
                hazeStateProvider = hazeStateProvider,
                channelGroupListProvider = channelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                currentChannelProvider = currentChannelProvider,
                currentChannelLineIdxProvider = currentChannelLineIdxProvider,
                onChannelSelected = onChannelSelected,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                videoPlayerMetadataProvider = videoPlayerMetadataProvider,
                videoPlayerRealtimeBitrateProvider = videoPlayerRealtimeBitrateProvider,
                channelFavoriteEnabledProvider = channelFavoriteEnabledProvider,
                channelFavoriteListVisibleProvider = channelFavoriteListVisibleProvider,
                onChannelFavoriteListVisibleChange = onChannelFavoriteListVisibleChange,
                channelHistoryEnabledProvider = channelHistoryEnabledProvider,
                channelHistoryListVisibleProvider = channelHistoryListVisibleProvider,
                onChannelHistoryListVisibleChange = onChannelHistoryListVisibleChange,
                onUserAction = { screenAutoCloseState.active() },
            )
        }
    }
}

/**
 * 右上角状态：频道号 + 日期星期 / 时分秒（等宽数字），全部纯白描边、不铺底色、不画角落渐变。
 * 经典选台、快捷操作也复用这里。
 */
@Composable
fun ChannelScreenTopRight(
    modifier: Modifier = Modifier,
    channelNumberProvider: () -> String = { "" },
) {
    val childPadding = rememberChildPadding()

    Box(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = childPadding.top, end = childPadding.end),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val channelNumber = channelNumberProvider()
            if (channelNumber.isNotEmpty()) {
                OutlineText(
                    text = channelNumber,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Medium,
                    ),
                    color = Color.White,
                    outlineColor = Color.Black.copy(alpha = 0.45f),
                )
            }
            DateTimeDetail()
        }
    }
}

/** 打开面板时定一次的左列状态：放不放左列、起始列表、初始焦点落左列还是货架 */
private data class ChannelSideInitial(
    val visible: Boolean,
    val tab: ChannelSideTab,
    val requestFocus: Boolean,
)

/**
 * 底部：渐变托底 + 正在播放区 + （左列 + 货架）。
 * 左列显示与否在打开时定下（收藏 / 最近都没开或开了的都为空时不放，货架左移到安全区边距），
 * 面板开着时收藏增删不让整块货架左右挪动。
 */
@Composable
private fun ChannelScreenBottom(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState? = { null },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onChannelSelected: (Channel, ChannelChangeSource) -> Unit = { _, _ -> },
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerRealtimeBitrateProvider: () -> Int? = { null },
    channelFavoriteEnabledProvider: () -> Boolean = { false },
    channelFavoriteListVisibleProvider: () -> Boolean = { false },
    onChannelFavoriteListVisibleChange: (Boolean) -> Unit = {},
    channelHistoryEnabledProvider: () -> Boolean = { false },
    channelHistoryListVisibleProvider: () -> Boolean = { false },
    onChannelHistoryListVisibleChange: (Boolean) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val favoriteEnabled = channelFavoriteEnabledProvider()
    val historyEnabled = channelHistoryEnabledProvider()

    val sideInitial = remember {
        val favoriteList = favoriteChannelListProvider()
        val historyList = historyChannelListProvider()
        val currentName = currentChannelProvider().name
        val favoriteVisible = channelFavoriteListVisibleProvider()
        val historyVisible = channelHistoryListVisibleProvider()
        val source = Configs.iptvChannelChangeSource

        // 焦点跟着起播来源走；来源未知（外部入口）时才用面板上次停留的收藏 / 最近页。
        // 不能只看「正在播的频道恰好被收藏」就跳到收藏：同一个台可能同时在分组里。
        val focusTab = when {
            source == ChannelChangeSource.Favorite &&
                favoriteEnabled && favoriteList.any { it.name == currentName } -> ChannelSideTab.Favorite
            source == ChannelChangeSource.History &&
                historyEnabled && historyList.any { it.name == currentName } -> ChannelSideTab.History
            source == ChannelChangeSource.Auto && favoriteEnabled && favoriteVisible &&
                favoriteList.any { it.name == currentName } -> ChannelSideTab.Favorite
            source == ChannelChangeSource.Auto && historyEnabled && historyVisible &&
                historyList.any { it.name == currentName } -> ChannelSideTab.History
            else -> null
        }
        ChannelSideInitial(
            visible = (favoriteEnabled && favoriteList.isNotEmpty()) || (historyEnabled && historyList.isNotEmpty()),
            tab = focusTab ?: when {
                historyEnabled && historyVisible -> ChannelSideTab.History
                favoriteEnabled -> ChannelSideTab.Favorite
                else -> ChannelSideTab.History
            },
            requestFocus = focusTab != null,
        )
    }

    // 入场：正在播放区、货架先后（隔 40ms）上浮 24dp 并淡入，渐变跟着第一拍淡入。
    // 位移用 defaultSpatialSpec、透明度用 defaultEffectsSpec（同 Drawer 进场）；低性能 / API < 29 / 预览直接到终态
    val animateEnter = !DevicePerformance.isLowPerformance &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        !LocalInspectionMode.current
    // rise：1 = 还沉在下面 24dp，0 = 到位
    val heroAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }
    val heroRise = remember { Animatable(if (animateEnter) 1f else 0f) }
    val shelfAlpha = remember { Animatable(if (animateEnter) 0f else 1f) }
    val shelfRise = remember { Animatable(if (animateEnter) 1f else 0f) }
    val motionScheme = MaterialTheme.motionScheme
    val risePx = with(LocalDensity.current) { ChannelScreenEnterRise.toPx() }
    LaunchedEffect(Unit) {
        if (!animateEnter) return@LaunchedEffect
        launch { heroAlpha.animateTo(1f, motionScheme.defaultEffectsSpec()) }
        launch { heroRise.animateTo(0f, motionScheme.defaultSpatialSpec()) }
        delay(ChannelScreenEnterStaggerMillis)
        launch { shelfAlpha.animateTo(1f, motionScheme.defaultEffectsSpec()) }
        shelfRise.animateTo(0f, motionScheme.defaultSpatialSpec())
    }

    val onShelfChannelSelected: (Channel) -> Unit = {
        onChannelFavoriteListVisibleChange(false)
        onChannelHistoryListVisibleChange(false)
        onChannelSelected(it, ChannelChangeSource.All)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
        ) {
            VideoOverlayScrim(
                edge = VideoOverlayEdge.Bottom,
                hazeState = hazeStateProvider(),
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = heroAlpha.value },
            )

            Column(modifier = Modifier.padding(top = VideoOverlayScrimDefaults.VerticalExtent)) {
                LiveChannelsChannelInfo(
                    modifier = Modifier
                        .padding(start = childPadding.start, end = childPadding.end)
                        .graphicsLayer {
                            translationY = heroRise.value * risePx
                            alpha = heroAlpha.value
                        },
                    channelProvider = currentChannelProvider,
                    channelLineIdxProvider = currentChannelLineIdxProvider,
                    recentEpgProgrammeProvider = {
                        epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                    },
                    isInTimeShiftProvider = isInTimeShiftProvider,
                    currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                    playerMetadataProvider = videoPlayerMetadataProvider,
                    realtimeBitrateProvider = videoPlayerRealtimeBitrateProvider,
                    showProgrammeDetail = false,
                    isFavoriteProvider = {
                        channelFavoriteEnabledProvider() &&
                            favoriteChannelListProvider().any { it.name == currentChannelProvider().name }
                    },
                )

                Row(
                    modifier = Modifier
                        .padding(top = ChannelShelfTopGap)
                        .fillMaxWidth()
                        .height(ChannelShelfHeight)
                        .graphicsLayer {
                            translationY = shelfRise.value * risePx
                            alpha = shelfAlpha.value
                        },
                ) {
                    // 左列、货架的列表四边都外扩了 ChannelItemFocusBleed（焦点放大不被渐隐层切边），起点相应往外让
                    Spacer(Modifier.width(childPadding.start - ChannelItemFocusBleed))

                    if (sideInitial.visible) {
                        ChannelSideList(
                            modifier = Modifier
                                .width(ChannelSideListWidth + ChannelItemFocusBleed * 2)
                                .fillMaxHeight(),
                            favoriteEnabled = favoriteEnabled,
                            historyEnabled = historyEnabled,
                            favoriteChannelListProvider = favoriteChannelListProvider,
                            historyChannelListProvider = historyChannelListProvider,
                            currentChannelProvider = currentChannelProvider,
                            initialTab = sideInitial.tab,
                            requestInitialFocus = sideInitial.requestFocus,
                            onChannelSelected = { channel, tab ->
                                onChannelFavoriteListVisibleChange(tab == ChannelSideTab.Favorite)
                                onChannelHistoryListVisibleChange(tab == ChannelSideTab.History)
                                onChannelSelected(
                                    channel,
                                    if (tab == ChannelSideTab.Favorite) ChannelChangeSource.Favorite
                                    else ChannelChangeSource.History,
                                )
                            },
                            onChannelFavoriteToggle = onChannelFavoriteToggle,
                            onUserAction = onUserAction,
                        )

                        Spacer(Modifier.width(ChannelSideListGap - ChannelItemFocusBleed * 2))
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (channelGroupListProvider().size > 1) {
                            ChannelItemGroupList(
                                channelGroupListProvider = channelGroupListProvider,
                                currentChannelProvider = currentChannelProvider,
                                onChannelSelected = onShelfChannelSelected,
                                onChannelFavoriteToggle = onChannelFavoriteToggle,
                                epgListProvider = epgListProvider,
                                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                                requestInitialFocus = !sideInitial.requestFocus,
                                onUserAction = onUserAction,
                            )
                        } else {
                            ChannelItemGrid(
                                title = stringResource(R.string.ui_channel_group_all),
                                channelListProvider = { channelGroupListProvider().channelList },
                                currentChannelProvider = currentChannelProvider,
                                onChannelSelected = onShelfChannelSelected,
                                onChannelFavoriteToggle = onChannelFavoriteToggle,
                                epgListProvider = epgListProvider,
                                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                                requestInitialFocus = !sideInitial.requestFocus,
                                onUserAction = onUserAction,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelScreenTopRightPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelScreenTopRight(channelNumberProvider = { "01" })
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelScreenBottomPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelScreenBottom(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
                currentChannelLineIdxProvider = { 0 },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
                showEpgProgrammeProgressProvider = { true },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelScreenBottomSideListPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelScreenBottom(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                favoriteChannelListProvider = { ChannelGroupList.EXAMPLE.first().channelList },
                historyChannelListProvider = { ChannelGroupList.EXAMPLE.channelList },
                currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
                currentChannelLineIdxProvider = { 0 },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
                showEpgProgrammeProgressProvider = { true },
                channelFavoriteEnabledProvider = { true },
                channelHistoryEnabledProvider = { true },
            )
        }
    }
}
