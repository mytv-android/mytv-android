package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import android.util.TypedValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.Slider
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Switch
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.common.text.Cue
import androidx.compose.ui.graphics.Color
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.theme.SAFE_AREA_HORIZONTAL_PADDING
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.foundation.lazy.LazyColumn

import java.text.DecimalFormat
import kotlin.math.roundToInt
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsUiVideoPlayerSubtitleSettingsScreen(
    modifier: Modifier = Modifier,
    subtitleSettingsProvider: () -> VideoPlayerSubtitleStyle = { Configs.uiVideoPlayerSubtitle },
    onSubtitleSettingsChanged: (VideoPlayerSubtitleStyle) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var currentSubtitleSettings = subtitleSettingsProvider()

    val childPadding = rememberChildPadding()

    val useSystemDefault = remember { mutableStateOf(currentSubtitleSettings.useSystemDefault) }
    val isApplyEmbeddedStyles = remember { mutableStateOf(currentSubtitleSettings.isApplyEmbeddedStyles) }
    val textSize = remember { mutableStateOf(currentSubtitleSettings.textSize) }
    val foregroundColor = remember { mutableStateOf(currentSubtitleSettings.style.foregroundColor) }
    val backgroundColor = remember { mutableStateOf(currentSubtitleSettings.style.backgroundColor) }
    val edgeColor = remember { mutableStateOf(currentSubtitleSettings.style.edgeColor) }
    val windowColor = remember { mutableStateOf(currentSubtitleSettings.style.windowColor) }
    val backgroundOpacity = remember { mutableStateOf(((currentSubtitleSettings.style.backgroundColor ushr 24) and 0xFF) / 255f) }
    val bottomPaddingFraction = remember { mutableStateOf(currentSubtitleSettings.bottomPaddingFraction) }
    val demoText = stringResource(R.string.ui_video_player_subtitle_example)

    fun updateSubtitleSettings() {
        // 把 opacity slider (0..1) 合成进 backgroundColor 的 alpha 通道
        val bgAlpha = (backgroundOpacity.value * 255f).roundToInt().coerceIn(0, 255)
        val bgWithAlpha = (bgAlpha shl 24) or (backgroundColor.value and 0xFFFFFF)

        currentSubtitleSettings = VideoPlayerSubtitleStyle(
            useSystemDefault = useSystemDefault.value,
            isApplyEmbeddedStyles = isApplyEmbeddedStyles.value,
            textSize = textSize.value,
            bottomPaddingFraction = bottomPaddingFraction.value,
            style = CaptionStyleCompat(
                foregroundColor.value,
                bgWithAlpha,
                windowColor.value,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                edgeColor.value,
                null
            )
        )
        onSubtitleSettingsChanged(currentSubtitleSettings)
    }

    AppScreen(
        modifier = Modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_interface)} / ${stringResource(R.string.ui_video_player_subtitle_settings)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
        ) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = modifier.fillMaxWidth()
                    .padding(SAFE_AREA_HORIZONTAL_PADDING.dp)
            ) {
                item{
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_video_player_subtitle_use_system_style),
                        supportingContent = stringResource(R.string.ui_video_player_subtitle_use_system_style_desc),
                        trailingContent = {
                            Switch(useSystemDefault.value, null)
                        },
                        index = 1,
                        onSelect = {
                            useSystemDefault.value = !useSystemDefault.value
                            updateSubtitleSettings()
                        },
                    )
                }
                item {
                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = stringResource(R.string.ui_video_player_subtitle_follow_embedded_style),
                        supportingContent = stringResource(R.string.ui_video_player_subtitle_follow_embedded_style_desc),
                        trailingContent = {
                            Switch(isApplyEmbeddedStyles.value, null)
                        },
                        index = -1,
                        onSelect = {
                            isApplyEmbeddedStyles.value = !isApplyEmbeddedStyles.value
                            updateSubtitleSettings()
                        },
                    )
                }
                item {
                    ColorPickerSection(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_foreground_color),
                        selectedColor = foregroundColor.value,
                        onColorSelected = { color ->
                            foregroundColor.value = color
                            updateSubtitleSettings()
                        }
                    )
                }
                item {
                    ColorPickerSection(
                        modifier = modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_background_color),
                        selectedColor = backgroundColor.value,
                        onColorSelected = { color ->
                            backgroundColor.value = color
                            updateSubtitleSettings()
                        }
                    )
                }
                item {
                    ColorPickerSection(
                        modifier = modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_edge_color),
                        selectedColor = edgeColor.value,
                        onColorSelected = { color ->
                            edgeColor.value = color
                            updateSubtitleSettings()
                        }
                    )
                }
                item {
                    ColorPickerSection(
                        modifier = modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_window_color),
                        selectedColor = windowColor.value,
                        onColorSelected = { color ->
                            windowColor.value = color
                            updateSubtitleSettings()
                        }
                    )
                }
                item {
                    SizePickerSection(
                        modifier = modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_text_size),
                        selectedSize = textSize.value,
                        onSizeSelected = { size ->
                            textSize.value = size
                            updateSubtitleSettings()
                        }
                    )
                }
                item {
                    SliderSection(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_background_opacity),
                        value = backgroundOpacity.value,
                        valueRange = 0f..1f,
                        onValueChange = {
                            backgroundOpacity.value = it
                            updateSubtitleSettings()
                        },
                    )
                }
                item {
                    SliderSection(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.ui_video_player_subtitle_position),
                        value = bottomPaddingFraction.value,
                        valueRange = 0f..0.5f,
                        onValueChange = {
                            bottomPaddingFraction.value = it
                            updateSubtitleSettings()
                        },
                    )
                }
            }
            AndroidView(
                factory = { SubtitleView(it) },
                update = { subtitleView ->
                    val exampleCue = Cue.Builder()
                        .setText(demoText) // 设置字幕内容
                        .build()
                    subtitleView.setCues(listOf(exampleCue))
                    if (useSystemDefault.value) {
                        subtitleView.setUserDefaultStyle()
                        subtitleView.setUserDefaultTextSize()
                    } else {
                        subtitleView.setStyle(currentSubtitleSettings.style)
                        subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, textSize.value)
                        subtitleView.setBottomPaddingFraction(bottomPaddingFraction.value)
                    }
                    if (isApplyEmbeddedStyles.value) {
                        subtitleView.setApplyEmbeddedStyles(true)
                        subtitleView.setApplyEmbeddedFontSizes(true)
                    } else {
                        subtitleView.setApplyEmbeddedStyles(false)
                        subtitleView.setApplyEmbeddedFontSizes(false)
                    }
                }
            )
        }
    }
}

@Composable
fun ColorPickerSection(
    modifier: Modifier = Modifier,
    title: String,
    selectedColor: Int,
    onColorSelected: (Int) -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        ColorPicker(
            modifier = modifier,
            selectedColor = selectedColor,
            onColorSelected = onColorSelected
        )
    }
}

@Composable
fun SizePickerSection(
    modifier: Modifier = Modifier,
    title: String,
    selectedSize: Float,
    onSizeSelected: (Float) -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        SizePicker(
            modifier = modifier,
            selectedSize = selectedSize,
            onSizeSelected = onSizeSelected
        )
    }
}

@Composable
fun ColorPicker(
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

@Composable
fun SizePicker(
    modifier: Modifier = Modifier,
    selectedSize: Float,
    onSizeSelected: (Float) -> Unit
) {
    // 简单的大小选择器实现
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp) // Set a fixed height to avoid infinite constraints
    ) {
        LazyVerticalGrid(
            modifier = modifier.fillMaxWidth(),
            columns = GridCells.Fixed(adaptiveColumns(landscape = 6, portrait = 3)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items((1..18).map { it * 10f }){ size ->
                ListItem(
                    modifier = Modifier
                        .handleKeyEvents(onSelect = { onSizeSelected(size) })
                        .width(70.dp) // 设置宽度
                        .height(45.dp), // 设置高度

                    headlineContent = {
                        Text(
                            text = String.format("%.0f", size),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.size(39.dp)
                        )
                    },
                    trailingContent = {
                        if (selectedSize == size) {
                            Icon(
                                Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(29.dp)
                            )
                        }
                    },
                    selected = selectedSize == size,
                )
            }
        }
    }
}

@Composable
fun SliderSection(
    modifier: Modifier = Modifier,
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChange: (Float) -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            "$title: ${(value * 100).roundToInt()}%",
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            first = valueRange.start,
            current = value,
            last = valueRange.endInclusive,
            modifier = Modifier.fillMaxWidth(),
            onProcessUpdate = onValueChange,
        )
    }
}
