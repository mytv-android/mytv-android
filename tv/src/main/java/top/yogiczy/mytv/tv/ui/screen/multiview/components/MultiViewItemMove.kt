package top.yogiczy.mytv.tv.ui.screen.multiview.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun MultiViewItemMove(
    modifier: Modifier = Modifier,
    onDismissRequest: () -> Unit = {},
    viewCountProvider: () -> Int = { 0 },
    viewIndexProvider: () -> Int = { 0 },
    zoomInIndexProvider: () -> Int? = { null },
    onMoveTo: (Int) -> Unit = {},
) {
    val viewIndex = viewIndexProvider()
    val viewCount = viewCountProvider()
    val zoomInIndex = zoomInIndexProvider()

    val dynamicCinema = LocalDynamicCinemaTokens.current

    Drawer(
        modifier = modifier.width(8.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            Text(
                stringResource(R.string.ui_multiview_action_move_screen) + "${viewIndex + 1}",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
    ) {
        MultiViewLayout(
            modifier = Modifier
                .aspectRatio(16 / 9f)
                .fillMaxSize(),
            count = viewCount,
            zoomInIndex = zoomInIndex,
        ) { index ->
            if (index == viewIndex) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusOnLaunched(),
                    isFocusable = true,
                    color = dynamicCinema.surfaces.contentHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(2.dp, dynamicCinema.focus.border),
                    shape = dynamicCinema.shapes.utility,
                ) {
                    Text(
                        stringResource(R.string.ui_multiview_action_move_screen) + "${index + 1}",
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .handleKeyEvents(onSelect = { onMoveTo(index) }),
                    onClick = { onMoveTo(index) },
                    color = dynamicCinema.surfaces.content,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = dynamicCinema.shapes.utility,
                    focusedShadowElevation = 8.dp,
                ) {
                    Text(
                        stringResource(R.string.ui_multiview_action_move_to_screen) + "${index + 1}",
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun MultiViewItemMovePreview() {
    MyTvTheme {
        AppScreen {
            MultiViewItemMove(
                viewCountProvider = { 9 },
                viewIndexProvider = { 1 },
                zoomInIndexProvider = { 0 },
            )
        }
    }
}