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
fun SettingsVideoPlayerConfigScreen(
    modifier: Modifier = Modifier,
    configProvider: () -> Int = { 0 },
    onConfigChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val list = listOf(0, 1, 2)
    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_player_config)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(list) { config ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onConfigChanged(config) },
                    ),
                    headlineContent = { 
                        Text(
                            when (config) {
                                0 -> stringResource(R.string.ui_player_view_player_config_none)
                                1 -> stringResource(R.string.ui_player_view_player_config_host)
                                else -> stringResource(R.string.ui_player_view_player_config_url)
                            },
                        )
                    },
                    supportingContent = {
                        Text(
                            when (config) {
                                0 -> stringResource(R.string.ui_player_view_player_config_none_desc)
                                1 -> stringResource(R.string.ui_player_view_player_config_host_desc)
                                else -> stringResource(R.string.ui_player_view_player_config_url_desc)
                            },
                        )
                    },
                    trailingContent = {
                        if (configProvider() == config) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = configProvider() == config,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerCoreScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerCoreScreen()
    }
}