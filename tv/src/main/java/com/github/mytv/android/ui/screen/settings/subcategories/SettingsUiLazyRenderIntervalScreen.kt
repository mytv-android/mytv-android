package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsUiLazyRenderIntervalScreen(
    modifier: Modifier = Modifier,
    intervalProvider: () -> Long = { -1L },
    onIntervalChanged: (Long) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val current = intervalProvider()
    // -1=不等待（关闭节流）；其余为每批放行的间隔毫秒。
    val intervalList = listOf(-1L, 50L, 100L, 200L, 300L, 500L, 1000L, 2000L)

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_interface)} / ${stringResource(R.string.ui_lazy_render_interval)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = Modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 4, portrait = 2)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(intervalList) { interval ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onIntervalChanged(interval) }),
                    headlineContent = {
                        Text(
                            intervalLabel(interval),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (current == interval) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = current == interval,
                )
            }
        }
    }
}

private fun intervalLabel(ms: Long): String =
    if (ms < 0) "关闭" else "${ms}ms"

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUiLazyRenderIntervalScreenPreview() {
    MyTvTheme {
        SettingsUiLazyRenderIntervalScreen()
    }
}
