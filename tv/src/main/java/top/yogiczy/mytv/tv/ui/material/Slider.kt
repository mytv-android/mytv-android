package top.yogiczy.mytv.tv.ui.material


import androidx.compose.runtime.Composable

import androidx.compose.ui.Modifier
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Slider(
    first: Float,
    current: Float,
    last: Float,
    modifier: Modifier = Modifier,
    onProcessUpdate: (Float) -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = SliderDefaults.colors(
        activeTrackColor = dynamicCinema.focus.container,
        thumbColor = dynamicCinema.focus.content,
    )
    Slider(
        value = current,
        onValueChange = { onProcessUpdate(it) },
        valueRange = first..last,
        modifier = modifier,
        colors = colors,
    )
}
