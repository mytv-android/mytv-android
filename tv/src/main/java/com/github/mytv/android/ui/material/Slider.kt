package com.github.mytv.android.ui.material


import androidx.compose.runtime.Composable

import androidx.compose.ui.Modifier
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Slider(
    first: Float,
    current: Float,
    last: Float,
    modifier: Modifier = Modifier,
    onProcessUpdate: (Float) -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = SliderDefaults.colors(
        activeTrackColor = dynamicCinema.focus.container,
        thumbColor = dynamicCinema.focus.content,
    )
    // 对外保持 first..last 的绝对取值，对内固定用 0f..1f 值域：
    // Material3 的 value 版 Slider 以 (steps, valueRange) 为 key 记忆 SliderState，
    // 值域一旦变化就会重建状态，进行中的拖拽手势会被 DraggableNode 当成手势取消
    // （update() → resetDragDetectionState），表现为鼠标/触屏拖不动进度条。
    // 播放进度条的值域随手移时间轴持续推进，不能把变化的绝对范围直接传进去。
    val span = last - first
    Slider(
        value = if (span > 0f) ((current - first) / span).coerceIn(0f, 1f) else 0f,
        onValueChange = { onProcessUpdate(first + it * span) },
        valueRange = 0f..1f,
        modifier = modifier,
        colors = colors,
    )
}
