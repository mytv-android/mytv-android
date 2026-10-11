package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsUiTimeShowModeScreen(
    modifier: Modifier = Modifier,
    timeShowModeProvider: () -> Configs.UiTimeShowMode = { Configs.UiTimeShowMode.HIDDEN },
    onTimeShowModeChanged: (Configs.UiTimeShowMode) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentTimeShowMode = timeShowModeProvider()
    val timeShowRangeSeconds = Constants.UI_TIME_SCREEN_SHOW_DURATION / 1000
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 1.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_interface)} / ${stringResource(R.string.ui_time_show_mode)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = Modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 4, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.UiTimeShowMode.entries) { mode ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onTimeShowModeChanged(mode) }),
                    headlineContent = {
                        Text(
                            when (mode) {
                                Configs.UiTimeShowMode.HIDDEN -> stringResource(R.string.ui_time_shows_hidden)
                                Configs.UiTimeShowMode.ALWAYS -> stringResource(R.string.ui_time_shows_always)
                                Configs.UiTimeShowMode.EVERY_HOUR -> stringResource(R.string.ui_time_shows_every_hour)
                                Configs.UiTimeShowMode.HALF_HOUR -> stringResource(R.string.ui_time_shows_half_hour)
                            }
                        )
                    },
                    supportingContent = {
                        Text(
                            when (mode) {
                                Configs.UiTimeShowMode.HIDDEN -> stringResource(R.string.ui_time_show_hidden)
                                Configs.UiTimeShowMode.ALWAYS -> stringResource(R.string.ui_time_show_always)
                                Configs.UiTimeShowMode.EVERY_HOUR -> stringResource(
                                    R.string.ui_time_show_every_hour,
                                    timeShowRangeSeconds
                                )
                                Configs.UiTimeShowMode.HALF_HOUR -> stringResource(
                                    R.string.ui_time_show_half_hour,
                                    timeShowRangeSeconds
                                )
                            }
                        )
                    },
                    trailingContent = {
                        if (currentTimeShowMode == mode) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentTimeShowMode == mode,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUiTimeShowModeScreenPreview() {
    MyTvTheme {
        SettingsUiTimeShowModeScreen()
    }
}