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
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsEpgRefreshTimeThresholdScreen(
    modifier: Modifier = Modifier,
    timeThresholdProvider: () -> Int = { 0 },
    onTimeThresholdChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentTimeThreshold = timeThresholdProvider()
    // 网页面板可设任意整点，这里与之对齐：启动时加载 + 0:00 ~ 23:00
    val timeThresholdList = (-1..<24).toList()
    val epgLoadedOnStartupOptions = stringResource(R.string.epg_loaded_on_Startup)
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_epg)} / ${stringResource(R.string.ui_epg_refresh_time_threshold)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 6, portrait = 3)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(timeThresholdList) { timeThreshold ->
                val epgRefreshTimeThresholdText = if (timeThreshold < 0) {
                    epgLoadedOnStartupOptions
                } else {
                    "${timeThreshold}:00"
                }
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onTimeThresholdChanged(timeThreshold) }),
                    headlineContent = {
                        Text(
                            text = epgRefreshTimeThresholdText,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (currentTimeThreshold == timeThreshold) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentTimeThreshold == timeThreshold,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsEpgRefreshTimeThresholdScreenPreview() {
    MyTvTheme {
        SettingsEpgRefreshTimeThresholdScreen()
    }
}