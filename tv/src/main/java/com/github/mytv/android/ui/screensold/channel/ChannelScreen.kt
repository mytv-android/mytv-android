package com.github.mytv.android.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelIdx
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screensold.channel.components.ChannelItemGrid
import com.github.mytv.android.ui.screensold.channel.components.ChannelItemGroupList
import com.github.mytv.android.ui.screensold.channel.components.ChannelNumber
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.datetime.components.DateTimeDetail
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@Composable
fun ChannelScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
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
    val scrimColor = dynamicCinema.surfaces.overlay
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scrimColor)
            .pointerInput(Unit) { detectTapGestures { onClose() } }
    ) {
        CompositionLocalProvider(LocalContentColor provides dynamicCinema.surfaces.overlayContent) {
            ChannelScreenTopRight(
                channelNumberProvider = {
                    (channelGroupListProvider().channelIdx(currentChannelProvider()) + 1)
                        .toString()
                        .padStart(2, '0')
                },
            )

            ChannelScreenBottom(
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

@Composable
fun ChannelScreenTopRight(
    modifier: Modifier = Modifier,
    channelNumberProvider: () -> String = { "" },
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(top = childPadding.top, end = childPadding.end),
    ) {
        Row(
            modifier = Modifier.align(Alignment.TopEnd)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.tertiary)
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {

            ChannelNumber(
                channelNumberProvider = channelNumberProvider,
            )

            // 右侧日期时间区域
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(dynamicCinema.surfaces.contentHigh.copy(alpha = 0.88f))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                DateTimeDetail()
            }
        }
    }
}

@Composable
private fun ChannelScreenBottom(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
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

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LiveChannelsChannelInfo(
                modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                channelProvider = currentChannelProvider,
                channelLineIdxProvider = currentChannelLineIdxProvider,
                recentEpgProgrammeProvider = {
                    epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                },
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = videoPlayerMetadataProvider,
            )

            ChannelScreenBottomChannelItemListAllAndFavorite(
                channelGroupListProvider = channelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                currentChannelProvider = currentChannelProvider,
                onChannelSelected = onChannelSelected,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                channelFavoriteEnabledProvider = channelFavoriteEnabledProvider,
                channelFavoriteListVisibleProvider = channelFavoriteListVisibleProvider,
                onChannelFavoriteListVisibleChange = onChannelFavoriteListVisibleChange,
                channelHistoryEnabledProvider = channelHistoryEnabledProvider,
                channelHistoryListVisibleProvider = channelHistoryListVisibleProvider,
                onChannelHistoryListVisibleChange = onChannelHistoryListVisibleChange,
                onUserAction = onUserAction,
            )
        }
    }
}

@Composable
private fun ChannelScreenBottomChannelItemListAllAndFavorite(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    channelFavoriteEnabledProvider: () -> Boolean = { false },
    channelFavoriteListVisibleProvider: () -> Boolean = { false },
    onChannelFavoriteListVisibleChange: (Boolean) -> Unit = {},
    channelHistoryEnabledProvider: () -> Boolean = { false },
    channelHistoryListVisibleProvider: () -> Boolean = { false },
    onChannelHistoryListVisibleChange: (Boolean) -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val string_favorites = stringResource(R.string.ui_dashboard_module_favorites)
    val string_history = stringResource(R.string.ui_dashboard_module_recently_watched)
    val string_all = stringResource(R.string.ui_channel_group_all)
    val string_empty = stringResource(R.string.ui_favorites_empty)
    val string_history_empty = stringResource(R.string.ui_history_empty)
    Box(
        modifier = modifier.height(250.dp),
    ) {
        if (channelHistoryListVisibleProvider()) {
            ChannelItemGrid(
                title = string_history,
                channelListProvider = historyChannelListProvider,
                currentChannelProvider = currentChannelProvider,
                onChannelSelected = onChannelSelected,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                onClose = { onChannelHistoryListVisibleChange(false) },
                onUserAction = onUserAction,
            )
        } else if (channelFavoriteListVisibleProvider()) {
            ChannelItemGrid(
                title = string_favorites,
                channelListProvider = favoriteChannelListProvider,
                currentChannelProvider = currentChannelProvider,
                onChannelSelected = onChannelSelected,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                onClose = { onChannelFavoriteListVisibleChange(false) },
                onUserAction = onUserAction,
            )
        } else {
            if (channelGroupListProvider().size > 1) {

                ChannelItemGroupList(
                    channelGroupListProvider = channelGroupListProvider,
                    currentChannelProvider = currentChannelProvider,
                    onChannelSelected = onChannelSelected,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                    onToFavorite = {
                        if (!channelFavoriteEnabledProvider()) return@ChannelItemGroupList

                        if (favoriteChannelListProvider().isNotEmpty()) {
                            onChannelFavoriteListVisibleChange(true)
                        } else {
                            Snackbar.show(string_empty)
                        }
                    },
                    onToHistory = {
                        if (!channelHistoryEnabledProvider()) return@ChannelItemGroupList

                        if (historyChannelListProvider().isNotEmpty()) {
                            onChannelHistoryListVisibleChange(true)
                        } else {
                            Snackbar.show(string_history_empty)
                        }
                    },
                    onUserAction = onUserAction,
                )
            } else {
                ChannelItemGrid(
                    title = string_all,
                    channelListProvider = { channelGroupListProvider().channelList },
                    currentChannelProvider = currentChannelProvider,
                    onChannelSelected = onChannelSelected,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    epgListProvider = epgListProvider,
                    showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                    onClose = {
                        if (channelHistoryEnabledProvider() && historyChannelListProvider().isNotEmpty()) {
                            onChannelHistoryListVisibleChange(true)
                        } else if (channelFavoriteEnabledProvider()) {
                            if (favoriteChannelListProvider().isNotEmpty()) {
                                onChannelFavoriteListVisibleChange(true)
                            } else {
                                Snackbar.show(string_empty)
                            }
                        }
                    },
                    onUserAction = onUserAction,
                )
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
private fun ChannelScreenBottomFavoritePreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelScreenBottom(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
                currentChannelLineIdxProvider = { 0 },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
                showEpgProgrammeProgressProvider = { true },
                channelFavoriteEnabledProvider = { true },
                channelFavoriteListVisibleProvider = { true },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelScreenBottomFavoriteWithChannelLogoPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelScreenBottom(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
                currentChannelLineIdxProvider = { 0 },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
                showEpgProgrammeProgressProvider = { true },
                channelFavoriteEnabledProvider = { true },
                channelFavoriteListVisibleProvider = { true },
            )
        }
    }
}
