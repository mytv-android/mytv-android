package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.adaptiveColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.DecimalFormat

/**
 * 译文样式：字号（相对原文的缩放）与颜色放在一起设置。
 * 颜色 0（调色板里的「透明」）表示不设 span，跟随字幕前景色。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsVideoPlayerTranslationStyleScreen(
    modifier: Modifier = Modifier,
    scaleRatioProvider: () -> Float = { 1f },
    onScaleRatioChanged: (Float) -> Unit = {},
    colorProvider: () -> Int = { 0 },
    onColorChanged: (Int) -> Unit = {},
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
                    "${stringResource(R.string.settings_category_enhance)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_style)}"
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_player_view_asr_translation_font_scale),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.ui_player_view_asr_translation_font_scale_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        scaleRatioList.forEach { scaleRatio ->
                            ListItem(
                                modifier = Modifier
                                    .handleKeyEvents(onSelect = { onScaleRatioChanged(scaleRatio) })
                                    .width(70.dp)
                                    .height(45.dp),
                                headlineContent = {
                                    Text(
                                        text = "×${DecimalFormat("#.#").format(scaleRatio)}",
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.size(39.dp),
                                    )
                                },
                                trailingContent = {
                                    if (currentScaleRatio == scaleRatio) {
                                        Icon(
                                            Filled.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(29.dp),
                                        )
                                    }
                                },
                                selected = currentScaleRatio == scaleRatio,
                            )
                        }
                    }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.ui_player_view_asr_translation_color),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.ui_player_view_asr_translation_color_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 12 色调色板；「透明」toArgb() == 0，即跟随字幕前景色
                    ColorPicker(
                        modifier = Modifier.fillMaxWidth(),
                        selectedColor = colorProvider(),
                        onColorSelected = onColorChanged,
                    )
                }
            }
        }
    }
}

/** 译文颜色调色板（原在字幕样式页，字幕样式页改用圆形色块后只剩这里使用） */
@Composable
private fun ColorPicker(
    modifier: Modifier = Modifier,
    selectedColor: Int,
    onColorSelected: (Int) -> Unit
) {
    // 简单的颜色选择器实现
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp) // Set a fixed height to avoid infinite constraints
    ) {
        LazyVerticalGrid(
            modifier = modifier.fillMaxWidth(),
            columns = GridCells.Fixed(adaptiveColumns(landscape = 12, portrait = 6)),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items( listOf(Color.Red, Color.Magenta, Color.Green, Color.Blue, Color.Cyan, Color.Yellow, 
                Color.Black, Color.DarkGray, Color.Gray, Color.LightGray, Color.White, Color.Transparent)) { color ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onColorSelected(color.toArgb()) })
                        .width(45.dp) 
                        .height(45.dp)
                        .border(2.dp, Color.DarkGray), 

                    headlineContent = {
                        if (selectedColor == color.toArgb()) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(35.dp)
                            )
                        }
                    },
                    trailingContent = {},
                    color = color,
                    focusedContainerColor = color,
                    selectedContainerColor = color,
                    selected = selectedColor == color.toArgb(),
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerTranslationStyleScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerTranslationStyleScreen()
    }
}
