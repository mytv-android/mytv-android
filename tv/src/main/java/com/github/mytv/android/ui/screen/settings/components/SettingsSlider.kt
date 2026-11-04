package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.theme.DynamicCinemaFocus
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import kotlin.math.max
import kotlin.math.roundToInt

/** 滑块下方的刻度文字：写在 [fraction]（0~1，按滑块位置）处 */
@Immutable
data class SettingsSliderMark(val fraction: Float, val label: String)

/** M3 滑块的拖动柄宽 4dp：柄中心在 [柄宽/2, 宽 - 柄宽/2] 之间移动，取值气泡与刻度按同一算法对齐 */
private val SliderThumbWidth = 4.dp

/**
 * 分档滑块（M3E：16dp 轨道 + 竖条拖动柄）：[count] 个档位，[index] 是当前档，拖动 / 点按吸附到最近一档。
 * 拖动柄上方是取值气泡（[valueLabel]），下方是刻度文字（[marks]）。[showTicks] 为 false 时不画档位点。
 * 滑块本身不可聚焦（M3 滑块会吃掉上下左右键），电视上由外层聚焦行处理左右键；[focused] 表示外层聚焦，
 * 此时轨道、拖动柄与气泡改用 [focusPalette]（反色焦点上：强调色实底），否则用 M3 默认配色与反色气泡。
 */
@Composable
fun SettingsStepSlider(
    index: Int,
    count: Int,
    onIndexChange: (Int) -> Unit,
    valueLabel: String,
    modifier: Modifier = Modifier,
    marks: List<SettingsSliderMark> = emptyList(),
    focused: Boolean = false,
    focusPalette: DynamicCinemaFocus = LocalDynamicCinemaTokens.current.focus,
    showTicks: Boolean = false,
) {
    val lastIndex = max(1, count - 1)
    val current = index.coerceIn(0, max(0, count - 1))
    val fraction = current.toFloat() / lastIndex
    val colorScheme = MaterialTheme.colorScheme
    val tick: (Color) -> Color = { if (showTicks) it else Color.Transparent }
    val colors = if (focused) {
        SliderDefaults.colors(
            thumbColor = focusPalette.accent,
            activeTrackColor = focusPalette.accent,
            inactiveTrackColor = focusPalette.content.copy(alpha = 0.24f),
            activeTickColor = tick(focusPalette.container.copy(alpha = 0.7f)),
            inactiveTickColor = tick(focusPalette.content.copy(alpha = 0.7f)),
        )
    } else {
        SliderDefaults.colors(
            activeTickColor = tick(Color.Unspecified),
            inactiveTickColor = tick(Color.Unspecified),
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 取值气泡：中心对准拖动柄，到两端时贴边不出界
        Text(
            text = valueLabel,
            modifier = Modifier
                .thumbAligned(fraction)
                .background(
                    color = if (focused) focusPalette.accent else colorScheme.inverseSurface,
                    shape = RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) focusPalette.container else colorScheme.inverseOnSurface,
            maxLines = 1,
        )

        Slider(
            value = current.toFloat(),
            onValueChange = { value ->
                val next = value.roundToInt().coerceIn(0, max(0, count - 1))
                if (next != current) onIndexChange(next)
            },
            // 不可聚焦：按键交给外层行（左右换档），上下键照常移出焦点
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = false },
            colors = colors,
            steps = max(0, count - 2),
            valueRange = 0f..lastIndex.toFloat(),
        )

        if (marks.isNotEmpty()) {
            SettingsSliderMarks(marks)
        }
    }
}

/** 把元素按滑块位置 [fraction] 横向摆放：中心对准拖动柄，夹在两端以内；从右到左语言下镜像（与滑块一致） */
private fun Modifier.thumbAligned(fraction: Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0))
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
    val x = thumbAlignedX(fraction, placeable.width, width, SliderThumbWidth.toPx())
    layout(width, placeable.height) { placeable.placeRelative(x, 0) }
}

private fun thumbAlignedX(fraction: Float, itemWidth: Int, totalWidth: Int, thumbWidthPx: Float): Int {
    val center = thumbWidthPx / 2 + (totalWidth - thumbWidthPx) * fraction
    return (center - itemWidth / 2f).roundToInt().coerceIn(0, max(0, totalWidth - itemWidth))
}

@Composable
private fun SettingsSliderMarks(marks: List<SettingsSliderMark>) {
    val color = LocalContentColor.current.copy(alpha = 0.74f)
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            marks.forEach {
                Text(
                    text = it.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                    maxLines = 1,
                )
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        val thumbWidthPx = SliderThumbWidth.toPx()
        layout(width, height) {
            placeables.forEachIndexed { i, placeable ->
                placeable.placeRelative(thumbAlignedX(marks[i].fraction, placeable.width, width, thumbWidthPx), 0)
            }
        }
    }
}

/**
 * 滑块设置行：标题、说明，下面一整行 [SettingsStepSlider]。形状、配色与其他设置行相同（分组圆角、电视聚焦反色）。
 * - 竖屏：拖动 / 点按滑块，行本身不挂按键。
 * - 横屏：整行聚焦；左右键减 / 加一档（长按连续），到头时按键仍被吃掉、不改值（焦点不会横向移出）；触屏直接拖滑块。
 */
@Composable
fun SettingsSliderItem(
    title: String,
    index: Int,
    count: Int,
    onIndexChange: (Int) -> Unit,
    valueLabel: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    marks: List<SettingsSliderMark> = emptyList(),
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var isFocused by remember { mutableStateOf(false) }

    val current = index.coerceIn(0, max(0, count - 1))
    val decrease: () -> Unit = { if (current > 0) onIndexChange(current - 1) }
    val increase: () -> Unit = { if (current < count - 1) onIndexChange(current + 1) }
    val onLeft = if (rtl) increase else decrease
    val onRight = if (rtl) decrease else increase

    ListItem(
        selected = false,
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                SettingsItemSupporting(
                    description = description,
                    valueLabel = null,
                    detail = null,
                    rowFocused = isFocused,
                )
                SettingsStepSlider(
                    index = current,
                    count = count,
                    onIndexChange = onIndexChange,
                    valueLabel = valueLabel,
                    modifier = Modifier.padding(top = 8.dp),
                    marks = marks,
                    focused = isFocused,
                    focusPalette = dynamicCinema.focus,
                )
            }
        },
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        shape = settingsItemShape(LocalSettingsItemPosition.current)
            ?: if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item,
        modifier = modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .ifElse(
                !isPortrait,
                Modifier.handleKeyEvents(
                    onLeft = onLeft,
                    onRight = onRight,
                    onLongPressStartLeft = onLeft,
                    onLongPressStartRight = onRight,
                    onContinuousLongLeft = onLeft,
                    onContinuousLongRight = onRight,
                    enableTouch = false,
                ),
            ),
    )
}
