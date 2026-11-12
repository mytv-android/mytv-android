package com.github.mytv.android.ui.screen.settings.subcategories

import android.util.TypedValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.settings.components.LocalSettingsItemPosition
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsSliderItem
import com.github.mytv.android.ui.screen.settings.components.SettingsSliderMark
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.settingsItemShape
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.min
import kotlin.math.roundToInt

/** 字号 100% 对应的配置值（dp，与默认值、VLC 的百分比换算一致） */
private const val SubtitleTextSizeBase = 70f

/** 字号滑块：10%~200%，每档 10% */
private val SubtitleTextSizePercents = (1..20).map { it * 10 }

/** 背景不透明度滑块：0%~100%，每档 5% */
private const val SubtitleOpacitySteps = 20

/** 离底部滑块：0%~50%（视频高度的比例），每档 1% */
private const val SubtitlePositionMaxPercent = 50

/** 文字 / 描边 / 窗口颜色的调色板（与旧版相同的 12 色，含透明） */
private val SubtitleColors = listOf(
    Color.White, Color.Yellow, Color.Cyan, Color.Green, Color.Magenta, Color.Red,
    Color.Blue, Color.LightGray, Color.Gray, Color.DarkGray, Color.Black, Color.Transparent,
).map { it.toArgb() }

/** 背景颜色：同一调色板去掉透明（透明度由不透明度滑块单独控制，透明 = 黑色 + 0%） */
private val SubtitleBackgroundColors = listOf(
    Color.Black, Color.DarkGray, Color.Gray, Color.LightGray, Color.White,
    Color.Blue, Color.Red, Color.Magenta, Color.Green, Color.Cyan, Color.Yellow,
).map { it.toArgb() }

/**
 * 字幕样式：顶部固定预览（竖屏在列表上方，横屏在列表右侧），拖动 / 选择时立即变化。
 * 分组：样式来源（系统样式、节目自带样式）、文字（大小、颜色）、背景（颜色、不透明度）、位置（离底部），
 * 高级里是描边颜色与字幕窗口颜色。每次改动都整体写回 [onSubtitleSettingsChanged]。
 *
 * 配置映射（只换显示，不换存储）：
 * - 大小：显示 textSize / 70 × 100%，滑块 10%~200% 每档 10%，写回 百分比 × 0.7；不在档位上的旧值显示实际百分比，拖动后吸附。
 * - 背景不透明度：背景色的 alpha 通道，显示 0%~100% 每档 5%。
 * - 离底部：bottomPaddingFraction 0~0.5，显示 0%~50% 每档 1%。
 */
@Composable
fun SettingsUiVideoPlayerSubtitleSettingsScreen(
    modifier: Modifier = Modifier,
    subtitleSettingsProvider: () -> VideoPlayerSubtitleStyle = { Configs.uiVideoPlayerSubtitle },
    onSubtitleSettingsChanged: (VideoPlayerSubtitleStyle) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val initial = remember { subtitleSettingsProvider() }

    val useSystemDefault = remember { mutableStateOf(initial.useSystemDefault) }
    val isApplyEmbeddedStyles = remember { mutableStateOf(initial.isApplyEmbeddedStyles) }
    val textSize = remember { mutableStateOf(initial.textSize) }
    val foregroundColor = remember { mutableStateOf(initial.style.foregroundColor) }
    val backgroundColor = remember { mutableStateOf(initial.style.backgroundColor) }
    val edgeColor = remember { mutableStateOf(initial.style.edgeColor) }
    val windowColor = remember { mutableStateOf(initial.style.windowColor) }
    val backgroundOpacity = remember { mutableStateOf(((initial.style.backgroundColor ushr 24) and 0xFF) / 255f) }
    val bottomPaddingFraction = remember { mutableStateOf(initial.bottomPaddingFraction) }
    val advanced = rememberSettingsAdvancedState("subtitle")

    fun currentSubtitleSettings(): VideoPlayerSubtitleStyle {
        // 把不透明度 (0..1) 合成进 backgroundColor 的 alpha 通道
        val bgAlpha = (backgroundOpacity.value * 255f).roundToInt().coerceIn(0, 255)
        val bgWithAlpha = (bgAlpha shl 24) or (backgroundColor.value and 0xFFFFFF)

        return VideoPlayerSubtitleStyle(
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
    }

    fun updateSubtitleSettings() {
        onSubtitleSettingsChanged(currentSubtitleSettings())
    }

    val previewStyle = currentSubtitleSettings()
    val demoText = stringResource(R.string.ui_video_player_subtitle_example)

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.ui_video_player_subtitle_settings),
        summary = stringResource(R.string.settings_subtitle_summary),
        pinnedContent = { SubtitlePreview(style = previewStyle, demoText = demoText) },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_subtitle_section_source, key = "subtitle_source") {
            item(key = "subtitle_use_system") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.ui_video_player_subtitle_use_system_style),
                    supportingContent = stringResource(R.string.ui_video_player_subtitle_use_system_style_desc),
                    trailingContent = { Switch(useSystemDefault.value, null) },
                    onSelect = {
                        useSystemDefault.value = !useSystemDefault.value
                        updateSubtitleSettings()
                    },
                )
            }

            item(key = "subtitle_embedded") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_video_player_subtitle_follow_embedded_style),
                    supportingContent = stringResource(R.string.ui_video_player_subtitle_follow_embedded_style_desc),
                    trailingContent = { Switch(isApplyEmbeddedStyles.value, null) },
                    onSelect = {
                        isApplyEmbeddedStyles.value = !isApplyEmbeddedStyles.value
                        updateSubtitleSettings()
                    },
                )
            }
        }

        settingsSection(R.string.settings_subtitle_section_text, key = "subtitle_text") {
            item(key = "subtitle_text_size") {
                val percent = textSize.value / SubtitleTextSizeBase * 100f
                val sizeIndex = ((percent - SubtitleTextSizePercents.first()) / 10f).roundToInt()
                    .coerceIn(0, SubtitleTextSizePercents.lastIndex)
                val marks = listOf(50, 100, 200).map {
                    SettingsSliderMark(
                        fraction = SubtitleTextSizePercents.indexOf(it).toFloat() / SubtitleTextSizePercents.lastIndex,
                        label = stringResource(R.string.settings_value_percent, it),
                    )
                }
                SettingsSliderItem(
                    title = stringResource(R.string.ui_video_player_subtitle_text_size),
                    index = sizeIndex,
                    count = SubtitleTextSizePercents.size,
                    onIndexChange = {
                        textSize.value = SubtitleTextSizePercents[it] * SubtitleTextSizeBase / 100f
                        updateSubtitleSettings()
                    },
                    valueLabel = stringResource(R.string.settings_value_percent, percent.roundToInt()),
                    marks = marks,
                )
            }

            item(key = "subtitle_text_color") {
                SubtitleColorItem(
                    title = stringResource(R.string.ui_video_player_subtitle_foreground_color),
                    colors = SubtitleColors,
                    isSelected = { it == foregroundColor.value },
                    onSelect = {
                        foregroundColor.value = it
                        updateSubtitleSettings()
                    },
                )
            }
        }

        settingsSection(R.string.settings_subtitle_section_background, key = "subtitle_background") {
            item(key = "subtitle_background_color") {
                SubtitleColorItem(
                    title = stringResource(R.string.ui_video_player_subtitle_background_color),
                    colors = SubtitleBackgroundColors,
                    // 背景色的 alpha 归不透明度管，这里只比 RGB
                    isSelected = { (it and 0xFFFFFF) == (backgroundColor.value and 0xFFFFFF) },
                    onSelect = {
                        backgroundColor.value = it
                        updateSubtitleSettings()
                    },
                )
            }

            item(key = "subtitle_background_opacity") {
                val opacityIndex = (backgroundOpacity.value * SubtitleOpacitySteps).roundToInt()
                    .coerceIn(0, SubtitleOpacitySteps)
                SettingsSliderItem(
                    title = stringResource(R.string.ui_video_player_subtitle_background_opacity),
                    index = opacityIndex,
                    count = SubtitleOpacitySteps + 1,
                    onIndexChange = {
                        backgroundOpacity.value = it.toFloat() / SubtitleOpacitySteps
                        updateSubtitleSettings()
                    },
                    valueLabel = stringResource(
                        R.string.settings_value_percent,
                        (backgroundOpacity.value * 100f).roundToInt(),
                    ),
                    marks = listOf(
                        SettingsSliderMark(0f, stringResource(R.string.settings_subtitle_opacity_transparent)),
                        SettingsSliderMark(1f, stringResource(R.string.settings_subtitle_opacity_opaque)),
                    ),
                )
            }
        }

        settingsSection(R.string.settings_subtitle_section_position, key = "subtitle_position") {
            item(key = "subtitle_bottom_padding") {
                val positionPercent = (bottomPaddingFraction.value * 100f).roundToInt()
                SettingsSliderItem(
                    title = stringResource(R.string.ui_video_player_subtitle_position),
                    description = stringResource(R.string.settings_subtitle_position_desc),
                    index = positionPercent.coerceIn(0, SubtitlePositionMaxPercent),
                    count = SubtitlePositionMaxPercent + 1,
                    onIndexChange = {
                        bottomPaddingFraction.value = it / 100f
                        updateSubtitleSettings()
                    },
                    valueLabel = stringResource(R.string.settings_value_percent, positionPercent),
                    marks = listOf(
                        SettingsSliderMark(0f, stringResource(R.string.settings_subtitle_position_bottom)),
                        SettingsSliderMark(1f, stringResource(R.string.settings_subtitle_position_middle)),
                    ),
                )
            }
        }

        settingsAdvancedSection(
            expanded = advanced,
            key = "subtitle",
            titleRes = R.string.settings_subtitle_advanced,
            summaryRes = R.string.settings_subtitle_advanced_summary,
        ) {
            item(key = "subtitle_edge_color") {
                SubtitleColorItem(
                    title = stringResource(R.string.ui_video_player_subtitle_edge_color),
                    colors = SubtitleColors,
                    isSelected = { it == edgeColor.value },
                    onSelect = {
                        edgeColor.value = it
                        updateSubtitleSettings()
                    },
                )
            }

            item(key = "subtitle_window_color") {
                SubtitleColorItem(
                    title = stringResource(R.string.ui_video_player_subtitle_window_color),
                    colors = SubtitleColors,
                    isSelected = { it == windowColor.value },
                    onSelect = {
                        windowColor.value = it
                        updateSubtitleSettings()
                    },
                )
            }
        }
    }
}

/**
 * 字幕预览：模拟一帧视频画面上的字幕。竖屏高 176dp，横屏 16:9；字号按「预览高度 / 全屏视频高度（屏幕短边）」缩放，
 * 与全屏播放时的比例一致；使用系统样式时交给 SubtitleView 按自身高度计算。
 */
@Composable
private fun SubtitlePreview(
    style: VideoPlayerSubtitleStyle,
    demoText: String,
) {
    val isPortrait = isPortraitLayout()
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val videoHeightDp = min(configuration.screenWidthDp, configuration.screenHeightDp).coerceAtLeast(1)
    var previewHeightPx by remember { mutableIntStateOf(0) }
    val textScale = with(density) { previewHeightPx.toDp().value } / videoHeightDp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isPortrait) Modifier.height(176.dp) else Modifier.aspectRatio(16f / 9f))
            .clip(RoundedCornerShape(20.dp))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = PreviewSceneColors,
                        center = Offset(size.width * 0.3f, size.height * 0.3f),
                        radius = size.maxDimension * 0.9f,
                    )
                )
            }
            .onSizeChanged { previewHeightPx = it.height },
    ) {
        AndroidView(
            factory = { SubtitleView(it) },
            modifier = Modifier.fillMaxSize(),
            update = { subtitleView ->
                subtitleView.setCues(listOf(Cue.Builder().setText(demoText).build()))
                if (style.useSystemDefault) {
                    subtitleView.setUserDefaultStyle()
                    subtitleView.setUserDefaultTextSize()
                } else {
                    subtitleView.setStyle(style.style)
                    if (textScale > 0f) {
                        subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, style.textSize * textScale)
                    }
                    subtitleView.setBottomPaddingFraction(style.bottomPaddingFraction)
                }
                subtitleView.setApplyEmbeddedStyles(style.isApplyEmbeddedStyles)
                subtitleView.setApplyEmbeddedFontSizes(style.isApplyEmbeddedStyles)
            },
        )

        Text(
            text = stringResource(R.string.settings_subtitle_preview),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 10.dp),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.8f),
        )
    }
}

/** 预览底图：模拟视频画面的暗色渐变（与设计稿一致；代表视频内容，不随主题变化） */
private val PreviewSceneColors = listOf(Color(0xFF6B8AA1), Color(0xFF2B3F52), Color(0xFF121A24))

/**
 * 颜色行：标题 + 一排圆形色块（每个色块单独聚焦，左右键在色块间移动），一行一个属性。
 * 行本身不聚焦，形状与配色同其他设置行（分组圆角；竖屏 card、电视 pageCard）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleColorItem(
    title: String,
    colors: List<Int>,
    isSelected: (Int) -> Boolean,
    onSelect: (Int) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    val shape = settingsItemShape(LocalSettingsItemPosition.current)
        ?: if (isPortrait) RoundedCornerShape(4.dp) else dynamicCinema.shapes.item
    val rowColor = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(rowColor)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            colors.forEach { color ->
                SubtitleColorSwatch(
                    color = color,
                    selected = isSelected(color),
                    gapColor = rowColor,
                    onSelect = { onSelect(color) },
                )
            }
        }
    }
}

/**
 * 圆形色块（36dp，触控区 48dp）。已选：2dp 间隙 + 2dp 主题色外环，中间打勾（按色块亮度取黑 / 白）；
 * 透明色块画描边与斜线。电视聚焦：48dp 反色焦点圆垫在后面，已选外环改用焦点强调色（聚焦盖过已选）。
 */
@Composable
private fun SubtitleColorSwatch(
    color: Int,
    selected: Boolean,
    gapColor: Color,
    onSelect: () -> Unit,
) {
    val focus = LocalDynamicCinemaTokens.current.focus
    val colorScheme = MaterialTheme.colorScheme
    var isFocused by remember { mutableStateOf(false) }
    val swatch = Color(color)
    val isTransparent = swatch.alpha == 0f
    val outline = colorScheme.onSurface.copy(alpha = 0.24f)
    val ringColor = if (isFocused) focus.accent else colorScheme.primary
    val checkTint = when {
        isTransparent -> colorScheme.onSurface
        swatch.luminance() > 0.5f -> Color.Black
        else -> Color.White
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(onSelect = onSelect)
            .background(if (isFocused) focus.container else Color.Transparent, CircleShape)
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .border(2.dp, ringColor, CircleShape),
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .border(2.dp, if (isFocused) focus.container else gapColor, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(1.dp, outline, CircleShape)
                .drawBehind {
                    if (isTransparent) {
                        // 透明：一道斜线
                        drawLine(
                            color = outline,
                            start = Offset(size.width * 0.2f, size.height * 0.8f),
                            end = Offset(size.width * 0.8f, size.height * 0.2f),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    painter = painterResource(Filled.CheckRes),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = checkTint,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUiVideoPlayerSubtitleSettingsScreenPreview() {
    MyTvTheme {
        SettingsUiVideoPlayerSubtitleSettingsScreen()
    }
}
