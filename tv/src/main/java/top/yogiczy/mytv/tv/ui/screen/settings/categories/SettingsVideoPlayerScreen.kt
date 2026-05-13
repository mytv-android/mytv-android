package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import top.yogiczy.mytv.tv.ui.material.Switch
import androidx.compose.material3.Text
import top.yogiczy.mytv.core.util.utils.headersValid
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.core.util.utils.humanizeBufferNum
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Outlined
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.tv.ui.utils.Configs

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
    toVideoPlayerLoadTimeoutScreen: () -> Unit = {},
    toVideoPlayerBufferTimeScreen: () -> Unit = {},
    toVideoPlayerASRScreen: () -> Unit = {},
    toVideoPlayerTranslationScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_player_view_render_mode),
                trailingContent = settingsViewModel.videoPlayerRenderMode.label,
                onSelect = toVideoPlayerRenderModeScreen,
                link = true,
                index = 1,
            )
        }
        
        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_player_config),
                trailingContent = when (settingsViewModel.videoPlayerDecoderConfig) {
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
                headlineContent = stringResource(R.string.ui_player_view_player_core),
                trailingContent = settingsViewModel.globalVideoPlayerCore.label,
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
                trailingContent = if (settingsViewModel.videoPlayerRealTimeASR) {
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
                trailingContent = settingsViewModel.videoPlayerASRTranslationEngine.ifBlank {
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
                    Switch(settingsViewModel.globalVideoPlayerForceSoftDecode, null)
                },
                onSelect = {
                    settingsViewModel.globalVideoPlayerForceSoftDecode =
                        !settingsViewModel.globalVideoPlayerForceSoftDecode
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_stop_previous_media_item),
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerStopPreviousMediaItem, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerStopPreviousMediaItem =
                        !settingsViewModel.videoPlayerStopPreviousMediaItem
                },
            )
        }

        // item {
        //     SettingsListItem(
        //         headlineContent = stringResource(R.string.ui_player_view_skip_multiple_frames_on_same_vsync),
        //         trailingContent = {
        //             Switch(settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync, null)
        //         },
        //         onSelect = {
        //             settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync =
        //                 !settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync
        //         },
        //     )
        // }

        item{
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_fit_frame_rate),
                supportingContent = stringResource(R.string.ui_player_view_fit_frame_rate_desc),
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerFitFrameRate, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerFitFrameRate =
                        !settingsViewModel.videoPlayerFitFrameRate
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.video_player_support_better_detection),
                supportingContent = stringResource(R.string.video_player_support_better_detection_desc),
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerApplyBetterDetection, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerApplyBetterDetection =
                        !settingsViewModel.videoPlayerApplyBetterDetection
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_extract_header_from_link),
                supportingContent = stringResource(R.string.ui_player_view_extract_header_from_link_desc),
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerExtractHeaderFromLink, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerExtractHeaderFromLink =
                        !settingsViewModel.videoPlayerExtractHeaderFromLink
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_display_mode),
                trailingContent = settingsViewModel.videoPlayerDisplayMode.label,
                onSelect = toVideoPlayerDisplayModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_seekto_mode),
                trailingContent = settingsViewModel.videoPlayerSeekToMode.label,
                onSelect = toVideoPlayerSeekToModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_load_timeout),
                supportingContent = stringResource(R.string.ui_player_view_load_timeout_desc),
                trailingContent = settingsViewModel.videoPlayerLoadTimeout.humanizeMs(),
                onSelect = toVideoPlayerLoadTimeoutScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_buffer_time),
                supportingContent = stringResource(R.string.ui_player_view_buffer_time_desc),
                trailingContent = settingsViewModel.videoPlayerBufferTime.humanizeBufferNum(),
                onSelect = toVideoPlayerBufferTimeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_rtsp_transport),
                trailingContent = settingsViewModel.videoPlayerRtspTransport.label,
                onSelect = toVideoPlayerRtspTransportScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_user_agent),
                trailingContent = settingsViewModel.videoPlayerUserAgent,
                remoteConfig = true,
            )
        }

        item {
            val isValid = settingsViewModel.videoPlayerHeaders.headersValid()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_custom_headers),
                supportingContent = settingsViewModel.videoPlayerHeaders,
                index = -1,
                remoteConfig = true,
                trailingIcon = if (!isValid) Outlined.Error else null,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_dns),
                supportingContent = settingsViewModel.videoPlayerDns.ifBlank { stringResource(R.string.ui_player_view_dns_desc) },
                remoteConfig = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_proxy),
                supportingContent = settingsViewModel.videoPlayerProxy.ifBlank { null },
                remoteConfig = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_player_view_proxy_rules),
                trailingContent = String.format(
                    stringResource(R.string.ui_player_view_proxy_rules_count),
                    settingsViewModel.videoPlayerProxyRuleList.list.size,
                ),
                remoteConfig = true,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerScreen(
            settingsViewModel = SettingsViewModel().apply {
                videoPlayerUserAgent =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36"
                videoPlayerHeaders = "Accept: "
            }
        )
    }
}