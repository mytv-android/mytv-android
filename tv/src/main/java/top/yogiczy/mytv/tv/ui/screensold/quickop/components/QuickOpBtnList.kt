package top.yogiczy.mytv.tv.ui.screensold.quickop.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import top.yogiczy.mytv.core.util.utils.humanizeLanguage
import top.yogiczy.mytv.core.util.utils.humanizeAudioChannels
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.LazyRow
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import androidx.compose.ui.focus.focusRequester
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickOpBtnList(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel.EMPTY },
    channelLineIdxProvider: () -> Int = { 0 },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerIndicatorProvider:() -> Boolean = { true },
    onShowIptvSource: () -> Unit = {},
    onShowEpg: () -> Unit = {},
    onShowChannelLine: () -> Unit = {},
    onShowVideoPlayerController: () -> Unit = {},
    onShowVideoPlayerDisplayMode: () -> Unit = {},
    onShowVideoPlayerCore: () -> Unit = {},
    onVideoPlayerForceSoftDecodeModified: () -> Unit = {},
    onVideoPlayerSuperResolutionModified: () -> Unit = {},
    onVideoPlayerFrameInterpolationModified: () -> Unit = {},
    onShowVideoTracks: () -> Unit = {},
    onShowAudioTracks: () -> Unit = {},
    onShowSubtitleTracks: () -> Unit = {},
    onShowMoreSettings: () -> Unit = {},
    onShowDashboardScreen: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val playerMetadata = playerMetadataProvider()
    val settingsViewModel = settingsVM
    var currentVideoTrack = ""
    var currentAudioTrack = ""
    var currentSubtitleTrack = ""
    val string_channel_line = stringResource(R.string.ui_channel_view_route)

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.distinctUntilChanged()
            .collect {
                onUserAction()
            }
    }

    LazyRow(
        modifier = modifier,
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end),
    ) {runtime ->
        item(key = 1) {
            QuickOpBtn(
                modifier = Modifier
                    .focusOnLaunchedSaveable()
                    .focusRequester(runtime.firstItemFocusRequester)
                    .handleKeyEvents(onLeft = { runtime.scrollToLast() }),
                pos = 0,
                title = stringResource(R.string.ui_channel_view_source),
                imageVector = Filled.Subscriptions,
                onSelect = onShowIptvSource,
            )
        }

        item(key = 2) {
            QuickOpBtn(
                pos = 1,
                title = stringResource(R.string.ui_channel_view_epg),
                imageVector = Filled.TvGuide,
                onSelect = onShowEpg,
            )
        }

        item(key = 3) {
            val lineName by remember {
                derivedStateOf {
                    channelProvider().lineList.getOrNull(channelLineIdxProvider())?.name
                        ?: "${string_channel_line}%d".format(channelLineIdxProvider() + 1)
                }
            }

            QuickOpBtn(
                pos = 1,
                title = lineName,
                imageVector = Filled.FormatListBulleted,
                onSelect = onShowChannelLine,
            )
        }

        item(key = 4) {
            QuickOpBtn(
                pos = 1,
                title = stringResource(R.string.ui_channel_view_playback_control),
                imageVector = Filled.ControlCamera,
                onSelect = onShowVideoPlayerController,
            )
        }

        item(key = 5) {
            QuickOpBtn(
                pos = 1,
                title = Configs.videoPlayerDisplayMode.label,
                imageVector = Filled.AspectRatio,
                onSelect = onShowVideoPlayerDisplayMode,
            )
        }
        
        if(videoPlayerIndicatorProvider()){
            item(key = 6) {
                QuickOpBtn(
                    pos = 1,
                    title = "${stringResource(R.string.ui_channel_view_player1)}${Configs.videoPlayerCore.label}",
                    imageVector = Filled.PlayCircle,
                    onSelect = onShowVideoPlayerCore,
                )
            }

            item(key = 7) {
                QuickOpBtn(
                    pos = 1,
                    title = ForceDecodeLabel(Configs.videoPlayerForceSoftDecode),
                    imageVector = Filled.SettingsInputSvideo,
                    onSelect = {
                        Configs.videoPlayerForceSoftDecode = when (Configs.videoPlayerForceSoftDecode) {
                            true -> false
                            false -> true
                        }
                        onVideoPlayerForceSoftDecodeModified()
                    },
                )
            }

            item(key = 8) {
                QuickOpBtn(
                    pos = 1,
                    title = SuperResolutionLabel(Configs.videoPlayerSuperResolutionMode),
                    imageVector = Filled.FullHd,
                    onSelect = {
                        Configs.videoPlayerSuperResolutionMode = nextMode(
                            Configs.videoPlayerSuperResolutionMode,
                            Configs.VideoPlayerSuperResolutionMode.entries,
                        )
                        onVideoPlayerSuperResolutionModified()
                    },
                )
            }

            item(key = 9) {
                QuickOpBtn(
                    pos = 1,
                    title = FrameInterpolationLabel(Configs.videoPlayerFrameInterpolationMode),
                    imageVector = Filled.SyncAlt,
                    onSelect = {
                        Configs.videoPlayerFrameInterpolationMode = nextMode(
                            Configs.videoPlayerFrameInterpolationMode,
                            Configs.VideoPlayerFrameInterpolationMode.entries,
                        )
                        onVideoPlayerFrameInterpolationModified()
                    },
                )
            }

            if (playerMetadata.videoTracks.isNotEmpty()) {
                item(key = 10) {
                    QuickOpBtn(
                        pos = 1,
                        title = playerMetadataProvider().video?.shortLabel ?: stringResource(R.string.ui_channel_view_video_track),
                        imageVector = Filled.VideoLibrary,
                        onSelect = onShowVideoTracks,
                    )
                }
            }

            if (playerMetadata.audioTracks.isNotEmpty()) {
                item(key = 11) {
                    QuickOpBtn(
                        pos = 1,
                        title = playerMetadataProvider().audio?.shortLabel ?: stringResource(R.string.ui_channel_view_audio_track),
                        imageVector = Filled.MusicNote,
                        onSelect = onShowAudioTracks,
                    )
                }
            }

            if (playerMetadata.subtitleTracks.isNotEmpty()) {
                item(key = 12) {
                    QuickOpBtn(
                        pos = 1,
                        title = playerMetadataProvider().subtitle?.shortLabel ?: stringResource(R.string.ui_channel_view_subtitle),
                        imageVector = Filled.Subtitles,
                        onSelect = onShowSubtitleTracks,
                    )
                }
            }
        }

        item(key = 13) {
            QuickOpBtn(
                pos = 1,
                title = stringResource(R.string.ui_channel_view_clear_cache),
                imageVector = Filled.ClearAll,
                onSelect = onClearCache,
            )
        }

        item(key = 14) {
            QuickOpBtn(
                pos = 1,
                title = stringResource(R.string.ui_channel_view_home),
                imageVector = Filled.Home,
                onSelect = onShowDashboardScreen,
            )
        }

        item(key = 15) {
            QuickOpBtn(
                modifier = Modifier
                    .focusRequester(runtime.lastItemFocusRequester)
                    .handleKeyEvents(onRight = { runtime.scrollToFirst() }),
                pos = 2,
                title = stringResource(R.string.ui_dashboard_module_settings),
                imageVector = Filled.Settings,
                onSelect = onShowMoreSettings,
            )
        }
    }
}
@Composable
fun ForceDecodeLabel(forceDecode: Boolean): String {
    return if (forceDecode) {
        stringResource(R.string.ui_channel_view_force_soft_decode)
    } else {
        stringResource(R.string.ui_channel_view_auto_decode)
    }
}
@Preview
@Composable
private fun QuickOpBtnListPreview() {
    MyTvTheme {
        QuickOpBtnList()
    }
}

@Composable
fun SuperResolutionLabel(mode: Configs.VideoPlayerSuperResolutionMode): String {
    return stringResource(mode.labelResId)
}

@Composable
fun FrameInterpolationLabel(mode: Configs.VideoPlayerFrameInterpolationMode): String {
    return stringResource(mode.labelResId)
}

private fun <T> nextMode(current: T, modes: List<T>): T {
    val currentIndex = modes.indexOf(current)
    return modes[(currentIndex + 1).mod(modes.size)]
}
