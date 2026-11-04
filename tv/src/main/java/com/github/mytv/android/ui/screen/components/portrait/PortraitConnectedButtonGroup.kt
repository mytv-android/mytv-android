package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.DevicePerformance

/** [icon] 为 null 时只显示文字（设置页的行内单选） */
data class PortraitSegment(val label: String, val icon: ImageVector? = null)

/**
 * 单选的连接式按钮组（M3E connected button group），尺寸照 ConnectedButtonGroupSmallTokens：
 * 高 40dp、按钮间 2dp、外角全圆（20dp）、内角 8dp、按下内角 4dp、选中全圆；选中切换与按下时圆角过渡（[PortraitPressable] 内部用 [animatedCorners]）。
 * 选中 primary / onPrimary，未选 portraitContainerColor / onSurfaceVariant（页面底是主题背景，未选态要比它亮一级）。
 * 放进容器行里（设置页行内单选）时未选态再拉开一级：传 [unselectedColor] = portraitInsetColor()。
 */
@Composable
fun PortraitConnectedButtonGroup(
    segments: List<PortraitSegment>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    unselectedColor: Color = portraitContainerColor(),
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
                color = if (selected) colors.primary else unselectedColor,
                contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                onClick = { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (segment.icon != null) {
                        Icon(segment.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = segment.label,
                        style = if (selected) MaterialTheme.typography.labelLargeEmphasized
                        else MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 圆角过渡（M3E 的 shape morph）：按下形变，以及选中、播放 / 暂停、开关切换时圆角用主题的 fastSpatialSpec 过渡；
 * 低性能设备直接跳到目标圆角，不做动画。[PortraitPressable] 内部已经用它，调用方传静态圆角即可，不要再包一层。
 */
@Composable
fun animatedCorners(target: Corners): () -> Shape {
    val spec: FiniteAnimationSpec<Dp> =
        if (DevicePerformance.isLowPerformance) snap() else MaterialTheme.motionScheme.fastSpatialSpec()
    val topStart = animateDpAsState(targetValue = target.topStart, animationSpec = spec, label = "topStart")
    val topEnd = animateDpAsState(targetValue = target.topEnd, animationSpec = spec, label = "topEnd")
    val bottomEnd = animateDpAsState(targetValue = target.bottomEnd, animationSpec = spec, label = "bottomEnd")
    val bottomStart = animateDpAsState(targetValue = target.bottomStart, animationSpec = spec, label = "bottomStart")
    return remember(topStart, topEnd, bottomEnd, bottomStart) {
        { RoundedCornerShape(topStart.value, topEnd.value, bottomEnd.value, bottomStart.value) }
    }
}
