package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.material.Slider
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerPositionCtrl(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    seekToPositionProvider: () -> Long? = { null },
    seekForward: (Long) -> Unit = {},
    seekNext: (Long) -> Unit = {},
    seekTo: (Long) -> Unit = {},
) {

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoPlayerControllerBtn(
            modifier = Modifier.size(46.dp),
            shape = MaterialShapes.Cookie9Sided.toShape(),
            focusedShape = MaterialShapes.Cookie12Sided.toShape(),
            pressedShape = MaterialShapes.Clover4Leaf.toShape(),
            imageVector = Icons.Default.KeyboardDoubleArrowLeft,
            onSelect = { seekForward(1000L * 60) },
        )
        VideoPlayerControllerBtn(
            modifier = Modifier.size(40.dp),
            shape = MaterialShapes.Cookie6Sided.toShape(),
            focusedShape = MaterialShapes.Cookie12Sided.toShape(),
            pressedShape = MaterialShapes.Clover4Leaf.toShape(),
            imageVector = Icons.Default.ChevronLeft,
            onSelect = { seekForward(1000L * 10) },
        )

        VideoPlayerControllerBtn(
            modifier = Modifier.size(40.dp),
            shape = MaterialShapes.Cookie6Sided.toShape(),
            focusedShape = MaterialShapes.Cookie12Sided.toShape(),
            pressedShape = MaterialShapes.Clover4Leaf.toShape(),
            imageVector = Icons.Default.ChevronRight,
            onSelect = { seekNext(1000L * 10) },
        )
        VideoPlayerControllerBtn(
            modifier = Modifier.size(46.dp),
            shape = MaterialShapes.Cookie9Sided.toShape(),
            focusedShape = MaterialShapes.Cookie12Sided.toShape(),
            pressedShape = MaterialShapes.Clover4Leaf.toShape(),
            imageVector = Icons.Default.KeyboardDoubleArrowRight,
            onSelect = { seekNext(1000L * 60) },
        )

        VideoPlayerControllerPositionProgress(
            modifier = Modifier.padding(start = 10.dp),
            currentPositionProvider = { seekToPositionProvider() ?: currentPositionProvider() },
            durationProvider = durationProvider,
            onProcessUpdate = { progress -> seekTo(progress.toLong()) },
        )
    }
}

@Composable
private fun VideoPlayerControllerPositionProgress(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    onProcessUpdate: (Float) -> Unit = {},
) {
    val currentPosition = currentPositionProvider()
    val duration = durationProvider()
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = timeFormat.format(duration.first),
        )

        Slider(
            first = duration.first * 1f,
            current = currentPosition * 1f,
            last = duration.second * 1f,
            modifier = Modifier
                .weight(1f)
                .height(6.dp),
            onProcessUpdate = onProcessUpdate,
        )

        Text(
            text = "${timeFormat.format(currentPosition)} / ${timeFormat.format(duration.second)}",
        )
    }
}