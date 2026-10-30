package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.material.Switch
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy
import java.text.DecimalFormat
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsUiScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toUiTimeShowModeScreen: () -> Unit = {},
    toUiDensityScaleRatioScreen: () -> Unit = {},
    toUiFontScaleRatioScreen: () -> Unit = {},
    toUiScreenOrientationScreen: () -> Unit = {},
    toUiVideoPlayerSubtitleSettingsScreen: () -> Unit = {},
    toChannelPreviewParallelCountScreen: () -> Unit = {},
    toUiLazyRenderParallelCountScreen: () -> Unit = {},
    toUiLazyRenderIntervalScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val isTvDevice = remember { OrientationPolicy.isTvDevice(context) }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_interface)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
            modifier = Modifier.focusRequester(firstItemFocusRequester),
            headlineContent = stringResource(R.string.ui_show_epg_programme_progress),
            supportingContent = stringResource(R.string.ui_show_epg_programme_progress_desc),
            trailingContent = { Switch(Configs.uiShowEpgProgrammeProgress, null) },
            index = 1,
            onSelect = {
                Configs.uiShowEpgProgrammeProgress = !Configs.uiShowEpgProgrammeProgress
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_show_epg_programme_permanent_progress),
            supportingContent = stringResource(R.string.ui_show_epg_programme_permanent_progress_desc),
            trailingContent = {
                Switch(Configs.uiShowEpgProgrammePermanentProgress, null)
            },
            onSelect = {
                Configs.uiShowEpgProgrammePermanentProgress = !Configs.uiShowEpgProgrammePermanentProgress
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_show_channel_logo),
            trailingContent = {
                Switch(Configs.uiShowChannelLogo, null)
            },
            onSelect = {
                Configs.uiShowChannelLogo = !Configs.uiShowChannelLogo
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_show_replay_badge),
            supportingContent = stringResource(R.string.ui_show_replay_badge_desc),
            trailingContent = {
                Switch(Configs.uiShowReplayBadge, null)
            },
            onSelect = {
                Configs.uiShowReplayBadge = !Configs.uiShowReplayBadge
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_show_channel_preview),
            trailingContent = {
                Switch(Configs.uiShowChannelPreview, null)
            },
            onSelect = {
                Configs.uiShowChannelPreview = !Configs.uiShowChannelPreview
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_channel_preview_parallel_count),
            supportingContent = stringResource(R.string.ui_channel_preview_parallel_count_desc),
            trailingContent = Configs.channelPreviewParallelCount.toString(),
            onSelect = toChannelPreviewParallelCountScreen,
            link = true,
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_list_animation),
            supportingContent = stringResource(R.string.ui_list_animation_desc),
            trailingContent = {
                Switch(Configs.uiListAnimation, null)
            },
            onSelect = {
                Configs.uiListAnimation = !Configs.uiListAnimation
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_lazy_render),
            supportingContent = stringResource(R.string.ui_lazy_render_desc),
            trailingContent = {
                Switch(Configs.uiLazyRender, null)
            },
            onSelect = {
                Configs.uiLazyRender = !Configs.uiLazyRender
            },
            )
        }

        if (Configs.uiLazyRender) {
            item {
                SettingsListItem(
                headlineContent = stringResource(R.string.ui_lazy_render_parallel_count),
                supportingContent = stringResource(R.string.ui_lazy_render_parallel_count_desc),
                trailingContent = Configs.uiLazyRenderParallelCount.toString(),
                onSelect = toUiLazyRenderParallelCountScreen,
                link = true,
                )
            }

            item {
                val interval = Configs.uiLazyRenderInterval
                SettingsListItem(
                headlineContent = stringResource(R.string.ui_lazy_render_interval),
                supportingContent = stringResource(R.string.ui_lazy_render_interval_desc),
                trailingContent = if (interval < 0) "关闭" else "${interval}ms",
                onSelect = toUiLazyRenderIntervalScreen,
                link = true,
                )
            }
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_use_classic_panel_screen),
            supportingContent = stringResource(R.string.ui_use_classic_panel_screen_desc),
            trailingContent = {
                Switch(Configs.uiUseClassicPanelScreen, null)
            },
            onSelect = {
                Configs.uiUseClassicPanelScreen = !Configs.uiUseClassicPanelScreen
            },
            )
        }

        if (Configs.uiUseClassicPanelScreen) {
            item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_classic_show_source_list),
                supportingContent = stringResource(R.string.ui_classic_show_source_list_desc),
                trailingContent = {
                Switch(Configs.uiClassicShowSourceList, null)
                },
                onSelect = {
                Configs.uiClassicShowSourceList = !Configs.uiClassicShowSourceList
                },
            )
            }

            item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_classic_show_channel_info),
                supportingContent = stringResource(R.string.ui_classic_show_channel_info_desc),
                trailingContent = {
                Switch(Configs.uiClassicShowChannelInfo, null)
                },
                onSelect = {
                Configs.uiClassicShowChannelInfo = !Configs.uiClassicShowChannelInfo
                },
            )
            }

            item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_classic_show_channel_no),
                supportingContent = stringResource(R.string.ui_classic_show_channel_no_desc),
                trailingContent = {
                Switch(Configs.uiClassicShowChannelNo, null)
                },
                onSelect = {
                Configs.uiClassicShowChannelNo = !Configs.uiClassicShowChannelNo
                },
            )
            }

            item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_classic_show_all_channels),
                supportingContent = stringResource(R.string.ui_classic_show_all_channels_desc),
                trailingContent = {
                Switch(Configs.uiClassicShowAllChannels, null)
                },
                onSelect = {
                Configs.uiClassicShowAllChannels = !Configs.uiClassicShowAllChannels
                },
            )
            }
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_channel_change_show_info_panel),
            supportingContent = stringResource(R.string.ui_channel_change_show_info_panel_desc),
            trailingContent = {
                Switch(Configs.iptvChannelChangeShowInfoPanel, null)
            },
            onSelect = {
                Configs.iptvChannelChangeShowInfoPanel = !Configs.iptvChannelChangeShowInfoPanel
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_channel_change_black_screen),
            supportingContent = stringResource(R.string.ui_channel_change_black_screen_desc),
            trailingContent = {
                Switch(Configs.iptvChannelChangeBlackScreen, null)
            },
            onSelect = {
                Configs.iptvChannelChangeBlackScreen = !Configs.iptvChannelChangeBlackScreen
            },
            )
        }

        item {
            val timeShowMode = Configs.uiTimeShowMode

            SettingsListItem(
            headlineContent = stringResource(R.string.ui_time_show_mode),
            trailingContent = { 
                Text(when (timeShowMode) {
                    Configs.UiTimeShowMode.HIDDEN -> stringResource(R.string.ui_time_shows_hidden)
                    Configs.UiTimeShowMode.ALWAYS -> stringResource(R.string.ui_time_shows_always)
                    Configs.UiTimeShowMode.EVERY_HOUR -> stringResource(R.string.ui_time_shows_every_hour)
                    Configs.UiTimeShowMode.HALF_HOUR -> stringResource(R.string.ui_time_shows_half_hour)
                })
            },
            onSelect = toUiTimeShowModeScreen,
            link = true,
            )
        }

        if (!isTvDevice) {
            item {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_screen_orientation),
                    supportingContent = stringResource(R.string.ui_screen_orientation_desc),
                    trailingContent = stringResource(
                        when (Configs.uiScreenOrientation) {
                            Configs.UiScreenOrientation.AUTO -> R.string.ui_screen_orientation_auto
                            Configs.UiScreenOrientation.LANDSCAPE -> R.string.ui_screen_orientation_landscape
                            Configs.UiScreenOrientation.PORTRAIT -> R.string.ui_screen_orientation_portrait
                        }
                    ),
                    onSelect = toUiScreenOrientationScreen,
                    link = true,
                )
            }
        }

        item {
            val scaleRatio = Configs.uiDensityScaleRatio

            SettingsListItem(
            headlineContent = stringResource(R.string.ui_density_scale_ratio),
            trailingContent = when (scaleRatio) {
                0f -> stringResource(R.string.ui_density_scale_ratio_auto)
                else -> "×${DecimalFormat("#.#").format(scaleRatio)}"
            },
            onSelect = toUiDensityScaleRatioScreen,
            link = true,
            )
        }

        item {
            val scaleRatio = Configs.uiFontScaleRatio

            SettingsListItem(
            headlineContent = stringResource(R.string.ui_font_scale_ratio),
            trailingContent = "×${DecimalFormat("#.#").format(scaleRatio)}",
            onSelect = toUiFontScaleRatioScreen,
            link = true,
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_video_player_subtitle_settings),
            supportingContent = stringResource(R.string.ui_video_player_subtitle_settings_desc),
            onSelect = toUiVideoPlayerSubtitleSettingsScreen,
            link = true,
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.ui_focus_optimize),
            supportingContent = stringResource(R.string.ui_focus_optimize_desc),
            trailingContent = {
                Switch(Configs.uiFocusOptimize, null)
            },
            onSelect = {
                Configs.uiFocusOptimize = !Configs.uiFocusOptimize
            },
            )
        }


        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.iptv_channel_favorite_enable),
            supportingContent = stringResource(R.string.iptv_channel_favorite_enable_desc),
            trailingContent = {
                Switch(Configs.iptvChannelFavoriteEnable, null)
            },
            onSelect = {
                Configs.iptvChannelFavoriteEnable = !Configs.iptvChannelFavoriteEnable
            },
            )
        }

        item {
            SettingsListItem(
            headlineContent = stringResource(R.string.iptv_channel_recent_enable),
            supportingContent = stringResource(R.string.iptv_channel_recent_enable_desc),
            trailingContent = {
                Switch(Configs.iptvChannelHistoryEnable, null)
            },
            index = -1,
            onSelect = {
                Configs.iptvChannelHistoryEnable = !Configs.iptvChannelHistoryEnable

            },
            )
        }

    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUiScreenPreview() {
    MyTvTheme {
        SettingsUiScreen()
    }
}