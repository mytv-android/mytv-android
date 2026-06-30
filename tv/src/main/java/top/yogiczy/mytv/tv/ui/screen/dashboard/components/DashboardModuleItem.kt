package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.core.designsystem.Icon.Filled
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardModuleItem(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    title: String,
    tag: String? = null,
    isPrimary: Boolean = true,
    compact: Boolean = false,
    onSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val targetScale = if (isFocused) {
        if (isPrimary) dynamicCinema.focus.scale else 1.02f
    } else 1.0f

    val scale = if (DevicePerformance.isLowPerformance) {
        targetScale
    } else {
        animateFloatAsState(
            targetValue = targetScale,
            label = "scale"
        ).value
    }

    val view = LocalView.current
    val density = LocalDensity.current

    // Primary modules use content shape and stronger tonal lift;
    // utility modules use utility shape and quieter surface.
    val itemShape = if (isPrimary) dynamicCinema.shapes.content else dynamicCinema.shapes.utility
    val itemFocusedShape = if (isPrimary) dynamicCinema.shapes.contentFocused else dynamicCinema.shapes.utilityFocused
    val itemColor = if (isPrimary) dynamicCinema.surfaces.contentHigh else dynamicCinema.surfaces.content
    val itemFocusedColor = dynamicCinema.focus.container
    val itemContentColor = MaterialTheme.colorScheme.onSurface
    val itemFocusedContentColor = dynamicCinema.focus.content
    val itemSize = when { compact -> 0.95f.gridColumns(); isPrimary -> 1.5f.gridColumns(); else -> 1.1f.gridColumns() }
    val iconSize = when { compact -> 30.dp; isPrimary -> 45.dp; else -> 32.dp }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Surface(
                modifier = modifier
                    .handleKeyEvents(onSelect = onSelected)
                    .scale(scale)
                    .size(itemSize)
                    .onFocusEvent { focusState ->
                        if (focusState.isFocused) {
                            view.requestRectangleOnScreen(
                                android.graphics.Rect(
                                    0,
                                    0,
                                    view.width,
                                    view.height + with(density) { 30.dp.toPx().toInt() }),
                                true
                            )
                        }
                    },
                shape = itemShape,
                focusedShape = itemFocusedShape,
                interactionSource = interactionSource,
                isFocusable = true,
                color = itemColor,
                contentColor = itemContentColor,
                focusedColor = itemFocusedColor,
                focusedContentColor = itemFocusedContentColor,
            ) {
                Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize)
                        .align(Alignment.Center),
                )
            }
            // tag badge
            tag?.let {
                Badge(
                    modifier = Modifier.align(Alignment.TopEnd),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                    Text(it)
                }
            }
        }
        Text(
            text = title,
            modifier = Modifier
                .width(itemSize)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = if (isPrimary && !compact) {
                MaterialTheme.typography.titleMediumEmphasized.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
            } else {
                MaterialTheme.typography.labelLarge.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                )
            },
        )
    }
}

@Preview
@Composable
private fun DashboardModuleItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            DashboardModuleItem(
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )

            DashboardModuleItem(
                modifier = Modifier.focusOnLaunched(),
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )
        }
    }
}