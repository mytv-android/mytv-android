package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import com.github.mytv.android.ui.material.GroupedButton
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * 快捷操作按钮：M3 Expressive 连接按钮组里的一项。[pos] 0 = 首、1 = 中、2 = 尾，决定外侧全圆还是内侧小圆角；
 * 聚焦变成全圆胶囊、按下收内角（形状见 [GroupedButton]）。配色跟随主题：文字与焦点用视频浮层令牌。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickOpBtn(
    modifier: Modifier = Modifier,
    title: String,
    pos: Int,
    imageVector: ImageVector? = null,
    onSelect: () -> Unit = {},
    onLongSelect: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val videoOverlay = dynamicCinema.videoOverlay
    GroupedButton(
        index = pos,
        modifier = modifier,
        onSelect = onSelect,
        onLongSelect = onLongSelect,
        containerColor = dynamicCinema.surfaces.content,
        contentColor = videoOverlay.content,
        focusedContainerColor = videoOverlay.focus.container,
        focusedContentColor = videoOverlay.focus.content,
        pressedContainerColor = videoOverlay.focus.container,
        pressedContentColor = videoOverlay.focus.content,
    ) {
        imageVector?.let {
            Icon(it, null, Modifier.size(20.dp))
        }
        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
        Text(text = title, modifier = Modifier.animateContentSize())
    }
}
