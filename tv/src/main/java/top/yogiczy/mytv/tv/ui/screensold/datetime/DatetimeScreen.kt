package top.yogiczy.mytv.tv.ui.screensold.datetime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.core.view.HapticFeedbackConstantsCompat
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.text.SimpleDateFormat
import java.util.Locale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.materials.HazeMaterials
import kotlinx.coroutines.launch

@Composable
fun DatetimeScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    showModeProvider: () -> Configs.UiTimeShowMode = { Configs.UiTimeShowMode.HIDDEN },
) {
    val childPadding = rememberChildPadding()

    var timeText by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val hazeState = hazeStateProvider()
    val hazeStyle = HazeMaterials.thin(MaterialTheme.colorScheme.tertiary)
    val view = LocalView.current
    LaunchedEffect(Unit) {
        while (true) {
            val timestamp = System.currentTimeMillis()

            visible = when (showModeProvider()) {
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
                timeText = when (showModeProvider()) {
                    Configs.UiTimeShowMode.ALWAYS -> SimpleDateFormat("HH:mm", Locale.getDefault())
                    else -> SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                }.format(timestamp)
                if(showModeProvider() != Configs.UiTimeShowMode.ALWAYS) {
                    view.performHapticFeedback(HapticFeedbackConstantsCompat.CLOCK_TICK)
                }
            }

            delay(1000)
        }
    }
    if (visible) {
        Box(
            modifier = modifier
            .fillMaxSize()
            .padding(top = childPadding.top, end = childPadding.end)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    // .background(
                    //     color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
                    //     shape = MaterialTheme.shapes.medium
                    // )
                    .clip(MaterialTheme.shapes.medium)
                    .hazeEffect(state = hazeState, style = hazeStyle){
                        inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                    }
            ) {
                
                Text(
                    text = timeText,
                    color = MaterialTheme.colorScheme.onTertiary,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(10.dp)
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