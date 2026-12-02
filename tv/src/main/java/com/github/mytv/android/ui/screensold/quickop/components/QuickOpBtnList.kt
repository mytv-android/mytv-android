package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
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
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.utils.handleKeyEvents
import androidx.compose.ui.focus.focusRequester
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.gestures.Orientation
import com.github.mytv.android.ui.material.scrollFadingEdges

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
    onShowCast: () -> Unit = {},
    /** 「声音」按钮文案（声音来自哪个频道）；null 不显示 */
    fusionAudioLabelProvider: () -> String? = { null },
    onShowFusionAudio: () -> Unit = {},
    onShowMoreSettings: () -> Unit = {},
    onShowDashboardScreen: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val playerMetadata = playerMetadataProvider()
    val fusionAudioLabel = fusionAudioLabelProvider()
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

    // 独立按钮按用途分组，组间一条淡分隔线；按钮顺序与出现条件不变。
    // 起点左移按钮内边距，第一个图标与上方台标左缘对齐
    LazyRow(
        modifier = modifier.scrollFadingEdges(listState, Orientation.Horizontal),
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(
            start = childPadding.start - QuickOpBtnHorizontalPadding,
            end = childPadding.end - QuickOpBtnHorizontalPadding,
        ),
    ) {runtime ->
        item(key = 1) {
            QuickOpBtn(
                modifier = Modifier
                    .focusOnLaunchedSaveable()
                    .focusRequester(runtime.firstItemFocusRequester)
                    .handleKeyEvents(onLeft = { runtime.scrollToLast() }),
                title = stringResource(R.string.ui_channel_view_source),
                imageVector = Filled.Subscriptions,
                onSelect = onShowIptvSource,
            )
        }

        item(key = 2) {
            QuickOpBtn(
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
                title = lineName,
                imageVector = Filled.FormatListBulleted,
                onSelect = onShowChannelLine,
            )
        }

        item(key = "divider-channel") { QuickOpBtnDivider() }

        item(key = 4) {
            QuickOpBtn(
                title = stringResource(R.string.ui_channel_view_playback_control),
                imageVector = Filled.ControlCamera,
                onSelect = onShowVideoPlayerController,
            )
        }

        item(key = 5) {
            QuickOpBtn(
                title = Configs.videoPlayerDisplayMode.label,
                imageVector = Filled.AspectRatio,
                onSelect = onShowVideoPlayerDisplayMode,
            )
        }
        
        if(videoPlayerIndicatorProvider()){
            item(key = 6) {
                QuickOpBtn(
                    title = "${stringResource(R.string.ui_channel_view_player1)}${Configs.videoPlayerCore.label}",
                    imageVector = Filled.PlayCircle,
                    onSelect = onShowVideoPlayerCore,
                )
            }

            item(key = 7) {
                QuickOpBtn(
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

            item(key = "divider-enhancement") { QuickOpBtnDivider() }

            item(key = 8) {
                QuickOpBtn(
                    title = SuperResolutionLabel(Configs.videoPlayerSuperResolutionMode),
                    imageVector = Filled.FullHd,
                    onSelect = onShowVideoPlayerSuperResolution,
                )
            }

            item(key = 9) {
                QuickOpBtn(
                    title = FrameInterpolationLabel(
                        Configs.videoPlayerFrameInterpolationMode,
                        Configs.videoPlayerInterpolationTargetFps,
                    ),
                    imageVector = Filled.SyncAlt,
                    onSelect = onShowVideoPlayerFrameInterpolation,
                )
            }

            if (playerMetadata.videoTracks.isNotEmpty() ||
                playerMetadata.audioTracks.isNotEmpty() ||
                playerMetadata.subtitleTracks.isNotEmpty() ||
                fusionAudioLabel != null
            ) {
                item(key = "divider-tracks") { QuickOpBtnDivider() }
            }

            if (playerMetadata.videoTracks.isNotEmpty()) {
                item(key = 10) {
                    QuickOpBtn(
                        title = playerMetadataProvider().video?.shortLabel ?: stringResource(R.string.ui_channel_view_video_track),
                        imageVector = Filled.VideoLibrary,
                        onSelect = onShowVideoTracks,
                    )
                }
            }

            if (playerMetadata.audioTracks.isNotEmpty()) {
                item(key = 11) {
                    QuickOpBtn(
                        title = playerMetadataProvider().audio?.shortLabel ?: stringResource(R.string.ui_channel_view_audio_track),
                        imageVector = Filled.MusicNote,
                        onSelect = onShowAudioTracks,
                    )
                }
            }

            // 声音来源：融合频道进校准页，普通频道去频道页挑声音（画面就是当前这路）
            if (fusionAudioLabel != null) {
                item(key = "fusion-audio") {
                    QuickOpBtn(
                        title = fusionAudioLabel,
                        imageVector = Filled.VolumeUp,
                        onSelect = onShowFusionAudio,
                    )
                }
            }

            if (playerMetadata.subtitleTracks.isNotEmpty()) {
                item(key = 12) {
                    QuickOpBtn(
                        title = playerMetadataProvider().subtitle?.shortLabel ?: stringResource(R.string.ui_channel_view_subtitle),
                        imageVector = Filled.Subtitles,
                        onSelect = onShowSubtitleTracks,
                    )
                }
            }
        }

        item(key = "divider-misc") { QuickOpBtnDivider() }

        item(key = "cast") {
            QuickOpBtn(
                title = stringResource(R.string.ui_channel_view_cast),
                imageVector = Filled.Cast,
                onSelect = onShowCast,
            )
        }

        item(key = 13) {
            QuickOpBtn(
                title = stringResource(R.string.ui_channel_view_clear_cache),
                imageVector = Filled.ClearAll,
                onSelect = onClearCache,
            )
        }

        // 与设置 → 调试里的同名开关同源（也接遥控器的 INFO 键），放在快捷面板里省得进设置
        item(key = 16) {
            QuickOpBtn(
                title = ShowPlayerMetadataLabel(Configs.debugShowVideoPlayerMetadata),
                imageVector = Filled.Info,
                onSelect = {
                    Configs.debugShowVideoPlayerMetadata = !Configs.debugShowVideoPlayerMetadata
                },
            )
        }

        item(key = 14) {
            QuickOpBtn(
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
                title = stringResource(R.string.ui_dashboard_module_settings),
                imageVector = Filled.Settings,
                onSelect = onShowMoreSettings,
            )
        }
    }
}

/** 组间分隔线：1×22dp，浮层轨道色 */
@Composable
private fun QuickOpBtnDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .size(width = 1.dp, height = 22.dp)
            .background(LocalDynamicCinemaTokens.current.videoOverlay.track),
    )
}

@Composable
fun ForceDecodeLabel(forceDecode: Boolean): String {
    return if (forceDecode) {
        stringResource(R.string.ui_channel_view_force_soft_decode)
    } else {
        stringResource(R.string.ui_channel_view_auto_decode)
    }
}

@Composable
fun ShowPlayerMetadataLabel(showPlayerMetadata: Boolean): String {
    return if (showPlayerMetadata) {
        stringResource(R.string.ui_debug_hide_player_metadata)
    } else {
        stringResource(R.string.ui_debug_show_player_metadata)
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
