@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitConnectedButtonGroup
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.PortraitSegment
import com.github.mytv.android.ui.screen.components.portrait.portraitInsetColor
import com.github.mytv.android.ui.screensold.components.overlayItemBackground
import com.github.mytv.android.ui.screensold.components.overlayItemColors
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.util.utils.humanizeMs
import kotlin.math.abs

/** 起播前缓冲可选的时长（毫秒）：0~10 秒逐秒，再到 15、20、25、30、45、60 秒 */
private val BufferTimeOptions = ((0..10) + listOf(15, 20, 25, 30, 45, 60)).map { it * 1000L }

/** 三档预设：换台最快 0 秒、均衡 2 秒、不易卡顿 10 秒 */
private val BufferTimePresets = listOf(0L, 2_000L, 10_000L)

/** 滑块下的刻度：0 / 5 / 15 / 30 / 60 秒，按各自在选项里的位置摆放 */
private val BufferTimeMarkSeconds = listOf(0, 5, 15, 30, 60)

/**
 * 起播前缓冲的取值文字（配置单位是毫秒，按秒显示）：0 = 不缓冲（换台最快），整秒 = N 秒，
 * 其余（网页面板 / 旧版本写入的非整秒值）按时长显示。
 */
@Composable
fun videoPlayerBufferTimeLabel(bufferTime: Long = Configs.videoPlayerBufferTime): String = when {
    bufferTime <= 0 -> stringResource(R.string.settings_buffer_none_fastest)
    bufferTime % 1000 == 0L -> stringResource(R.string.settings_value_seconds, (bufferTime / 1000).toInt())
    else -> bufferTime.humanizeMs()
}

/**
 * 起播前缓冲的选择面板（原子页）：三档预设（连接式按钮组，当前值不是预设时都不选）、
 * 按秒吸附的滑块、一行换算说明、「恢复默认」与「完成」。改动立即写入配置。
 * 电视：右侧面板，焦点顺序 预设 → 滑块（左右键一档）→ 按钮；竖屏：底部弹层，触摸操作。
 */
@Composable
fun videoPlayerBufferTimePickerSpec(): SettingsPickerSpec {
    val title = stringResource(R.string.ui_player_view_buffer_time)
    val purpose = stringResource(R.string.settings_buffer_purpose)
    return remember(title, purpose) {
        SettingsPickerSpec.Custom(title = title, purpose = purpose) { dismiss ->
            BufferTimePanel(onDismiss = dismiss)
        }
    }
}

@Composable
private fun BufferTimePanel(onDismiss: () -> Unit) {
    val isPortrait = isPortraitLayout()
    val bufferTime = Configs.videoPlayerBufferTime
    val presetIndex = BufferTimePresets.indexOf(bufferTime)
    // 当前值不在选项里（面板写入的任意毫秒数）时，滑块停在最近的一档；拖动后才写入
    val optionIndex = BufferTimeOptions.indices.minBy { abs(BufferTimeOptions[it] - bufferTime) }
    val apply: (Long) -> Unit = { Configs.videoPlayerBufferTime = it }

    val presetLabels = listOf(
        stringResource(R.string.settings_buffer_preset_fastest),
        stringResource(R.string.settings_buffer_preset_balanced),
        stringResource(R.string.settings_buffer_preset_smooth),
    )
    val lastOption = (BufferTimeOptions.size - 1).toFloat()
    val marks = BufferTimeMarkSeconds.map { seconds ->
        SettingsSliderMark(
            fraction = BufferTimeOptions.indexOf(seconds * 1000L) / lastOption,
            label = if (seconds == BufferTimeMarkSeconds.last()) {
                stringResource(R.string.settings_value_seconds, seconds)
            } else {
                seconds.toString()
            },
        )
    }
    val sliderLabel = if (BufferTimeOptions[optionIndex] <= 0) {
        stringResource(R.string.settings_player_buffer_none)
    } else {
        stringResource(R.string.settings_value_seconds, (BufferTimeOptions[optionIndex] / 1000).toInt())
    }
    val selectOption: (Int) -> Unit = { apply(BufferTimeOptions[it]) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (isPortrait) 16.dp else 12.dp),
    ) {
        if (isPortrait) {
            PortraitConnectedButtonGroup(
                segments = remember(presetLabels) { presetLabels.map { PortraitSegment(it) } },
                selectedIndex = presetIndex,
                onSelect = { apply(BufferTimePresets[it]) },
                modifier = Modifier.padding(horizontal = 8.dp),
                unselectedColor = portraitInsetColor(),
            )
            SettingsStepSlider(
                index = optionIndex,
                count = BufferTimeOptions.size,
                onIndexChange = selectOption,
                valueLabel = sliderLabel,
                modifier = Modifier.padding(horizontal = 8.dp),
                marks = marks,
                showTicks = true,
            )
        } else {
            BufferPresetRow(
                labels = presetLabels,
                selectedIndex = presetIndex,
                onSelect = { apply(BufferTimePresets[it]) },
                // 打开面板时焦点落在预设上
                modifier = Modifier.focusOnLaunched(),
            )
            BufferSliderRow(
                index = optionIndex,
                count = BufferTimeOptions.size,
                onIndexChange = selectOption,
                valueLabel = sliderLabel,
                marks = marks,
            )
        }

        Text(
            text = stringResource(R.string.settings_buffer_note),
            modifier = Modifier.padding(horizontal = if (isPortrait) 8.dp else 14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = 0.74f),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isPortrait) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            BufferPanelButton(
                label = stringResource(R.string.settings_action_reset_default),
                filled = false,
                onSelect = { apply(Constants.VIDEO_PLAYER_BUFFER_TIME) },
            )
            BufferPanelButton(
                label = stringResource(R.string.settings_action_done),
                filled = true,
                onSelect = onDismiss,
            )
        }
    }
}

/**
 * 横屏面板里的预设：一整行聚焦（视频浮层焦点胶囊），里面是连接式按钮组（同设置页行内单选的规格）。
 * 左右键直接改选，到头不处理；确认键依次切到下一档；触屏点按钮也能选。
 */
@Composable
private fun BufferPresetRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val focus = dynamicCinema.videoOverlay.focus
    val previous: (() -> Unit)? = if (selectedIndex > 0) ({ onSelect(selectedIndex - 1) }) else null
    val next: (() -> Unit)? = if (selectedIndex < labels.lastIndex) ({ onSelect(selectedIndex + 1) }) else null
    val outer = 17.dp
    val inner = 8.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(
                onLeft = if (rtl) next else previous,
                onRight = if (rtl) previous else next,
                onSelect = { onSelect((selectedIndex + 1).mod(labels.size)) },
            )
            .overlayItemBackground(colors, dynamicCinema.shapes.item)
            .focusable()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val start = if (selected || index == 0) outer else inner
            val end = if (selected || index == labels.lastIndex) outer else inner
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(
                        color = when {
                            selected && isFocused -> focus.accent
                            selected -> colors.accent
                            else -> colors.content.copy(alpha = 0.1f)
                        },
                        shape = RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end),
                    )
                    .handleKeyEvents(onSelect = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = if (selected) MaterialTheme.typography.labelLargeEmphasized
                    else MaterialTheme.typography.labelLarge,
                    color = when {
                        selected && isFocused -> focus.container
                        selected -> MaterialTheme.colorScheme.onPrimary
                        else -> colors.content
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 横屏面板里的滑块：整块聚焦（视频浮层焦点胶囊），左右键减 / 加一档（长按连续），到头吃掉按键不改值 */
@Composable
private fun BufferSliderRow(
    index: Int,
    count: Int,
    onIndexChange: (Int) -> Unit,
    valueLabel: String,
    marks: List<SettingsSliderMark>,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val decrease: () -> Unit = { if (index > 0) onIndexChange(index - 1) }
    val increase: () -> Unit = { if (index < count - 1) onIndexChange(index + 1) }
    val onLeft = if (rtl) increase else decrease
    val onRight = if (rtl) decrease else increase

    CompositionLocalProvider(LocalContentColor provides colors.content) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.hasFocus }
                .handleKeyEvents(
                    onLeft = onLeft,
                    onRight = onRight,
                    onLongPressStartLeft = onLeft,
                    onLongPressStartRight = onRight,
                    onContinuousLongLeft = onLeft,
                    onContinuousLongRight = onRight,
                    enableTouch = false,
                )
                .overlayItemBackground(colors, dynamicCinema.shapes.item)
                .focusable()
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            SettingsStepSlider(
                index = index,
                count = count,
                onIndexChange = onIndexChange,
                valueLabel = valueLabel,
                marks = marks,
                focused = isFocused,
                focusPalette = dynamicCinema.videoOverlay.focus,
                showTicks = true,
            )
        }
    }
}

/**
 * 面板底部的按钮（高 40dp 胶囊）：[filled] = 主按钮（主题色实底），否则文字按钮。
 * 竖屏用 [PortraitPressable]（涟漪 + 按压形变）；横屏可聚焦，聚焦时一律换成浮层焦点胶囊。
 */
@Composable
private fun BufferPanelButton(
    label: String,
    filled: Boolean,
    onSelect: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    if (isPortraitLayout()) {
        PortraitPressable(
            modifier = Modifier.heightIn(min = 40.dp),
            corners = Corners.all(20.dp),
            pressedCorners = Corners.all(12.dp),
            color = if (filled) colorScheme.primary else Color.Transparent,
            contentColor = if (filled) colorScheme.onPrimary else colorScheme.primary,
            onClick = onSelect,
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        return
    }

    val dynamicCinema = LocalDynamicCinemaTokens.current
    val focus = dynamicCinema.videoOverlay.focus
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(onSelect = onSelect)
            .background(
                color = when {
                    isFocused -> focus.container
                    filled -> dynamicCinema.videoOverlay.accent
                    else -> Color.Transparent
                },
                shape = dynamicCinema.shapes.pill,
            )
            .focusable()
            .heightIn(min = 40.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                isFocused -> focus.content
                filled -> colorScheme.onPrimary
                else -> dynamicCinema.videoOverlay.accent
            },
        )
    }
}
