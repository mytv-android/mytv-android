package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import top.yogiczy.mytv.tv.ui.material.ProgressIndicator
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.core.designsystem.Icon.Filled

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerStateCtrl(
    modifier: Modifier = Modifier,
    isPlayingProvider: () -> Boolean = { false },
    isBufferingProvider: () -> Boolean = { false },
    videoPlayerSpeedProvider: () -> Float = { 1f },
    onPlay: () -> Unit = {},
    onPause: () -> Unit = {},
    seekForward: (Long) -> Unit = {},
    seekNext: (Long) -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
) {
    val isPlaying = isPlayingProvider()
    val isBuffering = isBufferingProvider()
    val speedText = "${String.format("%.2f", videoPlayerSpeedProvider())}x"

    VideoPlayerControllerStateCtrlLayout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VideoPlayerControllerBtn(
                    modifier = Modifier.size(36.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardDoubleArrowDown,
                    onSelect = { onSetSpeed(-1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(36.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardDoubleArrowLeft,
                    onSelect = { seekForward(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(36.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardArrowDown,
                    onSelect = { onSetSpeed(-0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(30.dp),
                    shape = MaterialShapes.Cookie6Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.ChevronLeft,
                    onSelect = { seekForward(1000L * 10) },
                )
                VideoPlayerControllerBtn(
                    modifier = modifier.size(42.dp),
                    shape = MaterialShapes.Circle.toShape(),
                    focusedShape = MaterialShapes.Sunny.toShape(),
                    pressedShape = MaterialShapes.VerySunny.toShape(),
                    onSelect = {
                        if (!isBuffering) {
                            if (isPlaying) onPause()
                            else onPlay()
                        }
                    },
                ) {
                    if (isBuffering) {
                        ProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = LocalContentColor.current,
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Filled.Pause else Filled.PlayArrow,
                            contentDescription = null,
                        )
                    }
                }
                VideoPlayerControllerBtn(
                    modifier = Modifier.size(30.dp),
                    shape = MaterialShapes.Cookie6Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.ChevronRight,
                    onSelect = { seekNext(1000L * 10) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(30.dp),
                    shape = MaterialShapes.Cookie6Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardArrowUp,
                    onSelect = { onSetSpeed(0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(36.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardDoubleArrowRight,
                    onSelect = { seekNext(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(36.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    focusedShape = MaterialShapes.Cookie12Sided.toShape(),
                    pressedShape = MaterialShapes.Clover4Leaf.toShape(),
                    imageVector = Filled.KeyboardDoubleArrowUp,
                    onSelect = { onSetSpeed(1f) },
                )
            }
        },
        sideContent = {
            Text(
                text = speedText,
            )
        }
    )
}

@Composable
private fun VideoPlayerControllerStateCtrlLayout(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
    sideContent: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(Modifier.layoutId("content")) { content() }
            Box(Modifier.layoutId("side")) { sideContent() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val sideMeasurable = measurables.find { it.layoutId == "side" }!!
        val contentMeasurable = measurables.find { it.layoutId == "content" }!!

        val sidePlaceable = sideMeasurable.measure(constraints.copy(minWidth = 0))
        val contentPlaceable = contentMeasurable.measure(constraints.copy(minWidth = 0))

        val width = constraints.maxWidth
        val height = maxOf(sidePlaceable.height, contentPlaceable.height)

        layout(width, height) {
            val sideX = width - sidePlaceable.width
            val sideY = (height - sidePlaceable.height) / 2
            sidePlaceable.placeRelative(sideX, sideY)

            var contentX = (width - contentPlaceable.width) / 2
            val contentY = (height - contentPlaceable.height) / 2

            // 如果中间内容和右侧内容重叠，则将中间内容向左移动
            if (contentX + contentPlaceable.width > sideX) {
                contentX = sideX - contentPlaceable.width
            }
            
            // 保证不超出左边界
            if (contentX < 0) contentX = 0

            contentPlaceable.placeRelative(contentX, contentY)
        }
    }
}

@Preview
@Composable
private fun VideoPlayerControllerStateCtrlPreview() {
    MyTvTheme {

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoPlayerControllerStateCtrl(
                isPlayingProvider = { false },
            )

            VideoPlayerControllerStateCtrl(
                isPlayingProvider = { true },
            )

            VideoPlayerControllerStateCtrl(
                isBufferingProvider = { true },
            )
        }
    }
}