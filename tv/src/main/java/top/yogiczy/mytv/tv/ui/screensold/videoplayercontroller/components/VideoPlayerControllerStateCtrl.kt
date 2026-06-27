package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import top.yogiczy.mytv.tv.ui.material.ProgressIndicator
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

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
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val playPauseFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var hasFocusedChild by remember { mutableStateOf(false) }
    var needRedirect by remember { mutableStateOf(false) }

    LaunchedEffect(needRedirect) {
        if (needRedirect) {
            playPauseFocusRequester.requestFocus()
            needRedirect = false
        }
    }

    VideoPlayerControllerStateCtrlLayout(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(
                onUp = { focusManager.moveFocus(FocusDirection.Up) },
                onDown = { focusManager.moveFocus(FocusDirection.Down) },
            ),
        content = {
            Row(
                modifier = Modifier
                    .focusGroup()
                    .onFocusChanged {
                        if (it.hasFocus && !hasFocusedChild) {
                            hasFocusedChild = true
                            needRedirect = true
                        } else if (!it.hasFocus) {
                            hasFocusedChild = false
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowDown,
                    onSelect = { onSetSpeed(-1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowLeft,
                    onSelect = { seekForward(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardArrowDown,
                    onSelect = { onSetSpeed(-0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.ChevronLeft,
                    onSelect = { seekForward(1000L * 10) },
                )
                VideoPlayerControllerBtn(
                    modifier = Modifier
                        .size(45.dp)
                        .focusRequester(playPauseFocusRequester),
                    shape = MaterialShapes.Circle.toShape(),
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    onSelect = {
                        if (!isBuffering) {
                            if (isPlaying) onPause()
                            else onPlay()
                        }
                    },
                ) {
                    if (isBuffering) {
                        ProgressIndicator(
                            modifier = Modifier.size(30.dp),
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
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.ChevronRight,
                    onSelect = { seekNext(1000L * 10) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardArrowUp,
                    onSelect = { onSetSpeed(0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowRight,
                    onSelect = { seekNext(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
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

            if (contentX + contentPlaceable.width > sideX) {
                contentX = sideX - contentPlaceable.width
            }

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
