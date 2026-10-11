package com.github.mytv.android.ui.screen.multiview.components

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
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.R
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
                    // 当前要移动的格子 = 已选色；聚焦时照常反色（不再靠方案 A 下透明的 focus.border）
                    color = dynamicCinema.state.selected,
                    contentColor = dynamicCinema.state.onSelected,
                    shape = dynamicCinema.shapes.item,
                    focusedScale = dynamicCinema.focus.scale,
                ) {
                    Text(
                        stringResource(R.string.ui_multiview_action_move_screen) + "${index + 1}",
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    onSelect = { onMoveTo(index) },
                    color = dynamicCinema.surfaces.content,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = dynamicCinema.shapes.item,
                    focusedShadowElevation = 8.dp,
                    focusedScale = dynamicCinema.focus.scale,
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