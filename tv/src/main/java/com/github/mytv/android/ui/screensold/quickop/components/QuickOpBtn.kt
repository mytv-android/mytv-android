package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import com.github.mytv.android.ui.material.GroupedButton
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * 快捷操作按钮：M3 Expressive 连接按钮组里的一项。[pos] 0 = 首、1 = 中、2 = 尾，决定外侧全圆还是内侧小圆角；
 * 聚焦变成全圆胶囊、按下收内角（形状见 [GroupedButton]）。
 * 聚焦外观照改版前：primaryContainer + 2dp primary 描边、放大 1.04（低性能不放大），不跟全局反色焦点。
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
    val colors = MaterialTheme.colorScheme
    GroupedButton(
        index = pos,
        modifier = modifier,
        onSelect = onSelect,
        onLongSelect = onLongSelect,
        containerColor = dynamicCinema.surfaces.content,
        contentColor = colors.onSurface,
        focusedContainerColor = colors.primaryContainer,
        focusedContentColor = colors.onPrimaryContainer,
        pressedContainerColor = colors.primaryContainer,
        pressedContentColor = colors.onPrimaryContainer,
        focusedBorder = BorderStroke(2.dp, colors.primary),
        focusedScale = dynamicCinema.focus.scale,
        pressedScale = dynamicCinema.focus.pressedScale,
    ) {
        imageVector?.let {
            Icon(it, null, Modifier.size(20.dp))
        }
        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
        Text(text = title, modifier = Modifier.animateContentSize())
    }
}
