package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.DevicePerformance

/**
 * M3 主 Tab（固定、等分、纯文字）：选中 = primary 文字 + 3dp 下划线指示，未选 onSurfaceVariant，底部 outlineVariant 分隔线。
 * 不铺底色（下面是主题背景）。每个 Tab 用 [PortraitPressable]（handleKeyEvents + 涟漪），不走 M3 Tab 的 onClick。
 * 指示器宽度跟随文字；低性能设备指示器直接落到选中项，不做滑动。
 */
@Composable
fun PortraitTabRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val lowPerformance = DevicePerformance.isLowPerformance

    PrimaryTabRow(
        selectedTabIndex = selectedIndex,
        modifier = modifier.fillMaxWidth(),
        containerColor = Color.Transparent,
        contentColor = colors.primary,
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                modifier = if (lowPerformance) {
                    // 与 tabIndicatorOffset(matchContentSize = true) 同一套摆放，只是不做动画
                    Modifier.tabIndicatorLayout { measurable, constraints, tabPositions ->
                        val position = tabPositions.getOrNull(selectedIndex)
                        if (position == null) {
                            layout(0, 0) {}
                        } else {
                            val width = position.contentWidth.roundToPx()
                            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                            layout(placeable.width, placeable.height) {
                                placeable.placeRelative(position.left.roundToPx(), 0)
                            }
                        }
                    }
                } else {
                    Modifier.tabIndicatorOffset(selectedIndex, matchContentSize = true)
                },
                width = Dp.Unspecified,
            )
        },
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            PortraitPressable(
                modifier = Modifier.height(48.dp),
                corners = Corners.all(0.dp),
                color = Color.Transparent,
                contentColor = if (selected) colors.primary else colors.onSurfaceVariant,
                onClick = { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                // 左右各 16dp：PrimaryTabRow 按「内容宽 - 32dp」算指示器宽度，这样指示器正好等于文字宽
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
