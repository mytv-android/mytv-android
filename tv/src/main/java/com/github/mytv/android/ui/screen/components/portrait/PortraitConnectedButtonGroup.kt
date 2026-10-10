@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

data class PortraitSegment(val label: String, val icon: ImageVector)

/**
 * 单选的连接式按钮组，尺寸照 ConnectedButtonGroupSmallTokens：
 * 高 40dp、按钮间 2dp、外角全圆（20dp）、内角 8dp、按下内角 4dp、选中全圆。
 * 选中 primary / onPrimary，未选 portraitContainerColor / onSurfaceVariant（页面底是主题背景，未选态要比它亮一级）。
 */
@Composable
fun PortraitConnectedButtonGroup(
    segments: List<PortraitSegment>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val full = 20.dp
    val inner = 8.dp
    val pressedInner = 4.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEachIndexed { index, segment ->
            val selected = index == selectedIndex
            val isFirst = index == 0
            val isLast = index == segments.lastIndex
            PortraitPressable(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                corners = if (selected) {
                    Corners.all(full)
                } else {
                    Corners.horizontal(start = if (isFirst) full else inner, end = if (isLast) full else inner)
                },
                pressedCorners = if (selected) {
                    Corners.all(full)
                } else {
                    Corners.horizontal(start = if (isFirst) full else pressedInner, end = if (isLast) full else pressedInner)
                },
                color = if (selected) colors.primary else portraitContainerColor(),
                contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                onClick = { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(segment.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = segment.label,
                        style = if (selected) MaterialTheme.typography.labelLarge.emphasized()
                        else MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
