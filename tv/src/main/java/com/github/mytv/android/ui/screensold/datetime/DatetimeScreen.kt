package com.github.mytv.android.ui.screensold.datetime

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.core.view.HapticFeedbackConstantsCompat
import kotlinx.coroutines.delay
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.Configs
import dev.chrisbanes.haze.HazeState
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DatetimeScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    showModeProvider: () -> Configs.UiTimeShowMode = { Configs.UiTimeShowMode.HIDDEN },
) {
    val childPadding = rememberChildPadding()

    var timeText by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val view = LocalView.current
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val currentShowMode by rememberUpdatedState(showModeProvider)
    val locale = Locale.getDefault()
    val minuteFormat = remember(locale) { SimpleDateFormat("HH:mm", locale) }
    val secondFormat = remember(locale) { SimpleDateFormat("HH:mm:ss", locale) }
    LaunchedEffect(locale, view) {
        while (true) {
            val timestamp = System.currentTimeMillis()

            val showMode = currentShowMode()
            visible = when (showMode) {
                Configs.UiTimeShowMode.HIDDEN -> false
                Configs.UiTimeShowMode.ALWAYS -> true

                Configs.UiTimeShowMode.EVERY_HOUR -> {
                    timestamp % 3600000 <= (Constants.UI_TIME_SCREEN_SHOW_DURATION + 1000) || timestamp % 3600000 >= 3600000 - Constants.UI_TIME_SCREEN_SHOW_DURATION
                }

                Configs.UiTimeShowMode.HALF_HOUR -> {
                    timestamp % 1800000 <= (Constants.UI_TIME_SCREEN_SHOW_DURATION + 1000) || timestamp % 1800000 >= 1800000 - Constants.UI_TIME_SCREEN_SHOW_DURATION
                }
            }

            if (visible) {
                timeText = when (showMode) {
                    Configs.UiTimeShowMode.ALWAYS -> minuteFormat
                    else -> secondFormat
                }.format(timestamp)
                if(showMode != Configs.UiTimeShowMode.ALWAYS) {
                    view.performHapticFeedback(HapticFeedbackConstantsCompat.CLOCK_TICK)
                }
            }

            delay(1000)
        }
    }
    if (visible) {
        // 去掉不透明底块：等宽数字直接放在右上角渐变上（走秒不抖），渐变比内容多出 SideExtent（横）/ VerticalExtent（竖）
        Box(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                VideoOverlayScrim(
                    edge = VideoOverlayEdge.TopEnd,
                    hazeState = hazeStateProvider(),
                    modifier = Modifier.matchParentSize(),
                )

                Text(
                    text = timeText,
                    color = dynamicCinema.videoOverlay.content,
                    style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    modifier = Modifier.padding(
                        start = VideoOverlayScrimDefaults.SideExtent,
                        top = childPadding.top,
                        end = childPadding.end,
                        bottom = VideoOverlayScrimDefaults.VerticalExtent,
                    ),
                )
            }
        }
    }
}


@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DatetimeScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            DatetimeScreen(
                showModeProvider = { Configs.UiTimeShowMode.ALWAYS }
            )
        }
    }
}