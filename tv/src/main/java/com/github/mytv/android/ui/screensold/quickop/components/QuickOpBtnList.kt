package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.foundation.gestures.Orientation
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
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.core.util.utils.humanizeLanguage
import com.github.mytv.core.util.utils.humanizeAudioChannels
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.LazyRow
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.utils.handleKeyEvents
import androidx.compose.ui.focus.focusRequester
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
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
    onShowVideoPlayerSuperResolution: () -> Unit = {},
    onShowVideoPlayerFrameInterpolation: () -> Unit = {},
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

    // M3 Expressive 连接按钮组：首项外侧全圆（pos = 0）、末项外侧全圆（pos = 2），中间小圆角（pos = 1），项间 ConnectedSpaceBetween
    LazyRow(
        modifier = modifier.scrollFadingEdges(listState, Orientation.Horizontal),
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
        // 上下各留 4dp：聚焦放大 1.04 与描边不被渐隐遮罩的离屏层裁掉（QuickOpScreen 相应少留 4dp，视觉位置不变）
        contentPadding = PaddingValues(start = childPadding.start, end = childPadding.end, top = 4.dp, bottom = 4.dp),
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
                    onSelect = onShowVideoPlayerSuperResolution,
                )
            }

            item(key = 9) {
                QuickOpBtn(
                    pos = 1,
                    title = FrameInterpolationLabel(
                        Configs.videoPlayerFrameInterpolationMode,
                        Configs.videoPlayerInterpolationTargetFps,
                    ),
                    imageVector = Filled.SyncAlt,
                    onSelect = onShowVideoPlayerFrameInterpolation,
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

        // 与设置 → 调试里的同名开关同源（也接遥控器的 INFO 键），放在快捷面板里省得进设置
        item(key = 16) {
            QuickOpBtn(
                pos = 1,
                title = stringResource(R.string.ui_debug_show_player_metadata),
                imageVector = Filled.Info,
                onSelect = {
                    Configs.debugShowVideoPlayerMetadata = !Configs.debugShowVideoPlayerMetadata
                },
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

@Composable
fun FrameInterpolationLabel(
    mode: Configs.VideoPlayerFrameInterpolationMode,
    targetFps: Configs.VideoPlayerInterpolationTargetFps,
): String {
    val modeLabel = stringResource(mode.labelResId)
    return if (targetFps == Configs.VideoPlayerInterpolationTargetFps.AUTO) {
        modeLabel
    } else {
        "$modeLabel · ${stringResource(targetFps.labelResId)}"
    }
}
