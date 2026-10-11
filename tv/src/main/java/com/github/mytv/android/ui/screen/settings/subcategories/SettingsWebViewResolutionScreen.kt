package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
fun SettingsWebViewResolutionScreen(
    modifier: Modifier = Modifier,
    resolutionProvider: () -> Int = { 0 },
    onResolutionChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val resolutionList = listOf(0, 1, 2, 3)

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_webview_player)} / " +
                    stringResource(R.string.ui_webview_resolution)
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(resolutionList) { resolution ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onResolutionChanged(resolution) },
                    ),
                    headlineContent = {
                        Text(
                            when (resolution) {
                                1 -> stringResource(R.string.ui_webview_resolution_full)
                                2 -> stringResource(R.string.ui_webview_resolution_p75)
                                3 -> stringResource(R.string.ui_webview_resolution_p50)
                                else -> stringResource(R.string.ui_webview_resolution_auto)
                            }
                        )
                    },
                    trailingContent = {
                        if (resolutionProvider() == resolution) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = resolutionProvider() == resolution,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsWebViewResolutionScreenPreview() {
    MyTvTheme {
        SettingsWebViewResolutionScreen()
    }
}
