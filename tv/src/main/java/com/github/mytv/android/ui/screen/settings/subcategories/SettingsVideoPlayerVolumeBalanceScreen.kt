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
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsVideoPlayerVolumeBalanceScreen(
    modifier: Modifier = Modifier,
    levelProvider: () -> Configs.AudioBalanceLevel = { Configs.AudioBalanceLevel.Off },
    onLevelChanged: (Configs.AudioBalanceLevel) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val levels = Configs.AudioBalanceLevel.entries

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_player)} / " +
                    stringResource(R.string.ui_player_view_volume_normalization),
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
            items(levels) { level ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onLevelChanged(level) }),
                    headlineContent = {
                        Text(level.title())
                    },
                    supportingContent = {
                        Text(level.description())
                    },
                    trailingContent = {
                        if (levelProvider() == level) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = levelProvider() == level,
                )
            }
        }
    }
}

@Composable
private fun Configs.AudioBalanceLevel.title(): String {
    return when (this) {
        Configs.AudioBalanceLevel.Off -> stringResource(R.string.ui_player_view_volume_balance_level_off)
        Configs.AudioBalanceLevel.Low -> stringResource(R.string.ui_player_view_volume_balance_level_low)
        Configs.AudioBalanceLevel.Medium -> stringResource(R.string.ui_player_view_volume_balance_level_medium)
        Configs.AudioBalanceLevel.High -> stringResource(R.string.ui_player_view_volume_balance_level_high)
    }
}

@Composable
private fun Configs.AudioBalanceLevel.description(): String {
    return when (this) {
        Configs.AudioBalanceLevel.Off -> stringResource(R.string.ui_player_view_volume_balance_level_off_desc)
        Configs.AudioBalanceLevel.Low -> stringResource(R.string.ui_player_view_volume_balance_level_low_desc)
        Configs.AudioBalanceLevel.Medium -> stringResource(R.string.ui_player_view_volume_balance_level_medium_desc)
        Configs.AudioBalanceLevel.High -> stringResource(R.string.ui_player_view_volume_balance_level_high_desc)
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerVolumeBalanceScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerVolumeBalanceScreen()
    }
}