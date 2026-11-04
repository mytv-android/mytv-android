package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.requestFocusRestorer
import com.github.mytv.core.data.entities.actions.KeyDownAction
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsUiControlSettingScreen(
    modifier: Modifier = Modifier,
    keyDownEventUpProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelLineIdxToNext},
    onkeyDownEventUpChanged: (KeyDownAction) -> Unit = {},
    keyDownEventDownProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelLineIdxToPrev},
    onkeyDownEventDownChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLeftProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelToPrev},
    onkeyDownEventLeftChanged: (KeyDownAction) -> Unit = {},
    keyDownEventRightProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelToNext},
    onkeyDownEventRightChanged: (KeyDownAction) -> Unit = {},
    keyDownEventSelectProvider: () -> KeyDownAction = { KeyDownAction.ToIptvSourceScreen},
    onkeyDownEventSelectChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLongSelectProvider: () -> KeyDownAction = { KeyDownAction.ToChannelScreen},
    onkeyDownEventLongSelectChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLongUpProvider: () -> KeyDownAction = { KeyDownAction.ToQuickOpScreen},
    onkeyDownEventLongUpChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLongDownProvider: () -> KeyDownAction = { KeyDownAction.ToEpgScreen},
    onkeyDownEventLongDownChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLongLeftProvider: () -> KeyDownAction = { KeyDownAction.ToChannelLineScreen},
    onkeyDownEventLongLeftChanged: (KeyDownAction) -> Unit = {},
    keyDownEventLongRightProvider: () -> KeyDownAction = { KeyDownAction.ToVideoPlayerControllerScreen},
    onkeyDownEventLongRightChanged: (KeyDownAction) -> Unit = {},
    gestureZoneLeftUpProvider: () -> KeyDownAction = { KeyDownAction.BrightnessUp },
    onGestureZoneLeftUpChanged: (KeyDownAction) -> Unit = {},
    gestureZoneLeftDownProvider: () -> KeyDownAction = { KeyDownAction.BrightnessDown },
    onGestureZoneLeftDownChanged: (KeyDownAction) -> Unit = {},
    gestureZoneMiddleUpProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelToNext },
    onGestureZoneMiddleUpChanged: (KeyDownAction) -> Unit = {},
    gestureZoneMiddleDownProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelToPrev },
    onGestureZoneMiddleDownChanged: (KeyDownAction) -> Unit = {},
    gestureZoneRightUpProvider: () -> KeyDownAction = { KeyDownAction.VolumeUp },
    onGestureZoneRightUpChanged: (KeyDownAction) -> Unit = {},
    gestureZoneRightDownProvider: () -> KeyDownAction = { KeyDownAction.VolumeDown },
    onGestureZoneRightDownChanged: (KeyDownAction) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    
    var visible by remember { mutableStateOf(false) }
    var popupConfig by remember { mutableStateOf<KeyActionConfig>(KeyActionConfig()) }
    val upTitle = stringResource(R.string.ui_control_up)
    val downTitle = stringResource(R.string.ui_control_down)
    val leftTitle = stringResource(R.string.ui_control_left)
    val rightTitle = stringResource(R.string.ui_control_right)
    val selectTitle = stringResource(R.string.ui_control_select)
    val longSelectTitle = stringResource(R.string.ui_control_long_select)
    val longUpTitle = stringResource(R.string.ui_control_long_up)
    val longDownTitle = stringResource(R.string.ui_control_long_down)
    val longLeftTitle = stringResource(R.string.ui_control_long_left)
    val longRightTitle = stringResource(R.string.ui_control_long_right)
    val keyGroupTitle = stringResource(R.string.ui_control_group_key)
    val longKeyGroupTitle = stringResource(R.string.ui_control_group_long_key)
    val swipeGroupTitle = stringResource(R.string.ui_control_group_swipe)
    val gestureZoneLeftUpTitle = stringResource(R.string.ui_gesture_zone_left_up)
    val gestureZoneLeftDownTitle = stringResource(R.string.ui_gesture_zone_left_down)
    val gestureZoneMiddleUpTitle = stringResource(R.string.ui_gesture_zone_middle_up)
    val gestureZoneMiddleDownTitle = stringResource(R.string.ui_gesture_zone_middle_down)
    val gestureZoneRightUpTitle = stringResource(R.string.ui_gesture_zone_right_up)
    val gestureZoneRightDownTitle = stringResource(R.string.ui_gesture_zone_right_down)
    
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_control)} / ${stringResource(R.string.ui_control_action_settings)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsSectionTitle(keyGroupTitle)
        }

        item {
            SettingsUiControlSettingItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                titleProvider = { upTitle },
                valueProvider = keyDownEventUpProvider,
                index = 1,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventUpProvider,
                        onValueChanged = onkeyDownEventUpChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { downTitle },
                valueProvider = keyDownEventDownProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventDownProvider,
                        onValueChanged = onkeyDownEventDownChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { leftTitle },
                valueProvider = keyDownEventLeftProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLeftProvider,
                        onValueChanged = onkeyDownEventLeftChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { rightTitle },
                valueProvider = keyDownEventRightProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventRightProvider,
                        onValueChanged = onkeyDownEventRightChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { selectTitle },
                valueProvider = keyDownEventSelectProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventSelectProvider,
                        onValueChanged = onkeyDownEventSelectChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsSectionTitle(longKeyGroupTitle)
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { longSelectTitle },
                valueProvider = keyDownEventLongSelectProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLongSelectProvider,
                        onValueChanged = onkeyDownEventLongSelectChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { longUpTitle },
                valueProvider = keyDownEventLongUpProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLongUpProvider,
                        onValueChanged = onkeyDownEventLongUpChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { longDownTitle },
                valueProvider = keyDownEventLongDownProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLongDownProvider,
                        onValueChanged = onkeyDownEventLongDownChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { longLeftTitle },
                valueProvider = keyDownEventLongLeftProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLongLeftProvider,
                        onValueChanged = onkeyDownEventLongLeftChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { longRightTitle },
                valueProvider = keyDownEventLongRightProvider,
                index = -1,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = keyDownEventLongRightProvider,
                        onValueChanged = onkeyDownEventLongRightChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsSectionTitle(swipeGroupTitle)
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneLeftUpTitle },
                valueProvider = gestureZoneLeftUpProvider,
                index = 1,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneLeftUpProvider,
                        onValueChanged = onGestureZoneLeftUpChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneLeftDownTitle },
                valueProvider = gestureZoneLeftDownProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneLeftDownProvider,
                        onValueChanged = onGestureZoneLeftDownChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneMiddleUpTitle },
                valueProvider = gestureZoneMiddleUpProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneMiddleUpProvider,
                        onValueChanged = onGestureZoneMiddleUpChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneMiddleDownTitle },
                valueProvider = gestureZoneMiddleDownProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneMiddleDownProvider,
                        onValueChanged = onGestureZoneMiddleDownChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneRightUpTitle },
                valueProvider = gestureZoneRightUpProvider,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneRightUpProvider,
                        onValueChanged = onGestureZoneRightUpChanged,
                    )
                    visible = true
                }
            )
        }

        item {
            SettingsUiControlSettingItem(
                titleProvider = { gestureZoneRightDownTitle },
                valueProvider = gestureZoneRightDownProvider,
                index = -1,
                onValueChanged = {
                    popupConfig = KeyActionConfig(
                        provider = gestureZoneRightDownProvider,
                        onValueChanged = onGestureZoneRightDownChanged,
                    )
                    visible = true
                }
            )
        }
    }
    SimplePopup(
        visibleProvider = { visible },
        requestFocus = false,
        onDismissRequest = { visible = false },
    ) {
        SettingsUiControlSettingSubMenu(
            modifier = Modifier,
            valueProvider = popupConfig.provider,
            onValueChanged = { action ->
                popupConfig.onValueChanged(action)
                visible = false
            },
        )
    }
        
}

/** 分组小标题：与设置分类列表的分组标题同一规格（次要色、labelMedium） */
@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun SettingsUiControlSettingItem(
    modifier: Modifier = Modifier,
    titleProvider: () -> String,
    valueProvider: () -> KeyDownAction,
    index: Int = 0,
    onValueChanged: (KeyDownAction) -> Unit = {},
){
    val currentValue = valueProvider()
    SettingsListItem(
        modifier = modifier,
        headlineContent = titleProvider(),
        trailingContent =  currentValue.label,
        index = index,
        onSelect = {
            onValueChanged(currentValue) 
        },
        link = true,
    )
}

@Composable
fun SettingsUiControlSettingSubMenu(
    modifier: Modifier = Modifier,
    valueProvider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelLineIdxToNext },
    onValueChanged: (KeyDownAction) -> Unit = {},
) {
    val currentValue = valueProvider()

    val valueList = listOf(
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
        KeyDownAction.BrightnessUp,
        KeyDownAction.BrightnessDown,
        KeyDownAction.VolumeUp,
        KeyDownAction.VolumeDown,
        KeyDownAction.NoAction
    )
    val childPadding = rememberChildPadding()
    val firstItemFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        firstItemFocusRequester.requestFocus()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        LazyVerticalGrid(
            modifier = Modifier.requestFocusRestorer { firstItemFocusRequester },
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 4, portrait = 1)),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(valueList, key = { it }) { value ->
                ListItem(
                    modifier = Modifier
                        .ifElse(
                            currentValue == value,
                            Modifier.focusRequester(firstItemFocusRequester)
                        )
                        .handleKeyEvents(onSelect = { onValueChanged(value) }),
                        
                    headlineContent = {
                        Text(
                            value.label,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (currentValue == value) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentValue == value,
                )
            }
        }
    }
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
        KeyDownAction.BrightnessUp -> stringResource(R.string.ui_keydown_action_brightness_up)
        KeyDownAction.BrightnessDown -> stringResource(R.string.ui_keydown_action_brightness_down)
        KeyDownAction.VolumeUp -> stringResource(R.string.ui_keydown_action_volume_up)
        KeyDownAction.VolumeDown -> stringResource(R.string.ui_keydown_action_volume_down)
        KeyDownAction.NoAction -> stringResource(R.string.ui_keydown_action_no_action)
        KeyDownAction.SeekForward -> stringResource(R.string.ui_keydown_action_seek_forward)
        KeyDownAction.SeekBackward -> stringResource(R.string.ui_keydown_action_seek_backward)
        else -> ""
    }
data class KeyActionConfig(
    val provider: () -> KeyDownAction = { KeyDownAction.ChangeCurrentChannelLineIdxToNext },
    val onValueChanged: (KeyDownAction) -> Unit = {}
)