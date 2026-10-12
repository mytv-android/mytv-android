package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.screensold.components.overlayItemColors
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.handleKeyEvents

/**
 * 确认键在外层 handleKeyEvents 里处理：按下即被消费，内层 clickable 收不到按下就不会再点一次；
 * 焦点直接落在按钮自己的 clickable 上（没有额外的 focusable），遥控器第一次确认就生效。onClick 只管触屏。
 */
private fun Modifier.controllerSelectKeys(onSelect: () -> Unit): Modifier = handleKeyEvents(
    onKeyTap = mapOf(
        KeyEvent.KEYCODE_DPAD_CENTER to onSelect,
        KeyEvent.KEYCODE_ENTER to onSelect,
        KeyEvent.KEYCODE_NUMPAD_ENTER to onSelect,
    ),
)

/**
 * 播放控制区图标按钮：M3 Expressive IconButton，静止 [shape]、聚焦 [focusedShape]，按下向 [pressedShape] 形变（IconButtonShapes）。
 * 配色跟随视频浮层：静止透明，聚焦 = 焦点胶囊。低性能固定 [shape]，不形变。
 */
@Composable
fun VideoPlayerControllerBtn(
    modifier: Modifier = Modifier,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    focusedShape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    pressedShape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    onSelect: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val shapes = when {
        DevicePerformance.isLowPerformance -> IconButtonShapes(shape)
        isFocused -> IconButtonShapes(focusedShape, pressedShape)
        else -> IconButtonShapes(shape, pressedShape)
    }
    val border = colors.border

    IconButton(
        modifier = modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .controllerSelectKeys(onSelect)
            .then(if (border != null) Modifier.border(border, shapes.shape) else Modifier),
        shapes = shapes,
        colors = IconButtonDefaults.iconButtonColors().copy(
            containerColor = colors.container,
            contentColor = colors.content,
        ),
        onClick = onSelect,
        content = content,
    )
}

/**
 * 文字按钮：快进快退“−60 秒”、倍速“+0.1×”等。M3 Expressive TextButton（ButtonShapes）：
 * 静止 12dp 圆角，聚焦变全圆胶囊，按下向全圆形变；低性能固定 4dp，不形变。配色同图标按钮。
 */
@Composable
fun VideoPlayerControllerBtn(
    text: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    onSelect: () -> Unit = {},
) {
    val shapeTokens = LocalDynamicCinemaTokens.current.shapes
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val shapes = when {
        DevicePerformance.isLowPerformance -> ButtonShapes(shapeTokens.item, shapeTokens.item)
        isFocused -> ButtonShapes(shapeTokens.pill, shapeTokens.pill)
        else -> ButtonShapes(shapeTokens.item, shapeTokens.pill)
    }

    TextButton(
        modifier = modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .controllerSelectKeys(onSelect),
        shapes = shapes,
        colors = ButtonDefaults.textButtonColors(
            containerColor = colors.container,
            contentColor = colors.content,
        ),
        border = colors.border,
        contentPadding = contentPadding,
        onClick = onSelect,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}
