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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.DevicePerformance

data class PortraitSegment(val label: String, val icon: ImageVector)

/**
 * 单选的连接式按钮组（M3E connected button group），尺寸照 ConnectedButtonGroupSmallTokens：
 * 高 40dp、按钮间 2dp、外角全圆（20dp）、内角 8dp、选中全圆，选中切换时圆角过渡（见 [animatedCorners]）。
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

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEachIndexed { index, segment ->
            val selected = index == selectedIndex
            val corners = animatedCorners(
                if (selected) {
                    Corners.all(full)
                } else {
                    Corners.horizontal(
                        start = if (index == 0) full else inner,
                        end = if (index == segments.lastIndex) full else inner,
                    )
                }
            )
            PortraitPressable(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                corners = corners,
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
 * 状态驱动的圆角过渡（M3E 的 shape morph）：选中、播放 / 暂停、开关切换时圆角用主题的 fastSpatialSpec 过渡；
 * 低性能设备直接跳到目标圆角，不做动画。按下不形变（[PortraitPressable] 圆角固定，按下只有涟漪）。
 */
@Composable
fun animatedCorners(target: Corners): Corners {
    val spec: FiniteAnimationSpec<Dp> =
        if (DevicePerformance.isLowPerformance) snap() else MaterialTheme.motionScheme.fastSpatialSpec()
    val topStart by animateDpAsState(targetValue = target.topStart, animationSpec = spec, label = "topStart")
    val topEnd by animateDpAsState(targetValue = target.topEnd, animationSpec = spec, label = "topEnd")
    val bottomEnd by animateDpAsState(targetValue = target.bottomEnd, animationSpec = spec, label = "bottomEnd")
    val bottomStart by animateDpAsState(targetValue = target.bottomStart, animationSpec = spec, label = "bottomStart")
    return Corners(topStart, topEnd, bottomEnd, bottomStart)
}
