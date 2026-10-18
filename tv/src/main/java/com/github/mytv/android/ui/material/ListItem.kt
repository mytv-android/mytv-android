package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItem as M3ListItem
import androidx.compose.material3.ListItemDefaults as M3ListItemDefaults
import androidx.compose.material3.ListItemColors as M3ListItemColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.ifElse

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ListItem(
    selected: Boolean,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    tonalElevation: Dp = M3ListItemDefaults.Elevation,
    shadowElevation: Dp = M3ListItemDefaults.Elevation,
    color: Color = LocalDynamicCinemaTokens.current.pageCard,
    contentColor: Color = contentColorFor(color),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    selectedContainerColor: Color = LocalDynamicCinemaTokens.current.state.selected,
    selectedContentColor: Color = contentColorFor(selectedContainerColor),
    // 形状固定 12dp：selectedShape / focusedShape / disabledShape 只为源码兼容保留，默认与 shape 相同，新代码不要传
    shape:Shape = LocalDynamicCinemaTokens.current.shapes.item,
    selectedShape:Shape = shape,
    focusedShape:Shape = shape,
    disabledShape: Shape = shape,
    index : Int? = null,
){
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused = interactionSource.collectIsFocusedAsState().value
    val containerColor by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  Color.Transparent
                isFocused -> focusedContainerColor
                selected -> selectedContainerColor
                else -> color
            }
        }
    }
    val applyShape by remember(index, selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  disabledShape
                // 分组列表：组首 / 组中 / 组尾 / 单项，外角 segOuter、内角 segInner
                index == 1 -> RoundedCornerShape(topStart = dynamicCinema.shapes.segOuter, topEnd = dynamicCinema.shapes.segOuter, bottomStart = dynamicCinema.shapes.segInner, bottomEnd = dynamicCinema.shapes.segInner)
                index == 0 -> RoundedCornerShape(dynamicCinema.shapes.segInner)
                index == -1 -> RoundedCornerShape(topStart = dynamicCinema.shapes.segInner, topEnd = dynamicCinema.shapes.segInner, bottomStart = dynamicCinema.shapes.segOuter, bottomEnd = dynamicCinema.shapes.segOuter)
                index != null -> RoundedCornerShape(dynamicCinema.shapes.segOuter)
                isFocused -> focusedShape
                selected -> selectedShape
                else -> shape
            }
        }
    }
    val disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    val contentColors by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  disabledContentColor
                isFocused -> focusedContentColor
                selected -> selectedContentColor
                else -> contentColor
            }
        }
    }
    val applyColors by remember(containerColor, contentColors) {
        derivedStateOf {
            M3ListItemColors(
                containerColor = containerColor,
                headlineColor = contentColors,
                leadingIconColor = contentColors,
                overlineColor = contentColors,
                supportingTextColor = contentColors,
                trailingIconColor = contentColors,
                disabledHeadlineColor = contentColors,
                disabledLeadingIconColor = contentColors,
                disabledTrailingIconColor = contentColors
            )
        }
    }
    CompositionLocalProvider(LocalContentColor provides contentColors) {
        M3ListItem(
            headlineContent = headlineContent,
            modifier = modifier.clip(applyShape).ifElse(
                enabled,
                Modifier.focusable(
                    interactionSource = interactionSource,
                ),
            ),
            overlineContent = overlineContent,
            supportingContent = supportingContent,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            colors = applyColors,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DenseListItem(
    selected: Boolean,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    color: Color = Color.Transparent,
    contentColor: Color = contentColorFor(color),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    selectedContainerColor: Color = LocalDynamicCinemaTokens.current.state.selected,
    selectedContentColor: Color = contentColorFor(selectedContainerColor),
    // 形状固定 12dp：selectedShape / focusedShape 只为源码兼容保留，默认与 shape 相同，新代码不要传
    shape:Shape = LocalDynamicCinemaTokens.current.shapes.item,
    selectedShape:Shape = shape,
    focusedShape:Shape = shape,
    interactionSource: MutableInteractionSource? =  null,
    isFocused: Boolean = false,
){
    val applyInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val containerColor by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  Color.Transparent
                isFocused -> focusedContainerColor
                selected -> selectedContainerColor
                else -> color
            }
        }
    }
    val shapes by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  shape
                isFocused -> focusedShape
                selected -> selectedShape
                else -> shape
            }
        }
    }
    val disabledContentColor = contentColor.copy(alpha = 0.8f)
    val contentColors by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  disabledContentColor
                isFocused -> focusedContentColor
                selected -> selectedContentColor
                else -> contentColor
            }
        }
    }
    val baseModifier = modifier.ifElse(
            enabled,
            Modifier.focusable(
                interactionSource = applyInteractionSource,
            )
        )
        .fillMaxWidth()
        // 透明底（面板未聚焦/未选中行的常态）直接跳过背景绘制：
        // background(transparent) 仍会记录一条圆角绘制，列表里每行白付一次。
        .ifElse(containerColor != Color.Transparent, Modifier.background(containerColor, shapes))
        .defaultMinSize(minHeight = 48.dp)
        .padding(horizontal = 12.dp, vertical = 4.dp)

    CompositionLocalProvider(LocalContentColor provides contentColors) {
        Row(
            modifier = baseModifier,
            verticalAlignment = Alignment.CenterVertically
        ) {
            leadingContent?.let {
                Box(modifier = Modifier.padding(end = 12.dp)) {
                    it()
                }
            }
            Column(
                modifier = Modifier.weight(1f),
            ) {
                overlineContent?.let { it() }
                headlineContent()
                supportingContent?.let { it() }
            }
            trailingContent?.let {
                Box(modifier = Modifier.padding(start = 12.dp)) {
                    it()
                }
            }
        }
    }
}