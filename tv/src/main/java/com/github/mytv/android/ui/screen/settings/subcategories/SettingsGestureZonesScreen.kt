package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.utils.adaptiveColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.requestFocusRestorer
import com.github.mytv.core.data.entities.actions.GestureZoneAction
import com.github.mytv.core.designsystem.Icon.Filled

/**
 * 全屏滑动设置：屏幕按手指落点分成左/中/右三个区域，每个区域选一个竖向滑动执行的操作。
 * 换台方向可反转，换台时黑屏在「界面」页。
 */
@Composable
fun SettingsGestureZonesScreen(
    modifier: Modifier = Modifier,
    leftActionProvider: () -> GestureZoneAction = { GestureZoneAction.Brightness },
    onLeftActionChanged: (GestureZoneAction) -> Unit = {},
    middleActionProvider: () -> GestureZoneAction = { GestureZoneAction.ChangeChannel },
    onMiddleActionChanged: (GestureZoneAction) -> Unit = {},
    rightActionProvider: () -> GestureZoneAction = { GestureZoneAction.Volume },
    onRightActionChanged: (GestureZoneAction) -> Unit = {},
    reverseChannelProvider: () -> Boolean = { false },
    onReverseChannelChanged: (Boolean) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var popupSelection by remember { mutableStateOf<GestureZoneSelection?>(null) }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_control)} / " +
                    stringResource(R.string.ui_gesture_zones)
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsGestureZoneItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                index = 1,
                titleProvider = { stringResource(R.string.ui_gesture_zone_left) },
                valueProvider = leftActionProvider,
                onSelect = {
                    popupSelection = GestureZoneSelection(leftActionProvider, onLeftActionChanged)
                },
            )
        }

        item {
            SettingsGestureZoneItem(
                titleProvider = { stringResource(R.string.ui_gesture_zone_middle) },
                valueProvider = middleActionProvider,
                onSelect = {
                    popupSelection = GestureZoneSelection(middleActionProvider, onMiddleActionChanged)
                },
            )
        }

        item {
            SettingsGestureZoneItem(
                titleProvider = { stringResource(R.string.ui_gesture_zone_right) },
                valueProvider = rightActionProvider,
                onSelect = {
                    popupSelection = GestureZoneSelection(rightActionProvider, onRightActionChanged)
                },
            )
        }

        item {
            val reverseChannel = reverseChannelProvider()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_gesture_reverse_channel),
                supportingContent = stringResource(R.string.ui_gesture_reverse_channel_desc),
                index = -1,
                trailingContent = {
                    Switch(reverseChannel, null)
                },
                onSelect = {
                    onReverseChannelChanged(!reverseChannel)
                },
            )
        }
    }

    SimplePopup(
        visibleProvider = { popupSelection != null },
        requestFocus = false,
        onDismissRequest = { popupSelection = null },
    ) {
        popupSelection?.let { selection ->
            SettingsGestureActionPicker(
                valueProvider = selection.provider,
                onValueChanged = { action ->
                    selection.onValueChanged(action)
                    popupSelection = null
                },
            )
        }
    }
}

private data class GestureZoneSelection(
    val provider: () -> GestureZoneAction,
    val onValueChanged: (GestureZoneAction) -> Unit,
)

@Composable
private fun SettingsGestureZoneItem(
    modifier: Modifier = Modifier,
    titleProvider: @Composable () -> String,
    valueProvider: () -> GestureZoneAction,
    index: Int = 0,
    onSelect: () -> Unit,
) {
    val currentValue = valueProvider()
    SettingsListItem(
        modifier = modifier,
        headlineContent = titleProvider(),
        trailingContent = currentValue.label,
        index = index,
        onSelect = onSelect,
        link = true,
    )
}

@Composable
private fun SettingsGestureActionPicker(
    modifier: Modifier = Modifier,
    valueProvider: () -> GestureZoneAction = { GestureZoneAction.ChangeChannel },
    onValueChanged: (GestureZoneAction) -> Unit = {},
) {
    val currentValue = valueProvider()
    val valueList = listOf(
        GestureZoneAction.Brightness,
        GestureZoneAction.Volume,
        GestureZoneAction.ChangeChannel,
        GestureZoneAction.NoAction,
    )
    val childPadding = rememberChildPadding()
    val firstItemFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        firstItemFocusRequester.requestFocus()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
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
                            Modifier.focusRequester(firstItemFocusRequester),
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
val GestureZoneAction.label: String
    get() = when (this) {
        GestureZoneAction.Brightness -> stringResource(R.string.ui_gesture_action_brightness)
        GestureZoneAction.Volume -> stringResource(R.string.ui_gesture_action_volume)
        GestureZoneAction.ChangeChannel -> stringResource(R.string.ui_gesture_action_change_channel)
        GestureZoneAction.NoAction -> stringResource(R.string.ui_keydown_action_no_action)
    }
