package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.screensold.components.OverlayButton
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * 播放控制区按钮：没有底色，聚焦 = 浮层浅色底，12dp 圆角（低性能 4dp），形状不随聚焦 / 按下变化。
 * 按键走 handleKeyEvents（OK / Enter），触屏走 clickable。
 */
@Composable
fun VideoPlayerControllerBtn(
    modifier: Modifier = Modifier,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.item,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    onSelect: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    OverlayButton(
        modifier = modifier,
        shape = shape,
        contentPadding = contentPadding,
        onSelect = onSelect,
        content = content,
    )
}

/** 文字按钮：快进快退“−60 秒”、倍速“+0.1×”等，高 40dp */
@Composable
fun VideoPlayerControllerBtn(
    text: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    onSelect: () -> Unit = {},
) {
    VideoPlayerControllerBtn(
        modifier = modifier.defaultMinSize(minHeight = 40.dp),
        contentPadding = contentPadding,
        onSelect = onSelect,
    ) {
        Text(text = text, maxLines = 1)
    }
}
