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
fun SettingsVideoPlayerFrameRateFallbackScreen(
    modifier: Modifier = Modifier,
    fallbackProvider: () -> Configs.VideoPlayerFrameRateFallback = {
        Configs.VideoPlayerFrameRateFallback.SYSTEM_DEFAULT
    },
    onFallbackChanged: (Configs.VideoPlayerFrameRateFallback) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentFallback = fallbackProvider()
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_frame_rate_fallback)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.VideoPlayerFrameRateFallback.entries) { fallback ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onFallbackChanged(fallback) },
                    ),
                    selected = fallback == currentFallback,
                    headlineContent = { Text(stringResource(fallback.labelResId)) },
                    supportingContent = { Text(fallback.description()) },
                    trailingContent = {
                        if (currentFallback == fallback) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun Configs.VideoPlayerFrameRateFallback.description(): String {
    return when (this) {
        Configs.VideoPlayerFrameRateFallback.SYSTEM_DEFAULT ->
            stringResource(R.string.ui_player_view_frame_rate_fallback_system_desc)
        Configs.VideoPlayerFrameRateFallback.HZ_50 ->
            stringResource(R.string.ui_player_view_frame_rate_fallback_50_desc)
        Configs.VideoPlayerFrameRateFallback.HZ_59_94 ->
            stringResource(R.string.ui_player_view_frame_rate_fallback_59_94_desc)
        Configs.VideoPlayerFrameRateFallback.HZ_60 ->
            stringResource(R.string.ui_player_view_frame_rate_fallback_60_desc)
    }
}

@Preview
@Composable
private fun SettingsVideoPlayerFrameRateFallbackScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerFrameRateFallbackScreen()
    }
}
