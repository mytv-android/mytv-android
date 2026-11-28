package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsSliderItem
import com.github.mytv.android.ui.screen.settings.components.SettingsSliderMark
import com.github.mytv.android.ui.screen.settings.components.SettingsTag
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.components.videoPlayerBufferTimeLabel
import com.github.mytv.android.ui.screen.settings.components.videoPlayerBufferTimePickerSpec
import com.github.mytv.android.ui.screen.settings.components.videoPlayerCoreChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerDecoderConfigChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerDisplayModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerFrameRateFallbackChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerLoadTimeoutChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerRenderModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerRtspTransportChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerSeekToModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerStallRetryChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerVolumeBalanceChoice
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/** 播放器音量滑块：每档 5%，共 21 档（0~100） */
private const val PLAYER_VOLUME_STEP = 5
private const val PLAYER_VOLUME_STEP_COUNT = 21

/**
 * 播放：常用、播不了或卡顿时、离开播放页时、网页源；高级里是解码、渲染、回看与协议细节。
 * 代理、代理规则、UA、请求头、DNS 已移到「网络与代理」。
 */
@Composable
fun SettingsPlayerScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toVideoPlayerDecoderRegexScreen: () -> Unit = {},
    toWebViewPlayerScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val advanced = rememberSettingsAdvancedState("player")

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_player),
        summary = stringResource(R.string.settings_category_player_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_player_common, key = "player_common") {
            item(key = "player_core") {
                SettingsChoiceItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.ui_player_view_player_core),
                    choice = videoPlayerCoreChoice(),
                    description = stringResource(R.string.settings_player_core_desc),
                    tags = listOf(SettingsTag.recommend(stringResource(R.string.settings_tag_recommend_media3))),
                )
            }

            item(key = "player_display_mode") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_display_mode),
                    choice = videoPlayerDisplayModeChoice(),
                    description = stringResource(R.string.settings_player_display_mode_desc),
                )
            }

            item(key = "player_black_screen") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_change_black_screen),
                    supportingContent = stringResource(R.string.ui_channel_change_black_screen_desc),
                    trailingContent = { Switch(Configs.iptvChannelChangeBlackScreen, null) },
                    onSelect = {
                        Configs.iptvChannelChangeBlackScreen = !Configs.iptvChannelChangeBlackScreen
                    },
                )
            }

            item(key = "player_volume") {
                SettingsSliderItem(
                    title = stringResource(R.string.settings_player_volume),
                    description = stringResource(R.string.settings_player_volume_desc),
                    index = Configs.videoPlayerVolume / PLAYER_VOLUME_STEP,
                    count = PLAYER_VOLUME_STEP_COUNT,
                    onIndexChange = {
                        Configs.videoPlayerVolume = it * PLAYER_VOLUME_STEP
                    },
                    valueLabel = stringResource(
                        R.string.settings_value_percent,
                        Configs.videoPlayerVolume,
                    ),
                    marks = listOf(
                        SettingsSliderMark(
                            0f,
                            stringResource(R.string.settings_player_volume_mute),
                        ),
                        SettingsSliderMark(
                            1f,
                            stringResource(R.string.settings_value_percent, 100),
                        ),
                    ),
                )
            }

            item(key = "player_volume_balance") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_volume_normalization),
                    choice = videoPlayerVolumeBalanceChoice(settingsViewModel),
                    description = stringResource(R.string.ui_player_view_volume_normalization_desc),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_media3_only))),
                )
            }

            item(key = "player_audio_screensaver") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_audio_screensaver),
                    supportingContent = stringResource(R.string.ui_player_view_audio_screensaver_desc),
                    trailingContent = { Switch(Configs.videoPlayerAudioScreensaver, null) },
                    onSelect = {
                        Configs.videoPlayerAudioScreensaver = !Configs.videoPlayerAudioScreensaver
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_player_trouble, key = "player_trouble") {
            item(key = "player_load_timeout") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_load_timeout),
                    choice = videoPlayerLoadTimeoutChoice(),
                    description = stringResource(R.string.ui_player_view_load_timeout_desc),
                )
            }

            item(key = "player_buffer_time") {
                // 配置单位是毫秒，面板按秒设置（预设 + 滑块）
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_buffer_time),
                    valueLabel = videoPlayerBufferTimeLabel(),
                    spec = videoPlayerBufferTimePickerSpec(),
                    description = stringResource(R.string.ui_player_view_buffer_time_desc),
                )
            }

            item(key = "player_stall_retry") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_stall_retry),
                    choice = videoPlayerStallRetryChoice(),
                    description = stringResource(R.string.ui_player_view_stall_retry_desc),
                )
            }
        }

        settingsSection(R.string.settings_section_player_leave, key = "player_leave") {
            item(key = "player_pip") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_picture_in_picture),
                    supportingContent = stringResource(R.string.settings_player_pip_desc),
                    trailingContent = { Switch(Configs.appPipEnable, null) },
                    onSelect = {
                        Configs.appPipEnable = !Configs.appPipEnable
                        if (Configs.appPipEnable) Configs.appBackgroundPlayEnable = false
                    },
                )
            }

            item(key = "player_background_play") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_app_background_play),
                    supportingContent = stringResource(R.string.ui_app_background_play_desc),
                    trailingContent = { Switch(Configs.appBackgroundPlayEnable, null) },
                    onSelect = {
                        Configs.appBackgroundPlayEnable = !Configs.appBackgroundPlayEnable
                        if (Configs.appBackgroundPlayEnable) Configs.appPipEnable = false
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_player_web, key = "player_web") {
            item(key = "player_webview") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_webview_player),
                    supportingContent = stringResource(R.string.settings_player_webview_desc),
                    valueLabel = Configs.webViewCore.label,
                    onSelect = toWebViewPlayerScreen,
                    link = true,
                )
            }
        }

        settingsAdvancedSection(advanced, key = "player") {
            item(key = "player_decoder_config") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_player_config),
                    choice = videoPlayerDecoderConfigChoice(),
                    description = stringResource(R.string.settings_player_decoder_config_desc),
                )
            }

            item(key = "player_decoder_regex") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_decoder_regex),
                    supportingContent = stringResource(R.string.ui_player_view_decoder_regex_desc),
                    detail = stringResource(R.string.ui_player_view_decoder_regex_desc_detail),
                    valueLabel = stringResource(
                        R.string.ui_player_view_proxy_rules_count,
                        settingsViewModel.videoPlayerDecoderConfigRegexList.list.size,
                    ),
                    onSelect = toVideoPlayerDecoderRegexScreen,
                    link = true,
                )
            }

            item(key = "player_force_soft_decode") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_force_soft_decode),
                    supportingContent = stringResource(R.string.ui_player_view_force_soft_decode_desc),
                    detail = stringResource(R.string.ui_player_view_force_soft_decode_desc_detail),
                    trailingContent = { Switch(Configs.globalVideoPlayerForceSoftDecode, null) },
                    onSelect = {
                        Configs.globalVideoPlayerForceSoftDecode = !Configs.globalVideoPlayerForceSoftDecode
                    },
                )
            }

            item(key = "player_soft_decode_audio_only") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only),
                    supportingContent = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only_desc),
                    detail = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only_desc_detail),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_media3_only))),
                    trailingContent = { Switch(Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly, null) },
                    onSelect = {
                        Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly =
                            !Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly
                    },
                )
            }

            item(key = "player_media3_tunneled") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_media3_tunneled),
                    supportingContent = stringResource(R.string.ui_player_view_media3_tunneled_desc),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_media3_only))),
                    trailingContent = { Switch(Configs.videoPlayerMedia3Tunneled, null) },
                    onSelect = {
                        Configs.videoPlayerMedia3Tunneled = !Configs.videoPlayerMedia3Tunneled
                    },
                )
            }

            item(key = "player_surface_recreate_compat") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_surface_recreate_compat),
                    supportingContent = stringResource(R.string.ui_player_view_surface_recreate_compat_desc),
                    detail = stringResource(R.string.ui_player_view_surface_recreate_compat_desc_detail),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_media3_only))),
                    trailingContent = { Switch(Configs.videoPlayerSurfaceRecreateCompat, null) },
                    onSelect = {
                        Configs.videoPlayerSurfaceRecreateCompat = !Configs.videoPlayerSurfaceRecreateCompat
                    },
                )
            }

            item(key = "player_aac_prefer") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_aac_prefer),
                    supportingContent = stringResource(R.string.ui_player_view_aac_prefer_desc),
                    detail = stringResource(R.string.ui_player_view_aac_prefer_desc_detail),
                    trailingContent = { Switch(Configs.videoPlayerAacPrefer, null) },
                    onSelect = {
                        Configs.videoPlayerAacPrefer = !Configs.videoPlayerAacPrefer
                    },
                )
            }

            item(key = "player_better_detection") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.video_player_support_better_detection),
                    supportingContent = stringResource(R.string.video_player_support_better_detection_desc),
                    detail = stringResource(R.string.video_player_support_better_detection_desc_detail),
                    trailingContent = { Switch(Configs.videoPlayerApplyBetterDetection, null) },
                    onSelect = {
                        Configs.videoPlayerApplyBetterDetection = !Configs.videoPlayerApplyBetterDetection
                    },
                )
            }

            item(key = "player_stop_previous") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_stop_previous_media_item),
                    supportingContent = stringResource(R.string.settings_player_stop_previous_desc),
                    trailingContent = { Switch(Configs.videoPlayerStopPreviousMediaItem, null) },
                    onSelect = {
                        Configs.videoPlayerStopPreviousMediaItem = !Configs.videoPlayerStopPreviousMediaItem
                    },
                )
            }

            item(key = "player_render_mode") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_render_mode),
                    choice = videoPlayerRenderModeChoice(),
                    description = stringResource(R.string.settings_player_render_mode_desc),
                )
            }

            item(key = "player_fit_frame_rate") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_fit_frame_rate),
                    supportingContent = stringResource(R.string.ui_player_view_fit_frame_rate_desc),
                    detail = stringResource(R.string.ui_player_view_fit_frame_rate_desc_detail),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_surface_view))),
                    trailingContent = { Switch(Configs.videoPlayerFitFrameRate, null) },
                    onSelect = {
                        Configs.videoPlayerFitFrameRate = !Configs.videoPlayerFitFrameRate
                    },
                )
            }

            item(key = "player_frame_rate_fallback") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_player_view_frame_rate_fallback),
                    choice = videoPlayerFrameRateFallbackChoice(),
                    description = stringResource(R.string.ui_player_view_frame_rate_fallback_desc),
                )
            }

            item(key = "player_seek_mode") {
                SettingsChoiceItem(
                    title = stringResource(R.string.ui_player_view_seekto_mode),
                    choice = videoPlayerSeekToModeChoice(),
                    description = stringResource(R.string.settings_player_seek_desc),
                )
            }

            item(key = "player_epg_timeline") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_epg_timeline),
                    supportingContent = stringResource(R.string.ui_player_view_epg_timeline_desc),
                    trailingContent = { Switch(Configs.videoPlayerEpgTimeline, null) },
                    onSelect = {
                        Configs.videoPlayerEpgTimeline = !Configs.videoPlayerEpgTimeline
                    },
                )
            }

            item(key = "player_rtsp_transport") {
                SettingsChoiceItem(
                    title = stringResource(R.string.ui_player_view_rtsp_transport),
                    choice = videoPlayerRtspTransportChoice(),
                    description = stringResource(R.string.settings_player_rtsp_desc),
                )
            }

            item(key = "player_extract_header") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_extract_header_from_link),
                    supportingContent = stringResource(R.string.ui_player_view_extract_header_from_link_desc),
                    trailingContent = { Switch(Configs.videoPlayerExtractHeaderFromLink, null) },
                    onSelect = {
                        Configs.videoPlayerExtractHeaderFromLink = !Configs.videoPlayerExtractHeaderFromLink
                    },
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsPlayerScreenPreview() {
    MyTvTheme {
        SettingsPlayerScreen()
    }
}
