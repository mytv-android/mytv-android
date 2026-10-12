package com.github.mytv.android.ui.material

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.focusable
import androidx.compose.material3.Icon
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import kotlinx.coroutines.launch
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents

@Composable
fun <T> SingleChoiceSegmentedButton(
    modifier: Modifier = Modifier,
    items: List<T>,
    selectedItem: T,
    onSelectedChange: (T) -> Unit,
    label: @Composable (T) -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        items.forEachIndexed { index, item ->
            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            SegmentedButton(
                // 遥控器焦点落在外层这个 focusable 上，SegmentedButton 自己的 selectable 在它里面收不到确认键；
                // 没人消费的确认键按下会被 Compose 当成 FocusDirection.Enter，把焦点挪进内层，
                // 于是第一次确认只挪了焦点、第二次才选中。确认键在外层直接处理（触摸仍走下面的 onClick）
                modifier = Modifier
                    .handleKeyEvents(onSelect = { onSelectedChange(item) }, enableTouch = false)
                    .focusable(interactionSource = interactionSource),
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = items.size
                ),
                colors = segmentedButtonColors(isFocused),
                onClick = { 
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                    onSelectedChange(item) 
                },
                selected = item == selectedItem,
                label = { label(item) },
                interactionSource = interactionSource,
            )
        }
    }
}

@Composable
fun  <T> MultiChoiceSegmentedButton(
    modifier: Modifier = Modifier,
    items: List<T>,
    selectedItems: List<T>,
    onSelectedChange: (List<T>) -> Unit,
    label: @Composable (T) -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    MultiChoiceSegmentedButtonRow {
        items.forEachIndexed { index, item ->
            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            val toggle = {
                if (selectedItems.contains(item)) {
                    onSelectedChange(selectedItems - item)
                } else {
                    onSelectedChange(selectedItems + item)
                }
            }
            SegmentedButton(
                // 同 SingleChoiceSegmentedButton：确认键在外层 focusable 处理，避免第一次确认只把焦点挪进内层
                modifier = Modifier
                    .handleKeyEvents(onSelect = toggle, enableTouch = false)
                    .focusable(interactionSource = interactionSource),
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = items.size
                ),
                colors = segmentedButtonColors(isFocused),
                checked = selectedItems.contains(item),
                onCheckedChange = {
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                    toggle()
                },
                icon = { SegmentedButtonDefaults.Icon(selectedItems.contains(item)) },
                label = { label(item) },
                interactionSource = interactionSource,
            )
        }
    }
}

/** 已选段 = secondaryContainer（不借焦点色）；聚焦段 = 焦点色，聚焦盖过已选 */
@Composable
private fun segmentedButtonColors(isFocused: Boolean): SegmentedButtonColors {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    return if (isFocused) {
        SegmentedButtonDefaults.colors(
            activeContainerColor = dynamicCinema.focus.container,
            activeContentColor = dynamicCinema.focus.content,
            inactiveContainerColor = dynamicCinema.focus.container,
            inactiveContentColor = dynamicCinema.focus.content,
        )
    } else {
        SegmentedButtonDefaults.colors(
            activeContainerColor = dynamicCinema.state.selected,
            activeContentColor = dynamicCinema.state.onSelected,
        )
    }
}
