package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.core.util.utils.headersValid
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.core.util.utils.humanizeBufferNum
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.Configs

@Composable
fun SettingsVideoPlayerScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toVideoPlayerConfigScreen: () -> Unit = {},
    toVideoPlayerCoreScreen: () -> Unit = {},
    toVideoPlayerVolumeBalanceScreen: () -> Unit = {},
    toVideoPlayerRenderModeScreen: () -> Unit = {},
    toVideoPlayerRtspTransportScreen: () -> Unit = {},
    toVideoPlayerDisplayModeScreen: () -> Unit = {},
    toVideoPlayerSeekToModeScreen: () -> Unit = {},
    toVideoPlayerFrameRateFallbackScreen: () -> Unit = {},
    toVideoPlayerEnhancementScreen: () -> Unit = {},
    toVideoPlayerLoadTimeoutScreen: () -> Unit = {},
    toVideoPlayerBufferTimeScreen: () -> Unit = {},
    toVideoPlayerStallRetryScreen: () -> Unit = {},
    toVideoPlayerASRScreen: () -> Unit = {},
    toVideoPlayerTranslationScreen: () -> Unit = {},
    toVideoPlayerDecoderRegexScreen: () -> Unit = {},
    toVideoPlayerProxyRuleScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_player_view_render_mode),
                trailingContent = Configs.videoPlayerRenderMode.label,
                onSelect = toVideoPlayerRenderModeScreen,
                link = true,
                index = 1,
            )
        }
        
        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_player_config),
                trailingContent = when (Configs.videoPlayerDecoderConfig) {
                    0 -> stringResource(R.string.ui_player_view_player_config_none)
                    1 -> stringResource(R.string.ui_player_view_player_config_host)
                    else -> stringResource(R.string.ui_player_view_player_config_url)
                },
                onSelect = toVideoPlayerConfigScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_decoder_regex),
                supportingContent = stringResource(R.string.ui_player_view_decoder_regex_desc),
                trailingContent = stringResource(
                    R.string.ui_player_view_proxy_rules_count,
                    settingsViewModel.videoPlayerDecoderConfigRegexList.list.size,
                ),
                onSelect = toVideoPlayerDecoderRegexScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_player_core),
                trailingContent = Configs.globalVideoPlayerCore.label,
                onSelect = toVideoPlayerCoreScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_volume_normalization),
                supportingContent = stringResource(R.string.ui_player_view_volume_normalization_desc),
                trailingContent = when (settingsViewModel.videoPlayerVolumeBalanceLevel) {
                    Configs.AudioBalanceLevel.Off -> stringResource(R.string.ui_player_view_volume_balance_level_off)
                    Configs.AudioBalanceLevel.Low -> stringResource(R.string.ui_player_view_volume_balance_level_low)
                    Configs.AudioBalanceLevel.Medium -> stringResource(R.string.ui_player_view_volume_balance_level_medium)
                    Configs.AudioBalanceLevel.High -> stringResource(R.string.ui_player_view_volume_balance_level_high)
                },
                onSelect = toVideoPlayerVolumeBalanceScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_real_time_asr),
                supportingContent = stringResource(R.string.ui_player_view_real_time_asr_desc),
                trailingContent = if (Configs.videoPlayerRealTimeASR) {
                    stringResource(R.string.ui_player_view_asr_status_on)
                } else {
                    stringResource(R.string.ui_player_view_asr_status_off)
                },
                onSelect = toVideoPlayerASRScreen,
                link = true,
                beta = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_asr_translation),
                supportingContent = stringResource(R.string.ui_player_view_asr_translation_desc),
                trailingContent = Configs.videoPlayerASRTranslationEngine.ifBlank {
                    stringResource(R.string.ui_player_view_asr_translation_not_configured)
                },
                onSelect = toVideoPlayerTranslationScreen,
                link = true,
                beta = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_force_soft_decode),
                supportingContent = stringResource(R.string.ui_player_view_force_soft_decode_desc),
                trailingContent = {
                    Switch(Configs.globalVideoPlayerForceSoftDecode, null)
                },
                onSelect = {
                    Configs.globalVideoPlayerForceSoftDecode =
                        !Configs.globalVideoPlayerForceSoftDecode
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only),
                supportingContent = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only_desc),
                trailingContent = {
                    Switch(Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly, null)
                },
                onSelect = {
                    Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly =
                        !Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_media3_tunneled),
                supportingContent = stringResource(R.string.ui_player_view_media3_tunneled_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerMedia3Tunneled, null)
                },
                onSelect = {
                    Configs.videoPlayerMedia3Tunneled = !Configs.videoPlayerMedia3Tunneled
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_aac_prefer),
                supportingContent = stringResource(R.string.ui_player_view_aac_prefer_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerAacPrefer, null)
                },
                onSelect = {
                    Configs.videoPlayerAacPrefer = !Configs.videoPlayerAacPrefer
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_audio_screensaver),
                supportingContent = stringResource(R.string.ui_player_view_audio_screensaver_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerAudioScreensaver, null)
                },
                onSelect = {
                    Configs.videoPlayerAudioScreensaver = !Configs.videoPlayerAudioScreensaver
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_video_enhancement),
                supportingContent = stringResource(R.string.ui_player_view_video_enhancement_desc),
                trailingContent = "${stringResource(Configs.globalVideoPlayerSuperResolutionMode.labelResId)} / " +
                    stringResource(Configs.globalVideoPlayerFrameInterpolationMode.labelResId) +
                    if (Configs.globalVideoPlayerInterpolationTargetFps ==
                        Configs.VideoPlayerInterpolationTargetFps.AUTO
                    ) {
                        ""
                    } else {
                        " · ${stringResource(Configs.globalVideoPlayerInterpolationTargetFps.labelResId)}"
                    },
                onSelect = toVideoPlayerEnhancementScreen,
                link = true,
                beta = true,
            )
        }


        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_stop_previous_media_item),
                trailingContent = {
                    Switch(Configs.videoPlayerStopPreviousMediaItem, null)
                },
                onSelect = {
                    Configs.videoPlayerStopPreviousMediaItem =
                        !Configs.videoPlayerStopPreviousMediaItem
                },
            )
        }

        // item {
        //     SettingsListItem(
        //         headlineContent = stringResource(R.string.ui_player_view_skip_multiple_frames_on_same_vsync),
        //         trailingContent = {
        //             Switch(Configs.videoPlayerSkipMultipleFramesOnSameVSync, null)
        //         },
        //         onSelect = {
        //             Configs.videoPlayerSkipMultipleFramesOnSameVSync =
        //                 !Configs.videoPlayerSkipMultipleFramesOnSameVSync
        //         },
        //     )
        // }

        item{
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_fit_frame_rate),
                supportingContent = stringResource(R.string.ui_player_view_fit_frame_rate_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerFitFrameRate, null)
                },
                onSelect = {
                    Configs.videoPlayerFitFrameRate =
                        !Configs.videoPlayerFitFrameRate
                },
            )
        }

        if (Configs.videoPlayerFitFrameRate) {
            item {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_frame_rate_fallback),
                    supportingContent = stringResource(R.string.ui_player_view_frame_rate_fallback_desc),
                    trailingContent = stringResource(Configs.videoPlayerFrameRateFallback.labelResId),
                    onSelect = toVideoPlayerFrameRateFallbackScreen,
                    link = true,
                )
            }
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.video_player_support_better_detection),
                supportingContent = stringResource(R.string.video_player_support_better_detection_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerApplyBetterDetection, null)
                },
                onSelect = {
                    Configs.videoPlayerApplyBetterDetection =
                        !Configs.videoPlayerApplyBetterDetection
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_extract_header_from_link),
                supportingContent = stringResource(R.string.ui_player_view_extract_header_from_link_desc),
                trailingContent = {
                    Switch(Configs.videoPlayerExtractHeaderFromLink, null)
                },
                onSelect = {
                    Configs.videoPlayerExtractHeaderFromLink =
                        !Configs.videoPlayerExtractHeaderFromLink
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_display_mode),
                trailingContent = Configs.videoPlayerDisplayMode.label,
                onSelect = toVideoPlayerDisplayModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_seekto_mode),
                trailingContent = Configs.videoPlayerSeekToMode.label,
                onSelect = toVideoPlayerSeekToModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_load_timeout),
                supportingContent = stringResource(R.string.ui_player_view_load_timeout_desc),
                trailingContent = Configs.videoPlayerLoadTimeout.humanizeMs(),
                onSelect = toVideoPlayerLoadTimeoutScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_buffer_time),
                supportingContent = stringResource(R.string.ui_player_view_buffer_time_desc),
                trailingContent = Configs.videoPlayerBufferTime.humanizeBufferNum(),
                onSelect = toVideoPlayerBufferTimeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_stall_retry),
                supportingContent = stringResource(R.string.ui_player_view_stall_retry_desc),
                trailingContent = if (Configs.videoPlayerStallRetryTimeout <= 0) {
                    stringResource(R.string.ui_player_view_stall_retry_off)
                } else {
                    Configs.videoPlayerStallRetryTimeout.humanizeMs()
                },
                onSelect = toVideoPlayerStallRetryScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_rtsp_transport),
                trailingContent = Configs.videoPlayerRtspTransport.label,
                onSelect = toVideoPlayerRtspTransportScreen,
                link = true,
            )
        }

        item {
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_player_view_user_agent),
                trailingText = Configs.videoPlayerUserAgent,
                value = Configs.videoPlayerUserAgent,
                onValueChange = { Configs.videoPlayerUserAgent = it },
            )
        }

        item {
            val isValid = Configs.videoPlayerHeaders.headersValid()

            val invalidHeaders = stringResource(R.string.ui_player_view_custom_headers_hint)
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_player_view_custom_headers),
                supportingContent = Configs.videoPlayerHeaders,
                index = -1,
                trailingIcon = if (!isValid) Outlined.Error else null,
                value = Configs.videoPlayerHeaders,
                onValueChange = { Configs.videoPlayerHeaders = it },
                placeholder = "Referer: https://example.com",
                hint = invalidHeaders,
                singleLine = false,
                monospace = true,
                validate = { if (it.headersValid()) null else invalidHeaders },
            )
        }

        item {
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_player_view_dns),
                supportingContent = Configs.videoPlayerDns.ifBlank { stringResource(R.string.ui_player_view_dns_desc) },
                value = Configs.videoPlayerDns,
                onValueChange = { Configs.videoPlayerDns = it },
                hint = stringResource(R.string.ui_player_view_dns_desc),
            )
        }

        item {
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_player_view_proxy),
                supportingContent = Configs.videoPlayerProxy.ifBlank { null },
                value = Configs.videoPlayerProxy,
                onValueChange = { Configs.videoPlayerProxy = it },
                placeholder = "http://host:port / socks5://host:port",
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_proxy_rules),
                trailingContent = String.format(
                    stringResource(R.string.ui_player_view_proxy_rules_count),
                    settingsViewModel.videoPlayerProxyRuleList.list.size,
                ),
                onSelect = toVideoPlayerProxyRuleScreen,
                link = true,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerScreen(
            settingsViewModel = SettingsViewModel(),
        )
    }
}
