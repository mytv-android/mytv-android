package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/** 快捷操作按钮内边距：列表起点据此左移，让第一个图标与上方台标左缘对齐 */
internal val QuickOpBtnHorizontalPadding = 16.dp

/**
 * 快捷操作按钮：视频浮层上的独立按钮，只有图标与文字、没有底色；聚焦是浅色胶囊（浮层里唯一的框），不缩放。
 */
@Composable
fun QuickOpBtn(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector? = null,
    onSelect: () -> Unit = {},
    onLongSelect: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val videoOverlay = dynamicCinema.videoOverlay

    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelLarge) {
        Surface(
            modifier = modifier,
            onSelect = onSelect,
            onLongSelect = onLongSelect,
            shape = dynamicCinema.shapes.pill,
            color = Color.Transparent,
            contentColor = videoOverlay.content,
            focusedColor = videoOverlay.focus.container,
            pressedColor = videoOverlay.focus.container,
            focusedBorder = videoOverlay.focus.borderStroke,
        ) {
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .padding(horizontal = QuickOpBtnHorizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                imageVector?.let {
                    Icon(it, null, Modifier.size(20.dp))
                }
                Text(text = title, modifier = Modifier.animateContentSize())
            }
        }
    }
}
