package com.github.mytv.android.ui.screen.dashboard.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.core.designsystem.Icon.Filled

/**
 * 首页导航磁贴：72dp 高、12dp 圆角，图标与文字都在磁贴里。
 * 静止 card 72%，聚焦反色 + 1.04 缩放，形状不变。
 */
@Composable
fun DashboardModuleItem(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    title: String,
    tag: String? = null,
    onSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    val view = LocalView.current
    val density = LocalDensity.current

    Surface(
        modifier = modifier
            .handleKeyEvents(onSelect = onSelected)
            .fillMaxWidth()
            .height(72.dp)
            .onFocusEvent { focusState ->
                if (focusState.isFocused) {
                    view.requestRectangleOnScreen(
                        android.graphics.Rect(
                            0,
                            0,
                            view.width,
                            view.height + with(density) { 30.dp.toPx().toInt() }),
                        true
                    )
                }
            },
        shape = dynamicCinema.shapes.item,
        isFocusable = true,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedScale = dynamicCinema.focus.scale,
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = imageVector,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 角标（BETA）：磁贴右上角的中性小标签，颜色跟随磁贴内容色
        tag?.let {
            Text(
                text = it,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(LocalContentColor.current.copy(alpha = 0.1f), dynamicCinema.shapes.tag)
                    .padding(horizontal = 5.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
}

@Preview
@Composable
private fun DashboardModuleItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            DashboardModuleItem(
                modifier = Modifier.width(106.dp),
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )

            DashboardModuleItem(
                modifier = Modifier
                    .width(106.dp)
                    .focusOnLaunched(),
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )
        }
    }
}
