package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoice
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceOption
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.data.entities.actions.KeyDownAction

/**
 * 遥控与手势：换台；遥控器按键与长按（电视，或非电视横屏——横屏全屏播放时点按 / 长按画面也走确认键设置）；
 * 全屏手势（非电视：左中右三区上下滑、左右滑、单击 / 长按画面）。
 * 左右滑与左右键、单击 / 长按画面与（长按）确认键是同一项设置，两组同时显示时在说明里注明。
 */
@Composable
fun SettingsControlScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { OrientationPolicy.isTvDevice(context) }
    val isPortrait = isPortraitLayout()
    // 竖屏手机上遥控器按键无从触发，点按 / 长按画面也不走确认键设置，按键两组只在电视或横屏时显示
    val showKeys = isTvDevice || !isPortrait
    val showGestures = !isTvDevice

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_control),
        summary = stringResource(R.string.settings_category_control_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_control_switch, key = "control_switch") {
            item(key = "control_list_loop") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.ui_channel_list_loop),
                    supportingContent = stringResource(R.string.ui_channel_list_loop_desc),
                    trailingContent = { Switch(Configs.iptvChannelChangeListLoop, null) },
                    onSelect = {
                        Configs.iptvChannelChangeListLoop = !Configs.iptvChannelChangeListLoop
                    },
                )
            }

            item(key = "control_cross_group") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_change_cross_group),
                    supportingContent = stringResource(R.string.ui_channel_change_cross_group_desc),
                    trailingContent = { Switch(Configs.iptvChannelChangeCrossGroup, null) },
                    onSelect = {
                        Configs.iptvChannelChangeCrossGroup = !Configs.iptvChannelChangeCrossGroup
                    },
                )
            }
        }

        if (showKeys) {
            settingsSection(R.string.ui_control_group_key, key = "control_keys") {
                item(key = "control_key_up") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_up),
                        action = Configs.keyDownEventUp,
                        onSelect = { Configs.keyDownEventUp = it },
                    )
                }
                item(key = "control_key_down") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_down),
                        action = Configs.keyDownEventDown,
                        onSelect = { Configs.keyDownEventDown = it },
                    )
                }
                item(key = "control_key_left") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_left),
                        action = Configs.keyDownEventLeft,
                        onSelect = { Configs.keyDownEventLeft = it },
                    )
                }
                item(key = "control_key_right") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_right),
                        action = Configs.keyDownEventRight,
                        onSelect = { Configs.keyDownEventRight = it },
                    )
                }
                item(key = "control_key_select") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_select),
                        action = Configs.keyDownEventSelect,
                        onSelect = { Configs.keyDownEventSelect = it },
                    )
                }
            }

            settingsSection(R.string.ui_control_group_long_key, key = "control_long_keys") {
                item(key = "control_long_select") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_long_select),
                        action = Configs.keyDownEventLongSelect,
                        onSelect = { Configs.keyDownEventLongSelect = it },
                    )
                }
                item(key = "control_long_up") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_long_up),
                        action = Configs.keyDownEventLongUp,
                        onSelect = { Configs.keyDownEventLongUp = it },
                    )
                }
                item(key = "control_long_down") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_long_down),
                        action = Configs.keyDownEventLongDown,
                        onSelect = { Configs.keyDownEventLongDown = it },
                    )
                }
                item(key = "control_long_left") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_long_left),
                        action = Configs.keyDownEventLongLeft,
                        onSelect = { Configs.keyDownEventLongLeft = it },
                    )
                }
                item(key = "control_long_right") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_control_long_right),
                        action = Configs.keyDownEventLongRight,
                        onSelect = { Configs.keyDownEventLongRight = it },
                    )
                }
            }
        }

        if (showGestures) {
            settingsSection(R.string.ui_control_group_swipe, key = "control_gestures") {
                item(key = "control_zone_left_up") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_left_up),
                        action = Configs.gestureZoneLeftUp,
                        onSelect = { Configs.gestureZoneLeftUp = it },
                    )
                }
                item(key = "control_zone_left_down") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_left_down),
                        action = Configs.gestureZoneLeftDown,
                        onSelect = { Configs.gestureZoneLeftDown = it },
                    )
                }
                item(key = "control_zone_middle_up") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_middle_up),
                        action = Configs.gestureZoneMiddleUp,
                        onSelect = { Configs.gestureZoneMiddleUp = it },
                    )
                }
                item(key = "control_zone_middle_down") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_middle_down),
                        action = Configs.gestureZoneMiddleDown,
                        onSelect = { Configs.gestureZoneMiddleDown = it },
                    )
                }
                item(key = "control_zone_right_up") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_right_up),
                        action = Configs.gestureZoneRightUp,
                        onSelect = { Configs.gestureZoneRightUp = it },
                    )
                }
                item(key = "control_zone_right_down") {
                    KeyDownActionItem(
                        title = stringResource(R.string.ui_gesture_zone_right_down),
                        action = Configs.gestureZoneRightDown,
                        onSelect = { Configs.gestureZoneRightDown = it },
                    )
                }
                // 以下四项与遥控器按键共用设置
                item(key = "control_swipe_left") {
                    KeyDownActionItem(
                        title = stringResource(R.string.settings_control_swipe_left),
                        description = if (showKeys) {
                            stringResource(R.string.settings_control_same_as_key, stringResource(R.string.ui_control_left))
                        } else {
                            null
                        },
                        action = Configs.keyDownEventLeft,
                        onSelect = { Configs.keyDownEventLeft = it },
                    )
                }
                item(key = "control_swipe_right") {
                    KeyDownActionItem(
                        title = stringResource(R.string.settings_control_swipe_right),
                        description = if (showKeys) {
                            stringResource(R.string.settings_control_same_as_key, stringResource(R.string.ui_control_right))
                        } else {
                            null
                        },
                        action = Configs.keyDownEventRight,
                        onSelect = { Configs.keyDownEventRight = it },
                    )
                }
                item(key = "control_tap") {
                    KeyDownActionItem(
                        title = stringResource(R.string.settings_control_tap),
                        description = if (showKeys) {
                            stringResource(
                                R.string.settings_control_fullscreen_same_as_key,
                                stringResource(R.string.ui_control_select),
                            )
                        } else {
                            stringResource(R.string.settings_control_fullscreen_only)
                        },
                        action = Configs.keyDownEventSelect,
                        onSelect = { Configs.keyDownEventSelect = it },
                    )
                }
                item(key = "control_long_press") {
                    KeyDownActionItem(
                        title = stringResource(R.string.settings_control_long_press),
                        description = if (showKeys) {
                            stringResource(
                                R.string.settings_control_fullscreen_same_as_key,
                                stringResource(R.string.ui_control_long_select),
                            )
                        } else {
                            stringResource(R.string.settings_control_fullscreen_only)
                        },
                        action = Configs.keyDownEventLongSelect,
                        onSelect = { Configs.keyDownEventLongSelect = it },
                    )
                }
            }
        }
    }
}

/** 按键 / 手势可选的操作（原「按键/滑动行为」子页的弹出列表） */
private val keyDownActions = listOf(
    KeyDownAction.ChangeCurrentChannelToPrev,
    KeyDownAction.ChangeCurrentChannelToNext,
    KeyDownAction.ChangeCurrentChannelLineIdxToPrev,
    KeyDownAction.ChangeCurrentChannelLineIdxToNext,
    KeyDownAction.SeekForward,
    KeyDownAction.SeekBackward,
    KeyDownAction.ToIptvSourceScreen,
    KeyDownAction.ToChannelScreen,
    KeyDownAction.ToQuickOpScreen,
    KeyDownAction.ToEpgScreen,
    KeyDownAction.ToChannelLineScreen,
    KeyDownAction.ToVideoPlayerControllerScreen,
    KeyDownAction.BackToLive,
    KeyDownAction.BrightnessUp,
    KeyDownAction.BrightnessDown,
    KeyDownAction.VolumeUp,
    KeyDownAction.VolumeDown,
    KeyDownAction.NoAction,
)

/** 一个按键 / 手势的取值行：点按打开选择面板 */
@Composable
private fun KeyDownActionItem(
    title: String,
    action: KeyDownAction,
    onSelect: (KeyDownAction) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val options = keyDownActions.map { SettingsChoiceOption(it.label) }
    SettingsPickerItem(
        title = title,
        choice = SettingsChoice(
            options = options,
            selectedIndex = keyDownActions.indexOf(action),
            valueLabel = action.label,
            onSelect = { index -> onSelect(keyDownActions[index]) },
        ),
        modifier = modifier,
        description = description,
    )
}

@get:Composable
val KeyDownAction.label: String
    get() = when (this) {
        KeyDownAction.ChangeCurrentChannelToPrev -> stringResource(R.string.ui_keydown_action_previous_channel)
        KeyDownAction.ChangeCurrentChannelToNext -> stringResource(R.string.ui_keydown_action_next_channel)
        KeyDownAction.ChangeCurrentChannelLineIdxToPrev -> stringResource(R.string.ui_keydown_action_previous_line)
        KeyDownAction.ChangeCurrentChannelLineIdxToNext -> stringResource(R.string.ui_keydown_action_next_line)
        KeyDownAction.ToIptvSourceScreen -> stringResource(R.string.ui_keydown_action_manage_sources)
        KeyDownAction.ToChannelScreen -> stringResource(R.string.ui_keydown_action_channel_list)
        KeyDownAction.ToQuickOpScreen -> stringResource(R.string.ui_keydown_action_quick_settings)
        KeyDownAction.ToEpgScreen -> stringResource(R.string.ui_keydown_action_program_list)
        KeyDownAction.ToChannelLineScreen -> stringResource(R.string.ui_keydown_action_line_list)
        KeyDownAction.ToVideoPlayerControllerScreen -> stringResource(R.string.ui_keydown_action_playback_control)
        KeyDownAction.BackToLive -> stringResource(R.string.ui_playback_ended_back_live)
        KeyDownAction.BrightnessUp -> stringResource(R.string.ui_keydown_action_brightness_up)
        KeyDownAction.BrightnessDown -> stringResource(R.string.ui_keydown_action_brightness_down)
        KeyDownAction.VolumeUp -> stringResource(R.string.ui_keydown_action_volume_up)
        KeyDownAction.VolumeDown -> stringResource(R.string.ui_keydown_action_volume_down)
        KeyDownAction.NoAction -> stringResource(R.string.ui_keydown_action_no_action)
        KeyDownAction.SeekForward -> stringResource(R.string.ui_keydown_action_seek_forward)
        KeyDownAction.SeekBackward -> stringResource(R.string.ui_keydown_action_seek_backward)
        else -> ""
    }

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsControlScreenPreview() {
    MyTvTheme {
        SettingsControlScreen()
    }
}
