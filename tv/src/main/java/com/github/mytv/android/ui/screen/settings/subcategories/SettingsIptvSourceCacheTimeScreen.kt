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
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsIptvSourceCacheTimeScreen(
    modifier: Modifier = Modifier,
    cacheTimeProvider: () -> Long = { 0 },
    onCacheTimeChanged: (Long) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentCacheTime = cacheTimeProvider()
    val cacheTimeList =
        (0..<24).map { it * 1000L * 60 * 60 }.plus((1..15).map { it * 1000L * 60 * 60 * 24 })
            .plus(listOf(Long.MAX_VALUE))

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_source)} / ${stringResource(R.string.ui_subscription_source_cache_time)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 6, portrait = 3)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cacheTimeList) { cacheTime ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onCacheTimeChanged(cacheTime) }),
                    headlineContent = {
                        Text(
                            text = when (cacheTime) {
                                0L -> stringResource(R.string.ui_subscription_source_cache_time_none)
                                Long.MAX_VALUE -> stringResource(R.string.ui_subscription_source_cache_time_forever)
                                else -> cacheTime.humanizeMs()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (currentCacheTime == cacheTime) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentCacheTime == cacheTime,
                )
            }
        }
    }
}


@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsIptvSourceCacheTimeScreenPreview() {
    MyTvTheme {
        SettingsIptvSourceCacheTimeScreen()
    }
}