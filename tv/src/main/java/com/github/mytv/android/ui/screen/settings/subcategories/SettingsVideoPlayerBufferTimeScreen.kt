package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.core.util.utils.humanizeBufferNum
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsVideoPlayerBufferTimeScreen(
    modifier: Modifier = Modifier,
    bufferTimeProvider: () -> Long = { 0 },
    onBufferTimeChanged: (Long) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentTimeout = bufferTimeProvider()
    val timeoutList = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 20, 25, 30, 45, 60).map { it.toLong() * 1000 }

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_buffer_time)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = Modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 5, portrait = 3)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(timeoutList) { delay ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onBufferTimeChanged(delay) }),
                    headlineContent = {
                        Text(
                            delay.humanizeBufferNum(),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (currentTimeout == delay) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentTimeout == delay,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerBufferTimeScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerBufferTimeScreen()
    }
}