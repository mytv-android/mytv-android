package com.github.mytv.android.ui.screensold.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.view.KeyEvent
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.designsystem.Icon.Filled

/**
 * 视频浮层（右侧选择面板、节目单、播放控制）里一个可聚焦元素的配色。
 * 横屏：浮层渐变跟随主题——静止透明 + videoOverlay 文字，聚焦 = 浮层焦点胶囊，已选 / 直播 = videoOverlay.accent。
 * 竖屏：同一面板画成底部弹层，改用页面配色——聚焦 focus.*，已选 primary，静止文字跟随弹层内容色。
 */
@Immutable
data class OverlayItemColors(
    /** 焦点胶囊底色；不聚焦时透明 */
    val container: Color,
    /** 方案 B 的焦点描边；方案 A 与不聚焦时为 null */
    val border: BorderStroke?,
    /** 主文字 */
    val content: Color,
    /** 次要文字（主文字 74%） */
    val variant: Color,
    /** 已选 / 直播 / 进度 */
    val accent: Color,
)

@Composable
fun overlayItemColors(isFocused: Boolean): OverlayItemColors {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val inOverlay = !isPortraitLayout()
    val focus = if (inOverlay) dynamicCinema.videoOverlay.focus else dynamicCinema.focus
    val content = when {
        isFocused -> focus.content
        inOverlay -> dynamicCinema.videoOverlay.content
        else -> LocalContentColor.current
    }
    return OverlayItemColors(
        container = if (isFocused) focus.container else Color.Transparent,
        border = if (isFocused) focus.borderStroke else null,
        content = content,
        variant = content.copy(alpha = 0.74f),
        accent = when {
            isFocused -> focus.accent
            inOverlay -> dynamicCinema.videoOverlay.accent
            else -> MaterialTheme.colorScheme.primary
        },
    )
}

/** 焦点胶囊：只在聚焦时有底色（方案 B 再加描边），不缩放、不变形 */
fun Modifier.overlayItemBackground(colors: OverlayItemColors, shape: Shape): Modifier {
    val border = colors.border
    return background(colors.container, shape)
        .then(if (border != null) Modifier.border(border, shape) else Modifier)
}

/**
 * 视频浮层面板里的单选 / 列表行：行不画框，焦点 = 焦点胶囊；已选 = 主题色加粗标题 + 尾部 check_circle，不填色块。
 * 类型写成标题后的次要色小字（[headlineMeta]），不用小标签。左右 16dp 内边距，与 Drawer 标题同一左缘。
 * 按键沿用调用方 modifier 里的 handleKeyEvents。
 */
@Composable
fun OverlayListItem(
    selected: Boolean,
    headline: String,
    modifier: Modifier = Modifier,
    headlineMeta: String? = null,
    supporting: String? = null,
    supportingMaxLines: Int = Int.MAX_VALUE,
    supportingColor: Color = Color.Unspecified,
    extraSupporting: String? = null,
    leadingIcon: ImageVector? = null,
    trailingText: String? = null,
    trailingColor: Color = Color.Unspecified,
    trailingContent: (@Composable () -> Unit)? = null,
    disabled: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val colors = overlayItemColors(isFocused)
    val shape = LocalDynamicCinemaTokens.current.shapes.pill
    val typography = MaterialTheme.typography
    val headlineColor = (if (selected) colors.accent else colors.content).let { color ->
        if (disabled) color.copy(alpha = 0.38f) else color
    }
    val variantColor = colors.variant.let { color ->
        if (disabled) color.copy(alpha = 0.38f) else color
    }
    val supportingTextColor = if (disabled) {
        colors.content.copy(alpha = 0.38f)
    } else {
        supportingColor.takeOrElse { colors.variant }
    }
    val trailingTextColor = if (disabled) {
        colors.content.copy(alpha = 0.38f)
    } else {
        trailingColor.takeOrElse { colors.variant }
    }

    CompositionLocalProvider(LocalContentColor provides colors.content) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .overlayItemBackground(colors, shape)
                .focusable(interactionSource = interactionSource)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = headlineColor,
                    modifier = Modifier.size(24.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = headline,
                        modifier = Modifier.weight(1f, fill = false),
                        style = typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else null,
                        color = headlineColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (headlineMeta != null) {
                        Text(
                            text = headlineMeta,
                            style = typography.labelMedium,
                            color = variantColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = typography.bodyMedium,
                        color = supportingTextColor,
                        maxLines = supportingMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (extraSupporting != null) {
                    Text(
                        text = extraSupporting,
                        style = typography.bodyMedium,
                        color = variantColor,
                    )
                }
            }

            if (trailingText != null) {
                Text(
                    text = trailingText,
                    style = typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = trailingTextColor,
                    maxLines = 1,
                )
            }
            if (trailingContent != null) {
                trailingContent()
            }
            if (selected) {
                Icon(
                    imageVector = Filled.CheckCircle,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * 视频浮层里的按钮：没有底色，只有文字 / 图标，聚焦 = 焦点胶囊（[shape] 由调用方给，形状不随状态变）。
 * [accentContent] 为 true 时静止文字用主题色（面板标题行、列表下方的文字按钮）。
 * 按键走 handleKeyEvents（OK / Enter），触屏走 clickable。
 */
@Composable
fun OverlayButton(
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.pill,
    accentContent: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = overlayItemColors(isFocused)
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(
                onKeyTap = mapOf(
                    KeyEvent.KEYCODE_DPAD_CENTER to onSelect,
                    KeyEvent.KEYCODE_ENTER to onSelect,
                    KeyEvent.KEYCODE_NUMPAD_ENTER to onSelect,
                ),
            )
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(shape)
            .overlayItemBackground(colors, shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onSelect)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (accentContent && !isFocused) colors.accent else colors.content,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        ) {
            content()
        }
    }
}
