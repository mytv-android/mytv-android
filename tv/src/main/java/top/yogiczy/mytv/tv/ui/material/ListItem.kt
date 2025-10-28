package top.yogiczy.mytv.tv.ui.material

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
// import androidx.tv.material3.ListItem as TvListItem
// import androidx.tv.material3.ListItemDefaults
// import androidx.tv.material3.ListItemBorder
// import androidx.tv.material3.ListItemColors
// import androidx.tv.material3.ListItemShape
// import androidx.tv.material3.ListItemScale
// import androidx.tv.material3.ListItemGlow
import top.yogiczy.mytv.tv.ui.utils.ifElse

// @Deprecated("Use another ListItem instead")
// @Composable
// fun ListItem(
//     selected: Boolean,
//     onClick: () -> Unit,
//     headlineContent: @Composable () -> Unit,
//     modifier: Modifier = Modifier,
//     enabled: Boolean = true,
//     onLongClick: (() -> Unit)? = null,
//     overlineContent: (@Composable () -> Unit)? = null,
//     supportingContent: (@Composable () -> Unit)? = null,
//     leadingContent: (@Composable BoxScope.() -> Unit)? = null,
//     trailingContent: (@Composable () -> Unit)? = null,
//     tonalElevation: Dp = ListItemDefaults.TonalElevation,
//     shape: ListItemShape = ListItemDefaults.shape(),
//     colors: ListItemColors? = null,
//     scale: ListItemScale = ListItemDefaults.scale(),
//     border: ListItemBorder = ListItemDefaults.border(),
//     glow: ListItemGlow = ListItemDefaults.glow(),
//     interactionSource: MutableInteractionSource? = null,
// ){
//     var isFocused by remember { mutableStateOf(false) }
//     val applyColors = colors ?: ListItemDefaults.colors(
//         containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
//         contentColor = MaterialTheme.colorScheme.onSurface,
//         focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
//         focusedContentColor = MaterialTheme.colorScheme.onPrimary,
//         selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
//         selectedContentColor = MaterialTheme.colorScheme.onPrimary,
//         pressedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
//         pressedContentColor = MaterialTheme.colorScheme.onPrimary,
//         focusedSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
//         focusedSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
//         pressedSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
//         pressedSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
//     )
//     val contentColors by remember(selected, isFocused) {
//         derivedStateOf{
//             when {
//                 selected -> applyColors.selectedContentColor
//                 isFocused -> applyColors.focusedContentColor
//                 else -> applyColors.contentColor
//             }
//         }
//     }
//     CompositionLocalProvider(LocalContentColor provides contentColors) {
//         TvListItem(
//             selected = selected,
//             onClick = onClick,
//             headlineContent = headlineContent,
//             modifier = modifier.onFocusChanged { isFocused = it.isFocused || it.hasFocus },
//             enabled = enabled,
//             onLongClick = onLongClick,
//             overlineContent = overlineContent,
//             supportingContent = supportingContent,
//             leadingContent = leadingContent,
//             trailingContent = trailingContent,
//             tonalElevation = tonalElevation,
//             shape = shape,
//             colors = applyColors,
//             scale = scale,
//             border = border,
//             glow = glow,
//             interactionSource = interactionSource
//         )
//     }
// }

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
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = contentColorFor(color),
    focusedContainerColor: Color = MaterialTheme.colorScheme.primary,
    focusedContentColor: Color = contentColorFor(focusedContainerColor),
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondary,
    selectedContentColor: Color = contentColorFor(selectedContainerColor),
    shape: Shape = MaterialTheme.shapes.medium,
    focusedShape: Shape = shape,
    selectedShape: Shape = shape,
    disabledShape: Shape = shape,
    index : Int? = null,
){
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused = interactionSource.collectIsFocusedAsState().value
    val containerColor by remember(selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  Color.Transparent
                isFocused -> focusedContainerColor.copy(alpha = 0.9f)
                selected -> selectedContainerColor.copy(alpha = 0.9f)
                else -> color.copy(alpha = 0.9f)
            }
        }
    }
    val applyShape by remember(index, selected, isFocused, enabled) {
        derivedStateOf{
            when {
                !enabled ->  disabledShape
                index == 1 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                index == 0 -> RoundedCornerShape(4.dp)
                index == -1 -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp,bottomStart = 16.dp, bottomEnd = 16.dp)
                index != null -> RoundedCornerShape(16.dp)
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
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
    contentColor: Color = contentColorFor(color),
    focusedContainerColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
    focusedContentColor: Color = contentColorFor(focusedContainerColor),
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f),
    selectedContentColor: Color = contentColorFor(selectedContainerColor),
    shape:Shape = MaterialTheme.shapes.medium,
    selectedShape:Shape = shape,
    focusedShape:Shape = shape,
    interactionSource: MutableInteractionSource? =  null,
){
    val applyInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isFocused = applyInteractionSource.collectIsFocusedAsState().value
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
        .background(containerColor, shapes)
        .defaultMinSize(minHeight = 56.dp)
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