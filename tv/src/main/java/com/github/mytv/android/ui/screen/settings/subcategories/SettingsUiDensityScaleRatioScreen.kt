package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.text.DecimalFormatSymbols
import java.util.Locale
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
import java.text.DecimalFormat
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsUiDensityScaleRatioScreen(
    modifier: Modifier = Modifier,
    scaleRatioProvider: () -> Float = { 0f },
    onScaleRatioChanged: (Float) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentScaleRatio = scaleRatioProvider()
    val locale = Locale.getDefault()
    val formatter = remember(locale) { DecimalFormat("#.#", DecimalFormatSymbols.getInstance(locale)) }
    val scaleRatioList = remember { listOf(0f) + (5..20).map { it * 0.1f } }

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = Modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_interface)} / ${stringResource(R.string.ui_density_scale_ratio)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 6, portrait = 3)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(scaleRatioList) { scaleRatio ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onScaleRatioChanged(scaleRatio) }),
                    headlineContent = {
                        Text(
                            text = when (scaleRatio) {
                                0f -> stringResource(R.string.ui_Density_Ratio_adaptive)
                                else -> "×${formatter.format(scaleRatio)}"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (currentScaleRatio == scaleRatio) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                            )
                        }
                    },
                    selected = currentScaleRatio == scaleRatio,
                )
            }
        }
    }
}


@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUiDensityScaleRatioScreenPreview() {
    MyTvTheme {
        SettingsUiDensityScaleRatioScreen()
    }
}