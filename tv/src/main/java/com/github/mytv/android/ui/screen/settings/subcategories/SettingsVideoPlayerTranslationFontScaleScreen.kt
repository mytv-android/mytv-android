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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.DecimalFormat
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsVideoPlayerTranslationFontScaleScreen(
    modifier: Modifier = Modifier,
    scaleRatioProvider: () -> Float = { 1f },
    onScaleRatioChanged: (Float) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentScaleRatio = scaleRatioProvider()
    // 与网页面板一致：0.5 ~ 2.0
    val scaleRatioList = (5..20).map { it * 0.1f }

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = Modifier.padding(top = 10.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_player)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_font_scale)}"
            )
        },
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
                            text = "×${DecimalFormat("#.#").format(scaleRatio)}",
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
private fun SettingsVideoPlayerTranslationFontScaleScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerTranslationFontScaleScreen()
    }
}
